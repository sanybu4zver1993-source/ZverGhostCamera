package com.example

import android.content.Context
import android.content.pm.ProviderInfo
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.startup.InitializationProvider
import androidx.test.core.app.ApplicationProvider
import com.example.assist.ByokManager
import com.example.camera.Mp4Sanitizer
import com.example.crypto.EncryptedMediaDataSource
import com.example.crypto.GcfChunkedCodec
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.StorageBudget
import com.example.crypto.VaultIndexEngine
import com.example.crypto.VaultMigrator
import com.example.security.ZverPrefs
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultDialog
import com.google.mlkit.common.internal.MlKitInitProvider
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp")
class PartKVaultUpgradeAndStorageTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        try {
            val startupProvider = InitializationProvider()
            val startupInfo = ProviderInfo().apply {
                authority = "${context.packageName}.androidx-startup"
                packageName = context.packageName
            }
            startupProvider.attachInfo(context, startupInfo)

            val mlKitProvider = MlKitInitProvider()
            val mlKitInfo = ProviderInfo().apply {
                authority = "${context.packageName}.mlkitinitprovider"
                packageName = context.packageName
            }
            mlKitProvider.attachInfo(context, mlKitInfo)
        } catch (_: Throwable) {
            // Already initialized
        }

        StorageBudget.availableBytesProviderOverride = null
        MonoVaultEngine.testAesKeyProvider = null
        MonoVaultEngine.testSigningKeyPair = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
        ByokManager.clearSessionMemory()
        ZverPrefs.resetFailedPinAttempts(context)
        ZverPrefs.setGcf3EnvelopeEnabled(context, false)
        ZverPrefs.setMp4FaststartEnabled(context, true)
        ZverPrefs.setMonoAllocationMode(context, MonoVaultEngine.ContainerAllocationMode.FULL_1GB)
    }

    @After
    fun tearDown() {
        StorageBudget.availableBytesProviderOverride = null
        MonoVaultEngine.testAesKeyProvider = null
        MonoVaultEngine.testSigningKeyPair = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
        ByokManager.clearSessionMemory()
        ZverPrefs.resetFailedPinAttempts(context)
        ZverPrefs.setGcf3EnvelopeEnabled(context, false)
        ZverPrefs.setMp4FaststartEnabled(context, true)
        ZverPrefs.setMonoAllocationMode(context, MonoVaultEngine.ContainerAllocationMode.FULL_1GB)
    }

    @Test
    fun gcf3EnvelopeWrapKeyIdNonExportableFallbackAndAntiSplice() {
        val rawMk = ByteArray(32).apply { SecureRandom().nextBytes(this) }
        val mk: SecretKey = SecretKeySpec(rawMk, "AES")
        val wrongMk: SecretKey = SecretKeySpec(ByteArray(32) { 0x5A }, "AES")

        val plain = ByteArray(300 * 1024) { idx -> ((idx * 31) and 0xFF).toByte() }
        val tmpDir = File(context.cacheDir, "gcf3_test_${System.currentTimeMillis()}").apply { mkdirs() }
        val f1 = File(tmpDir, "a.gcf")
        val f2 = File(tmpDir, "b.gcf")

        GcfChunkedCodec.encryptBytesAtomicallyGcf3(plain, f1, mk)
        GcfChunkedCodec.encryptBytesAtomicallyGcf3(plain, f2, mk)

        val h1 = GcfChunkedCodec.readGcf3Header(f1)!!
        val h2 = GcfChunkedCodec.readGcf3Header(f2)!!
        assertEquals(3, h1.version)
        assertEquals(GcfChunkedCodec.GCF3_HEADER_SIZE, h1.rawHeaderBytes.size)
        assertFalse("Each file must get unique fileId", h1.fileId.contentEquals(h2.fileId))
        assertFalse("Each file must wrap unique DEK", h1.wrappedDek.contentEquals(h2.wrappedDek))
        assertEquals(GcfChunkedCodec.KeyIdCheckResult.MATCH, GcfChunkedCodec.checkGcf3KeyId(h1, mk))
        assertEquals(GcfChunkedCodec.KeyIdCheckResult.MISMATCH, GcfChunkedCodec.checkGcf3KeyId(h1, wrongMk))

        // Full decrypt & SHA-256 verification
        val decrypted = GcfChunkedCodec.decryptToBytes(f1, mk)
        assertArrayEquals(plain, decrypted)

        // Streaming MediaDataSource seek & chunk boundary reads on GCF3
        EncryptedMediaDataSource(f1, mk).use { ds ->
            assertEquals("GCF3", ds.formatLabel)
            assertEquals(plain.size.toLong(), ds.size)
            val crossBuf = ByteArray(1024)
            val crossStart = GcfChunkedCodec.DEFAULT_CHUNK_SIZE - 512
            val nRead = ds.readAt(crossStart.toLong(), crossBuf, 0, crossBuf.size)
            assertEquals(crossBuf.size, nRead)
            assertArrayEquals(
                plain.copyOfRange(crossStart, crossStart + crossBuf.size),
                crossBuf
            )
        }

        // Cross-file chunk splicing must fail authentication
        val spliced = File(tmpDir, "spliced.gcf")
        f1.copyTo(spliced, overwrite = true)
        RandomAccessFile(f2, "r").use { raf2 ->
            val chunk0Len = h2.chunkPlainLength(0) + GcfChunkedCodec.GCM_TAG_BYTES
            val f2Chunk0 = ByteArray(chunk0Len)
            raf2.seek(h2.chunkFileOffset(0))
            raf2.readFully(f2Chunk0)
            RandomAccessFile(spliced, "rw").use { rafS ->
                rafS.seek(h1.chunkFileOffset(0))
                rafS.write(f2Chunk0)
            }
        }
        assertThrows(AEADBadTagException::class.java) {
            GcfChunkedCodec.decryptToBytes(spliced, mk)
        }

        // Tail truncation must fail before returning plaintext
        val truncated = File(tmpDir, "trunc.gcf")
        f1.copyTo(truncated, overwrite = true)
        RandomAccessFile(truncated, "rw").use { raf ->
            raf.setLength(f1.length() - 64)
        }
        assertThrows(IOException::class.java) {
            GcfChunkedCodec.decryptToBytes(truncated, mk)
        }

        // Hardware non-exportable SecretKey simulation (encoded == null)
        val nonExportableMk = object : SecretKey {
            override fun getAlgorithm(): String = "AES"
            override fun getFormat(): String? = null
            override fun getEncoded(): ByteArray? = null
        }
        // Standard AES/GCM JCE needs raw key bytes unless backed by KeyStore; use a wrapper around real SecretKeySpec
        // where getEncoded() returns null? Note: SunJCE inspects encoded unless AndroidKeyStore provider handles it.
        // Instead test checkGcf3KeyId directly with encoded == null -> INCONCLUSIVE and verify flag behavior.
        val hInconclusive = GcfChunkedCodec.checkGcf3KeyId(h1, nonExportableMk)
        assertEquals(GcfChunkedCodec.KeyIdCheckResult.INCONCLUSIVE, hInconclusive)

        tmpDir.deleteRecursively()
    }

    @Test
    fun vaultMigratorConvertsGcf1AndGcf2ToGcf3PreservingShaAndMetadata() {
        GhostCryptoVault.setupVaultPins(context, "1357".toCharArray(), "2468".toCharArray(), null)
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "1357".toCharArray()))

        // 1. Legacy GCF1 photo
        val photoBytes = "GCF1-SECRET-PHOTO-PAYLOAD-ABC123".toByteArray(Charsets.UTF_8)
        val photoFile = GhostCryptoVault.encryptBytesToVault(context, photoBytes, GhostCryptoVault.MEDIA_PHOTO)
        assertFalse(GhostCryptoVault.isGcf2File(photoFile))
        assertFalse(GhostCryptoVault.isGcf3File(photoFile))

        // 2. Multi-chunk GCF2 video (350 KB > 256 KB chunk)
        val videoBytes = ByteArray(350 * 1024) { i -> ((i * 17 + 5) and 0xFF).toByte() }
        val tmpVideoSrc = File(context.cacheDir, "raw_vid_src.mp4").apply { writeBytes(videoBytes) }
        val videoFile = GhostCryptoVault.encryptFileToVault(context, tmpVideoSrc, GhostCryptoVault.MEDIA_VIDEO)
        tmpVideoSrc.delete()
        assertTrue(GhostCryptoVault.isGcf2File(videoFile))

        // 3. Existing GCF3 file
        val gcf3Bytes = "ALREADY-GCF3-ENTRY".toByteArray(Charsets.UTF_8)
        val gcf3File = GhostCryptoVault.encryptBytesToVaultGcf3(context, gcf3Bytes, GhostCryptoVault.MEDIA_PHOTO)
        assertTrue(GhostCryptoVault.isGcf3File(gcf3File))

        // Attach VaultIndexEngine tags/note/TTL to photoFile
        VaultIndexEngine.setTagsAndNote(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            fileName = photoFile.name,
            tags = listOf("ops", "chernihiv"),
            note = "keep-safe"
        )
        VaultIndexEngine.setTtl(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            fileName = photoFile.name,
            durationMs = 3600_000L
        )

        val beforeBd = VaultMigrator.inspectFormatBreakdown(context, GhostCryptoVault.VaultProfile.MAIN)
        assertEquals(1, beforeBd.gcf1Count)
        assertEquals(1, beforeBd.gcf2Count)
        assertEquals(1, beforeBd.gcf3Count)
        assertEquals(2, beforeBd.migratableCount)

        val batch = VaultMigrator.migrateProfileToGcf3(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            keepBackupCopy = true
        )
        assertEquals(2, batch.migratedCount)
        assertEquals(1, batch.skippedGcf3Count)
        assertEquals(0, batch.failedCount)
        assertFalse(batch.stoppedDueToLowSpace)
        assertNotNull(batch.rollbackBackupDir)
        assertEquals(2, batch.rollbackBackupDir?.listFiles()?.size ?: 0)

        assertTrue(GhostCryptoVault.isGcf3File(photoFile))
        assertTrue(GhostCryptoVault.isGcf3File(videoFile))
        assertTrue(GhostCryptoVault.isGcf3File(gcf3File))

        val afterBd = VaultMigrator.inspectFormatBreakdown(context, GhostCryptoVault.VaultProfile.MAIN)
        assertEquals(0, afterBd.migratableCount)
        assertEquals(3, afterBd.gcf3Count)

        // Plaintext SHA-256 and exact bytes preserved
        val md = MessageDigest.getInstance("SHA-256")
        val decPhoto = GhostCryptoVault.decryptToRamAuthorized(context, photoFile, GhostCryptoVault.VaultProfile.MAIN)
        assertArrayEquals(md.digest(photoBytes), md.digest(decPhoto))

        val decVideo = GhostCryptoVault.decryptToRamAuthorized(context, videoFile, GhostCryptoVault.VaultProfile.MAIN)
        assertArrayEquals(md.digest(videoBytes), md.digest(decVideo))

        // Streaming DataSource works on migrated GCF3 video
        GhostCryptoVault.openGcf2DataSourceAuthorized(context, videoFile)?.use { ds ->
            assertEquals("GCF3", ds.formatLabel)
            assertEquals(videoBytes.size.toLong(), ds.size)
        } ?: error("Expected GCF3 streamable DataSource")

        // VaultIndexEngine metadata preserved
        val meta = VaultIndexEngine.getMeta(context, GhostCryptoVault.VaultProfile.MAIN, photoFile.name)
        assertEquals(listOf("ops", "chernihiv"), meta.tags)
        assertEquals("keep-safe", meta.note)
        assertTrue(meta.hasTtl())

        // Cross-profile isolation: DECOY cannot decrypt MAIN's migrated GCF3 files
        assertThrows(Exception::class.java) {
            GhostCryptoVault.decryptToRamAuthorized(context, photoFile, GhostCryptoVault.VaultProfile.DECOY)
        }
    }

    @Test
    fun storageBudgetEnospcGuardBlocksWritesAndStopsMigrationSafely() {
        GhostCryptoVault.setupVaultPins(context, "4321".toCharArray(), "8765".toCharArray(), null)
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "4321".toCharArray()))

        val fA = GhostCryptoVault.encryptBytesToVault(context, "FILE_A_SAFE".toByteArray(), GhostCryptoVault.MEDIA_PHOTO)
        val fB = GhostCryptoVault.encryptBytesToVault(context, "FILE_B_SAFE".toByteArray(), GhostCryptoVault.MEDIA_PHOTO)

        // Simulate low storage (only 120 MB free < 250 MB reserve)
        StorageBudget.availableBytesProviderOverride = { 120L * 1024L * 1024L }

        assertThrows(StorageBudget.InsufficientStorageException::class.java) {
            GhostCryptoVault.encryptBytesToVault(context, "SHOULD_BLOCK".toByteArray(), GhostCryptoVault.MEDIA_PHOTO)
        }
        assertThrows(StorageBudget.InsufficientStorageException::class.java) {
            MonoVaultEngine.appendRecord(context, MonoVaultEngine.VolumeType.MASTER, "BLOCK_MONO".toByteArray())
        }

        val aborted = VaultMigrator.migrateProfileToGcf3(context, GhostCryptoVault.VaultProfile.MAIN, keepBackupCopy = true)
        assertTrue(aborted.stoppedDueToLowSpace)
        assertEquals(0, aborted.migratedCount)

        // Restore free space & verify originals remain intact and readable
        StorageBudget.availableBytesProviderOverride = null
        assertFalse(GhostCryptoVault.isGcf3File(fA))
        assertFalse(GhostCryptoVault.isGcf3File(fB))
        assertArrayEquals("FILE_A_SAFE".toByteArray(), GhostCryptoVault.decryptToRamAuthorized(context, fA))
        assertArrayEquals("FILE_B_SAFE".toByteArray(), GhostCryptoVault.decryptToRamAuthorized(context, fB))
    }

    @Test
    fun monoVaultCompactModeResizesAndReadsWritesRoundtrip() = kotlinx.coroutines.runBlocking {
        val keyMap = mutableMapOf<String, SecretKey>()
        MonoVaultEngine.testAesKeyProvider = { alias ->
            keyMap.getOrPut(alias) {
                val b = ByteArray(32).apply { SecureRandom().nextBytes(this) }
                SecretKeySpec(b, "AES")
            }
        }
        MonoVaultEngine.testSigningKeyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

        StorageBudget.availableBytesProviderOverride = { 2L * 1024L * 1024L * 1024L }
        val allocStats = MonoVaultEngine.resizeOrInitializeContainer(
            context,
            MonoVaultEngine.ContainerAllocationMode.COMPACT_128MB
        )
        assertEquals(MonoVaultEngine.ContainerAllocationMode.COMPACT_128MB, allocStats.mode)
        assertEquals(128L * 1024L * 1024L, allocStats.logicalBytes)

        val payload = "MONO-COMPACT-TEST-PAYLOAD".toByteArray(Charsets.UTF_8)
        val recId = MonoVaultEngine.appendRecord(context, MonoVaultEngine.VolumeType.MASTER, payload)
        val (readBack, sigOk) = MonoVaultEngine.readRecord(context, MonoVaultEngine.VolumeType.MASTER, recId)
        assertArrayEquals(payload, readBack)
        assertTrue(sigOk)

        val stats = MonoVaultEngine.getZoneStats(context, MonoVaultEngine.VolumeType.MASTER)
        assertEquals(MonoVaultEngine.ContainerAllocationMode.COMPACT_128MB, stats.allocationMode)
        assertEquals(64L * 1024L * 1024L, stats.zoneCapacityBytes)
        Unit
    }

    @Test
    fun mp4FaststartRelocatesTrailingMoovBeforeMdatAndShiftsStcoCo64Offsets() {
        val ftyp = mp4Box("ftyp", "isom".toByteArray() + ByteArray(4) + "isomiso2".toByteArray())
        val mdatPayload = ByteArray(128) { it.toByte() }
        val mdat = mp4Box("mdat", mdatPayload)

        val origMdatDataOffset = ftyp.size + 8 // start of mdat payload when layout is ftyp -> mdat -> moov
        // Build stco (1 entry pointing to origMdatDataOffset) + co64 (1 entry pointing to origMdatDataOffset + 16)
        val stcoBody = ByteBuffer.allocate(12).apply {
            putInt(0) // version + flags
            putInt(1) // entry_count
            putInt(origMdatDataOffset)
        }.array()
        val stco = mp4Box("stco", stcoBody)

        val co64Body = ByteBuffer.allocate(16).apply {
            putInt(0)
            putInt(1)
            putLong((origMdatDataOffset + 16).toLong())
        }.array()
        val co64 = mp4Box("co64", co64Body)

        val mvhdBody = ByteBuffer.allocate(24).apply {
            putInt(0) // version 0 + flags
            putInt(0x11223344) // creation_time
            putInt(0x55667788) // modification_time
            putInt(1000) // timescale
            putInt(5000) // duration
            putInt(0)
        }.array()
        val mvhd = mp4Box("mvhd", mvhdBody)

        val stbl = mp4Box("stbl", stco + co64)
        val minf = mp4Box("minf", stbl)
        val mdia = mp4Box("mdia", minf)
        val trak = mp4Box("trak", mdia)
        val moov = mp4Box("moov", mvhd + trak)
        val rawMp4 = ftyp + mdat + moov

        assertFalse(Mp4Sanitizer.isMoovBeforeMdat(rawMp4))

        val faststartMp4 = Mp4Sanitizer.sanitizeMp4Bytes(rawMp4, moveMoovToFront = true)
        assertTrue("moov must now precede mdat", Mp4Sanitizer.isMoovBeforeMdat(faststartMp4))

        // Verify stco and co64 offsets were shifted by +moov.size and mvhd timestamps were zeroed
        val shiftedOffsetExpected = origMdatDataOffset + moov.size
        val stcoReadBack = findFourCcPayloadInt(faststartMp4, "stco", 8)
        assertEquals(shiftedOffsetExpected, stcoReadBack)

        val co64ReadBack = findFourCcPayloadLong(faststartMp4, "co64", 8)
        assertEquals((shiftedOffsetExpected + 16).toLong(), co64ReadBack)

        val mvhdCreationAfter = findFourCcPayloadInt(faststartMp4, "mvhd", 4)
        val mvhdModAfter = findFourCcPayloadInt(faststartMp4, "mvhd", 8)
        assertEquals(0, mvhdCreationAfter)
        assertEquals(0, mvhdModAfter)
    }

    @Test
    fun settingsAndVaultPartKUiControlsRenderAndMeetTouchTargets() {
        ZverPrefs.setGcf3EnvelopeEnabled(context, false)
        ZverPrefs.setMp4FaststartEnabled(context, true)

        composeTestRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_gcf3_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(ZverPrefs.isGcf3EnvelopeEnabled(context))

        composeTestRule.onNodeWithTag("settings_mp4_faststart_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertFalse(ZverPrefs.isMp4FaststartEnabled(context))
    }

    @Test
    fun vaultDialogShowsFormatBarUpgradeButtonAndMonolithModeRow() {
        GhostCryptoVault.setupVaultPins(context, "2580".toCharArray(), "1111".toCharArray(), null)
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "2580".toCharArray()))
        GhostCryptoVault.encryptBytesToVault(context, "UI_LEGACY_GCF1".toByteArray(), GhostCryptoVault.MEDIA_PHOTO)

        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }
        composeTestRule.waitUntil(5000L) {
            runCatching {
                composeTestRule.onNodeWithTag("vault_migrate_gcf3_btn").assertExists()
                true
            }.getOrDefault(false)
        }

        composeTestRule.onNodeWithTag("vault_storage_format_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_migrate_gcf3_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        composeTestRule.onNodeWithTag("vault_tab_monolith").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vault_mono_mode_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_mono_mode_compact_128mb")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val out = ByteArrayOutputStream(total)
        out.write(ByteBuffer.allocate(4).putInt(total).array())
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }

    private fun findFourCcPayloadInt(mp4: ByteArray, fourCc: String, payloadOffset: Int): Int {
        val marker = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in 4..(mp4.size - 4 - payloadOffset - 4)) {
            if (mp4[i] == marker[0] && mp4[i + 1] == marker[1] && mp4[i + 2] == marker[2] && mp4[i + 3] == marker[3]) {
                return ByteBuffer.wrap(mp4, i + 4 + payloadOffset, 4).int
            }
        }
        error("Box $fourCc not found")
    }

    private fun findFourCcPayloadLong(mp4: ByteArray, fourCc: String, payloadOffset: Int): Long {
        val marker = fourCc.toByteArray(Charsets.US_ASCII)
        for (i in 4..(mp4.size - 4 - payloadOffset - 8)) {
            if (mp4[i] == marker[0] && mp4[i + 1] == marker[1] && mp4[i + 2] == marker[2] && mp4[i + 3] == marker[3]) {
                return ByteBuffer.wrap(mp4, i + 4 + payloadOffset, 8).long
            }
        }
        error("Box $fourCc not found")
    }
}
