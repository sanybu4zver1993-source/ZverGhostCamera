package com.example.ui

import android.app.Activity
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.testTag
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ByokManager
import com.example.assist.ReasoningLevel
import com.example.assist.VikaRolePreset
import com.example.camera.CameraDiagnostics
import com.example.camera.ExifStripper
import com.example.camera.PhotoIqEngine
import com.example.camera.TimeLapseRecorder
import com.example.crypto.GhostCryptoVault
import com.example.crypto.VaultCleanExporter
import com.example.security.BridgeManager
import com.example.security.CamouflageManager
import com.example.security.OpsecSurfaceScanner
import com.example.security.ScreenStealthGuard
import com.example.security.SecureClipboard
import com.example.security.ZverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

enum class SettingsTab(val titleRu: String) {
    SECURITY_CODECS("🛡️ Защита и Кодеки"),
    AI_VIKA("🧠 Нейросеть (Вика)"),
    MODES_GUIDE("📸 Режимы съёмки"),
    TERMUX_AUTOMATION("⚡ Termux и Скрипты")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GhostSettingsDialog(
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onSelectMode: (String) -> Unit = {},
    onOpenPinSetup: () -> Unit = {},
    onOpenVikaSheet: () -> Unit = {},
    onOpenSelfTest: () -> Unit = {},
    onCamouflageChanged: (CamouflageManager.CamouflageMode) -> Unit = {},
    boundUseCasesSummary: String = "N/A"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        ByokManager.syncFromPrefs(context)
    }
    var selectedTab by remember { mutableStateOf(SettingsTab.SECURITY_CODECS) }

    // Shared Reactive AI States (read-only summary; editing lives in Vika AI sheet)
    val activeProvider by ByokManager.activeProviderFlow.collectAsState()
    val activeRole by ByokManager.activeRoleFlow.collectAsState()
    val reasoningLevel by ByokManager.reasoningLevelFlow.collectAsState()
    val hasKeyConfigured by ByokManager.hasKeyFlow.collectAsState()
    val selectedModel by ByokManager.selectedModelFlow.collectAsState()
    val httpLogs by ByokManager.httpLogsFlow.collectAsState()

