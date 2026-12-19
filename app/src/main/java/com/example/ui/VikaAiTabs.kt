package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ByokManager
import com.example.assist.GeminiByokClient
import com.example.assist.ReasoningLevel
import com.example.assist.VikaRolePreset
import com.example.camera.VideoKeyframeExtractor
import com.example.privacy.LocalSymbiosisCvEngine
import com.example.security.SecureClipboard
import com.example.security.VaultAnalytics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private val TabCard = Color(0xFF10171E)
private val TabBorder = Color(0xFF20303D)
private val TabGreen = Color(0xFF00FF66)
private val TabGreenDark = Color(0xFF008F39)
private val TabCyan = Color(0xFF00E5FF)
private val TabRed = Color(0xFFFF1744)
private val TabAmber = Color(0xFFFFC107)
private val TabMuted = Color(0xFF8FA3B0)

internal enum class AiFrameMode {
    FULL_ONLY,
    SYMBIOSIS_CROP,
    BG_ISOLATE,
    TEXT_ONLY
}

internal data class VikaStagedPreviewState(
    val bytes: ByteArray? = null,
    val mime: String = "image/webp",
    val cropBytes: ByteArray? = null,
    val cropMime: String = "image/webp",
    val bitmap: Bitmap? = null,
    val report: LocalSymbiosisCvEngine.SymbiosisReport? = null,
    val note: String = "",
    val mode: AiFrameMode? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.VikaTasksTabContent(
    context: Context,
    activeProvider: AiProvider,
    configuredProviders: Set<AiProvider>,
    keyCounts: Map<AiProvider, Int> = emptyMap(),
    selectedModel: String,
    discoveredModels: List<ByokManager.DiscoveredModel>,
    activeRole: VikaRolePreset,
    reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    onSelectProvider: (AiProvider) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectRole: (VikaRolePreset) -> Unit,
    onSelectReasoning: (ReasoningLevel) -> Unit = {},
    hasKey: Boolean,
    isOnlineNow: Boolean,
    hasMediaSource: Boolean,
    externalBitmap: Bitmap?,
    externalVideoFile: File?,
    frameMode: AiFrameMode,
    onFrameModeChange: (AiFrameMode) -> Unit,
    videoEnableCrop: Boolean,
    onVideoCropToggle: () -> Unit,
    stagedPreview: VikaStagedPreviewState,
    isCapturingPreview: Boolean,
    isGenerating: Boolean,
    chatFeed: List<ByokManager.AiChatEntry>,
    lastCloudErrorBanner: String?,
    onDismissCloudErrorBanner: () -> Unit,
    taskInput: String,
    onTaskInputChange: (String) -> Unit,
    onClearStagedPreview: () -> Unit,
    onCapturePreview: () -> Unit,
    onSwitchToKeysTab: () -> Unit,
    onExecuteTask: (userTask: String, includeImage: Boolean, includeAnalytics: Boolean, forceLocalOnly: Boolean, systemOverride: String?) -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val chatListState = rememberLazyListState()
    val hasHeaderOfflineBanner = !hasKey || !isOnlineNow
    val hasMediaControls = externalVideoFile != null || hasMediaSource
    val hasMediaPreviewBar = (frameMode != AiFrameMode.TEXT_ONLY && externalVideoFile != null) ||
        (frameMode != AiFrameMode.TEXT_ONLY && externalVideoFile == null && hasMediaSource)
    val hasErrorBanner = !lastCloudErrorBanner.isNullOrBlank()
    val chatFeedStartIndex = 1 +
        (if (hasHeaderOfflineBanner) 1 else 0) +
        (if (hasMediaControls) 1 else 0) +
        (if (hasMediaPreviewBar) 1 else 0) +
        (if (hasErrorBanner) 1 else 0)

    LaunchedEffect(chatFeed.firstOrNull()?.id, isGenerating, chatFeedStartIndex) {
        if (chatFeed.isNotEmpty() || isGenerating) {
            chatListState.animateScrollToItem(chatFeedStartIndex)
        }
    }

    VikaCompactAiSelectorStrip(
        activeProvider = activeProvider,
        configuredProviders = configuredProviders,
        keyCounts = keyCounts,
        hasActiveKey = hasKey,
        selectedModel = selectedModel,
        discoveredModels = discoveredModels,
        activeRole = activeRole,
        reasoningLevel = reasoningLevel,
        onSelectProvider = onSelectProvider,
        onSelectModel = onSelectModel,
        onSelectRole = onSelectRole,
        onSelectReasoning = onSelectReasoning
    )
    Spacer(modifier = Modifier.height(6.dp))

    LazyColumn(
        state = chatListState,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 120.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (hasHeaderOfflineBanner) {
            item(key = "vika_offline_banner") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TabCard, RoundedCornerShape(10.dp))
                        .border(1.dp, TabAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                        Text(
                            text = if (!isOnlineNow) "🔴 ОФЛАЙН • 6 МАЛИПУСИКОВ ГОТОВЫ" else "⚡ ОФЛАЙН-МАЛИПУСИКИ АКТИВНЫ",
                            color = TabAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                        Text(
                            text = if (!isOnlineNow) "Сеть не нужна — жми чип снизу" else "Работают без ключа; ключ ${activeProvider.shortBadge} — для облака",
                            color = Color.White,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!hasKey) {
                        Button(
                            onClick = onSwitchToKeysTab,
                            colors = ButtonDefaults.buttonColors(containerColor = TabCyan),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("🔑 КЛЮЧ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        if (externalVideoFile != null) {
            item(key = "vika_video_mode_row") {
                VikaVideoModeSelectorRow(
                    frameMode = frameMode,
                    videoEnableCrop = videoEnableCrop,
                    onFrameModeChange = onFrameModeChange,
                    onVideoCropToggle = onVideoCropToggle
                )
            }
        } else if (hasMediaSource) {
            item(key = "vika_photo_mode_row") {
                VikaPhotoModeSelectorRow(
                    frameMode = frameMode,
                    onFrameModeChange = onFrameModeChange
                )
            }
        }

        if (frameMode != AiFrameMode.TEXT_ONLY && externalVideoFile != null) {
            item(key = "vika_video_preview_item") {
                VikaVideoPreviewBar(externalVideoFile = externalVideoFile)
            }
        } else if (frameMode != AiFrameMode.TEXT_ONLY && externalVideoFile == null && hasMediaSource) {
            item(key = "vika_frame_preview_item") {
                VikaFramePreviewBar(
                    externalBitmap = externalBitmap,
                    stagedPreview = stagedPreview,
                    isCapturingPreview = isCapturingPreview,
                    isGenerating = isGenerating,
                    onClearPreview = onClearStagedPreview,
                    onCapturePreview = onCapturePreview
                )
            }
        }

        item(key = "vika_quick_tasks_item") {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vika_quick_tasks_flow"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VikaQuickTaskChip("⚡ Малипусики Офлайн") {
                    onExecuteTask("Полный локальный разбор малипусиками", true, false, true, null)
                }
                VikaQuickTaskChip("🛰️ Сканер угроз") {
                    onExecuteTask("Проверка угроз устройства: внешние экраны, отладка, сети", false, false, true, null)
                }
                VikaQuickTaskChip("👁️ Разбор кадра") {
                    onExecuteTask("Разбери что на кадре: ключевые детали, риски и чё делать дальше.", frameMode != AiFrameMode.TEXT_ONLY, false, false, null)
                }
                VikaQuickTaskChip("🛡️ Дозор-триаж") {
                    onExecuteTask("Оцени обстановку на кадре: кто в кадре, форма или гражданка, уровень угрозы.", frameMode != AiFrameMode.TEXT_ONLY, false, false, ByokManager.PROMPT_SENTINEL)
                }
                VikaQuickTaskChip("📝 Чтение текста") {
                    onExecuteTask("Вытащи весь текст, даты, цифры и печати без выдумок.", frameMode != AiFrameMode.TEXT_ONLY, false, false, ByokManager.PROMPT_OCR)
                }
                VikaQuickTaskChip("🚗 Поиск утечек") {
                    onExecuteTask("Проверь на палево: номера, вывески, ориентиры, лица, отражения.", frameMode != AiFrameMode.TEXT_ONLY, false, false, ByokManager.PROMPT_OSINT)
                }
                VikaQuickTaskChip("📊 Аудит статы") {
                    onExecuteTask("Сделай краткий аудит нашей текущей статистики и защиты.", false, true, false, ByokManager.PROMPT_ANALYTICS)
                }
            }
        }

        if (hasErrorBanner) {
            item(key = "vika_cloud_error_banner_item") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TabRed.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .border(1.dp, TabRed.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("vika_cloud_error_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "⚠️ $lastCloudErrorBanner",
                        color = TabRed,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismissCloudErrorBanner
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Скрыть ошибку", tint = TabRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (isGenerating) {
            item(key = "vika_generating_banner") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TabCard, RoundedCornerShape(10.dp))
                        .border(1.dp, TabCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(color = TabCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(
                        text = "⚡ Обрабатываю кадр и формирую ответ...",
                        color = TabCyan,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
            }
        }
        if (chatFeed.isEmpty() && !isGenerating) {
            item(key = "vika_empty_hint") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Psychology, contentDescription = "Вика", tint = TabCyan.copy(alpha = 0.7f), modifier = Modifier.size(32.dp))
                    Spacer(modifier = Modifier.height(4.dp))
                    val hintText = if (externalVideoFile != null) {
                        "Режим разбора видео:\n" +
                            "• «🎬 ВИДЕО (≤2м / 5к)» -> достаёт до 5 ключевых кадров по всему ролику (очищены от скрытых меток)\n" +
                            "• «🎯 +КРОП» -> добавляет крупный фрагмент цели на самом чётком кадре\n" +
                            "• «💬 ТЕКСТ» -> ответ только по вопросу без передачи видеокадров\n" +
                            "• Нет сети или сдох лимит -> авто-подхват 6 локальных малипусиков по всем таймкодам!"
                    } else {
                        "Выбери режим сверху:\n" +
                            "• «🖼️ ВСЯ» -> чистый полный кадр только в облако\n" +
                            "• «🎯 +КРОП» -> локальный поиск цели (крупный вырез + теги) + облако\n" +
                            "• «✂️ БЕЗ ФОНА» -> размывает фон на устройстве перед отправкой\n" +
                            "• Нет сети или сдох лимит -> авто-подхват 6 локальных малипусиков!"
                    }
                    Text(
                        text = hintText,
                        color = TabMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        } else {
            items(chatFeed, key = { it.id }) { msg ->
                VikaChatMessageCard(
                    entry = msg,
                    onCopy = {
                        SecureClipboard.copySensitive(context, "Ответ Вики ИИ", msg.replyText)
                        onStatusMessage("ОТВЕТ СКОПИРОВАН (АВТО-ОЧИСТКА 45с)")
                    }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = taskInput,
            onValueChange = onTaskInputChange,
            placeholder = { Text("Малая, посмотри чё тут...", color = TabMuted, fontSize = 12.sp) },
            maxLines = 3,
            modifier = Modifier.weight(1f),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TabCyan,
                unfocusedBorderColor = TabBorder,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )
        Button(
            onClick = {
                val txt = taskInput.trim()
                if (txt.isNotEmpty() && !isGenerating) {
                    onTaskInputChange("")
                    onExecuteTask(txt, frameMode != AiFrameMode.TEXT_ONLY, false, false, null)
                }
            },
            enabled = !isGenerating && taskInput.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = TabGreenDark),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(52.dp).testTag("vika_send_btn")
        ) {
            if (isGenerating) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            } else {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить", tint = Color.White)
            }
        }
    }
}

@Composable
private fun VikaVideoModeSelectorRow(
    frameMode: AiFrameMode,
    videoEnableCrop: Boolean,
    onFrameModeChange: (AiFrameMode) -> Unit,
    onVideoCropToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val vidSel = frameMode != AiFrameMode.TEXT_ONLY
        Box(
            modifier = Modifier
                .weight(1.3f)
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (vidSel) TabGreen.copy(alpha = 0.2f) else TabCard)
                .border(1.dp, if (vidSel) TabGreen else TabBorder, RoundedCornerShape(8.dp))
                .clickable { onFrameModeChange(AiFrameMode.SYMBIOSIS_CROP) },
            contentAlignment = Alignment.Center
        ) {
            Text("🎬 ВИДЕО (≤2м / 5к)", color = if (vidSel) TabGreen else TabMuted, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        }
        if (vidSel) {
            Box(
                modifier = Modifier
                    .weight(0.9f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (videoEnableCrop) TabAmber.copy(alpha = 0.2f) else TabCard)
                    .border(1.dp, if (videoEnableCrop) TabAmber else TabBorder, RoundedCornerShape(8.dp))
                    .clickable { onVideoCropToggle() },
                contentAlignment = Alignment.Center
            ) {
                Text(if (videoEnableCrop) "🎯 +КРОП" else "КРОП ВЫКЛ", color = if (videoEnableCrop) TabAmber else TabMuted, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 9.sp)
            }
        }
        Box(
            modifier = Modifier
                .weight(0.8f)
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (!vidSel) TabCyan.copy(alpha = 0.2f) else TabCard)
                .border(1.dp, if (!vidSel) TabCyan else TabBorder, RoundedCornerShape(8.dp))
                .clickable { onFrameModeChange(AiFrameMode.TEXT_ONLY) },
            contentAlignment = Alignment.Center
        ) {
            Text("💬 ТЕКСТ", color = if (!vidSel) TabCyan else TabMuted, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VikaPhotoModeSelectorRow(
    frameMode: AiFrameMode,
    onFrameModeChange: (AiFrameMode) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vika_photo_modes_flow"),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf(
                Triple(AiFrameMode.FULL_ONLY, "🖼️ ВСЯ", TabGreen),
                Triple(AiFrameMode.SYMBIOSIS_CROP, "🎯 +КРОП", TabAmber),
                Triple(AiFrameMode.BG_ISOLATE, "✂️ БЕЗ ФОНА", TabCyan),
                Triple(AiFrameMode.TEXT_ONLY, "💬 ТЕКСТ", Color.White)
            ).forEach { (m, label, accent) ->
                val sel = frameMode == m
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) accent.copy(alpha = 0.28f) else TabCard)
                        .border(if (sel) 1.5.dp else 1.dp, if (sel) accent else TabBorder, RoundedCornerShape(8.dp))
                        .clickable { onFrameModeChange(m) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (sel) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(accent)
                            )
                        }
                        Text(
                            text = label,
                            color = if (sel) accent else TabMuted,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
        val activeHint = when (frameMode) {
            AiFrameMode.FULL_ONLY -> "Сейчас: весь кадр целиком без лишней обрезки (только в облако)."
            AiFrameMode.SYMBIOSIS_CROP -> "Сейчас: выделение цели крупным планом + теги сцены + облако."
            AiFrameMode.BG_ISOLATE -> "Сейчас: размывает фон вокруг человека прямо на телефоне перед отправкой."
            AiFrameMode.TEXT_ONLY -> "Сейчас: только текстовый вопрос, картинка с камеры не передаётся."
        }
        Text(
            text = activeHint,
            color = TabMuted,
            fontSize = 9.sp,
            lineHeight = 12.sp
        )
    }
}

@Composable
private fun VikaFramePreviewBar(
    externalBitmap: Bitmap?,
    stagedPreview: VikaStagedPreviewState,
    isCapturingPreview: Boolean,
    isGenerating: Boolean,
    onClearPreview: () -> Unit,
    onCapturePreview: () -> Unit
) {
    val activeThumbBmp = externalBitmap ?: stagedPreview.bitmap
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TabCard, RoundedCornerShape(10.dp))
            .border(1.dp, TabBorder, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (activeThumbBmp != null && !activeThumbBmp.isRecycled) {
            Image(
                bitmap = activeThumbBmp.asImageBitmap(),
                contentDescription = "Предпросмотр кадра для ИИ",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, TabGreen.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            )
            Column(modifier = Modifier.weight(1f)) {
                val fmtRu = if (stagedPreview.mime.contains("webp", ignoreCase = true)) "ВебП" else "ЖПЕГ"
                val sizeInfo = stagedPreview.bytes?.let { "${it.size / 1024} КБ ($fmtRu)" } ?: "Из Сейфа"
                Text(
                    text = "КАДР ГОТОВ: ${activeThumbBmp.width}x${activeThumbBmp.height}",
                    color = TabGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                Text(
                    text = "$sizeInfo${stagedPreview.note}",
                    color = TabMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (externalBitmap == null) {
                IconButton(
                    onClick = onClearPreview,
                    modifier = Modifier.size(48.dp).testTag("vika_clear_preview_btn")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Сбросить кадр", tint = TabMuted)
                }
            }
        } else if (externalBitmap == null) {
            Text(
                text = "Кадр не зафиксирован (снимет автоматически при отправке или сними превью сейчас):",
                color = TabMuted,
                fontSize = 9.sp,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onCapturePreview,
                enabled = !isCapturingPreview && !isGenerating,
                colors = ButtonDefaults.buttonColors(containerColor = TabCyan),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("vika_capture_preview_btn")
            ) {
                Text(
                    if (isCapturingPreview) "..." else "📷 КАДР",
                    color = Color.Black,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun VikaVideoPreviewBar(externalVideoFile: File) {
    var thumbBmp by remember(externalVideoFile) { mutableStateOf<Bitmap?>(null) }
    var durationSec by remember(externalVideoFile) { mutableStateOf<Int?>(null) }
    var resolutionText by remember(externalVideoFile) { mutableStateOf<String?>(null) }

    DisposableEffect(externalVideoFile) {
        onDispose {
            thumbBmp?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    LaunchedEffect(externalVideoFile) {
        val probed = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            var bmp: Bitmap? = null
            var sec: Int? = null
            var res: String? = null
            try {
                retriever.setDataSource(externalVideoFile.absolutePath)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (durMs != null && durMs > 0L) {
                    sec = (durMs / 1000L).toInt().coerceAtLeast(1)
                }
                val vw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val vh = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (vw != null && vh != null && vw > 0 && vh > 0) {
                    res = "${vw}x${vh}"
                }
                val probeTsUs = ((durMs ?: 1000L) * 200L).coerceAtLeast(0L)
                val raw = try {
                    retriever.getFrameAtTime(probeTsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } catch (_: Exception) {
                    null
                }
                if (raw != null) {
                    val curMax = max(raw.width, raw.height)
                    bmp = if (curMax > 256) {
                        val ratio = 256f / curMax.toFloat()
                        val nw = (raw.width * ratio).roundToInt().coerceAtLeast(1)
                        val nh = (raw.height * ratio).roundToInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(raw, nw, nh, true).also {
                            if (it !== raw) raw.recycle()
                        }
                    } else {
                        raw
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
            Triple(bmp, sec, res)
        }
        thumbBmp?.let { if (it !== probed.first && !it.isRecycled) it.recycle() }
        thumbBmp = probed.first
        durationSec = probed.second
        resolutionText = probed.third
    }

    val sizeKb = (externalVideoFile.length() / 1024L).coerceAtLeast(1L)
    val sizeText = if (sizeKb >= 1024L) {
        String.format(Locale.US, "%.1f МБ", sizeKb / 1024f)
    } else {
        "$sizeKb КБ"
    }
    val headerText = if (durationSec != null) {
        "ВИДЕО ГОТОВО • ${VideoKeyframeExtractor.formatTimestampMmSs(durationSec!!)}"
    } else {
        "ВИДЕО ИЗ СЕЙФА ГОТОВО"
    }
    val subText = listOfNotNull(
        sizeText,
        resolutionText,
        externalVideoFile.name
    ).joinToString(" • ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TabCard, RoundedCornerShape(10.dp))
            .border(1.dp, TabGreen.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(8.dp)
            .testTag("vika_video_preview_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val activeThumb = thumbBmp
        if (activeThumb != null && !activeThumb.isRecycled) {
            Image(
                bitmap = activeThumb.asImageBitmap(),
                contentDescription = "Превью видео из Сейфа",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, TabGreen.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0A1218))
                    .border(1.dp, TabGreen.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("🎬", fontSize = 22.sp)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = headerText,
                color = TabGreen,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subText,
                color = TabMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ColumnScope.VikaAnalyticsTabContent(
    localSnap: VaultAnalytics.LocalAnalyticsSnapshot,
    activeProvider: AiProvider,
    selectedModel: String,
    discoveredModelsCount: Int,
    aiStats: ByokManager.AiSessionStats,
    httpLogs: List<ByokManager.SanitizedHttpLog>,
    hasKey: Boolean,
    isOnlineNow: Boolean,
    isGenerating: Boolean,
    onAnalyzeStatsClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TabCard, RoundedCornerShape(12.dp))
                .border(1.dp, TabBorder, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text("📦 СЕЙФ И СЖАТИЕ КОДЕКА", color = TabGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VikaStatTile("ДИСК (СЕЙФ)", "${localSnap.diskFilesCount} шт", VaultAnalytics.formatBytesHuman(localSnap.diskTotalBytes), TabGreen, Modifier.weight(1f))
                VikaStatTile("ОЗУ (ПАМЯТЬ)", "${localSnap.ramShotsCount} шт", VaultAnalytics.formatBytesHuman(localSnap.ramTotalBytes), TabCyan, Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            val avgText = if (localSnap.avgPhotoKb > 0) "${localSnap.avgPhotoKb} КБ (экономия ~${localSnap.estimatedSavedPercent}%)" else "нет снятых фото"
            Text("• Фото / Видео: ${localSnap.diskPhotosCount + localSnap.ramPhotosCount} фото / ${localSnap.diskVideosCount + localSnap.ramVideosCount} видео", color = Color.White, fontSize = 11.sp)
            Text("• Пресет: ${localSnap.activePreset.labelRu} • Анти-шум матрицы: ${if (localSnap.antiPrnuActive) "ВКЛ" else "ВЫКЛ"}", color = TabMuted, fontSize = 11.sp)
            Text("• Средний кадр: $avgText", color = TabCyan, fontSize = 11.sp)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TabCard, RoundedCornerShape(12.dp))
                .border(1.dp, TabBorder, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🛡️ ГОТОВНОСТЬ ЗАЩИТЫ", color = TabCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(
                    "${localSnap.readinessScore} / ${localSnap.readinessMax}",
                    color = if (localSnap.readinessScore >= 5) TabGreen else TabAmber,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { localSnap.readinessScore.toFloat() / localSnap.readinessMax.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (localSnap.readinessScore >= 5) TabGreen else TabAmber,
                trackColor = Color(0xFF1A2632)
            )
            Spacer(modifier = Modifier.height(8.dp))
            localSnap.protections.forEach { check ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(check.label, color = if (check.enabled) Color.White else TabMuted, fontSize = 11.sp)
                    Text(
                        if (check.enabled) "ВКЛ" else "ВЫКЛ",
                        color = if (check.enabled) TabGreen else TabAmber,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TabCard, RoundedCornerShape(12.dp))
                .border(1.dp, TabBorder, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text("⚡ ОБЛАЧНАЯ СЕССИЯ", color = TabCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Text("• Провайдер: ${activeProvider.displayName} • Модель: $selectedModel (с ключа: $discoveredModelsCount)", color = Color.White, fontSize = 11.sp)
            Text("• Запросы: ${aiStats.queriesCount} (успех: ${aiStats.successCount} / ошибки: ${aiStats.errorCount})", color = TabMuted, fontSize = 11.sp)
            Text("• Токены: ${aiStats.totalTokens} (вход ${aiStats.totalPromptTokens} + выход ${aiStats.totalOutputTokens})", color = TabCyan, fontSize = 11.sp)
            Text("• Последний отклик сети: ${aiStats.lastLatencyMs} мс", color = TabMuted, fontSize = 11.sp)

            val recentErrors = remember(httpLogs) {
                httpLogs.filter { it.httpCode !in 200..299 }.take(4)
            }
            if (recentErrors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TabRed.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        .border(1.dp, TabRed.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(8.dp)
                        .testTag("vika_analytics_errors_card"),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        "⚠️ ПОСЛЕДНИЕ ОШИБКИ СЕТИ (${recentErrors.size}):",
                        color = TabRed,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    recentErrors.forEach { l ->
                        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(l.timestampMs))
                        Text(
                            text = "[$ts] Код ${l.httpCode} (${l.latencyMs} мс): ${l.detail}",
                            color = Color.White,
                            fontSize = 10.sp,
                            lineHeight = 13.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onAnalyzeStatsClick,
                enabled = !isGenerating,
                colors = ButtonDefaults.buttonColors(containerColor = TabGreenDark),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("vika_analyze_stats_btn")
            ) {
                Text(
                    if (hasKey && isOnlineNow) "🧠 ВИКА, РАЗБЕРИ СТАТИСТИКУ" else "📊 РАЗБРАТЬ СТАТИСТИКУ (ОФЛАЙН)",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.VikaKeysModelsTabContent(
    context: Context,
    activeProvider: AiProvider,
    configuredProviders: Set<AiProvider>,
    keyCounts: Map<AiProvider, Int> = emptyMap(),
    providerEndpoint: String,
    activeRole: VikaRolePreset,
    reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    hasKey: Boolean,
    isStrongBoxSupported: Boolean,
    isOrbotInstalled: Boolean,
    proxyProbeStatus: GeminiByokClient.ProxyProbeResult?,
    contextMemoryEnabled: Boolean,
    selectedModel: String,
    discoveredModels: List<ByokManager.DiscoveredModel>,
    customPrompt: String,
    transportConfig: ByokManager.ProxyTransportConfig,
    isFetchingModels: Boolean,
    modelStatusText: String?,
    httpLogs: List<ByokManager.SanitizedHttpLog>,
    onSelectProvider: (AiProvider) -> Unit,
    onSelectRole: (VikaRolePreset) -> Unit,
    onSelectReasoning: (ReasoningLevel) -> Unit = {},
    onTriggerModelDiscovery: (CharArray?) -> Unit,
    onDeleteKey: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var apiKeyInput by remember(activeProvider) { mutableStateOf("") }
    var endpointInput by remember(activeProvider, providerEndpoint) { mutableStateOf(providerEndpoint) }
    var endpointError by remember(activeProvider) { mutableStateOf<String?>(null) }
    var manualModelInput by remember(activeProvider) { mutableStateOf("") }
    var modelFilter by remember(activeProvider) { mutableStateOf("ALL") }
    var modelSearchQuery by remember(activeProvider) { mutableStateOf("") }
    var proxyHostInput by remember(transportConfig.host) { mutableStateOf(transportConfig.host) }
    var proxyPortInput by remember(transportConfig.port) { mutableStateOf(transportConfig.port.toString()) }
    var isProbingProxy by remember { mutableStateOf(false) }
    var proxyProbeResult by remember { mutableStateOf<GeminiByokClient.ProxyProbeResult?>(null) }

    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CompactSectionHeaderRow(
            title = "1. ПРОВАЙДЕР И КЛЮЧ ДОСТУПА",
            accent = TabGreen,
            helpTitle = "Хранение ключей и особенности ${activeProvider.shortBadge}",
            helpBody = "${activeProvider.noteRu}\n\nКаждый провайдер хранится в отдельном AES-256-GCM слоте KeyStore (${if (isStrongBoxSupported) "аппаратный чип StrongBox" else "защищённая среда TEE"}).",
            helpTestTag = "vika_keys_sec1_help_btn",
            helpDialogTag = "vika_keys_sec1_help_dialog"
        )

        ProviderTriangleDropdown(
            activeProvider = activeProvider,
            configuredProviders = configuredProviders,
            keyCounts = keyCounts,
            hasActiveKey = hasKey,
            buttonTag = "vika_keys_provider_dropdown_btn",
            compact = false,
            modifier = Modifier.fillMaxWidth(),
            onSelectProvider = onSelectProvider
        )

        if (activeProvider.requiresAccountId || activeProvider.requiresCustomBaseUrl) {
            val fieldLabel = if (activeProvider.requiresAccountId) {
                "Account ID Cloudflare (32 hex) или https://.../v1"
            } else {
                "Базовый URL OpenAI-совм. API (https://.../v1)"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = endpointInput,
                    onValueChange = {
                        endpointInput = it
                        endpointError = null
                    },
                    label = { Text(fieldLabel, fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("byok_provider_endpoint_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TabCyan,
                        unfocusedBorderColor = TabBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                Button(
                    onClick = {
                        val trimmed = endpointInput.trim()
                        val validation = if (activeProvider == AiProvider.CLOUDFLARE) {
                            AiProviderCatalog.resolveCloudflareOpenAiBaseUrl(trimmed)
                        } else {
                            AiProviderCatalog.validateAndNormalizeBaseUrl(trimmed)
                        }
                        validation.onSuccess { validUrl ->
                            val toSave = if (activeProvider == AiProvider.CLOUDFLARE) trimmed else validUrl
                            endpointInput = toSave
                            ByokManager.saveProviderEndpointConfig(context, toSave, activeProvider)
                            endpointError = null
                            onStatusMessage("АДРЕС ${activeProvider.shortBadge} СОХРАНЁН")
                        }.onFailure { err ->
                            endpointError = err.message ?: "Некорректный адрес API"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TabCyan),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp).testTag("byok_provider_endpoint_save_btn")
                ) {
                    Text("ОК", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
            endpointError?.let { errTxt ->
                Text(errTxt, color = TabRed, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }

        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = {
                Text(
                    if (hasKey) "Ключ ${activeProvider.shortBadge} сохранён (введи новый для замены)"
                    else "Вставь ${activeProvider.keyPlaceholder}",
                    fontSize = 11.sp
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("byok_api_key_input"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TabCyan,
                unfocusedBorderColor = TabBorder,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val raw = apiKeyInput.trim()
                    if (raw.isNotEmpty()) {
                        if ((activeProvider.requiresAccountId || activeProvider.requiresCustomBaseUrl) && endpointInput.isNotBlank()) {
                            val trimmedEp = endpointInput.trim()
                            val epRes = if (activeProvider == AiProvider.CLOUDFLARE) {
                                AiProviderCatalog.resolveCloudflareOpenAiBaseUrl(trimmedEp)
                            } else {
                                AiProviderCatalog.validateAndNormalizeBaseUrl(trimmedEp)
                            }
                            epRes.onSuccess { validUrl ->
                                ByokManager.saveProviderEndpointConfig(
                                    context,
                                    if (activeProvider == AiProvider.CLOUDFLARE) trimmedEp else validUrl,
                                    activeProvider
                                )
                            }
                        }
                        val chars = raw.toCharArray()
                        ByokManager.saveKey(context, chars.clone(), activeProvider)
                        apiKeyInput = ""
                        onTriggerModelDiscovery(chars)
                    }
                },
                enabled = !isFetchingModels && apiKeyInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = TabGreenDark),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(48.dp).testTag("byok_save_key_btn")
            ) {
                Text("СОХРАНИТЬ", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
            }

            if (hasKey) {
                Button(
                    onClick = { onTriggerModelDiscovery(null) },
                    enabled = !isFetchingModels,
                    colors = ButtonDefaults.buttonColors(containerColor = TabCard),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    if (isFetchingModels) {
                        CircularProgressIndicator(color = TabCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить модели", tint = TabCyan)
                    }
                }
                Button(
                    onClick = onDeleteKey,
                    colors = ButtonDefaults.buttonColors(containerColor = TabRed.copy(alpha = 0.85f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Удалить ключ", tint = Color.White)
                }
            }
        }

        modelStatusText?.let { status ->
            Text(status, color = TabCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }

        HorizontalDivider(color = TabBorder)

        CompactSectionHeaderRow(
            title = "1Б. КАНАЛ (TLS / TOR SOCKS5)",
            accent = TabCyan,
            helpTitle = "Шифрованный канал связи",
            helpBody = "Все запросы идут только по шифрованному каналу (TLS 1.3/1.2) без сетевого кеша, cookie и редиректов.\n\nТор-клиент (Orbot) в системе: ${if (isOrbotInstalled) "НАЙДЕН ✅" else "не установлен"}.",
            helpTestTag = "vika_keys_sec1b_help_btn",
            trailing = {
                Text(
                    text = if (isOrbotInstalled) "Tor OK" else "Нет Tor",
                    color = if (isOrbotInstalled) TabGreen else TabMuted,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("byok_transport_flow"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ByokManager.TransportMode.values().forEach { tm ->
                val sel = transportConfig.mode == tm
                VikaSelectableChip(
                    label = tm.badgeRu,
                    selected = sel,
                    accent = TabGreen,
                    modifier = Modifier.testTag("byok_transport_${tm.name.lowercase()}")
                ) {
                    proxyProbeResult = null
                    val next = when (tm) {
                        ByokManager.TransportMode.DIRECT_TLS -> transportConfig.copy(mode = tm)
                        ByokManager.TransportMode.TOR_ORBOT_SOCKS5 -> ByokManager.ProxyTransportConfig(
                            mode = tm,
                            host = ByokManager.DEFAULT_TOR_HOST,
                            port = ByokManager.DEFAULT_TOR_PORT
                        )
                        ByokManager.TransportMode.CUSTOM_SOCKS5 -> transportConfig.copy(mode = tm)
                    }
                    ByokManager.saveTransportConfig(context, next)
                    onStatusMessage("КАНАЛ: ${next.describeShort()}")
                }
            }
        }
        if (transportConfig.mode != ByokManager.TransportMode.DIRECT_TLS) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = proxyHostInput,
                    onValueChange = { proxyHostInput = it },
                    label = { Text("Хост СОКС5", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TabCyan,
                        unfocusedBorderColor = TabBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = proxyPortInput,
                    onValueChange = { proxyPortInput = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Порт", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TabCyan,
                        unfocusedBorderColor = TabBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                Button(
                    onClick = {
                        val p = proxyPortInput.toIntOrNull()?.coerceIn(1, 65535) ?: ByokManager.DEFAULT_TOR_PORT
                        val updated = transportConfig.copy(
                            host = proxyHostInput.trim().ifEmpty { ByokManager.DEFAULT_TOR_HOST },
                            port = p
                        )
                        ByokManager.saveTransportConfig(context, updated)
                        proxyProbeResult = null
                        onStatusMessage("ПРОКСИ: ${updated.describeShort()}")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TabCyan),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("ОК", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isProbingProxy) return@Button
                        isProbingProxy = true
                        val p = proxyPortInput.toIntOrNull()?.coerceIn(1, 65535) ?: ByokManager.DEFAULT_TOR_PORT
                        val targetCfg = transportConfig.copy(
                            host = proxyHostInput.trim().ifEmpty { ByokManager.DEFAULT_TOR_HOST },
                            port = p
                        )
                        scope.launch {
                            val res = GeminiByokClient.probeSocks5Proxy(targetCfg)
                            proxyProbeResult = res
                            isProbingProxy = false
                            onStatusMessage(res.detailRu)
                        }
                    },
                    enabled = !isProbingProxy,
                    colors = ButtonDefaults.buttonColors(containerColor = TabCard),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("byok_probe_proxy_btn")
                ) {
                    Text(
                        text = if (isProbingProxy) "ПРОВЕРКА..." else "🔌 ПРОКСИ",
                        color = TabCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
                val activeProbe = proxyProbeResult ?: proxyProbeStatus
                activeProbe?.let { pr ->
                    Text(
                        text = pr.detailRu,
                        color = if (pr.socks5HandshakeOk) TabGreen else TabRed,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(TabCard)
                .border(1.dp, if (contextMemoryEnabled) TabGreen.copy(alpha = 0.45f) else TabBorder, RoundedCornerShape(8.dp))
                .clickable {
                    ByokManager.setContextMemoryEnabled(context, !contextMemoryEnabled)
                    onStatusMessage("КОНТЕКСТ ДИАЛОГА: ${if (!contextMemoryEnabled) "ВКЛ (4 хода)" else "ВЫКЛ (1 ход)"}")
                }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("byok_context_memory_toggle"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("🧠 Контекст диалога (до 4 ходов в ОЗУ)", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                Text("Передаёт недавние текстовые вопросы-ответы текущей сессии, на диск не пишется.", color = TabMuted, fontSize = 9.sp)
            }
            Switch(
                checked = contextMemoryEnabled,
                onCheckedChange = {
                    ByokManager.setContextMemoryEnabled(context, it)
                    onStatusMessage("КОНТЕКСТ ДИАЛОГА: ${if (it) "ВКЛ (4 хода)" else "ВЫКЛ (1 ход)"}")
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.Black,
                    checkedTrackColor = TabGreen,
                    uncheckedThumbColor = TabMuted,
                    uncheckedTrackColor = TabBorder
                )
            )
        }

        HorizontalDivider(color = TabBorder)

        Text("2. МОДЕЛИ ${activeProvider.shortBadge.uppercase()} (ключ: ${discoveredModels.size})", color = TabGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)

        ModelTriangleDropdown(
            activeProvider = activeProvider,
            selectedModel = selectedModel,
            discoveredModels = discoveredModels,
            buttonTag = "vika_keys_model_dropdown_btn",
            compact = false,
            modifier = Modifier.fillMaxWidth(),
            onSelectModel = { mId ->
                ByokManager.saveModelName(context, mId, activeProvider)
                onStatusMessage("МОДЕЛЬ: $mId")
            }
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL" to "Все", "FAST" to "Быстрые", "VISION" to "Зрение", "PRO" to "Мощные", "FREE" to "Free").forEach { (k, lbl) ->
                val sel = modelFilter == k
                VikaSelectableChip(
                    label = lbl,
                    selected = sel,
                    accent = TabCyan
                ) {
                    modelFilter = k
                }
            }
        }

        val combinedModels = remember(activeProvider, discoveredModels) {
            val curated = AiProviderCatalog.curatedModelsFor(activeProvider)
            if (discoveredModels.isEmpty()) curated else (discoveredModels + curated).distinctBy { it.id }
        }
        if (combinedModels.size > 10) {
            OutlinedTextField(
                value = modelSearchQuery,
                onValueChange = { modelSearchQuery = it },
                label = { Text("Поиск по ${combinedModels.size} моделям...", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("vika_keys_model_search_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TabCyan,
                    unfocusedBorderColor = TabBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
        }
        val filteredModels = remember(combinedModels, modelFilter, modelSearchQuery) {
            val q = modelSearchQuery.trim().lowercase()
            combinedModels.filter { m ->
                val hay = "${m.id} ${m.displayName}".lowercase()
                val matchesSearch = q.isEmpty() || hay.contains(q)
                val vision = AiProviderCatalog.inferVisionSupport(activeProvider, m.id, m.description)
                val matchesChip = when (modelFilter) {
                    "FAST" -> hay.contains("flash") || hay.contains("lite") || hay.contains("mini") || hay.contains("haiku") || hay.contains("instant") || hay.contains("8b") || hay.contains("fast") || hay.contains("turbo")
                    "VISION" -> vision == com.example.assist.VisionSupport.YES
                    "PRO" -> hay.contains("pro") || hay.contains("opus") || hay.contains("sonnet") || hay.contains("70b") || hay.contains("405b") || hay.contains("large") || hay.contains("r1")
                    "FREE" -> hay.contains(":free") || hay.contains("free") ||
                        m.description.contains("бесплат", ignoreCase = true) ||
                        m.description.contains("6/6") ||
                        hay.contains("glm-4.7-flash") || hay.contains("glm-4.6v-flash") || hay.contains("glm-4.5-flash")
                    else -> true
                }
                matchesSearch && matchesChip
            }
        }

        if (filteredModels.isEmpty()) {
            Text(
                text = if (hasKey) "По фильтру моделей нет — переключи фильтр или впиши код модели вручную." else "Список подтянется после ввода ключа.",
                color = TabMuted,
                fontSize = 10.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                filteredModels.take(30).forEach { m ->
                    val isCur = selectedModel == m.id
                    val vision = AiProviderCatalog.inferVisionSupport(activeProvider, m.id, m.description)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isCur) TabGreen.copy(alpha = 0.16f) else TabCard)
                            .border(1.dp, if (isCur) TabGreen else TabBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                ByokManager.saveModelName(context, m.id, activeProvider)
                                onStatusMessage("МОДЕЛЬ: ${m.id}")
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = m.id,
                                color = if (isCur) TabGreen else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            val bananaNote = if (m.displayName.contains("banana", ignoreCase = true)) {
                                " (название от Google, рабочая модель: ${m.id})"
                            } else ""
                            val tokInfo = if (m.inputTokenLimit > 0 || m.outputTokenLimit > 0) {
                                " • вход: ${m.inputTokenLimit / 1000}К / выход: ${m.outputTokenLimit / 1000}К"
                            } else ""
                            Text(
                                text = "${m.displayName}$bananaNote$tokInfo",
                                color = TabMuted,
                                fontSize = 9.sp,
                                lineHeight = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        VisionSupportBadge(vision)
                        if (isCur) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.Default.CheckCircle, contentDescription = "Выбрано", tint = TabGreen, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = manualModelInput,
                onValueChange = { manualModelInput = it },
                label = { Text("Или вписать код модели вручную", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TabCyan,
                    unfocusedBorderColor = TabBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            Button(
                onClick = {
                    val clean = manualModelInput.trim()
                    if (clean.isNotEmpty()) {
                        ByokManager.saveModelName(context, clean, activeProvider)
                        manualModelInput = ""
                        onStatusMessage("МОДЕЛЬ ЗАДАНА: $clean")
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = TabCyan),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("ОК", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        }

        HorizontalDivider(color = TabBorder)

        CollapsibleSectionCard(
            title = "3. РОЛЬ И ИНСТРУКЦИЯ ВИКИ",
            badgeText = activeRole.titleRu,
            badgeColor = TabCyan,
            accent = TabGreen,
            borderColor = TabBorder,
            containerColor = TabCard,
            initiallyExpanded = false,
            helpTitle = "Роль и системный промпт",
            helpBody = "Выбери пресет роли или отредактируй системную инструкцию для Вики. При переключении провайдера роль сохраняется.",
            headerTestTag = "vika_keys_sec3_header"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        ByokManager.selectRolePreset(context, VikaRolePreset.VIKA_BASE)
                        onStatusMessage("ИНСТРУКЦИЯ СБРОШЕНА НА БАЗУ ВИКИ")
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("СБРОС", color = TabCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }

            RoleTriangleDropdown(
                activeRole = activeRole,
                buttonTag = "vika_keys_role_dropdown_btn",
                compact = false,
                modifier = Modifier.fillMaxWidth(),
                onSelectRole = onSelectRole
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VikaRolePreset.values().filter { it != VikaRolePreset.CUSTOM }.forEach { preset ->
                    val isRoleSel = activeRole == preset
                    VikaSelectableChip(
                        label = preset.titleRu,
                        selected = isRoleSel,
                        accent = TabCyan
                    ) {
                        onSelectRole(preset)
                    }
                }
            }

            OutlinedTextField(
                value = customPrompt,
                onValueChange = { ByokManager.saveCustomPrompt(context, it) },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 180.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TabGreen,
                    unfocusedBorderColor = TabBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
        }

        HorizontalDivider(color = TabBorder)

        CompactSectionHeaderRow(
            title = "3Б. ГЛУБИНА РАССУЖДЕНИЯ ИИ",
            accent = TabGreen,
            helpTitle = "Как работает уровень рассуждения",
            helpBody = "Авто = быстрый баланс; Лёгкое/Среднее/Максимум — глубже думает (показываются только реально поддерживаемые выбранной моделью уровни, на прямых моделях автоматически отключается).",
            helpTestTag = "vika_keys_sec3b_help_btn"
        )
        ReasoningTriangleDropdown(
            activeProvider = activeProvider,
            selectedModel = selectedModel,
            reasoningLevel = reasoningLevel,
            buttonTag = "vika_keys_reasoning_dropdown_btn",
            compact = false,
            modifier = Modifier.fillMaxWidth(),
            onSelectReasoning = onSelectReasoning
        )

        HorizontalDivider(color = TabBorder)

        CollapsibleSectionCard(
            title = "4. СЕТЕВОЙ ЖУРНАЛ",
            badgeText = "${httpLogs.size}",
            badgeColor = if (httpLogs.isEmpty()) TabMuted else TabCyan,
            accent = TabCyan,
            borderColor = TabBorder,
            containerColor = TabCard,
            initiallyExpanded = false,
            helpTitle = "Сетевой журнал без ключей",
            helpBody = "Кольцевой журнал HTTP-запросов текущей сессии. API-ключи и секретные заголовки вырезаются автоматически перед записью.",
            headerTestTag = "vika_keys_sec4_header"
        ) {
            if (httpLogs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            val txt = httpLogs.joinToString("\n") { l ->
                                val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(l.timestampMs))
                                "[$ts] ${l.method} ${l.endpoint} -> Код ${l.httpCode} (${l.latencyMs} мс): ${l.detail}"
                            }
                            SecureClipboard.copySensitive(context, "Сетевой журнал Вики", txt)
                            onStatusMessage("ЖУРНАЛ СКОПИРОВАН (45с)")
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("КОПИЯ", color = TabGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                }
            }
            if (httpLogs.isEmpty()) {
                Text("Пока нет сетевых запросов в текущей сессии.", color = TabMuted, fontSize = 10.sp)
            } else {
                httpLogs.take(10).forEach { l ->
                    val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(l.timestampMs))
                    val codeColor = if (l.httpCode in 200..299) TabGreen else TabRed
                    Text(
                        text = "[$ts] Код ${l.httpCode} (${l.latencyMs}мс) ${l.method} ${l.endpoint}\n  ${l.detail}",
                        color = codeColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun VikaSelectableChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent else TabCard)
            .border(1.dp, if (selected) accent else TabBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else TabMuted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun VikaQuickTaskChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(TabCard)
            .border(1.dp, TabCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = TabCyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun VikaStatTile(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0xFF0A1016), RoundedCornerShape(10.dp))
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Text(title, color = TabMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, color = accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(subtitle, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
    }
}

@Composable
private fun VikaChatMessageCard(
    entry: ByokManager.AiChatEntry,
    onCopy: () -> Unit
) {
    val timeStr = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(entry.timestampMs))
    }
    val attachmentBadge = when {
        entry.hadImage && entry.engineBadge.contains("ВИДЕО", ignoreCase = true) -> "Видеокадры"
        entry.hadImage -> "Кадр"
        else -> "Текст"
    }
    val accent = if (entry.isError) TabRed else TabGreen

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vika_chat_message_card"),
        color = Color(0xFF0E151C),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (entry.isError) TabRed.copy(alpha = 0.55f) else Color(0xFF233442)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // User prompt bubble
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF152530),
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, TabCyan.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = entry.userTask,
                        color = Color(0xFFE6F7FF),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = timeStr,
                        color = TabMuted,
                        fontSize = 10.sp
                    )
                }
            }

            // Assistant reply header pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = accent.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = if (entry.isError) "Ошибка" else "Вика",
                        color = accent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    color = Color(0xFF162028),
                    shape = RoundedCornerShape(999.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF233442))
                ) {
                    Text(
                        text = attachmentBadge,
                        color = if (entry.hadImage) TabCyan else TabMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = entry.engineBadge,
                    color = TabMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Selectable readable reply block
            androidx.compose.foundation.text.selection.SelectionContainer {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (entry.isError) TabRed.copy(alpha = 0.08f) else Color(0xFF111A22),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = entry.replyText,
                        color = if (entry.isError) Color(0xFFFF8DA6) else Color(0xFFF2F7FA),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("vika_chat_reply_text")
                    )
                }
            }

            // Footer metadata + >= 48.dp Copy button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.modelId} • ${entry.latencyMs} мс • ${entry.totalTokens} ток.",
                    color = TabMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TabGreen.copy(alpha = 0.12f))
                        .border(1.dp, TabGreen.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onCopy)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("vika_chat_copy_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Копировать",
                        color = TabGreen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
