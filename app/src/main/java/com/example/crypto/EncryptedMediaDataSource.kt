package com.example.crypto

import android.media.MediaDataSource
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays
import java.util.LinkedHashMap
import javax.crypto.SecretKey

/**
 * EncryptedMediaDataSource:
 * Streams encrypted GCF2 and GCF3 video directly into Media3 ExoPlayer / MediaMetadataRetriever
 * with O(1) seek and bounded <= 1 MB RAM footprint (4-chunk LRU cache, zeroed on eviction & close).
 */
class EncryptedMediaDataSource(
    file: File,
    private val key: SecretKey
) : MediaDataSource() {

    private val gcf3Header: GcfChunkedCodec.Gcf3Header?
    private val gcf2Header: GcfChunkedCodec.Gcf2Header?
    private val gcf3Dek: SecretKey?

    val formatLabel: String
    val totalPlainSize: Long
    val chunkSize: Int
    val chunkCount: Int

    init {
        if (GcfChunkedCodec.isGcf3File(file)) {
            val h3 = GcfChunkedCodec.readGcf3Header(file)
                ?: throw IOException("Not a valid GCF3 stream: ${file.name}")
            if (file.length() != h3.expectedContainerFileSize()) {
                throw IOException("Truncated/corrupted GCF3 stream: ${file.name}")
            }
            gcf3Header = h3
            gcf2Header = null
            gcf3Dek = GcfChunkedCodec.unwrapGcf3Dek(h3, key)
            formatLabel = "GCF3"
            totalPlainSize = h3.totalPlainSize
            chunkSize = h3.chunkSize
            chunkCount = h3.chunkCount
        } else {
            val h2 = GcfChunkedCodec.readHeader(file)
                ?: throw IOException("Not a valid GCF2/GCF3 stream: ${file.name}")
            gcf3Header = null
            gcf2Header = h2
            gcf3Dek = null
            formatLabel = "GCF2"
            totalPlainSize = h2.totalPlainSize
            chunkSize = h2.chunkSize
            chunkCount = h2.chunkCount
        }
    }

    private val raf: RandomAccessFile = RandomAccessFile(file, "r")
    private val lock = Any()

    private val lruChunks = object : LinkedHashMap<Int, ByteArray>(MAX_CACHED_CHUNKS + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean {
            if (size > MAX_CACHED_CHUNKS) {
                eldest?.value?.let { Arrays.fill(it, 0.toByte()) }
                return true
            }
            return false
        }
    }

    @Volatile
    private var closed: Boolean = false

    fun isClosed(): Boolean = closed

    fun cachedChunkCount(): Int = synchronized(lock) { lruChunks.size }

    override fun getSize(): Long = totalPlainSize

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed) return -1
        if (position < 0L || position >= totalPlainSize) return -1
        if (size <= 0) return 0

        val maxReadable = minOf(size.toLong(), totalPlainSize - position).toInt()
        if (maxReadable <= 0) return -1

        var copied = 0
        var curPos = position
        var dstOff = offset

        synchronized(lock) {
            if (closed) return -1
            while (copied < maxReadable) {
                val chunkIdx = (curPos / chunkSize).toInt()
                val inChunkPos = (curPos % chunkSize).toInt()
                val chunkBytes = getOrLoadChunkLocked(chunkIdx)
                val avail = chunkBytes.size - inChunkPos
                if (avail <= 0) break
                val toCopy = minOf(avail, maxReadable - copied)
                System.arraycopy(chunkBytes, inChunkPos, buffer, dstOff, toCopy)
                copied += toCopy
                curPos += toCopy
                dstOff += toCopy
            }
        }
        return if (copied > 0) copied else -1
    }

    private fun getOrLoadChunkLocked(chunkIdx: Int): ByteArray {
        lruChunks[chunkIdx]?.let { return it }
        val fresh = if (gcf3Header != null && gcf3Dek != null) {
            GcfChunkedCodec.decryptGcf3Chunk(raf, gcf3Header, chunkIdx, gcf3Dek)
        } else {
            GcfChunkedCodec.decryptChunk(raf, gcf2Header!!, chunkIdx, key)
        }
        lruChunks[chunkIdx] = fresh
        return fresh
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            lruChunks.values.forEach { Arrays.fill(it, 0.toByte()) }
            lruChunks.clear()
            try {
                raf.close()
            } catch (_: Exception) {}
        }
    }

    companion object {
        const val MAX_CACHED_CHUNKS = 4 // ~1 MB RAM for 256 KB GCF2/GCF3 chunks
    }
}

/**
 * Non-owning Media3 BaseDataSource wrapper over [EncryptedMediaDataSource].
 * ExoPlayer opens/closes DataSource instances repeatedly during MP4 moov seeks; the caller's
 * lifecycle owns [EncryptedMediaDataSource.close] so cached keys & RAF stay valid across seeks
 * and are wiped cleanly on exit.
 */
@OptIn(UnstableApi::class)
class Gcf2Media3DataSource(
    private val encryptedSource: EncryptedMediaDataSource
) : BaseDataSource(/* isNetwork = */ false) {

    private var uri: Uri? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        if (encryptedSource.isClosed()) {
            throw IOException("Encrypted media source is already closed")
        }
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val totalSize = encryptedSource.size
        if (dataSpec.position < 0L || dataSpec.position > totalSize) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        readPosition = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, totalSize - readPosition)
        } else {
            totalSize - readPosition
        }
        if (bytesRemaining < 0L) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L || encryptedSource.isClosed()) return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = encryptedSource.readAt(readPosition, buffer, offset, toRead)
        if (read <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        readPosition += read
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val encryptedSource: EncryptedMediaDataSource) : DataSource.Factory {
        override fun createDataSource(): DataSource = Gcf2Media3DataSource(encryptedSource)
    }
}
