package com.example.crypto

import android.content.Context
import com.example.security.ZverPrefs
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * ZverBackupEngine ("ZVB1" + "ZVB2"):
 * Portable encrypted vault archive for migrating MAIN/DECOY vaults across builds,
 * phones, or Chromebook Crostini (`tools/zvb2_chromebook.py`).
 *
 * - "ZVB1": Legacy password-encrypted container (PBKDF2WithHmacSHA256 + chunked AES-256-GCM).
 * - "ZVB2" (Часть М): Hybrid Post-Quantum X-Wing (ML-KEM-768 + X25519) + PBKDF2WithHmacSHA256
 *   combined via SHA3-256("zver-zvb2-master:" || pq_kek || pwd_kek || salt), authenticating the
 *   entire ZVB2 header in every AES-256-GCM frame AAD.
 * - Streaming: handles large videos in 256 KB frames (< 1 MB RAM).
 * - Does NOT alter or delete original vault files during export.
 */
object ZverBackupEngine {
    private val MAGIC_ZVB1 = byteArrayOf(0x5A, 0x56, 0x42, 0x31) // "ZVB1"
    private val MAGIC_ZVB2 = byteArrayOf(0x5A, 0x56, 0x42, 0x32) // "ZVB2"
    private const val VERSION_V1: Byte = 1
    private const val VERSION_V2: Byte = 2
    private const val HEADER_SIZE_V1 = 25 // 4 magic + 1 ver + 4 iters + 16 salt
    private const val FIXED_HEADER_SIZE_V2 = 28 // 4 magic + 1 ver + 1 flags + 4 iters + 16 salt + 2 ctLen
    private const val KEY_FP_LEN = 8

    const val ZVB2_FLAG_PASSWORD: Int = 0x01
    const val ZVB2_FLAG_XWING_PQ: Int = 0x02

    const val DEFAULT_PBKDF2_ITERATIONS = 300_000
    private const val SALT_LEN = 16
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val CHUNK_SIZE = 256 * 1024
    private const val AES_GCM = "AES/GCM/NoPadding"

    private const val FRAME_MANIFEST: Byte = 0x01
    private const val FRAME_ENTRY_HEADER: Byte = 0x02
    private const val FRAME_ENTRY_CHUNK: Byte = 0x03
    private const val FRAME_EOF: Byte = 0x7F

    private const val LOCAL_XWING_SEED_FILE = "zver_xwing_identity_v1.seed"
    private val ZVB2_DOMAIN = "zver-zvb2-master:".toByteArray(Charsets.US_ASCII)

    private val secureRandom = SecureRandom()
    private val identityLock = Any()

    data class BackupExportResult(
        val fileCount: Int,
        val totalPlainBytes: Long,
        val archiveBytes: Long,
        val format: String = "ZVB1",
        val postQuantum: Boolean = false,
        val recipientFpHex: String? = null
    )

    data class BackupImportResult(
        val importedFilesCount: Int,
        val importedMetaCount: Int,
        val totalPlainBytes: Long,
        val skippedExpiredCount: Int,
        val format: String = "ZVB1",
        val postQuantum: Boolean = false
    )

    data class ZvbArchiveInfo(
        val format: String,
        val version: Int,
        val flags: Int,
        val hasPassword: Boolean,
        val postQuantum: Boolean,
        val iterations: Int,
        val xwingCtBytes: Int,
        val recipientFpHex: String?
    )

    fun getOrCreateLocalXWingKeyPair(context: Context): PostQuantumXWing.XWingKeyPair {
        synchronized(identityLock) {
            val file = File(context.noBackupFilesDir, LOCAL_XWING_SEED_FILE)
            if (file.exists() && file.length() == PostQuantumXWing.XWING_SK_SEED_BYTES.toLong()) {
                val seed = file.readBytes()
                try {
                    return PostQuantumXWing.generateKeyPair(seed)
                } finally {
                    Arrays.fill(seed, 0.toByte())
                }
            }
            val kp = PostQuantumXWing.generateKeyPair()
            try {
                writeSeedAtomically(context, file, kp.secretSeed)
                return kp
            } catch (_: Exception) {
                return kp
            }
        }
    }

    fun rotateLocalXWingKeyPair(context: Context): PostQuantumXWing.XWingKeyPair {
        synchronized(identityLock) {
            val file = File(context.noBackupFilesDir, LOCAL_XWING_SEED_FILE)
            if (file.exists()) {
                GhostCryptoVault.shredFile(file)
            }
            val kp = PostQuantumXWing.generateKeyPair()
            writeSeedAtomically(context, file, kp.secretSeed)
            return kp
        }
    }