    // Security & Codec States
    var preset by remember { mutableStateOf(ZverPrefs.getCompressionPreset(context)) }
    var antiPrnu by remember { mutableStateOf(ZverPrefs.isAntiPrnuEnabled(context)) }
    var ramOnly by remember { mutableStateOf(ZverPrefs.isRamOnlyMode(context)) }
    var muteVideoAudio by remember { mutableStateOf(ZverPrefs.isMuteVideoAudio(context)) }
    var pinScramble by remember { mutableStateOf(ZverPrefs.isPinScrambleEnabled(context)) }
    var snatchLock by remember { mutableStateOf(ZverPrefs.isSnatchProtectionEnabled(context)) }
    var flipDisguise by remember { mutableStateOf(ZverPrefs.isFlipToDisguiseEnabled(context)) }
    var screenRecBlock by remember { mutableStateOf(ZverPrefs.isScreenRecBlockEnabled(context)) }
    var screenPanicMode by remember { mutableStateOf(ZverPrefs.getScreenPanicMode(context)) }
    val stealthGuardStatus by produceState<ScreenStealthGuard.ScreenStealthStatus?>(initialValue = null, context) {
        value = withContext(Dispatchers.IO) { ScreenStealthGuard.getStatus(context) }
    }
    val hygieneSurface by produceState<OpsecSurfaceScanner.OpsecSurfaceReport?>(initialValue = null, context) {
        value = withContext(Dispatchers.IO) { OpsecSurfaceScanner.scanSurface(context) }
    }
    var gcf3EnvelopeEnabled by remember { mutableStateOf(ZverPrefs.isGcf3EnvelopeEnabled(context)) }
    var mp4FaststartEnabled by remember { mutableStateOf(ZverPrefs.isMp4FaststartEnabled(context)) }
    var zvb2PqEnabled by remember { mutableStateOf(ZverPrefs.isZvb2Enabled(context)) }
    var externalBridgeEnabled by remember {
        mutableStateOf(BridgeManager.isAnyBridgeAliasEnabled(context) || ZverPrefs.isExternalBridgeEnabled(context))
    }
    var maxFailWipe by remember { mutableStateOf(ZverPrefs.getMaxFailedPinWipe(context)) }
    var deadManDays by remember { mutableStateOf(ZverPrefs.getDeadManDays(context)) }
    var photoIqProfile by remember { mutableStateOf(ZverPrefs.getPhotoIqProfile(context)) }
    var zoomIqEnabled by remember { mutableStateOf(ZverPrefs.isZoomIqEnabled(context)) }
    var zebraThreshold by remember { mutableStateOf(ZverPrefs.getZebraThreshold(context)) }
    var smartCompression by remember { mutableStateOf(ZverPrefs.isSmartCompressionEnabled(context)) }
    var gyroEisEnabled by remember { mutableStateOf(ZverPrefs.isGyroEisEnabled(context)) }
    var timeLapseIntervalMs by remember { mutableStateOf(ZverPrefs.getTimeLapseIntervalMs(context)) }
    var lastCrashBreadcrumb by remember { mutableStateOf(ZverPrefs.getLastCrashBreadcrumb(context)) }
    var currentCamo by remember { mutableStateOf(CamouflageManager.getCurrentCamouflage(context)) }
    var alwaysCalcGate by remember { mutableStateOf(ZverPrefs.isAlwaysCalculatorGateEnabled(context)) }
    var volumeAction by remember { mutableStateOf(ZverPrefs.getVolumeKeyAction(context)) }
    val transportConfig by ByokManager.transportConfigFlow.collectAsState()
    val strongBoxCapable by produceState(initialValue = false, context) {
        value = withContext(Dispatchers.IO) { ByokManager.isStrongBoxSupported(context) }
    }
    val cameraDiagReport by produceState(initialValue = "Сканирование камеры...", context, boundUseCasesSummary) {
        value = withContext(Dispatchers.IO) {
            CameraDiagnostics.buildTextReport(context, boundUseCasesSummary)
        }
    }
    var automationEnabled by remember { mutableStateOf(ZverPrefs.isExternalAutomationEnabled(context)) }
    var automationToken by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(automationEnabled) {
        automationToken = withContext(Dispatchers.IO) {
            if (automationEnabled) {
                ZverPrefs.getOrCreateAutomationToken(context)
            } else {
                ZverPrefs.peekAutomationTokenIfPresent(context)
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
        BackHandler(onBack = onDismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CyberBlack.copy(alpha = 0.95f))
                .zverDialogSafeBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .border(1.dp, CyberGreen.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки", tint = CyberGreen, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ЦЕНТР УПРАВЛЕНИЯ ZVER",
                            color = CyberGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp).testTag("settings_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = CyberMuted, modifier = Modifier.size(20.dp))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Navigation Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SettingsTab.values().forEach { tab ->
                        val isSelected = selectedTab == tab
                        SettingsChip(
                            text = tab.titleRu,
                            selected = isSelected,
                            activeBg = CyberGreen,
                            activeFg = Color.Black,
                            inactiveFg = CyberMuted,
                            fontSizeSp = 11f,
                            horizontalPadding = 10,
                            onClick = { selectedTab = tab }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = CyberBorder, thickness = 1.dp)

                // Tab Content
                val tabScrollState = rememberScrollState()
                LaunchedEffect(selectedTab) {
                    tabScrollState.scrollTo(0)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(tabScrollState)
                ) {
                    when (selectedTab) {
                        SettingsTab.SECURITY_CODECS -> {
                            CollapsibleSectionCard(
                                title = "1. ФОРМАТ И СЖАТИЕ КАДРА",
                                accent = CyberGreen,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = true,
                                helpTitle = "Очистка метаданных и пресеты",
                                helpBody = "Камера полностью пересобирает картинку без скрытых меток (GPS, модель телефона, дата — 0 байт следов). Режим «ДОКУМЕНТ Ч/Б» сжимает лист А4 в ~25-45 КБ.",
                                headerTestTag = "settings_sec1_header",
                                helpTestTag = "settings_sec1_help_btn",
                                helpDialogTag = "settings_sec1_help_dialog"
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ExifStripper.CompressionPreset.values().forEach { cp ->
                                        SettingsChip(
                                            text = cp.labelRu,
                                            selected = preset == cp,
                                            activeBg = CyberGreen,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            onClick = {
                                                preset = cp
                                                ZverPrefs.setCompressionPreset(context, cp)
                                                onStatusMessage("КОДЕК: ${cp.labelRu}")
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            CollapsibleSectionCard(
                                title = "1Б. КАЧЕСТВО, ЗУМ И ЗЕБРА",
                                accent = NeonCyan,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = true,
                                helpTitle = "Photo IQ, чёткий зум и Зебра",
                                helpBody = "Доводка цвета и резкости в памяти без лишнего шума + улучшение чёткости при приближении от 2x до 10x. Зебра подсвечивает пересветы по порогу яркости Y.",
                                headerTestTag = "settings_sec1b_header",
                                helpTestTag = "settings_sec1b_help_btn",
                                helpDialogTag = "settings_sec1b_help_dialog"
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PhotoIqEngine.PhotoIqProfile.values().forEach { iq ->
                                        SettingsChip(
                                            text = iq.badgeRu,
                                            selected = photoIqProfile == iq,
                                            activeBg = NeonCyan,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            horizontalPadding = 10,
                                            modifier = Modifier.testTag("settings_iq_${iq.name.lowercase()}"),
                                            onClick = {
                                                photoIqProfile = iq
                                                ZverPrefs.setPhotoIqProfile(context, iq)
                                                onStatusMessage("КАЧЕСТВО ФОТО: ${iq.labelRu}")
                                            }
                                        )
                                    }
                                }
                                SecurityToggleRow("Чёткий зум 2x–10x", "Повышает резкость при сильном приближении", zoomIqEnabled) {
                                    zoomIqEnabled = it; ZverPrefs.setZoomIqEnabled(context, it)
                                }
                                SecurityToggleRow("Умное сжатие фото", "Адаптирует битрейт под мелкий текст и детали", smartCompression) {
                                    smartCompression = it
                                    ZverPrefs.setSmartCompressionEnabled(context, it)
                                    onStatusMessage(if (it) "УМНОЕ СЖАТИЕ: ВКЛ" else "УМНОЕ СЖАТИЕ: ФИКС. ПРЕСЕТ")
                                }
                                SecurityToggleRow(
                                    title = "Стабилизация визора (EIS)",
                                    subtitle = "Выравнивает картинку по датчикам движения",
                                    checked = gyroEisEnabled,
                                    testTag = "settings_eis_switch"
                                ) {
                                    gyroEisEnabled = it
                                    ZverPrefs.setGyroEisEnabled(context, it)
                                    onStatusMessage(if (it) "СТАБИЛИЗАЦИЯ ВИЗОРА: ВКЛ" else "СТАБИЛИЗАЦИЯ ВИЗОРА: ВЫКЛ")
                                }
                                Text("Интервал таймлапса:", color = CyberMuted, fontSize = 10.sp)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    TimeLapseRecorder.SUPPORTED_INTERVALS_MS.forEach { ms ->
                                        val label = if (ms < 1000L) "${ms}мс" else "${ms / 1000L}с"
                                        SettingsChip(
                                            text = label,
                                            selected = timeLapseIntervalMs == ms,
                                            activeBg = NeonCyan,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            horizontalPadding = 10,
                                            modifier = Modifier.testTag("settings_timelapse_interval_$ms"),
                                            onClick = {
                                                timeLapseIntervalMs = ms
                                                ZverPrefs.setTimeLapseIntervalMs(context, ms)
                                                onStatusMessage("ТАЙМЛАПС ИНТЕРВАЛ: $label")
                                            }
                                        )
                                    }
                                }
                                Text("Порог пересвета Зебра (Y): $zebraThreshold", color = CyberMuted, fontSize = 10.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(225, 235, 240, 248).forEach { thr ->
                                        SettingsChip(
                                            text = thr.toString(),
                                            selected = zebraThreshold == thr,
                                            activeBg = NeonYellow,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            horizontalPadding = 10,
                                            onClick = {
                                                zebraThreshold = thr
                                                ZverPrefs.setZebraThreshold(context, thr)
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            CollapsibleSectionCard(
                                title = "2. ТАКТИЧЕСКАЯ БЕЗОПАСНОСТЬ",
                                accent = CyberGreen,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = true,
                                helpTitle = "Контуры защиты и Стелс-щит",
                                helpBody = "Anti-PRNU ломает микро-отпечаток матрицы; RAM-режим хранит кадры только в ОЗУ; Стелс-щит реагирует на скриншоты/запись экрана; GCF3 даёт отдельный ключ на каждый файл.",
                                headerTestTag = "settings_sec2_header",
                                helpTestTag = "settings_sec2_help_btn",
                                helpDialogTag = "settings_sec2_help_dialog"
                            ) {

                            SecurityToggleRow("Затирать след матрицы камеры", "Ломает микро-отпечаток сенсора, чтобы по фото нельзя было вычислить твой телефон", antiPrnu) {
                                antiPrnu = it; ZverPrefs.setAntiPrnuEnabled(context, it)
                            }
                            SecurityToggleRow("Режим только в памяти (без записи на диск)", "Кадры живут только в оперативке — при закрытии всё исчезает бесследно", ramOnly) {
                                ramOnly = it; ZverPrefs.setRamOnlyMode(context, it)
                            }
                            SecurityToggleRow("Видео без микрофона (тихо)", "Запись видео без звука и без запроса доступа к микрофону", muteVideoAudio) {
                                muteVideoAudio = it; ZverPrefs.setMuteVideoAudio(context, it)
                            }
                            SecurityToggleRow("Перемешивание цифр PIN", "Каждый раз перемешивает кнопки, чтобы по следу от пальцев не угадали код", pinScramble) {
                                pinScramble = it; ZverPrefs.setPinScrambleEnabled(context, it)
                            }
                            SecurityToggleRow("Защита от вырывания", "Если телефон резко дёрнули из рук — экран сразу блокируется", snatchLock) {
                                snatchLock = it; ZverPrefs.setSnatchProtectionEnabled(context, it)
                            }
                            SecurityToggleRow("Переворот экраном вниз", "Кладёшь экраном вниз — сразу включается маскировка", flipDisguise) {
                                flipDisguise = it; ZverPrefs.setFlipToDisguiseEnabled(context, it)
                            }
                            SecurityToggleRow("Блок скриншотов и записи экрана", "По умолчанию скриншоты разрешены. Если включить — система не даст снять экран", screenRecBlock) {
                                screenRecBlock = it
                                ZverPrefs.setScreenRecBlockEnabled(context, it)
                                com.example.MainActivity.onScreenCapturePolicyChanged?.invoke()
                                onStatusMessage(if (it) "СКРИНШОТЫ И ЗАПИСЬ ЗАБЛОКИРОВАНЫ" else "СКРИНШОТЫ И ЗАПИСЬ РАЗРЕШЕНЫ")
                            }
                            Text(
                                text = "Реакция защиты (если кто-то делает скриншот или запись экрана):",
                                color = CyberMuted,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .testTag("settings_screen_panic_mode_row"),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ScreenStealthGuard.ScreenPanicMode.entries.forEach { mode ->
                                    val isSel = screenPanicMode == mode
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isSel) NeonCyan else CyberSurface)
                                            .border(1.dp, if (isSel) NeonCyan else CyberBorder, RoundedCornerShape(6.dp))
                                            .clickable {
                                                screenPanicMode = mode
                                                ZverPrefs.setScreenPanicMode(context, mode)
                                                onStatusMessage("СТЕЛС-РЕАКЦИЯ: ${mode.labelRu}")
                                            }
                                            .padding(horizontal = 6.dp, vertical = 6.dp)
                                            .testTag("settings_panic_mode_${mode.name.lowercase()}")
                                    ) {
                                        Text(
                                            text = mode.shortRu,
                                            color = if (isSel) Color.Black else Color.White,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.5.sp,
                                            maxLines = 2
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .background(CyberSurface, RoundedCornerShape(6.dp))
                                    .border(1.dp, CyberBorder, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("settings_hygiene_badge"),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val surfaceSnap = hygieneSurface
                                val guardSnap = stealthGuardStatus
                                if (surfaceSnap == null || guardSnap == null) {
                                    Text(
                                        text = "🛡️ Состояние системы: сканирование...",
                                        color = NeonCyan,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                } else {
                                    Text(
                                        text = "🛡️ Состояние системы: ${surfaceSnap.eolShield.summaryRu}",
                                        color = if (surfaceSnap.eolShield.isEolOrOver365d) CyberRed else NeonCyan,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        lineHeight = 13.sp
                                    )
                                    Text(
                                        text = "• ${surfaceSnap.webViewHygiene.summaryRu}",
                                        color = CyberMuted,
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 9.5.sp,
                                        lineHeight = 12.sp
                                    )
                                    Text(
                                        text = "• ${surfaceSnap.shizukuAudit.summaryRu}",
                                        color = CyberMuted,
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 9.5.sp,
                                        lineHeight = 12.sp
                                    )
                                    Text(
                                        text = "• Стелс-щит: ${guardSnap.lastActionSummary}",
                                        color = CyberMuted,
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 9.5.sp,
                                        lineHeight = 12.sp
                                    )
                                }
                            }
                            SecurityToggleRow(
                                title = "Выбор из Сейфа для Телеги и чатов",
                                subtitle = "Выкл = полная скрытность. Вкл = при прикреплении фото/видео в чатах можно достать чистый файл прямо из Сейфа по ПИН-коду",
                                checked = externalBridgeEnabled,
                                testTag = "settings_external_bridge_switch"
                            ) {
                                externalBridgeEnabled = it
                                BridgeManager.setBridgeEnabled(context, it)
                                onStatusMessage(
                                    if (it) "ДОСТУП ДЛЯ ЧАТОВ: ВКЛ" else "ДОСТУП ДЛЯ ЧАТОВ ВЫКЛЮЧЕН"
                                )
                            }
                            SecurityToggleRow(
                                title = "Усиленное шифрование новых файлов",
                                subtitle = "Отдельный ключ на каждый новый файл в Сейфе (полная совместимость со старыми записями)",
                                checked = gcf3EnvelopeEnabled,
                                testTag = "settings_gcf3_toggle"
                            ) {
                                gcf3EnvelopeEnabled = it
                                ZverPrefs.setGcf3EnvelopeEnabled(context, it)
                                onStatusMessage(if (it) "УСИЛЕННОЕ ШИФРОВАНИЕ: ВКЛ" else "ОБЫЧНЫЙ ФОРМАТ СЕЙФА")
                            }
                            SecurityToggleRow(
                                title = "Быстрый старт видео (без пауз в чатах)",
                                subtitle = "Сразу проигрывает видео с первых секунд при отправке в мессенджеры",
                                checked = mp4FaststartEnabled,
                                testTag = "settings_mp4_faststart_toggle"
                            ) {
                                mp4FaststartEnabled = it
                                ZverPrefs.setMp4FaststartEnabled(context, it)
                                onStatusMessage(if (it) "БЫСТРЫЙ СТАРТ ВИДЕО: ВКЛ" else "БЫСТРЫЙ СТАРТ ВИДЕО: ВЫКЛ")
                            }
                            SecurityToggleRow(
                                title = "Усиленный бэкап для хромбука (.ZVB2)",
                                subtitle = "Сверхпрочное шифрование резервной копии Сейфа для расшифровки на ПК",
                                checked = zvb2PqEnabled,
                                testTag = "settings_zvb2_pq_toggle"
                            ) {
                                zvb2PqEnabled = it
                                ZverPrefs.setZvb2Enabled(context, it)
                                onStatusMessage(if (it) "УСИЛЕННЫЙ БЭКАП ZVB2: ВКЛ" else "ОБЫЧНЫЙ БЭКАП ZVB1: ВКЛ")
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val removed = withContext(Dispatchers.IO) {
                                            VaultCleanExporter.purgeExportedGalleryCopies(context)
                                        }
                                        onStatusMessage(
                                            if (removed > 0) "🧹 УДАЛЕНО ИЗ ГАЛЕРЕИ (ZverClean): $removed"
                                            else "🧹 ГАЛЕРЕЯ ZverClean ЧИСТА"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, CyberBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .padding(top = 4.dp)
                                    .testTag("settings_purge_zverclean_btn")
                            ) {
                                Text(
                                    text = "🧹 ОЧИСТИТЬ ZverClean",
                                    color = NeonCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                            } // end Section 2 CollapsibleSectionCard

                            Spacer(modifier = Modifier.height(8.dp))
                            CollapsibleSectionCard(
                                title = "3. АВТО-ШРЕДЕР И ТАЙМЕР",
                                accent = CyberRed,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = false,
                                helpTitle = "Лимит PIN и Dead-Man Switch",
                                helpBody = "При превышении лимита неверных PIN срабатывает крипто-шредер. Таймер неактивности автоматически стирает хранилище, если ты долго не заходил.",
                                headerTestTag = "settings_sec3_header",
                                helpTestTag = "settings_sec3_help_btn"
                            ) {
                                Text("Лимит неверных PIN до шредера:", color = CyberMuted, fontSize = 10.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(0 to "Задержка", 5 to "5 попыток", 10 to "10 попыток").forEach { (v, lbl) ->
                                        SettingsChip(
                                            text = lbl,
                                            selected = maxFailWipe == v,
                                            activeBg = CyberRed,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            onClick = {
                                                maxFailWipe = v
                                                ZverPrefs.setMaxFailedPinWipe(context, v)
                                            }
                                        )
                                    }
                                }
                                Text("Авто-уничтожение при неактивности:", color = CyberMuted, fontSize = 10.sp)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    listOf(0 to "Выкл", 3 to "3 дня", 7 to "7 дней", 14 to "14 дней", 30 to "30 дней").forEach { (d, lbl) ->
                                        SettingsChip(
                                            text = lbl,
                                            selected = deadManDays == d,
                                            activeBg = NeonYellow,
                                            activeFg = Color.Black,
                                            inactiveFg = CyberMuted,
                                            onClick = {
                                                deadManDays = d
                                                ZverPrefs.setDeadManDays(context, d)
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            CollapsibleSectionCard(
                                title = "4. МАСКИРОВКА, КНОПКИ И PIN",
                                accent = CyberGreen,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = false,
                                helpTitle = "Маскировка без root и 3 PIN-кода",
                                helpBody = "Без рут-прав Android меняет иконку только из готовых алиасов (Зверь, Калькулятор, Утилиты, Погода, Заметки). При любой маскировке на входе всегда открывается рабочий Калькулятор (порог — твой ПИН + =).",
                                headerTestTag = "settings_sec4_header",
                                helpTestTag = "settings_sec4_help_btn"
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    CamouflageManager.CamouflageMode.entries.forEach { mode ->
                                        val label = mode.labelRu
                                        SettingsChip(
                                            text = label,
                                            selected = currentCamo == mode,
                                            activeBg = CyberGreen,
                                            activeFg = Color.Black,
                                            inactiveFg = Color.White,
                                            modifier = Modifier.testTag("settings_camo_${mode.name.lowercase()}"),
                                            onClick = {
                                                if (mode != CamouflageManager.CamouflageMode.ZVER && !GhostCryptoVault.isConfigured(context)) {
                                                    onStatusMessage("Сначала задайте ПИН-код входа!")
                                                    onDismiss()
                                                    onOpenPinSetup()
                                                } else {
                                                    CamouflageManager.setCamouflage(context, mode)
                                                    (context as? Activity)?.let { CamouflageManager.syncTaskDescription(it) }
                                                    currentCamo = mode
                                                    onCamouflageChanged(mode)
                                                    onStatusMessage("ИКОНКА: $label")
                                                }
                                            }
                                        )
                                    }
                                }
                                SecurityToggleRow(
                                    title = "Калькулятор на входе всегда",
                                    subtitle = "Открывает замок Калькулятора даже под обычной иконкой Zver",
                                    checked = alwaysCalcGate,
                                    testTag = "settings_always_calc_gate"
                                ) { next ->
                                    if (next && !GhostCryptoVault.isConfigured(context)) {
                                        onStatusMessage("Сначала задайте ПИН-код входа!")
                                        onDismiss()
                                        onOpenPinSetup()
                                    } else {
                                        alwaysCalcGate = next
                                        ZverPrefs.setAlwaysCalculatorGateEnabled(context, next)
                                        onStatusMessage(if (next) "ВХОД ТОЛЬКО ЧЕРЕЗ КАЛЬКУЛЯТОР: ВКЛ" else "ЗАМОК ПРИ МАСКИРОВКЕ: АВТО")
                                    }
                                }
                                Text("Кнопки громкости (±):", color = CyberMuted, fontSize = 10.sp)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    ZverPrefs.VolumeKeyAction.values().forEach { act ->
                                        SettingsChip(
                                            text = act.labelRu,
                                            selected = volumeAction == act,
                                            activeBg = NeonCyan,
                                            activeFg = Color.Black,
                                            inactiveFg = Color.White,
                                            modifier = Modifier.testTag("settings_vol_${act.name.lowercase()}"),
                                            onClick = {
                                                volumeAction = act
                                                ZverPrefs.setVolumeKeyAction(context, act)
                                                onStatusMessage("ГРОМКОСТЬ (±): ${act.labelRu}")
                                            }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            onDismiss()
                                            onOpenPinSetup()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberGreenDark),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("3 ПИН", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            onDismiss()
                                            onOpenSelfTest()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan.copy(alpha = 0.2f)),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("settings_open_selftest_btn")
                                    ) {
                                        Text("🧪 ПРОВЕРКА", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                val duressState = if (GhostCryptoVault.hasDuressConfigured(context)) "ТРЕВОЖНЫЙ ПИН: АКТИВЕН" else "ТРЕВОЖНЫЙ ПИН: НЕ ЗАДАН"
                                val teeLabel = if (strongBoxCapable) "Хранилище: StrongBox" else "Хранилище: Аппаратный TEE"
                                Text("$teeLabel • $duressState", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            CollapsibleSectionCard(
                                title = "5. КАМЕРА HAL И КРАШ-ЛОГ",
                                badgeText = if (lastCrashBreadcrumb != null) "ЛОГ" else null,
                                badgeColor = if (lastCrashBreadcrumb != null) CyberRed else NeonCyan,
                                accent = NeonCyan,
                                borderColor = if (lastCrashBreadcrumb != null) CyberRed.copy(alpha = 0.55f) else CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = lastCrashBreadcrumb != null,
                                helpTitle = "Диагностика Camera2 и краш-лог",
                                helpBody = "Фактические параметры модуля камеры MT6769Z и последний офлайн-краш (если предыдущая сессия закрылась аварийно). Можно скопировать и очистить.",
                                headerTestTag = "settings_sec5_header",
                                helpTestTag = "settings_sec5_help_btn"
                            ) {
                                Text(
                                    text = cameraDiagReport,
                                    color = Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    lineHeight = 13.sp
                                )
                                OutlinedButton(
                                    onClick = {
                                        SecureClipboard.copySensitive(context, "Zver Camera2 Diagnostics", cameraDiagReport)
                                        onStatusMessage("ОТЧЁТ КАМЕРЫ СКОПИРОВАН (45с)")
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("copy_camera_diag_button")
                                ) {
                                    Text("КОПИЯ ОТЧЁТА", color = CyberGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                }

                                lastCrashBreadcrumb?.let { crashText ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(CyberBlack, RoundedCornerShape(8.dp))
                                            .border(1.dp, CyberRed.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                    ) {
                                        Text("ПОСЛЕДНИЙ КРАШ-ЛОГ:", color = CyberRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                        Text(crashText, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 9.sp, lineHeight = 13.sp)
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    SecureClipboard.copySensitive(context, "Zver Crash Log", crashText)
                                                    onStatusMessage("ЛОГ СБОЯ СКОПИРОВАН (45с)")
                                                },
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("copy_crash_breadcrumb_button")
                                            ) {
                                                Text("📋 КОПИЯ ЛОГА", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    ZverPrefs.clearLastCrashBreadcrumb(context)
                                                    lastCrashBreadcrumb = null
                                                },
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("clear_crash_breadcrumb_button")
                                            ) {
                                                Text("ОЧИСТИТЬ", color = CyberRed, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SettingsTab.AI_VIKA -> {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_ai_summary_card"),
                                color = com.example.ui.theme.ZverColors.SurfaceElevated,
                                shape = RoundedCornerShape(14.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    com.example.ui.theme.ZverColors.Border
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Psychology,
                                                contentDescription = "Вика ИИ",
                                                tint = com.example.ui.theme.ZverColors.Cyan,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Сводка Вика ИИ",
                                                color = com.example.ui.theme.ZverColors.TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp
                                            )
                                        }
                                        Surface(
                                            color = (if (hasKeyConfigured) com.example.ui.theme.ZverColors.Emerald else com.example.ui.theme.ZverColors.Amber).copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = if (hasKeyConfigured) "Ключ готов" else "Нет ключа",
                                                color = if (hasKeyConfigured) com.example.ui.theme.ZverColors.Emerald else com.example.ui.theme.ZverColors.Amber,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Все ключи, модели, роль и глубина рассуждений настраиваются в одном месте — в панели «Вика ИИ».",
                                        color = com.example.ui.theme.ZverColors.TextMuted,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )

                                    HorizontalDivider(color = com.example.ui.theme.ZverColors.Border)

                                    SettingsAiSummaryRow(
                                        label = "Провайдер",
                                        value = "${activeProvider.displayName} (${activeProvider.shortBadge})"
                                    )
                                    SettingsAiSummaryRow(
                                        label = "Модель",
                                        value = selectedModel.ifBlank { "Не выбрана" }
                                    )
                                    SettingsAiSummaryRow(
                                        label = "Роль",
                                        value = activeRole.titleRu
                                    )
                                    SettingsAiSummaryRow(
                                        label = "Рассуждение",
                                        value = reasoningLevel.titleRu
                                    )
                                    SettingsAiSummaryRow(
                                        label = "Канал",
                                        value = transportConfig.describeShort()
                                    )
                                    SettingsAiSummaryRow(
                                        label = "Хранилище ключа",
                                        value = if (strongBoxCapable) "KeyStore (StrongBox)" else "KeyStore (TEE)"
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    Button(
                                        onClick = {
                                            onDismiss()
                                            onOpenVikaSheet()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = com.example.ui.theme.ZverColors.Cyan
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_open_vika_ai_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Psychology,
                                            contentDescription = "Открыть Вика ИИ",
                                            tint = Color.Black,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Открыть Вика ИИ",
                                            color = Color.Black,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }

                            if (httpLogs.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Сетевой журнал (${httpLogs.size}, без ключей)",
                                        color = com.example.ui.theme.ZverColors.Cyan,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                    TextButton(
                                        onClick = {
                                            val txt = httpLogs.joinToString("\n") { l ->
                                                val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(l.timestampMs))
                                                "[$ts] ${l.method} ${l.endpoint} -> Код ${l.httpCode} (${l.latencyMs}мс): ${l.detail}"
                                            }
                                            SecureClipboard.copySensitive(context, "Zver Network Logs", txt)
                                            onStatusMessage("СЕТЕВОЙ ЖУРНАЛ СКОПИРОВАН (45с)")
                                        },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("Копировать", color = com.example.ui.theme.ZverColors.Emerald, fontSize = 11.sp)
                                    }
                                }
                                httpLogs.take(5).forEach { l ->
                                    Text(
                                        text = "Код ${l.httpCode} • ${l.endpoint}: ${l.detail}",
                                        color = if (l.httpCode in 200..299) com.example.ui.theme.ZverColors.Emerald else com.example.ui.theme.ZverColors.Crimson,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }

                        SettingsTab.MODES_GUIDE -> {
                            CompactSectionHeaderRow(
                                title = "РЕЖИМЫ СЪЁМКИ (НАЖМИ ▶ ДЛЯ СПРАВКИ)",
                                accent = CyberGreen,
                                helpTitle = "О режимах камеры ZVER",
                                helpBody = "Нажми на любой режим (▶/▼), чтобы прочитать короткое описание, или жми «ВКЛ» для быстрого переключения без закрытия меню.",
                                helpTestTag = "settings_modes_help_btn"
                            )
                            Spacer(modifier = Modifier.height(6.dp))

                            ModeExplanationCard(
                                title = "☀️ ФОТО (+ PRO И ЗУМ)",
                                desc = "Обычная или ручная съёмка с настройкой яркости, резкости, профилей качества и увеличением 2x–10x для мелкого текста и деталей. Все скрытые метки вырезаются сразу до шифрования.",
                                modeKey = "PHOTO",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🎥 ВИДЕОСЪЁМКА (СЕЙФ)",
                                desc = "Запись видео со звуком или в тихом режиме (без микрофона). После стопа видео чистится от меток и сразу шифруется в Сейф.",
                                modeKey = "VIDEO",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🌙 НОЧЬ И СКЛЕЙКА КАДРОВ",
                                desc = "Вытягивает свет в темноте и ждёт пока руки замрут. В шторке можно включить склейку 3 кадров подряд для чистой картинки без шума.",
                                modeKey = "NIGHT",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🔬 БИО-ВИЗОР (13 РЕЖИМОВ)",
                                desc = "Усиление зрения без интернета: замер пульса, тепловая карта кожи, усиление дрожи, веновизор, тепловизор, ночник, поиск скрытых камер, дорожки плат и чёткий текст.",
                                modeKey = "VISOR",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🛠️ ПЛАТА И ДАТЧИК ЗВУКА",
                                desc = "Поиск сгоревших деталей и маркировки на платах + датчик шума через микрофон, который ловит громкие звуки.",
                                modeKey = null
                            )
                            ModeExplanationCard(
                                title = "🛡️ ДОЗОР (ОХРАНА ПЕРИМЕТРА)",
                                desc = "Оставляешь телефон на посту: сам ловит движение (отсекает случайных прохожих) или стук по столу/двери, щёлкает крупно лицо и скидывает отчёт.",
                                modeKey = "SENTINEL",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "📄 ДОКУМЕНТЫ (УРОВЕНЬ)",
                                desc = "Показывает зелёный круг, когда телефон лежит ровно над бумагой — текст фоткается без перекосов.",
                                modeKey = "DOCUMENTS",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🎙️ ГОЛОСОВОЕ УПРАВЛЕНИЕ",
                                desc = "Скажи «Снять», «Приблизь к лицу», «Сброс» или «Фонарик» — камера сделает сама без касания экрана.",
                                modeKey = "VOICE",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                            ModeExplanationCard(
                                title = "🕶️ ЧЁРНЫЙ ЭКРАН (СТЕЛС)",
                                desc = "Прикидывается выключенным экраном, часами или браузером. Фото делается кнопками громкости или касанием.",
                                modeKey = "STEALTH",
                                onSelectMode = { key ->
                                    onSelectMode(key)
                                    onDismiss()
                                }
                            )
                        }

                        SettingsTab.TERMUX_AUTOMATION -> {
                            CompactSectionHeaderRow(
                                title = "TERMUX, SHIZUKU, ORBOT И MACRODROID",
                                accent = CyberGreen,
                                helpTitle = "Внешнее управление без root",
                                helpBody = "Связь с другими программами без root-прав (UID 2000). По умолчанию внешнее управление отключено (fail-closed): при включении создаётся 256-бит токен в AndroidKeyStore.",
                                helpTestTag = "settings_termux_help_btn",
                                helpDialogTag = "settings_termux_help_dialog"
                            )
                            Spacer(modifier = Modifier.height(4.dp))

                            SecurityToggleRow(
                                title = "Внешнее управление (Termux / MacroDroid / URI)",
                                subtitle = if (automationEnabled) {
                                    "Активно: команды zver:// и broadcast принимаются только с токеном"
                                } else {
                                    "Заблокировано (fail-closed): сторонние ссылки и broadcast игнорируются"
                                },
                                checked = automationEnabled,
                                testTag = "settings_automation_enabled_switch"
                            ) { next ->
                                automationEnabled = next
                                ZverPrefs.setExternalAutomationEnabled(context, next)
                                scope.launch {
                                    if (next) {
                                        val tok = withContext(Dispatchers.IO) { ZverPrefs.getOrCreateAutomationToken(context) }
                                        automationToken = tok
                                        onStatusMessage(if (tok != null) "ВНЕШНЕЕ УПРАВЛЕНИЕ: ВКЛ (ТОКЕН АКТИВЕН)" else "ТОКЕН НЕ СОЗДАН")
                                    } else {
                                        onStatusMessage("ВНЕШНЕЕ УПРАВЛЕНИЕ: ВЫКЛ")
                                    }
                                }
                            }

                            if (automationEnabled) {
                                val maskedTok = automationToken?.let { tok ->
                                    if (tok.length > 10) "${tok.take(6)}••••${tok.takeLast(4)}" else "активен"
                                } ?: "генерация..."
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .background(CyberSurface, RoundedCornerShape(8.dp))
                                        .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "ТОКЕН АВТОМАТИЗАЦИИ (KeyStore): $maskedTok",
                                        color = NeonCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                val tok = automationToken
                                                if (!tok.isNullOrBlank()) {
                                                    SecureClipboard.copySensitive(context, "Zver Automation Token", tok)
                                                    onStatusMessage("ТОКЕН СКОПИРОВАН (45с)")
                                                }
                                            },
                                            enabled = !automationToken.isNullOrBlank(),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("settings_copy_automation_token_btn")
                                        ) {
                                            Text("📋 ТОКЕН", color = CyberGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val rotated = withContext(Dispatchers.IO) { ZverPrefs.rotateAutomationToken(context) }
                                                    automationToken = rotated
                                                    onStatusMessage(if (rotated != null) "↻ ТОКЕН ОБНОВЛЁН" else "СБОЙ РОТАЦИИ ТОКЕНА")
                                                }
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("settings_rotate_automation_token_btn")
                                        ) {
                                            Text("↻ СМЕНИТЬ ТОКЕН", color = NeonYellow, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }

                            val eco by produceState<com.example.assist.AutomationRouter.EcosystemAppStatus?>(initialValue = null, context) {
                                value = withContext(Dispatchers.IO) { com.example.assist.AutomationRouter.inspectEcosystem(context) }
                            }

                            Text("СТАТУС ПРОГРАММ НА ТЕЛЕФОНЕ:", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))

                            if (eco == null) {
                                Text("Сканирование окружения...", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            } else {
                                val ecoSnap = eco!!
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AppBadge("Termux", ecoSnap.termux) {
                                        context.packageManager.getLaunchIntentForPackage("com.termux")?.let { context.startActivity(it) }
                                    }
                                    AppBadge("Termux:API", ecoSnap.termuxApi) {
                                        context.packageManager.getLaunchIntentForPackage("com.termux.api")?.let { context.startActivity(it) }
                                    }
                                    AppBadge(if (ecoSnap.shizukuVersion != null) "Shizuku ${ecoSnap.shizukuVersion}" else "Shizuku", ecoSnap.shizuku) {
                                        context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { context.startActivity(it) }
                                    }
                                    AppBadge("MacroDroid", ecoSnap.macroDroid) {
                                        context.packageManager.getLaunchIntentForPackage("com.arlosoft.macrodroid")?.let { context.startActivity(it) }
                                    }
                                    AppBadge("Orbot / Tor", ecoSnap.orbot) {
                                        (context.packageManager.getLaunchIntentForPackage("org.torproject.android")
                                            ?: context.packageManager.getLaunchIntentForPackage("org.torproject.torbrowser"))
                                            ?.let { context.startActivity(it) }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            val tokenForCmd = automationToken ?: "<TOKEN>"
                            val pkgName = context.packageName
                            val captureUriCmd = "am start -d \"zver://capture?token=$tokenForCmd\""
                            val sentinelUriCmd = "am start -d \"zver://sentinel?arm=1&token=$tokenForCmd\""
                            val modeUriCmd = "am start -d \"zver://mode?name=NIGHT&token=$tokenForCmd\""
                            val ramUriCmd = "am start -d \"zver://ram?on=1&token=$tokenForCmd\"  # или zver://lock?token=..."
                            val armBroadcastCmd = "am broadcast -p $pkgName -a com.example.camera.ARM_SENTINEL --ez armed true --es token \"$tokenForCmd\""
                            val torchBroadcastCmd = "am broadcast -p $pkgName -a com.example.camera.TOGGLE_TORCH --es token \"$tokenForCmd\""

                            CollapsibleSectionCard(
                                title = "ГОТОВЫЕ КОМАНДЫ (6)",
                                accent = CyberGreen,
                                borderColor = CyberBorder,
                                containerColor = CyberSurface,
                                initiallyExpanded = false,
                                headerTestTag = "settings_termux_cmds_header"
                            ) {
                                AutomationCommandCard(
                                    label = "Сделать фото с текущей сцены (Termux / ADB):",
                                    cmd = captureUriCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver Capture URI", captureUriCmd)
                                        onStatusMessage("СКОПИРОВАНО (45с)")
                                    }
                                )
                                AutomationCommandCard(
                                    label = "Поставить / снять Дозор (охрану) удалённо:",
                                    cmd = sentinelUriCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver Sentinel URI", sentinelUriCmd)
                                        onStatusMessage("КОМАНДА ДОЗОРА СКОПИРОВАНА (45с)")
                                    }
                                )
                                AutomationCommandCard(
                                    label = "Переключить режим (Фото | Видео | Ночь | Визор | Дозор | Документы):",
                                    cmd = modeUriCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver Mode URI", modeUriCmd)
                                        onStatusMessage("КОМАНДА РЕЖИМА СКОПИРОВАНА (45с)")
                                    }
                                )
                                AutomationCommandCard(
                                    label = "Режим только в памяти (без диска) / Экстренный замок:",
                                    cmd = ramUriCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver RAM URI", "am start -d \"zver://ram?on=1&token=$tokenForCmd\"")
                                        onStatusMessage("КОМАНДА ПАМЯТИ СКОПИРОВАНА (45с)")
                                    }
                                )
                                AutomationCommandCard(
                                    label = "Фоновый сигнал охраны для скриптов (MacroDroid / Tasker / Termux):",
                                    cmd = armBroadcastCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver Broadcast Intent", armBroadcastCmd)
                                        onStatusMessage("КОМАНДА СИГНАЛА СКОПИРОВАНА (45с)")
                                    }
                                )
                                AutomationCommandCard(
                                    label = "Фонарик / Захват кадра фоновой командой:",
                                    cmd = torchBroadcastCmd,
                                    onCopy = {
                                        SecureClipboard.copySensitive(context, "Zver Torch Intent", torchBroadcastCmd)
                                        onStatusMessage("КОМАНДА ФОНАРИКА СКОПИРОВАНА (45с)")
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val intent = android.content.Intent(com.example.assist.AutomationRouter.ACTION_TRIGGER_CAPTURE)
                                            .setPackage(context.packageName)
                                        automationToken?.let {
                                            intent.putExtra(com.example.assist.AutomationRouter.EXTRA_TOKEN, it)
                                        }
                                        context.sendBroadcast(intent)
                                        onStatusMessage("⚡ ТЕСТОВЫЙ ИМПУЛЬС КАДРА ОТПРАВЛЕН!")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberGreenDark),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("settings_test_capture_broadcast")
                                ) {
                                    Text("⚡ ТЕСТ КАДР", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    onClick = {
                                        val intent = android.content.Intent(com.example.assist.AutomationRouter.ACTION_TOGGLE_TORCH)
                                            .setPackage(context.packageName)
                                        automationToken?.let {
                                            intent.putExtra(com.example.assist.AutomationRouter.EXTRA_TOKEN, it)
                                        }
                                        context.sendBroadcast(intent)
                                        onStatusMessage("🔦 ТЕСТ ФОНАРИКА ОТПРАВЛЕН!")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberSurface),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("settings_test_torch_broadcast")
                                ) {
                                    Text("🔦 ТЕСТ СВЕТ", color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberBorder),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text("ЗАКРЫТЬ", color = CyberGreen, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun ModeExplanationCard(
    title: String,
    desc: String,
    modeKey: String? = null,
    onSelectMode: ((String) -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(CyberSurface, RoundedCornerShape(8.dp))
            .border(1.dp, if (expanded) CyberGreen.copy(alpha = 0.45f) else CyberBorder, RoundedCornerShape(8.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            ) {
                Text(
                    text = if (expanded) "▼" else "▶",
                    color = CyberGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    color = CyberGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            if (modeKey != null && onSelectMode != null) {
                CompactPillButton(
                    label = "ВКЛ",
                    onClick = { onSelectMode(modeKey) },
                    containerColor = CyberGreenDark,
                    contentColor = Color.White,
                    visualHeight = 32.dp,
                    horizontalPadding = 12.dp,
                    testTag = "settings_mode_enable_${modeKey.lowercase()}"
                )
            }
        }
        if (expanded) {
            Text(
                text = desc,
                color = Color.White,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
            )
        }
    }
}

@Composable
private fun SettingsAiSummaryRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = com.example.ui.theme.ZverColors.TextMuted,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = com.example.ui.theme.ZverColors.TextPrimary,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingsChip(
    text: String,
    selected: Boolean,
    activeBg: Color,
    activeFg: Color,
    inactiveBg: Color = CyberSurface,
    inactiveFg: Color = CyberMuted,
    activeBorder: Color = activeBg,
    inactiveBorder: Color = CyberBorder,
    fontSizeSp: Float = 10f,
    horizontalPadding: Int = 8,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) activeBg else inactiveBg)
            .border(1.dp, if (selected) activeBorder else inactiveBorder, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            color = if (selected) activeFg else inactiveFg,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = fontSizeSp.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AutomationCommandCard(label: String, cmd: String, onCopy: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(CyberSurface, RoundedCornerShape(8.dp))
            .border(1.dp, CyberBorder, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Text(label, color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(cmd, color = NeonCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onCopy, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Копировать", tint = CyberGreen, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun AppBadge(name: String, isInstalled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (isInstalled) CyberGreen.copy(alpha = 0.15f) else CyberSurface)
            .border(1.dp, if (isInstalled) CyberGreen.copy(alpha = 0.5f) else CyberBorder, RoundedCornerShape(6.dp))
            .clickable(enabled = isInstalled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (isInstalled) CyberGreen else CyberRed)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = name,
            color = if (isInstalled) Color.White else CyberMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SecurityToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .padding(vertical = 3.dp)
            .background(CyberSurface, RoundedCornerShape(8.dp))
            .border(1.dp, if (checked) CyberGreen.copy(alpha = 0.4f) else CyberBorder, RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = if (checked) CyberGreen else Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text(subtitle, color = CyberMuted, fontSize = 9.sp, lineHeight = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = CyberGreen,
                uncheckedThumbColor = CyberMuted,
                uncheckedTrackColor = CyberBorder
            )
        )
    }
}


