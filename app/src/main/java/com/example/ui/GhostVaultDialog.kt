package com.example.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import com.example.audio.OfflineVoiceChanger
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import com.example.crypto.EncryptedMediaDataSource
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.PostQuantumXWing
import com.example.crypto.StorageBudget
import com.example.crypto.VaultIndexEngine
import com.example.crypto.VaultMigrator
import com.example.crypto.VaultCleanExporter
import com.example.crypto.BaitGalleryGenerator
import com.example.crypto.ZverBackupEngine
import com.example.sandbox.MediaQuarantineCoordinator
import com.example.security.SecureClipboard
import com.example.security.ZverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private val CyberBlack = Color(0xFF090D10)
private val CyberSurface = Color(0xFF131A21)
private val CyberBorder = Color(0xFF223240)
private val CyberGreen = Color(0xFF00FF66)
private val CyberCyan = Color(0xFF00E5FF)
private val CyberRed = Color(0xFFFF3366)
private val CyberAmber = Color(0xFFFFC107)
private val CyberMuted = Color(0xFF8A9BA8)

private enum class VaultTab {
    DISK,
    RAM,
    MONOLITH
}

@Composable
fun GhostVaultDialog(
    forceSetupFlow: Boolean = false,
    initialUnlockedProfile: GhostCryptoVault.VaultProfile? = null,
    onDismiss: () -> Unit,
    onVaultUpdated: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isConfigLoaded by remember { mutableStateOf(false) }
    var inSetupFlow by remember { mutableStateOf(forceSetupFlow) }
    var setupStep by remember { mutableStateOf(1) } // 1: Main, 2: Decoy, 3: Duress
    var setupMainPin by remember { mutableStateOf(charArrayOf()) }
    var setupDecoyPin by remember { mutableStateOf<CharArray?>(null) }

    var unlockedProfile by remember { mutableStateOf(initialUnlockedProfile) }
    var enteredPinChars by remember { mutableStateOf(charArrayOf()) }
    var pinErrorText by remember { mutableStateOf<String?>(null) }
    var lockoutRemainingSec by remember { mutableStateOf(0) }
    var isPinBusy by remember { mutableStateOf(false) }
    var isWiping by remember { mutableStateOf(false) }
    var pendingSingleShred by remember { mutableStateOf(false) }

    var activeTab by remember {
        mutableStateOf(
            if (ZverPrefs.isRamOnlyMode(context) && GhostCryptoVault.listRamShots().isNotEmpty()) {
                VaultTab.RAM
            } else {
                VaultTab.DISK
            }
        )
    }

    var vaultFiles by remember { mutableStateOf(emptyList<File>()) }
    var isVaultLoading by remember { mutableStateOf(false) }
    var hasLoadedVaultOnce by remember { mutableStateOf(false) }
    var vaultIndexMap by remember { mutableStateOf(emptyMap<String, VaultIndexEngine.VaultItemMeta>()) }
    var searchQuery by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf(VaultIndexEngine.VaultFilterType.ALL) }
    var ramShots by remember { mutableStateOf(GhostCryptoVault.listRamShots()) }
    var monoRecords by remember { mutableStateOf(emptyList<MonoVaultEngine.StoredRecord>()) }
    var monoStats by remember { mutableStateOf<MonoVaultEngine.ZoneStats?>(null) }
    var monoAllocStats by remember { mutableStateOf<MonoVaultEngine.ContainerAllocationStats?>(null) }
    var formatBreakdown by remember { mutableStateOf<VaultMigrator.FormatBreakdown?>(null) }
    var freeSpaceBadge by remember { mutableStateOf(StorageBudget.formatFreeSpaceBadge(context)) }
    var isMigratingGcf3 by remember { mutableStateOf(false) }
    var migrationProgressText by remember { mutableStateOf<String?>(null) }
    var isResizingMono by remember { mutableStateOf(false) }

    var selectedFile by remember { mutableStateOf<File?>(null) }
    var selectedRamId by remember { mutableStateOf<String?>(null) }
    var selectedMonoId by remember { mutableStateOf<String?>(null) }
    var selectedMonoSigValid by remember { mutableStateOf<Boolean?>(null) }
    var decryptedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var decryptedVideoFile by remember { mutableStateOf<File?>(null) }
    var streamingVideoDataSource by remember { mutableStateOf<EncryptedMediaDataSource?>(null) }
    var decryptedRawBytes by remember { mutableStateOf<ByteArray?>(null) }
    var isDecrypting by remember { mutableStateOf(false) }

    // Offline Voice Changer & Decrypt Recovery states
    var selectedVoicePreset by remember { mutableStateOf(OfflineVoiceChanger.VoicePreset.CHIPMUNK) }
    var voicePreviewFile by remember { mutableStateOf<File?>(null) }
    var isTransformingVoice by remember { mutableStateOf(false) }
    var voiceTransformProgress by remember { mutableStateOf(0f) }
    var showVoicePanel by remember { mutableStateOf(false) }
    var lastDecryptError by remember { mutableStateOf<Throwable?>(null) }
    var legacyPinInput by remember { mutableStateOf("") }
    var legacyPinProbeMessage by remember { mutableStateOf<String?>(null) }
    var isProbingLegacyPin by remember { mutableStateOf(false) }

    var showWipeConfirm by remember { mutableStateOf(false) }
    var showPrivacyEditor by remember { mutableStateOf(false) }
    var showPrivacyEditorStandalone by remember { mutableStateOf(false) }
    var showPhotoEditor by remember { mutableStateOf(false) }
    var showPcbLab by remember { mutableStateOf(false) }
    var showVikaAi by remember { mutableStateOf(false) }
    var showStegoDialog by remember { mutableStateOf(false) }
    var showSplitKeyDialog by remember { mutableStateOf(false) }
    var showMetaTtlDialog by remember { mutableStateOf(false) }
    var zvbPasswordPromptMode by remember { mutableStateOf<String?>(null) } // "EXPORT" | "IMPORT" | null
    var pendingZvbPassword by remember { mutableStateOf(charArrayOf()) }
    var pendingZvbUseV2 by remember { mutableStateOf(ZverPrefs.isZvb2Enabled(context)) }
    var pendingZvbRecipientPk by remember { mutableStateOf<ByteArray?>(null) }
    var pendingZvbSecretSeed by remember { mutableStateOf<ByteArray?>(null) }
    var isZvbBusy by remember { mutableStateOf(false) }
    var auditDialogReport by remember { mutableStateOf<ExifStripper.AuditReport?>(null) }
    var proofVerifyResult by remember { mutableStateOf<GhostCryptoVault.ProofVerificationResult?>(null) }
    var vaultDiagReportText by remember { mutableStateOf<String?>(null) }
    var isRunningVaultDiag by remember { mutableStateOf(false) }
    var isImportingQuarantine by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val scrambleEnabled = remember { ZverPrefs.isPinScrambleEnabled(context) }

    LaunchedEffect(forceSetupFlow) {
        val configured = withContext(Dispatchers.IO) {
            GhostCryptoVault.isConfigured(context)
        }
        inSetupFlow = forceSetupFlow || (!configured && initialUnlockedProfile == null)
        isConfigLoaded = true
    }

    LaunchedEffect(isConfigLoaded, unlockedProfile, inSetupFlow) {
        if (!isConfigLoaded) return@LaunchedEffect
        while (unlockedProfile == null && !inSetupFlow) {
            val until = ZverPrefs.getLockoutUntilMs(context)
            val rem = ((until - System.currentTimeMillis()) / 1000L).toInt()
            lockoutRemainingSec = maxOf(0, rem)
            delay(500)
        }
    }

    fun cleanupPreviewMedia() {
        decryptedBitmap?.recycle()
        decryptedBitmap = null
        try { streamingVideoDataSource?.close() } catch (_: Exception) {}
        streamingVideoDataSource = null
        voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
        voicePreviewFile = null
        decryptedVideoFile?.let { GhostCryptoVault.shredFile(it) }
        decryptedVideoFile = null
        decryptedRawBytes?.let { Arrays.fill(it, 0.toByte()) }
        decryptedRawBytes = null
        lastDecryptError = null
        showVoicePanel = false
        legacyPinProbeMessage = null
    }

    fun openSelectedDiskFile(file: File) {
        val isVideoFile = GhostCryptoVault.isVideoFile(file)
        selectedFile = file
        isDecrypting = true
        scope.launch {
            try {
                cleanupPreviewMedia()
                if (isVideoFile) {
                    if (GhostCryptoVault.isStreamableGcfFile(file)) {
                        val ds = withContext(Dispatchers.IO) {
                            GhostCryptoVault.openGcf2DataSourceAuthorized(context, file)
                        }
                        if (ds != null) {
                            streamingVideoDataSource = ds
                        } else {
                            decryptedVideoFile = withContext(Dispatchers.IO) {
                                GhostCryptoVault.decryptToEphemeralFileAuthorized(context, file)
                            }
                        }
                    } else {
                        decryptedVideoFile = withContext(Dispatchers.IO) {
                            GhostCryptoVault.decryptToEphemeralFileAuthorized(context, file)
                        }
                    }
                } else {
                    val raw = withContext(Dispatchers.IO) {
                        GhostCryptoVault.decryptToRamAuthorized(context, file)
                    }
                    decryptedRawBytes = raw
                    decryptedBitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(raw, 0, raw.size)
                    }
                }
                lastDecryptError = null
            } catch (e: Exception) {
                lastDecryptError = e
                statusMessage = "ОШИБКА РАСШИФРОВКИ: ${e.message}"
            } finally {
                isDecrypting = false
            }
        }
    }

    fun refreshFiles() {
        isVaultLoading = true
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    val prof = GhostCryptoVault.activeProfile
                    val purged = VaultIndexEngine.purgeExpiredFiles(context, prof)
                    val f = GhostCryptoVault.listVaultFiles(context, prof)
                    val idx = VaultIndexEngine.loadIndex(context, prof)
                    val r = GhostCryptoVault.listRamShots()
                    val vol = if (prof == GhostCryptoVault.VaultProfile.MAIN) {
                        MonoVaultEngine.VolumeType.MASTER
                    } else {
                        MonoVaultEngine.VolumeType.DECOY
                    }
                    val m = MonoVaultEngine.listRecords(context, vol)
                    val mStats = MonoVaultEngine.getZoneStats(context, vol)
                    val allocStats = MonoVaultEngine.getAllocationStats(context)
                    val fmtBreakdown = VaultMigrator.inspectFormatBreakdown(context, prof)
                    val freeBadge = StorageBudget.formatFreeSpaceBadge(context)
                    listOf(f, idx, r, Triple(m, purged, mStats), allocStats, fmtBreakdown, freeBadge)
                }
                @Suppress("UNCHECKED_CAST")
                vaultFiles = snapshot[0] as List<File>
                @Suppress("UNCHECKED_CAST")
                vaultIndexMap = snapshot[1] as Map<String, VaultIndexEngine.VaultItemMeta>
                @Suppress("UNCHECKED_CAST")
                ramShots = snapshot[2] as List<GhostCryptoVault.RamShot>
                @Suppress("UNCHECKED_CAST")
                val triple = snapshot[3] as Triple<List<MonoVaultEngine.StoredRecord>, Int, MonoVaultEngine.ZoneStats>
                monoRecords = triple.first
                monoStats = triple.third
                monoAllocStats = snapshot[4] as MonoVaultEngine.ContainerAllocationStats
                formatBreakdown = snapshot[5] as VaultMigrator.FormatBreakdown
                freeSpaceBadge = snapshot[6] as String
                if (triple.second > 0) {
                    statusMessage = "⏳ АВТО-ШРЕДЕР TTL: УНИЧТОЖЕНО ${triple.second} ФАЙЛ(ОВ)"
                }
                onVaultUpdated()
            } finally {
                isVaultLoading = false
                hasLoadedVaultOnce = true
            }
        }
    }

    val exportZvbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val pwd = pendingZvbPassword.clone()
        pendingZvbPassword.fill('\u0000')
        pendingZvbPassword = charArrayOf()
        val useV2 = pendingZvbUseV2
        val recipientPk = pendingZvbRecipientPk?.copyOf()
        pendingZvbRecipientPk?.let { Arrays.fill(it, 0.toByte()) }
        pendingZvbRecipientPk = null

        if (uri == null || (pwd.isEmpty() && (!useV2 || recipientPk == null))) {
            pwd.fill('\u0000')
            recipientPk?.let { Arrays.fill(it, 0.toByte()) }
            return@rememberLauncherForActivityResult
        }
        isZvbBusy = true
        statusMessage = if (recipientPk != null) {
            "⏳ ЭКСПОРТ .ZVB2 (X-Wing PQ + AES-GCM)..."
        } else {
            "⏳ ЭКСПОРТ .ZVB АРХИВА..."
        }
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        ZverBackupEngine.exportProfileBackup(
                            context = context,
                            profile = GhostCryptoVault.activeProfile,
                            masterPassword = pwd.takeIf { it.isNotEmpty() },
                            outStream = os,
                            useZvb2 = useV2,
                            recipientXWingPk = recipientPk
                        )
                    } ?: throw IllegalStateException("Не удалось открыть файл для записи")
                }
                val pqTag = if (res.postQuantum) " [X-Wing fp=${res.recipientFpHex.orEmpty()}]" else ""
                statusMessage = "✅ ЭКСПОРТ ${res.format}$pqTag: ${res.fileCount} ФАЙЛ(ОВ) (${res.archiveBytes / 1024} КБ)"
            } catch (e: Exception) {
                pwd.fill('\u0000')
                statusMessage = "ОШИБКА ЭКСПОРТА .ZVB: ${e.message}"
            } finally {
                recipientPk?.let { Arrays.fill(it, 0.toByte()) }
                isZvbBusy = false
            }
        }
    }

    val importZvbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val pwd = pendingZvbPassword.clone()
        pendingZvbPassword.fill('\u0000')
        pendingZvbPassword = charArrayOf()
        val skSeed = pendingZvbSecretSeed?.copyOf()
        pendingZvbSecretSeed?.let { Arrays.fill(it, 0.toByte()) }
        pendingZvbSecretSeed = null

        if (uri == null) {
            pwd.fill('\u0000')
            skSeed?.let { Arrays.fill(it, 0.toByte()) }
            return@rememberLauncherForActivityResult
        }
        isZvbBusy = true
        statusMessage = "⏳ ИМПОРТ .ZVB / .ZVB2 АРХИВА..."
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        ZverBackupEngine.importProfileBackup(
                            context = context,
                            targetProfile = GhostCryptoVault.activeProfile,
                            masterPassword = pwd.takeIf { it.isNotEmpty() },
                            inStream = ins,
                            xwingSecretSeed = skSeed
                        )
                    } ?: throw IllegalStateException("Не удалось прочитать файл .zvb")
                }
                val pqBadge = if (res.postQuantum) " [X-Wing PQ]" else ""
                val skippedNote = if (res.skippedExpiredCount > 0) ", просрочено TTL: ${res.skippedExpiredCount}" else ""
                statusMessage = "✅ ИМПОРТ ${res.format}$pqBadge: ${res.importedFilesCount} ФАЙЛ(ОВ)$skippedNote"
                refreshFiles()
            } catch (e: Exception) {
                pwd.fill('\u0000')
                statusMessage = "ОШИБКА ИМПОРТА .ZVB: ${e.message}"
            } finally {
                skSeed?.let { Arrays.fill(it, 0.toByte()) }
                isZvbBusy = false
            }
        }
    }

    val quarantineMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImportingQuarantine = true
        statusMessage = "🛡️ 2-СЛОЙНЫЙ КАРАНТИН (:sandbox_media)..."
        scope.launch {
            try {
                val targetProf = unlockedProfile ?: GhostCryptoVault.activeProfile
                val result = withContext(Dispatchers.IO) {
                    MediaQuarantineCoordinator.importUriThroughTwoLayerQuarantine(
                        context = context,
                        uri = uri,
                        targetProfile = targetProf
                    )
                }
                if (result.admitted) {
                    statusMessage = "✅ КАРАНТИН OK: ${result.layer2NoteRu}"
                    refreshFiles()
                } else {
                    statusMessage = "⛔ ОТКЛОНЕНО КАРАНТИНОМ: ${result.layer2NoteRu}"
                }
            } catch (e: Exception) {
                statusMessage = "⛔ СБОЙ КАРАНТИНА: ${e.message}"
            } finally {
                isImportingQuarantine = false
            }
        }
    }

    val importProofLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val proofJson = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        ins.bufferedReader(Charsets.UTF_8).readText()
                    } ?: throw IllegalStateException("Не удалось прочитать .proof.json")
                }
                val raw = decryptedRawBytes ?: selectedVideoOrFileBytes(context, selectedFile, decryptedVideoFile)
                if (raw == null) {
                    statusMessage = "Нет открытого медиафайла для сверки"
                    return@launch
                }
                val vr = withContext(Dispatchers.Default) {
                    GhostCryptoVault.verifyDetachedProofJson(raw, proofJson)
                }
                proofVerifyResult = vr
                statusMessage = if (vr.valid) "✅ ВНЕШНИЙ PROOF СОВПАЛ" else "⚠ ВНЕШНИЙ PROOF НЕ СОВПАЛ"
            } catch (e: Exception) {
                statusMessage = "Ошибка чтения proof: ${e.message}"
            }
        }
    }

    LaunchedEffect(unlockedProfile) {
        if (unlockedProfile != null) {
            refreshFiles()
        }
    }

    fun finishSetupWith(duressPin: CharArray?) {
        if (isPinBusy) return
        val mainClone = setupMainPin.clone()
        val decoyClone = setupDecoyPin?.clone()
        val duressClone = duressPin?.clone()
        setupMainPin.fill('0')
        setupMainPin = charArrayOf()
        setupDecoyPin?.fill('0')
        setupDecoyPin = null
        duressPin?.fill('0')
        enteredPinChars.fill('0')
        enteredPinChars = charArrayOf()
        isPinBusy = true
        scope.launch {
            try {
                val seededCount = withContext(Dispatchers.Default) {
                    val hadDecoy = decoyClone != null && decoyClone.isNotEmpty()
                    GhostCryptoVault.setupVaultPins(context, mainClone, decoyClone, duressClone)
                    if (hadDecoy) {
                        BaitGalleryGenerator.seedDecoyBaitGallery(context).createdCount
                    } else 0
                }
                inSetupFlow = false
                isVaultLoading = true
                unlockedProfile = GhostCryptoVault.VaultProfile.MAIN
                statusMessage = if (seededCount > 0) {
                    "КЛЮЧИ PBKDF2 АКТИВНЫ + $seededCount ПРИМАНКИ В DECOY"
                } else {
                    "КЛЮЧИ PBKDF2 И КОНТУРЫ ЗАЩИТЫ АКТИВНЫ"
                }
            } finally {
                isPinBusy = false
            }
        }
    }

    Dialog(
        onDismissRequest = {
            cleanupPreviewMedia()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = !isPinBusy && !isWiping) {
            if (selectedFile != null || selectedRamId != null || selectedMonoId != null) {
                cleanupPreviewMedia()
                selectedFile = null
                selectedRamId = null
                selectedMonoId = null
                selectedMonoSigValid = null
            } else {
                cleanupPreviewMedia()
                onDismiss()
            }
        }
        val dialogView = LocalView.current
        DisposableEffect(Unit) {
            val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
            val blockScreenRec = ZverPrefs.isScreenRecBlockEnabled(context)
            if (blockScreenRec) {
                dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            com.example.MainActivity.onVaultSecureOverrideChanged?.invoke(blockScreenRec)
            onDispose {
                com.example.MainActivity.onVaultSecureOverrideChanged?.invoke(false)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CyberBlack.copy(alpha = 0.97f))
                .zverDialogSafeBarsPadding()
                .padding(14.dp)
        ) {
            if (!isConfigLoaded) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = CyberGreen, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "ИНИЦИАЛИЗАЦИЯ СХРОНА...",
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
            // STEP A: 3-CONTOUR PBKDF2 SETUP
            else if (inSetupFlow) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .align(Alignment.Center)
                        .background(CyberSurface, RoundedCornerShape(14.dp))
                        .border(1.dp, CyberGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Shield, contentDescription = "Настройка сейфа", tint = CyberGreen, modifier = Modifier.size(34.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when (setupStep) {
                            1 -> "ШАГ 1/3: МАСТЕР-ПИН СЕЙФА"
                            2 -> "ШАГ 2/3: ЛОЖНЫЙ ПИН (DECOY)"
                            else -> "ШАГ 3/3: ПИН ПРИНУЖДЕНИЯ (DURESS)"
                        },
                        color = if (setupStep == 3) CyberAmber else CyberGreen,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when (setupStep) {
                            1 -> "Ключ PBKDF2-SHA256 (600k) от основного боевого сейфа"
                            2 -> "При вводе открывает пустой/безопасный раздел для прикрытия"
                            else -> "Тихо уничтожает ОСНОВНОЙ сейф и открывает ЛОЖНЫЙ при досмотре"
                        },
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    PinDotsRow(count = enteredPinChars.size, max = 6)
                    Spacer(modifier = Modifier.height(14.dp))

                    if (isPinBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 10.dp)
                        ) {
                            CircularProgressIndicator(color = CyberGreen, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("ГЕНЕРАЦИЯ PBKDF2-КЛЮЧЕЙ...", color = CyberGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                    }

                    SecureKeypad(
                        scrambleDigits = false,
                        enabled = !isPinBusy,
                        onKeyPressed = { char ->
                            if (enteredPinChars.size < 6) enteredPinChars = enteredPinChars + char
                        },
                        onClear = {
                            enteredPinChars.fill('0')
                            enteredPinChars = charArrayOf()
                        },
                        onConfirm = {
                            if (!isPinBusy && enteredPinChars.size >= 4) {
                                when (setupStep) {
                                    1 -> {
                                        setupMainPin = enteredPinChars.clone()
                                        enteredPinChars.fill('0')
                                        enteredPinChars = charArrayOf()
                                        setupStep = 2
                                    }
                                    2 -> {
                                        setupDecoyPin = enteredPinChars.clone()
                                        enteredPinChars.fill('0')
                                        enteredPinChars = charArrayOf()
                                        setupStep = 3
                                    }
                                    else -> {
                                        finishSetupWith(enteredPinChars.clone())
                                    }
                                }
                            }
                        }
                    )

                    if (setupStep >= 2) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            enabled = !isPinBusy,
                            onClick = {
                                enteredPinChars.fill('0')
                                enteredPinChars = charArrayOf()
                                if (setupStep == 2) {
                                    setupDecoyPin = null
                                    setupStep = 3
                                } else {
                                    finishSetupWith(null)
                                }
                            }
                        ) {
                            Text(
                                text = if (setupStep == 2) "ПРОПУСТИТЬ ЛОЖНЫЙ ПИН" else "ПРОПУСТИТЬ ПИН ПРИНУЖДЕНИЯ",
                                color = CyberGreen,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            // STEP B: UNLOCK PIN CHALLENGE
            else if (unlockedProfile == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .align(Alignment.Center)
                        .background(CyberSurface, RoundedCornerShape(14.dp))
                        .border(1.dp, CyberGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "Ввод ПИН-кода", tint = CyberGreen, modifier = Modifier.size(34.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("ВВЕДИ ПИН СЕЙФА", color = CyberGreen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = if (scrambleEnabled) "СКРЕМБЛ КЛАВИАТУРЫ ВКЛ // PBKDF2" else "БЕЗ СЛЕДОВ В ОЗУ // PBKDF2",
                        color = CyberMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    PinDotsRow(count = enteredPinChars.size, max = 6)

                    if (lockoutRemainingSec > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "БЛОКИРОВКА ПЕРЕБОРА: ${lockoutRemainingSec}с",
                            color = CyberAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    } else if (pinErrorText != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = pinErrorText!!,
                            color = CyberRed,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (isPinBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 10.dp)
                        ) {
                            CircularProgressIndicator(color = CyberGreen, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("ПРОВЕРКА PBKDF2 (600K)...", color = CyberGreen, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                    }

                    SecureKeypad(
                        scrambleDigits = scrambleEnabled,
                        enabled = lockoutRemainingSec == 0 && !isPinBusy,
                        onKeyPressed = { char ->
                            pinErrorText = null
                            if (enteredPinChars.size < 6) enteredPinChars = enteredPinChars + char
                        },
                        onClear = {
                            enteredPinChars.fill('0')
                            enteredPinChars = charArrayOf()
                        },
                        onConfirm = {
                            if (!isPinBusy && enteredPinChars.isNotEmpty() && lockoutRemainingSec == 0) {
                                val pinClone = enteredPinChars.clone()
                                enteredPinChars.fill('0')
                                enteredPinChars = charArrayOf()
                                isPinBusy = true

                                scope.launch {
                                    try {
                                        val outcome = withContext(Dispatchers.Default) {
                                            GhostCryptoVault.unlockWithPinOutcome(context, pinClone)
                                        }
                                        when (outcome) {
                                            GhostCryptoVault.UnlockOutcome.MAIN -> {
                                                isVaultLoading = true
                                                unlockedProfile = GhostCryptoVault.VaultProfile.MAIN
                                            }
                                            GhostCryptoVault.UnlockOutcome.DECOY,
                                            GhostCryptoVault.UnlockOutcome.DURESS_WIPED -> {
                                                isVaultLoading = true
                                                unlockedProfile = GhostCryptoVault.VaultProfile.DECOY
                                            }
                                            GhostCryptoVault.UnlockOutcome.INVALID -> {
                                                val fails = ZverPrefs.incrementFailedPinAttempts(context)
                                                val maxWipe = ZverPrefs.getMaxFailedPinWipe(context)
                                                if (maxWipe > 0 && fails >= maxWipe) {
                                                    withContext(Dispatchers.IO) {
                                                        GhostCryptoVault.cryptoShred(context)
                                                        MonoVaultEngine.cryptoShredMonolith(context)
                                                    }
                                                    ZverPrefs.resetFailedPinAttempts(context)
                                                    isVaultLoading = true
                                                    unlockedProfile = GhostCryptoVault.VaultProfile.DECOY
                                                } else {
                                                    val until = ZverPrefs.getLockoutUntilMs(context)
                                                    val rem = ((until - System.currentTimeMillis()) / 1000L).toInt()
                                                    lockoutRemainingSec = maxOf(0, rem)
                                                    pinErrorText = "ОШИБКА: НЕВЕРНЫЙ ПИН (ПОПЫТКА #$fails)"
                                                }
                                            }
                                        }
                                    } finally {
                                        isPinBusy = false
                                    }
                                }
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    TextButton(
                        enabled = !isPinBusy,
                        onClick = {
                            enteredPinChars.fill('0')
                            onDismiss()
                        }
                    ) {
                        Text("ОТМЕНА", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
            }
            // STEP C: VAULT BROWSER
            else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, CyberGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Сейф открыт", tint = CyberGreen, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (unlockedProfile == GhostCryptoVault.VaultProfile.MAIN) "СХРОН: БОЕВОЙ (MAIN)" else "СХРОН: ПРИКРЫТИЕ (DECOY)",
                                color = CyberGreen,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selectedFile == null && selectedRamId == null && selectedMonoId == null) {
                                TextButton(
                                    onClick = { showPrivacyEditorStandalone = true },
                                    modifier = Modifier.testTag("vault_open_obscura_picker")
                                ) {
                                    Text("🎭 МАСКА", color = CyberCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                            if (unlockedProfile == GhostCryptoVault.VaultProfile.DECOY && selectedFile == null && selectedRamId == null && selectedMonoId == null) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            val res = withContext(Dispatchers.Default) {
                                                BaitGalleryGenerator.seedDecoyBaitGallery(context)
                                            }
                                            statusMessage = "🎭 ДОБАВЛЕНО ПРИМАНОК: ${res.createdCount}"
                                            refreshFiles()
                                        }
                                    },
                                    modifier = Modifier.testTag("vault_seed_decoy_bait_btn")
                                ) {
                                    Text("🎭 ПРИМАНКИ", color = CyberAmber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                            IconButton(
                                onClick = {
                                    cleanupPreviewMedia()
                                    onDismiss()
                                },
                                modifier = Modifier.size(48.dp).testTag("vault_close_btn")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = CyberMuted)
                            }
                        }
                    }

                    // Contour Switcher (DISK .GCF vs RAM-ONLY vs MONOLITH)
                    if (selectedFile == null && selectedRamId == null && selectedMonoId == null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val diskCountStr = if (isVaultLoading && !hasLoadedVaultOnce) "…" else vaultFiles.size.toString()
                            val diskSel = activeTab == VaultTab.DISK
                            Text(
                                text = ".GCF ($diskCountStr)",
                                color = if (diskSel) Color.Black else CyberMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (diskSel) CyberGreen else CyberSurface)
                                    .border(1.dp, if (diskSel) CyberGreen else CyberBorder, RoundedCornerShape(6.dp))
                                    .clickable { activeTab = VaultTab.DISK }
                                    .padding(vertical = 6.dp)
                            )
                            val ramSel = activeTab == VaultTab.RAM
                            Text(
                                text = "ОЗУ (${ramShots.size})",
                                color = if (ramSel) Color.Black else CyberCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (ramSel) CyberCyan else CyberSurface)
                                    .border(1.dp, if (ramSel) CyberCyan else CyberBorder, RoundedCornerShape(6.dp))
                                    .clickable { activeTab = VaultTab.RAM }
                                    .padding(vertical = 6.dp)
                            )
                            val monoCountStr = if (isVaultLoading && !hasLoadedVaultOnce) "…" else monoRecords.size.toString()
                            val monoSel = activeTab == VaultTab.MONOLITH
                            Text(
                                text = "МОНОЛИТ ($monoCountStr)",
                                color = if (monoSel) Color.Black else CyberAmber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (monoSel) CyberAmber else CyberSurface)
                                    .border(1.dp, if (monoSel) CyberAmber else CyberBorder, RoundedCornerShape(6.dp))
                                    .clickable { activeTab = VaultTab.MONOLITH }
                                    .padding(vertical = 6.dp)
                                    .testTag("vault_tab_monolith")
                            )
                        }
                    }

                    statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            color = CyberGreen,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    HorizontalDivider(color = CyberBorder, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(8.dp))

                    val isViewingItem = selectedFile != null || selectedRamId != null || selectedMonoId != null
                    if (isViewingItem) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Viewer Action Toolbar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "← НАЗАД",
                                    color = CyberGreen,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(CyberSurface)
                                        .border(1.dp, CyberBorder, RoundedCornerShape(6.dp))
                                        .clickable {
                                            cleanupPreviewMedia()
                                            selectedFile = null
                                            selectedRamId = null
                                            selectedMonoId = null
                                            selectedMonoSigValid = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                )

                                val isSelectedDiskVideo = selectedFile != null && GhostCryptoVault.isVideoFile(selectedFile!!)
                                if (decryptedBitmap != null || decryptedVideoFile != null || isSelectedDiskVideo) {
                                    Button(
                                        onClick = {
                                            if (decryptedBitmap == null && decryptedVideoFile == null && selectedFile != null && isSelectedDiskVideo) {
                                                scope.launch {
                                                    isDecrypting = true
                                                    try {
                                                        decryptedVideoFile = withContext(Dispatchers.IO) {
                                                            GhostCryptoVault.decryptToEphemeralFileAuthorized(context, selectedFile!!)
                                                        }
                                                        showPrivacyEditor = true
                                                    } catch (e: Exception) {
                                                        statusMessage = "ОШИБКА ПОДГОТОВКИ ВИДЕО: ${e.message}"
                                                    } finally {
                                                        isDecrypting = false
                                                    }
                                                }
                                            } else {
                                                showPrivacyEditor = true
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberCyan.copy(alpha = 0.2f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_open_obscura")
                                    ) {
                                        Icon(Icons.Default.Face, contentDescription = "Маска", modifier = Modifier.size(14.dp), tint = CyberCyan)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("МАСКА", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberCyan)
                                    }
                                }

                                if (decryptedBitmap != null) {
                                    Button(
                                        onClick = { showPhotoEditor = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberAmber.copy(alpha = 0.2f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_open_editor")
                                    ) {
                                        Icon(Icons.Default.Tune, contentDescription = "Редактор", modifier = Modifier.size(14.dp), tint = CyberAmber)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("РЕДАКТОР", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberAmber)
                                    }

                                    Button(
                                        onClick = { showPcbLab = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberCyan.copy(alpha = 0.16f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_open_pcb_lab")
                                    ) {
                                        Icon(Icons.Default.Memory, contentDescription = "PCB Лаб", modifier = Modifier.size(14.dp), tint = CyberCyan)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("ПЛАТА", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberCyan)
                                    }

                                    Button(
                                        onClick = { showStegoDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberAmber.copy(alpha = 0.18f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_open_stego")
                                    ) {
                                        Icon(Icons.Default.EnhancedEncryption, contentDescription = "Стего", modifier = Modifier.size(14.dp), tint = CyberAmber)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("СТЕГО", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberAmber)
                                    }
                                }

                                if (decryptedBitmap != null || decryptedVideoFile != null || isSelectedDiskVideo) {
                                    Button(
                                        onClick = {
                                            if (decryptedVideoFile == null && selectedFile != null && isSelectedDiskVideo) {
                                                scope.launch {
                                                    isDecrypting = true
                                                    try {
                                                        decryptedVideoFile = withContext(Dispatchers.IO) {
                                                            GhostCryptoVault.decryptToEphemeralFileAuthorized(context, selectedFile!!)
                                                        }
                                                        showVikaAi = true
                                                    } catch (e: Exception) {
                                                        statusMessage = "ОШИБКА ПОДГОТОВКИ ВИДЕО: ${e.message}"
                                                    } finally {
                                                        isDecrypting = false
                                                    }
                                                }
                                            } else {
                                                showVikaAi = true
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberGreen.copy(alpha = 0.18f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_open_vika_ai")
                                    ) {
                                        Icon(Icons.Default.Psychology, contentDescription = "Вика ИИ", modifier = Modifier.size(14.dp), tint = CyberGreen)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("ВИКА ИИ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberGreen)
                                    }
                                }

                                if (selectedFile != null) {
                                    Button(
                                        onClick = { showMetaTtlDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberAmber.copy(alpha = 0.18f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_meta_ttl_btn")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Теги и TTL", modifier = Modifier.size(14.dp), tint = CyberAmber)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("ТЕГИ/TTL", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberAmber)
                                    }
                                }

                                Button(
                                    onClick = {
                                        scope.launch {
                                            val raw = decryptedRawBytes ?: selectedVideoOrFileBytes(context, selectedFile, decryptedVideoFile)
                                            if (raw != null) {
                                                auditDialogReport = withContext(Dispatchers.Default) {
                                                    ExifStripper.auditBytes(raw)
                                                }
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberSurface),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("vault_audit_btn")
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = "Аудит", modifier = Modifier.size(14.dp), tint = CyberGreen)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("АУДИТ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberGreen)
                                }

                                Button(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val isVideo = selectedFile?.let { GhostCryptoVault.isVideoFile(it) }
                                                    ?: (selectedRamId?.let { id -> ramShots.firstOrNull { it.id == id }?.isVideo } ?: false)
                                                val shareTmp = withContext(Dispatchers.IO) {
                                                    when {
                                                        selectedFile != null -> GhostCryptoVault.createEphemeralShareFileAuthorized(context, selectedFile!!)
                                                        selectedMonoId != null -> {
                                                            val bytes = decryptedRawBytes ?: throw IllegalStateException("Блок монолита не расшифрован")
                                                            val ext = GhostCryptoVault.detectMediaExtension(bytes, isVideo = false)
                                                            GhostCryptoVault.createEphemeralShareBytes(context, bytes, ext)
                                                        }
                                                        else -> {
                                                            val bytes = GhostCryptoVault.getRamShotBytes(selectedRamId!!)
                                                                ?: throw IllegalStateException("Кадр не найден в ОЗУ")
                                                            val ext = GhostCryptoVault.detectMediaExtension(bytes, isVideo)
                                                            GhostCryptoVault.createEphemeralShareBytes(context, bytes, ext)
                                                        }
                                                    }
                                                }
                                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareTmp)
                                                val mime = when (shareTmp.extension.lowercase()) {
                                                    "mp4" -> "video/mp4"
                                                    "webp" -> "image/webp"
                                                    "png" -> "image/png"
                                                    else -> "image/jpeg"
                                                }
                                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = mime
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(shareIntent, "Передать чистый файл"))
                                                statusMessage = "ВРЕМЕННЫЙ ФАЙЛ (УДАЛИТСЯ ПОСЛЕ ВЫХОДА)"
                                            } catch (e: Exception) {
                                                statusMessage = "ОШИБКА: ${e.message}"
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberBorder),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = "Поделиться", modifier = Modifier.size(14.dp), tint = CyberGreen)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("ОТПРАВИТЬ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberGreen)
                                }

                                Button(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val isVideo = selectedFile?.let { GhostCryptoVault.isVideoFile(it) }
                                                    ?: (selectedRamId?.let { id -> ramShots.firstOrNull { it.id == id }?.isVideo } ?: false)
                                                val exported = withContext(Dispatchers.IO) {
                                                    val rawBytes = when {
                                                        selectedFile != null -> GhostCryptoVault.decryptToRamAuthorized(context, selectedFile!!)
                                                        selectedMonoId != null -> decryptedRawBytes?.clone()
                                                            ?: throw IllegalStateException("Блок монолита не расшифрован")
                                                        else -> GhostCryptoVault.getRamShotBytes(selectedRamId!!)
                                                            ?: throw IllegalStateException("Кадр не найден в ОЗУ")
                                                    }
                                                    try {
                                                        VaultCleanExporter.exportBytesToSystemGallery(
                                                            context = context,
                                                            plainBytes = rawBytes,
                                                            isVideo = isVideo
                                                        )
                                                    } finally {
                                                        Arrays.fill(rawBytes, 0.toByte())
                                                    }
                                                }
                                                statusMessage = "🖼 В ГАЛЕРЕЕ (0 EXIF): ${exported.displayName}"
                                            } catch (e: Exception) {
                                                statusMessage = "ОШИБКА ЭКСПОРТА В ГАЛЕРЕЮ: ${e.message}"
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberCyan.copy(alpha = 0.2f)),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("vault_export_gallery_btn")
                                ) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = "В галерею", modifier = Modifier.size(14.dp), tint = CyberCyan)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("В ГАЛЕРЕЮ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberCyan)
                                }

                                if (selectedMonoId != null && decryptedRawBytes != null) {
                                    Button(
                                        onClick = {
                                            val raw = decryptedRawBytes ?: return@Button
                                            scope.launch {
                                                try {
                                                    val copied = withContext(Dispatchers.IO) {
                                                        GhostCryptoVault.writeDecryptedBytesToGcfCopy(
                                                            context = context,
                                                            plainBytes = raw,
                                                            prefix = GhostCryptoVault.MEDIA_PHOTO
                                                        )
                                                    }
                                                    statusMessage = "✅ ВОССТАНОВЛЕНО В .GCF: ${copied.name}"
                                                    refreshFiles()
                                                } catch (e: Exception) {
                                                    statusMessage = "ОШИБКА ПЕРЕНОСА В .GCF: ${e.message}"
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberAmber.copy(alpha = 0.22f)),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_mono_restore_btn")
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = "В .GCF", modifier = Modifier.size(14.dp), tint = CyberAmber)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("В .GCF", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = CyberAmber)
                                    }
                                }

                                if (selectedMonoId == null) {
                                    Button(
                                        onClick = { pendingSingleShred = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberRed),
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("vault_shred_single_btn")
                                    ) {
                                        Icon(Icons.Default.DeleteForever, contentDescription = "Стереть", modifier = Modifier.size(14.dp), tint = Color.White)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("СТЕРЕТЬ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color.White)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            if (isDecrypting) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = CyberGreen, strokeWidth = 2.dp)
                                }
                            } else if (decryptedVideoFile != null || streamingVideoDataSource != null) {
                                val origVideoFile = decryptedVideoFile
                                val activeVideo = voicePreviewFile ?: origVideoFile
                                val activeDataSource = streamingVideoDataSource
                                val isGcf2Stream = (voicePreviewFile == null && activeDataSource != null)
                                val badgeLabel = when {
                                    voicePreviewFile != null -> "🎙 ГОЛОС: ${selectedVoicePreset.badgeRu}"
                                    isGcf2Stream -> "GCF2-ПОТОК"
                                    else -> "MP4 (ОФФЛАЙН)"
                                }

                                VaultVideoPlayer(
                                    dataSource = if (isGcf2Stream) activeDataSource else null,
                                    videoFile = if (isGcf2Stream) null else activeVideo,
                                    badgeLabel = badgeLabel,
                                    isVoicePanelOpen = showVoicePanel,
                                    onToggleVoicePanel = { showVoicePanel = !showVoicePanel },
                                    onError = { msg ->
                                        val targetFile = selectedFile
                                        if (isGcf2Stream && targetFile != null && decryptedVideoFile == null) {
                                            scope.launch {
                                                try {
                                                    val eph = withContext(Dispatchers.IO) {
                                                        GhostCryptoVault.decryptToEphemeralFileAuthorized(context, targetFile)
                                                    }
                                                    try { streamingVideoDataSource?.close() } catch (_: Exception) {}
                                                    streamingVideoDataSource = null
                                                    decryptedVideoFile = eph
                                                    statusMessage = "▶ Резервный плеер MP4"
                                                } catch (fallbackErr: Exception) {
                                                    lastDecryptError = fallbackErr
                                                    statusMessage = "$msg (${fallbackErr.message})"
                                                }
                                            }
                                        } else {
                                            statusMessage = msg
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, CyberBorder, RoundedCornerShape(8.dp))
                                )

                                if (showVoicePanel || voicePreviewFile != null || isTransformingVoice) {
                                    Spacer(modifier = Modifier.height(6.dp))

                                    // Offline Voice Changer Panel inside Vault Video Player
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CyberSurface)
                                            .border(1.dp, CyberCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                            .padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (voicePreviewFile != null) "🎙 ГОЛОС: ${selectedVoicePreset.labelRu}" else "🎙 ОФФЛАЙН СМЕНА ГОЛОСА (MP4)",
                                            color = CyberCyan,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        )
                                        if (isTransformingVoice) {
                                            Text(
                                                text = "${(voiceTransformProgress * 100).toInt()}%",
                                                color = CyberGreen,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OfflineVoiceChanger.VoicePreset.values().forEach { vp ->
                                            val sel = if (voicePreviewFile == null && vp == OfflineVoiceChanger.VoicePreset.ORIGINAL) {
                                                selectedVoicePreset == OfflineVoiceChanger.VoicePreset.ORIGINAL
                                            } else {
                                                selectedVoicePreset == vp
                                            }
                                            Text(
                                                text = vp.badgeRu,
                                                color = if (sel) Color.Black else CyberMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 9.sp,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(if (sel) CyberCyan else CyberBlack)
                                                    .border(1.dp, if (sel) CyberCyan else CyberBorder, RoundedCornerShape(6.dp))
                                                    .clickable(enabled = !isTransformingVoice) {
                                                        selectedVoicePreset = vp
                                                        if (vp == OfflineVoiceChanger.VoicePreset.ORIGINAL && voicePreviewFile != null) {
                                                            voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                                                            voicePreviewFile = null
                                                            statusMessage = "ВОССТАНОВЛЕН ОРИГИНАЛ"
                                                        }
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                                    .testTag("voice_preset_${vp.name.lowercase()}")
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Button(
                                            enabled = !isTransformingVoice && selectedVoicePreset != OfflineVoiceChanger.VoicePreset.ORIGINAL,
                                            onClick = {
                                                isTransformingVoice = true
                                                voiceTransformProgress = 0f
                                                statusMessage = "ОБРАБОТКА ГОЛОСА (${selectedVoicePreset.badgeRu})..."
                                                scope.launch {
                                                    try {
                                                        val inputMp4 = origVideoFile ?: withContext(Dispatchers.IO) {
                                                            GhostCryptoVault.decryptToEphemeralFileAuthorized(context, selectedFile!!)
                                                        }.also { decryptedVideoFile = it }
                                                        val outStage = File(
                                                            GhostCryptoVault.getVideoStageDir(context),
                                                            "voice_${selectedVoicePreset.name.lowercase()}_${System.currentTimeMillis()}.mp4"
                                                        )
                                                        val res = withContext(Dispatchers.IO) {
                                                            OfflineVoiceChanger.processMp4Offline(
                                                                inputMp4 = inputMp4,
                                                                outputMp4 = outStage,
                                                                preset = selectedVoicePreset,
                                                                onProgress = { p -> voiceTransformProgress = p }
                                                            )
                                                        }
                                                        if (res.success && outStage.exists()) {
                                                            voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                                                            voicePreviewFile = outStage
                                                            statusMessage = "✅ ${res.detailRu} (ПРЕДПРОСМОТР)"
                                                        } else {
                                                            GhostCryptoVault.shredFile(outStage)
                                                            statusMessage = "⚠ ${res.detailRu}"
                                                        }
                                                    } catch (e: Exception) {
                                                        statusMessage = "СБОЙ ГОЛОСА: ${e.message}"
                                                    } finally {
                                                        isTransformingVoice = false
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = CyberCyan.copy(alpha = 0.22f)),
                                            shape = RoundedCornerShape(6.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f).height(40.dp).testTag("voice_apply_btn")
                                        ) {
                                            Text(
                                                if (isTransformingVoice) "ОБРАБОТКА..." else "ПРИМЕНИТЬ ГОЛОС",
                                                color = CyberCyan,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        }

                                        if (voicePreviewFile != null) {
                                            OutlinedButton(
                                                enabled = !isTransformingVoice,
                                                onClick = {
                                                    voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                                                    voicePreviewFile = null
                                                    statusMessage = "ВОССТАНОВЛЕН ОРИГИНАЛ"
                                                },
                                                shape = RoundedCornerShape(6.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp),
                                                modifier = Modifier.height(40.dp)
                                            ) {
                                                Text("ОРИГ", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                            }

                                            Button(
                                                enabled = !isTransformingVoice,
                                                onClick = {
                                                    val preview = voicePreviewFile ?: return@Button
                                                    isTransformingVoice = true
                                                    scope.launch {
                                                        try {
                                                            val msg = withContext(Dispatchers.IO) {
                                                                val cleanCopy = File(
                                                                    GhostCryptoVault.getVideoStageDir(context),
                                                                    "voice_clean_${System.currentTimeMillis()}.mp4"
                                                                )
                                                                val sanitized = Mp4Sanitizer.sanitizeMp4File(
                                                                    preview,
                                                                    cleanCopy,
                                                                    moveMoovToFront = ZverPrefs.isMp4FaststartEnabled(context)
                                                                )
                                                                val srcToStore = if (sanitized && cleanCopy.exists()) cleanCopy else preview.copyTo(cleanCopy, overwrite = true)
                                                                if (ZverPrefs.isRamOnlyMode(context)) {
                                                                    val bytes = srcToStore.readBytes()
                                                                    val shot = GhostCryptoVault.addRamShot(bytes, isVideo = true)
                                                                    GhostCryptoVault.shredFile(cleanCopy)
                                                                    "⚡ КОПИЯ С ГОЛОСОМ В ОЗУ (RAM_${shot.id})"
                                                                } else {
                                                                    val savedFile = GhostCryptoVault.encryptFileToVault(context, srcToStore, GhostCryptoVault.MEDIA_VIDEO)
                                                                    GhostCryptoVault.shredFile(cleanCopy)
                                                                    "💾 КОПИЯ С ГОЛОСОМ: ${savedFile.name}"
                                                                }
                                                            }
                                                            statusMessage = msg
                                                            refreshFiles()
                                                        } catch (e: Exception) {
                                                            statusMessage = "ОШИБКА СОХРАНЕНИЯ: ${e.message}"
                                                        } finally {
                                                            isTransformingVoice = false
                                                        }
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = CyberGreen),
                                                shape = RoundedCornerShape(6.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                                modifier = Modifier.height(40.dp).testTag("voice_save_copy_btn")
                                            ) {
                                                Text("В СЕЙФ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }
                                }
                            } else if (decryptedBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, CyberBorder, RoundedCornerShape(8.dp))
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = decryptedBitmap!!.asImageBitmap(),
                                        contentDescription = "Расшифрованное фото",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            } else if (selectedFile != null) {
                                val failedFile = selectedFile!!
                                val failureInfo = remember(
                                    failedFile,
                                    lastDecryptError,
                                    unlockedProfile,
                                    vaultDiagReportText,
                                    legacyPinProbeMessage
                                ) {
                                    GhostCryptoVault.classifyDecryptFailure(
                                        context = context,
                                        file = failedFile,
                                        profile = GhostCryptoVault.activeProfile,
                                        error = lastDecryptError
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CyberSurface)
                                        .border(1.dp, CyberRed.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .verticalScroll(rememberScrollState())
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        Icons.Default.Lock,
                                        contentDescription = "Ошибка ключа",
                                        tint = CyberRed,
                                        modifier = Modifier.size(30.dp)
                                    )
                                    Text(
                                        text = failureInfo.verdict.titleRu,
                                        color = CyberRed,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = failureInfo.detailRu,
                                        color = Color.White,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (failureInfo.verdict.actionHintRu.isNotEmpty()) {
                                        Text(
                                            text = failureInfo.verdict.actionHintRu,
                                            color = CyberAmber,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }

                                    // Inline Old PIN Recovery Probe (archives prior PBKDF2 epochs safely in RAM)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CyberBlack)
                                            .border(1.dp, CyberAmber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "🔑 ПОПРОБОВАТЬ СТАРЫЙ ПИН",
                                            color = CyberAmber,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp
                                        )
                                        OutlinedTextField(
                                            value = legacyPinInput,
                                            onValueChange = { legacyPinInput = it },
                                            label = {
                                                Text(
                                                    "Прежний ПИН этого контура",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp
                                                )
                                            },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = CyberAmber,
                                                unfocusedBorderColor = CyberBorder,
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White,
                                                focusedLabelColor = CyberAmber,
                                                unfocusedLabelColor = CyberMuted
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("vault_legacy_pin_input")
                                        )
                                        Button(
                                            onClick = {
                                                val pinChars = legacyPinInput.toCharArray()
                                                legacyPinInput = ""
                                                if (pinChars.isEmpty()) {
                                                    legacyPinProbeMessage = "Введите старый ПИН перед проверкой."
                                                    return@Button
                                                }
                                                isProbingLegacyPin = true
                                                scope.launch {
                                                    try {
                                                        val probe = withContext(Dispatchers.IO) {
                                                            GhostCryptoVault.probeLegacyPinForProfile(
                                                                context = context,
                                                                profile = GhostCryptoVault.activeProfile,
                                                                legacyPin = pinChars,
                                                                sampleFile = failedFile
                                                            )
                                                        }
                                                        legacyPinProbeMessage = probe.detailRu
                                                        statusMessage = probe.detailRu
                                                        if (probe.fileAuthenticated) {
                                                            withContext(Dispatchers.IO) {
                                                                VaultIndexEngine.setMatchedKeyHint(
                                                                    context = context,
                                                                    profile = GhostCryptoVault.activeProfile,
                                                                    fileName = failedFile.name,
                                                                    matchedKeyHint = probe.matchedKind?.labelRu ?: "Старый ПИН"
                                                                )
                                                            }
                                                            openSelectedDiskFile(failedFile)
                                                        }
                                                    } catch (e: Exception) {
                                                        legacyPinProbeMessage = "Ошибка проверки ПИН: ${e.message}"
                                                    } finally {
                                                        Arrays.fill(pinChars, '0')
                                                        isProbingLegacyPin = false
                                                    }
                                                }
                                            },
                                            enabled = !isProbingLegacyPin && !isRunningVaultDiag,
                                            colors = ButtonDefaults.buttonColors(containerColor = CyberAmber),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("vault_legacy_pin_probe_btn")
                                        ) {
                                            Text(
                                                if (isProbingLegacyPin) "ПРОВЕРКА КЛЮЧА..." else "ПРОВЕРИТЬ СТАРЫЙ ПИН",
                                                color = Color.Black,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        }
                                        legacyPinProbeMessage?.let { msg ->
                                            Text(
                                                text = msg,
                                                color = CyberCyan,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            isRunningVaultDiag = true
                                            scope.launch {
                                                val d = withContext(Dispatchers.IO) {
                                                    GhostCryptoVault.diagnoseDecryptKeySource(context, failedFile)
                                                }
                                                isRunningVaultDiag = false
                                                vaultDiagReportText = buildString {
                                                    appendLine("READ-ONLY ДИАГНОСТИКА ФАЙЛА (оригинал НЕ изменён):")
                                                    appendLine("• Файл: ${d.headerInfo.fileName}")
                                                    appendLine("• Размер: ${d.headerInfo.sizeBytes} Б (шифротекст ${d.headerInfo.ciphertextBytes} Б)")
                                                    appendLine("• Формат ${d.headerInfo.formatVersion}: ${if (d.headerInfo.hasValidMagic) "OK" else "ОШИБКА"}")
                                                    appendLine("• IV: ${d.headerInfo.ivHex}")
                                                    appendLine("• Подошедший ключ: ${d.matchedKeyKind.labelRu}")
                                                    if (d.plaintextBytesLength > 0) {
                                                        appendLine("• Расшифровано в ОЗУ: ${d.plaintextBytesLength} Б")
                                                    }
                                                    d.errorDetail?.let { appendLine("• Детали: $it") }
                                                }
                                            }
                                        },
                                        enabled = !isRunningVaultDiag,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = CyberCyan),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("vault_diagnose_single_btn")
                                    ) {
                                        Text(
                                            "READ-ONLY ДИАГНОСТИКА КЛЮЧА",
                                            color = Color.Black,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            isRunningVaultDiag = true
                                            scope.launch {
                                                try {
                                                    val (usedKind, copyFile) = withContext(Dispatchers.IO) {
                                                        val prefix = if (GhostCryptoVault.isVideoFile(failedFile)) GhostCryptoVault.MEDIA_VIDEO else GhostCryptoVault.MEDIA_PHOTO
                                                        val dest = File(
                                                            GhostCryptoVault.activeProfile.getDirectory(context),
                                                            "${prefix}_rec_${System.currentTimeMillis()}.gcf"
                                                        )
                                                        val kind = GhostCryptoVault.recoverGcfFileToCopy(
                                                            context = context,
                                                            sourceEncryptedFile = failedFile,
                                                            outputCopyFile = dest,
                                                            reencryptTargetKey = GhostCryptoVault.getActiveVaultKey(context)
                                                        )
                                                        kind to dest
                                                    }
                                                    statusMessage = "✅ КОПИЯ ВОССТАНОВЛЕНА (${usedKind.labelRu}) -> ${copyFile.name}"
                                                    refreshFiles()
                                                } catch (e: Exception) {
                                                    statusMessage = "ВОССТАНОВЛЕНИЕ НЕУДАЧНО: ${e.message}"
                                                } finally {
                                                    isRunningVaultDiag = false
                                                }
                                            }
                                        },
                                        enabled = !isRunningVaultDiag,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("vault_recover_copy_btn")
                                    ) {
                                        Text(
                                            "ВОССТАНОВИТЬ КОПИЮ (НОВЫЙ .GCF)",
                                            color = CyberGreen,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = when {
                                    selectedRamId != null -> "КОНТУР: ТОЛЬКО ОЗУ // 0 БАЙТ НА ФЛЕШ-ПАМЯТИ"
                                    selectedMonoId != null -> {
                                        val sigStr = when (selectedMonoSigValid) {
                                            true -> "ECDSA P-256 ПОДПИСЬ: ВАЛИДНА"
                                            false -> "ECDSA: ОШИБКА ПОДПИСИ!"
                                            null -> "МОНОЛИТ AES-256-GCM"
                                        }
                                        "МОНОЛИТ // $sigStr // ЗАПИСЬ #$selectedMonoId"
                                    }
                                    else -> "AES-256-GCM // PBKDF2 // БЕЗ EXIF И ГАЛЕРЕИ"
                                },
                                color = if (selectedMonoSigValid == false) CyberRed else CyberMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            )
                        }
                    } else if (activeTab == VaultTab.MONOLITH) {
                        monoStats?.let { st ->
                            val usedKb = st.totalPayloadBytes / 1024L
                            val capMb = st.zoneCapacityBytes / (1024L * 1024L)
                            val fileMb = st.containerFileBytes / (1024L * 1024L)
                            val sparseLabel = when {
                                !st.containerExists -> "не создан"
                                st.physicalSparseBytes >= 0L -> "разреж. факт ${StorageBudget.formatSizeHuman(st.physicalSparseBytes)}"
                                else -> "логич. ${fileMb} МБ"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .background(CyberSurface, RoundedCornerShape(6.dp))
                                    .border(1.dp, CyberAmber.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("vault_mono_stats_banner")
                            ) {
                                Text(
                                    text = "ЗОНА ${st.volume.name} [${st.allocationMode.badgeRu}] • ЗАПИСЕЙ: ${st.recordCount} • ДАННЫЕ: $usedKb КБ / $capMb МБ",
                                    color = CyberAmber,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                                Text(
                                    text = "Контейнер storage_block.bin: ${if (st.containerExists) "${fileMb} МБ ($sparseLabel) • AAD+ECDSA" else "не создан • $freeSpaceBadge"}",
                                    color = CyberMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                )
                            }
                        }
                        val activeMonoMode = monoStats?.allocationMode
                            ?: monoAllocStats?.mode
                            ?: ZverPrefs.getMonoAllocationMode(context)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .testTag("vault_mono_mode_row"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MonoVaultEngine.ContainerAllocationMode.entries.forEach { mode ->
                                val isSel = activeMonoMode == mode
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isSel) CyberAmber else CyberSurface)
                                        .border(1.dp, if (isSel) CyberAmber else CyberBorder, RoundedCornerShape(6.dp))
                                        .clickable(enabled = !isResizingMono) {
                                            isResizingMono = true
                                            statusMessage = "⏳ ПЕРЕРАЗМЕР МОНОЛИТА: ${mode.badgeRu}..."
                                            scope.launch {
                                                try {
                                                    val newAlloc = MonoVaultEngine.resizeOrInitializeContainer(context, mode)
                                                    monoAllocStats = newAlloc
                                                    statusMessage = "✅ МОНОЛИТ: ${mode.labelRu}"
                                                    refreshFiles()
                                                } catch (e: Exception) {
                                                    statusMessage = "⛔ МОНОЛИТ: ${e.message}"
                                                } finally {
                                                    isResizingMono = false
                                                }
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                        .testTag("vault_mono_mode_${mode.name.lowercase()}")
                                ) {
                                    Text(
                                        text = if (isResizingMono && isSel) "…" else mode.badgeRu,
                                        color = if (isSel) Color.Black else CyberAmber,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (monoRecords.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "В МОНОЛИТНОМ КОНТЕЙНЕРЕ ПОКА НЕТ ЗАПИСЕЙ.\nВсе новые снимки автоматически зеркалируются в скрытую зону storage_block.bin с ECDSA-подписью.",
                                    color = CyberMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(monoRecords, key = { it.id }) { rec ->
                                    val dateStr = remember(rec.timestamp) {
                                        SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(rec.timestamp))
                                    }
                                    val kb = rec.sizeBytes / 1024
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .background(CyberSurface, RoundedCornerShape(6.dp))
                                            .border(1.dp, CyberAmber.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                            .clickable {
                                                selectedMonoId = rec.id
                                                selectedMonoSigValid = null
                                                isDecrypting = true
                                                scope.launch {
                                                    try {
                                                        cleanupPreviewMedia()
                                                        val vol = if (unlockedProfile == GhostCryptoVault.VaultProfile.MAIN) {
                                                            MonoVaultEngine.VolumeType.MASTER
                                                        } else {
                                                            MonoVaultEngine.VolumeType.DECOY
                                                        }
                                                        val (bytes, sigOk) = withContext(Dispatchers.IO) {
                                                            MonoVaultEngine.readRecord(context, vol, rec.id)
                                                        }
                                                        decryptedRawBytes = bytes
                                                        selectedMonoSigValid = sigOk
                                                        decryptedBitmap = withContext(Dispatchers.Default) {
                                                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                        }
                                                        statusMessage = if (sigOk) {
                                                            "МОНОЛИТ: ПОДПИСЬ ECDSA ПОДТВЕРЖДЕНА"
                                                        } else {
                                                            "МОНОЛИТ: ВНИМАНИЕ — ПОДПИСЬ НЕ СОВПАЛА"
                                                        }
                                                    } catch (e: Exception) {
                                                        statusMessage = "ОШИБКА МОНОЛИТА: ${e.message}"
                                                    } finally {
                                                        isDecrypting = false
                                                    }
                                                }
                                            }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.VerifiedUser, contentDescription = "Запись монолита", tint = CyberAmber, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "🧱 MONO_${rec.id}",
                                                    color = CyberAmber,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp
                                                )
                                                Text("$dateStr | $kb КБ | AAD+ECDSA", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                            }
                                        }
                                        Icon(Icons.Default.Visibility, contentDescription = "Открыть", tint = CyberAmber, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = { showWipeConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberRed),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = "Экстренный сброс", tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ШРЕДЕР МОНОЛИТА И КЛЮЧЕЙ", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 11.sp)
                        }
                    } else if (activeTab == VaultTab.RAM) {
                        if (ramShots.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "В ОЗУ ПУСТО.\nВключи «RAM-Only контур» в настройках для съёмки без записи на диск.",
                                    color = CyberMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(ramShots, key = { it.id }) { shot ->
                                    val dateStr = remember(shot.timestamp) {
                                        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(shot.timestamp))
                                    }
                                    val kb = shot.bytes.size / 1024
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .background(CyberSurface, RoundedCornerShape(6.dp))
                                            .border(1.dp, CyberCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                            .clickable {
                                                selectedRamId = shot.id
                                                isDecrypting = true
                                                scope.launch {
                                                    cleanupPreviewMedia()
                                                    val bytes = shot.bytes.clone()
                                                    decryptedRawBytes = bytes
                                                    if (shot.isVideo) {
                                                        decryptedVideoFile = withContext(Dispatchers.IO) {
                                                            GhostCryptoVault.createEphemeralShareBytes(context, bytes, "mp4")
                                                        }
                                                    } else {
                                                        decryptedBitmap = withContext(Dispatchers.Default) {
                                                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                        }
                                                    }
                                                    isDecrypting = false
                                                }
                                            }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "⚡ RAM_${shot.id} | $dateStr | ${kb} КБ",
                                            color = CyberCyan,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                        Icon(Icons.Default.Visibility, contentDescription = "Открыть", tint = CyberCyan, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = {
                                    val cleared = GhostCryptoVault.clearRamShots()
                                    statusMessage = "ОЗУ ЗАТЁРТО ($cleared КАДРОВ)"
                                    refreshFiles()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("ОЧИСТИТЬ ВСЁ ОЗУ", color = CyberCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    } else {
                        // Free Storage & Container Format Summary Bar + 1-by-1 GCF3 Upgrade
                        val bd = formatBreakdown
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .background(CyberSurface, RoundedCornerShape(6.dp))
                                .border(1.dp, CyberBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("vault_storage_format_bar"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = freeSpaceBadge,
                                color = if (freeSpaceBadge.startsWith("⛔")) CyberRed else if (freeSpaceBadge.startsWith("⚠")) CyberAmber else CyberGreen,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp
                            )
                            Text(
                                text = if (bd != null) {
                                    "GCF3:${bd.gcf3Count}  GCF2:${bd.gcf2Count}  GCF1:${bd.gcf1Count}"
                                } else {
                                    "GCF: …"
                                },
                                color = CyberCyan,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp
                            )
                        }
                        if ((bd?.migratableCount ?: 0) > 0) {
                            OutlinedButton(
                                enabled = !isMigratingGcf3,
                                onClick = {
                                    isMigratingGcf3 = true
                                    migrationProgressText = "Подготовка миграции GCF3..."
                                    scope.launch {
                                        try {
                                            val prof = GhostCryptoVault.activeProfile
                                            val result = withContext(Dispatchers.IO) {
                                                VaultMigrator.migrateProfileToGcf3(
                                                    context = context,
                                                    profile = prof,
                                                    keepBackupCopy = true
                                                ) { cur, tot, fname ->
                                                    scope.launch(Dispatchers.Main) {
                                                        migrationProgressText = "GCF3 [$cur/$tot]: $fname"
                                                    }
                                                }
                                            }
                                            statusMessage = result.summaryRu()
                                            refreshFiles()
                                        } catch (e: Exception) {
                                            statusMessage = "ОШИБКА МИГРАЦИИ GCF3: ${e.message}"
                                        } finally {
                                            isMigratingGcf3 = false
                                            migrationProgressText = null
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(6.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, CyberGreen.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("vault_migrate_gcf3_btn")
                            ) {
                                Text(
                                    text = migrationProgressText ?: "⬆️ АПГРЕЙД В GCF3 (SHA-256) • ${bd?.migratableCount ?: 0} ФАЙЛ(ОВ)",
                                    color = CyberGreen,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        // Search & Filter Bar for Disk Vault
                        if (vaultFiles.isNotEmpty()) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Поиск по тегам, заметке, имени...", fontSize = 11.sp, color = CyberMuted) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Поиск", tint = CyberCyan, modifier = Modifier.size(16.dp)) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Очистить", tint = CyberMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("vault_search_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CyberCyan,
                                    unfocusedBorderColor = CyberBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VaultIndexEngine.VaultFilterType.values().forEach { ft ->
                                    val sel = filterType == ft
                                    Text(
                                        text = ft.labelRu,
                                        color = if (sel) Color.Black else CyberMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (sel) CyberCyan else CyberSurface)
                                            .border(1.dp, if (sel) CyberCyan else CyberBorder, RoundedCornerShape(6.dp))
                                            .clickable { filterType = ft }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        val filteredVaultFiles = remember(vaultFiles, vaultIndexMap, searchQuery, filterType) {
                            vaultFiles.filter { f ->
                                VaultIndexEngine.matchesFilter(f, vaultIndexMap[f.name], searchQuery, filterType)
                            }
                        }

                        if (isVaultLoading && vaultFiles.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = CyberGreen, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "РАСШИФРОВКА СПИСКА СЕЙФА...",
                                        color = CyberMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        } else if (filteredVaultFiles.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Default.Shield, contentDescription = "Пусто", tint = CyberMuted, modifier = Modifier.size(40.dp))
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        when {
                                            vaultFiles.isNotEmpty() -> "ПО ФИЛЬТРУ НИЧЕГО НЕ НАЙДЕНО"
                                            unlockedProfile == GhostCryptoVault.VaultProfile.DECOY -> "ЛОЖНЫЙ СХРОН ПУСТ"
                                            else -> "В СЕЙФЕ ПОКА НЕТ ФАЙЛОВ"
                                        },
                                        color = CyberMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        } else {
                            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                items(filteredVaultFiles, key = { it.name }) { file ->
                                    val dateStr = remember(file) {
                                        SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(file.lastModified()))
                                    }
                                    val sizeKb = remember(file) { file.length() / 1024 }
                                    val isVideo = remember(file) { GhostCryptoVault.isVideoFile(file) }
                                    val isGcf3 = remember(file) { GhostCryptoVault.isGcf3File(file) }
                                    val isGcf2 = remember(file) { GhostCryptoVault.isGcf2File(file) }
                                    val meta = vaultIndexMap[file.name]
                                    val ttlText = meta?.takeIf { it.hasTtl() }?.formatRemainingRu() ?: ""
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp)
                                            .background(CyberSurface, RoundedCornerShape(6.dp))
                                            .border(1.dp, if (ttlText.isNotEmpty()) CyberAmber.copy(alpha = 0.5f) else CyberBorder, RoundedCornerShape(6.dp))
                                            .clickable {
                                                openSelectedDiskFile(file)
                                            }
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(
                                                imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.Photo,
                                                contentDescription = if (isVideo) "Видео" else "Фото",
                                                tint = if (isVideo) CyberRed else CyberGreen,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (isVideo) "🎥 ${file.name}" else "📸 ${file.name}",
                                                    color = Color.White,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val containerLabel = when {
                                                    isGcf3 -> "GCF3-DEK"
                                                    isGcf2 -> "GCF2-ПОТОК"
                                                    else -> "GCF1"
                                                }
                                                val ttlPart = if (ttlText.isNotEmpty()) " | ⏳$ttlText" else ""
                                                Text(
                                                    text = "$dateStr | $sizeKb КБ | $containerLabel$ttlPart",
                                                    color = if (ttlText.isNotEmpty()) CyberAmber else CyberMuted,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 9.sp
                                                )
                                                if (meta != null && (meta.tags.isNotEmpty() || meta.note.isNotEmpty())) {
                                                    val tagStr = meta.tags.joinToString(" ") { "#$it" }
                                                    val notePart = if (meta.note.isNotEmpty()) " • ${meta.note}" else ""
                                                    Text(
                                                        text = "$tagStr$notePart".trim(),
                                                        color = CyberCyan,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 9.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                        Icon(
                                            imageVector = if (isVideo) Icons.Default.PlayArrow else Icons.Default.Visibility,
                                            contentDescription = if (isVideo) "Play" else "View",
                                            tint = CyberGreen,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (vaultFiles.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (!isRunningVaultDiag) {
                                            isRunningVaultDiag = true
                                            scope.launch {
                                                val list = withContext(Dispatchers.IO) {
                                                    GhostCryptoVault.diagnoseVaultDirectory(context)
                                                }
                                                isRunningVaultDiag = false
                                                val grouped = list.groupingBy { it.matchedKeyKind }.eachCount()
                                                vaultDiagReportText = buildString {
                                                    appendLine("READ-ONLY ДИАГНОСТИКА СЕЙФА (${list.size} файлов)")
                                                    appendLine("Оригиналы НЕ изменялись и НЕ перезаписывались.")
                                                    appendLine("Активный ключ сессии: ${GhostCryptoVault.getActiveVaultKeySourceLabel(context)}")
                                                    appendLine()
                                                    grouped.forEach { (kind, count) ->
                                                        appendLine("• ${kind.labelRu}: $count шт")
                                                    }
                                                    appendLine()
                                                    list.take(35).forEach { d ->
                                                        appendLine("- ${d.file.name} [${d.headerInfo.formatVersion}]: ${d.matchedKeyKind.labelRu} (${d.headerInfo.sizeBytes / 1024} КБ)")
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isRunningVaultDiag,
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f).height(42.dp).testTag("vault_diagnose_all_btn")
                                ) {
                                    Text(
                                        if (isRunningVaultDiag) "СКАН..." else "🩺 КЛЮЧИ (${vaultFiles.size})",
                                        color = CyberCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val res = withContext(Dispatchers.IO) {
                                                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                                    val bDir = File(context.noBackupFilesDir, "vault_backup_$ts")
                                                    GhostCryptoVault.backupVaultDirectoryReadOnly(context, GhostCryptoVault.activeProfile, bDir)
                                                }
                                                statusMessage = "БЭКАП (READ-ONLY): ${res.copiedFilesCount} ФАЙЛОВ (${res.copiedBytes / 1024} КБ)"
                                            } catch (e: Exception) {
                                                statusMessage = "ОШИБКА БЭКАПА: ${e.message}"
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f).height(42.dp).testTag("vault_backup_readonly_btn")
                                ) {
                                    Text(
                                        "📦 ЛОК.БЭКАП",
                                        color = CyberGreen,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            try {
                                                val manifestJson = withContext(Dispatchers.IO) {
                                                    GhostCryptoVault.generateVaultChainManifestJson(context, GhostCryptoVault.activeProfile)
                                                }
                                                val tmp = withContext(Dispatchers.IO) {
                                                    GhostCryptoVault.createEphemeralShareBytes(
                                                        context,
                                                        manifestJson.toByteArray(Charsets.UTF_8),
                                                        "chain_manifest.json"
                                                    )
                                                }
                                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "application/json"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Экспорт Цепи Кураторства (.json)"))
                                                statusMessage = "ЦЕПЬ КУРАТОРСТВА (.JSON) СФОРМИРОВАНА (${vaultFiles.size} ФАЙЛОВ)"
                                            } catch (e: Exception) {
                                                statusMessage = "ОШИБКА МАНИФЕСТА: ${e.message}"
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f).height(42.dp).testTag("vault_export_chain_manifest_btn")
                                ) {
                                    Text(
                                        "⛓️ ЦЕПЬ",
                                        color = CyberAmber,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Portable Encrypted .ZVB Backup/Restore Row (available even on empty vault for Restore!)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = !isZvbBusy && vaultFiles.isNotEmpty(),
                                onClick = { zvbPasswordPromptMode = "EXPORT" },
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.weight(1f).height(42.dp).testTag("vault_zvb_export_btn")
                            ) {
                                Text(
                                    "🔐 ЭКСПОРТ .ZVB",
                                    color = if (vaultFiles.isNotEmpty()) CyberGreen else CyberMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                enabled = !isZvbBusy,
                                onClick = { zvbPasswordPromptMode = "IMPORT" },
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.weight(1f).height(42.dp).testTag("vault_zvb_import_btn")
                            ) {
                                Text(
                                    "📥 ИМПОРТ .ZVB",
                                    color = CyberCyan,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { showSplitKeyDialog = true },
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.weight(0.85f).height(42.dp).testTag("vault_open_split_key")
                            ) {
                                Text(
                                    "🔑 СПЛИТ",
                                    color = CyberAmber,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            enabled = !isImportingQuarantine && !isZvbBusy,
                            onClick = {
                                quarantineMediaPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, CyberCyan.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("vault_quarantine_import_btn")
                        ) {
                            Text(
                                text = if (isImportingQuarantine) "⏳ ОЧИСТКА В :sandbox_media..." else "🛡️ ИМПОРТ В КАРАНТИН (:sandbox_media)",
                                color = CyberCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { showWipeConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberRed),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = "Экстренный сброс", tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ЭКСТРЕННО СТЕРЕТЬ ВСЕ ДАННЫЕ", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
            }

            vaultDiagReportText?.let { diagText ->
                AlertDialog(
                    onDismissRequest = { vaultDiagReportText = null },
                    title = {
                        Text(
                            "READ-ONLY ДИАГНОСТИКА СЕЙФА",
                            color = CyberCyan,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    },
                    text = {
                        Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                            Text(
                                text = diagText,
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            com.example.security.SecureClipboard.copySensitive(context, "Zver Vault Diag", diagText)
                            statusMessage = "ОТЧЁТ ДИАГНОСТИКИ СКОПИРОВАН (45с)"
                            vaultDiagReportText = null
                        }) {
                            Text("КОПИРОВАТЬ", color = CyberGreen, fontFamily = FontFamily.Monospace)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { vaultDiagReportText = null }) {
                            Text("ЗАКРЫТЬ", color = CyberMuted, fontFamily = FontFamily.Monospace)
                        }
                    },
                    containerColor = CyberSurface
                )
            }

            if (pendingSingleShred) {
                AlertDialog(
                    onDismissRequest = { pendingSingleShred = false },
                    title = { Text("УНИЧТОЖИТЬ ФАЙЛ?", color = CyberRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
                    text = { Text("Файл будет затёрт случайным шумом и удалён без возможности восстановления.", color = Color.White, fontSize = 12.sp) },
                    confirmButton = {
                        Button(
                            onClick = {
                                val targetF = selectedFile
                                val targetRam = selectedRamId
                                pendingSingleShred = false
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        targetF?.let {
                                            GhostCryptoVault.shredFile(it)
                                            VaultIndexEngine.removeMeta(context, GhostCryptoVault.activeProfile, it.name)
                                        }
                                        targetRam?.let { GhostCryptoVault.shredRamShot(it) }
                                    }
                                    cleanupPreviewMedia()
                                    selectedFile = null
                                    selectedRamId = null
                                    statusMessage = "ФАЙЛ УНИЧТОЖЕН"
                                    refreshFiles()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberRed)
                        ) { Text("СТЕРЕТЬ", color = Color.White) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingSingleShred = false }) { Text("ОТМЕНА", color = CyberMuted) }
                    },
                    containerColor = CyberSurface
                )
            }

            if (showWipeConfirm) {
                AlertDialog(
                    onDismissRequest = { if (!isWiping) showWipeConfirm = false },
                    title = { Text("УНИЧТОЖИТЬ ВСЕ КЛЮЧИ И СХРОН", color = CyberRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
                    text = { Text("Отзывает ключи TEE KeyStore, затирает монолит и файлы во всех контурах.", color = Color.White, fontSize = 12.sp) },
                    confirmButton = {
                        Button(
                            enabled = !isWiping,
                            onClick = {
                                isWiping = true
                                scope.launch {
                                    try {
                                        val count = withContext(Dispatchers.IO) {
                                            val c = GhostCryptoVault.cryptoShred(context)
                                            MonoVaultEngine.cryptoShredMonolith(context)
                                            c
                                        }
                                        cleanupPreviewMedia()
                                        selectedFile = null
                                        selectedRamId = null
                                        selectedMonoId = null
                                        showWipeConfirm = false
                                        statusMessage = "УНИЧТОЖЕНО $count ЭЛЕМЕНТОВ И ВСЕ КЛЮЧИ"
                                        refreshFiles()
                                    } finally {
                                        isWiping = false
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberRed)
                        ) { Text(if (isWiping) "ЗАТИРАНИЕ..." else "ДА, УНИЧТОЖИТЬ", color = Color.White) }
                    },
                    dismissButton = {
                        TextButton(enabled = !isWiping, onClick = { showWipeConfirm = false }) {
                            Text("ОТМЕНА", color = CyberMuted)
                        }
                    },
                    containerColor = CyberSurface
                )
            }

            if (showPrivacyEditor && (decryptedBitmap != null || decryptedVideoFile != null)) {
                PrivacyEditorDialog(
                    sourceBitmap = decryptedBitmap,
                    sourceVideoFile = voicePreviewFile ?: decryptedVideoFile,
                    onDismiss = { showPrivacyEditor = false },
                    onSavedToVault = { msg ->
                        showPrivacyEditor = false
                        statusMessage = msg
                        refreshFiles()
                    }
                )
            }

            if (showPrivacyEditorStandalone) {
                PrivacyEditorDialog(
                    sourceBitmap = null,
                    sourceVideoFile = null,
                    onDismiss = { showPrivacyEditorStandalone = false },
                    onSavedToVault = { msg ->
                        showPrivacyEditorStandalone = false
                        statusMessage = msg
                        refreshFiles()
                    }
                )
            }

            if (showPhotoEditor && decryptedBitmap != null) {
                VaultPhotoEditorDialog(
                    sourceBitmap = decryptedBitmap!!,
                    onDismiss = { showPhotoEditor = false },
                    onSavedCopyToVault = { msg ->
                        showPhotoEditor = false
                        statusMessage = msg
                        refreshFiles()
                    }
                )
            }

            if (showPcbLab && decryptedBitmap != null) {
                PcbLabDialog(
                    initialBitmap = decryptedBitmap!!,
                    onSavedToVault = { msg ->
                        showPcbLab = false
                        statusMessage = msg
                        refreshFiles()
                    },
                    onDismiss = { showPcbLab = false }
                )
            }

            if (showVikaAi && (decryptedBitmap != null || decryptedVideoFile != null)) {
                VikaAiSheet(
                    initialTab = VikaSheetTab.TASKS,
                    externalBitmap = decryptedBitmap,
                    externalVideoFile = decryptedVideoFile,
                    onStatusMessage = { msg -> statusMessage = msg },
                    onDismiss = { showVikaAi = false }
                )
            }

            if (showStegoDialog && decryptedBitmap != null) {
                StegoCarrierDialog(
                    sourceBitmap = decryptedBitmap!!,
                    onSavedToVault = { msg ->
                        showStegoDialog = false
                        statusMessage = msg
                        refreshFiles()
                    },
                    onDismiss = { showStegoDialog = false }
                )
            }

            if (showSplitKeyDialog) {
                SecretSplitDialog(
                    onStatusMessage = { statusMessage = it },
                    onDismiss = { showSplitKeyDialog = false }
                )
            }

            auditDialogReport?.let { rep ->
                AlertDialog(
                    onDismissRequest = {
                        auditDialogReport = null
                        proofVerifyResult = null
                    },
                    title = {
                        Text(
                            text = if (rep.isClean) "✅ АУДИТ: 0 МЕТАДАННЫХ" else "⚠ АУДИТ: НАЙДЕНЫ ТЕГИ",
                            color = if (rep.isClean) CyberGreen else CyberRed,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    },
                    text = {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Text("Формат: ${rep.format} • Размер: ${rep.totalBytes / 1024} КБ", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            Text("Метаданные: ${rep.metadataBytes} байт", color = if (rep.metadataBytes == 0) CyberGreen else CyberRed, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Spacer(modifier = Modifier.height(6.dp))
                            rep.notes.forEach { n ->
                                Text("• $n", color = CyberCyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                            proofVerifyResult?.let { vr ->
                                Spacer(modifier = Modifier.height(8.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(CyberBlack, RoundedCornerShape(6.dp))
                                        .border(1.dp, if (vr.valid) CyberGreen else CyberAmber, RoundedCornerShape(6.dp))
                                        .padding(8.dp)
                                ) {
                                    Text(
                                        text = if (vr.valid) "🔐 PROOF ВЕРИФИЦИРОВАН (ECDSA + SHA-256)" else "⚠ ПРОВЕРКА PROOF: ${vr.detailRu}",
                                        color = if (vr.valid) CyberGreen else CyberAmber,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                    Text("SHA-256 совпал: ${if (vr.sha256Matches) "ДА" else "НЕТ"}", color = Color.LightGray, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                    Text("ECDSA подпись: ${if (vr.signatureValid) "ВАЛИДНА" else "НЕТ/KEYSTORE"}", color = Color.LightGray, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                    Text("Хэш: ${vr.actualSha256.take(24)}...", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Структура контейнера:", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            rep.segments.take(18).forEach { seg ->
                                Text("  $seg", color = Color.LightGray, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val raw = decryptedRawBytes ?: selectedVideoOrFileBytes(context, selectedFile, decryptedVideoFile)
                                            if (raw != null) {
                                                val vr = withContext(Dispatchers.Default) {
                                                    val proofJson = GhostCryptoVault.generateDetachedProofJson(raw, rep)
                                                    GhostCryptoVault.verifyDetachedProofJson(raw, proofJson)
                                                }
                                                proofVerifyResult = vr
                                            }
                                        } catch (e: Exception) {
                                            statusMessage = "Ошибка проверки proof: ${e.message}"
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("vault_verify_proof_btn")
                            ) {
                                Text("ПРОВЕРИТЬ", color = CyberCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val raw = decryptedRawBytes ?: selectedVideoOrFileBytes(context, selectedFile, decryptedVideoFile)
                                            if (raw != null) {
                                                val proofJson = withContext(Dispatchers.Default) {
                                                    GhostCryptoVault.generateDetachedProofJson(raw, rep)
                                                }
                                                val tmp = GhostCryptoVault.createEphemeralShareBytes(
                                                    context,
                                                    proofJson.toByteArray(Charsets.UTF_8),
                                                    "proof.json"
                                                )
                                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp)
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "application/json"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Отправить .proof.json"))
                                            }
                                        } catch (e: Exception) {
                                            statusMessage = "Ошибка proof: ${e.message}"
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberGreen)
                            ) {
                                Text("ЭКСПОРТ .PROOF", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            }
                        }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = {
                                    importProofLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                                },
                                modifier = Modifier.testTag("vault_import_proof_btn")
                            ) {
                                Text("📂 СВЕРКА", color = CyberAmber, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                            TextButton(onClick = {
                                auditDialogReport = null
                                proofVerifyResult = null
                            }) {
                                Text("ЗАКРЫТЬ", color = CyberMuted, fontFamily = FontFamily.Monospace)
                            }
                        }
                    },
                    containerColor = CyberSurface
                )
            }
            if (showMetaTtlDialog && selectedFile != null) {
                val targetFile = selectedFile!!
                val existingMeta = remember(targetFile.name, vaultIndexMap) {
                    vaultIndexMap[targetFile.name] ?: VaultIndexEngine.VaultItemMeta(fileName = targetFile.name)
                }
                var tagsInput by remember { mutableStateOf(existingMeta.tags.joinToString(", ")) }
                var noteInput by remember { mutableStateOf(existingMeta.note) }
                AlertDialog(
                    onDismissRequest = { showMetaTtlDialog = false },
                    title = {
                        Text(
                            "ТЕГИ, ЗАМЕТКА И TTL-ШРЕДЕР",
                            color = CyberAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = tagsInput,
                                onValueChange = { tagsInput = it },
                                label = { Text("Теги через запятую (напр. док, плата)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CyberCyan,
                                    unfocusedBorderColor = CyberBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            OutlinedTextField(
                                value = noteInput,
                                onValueChange = { noteInput = it },
                                label = { Text("Заметка", fontSize = 10.sp) },
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CyberCyan,
                                    unfocusedBorderColor = CyberBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Text("Таймер авто-уничтожения (TTL):", color = CyberMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VaultIndexEngine.TtlPreset.values().forEach { preset ->
                                    Text(
                                        text = preset.labelRu,
                                        color = CyberAmber,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(CyberBlack)
                                            .border(1.dp, CyberAmber.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                            .clickable {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        VaultIndexEngine.setTtl(
                                                            context,
                                                            GhostCryptoVault.activeProfile,
                                                            targetFile.name,
                                                            preset.durationMs
                                                        )
                                                    }
                                                    statusMessage = "⏳ TTL УСТАНОВЛЕН: ${preset.labelRu}"
                                                    refreshFiles()
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val parsed = VaultIndexEngine.parseTagsInput(tagsInput)
                                val cleanNote = noteInput
                                showMetaTtlDialog = false
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        VaultIndexEngine.setTagsAndNote(
                                            context,
                                            GhostCryptoVault.activeProfile,
                                            targetFile.name,
                                            parsed,
                                            cleanNote
                                        )
                                    }
                                    statusMessage = "🏷️ ТЕГИ И ЗАМЕТКА СОХРАНЕНЫ"
                                    refreshFiles()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberGreen)
                        ) {
                            Text("СОХРАНИТЬ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMetaTtlDialog = false }) {
                            Text("ЗАКРЫТЬ", color = CyberMuted, fontFamily = FontFamily.Monospace)
                        }
                    },
                    containerColor = CyberSurface
                )
            }

            zvbPasswordPromptMode?.let { mode ->
                val isExport = mode == "EXPORT"
                var pwdText by remember(mode) { mutableStateOf("") }
                var pwdConfirm by remember(mode) { mutableStateOf("") }
                var useZvb2Mode by remember(mode) { mutableStateOf(ZverPrefs.isZvb2Enabled(context)) }
                var recipientPkInput by remember(mode) {
                    mutableStateOf(ZverPrefs.getZvb2PeerPublicKey(context).orEmpty())
                }
                var secretKeyInput by remember(mode) { mutableStateOf("") }
                var localKeyPair by remember(mode) { mutableStateOf<PostQuantumXWing.XWingKeyPair?>(null) }

                LaunchedEffect(mode) {
                    localKeyPair = withContext(Dispatchers.IO) {
                        ZverBackupEngine.getOrCreateLocalXWingKeyPair(context)
                    }
                }

                val parsedRecipientPk: ByteArray? = remember(recipientPkInput, useZvb2Mode, isExport) {
                    if (!isExport || !useZvb2Mode || recipientPkInput.isBlank()) null
                    else runCatching { PostQuantumXWing.decodePublicKey(recipientPkInput) }.getOrNull()
                }
                val recipientInvalid = isExport && useZvb2Mode && recipientPkInput.isNotBlank() && parsedRecipientPk == null

                val parsedSecretSeed: ByteArray? = remember(secretKeyInput, isExport) {
                    if (isExport || secretKeyInput.isBlank()) null
                    else runCatching { PostQuantumXWing.decodeSecretSeed(secretKeyInput) }.getOrNull()
                }
                val secretInvalid = !isExport && secretKeyInput.isNotBlank() && parsedSecretSeed == null

                val canProceed = if (isExport) {
                    !recipientInvalid && (
                        (pwdText.length >= 4 && pwdText == pwdConfirm) ||
                            (useZvb2Mode && pwdText.isEmpty() && parsedRecipientPk != null)
                        )
                } else {
                    !secretInvalid && (
                        pwdText.length >= 4 ||
                            (pwdText.isEmpty() && (parsedSecretSeed != null || localKeyPair != null))
                        )
                }

                BackHandler { zvbPasswordPromptMode = null }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CyberBlack.copy(alpha = 0.82f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { zvbPasswordPromptMode = null },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = CyberSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isExport) CyberGreen.copy(alpha = 0.55f) else CyberCyan.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .heightIn(max = 640.dp)
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (isExport) "ЭКСПОРТ .ZVB / .ZVB2 PQ" else "ИМПОРТ .ZVB / .ZVB2 PQ",
                                color = if (isExport) CyberGreen else CyberCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (isExport) {
                                        "ZVB2 сочетает пост-квантовый X-Wing (ML-KEM-768 + X25519) и PBKDF2-SHA256 300k для переноса на Chromebook (zvb2_chromebook.py) или другой смартфон."
                                    } else {
                                        "Автоопределение ZVB1/ZVB2. При совпадении отпечатка ключ X-Wing этого телефона подставится сам; для ключей Chromebook вставь ZVER-XWING-SK1."
                                    },
                                    color = Color.White,
                                    fontSize = 11.sp
                                )

                                // Local Device X-Wing Public Key Card
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(CyberBlack, RoundedCornerShape(8.dp))
                                        .border(1.dp, CyberCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = localKeyPair?.let {
                                            "🔑 X-Wing телефона: fp=${it.fingerprintHex}"
                                        } ?: "⏳ Генерация ключа X-Wing...",
                                        color = CyberCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                    OutlinedButton(
                                        enabled = localKeyPair != null,
                                        onClick = {
                                            localKeyPair?.let { kp ->
                                                val encoded = PostQuantumXWing.encodePublicKey(kp.publicKey)
                                                SecureClipboard.copySensitive(context, "Zver X-Wing PK", encoded)
                                                statusMessage = "📋 КЛЮЧ X-Wing (fp=${kp.fingerprintHex}) СКОПИРОВАН (45с)"
                                            }
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("zvb_copy_local_pk_btn")
                                    ) {
                                        Text(
                                            text = "📋 КОПИРОВАТЬ СВОЙ ZVER-XWING-PK1",
                                            color = CyberCyan,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 9.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (isExport) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { useZvb2Mode = true },
                                            shape = RoundedCornerShape(6.dp),
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                if (useZvb2Mode) CyberGreen else CyberBorder
                                            ),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("zvb_mode_zvb2_chip")
                                        ) {
                                            Text(
                                                text = "ZVB2 PQ",
                                                color = if (useZvb2Mode) CyberGreen else CyberMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { useZvb2Mode = false },
                                            shape = RoundedCornerShape(6.dp),
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                if (!useZvb2Mode) CyberAmber else CyberBorder
                                            ),
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("zvb_mode_zvb1_chip")
                                        ) {
                                            Text(
                                                text = "ZVB1 КЛАССИКА",
                                                color = if (!useZvb2Mode) CyberAmber else CyberMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = pwdText,
                                    onValueChange = { pwdText = it },
                                    label = {
                                        Text(
                                            text = if (isExport && useZvb2Mode && parsedRecipientPk != null) {
                                                "Мастер-пароль (необязат. при X-Wing или >=4 симв.)"
                                            } else {
                                                "Мастер-пароль (мин. 4 символа)"
                                            },
                                            fontSize = 10.sp
                                        )
                                    },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("zvb_password_input"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CyberGreen,
                                        unfocusedBorderColor = CyberBorder,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    )
                                )

                                if (isExport) {
                                    OutlinedTextField(
                                        value = pwdConfirm,
                                        onValueChange = { pwdConfirm = it },
                                        label = { Text("Повтори мастер-пароль", fontSize = 10.sp) },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("zvb_password_confirm_input"),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = CyberGreen,
                                            unfocusedBorderColor = CyberBorder,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        )
                                    )
                                    if (useZvb2Mode) {
                                        OutlinedTextField(
                                            value = recipientPkInput,
                                            onValueChange = { recipientPkInput = it },
                                            label = { Text("Публичный ключ Chromebook (ZVER-XWING-PK1:...)", fontSize = 9.5.sp) },
                                            singleLine = true,
                                            isError = recipientInvalid,
                                            modifier = Modifier.fillMaxWidth().testTag("zvb_recipient_pk_input"),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = CyberCyan,
                                                unfocusedBorderColor = CyberBorder,
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White
                                            )
                                        )
                                        Text(
                                            text = when {
                                                recipientInvalid -> "⚠ Некорректный ZVER-XWING-PK1 (ожидается 1216 Б)"
                                                parsedRecipientPk != null -> "✅ X-Wing получатель fp=${PostQuantumXWing.fingerprintPkHex(parsedRecipientPk)}"
                                                else -> "ℹ Без ключа получателя будет создан ZVB2 с паролем (без PQ)"
                                            },
                                            color = if (recipientInvalid) CyberRed else if (parsedRecipientPk != null) CyberGreen else CyberMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        )
                                    }
                                } else {
                                    OutlinedTextField(
                                        value = secretKeyInput,
                                        onValueChange = { secretKeyInput = it },
                                        label = { Text("Секретный ключ Chromebook (ZVER-XWING-SK1, опц.)", fontSize = 9.5.sp) },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        isError = secretInvalid,
                                        modifier = Modifier.fillMaxWidth().testTag("zvb_secret_key_input"),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = CyberCyan,
                                            unfocusedBorderColor = CyberBorder,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        )
                                    )
                                    if (secretInvalid) {
                                        Text(
                                            text = "⚠ Некорректный ZVER-XWING-SK1 (ожидается 32 Б seed)",
                                            color = CyberRed,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { zvbPasswordPromptMode = null },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("ОТМЕНА", color = CyberMuted, fontFamily = FontFamily.Monospace)
                                }
                                Button(
                                    enabled = canProceed,
                                    onClick = {
                                        pendingZvbPassword.fill('\u0000')
                                        pendingZvbPassword = pwdText.toCharArray()
                                        pendingZvbUseV2 = useZvb2Mode
                                        pendingZvbRecipientPk?.let { Arrays.fill(it, 0.toByte()) }
                                        pendingZvbRecipientPk = parsedRecipientPk?.copyOf()
                                        pendingZvbSecretSeed?.let { Arrays.fill(it, 0.toByte()) }
                                        pendingZvbSecretSeed = parsedSecretSeed?.copyOf()

                                        if (isExport && useZvb2Mode) {
                                            ZverPrefs.setZvb2PeerPublicKey(context, recipientPkInput.takeIf { parsedRecipientPk != null })
                                        }

                                        pwdText = ""
                                        pwdConfirm = ""
                                        secretKeyInput = ""
                                        zvbPasswordPromptMode = null
                                        if (isExport) {
                                            val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                            val ext = if (useZvb2Mode) "zvb2" else "zvb"
                                            exportZvbLauncher.launch("zver_vault_${GhostCryptoVault.activeProfile.name.lowercase()}_$ts.$ext")
                                        } else {
                                            importZvbLauncher.launch(arrayOf("*/*"))
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("zvb_confirm_action_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = if (isExport) CyberGreen else CyberCyan)
                                ) {
                                    Text(if (isExport) "ВЫБРАТЬ ФАЙЛ" else "ОТКРЫТЬ .ZVB", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun selectedVideoOrFileBytes(
    context: android.content.Context,
    selectedFile: File?,
    decryptedVideoFile: File?
): ByteArray? = withContext(Dispatchers.IO) {
    try {
        when {
            decryptedVideoFile != null && decryptedVideoFile.exists() -> decryptedVideoFile.readBytes()
            selectedFile != null -> GhostCryptoVault.decryptToRamAuthorized(context, selectedFile)
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun PinDotsRow(count: Int, max: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(max) { idx ->
            val filled = idx < count
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (filled) CyberGreen else CyberBorder)
                    .border(1.dp, if (filled) CyberGreen else CyberMuted, RoundedCornerShape(6.dp))
            )
        }
    }
}

@Composable
private fun SecureKeypad(
    scrambleDigits: Boolean,
    enabled: Boolean = true,
    onKeyPressed: (Char) -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit
) {
    val digits = remember(scrambleDigits) {
        val list = ('0'..'9').toMutableList()
        if (scrambleDigits) list.shuffle() else listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0').also {
            list.clear()
            list.addAll(it)
        }
        list
    }
    val layout = listOf(
        listOf(digits[0], digits[1], digits[2]),
        listOf(digits[3], digits[4], digits[5]),
        listOf(digits[6], digits[7], digits[8]),
        listOf('C', digits[9], 'V')
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in layout) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                for (key in row) {
                    Button(
                        onClick = {
                            if (!enabled) return@Button
                            when (key) {
                                'C' -> onClear()
                                'V' -> onConfirm()
                                else -> onKeyPressed(key)
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier.size(62.dp, 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberBorder.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = if (key == 'C') "СБР" else if (key == 'V') "ОК" else key.toString(),
                            color = if (key == 'V') CyberGreen else if (key == 'C') CyberRed else Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
