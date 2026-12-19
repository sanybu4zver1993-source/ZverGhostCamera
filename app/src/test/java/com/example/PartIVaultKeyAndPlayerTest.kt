package com.example

import android.content.Context
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.media3.datasource.DataSpec
import androidx.startup.InitializationProvider
import androidx.test.core.app.ApplicationProvider
import com.example.assist.ByokManager
import com.example.crypto.EncryptedMediaDataSource
import com.example.crypto.GcfChunkedCodec
import com.example.crypto.Gcf2Media3DataSource
import com.example.crypto.GhostCryptoVault
import com.example.crypto.VaultIndexEngine
import com.example.security.ZverPrefs
import com.example.ui.GhostVaultDialog
import com.example.ui.VaultVideoPlayer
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
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp")
class PartIVaultKeyAndPlayerTest {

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

        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        ByokManager.clearSessionMemory()
        ZverPrefs.resetFailedPinAttempts(context)
    }

    @After
    fun tearDown() {
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        ByokManager.clearSessionMemory()
        ZverPrefs.resetFailedPinAttempts(context)
    }

    @Test
    fun pinResetArchivesOldEpochAndLegacyProbeUnlocksMainWithoutLeakingToDecoy() {
        // Epoch 1: setup old MAIN + DECOY and encrypt a photo in MAIN
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), "9999".toCharArray(), null)
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "1111".toCharArray()))

        val secretPayload = "EPOCH1-PHOTO-BYTES-XYZ".toByteArray(Charsets.UTF_8)
        val oldPhoto = GhostCryptoVault.encryptBytesToVault(context, secretPayload, GhostCryptoVault.MEDIA_PHOTO)
        assertTrue(oldPhoto.exists())

        // Epoch 2: simulate PIN re-setup (generating new key while archiving Epoch 1 into keyring_history_MAIN.dat)
        GhostCryptoVault.setupVaultPins(context, "2222".toCharArray(), "9999".toCharArray(), null)
        assertTrue(GhostCryptoVault.hasLegacyKeyringHistory(context, GhostCryptoVault.VaultProfile.MAIN))
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray()))

        // Strict decrypt throws AEADBadTagException before legacy probe
        assertThrows(AEADBadTagException::class.java) {
            GhostCryptoVault.decryptToRamAuthorized(context, oldPhoto, GhostCryptoVault.VaultProfile.MAIN)
        }

        // Probing old PIN under DECOY contour must NOT touch or unlock MAIN's archived keyring
        val crossContourProbe = GhostCryptoVault.probeLegacyPinForProfile(
            context = context,
            profile = GhostCryptoVault.VaultProfile.DECOY,
            legacyPin = "1111".toCharArray(),
            sampleFile = oldPhoto
        )
        assertFalse(crossContourProbe.fileAuthenticated)

        // Probing old PIN under MAIN authenticates oldPhoto and caches key strictly in session RAM
        val mainProbe = GhostCryptoVault.probeLegacyPinForProfile(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            legacyPin = "1111".toCharArray(),
            sampleFile = oldPhoto
        )
        assertTrue(mainProbe.fileAuthenticated)
        assertEquals(GhostCryptoVault.KeySourceKind.LEGACY_MAIN_PIN, mainProbe.matchedKind)

        // Now decryptToRamAuthorized and non-destructive recoverGcfFileToCopy both succeed
        assertArrayEquals(
            secretPayload,
            GhostCryptoVault.decryptToRamAuthorized(context, oldPhoto, GhostCryptoVault.VaultProfile.MAIN)
        )
        val recoveredCopy = File(GhostCryptoVault.VaultProfile.MAIN.getDirectory(context), "shot_rec_copy.gcf")
        val usedKind = GhostCryptoVault.recoverGcfFileToCopy(
            context = context,
            sourceEncryptedFile = oldPhoto,
            outputCopyFile = recoveredCopy,
            reencryptTargetKey = GhostCryptoVault.getActiveVaultKey(context)
        )
        assertEquals(GhostCryptoVault.KeySourceKind.LEGACY_MAIN_PIN, usedKind)
        assertArrayEquals(secretPayload, GhostCryptoVault.decryptToRam(context, recoveredCopy))

        // Lock clears volatile legacy keys; strict authorized decrypt fails again until re-probed
        GhostCryptoVault.lockSession()
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray()))
        assertThrows(AEADBadTagException::class.java) {
            GhostCryptoVault.decryptToRamAuthorized(context, oldPhoto, GhostCryptoVault.VaultProfile.MAIN)
        }
    }

    @Test
    fun changePinAuthorized_preservesActiveKeySoExistingFilesDecryptDirectly() {
        GhostCryptoVault.setupVaultPins(context, "1357".toCharArray(), null, null)
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "1357".toCharArray()))

        val payload = "PERSISTENT-DATA-AFTER-PIN-CHANGE".toByteArray(Charsets.UTF_8)
        val file = GhostCryptoVault.encryptBytesToVault(context, payload, GhostCryptoVault.MEDIA_PHOTO)

        val changed = GhostCryptoVault.changePinAuthorized(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            newPin = "2468".toCharArray(),
            oldPinOrNull = "1357".toCharArray()
        )
        assertTrue(changed)

        GhostCryptoVault.lockSession()
        assertEquals(GhostCryptoVault.UnlockOutcome.INVALID, GhostCryptoVault.unlockWithPinOutcome(context, "1357".toCharArray()))
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "2468".toCharArray()))

        assertArrayEquals(payload, GhostCryptoVault.decryptToRam(context, file))
        val diag = GhostCryptoVault.diagnoseDecryptKeySource(context, file)
        assertEquals(GhostCryptoVault.KeySourceKind.ACTIVE_MAIN_PIN, diag.matchedKeyKind)
    }

    @Test
    fun vaultIndexEngine_readsAndWritesDecoyWithoutMutatingActiveProfile() {
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), "2222".toCharArray(), null)
        assertEquals(GhostCryptoVault.UnlockOutcome.DECOY, GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray()))
        assertEquals(GhostCryptoVault.UnlockOutcome.MAIN, GhostCryptoVault.unlockWithPinOutcome(context, "1111".toCharArray()))
        assertEquals(GhostCryptoVault.VaultProfile.MAIN, GhostCryptoVault.activeProfile)

        VaultIndexEngine.setTagsAndNote(
            context = context,
            profile = GhostCryptoVault.VaultProfile.DECOY,
            fileName = "shot_decoy_01.gcf",
            tags = listOf("doc", "decoy"),
            note = "isolated note"
        )
        VaultIndexEngine.setMatchedKeyHint(
            context = context,
            profile = GhostCryptoVault.VaultProfile.DECOY,
            fileName = "shot_decoy_01.gcf",
            matchedKeyHint = "PIN-ключ DECOY"
        )

        // activeProfile stayed MAIN with zero flicker/mutation
        assertEquals(GhostCryptoVault.VaultProfile.MAIN, GhostCryptoVault.activeProfile)

        val decoyMeta = VaultIndexEngine.getMeta(context, GhostCryptoVault.VaultProfile.DECOY, "shot_decoy_01.gcf")
        assertEquals(listOf("doc", "decoy"), decoyMeta.tags)
        assertEquals("isolated note", decoyMeta.note)
        assertEquals("PIN-ключ DECOY", decoyMeta.matchedKeyHint)

        // MAIN index stays clean
        assertTrue(VaultIndexEngine.loadIndex(context, GhostCryptoVault.VaultProfile.MAIN).isEmpty())
    }

    @Test
    fun captureKeySnapshot_invalidatesAcrossLockAndUnlock() {
        GhostCryptoVault.setupVaultPins(context, "1234".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())

        val snapshot = GhostCryptoVault.captureKeySnapshot(context)
        assertTrue(GhostCryptoVault.isSnapshotCurrent(snapshot))

        GhostCryptoVault.lockSession()
        assertFalse(GhostCryptoVault.isSnapshotCurrent(snapshot))

        GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())
        assertFalse(GhostCryptoVault.isSnapshotCurrent(snapshot))
        val freshSnapshot = GhostCryptoVault.captureKeySnapshot(context)
        assertTrue(GhostCryptoVault.isSnapshotCurrent(freshSnapshot))
        assertTrue(freshSnapshot.generation > snapshot.generation)
    }

    @Test
    fun classifyDecryptFailure_distinguishesCorruptedVsArchivedKeyHistoryVsWrongKey() {
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), null, null)
        val mainDir = GhostCryptoVault.VaultProfile.MAIN.getDirectory(context)

        val truncatedFile = File(mainDir, "shot_corrupt.gcf").apply {
            writeBytes(byteArrayOf(0x47, 0x43, 0x46, 0x31, 1, 2, 3))
        }
        val corruptInfo = GhostCryptoVault.classifyDecryptFailure(context, truncatedFile, GhostCryptoVault.VaultProfile.MAIN)
        assertEquals(GhostCryptoVault.DecryptVerdict.CORRUPTED_OR_TRUNCATED, corruptInfo.verdict)

        val fakeValidHeaderFile = File(mainDir, "shot_wrongkey.gcf").apply {
            writeBytes(byteArrayOf(0x47, 0x43, 0x46, 0x31) + ByteArray(48) { 0x5A })
        }
        val wrongNoHistory = GhostCryptoVault.classifyDecryptFailure(
            context = context,
            file = fakeValidHeaderFile,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            error = AEADBadTagException("mac mismatch")
        )
        assertEquals(GhostCryptoVault.DecryptVerdict.WRONG_CONTOUR_OR_KEY, wrongNoHistory.verdict)

        // After archiving an epoch, classifier guides user to try their old PIN
        GhostCryptoVault.setupVaultPins(context, "2222".toCharArray(), null, null)
        val wrongWithHistory = GhostCryptoVault.classifyDecryptFailure(
            context = context,
            file = fakeValidHeaderFile,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            error = AEADBadTagException("mac mismatch")
        )
        assertEquals(GhostCryptoVault.DecryptVerdict.WRONG_KEY_TRY_OLD_PIN, wrongWithHistory.verdict)
        assertTrue(wrongWithHistory.hasArchivedKeyring)
    }

    @Test
    fun encryptedMediaDataSource_enforcesFourChunkLruAndMedia3NonOwningClose() {
        GhostCryptoVault.setupVaultPins(context, "1234".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())
        val key = GhostCryptoVault.getActiveVaultKey(context)

        // 7 chunks * 256 KB (> MAX_CACHED_CHUNKS = 4)
        val totalSize = 6 * GcfChunkedCodec.DEFAULT_CHUNK_SIZE + 512
        val plain = ByteArray(totalSize) { i -> (i * 31).toByte() }
        val gcf2File = File(GhostCryptoVault.VaultProfile.MAIN.getDirectory(context), "vid_lru_test.gcf")
        GcfChunkedCodec.encryptBytesAtomically(plain, gcf2File, key)

        val mediaDs = EncryptedMediaDataSource(gcf2File, key)
        val factory = Gcf2Media3DataSource.Factory(mediaDs)

        // Simulate multiple ExoPlayer seeks/opens across all 7 chunks
        val m1 = factory.createDataSource()
        val tailOffset = totalSize - 256L
        val tailSpec = DataSpec.Builder()
            .setUri(Uri.parse("zver-gcf2://stream"))
            .setPosition(tailOffset)
            .setLength(256L)
            .build()
        assertEquals(256L, m1.open(tailSpec))
        val tailBuf = ByteArray(256)
        assertEquals(256, m1.read(tailBuf, 0, 256))
        m1.close()
        // Non-owning close keeps underlying EncryptedMediaDataSource alive
        assertFalse(mediaDs.isClosed())
        assertArrayEquals(plain.copyOfRange(tailOffset.toInt(), totalSize), tailBuf)

        val m2 = factory.createDataSource()
        val fullSpec = DataSpec.Builder()
            .setUri(Uri.parse("zver-gcf2://stream"))
            .setPosition(0L)
            .setLength(totalSize.toLong())
            .build()
        m2.open(fullSpec)
        val chunkProbe = ByteArray(4096)
        for (chunk in 0..6) {
            val pos = chunk * GcfChunkedCodec.DEFAULT_CHUNK_SIZE
            val expectedCount = minOf(chunkProbe.size, totalSize - pos)
            val actualRead = mediaDs.readAt(pos.toLong(), chunkProbe, 0, chunkProbe.size)
            assertEquals(expectedCount, actualRead)
            assertArrayEquals(
                plain.copyOfRange(pos, pos + actualRead),
                chunkProbe.copyOfRange(0, actualRead)
            )
        }
        m2.close()

        assertTrue(mediaDs.cachedChunkCount() <= EncryptedMediaDataSource.MAX_CACHED_CHUNKS)
        mediaDs.close()
        assertTrue(mediaDs.isClosed())
        assertEquals(0, mediaDs.cachedChunkCount())
    }

    @Test
    fun ghostVaultDialog_decryptErrorShowsLegacyPinProbeAndRecoversPhotoOn360dpScreen() {
        // Encrypt a valid PNG with Epoch 1 PIN "1111"
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "1111".toCharArray())

        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
        }
        val pngBytes = ByteArrayOutputStream().use { bos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
            bos.toByteArray()
        }
        bmp.recycle()
        val oldPhoto = GhostCryptoVault.encryptBytesToVault(context, pngBytes, GhostCryptoVault.MEDIA_PHOTO)

        // Reset PIN to "2222" so Epoch 1 key is archived and current active key cannot decrypt oldPhoto
        GhostCryptoVault.setupVaultPins(context, "2222".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray())

        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }

        composeTestRule.waitForIdle()
        // Wait for async refreshFiles() to populate list
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeTestRule.onNodeWithText("📸 ${oldPhoto.name}").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Click the file -> fails with AEADBadTagException -> error card with legacy PIN input appears
        composeTestRule.onNodeWithText("📸 ${oldPhoto.name}").performClick()
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("vault_legacy_pin_probe_btn").performScrollTo().assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        composeTestRule.onNodeWithTag("vault_legacy_pin_probe_btn").performScrollTo().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("vault_legacy_pin_input").performScrollTo().performTextInput("1111")
        composeTestRule.onNodeWithTag("vault_legacy_pin_probe_btn").performScrollTo().performClick()

        // Probing unlocks Epoch 1 key in RAM and immediately opens the photo ("Расшифрованное фото")
        composeTestRule.waitUntil(timeoutMillis = 10_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("vault_legacy_pin_probe_btn").assertDoesNotExist()
                true
            }.getOrDefault(false)
        }
        assertNotNull(
            VaultIndexEngine.getMeta(context, GhostCryptoVault.VaultProfile.MAIN, oldPhoto.name)
                .matchedKeyHint.takeIf { it.isNotEmpty() }
        )
    }

    @Test
    fun vaultVideoPlayer_displaysAccessibleFullscreenAndVoiceToggleOn360dpScreen() {
        val dummyMp4 = File(context.cacheDir, "dummy_player_check.mp4").apply {
            writeBytes(ByteArray(128))
        }
        var voiceToggled = false
        try {
            composeTestRule.setContent {
                VaultVideoPlayer(
                    dataSource = null,
                    videoFile = dummyMp4,
                    badgeLabel = "MP4 (ОФФЛАЙН)",
                    isVoicePanelOpen = false,
                    onToggleVoicePanel = { voiceToggled = true },
                    onError = {}
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("vault_video_fullscreen_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeTestRule.onNodeWithTag("vault_video_voice_toggle_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            assertTrue(voiceToggled)
        } finally {
            dummyMp4.delete()
        }
    }
}
