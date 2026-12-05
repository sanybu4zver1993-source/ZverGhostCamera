package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.privacy.ObscuraVideoProcessor
import com.example.privacy.OfflinePrivacyEngine
import com.example.security.CamouflageManager
import com.example.security.ZverPrefs
import com.example.ui.DecoyCalculatorScreen
import com.example.ui.PrivacyEditorDialog
import com.example.visor.VisorYuvPacker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartNObscuraVideoAndCamoTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CamouflageManager.setCamouflage(context, CamouflageManager.CamouflageMode.ZVER)
        ZverPrefs.setAlwaysCalculatorGateEnabled(context, false)
    }

    @After
    fun tearDown() {
        CamouflageManager.setCamouflage(context, CamouflageManager.CamouflageMode.ZVER)
        ZverPrefs.setAlwaysCalculatorGateEnabled(context, false)
    }

    @Test
    fun offlinePrivacyEngine_perZoneStyleFullFrameColorizePixelateAndInvertKeepOnly() {
        val src = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 100, 200))
        }
        try {
            // 1) Full-frame inverse check
            val invFrame = OfflinePrivacyEngine.applyFullFrameEffects(
                src,
                OfflinePrivacyEngine.FullFrameEffectConfig(
                    colorEffect = OfflinePrivacyEngine.ColorEffectMode.INVERSE,
                    colorIntensity = 1.0f
                )
            )
            val invPx = invFrame.getPixel(60, 60)
            assertTrue(Color.red(invPx) > 190)
            assertTrue(Color.blue(invPx) < 80)
            invFrame.recycle()

            // 2) Full-frame Blue tint + pixelate
            val blueFrame = OfflinePrivacyEngine.applyFullFrameEffects(
                src,
                OfflinePrivacyEngine.FullFrameEffectConfig(
                    fullPixelateBlockSize = 16,
                    colorEffect = OfflinePrivacyEngine.ColorEffectMode.COLORIZE_BLUE,
                    colorIntensity = 0.9f
                )
            )
            val bPx = blueFrame.getPixel(60, 60)
            assertTrue(Color.blue(bPx) > Color.red(bPx))
            blueFrame.recycle()

            // 3) Per-zone mixed styles + invertMode keep-only
            val zoneA = OfflinePrivacyEngine.NormalizedRegion(
                id = "z_black",
                rect = RectF(0.1f, 0.1f, 0.4f, 0.4f),
                kind = OfflinePrivacyEngine.RegionKind.MANUAL,
                style = OfflinePrivacyEngine.RedactionStyle.BLACKOUT
            )
            val zoneB = OfflinePrivacyEngine.NormalizedRegion(
                id = "z_inv",
                rect = RectF(0.6f, 0.6f, 0.9f, 0.9f),
                kind = OfflinePrivacyEngine.RegionKind.MANUAL,
                style = OfflinePrivacyEngine.RedactionStyle.INVERSE
            )
            val mixed = OfflinePrivacyEngine.applyRedactions(
                source = src,
                regions = listOf(zoneA, zoneB),
                style = OfflinePrivacyEngine.RedactionStyle.PIXELATE,
                invertMode = false
            )
            assertEquals(Color.BLACK, mixed.getPixel(25, 25))
            assertTrue(Color.red(mixed.getPixel(90, 90)) > 190)
            assertEquals(Color.rgb(40, 100, 200), mixed.getPixel(115, 5))
            mixed.recycle()

            val keepOnly = OfflinePrivacyEngine.applyRedactions(
                source = src,
                regions = listOf(zoneA),
                style = OfflinePrivacyEngine.RedactionStyle.BLACKOUT,
                invertMode = true
            )
            // Inside zoneA stays original; outside becomes black
            assertEquals(Color.rgb(40, 100, 200), keepOnly.getPixel(25, 25))
            assertEquals(Color.BLACK, keepOnly.getPixel(95, 95))
            keepOnly.recycle()
        } finally {
            src.recycle()
        }
    }

    @Test
    fun offlinePrivacyEngine_cornerAndEdgeHandleDetectionAndResize() {
        val rect = RectF(0.20f, 0.20f, 0.60f, 0.60f)
        assertEquals(
            OfflinePrivacyEngine.RegionHandle.TOP_LEFT,
            OfflinePrivacyEngine.detectRegionHandle(rect, 0.21f, 0.21f)
        )
        assertEquals(
            OfflinePrivacyEngine.RegionHandle.BOTTOM_RIGHT,
            OfflinePrivacyEngine.detectRegionHandle(rect, 0.59f, 0.59f)
        )
        assertEquals(
            OfflinePrivacyEngine.RegionHandle.LEFT,
            OfflinePrivacyEngine.detectRegionHandle(rect, 0.20f, 0.40f)
        )
        assertEquals(
            OfflinePrivacyEngine.RegionHandle.BODY,
            OfflinePrivacyEngine.detectRegionHandle(rect, 0.40f, 0.40f)
        )

        val resizedBr = OfflinePrivacyEngine.resizeRegionByHandle(
            rect,
            OfflinePrivacyEngine.RegionHandle.BOTTOM_RIGHT,
            dxNorm = 0.15f,
            dyNorm = -0.10f
        )
        assertEquals(0.20f, resizedBr.left, 0.001f)
        assertEquals(0.20f, resizedBr.top, 0.001f)
        assertEquals(0.75f, resizedBr.right, 0.001f)
        assertEquals(0.50f, resizedBr.bottom, 0.001f)
    }

    @Test
    fun obscuraVideoProcessor_safeMissingInputAndEvenYuvDimensions() {
        val missing = File(context.cacheDir, "does_not_exist_obscura.mp4")
        val out = File(context.cacheDir, "obscura_out_should_fail.mp4")
        val info = ObscuraVideoProcessor.inspectVideoFile(missing)
        assertEquals(0L, info.durationMs)
        val res = ObscuraVideoProcessor.processVideoOffline(
            context = context,
            inputMp4 = missing,
            outputMp4 = out,
            regions = emptyList(),
            style = OfflinePrivacyEngine.RedactionStyle.PIXELATE,
            invertMode = false
        )
        assertFalse(res.success)

        val (w, h) = VisorYuvPacker.computeTargetDimensions(1081, 1923, maxLongSide = 720)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        assertTrue(h <= 720)
        assertNotEquals(0, w)
    }

    @Test
    fun camouflageManager_allFiveAliasesAndCalculatorGateRules() {
        assertEquals(5, CamouflageManager.CamouflageMode.entries.size)
        val manifestMap = CamouflageManager.verifyManifestAliases(context)
        assertTrue(manifestMap.values.all { it })
        assertEquals("MainActivityWeather", CamouflageManager.CamouflageMode.WEATHER.aliasSuffix)
        assertEquals("MainActivityNotes", CamouflageManager.CamouflageMode.NOTES.aliasSuffix)

        // Default ZVER with flag off -> false
        assertFalse(CamouflageManager.shouldShowCalculatorGate(context))

        // Always-calc flag forces calculator gate even under ZVER icon
        ZverPrefs.setAlwaysCalculatorGateEnabled(context, true)
        assertTrue(CamouflageManager.shouldShowCalculatorGate(context))
        ZverPrefs.setAlwaysCalculatorGateEnabled(context, false)

        // Every disguised mode (Calculator, System Tools, Weather, Notes) ALWAYS forces Calculator gate
        listOf(
            CamouflageManager.CamouflageMode.CALCULATOR,
            CamouflageManager.CamouflageMode.SYSTEM_TOOLS,
            CamouflageManager.CamouflageMode.WEATHER,
            CamouflageManager.CamouflageMode.NOTES
        ).forEach { mode ->
            CamouflageManager.setCamouflage(context, mode)
            assertTrue("Expected calculator gate for ${mode.name}", CamouflageManager.shouldShowCalculatorGate(context))
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun decoyCalculator_93Plus93InstantPreviewAndResultWithoutUnlock() {
        var unlocked = false
        composeRule.setContent {
            DecoyCalculatorScreen(onUnlocked = { unlocked = true })
        }
        composeRule.waitForIdle()

        listOf("9", "3", "+", "9", "3").forEach { key ->
            composeRule.onNodeWithTag("calc_btn_$key").performClick()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("calc_live_preview")
            .assertIsDisplayed()
            .assertTextContains("= 186")

        composeRule.onNodeWithTag("calc_btn_=").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("calc_display")
            .assertIsDisplayed()
            .assertTextContains("186")
        assertFalse(unlocked)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun mainActivity_underWeatherCamouflage_launchesCalculatorDecoy() {
        CamouflageManager.setCamouflage(context, CamouflageManager.CamouflageMode.WEATHER)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertTrue(CamouflageManager.shouldShowCalculatorGate(activity))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun privacyEditorDialog_narrowScreen_exposesColorizePixelateVideoPickerAnd48dpButtons() {
        val bmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GRAY)
        }
        try {
            composeRule.setContent {
                PrivacyEditorDialog(
                    sourceBitmap = bmp,
                    onDismiss = {},
                    onSavedToVault = {}
                )
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("obscura_pick_media_btn").assertIsDisplayed()
            composeRule.onNodeWithTag("obscura_save_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeRule.onNodeWithTag("obscura_gallery_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeRule.onNodeWithTag("obscura_share_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)

            composeRule.onNodeWithTag("obscura_deck_effects").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("obscura_color_colorize_blue").assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("obscura_full_pixel_slider").assertIsDisplayed()
            composeRule.onNodeWithTag("obscura_preset_hide_around").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
        } finally {
            bmp.recycle()
        }
    }
}
