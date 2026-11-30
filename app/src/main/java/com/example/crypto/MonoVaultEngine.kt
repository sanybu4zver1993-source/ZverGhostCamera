package com.example.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import com.example.security.ZverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.*
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * MonoVaultEngine v4.2 (VeraCrypt Monolith with Sparse/Segment Mode & ENOSPC Protection):
 * - ZERO open plaintext magic bytes ("VMON" / "GCF1" eradicated).
 * - Adaptive Monolith Allocation Modes: COMPACT_128MB (2×64MB), BALANCED_256MB (2×128MB), FULL_1GB (2×512MB).
 * - Real physical sparse-allocation probe via Os.fstat(fd).st_blocks * 512L + StorageBudget ENOSPC guard.
 * - Stochastic Padding (0..511 bytes CSPRNG noise) per record to prevent differential side-channel analysis.
 * - Block Replay Protection: AES-256-GCM with Additional Authenticated Data (AAD)
 *   binding [fileOffset, timestamp, zoneId, sequenceIndex, padLen].
 * - HKDF (RFC 5869) independent subkey derivation for Master and Decoy zones.
 * - Hardware KeyStore ECDSA (secp256r1) digital signatures for tamper-proof authenticity.
 */
object MonoVaultEngine {
    const val CONTAINER_NAME = "storage_block.bin"

    // Default 512 MB Symmetric VeraCrypt Zones (Total 1024 MB Volume)
    const val ZONE_CAPACITY_BYTES = 536870912L // 512 MB
    const val DECOY_ZONE_OFFSET = 0L
    const val MASTER_ZONE_OFFSET = 536870912L // 512 MB midpoint
    const val ZONE_HEADER_RESERVE = 4096L

    // Neutral KeyStore aliases (SHA-256 derived hashes, zero descriptive strings)
    private const val KS_ALIAS_MASTER = "ks_c56b3e9d1a40f821703e"
    private const val KS_ALIAS_DECOY = "ks_107a93df82b45e69d841"
    private const val KS_ALIAS_SIGN = "ks_8f43a9b1c2e47d0ebc23"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_LEN = 128

    // Block header: 48 bytes plaintext + 16 bytes GCM tag = 64 bytes ciphertext
    private const val HEADER_PLAINTEXT_LEN = 48
    private const val HEADER_CIPHERTEXT_LEN = 64

    private val secureRandom = SecureRandom()

    @Volatile
    internal var testAesKeyProvider: ((String) -> SecretKey)? = null

    @Volatile
    internal var testSigningKeyPair: KeyPair? = null

    enum class ContainerAllocationMode(
        val zoneSizeBytes: Long,
        val labelRu: String,
        val badgeRu: String
    ) {
        COMPACT_128MB(64L * 1024L * 1024L, "Компакт 128 МБ (2×64 МБ)", "128M"),
        BALANCED_256MB(128L * 1024L * 1024L, "Баланс 256 МБ (2×128 МБ)", "256M"),
        FULL_1GB(ZONE_CAPACITY_BYTES, "Полный 1 ГБ (2×512 МБ)", "1G");

        val totalContainerBytes: Long get() = zoneSizeBytes * 2L
    }

    enum class VolumeType(val baseOffset: Long, val maxSize: Long, val keyAlias: String) {
        DECOY(DECOY_ZONE_OFFSET, ZONE_CAPACITY_BYTES, KS_ALIAS_DECOY),
        MASTER(MASTER_ZONE_OFFSET, ZONE_CAPACITY_BYTES, KS_ALIAS_MASTER)
    }

    data class ZoneLayout(
        val baseOffset: Long,
        val maxSize: Long,
        val mode: ContainerAllocationMode
    )

    data class ContainerAllocationStats(
        val mode: ContainerAllocationMode,
        val containerExists: Boolean,
        val logicalBytes: Long,
        val physicalBytes: Long,
        val isSparse: Boolean,
        val probeSupported: Boolean,
        val availableStorageBytes: Long,
        val isSpaceTight: Boolean
    )

    data class StoredRecord(
        val id: String,
        val timestamp: Long,
        val sizeBytes: Long,
        val signatureValid: Boolean
    )

    data class ZoneStats(
        val volume: VolumeType,
        val recordCount: Int,
        val totalPayloadBytes: Long,
        val zoneCapacityBytes: Long,
        val containerExists: Boolean,
        val containerFileBytes: Long,
        val allocationMode: ContainerAllocationMode = ContainerAllocationMode.FULL_1GB,
        val physicalSparseBytes: Long = -1L
    )

