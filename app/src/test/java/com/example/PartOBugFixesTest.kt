package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AutomationRouter
import com.example.assist.ByokManager
import com.example.camera.ExifStripper
import com.example.camera.MultiFrameStacker
import com.example.camera.PhotoIqEngine
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.StorageBudget
import com.example.security.ZverPrefs
import com.example.ui.CameraTelemetryState
import com.example.ui.CameraTopHudAndDrawer
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultDialog
import com.example.ui.VikaAiSheet
import com.example.ui.formatCloudErrorForUserRu
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartOBugFixesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        try {
            val startupProvider = androidx.startup.InitializationProvider()
            val startupInfo = android.content.pm.ProviderInfo().apply {
                authority = "${context.packageName}.androidx-startup"
                packageName = context.packageName
            }
            startupProvider.attachInfo(context, startupInfo)

            val mlKitProvider = com.google.mlkit.common.internal.MlKitInitProvider()
            val mlKitInfo = android.content.pm.ProviderInfo().apply {
                authority = "${context.packageName}.mlkitinitprovider"
                packageName = context.packageName
            }
            mlKitProvider.attachInfo(context, mlKitInfo)
        } catch (_: Throwable) {}

        StorageBudget.availableBytesProviderOverride = { 4L * 1024L * 1024L * 1024L }
        ZverPrefs.setRamOnlyMode(context, false)
        ZverPrefs.clearLastCrashBreadcrumb(context)
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        MonoVaultEngine.getContainerFile(context).delete()
        ByokManager.clearSessionMemory()

        val keyMap = mutableMapOf<String, SecretKey>()
        MonoVaultEngine.testAesKeyProvider = { alias ->
            keyMap.getOrPut(alias) {
                KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
            }
        }
        MonoVaultEngine.testSigningKeyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
    }

    @After
    fun tearDown() {
        StorageBudget.availableBytesProviderOverride = null
        MonoVaultEngine.testAesKeyProvider = null
        MonoVaultEngine.testSigningKeyPair = null
        ZverPrefs.setRamOnlyMode(context, false)
        ZverPrefs.clearLastCrashBreadcrumb(context)
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        MonoVaultEngine.getContainerFile(context).delete()
        ByokManager.clearSessionMemory()
    }

    @Test
    fun vaultDialog_galleryExportRequiresExplicitConfirmation_andCancelAborts() {
        GhostCryptoVault.setupVaultPins(context, "1234".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())
        ZverPrefs.setRamOnlyMode(context, true)

        val bmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(30, 140, 210))
        val cleanBytes = ExifStripper.processBitmapClean(
            sourceBitmap = bmp,
            recycleSource = true,
            preset = ExifStripper.CompressionPreset.BALANCED,
            antiPrnu = false
        ).cleanBytes
        GhostCryptoVault.addRamShot(cleanBytes, isVideo = false)

        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("RAM_", substring = true).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithText("В ГАЛЕРЕЮ").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("vault_export_gallery_btn")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ВЫГРУЗИТЬ В ОТКРЫТУЮ ГАЛЕРЕЮ?").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_confirm_gallery_export_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vault_cancel_gallery_export_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithText("ВЫГРУЗИТЬ В ОТКРЫТУЮ ГАЛЕРЕЮ?").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun exifStripper_stripBasedAntiPrnuCascade_preservesDimensionsAndZeroMetadata() {
        val src = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(src)
        val paint = Paint().apply { color = Color.rgb(120, 180, 95) }
        canvas.drawRect(0f, 0f, 320f, 240f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(40f, 40f, 200f, 160f, paint)

        val result = ExifStripper.processBitmapClean(
            sourceBitmap = src,
            recycleSource = false,
            preset = ExifStripper.CompressionPreset.BALANCED,
            antiPrnu = true
        )
        try {
            assertTrue(result.cleanBytes.isNotEmpty())
            assertEquals(320, result.width)
            assertEquals(240, result.height)
            assertEquals(0, result.audit.metadataBytes)
            assertTrue(result.audit.isClean)
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    @Test
    fun vikaAiSheet_offlineMalyupusiki_withNoCameraAndNoBitmap_reportsExplicitErrorNeverSilent() {
        composeTestRule.setContent {
            VikaAiSheet(
                externalBitmap = null,
                onCaptureOfflineBitmap = { null },
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("⚡ Малипусики Офлайн").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            ByokManager.getChatHistory().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        val entry = ByokManager.getChatHistory().first()
        assertTrue(entry.isError)
        assertTrue(entry.engineBadge.contains("НЕТ КАДРА"))
        assertTrue(entry.replyText.contains("Сенсор камеры не отдал кадр"))
        composeTestRule.onNodeWithText("Сенсор камеры не отдал кадр", substring = true).assertIsDisplayed()
    }

    @Test
    fun vikaAiSheet_offlineMalyupusiki_withReadyFrame_producesReadableReport() {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { color = Color.DKGRAY }
        c.drawRect(0f, 0f, 128f, 128f, p)
        p.color = Color.YELLOW
        c.drawCircle(64f, 64f, 28f, p)

        try {
            composeTestRule.setContent {
                VikaAiSheet(
                    externalBitmap = bmp,
                    onStatusMessage = {},
                    onDismiss = {}
                )
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText("⚡ Малипусики Офлайн").performClick()
            composeTestRule.waitUntil(timeoutMillis = 8_000L) {
                ByokManager.getChatHistory().isNotEmpty()
            }
            composeTestRule.waitForIdle()

            val entry = ByokManager.getChatHistory().first()
            assertFalse(entry.isError)
            assertTrue(entry.replyText.contains("Разбор кадра"))
            assertTrue(
                composeTestRule.onAllNodesWithText("Разбор кадра", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            )
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    @Test
    fun formatCloudErrorForUserRu_explainsAllCommonErrorsInPlainRussian() {
        val directCfg = ByokManager.ProxyTransportConfig(ByokManager.TransportMode.DIRECT_TLS)
        val torCfg = ByokManager.ProxyTransportConfig(ByokManager.TransportMode.TOR_ORBOT_SOCKS5, "127.0.0.1", 9050)

        val err429 = formatCloudErrorForUserRu("HTTP 429 RESOURCE_EXHAUSTED", "gemini-3-flash-preview", directCfg)
        assertTrue(err429.contains("исчерпала лимит") && err429.contains("429"))

        val err401 = formatCloudErrorForUserRu("HTTP 401 Unauthorized", "gemini-2.5-flash", directCfg)
        assertTrue(err401.contains("Ключ не принят") && err401.contains("401/403"))

        val err404 = formatCloudErrorForUserRu("HTTP 404 Not Found", "gemini-bad", directCfg)
        assertTrue(err404.contains("не найдена") && err404.contains("404"))

        val err503 = formatCloudErrorForUserRu("HTTP 503 high demand", "gemini-3-flash-preview", directCfg)
        assertTrue(err503.contains("перегружены") && err503.contains("5xx"))

        val errTor = formatCloudErrorForUserRu("Failed to connect SOCKS5 connection refused", "gemini-2.5-flash", torCfg)
        assertTrue(errTor.contains("127.0.0.1:9050") && errTor.contains("Orbot"))

        val errTimeout = formatCloudErrorForUserRu("SocketTimeoutException timeout", "gemini-2.5-flash", directCfg)
        assertTrue(errTimeout.contains("Превышено время ожидания"))

        val errDns = formatCloudErrorForUserRu("Unable to resolve host generativelanguage.googleapis.com", "gemini-2.5-flash", directCfg)
        assertTrue(errDns.contains("DNS или интернет"))
    }

    @Test
    fun vikaAiSheet_analyticsTabShowsNetworkErrors_andKeysTabClarifiesBananaModelName() {
        ByokManager.recordHttpLog(
            method = "POST",
            endpoint = "/v1beta/models/gemini-3-flash-preview:generateContent",
            httpCode = 429,
            latencyMs = 15032L,
            detail = "Quota exceeded for model gemini-3-flash-preview"
        )
        ByokManager.saveDiscoveredModels(
            context,
            listOf(
                ByokManager.DiscoveredModel(
                    id = "gemini-2.5-flash-image",
                    displayName = "Nano Banana 2",
                    description = "Fast multimodal",
                    inputTokenLimit = 65_536,
                    outputTokenLimit = 8_192
                )
            )
        )

        composeTestRule.setContent {
            VikaAiSheet(
                externalBitmap = null,
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("📊 Стата").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vika_analytics_errors_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Код 429 (15032 мс)", substring = true).assertIsDisplayed()

        composeTestRule.onNodeWithText("🔑 Ключи").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("gemini-2.5-flash-image").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("название от Google, рабочая модель: gemini-2.5-flash-image", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun settingsDialog_showsPlainHygieneCrashCopyButton_andExplicitTermuxBroadcastPackage() {
        ZverPrefs.recordLastCrashBreadcrumb(context, "VerifyError: sample test trace for copy")

        composeTestRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_hygiene_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("copy_crash_breadcrumb_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copied.contains("VerifyError: sample test trace for copy"))

        composeTestRule.onNodeWithText("⚡ Termux и Скрипты").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_termux_cmds_header").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("-p ${context.packageName}", substring = true)[0]
            .performScrollTo()
            .assertIsDisplayed()

        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).clearBroadcastIntents()
        composeTestRule.onNodeWithTag("settings_test_capture_broadcast").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val sent = shadowOf(app).broadcastIntents.firstOrNull {
            it.action == AutomationRouter.ACTION_TRIGGER_CAPTURE
        }
        assertNotNull(sent)
        assertEquals(context.packageName, sent?.`package`)
    }

    @Test
    fun cameraTopHud_rendersVaultAndRamPillsCleanly() {
        composeTestRule.setContent {
            CameraTopHudAndDrawer(
                ramMode = false,
                compressionPreset = ExifStripper.CompressionPreset.BALANCED,
                isAssistModeActive = false,
                hasByokKey = false,
                isTorchActive = false,
                isToolsDrawerOpen = false,
                activeToolsCount = 0,
                isTopOverflowMenuOpen = false,
                isProPanelExpanded = false,
                isHistogramEnabled = false,
                isZebraEnabled = false,
                zebraThreshold = 235,
                isFocusPeakingEnabled = false,
                isFalseColorEnabled = false,
                isDocumentModeActive = false,
                isDcpDehazeActive = false,
                isAutoShutterEnabled = false,
                isFocusBracketingActive = false,
                timerSeconds = 0,
                isVoiceControlActive = false,
                photoIqProfile = PhotoIqEngine.PhotoIqProfile.OFF,
                multiFrameMode = null,
                showPcbLabDialog = false,
                isAudioWatcherActive = false,
                audioThresholdDbfs = -20.0,
                isGyroEisEnabled = false,
                isRetroScanning = false,
                isTimeLapseRecording = false,
                timeLapseIntervalMs = 2000L,
                isCapturing = false,
                isRecordingVideo = false,
                lastStatusMessage = null,
                telemetry = CameraTelemetryState(),
                onToggleTorch = {},
                onToggleDrawer = {},
                onCloseDrawer = {},
                onFlipCamera = {},
                onOpenOverflowMenu = {},
                onDismissOverflowMenu = {},
                onOpenSettings = {},
                onToggleProPanel = {},
                onToggleHistogram = {},
                onToggleZebra = {},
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
                onCyclePhotoIq = {},
                onCycleMultiFrame = {},
                onOpenPcbLab = {},
                onToggleAudioWatcher = {},
                onToggleGyroEis = {},
                onTriggerRetroScan = {},
                onToggleTimeLapse = {},
                onOpenSelfTest = {},
                onOpenVikaSheet = {},
                onOpenPanicShred = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("СЕЙФ • ", substring = true).assertIsDisplayed()
    }
}
