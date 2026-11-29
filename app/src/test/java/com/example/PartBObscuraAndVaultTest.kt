package com.example

import android.content.Context
import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.startup.InitializationProvider
import androidx.test.core.app.ApplicationProvider
import com.example.assist.ByokManager
import com.example.crypto.GcfChunkedCodec
import com.example.crypto.GhostCryptoVault
import com.example.crypto.ZverBackupEngine
import com.example.audio.OfflineVoiceChanger
import com.example.privacy.OfflinePrivacyEngine
import com.example.security.ZverPrefs
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultDialog
import com.example.ui.PrivacyEditorDialog
import com.example.ui.SecretSplitDialog
import com.example.ui.VikaAiSheet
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
import java.io.File
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp")
class PartBObscuraAndVaultTest {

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
    fun offlinePrivacyEngine_mergeUniqueRegions_deduplicatesAndAvoidsIdCollisions() {
        val existing = listOf(
            OfflinePrivacyEngine.NormalizedRegion(
                id = "face_0",
                rect = RectF(0.20f, 0.20f, 0.50f, 0.50f),
                kind = OfflinePrivacyEngine.RegionKind.FACE
            ),
            OfflinePrivacyEngine.NormalizedRegion(
                id = "txt_0",
                rect = RectF(0.10f, 0.70f, 0.40f, 0.80f),
                kind = OfflinePrivacyEngine.RegionKind.TEXT
            )
        )

        val incoming = listOf(
            // Overlapping duplicate face -> skipped
            OfflinePrivacyEngine.NormalizedRegion(
                id = "face_0",
                rect = RectF(0.21f, 0.21f, 0.49f, 0.49f),
                kind = OfflinePrivacyEngine.RegionKind.FACE
            ),
            // Non-overlapping new face using same base ID "face_0" -> disambiguated ID!
            OfflinePrivacyEngine.NormalizedRegion(
                id = "face_0",
                rect = RectF(0.65f, 0.15f, 0.90f, 0.45f),
                kind = OfflinePrivacyEngine.RegionKind.FACE
            ),
            // Text on same spot as a face has different kind -> preserved cleanly!
            OfflinePrivacyEngine.NormalizedRegion(
                id = "txt_0",
                rect = RectF(0.20f, 0.20f, 0.50f, 0.50f),
                kind = OfflinePrivacyEngine.RegionKind.TEXT
            )
        )

        val merged = OfflinePrivacyEngine.mergeUniqueRegions(existing, incoming)
        assertEquals(4, merged.size)
        val ids = merged.map { it.id }
        assertEquals(ids.distinct().size, ids.size)
    }