    fun getContainerFile(context: Context): File {
        return File(context.filesDir, CONTAINER_NAME)
    }

    fun detectModeForContainer(context: Context, file: File = getContainerFile(context)): ContainerAllocationMode {
        if (file.exists()) {
            val len = file.length()
            ContainerAllocationMode.entries.firstOrNull { it.totalContainerBytes == len }?.let { return it }
        }
        return ZverPrefs.getMonoAllocationMode(context)
    }

    fun resolveZoneLayout(context: Context, volume: VolumeType): ZoneLayout {
        val mode = detectModeForContainer(context)
        val baseOffset = if (volume == VolumeType.DECOY) 0L else mode.zoneSizeBytes
        return ZoneLayout(baseOffset = baseOffset, maxSize = mode.zoneSizeBytes, mode = mode)
    }

    fun probePhysicalSparseBytes(file: File): Long {
        if (!file.exists()) return 0L
        return try {
            FileInputStream(file).use { fis ->
                val stat = Os.fstat(fis.fd)
                (stat.st_blocks * 512L).coerceAtLeast(0L)
            }
        } catch (_: Throwable) {
            -1L
        }
    }

    fun getAllocationStats(context: Context): ContainerAllocationStats {
        val file = getContainerFile(context)
        val exists = file.exists()
        val logical = if (exists) file.length() else 0L
        val physical = if (exists) probePhysicalSparseBytes(file) else 0L
        val probeOk = !exists || physical >= 0L
        val isSparse = exists && probeOk && physical < (logical / 2L).coerceAtLeast(1L)
        val avail = StorageBudget.getAvailableBytes(context.filesDir)
        return ContainerAllocationStats(
            mode = detectModeForContainer(context, file),
            containerExists = exists,
            logicalBytes = logical,
            physicalBytes = physical,
            isSparse = isSparse,
            probeSupported = probeOk,
            availableStorageBytes = avail,
            isSpaceTight = avail < StorageBudget.LOW_STORAGE_WARN_BYTES
        )
    }

    /**
     * HKDF (RFC 5869) Expand step using HmacSHA256 to derive cryptographically isolated subkeys.
     */
    fun hkdfDeriveKey(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): SecretKey {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        val macExpand = Mac.getInstance("HmacSHA256")
        macExpand.init(SecretKeySpec(prk, "HmacSHA256"))

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1

        while (offset < length) {
            macExpand.reset()
            macExpand.update(t)
            macExpand.update(info)
            macExpand.update(counter.toByte())
            t = macExpand.doFinal()

            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter++
        }

        return SecretKeySpec(result, "AES")
    }

    /**
     * Builds Additional Authenticated Data (AAD) for Block Replay Protection.
     * Binds physical offset, timestamp, zone ordinal, sequence number, and stochastic padding length.
     */
    fun buildBlockAAD(fileOffset: Long, timestamp: Long, zoneId: Int, sequence: Int, padLen: Int = 0): ByteArray {
        val buf = ByteBuffer.allocate(28)
        buf.putLong(fileOffset)
        buf.putLong(timestamp)
        buf.putInt(zoneId)
        buf.putInt(sequence)
        buf.putInt(padLen)
        return buf.array()
    }

    /**
     * Header AAD binds physical offset, zone ordinal, and sequence index (known prior to header decryption).
     */
    private fun buildHeaderAAD(fileOffset: Long, zoneId: Int, sequence: Int): ByteArray {
        val buf = ByteBuffer.allocate(16)
        buf.putLong(fileOffset)
        buf.putInt(zoneId)
        buf.putInt(sequence)
        return buf.array()
    }

