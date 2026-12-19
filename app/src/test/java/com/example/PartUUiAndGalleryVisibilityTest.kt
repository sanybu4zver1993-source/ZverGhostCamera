package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.ByokManager
import com.example.crypto.VaultCleanExporter
import com.example.ui.CameraToolsBottomSheet
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultUiState
import com.example.ui.VaultTab
import com.example.ui.decodePreviewBitmap
import com.example.ui.theme.ZverTheme
import com.example.visor.CyberVisorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class PartUUiAndGalleryVisibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(VaultCleanExporter.PREFS_GALLERY_MIRRORS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun dermaUvSimUsesNeutralHonestLabelWithoutMedicalClaims() {
        val mode = com.example.visor.VisorMode.DERMA_UV_SIM
        assertFalse(mode.title.contains("Рентген", ignoreCase = true))
        assertFalse(mode.badgeRu.contains("РЕНТГЕН", ignoreCase = true))
        assertTrue(mode.title.contains("Контраст", ignoreCase = true))
        assertTrue(mode.hintRu.contains("не медаппарат", ignoreCase = true))
    }

    @Test
    fun cameraToolsBottomSheetRendersQuickStripGroupedActionsAndCallbacks() {
        var flipped = false
        var settingsOpened = false
        var vikaOpened = false
        var dismissed = false
        val defaultIq = com.example.security.ZverPrefs.getPhotoIqProfile(context)

        composeRule.setContent {
            ZverTheme(darkTheme = true) {
                CameraToolsBottomSheet(
                    activeToolsCount = 2,
                    isTorchActive = false,
                    isFocusPeakingEnabled = false,
                    isFalseColorEnabled = false,
                    isDocumentModeActive = false,
                    isDcpDehazeActive = false,
                    isAutoShutterEnabled = false,
                    isFocusBracketingActive = false,
                    timerSeconds = 0,
                    isVoiceControlActive = false,
                    isAssistModeActive = false,
                    isProPanelExpanded = false,
                    isHistogramEnabled = false,
                    isZebraEnabled = false,
                    photoIqProfile = defaultIq,
                    multiFrameMode = null,
                    showPcbLabDialog = false,
                    isAudioWatcherActive = false,
                    audioThresholdDbfs = -30.0,
                    isGyroEisEnabled = false,
                    isRetroScanning = false,
                    isTimeLapseRecording = false,
                    timeLapseIntervalMs = 2000L,
                    onDismiss = { dismissed = true },
                    onToggleTorch = {},
                    onFlipCamera = { flipped = true },
                    onOpenVikaSheet = { vikaOpened = true },
                    onOpenSettings = { settingsOpened = true },
                    onOpenObscuraPicker = {},
                    onToggleFocusPeaking = {},
                    onToggleFalseColor = {},
                    onToggleDocumentMode = {},
                    onToggleDcpDehaze = {},
                    onToggleAutoShutter = {},
                    onToggleFocusBracketing = {},
                    onCycleTimer = {},
                    onToggleVoiceControl = {},
                    onActivateStealth = {},
                    onOpenCamouflage = {},
                    onToggleAssistMode = {},
                    onToggleProPanel = {},
                    onToggleHistogram = {},
                    onToggleZebra = {},
                    onCyclePhotoIq = {},
                    onCycleMultiFrame = {},
                    onOpenPcbLab = {},
                    onToggleAudioWatcher = {},
                    onToggleGyroEis = {},
                    onTriggerRetroScan = {},
                    onToggleTimeLapse = {},
                    onOpenSelfTest = {},
                    onOpenPanicShred = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("unified_camera_tools_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("torch_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("flip_camera_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertTrue(flipped)

        composeRule.onNodeWithTag("tools_sheet_vika_button").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertTrue(vikaOpened)

        composeRule.onNodeWithTag("top_menu_settings_button").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertTrue(settingsOpened)

        composeRule.onNodeWithTag("panic_shred_button").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("tools_sheet_close_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun ghostSettingsAiTabIsReadOnlySummaryAndTriggersOpenVikaSheet() {
        var opened = false
        composeRule.setContent {
            ZverTheme(darkTheme = true) {
                GhostSettingsDialog(
                    onDismiss = {},
                    onStatusMessage = {},
                    onOpenVikaSheet = { opened = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("🧠 Нейросеть (Вика)").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_ai_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_provider_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_model_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_role_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_reasoning_dropdown_btn").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_open_vika_ai_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertTrue(opened)
    }

    @Test
    fun vaultCleanExporterTracksReversibleGalleryMirrorsForFossifyToggle() {
        assertEquals(0, VaultCleanExporter.getVisibleGalleryMirrorsCount(context))
        assertFalse(VaultCleanExporter.isGalleryMirrorVisible(context, "photo_001.gcf"))

        val entry1 = VaultCleanExporter.MirrorEntry(
            vaultKey = "photo_001.gcf",
            uriString = "content://media/external/images/media/101",
            displayName = "zver_clean_abcd1234.jpg",
            isVideo = false
        )
        val entry2 = VaultCleanExporter.MirrorEntry(
            vaultKey = "video_002.gcf",
            uriString = "content://media/external/video/media/202",
            displayName = "zver_clean_efgh5678.mp4",
            isVideo = true
        )
        VaultCleanExporter.saveMirrorRecord(context, entry1)
        VaultCleanExporter.saveMirrorRecord(context, entry2)

        assertEquals(2, VaultCleanExporter.getVisibleGalleryMirrorsCount(context))
        assertTrue(VaultCleanExporter.isGalleryMirrorVisible(context, "photo_001.gcf"))
        assertEquals(entry2, VaultCleanExporter.getMirrorEntry(context, "video_002.gcf"))

        val uiState = GhostVaultUiState(
            forceSetupFlow = false,
            initialUnlockedProfile = null,
            initialActiveTab = VaultTab.DISK
        )
        uiState.refreshGalleryMirrors(context)
        assertEquals(2, uiState.visibleGalleryMirrorsCount)

        VaultCleanExporter.hideFromGalleryReversible(context, "photo_001.gcf")
        assertFalse(VaultCleanExporter.isGalleryMirrorVisible(context, "photo_001.gcf"))
        assertEquals(1, VaultCleanExporter.getVisibleGalleryMirrorsCount(context))

        VaultCleanExporter.purgeExportedGalleryCopies(context)
        assertEquals(0, VaultCleanExporter.getVisibleGalleryMirrorsCount(context))
        assertTrue(VaultCleanExporter.listVisibleGalleryMirrorKeys(context).isEmpty())
    }

    @Test
    fun decodePreviewBitmapHandlesEmptyAndValidJpegSafely() {
        assertNull(decodePreviewBitmap(ByteArray(0)))

        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.GREEN)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()

        val decoded = decodePreviewBitmap(out.toByteArray(), maxDim = 2048)
        assertNotNull(decoded)
        assertEquals(120, decoded!!.width)
        assertEquals(80, decoded.height)
        decoded.recycle()
    }
}