    fun loadLocalXWingKeyPairIfExists(context: Context): PostQuantumXWing.XWingKeyPair? {
        synchronized(identityLock) {
            val file = File(context.noBackupFilesDir, LOCAL_XWING_SEED_FILE)
            if (!file.exists() || file.length() != PostQuantumXWing.XWING_SK_SEED_BYTES.toLong()) {
                return null
            }
            val seed = file.readBytes()
            return try {
                PostQuantumXWing.generateKeyPair(seed)
            } finally {
                Arrays.fill(seed, 0.toByte())
            }
        }
    }

    private fun writeSeedAtomically(context: Context, target: File, seed: ByteArray) {
        context.noBackupFilesDir.mkdirs()
        val tmp = File(context.noBackupFilesDir, "${target.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(seed)
            fos.flush()
            try {
                fos.fd.sync()
            } catch (_: Exception) {}
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            GhostCryptoVault.shredFile(tmp)
        }
    }

    fun inspectArchiveHeader(inStream: InputStream): ZvbArchiveInfo {
        val dis = DataInputStream(inStream)
        val magic = ByteArray(4)
        dis.readFully(magic)
        return when {
            magic.contentEquals(MAGIC_ZVB1) -> {
                val ver = dis.readByte().toInt()
                val iters = dis.readInt()
                val salt = ByteArray(SALT_LEN)
                dis.readFully(salt)
                ZvbArchiveInfo(
                    format = "ZVB1",
                    version = ver,
                    flags = ZVB2_FLAG_PASSWORD,
                    hasPassword = true,
                    postQuantum = false,
                    iterations = iters,
                    xwingCtBytes = 0,
                    recipientFpHex = null
                )
            }
            magic.contentEquals(MAGIC_ZVB2) -> {
                val ver = dis.readByte().toInt()
                val flags = dis.readByte().toInt() and 0xFF
                val iters = dis.readInt()
                val salt = ByteArray(SALT_LEN)
                dis.readFully(salt)
                val ctLen = dis.readUnsignedShort()
                val ct = ByteArray(ctLen)
                dis.readFully(ct)
                val keyFp = ByteArray(KEY_FP_LEN)
                dis.readFully(keyFp)
                val hasPq = (flags and ZVB2_FLAG_XWING_PQ) != 0
                ZvbArchiveInfo(
                    format = "ZVB2",
                    version = ver,
                    flags = flags,
                    hasPassword = (flags and ZVB2_FLAG_PASSWORD) != 0,
                    postQuantum = hasPq,
                    iterations = iters,
                    xwingCtBytes = ctLen,
                    recipientFpHex = if (hasPq) keyFp.joinToString("") { "%02x".format(it) } else null
                )
            }
            else -> throw IOException("Неверный формат файла: ожидается ZVB1 или ZVB2")
        }
    }

