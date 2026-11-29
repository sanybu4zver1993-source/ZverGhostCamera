package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.performClick
import com.example.camera.CaptureManager
import com.example.camera.VideoKeyframeExtractor
import com.example.ui.VikaAiSheet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartHVideoAndPolishTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun videoKeyframeExtractor_computeSampleTimestampsUs_preventsIntOverflowOnLongVideos() {
        // 40 minutes = 2,400,000 ms -> ~2.2e9 us (> Int.MAX_VALUE!)
        val fortyMinMs = 40L * 60L * 1000L
        val timestamps = VideoKeyframeExtractor.computeSampleTimestampsUs(fortyMinMs, 5)
        assertEquals(5, timestamps.size)
        assertTrue(timestamps.all { it > 0L && it < fortyMinMs * 1000L })
        assertTrue(timestamps.zipWithNext().all { (a, b) -> b > a })
        // Last keyframe must sit past 35 minutes (~36:48) instead of wrapping negative
        assertTrue(timestamps.last() > 35L * 60L * 1_000_000L)

        // Short 1-second video deduplicates cleanly
        val shortTimestamps = VideoKeyframeExtractor.computeSampleTimestampsUs(1000L, 2)
        assertTrue(shortTimestamps.isNotEmpty())
        assertTrue(shortTimestamps.all { it in 0L..960_000L })
    }

    @Test
    fun videoKeyframeExtractor_aggregateTimelineAndGeminiDossier_includesAllKeyframes() {
        val summaries = listOf(
            VideoKeyframeExtractor.KeyframeCvSummary(
                timestampSec = 3,
                sharpnessScore = 24,
                avgLuma = 128,
                isLowLight = false,
                isBlurry = false,
                facesCount = 1,
                posePostureRu = "стоит",
                objectLabels = listOf("Person"),
                sceneTags = listOf("Indoor", "Room"),
                extractedText = "EXIT 04",
                osintRiskScore = 45,
                osintWarnings = listOf("Лицо в кадре")
            ),
            VideoKeyframeExtractor.KeyframeCvSummary(
                timestampSec = 135,
                sharpnessScore = 11,
                avgLuma = 38,
                isLowLight = true,
                isBlurry = true,
                facesCount = 0,
                posePostureRu = null,
                objectLabels = listOf("Car"),
                sceneTags = listOf("Street", "Night"),
                extractedText = "AB1234CD",
                osintRiskScore = 70,
                osintWarnings = listOf("Госномер авто")
            )
        )

        val offlineReport = VideoKeyframeExtractor.aggregateVideoTimelineReport(
            durationSec = 150,
            wasLongVideoTrimmed = true,
            summaries = summaries,
            leadReport = null,
            userTask = "Проверить на утечки и лица",
            fallbackReason = "HTTP 503"
        )
        assertTrue(offlineReport.contains("АВТО-ПОДХВАТ: HTTP 503"))
        assertTrue(offlineReport.contains("00:03"))
        assertTrue(offlineReport.contains("02:15"))
        assertTrue(offlineReport.contains("EXIT 04"))
        assertTrue(offlineReport.contains("AB1234CD"))
        assertTrue(offlineReport.contains("Госномер авто"))
        assertTrue(offlineReport.contains("тёмных кадров 1/2"))
        assertTrue(offlineReport.contains("смазанных 1/2"))

        val dossier = VideoKeyframeExtractor.buildCompactVideoGeminiDossier(
            durationSec = 150,
            wasLongVideoTrimmed = true,
            summaries = summaries,
            leadReport = null
        )
        assertTrue(dossier.contains("[ТАЙМЛАЙН ВИДЕО: 02:30, ключевых кадров: 2, длинный ролик прорежен равномерно]"))
        assertTrue(dossier.contains("00:03"))
        assertTrue(dossier.contains("02:15"))
        assertTrue(dossier.contains("AB1234CD"))
    }

    @Test
    fun captureManager_buildTwoStageFrameFromBitmap_buildsCleanFrameWithoutRecyclingSource() = runBlocking {
        val src = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        val c = Canvas(src)
        c.drawColor(Color.DKGRAY)
        val p = Paint().apply { color = Color.WHITE; textSize = 24f }
        c.drawText("ZVER-TEST", 20f, 60f, p)

        try {
            val res = CaptureManager.buildTwoStageFrameFromBitmap(
                sourceBitmap = src,
                applyClahe = false,
                detectFaceCrop = false,
                isolateBackground = false
            )
            assertFalse("Caller bitmap must stay alive", src.isRecycled)
            assertTrue(res.fullBytes.isNotEmpty())
            assertTrue(res.fullMimeType == "image/webp" || res.fullMimeType == "image/jpeg")
            assertFalse(res.backgroundIsolated)
            assertTrue(res.symbiosisReport == null)

            val resClahe = CaptureManager.buildTwoStageFrameFromBitmap(
                sourceBitmap = src,
                applyClahe = true,
                detectFaceCrop = false,
                isolateBackground = false
            )
            assertFalse("Caller bitmap must stay alive after CLAHE", src.isRecycled)
            assertTrue(resClahe.fullBytes.isNotEmpty())
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    @Test
    fun vikaAiSheet_videoFileMode_narrow360dp_rendersVideoPreviewBarAndControlsCleanly() {
        val tempVid = File.createTempFile("zver_vid_test_", ".mp4")
        tempVid.writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70, 0x34, 0x32))
        var dismissed = false
        try {
            composeTestRule.setContent {
                VikaAiSheet(
                    externalVideoFile = tempVid,
                    onStatusMessage = {},
                    onDismiss = { dismissed = true }
                )
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("vika_video_preview_bar").assertIsDisplayed()
            composeTestRule.onNodeWithText("ВИДЕО ИЗ СЕЙФА ГОТОВО").assertIsDisplayed()
            composeTestRule.onNodeWithText("🎬 ВИДЕО (≤2м / 5к)").assertIsDisplayed()
            composeTestRule.onNodeWithText("🎯 +КРОП").assertIsDisplayed()
            composeTestRule.onNodeWithText("Режим разбора видео:", substring = true).assertIsDisplayed()
            composeTestRule.onNodeWithTag("vika_sheet_close")
                .assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            composeTestRule.waitForIdle()
            assertTrue(dismissed)
        } finally {
            tempVid.delete()
        }
    }
}
