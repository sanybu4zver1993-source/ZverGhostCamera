package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FilterHdr
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShutterSpeed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoStable
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.AudioWatcherEngine
import com.example.camera.CameraCapabilityProfiler
import com.example.camera.ExifStripper
import com.example.camera.MultiFrameStacker
import com.example.camera.PhotoIqEngine
import com.example.camera.ZoomIntelligence
import com.example.security.SentinelEngine
import com.example.visor.VisorMode
import com.example.visor.VisorTelemetry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CyberBlack = Color(0xFF070B0E)
private val CyberGreen = Color(0xFF00FF66)
private val CyberGreenDark = Color(0xFF008F39)
private val CyberRed = Color(0xFFFF1744)
private val CyberMuted = Color(0xFF8FA3B0)
private val CyberSurface = Color(0xFF111820)
private val CyberBorder = Color(0xFF223240)
private val NeonCyan = Color(0xFF00E5FF)
private val NeonYellow = Color(0xFFFFEA00)

@Composable
internal fun CameraTopHudAndDrawer(
    ramMode: Boolean,
    compressionPreset: ExifStripper.CompressionPreset,
    isAssistModeActive: Boolean,
    hasByokKey: Boolean,
    isTorchActive: Boolean,
    isToolsDrawerOpen: Boolean,
    activeToolsCount: Int,
    isTopOverflowMenuOpen: Boolean,
    isProPanelExpanded: Boolean,
    isHistogramEnabled: Boolean,
    isZebraEnabled: Boolean,
    zebraThreshold: Int,
    isFocusPeakingEnabled: Boolean,
    isFalseColorEnabled: Boolean,
    isDocumentModeActive: Boolean,
    isDcpDehazeActive: Boolean,
    isAutoShutterEnabled: Boolean,
    isFocusBracketingActive: Boolean,
    timerSeconds: Int,
    isVoiceControlActive: Boolean,
    photoIqProfile: PhotoIqEngine.PhotoIqProfile,
    multiFrameMode: MultiFrameStacker.StackMode?,
    showPcbLabDialog: Boolean,
    isAudioWatcherActive: Boolean,
    audioThresholdDbfs: Double,
    isGyroEisEnabled: Boolean,
    isRetroScanning: Boolean,
    isTimeLapseRecording: Boolean,
    timeLapseIntervalMs: Long,
    isCapturing: Boolean,
    isRecordingVideo: Boolean,
    lastStatusMessage: String?,
    telemetry: CameraTelemetryState,
    selectedCameraMode: String = "PHOTO",
    zoomRatio: Float = 1.0f,
    onToggleTorch: () -> Unit,
    onToggleDrawer: () -> Unit,
    onCloseDrawer: () -> Unit,
    onFlipCamera: () -> Unit,
    onOpenOverflowMenu: () -> Unit,
    onDismissOverflowMenu: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleProPanel: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebra: () -> Unit,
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
    onCyclePhotoIq: () -> Unit,
    onCycleMultiFrame: () -> Unit,
    onOpenPcbLab: () -> Unit,
    onToggleAudioWatcher: () -> Unit,
    onToggleGyroEis: () -> Unit,
    onTriggerRetroScan: () -> Unit,
    onToggleTimeLapse: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenVikaSheet: () -> Unit,
    onOpenPanicShred: () -> Unit,
    onDismissStatus: () -> Unit = {},
    pinSessionLockedWarning: Boolean = false,
    onUnlockPinRequested: () -> Unit = {},
    onOpenObscuraPicker: () -> Unit = {}
) {
    val presetShort = when (compressionPreset) {
        ExifStripper.CompressionPreset.ULTRA_TINY -> "WebP"
        ExifStripper.CompressionPreset.BALANCED -> "WebP+"
        ExifStripper.CompressionPreset.DOCUMENT_BW -> "Ч/Б"
        ExifStripper.CompressionPreset.HIGH_QUALITY -> "JPEG"
    }
    val modeShort = when (selectedCameraMode) {
        "VIDEO" -> "Видео"
        "NIGHT" -> "Ночь"
        "VISOR" -> "Визор"
        "SENTINEL" -> "Дозор"
        "DOCUMENTS" -> "Док"
        else -> "Фото"
    }
    val zoomLabel = if (zoomRatio > 1.05f) " • ${zoomRatio.toInt()}x" else ""
    val toolsNote = if (activeToolsCount > 0) " • +$activeToolsCount" else ""
    val shakeWarn = if (!telemetry.isGyroStable && !telemetry.isTripodMode) " • ⚠" else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Single compact pill on the left — keeps ~90% of top area open viewfinder
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CyberBlack.copy(alpha = 0.52f))
                    .border(
                        1.dp,
                        if (isAssistModeActive) CyberRed.copy(alpha = 0.7f) else CyberGreen.copy(alpha = 0.35f),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isAssistModeActive) CyberRed else if (hasByokKey) NeonCyan else CyberGreen)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "ZVER",
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${if (ramMode) "ОЗУ" else "СЕЙФ"} • $presetShort • $modeShort$zoomLabel$toolsNote$shakeWarn",
                    color = when {
                        isTorchActive -> NeonYellow
                        ramMode -> NeonYellow
                        else -> CyberGreen
                    },
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Chrome-style top-right 3-dots menu button (with tiny active-tools badge)
            TopOverflowMenuButton(
                expanded = isTopOverflowMenuOpen,
                activeToolsCount = activeToolsCount,
                isTorchActive = isTorchActive,
                isToolsDrawerOpen = isToolsDrawerOpen,
                isProPanelExpanded = isProPanelExpanded,
                isHistogramEnabled = isHistogramEnabled,
                isZebraEnabled = isZebraEnabled,
                isFocusPeakingEnabled = isFocusPeakingEnabled,
                isGyroEisEnabled = isGyroEisEnabled,
                isAudioWatcherActive = isAudioWatcherActive,
                isRetroScanning = isRetroScanning,
                onOpenMenu = onOpenOverflowMenu,
                onDismissMenu = onDismissOverflowMenu,
                onToggleTorch = onToggleTorch,
                onFlipCamera = onFlipCamera,
                onToggleDrawer = onToggleDrawer,
                onOpenSettings = onOpenSettings,
                onToggleProPanel = onToggleProPanel,
                onToggleHistogram = onToggleHistogram,
                onToggleZebra = onToggleZebra,
                onToggleFocusPeaking = onToggleFocusPeaking,
                onToggleGyroEis = onToggleGyroEis,
                onToggleAudioWatcher = onToggleAudioWatcher,
                onTriggerRetroScan = onTriggerRetroScan,
                onOpenPcbLab = onOpenPcbLab,
                onOpenSelfTest = onOpenSelfTest,
                onOpenCamouflage = onOpenCamouflage,
                onActivateStealth = onActivateStealth,
                onOpenVikaSheet = onOpenVikaSheet,
                onOpenPanicShred = onOpenPanicShred,
                onOpenObscuraPicker = onOpenObscuraPicker
            )
        }

        if (pinSessionLockedWarning) {
            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NeonYellow.copy(alpha = 0.16f))
                    .border(1.dp, NeonYellow.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onUnlockPinRequested)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("hud_pin_session_locked_pill"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Lock, contentDescription = "Ввести ПИН", tint = NeonYellow, modifier = Modifier.size(13.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "СЕЙФ НА ЗАМКЕ • НАЖМИ ВВЕСТИ ПИН",
                    color = NeonYellow,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        CameraToolsDrawer(
            visible = isToolsDrawerOpen,
            isFocusPeakingEnabled = isFocusPeakingEnabled,
            isFalseColorEnabled = isFalseColorEnabled,
            isDocumentModeActive = isDocumentModeActive,
            isDcpDehazeActive = isDcpDehazeActive,
            isAutoShutterEnabled = isAutoShutterEnabled,
            isFocusBracketingActive = isFocusBracketingActive,
            timerSeconds = timerSeconds,
            isVoiceControlActive = isVoiceControlActive,
            isAssistModeActive = isAssistModeActive,
            isProPanelExpanded = isProPanelExpanded,
            isHistogramEnabled = isHistogramEnabled,
            isZebraEnabled = isZebraEnabled,
            photoIqProfile = photoIqProfile,
            multiFrameMode = multiFrameMode,
            showPcbLabDialog = showPcbLabDialog,
            isAudioWatcherActive = isAudioWatcherActive,
            audioThresholdDbfs = audioThresholdDbfs,
            isGyroEisEnabled = isGyroEisEnabled,
            isRetroScanning = isRetroScanning,
            isTimeLapseRecording = isTimeLapseRecording,
            timeLapseIntervalMs = timeLapseIntervalMs,
            onToggleFocusPeaking = onToggleFocusPeaking,
            onToggleFalseColor = onToggleFalseColor,
            onToggleDocumentMode = onToggleDocumentMode,
            onToggleDcpDehaze = onToggleDcpDehaze,
            onToggleAutoShutter = onToggleAutoShutter,
            onToggleFocusBracketing = onToggleFocusBracketing,
            onCycleTimer = onCycleTimer,
            onToggleVoiceControl = onToggleVoiceControl,
            onActivateStealth = onActivateStealth,
            onOpenCamouflage = onOpenCamouflage,
            onToggleAssistMode = onToggleAssistMode,
            onOpenSettings = onOpenSettings,
            onToggleProPanel = onToggleProPanel,
            onToggleHistogram = onToggleHistogram,
            onToggleZebra = onToggleZebra,
            onCyclePhotoIq = onCyclePhotoIq,
            onCycleMultiFrame = onCycleMultiFrame,
            onOpenPcbLab = onOpenPcbLab,
            onToggleAudioWatcher = onToggleAudioWatcher,
            onToggleGyroEis = onToggleGyroEis,
            onTriggerRetroScan = onTriggerRetroScan,
            onToggleTimeLapse = onToggleTimeLapse,
            onOpenSelfTest = onOpenSelfTest,
            onOpenPanicShred = onOpenPanicShred,
            onCloseDrawer = onCloseDrawer
        )

        RecordingAndStatusBanner(
            isCapturing = isCapturing,
            isRecordingVideo = isRecordingVideo,
            isTimeLapseRecording = isTimeLapseRecording,
            lastStatusMessage = lastStatusMessage,
            telemetry = telemetry,
            onDismissStatus = onDismissStatus
        )

        LiveTelemetryMetricsRow(
            isToolsDrawerOpen = isToolsDrawerOpen,
            isHistogramEnabled = isHistogramEnabled,
            isFocusPeakingEnabled = isFocusPeakingEnabled,
            isFalseColorEnabled = isFalseColorEnabled,
            isZebraEnabled = isZebraEnabled,
            zebraThreshold = zebraThreshold,
            telemetry = telemetry
        )
    }
}