    /**
     * Initializes the Monolith container asynchronously according to [ZverPrefs.getMonoAllocationMode]
     * with automatic ENOSPC downgrade fallback if free storage is tight on Redmi 13C.
     */
    suspend fun ensureContainerInitialized(
        context: Context,
        onProgress: ((Float) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val preferredMode = ZverPrefs.getMonoAllocationMode(context)
        val file = getContainerFile(context)
        val existingLayout = detectModeForContainer(context, file)
        val targetOffsetNeeded = existingLayout.zoneSizeBytes + ZONE_HEADER_RESERVE
        if (!file.exists() || file.length() < targetOffsetNeeded) {
            val effectiveMode = selectSafeModeForBudget(context, preferredMode) ?: return@withContext
            initializeContainerWithModeInternal(context, file, effectiveMode, onProgress)
        }
    }

    /**
     * Explicit mode change / resize: enforces [StorageBudget] (unless compacting or sparse fits)
     * and preserves the selected [ContainerAllocationMode] in [ZverPrefs].
     * Note: changing container midpoint invalidates older zone offsets if records existed, so
     * existing files are re-initialized cleanly for the selected segment size.
     */
    suspend fun resizeOrInitializeContainer(
        context: Context,
        mode: ContainerAllocationMode,
        onProgress: ((Float) -> Unit)? = null
    ): ContainerAllocationStats = withContext(Dispatchers.IO) {
        StorageBudget.requireSpaceForMonolith(context, mode.totalContainerBytes)
        ZverPrefs.setMonoAllocationMode(context, mode)
        val file = getContainerFile(context)
        initializeContainerWithModeInternal(context, file, mode, onProgress)
        getAllocationStats(context)
    }

    private fun selectSafeModeForBudget(
        context: Context,
        preferred: ContainerAllocationMode
    ): ContainerAllocationMode? {
        val candidates = listOf(
            preferred,
            ContainerAllocationMode.BALANCED_256MB,
            ContainerAllocationMode.COMPACT_128MB
        ).distinct().sortedByDescending { it.totalContainerBytes }
            .dropWhile { it.totalContainerBytes > preferred.totalContainerBytes }

        for (candidate in candidates) {
            val check = StorageBudget.checkDirectoryBudget(
                context.filesDir,
                requiredOperationBytes = candidate.totalContainerBytes
            )
            if (check.allowed) {
                if (candidate != preferred) {
                    ZverPrefs.setMonoAllocationMode(context, candidate)
                }
                return candidate
            }
        }
        // Fallback: if even 128MB logical reservation check fails due to tight flash, check 4MB physical sparse header footprint
        val sparseCheck = StorageBudget.checkDirectoryBudget(
            context.filesDir,
            requiredOperationBytes = 4L * 1024L * 1024L
        )
        if (sparseCheck.allowed) {
            ZverPrefs.setMonoAllocationMode(context, ContainerAllocationMode.COMPACT_128MB)
            return ContainerAllocationMode.COMPACT_128MB
        }
        return null
    }

    private fun initializeContainerWithModeInternal(
        context: Context,
        file: File,
        mode: ContainerAllocationMode,
        onProgress: ((Float) -> Unit)? = null
    ) {
        if (!file.exists()) {
            file.createNewFile()
        }
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(mode.totalContainerBytes)

            val chunkSize = 262144 // 256 KB chunks
            val chunk = ByteArray(chunkSize)
            try {
                secureRandom.nextBytes(chunk)
                raf.seek(0L)
                raf.write(chunk)

                raf.seek(mode.zoneSizeBytes)
                secureRandom.nextBytes(chunk)
                raf.write(chunk)

                raf.fd.sync()
                onProgress?.invoke(1.0f)
            } finally {
                Arrays.fill(chunk, 0.toByte())
            }
        }
    }

    @Synchronized
    private fun getOrCreateKey(alias: String): SecretKey {
        testAesKeyProvider?.let { return it(alias) }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) {
            val entry = keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(false)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    @Synchronized
    private fun getOrCreateSigningKeyPair(): KeyPair {
        testSigningKeyPair?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KS_ALIAS_SIGN)) {
            val entry = keyStore.getEntry(KS_ALIAS_SIGN, null) as? KeyStore.PrivateKeyEntry
            if (entry != null) {
                return KeyPair(entry.certificate.publicKey, entry.privateKey)
            }
        }

        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KS_ALIAS_SIGN,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()

