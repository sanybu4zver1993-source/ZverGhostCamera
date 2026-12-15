package com.example.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.camera.ExifStripper
import com.example.crypto.GhostCryptoVault
import com.example.crypto.VaultCleanExporter
import com.example.privacy.ObscuraVideoProcessor
import com.example.privacy.OfflinePrivacyEngine
import com.example.security.ZverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Arrays
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val EdBlack = Color(0xFF070B0E)
private val EdSurface = Color(0xFF111820)
private val EdBorder = Color(0xFF223240)
private val EdGreen = Color(0xFF00FF66)
private val EdCyan = Color(0xFF00E5FF)
private val EdRed = Color(0xFFFF1744)
private val EdAmber = Color(0xFFFFEA00)
private val EdMuted = Color(0xFF8FA3B0)

private enum class ObscuraDeckTab(val labelRu: String) {
    ZONES("🎯 ЗОНЫ И СТИЛЬ"),
    EFFECTS("🎨 ЦВЕТ И ПИКСЕЛИ")
}

private data class RegionDragState(
    val regionId: String,
    val handle: OfflinePrivacyEngine.RegionHandle,
    val originalRect: RectF,
    val liveRect: RectF
)

private fun formatDurationMmSs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.ROOT, "%02d:%02d", min, sec)
}