@Composable
private fun TopOverflowMenuButton(
    expanded: Boolean,
    activeToolsCount: Int,
    isTorchActive: Boolean,
    isToolsDrawerOpen: Boolean,
    isProPanelExpanded: Boolean,
    isHistogramEnabled: Boolean,
    isZebraEnabled: Boolean,
    isFocusPeakingEnabled: Boolean,
    isGyroEisEnabled: Boolean,
    isAudioWatcherActive: Boolean,
    isRetroScanning: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onToggleTorch: () -> Unit,
    onFlipCamera: () -> Unit,
    onToggleDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleProPanel: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleFocusPeaking: () -> Unit,
    onToggleGyroEis: () -> Unit,
    onToggleAudioWatcher: () -> Unit,
    onTriggerRetroScan: () -> Unit,
    onOpenPcbLab: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenCamouflage: () -> Unit,
    onActivateStealth: () -> Unit,
    onOpenVikaSheet: () -> Unit,
    onOpenPanicShred: () -> Unit,
    onOpenObscuraPicker: () -> Unit = {}
) {
    Box(contentAlignment = Alignment.TopEnd) {
        IconButton(
            onClick = onOpenMenu,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CyberBlack.copy(alpha = 0.56f))
                .border(
                    1.dp,
                    if (expanded || activeToolsCount > 0 || isTorchActive) CyberGreen.copy(alpha = 0.65f) else CyberBorder,
                    CircleShape
                )
                .testTag("top_overflow_menu_button")
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Верхнее меню",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        if (activeToolsCount > 0 && !expanded) {
            Box(
                modifier = Modifier
                    .padding(top = 3.dp, end = 3.dp)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(CyberGreen),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeToolsCount.toString(),
                    color = Color.Black,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 8.sp
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissMenu,
            modifier = Modifier
                .widthIn(min = 246.dp, max = 300.dp)
                .heightIn(max = 420.dp)
                .background(CyberSurface)
                .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
        ) {
            // Chrome-like quick icon action strip at top of dropdown
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MenuQuickIconButton(
                    icon = if (isTorchActive) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    label = "Свет",
                    active = isTorchActive,
                    accent = NeonYellow,
                    modifier = Modifier.testTag("torch_button")
                ) {
                    onToggleTorch()
                }
                MenuQuickIconButton(
                    icon = Icons.Default.FlipCameraAndroid,
                    label = "Камера",
                    active = false,
                    accent = CyberGreen,
                    modifier = Modifier.testTag("flip_camera_button")
                ) {
                    onDismissMenu()
                    onFlipCamera()
                }
                MenuQuickIconButton(
                    icon = if (isToolsDrawerOpen) Icons.Default.KeyboardArrowUp else Icons.Default.Tune,
                    label = "Инстр.",
                    active = isToolsDrawerOpen || activeToolsCount > 0,
                    accent = CyberGreen,
                    modifier = Modifier.testTag("tools_drawer_button")
                ) {
                    onDismissMenu()
                    onToggleDrawer()
                }
                MenuQuickIconButton(
                    icon = Icons.Default.Settings,
                    label = "Опции",
                    active = false,
                    accent = NeonCyan,
                    modifier = Modifier.testTag("top_menu_settings_button")
                ) {
                    onDismissMenu()
                    onOpenSettings()
                }
            }

            HorizontalDivider(color = CyberBorder, thickness = 1.dp)

            DropdownMenuItem(
                text = {
                    Text(
                        if (isToolsDrawerOpen) "Свернуть панель 24 узлов" else "Все инструменты (24 узла)",
                        color = CyberGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, tint = CyberGreen, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onToggleDrawer() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isProPanelExpanded) "Скрыть PRO-панель" else "Открыть PRO-панель",
                        color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.Exposure, contentDescription = null, tint = NeonYellow, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onToggleProPanel() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isHistogramEnabled) "Гистограмма: Вкл" else "Гистограмма: Выкл",
                        color = if (isHistogramEnabled) CyberGreen else Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.BarChart, contentDescription = null, tint = CyberGreen, modifier = Modifier.size(18.dp)) },
                onClick = { onToggleHistogram() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isZebraEnabled) "Зебра пересветов: Вкл" else "Зебра пересветов: Выкл",
                        color = if (isZebraEnabled) NeonYellow else Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.Grain, contentDescription = null, tint = NeonYellow, modifier = Modifier.size(18.dp)) },
                onClick = { onToggleZebra() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isFocusPeakingEnabled) "Фокус-пикинг: Вкл" else "Фокус-пикинг: Выкл",
                        color = if (isFocusPeakingEnabled) NeonCyan else Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.CenterFocusStrong, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                onClick = { onToggleFocusPeaking() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isGyroEisEnabled) "Стаб. Gyro-EIS: Вкл" else "Стаб. Gyro-EIS: Выкл",
                        color = if (isGyroEisEnabled) NeonCyan else Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.VideoStable, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                onClick = { onToggleGyroEis() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isAudioWatcherActive) "Акустик-сторож: Вкл" else "Акустик-сторож",
                        color = if (isAudioWatcherActive) NeonYellow else Color.White,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.GraphicEq, contentDescription = null, tint = NeonYellow, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onToggleAudioWatcher() }
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (isRetroScanning) "Анти-Оптика: Скан..." else "Анти-Оптика (блики)",
                        color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.Flare, contentDescription = null, tint = CyberRed, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onTriggerRetroScan() }
            )
            HorizontalDivider(color = CyberBorder, thickness = 1.dp)
            DropdownMenuItem(
                text = { Text("Маска и пиксели (Фото/Видео)", color = NeonCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("top_menu_obscura_button"),
                onClick = { onDismissMenu(); onOpenObscuraPicker() }
            )
            DropdownMenuItem(
                text = { Text("Проверка плат и чипов", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.Memory, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenPcbLab() }
            )
            DropdownMenuItem(
                text = { Text("Самодиагностика", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, tint = CyberGreen, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenSelfTest() }
            )
            DropdownMenuItem(
                text = { Text("Маскировка иконки", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = CyberGreen, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenCamouflage() }
            )
            DropdownMenuItem(
                text = { Text("Стелс-экран", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.DarkMode, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onActivateStealth() }
            )
            DropdownMenuItem(
                text = { Text("Вика ИИ и аналитика", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.Psychology, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenVikaSheet() }
            )
            DropdownMenuItem(
                text = { Text("Настройки ZVER", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = CyberGreen, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenSettings() }
            )
            DropdownMenuItem(
                text = { Text("Шредер сейфа (Паника)", color = CyberRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp) },
                leadingIcon = { Icon(Icons.Default.DeleteForever, contentDescription = null, tint = CyberRed, modifier = Modifier.size(18.dp)) },
                onClick = { onDismissMenu(); onOpenPanicShred() }
            )
        }
    }
}

@Composable
private fun MenuQuickIconButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else CyberBlack.copy(alpha = 0.6f))
            .border(1.dp, if (active) accent else CyberBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) accent else Color.White,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = if (active) accent else CyberMuted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun CameraToolsDrawer(
    visible: Boolean,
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
    onOpenSettings: () -> Unit,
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
    onOpenPanicShred: () -> Unit,
    onCloseDrawer: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
        exit = shrinkVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium)) + fadeOut()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(CyberSurface.copy(alpha = 0.94f), CyberBlack.copy(alpha = 0.96f))
                    )
                )
                .border(1.dp, CyberGreen.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 285.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerTileButton(
                        icon = Icons.Default.CenterFocusStrong,
                        label = "Фокус\nпикинг",
                        active = isFocusPeakingEnabled,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleFocusPeaking
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Exposure,
                        label = "Карта\nсвета",
                        active = isFalseColorEnabled,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleFalseColor
                    )
                    DrawerTileButton(
                        icon = Icons.Default.CropFree,
                        label = "Уровень\nлиста",
                        active = isDocumentModeActive,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleDocumentMode
                    )
                    DrawerTileButton(
                        icon = Icons.Default.AutoFixHigh,
                        label = "Анти\nтуман",
                        active = isDcpDehazeActive,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleDcpDehaze
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerTileButton(
                        icon = Icons.Default.ShutterSpeed,
                        label = "Авто\nспуск",
                        active = isAutoShutterEnabled,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleAutoShutter
                    )
                    DrawerTileButton(
                        icon = Icons.Default.BurstMode,
                        label = "Серия\nфокуса",
                        active = isFocusBracketingActive,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleFocusBracketing
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Timer,
                        label = if (timerSeconds == 0) "Таймер" else "Таймер\n${timerSeconds} сек",
                        active = timerSeconds > 0,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f),
                        onClick = onCycleTimer
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Mic,
                        label = "Голос\nкоманд",
                        active = isVoiceControlActive,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f),
                        onClick = onToggleVoiceControl
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerTileButton(
                        icon = Icons.Default.DarkMode,
                        label = "Стелс\nэкран",
                        active = false,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("stealth_button"),
                        onClick = onActivateStealth
                    )
                    DrawerTileButton(
                        icon = Icons.Default.VisibilityOff,
                        label = "Маска\nиконки",
                        active = false,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f).testTag("camouflage_button"),
                        onClick = onOpenCamouflage
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Shield,
                        label = "Щит AI\nрежим",
                        active = isAssistModeActive,
                        accent = CyberRed,
                        modifier = Modifier.weight(1f).testTag("assist_toggle_button"),
                        onClick = onToggleAssistMode
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Settings,
                        label = "Центр\nопций",
                        active = false,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f).testTag("settings_button"),
                        onClick = onOpenSettings
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerTileButton(
                        icon = Icons.Default.Tune,
                        label = "PRO\nпанель",
                        active = isProPanelExpanded,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f).testTag("drawer_pro_toggle"),
                        onClick = onToggleProPanel
                    )
                    DrawerTileButton(
                        icon = Icons.Default.BarChart,
                        label = "Гисто\nграмма",
                        active = isHistogramEnabled,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f).testTag("drawer_histogram_toggle"),
                        onClick = onToggleHistogram
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Grain,
                        label = "Зебра\nсвета",
                        active = isZebraEnabled,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f).testTag("drawer_zebra_toggle"),
                        onClick = onToggleZebra
                    )
                    DrawerTileButton(
                        icon = Icons.Default.AutoAwesome,
                        label = "Качество\n${photoIqProfile.badgeRu}",
                        active = photoIqProfile != PhotoIqEngine.PhotoIqProfile.OFF,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("drawer_iq_cycle"),
                        onClick = onCyclePhotoIq
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerTileButton(
                        icon = Icons.Default.FilterHdr,
                        label = "Стекинг\n${multiFrameMode?.badgeRu ?: "Выкл"}",
                        active = multiFrameMode != null,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("drawer_stack_cycle"),
                        onClick = onCycleMultiFrame
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Memory,
                        label = "Плата\nPCB",
                        active = showPcbLabDialog,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("drawer_pcb_lab"),
                        onClick = onOpenPcbLab
                    )
                    DrawerTileButton(
                        icon = Icons.Default.GraphicEq,
                        label = if (isAudioWatcherActive) "Акустик\n${audioThresholdDbfs.toInt()} дБ" else "Акуст.\nсторож",
                        active = isAudioWatcherActive,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f).testTag("drawer_audio_watcher"),
                        onClick = onToggleAudioWatcher
                    )
                    DrawerTileButton(
                        icon = Icons.Default.DeleteForever,
                        label = "Шредер\nсейфа",
                        active = false,
                        accent = CyberRed,
                        modifier = Modifier.weight(1f).testTag("panic_shred_button"),
                        onClick = onOpenPanicShred
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val intervalLabel = if (timeLapseIntervalMs < 1000L) "${timeLapseIntervalMs}мс" else "${timeLapseIntervalMs / 1000L}с"
                    DrawerTileButton(
                        icon = Icons.Default.VideoStable,
                        label = "Стаб.\nВидео",
                        active = isGyroEisEnabled,
                        accent = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("drawer_eis_toggle"),
                        onClick = onToggleGyroEis
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Flare,
                        label = if (isRetroScanning) "Скан...\nОптика" else "Анти\nОптика",
                        active = isRetroScanning,
                        accent = CyberRed,
                        modifier = Modifier.weight(1f).testTag("drawer_retro_scan_btn"),
                        onClick = onTriggerRetroScan
                    )
                    DrawerTileButton(
                        icon = Icons.Default.Timelapse,
                        label = if (isTimeLapseRecording) "Стоп\nТаймлапс" else "Таймлапс\n$intervalLabel",
                        active = isTimeLapseRecording,
                        accent = NeonYellow,
                        modifier = Modifier.weight(1f).testTag("drawer_timelapse_toggle"),
                        onClick = onToggleTimeLapse
                    )
                    DrawerTileButton(
                        icon = Icons.AutoMirrored.Filled.FactCheck,
                        label = "Само-\nтест",
                        active = false,
                        accent = CyberGreen,
                        modifier = Modifier.weight(1f).testTag("drawer_selftest_btn"),
                        onClick = onOpenSelfTest
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCloseDrawer)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▲ Свернуть панель",
                    color = CyberMuted,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.RecordingAndStatusBanner(
    isCapturing: Boolean,
    isRecordingVideo: Boolean,
    isTimeLapseRecording: Boolean,
    lastStatusMessage: String?,
    telemetry: CameraTelemetryState,
    onDismissStatus: () -> Unit = {}
) {
    val msgUpper = lastStatusMessage?.uppercase(Locale.ROOT).orEmpty()
    val isErrorStatus = msgUpper.contains("ОШИБКА") || msgUpper.contains("СБОЙ") || msgUpper.contains("НЕТ ДОСТУПА")
    val isWarnStatus = !isErrorStatus && (msgUpper.contains("ВНИМАНИЕ") || msgUpper.contains("ТРЕВОГА") || msgUpper.contains("НЕДОСТУП"))
    val bannerAccent = when {
        isRecordingVideo -> CyberRed
        isTimeLapseRecording -> NeonYellow
        isCapturing -> CyberGreen
        isErrorStatus -> CyberRed
        isWarnStatus -> NeonYellow
        else -> CyberGreen
    }
    val bannerBorder = when {
        isRecordingVideo -> CyberRed
        isTimeLapseRecording -> NeonYellow
        isCapturing -> CyberGreen
        isErrorStatus -> CyberRed
        isWarnStatus -> NeonYellow
        else -> CyberGreenDark
    }

    AnimatedVisibility(
        visible = isCapturing || lastStatusMessage != null || isRecordingVideo || isTimeLapseRecording,
        enter = fadeIn() + slideInVertically(),
        exit = fadeOut() + slideOutVertically(),
        modifier = Modifier
            .align(Alignment.CenterHorizontally)
            .padding(top = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(CyberBlack.copy(alpha = 0.85f))
                .border(1.5.dp, bannerBorder, RoundedCornerShape(16.dp))
                .let { mod ->
                    if (!isRecordingVideo && !isTimeLapseRecording && !isCapturing && lastStatusMessage != null) {
                        mod.defaultMinSize(minHeight = 48.dp).clickable(onClick = onDismissStatus)
                    } else {
                        mod
                    }
                }
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isRecordingVideo) {
                    val recSec = telemetry.recordingDurationSeconds
                    val recBytes = telemetry.recordingBytesWritten
                    val m = recSec / 60
                    val s = recSec % 60
                    val timerStr = String.format(Locale.ROOT, "%02d:%02d", m, s)
                    val mb = recBytes / (1024f * 1024f)
                    val statusText = if (recSec >= 2 && recBytes == 0L) {
                        "🔴 ОЖИДАНИЕ КАДРОВ HAL: $timerStr"
                    } else if (recBytes > 0L) {
                        String.format(Locale.US, "🔴 ЗАПИСЬ: %s • %.1f МБ", timerStr, mb)
                    } else {
                        "🔴 ЗАПИСЬ В СЕЙФ: $timerStr"
                    }
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(CyberRed))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusText,
                        color = CyberRed,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (isTimeLapseRecording) {
                    val elapsed = telemetry.timeLapseElapsedSec
                    val timerStr = String.format(Locale.ROOT, "%02d:%02d", elapsed / 60, elapsed % 60)
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(NeonYellow))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "⏱ ТАЙМЛАПС: ${telemetry.timeLapseFrames} кадр. • $timerStr",
                        color = NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (isCapturing) {
                    CircularProgressIndicator(color = CyberGreen, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("ШИФРОВАНИЕ...", color = CyberGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                } else {
                    Text(
                        text = lastStatusMessage ?: "",
                        color = bannerAccent,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTelemetryMetricsRow(
    isToolsDrawerOpen: Boolean,
    isHistogramEnabled: Boolean,
    isFocusPeakingEnabled: Boolean,
    isFalseColorEnabled: Boolean,
    isZebraEnabled: Boolean,
    zebraThreshold: Int,
    telemetry: CameraTelemetryState
) {
    if (isToolsDrawerOpen) return
    val overPct = telemetry.overexposedPercent
    if (!(isHistogramEnabled || isFocusPeakingEnabled || isFalseColorEnabled || (isZebraEnabled && overPct > 0))) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isHistogramEnabled) {
                LiveHistogramOverlay(
                    bins32 = telemetry.liveHistogramBins32,
                    overexposedPct = overPct,
                    underexposedPct = telemetry.underexposedPercent,
                    meanLuma = telemetry.liveMeanLuma
                )
            }
            if (isFocusPeakingEnabled) {
                val lap = telemetry.liveLaplacianVariance
                val ptsCount = telemetry.peakingPoints.size
                val isSharp = lap >= 110.0
                Text(
                    text = if (isSharp) "Фокус-пикинг: резко (${lap.toInt()})" else "Фокус-пикинг: $ptsCount конт.",
                    color = if (isSharp) CyberGreen else NeonCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CyberBlack.copy(alpha = 0.60f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (isZebraEnabled && overPct > 0) {
                Text(
                    text = "Зебра ≥$zebraThreshold: $overPct%",
                    color = if (overPct > 10) CyberRed else NeonYellow,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CyberBlack.copy(alpha = 0.60f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            if (isFalseColorEnabled) {
                Text(
                    text = "Свет $overPct% • Тени ${telemetry.underexposedPercent}%",
                    color = if (overPct > 12) CyberRed else NeonYellow,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CyberBlack.copy(alpha = 0.60f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
internal fun CameraBottomControlDeck(
    modifier: Modifier = Modifier,
    telemetry: CameraTelemetryState,
    isAudioWatcherActive: Boolean,
    audioTelemetry: AudioWatcherEngine.AcousticTelemetry,
    audioThresholdDbfs: Double,
    selectedCameraMode: String,
    cameraModes: List<Pair<String, String>>,
    sentinelArmed: Boolean,
    sentinelConfig: SentinelEngine.SentinelConfig,
    sentinelEvents: List<SentinelEngine.SentinelEvent>,
    hasByokKey: Boolean,
    visorMode: VisorMode,
    isProPanelExpanded: Boolean,
    proProfile: CameraCapabilityProfiler.CameraProProfile,
    exposureIndex: Int,
    awbPreset: CameraCapabilityProfiler.AwbPreset,
    manualFocusNorm: Float?,
    isoOverride: Int?,
    shutterNsOverride: Long?,
    isAeLocked: Boolean,
    isAwbLocked: Boolean = false,
    targetFpsRange: IntRange? = null,
    photoIqProfile: PhotoIqEngine.PhotoIqProfile,
    isHistogramEnabled: Boolean,
    isZebraEnabled: Boolean,
    isZoomIqEnabled: Boolean,
    zoomRatio: Float,
    multiFrameMode: MultiFrameStacker.StackMode?,
    vaultCount: Int,
    isCapturing: Boolean,
    countdownRemaining: Int?,
    isAssistModeActive: Boolean,
    isRecordingVideo: Boolean,
    onSelectAudioThreshold: (Double) -> Unit,
    onToggleSentinelArmed: () -> Unit,
    onCycleSentinelLinger: () -> Unit,
    onToggleSentinelKnock: () -> Unit,
    onToggleSentinelClaheNight: () -> Unit,
    onToggleSentinelTwoStageCrop: () -> Unit,
    onToggleSentinelAiTriage: () -> Unit,
    onClearSentinelEvents: () -> Unit,
    onStealthGuard: () -> Unit,
    onSelectVisorMode: (VisorMode) -> Unit,
    onSavePulseMetrics: (Int, Int?) -> Unit,
    onSaveVisorSnapshot: () -> Unit,
    onExposureIndexChange: (Int) -> Unit,
    onAwbPresetChange: (CameraCapabilityProfiler.AwbPreset) -> Unit,
    onManualFocusChange: (Float?) -> Unit,
    onIsoChange: (Int?) -> Unit,
    onShutterNsChange: (Long?) -> Unit,
    onAeLockChange: (Boolean) -> Unit,
    onAwbLockChange: (Boolean) -> Unit = {},
    onTargetFpsRangeChange: (IntRange?) -> Unit = {},
    onResetPro: () -> Unit = {},
    onPhotoIqChange: (PhotoIqEngine.PhotoIqProfile) -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleZebra: () -> Unit,
    onCloseProPanel: () -> Unit,
    onSelectZoom: (Float) -> Unit,
    onCycleMultiFrame: () -> Unit,
    onToggleProPanel: () -> Unit,
    onCycleEvQuick: () -> Unit,
    onApplyCameraMode: (String) -> Unit,
    onOpenVault: () -> Unit,
    onTriggerVideoToggle: () -> Unit,
    onTriggerPhotoCapture: () -> Unit,
    onOpenVikaSheet: () -> Unit,
    timerSeconds: Int = 0,
    onCycleTimer: () -> Unit = {}
) {
    var isBottomOverflowOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isAudioWatcherActive) {
            AudioWatcherMeterStrip(
                audioTelemetry = audioTelemetry,
                audioThresholdDbfs = audioThresholdDbfs,
                onSelectAudioThreshold = onSelectAudioThreshold
            )
        }

        val hasOverlayCards = selectedCameraMode == "SENTINEL" ||
            selectedCameraMode == "VISOR" ||
            visorMode != VisorMode.NORMAL
        if (hasOverlayCards) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedCameraMode == "SENTINEL") {
                    SentinelControlCardLeaf(
                        armed = sentinelArmed,
                        config = sentinelConfig,
                        telemetry = telemetry,
                        hasByokKey = hasByokKey,
                        events = sentinelEvents,
                        onToggleArmed = onToggleSentinelArmed,
                        onCycleLinger = onCycleSentinelLinger,
                        onToggleKnock = onToggleSentinelKnock,
                        onToggleClaheNight = onToggleSentinelClaheNight,
                        onToggleTwoStageCrop = onToggleSentinelTwoStageCrop,
                        onToggleAiTriage = onToggleSentinelAiTriage,
                        onClearEvents = onClearSentinelEvents,
                        onStealthGuard = onStealthGuard
                    )
                }

                if (selectedCameraMode == "VISOR" || visorMode != VisorMode.NORMAL) {
                    CyberVisorControlCardLeaf(
                        activeMode = visorMode,
                        telemetryState = telemetry,
                        onSelectVisorMode = onSelectVisorMode,
                        onSavePulseMetrics = onSavePulseMetrics,
                        onSaveVisorSnapshot = onSaveVisorSnapshot
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        AnimatedVisibility(visible = isProPanelExpanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ProCameraControlPanel(
                    profile = proProfile,
                    exposureIndex = exposureIndex,
                    onExposureIndexChange = onExposureIndexChange,
                    awbPreset = awbPreset,
                    onAwbPresetChange = onAwbPresetChange,
                    manualFocusNorm = manualFocusNorm,
                    onManualFocusChange = onManualFocusChange,
                    isoOverride = isoOverride,
                    onIsoChange = onIsoChange,
                    shutterNsOverride = shutterNsOverride,
                    onShutterNsChange = onShutterNsChange,
                    isAeLocked = isAeLocked,
                    onAeLockChange = onAeLockChange,
                    isAwbLocked = isAwbLocked,
                    onAwbLockChange = onAwbLockChange,
                    targetFpsRange = targetFpsRange,
                    onTargetFpsRangeChange = onTargetFpsRangeChange,
                    onResetPro = onResetPro,
                    photoIqProfile = photoIqProfile,
                    onPhotoIqChange = onPhotoIqChange,
                    isHistogramEnabled = isHistogramEnabled,
                    onToggleHistogram = onToggleHistogram,
                    isZebraEnabled = isZebraEnabled,
                    onToggleZebra = onToggleZebra,
                    onClose = onCloseProPanel
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
        }

        ZoomIntelligenceBannerLeaf(
            isZoomIqEnabled = isZoomIqEnabled,
            zoomRatio = zoomRatio,
            telemetry = telemetry
        )

        // Single ultra-clean bottom bar: [Vault] — [Primary Shutter/Stop] — [Bottom ⋮ Menu]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(CyberBlack.copy(alpha = 0.58f))
                .border(1.dp, CyberBorder.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onOpenVault,
                modifier = Modifier.height(48.dp).testTag("vault_button"),
                colors = ButtonDefaults.buttonColors(containerColor = CyberSurface.copy(alpha = 0.9f)),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CyberGreen.copy(alpha = 0.55f)),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = "Сейф", tint = CyberGreen, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$vaultCount",
                    color = CyberGreen,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Center single shutter button (or red Stop/Rec button when in VIDEO mode or actively recording video)
            if (selectedCameraMode == "VIDEO" || isRecordingVideo) {
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .testTag("video_record_button")
                        .clip(CircleShape)
                        .border(3.dp, CyberRed, CircleShape)
                        .clickable(onClick = onTriggerVideoToggle),
                    contentAlignment = Alignment.Center
                ) {
                    if (isRecordingVideo) {
                        Box(modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(CyberRed))
                    } else {
                        Box(modifier = Modifier.size(48.dp).clip(CircleShape).background(CyberRed))
                    }
                }
            } else {
                ShutterButton(
                    isCapturing = isCapturing || countdownRemaining != null,
                    isAssistMode = isAssistModeActive,
                    onClick = onTriggerPhotoCapture
                )
            }

            // Bottom-right 3-dots overflow menu (contains Modes, Zoom, Video, PRO, EV, Multi-Frame, Vika AI, Timer, Photo IQ)
            Box(contentAlignment = Alignment.BottomEnd) {
                val hasActiveBottomMods = isProPanelExpanded ||
                    multiFrameMode != null ||
                    exposureIndex != 0 ||
                    zoomRatio > 1.05f ||
                    timerSeconds > 0
                IconButton(
                    onClick = { isBottomOverflowOpen = true },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isBottomOverflowOpen || hasActiveBottomMods) NeonCyan.copy(alpha = 0.2f) else CyberSurface.copy(alpha = 0.9f))
                        .border(1.dp, if (isBottomOverflowOpen || hasActiveBottomMods) NeonCyan else CyberBorder, CircleShape)
                        .testTag("bottom_overflow_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Нижнее меню камеры",
                        tint = if (isBottomOverflowOpen || hasActiveBottomMods) NeonCyan else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                DropdownMenu(
                    expanded = isBottomOverflowOpen,
                    onDismissRequest = { isBottomOverflowOpen = false },
                    modifier = Modifier
                        .widthIn(min = 272.dp, max = 320.dp)
                        .heightIn(max = 430.dp)
                        .background(CyberSurface)
                        .border(1.dp, CyberBorder, RoundedCornerShape(12.dp))
                ) {
                    // Section 1: Shooting Modes grid (3x2)
                    Text(
                        text = "РЕЖИМ СЪЁМКИ",
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        cameraModes.chunked(3).forEach { rowModes ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowModes.forEach { (title, key) ->
                                    val isSel = selectedCameraMode == key
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) NeonYellow else CyberBlack.copy(alpha = 0.7f))
                                            .border(1.dp, if (isSel) NeonYellow else CyberBorder, RoundedCornerShape(8.dp))
                                            .clickable {
                                                onApplyCameraMode(key)
                                                isBottomOverflowOpen = false
                                            }
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = title,
                                            color = if (isSel) Color.Black else Color.White,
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
                        }
                    }

                    HorizontalDivider(color = CyberBorder, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

                    // Section 2: Zoom 1x..10x
                    Text(
                        text = "ЗУМ",
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1.0f, 2.0f, 4.0f, 6.0f, 10.0f).forEach { z ->
                            val sel = zoomRatio == z
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) CyberGreen.copy(alpha = 0.28f) else CyberBlack.copy(alpha = 0.7f))
                                    .border(1.dp, if (sel) CyberGreen else CyberBorder, RoundedCornerShape(8.dp))
                                    .clickable { onSelectZoom(z) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${z.toInt()}x",
                                    color = if (sel) CyberGreen else CyberMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = CyberBorder, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

                    // Section 3: Quick PRO / EV / MultiFrame chips
                    val evLabel = CameraCapabilityProfiler.formatEvStops(exposureIndex, proProfile.evStep)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isProPanelExpanded) NeonCyan.copy(alpha = 0.25f) else CyberBlack)
                                .border(1.dp, if (isProPanelExpanded) NeonCyan else CyberBorder, RoundedCornerShape(8.dp))
                                .clickable {
                                    isBottomOverflowOpen = false
                                    onToggleProPanel()
                                }
                                .testTag("pro_panel_pill"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "PRO",
                                color = if (isProPanelExpanded) NeonCyan else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CyberBlack)
                                .border(1.dp, if (exposureIndex != 0) NeonYellow else CyberBorder, RoundedCornerShape(8.dp))
                                .clickable { onCycleEvQuick() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = evLabel,
                                color = if (exposureIndex != 0) NeonYellow else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (multiFrameMode != null) NeonCyan.copy(alpha = 0.22f) else CyberBlack)
                                .border(1.dp, if (multiFrameMode != null) NeonCyan else CyberBorder, RoundedCornerShape(8.dp))
                                .clickable { onCycleMultiFrame() }
                                .testTag("stack_mode_pill"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = multiFrameMode?.let { "${it.badgeRu}×3" } ?: "Стек",
                                color = if (multiFrameMode != null) NeonCyan else CyberMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    HorizontalDivider(color = CyberBorder, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

                    // Section 4: Video, Vika AI, Timer, Photo IQ
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (isRecordingVideo) "Остановить запись видео" else "Записать видео",
                                color = CyberRed,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isRecordingVideo) Icons.Default.Stop else Icons.Default.Videocam,
                                contentDescription = null,
                                tint = CyberRed,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = if (selectedCameraMode != "VIDEO" && !isRecordingVideo) {
                            Modifier.testTag("video_record_button")
                        } else {
                            Modifier.testTag("bottom_menu_video_item")
                        },
                        onClick = {
                            isBottomOverflowOpen = false
                            onTriggerVideoToggle()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Вика ИИ и аналитика",
                                color = NeonCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.testTag("vika_ai_button"),
                        onClick = {
                            isBottomOverflowOpen = false
                            onOpenVikaSheet()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (timerSeconds == 0) "Таймер: Выкл" else "Таймер: ${timerSeconds}с",
                                color = if (timerSeconds > 0) NeonYellow else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = if (timerSeconds > 0) NeonYellow else CyberMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = { onCycleTimer() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Качество: ${photoIqProfile.badgeRu}",
                                color = if (photoIqProfile != PhotoIqEngine.PhotoIqProfile.OFF) CyberGreen else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = if (photoIqProfile != PhotoIqEngine.PhotoIqProfile.OFF) CyberGreen else CyberMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            val vals = PhotoIqEngine.PhotoIqProfile.values()
                            val next = vals[(vals.indexOf(photoIqProfile) + 1) % vals.size]
                            onPhotoIqChange(next)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioWatcherMeterStrip(
    audioTelemetry: AudioWatcherEngine.AcousticTelemetry,
    audioThresholdDbfs: Double,
    onSelectAudioThreshold: (Double) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CyberBlack.copy(alpha = 0.85f))
            .border(
                1.dp,
                if (audioTelemetry.isAboveThreshold) CyberRed else NeonYellow.copy(alpha = 0.55f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("audio_watcher_hud"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "🔊 ${audioTelemetry.rmsDbfs.toInt()} dBFS (ПИК ${audioTelemetry.peakDbfs.toInt()}) • ПОРОГ ${audioThresholdDbfs.toInt()}",
                color = if (audioTelemetry.isAboveThreshold) CyberRed else NeonYellow,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp
            )
            Spacer(modifier = Modifier.height(3.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.height(14.dp)
            ) {
                audioTelemetry.waveformBars.forEach { bar ->
                    val hDp = (2f + bar * 12f).dp
                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .height(hDp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (audioTelemetry.isAboveThreshold) CyberRed else CyberGreen)
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(-34.0, -26.0, -18.0).forEach { thr ->
                val sel = audioThresholdDbfs == thr
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) NeonYellow else CyberSurface)
                        .clickable { onSelectAudioThreshold(thr) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${thr.toInt()}",
                        color = if (sel) Color.Black else NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomIntelligenceBannerLeaf(
    isZoomIqEnabled: Boolean,
    zoomRatio: Float,
    telemetry: CameraTelemetryState
) {
    if (!isZoomIqEnabled || zoomRatio < 1.8f) return
    val isStable = telemetry.isGyroStable
    val zoomAdvice = ZoomIntelligence.evaluateZoomTier(zoomRatio)
    Text(
        text = if (zoomAdvice.requiresSteadyHand && !isStable) "${zoomAdvice.badgeText} • ДЕРЖИ РОВНЕЕ!" else zoomAdvice.badgeText,
        color = if (zoomAdvice.requiresSteadyHand && !isStable) NeonYellow else NeonCyan,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        modifier = Modifier
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CyberBlack.copy(alpha = 0.7f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
private fun SentinelControlCardLeaf(
    armed: Boolean,
    config: SentinelEngine.SentinelConfig,
    telemetry: CameraTelemetryState,
    hasByokKey: Boolean,
    events: List<SentinelEngine.SentinelEvent>,
    onToggleArmed: () -> Unit,
    onCycleLinger: () -> Unit,
    onToggleKnock: () -> Unit,
    onToggleClaheNight: () -> Unit,
    onToggleTwoStageCrop: () -> Unit,
    onToggleAiTriage: () -> Unit,
    onClearEvents: () -> Unit,
    onStealthGuard: () -> Unit
) {
    SentinelControlCard(
        armed = armed,
        config = config,
        motionScore = telemetry.sentinelMotionScore,
        avgLuma = telemetry.sentinelAvgLuma,
        isNight = telemetry.sentinelIsNight,
        stepLabel = telemetry.sentinelStepLabel,
        hasByokKey = hasByokKey,
        events = events,
        onToggleArmed = onToggleArmed,
        onCycleLinger = onCycleLinger,
        onToggleKnock = onToggleKnock,
        onToggleClaheNight = onToggleClaheNight,
        onToggleTwoStageCrop = onToggleTwoStageCrop,
        onToggleAiTriage = onToggleAiTriage,
        onClearEvents = onClearEvents,
        onStealthGuard = onStealthGuard
    )
}

@Composable
internal fun SentinelControlCard(
    armed: Boolean,
    config: SentinelEngine.SentinelConfig,
    motionScore: Int,
    avgLuma: Int,
    isNight: Boolean,
    stepLabel: String,
    hasByokKey: Boolean,
    events: List<SentinelEngine.SentinelEvent>,
    onToggleArmed: () -> Unit,
    onCycleLinger: () -> Unit,
    onToggleKnock: () -> Unit,
    onToggleClaheNight: () -> Unit,
    onToggleTwoStageCrop: () -> Unit = {},
    onToggleAiTriage: () -> Unit,
    onClearEvents: () -> Unit = {},
    onStealthGuard: () -> Unit
) {
    var showAllEvents by remember { mutableStateOf(false) }
    var isCollapsed by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (isCollapsed) 12.dp else 16.dp))
            .background(CyberBlack.copy(alpha = if (isCollapsed) 0.72f else 0.86f))
            .border(1.dp, if (armed) CyberRed.copy(alpha = 0.7f) else NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(if (isCollapsed) 12.dp else 16.dp))
            .padding(horizontal = 10.dp, vertical = if (isCollapsed) 6.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCollapsed) 0.dp else 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (armed) "🛡️ ДОЗОР НА ПОСТУ // $stepLabel" else "🛡️ ДОЗОР v5.0 // $stepLabel",
                    color = if (armed) CyberRed else NeonCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isCollapsed) {
                    Text(
                        text = "Движение: $motionScore% • ${if (isNight) "НОЧЬ-CLAHE" else "ДЕНЬ-HDR"} (L=$avgLuma)",
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CyberSurface)
                        .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .clickable { isCollapsed = !isCollapsed }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("sentinel_card_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isCollapsed) "▲" else "▼",
                        color = NeonCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
                Button(
                    onClick = onToggleArmed,
                    colors = ButtonDefaults.buttonColors(containerColor = if (armed) CyberRed else CyberGreenDark),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("sentinel_arm_button")
                ) {
                    Text(
                        text = if (armed) "СТОП" else "НА ПОСТ",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (!isCollapsed) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SentinelChip(
                    label = "Фильтр ${config.lingerThresholdSec}с",
                    active = true,
                    accent = NeonYellow,
                    modifier = Modifier.testTag("sentinel_linger_chip"),
                    onClick = onCycleLinger
                )
                SentinelChip(
                    label = "Стук",
                    active = config.knockTriggerEnabled,
                    accent = CyberGreen,
                    modifier = Modifier.testTag("sentinel_knock_chip"),
                    onClick = onToggleKnock
                )
                SentinelChip(
                    label = "Яркая ночь",
                    active = config.autoNightClaheEnabled,
                    accent = NeonCyan,
                    modifier = Modifier.testTag("sentinel_clahe_chip"),
                    onClick = onToggleClaheNight
                )
                SentinelChip(
                    label = "Крупный план",
                    active = config.twoStageFaceCropEnabled,
                    accent = CyberGreen,
                    modifier = Modifier.testTag("sentinel_crop_chip"),
                    onClick = onToggleTwoStageCrop
                )
                SentinelChip(
                    label = if (!hasByokKey) "ИИ (нет ключа)" else "Умный разбор ИИ",
                    active = config.aiTriageEnabled && hasByokKey,
                    accent = NeonCyan,
                    modifier = Modifier.testTag("sentinel_ai_chip"),
                    onClick = onToggleAiTriage
                )
                SentinelChip(
                    label = "Стелс-пост",
                    active = false,
                    accent = CyberRed,
                    modifier = Modifier.testTag("sentinel_stealth_chip"),
                    onClick = onStealthGuard
                )
            }

            if (events.isNotEmpty()) {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                val visibleEvents = if (showAllEvents) events.take(8) else events.take(3)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    visibleEvents.forEach { ev ->
                        val col = when (ev.kind) {
                            SentinelEngine.EventKind.LINGER_ALARM, SentinelEngine.EventKind.KNOCK_ALARM -> CyberRed
                            SentinelEngine.EventKind.AI_VERDICT -> NeonCyan
                            SentinelEngine.EventKind.IGNORED -> CyberGreen
                            SentinelEngine.EventKind.INFO -> CyberMuted
                        }
                        Text(
                            text = "${timeFmt.format(Date(ev.timestampMs))} [${ev.kind.tagRu}] ${ev.message}",
                            color = col,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            maxLines = 2
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (events.size > 3) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { showAllEvents = !showAllEvents }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("sentinel_expand_log_btn")
                            ) {
                                Text(
                                    text = if (showAllEvents) "Свернуть лог" else "Весь лог (${events.size})",
                                    color = NeonCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp
                                )
                            }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(onClick = onClearEvents)
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("sentinel_clear_log_btn")
                        ) {
                            Text(
                                text = "Очистить лог",
                                color = CyberMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SentinelChip(
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent else CyberSurface)
            .border(1.dp, if (active) accent else CyberBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (active) Color.Black else CyberMuted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
    }
}

@Composable
internal fun DrawerTileButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else CyberBlack.copy(alpha = 0.55f))
            .border(1.dp, if (active) accent else CyberBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label.replace("\n", " "),
            tint = if (active) accent else Color.White,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = if (active) accent else CyberMuted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CyberVisorControlCardLeaf(
    activeMode: VisorMode,
    telemetryState: CameraTelemetryState,
    onSelectVisorMode: (VisorMode) -> Unit,
    onSavePulseMetrics: (Int, Int?) -> Unit,
    onSaveVisorSnapshot: () -> Unit
) {
    val visorState = telemetryState.visorDisplayState
    val gpuTel = telemetryState.gpuVisorTelemetry
    val activeTel = visorState?.second ?: gpuTel ?: VisorTelemetry(mode = activeMode)
    val hasFrame = (visorState != null) || (gpuTel != null && activeMode != VisorMode.NORMAL)
    CyberVisorControlCard(
        activeMode = activeMode,
        telemetry = activeTel,
        hasVisorFrame = hasFrame,
        onSelectVisorMode = onSelectVisorMode,
        onSavePulseMetrics = onSavePulseMetrics,
        onSaveVisorSnapshot = onSaveVisorSnapshot
    )
}

@Composable
internal fun CyberVisorControlCard(
    activeMode: VisorMode,
    telemetry: VisorTelemetry,
    hasVisorFrame: Boolean,
    onSelectVisorMode: (VisorMode) -> Unit,
    onSavePulseMetrics: (Int, Int?) -> Unit,
    onSaveVisorSnapshot: () -> Unit
) {
    var isCollapsed by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (isCollapsed) 12.dp else 16.dp))
            .background(CyberBlack.copy(alpha = if (isCollapsed) 0.68f else 0.84f))
            .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(if (isCollapsed) 12.dp else 16.dp))
            .padding(horizontal = 10.dp, vertical = if (isCollapsed) 5.dp else 9.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCollapsed) 0.dp else 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val collapsedMetric = when {
                activeMode == VisorMode.BIO_RPPG && telemetry.estimatedBpm != null -> " • ${telemetry.estimatedBpm} уд/мин"
                activeMode == VisorMode.IR_BEACON && telemetry.irPeakDetected -> " • ИК!"
                else -> ""
            }
            Text(
                text = "🔬 Био-Визор: ${activeMode.title}$collapsedMetric",
                color = NeonCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeMode != VisorMode.NORMAL && hasVisorFrame) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(CyberGreen)
                            .clickable(onClick = onSaveVisorSnapshot)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("visor_snapshot_button")
                    ) {
                        Text(
                            text = "В сейф",
                            color = Color.Black,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(CyberSurface)
                        .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(7.dp))
                        .clickable { isCollapsed = !isCollapsed }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("visor_card_toggle_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isCollapsed) "▲ Развернуть" else "▼ Свернуть",
                        color = NeonCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp
                    )
                }
            }
        }

        if (!isCollapsed) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VisorMode.values().forEach { m ->
                    val sel = m == activeMode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) NeonCyan else CyberSurface)
                            .border(1.dp, if (sel) NeonCyan else CyberBorder, RoundedCornerShape(8.dp))
                            .clickable { onSelectVisorMode(m) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("visor_mode_${m.name.lowercase()}")
                    ) {
                        Text(
                            text = m.title,
                            color = if (sel) Color.Black else CyberMuted,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            when (activeMode) {
                VisorMode.BIO_RPPG -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val bpmText = telemetry.estimatedBpm?.let { "$it уд/мин" } ?: "Калибровка..."
                            val hrvText = telemetry.estimatedHrvMs?.let { " • HRV ~${it}мс (6-8с)" } ?: ""
                            val qualPct = (telemetry.signalQuality * 100f).toInt()
                            Text(
                                text = "❤️ ЧСС: $bpmText$hrvText • Сигнал $qualPct%",
                                color = if (telemetry.estimatedBpm != null) CyberGreen else NeonYellow,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                            if (telemetry.rppgSourceLabel.isNotBlank()) {
                                Text(
                                    text = "🔒 AE/AWB Lock • ${telemetry.rppgSourceLabel}",
                                    color = NeonCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            LinearProgressIndicator(
                                progress = { telemetry.signalQuality.coerceIn(0f, 1f) },
                                color = if (telemetry.signalQuality >= 0.35f) CyberGreen else NeonYellow,
                                trackColor = CyberBorder,
                                modifier = Modifier.fillMaxWidth(0.9f).height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                        }
                        telemetry.estimatedBpm?.let { bpm ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CyberGreen)
                                    .clickable { onSavePulseMetrics(bpm, telemetry.estimatedHrvMs) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("visor_save_bpm_button")
                            ) {
                                Text(
                                    text = "📋 ФИКС ЧСС",
                                    color = Color.Black,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.SKIN_CHROMA -> {
                    val compactPct = (telemetry.skinCompactness * 100f).toInt()
                    Text(
                        text = "👤 Тепло-Кожа: ${telemetry.skinPercent}% • Сплочён. $compactPct% • Движ. ${telemetry.movingSkinPercent}%",
                        color = if (telemetry.skinPercent >= 2 && compactPct >= 18) CyberGreen else NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.VEG_CHLOROPHYLL -> {
                    Text(
                        text = "🌿 Живая зелень: ${telemetry.vegLivePercent}% • Синтетика/пластик: ${telemetry.vegSyntheticPercent}%",
                        color = if (telemetry.vegLivePercent >= 3) CyberGreen else NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = "Изумрудный = живой хлорофилл; лиловый = пластик/синтетика/ткань",
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.EDGE_TRACE -> {
                    Text(
                        text = "🔌 Контуры плат: ${telemetry.edgeTraceDensityPercent}% кадра (золото = пятаки, бирюза = трассы)",
                        color = NeonCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.EULER_AMP -> {
                    val stabPct = (telemetry.eulerStability * 100f).toInt()
                    Text(
                        text = "〰 1D-стабилизация сдвига: $stabPct% • Демпфер краёв активен",
                        color = if (stabPct >= 65) CyberGreen else NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.WIREFRAME_POSE -> {
                    val count = telemetry.poseWireframe?.visibleCount ?: 0
                    Text(
                        text = if (count >= 3) {
                            "🦴 Скелет (сглаж.): $count/33 точек в реальном времени"
                        } else {
                            "🦴 Скелет: поиск опорных точек ($count/33)..."
                        },
                        color = if (count >= 3) CyberGreen else NeonYellow,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
                VisorMode.IR_BEACON -> {
                    val statusTxt = telemetry.irStatusLabel.ifBlank {
                        if (telemetry.irPeakDetected) {
                            "🚨 ИК-ИЗЛУЧЕНИЕ ОБНАРУЖЕНО (${telemetry.irHotPixels} пикс.)"
                        } else {
                            activeMode.hintRu
                        }
                    }
                    Text(
                        text = statusTxt,
                        color = when {
                            telemetry.irPeakDetected -> CyberRed
                            telemetry.irHotPixels > 0 -> NeonYellow
                            else -> CyberMuted
                        },
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (telemetry.irPeakDetected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 9.sp
                    )
                }
                else -> {
                    Text(
                        text = activeMode.hintRu,
                        color = CyberMuted,
                        fontSize = 9.sp
                    )
                }
            }
        }
    }
}
