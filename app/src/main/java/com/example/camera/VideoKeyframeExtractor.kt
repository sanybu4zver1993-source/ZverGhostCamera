package com.example.camera

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.example.privacy.LocalSymbiosisCvEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * VideoKeyframeExtractor (0 KB APK bloat via Android MediaMetadataRetriever):
 * Safely converts an ephemeral decrypted MP4 file into compact EXIF-clean WebP keyframes
 * + a multi-NN LocalSymbiosisCvEngine summary across the full timeline.
 *
 * Hard Anti-Limit Guard:
 * - Optimal ceiling is <= 2 minutes (120s) and MAX_KEYFRAMES = 5.
 * - For longer videos (> 120s), takes 5 evenly-spaced representative keyframes so API quotas
 *   and device RAM/CPU on Helio G85 do not get exhausted.
 */
object VideoKeyframeExtractor {
    const val RECOMMENDED_MAX_SECONDS = 120
    const val MAX_KEYFRAMES = 5
    private const val TARGET_MAX_DIM = 960

    data class KeyframeImage(
        val timestampSec: Int,
        val bytes: ByteArray,
        val mimeType: String,
        val sharpnessScore: Int
    )

    data class KeyframeCvSummary(
        val timestampSec: Int,
        val sharpnessScore: Int,
        val avgLuma: Int,
        val isLowLight: Boolean,
        val isBlurry: Boolean,
        val facesCount: Int,
        val posePostureRu: String?,
        val objectLabels: List<String>,
        val sceneTags: List<String>,
        val extractedText: String,
        val osintRiskScore: Int,
        val osintWarnings: List<String>
    )

    data class ExtractedVideoPackage(
        val durationSec: Int,
        val wasLongVideoTrimmed: Boolean,
        val keyframes: List<KeyframeImage>,
        val leadReport: LocalSymbiosisCvEngine.SymbiosisReport?,
        val focusCropBytes: ByteArray?,
        val focusCropMimeType: String,
        val focusCropKind: String?,
        val keyframeSummaries: List<KeyframeCvSummary> = emptyList()
    )

    internal fun computeSampleTimestampsUs(durMs: Long, targetCount: Int): List<Long> {
        val safeDurMs = durMs.coerceAtLeast(1000L)
        val count = targetCount.coerceIn(1, MAX_KEYFRAMES)
        // Stay >=40ms shy of EOF so MediaMetadataRetriever tail sync doesn't return null
        val maxTsUs = ((safeDurMs - 40L).coerceAtLeast(0L)) * 1000L
        return List(count) { idx ->
            val frac = if (count == 1) 0.5 else (0.08 + (0.84 * idx / (count - 1)))
            (safeDurMs.toDouble() * frac * 1000.0).roundToLong().coerceIn(0L, maxTsUs)
        }.distinct()
    }

