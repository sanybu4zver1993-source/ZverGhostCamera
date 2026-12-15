package com.example.privacy

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.example.camera.Mp4Sanitizer
import com.example.security.ZverPrefs
import com.example.visor.VisorYuvPacker
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ObscuraVideoProcessor:
 * 100% offline video frame anonymizer & color stylizer for Zver Camera (ObscuraCam video core).
 * - Inspects duration/resolution/rotation via MediaMetadataRetriever without loading video into RAM.
 * - Extracts smooth bounded preview frames for interactive timeline scrubbing & playback preview.
 * - Transcodes H.264 video frames offline through [OfflinePrivacyEngine.applyRedactions],
 *   copies the original AAC audio track 1:1 (zero quality loss), and scrubs MP4 atoms via [Mp4Sanitizer].
 */
object ObscuraVideoProcessor {

    data class VideoInfo(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val rotationDeg: Int,
        val hasAudio: Boolean
    )

    data class VideoProcessResult(
        val success: Boolean,
        val outputFile: File,
        val framesProcessed: Int,
        val hasAudio: Boolean,
        val detailRu: String
    )

    fun inspectVideoFile(file: File): VideoInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            readMmrInfo(mmr)
        } catch (_: Exception) {
            VideoInfo(0L, 0, 0, 0, false)
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun inspectVideoUri(context: Context, uri: Uri): VideoInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            readMmrInfo(mmr)
        } catch (_: Exception) {
            VideoInfo(0L, 0, 0, 0, false)
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun readMmrInfo(mmr: MediaMetadataRetriever): VideoInfo {
        val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val rawW = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val rawH = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val hasAudio = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) ?: "").equals("yes", ignoreCase = true)
        val uprightSwap = rot == 90 || rot == 270
        return VideoInfo(
            durationMs = dur.coerceAtLeast(0L),
            width = if (uprightSwap) rawH else rawW,
            height = if (uprightSwap) rawW else rawH,
            rotationDeg = rot,
            hasAudio = hasAudio
        )
    }

    fun extractFrameAtMs(
        file: File,
        timeMs: Long,
        maxDim: Int = 960
    ): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val bmp = mmr.getFrameAtTime(
                (timeMs.coerceAtLeast(0L)) * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST
            ) ?: mmr.getFrameAtTime(
                (timeMs.coerceAtLeast(0L)) * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: return null
            val bounded = OfflinePrivacyEngine.createPreviewBitmap(bmp, maxDim = maxDim)
            if (bounded !== bmp && !bmp.isRecycled) bmp.recycle()
            bounded
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    /**
     * Copies a user-picked video [uri] into a temporary local file inside cacheDir
     * (caller must shred via GhostCryptoVault.shredFile when closed).
     */
    fun copyUriToTempVideoFile(context: Context, uri: Uri, destFile: File): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { ins ->
                destFile.outputStream().use { outs ->
                    ins.copyTo(outs, bufferSize = 64 * 1024)
                    outs.fd.sync()
                }
            } != null && destFile.exists() && destFile.length() > 0L
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Converts an Android [Image] in YUV_420_888 to an upright ARGB_8888 [Bitmap].
     */
    fun yuv420ImageToUprightBitmap(image: Image, rotationDeg: Int): Bitmap {
        val w = image.width
        val h = image.height
        val planes = image.planes
        val yBuf = planes[0].buffer
        val uBuf = planes[1].buffer
        val vBuf = planes[2].buffer
        val yRowStride = planes[0].rowStride
        val yPixStride = planes[0].pixelStride
        val uRowStride = planes[1].rowStride
        val uPixStride = planes[1].pixelStride
        val vRowStride = planes[2].rowStride
        val vPixStride = planes[2].pixelStride

        val argb = IntArray(w * h)
        for (j in 0 until h) {
            val yRowBase = j * yRowStride
            val uvRow = j ushr 1
            val uRowBase = uvRow * uRowStride
            val vRowBase = uvRow * vRowStride
            val outRow = j * w
            for (i in 0 until w) {
                val yIdx = (yRowBase + i * yPixStride).coerceIn(0, yBuf.limit() - 1)
                val uvCol = i ushr 1
                val uIdx = (uRowBase + uvCol * uPixStride).coerceIn(0, uBuf.limit() - 1)
                val vIdx = (vRowBase + uvCol * vPixStride).coerceIn(0, vBuf.limit() - 1)

                val y = (yBuf.get(yIdx).toInt() and 0xFF)
                val u = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                val v = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                val y1192 = 1192 * max(0, y - 16)
                val r = ((y1192 + 1634 * v) shr 10).coerceIn(0, 255)
                val g = ((y1192 - 833 * v - 400 * u) shr 10).coerceIn(0, 255)
                val b = ((y1192 + 2066 * u) shr 10).coerceIn(0, 255)
                argb[outRow + i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val rawBmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
        val normRot = ((rotationDeg % 360) + 360) % 360
        if (normRot == 0) return rawBmp
        val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, w, h, matrix, false)
        rawBmp.recycle()
        return rotated
    }

    data class VideoExportRecommendation(
        val maxLongSide: Int,
        val targetFps: Int,
        val isLongClipWarning: Boolean,
        val labelRu: String
    )

    fun recommendExportSettings(info: VideoInfo): VideoExportRecommendation {
        val sec = info.durationMs / 1000L
        return when {
            sec >= 30L -> VideoExportRecommendation(
                maxLongSide = 540,
                targetFps = 15,
                isLongClipWarning = true,
                labelRu = "540p • 15 fps (ускорено для длинного ролика ${sec}с)"
            )
            sec >= 15L -> VideoExportRecommendation(
                maxLongSide = 720,
                targetFps = 18,
                isLongClipWarning = false,
                labelRu = "720p • 18 fps (баланс для ${sec}с)"
            )
            else -> VideoExportRecommendation(
                maxLongSide = 720,
                targetFps = 24,
                isLongClipWarning = false,
                labelRu = "720p • 24 fps (чётко)"
            )
        }
    }

    /**
     * Transcodes [inputMp4] -> [outputMp4] offline with ObscuraCam per-zone and full-frame effects,
     * preserving original AAC audio 1:1 and sanitizing MP4 metadata atoms via [Mp4Sanitizer] (fail-closed).
     */
    fun processVideoOffline(
        context: Context,
        inputMp4: File,
        outputMp4: File,
        regions: List<OfflinePrivacyEngine.NormalizedRegion>,
        style: OfflinePrivacyEngine.RedactionStyle,
        invertMode: Boolean,
        maskPreset: OfflinePrivacyEngine.MaskPreset = OfflinePrivacyEngine.MaskPreset.CLOWN,
        maskScale: Float = 1.15f,
        customMaskBitmap: Bitmap? = null,
        fullFrameConfig: OfflinePrivacyEngine.FullFrameEffectConfig = OfflinePrivacyEngine.FullFrameEffectConfig(),
        maxLongSide: Int = 720,
        targetFps: Int = 24,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): VideoProcessResult {
        if (!inputMp4.exists() || inputMp4.length() <= 0L) {
            return VideoProcessResult(false, outputFile = outputMp4, 0, false, "Видеофайл не найден")
        }
        if (isCancelled() || Thread.currentThread().isInterrupted) {
            return VideoProcessResult(false, outputFile = outputMp4, 0, false, "Обработка видео отменена")
        }

        val info = inspectVideoFile(inputMp4)
        val rawTempMp4 = File(outputMp4.parentFile ?: context.cacheDir, "obscura_vid_raw_${System.nanoTime()}.mp4")
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerStopped = false
        var framesProcessed = 0

        try {
            extractor.setDataSource(inputMp4.absolutePath)
            var videoTrackSrc = -1
            var audioTrackSrc = -1
            var inVideoFormat: MediaFormat? = null
            var inAudioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrackSrc < 0) {
                    videoTrackSrc = i
                    inVideoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrackSrc < 0) {
                    audioTrackSrc = i
                    inAudioFormat = fmt
                }
            }

            if (videoTrackSrc < 0 || inVideoFormat == null) {
                return VideoProcessResult(false, outputMp4, 0, false, "В файле нет видеодорожки")
            }

            val rotationDeg = if (inVideoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                inVideoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                info.rotationDeg
            }
            val srcW = inVideoFormat.getInteger(MediaFormat.KEY_WIDTH).coerceAtLeast(16)
            val srcH = inVideoFormat.getInteger(MediaFormat.KEY_HEIGHT).coerceAtLeast(16)
            val uprightW = if (rotationDeg == 90 || rotationDeg == 270) srcH else srcW
            val uprightH = if (rotationDeg == 90 || rotationDeg == 270) srcW else srcH
            val (encW, encH) = VisorYuvPacker.computeTargetDimensions(uprightW, uprightH, maxLongSide = maxLongSide)
            val durationUs = if (inVideoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inVideoFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                (info.durationMs * 1000L).coerceAtLeast(1L)
            }

            // Prepare Decoder with YUV420Flexible output
            val inVideoMime = inVideoFormat.getString(MediaFormat.KEY_MIME) ?: MediaFormat.MIMETYPE_VIDEO_AVC
            inVideoFormat.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            decoder = MediaCodec.createDecoderByType(inVideoMime)
            decoder.configure(inVideoFormat, null, null, 0)
            decoder.start()

            // Prepare Encoder with YUV420Flexible input
            val clampedFps = targetFps.coerceIn(10, 30)
            val minFrameIntervalUs = 1_000_000L / clampedFps.toLong()
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, max(1_200_000, encW * encH * 4))
                setInteger(MediaFormat.KEY_FRAME_RATE, clampedFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(rawTempMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outAudioTrack = if (audioTrackSrc >= 0 && inAudioFormat != null) {
                try {
                    muxer.addTrack(inAudioFormat)
                } catch (_: Exception) {
                    -1
                }
            } else {
                -1
            }
            var outVideoTrack = -1

            extractor.selectTrack(videoTrackSrc)
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var decInputDone = false
            var decOutputDone = false
            var encInputDone = false
            var encOutputDone = false
            val argbBuf = IntArray(encW * encH)
            val planeBytes = (encW * encH * 3) / 2
            val yuvTmp = ByteArray(planeBytes)

            fun drainEncoderStep(timeoutUs: Long) {
                val m = muxer ?: return
                val e = encoder ?: return
                while (true) {
                    val encOutIdx = e.dequeueOutputBuffer(encInfo, timeoutUs)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                outVideoTrack = m.addTrack(e.outputFormat)
                                m.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val outBuf = e.getOutputBuffer(encOutIdx)
                            val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (outBuf != null && encInfo.size > 0 && !isConfig && muxerStarted && outVideoTrack >= 0) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                m.writeSampleData(outVideoTrack, outBuf, encInfo)
                            }
                            e.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encOutputDone = true
                                break
                            }
                        }
                        else -> break
                    }
                }
            }

            var lastEncodedPtsUs = Long.MIN_VALUE

            while (!encOutputDone) {
                if (isCancelled() || Thread.currentThread().isInterrupted) {
                    try { if (outputMp4.exists()) outputMp4.delete() } catch (_: Exception) {}
                    return VideoProcessResult(
                        success = false,
                        outputFile = outputMp4,
                        framesProcessed = framesProcessed,
                        hasAudio = info.hasAudio,
                        detailRu = "Обработка видео отменена"
                    )
                }
                // Feed decoder input
                if (!decInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                decInputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                // Drain decoder -> redact -> feed encoder
                if (!decOutputDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val keepFrame = isEos ||
                            lastEncodedPtsUs == Long.MIN_VALUE ||
                            (decInfo.presentationTimeUs - lastEncodedPtsUs) >= (minFrameIntervalUs - 2_000L)
                        if (decInfo.size > 0 && keepFrame) {
                            val decodedImage = try {
                                decoder.getOutputImage(outIdx)
                            } catch (_: Exception) { null }
                            if (decodedImage != null) {
                                lastEncodedPtsUs = decInfo.presentationTimeUs
                                val upright = try {
                                    yuv420ImageToUprightBitmap(decodedImage, rotationDeg)
                                } finally {
                                    decodedImage.close()
                                }
                                val scaledSrc = if (upright.width != encW || upright.height != encH) {
                                    Bitmap.createScaledBitmap(upright, encW, encH, true).also {
                                        if (it !== upright && !upright.isRecycled) upright.recycle()
                                    }
                                } else upright

                                val redacted = try {
                                    OfflinePrivacyEngine.applyRedactions(
                                        source = scaledSrc,
                                        regions = regions,
                                        style = style,
                                        invertMode = invertMode,
                                        maskPreset = maskPreset,
                                        maskScale = maskScale,
                                        customMaskBitmap = customMaskBitmap,
                                        fullFrameConfig = fullFrameConfig
                                    )
                                } finally {
                                    if (!scaledSrc.isRecycled) scaledSrc.recycle()
                                }

                                try {
                                    redacted.getPixels(argbBuf, 0, encW, 0, 0, encW, encH)
                                    var encInIdx = encoder.dequeueInputBuffer(10_000L)
                                    var retries = 0
                                    while (encInIdx < 0 && retries < 16) {
                                        drainEncoderStep(2_000L)
                                        encInIdx = encoder.dequeueInputBuffer(10_000L)
                                        retries++
                                    }
                                    if (encInIdx >= 0) {
                                        val encImg = encoder.getInputImage(encInIdx)
                                        if (encImg != null) {
                                            VisorYuvPacker.writeArgbToCodecImage(argbBuf, encW, encH, encImg)
                                            encImg.close()
                                            encoder.queueInputBuffer(encInIdx, 0, planeBytes, decInfo.presentationTimeUs, 0)
                                        } else {
                                            val inBuf = encoder.getInputBuffer(encInIdx)
                                            if (inBuf != null) {
                                                VisorYuvPacker.argbToYuv420SemiPlanar(argbBuf, encW, encH, yuvTmp)
                                                inBuf.clear()
                                                inBuf.put(yuvTmp, 0, min(inBuf.remaining(), planeBytes))
                                                encoder.queueInputBuffer(encInIdx, 0, planeBytes, decInfo.presentationTimeUs, 0)
                                            }
                                        }
                                        framesProcessed++
                                        val frac = (decInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0.02f, 0.90f)
                                        onProgress(frac)
                                    }
                                } finally {
                                    if (!redacted.isRecycled) redacted.recycle()
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decOutputDone = true
                            if (!encInputDone) {
                                val encInIdx = encoder.dequeueInputBuffer(10_000L)
                                if (encInIdx >= 0) {
                                    encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    encInputDone = true
                                }
                            }
                        }
                    }
                } else if (!encInputDone) {
                    val encInIdx = encoder.dequeueInputBuffer(5_000L)
                    if (encInIdx >= 0) {
                        encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        encInputDone = true
                    }
                }

                // Drain encoder -> muxer
                drainEncoderStep(5_000L)
            }

            extractor.unselectTrack(videoTrackSrc)
            if (muxerStarted && outAudioTrack >= 0 && audioTrackSrc >= 0) {
                copyAudioTrackSamples(extractor, audioTrackSrc, muxer, outAudioTrack)
            }
            onProgress(0.95f)

            if (muxerStarted && !muxerStopped) {
                muxer.stop()
                muxerStopped = true
            }
            muxer.release()
            muxer = null

            val sanitized = Mp4Sanitizer.sanitizeMp4File(
                inputFile = rawTempMp4,
                outputFile = outputMp4,
                moveMoovToFront = ZverPrefs.isMp4FaststartEnabled(context)
            )
            if (!sanitized || !outputMp4.exists() || outputMp4.length() <= 0L) {
                try { if (outputMp4.exists()) outputMp4.delete() } catch (_: Exception) {}
                return VideoProcessResult(
                    success = false,
                    outputFile = outputMp4,
                    framesProcessed = framesProcessed,
                    hasAudio = outAudioTrack >= 0,
                    detailRu = "Видео не прошло очистку метаданных (fail-closed, файл не сохранён)"
                )
            }
            onProgress(1.0f)

            return VideoProcessResult(
                success = framesProcessed > 0 && outputMp4.exists() && outputMp4.length() > 0L,
                outputFile = outputMp4,
                framesProcessed = framesProcessed,
                hasAudio = outAudioTrack >= 0,
                detailRu = "Видео обработано ($framesProcessed кадров, 0 метаданных)"
            )
        } catch (e: Exception) {
            return VideoProcessResult(
                success = false,
                outputFile = outputMp4,
                framesProcessed = framesProcessed,
                hasAudio = info.hasAudio,
                detailRu = "Сбой видео-редактора: ${e.localizedMessage ?: e.javaClass.simpleName}"
            )
        } finally {
            try { decoder?.stop() } catch (_: Exception) {}
            try { decoder?.release() } catch (_: Exception) {}
            try { encoder?.stop() } catch (_: Exception) {}
            try { encoder?.release() } catch (_: Exception) {}
            if (muxerStarted && !muxerStopped) {
                try { muxer?.stop() } catch (_: Exception) {}
            }
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            try { if (rawTempMp4.exists()) rawTempMp4.delete() } catch (_: Exception) {}
        }
    }

    private fun copyAudioTrackSamples(
        extractor: MediaExtractor,
        srcTrackIndex: Int,
        muxer: MediaMuxer,
        dstTrackIndex: Int
    ) {
        extractor.selectTrack(srcTrackIndex)
        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buffer = ByteBuffer.allocateDirect(256 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime
            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(dstTrackIndex, buffer, info)
            if (!extractor.advance()) break
        }
        extractor.unselectTrack(srcTrackIndex)
    }
}