/**
 * PrivacyEditorDialog (ObscuraCam Unified Photo + Video Core):
 * - Works on both Vault/Gallery Photos & Screenshots AND MP4 Videos (timeline + play preview + offline export).
 * - Full-frame & per-zone modes: Pixelate (block slider), Colorize/Inverse/Posterize/B&W, Blackout, Blur, Masks.
 * - Interactive boxes: drag to move, 8 corner/side handles to resize, per-zone style override, and Invert Mode ("Скрыть всё вокруг").
 * - Saves clean (0 EXIF/MP4 metadata) into Vault, RAM-Only, System Gallery (ZverClean), or Share.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrivacyEditorDialog(
    sourceBitmap: Bitmap? = null,
    sourceVideoFile: File? = null,
    onDismiss: () -> Unit,
    onSavedToVault: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activePhotoBitmap by remember(sourceBitmap) { mutableStateOf(sourceBitmap) }
    var ownedPickedPhotoBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeVideoFile by remember(sourceVideoFile) { mutableStateOf(sourceVideoFile) }
    var ownedPickedVideoFile by remember { mutableStateOf<File?>(null) }

    var videoInfo by remember { mutableStateOf<ObscuraVideoProcessor.VideoInfo?>(null) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var isVideoPlaying by remember { mutableStateOf(false) }
    var videoFrameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var videoExportProgress by remember { mutableStateOf<Float?>(null) }

    var regions by remember { mutableStateOf<List<OfflinePrivacyEngine.NormalizedRegion>>(emptyList()) }
    var selectedRegionId by remember { mutableStateOf<String?>(null) }
    var style by remember { mutableStateOf(OfflinePrivacyEngine.RedactionStyle.PIXELATE) }
    var maskPreset by remember { mutableStateOf(OfflinePrivacyEngine.MaskPreset.CLOWN) }
    var maskScale by remember { mutableStateOf(1.15f) }
    var customMaskBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var invertMode by remember { mutableStateOf(false) }
    var fullFrameConfig by remember { mutableStateOf(OfflinePrivacyEngine.FullFrameEffectConfig()) }
    var activeDeckTab by remember { mutableStateOf(ObscuraDeckTab.ZONES) }
    var preset by remember { mutableStateOf(ZverPrefs.getCompressionPreset(context)) }
    var antiPrnu by remember { mutableStateOf(ZverPrefs.isAntiPrnuEnabled(context)) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember {
        mutableStateOf(
            if (sourceVideoFile != null) "Видео загружено — выбери эффект или обведи зону"
            else if (sourceBitmap != null) "Нажми авто-поиск, эффекты или обведи зону пальцем"
            else "Выбери фото, скриншот или видео для маскировки"
        )
    }
    var osintReport by remember { mutableStateOf<OfflinePrivacyEngine.OsintRiskReport?>(null) }

    // Inspect video and extract frame 0 when activeVideoFile changes
    LaunchedEffect(activeVideoFile) {
        val vf = activeVideoFile
        if (vf == null) {
            videoInfo = null
            videoPositionMs = 0L
            isVideoPlaying = false
            val old = videoFrameBitmap
            videoFrameBitmap = null
            if (old != null && !old.isRecycled) old.recycle()
        } else {
            isProcessing = true
            val (info, frame0) = withContext(Dispatchers.IO) {
                val i = ObscuraVideoProcessor.inspectVideoFile(vf)
                val f = ObscuraVideoProcessor.extractFrameAtMs(vf, 0L, maxDim = 960)
                Pair(i, f)
            }
            videoInfo = info
            videoPositionMs = 0L
            videoFrameBitmap = frame0
            isProcessing = false
            statusText = if (frame0 != null) {
                "Видео ${info.width}x${info.height} (${formatDurationMmSs(info.durationMs)}) готово"
            } else {
                "Не удалось прочитать кадр из видео"
            }
        }
    }

    // Extract video frame when timeline slider moves
    LaunchedEffect(activeVideoFile, videoPositionMs) {
        val vf = activeVideoFile ?: return@LaunchedEffect
        if (videoPositionMs == 0L && videoFrameBitmap != null) return@LaunchedEffect
        val frame = withContext(Dispatchers.IO) {
            ObscuraVideoProcessor.extractFrameAtMs(vf, videoPositionMs, maxDim = 960)
        }
        if (frame != null) {
            videoFrameBitmap = frame
        }
    }

    // Playback loop for video preview stepping
    LaunchedEffect(isVideoPlaying, activeVideoFile, videoInfo) {
        val info = videoInfo ?: return@LaunchedEffect
        if (!isVideoPlaying || activeVideoFile == null || info.durationMs <= 0L) return@LaunchedEffect
        val stepMs = max(180L, min(350L, info.durationMs / 24L))
        while (isVideoPlaying) {
            delay(200L)
            val next = videoPositionMs + stepMs
            videoPositionMs = if (next >= info.durationMs) 0L else next
        }
    }

    val currentWorkingSource: Bitmap? = if (activeVideoFile != null) videoFrameBitmap else activePhotoBitmap

    val previewBaseBitmap by produceState<Bitmap?>(initialValue = null, currentWorkingSource) {
        val src = currentWorkingSource
        value = if (src == null || src.isRecycled) {
            null
        } else {
            withContext(Dispatchers.Default) {
                OfflinePrivacyEngine.createPreviewBitmap(src, maxDim = 1080)
            }
        }
    }

    // Unified Photo/Video Picker (Android Photo Picker — zero storage permissions)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            isVideoPlaying = false
            val mime = withContext(Dispatchers.IO) { context.contentResolver.getType(uri).orEmpty() }
            val isVid = mime.startsWith("video/")
            if (isVid) {
                val dest = File(GhostCryptoVault.getVideoStageDir(context), "obscura_pick_${System.currentTimeMillis()}.mp4")
                val copied = withContext(Dispatchers.IO) {
                    ObscuraVideoProcessor.copyUriToTempVideoFile(context, uri, dest)
                }
                if (copied) {
                    ownedPickedVideoFile?.let { old -> if (old != dest) GhostCryptoVault.shredFile(old) }
                    ownedPickedVideoFile = dest
                    activeVideoFile = dest
                    activePhotoBitmap = null
                    osintReport = null
                    statusText = "Видео загружено из галереи — можно сдвигать ползунок"
                } else {
                    GhostCryptoVault.shredFile(dest)
                    statusText = "Не удалось открыть выбранное видео"
                }
            } else {
                val loaded = withContext(Dispatchers.IO) {
                    try {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, bounds)
                        }
                        var sample = 1
                        val maxDim = max(bounds.outWidth, bounds.outHeight)
                        while (maxDim / sample > 2560) sample *= 2
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, opts)
                        }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (loaded != null) {
                    ownedPickedPhotoBitmap?.let { old -> if (old !== loaded && !old.isRecycled) old.recycle() }
                    ownedPickedPhotoBitmap = loaded
                    activePhotoBitmap = loaded
                    activeVideoFile = null
                    osintReport = null
                    statusText = "Фото загружено (${loaded.width}x${loaded.height})"
                } else {
                    statusText = "Не удалось открыть выбранное фото"
                }
            }
            isProcessing = false
        }
    }

    val customMaskPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            val (loadedBmp, hasAlpha) = withContext(Dispatchers.IO) {
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    val maxDim = max(bounds.outWidth, bounds.outHeight)
                    while (maxDim / sample > 1024) sample *= 2
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bmp = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                    Pair(bmp, bmp?.hasAlpha() == true)
                } catch (_: Exception) {
                    Pair(null, false)
                }
            }
            if (loadedBmp != null) {
                val old = customMaskBitmap
                customMaskBitmap = loadedBmp
                if (old != null && !old.isRecycled) old.recycle()
                maskPreset = OfflinePrivacyEngine.MaskPreset.CUSTOM_PNG
                style = OfflinePrivacyEngine.RedactionStyle.MASK
                statusText = if (hasAlpha) {
                    "Своя маска загружена (${loadedBmp.width}x${loadedBmp.height})"
                } else {
                    "Картинка загружена (без прозрачного фона — лучше с прозрачностью)"
                }
            } else {
                statusText = "Не удалось загрузить свою маску"
            }
            isProcessing = false
        }
    }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }
    var activeDrag by remember { mutableStateOf<RegionDragState?>(null) }
    val latestRegions by rememberUpdatedState(regions)
    val latestSelectedId by rememberUpdatedState(selectedRegionId)
    val latestWorkingSource by rememberUpdatedState(currentWorkingSource)
    val videoExportCancelFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var force720pVideo by remember(activeVideoFile) { mutableStateOf(false) }
    val videoRecommendation = remember(videoInfo) {
        videoInfo?.let { ObscuraVideoProcessor.recommendExportSettings(it) }
    }

    // Smooth off-thread preview rendering on bounded previewBaseBitmap; full-res runs on Save/Share.
    LaunchedEffect(
        regions,
        style,
        invertMode,
        maskPreset,
        maskScale,
        customMaskBitmap,
        fullFrameConfig,
        previewBaseBitmap
    ) {
        val base = previewBaseBitmap
        if (base == null || (regions.isEmpty() && !fullFrameConfig.isActive())) {
            val prev = previewBitmap
            previewBitmap = null
            if (prev != null && prev !== sourceBitmap && prev !== activePhotoBitmap &&
                prev !== videoFrameBitmap && prev !== base && !prev.isRecycled
            ) {
                prev.recycle()
            }
        } else {
            if (style == OfflinePrivacyEngine.RedactionStyle.MASK) {
                delay(24)
            }
            val rendered = withContext(Dispatchers.Default) {
                OfflinePrivacyEngine.applyRedactions(
                    source = base,
                    regions = regions,
                    style = style,
                    invertMode = invertMode,
                    maskPreset = maskPreset,
                    maskScale = maskScale,
                    customMaskBitmap = customMaskBitmap,
                    fullFrameConfig = fullFrameConfig
                )
            }
            val prev = previewBitmap
            previewBitmap = rendered
            if (prev != null && prev !== sourceBitmap && prev !== activePhotoBitmap &&
                prev !== videoFrameBitmap && prev !== base && !prev.isRecycled
            ) {
                prev.recycle()
            }
        }
    }

    DisposableEffect(previewBaseBitmap) {
        val base = previewBaseBitmap
        onDispose {
            if (base != null &&
                base !== sourceBitmap &&
                base !== activePhotoBitmap &&
                base !== videoFrameBitmap &&
                !base.isRecycled
            ) {
                base.recycle()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let {
                if (it !== sourceBitmap && it !== activePhotoBitmap && it !== videoFrameBitmap &&
                    it !== previewBaseBitmap && !it.isRecycled
                ) it.recycle()
            }
            videoFrameBitmap?.let { if (!it.isRecycled) it.recycle() }
            ownedPickedPhotoBitmap?.let { if (it !== sourceBitmap && !it.isRecycled) it.recycle() }
            customMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
            ownedPickedVideoFile?.let { GhostCryptoVault.shredFile(it) }
        }
    }

    fun getDisplayBoxBounds(): RectF {
        val bmp = latestWorkingSource
        if (bmp == null || canvasSize.width == 0 || canvasSize.height == 0) return RectF(0f, 0f, 1f, 1f)
        val cw = canvasSize.width.toFloat()
        val ch = canvasSize.height.toFloat()
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = min(cw / bw, ch / bh)
        val drawnW = bw * scale
        val drawnH = bh * scale
        val left = (cw - drawnW) / 2f
        val top = (ch - drawnH) / 2f
        return RectF(left, top, left + drawnW, top + drawnH)
    }

    fun applyQuickPreset(qp: OfflinePrivacyEngine.ObscuraQuickPreset) {
        when (qp) {
            OfflinePrivacyEngine.ObscuraQuickPreset.BASE -> {
                fullFrameConfig = OfflinePrivacyEngine.FullFrameEffectConfig()
                invertMode = false
                style = OfflinePrivacyEngine.RedactionStyle.PIXELATE
                statusText = "Пресет: Базовый (чистый кадр)"
            }
            OfflinePrivacyEngine.ObscuraQuickPreset.HEAVY_MOSAIC -> {
                fullFrameConfig = OfflinePrivacyEngine.FullFrameEffectConfig(
                    fullPixelateBlockSize = 24,
                    zonePixelateBlockSize = 24
                )
                statusText = "Пресет: Крупная мозаика всего кадра"
            }
            OfflinePrivacyEngine.ObscuraQuickPreset.CYBER_NEGATIVE -> {
                fullFrameConfig = OfflinePrivacyEngine.FullFrameEffectConfig(
                    colorEffect = OfflinePrivacyEngine.ColorEffectMode.INVERSE,
                    colorIntensity = 1.0f,
                    contrast = 1.25f
                )
                statusText = "Пресет: Негатив + повышенная резкость"
            }
            OfflinePrivacyEngine.ObscuraQuickPreset.BLUE_FILTER -> {
                fullFrameConfig = OfflinePrivacyEngine.FullFrameEffectConfig(
                    colorEffect = OfflinePrivacyEngine.ColorEffectMode.COLORIZE_BLUE,
                    colorIntensity = 0.85f,
                    contrast = 1.15f
                )
                statusText = "Пресет: Синий цветовой фильтр"
            }
            OfflinePrivacyEngine.ObscuraQuickPreset.HIDE_AROUND -> {
                invertMode = true
                if (style == OfflinePrivacyEngine.RedactionStyle.MASK) {
                    style = OfflinePrivacyEngine.RedactionStyle.BLACKOUT
                }
                statusText = if (regions.isEmpty()) {
                    "Выдели нужный кусок (номер/код), а всё вокруг автоматически скроется"
                } else {
                    "ИНВЕРСИЯ: оставлено только выделенное, всё вокруг закрыто"
                }
            }
        }
    }

    suspend fun renderFinalPhotoBytes(src: Bitmap): Pair<ByteArray, Boolean> {
        val needsEffect = regions.isNotEmpty() || fullFrameConfig.isActive()
        val rendered = withContext(Dispatchers.Default) {
            if (!needsEffect) {
                src
            } else {
                OfflinePrivacyEngine.applyRedactions(
                    source = src,
                    regions = regions,
                    style = style,
                    invertMode = invertMode,
                    maskPreset = maskPreset,
                    maskScale = maskScale,
                    customMaskBitmap = customMaskBitmap,
                    fullFrameConfig = fullFrameConfig
                )
            }
        }
        return try {
            val processed = withContext(Dispatchers.IO) {
                ExifStripper.processBitmapClean(
                    sourceBitmap = rendered,
                    recycleSource = false,
                    preset = preset,
                    antiPrnu = antiPrnu
                )
            }
            processed.cleanBytes to processed.isWebP
        } finally {
            if (rendered !== src && !rendered.isRecycled) rendered.recycle()
        }
    }

    suspend fun renderFinalVideoFile(): ObscuraVideoProcessor.VideoProcessResult? {
        val vf = activeVideoFile ?: return null
        val outMp4 = File(GhostCryptoVault.getVideoStageDir(context), "obscura_out_${System.currentTimeMillis()}.mp4")
        val rec = videoRecommendation
        val chosenLongSide = if (force720pVideo || rec == null) 720 else rec.maxLongSide
        val chosenFps = if (force720pVideo || rec == null) 24 else rec.targetFps
        videoExportCancelFlag.set(false)
        videoExportProgress = 0.02f
        val res = withContext(Dispatchers.Default) {
            ObscuraVideoProcessor.processVideoOffline(
                context = context,
                inputMp4 = vf,
                outputMp4 = outMp4,
                regions = regions,
                style = style,
                invertMode = invertMode,
                maskPreset = maskPreset,
                maskScale = maskScale,
                customMaskBitmap = customMaskBitmap,
                fullFrameConfig = fullFrameConfig,
                maxLongSide = chosenLongSide,
                targetFps = chosenFps,
                isCancelled = { videoExportCancelFlag.get() },
                onProgress = { p -> videoExportProgress = p }
            )
        }
        videoExportProgress = null
        return res
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(EdBlack)
                .zverDialogSafeBarsPadding()
                .padding(10.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (activeVideoFile != null) "🎬 ОБСКУРА ВИДЕО" else "🎭 РЕДАКТОР «ОБСКУРА» (ОФФЛАЙН)",
                    color = EdGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(
                        onClick = {
                            mediaPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = EdSurface),
                        modifier = Modifier.height(38.dp).testTag("obscura_pick_media_btn")
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Выбрать фото или видео", tint = EdCyan, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("ФОТО/ВИДЕО", color = EdCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp).testTag("obscura_close_btn")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = EdMuted)
                    }
                }
            }

            Text(
                text = statusText,
                color = EdCyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            videoExportProgress?.let { prog ->
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    LinearProgressIndicator(
                        progress = { prog.coerceIn(0f, 1f) },
                        color = EdGreen,
                        trackColor = EdSurface,
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Обработка видео: ${(prog * 100).toInt()}%",
                            color = EdGreen,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp
                        )
                        TextButton(
                            onClick = {
                                videoExportCancelFlag.set(true)
                                statusText = "Отмена обработки видео..."
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 32.dp).testTag("obscura_cancel_video_export_btn")
                        ) {
                            Text("ОТМЕНИТЬ", color = EdRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 9.5.sp)
                        }
                    }
                }
            }

            if (activeVideoFile != null && videoRecommendation != null && videoExportProgress == null) {
                val rec = videoRecommendation
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (rec.isLongClipWarning) EdAmber.copy(alpha = 0.12f) else EdSurface)
                        .border(1.dp, if (rec.isLongClipWarning) EdAmber.copy(alpha = 0.55f) else EdBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (force720pVideo) "Экспорт: 720p • 24 fps (макс. качество)" else "Режим: ${rec.labelRu}",
                        color = if (rec.isLongClipWarning && !force720pVideo) EdAmber else EdCyan,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (rec.maxLongSide < 720 || rec.targetFps < 24) {
                        Text(
                            text = if (force720pVideo) "АВТО" else "720p",
                            color = EdGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(EdBlack)
                                .border(1.dp, EdGreen.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                .clickable { force720pVideo = !force720pVideo }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("obscura_video_preset_toggle")
                        )
                    }
                }
            }

            osintReport?.let { rep ->
                if (rep.warnings.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp)
                            .background(EdRed.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                            .border(1.dp, EdRed.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "⚠ РИСК УТЕЧКИ (${rep.riskScore}%): ${rep.warnings.joinToString(" • ")}",
                            color = Color(0xFFFFB74D),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                }
            }

            // Detection Action Flow (wraps cleanly without clipping on narrow screens)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("obscura_actions_flow"),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button(
                    onClick = {
                        val targetSrc = currentWorkingSource ?: return@Button
                        scope.launch {
                            isProcessing = true
                            val (faces, sensitiveHits, rawText, allBlocks) = withContext(Dispatchers.Default) {
                                val f = OfflinePrivacyEngine.detectFacesOffline(targetSrc)
                                val (entries, raw) = OfflinePrivacyEngine.detectTextWithContentOffline(targetSrc)
                                val hits = OfflinePrivacyEngine.analyzeSensitiveOsintBlocksFromEntries(entries)
                                listOf(f, hits, raw, entries.map { it.first })
                            }
                            @Suppress("UNCHECKED_CAST")
                            val foundFaces = faces as List<OfflinePrivacyEngine.NormalizedRegion>
                            @Suppress("UNCHECKED_CAST")
                            val osintHits = sensitiveHits as List<OfflinePrivacyEngine.OsintTextHit>
                            @Suppress("UNCHECKED_CAST")
                            val textRegions = allBlocks as List<OfflinePrivacyEngine.NormalizedRegion>
                            val raw = rawText as String

                            val prevCount = regions.size
                            regions = OfflinePrivacyEngine.mergeUniqueRegions(
                                regions,
                                foundFaces + osintHits.map { it.region }
                            )
                            val addedCount = (regions.size - prevCount).coerceAtLeast(0)
                            osintReport = OfflinePrivacyEngine.assessOsintRisks(
                                OfflinePrivacyEngine.DetectionResult(
                                    faces = foundFaces,
                                    textBlocks = textRegions,
                                    extractedText = raw
                                )
                            )
                            isProcessing = false
                            statusText = if (addedCount == 0 && (foundFaces.isNotEmpty() || osintHits.isNotEmpty())) {
                                "Все найденные лица и утечки уже отмечены (${regions.size})"
                            } else {
                                "Авто-поиск: лиц ${foundFaces.size}, опасного текста ${osintHits.size}"
                            }
                        }
                    },
                    enabled = currentWorkingSource != null && !isProcessing,
                    colors = ButtonDefaults.buttonColors(containerColor = EdGreen.copy(alpha = 0.22f)),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_auto_osint_btn")
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = "Авто-утечки", tint = EdGreen, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("АВТО-УТЕЧКИ", color = EdGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }

                Button(
                    onClick = {
                        val targetSrc = currentWorkingSource ?: return@Button
                        scope.launch {
                            isProcessing = true
                            val found = withContext(Dispatchers.Default) {
                                OfflinePrivacyEngine.detectFacesOffline(targetSrc)
                            }
                            val prevCount = regions.size
                            regions = OfflinePrivacyEngine.mergeUniqueRegions(regions, found)
                            val added = (regions.size - prevCount).coerceAtLeast(0)
                            isProcessing = false
                            statusText = when {
                                found.isEmpty() -> "Лица не найдены — обведи пальцем"
                                added == 0 -> "Все найденные лица уже закрыты (${regions.size})"
                                else -> "Добавлено лиц: $added (всего зон ${regions.size})"
                            }
                        }
                    },
                    enabled = currentWorkingSource != null && !isProcessing,
                    colors = ButtonDefaults.buttonColors(containerColor = EdSurface),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_detect_faces")
                ) {
                    Icon(Icons.Default.Face, contentDescription = "Лица", tint = EdGreen, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("АВТО-ЛИЦА", color = EdGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }

                Button(
                    onClick = {
                        val targetSrc = currentWorkingSource ?: return@Button
                        scope.launch {
                            isProcessing = true
                            val (found, rawText) = withContext(Dispatchers.Default) {
                                OfflinePrivacyEngine.detectTextOffline(targetSrc)
                            }
                            val prevCount = regions.size
                            regions = OfflinePrivacyEngine.mergeUniqueRegions(regions, found)
                            val added = (regions.size - prevCount).coerceAtLeast(0)
                            val det = OfflinePrivacyEngine.DetectionResult(
                                faces = regions.filter { it.kind == OfflinePrivacyEngine.RegionKind.FACE },
                                textBlocks = found,
                                extractedText = rawText
                            )
                            osintReport = OfflinePrivacyEngine.assessOsintRisks(det)
                            isProcessing = false
                            statusText = when {
                                found.isEmpty() -> "Блоки текста не найдены"
                                added == 0 -> "Все текстовые зоны уже выделены (${regions.size})"
                                else -> "Добавлено текстовых зон: $added"
                            }
                        }
                    },
                    enabled = currentWorkingSource != null && !isProcessing,
                    colors = ButtonDefaults.buttonColors(containerColor = EdSurface),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_detect_text")
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = "Текст", tint = EdCyan, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("АВТО-ТЕКСТ", color = EdCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }

                Button(
                    onClick = {
                        val targetBmp = previewBitmap ?: previewBaseBitmap ?: return@Button
                        scope.launch {
                            isProcessing = true
                            val full = withContext(Dispatchers.Default) {
                                OfflinePrivacyEngine.analyzeFullOffline(targetBmp)
                            }
                            osintReport = OfflinePrivacyEngine.assessOsintRisks(full)
                            isProcessing = false
                            statusText = if ((osintReport?.warnings ?: emptyList()).isEmpty()) {
                                "Проверка утечек: кадр чист (угроз не найдено)"
                            } else {
                                "Проверка утечек: найдено угроз ${osintReport!!.warnings.size}"
                            }
                        }
                    },
                    enabled = currentWorkingSource != null && !isProcessing,
                    colors = ButtonDefaults.buttonColors(containerColor = EdSurface),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_osint_lint")
                ) {
                    Icon(Icons.Default.Security, contentDescription = "Проверка утечек", tint = Color(0xFFFFB74D), modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("УТЕЧКИ", color = Color(0xFFFFB74D), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }

                Button(
                    onClick = {
                        invertMode = !invertMode
                        statusText = if (invertMode) {
                            "ИНВЕРСИЯ: скрыт весь фон кроме выделенных зон"
                        } else {
                            "Обычный режим: скрываются только выделенные зоны"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (invertMode) EdCyan else EdSurface),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_invert_btn")
                ) {
                    Text(
                        if (invertMode) "ИНВЕРСИЯ: ВКЛ" else "ИНВЕРСИЯ",
                        color = if (invertMode) Color.Black else Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = {
                        regions = emptyList()
                        selectedRegionId = null
                        fullFrameConfig = OfflinePrivacyEngine.FullFrameEffectConfig()
                        invertMode = false
                        statusText = "Все рамки и эффекты сброшены"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EdSurface),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("obscura_reset_btn")
                ) {
                    Text("СБРОС (${regions.size})", color = EdRed, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }

            Spacer(modifier = Modifier.height(5.dp))

            // Video Timeline Scrubber + Playback Strip (shown when editing a video)
            val vInfo = videoInfo
            if (activeVideoFile != null && vInfo != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(EdSurface)
                        .border(1.dp, EdBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { isVideoPlaying = !isVideoPlaying },
                        modifier = Modifier.size(40.dp).testTag("obscura_video_play_btn")
                    ) {
                        Icon(
                            imageVector = if (isVideoPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isVideoPlaying) "Пауза" else "Воспроизвести",
                            tint = EdGreen
                        )
                    }
                    Slider(
                        value = videoPositionMs.toFloat().coerceIn(0f, max(1L, vInfo.durationMs).toFloat()),
                        onValueChange = { pos ->
                            isVideoPlaying = false
                            videoPositionMs = pos.toLong()
                        },
                        valueRange = 0f..max(1L, vInfo.durationMs).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = EdGreen,
                            activeTrackColor = EdGreen,
                            inactiveTrackColor = EdBorder
                        ),
                        modifier = Modifier.weight(1f).testTag("obscura_video_timeline_slider")
                    )
                    Text(
                        text = "${formatDurationMmSs(videoPositionMs)} / ${formatDurationMmSs(vInfo.durationMs)}",
                        color = EdCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp
                    )
                }
            }

            // Interactive Canvas over Image/Video Frame
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 210.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .border(1.dp, EdBorder, RoundedCornerShape(10.dp))
                    .testTag("obscura_preview_box")
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(canvasSize, currentWorkingSource) {
                        detectTapGestures { tap ->
                            if (latestWorkingSource == null) return@detectTapGestures
                            val bounds = getDisplayBoxBounds()
                            val nx = ((tap.x - bounds.left) / bounds.width().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val ny = ((tap.y - bounds.top) / bounds.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val hit = latestRegions.lastOrNull { r ->
                                OfflinePrivacyEngine.detectRegionHandle(r.rect, nx, ny, hitMarginNorm = 0.035f) !=
                                    OfflinePrivacyEngine.RegionHandle.NONE
                            }
                            if (hit != null) {
                                selectedRegionId = hit.id
                                statusText = "Зона выбрана — тяни за углы, стороны или смени способ скрытия"
                            } else {
                                selectedRegionId = null
                            }
                        }
                    }
                    .pointerInput(canvasSize, currentWorkingSource) {
                        detectDragGestures(
                            onDragStart = { start ->
                                if (latestWorkingSource == null) return@detectDragGestures
                                dragStart = start
                                dragEnd = start
                                val bounds = getDisplayBoxBounds()
                                val bw = bounds.width().coerceAtLeast(1f)
                                val bh = bounds.height().coerceAtLeast(1f)
                                val nx = ((start.x - bounds.left) / bw).coerceIn(0f, 1f)
                                val ny = ((start.y - bounds.top) / bh).coerceIn(0f, 1f)

                                val selectedReg = latestRegions.firstOrNull { it.id == latestSelectedId }
                                val selectedHandle = selectedReg?.let {
                                    OfflinePrivacyEngine.detectRegionHandle(it.rect, nx, ny)
                                } ?: OfflinePrivacyEngine.RegionHandle.NONE

                                val hitWithHandle = if (selectedReg != null && selectedHandle != OfflinePrivacyEngine.RegionHandle.NONE) {
                                    selectedReg to selectedHandle
                                } else {
                                    latestRegions.asReversed().firstNotNullOfOrNull { r ->
                                        val h = OfflinePrivacyEngine.detectRegionHandle(r.rect, nx, ny)
                                        if (h != OfflinePrivacyEngine.RegionHandle.NONE) r to h else null
                                    }
                                }

                                if (hitWithHandle != null) {
                                    val (hit, handle) = hitWithHandle
                                    selectedRegionId = hit.id
                                    activeDrag = RegionDragState(
                                        regionId = hit.id,
                                        handle = handle,
                                        originalRect = RectF(hit.rect),
                                        liveRect = RectF(hit.rect)
                                    )
                                    statusText = if (handle == OfflinePrivacyEngine.RegionHandle.BODY) {
                                        "Перемещение зоны..."
                                    } else {
                                        "Изменение размера рамки..."
                                    }
                                } else {
                                    activeDrag = null
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                dragEnd = change.position
                                val s = dragStart
                                val currentDrag = activeDrag
                                if (s != null && currentDrag != null && currentDrag.handle != OfflinePrivacyEngine.RegionHandle.NONE) {
                                    val bounds = getDisplayBoxBounds()
                                    val dxNorm = (change.position.x - s.x) / bounds.width().coerceAtLeast(1f)
                                    val dyNorm = (change.position.y - s.y) / bounds.height().coerceAtLeast(1f)
                                    activeDrag = currentDrag.copy(
                                        liveRect = OfflinePrivacyEngine.resizeRegionByHandle(
                                            currentDrag.originalRect,
                                            currentDrag.handle,
                                            dxNorm,
                                            dyNorm
                                        )
                                    )
                                }
                            },
                            onDragEnd = {
                                val finishedDrag = activeDrag
                                val s = dragStart
                                val e = dragEnd
                                dragStart = null
                                dragEnd = null
                                activeDrag = null

                                if (finishedDrag != null) {
                                    regions = regions.map { reg ->
                                        if (reg.id == finishedDrag.regionId) reg.copy(rect = finishedDrag.liveRect) else reg
                                    }
                                    statusText = "Зона обновлена (всего ${regions.size}; тап — выбрать)"
                                } else if (s != null && e != null && latestWorkingSource != null) {
                                    val bounds = getDisplayBoxBounds()
                                    val l = ((min(s.x, e.x) - bounds.left) / bounds.width().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    val t = ((min(s.y, e.y) - bounds.top) / bounds.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    val r = ((max(s.x, e.x) - bounds.left) / bounds.width().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    val b = ((max(s.y, e.y) - bounds.top) / bounds.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    if (r - l > 0.03f && b - t > 0.03f) {
                                        val newRegion = OfflinePrivacyEngine.NormalizedRegion(
                                            id = "man_${UUID.randomUUID().toString().take(6)}",
                                            rect = RectF(l, t, r, b),
                                            kind = OfflinePrivacyEngine.RegionKind.MANUAL
                                        )
                                        regions = regions + newRegion
                                        selectedRegionId = newRegion.id
                                        statusText = "Добавлена зона (${regions.size}) — тяни углы или выбери стиль"
                                    }
                                }
                            },
                            onDragCancel = {
                                dragStart = null
                                dragEnd = null
                                activeDrag = null
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val bmpToDraw = previewBitmap ?: previewBaseBitmap
                if (bmpToDraw != null) {
                    Image(
                        bitmap = bmpToDraw.asImageBitmap(),
                        contentDescription = "Редактируемый кадр",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Region outlines + 8 corner/side handles on selected zone
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val bounds = getDisplayBoxBounds()
                        val dragSnapshot = activeDrag
                        for (reg in regions) {
                            val isMovingThis = dragSnapshot?.regionId == reg.id
                            val isSelectedThis = reg.id == selectedRegionId
                            val rRect = if (isMovingThis && dragSnapshot != null) dragSnapshot.liveRect else reg.rect
                            val rx = bounds.left + rRect.left * bounds.width()
                            val ry = bounds.top + rRect.top * bounds.height()
                            val rw = (rRect.right - rRect.left) * bounds.width()
                            val rh = (rRect.bottom - rRect.top) * bounds.height()
                            drawRect(
                                color = when {
                                    isMovingThis || isSelectedThis -> EdAmber
                                    reg.kind == OfflinePrivacyEngine.RegionKind.FACE -> EdGreen
                                    else -> EdCyan
                                },
                                topLeft = Offset(rx, ry),
                                size = Size(rw, rh),
                                style = Stroke(width = if (isMovingThis || isSelectedThis) 2.5.dp.toPx() else 1.5.dp.toPx())
                            )

                            if (isSelectedThis || isMovingThis) {
                                val hSize = 9.dp.toPx()
                                val halfH = hSize * 0.5f
                                val handlePts = listOf(
                                    Offset(rx, ry),
                                    Offset(rx + rw, ry),
                                    Offset(rx, ry + rh),
                                    Offset(rx + rw, ry + rh),
                                    Offset(rx + rw * 0.5f, ry),
                                    Offset(rx + rw * 0.5f, ry + rh),
                                    Offset(rx, ry + rh * 0.5f),
                                    Offset(rx + rw, ry + rh * 0.5f)
                                )
                                for (pt in handlePts) {
                                    drawRect(
                                        color = EdAmber,
                                        topLeft = Offset(pt.x - halfH, pt.y - halfH),
                                        size = Size(hSize, hSize)
                                    )
                                    drawRect(
                                        color = Color.Black,
                                        topLeft = Offset(pt.x - halfH, pt.y - halfH),
                                        size = Size(hSize, hSize),
                                        style = Stroke(width = 1.dp.toPx())
                                    )
                                }
                            }

                            val effStyle = reg.style ?: style
                            if (isSelectedThis && effStyle == OfflinePrivacyEngine.RedactionStyle.MASK) {
                                val sc = maskScale.coerceIn(0.6f, 2.2f)
                                val cx = rx + rw * 0.5f
                                val cy = ry + rh * 0.5f
                                val sw = rw * sc
                                val sh = rh * sc
                                drawRect(
                                    color = EdCyan.copy(alpha = 0.7f),
                                    topLeft = Offset(cx - sw * 0.5f, cy - sh * 0.5f),
                                    size = Size(sw, sh),
                                    style = Stroke(width = 1.dp.toPx())
                                )
                            }
                        }

                        val ds = dragStart
                        val de = dragEnd
                        if (dragSnapshot == null && ds != null && de != null) {
                            drawRect(
                                color = EdRed,
                                topLeft = Offset(min(ds.x, de.x), min(ds.y, de.y)),
                                size = Size(abs(de.x - ds.x), abs(de.y - ds.y)),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(Icons.Default.PermMedia, contentDescription = null, tint = EdCyan, modifier = Modifier.size(36.dp))
                        Text(
                            "Выбери фото, скриншот или видео",
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Button(
                            onClick = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EdCyan),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("📂 ОТКРЫТЬ ИЗ ГАЛЕРЕИ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }

                // Floating contextual toolbar for selected zone (size + per-zone style + delete)
                val selectedRegion = regions.firstOrNull { it.id == selectedRegionId }
                if (selectedRegion != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xEB111820))
                            .border(1.dp, EdAmber.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val zStyleLabel = selectedRegion.style?.labelRu ?: "ОБЩИЙ (${style.labelRu})"
                            Text(
                                text = "🎯 Зона: $zStyleLabel",
                                color = EdAmber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            FilledTonalButton(
                                onClick = {
                                    val nextRect = OfflinePrivacyEngine.scaleRegionClamped(selectedRegion.rect, 0.86f)
                                    regions = regions.map { if (it.id == selectedRegion.id) it.copy(rect = nextRect) else it }
                                    statusText = "Зона уменьшена"
                                },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(34.dp).testTag("obscura_zone_resize_minus")
                            ) {
                                Text("−", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            FilledTonalButton(
                                onClick = {
                                    val nextRect = OfflinePrivacyEngine.scaleRegionClamped(selectedRegion.rect, 1.16f)
                                    regions = regions.map { if (it.id == selectedRegion.id) it.copy(rect = nextRect) else it }
                                    statusText = "Зона увеличена"
                                },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(34.dp).testTag("obscura_zone_resize_plus")
                            ) {
                                Text("+", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Button(
                                onClick = {
                                    regions = regions.filterNot { it.id == selectedRegion.id }
                                    selectedRegionId = null
                                    statusText = "Удалена 1 зона (осталось ${regions.size})"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EdRed),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(34.dp).testTag("obscura_delete_selected_btn")
                            ) {
                                Text("🗑 УДАЛИТЬ", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            }
                        }

                        // Per-zone RedactionStyle override strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val isAuto = selectedRegion.style == null
                            Text(
                                text = "КАК ВСЕ",
                                color = if (isAuto) Color.Black else EdMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(if (isAuto) EdAmber else EdBlack)
                                    .border(1.dp, if (isAuto) EdAmber else EdBorder, RoundedCornerShape(5.dp))
                                    .clickable {
                                        regions = regions.map { if (it.id == selectedRegion.id) it.copy(style = null) else it }
                                    }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                                    .testTag("obscura_zone_style_default")
                            )
                            OfflinePrivacyEngine.RedactionStyle.entries.forEach { zs ->
                                val zSel = selectedRegion.style == zs
                                Text(
                                    text = zs.labelRu,
                                    color = if (zSel) Color.Black else Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (zSel) EdCyan else EdBlack)
                                        .border(1.dp, if (zSel) EdCyan else EdBorder, RoundedCornerShape(5.dp))
                                        .clickable {
                                            regions = regions.map { if (it.id == selectedRegion.id) it.copy(style = zs) else it }
                                            statusText = "Для выбранной зоны: ${zs.labelRu}"
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                        .testTag("obscura_zone_style_${zs.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                if (isProcessing) {
                    CircularProgressIndicator(color = EdGreen)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Deck switcher ("Зоны и стиль" vs "Цвет и пиксели всего кадра")
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ObscuraDeckTab.entries.forEach { tab ->
                    val isTabSel = activeDeckTab == tab
                    Text(
                        text = tab.labelRu,
                        color = if (isTabSel) Color.Black else EdMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isTabSel) EdCyan else EdSurface)
                            .border(1.dp, if (isTabSel) EdCyan else EdBorder, RoundedCornerShape(6.dp))
                            .clickable { activeDeckTab = tab }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("obscura_deck_${tab.name.lowercase()}")
                    )
                }
            }

            // Bounded compact control deck so Mask/Effects panel never crushes the preview
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 175.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (activeDeckTab == ObscuraDeckTab.ZONES) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OfflinePrivacyEngine.RedactionStyle.entries.forEach { s ->
                            val isSel = style == s
                            Text(
                                text = s.labelRu,
                                color = if (isSel) Color.Black else EdMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSel) EdGreen else EdSurface)
                                    .border(1.dp, if (isSel) EdGreen else EdBorder, RoundedCornerShape(6.dp))
                                    .clickable {
                                        style = s
                                        if (s == OfflinePrivacyEngine.RedactionStyle.MASK && regions.isEmpty()) {
                                            statusText = "Выбери маску! Для авто-наложения жми АВТО-ЛИЦА или обведи пальцем"
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("obscura_style_${s.name.lowercase()}")
                            )
                        }

                        if (activeVideoFile == null) {
                            Text(
                                text = if (antiPrnu) "АНТИ-ШУМ: ВКЛ" else "АНТИ-ШУМ: ВЫКЛ",
                                color = if (antiPrnu) Color.Black else EdMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (antiPrnu) EdCyan else EdSurface)
                                    .border(1.dp, if (antiPrnu) EdCyan else EdBorder, RoundedCornerShape(6.dp))
                                    .clickable { antiPrnu = !antiPrnu }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (style == OfflinePrivacyEngine.RedactionStyle.MASK) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(EdSurface)
                                .border(1.dp, EdBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OfflinePrivacyEngine.MaskPreset.entries.forEach { mp ->
                                    val isMpSel = maskPreset == mp
                                    Text(
                                        text = mp.labelRu,
                                        color = if (isMpSel) Color.Black else Color.White,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isMpSel) EdCyan else EdBlack)
                                            .border(1.dp, if (isMpSel) EdCyan else EdBorder, RoundedCornerShape(6.dp))
                                            .clickable {
                                                if (mp == OfflinePrivacyEngine.MaskPreset.CUSTOM_PNG) {
                                                    customMaskPickerLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                } else {
                                                    maskPreset = mp
                                                }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                            .testTag("obscura_mask_${mp.name.lowercase()}")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "МАСШТАБ: ${(maskScale * 100).toInt()}%",
                                    color = EdCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    modifier = Modifier.width(92.dp)
                                )
                                FilledTonalButton(
                                    onClick = { maskScale = (maskScale - 0.10f).coerceIn(0.6f, 2.2f) },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(40.dp).testTag("obscura_mask_scale_minus")
                                ) {
                                    Text("−", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                                Slider(
                                    value = maskScale,
                                    onValueChange = { maskScale = it },
                                    valueRange = 0.6f..2.2f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = EdGreen,
                                        activeTrackColor = EdGreen,
                                        inactiveTrackColor = EdBorder
                                    ),
                                    modifier = Modifier.weight(1f).testTag("obscura_mask_scale_slider")
                                )
                                FilledTonalButton(
                                    onClick = { maskScale = (maskScale + 0.10f).coerceIn(0.6f, 2.2f) },
                                    contentPadding = PaddingValues(0.dp),
                                    modifier = Modifier.size(40.dp).testTag("obscura_mask_scale_plus")
                                ) {
                                    Text("+", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                        }
                    }

                    // Zone pixelate block slider (always handy when PIXELATE is active)
                    if (style == OfflinePrivacyEngine.RedactionStyle.PIXELATE ||
                        regions.any { (it.style ?: style) == OfflinePrivacyEngine.RedactionStyle.PIXELATE }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(EdSurface)
                                .border(1.dp, EdBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val zBlock = fullFrameConfig.zonePixelateBlockSize
                            Text(
                                text = if (zBlock == 0) "КВАДРАТЫ: АВТО" else "КВАДРАТЫ: ${zBlock}px",
                                color = EdGreen,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                                modifier = Modifier.width(105.dp)
                            )
                            Slider(
                                value = zBlock.toFloat(),
                                onValueChange = { v ->
                                    val step = if (v < 6f) 0 else v.toInt().coerceIn(6, 48)
                                    fullFrameConfig = fullFrameConfig.copy(zonePixelateBlockSize = step)
                                },
                                valueRange = 0f..48f,
                                colors = SliderDefaults.colors(
                                    thumbColor = EdGreen,
                                    activeTrackColor = EdGreen,
                                    inactiveTrackColor = EdBorder
                                ),
                                modifier = Modifier.weight(1f).testTag("obscura_zone_pixel_slider")
                            )
                        }
                    }

                    if (activeVideoFile == null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExifStripper.CompressionPreset.entries.forEach { cp ->
                                val isSel = preset == cp
                                Text(
                                    text = cp.labelRu,
                                    color = if (isSel) Color.Black else EdMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) EdGreen else EdSurface)
                                        .border(1.dp, if (isSel) EdGreen else EdBorder, RoundedCornerShape(6.dp))
                                        .clickable { preset = cp }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                } else {
                    // FULL-FRAME / VIDEO COLORIZE, INVERSE, POSTERIZE & PIXELATE CONTROLS
                    Text(
                        text = "БЫСТРЫЕ ПРЕСЕТЫ (ДЛЯ ФОТО И ВИДЕО):",
                        color = EdCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OfflinePrivacyEngine.ObscuraQuickPreset.entries.forEach { qp ->
                            Text(
                                text = qp.labelRu,
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EdSurface)
                                    .border(1.dp, EdBorder, RoundedCornerShape(6.dp))
                                    .clickable { applyQuickPreset(qp) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("obscura_preset_${qp.name.lowercase()}")
                            )
                        }
                    }

                    // Colorize / Inverse modes (plain Russian names)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OfflinePrivacyEngine.ColorEffectMode.entries.forEach { cm ->
                            val isSel = fullFrameConfig.colorEffect == cm
                            Text(
                                text = cm.labelRu,
                                color = if (isSel) Color.Black else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSel) EdCyan else EdSurface)
                                    .border(1.dp, if (isSel) EdCyan else EdBorder, RoundedCornerShape(6.dp))
                                    .clickable {
                                        fullFrameConfig = fullFrameConfig.copy(colorEffect = cm)
                                        statusText = "Цвет всего кадра: ${cm.labelRu}"
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("obscura_color_${cm.name.lowercase()}")
                            )
                        }
                    }

                    // Full-frame pixelation block slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val fp = fullFrameConfig.fullPixelateBlockSize
                        Text(
                            text = if (fp == 0) "ПИКСЕЛИ КАДРА: ВЫКЛ" else "ПИКСЕЛИ КАДРА: ${fp}px",
                            color = EdGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier.width(128.dp)
                        )
                        Slider(
                            value = fp.toFloat(),
                            onValueChange = { v ->
                                val blk = if (v < 6f) 0 else v.toInt().coerceIn(8, 48)
                                fullFrameConfig = fullFrameConfig.copy(fullPixelateBlockSize = blk)
                            },
                            valueRange = 0f..48f,
                            colors = SliderDefaults.colors(
                                thumbColor = EdGreen,
                                activeTrackColor = EdGreen,
                                inactiveTrackColor = EdBorder
                            ),
                            modifier = Modifier.weight(1f).testTag("obscura_full_pixel_slider")
                        )
                    }

                    // Color Intensity + Contrast sliders
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "СИЛА: ${(fullFrameConfig.colorIntensity * 100).toInt()}%",
                            color = EdCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier.width(72.dp)
                        )
                        Slider(
                            value = fullFrameConfig.colorIntensity,
                            onValueChange = { fullFrameConfig = fullFrameConfig.copy(colorIntensity = it) },
                            valueRange = 0f..1f,
                            modifier = Modifier.weight(1f).testTag("obscura_color_intensity_slider")
                        )
                        Text(
                            text = "КОНТР: ${String.format(Locale.US, "%.1fx", fullFrameConfig.contrast)}",
                            color = EdAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            modifier = Modifier.width(74.dp)
                        )
                        Slider(
                            value = fullFrameConfig.contrast,
                            onValueChange = { fullFrameConfig = fullFrameConfig.copy(contrast = it) },
                            valueRange = 0.6f..1.8f,
                            modifier = Modifier.weight(1f).testTag("obscura_contrast_slider")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Save, Export to Gallery & Share Row (48dp touch targets, unclipped)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    enabled = currentWorkingSource != null && !isProcessing,
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            isVideoPlaying = false
                            try {
                                if (activeVideoFile != null) {
                                    val res = renderFinalVideoFile()
                                    if (res == null || !res.success) {
                                        res?.outputFile?.let { GhostCryptoVault.shredFile(it) }
                                        statusText = res?.detailRu ?: "Сбой обработки видео"
                                    } else {
                                        val kb = res.outputFile.length() / 1024L
                                        withContext(Dispatchers.IO) {
                                            if (ZverPrefs.isRamOnlyMode(context)) {
                                                GhostCryptoVault.addRamShot(res.outputFile.readBytes(), isVideo = true)
                                            } else {
                                                GhostCryptoVault.encryptFileToVault(
                                                    context = context,
                                                    sourceFile = res.outputFile,
                                                    prefix = GhostCryptoVault.MEDIA_VIDEO
                                                )
                                            }
                                            GhostCryptoVault.shredFile(res.outputFile)
                                        }
                                        onSavedToVault("Анонимное видео (${kb} КБ, ${res.framesProcessed} кадр., 0 метаданных) в Сейфе!")
                                        onDismiss()
                                    }
                                } else {
                                    val srcBmp = activePhotoBitmap ?: return@launch
                                    val (cleanBytes, _) = renderFinalPhotoBytes(srcBmp)
                                    try {
                                        val kb = cleanBytes.size / 1024
                                        if (ZverPrefs.isRamOnlyMode(context)) {
                                            GhostCryptoVault.addRamShot(cleanBytes.clone(), isVideo = false)
                                            onSavedToVault("Анонимный кадр (${kb} КБ) сохранён в ОЗУ!")
                                        } else {
                                            withContext(Dispatchers.IO) {
                                                GhostCryptoVault.encryptBytesToVault(context, cleanBytes, GhostCryptoVault.MEDIA_PHOTO)
                                            }
                                            onSavedToVault("Анонимный кадр (${kb} КБ, 0 метаданных) зашифрован в Сейф!")
                                        }
                                        onDismiss()
                                    } finally {
                                        Arrays.fill(cleanBytes, 0.toByte())
                                    }
                                }
                            } catch (e: Exception) {
                                statusText = "Ошибка: ${e.message}"
                            } finally {
                                videoExportProgress = null
                                isProcessing = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EdGreen),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.1f).height(48.dp).testTag("obscura_save_btn")
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "Сохранить в Сейф", tint = Color.Black, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("В СЕЙФ (ЧИСТО)", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                }

                Button(
                    enabled = currentWorkingSource != null && !isProcessing,
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            isVideoPlaying = false
                            try {
                                if (activeVideoFile != null) {
                                    val res = renderFinalVideoFile()
                                    if (res == null || !res.success) {
                                        res?.outputFile?.let { GhostCryptoVault.shredFile(it) }
                                        statusText = res?.detailRu ?: "Сбой экспорта видео"
                                    } else {
                                        val exported = withContext(Dispatchers.IO) {
                                            val raw = res.outputFile.readBytes()
                                            try {
                                                VaultCleanExporter.exportBytesToSystemGallery(context, raw, isVideo = true)
                                            } finally {
                                                Arrays.fill(raw, 0.toByte())
                                                GhostCryptoVault.shredFile(res.outputFile)
                                            }
                                        }
                                        statusText = "Видео в галерее (${exported.displayName}, 0 метаданных)"
                                    }
                                } else {
                                    val srcBmp = activePhotoBitmap ?: return@launch
                                    val (cleanBytes, _) = renderFinalPhotoBytes(srcBmp)
                                    try {
                                        val exported = withContext(Dispatchers.IO) {
                                            VaultCleanExporter.exportBytesToSystemGallery(context, cleanBytes, isVideo = false)
                                        }
                                        statusText = "Фото в галерее (${exported.displayName}, 0 метаданных)"
                                    } finally {
                                        Arrays.fill(cleanBytes, 0.toByte())
                                    }
                                }
                            } catch (e: Exception) {
                                statusText = "Ошибка экспорта: ${e.message}"
                            } finally {
                                videoExportProgress = null
                                isProcessing = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EdSurface),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.85f).height(48.dp).testTag("obscura_gallery_btn")
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = "В галерею", tint = EdCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("ГАЛЕРЕЯ", color = EdCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                }

                Button(
                    enabled = currentWorkingSource != null && !isProcessing,
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            isVideoPlaying = false
                            try {
                                if (activeVideoFile != null) {
                                    val res = renderFinalVideoFile()
                                    if (res == null || !res.success) {
                                        res?.outputFile?.let { GhostCryptoVault.shredFile(it) }
                                        statusText = res?.detailRu ?: "Сбой подготовки видео"
                                    } else {
                                        val tmp = withContext(Dispatchers.IO) {
                                            val raw = res.outputFile.readBytes()
                                            try {
                                                GhostCryptoVault.createEphemeralShareBytes(context, raw, "mp4")
                                            } finally {
                                                Arrays.fill(raw, 0.toByte())
                                                GhostCryptoVault.shredFile(res.outputFile)
                                            }
                                        }
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "video/mp4"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Отправить чистое видео"))
                                    }
                                } else {
                                    val srcBmp = activePhotoBitmap ?: return@launch
                                    val (cleanBytes, isWebP) = renderFinalPhotoBytes(srcBmp)
                                    try {
                                        val ext = if (isWebP) "webp" else "jpg"
                                        val mime = if (isWebP) "image/webp" else "image/jpeg"
                                        val tmp = GhostCryptoVault.createEphemeralShareBytes(context, cleanBytes, ext)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = mime
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Отправить чистое фото"))
                                    } finally {
                                        Arrays.fill(cleanBytes, 0.toByte())
                                    }
                                }
                            } catch (e: Exception) {
                                statusText = "Ошибка отправки: ${e.message}"
                            } finally {
                                videoExportProgress = null
                                isProcessing = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EdBorder),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.85f).height(48.dp).testTag("obscura_share_btn")
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Поделиться", tint = EdGreen, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("ОТПРАВИТЬ", color = EdGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}
