package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.assist.AiProvider
import com.example.assist.ByokManager
import com.example.assist.GeminiByokClient
import com.example.assist.LlmFailureException
import com.example.assist.MultiProviderAiClient
import com.example.assist.TransportRoutePolicy
import com.example.assist.TransportShieldGuard
import com.example.assist.VikaRolePreset
import com.example.camera.CaptureManager
import com.example.camera.ExifStripper
import com.example.camera.VideoKeyframeExtractor
import com.example.privacy.LocalSymbiosisCvEngine
import com.example.security.VaultAnalytics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Arrays

private val SheetBg = Color(0xFF070B0E)
private val SheetCard = Color(0xFF10171E)
private val SheetBorder = Color(0xFF20303D)
private val CyberGreen = Color(0xFF00FF66)
private val CyberCyan = Color(0xFF00E5FF)
private val CyberRed = Color(0xFFFF1744)
private val CyberAmber = Color(0xFFFFC107)
private val CyberMuted = Color(0xFF8FA3B0)

enum class VikaSheetTab(val labelRu: String) {
    TASKS("🧠 Задачи"),
    ANALYTICS("📊 Стата"),
    KEYS_MODELS("🔑 Ключи")
}

@Composable
fun VikaAiSheet(
    initialTab: VikaSheetTab = VikaSheetTab.TASKS,
    externalBitmap: Bitmap? = null,
    externalVideoFile: File? = null,
    onCaptureLiveFrame: (suspend () -> Pair<ByteArray, String>?)? = null,
    onCaptureTwoStageFrame: (suspend (detectCrop: Boolean, isolateBg: Boolean) -> CaptureManager.TwoStageAiFrame?)? = null,
    onCaptureOfflineBitmap: (suspend () -> Bitmap?)? = null,
    onStatusMessage: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    BackHandler { onDismiss() }

    var activeTab by remember { mutableStateOf(initialTab) }
    val activeProvider by ByokManager.activeProviderFlow.collectAsState()
    val configuredProviders by ByokManager.configuredProvidersFlow.collectAsState()
    val providerEndpoint by ByokManager.providerEndpointFlow.collectAsState()
    val activeRole by ByokManager.activeRoleFlow.collectAsState()
    val reasoningLevel by ByokManager.reasoningLevelFlow.collectAsState()
    val hasKey by ByokManager.hasKeyFlow.collectAsState()
    val selectedModel by ByokManager.selectedModelFlow.collectAsState()
    val discoveredModels by ByokManager.discoveredModelsFlow.collectAsState()
    val customPrompt by ByokManager.customPromptFlow.collectAsState()
    val isFetchingModels by ByokManager.isFetchingModelsFlow.collectAsState()
    val modelStatusText by ByokManager.modelFetchStatusFlow.collectAsState()
    val chatFeed by ByokManager.chatHistoryFlow.collectAsState()
    val aiStats by ByokManager.sessionStatsFlow.collectAsState()
    val httpLogs by ByokManager.httpLogsFlow.collectAsState()
    val transportConfig by ByokManager.transportConfigFlow.collectAsState()
    val contextMemoryEnabled by ByokManager.contextMemoryEnabledFlow.collectAsState()
    val keyPoolSummaries by ByokManager.keyPoolSummariesFlow.collectAsState()
    val allKeyPoolCounts by ByokManager.allKeyPoolCountsFlow.collectAsState()
    val providerRoutePolicies by ByokManager.providerRoutePoliciesFlow.collectAsState()
    val cascadeConfig by ByokManager.cascadeConfigFlow.collectAsState()
    var showEngineSheet by remember { mutableStateOf(false) }

    val safeExternalBitmap = externalBitmap?.takeIf { !it.isRecycled }
    val hasMediaSource = safeExternalBitmap != null || externalVideoFile != null ||
        onCaptureTwoStageFrame != null || onCaptureLiveFrame != null || onCaptureOfflineBitmap != null
    var frameMode by remember {
        mutableStateOf(if (hasMediaSource) AiFrameMode.SYMBIOSIS_CROP else AiFrameMode.TEXT_ONLY)
    }
    var videoEnableCrop by remember { mutableStateOf(true) }
    var taskInput by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var isCapturingPreview by remember { mutableStateOf(false) }
    var stagedPreview by remember { mutableStateOf(VikaStagedPreviewState()) }

    var isStrongBoxSupported by remember { mutableStateOf(false) }
    var isOrbotInstalled by remember { mutableStateOf(false) }
    var localSnap by remember {
        mutableStateOf(
            VaultAnalytics.LocalAnalyticsSnapshot(
                diskFilesCount = 0,
                diskPhotosCount = 0,
                diskVideosCount = 0,
                diskTotalBytes = 0L,
                ramShotsCount = 0,
                ramPhotosCount = 0,
                ramVideosCount = 0,
                ramTotalBytes = 0L,
                avgPhotoKb = 0,
                estimatedSavedPercent = 0,
                activePreset = com.example.security.ZverPrefs.getCompressionPreset(context),
                ramOnlyActive = false,
                antiPrnuActive = false,
                protections = emptyList(),
                readinessScore = 0,
                readinessMax = 7
            )
        )
    }
    var isOnlineNow by remember { mutableStateOf(GeminiByokClient.isNetworkOnline(context)) }
    var proxyProbeStatus by remember { mutableStateOf<GeminiByokClient.ProxyProbeResult?>(null) }
    var lastCloudErrorBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeTab, isGenerating, hasKey, transportConfig) {
        isOnlineNow = withContext(Dispatchers.IO) { GeminiByokClient.isNetworkOnline(context) }
        proxyProbeStatus = if (transportConfig.mode != ByokManager.TransportMode.DIRECT_TLS) {
            GeminiByokClient.probeSocks5Proxy(transportConfig, timeoutMs = 1500)
        } else {
            null
        }
        if (activeTab == VikaSheetTab.ANALYTICS) {
            localSnap = withContext(Dispatchers.IO) { VaultAnalytics.captureSnapshot(context) }
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            ByokManager.syncFromPrefs(context)
            val snap = VaultAnalytics.captureSnapshot(context)
            val sb = ByokManager.isStrongBoxSupported(context)
            val orbot = ByokManager.hasOrbotInstalled(context)
            val online = GeminiByokClient.isNetworkOnline(context)
            val probe = if (ByokManager.getTransportConfig(context).mode != ByokManager.TransportMode.DIRECT_TLS) {
                GeminiByokClient.probeSocks5Proxy(ByokManager.getTransportConfig(context), timeoutMs = 1500)
            } else null
            withContext(Dispatchers.Main) {
                localSnap = snap
                isStrongBoxSupported = sb
                isOrbotInstalled = orbot
                isOnlineNow = online
                proxyProbeStatus = probe
            }
        }
    }

    fun clearStagedPreview() {
        val current = stagedPreview
        current.bitmap?.let { if (!it.isRecycled) it.recycle() }
        current.bytes?.let { Arrays.fill(it, 0.toByte()) }
        current.cropBytes?.let { Arrays.fill(it, 0.toByte()) }
        stagedPreview = VikaStagedPreviewState()
    }

    DisposableEffect(Unit) {
        onDispose {
            clearStagedPreview()
        }
    }

    fun refreshTelemetryAsync() {
        scope.launch {
            val snap = withContext(Dispatchers.IO) {
                VaultAnalytics.captureSnapshot(context)
            }
            localSnap = snap
        }
    }

    fun triggerModelDiscovery(explicitKey: CharArray? = null, targetProvider: AiProvider = activeProvider) {
        ByokManager.refreshModelsInBackground(context, explicitKey, targetProvider) { res ->
            res.onSuccess { list ->
                onStatusMessage("${targetProvider.shortBadge}: моделей ${list.size}")
            }.onFailure { err ->
                onStatusMessage("ОШИБКА КЛЮЧА (${targetProvider.shortBadge}): ${err.message}")
            }
        }
    }

    suspend fun runOfflineSymbiosisFallback(
        userTask: String,
        fallbackReason: String?,
        includeImage: Boolean = true,
        precomputedReport: LocalSymbiosisCvEngine.SymbiosisReport? = null,
        precomputedVideoSummary: Triple<Int, Boolean, List<VideoKeyframeExtractor.KeyframeCvSummary>>? = null,
        systemOverride: String? = null
    ) {
        val t0 = System.currentTimeMillis()
        var capturedOfflineBmp: Bitmap? = null
        try {
            val intent = LocalSymbiosisCvEngine.classifyOfflineIntent(userTask, systemOverride)
            val needFrameAnalysis = includeImage && !LocalSymbiosisCvEngine.isSystemKnowledgeIntent(intent)
            val activeExtBmp = externalBitmap?.takeIf { !it.isRecycled }
            val stagedBmp = stagedPreview.bitmap?.takeIf { !it.isRecycled }
            val stagedReport = stagedPreview.report?.takeIf { stagedPreview.mode != AiFrameMode.TEXT_ONLY }

            var videoReportOut: String? = null
            var captureFailureReason: String? = null
            val report: LocalSymbiosisCvEngine.SymbiosisReport? = when {
                !needFrameAnalysis -> null
                externalVideoFile != null -> {
                    val (durSec, trimmed, summaries, lead) = if (precomputedVideoSummary != null) {
                        Tuple4(
                            precomputedVideoSummary.first,
                            precomputedVideoSummary.second,
                            precomputedVideoSummary.third,
                            precomputedReport
                        )
                    } else {
                        withContext(Dispatchers.IO) {
                            val pkg = VideoKeyframeExtractor.extractForAi(
                                videoFile = externalVideoFile,
                                extractBestRoiCrop = false,
                                applyAntiGlareIfDark = true
                            )
                            pkg.keyframes.forEach { Arrays.fill(it.bytes, 0.toByte()) }
                            pkg.focusCropBytes?.let { Arrays.fill(it, 0.toByte()) }
                            Tuple4(pkg.durationSec, pkg.wasLongVideoTrimmed, pkg.keyframeSummaries, pkg.leadReport)
                        }
                    }
                    videoReportOut = withContext(Dispatchers.Default) {
                        VideoKeyframeExtractor.aggregateVideoTimelineReport(
                            durationSec = durSec,
                            wasLongVideoTrimmed = trimmed,
                            summaries = summaries,
                            leadReport = lead,
                            userTask = userTask,
                            fallbackReason = fallbackReason,
                            systemPrompt = systemOverride
                        )
                    }
                    lead
                }
                precomputedReport != null -> precomputedReport
                stagedReport != null -> stagedReport
                activeExtBmp != null -> withContext(Dispatchers.Default) {
                    LocalSymbiosisCvEngine.analyzeSymbiosis(
                        bitmap = activeExtBmp,
                        includeForegroundCoverage = true
                    )
                }
                stagedBmp != null -> withContext(Dispatchers.Default) {
                    LocalSymbiosisCvEngine.analyzeSymbiosis(
                        bitmap = stagedBmp,
                        includeForegroundCoverage = true
                    )
                }
                onCaptureOfflineBitmap != null -> {
                    try {
                        capturedOfflineBmp = withTimeoutOrNull(8_000L) {
                            onCaptureOfflineBitmap.invoke()
                        }
                        if (capturedOfflineBmp == null || capturedOfflineBmp?.isRecycled == true) {
                            captureFailureReason = "Сенсор камеры не отдал кадр за 8 секунд. Сними фото кнопкой «📷 КАДР» или переключись на «💬 ТЕКСТ»."
                            null
                        } else {
                            withContext(Dispatchers.Default) {
                                LocalSymbiosisCvEngine.analyzeSymbiosis(
                                    bitmap = capturedOfflineBmp!!,
                                    includeForegroundCoverage = true
                                )
                            }
                        }
                    } catch (e: Throwable) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        captureFailureReason = "Сбой захвата кадра: ${e.message ?: e.javaClass.simpleName}. Сними превью кнопкой «📷 КАДР»."
                        null
                    }
                }
                else -> {
                    captureFailureReason = "Источник изображения не подключён. Сними кадр или переключись на «💬 ТЕКСТ»."
                    null
                }
            }

            if (needFrameAnalysis && videoReportOut == null && report == null) {
                val msg = captureFailureReason
                    ?: "Не удалось разобрать кадр локально. Нажми «📷 КАДР» и повтори «⚡ Малипусики Офлайн»."
                ByokManager.addChatEntry(
                    ByokManager.AiChatEntry(
                        modelId = "6 нейросетей офлайн",
                        userTask = userTask.ifBlank { "Анализ малипусиками" },
                        replyText = msg,
                        hadImage = false,
                        latencyMs = System.currentTimeMillis() - t0,
                        totalTokens = 0,
                        isError = true,
                        engineBadge = "⚡ НЕТ КАДРА"
                    )
                )
                onStatusMessage("Нет кадра для локального разбора")
                refreshTelemetryAsync()
                return
            }

            val textOut = videoReportOut ?: withContext(Dispatchers.Default) {
                if (report != null) {
                    LocalSymbiosisCvEngine.buildOfflineVikaReport(report, userTask, fallbackReason, systemOverride)
                } else {
                    val reply = LocalSymbiosisCvEngine.buildOfflineTextOnlyReply(context, userTask, systemOverride)
                    if (!fallbackReason.isNullOrBlank()) {
                        "⚡ АВТО-ПОДХВАТ ОФЛАЙН ($fallbackReason)\n$reply"
                    } else {
                        reply
                    }
                }
            }

            ByokManager.addChatEntry(
                ByokManager.AiChatEntry(
                    modelId = "6 нейросетей офлайн",
                    userTask = userTask.ifBlank { "Анализ малипусиками" },
                    replyText = textOut,
                    hadImage = videoReportOut != null || report != null,
                    latencyMs = System.currentTimeMillis() - t0,
                    totalTokens = 0,
                    isError = false,
                    engineBadge = when {
                        videoReportOut != null -> "⚡ МАЛИПУСИКИ • ВИДЕО (ОФЛАЙН)"
                        report != null -> "⚡ МАЛИПУСИКИ (ОФЛАЙН)"
                        else -> "⚡ ВИКА ОФЛАЙН (0 БАЙТ)"
                    }
                )
            )
            refreshTelemetryAsync()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            ByokManager.addChatEntry(
                ByokManager.AiChatEntry(
                    modelId = "6 нейросетей офлайн",
                    userTask = userTask,
                    replyText = "Ошибка локальных малипусиков: ${t.message ?: t.javaClass.simpleName}",
                    hadImage = false,
                    latencyMs = System.currentTimeMillis() - t0,
                    totalTokens = 0,
                    isError = true,
                    engineBadge = "⚡ ОШИБКА"
                )
            )
            refreshTelemetryAsync()
        } finally {
            capturedOfflineBmp?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    fun executeTask(
        userTask: String,
        includeImage: Boolean,
        includeAnalytics: Boolean = false,
        forceLocalOnly: Boolean = false,
        systemOverride: String? = null
    ) {
        if (isGenerating) return
        isGenerating = true
        scope.launch {
            var isolatedTempBmp: Bitmap? = null
            val allBuffers = mutableListOf<ByteArray>()
            var cachedLocalReport: LocalSymbiosisCvEngine.SymbiosisReport? = null
            var cachedVideoSummary: Triple<Int, Boolean, List<VideoKeyframeExtractor.KeyframeCvSummary>>? = null
            val activeExternalBitmap = externalBitmap?.takeIf { !it.isRecycled }

            try {
                if (forceLocalOnly) {
                    runOfflineSymbiosisFallback(
                        userTask = userTask,
                        fallbackReason = null,
                        includeImage = includeImage,
                        systemOverride = systemOverride
                    )
                    return@launch
                }

                val currentProvider = activeProvider
                val currentModel = selectedModel
                val hasAnyCascadeKey = withContext(Dispatchers.IO) {
                    val primaryHas = ByokManager.getKeyPoolEntries(context, currentProvider).any { it.enabled && it.secret.isNotBlank() }
                    if (primaryHas) true
                    else cascadeConfig.enabled && cascadeConfig.allowCrossProviderFallback &&
                        ByokManager.getConfiguredProviders(context).isNotEmpty()
                }
                val online = withContext(Dispatchers.IO) { GeminiByokClient.isNetworkOnline(context) }
                if (!hasAnyCascadeKey || !online) {
                    val why = if (!online) "нет сети" else "ключ для ${currentProvider.shortBadge} не задан"
                    runOfflineSymbiosisFallback(
                        userTask = userTask,
                        fallbackReason = why,
                        includeImage = includeImage,
                        systemOverride = systemOverride
                    )
                    return@launch
                }

                try {
                    var imageBytes: ByteArray? = null
                    var mimeType = "image/webp"
                    val extraCrops = mutableListOf<Pair<ByteArray, String>>()
                    var dossierNote = ""
                    var engineBadge = if (includeImage) "ОБЛАКО ЧИСТОЕ" else "ОБЛАКО ТЕКСТ"
                    var labelSuffix = ""

                    if (includeImage) {
                        if (externalVideoFile != null) {
                            val vidPkg = withContext(Dispatchers.IO) {
                                VideoKeyframeExtractor.extractForAi(
                                    videoFile = externalVideoFile,
                                    extractBestRoiCrop = videoEnableCrop,
                                    applyAntiGlareIfDark = true
                                )
                            }
                            vidPkg.keyframes.forEachIndexed { idx, kf ->
                                allBuffers.add(kf.bytes)
                                if (idx == 0) {
                                    imageBytes = kf.bytes
                                    mimeType = kf.mimeType
                                } else {
                                    extraCrops.add(kf.bytes to kf.mimeType)
                                }
                            }
                            vidPkg.focusCropBytes?.let { cb ->
                                allBuffers.add(cb)
                                extraCrops.add(cb to vidPkg.focusCropMimeType)
                            }
                            cachedLocalReport = vidPkg.leadReport
                            cachedVideoSummary = Triple(
                                vidPkg.durationSec,
                                vidPkg.wasLongVideoTrimmed,
                                vidPkg.keyframeSummaries
                            )
                            val videoDossier = VideoKeyframeExtractor.buildCompactVideoGeminiDossier(
                                durationSec = vidPkg.durationSec,
                                wasLongVideoTrimmed = vidPkg.wasLongVideoTrimmed,
                                summaries = vidPkg.keyframeSummaries,
                                leadReport = vidPkg.leadReport
                            )
                            dossierNote = "\n$videoDossier"
                            engineBadge = "ОБЛАКО + 🎬 ВИДЕО (${vidPkg.keyframes.size}к)"
                            labelSuffix = " (видео ${vidPkg.durationSec}с)"
                        } else if (activeExternalBitmap != null) {
                            val extBmp = activeExternalBitmap
                            when (frameMode) {
                                AiFrameMode.FULL_ONLY -> {
                                    val proc = withContext(Dispatchers.Default) {
                                        ExifStripper.processBitmapClean(
                                            sourceBitmap = extBmp,
                                            recycleSource = false,
                                            preset = ExifStripper.CompressionPreset.BALANCED,
                                            antiPrnu = false,
                                            qualityOverride = 82
                                        )
                                    }
                                    imageBytes = proc.cleanBytes.also { allBuffers.add(it) }
                                    mimeType = if (proc.isWebP) "image/webp" else "image/jpeg"
                                    engineBadge = "ОБЛАКО ЧИСТОЕ"
                                }
                                AiFrameMode.BG_ISOLATE -> {
                                    val iso = withContext(Dispatchers.Default) {
                                        LocalSymbiosisCvEngine.isolateForegroundPersonClean(extBmp, blurBackground = true)
                                    }
                                    isolatedTempBmp = iso.bitmap
                                    val proc = withContext(Dispatchers.Default) {
                                        ExifStripper.processBitmapClean(
                                            sourceBitmap = iso.bitmap,
                                            recycleSource = false,
                                            preset = ExifStripper.CompressionPreset.BALANCED,
                                            antiPrnu = false,
                                            qualityOverride = 82
                                        )
                                    }
                                    imageBytes = proc.cleanBytes.also { allBuffers.add(it) }
                                    mimeType = if (proc.isWebP) "image/webp" else "image/jpeg"
                                    val report = withContext(Dispatchers.Default) {
                                        LocalSymbiosisCvEngine.analyzeSymbiosis(extBmp, false)
                                    }
                                    cachedLocalReport = report
                                    dossierNote = "\n${LocalSymbiosisCvEngine.buildCompactGeminiDossier(report)}" +
                                        if (iso.hasForegroundSubject) "\n[Фон размыт на устройстве]" else "\n[Человек не выделен, оставлен полный кадр]"
                                    engineBadge = "ОБЛАКО + ✂️ БЕЗ ФОНА"
                                    labelSuffix = " (без фона)"
                                }
                                AiFrameMode.SYMBIOSIS_CROP -> {
                                    val proc = withContext(Dispatchers.Default) {
                                        ExifStripper.processBitmapClean(
                                            sourceBitmap = extBmp,
                                            recycleSource = false,
                                            preset = ExifStripper.CompressionPreset.BALANCED,
                                            antiPrnu = false,
                                            qualityOverride = 82
                                        )
                                    }
                                    imageBytes = proc.cleanBytes.also { allBuffers.add(it) }
                                    mimeType = if (proc.isWebP) "image/webp" else "image/jpeg"
                                    val report = withContext(Dispatchers.Default) {
                                        LocalSymbiosisCvEngine.analyzeSymbiosis(extBmp, false)
                                    }
                                    cachedLocalReport = report
                                    dossierNote = "\n${LocalSymbiosisCvEngine.buildCompactGeminiDossier(report)}"
                                    val roi = report.bestRoiRegion()
                                    if (roi != null) {
                                        val cropRes = withContext(Dispatchers.Default) {
                                            ExifStripper.extractRegionCropClean(
                                                sourceBitmap = extBmp,
                                                normalizedRect = roi,
                                                paddingRatio = 0.40f,
                                                applyAntiGlare = true,
                                                maxCropDim = 768,
                                                qualityOverride = 84
                                            )
                                        }
                                        if (cropRes != null) {
                                            cropRes.cleanBytes.also {
                                                allBuffers.add(it)
                                                extraCrops.add(it to if (cropRes.isWebP) "image/webp" else "image/jpeg")
                                            }
                                            labelSuffix = " (+кроп: ${report.bestRoiKindLabel()})"
                                        }
                                    }
                                    engineBadge = "ОБЛАКО + 6-НН СИМБИОЗ"
                                }
                                AiFrameMode.TEXT_ONLY -> Unit
                            }
                        } else if (stagedPreview.bytes != null && stagedPreview.mode == frameMode && frameMode != AiFrameMode.TEXT_ONLY) {
                            val bytesCopy = stagedPreview.bytes!!.clone()
                            imageBytes = bytesCopy.also { allBuffers.add(it) }
                            mimeType = stagedPreview.mime
                            stagedPreview.cropBytes?.let { cb ->
                                val cCopy = cb.clone()
                                allBuffers.add(cCopy)
                                extraCrops.add(cCopy to stagedPreview.cropMime)
                            }
                            cachedLocalReport = stagedPreview.report
                            dossierNote = stagedPreview.report?.let {
                                "\n${LocalSymbiosisCvEngine.buildCompactGeminiDossier(it)}"
                            }.orEmpty()
                            engineBadge = when (frameMode) {
                                AiFrameMode.FULL_ONLY -> "ОБЛАКО ЧИСТОЕ (СНИМОК)"
                                AiFrameMode.BG_ISOLATE -> "ОБЛАКО + ✂️ БЕЗ ФОНА (СНИМОК)"
                                AiFrameMode.SYMBIOSIS_CROP -> "ОБЛАКО + 6-НН СИМБИОЗ (СНИМОК)"
                                AiFrameMode.TEXT_ONLY -> "ОБЛАКО ТЕКСТ"
                            }
                            labelSuffix = stagedPreview.note
                        } else if (onCaptureTwoStageFrame != null && frameMode != AiFrameMode.TEXT_ONLY) {
                            val needCrop = frameMode == AiFrameMode.SYMBIOSIS_CROP
                            val needIso = frameMode == AiFrameMode.BG_ISOLATE
                            var twoStage = onCaptureTwoStageFrame.invoke(needCrop, needIso)
                            if (twoStage == null) {
                                delay(180)
                                twoStage = onCaptureTwoStageFrame.invoke(needCrop, needIso)
                            }
                            if (twoStage != null) {
                                imageBytes = twoStage.fullBytes.also { allBuffers.add(it) }
                                mimeType = twoStage.fullMimeType
                                twoStage.faceCropBytes?.let { cb ->
                                    allBuffers.add(cb)
                                    extraCrops.add(cb to twoStage.faceCropMimeType)
                                }
                                cachedLocalReport = twoStage.symbiosisReport
                                when (frameMode) {
                                    AiFrameMode.FULL_ONLY -> engineBadge = "ОБЛАКО ЧИСТОЕ"
                                    AiFrameMode.BG_ISOLATE -> {
                                        engineBadge = "ОБЛАКО + ✂️ БЕЗ ФОНА"
                                        labelSuffix = if (twoStage.backgroundIsolated) " (фон скрыт)" else ""
                                        dossierNote = twoStage.symbiosisReport?.let {
                                            "\n${LocalSymbiosisCvEngine.buildCompactGeminiDossier(it)}"
                                        }.orEmpty()
                                    }
                                    AiFrameMode.SYMBIOSIS_CROP -> {
                                        engineBadge = "ОБЛАКО + 6-НН СИМБИОЗ"
                                        dossierNote = twoStage.symbiosisReport?.let {
                                            "\n${LocalSymbiosisCvEngine.buildCompactGeminiDossier(it)}"
                                        }.orEmpty()
                                        if (twoStage.cropKindLabel != null && extraCrops.isNotEmpty()) {
                                            labelSuffix = " (+кроп: ${twoStage.cropKindLabel})"
                                        }
                                    }
                                    AiFrameMode.TEXT_ONLY -> Unit
                                }
                            }
                        } else if (onCaptureLiveFrame != null && frameMode != AiFrameMode.TEXT_ONLY) {
                            var captured = onCaptureLiveFrame.invoke()
                            if (captured == null) {
                                delay(180)
                                captured = onCaptureLiveFrame.invoke()
                            }
                            if (captured != null) {
                                imageBytes = captured.first.also { allBuffers.add(it) }
                                mimeType = captured.second
                            }
                        }

                        if (frameMode != AiFrameMode.TEXT_ONLY && (imageBytes == null || imageBytes!!.isEmpty())) {
                            ByokManager.addChatEntry(
                                ByokManager.AiChatEntry(
                                    modelId = selectedModel,
                                    userTask = userTask,
                                    replyText = "Кадр с камеры не захвачен — в сеть ничего не отправлено. Повтори запрос или сначала зафиксируй кадр кнопкой «📷 КАДР».",
                                    hadImage = false,
                                    latencyMs = 0L,
                                    totalTokens = 0,
                                    isError = true,
                                    engineBadge = "НЕТ КАДРА"
                                )
                            )
                            onStatusMessage("Кадр не захвачен — отправка отменена")
                            refreshTelemetryAsync()
                            return@launch
                        }
                    }

                    val analyticsText = if (includeAnalytics) {
                        withContext(Dispatchers.IO) { VaultAnalytics.buildTelemetrySummaryForAi(context) }
                    } else {
                        ""
                    }
                    val fullTask = buildString {
                        append(userTask)
                        if (dossierNote.isNotEmpty()) append(dossierNote)
                        if (analyticsText.isNotEmpty()) {
                            append("\n\n")
                            append(analyticsText)
                        }
                    }

                    val turnsHistory = if (contextMemoryEnabled) {
                        chatFeed.filter {
                            !it.isError &&
                                it.replyText.isNotBlank() &&
                                !it.engineBadge.contains("МАЛИПУСИКИ", ignoreCase = true) &&
                                !it.engineBadge.contains("ОФЛАЙН", ignoreCase = true) &&
                                !it.engineBadge.contains("СТАТИСТИКА", ignoreCase = true) &&
                                !it.engineBadge.contains("НЕТ КАДРА", ignoreCase = true)
                        }
                            .take(4)
                            .reversed()
                            .map { it.userTask to it.replyText }
                    } else emptyList()

                    val res = MultiProviderAiClient.generateWithCascade(
                        context = context,
                        primaryProvider = currentProvider,
                        primaryModelId = currentModel,
                        systemPrompt = systemOverride ?: customPrompt,
                        userPrompt = fullTask,
                        imageBytes = imageBytes,
                        imageMimeType = mimeType,
                        extraImages = extraCrops,
                        transportConfig = transportConfig,
                        historyTurns = turnsHistory,
                        reasoningLevel = reasoningLevel,
                        cascadeConfig = cascadeConfig
                    )

                    res.onSuccess { cascadeOk ->
                        val ok = cascadeOk.response
                        lastCloudErrorBanner = null
                        val fbMark = if (cascadeOk.usedFallbackProvider) " (резерв)" else ""
                        val triesMark = if (cascadeOk.attemptsUsed > 1) " • #${cascadeOk.attemptsUsed}" else ""
                        ByokManager.addChatEntry(
                            ByokManager.AiChatEntry(
                                modelId = "${cascadeOk.provider.shortBadge}: ${ok.modelId}",
                                userTask = "$userTask$labelSuffix",
                                replyText = ok.text,
                                hadImage = imageBytes != null,
                                latencyMs = ok.latencyMs,
                                totalTokens = ok.totalTokens,
                                isError = false,
                                engineBadge = "$engineBadge • ${cascadeOk.provider.shortBadge}$fbMark • ${cascadeOk.keyLabel} • ${cascadeOk.routeBadgeRu}$triesMark"
                            )
                        )
                    }.onFailure { err ->
                        val typed = (err as? LlmFailureException)?.failure
                        val rawMsg = err.message.orEmpty()
                        val readableErr = if (typed?.isTransportBlocked == true) {
                            "🛡️ ${typed.messageRu}"
                        } else {
                            formatCloudErrorForUserRu(
                                rawMessage = rawMsg,
                                modelId = currentModel,
                                transportConfig = transportConfig,
                                provider = typed?.provider ?: currentProvider
                            )
                        }
                        lastCloudErrorBanner = readableErr
                        ByokManager.addChatEntry(
                            ByokManager.AiChatEntry(
                                modelId = "${(typed?.provider ?: currentProvider).shortBadge}: $currentModel",
                                userTask = "$userTask$labelSuffix",
                                replyText = readableErr,
                                hadImage = imageBytes != null,
                                latencyMs = 0L,
                                totalTokens = 0,
                                isError = true,
                                engineBadge = if (typed?.isTransportBlocked == true) {
                                    "🛡️ БЛОК ЩИТА СВЯЗИ"
                                } else {
                                    "⚠️ ОШИБКА ${(typed?.provider ?: currentProvider).shortBadge.uppercase()}"
                                }
                            )
                        )
                        // Fail-closed: NEVER substitute a blocked transport shield error with a different fallback
                        if (typed?.isTransportBlocked != true && GeminiByokClient.isQuotaOrNetworkFailure(rawMsg)) {
                            runOfflineSymbiosisFallback(
                                userTask = userTask,
                                fallbackReason = "Облако не ответило (${rawMsg.take(60)})",
                                includeImage = includeImage,
                                precomputedReport = cachedLocalReport ?: stagedPreview.report,
                                precomputedVideoSummary = cachedVideoSummary,
                                systemOverride = systemOverride
                            )
                            return@launch
                        }
                    }
                    refreshTelemetryAsync()
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    val errText = "Сбой подготовки запроса: ${t.message ?: t.javaClass.simpleName}"
                    lastCloudErrorBanner = errText
                    ByokManager.addChatEntry(
                        ByokManager.AiChatEntry(
                            modelId = selectedModel,
                            userTask = userTask,
                            replyText = errText,
                            hadImage = false,
                            latencyMs = 0L,
                            totalTokens = 0,
                            isError = true,
                            engineBadge = "⚠️ СБОЙ ЗАПРОСА"
                        )
                    )
                    refreshTelemetryAsync()
                }
            } finally {
                allBuffers.forEach { Arrays.fill(it, 0.toByte()) }
                isolatedTempBmp?.let { if (!it.isRecycled) it.recycle() }
                isGenerating = false
            }
        }
    }

    fun capturePreviewFrame() {
        if (isCapturingPreview || isGenerating) return
        isCapturingPreview = true
        scope.launch {
            try {
                clearStagedPreview()
                if (onCaptureTwoStageFrame != null) {
                    val needCrop = frameMode == AiFrameMode.SYMBIOSIS_CROP
                    val needIso = frameMode == AiFrameMode.BG_ISOLATE
                    var two = onCaptureTwoStageFrame.invoke(needCrop, needIso)
                    if (two == null) {
                        delay(180)
                        two = onCaptureTwoStageFrame.invoke(needCrop, needIso)
                    }
                    if (two != null) {
                        val bmp = withContext(Dispatchers.Default) {
                            BitmapFactory.decodeByteArray(two.fullBytes, 0, two.fullBytes.size)
                        }
                        stagedPreview = VikaStagedPreviewState(
                            bytes = two.fullBytes,
                            mime = two.fullMimeType,
                            cropBytes = two.faceCropBytes,
                            cropMime = two.faceCropMimeType,
                            bitmap = bmp,
                            report = two.symbiosisReport,
                            note = if (two.cropKindLabel != null && two.faceCropBytes != null) " • +кроп: ${two.cropKindLabel}" else "",
                            mode = frameMode
                        )
                    }
                } else if (onCaptureLiveFrame != null) {
                    var cap = onCaptureLiveFrame.invoke()
                    if (cap == null) {
                        delay(180)
                        cap = onCaptureLiveFrame.invoke()
                    }
                    if (cap != null) {
                        val bmp = withContext(Dispatchers.Default) {
                            BitmapFactory.decodeByteArray(cap.first, 0, cap.first.size)
                        }
                        stagedPreview = VikaStagedPreviewState(
                            bytes = cap.first,
                            mime = cap.second,
                            bitmap = bmp,
                            mode = frameMode
                        )
                    }
                }
            } finally {
                isCapturingPreview = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SheetBg.copy(alpha = 0.96f))
                .zverDialogSafeBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF0D141B), SheetBg)
                        )
                    )
                    .border(1.dp, if (hasKey) CyberCyan.copy(alpha = 0.45f) else SheetBorder, RoundedCornerShape(18.dp))
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (hasKey) CyberGreen else CyberAmber)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "ВИКА ИИ // СВОЙ КЛЮЧ И РАЗБОР",
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        val transportStatusLabel = when {
                            transportConfig.mode == ByokManager.TransportMode.DIRECT_TLS -> transportConfig.describeShort()
                            proxyProbeStatus?.socks5HandshakeOk == true -> "${transportConfig.describeShort()} • Тор ВКЛ ✅"
                            proxyProbeStatus != null -> "${transportConfig.describeShort()} • ПРОКСИ ВЫКЛ ❌"
                            else -> transportConfig.describeShort()
                        }
                        Text(
                            text = if (hasKey) {
                                "${activeProvider.shortBadge.uppercase()}: $selectedModel • $transportStatusLabel"
                            } else {
                                "${activeProvider.shortBadge.uppercase()} • КЛЮЧ НЕ ЗАДАН ($transportStatusLabel)"
                            },
                            color = when {
                                transportConfig.mode != ByokManager.TransportMode.DIRECT_TLS && proxyProbeStatus?.socks5HandshakeOk == false -> CyberRed
                                hasKey -> CyberCyan
                                else -> CyberAmber
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = { showEngineSheet = true },
                            modifier = Modifier.size(48.dp).testTag("vika_open_engine_sheet_btn")
                        ) {
                            val activeRoute = providerRoutePolicies[activeProvider] ?: TransportRoutePolicy.INHERIT_GLOBAL
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "Движок, пул ключей и щит связи",
                                tint = when (activeRoute) {
                                    TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED -> CyberGreen
                                    TransportRoutePolicy.VPN_OR_TOR_ONLY -> CyberCyan
                                    else -> CyberAmber
                                }
                            )
                        }
                        if (chatFeed.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    ByokManager.clearSessionMemory()
                                    refreshTelemetryAsync()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = "Очистить память", tint = CyberMuted)
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp).testTag("vika_sheet_close")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = CyberMuted)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VikaSheetTab.values().forEach { tab ->
                        val selected = activeTab == tab
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) CyberCyan else SheetCard)
                                .border(1.dp, if (selected) CyberCyan else SheetBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    activeTab = tab
                                    if (tab == VikaSheetTab.ANALYTICS) refreshTelemetryAsync()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.labelRu,
                                color = if (selected) Color.Black else CyberMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                when (activeTab) {
                    VikaSheetTab.TASKS -> {
                        VikaTasksTabContent(
                            context = context,
                            activeProvider = activeProvider,
                            configuredProviders = configuredProviders,
                            keyCounts = allKeyPoolCounts,
                            selectedModel = selectedModel,
                            discoveredModels = discoveredModels,
                            activeRole = activeRole,
                            reasoningLevel = reasoningLevel,
                            onSelectProvider = { p ->
                                ByokManager.selectProvider(context, p)
                                onStatusMessage("ПРОВАЙДЕР: ${p.displayName}")
                            },
                            onSelectModel = { mId ->
                                ByokManager.saveModelName(context, mId, activeProvider)
                                onStatusMessage("МОДЕЛЬ: $mId")
                            },
                            onSelectRole = { role ->
                                ByokManager.selectRolePreset(context, role)
                                onStatusMessage("РОЛЬ: ${role.titleRu}")
                            },
                            onSelectReasoning = { level ->
                                ByokManager.selectReasoningLevel(context, level)
                                onStatusMessage("РАССУЖДЕНИЕ: ${level.titleRu}")
                            },
                            hasKey = hasKey,
                            isOnlineNow = isOnlineNow,
                            hasMediaSource = hasMediaSource,
                            externalBitmap = safeExternalBitmap,
                            externalVideoFile = externalVideoFile,
                            frameMode = frameMode,
                            onFrameModeChange = { frameMode = it },
                            videoEnableCrop = videoEnableCrop,
                            onVideoCropToggle = { videoEnableCrop = !videoEnableCrop },
                            stagedPreview = stagedPreview,
                            isCapturingPreview = isCapturingPreview,
                            isGenerating = isGenerating,
                            chatFeed = chatFeed,
                            lastCloudErrorBanner = lastCloudErrorBanner,
                            onDismissCloudErrorBanner = { lastCloudErrorBanner = null },
                            taskInput = taskInput,
                            onTaskInputChange = { taskInput = it },
                            onClearStagedPreview = { clearStagedPreview() },
                            onCapturePreview = { capturePreviewFrame() },
                            onSwitchToKeysTab = { activeTab = VikaSheetTab.KEYS_MODELS },
                            onExecuteTask = { task, img, stats, localOnly, sys ->
                                executeTask(
                                    userTask = task,
                                    includeImage = img,
                                    includeAnalytics = stats,
                                    forceLocalOnly = localOnly,
                                    systemOverride = sys
                                )
                            },
                            onStatusMessage = onStatusMessage
                        )
                    }

                    VikaSheetTab.ANALYTICS -> {
                        VikaAnalyticsTabContent(
                            localSnap = localSnap,
                            activeProvider = activeProvider,
                            selectedModel = selectedModel,
                            discoveredModelsCount = discoveredModels.size,
                            aiStats = aiStats,
                            httpLogs = httpLogs,
                            hasKey = hasKey,
                            isOnlineNow = isOnlineNow,
                            isGenerating = isGenerating,
                            onAnalyzeStatsClick = {
                                activeTab = VikaSheetTab.TASKS
                                if (hasKey && isOnlineNow) {
                                    executeTask(
                                        userTask = "Разбери текущую статистику сейфа и настроек защиты: где красавчик, а что стоит дожать?",
                                        includeImage = false,
                                        includeAnalytics = true,
                                        systemOverride = ByokManager.PROMPT_ANALYTICS
                                    )
                                } else {
                                    scope.launch {
                                        val offlineSummary = withContext(Dispatchers.IO) {
                                            VaultAnalytics.buildTelemetrySummaryForAi(context)
                                        }
                                        ByokManager.addChatEntry(
                                            ByokManager.AiChatEntry(
                                                modelId = "Локальная статистика",
                                                userTask = "Аудит статистики сейфа и защиты (без сети/ключа)",
                                                replyText = offlineSummary,
                                                hadImage = false,
                                                latencyMs = 0L,
                                                totalTokens = 0,
                                                isError = false,
                                                engineBadge = "📊 ЛОКАЛЬНАЯ СТАТИСТИКА"
                                            )
                                        )
                                        refreshTelemetryAsync()
                                    }
                                }
                            }
                        )
                    }

                    VikaSheetTab.KEYS_MODELS -> {
                        VikaKeysModelsTabContent(
                            context = context,
                            activeProvider = activeProvider,
                            configuredProviders = configuredProviders,
                            keyCounts = allKeyPoolCounts,
                            providerEndpoint = providerEndpoint,
                            activeRole = activeRole,
                            reasoningLevel = reasoningLevel,
                            hasKey = hasKey,
                            isStrongBoxSupported = isStrongBoxSupported,
                            isOrbotInstalled = isOrbotInstalled,
                            proxyProbeStatus = proxyProbeStatus,
                            contextMemoryEnabled = contextMemoryEnabled,
                            selectedModel = selectedModel,
                            discoveredModels = discoveredModels,
                            customPrompt = customPrompt,
                            transportConfig = transportConfig,
                            isFetchingModels = isFetchingModels,
                            modelStatusText = modelStatusText,
                            httpLogs = httpLogs,
                            onSelectProvider = { p ->
                                ByokManager.selectProvider(context, p)
                                onStatusMessage("ПРОВАЙДЕР: ${p.displayName}")
                            },
                            onSelectRole = { role ->
                                ByokManager.selectRolePreset(context, role)
                                onStatusMessage("РОЛЬ: ${role.titleRu}")
                            },
                            onSelectReasoning = { level ->
                                ByokManager.selectReasoningLevel(context, level)
                                onStatusMessage("РАССУЖДЕНИЕ: ${level.titleRu}")
                            },
                            onTriggerModelDiscovery = { explicit -> triggerModelDiscovery(explicit, activeProvider) },
                            onDeleteKey = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        ByokManager.deleteKey(context, activeProvider)
                                    }
                                    refreshTelemetryAsync()
                                }
                            },
                            onStatusMessage = onStatusMessage
                        )
                    }
                }
            }
        }
    }

    if (showEngineSheet) {
        VikaEngineSheet(
            context = context,
            activeProvider = activeProvider,
            configuredProviders = configuredProviders,
            keyCounts = allKeyPoolCounts,
            keyPool = keyPoolSummaries,
            providerRoutePolicies = providerRoutePolicies,
            cascadeConfig = cascadeConfig,
            transportConfig = transportConfig,
            onSelectProvider = { p ->
                ByokManager.selectProvider(context, p)
                onStatusMessage("ПРОВАЙДЕР: ${p.displayName}")
            },
            onStatusMessage = onStatusMessage,
            onDismiss = { showEngineSheet = false }
        )
    }
}