    fun formatTimestampMmSs(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    internal fun toKeyframeCvSummary(
        timestampSec: Int,
        report: LocalSymbiosisCvEngine.SymbiosisReport
    ): KeyframeCvSummary = KeyframeCvSummary(
        timestampSec = timestampSec,
        sharpnessScore = report.quality.sharpnessScore,
        avgLuma = report.quality.avgLuma,
        isLowLight = report.quality.isLowLight,
        isBlurry = report.quality.isBlurry,
        facesCount = report.faces.size,
        posePostureRu = if (report.pose.detected) report.pose.postureRu else null,
        objectLabels = report.objects.take(3).map { it.label },
        sceneTags = report.sceneTags.take(4).map { it.label },
        extractedText = report.extractedText.replace('\n', ' ').trim(),
        osintRiskScore = report.osintReport.riskScore,
        osintWarnings = report.osintReport.warnings
    )

    fun buildCompactVideoGeminiDossier(
        durationSec: Int,
        wasLongVideoTrimmed: Boolean,
        summaries: List<KeyframeCvSummary>,
        leadReport: LocalSymbiosisCvEngine.SymbiosisReport?
    ): String = buildString {
        val trimNote = if (wasLongVideoTrimmed) ", длинный ролик прорежен равномерно" else ""
        appendLine("[ТАЙМЛАЙН ВИДЕО: ${formatTimestampMmSs(durationSec)}, ключевых кадров: ${summaries.size}$trimNote]:")
        summaries.forEach { kf ->
            append("• ${formatTimestampMmSs(kf.timestampSec)}: свет=${if (kf.isLowLight) "ТЕМНО(${kf.avgLuma})" else "ОК(${kf.avgLuma})"}, резк=${kf.sharpnessScore}")
            if (kf.isBlurry) append("(смаз)")
            if (kf.facesCount > 0) append(", лиц=${kf.facesCount}")
            kf.posePostureRu?.let { append(", поза=$it") }
            if (kf.objectLabels.isNotEmpty()) append(", объекты=${kf.objectLabels.joinToString("/")}")
            if (kf.sceneTags.isNotEmpty()) append(", теги=${kf.sceneTags.take(3).joinToString("/")}")
            if (kf.extractedText.isNotBlank()) append(", OCR=\"${kf.extractedText.take(80)}\"")
            if (kf.osintRiskScore > 0) append(", риск=${kf.osintRiskScore}/100")
            appendLine()
        }
        if (leadReport != null) {
            append(LocalSymbiosisCvEngine.buildCompactGeminiDossier(leadReport))
        }
    }.trimEnd()

    fun aggregateVideoTimelineReport(
        durationSec: Int,
        wasLongVideoTrimmed: Boolean,
        summaries: List<KeyframeCvSummary>,
        leadReport: LocalSymbiosisCvEngine.SymbiosisReport?,
        userTask: String,
        fallbackReason: String? = null,
        systemPrompt: String? = null
    ): String = buildString {
        val intent = LocalSymbiosisCvEngine.classifyOfflineIntent(userTask, systemPrompt)
        if (!fallbackReason.isNullOrBlank()) {
            append("⚡ 6 МАЛИПУСИКОВ ОФЛАЙН • ВИДЕО (АВТО-ПОДХВАТ: $fallbackReason)")
        } else {
            append("⚡ 6 МАЛИПУСИКОВ ОФЛАЙН • ВИДЕО (0 БАЙТ В СЕТЬ)")
        }
        appendLine(" • [${intent.labelRu}]")
        appendLine("🎬 Длительность: ${formatTimestampMmSs(durationSec)} • Разобрано ключевых кадров: ${summaries.size}${if (wasLongVideoTrimmed) " (длинный ролик >2м равномерно сжат до $MAX_KEYFRAMES кадров)" else ""}")
        if (userTask.isNotBlank()) {
            appendLine("Запрос: «${userTask.trim().take(90)}»")
        }

        if (summaries.isNotEmpty()) {
            appendLine()
            appendLine("⏱️ [РАЗБОР ПО ТАЙМКОДАМ]:")
            summaries.forEach { kf ->
                val details = buildList {
                    if (kf.facesCount > 0) add("лиц: ${kf.facesCount}")
                    kf.posePostureRu?.let { add("поза: $it") }
                    if (kf.objectLabels.isNotEmpty()) add("объекты: ${kf.objectLabels.joinToString(", ")}")
                    if (kf.sceneTags.isNotEmpty()) add("теги: ${kf.sceneTags.take(3).joinToString(", ")}")
                    if (kf.extractedText.isNotBlank()) add("текст: «${kf.extractedText.take(64)}»")
                    if (kf.isLowLight) add("темновато (${kf.avgLuma})")
                    if (kf.isBlurry) add("смаз (${kf.sharpnessScore})") else add("резк=${kf.sharpnessScore}")
                    if (kf.osintRiskScore >= 30) add("⚠ риск ${kf.osintRiskScore}/100")
                }
                appendLine("• ${formatTimestampMmSs(kf.timestampSec)} -> ${details.joinToString(" • ")}")
            }

            val framesWithPeople = summaries.count { it.facesCount > 0 || it.posePostureRu != null }
            val maxFaces = summaries.maxOfOrNull { it.facesCount } ?: 0
            val uniqueTags = summaries.flatMap { it.sceneTags }.distinct().take(8)
            val uniqueObjects = summaries.flatMap { it.objectLabels }.distinct().take(6)
            val uniqueTexts = summaries.map { it.extractedText }.filter { it.isNotBlank() }.distinct()
            val maxRisk = summaries.maxOfOrNull { it.osintRiskScore } ?: 0
            val allWarnings = summaries.flatMap { it.osintWarnings }.distinct()
            val darkFrames = summaries.count { it.isLowLight }
            val blurryFrames = summaries.count { it.isBlurry }

            appendLine()
            appendLine("📊 [СВОДКА ПО ВСЕМУ РОЛИКУ]:")
            if (framesWithPeople > 0) {
                appendLine("• Люди/позы: замечены в $framesWithPeople из ${summaries.size} кадров (макс. лиц в кадре: $maxFaces).")
            } else {
                appendLine("• Люди/позы: явных лиц и скелетов на ключевых кадрах не найдено.")
            }
            if (uniqueObjects.isNotEmpty()) {
                appendLine("• Главные объекты: ${uniqueObjects.joinToString(", ")}")
            }
            if (uniqueTags.isNotEmpty()) {
                appendLine("• Теги сцен: ${uniqueTags.joinToString(", ")}")
            }
            if (uniqueTexts.isNotEmpty()) {
                appendLine("• Весь прочитанный текст (OCR): ${uniqueTexts.joinToString(" | ").take(320)}")
            } else if (intent == LocalSymbiosisCvEngine.OfflineTaskIntent.OCR_TEXT) {
                appendLine("• Читаемый текст (OCR) ни на одном ключевом кадре не найден.")
            }
            if (allWarnings.isNotEmpty() || maxRisk > 0) {
                appendLine("• Утечки/риски (макс. $maxRisk/100): ${allWarnings.ifEmpty { listOf("потенциальный засвет данных") }.joinToString("; ")}")
            }
            appendLine("• Картинка: тёмных кадров $darkFrames/${summaries.size}, смазанных $blurryFrames/${summaries.size}.")
        }

        if (leadReport != null) {
            appendLine()
            append("• [ВЕДУЩИЙ КАДР]: ${LocalSymbiosisCvEngine.buildSceneNarrativeInsightRu(leadReport)}")
        }
    }.trimEnd()

    suspend fun extractForAi(
        videoFile: File,
        extractBestRoiCrop: Boolean = true,
        applyAntiGlareIfDark: Boolean = true
    ): ExtractedVideoPackage = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val decodedFrames = mutableListOf<Pair<Int, Bitmap>>()
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 3000L
            val durationSec = (durMs / 1000L).toInt().coerceAtLeast(1)
            val wasTrimmed = durationSec > RECOMMENDED_MAX_SECONDS

            val targetCount = when {
                durationSec <= 6 -> 2
                durationSec <= 25 -> 3
                durationSec <= 65 -> 4
                else -> MAX_KEYFRAMES
            }

            val timestampsUs = computeSampleTimestampsUs(durMs, targetCount)

            for (tsUs in timestampsUs) {
                val raw = try {
                    retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST)
                } catch (_: Exception) {
                    null
                }
                if (raw != null) {
                    val scaled = downscaleIfNeeded(raw, TARGET_MAX_DIM)
                    if (scaled !== raw) raw.recycle()
                    decodedFrames.add((tsUs / 1_000_000L).toInt() to scaled)
                }
            }

