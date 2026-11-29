package com.example.crypto

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * GcfChunkedCodec ("GCF2" & "GCF3"):
 * Seekable chunked AES-256-GCM containers designed for 4 GB RAM devices (Helio G85).
 *
 * - GCF2 (33-byte header):
 *   "GCF2"(4) + version=2(1) + chunkSize(4) + baseNonce(12) + totalPlainSize(8) + chunkCount(4).
 *
 * - GCF3 (128-byte envelope header, Part K):
 *   "GCF3"(4) + version=3(1) + flags(1) + chunkSize(4) + fileId(16) + keyId(16)
 *   + wrapIv(12) + wrappedDek(48) + baseNonce(12) + totalPlainSize(8) + chunkCount(4) + reserved(2) = 128 B.
 *   Each file uses an independent CSPRNG 256-bit DEK wrapped by the vault MasterKey (MK) with AAD over
 *   the full unencrypted metadata header. Every chunk binds ("GCF3" + fileId + chunkIndex + totalChunks + isLast + plainLen),
 *   blocking cross-file chunk splicing, reordering, and silent tail-truncation.
 *   keyId = HmacSHA256(MK.encoded, "zver-gcf3-keyid:" || fileId)[0..15] when MK is exportable;
 *   if MK is a non-exportable AndroidKeyStore key (.encoded == null), FLAG_HAS_HMAC_KEYID=0 and GCM unwrap authenticates MK.
 */
object GcfChunkedCodec {
    val MAGIC_GCF2 = byteArrayOf(0x47, 0x43, 0x46, 0x32) // "GCF2"
    val MAGIC_GCF3 = byteArrayOf(0x47, 0x43, 0x46, 0x33) // "GCF3"

    private const val VERSION_V2: Byte = 2
    private const val VERSION_V3: Byte = 3

    const val HEADER_SIZE = 33
    const val GCF3_HEADER_SIZE = 128

    const val FLAG_HAS_HMAC_KEYID: Int = 0x01
    private val KEY_ID_DOMAIN = "zver-gcf3-keyid:".toByteArray(Charsets.UTF_8)

    const val DEFAULT_CHUNK_SIZE = 256 * 1024 // 256 KB
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_LEN_BITS = 128
    const val GCM_TAG_BYTES = 16
    private const val FILE_ID_LEN = 16
    private const val KEY_ID_LEN = 16
    private const val WRAPPED_DEK_LEN = 48 // 32B AES-256 key + 16B GCM tag
    private const val AES_GCM = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    data class Gcf2Header(
        val version: Int,
        val chunkSize: Int,
        val baseNonce: ByteArray,
        val totalPlainSize: Long,
        val chunkCount: Int
    ) {
        fun chunkPlainLength(chunkIndex: Int): Int {
            if (totalPlainSize == 0L || chunkIndex < 0 || chunkIndex >= chunkCount) return 0
            return if (chunkIndex == chunkCount - 1) {
                val rem = totalPlainSize - chunkIndex.toLong() * chunkSize.toLong()
                rem.toInt()
            } else {
                chunkSize
            }
        }

        fun chunkFileOffset(chunkIndex: Int): Long {
            return HEADER_SIZE.toLong() + chunkIndex.toLong() * (chunkSize.toLong() + GCM_TAG_BYTES)
        }
    }

    data class Gcf3Header(
        val version: Int,
        val flags: Int,
        val chunkSize: Int,
        val fileId: ByteArray,
        val keyId: ByteArray,
        val wrapIv: ByteArray,
        val wrappedDek: ByteArray,
        val baseNonce: ByteArray,
        val totalPlainSize: Long,
        val chunkCount: Int,
        val reserved: Short = 0,
        val rawHeaderBytes: ByteArray
    ) {
        val hasHmacKeyId: Boolean get() = (flags and FLAG_HAS_HMAC_KEYID) != 0

        fun chunkPlainLength(chunkIndex: Int): Int {
            if (totalPlainSize == 0L || chunkIndex < 0 || chunkIndex >= chunkCount) return 0
            return if (chunkIndex == chunkCount - 1) {
                val rem = totalPlainSize - chunkIndex.toLong() * chunkSize.toLong()
                rem.toInt()
            } else {
                chunkSize
            }
        }

        fun chunkFileOffset(chunkIndex: Int): Long {
            return GCF3_HEADER_SIZE.toLong() + chunkIndex.toLong() * (chunkSize.toLong() + GCM_TAG_BYTES)
        }

        fun expectedContainerFileSize(): Long {
            return GCF3_HEADER_SIZE.toLong() + totalPlainSize + chunkCount.toLong() * GCM_TAG_BYTES
        }
    }

