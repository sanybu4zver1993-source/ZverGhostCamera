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
 * Streams encrypted GCF2 video directly into Media3 ExoPlayer / MediaMetadataRetriever
 * with O(1) seek and bounded <= 1 MB RAM footprint (4-chunk LRU cache, zeroed on eviction & close).
 */
class EncryptedMediaDataSource(
    file: File,
    private val key: SecretKey
) : MediaDataSource() {

    private val header: GcfChunkedCodec.Gcf2Header =
        GcfChunkedCodec.readHeader(file) ?: throw IOException("Not a valid GCF2 stream: ${file.name}")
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

    override fun getSize(): Long = header.totalPlainSize

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed) return -1
        if (position < 0L || position >= header.totalPlainSize) return -1
        if (size <= 0) return 0

        val maxReadable = minOf(size.toLong(), header.totalPlainSize - position).toInt()
        if (maxReadable <= 0) return -1

        var copied = 0
        var curPos = position
        var dstOff = offset

        synchronized(lock) {
            if (closed) return -1
            while (copied < maxReadable) {
                val chunkIdx = (curPos / header.chunkSize).toInt()
                val inChunkPos = (curPos % header.chunkSize).toInt()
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
        val fresh = GcfChunkedCodec.decryptChunk(raf, header, chunkIdx, key)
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
        const val MAX_CACHED_CHUNKS = 4 // ~1 MB RAM for 256 KB GCF2 chunks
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
            throw IOException("GCF2 encrypted source is already closed")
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