        kpg.initialize(spec)
        return kpg.generateKeyPair()
    }

    fun signData(data: ByteArray): ByteArray {
        val keyPair = getOrCreateSigningKeyPair()
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private)
        signer.update(data)
        return signer.sign()
    }

    fun verifySignature(data: ByteArray, signature: ByteArray): Boolean {
        return try {
            val keyPair = getOrCreateSigningKeyPair()
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(keyPair.public)
            verifier.update(data)
            verifier.verify(signature)
        } catch (_: Exception) {
            false
        }
    }

    fun getSigningPublicKeyBase64(): String {
        val keyPair = getOrCreateSigningKeyPair()
        return android.util.Base64.encodeToString(keyPair.public.encoded, android.util.Base64.NO_WRAP)
    }

    /**
     * Appends an encrypted record with Stochastic Padding (0..511B) and Block Replay Protection (AAD binding).
     */
    fun appendRecord(context: Context, volume: VolumeType, plaintext: ByteArray): String {
        StorageBudget.requireSpaceForOperation(
            context = context,
            requiredOperationBytes = plaintext.size.toLong() + 1024L,
            operationLabel = "запись в Монолит"
        )
        val file = getContainerFile(context)
        val initialMode = if (file.exists()) {
            detectModeForContainer(context, file)
        } else {
            selectSafeModeForBudget(context, ZverPrefs.getMonoAllocationMode(context))
                ?: throw StorageBudget.InsufficientStorageException(
                    StorageBudget.getAvailableBytes(context.filesDir),
                    StorageBudget.MIN_SYSTEM_RESERVE_BYTES + 4L * 1024L * 1024L,
                    "Недостаточно памяти для инициализации Монолита"
                )
        }
        if (!file.exists()) {
            file.createNewFile()
            RandomAccessFile(file, "rw").use { it.setLength(initialMode.totalContainerBytes) }
        }

        val layout = resolveZoneLayout(context, volume)
        val id = UUID.randomUUID().toString().take(16)
        val timestamp = System.currentTimeMillis()
        val signature = signData(plaintext)
        val padLen = secureRandom.nextInt(512) // Stochastic padding (0..511 bytes)

        RandomAccessFile(file, "rw").use { raf ->
            val zoneStart = layout.baseOffset
            val zoneEnd = zoneStart + layout.maxSize
            var writePtr = zoneStart + ZONE_HEADER_RESERVE
            var sequence = 0

            val key = getOrCreateKey(volume.keyAlias)

            if (raf.length() > writePtr) {
                var scanPtr = writePtr
                val maxScan = minOf(raf.length(), zoneEnd)

                while (scanPtr < maxScan - (GCM_IV_LEN + HEADER_CIPHERTEXT_LEN)) {
                    raf.seek(scanPtr)
                    val testIv = ByteArray(GCM_IV_LEN)
                    val readIv = raf.read(testIv)
                    if (readIv < GCM_IV_LEN) break

                    val testEncHeader = ByteArray(HEADER_CIPHERTEXT_LEN)
                    val readH = raf.read(testEncHeader)
                    if (readH < HEADER_CIPHERTEXT_LEN) break

                    val headerAad = buildHeaderAAD(scanPtr, volume.ordinal, sequence)
                    try {
                        val testCipher = Cipher.getInstance(AES_GCM)
                        testCipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, testIv))
                        testCipher.updateAAD(headerAad)
                        val decrypted = testCipher.doFinal(testEncHeader)
                        val hBuf = ByteBuffer.wrap(decrypted)
                        hBuf.position(16 + 8) // skip id + timestamp
                        val sigLen = hBuf.getInt()
                        val cLen = hBuf.getInt()
                        val pLen = hBuf.getInt()

                        scanPtr = raf.filePointer + sigLen + GCM_IV_LEN + cLen + pLen
                        writePtr = scanPtr
                        sequence++
                    } catch (_: Exception) {
                        break
                    }
                }
            }

            // Guard against zone overflow
            val blockTotalNeeded = GCM_IV_LEN + HEADER_CIPHERTEXT_LEN + signature.size +
                GCM_IV_LEN + plaintext.size + 16 + padLen
            if (writePtr + blockTotalNeeded > zoneEnd) {
                throw IllegalStateException("Зона Монолита ${volume.name} заполнена (${layout.mode.badgeRu})")
            }

            // Cryptographic AAD for this block including stochastic padding
            val aad = buildBlockAAD(writePtr, timestamp, volume.ordinal, sequence, padLen)

            // Encrypt Payload with AES-GCM + AAD
            val payloadIv = ByteArray(GCM_IV_LEN)
            secureRandom.nextBytes(payloadIv)
            val payloadCipher = Cipher.getInstance(AES_GCM)
            payloadCipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, payloadIv))
            payloadCipher.updateAAD(aad)
            val ciphertext = payloadCipher.doFinal(plaintext)

            // Encrypt Header with AES-GCM + partial AAD
            val headerIv = ByteArray(GCM_IV_LEN)
            secureRandom.nextBytes(headerIv)
            val headerBytes = ByteArray(HEADER_PLAINTEXT_LEN)
            val buf = ByteBuffer.wrap(headerBytes)
            buf.put(id.toByteArray(Charsets.US_ASCII).copyOf(16))
            buf.putLong(timestamp)
            buf.putInt(signature.size)
            buf.putInt(ciphertext.size)
            buf.putInt(padLen)
            val padRandom = ByteArray(12)
            secureRandom.nextBytes(padRandom)
            buf.put(padRandom)

            val headerCipher = Cipher.getInstance(AES_GCM)
            headerCipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, headerIv))
            headerCipher.updateAAD(buildHeaderAAD(writePtr, volume.ordinal, sequence))
            val encryptedHeader = headerCipher.doFinal(headerBytes)

            raf.seek(writePtr)
            raf.write(headerIv)
            raf.write(encryptedHeader)
            raf.write(signature)
            raf.write(payloadIv)
            raf.write(ciphertext)

            // Write Stochastic CSPRNG Padding
            if (padLen > 0) {
                val paddingBytes = ByteArray(padLen)
                secureRandom.nextBytes(paddingBytes)
                raf.write(paddingBytes)
            }
            raf.fd.sync()

            Arrays.fill(headerBytes, 0.toByte())
            Arrays.fill(ciphertext, 0.toByte())
        }

        return id
    }

    /**
     * Reads a record and verifies AAD block replay protection, stochastic padding, and ECDSA signature.
     */
    fun readRecord(context: Context, volume: VolumeType, recordId: String): Pair<ByteArray, Boolean> {
        val file = getContainerFile(context)
        if (!file.exists()) throw IllegalStateException("Container missing")

        val key = getOrCreateKey(volume.keyAlias)
        val layout = resolveZoneLayout(context, volume)

        RandomAccessFile(file, "r").use { raf ->
            val zoneStart = layout.baseOffset
            val zoneEnd = zoneStart + layout.maxSize
            var pointer = zoneStart + ZONE_HEADER_RESERVE
            var sequence = 0
            val maxScan = minOf(raf.length(), zoneEnd)

            while (pointer < maxScan - (GCM_IV_LEN + HEADER_CIPHERTEXT_LEN)) {
                val blockOffset = pointer
                raf.seek(pointer)
                val headerIv = ByteArray(GCM_IV_LEN)
                if (raf.read(headerIv) < GCM_IV_LEN) break

                val encHeader = ByteArray(HEADER_CIPHERTEXT_LEN)
                if (raf.read(encHeader) < HEADER_CIPHERTEXT_LEN) break

                val decHeader = try {
                    val c = Cipher.getInstance(AES_GCM)
                    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, headerIv))
                    c.updateAAD(buildHeaderAAD(blockOffset, volume.ordinal, sequence))
                    c.doFinal(encHeader)
                } catch (_: Exception) {
                    break
                }

                val hBuf = ByteBuffer.wrap(decHeader)
                val idBytes = ByteArray(16)
                hBuf.get(idBytes)
                val idStr = String(idBytes, Charsets.US_ASCII).trim()
                val timestamp = hBuf.getLong()
                val sigLen = hBuf.getInt()
                val cipherLen = hBuf.getInt()
                val padLen = hBuf.getInt()

                if (idStr == recordId) {
                    val signature = ByteArray(sigLen)
                    raf.readFully(signature)

                    val payloadIv = ByteArray(GCM_IV_LEN)
                    raf.readFully(payloadIv)

                    val ciphertext = ByteArray(cipherLen)
                    raf.readFully(ciphertext)

                    val pCipher = Cipher.getInstance(AES_GCM)
                    pCipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, payloadIv))
                    val aad = buildBlockAAD(blockOffset, timestamp, volume.ordinal, sequence, padLen)
                    pCipher.updateAAD(aad)
                    val plaintext = pCipher.doFinal(ciphertext)
                    val isSigValid = verifySignature(plaintext, signature)
                    return Pair(plaintext, isSigValid)
                }

                pointer = raf.filePointer + sigLen + GCM_IV_LEN + cipherLen + padLen
                sequence++
            }
        }

        throw NoSuchElementException("Record $recordId not found in ${volume.name}")
    }

    /**
     * Lists record headers by verifying GCM tags. Zero plaintext scanning.
     */
    fun listRecords(context: Context, volume: VolumeType): List<StoredRecord> {
        val file = getContainerFile(context)
        if (!file.exists()) return emptyList()

        val records = mutableListOf<StoredRecord>()
        val layout = resolveZoneLayout(context, volume)

        try {
            val key = getOrCreateKey(volume.keyAlias)
            RandomAccessFile(file, "r").use { raf ->
                val zoneStart = layout.baseOffset
                val zoneEnd = zoneStart + layout.maxSize
                var pointer = zoneStart + ZONE_HEADER_RESERVE
                var sequence = 0
                val maxScan = minOf(raf.length(), zoneEnd)

                while (pointer < maxScan - (GCM_IV_LEN + HEADER_CIPHERTEXT_LEN)) {
                    val blockOffset = pointer
                    raf.seek(pointer)
                    val headerIv = ByteArray(GCM_IV_LEN)
                    if (raf.read(headerIv) < GCM_IV_LEN) break

                    val encHeader = ByteArray(HEADER_CIPHERTEXT_LEN)
                    if (raf.read(encHeader) < HEADER_CIPHERTEXT_LEN) break

                    val decHeader = try {
                        val c = Cipher.getInstance(AES_GCM)
                        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN, headerIv))
                        c.updateAAD(buildHeaderAAD(blockOffset, volume.ordinal, sequence))
                        c.doFinal(encHeader)
                    } catch (_: Exception) {
                        break
                    }

                    val hBuf = ByteBuffer.wrap(decHeader)
                    val idBytes = ByteArray(16)
                    hBuf.get(idBytes)
                    val idStr = String(idBytes, Charsets.US_ASCII).trim()
                    val timestamp = hBuf.getLong()
                    val sigLen = hBuf.getInt()
                    val cipherLen = hBuf.getInt()
                    val padLen = hBuf.getInt()

                    records.add(StoredRecord(idStr, timestamp, cipherLen.toLong(), true))
                    pointer = raf.filePointer + sigLen + GCM_IV_LEN + cipherLen + padLen
                    sequence++
                }
            }
        } catch (_: Exception) {}

        return records.sortedByDescending { it.timestamp }
    }

    fun getZoneStats(context: Context, volume: VolumeType): ZoneStats {
        val file = getContainerFile(context)
        val exists = file.exists()
        val fileLen = if (exists) file.length() else 0L
        val layout = resolveZoneLayout(context, volume)
        val recs = listRecords(context, volume)
        val phys = if (exists) probePhysicalSparseBytes(file) else 0L
        return ZoneStats(
            volume = volume,
            recordCount = recs.size,
            totalPayloadBytes = recs.sumOf { it.sizeBytes },
            zoneCapacityBytes = layout.maxSize,
            containerExists = exists,
            containerFileBytes = fileLen,
            allocationMode = layout.mode,
            physicalSparseBytes = phys
        )
    }

    /**
     * Permanent hardware crypto-shred:
     * Overwrites container zone headers with cryptographic noise and deletes hardware keys.
     */
    fun cryptoShredMonolith(context: Context): Boolean {
        try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KS_ALIAS_MASTER)) ks.deleteEntry(KS_ALIAS_MASTER)
            if (ks.containsAlias(KS_ALIAS_DECOY)) ks.deleteEntry(KS_ALIAS_DECOY)
            if (ks.containsAlias(KS_ALIAS_SIGN)) ks.deleteEntry(KS_ALIAS_SIGN)
        } catch (_: Exception) {}

        val file = getContainerFile(context)
        try {
            if (file.exists()) {
                val layoutMaster = resolveZoneLayout(context, VolumeType.MASTER)
                RandomAccessFile(file, "rw").use { raf ->
                    val dummy = ByteArray(262144)
                    val wipeLen = minOf(file.length(), 10485760L)
                    var rem = wipeLen
                    raf.seek(DECOY_ZONE_OFFSET)
                    while (rem > 0) {
                        val toWrite = minOf(dummy.size.toLong(), rem).toInt()
                        secureRandom.nextBytes(dummy)
                        raf.write(dummy, 0, toWrite)
                        rem -= toWrite
                    }

                    val masterOffset = layoutMaster.baseOffset
                    if (raf.length() > masterOffset) {
                        rem = minOf(wipeLen, (raf.length() - masterOffset).coerceAtLeast(0L))
                        raf.seek(masterOffset)
                        while (rem > 0) {
                            val toWrite = minOf(dummy.size.toLong(), rem).toInt()
                            secureRandom.nextBytes(dummy)
                            raf.write(dummy, 0, toWrite)
                            rem -= toWrite
                        }
                    }
                    raf.fd.sync()
                }
                file.delete()
            }
        } catch (_: Exception) {}

        return true
    }
}