    enum class KeyIdCheckResult {
        MATCH,
        MISMATCH,
        INCONCLUSIVE
    }

    fun isGcf2HeaderBytes(bytes: ByteArray): Boolean {
        return bytes.size >= MAGIC_GCF2.size &&
            bytes[0] == MAGIC_GCF2[0] &&
            bytes[1] == MAGIC_GCF2[1] &&
            bytes[2] == MAGIC_GCF2[2] &&
            bytes[3] == MAGIC_GCF2[3]
    }

    fun isGcf3HeaderBytes(bytes: ByteArray): Boolean {
        return bytes.size >= MAGIC_GCF3.size &&
            bytes[0] == MAGIC_GCF3[0] &&
            bytes[1] == MAGIC_GCF3[1] &&
            bytes[2] == MAGIC_GCF3[2] &&
            bytes[3] == MAGIC_GCF3[3]
    }

    fun isGcf3File(file: File): Boolean {
        if (!file.exists() || file.length() < GCF3_HEADER_SIZE) return false
        return try {
            val head = ByteArray(4)
            FileInputStream(file).use { fis ->
                if (fis.read(head) != 4) return false
            }
            isGcf3HeaderBytes(head)
        } catch (_: Exception) {
            false
        }
    }

    fun readHeader(file: File): Gcf2Header? {
        if (!file.exists() || file.length() < HEADER_SIZE) return null
        val buf = ByteArray(HEADER_SIZE)
        FileInputStream(file).use { fis ->
            val read = fis.read(buf)
            if (read < HEADER_SIZE) return null
        }
        return parseHeader(buf)
    }

    fun parseHeader(buf: ByteArray): Gcf2Header? {
        if (buf.size < HEADER_SIZE || !isGcf2HeaderBytes(buf)) return null
        val bb = ByteBuffer.wrap(buf)
        bb.position(4)
        val ver = bb.get().toInt() and 0xFF
        if (ver != VERSION_V2.toInt()) return null
        val chunkSize = bb.int
        if (chunkSize < 1024 || chunkSize > 4 * 1024 * 1024) return null
        val baseNonce = ByteArray(GCM_IV_LEN)
        bb.get(baseNonce)
        val totalPlainSize = bb.long
        val chunkCount = bb.int
        if (totalPlainSize < 0L || chunkCount <= 0) return null
        return Gcf2Header(ver, chunkSize, baseNonce, totalPlainSize, chunkCount)
    }

    fun readGcf3Header(file: File): Gcf3Header? {
        if (!file.exists() || file.length() < GCF3_HEADER_SIZE) return null
        val buf = ByteArray(GCF3_HEADER_SIZE)
        FileInputStream(file).use { fis ->
            var offset = 0
            while (offset < GCF3_HEADER_SIZE) {
                val read = fis.read(buf, offset, GCF3_HEADER_SIZE - offset)
                if (read <= 0) break
                offset += read
            }
            if (offset < GCF3_HEADER_SIZE) return null
        }
        return parseGcf3Header(buf)
    }