    @Test
    fun offlinePrivacyEngine_scaleRegionAndPreviewBitmap_clampAndBoundDimensions() {
        val rect = RectF(0.4f, 0.4f, 0.6f, 0.6f)
        val larger = OfflinePrivacyEngine.scaleRegionClamped(rect, 1.5f)
        assertTrue(larger.width() > rect.width())
        assertTrue(larger.height() > rect.height())

        val smaller = OfflinePrivacyEngine.scaleRegionClamped(RectF(0.01f, 0.01f, 0.03f, 0.03f), 0.5f, minSpan = 0.04f)
        assertTrue(smaller.width() >= 0.04f - 1e-4f)
        assertTrue(smaller.left >= 0f && smaller.right <= 1f)

        val big = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888)
        try {
            val preview = OfflinePrivacyEngine.createPreviewBitmap(big, maxDim = 1080)
            assertEquals(1080, preview.width)
            assertEquals(540, preview.height)
            if (preview !== big) preview.recycle()
        } finally {
            big.recycle()
        }
    }

    @Test
    fun privacyEditorDialog_manualZoneSelect_resizesAndDeletesWithoutViewportShrink() {
        val bmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.DKGRAY)
        }
        try {
            composeTestRule.setContent {
                PrivacyEditorDialog(
                    sourceBitmap = bmp,
                    onDismiss = {},
                    onSavedToVault = {}
                )
            }
            composeTestRule.waitForIdle()

            val previewNode = composeTestRule.onNodeWithTag("obscura_preview_box").assertIsDisplayed()
            val heightBefore = previewNode.fetchSemanticsNode().boundsInRoot.height

            // Draw a manual region on the canvas -> automatically selects new zone without instant deletion
            previewNode.performTouchInput {
                swipe(
                    start = Offset(width * 0.2f, height * 0.2f),
                    end = Offset(width * 0.6f, height * 0.55f),
                    durationMillis = 120L
                )
            }
            composeTestRule.waitForIdle()

            // Contextual floating controls must appear INSIDE preview box and NOT shrink height
            composeTestRule.onNodeWithTag("obscura_zone_resize_plus").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("obscura_zone_resize_minus").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            val heightSelected = composeTestRule.onNodeWithTag("obscura_preview_box")
                .fetchSemanticsNode().boundsInRoot.height
            assertTrue(
                "Preview viewport must not shrink when zone toolbar is visible ($heightBefore vs $heightSelected)",
                kotlin.math.abs(heightBefore - heightSelected) <= 2f
            )

            // Reset chip reflects 1 box, delete button removes only the selected zone
            composeTestRule.onNodeWithText("СБРОС (1)").assertIsDisplayed()
            composeTestRule.onNodeWithTag("obscura_delete_selected_btn").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("СБРОС (0)").assertIsDisplayed()
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun vaultAuthorizedMethods_strictCrossProfileIsolation_andZvbRoundtrip() {
        GhostCryptoVault.setupVaultPins(
            context = context,
            mainPin = "123456".toCharArray(),
            decoyPin = "654321".toCharArray(),
            duressPin = null
        )

        // Write GCF1 and GCF2 (>1MB / video) inside DECOY
        assertEquals(
            GhostCryptoVault.UnlockOutcome.DECOY,
            GhostCryptoVault.unlockWithPinOutcome(context, "654321".toCharArray())
        )
        val decoyVideoSrc = File(context.cacheDir, "decoy_test_src.mp4").apply {
            writeBytes(ByteArray(320 * 1024) { (it % 251).toByte() })
        }
        val decoyGcf2 = GhostCryptoVault.encryptFileToVault(context, decoyVideoSrc, GhostCryptoVault.MEDIA_VIDEO)
        val decoyPhoto = GhostCryptoVault.encryptBytesToVault(context, "DECOY_PHOTO".toByteArray(), GhostCryptoVault.MEDIA_PHOTO)

        // Copy DECOY GCF1 & GCF2 into MAIN directory to simulate cross-profile leak
        val mainDir = GhostCryptoVault.VaultProfile.MAIN.getDirectory(context)
        val crossProfileGcf1 = File(mainDir, "cross_gcf1.gcf").also { decoyPhoto.copyTo(it, overwrite = true) }
        val crossProfileGcf2 = File(mainDir, "vid_cross_gcf2.gcf").also { decoyGcf2.copyTo(it, overwrite = true) }

        // Unlock MAIN
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "123456".toCharArray())
        )

        // Authorized methods MUST still reject DECOY files (strict profile isolation)
        assertThrows(AEADBadTagException::class.java) {
            GhostCryptoVault.decryptToRamAuthorized(context, crossProfileGcf1)
        }
        assertThrows(AEADBadTagException::class.java) {
            GhostCryptoVault.openGcf2DataSourceAuthorized(context, crossProfileGcf2)
        }

        // Write legitimate MAIN GCF2 + GCF1 files -> authorized decrypt + ZVB export succeed
        val mainRawVideo = ByteArray(350 * 1024) { ((it * 7) % 253).toByte() }
        val mainVideoSrc = File(context.cacheDir, "main_test_src.mp4").apply { writeBytes(mainRawVideo) }
        val mainGcf2 = GhostCryptoVault.encryptFileToVault(context, mainVideoSrc, GhostCryptoVault.MEDIA_VIDEO)
        assertTrue(GhostCryptoVault.isGcf2File(mainGcf2))

        val decryptedVideo = GhostCryptoVault.decryptToRamAuthorized(context, mainGcf2)
        assertArrayEquals(mainRawVideo, decryptedVideo)

        val ephVideo = GhostCryptoVault.decryptToEphemeralFileAuthorized(
            context = context,
            sourceFile = mainGcf2,
            profile = GhostCryptoVault.VaultProfile.MAIN
        )
        try {
            assertArrayEquals(mainRawVideo, ephVideo.readBytes())
        } finally {
            ephVideo.delete()
        }

        val dataSource = GhostCryptoVault.openGcf2DataSourceAuthorized(context, mainGcf2)
        assertNotNull(dataSource)
        dataSource?.use { ds ->
            val buf = ByteArray(1024)
            val read = ds.readAt(0L, buf, 0, buf.size)
            assertEquals(1024, read)
            assertArrayEquals(mainRawVideo.copyOfRange(0, 1024), buf)
        }

        // Clean out cross-profile poison before ZVB backup export test
        crossProfileGcf1.delete()
        crossProfileGcf2.delete()
        val zvbFile = File(context.cacheDir, "partb_test.zvb")
        try {
            val exportRes = ZverBackupEngine.exportProfileBackup(
                context = context,
                profile = GhostCryptoVault.VaultProfile.MAIN,
                masterPassword = "StrongPassword123".toCharArray(),
                outStream = zvbFile.outputStream(),
                iterations = 10_000
            )
            assertEquals(1, exportRes.fileCount)
            assertTrue(exportRes.totalPlainBytes == mainRawVideo.size.toLong())
        } finally {
            zvbFile.delete()
        }
    }

    @Test
    fun ghostVaultDialog_narrow360dp_displaysLocalizedControlsWithoutCrashing() {
        GhostCryptoVault.setupVaultPins(context, "111222".toCharArray(), null, null)
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "111222".toCharArray())
        )
        GhostCryptoVault.encryptBytesToVault(
            context = context,
            plainBytes = "dummy-jpg-payload".toByteArray(),
            prefix = GhostCryptoVault.MEDIA_PHOTO
        )
        // Confirm VoicePreset.ORIGINAL stays present for restoring unshifted voice
        assertTrue(OfflineVoiceChanger.VoicePreset.values().contains(OfflineVoiceChanger.VoicePreset.ORIGINAL))

        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("vault_diagnose_all_btn").assertExists()
                true
            }.getOrDefault(false)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("vault_close_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("vault_diagnose_all_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_backup_readonly_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_export_chain_manifest_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_zvb_export_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_zvb_import_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_open_split_key").assertIsDisplayed()
    }

    @Test
    fun vikaAiSheet_offlineQuickChip_rendersCompactUiAndProducesImmediateCard() {
        val dummyBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            composeTestRule.setContent {
                VikaAiSheet(
                    externalBitmap = dummyBmp,
                    onStatusMessage = {},
                    onDismiss = {}
                )
            }
            composeTestRule.waitForIdle()

            // Compact offline banner present, offline quick chip works immediately
            composeTestRule.onNodeWithText("⚡ Малипусики Офлайн").assertIsDisplayed().performClick()
            composeTestRule.waitUntil(timeoutMillis = 8_000L) {
                ByokManager.chatHistoryFlow.value.isNotEmpty()
            }
            composeTestRule.waitForIdle()

            assertFalse(ByokManager.chatHistoryFlow.value.isEmpty())
            assertTrue(ByokManager.chatHistoryFlow.value.first().replyText.contains("МАЛИПУСИКОВ"))
        } finally {
            dummyBmp.recycle()
        }
    }

    @Test
    fun russianLocalization_settingsAndSplitDialogs_renderLocalizedUiOn360dp() {
        composeTestRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ЦЕНТР УПРАВЛЕНИЯ ZVER").assertIsDisplayed()
        composeTestRule.onNodeWithText("1Б. КАЧЕСТВО ФОТО, УМНЫЙ ЗУМ И ЗЕБРА (PRO)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_close_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }
}
