package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.MultiFrameStacker
import com.example.camera.PhotoIqEngine
import com.example.ui.theme.ZverColors

/**
 * Single unified contextual Bottom Sheet replacing both the top 3-dot DropdownMenu
 * and the cramped 24-node floating CameraToolsDrawer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CameraToolsBottomSheet(
    activeToolsCount: Int,
    isTorchActive: Boolean,
    isFocusPeakingEnabled: Boolean,
    isFalseColorEnabled: Boolean,
    isDocumentModeActive: Boolean,
    isDcpDehazeActive: Boolean,
    isAutoShutterEnabled: Boolean,
    isFocusBracketingActive: Boolean,
    timerSeconds: Int,
    isVoiceControlActive: Boolean,
    isAssistModeActive: Boolean,
    isProPanelExpanded: Boolean,
    isHistogramEnabled: Boolean,
    isZebraEnabled: Boolean,
    photoIqProfile: PhotoIqEngine.PhotoIqProfile,
    multiFrameMode: MultiFrameStacker.StackMode?,
    showPcbLabDialog: Boolean,
    isAudioWatcherActive: Boolean,
    audioThresholdDbfs: Double,
    isGyroEisEnabled: Boolean,
    isRetroScanning: Boolean,
    isTimeLapseRecording: Boolean,
    timeLapseIntervalMs: Long,
    onDismiss: () -> Unit,
    onToggleTorch: () -> Unit,
    onFlipCamera: () -> Unit,
    onOpenVikaSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenObscuraPicker: () -> Unit,
    onToggleFocusPeaking: () -> Unit,
    onToggleFalseColor: () -> Unit,
    onToggleDocumentMode: () -> Unit,
    onToggleDcpDehaze: () -> Unit,
    onToggleAutoShutter: () -> Unit,
    onToggleFocusBracketing: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleVoiceControl: () -> Unit,
    onActivateStealth: () -> Unit,
    onOpenCamouflage: () -> Unit,
    onToggleAssistMode: () -> Unit,
    onToggleProPanel: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebra: () -> Unit,
    onCyclePhotoIq: () -> Unit,
    onCycleMultiFrame: () -> Unit,
    onOpenPcbLab: () -> Unit,
    onToggleAudioWatcher: () -> Unit,
    onToggleGyroEis: () -> Unit,
    onTriggerRetroScan: () -> Unit,
    onToggleTimeLapse: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenPanicShred: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZverColors.Surface,
        contentColor = ZverColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = ZverColors.Border,
                width = 40.dp,
                height = 4.dp
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 14.dp)
                .testTag("unified_camera_tools_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Инструменты камеры",
                        color = ZverColors.TextPrimary,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = if (activeToolsCount > 0) "Активно режимов: $activeToolsCount" else "Быстрый доступ ко всем узлам",
                        color = if (activeToolsCount > 0) ZverColors.Emerald else ZverColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("tools_sheet_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Закрыть панель",
                        tint = ZverColors.TextMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Quick Action Strip (replaces top dropdown icon strip)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SheetQuickAction(
                    icon = if (isTorchActive) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    label = if (isTorchActive) "Свет вкл" else "Свет",
                    active = isTorchActive,
                    accent = ZverColors.Amber,
                    modifier = Modifier.weight(1f).testTag("torch_button"),
                    onClick = onToggleTorch
                )
                SheetQuickAction(
                    icon = Icons.Default.FlipCameraAndroid,
                    label = "Камера",
                    active = false,
                    accent = ZverColors.Emerald,
                    modifier = Modifier.weight(1f).testTag("flip_camera_button"),
                    onClick = { onDismiss(); onFlipCamera() }
                )
                SheetQuickAction(
                    icon = Icons.Default.Psychology,
                    label = "Вика ИИ",
                    active = false,
                    accent = ZverColors.Cyan,
                    modifier = Modifier.weight(1f).testTag("tools_sheet_vika_button"),
                    onClick = { onDismiss(); onOpenVikaSheet() }
                )
                SheetQuickAction(
                    icon = Icons.Default.Settings,
                    label = "Настройки",
                    active = false,
                    accent = ZverColors.Cyan,
                    modifier = Modifier.weight(1f).testTag("top_menu_settings_button"),
                    onClick = { onDismiss(); onOpenSettings() }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SheetSectionHeader("Кадр и экспозиция")
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.Tune,
                            "PRO\nпанель",
                            isProPanelExpanded,
                            ZverColors.Amber,
                            "drawer_pro_toggle",
                            onToggleProPanel
                        ),
                        SheetTileSpec(
                            Icons.Default.BarChart,
                            "Гисто-\nграмма",
                            isHistogramEnabled,
                            ZverColors.Emerald,
                            "drawer_histogram_toggle",
                            onToggleHistogram
                        ),
                        SheetTileSpec(
                            Icons.Default.Grain,
                            "Зебра\nсвета",
                            isZebraEnabled,
                            ZverColors.Amber,
                            "drawer_zebra_toggle",
                            onToggleZebra
                        )
                    )
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.CenterFocusStrong,
                            "Фокус-\nпикинг",
                            isFocusPeakingEnabled,
                            ZverColors.Cyan,
                            "drawer_focus_peaking",
                            onToggleFocusPeaking
                        ),
                        SheetTileSpec(
                            Icons.Default.Exposure,
                            "Карта\nсвета",
                            isFalseColorEnabled,
                            ZverColors.Amber,
                            "drawer_false_color",
                            onToggleFalseColor
                        ),
                        SheetTileSpec(
                            Icons.Default.CropFree,
                            "Уровень\nлиста",
                            isDocumentModeActive,
                            ZverColors.Emerald,
                            "drawer_doc_level",
                            onToggleDocumentMode
                        )
                    )
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.AutoFixHigh,
                            "Анти-\nтуман",
                            isDcpDehazeActive,
                            ZverColors.Emerald,
                            "drawer_dehaze",
                            onToggleDcpDehaze
                        ),
                        SheetTileSpec(
                            Icons.Default.AutoAwesome,
                            "IQ\n${photoIqProfile.badgeRu}",
                            photoIqProfile != PhotoIqEngine.PhotoIqProfile.OFF,
                            ZverColors.Cyan,
                            "drawer_iq_cycle",
                            onCyclePhotoIq
                        ),
                        SheetTileSpec(
                            Icons.Default.FilterHdr,
                            "Стекинг\n${multiFrameMode?.badgeRu ?: "Выкл"}",
                            multiFrameMode != null,
                            ZverColors.Cyan,
                            "drawer_stack_cycle",
                            onCycleMultiFrame
                        )
                    )
                )
                val intervalLabel = if (timeLapseIntervalMs < 1000L) "${timeLapseIntervalMs}мс" else "${timeLapseIntervalMs / 1000L}с"
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.ShutterSpeed,
                            "Авто-\nспуск",
                            isAutoShutterEnabled,
                            ZverColors.Emerald,
                            "drawer_auto_shutter",
                            onToggleAutoShutter
                        ),
                        SheetTileSpec(
                            Icons.Default.BurstMode,
                            "Серия\nфокуса",
                            isFocusBracketingActive,
                            ZverColors.Cyan,
                            "drawer_focus_bracket",
                            onToggleFocusBracketing
                        ),
                        SheetTileSpec(
                            Icons.Default.Timer,
                            if (timerSeconds == 0) "Таймер\nВыкл" else "Таймер\n${timerSeconds} сек",
                            timerSeconds > 0,
                            ZverColors.Amber,
                            "drawer_timer",
                            onCycleTimer
                        )
                    )
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.VideoStable,
                            "Стаб.\nвидео",
                            isGyroEisEnabled,
                            ZverColors.Cyan,
                            "drawer_eis_toggle",
                            onToggleGyroEis
                        ),
                        SheetTileSpec(
                            Icons.Default.Timelapse,
                            if (isTimeLapseRecording) "Стоп\nтаймл." else "Таймлапс\n$intervalLabel",
                            isTimeLapseRecording,
                            ZverColors.Amber,
                            "drawer_timelapse_toggle",
                            onToggleTimeLapse
                        ),
                        SheetTileSpec(
                            Icons.Default.Mic,
                            "Голос\nкоманд",
                            isVoiceControlActive,
                            ZverColors.Cyan,
                            "drawer_voice_toggle",
                            onToggleVoiceControl
                        )
                    )
                )

                HorizontalDivider(color = ZverColors.Border, thickness = 1.dp)
                SheetSectionHeader(
                    title = "Анализ и спецрежимы",
                    helpTitle = "Офлайн-анализ и диагностика",
                    helpBody = "«Маска и пиксели» — редактор скрытия лиц и номеров на фото/видео. «Плата PCB» — поиск прогаров, мостиков и SMD-кодов. «Акуст-сторож» — ловушка громких импульсов. «Анти-оптика» — сканер бликов.",
                    helpTestTag = "tools_sheet_analysis_help_btn"
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.Face,
                            "Маска и\nпиксели",
                            false,
                            ZverColors.Cyan,
                            "top_menu_obscura_button",
                            { onDismiss(); onOpenObscuraPicker() }
                        ),
                        SheetTileSpec(
                            Icons.Default.Memory,
                            "Плата\nPCB",
                            showPcbLabDialog,
                            ZverColors.Cyan,
                            "drawer_pcb_lab",
                            { onDismiss(); onOpenPcbLab() }
                        ),
                        SheetTileSpec(
                            Icons.Default.GraphicEq,
                            if (isAudioWatcherActive) "Акустик\n${audioThresholdDbfs.toInt()} дБ" else "Акуст.\nсторож",
                            isAudioWatcherActive,
                            ZverColors.Amber,
                            "drawer_audio_watcher",
                            { onDismiss(); onToggleAudioWatcher() }
                        )
                    )
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.Flare,
                            if (isRetroScanning) "Скан...\nоптика" else "Анти-\nоптика",
                            isRetroScanning,
                            ZverColors.Crimson,
                            "drawer_retro_scan_btn",
                            { onDismiss(); onTriggerRetroScan() }
                        ),
                        SheetTileSpec(
                            Icons.AutoMirrored.Filled.FactCheck,
                            "Само-\nдиагн.",
                            false,
                            ZverColors.Emerald,
                            "drawer_selftest_btn",
                            { onDismiss(); onOpenSelfTest() }
                        ),
                        SheetTileSpec(
                            Icons.Default.Settings,
                            "Центр\nопций",
                            false,
                            ZverColors.Emerald,
                            "settings_button",
                            { onDismiss(); onOpenSettings() }
                        )
                    )
                )

                HorizontalDivider(color = ZverColors.Border, thickness = 1.dp)
                SheetSectionHeader(
                    title = "Скрытность и защита",
                    helpTitle = "Стелс-режимы и шредер",
                    helpBody = "«Стелс-экран» маскирует дисплей под выключенный/часы. «Маска иконки» меняет ярлык лаунчера на Калькулятор/Утилиты. «Щит AI» — быстрая триаж-оценка Дозора.",
                    helpTestTag = "tools_sheet_stealth_help_btn"
                )
                SheetTileRow(
                    items = listOf(
                        SheetTileSpec(
                            Icons.Default.DarkMode,
                            "Стелс-\nэкран",
                            false,
                            ZverColors.Cyan,
                            "stealth_button",
                            { onDismiss(); onActivateStealth() }
                        ),
                        SheetTileSpec(
                            Icons.Default.VisibilityOff,
                            "Маска\nиконки",
                            false,
                            ZverColors.Emerald,
                            "camouflage_button",
                            { onDismiss(); onOpenCamouflage() }
                        ),
                        SheetTileSpec(
                            Icons.Default.Shield,
                            "Щит AI\nрежим",
                            isAssistModeActive,
                            ZverColors.Crimson,
                            "assist_toggle_button",
                            onToggleAssistMode
                        )
                    )
                )

                // Dedicated full-width Panic Shred CTA separated visually from regular toggles
                Surface(
                    onClick = { onDismiss(); onOpenPanicShred() },
                    color = ZverColors.Crimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ZverColors.Crimson.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("panic_shred_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = "Шредер сейфа",
                            tint = ZverColors.Crimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Шредер сейфа",
                            color = ZverColors.Crimson,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

private data class SheetTileSpec(
    val icon: ImageVector,
    val label: String,
    val active: Boolean,
    val accent: Color,
    val testTag: String,
    val onClick: () -> Unit
)

@Composable
private fun SheetSectionHeader(
    title: String,
    helpTitle: String? = null,
    helpBody: String? = null,
    helpTestTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = ZverColors.TextMuted,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
        if (!helpBody.isNullOrBlank()) {
            CompactInfoHelpButton(
                title = helpTitle ?: title,
                body = helpBody,
                accent = ZverColors.Cyan,
                testTag = helpTestTag
            )
        }
    }
}

@Composable
private fun SheetQuickAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (active) accent.copy(alpha = 0.22f) else ZverColors.SurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = if (active) accent else ZverColors.Border
        ),
        modifier = modifier.defaultMinSize(minHeight = 56.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) accent else ZverColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                color = if (active) accent else ZverColors.TextMuted,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SheetTileRow(items: List<SheetTileSpec>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { spec ->
            Surface(
                onClick = spec.onClick,
                color = if (spec.active) spec.accent.copy(alpha = 0.20f) else ZverColors.Obsidian.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(
                    width = 1.dp,
                    color = if (spec.active) spec.accent else ZverColors.Border
                ),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 62.dp)
                    .testTag(spec.testTag)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.label.replace("\n", " "),
                        tint = if (spec.active) spec.accent else ZverColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = spec.label,
                        color = if (spec.active) spec.accent else ZverColors.TextPrimary.copy(alpha = 0.88f),
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = if (spec.active) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