    fun parseGcf3Header(buf: ByteArray): Gcf3Header? {
        if (buf.size < GCF3_HEADER_SIZE || !isGcf3HeaderBytes(buf)) return null
        val rawCopy = buf.copyOf(GCF3_HEADER_SIZE)
        val bb = ByteBuffer.wrap(rawCopy)
        bb.position(4)
        val ver = bb.get().toInt() and 0xFF
        if (ver != VERSION_V3.toInt()) return null
        val flags = bb.get().toInt() and 0xFF
        val chunkSize = bb.int
        if (chunkSize < 1024 || chunkSize > 4 * 1024 * 1024) return null
        val fileId = ByteArray(FILE_ID_LEN).also { bb.get(it) }
        val keyId = ByteArray(KEY_ID_LEN).also { bb.get(it) }
        val wrapIv = ByteArray(GCM_IV_LEN).also { bb.get(it) }
        val wrappedDek = ByteArray(WRAPPED_DEK_LEN).also { bb.get(it) }
        val baseNonce = ByteArray(GCM_IV_LEN).also { bb.get(it) }
        val totalPlainSize = bb.long
        val chunkCount = bb.int
        val reserved = bb.short
        if (totalPlainSize < 0L || chunkCount <= 0) return null
        val expectedChunks = if (totalPlainSize == 0L) 1 else ((totalPlainSize + chunkSize - 1L) / chunkSize).toInt()
        if (chunkCount != expectedChunks) return null
        return Gcf3Header(
            version = ver,
            flags = flags,
            chunkSize = chunkSize,
            fileId = fileId,
            keyId = keyId,
            wrapIv = wrapIv,
            wrappedDek = wrappedDek,
            baseNonce = baseNonce,
            totalPlainSize = totalPlainSize,
            chunkCount = chunkCount,
            reserved = reserved,
            rawHeaderBytes = rawCopy
        )
    }