            if (decodedFrames.isEmpty()) {
                throw IllegalStateException("Не удалось извлечь ключевые кадры из видео")
            }

            val encoded = mutableListOf<KeyframeImage>()
            val summaries = mutableListOf<KeyframeCvSummary>()
            val reports = mutableListOf<LocalSymbiosisCvEngine.SymbiosisReport>()
            var sharpestIdx = 0
            var bestScore = -1

            decodedFrames.forEachIndexed { idx, (tsSec, bmp) ->
                val report = LocalSymbiosisCvEngine.analyzeSymbiosis(
                    bitmap = bmp,
                    includeForegroundCoverage = false
                )
                reports.add(report)
                summaries.add(toKeyframeCvSummary(tsSec, report))

                val quality = report.quality
                if (quality.sharpnessScore > bestScore) {
                    bestScore = quality.sharpnessScore
                    sharpestIdx = idx
                }
                val workBmp = if (applyAntiGlareIfDark && quality.isLowLight) {
                    ExifStripper.applyContrastDehaze(bmp)
                } else {
                    bmp
                }
                val proc = ExifStripper.processBitmapClean(
                    sourceBitmap = workBmp,
                    recycleSource = false,
                    preset = ExifStripper.CompressionPreset.ULTRA_TINY,
                    antiPrnu = false
                )
                if (workBmp !== bmp) workBmp.recycle()

                encoded.add(
                    KeyframeImage(
                        timestampSec = tsSec,
                        bytes = proc.cleanBytes,
                        mimeType = if (proc.isWebP) "image/webp" else "image/jpeg",
                        sharpnessScore = quality.sharpnessScore
                    )
                )
            }

            val sharpestBmp = decodedFrames[sharpestIdx].second
            val leadReport = reports[sharpestIdx]

            var cropBytes: ByteArray? = null
            var cropMime = "image/webp"
            var cropKind: String? = null
            if (extractBestRoiCrop) {
                val roi = leadReport.bestRoiRegion()
                if (roi != null) {
                    val cropRes = ExifStripper.extractRegionCropClean(
                        sourceBitmap = sharpestBmp,
                        normalizedRect = roi,
                        paddingRatio = 0.40f,
                        applyAntiGlare = true,
                        maxCropDim = 640
                    )
                    if (cropRes != null) {
                        cropBytes = cropRes.cleanBytes
                        cropMime = if (cropRes.isWebP) "image/webp" else "image/jpeg"
                        cropKind = leadReport.bestRoiKindLabel()
                    }
                }
            }

            ExtractedVideoPackage(
                durationSec = durationSec,
                wasLongVideoTrimmed = wasTrimmed,
                keyframes = encoded,
                leadReport = leadReport,
                focusCropBytes = cropBytes,
                focusCropMimeType = cropMime,
                focusCropKind = cropKind,
                keyframeSummaries = summaries
            )
        } finally {
            try { retriever.release() } catch (_: Exception) {}
            decodedFrames.forEach { (_, b) -> if (!b.isRecycled) b.recycle() }
        }
    }

    private fun downscaleIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
        val w = bmp.width
        val h = bmp.height
        val curMax = max(w, h)
        if (curMax <= maxDim) return bmp
        val ratio = maxDim.toFloat() / curMax.toFloat()
        val nw = (w * ratio).roundToInt().coerceAtLeast(1)
        val nh = (h * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, nw, nh, true)
    }
}