    private fun derivePbkdf2RawKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val raw = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return raw
    }

    private fun deriveZvb1Key(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val raw = derivePbkdf2RawKey(password, salt, iterations)
        return try {
            SecretKeySpec(raw, "AES")
        } finally {
            Arrays.fill(raw, 0.toByte())
        }
    }

    private fun deriveZvb2MasterKey(
        password: CharArray?,
        xwingSharedSecret: ByteArray?,
        salt: ByteArray,
        iterations: Int,
        flags: Int
    ): SecretKey {
        val hasPwd = (flags and ZVB2_FLAG_PASSWORD) != 0
        val hasPq = (flags and ZVB2_FLAG_XWING_PQ) != 0
        if (!hasPwd && !hasPq) {
            throw IOException("ZVB2 архив не содержит ни пароля, ни X-Wing ключа")
        }
        val pwdKek = if (hasPwd) {
            val p = password ?: throw IllegalArgumentException("Требуется мастер-пароль для этого .ZVB2")
            if (p.isEmpty()) throw IllegalArgumentException("Мастер-пароль не может быть пустым")
            derivePbkdf2RawKey(p, salt, iterations)
        } else {
            ByteArray(32)
        }
        val pqKek = if (hasPq) {
            val ss = xwingSharedSecret ?: throw IllegalArgumentException("Отсутствует общий секрет X-Wing")
            require(ss.size == PostQuantumXWing.XWING_SHARED_SECRET_BYTES)
            ss.copyOf()
        } else {
            ByteArray(32)
        }
        val input = ByteArray(ZVB2_DOMAIN.size + pqKek.size + pwdKek.size + salt.size)
        var off = 0
        System.arraycopy(ZVB2_DOMAIN, 0, input, off, ZVB2_DOMAIN.size); off += ZVB2_DOMAIN.size
        System.arraycopy(pqKek, 0, input, off, pqKek.size); off += pqKek.size
        System.arraycopy(pwdKek, 0, input, off, pwdKek.size); off += pwdKek.size
        System.arraycopy(salt, 0, input, off, salt.size)
        val masterRaw = PostQuantumXWing.sha3_256(input)
        return try {
            SecretKeySpec(masterRaw, "AES")
        } finally {
            Arrays.fill(pwdKek, 0.toByte())
            Arrays.fill(pqKek, 0.toByte())
            Arrays.fill(input, 0.toByte())
            Arrays.fill(masterRaw, 0.toByte())
        }
    }

    private fun buildFrameAad(headerBytes: ByteArray, frameType: Byte, frameSeq: Int): ByteArray {
        return ByteBuffer.allocate(headerBytes.size + 5)
            .put(headerBytes)
            .put(frameType)
            .putInt(frameSeq)
            .array()
    }

    private fun writeEncryptedFrame(
        dos: DataOutputStream,
        headerBytes: ByteArray,
        frameType: Byte,
        frameSeq: Int,
        key: SecretKey,
        plain: ByteArray,
        plainLen: Int = plain.size
    ): Int {
        val iv = ByteArray(GCM_IV_LEN)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(AES_GCM)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(buildFrameAad(headerBytes, frameType, frameSeq))
            val encrypted = cipher.doFinal(plain, 0, plainLen)
            dos.writeByte(frameType.toInt())
            dos.write(iv)
            dos.writeInt(encrypted.size)
            dos.write(encrypted)
            return 1 + GCM_IV_LEN + 4 + encrypted.size
        } finally {
            Arrays.fill(iv, 0.toByte())
        }
    }

    private data class DecryptedFrame(
        val frameType: Byte,
        val payload: ByteArray
    )

    private fun readDecryptedFrame(
        dis: DataInputStream,
        headerBytes: ByteArray,
        expectedSeq: Int,
        key: SecretKey
    ): DecryptedFrame {
        val frameType = dis.readByte()
        val iv = ByteArray(GCM_IV_LEN)
        dis.readFully(iv)
        val cipherLen = dis.readInt()
        if (cipherLen < 16 || cipherLen > CHUNK_SIZE + 64 * 1024) {
            throw IOException("Некорректный размер фрейма ZVB: $cipherLen")
        }
        val encrypted = ByteArray(cipherLen)
        dis.readFully(encrypted)
        val cipher = Cipher.getInstance(AES_GCM)
        return try {
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(buildFrameAad(headerBytes, frameType, expectedSeq))
            val plain = cipher.doFinal(encrypted)
            DecryptedFrame(frameType, plain)
        } catch (e: AEADBadTagException) {
            throw AEADBadTagException("Неверный мастер-пароль/ключ X-Wing или повреждён архив .ZVB").apply { initCause(e) }
        } finally {
            Arrays.fill(iv, 0.toByte())
            Arrays.fill(encrypted, 0.toByte())
        }
    }

    fun exportProfileBackup(
        context: Context,
        profile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile,
        masterPassword: CharArray? = null,
        outStream: OutputStream,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
        useZvb2: Boolean = ZverPrefs.isZvb2Enabled(context),
        recipientXWingPk: ByteArray? = null,
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): BackupExportResult {
        val hasPassword = masterPassword != null && masterPassword.isNotEmpty()
        val hasPq = recipientXWingPk != null
        if (!useZvb2 && !hasPassword) {
            throw IllegalArgumentException("Мастер-пароль не может быть пустым для ZVB1")
        }
        if (useZvb2 && !hasPassword && !hasPq) {
            throw IllegalArgumentException("Для ZVB2 задайте мастер-пароль и/или публичный ключ X-Wing")
        }

        val prevProfile = GhostCryptoVault.activeProfile
        GhostCryptoVault.activeProfile = profile
        try {
            val files = GhostCryptoVault.listVaultFiles(context, profile)
            val indexMap = VaultIndexEngine.loadIndex(context, profile)
            val salt = ByteArray(SALT_LEN)
            secureRandom.nextBytes(salt)

            val actualUseZvb2 = useZvb2 || hasPq
            val flags: Int
            val recipientFpHex: String?
            val headerBytes: ByteArray
            val backupKey: SecretKey

            if (!actualUseZvb2) {
                flags = ZVB2_FLAG_PASSWORD
                recipientFpHex = null
                backupKey = deriveZvb1Key(masterPassword!!, salt, iterations)
                headerBytes = ByteBuffer.allocate(HEADER_SIZE_V1)
                    .put(MAGIC_ZVB1)
                    .put(VERSION_V1)
                    .putInt(iterations)
                    .put(salt)
                    .array()
            } else {
                flags = (if (hasPassword) ZVB2_FLAG_PASSWORD else 0) or
                    (if (hasPq) ZVB2_FLAG_XWING_PQ else 0)
                var xwingCt = ByteArray(0)
                var xwingSs: ByteArray? = null
                val keyFp: ByteArray
                if (hasPq) {
                    val encap = PostQuantumXWing.encapsulate(recipientXWingPk!!)
                    xwingCt = encap.ciphertext
                    xwingSs = encap.sharedSecret
                    keyFp = PostQuantumXWing.fingerprintPkBytes(recipientXWingPk)
                    recipientFpHex = keyFp.joinToString("") { "%02x".format(it) }
                } else {
                    keyFp = ByteArray(KEY_FP_LEN)
                    recipientFpHex = null
                }
                backupKey = try {
                    deriveZvb2MasterKey(masterPassword, xwingSs, salt, iterations, flags)
                } finally {
                    xwingSs?.let { Arrays.fill(it, 0.toByte()) }
                }
                headerBytes = ByteBuffer.allocate(FIXED_HEADER_SIZE_V2 + xwingCt.size + KEY_FP_LEN)
                    .put(MAGIC_ZVB2)
                    .put(VERSION_V2)
                    .put(flags.toByte())
                    .putInt(iterations)
                    .put(salt)
                    .putShort(xwingCt.size.toShort())
                    .put(xwingCt)
                    .put(keyFp)
                    .array()
            }

            val dos = DataOutputStream(BufferedOutputStream(outStream, 64 * 1024))
            var writtenArchiveBytes = headerBytes.size.toLong()
            var totalPlainBytes = 0L
            var frameSeq = 0

            dos.write(headerBytes)

            val manifestJson = JSONObject().apply {
                put("schema", if (actualUseZvb2) "zver-backup-v2" else "zver-backup-v1")
                if (actualUseZvb2) {
                    put("kem", if (hasPq) "X-Wing(ML-KEM-768+X25519)" else "PBKDF2-SHA256")
                    put("flags", flags)
                    if (recipientFpHex != null) put("recipient_fp", recipientFpHex)
                }
                put("profile", profile.name)
                put("created_at_ms", System.currentTimeMillis())
                put("file_count", files.size)
                put("index_json", VaultIndexEngine.serializeIndexJson(indexMap))
            }.toString().toByteArray(Charsets.UTF_8)

            try {
                writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_MANIFEST, frameSeq++, backupKey, manifestJson)
            } finally {
                Arrays.fill(manifestJson, 0.toByte())
            }

            files.forEachIndexed { index, file ->
                onProgress?.invoke(index + 1, files.size)
                val isVideo = GhostCryptoVault.isVideoFile(file)

                if (GhostCryptoVault.isGcf3File(file)) {
                    val gcf3Header = GcfChunkedCodec.readGcf3Header(file)
                        ?: throw IOException("Повреждён GCF3: ${file.name}")
                    val resolvedKey = GhostCryptoVault.resolveAuthorizedSameProfileKeyForGcf2(context, file, profile)
                        ?: throw AEADBadTagException("Не найден ключ для ${file.name}")
                    val dek = GcfChunkedCodec.unwrapGcf3Dek(gcf3Header, resolvedKey)
                    val entryMetaBytes = JSONObject().apply {
                        put("name", file.name)
                        put("last_modified_ms", file.lastModified())
                        put("is_video", isVideo)
                        put("plain_size", gcf3Header.totalPlainSize)
                    }.toString().toByteArray(Charsets.UTF_8)
                    try {
                        writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_ENTRY_HEADER, frameSeq++, backupKey, entryMetaBytes)
                    } finally {
                        Arrays.fill(entryMetaBytes, 0.toByte())
                    }

                    RandomAccessFile(file, "r").use { raf ->
                        for (c in 0 until gcf3Header.chunkCount) {
                            val plainChunk = GcfChunkedCodec.decryptGcf3Chunk(raf, gcf3Header, c, dek)
                            try {
                                writtenArchiveBytes += writeEncryptedFrame(
                                    dos, headerBytes, FRAME_ENTRY_CHUNK, frameSeq++, backupKey, plainChunk, plainChunk.size
                                )
                                totalPlainBytes += plainChunk.size
                            } finally {
                                Arrays.fill(plainChunk, 0.toByte())
                            }
                        }
                    }
                } else if (GhostCryptoVault.isGcf2File(file)) {
                    val gcf2Header = GcfChunkedCodec.readHeader(file)
                        ?: throw IOException("Повреждён GCF2: ${file.name}")
                    val resolvedKey = GhostCryptoVault.resolveAuthorizedSameProfileKeyForGcf2(context, file, profile)
                        ?: throw AEADBadTagException("Не найден ключ для ${file.name}")
                    val entryMetaBytes = JSONObject().apply {
                        put("name", file.name)
                        put("last_modified_ms", file.lastModified())
                        put("is_video", isVideo)
                        put("plain_size", gcf2Header.totalPlainSize)
                    }.toString().toByteArray(Charsets.UTF_8)
                    try {
                        writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_ENTRY_HEADER, frameSeq++, backupKey, entryMetaBytes)
                    } finally {
                        Arrays.fill(entryMetaBytes, 0.toByte())
                    }

                    RandomAccessFile(file, "r").use { raf ->
                        for (c in 0 until gcf2Header.chunkCount) {
                            val plainChunk = GcfChunkedCodec.decryptChunk(raf, gcf2Header, c, resolvedKey)
                            try {
                                writtenArchiveBytes += writeEncryptedFrame(
                                    dos, headerBytes, FRAME_ENTRY_CHUNK, frameSeq++, backupKey, plainChunk, plainChunk.size
                                )
                                totalPlainBytes += plainChunk.size
                            } finally {
                                Arrays.fill(plainChunk, 0.toByte())
                            }
                        }
                    }
                } else {
                    val plain = GhostCryptoVault.decryptToRamAuthorized(context, file, profile)
                    try {
                        val entryMetaBytes = JSONObject().apply {
                            put("name", file.name)
                            put("last_modified_ms", file.lastModified())
                            put("is_video", isVideo)
                            put("plain_size", plain.size.toLong())
                        }.toString().toByteArray(Charsets.UTF_8)
                        try {
                            writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_ENTRY_HEADER, frameSeq++, backupKey, entryMetaBytes)
                        } finally {
                            Arrays.fill(entryMetaBytes, 0.toByte())
                        }

                        var off = 0
                        if (plain.isEmpty()) {
                            writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_ENTRY_CHUNK, frameSeq++, backupKey, ByteArray(0), 0)
                        } else {
                            val chunkBuf = ByteArray(CHUNK_SIZE)
                            try {
                                while (off < plain.size) {
                                    val len = minOf(CHUNK_SIZE, plain.size - off)
                                    System.arraycopy(plain, off, chunkBuf, 0, len)
                                    writtenArchiveBytes += writeEncryptedFrame(
                                        dos, headerBytes, FRAME_ENTRY_CHUNK, frameSeq++, backupKey, chunkBuf, len
                                    )
                                    off += len
                                    totalPlainBytes += len
                                }
                            } finally {
                                Arrays.fill(chunkBuf, 0.toByte())
                            }
                        }
                    } finally {
                        Arrays.fill(plain, 0.toByte())
                    }
                }
            }

            val eofBytes = (if (actualUseZvb2) "ZVB2_EOF" else "ZVB1_EOF").toByteArray(Charsets.UTF_8)
            writtenArchiveBytes += writeEncryptedFrame(dos, headerBytes, FRAME_EOF, frameSeq, backupKey, eofBytes)
            dos.flush()

            return BackupExportResult(
                fileCount = files.size,
                totalPlainBytes = totalPlainBytes,
                archiveBytes = writtenArchiveBytes,
                format = if (actualUseZvb2) "ZVB2" else "ZVB1",
                postQuantum = hasPq && actualUseZvb2,
                recipientFpHex = recipientFpHex
            )
        } finally {
            GhostCryptoVault.activeProfile = prevProfile
            masterPassword?.let { Arrays.fill(it, '\u0000') }
        }
    }

    fun importProfileBackup(
        context: Context,
        targetProfile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile,
        masterPassword: CharArray? = null,
        inStream: InputStream,
        xwingSecretSeed: ByteArray? = null,
        onProgress: ((current: Int, total: Int) -> Unit)? = null
    ): BackupImportResult {
        val dis = DataInputStream(BufferedInputStream(inStream, 64 * 1024))
        val magic = ByteArray(4)
        try {
            dis.readFully(magic)
        } catch (e: EOFException) {
            masterPassword?.let { Arrays.fill(it, '\u0000') }
            throw IOException("Файл бэкапа слишком мал или повреждён", e)
        }

        val format: String
        val postQuantum: Boolean
        val headerBytes: ByteArray
        val backupKey: SecretKey

        try {
            when {
                magic.contentEquals(MAGIC_ZVB1) -> {
                    format = "ZVB1"
                    postQuantum = false
                    val rest = ByteArray(HEADER_SIZE_V1 - 4)
                    try {
                        dis.readFully(rest)
                    } catch (e: EOFException) {
                        throw IOException("Файл бэкапа ZVB1 повреждён", e)
                    }
                    headerBytes = ByteBuffer.allocate(HEADER_SIZE_V1).put(magic).put(rest).array()
                    val bb = ByteBuffer.wrap(headerBytes).apply { position(4) }
                    val version = bb.get()
                    if (version != VERSION_V1) {
                        throw IOException("Неподдерживаемая версия бэкапа ZVB1: $version")
                    }
                    val iterations = bb.int
                    if (iterations < 1_000 || iterations > 5_000_000) {
                        throw IOException("Некорректное число итераций PBKDF2: $iterations")
                    }
                    val salt = ByteArray(SALT_LEN)
                    bb.get(salt)
                    val pwd = masterPassword ?: throw IllegalArgumentException("Мастер-пароль не может быть пустым")
                    if (pwd.isEmpty()) throw IllegalArgumentException("Мастер-пароль не может быть пустым")
                    backupKey = deriveZvb1Key(pwd, salt, iterations)
                }

                magic.contentEquals(MAGIC_ZVB2) -> {
                    format = "ZVB2"
                    val fixedRest = ByteArray(FIXED_HEADER_SIZE_V2 - 4)
                    try {
                        dis.readFully(fixedRest)
                    } catch (e: EOFException) {
                        throw IOException("Заголовок бэкапа ZVB2 повреждён", e)
                    }
                    val fixedBb = ByteBuffer.wrap(fixedRest)
                    val version = fixedBb.get()
                    if (version != VERSION_V2) {
                        throw IOException("Неподдерживаемая версия бэкапа ZVB2: $version")
                    }
                    val flags = fixedBb.get().toInt() and 0xFF
                    if (flags == 0 || (flags and (ZVB2_FLAG_PASSWORD or ZVB2_FLAG_XWING_PQ).inv()) != 0) {
                        throw IOException("Некорректные флаги ZVB2: 0x${flags.toString(16)}")
                    }
                    val hasPwd = (flags and ZVB2_FLAG_PASSWORD) != 0
                    val hasPq = (flags and ZVB2_FLAG_XWING_PQ) != 0
                    postQuantum = hasPq

                    val iterations = fixedBb.int
                    if (hasPwd && (iterations < 1_000 || iterations > 5_000_000)) {
                        throw IOException("Некорректное число итераций PBKDF2: $iterations")
                    }
                    val salt = ByteArray(SALT_LEN)
                    fixedBb.get(salt)
                    val ctLen = fixedBb.short.toInt() and 0xFFFF
                    if (hasPq && ctLen != PostQuantumXWing.XWING_CT_BYTES) {
                        throw IOException("Неверная длина шифротекста X-Wing в ZVB2: $ctLen")
                    }
                    if (!hasPq && ctLen != 0) {
                        throw IOException("Лишний X-Wing блок при выключенном PQ-флаге: $ctLen")
                    }

                    val xwingCt = ByteArray(ctLen)
                    val keyFp = ByteArray(KEY_FP_LEN)
                    try {
                        dis.readFully(xwingCt)
                        dis.readFully(keyFp)
                    } catch (e: EOFException) {
                        throw IOException("Тело заголовка ZVB2 обрезано", e)
                    }

                    headerBytes = ByteBuffer.allocate(FIXED_HEADER_SIZE_V2 + ctLen + KEY_FP_LEN)
                        .put(magic)
                        .put(fixedRest)
                        .put(xwingCt)
                        .put(keyFp)
                        .array()

                    var xwingSs: ByteArray? = null
                    if (hasPq) {
                        var seedToUse: ByteArray? = xwingSecretSeed?.copyOf()
                        var zeroSeedAfter = true
                        if (seedToUse == null) {
                            val local = loadLocalXWingKeyPairIfExists(context)
                            if (local != null) {
                                seedToUse = local.secretSeed
                                zeroSeedAfter = true
                            }
                        }
                        if (seedToUse == null) {
                            val fpHex = keyFp.joinToString("") { "%02x".format(it) }
                            throw IllegalStateException(
                                "Архив защищён X-Wing (fp=$fpHex). Вставь секретный ключ ZVER-XWING-SK1."
                            )
                        }
                        xwingSs = try {
                            PostQuantumXWing.decapsulate(xwingCt, seedToUse)
                        } finally {
                            if (zeroSeedAfter) Arrays.fill(seedToUse, 0.toByte())
                        }
                    }

                    backupKey = try {
                        deriveZvb2MasterKey(masterPassword, xwingSs, salt, iterations, flags)
                    } finally {
                        xwingSs?.let { Arrays.fill(it, 0.toByte()) }
                    }
                }

                else -> throw IOException("Неверный формат файла: ожидается ZVB1 или ZVB2")
            }
        } finally {
            masterPassword?.let { Arrays.fill(it, '\u0000') }
        }

        val prevProfile = GhostCryptoVault.activeProfile
        GhostCryptoVault.activeProfile = targetProfile
        try {
            var frameSeq = 0
            val manifestFrame = readDecryptedFrame(dis, headerBytes, frameSeq++, backupKey)
            if (manifestFrame.frameType != FRAME_MANIFEST) {
                throw IOException("Отсутствует манифест $format")
            }
            val manifestJson = try {
                JSONObject(String(manifestFrame.payload, Charsets.UTF_8))
            } finally {
                Arrays.fill(manifestFrame.payload, 0.toByte())
            }

            val fileCount = manifestJson.optInt("file_count", 0)
            val archivedIndex = try {
                val idxJson = manifestJson.optString("index_json", "")
                if (idxJson.isNotEmpty()) VaultIndexEngine.parseIndexJson(idxJson) else emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }

            val targetDir = targetProfile.getDirectory(context)
            val mergedIndex = VaultIndexEngine.loadIndex(context, targetProfile).toMutableMap()
            val nowMs = System.currentTimeMillis()

            var importedFiles = 0
            var importedMeta = 0
            var skippedExpired = 0
            var totalPlainBytes = 0L

            var currentEntry: JSONObject? = null
            var stageTempFile: File? = null
            var stageOut: FileOutputStream? = null
            var smallBuffer: ByteArrayOutputStream? = null

            fun finalizeCurrentEntry() {
                val entry = currentEntry ?: return
                val origName = entry.optString("name", "restored_${System.currentTimeMillis()}.gcf")
                val isVideo = entry.optBoolean("is_video", false)
                val lastMod = entry.optLong("last_modified_ms", nowMs)

                val meta = archivedIndex[origName]
                if (meta != null && meta.isExpired(nowMs)) {
                    stageOut?.close()
                    stageTempFile?.let { GhostCryptoVault.shredFile(it) }
                    stageOut = null
                    stageTempFile = null
                    smallBuffer = null
                    currentEntry = null
                    skippedExpired++
                    return
                }

                var finalName = origName
                if (!finalName.endsWith(".gcf")) finalName = "$finalName.gcf"
                var destFile = File(targetDir, finalName)
                if (destFile.exists()) {
                    val base = finalName.removeSuffix(".gcf")
                    finalName = "${base}_imp_${UUID.randomUUID().toString().take(4)}.gcf"
                    destFile = File(targetDir, finalName)
                }

                val targetKey = GhostCryptoVault.getActiveVaultKey(context)
                val preferGcf3 = ZverPrefs.isGcf3EnvelopeEnabled(context)
                if (stageTempFile != null) {
                    stageOut?.flush()
                    stageOut?.fd?.sync()
                    stageOut?.close()
                    stageOut = null
                    val tmp = stageTempFile!!
                    stageTempFile = null
                    StorageBudget.requireSpaceForOperation(context, tmp.length() + 4096L, "импорт .ZVB")
                    try {
                        if (preferGcf3) {
                            GcfChunkedCodec.encryptFileAtomicallyGcf3(tmp, destFile, targetKey)
                        } else {
                            GcfChunkedCodec.encryptFileAtomically(tmp, destFile, targetKey)
                        }
                    } finally {
                        GhostCryptoVault.shredFile(tmp)
                    }
                } else {
                    val plain = smallBuffer?.toByteArray() ?: ByteArray(0)
                    smallBuffer = null
                    StorageBudget.requireSpaceForOperation(context, plain.size.toLong() + 4096L, "импорт .ZVB")
                    try {
                        if (preferGcf3) {
                            GcfChunkedCodec.encryptBytesAtomicallyGcf3(plain, destFile, targetKey)
                        } else if (isVideo || plain.size > 1024 * 1024) {
                            GcfChunkedCodec.encryptBytesAtomically(plain, destFile, targetKey)
                        } else {
                            val tempOut = File(targetDir, "$finalName.tmp")
                            val iv = ByteArray(12)
                            secureRandom.nextBytes(iv)
                            val cipher = Cipher.getInstance(AES_GCM)
                            cipher.init(Cipher.ENCRYPT_MODE, targetKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                            try {
                                FileOutputStream(tempOut).use { fos ->
                                    fos.write(byteArrayOf(0x47, 0x43, 0x46, 0x31))
                                    fos.write(iv)
                                    javax.crypto.CipherOutputStream(fos, cipher).use { cos ->
                                        cos.write(plain)
                                        cos.flush()
                                    }
                                }
                                if (!tempOut.renameTo(destFile)) {
                                    tempOut.copyTo(destFile, overwrite = true)
                                    GhostCryptoVault.shredFile(tempOut)
                                }
                            } finally {
                                Arrays.fill(iv, 0.toByte())
                            }
                        }
                    } finally {
                        Arrays.fill(plain, 0.toByte())
                    }
                }

                try {
                    destFile.setLastModified(lastMod)
                } catch (_: Exception) {}

                if (meta != null) {
                    mergedIndex[finalName] = meta.copy(fileName = finalName)
                    importedMeta++
                }
                importedFiles++
                onProgress?.invoke(importedFiles, maxOf(importedFiles, fileCount))
                currentEntry = null
            }

            try {
                while (true) {
                    val frame = readDecryptedFrame(dis, headerBytes, frameSeq++, backupKey)
                    when (frame.frameType) {
                        FRAME_ENTRY_HEADER -> {
                            finalizeCurrentEntry()
                            val json = try {
                                JSONObject(String(frame.payload, Charsets.UTF_8))
                            } finally {
                                Arrays.fill(frame.payload, 0.toByte())
                            }
                            currentEntry = json
                            val isVideo = json.optBoolean("is_video", false)
                            val plainSize = json.optLong("plain_size", 0L)
                            if (isVideo || plainSize > 1024L * 1024L) {
                                val stageDir = GhostCryptoVault.getVideoStageDir(context)
                                val tmp = File(stageDir, "zvb_imp_${UUID.randomUUID().toString().take(8)}.tmp")
                                stageTempFile = tmp
                                stageOut = FileOutputStream(tmp)
                            } else {
                                smallBuffer = ByteArrayOutputStream(plainSize.coerceIn(0L, (2 * 1024 * 1024).toLong()).toInt())
                            }
                        }
                        FRAME_ENTRY_CHUNK -> {
                            if (currentEntry == null) {
                                Arrays.fill(frame.payload, 0.toByte())
                                throw IOException("Повреждена последовательность фреймов $format")
                            }
                            try {
                                stageOut?.write(frame.payload)
                                smallBuffer?.write(frame.payload)
                                totalPlainBytes += frame.payload.size
                            } finally {
                                Arrays.fill(frame.payload, 0.toByte())
                            }
                        }
                        FRAME_EOF -> {
                            Arrays.fill(frame.payload, 0.toByte())
                            finalizeCurrentEntry()
                            break
                        }
                        else -> {
                            Arrays.fill(frame.payload, 0.toByte())
                            throw IOException("Неизвестный тип фрейма $format: ${frame.frameType}")
                        }
                    }
                }
            } catch (e: Exception) {
                try { stageOut?.close() } catch (_: Exception) {}
                stageTempFile?.let { GhostCryptoVault.shredFile(it) }
                throw e
            }

            if (mergedIndex.isNotEmpty()) {
                VaultIndexEngine.saveIndex(context, targetProfile, mergedIndex)
            }

            return BackupImportResult(
                importedFilesCount = importedFiles,
                importedMetaCount = importedMeta,
                totalPlainBytes = totalPlainBytes,
                skippedExpiredCount = skippedExpired,
                format = format,
                postQuantum = postQuantum
            )
        } finally {
            GhostCryptoVault.activeProfile = prevProfile
        }
    }
}