    fun computeGcf3KeyId(masterKey: SecretKey, fileId: ByteArray): ByteArray? {
        val mkBytes = try {
            masterKey.encoded
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(mkBytes, "HmacSHA256"))
            mac.update(KEY_ID_DOMAIN)
            mac.update(fileId)
            mac.doFinal().copyOf(KEY_ID_LEN)
        } finally {
            Arrays.fill(mkBytes, 0.toByte())
        }
    }

    fun checkGcf3KeyId(header: Gcf3Header, candidateMasterKey: SecretKey): KeyIdCheckResult {
        if (!header.hasHmacKeyId) return KeyIdCheckResult.INCONCLUSIVE
        val expected = computeGcf3KeyId(candidateMasterKey, header.fileId) ?: return KeyIdCheckResult.INCONCLUSIVE
        return try {
            if (MessageDigest.isEqual(header.keyId, expected)) {
                KeyIdCheckResult.MATCH
            } else {
                KeyIdCheckResult.MISMATCH
            }
        } finally {
            Arrays.fill(expected, 0.toByte())
        }
    }

    /**
     * Extracts the 68 bytes of metadata fields protected as AAD when wrapping/unwrapping the DEK:
     * [0..41] (magic, version, flags, chunkSize, fileId, keyId) + [102..127] (baseNonce, totalPlainSize, chunkCount, reserved).
     */
    private fun buildGcf3WrapAad(rawHeaderBytes: ByteArray): ByteArray {
        val aad = ByteArray(42 + 26)
        System.arraycopy(rawHeaderBytes, 0, aad, 0, 42)
        System.arraycopy(rawHeaderBytes, 102, aad, 42, 26)
        return aad
    }

    private fun buildChunkIv(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
        val iv = baseNonce.clone()
        iv[8] = (iv[8].toInt() xor ((chunkIndex ushr 24) and 0xFF)).toByte()
        iv[9] = (iv[9].toInt() xor ((chunkIndex ushr 16) and 0xFF)).toByte()
        iv[10] = (iv[10].toInt() xor ((chunkIndex ushr 8) and 0xFF)).toByte()
        iv[11] = (iv[11].toInt() xor (chunkIndex and 0xFF)).toByte()
        return iv
    }

    private fun buildChunkAad(chunkIndex: Int, chunkPlainLen: Int): ByteArray {
        return ByteBuffer.allocate(12)
            .put(MAGIC_GCF2)
            .putInt(chunkIndex)
            .putInt(chunkPlainLen)
            .array()
    }

    private fun buildGcf3ChunkAad(
        header: Gcf3Header,
        chunkIndex: Int,
        chunkPlainLen: Int
    ): ByteArray {
        val isLast: Byte = if (chunkIndex == header.chunkCount - 1) 1 else 0
        return ByteBuffer.allocate(33)
            .put(MAGIC_GCF3)
            .put(header.fileId)
            .putInt(chunkIndex)
            .putInt(header.chunkCount)
            .put(isLast)
            .putInt(chunkPlainLen)
            .array()
    }

    private fun createAndSealGcf3Header(
        totalPlainSize: Long,
        masterKey: SecretKey,
        chunkSize: Int
    ): Pair<Gcf3Header, SecretKey> {
        val chunkCount = if (totalPlainSize == 0L) 1 else ((totalPlainSize + chunkSize - 1L) / chunkSize).toInt()
        val fileId = ByteArray(FILE_ID_LEN).also { secureRandom.nextBytes(it) }
        val wrapIv = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }
        val baseNonce = ByteArray(GCM_IV_LEN).also { secureRandom.nextBytes(it) }

        val computedKeyId = computeGcf3KeyId(masterKey, fileId)
        val flags = if (computedKeyId != null) FLAG_HAS_HMAC_KEYID else 0
        val keyId = computedKeyId ?: ByteArray(KEY_ID_LEN)

        val dekRaw = try {
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().encoded
        } catch (_: Exception) {
            ByteArray(32).also { secureRandom.nextBytes(it) }
        }
        val dekKey = SecretKeySpec(dekRaw, "AES")

        val rawHeader = ByteArray(GCF3_HEADER_SIZE)
        val bb = ByteBuffer.wrap(rawHeader)
        bb.put(MAGIC_GCF3)
        bb.put(VERSION_V3)
        bb.put(flags.toByte())
        bb.putInt(chunkSize)
        bb.put(fileId)
        bb.put(keyId)
        bb.put(wrapIv)
        bb.put(ByteArray(WRAPPED_DEK_LEN)) // placeholder before sealing
        bb.put(baseNonce)
        bb.putLong(totalPlainSize)
        bb.putInt(chunkCount)
        bb.putShort(0)

        val wrapAad = buildGcf3WrapAad(rawHeader)
        val wrappedDek = try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_LEN_BITS, wrapIv))
            cipher.updateAAD(wrapAad)
            cipher.doFinal(dekRaw)
        } finally {
            Arrays.fill(dekRaw, 0.toByte())
            Arrays.fill(wrapAad, 0.toByte())
        }
        if (wrappedDek.size != WRAPPED_DEK_LEN) {
            throw IOException("Unexpected wrapped DEK length: ${wrappedDek.size}")
        }
        System.arraycopy(wrappedDek, 0, rawHeader, 54, WRAPPED_DEK_LEN)

        val header = Gcf3Header(
            version = VERSION_V3.toInt(),
            flags = flags,
            chunkSize = chunkSize,
            fileId = fileId,
            keyId = keyId,
            wrapIv = wrapIv,
            wrappedDek = wrappedDek,
            baseNonce = baseNonce,
            totalPlainSize = totalPlainSize,
            chunkCount = chunkCount,
            reserved = 0,
            rawHeaderBytes = rawHeader
        )
        return header to dekKey
    }

    fun unwrapGcf3Dek(header: Gcf3Header, masterKey: SecretKey): SecretKey {
        if (checkGcf3KeyId(header, masterKey) == KeyIdCheckResult.MISMATCH) {
            throw AEADBadTagException("GCF3 keyId HMAC mismatch")
        }
        val wrapAad = buildGcf3WrapAad(header.rawHeaderBytes)
        val dekRaw = try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_LEN_BITS, header.wrapIv))
            cipher.updateAAD(wrapAad)
            cipher.doFinal(header.wrappedDek)
        } catch (e: AEADBadTagException) {
            throw AEADBadTagException("GCF3 DEK unwrap failed").apply { initCause(e) }
        } finally {
            Arrays.fill(wrapAad, 0.toByte())
        }
        if (dekRaw.size != 32) {
            Arrays.fill(dekRaw, 0.toByte())
            throw AEADBadTagException("Invalid unwrapped DEK length: ${dekRaw.size}")
        }
        return try {
            SecretKeySpec(dekRaw, "AES")
        } finally {
            Arrays.fill(dekRaw, 0.toByte())
        }
    }

    /**
     * Streaming GCF3 writer for crash-safe chunk-by-chunk encryption (e.g. GCF2 -> GCF3 migration
     * without ever writing plaintext bytes to flash).
     */
    class Gcf3StreamingWriter(
        private val targetTmpFile: File,
        totalPlainSize: Long,
        masterKey: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ) : Closeable {
        val header: Gcf3Header
        private val dekKey: SecretKey
        private val fos: FileOutputStream
        private var nextChunkIdx: Int = 0
        private var closed: Boolean = false

        init {
            targetTmpFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val sealed = createAndSealGcf3Header(totalPlainSize, masterKey, chunkSize)
            header = sealed.first
            dekKey = sealed.second
            fos = FileOutputStream(targetTmpFile)
            fos.write(header.rawHeaderBytes)
        }

        fun writeNextChunk(plainBuf: ByteArray, plainLen: Int) {
            if (closed) throw IOException("Gcf3StreamingWriter closed")
            if (nextChunkIdx >= header.chunkCount) {
                throw IOException("Too many chunks for GCF3: $nextChunkIdx >= ${header.chunkCount}")
            }
            val expectedLen = header.chunkPlainLength(nextChunkIdx)
            if (plainLen != expectedLen) {
                throw IOException("GCF3 chunk #$nextChunkIdx length mismatch: $plainLen != $expectedLen")
            }
            val enc = encryptGcf3SingleChunk(plainBuf, plainLen, nextChunkIdx, header, dekKey)
            fos.write(enc)
            nextChunkIdx++
        }

        fun finishAndSync(): Gcf3Header {
            if (nextChunkIdx != header.chunkCount) {
                throw IOException("Incomplete GCF3 stream: wrote $nextChunkIdx/${header.chunkCount} chunks")
            }
            fos.flush()
            fos.fd.sync()
            closed = true
            fos.close()
            return header
        }

        override fun close() {
            if (!closed) {
                closed = true
                try { fos.close() } catch (_: Exception) {}
            }
        }
    }

    // --- GCF2 ENCRYPT / DECRYPT ---

    fun encryptFileAtomically(
        sourceFile: File,
        targetFile: File,
        key: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ): Gcf2Header {
        if (!sourceFile.exists()) throw IOException("Source file missing: ${sourceFile.name}")
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val totalSize = sourceFile.length()
        val chunkCount = if (totalSize == 0L) 1 else ((totalSize + chunkSize - 1) / chunkSize).toInt()
        val baseNonce = ByteArray(GCM_IV_LEN)
        secureRandom.nextBytes(baseNonce)
        val header = Gcf2Header(VERSION_V2.toInt(), chunkSize, baseNonce, totalSize, chunkCount)

        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        val plainBuf = ByteArray(chunkSize)
        try {
            FileOutputStream(tempFile).use { fos ->
                writeHeader(fos, header)
                FileInputStream(sourceFile).use { fis ->
                    if (totalSize == 0L) {
                        val encryptedChunk = encryptSingleChunk(ByteArray(0), 0, 0, header.baseNonce, key)
                        fos.write(encryptedChunk)
                    } else {
                        var chunkIdx = 0
                        while (chunkIdx < chunkCount) {
                            var filled = 0
                            while (filled < chunkSize) {
                                val r = fis.read(plainBuf, filled, chunkSize - filled)
                                if (r <= 0) break
                                filled += r
                            }
                            if (filled <= 0) break
                            val encryptedChunk = encryptSingleChunk(plainBuf, filled, chunkIdx, header.baseNonce, key)
                            fos.write(encryptedChunk)
                            chunkIdx++
                        }
                    }
                }
                fos.flush()
                fos.fd.sync()
            }
            if (!tempFile.renameTo(targetFile)) {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(targetFile).use { out ->
                        input.copyTo(out)
                        out.fd.sync()
                    }
                }
                tempFile.delete()
            }
            return header
        } catch (e: Exception) {
            tempFile.delete()
            targetFile.delete()
            throw e
        } finally {
            Arrays.fill(plainBuf, 0.toByte())
            Arrays.fill(baseNonce, 0.toByte())
        }
    }

    fun encryptBytesAtomically(
        plainBytes: ByteArray,
        targetFile: File,
        key: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ): Gcf2Header {
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val totalSize = plainBytes.size.toLong()
        val chunkCount = if (totalSize == 0L) 1 else ((totalSize + chunkSize - 1) / chunkSize).toInt()
        val baseNonce = ByteArray(GCM_IV_LEN)
        secureRandom.nextBytes(baseNonce)
        val header = Gcf2Header(VERSION_V2.toInt(), chunkSize, baseNonce, totalSize, chunkCount)

        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            FileOutputStream(tempFile).use { fos ->
                writeHeader(fos, header)
                if (plainBytes.isEmpty()) {
                    fos.write(encryptSingleChunk(ByteArray(0), 0, 0, header.baseNonce, key))
                } else {
                    var offset = 0
                    var chunkIdx = 0
                    while (offset < plainBytes.size) {
                        val len = minOf(chunkSize, plainBytes.size - offset)
                        val cipher = Cipher.getInstance(AES_GCM)
                        val iv = buildChunkIv(header.baseNonce, chunkIdx)
                        try {
                            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN_BITS, iv))
                            cipher.updateAAD(buildChunkAad(chunkIdx, len))
                            val enc = cipher.doFinal(plainBytes, offset, len)
                            fos.write(enc)
                        } finally {
                            Arrays.fill(iv, 0.toByte())
                        }
                        offset += len
                        chunkIdx++
                    }
                }
                fos.flush()
                fos.fd.sync()
            }
            if (!tempFile.renameTo(targetFile)) {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(targetFile).use { out ->
                        input.copyTo(out)
                        out.fd.sync()
                    }
                }
                tempFile.delete()
            }
            return header
        } catch (e: Exception) {
            tempFile.delete()
            targetFile.delete()
            throw e
        } finally {
            Arrays.fill(baseNonce, 0.toByte())
        }
    }

    // --- GCF3 ENCRYPT / DECRYPT ---

    fun encryptFileAtomicallyGcf3(
        sourceFile: File,
        targetFile: File,
        masterKey: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ): Gcf3Header {
        if (!sourceFile.exists()) throw IOException("Source file missing: ${sourceFile.name}")
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val totalSize = sourceFile.length()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        val plainBuf = ByteArray(chunkSize)
        try {
            val header = Gcf3StreamingWriter(tempFile, totalSize, masterKey, chunkSize).use { writer ->
                FileInputStream(sourceFile).use { fis ->
                    if (totalSize == 0L) {
                        writer.writeNextChunk(ByteArray(0), 0)
                    } else {
                        for (chunkIdx in 0 until writer.header.chunkCount) {
                            val expectedLen = writer.header.chunkPlainLength(chunkIdx)
                            var filled = 0
                            while (filled < expectedLen) {
                                val r = fis.read(plainBuf, filled, expectedLen - filled)
                                if (r <= 0) break
                                filled += r
                            }
                            if (filled != expectedLen) {
                                throw IOException("Unexpected EOF reading ${sourceFile.name} chunk #$chunkIdx")
                            }
                            writer.writeNextChunk(plainBuf, filled)
                        }
                    }
                }
                writer.finishAndSync()
            }
            moveTempIntoTarget(tempFile, targetFile)
            return header
        } catch (e: Exception) {
            tempFile.delete()
            targetFile.delete()
            throw e
        } finally {
            Arrays.fill(plainBuf, 0.toByte())
        }
    }

    fun encryptBytesAtomicallyGcf3(
        plainBytes: ByteArray,
        targetFile: File,
        masterKey: SecretKey,
        chunkSize: Int = DEFAULT_CHUNK_SIZE
    ): Gcf3Header {
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            val header = Gcf3StreamingWriter(tempFile, plainBytes.size.toLong(), masterKey, chunkSize).use { writer ->
                if (plainBytes.isEmpty()) {
                    writer.writeNextChunk(ByteArray(0), 0)
                } else {
                    var offset = 0
                    var chunkIdx = 0
                    val chunkBuf = ByteArray(minOf(chunkSize, plainBytes.size))
                    try {
                        while (offset < plainBytes.size) {
                            val len = minOf(chunkSize, plainBytes.size - offset)
                            System.arraycopy(plainBytes, offset, chunkBuf, 0, len)
                            writer.writeNextChunk(chunkBuf, len)
                            offset += len
                            chunkIdx++
                        }
                    } finally {
                        Arrays.fill(chunkBuf, 0.toByte())
                    }
                }
                writer.finishAndSync()
            }
            moveTempIntoTarget(tempFile, targetFile)
            return header
        } catch (e: Exception) {
            tempFile.delete()
            targetFile.delete()
            throw e
        }
    }

    private fun moveTempIntoTarget(tempFile: File, targetFile: File) {
        if (!tempFile.renameTo(targetFile)) {
            FileInputStream(tempFile).use { input ->
                FileOutputStream(targetFile).use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                }
            }
            tempFile.delete()
        }
    }

    private fun writeHeader(fos: OutputStream, header: Gcf2Header) {
        val bb = ByteBuffer.allocate(HEADER_SIZE)
        bb.put(MAGIC_GCF2)
        bb.put(VERSION_V2)
        bb.putInt(header.chunkSize)
        bb.put(header.baseNonce)
        bb.putLong(header.totalPlainSize)
        bb.putInt(header.chunkCount)
        fos.write(bb.array())
    }

    private fun encryptSingleChunk(
        buf: ByteArray,
        plainLen: Int,
        chunkIdx: Int,
        baseNonce: ByteArray,
        key: SecretKey
    ): ByteArray {
        val iv = buildChunkIv(baseNonce, chunkIdx)
        val cipher = Cipher.getInstance(AES_GCM)
        return try {
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN_BITS, iv))
            cipher.updateAAD(buildChunkAad(chunkIdx, plainLen))
            cipher.doFinal(buf, 0, plainLen)
        } finally {
            Arrays.fill(iv, 0.toByte())
        }
    }

    private fun encryptGcf3SingleChunk(
        buf: ByteArray,
        plainLen: Int,
        chunkIdx: Int,
        header: Gcf3Header,
        dekKey: SecretKey
    ): ByteArray {
        val iv = buildChunkIv(header.baseNonce, chunkIdx)
        val aad = buildGcf3ChunkAad(header, chunkIdx, plainLen)
        val cipher = Cipher.getInstance(AES_GCM)
        return try {
            cipher.init(Cipher.ENCRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_LEN_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(buf, 0, plainLen)
        } finally {
            Arrays.fill(iv, 0.toByte())
            Arrays.fill(aad, 0.toByte())
        }
    }

    fun decryptChunk(
        raf: RandomAccessFile,
        header: Gcf2Header,
        chunkIndex: Int,
        key: SecretKey
    ): ByteArray {
        if (chunkIndex < 0 || chunkIndex >= header.chunkCount) {
            throw IndexOutOfBoundsException("Chunk $chunkIndex out of ${header.chunkCount}")
        }
        val plainLen = header.chunkPlainLength(chunkIndex)
        val cipherLen = plainLen + GCM_TAG_BYTES
        val offset = header.chunkFileOffset(chunkIndex)
        val cipherBuf = ByteArray(cipherLen)
        synchronized(raf) {
            raf.seek(offset)
            raf.readFully(cipherBuf)
        }
        val iv = buildChunkIv(header.baseNonce, chunkIndex)
        return try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN_BITS, iv))
            cipher.updateAAD(buildChunkAad(chunkIndex, plainLen))
            cipher.doFinal(cipherBuf)
        } catch (e: AEADBadTagException) {
            throw AEADBadTagException("GCF2 chunk #$chunkIndex auth failed").apply { initCause(e) }
        } finally {
            Arrays.fill(iv, 0.toByte())
            Arrays.fill(cipherBuf, 0.toByte())
        }
    }

    fun decryptGcf3Chunk(
        raf: RandomAccessFile,
        header: Gcf3Header,
        chunkIndex: Int,
        dekKey: SecretKey
    ): ByteArray {
        if (chunkIndex < 0 || chunkIndex >= header.chunkCount) {
            throw IndexOutOfBoundsException("Chunk $chunkIndex out of ${header.chunkCount}")
        }
        val plainLen = header.chunkPlainLength(chunkIndex)
        val cipherLen = plainLen + GCM_TAG_BYTES
        val offset = header.chunkFileOffset(chunkIndex)
        val cipherBuf = ByteArray(cipherLen)
        synchronized(raf) {
            raf.seek(offset)
            raf.readFully(cipherBuf)
        }
        val iv = buildChunkIv(header.baseNonce, chunkIndex)
        val aad = buildGcf3ChunkAad(header, chunkIndex, plainLen)
        return try {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_LEN_BITS, iv))
            cipher.updateAAD(aad)
            cipher.doFinal(cipherBuf)
        } catch (e: AEADBadTagException) {
            throw AEADBadTagException("GCF3 chunk #$chunkIndex auth failed").apply { initCause(e) }
        } finally {
            Arrays.fill(iv, 0.toByte())
            Arrays.fill(aad, 0.toByte())
            Arrays.fill(cipherBuf, 0.toByte())
        }
    }

    fun decryptToStream(file: File, key: SecretKey, out: OutputStream) {
        if (isGcf3File(file)) {
            decryptGcf3ToStream(file, key, out)
            return
        }
        val header = readHeader(file) ?: throw IOException("Invalid GCF2 header: ${file.name}")
        RandomAccessFile(file, "r").use { raf ->
            for (i in 0 until header.chunkCount) {
                val plainChunk = decryptChunk(raf, header, i, key)
                try {
                    if (plainChunk.isNotEmpty()) {
                        out.write(plainChunk)
                    }
                } finally {
                    Arrays.fill(plainChunk, 0.toByte())
                }
            }
        }
    }

    fun decryptGcf3ToStream(file: File, masterKey: SecretKey, out: OutputStream): ByteArray {
        val header = readGcf3Header(file) ?: throw IOException("Invalid GCF3 header: ${file.name}")
        val expectedLen = header.expectedContainerFileSize()
        if (file.length() != expectedLen) {
            throw IOException("GCF3 size mismatch (truncation/trailing bytes): ${file.length()} != $expectedLen")
        }
        val dek = unwrapGcf3Dek(header, masterKey)
        val sha256 = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            for (i in 0 until header.chunkCount) {
                val plainChunk = decryptGcf3Chunk(raf, header, i, dek)
                try {
                    if (plainChunk.isNotEmpty()) {
                        sha256.update(plainChunk)
                        out.write(plainChunk)
                    }
                } finally {
                    Arrays.fill(plainChunk, 0.toByte())
                }
            }
        }
        return sha256.digest()
    }

    /**
     * Read-back verification of a GCF3 file using streaming 256 KB decryption in RAM,
     * returning SHA-256 of the verified plaintext stream.
     */
    fun verifyGcf3FileAndComputeSha256(file: File, masterKey: SecretKey): ByteArray {
        val header = readGcf3Header(file) ?: throw IOException("Invalid GCF3 header: ${file.name}")
        val expectedLen = header.expectedContainerFileSize()
        if (file.length() != expectedLen) {
            throw IOException("GCF3 size mismatch: ${file.length()} != $expectedLen")
        }
        val dek = unwrapGcf3Dek(header, masterKey)
        val sha256 = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            for (i in 0 until header.chunkCount) {
                val plainChunk = decryptGcf3Chunk(raf, header, i, dek)
                try {
                    if (plainChunk.isNotEmpty()) {
                        sha256.update(plainChunk)
                    }
                } finally {
                    Arrays.fill(plainChunk, 0.toByte())
                }
            }
        }
        return sha256.digest()
    }

    fun decryptToBytes(file: File, key: SecretKey): ByteArray {
        if (isGcf3File(file)) {
            val header = readGcf3Header(file) ?: throw IOException("Invalid GCF3 header: ${file.name}")
            val expected = header.totalPlainSize.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            val baos = ByteArrayOutputStream(expected)
            decryptGcf3ToStream(file, key, baos)
            return baos.toByteArray()
        }
        val header = readHeader(file) ?: throw IOException("Invalid GCF2 header: ${file.name}")
        val expected = header.totalPlainSize.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val baos = ByteArrayOutputStream(expected)
        decryptToStream(file, key, baos)
        return baos.toByteArray()
    }
}