internal fun formatCloudErrorForUserRu(
    rawMessage: String,
    modelId: String,
    transportConfig: ByokManager.ProxyTransportConfig,
    provider: AiProvider = AiProvider.GEMINI
): String {
    val low = rawMessage.lowercase()
    return when {
        low.contains("429") || low.contains("quota") || low.contains("resource_exhausted") || low.contains("rate limit") ->
            "${provider.shortBadge}: модель «$modelId» исчерпала лимит запросов (429). Выбери другую модель/провайдера в выпадающем списке сверху или жми «⚡ Малипусики Офлайн».\nДетали API: $rawMessage"
        low.contains("401") || low.contains("403") ->
            "${provider.shortBadge}: Ключ не принят или нет доступа (401/403) к «$modelId» ($rawMessage). Проверь ключ во вкладке «🔑 Ключи»."
        low.contains("402") ->
            "${provider.shortBadge}: нужен баланс или бесплатная модель (:free) (код 402).\nДетали: $rawMessage"
        low.contains("404") ->
            "${provider.shortBadge}: модель «$modelId» не найдена (404). Обнови модели или URL во вкладке «🔑 Ключи»."
        low.contains("500") || low.contains("502") || low.contains("503") || low.contains("504") || low.contains("overloaded") || low.contains("high demand") ->
            "Серверы ${provider.displayName} временно перегружены (5xx). Попробуй другого провайдера из списка сверху или повтори позже.\nДетали: $rawMessage"
        transportConfig.mode != ByokManager.TransportMode.DIRECT_TLS &&
            (low.contains("connect") || low.contains("socks") || low.contains("refused") || low.contains("socket") || low.contains("timeout")) ->
            "Не удалось подключиться к ${provider.shortBadge} через прокси ${transportConfig.host}:${transportConfig.port}. Проверь Orbot/Тор или переключи на «Прямой канал».\nДетали: $rawMessage"
        low.contains("timeout") || low.contains("таймаут") ->
            "Превышено время ожидания ответа от ${provider.displayName} (таймаут). Проверь интернет/VPN или нажми «⚡ Малипусики Офлайн»."
        low.contains("unable to resolve") || low.contains("dns") || low.contains("network") ->
            "Нет связи с сервером ${provider.displayName} (DNS или интернет не отвечает). Проверь сеть, VPN или NextDNS.\nДетали: $rawMessage"
        else ->
            "${provider.shortBadge}: не удалось выполнить запрос ($modelId): ${rawMessage.ifBlank { "неизвестная ошибка сети" }}"
    }
}

private data class Tuple4<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
