package com.example.ui

import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.crypto.BaitGalleryGenerator
import com.example.crypto.GhostCryptoVault
import com.example.crypto.StorageBudget
import com.example.crypto.ZverBackupEngine
import com.example.sandbox.MediaQuarantineCoordinator
import com.example.security.ZverPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Arrays

@Composable
fun GhostVaultDialog(
    forceSetupFlow: Boolean = false,
    initialUnlockedProfile: GhostCryptoVault.VaultProfile? = null,
    onDismiss: () -> Unit,
    onVaultUpdated: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(forceSetupFlow, initialUnlockedProfile) {
        val initialTab = if (ZverPrefs.isRamOnlyMode(context) && GhostCryptoVault.listRamShots().isNotEmpty()) {
            VaultTab.RAM
        } else {
            VaultTab.DISK
        }
        GhostVaultUiState(
            forceSetupFlow = forceSetupFlow,
            initialUnlockedProfile = initialUnlockedProfile,
            initialActiveTab = initialTab
        ).apply {
            ramShots = GhostCryptoVault.listRamShots()
            freeSpaceBadge = StorageBudget.formatFreeSpaceBadge(context)
            pendingZvbUseV2 = ZverPrefs.isZvb2Enabled(context)
        }
    }
    val scrambleEnabled = remember { ZverPrefs.isPinScrambleEnabled(context) }

    val triggerRefresh = {
        state.refreshFiles(context = context, scope = scope, onVaultUpdated = onVaultUpdated)
    }

    LaunchedEffect(forceSetupFlow) {
        val configured = withContext(Dispatchers.IO) {
            GhostCryptoVault.isConfigured(context)
        }
        state.inSetupFlow = forceSetupFlow || (!configured && initialUnlockedProfile == null)
        state.isConfigLoaded = true
    }

    LaunchedEffect(state.isConfigLoaded, state.unlockedProfile, state.inSetupFlow) {
        if (!state.isConfigLoaded) return@LaunchedEffect
        while (state.unlockedProfile == null && !state.inSetupFlow) {
            val until = ZverPrefs.getLockoutUntilMs(context)
            val rem = ((until - System.currentTimeMillis()) / 1000L).toInt()
            state.lockoutRemainingSec = maxOf(0, rem)
            delay(500)
        }
    }

    LaunchedEffect(state.unlockedProfile) {
        if (state.unlockedProfile != null) {
            triggerRefresh()
        }
    }

    val exportZvbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val pwd = state.pendingZvbPassword.clone()
        state.pendingZvbPassword.fill('\u0000')
        state.pendingZvbPassword = charArrayOf()
        val useV2 = state.pendingZvbUseV2
        val recipientPk = state.pendingZvbRecipientPk?.copyOf()
        state.pendingZvbRecipientPk?.let { Arrays.fill(it, 0.toByte()) }
        state.pendingZvbRecipientPk = null

        if (uri == null || (pwd.isEmpty() && (!useV2 || recipientPk == null))) {
            pwd.fill('\u0000')
            recipientPk?.let { Arrays.fill(it, 0.toByte()) }
            return@rememberLauncherForActivityResult
        }
        state.isZvbBusy = true
        state.statusMessage = if (recipientPk != null) {
            "⏳ ЭКСПОРТ .ZVB2 (X-Wing + AES-GCM)..."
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
                val pqTag = if (res.postQuantum) " [X-Wing ${res.recipientFpHex.orEmpty()}]" else ""
                state.statusMessage = "✅ ЭКСПОРТ ${res.format}$pqTag: ${res.fileCount} ФАЙЛ(ОВ) (${res.archiveBytes / 1024} КБ)"
            } catch (e: Exception) {
                pwd.fill('\u0000')
                state.statusMessage = "ОШИБКА ЭКСПОРТА .ZVB: ${e.message}"
            } finally {
                recipientPk?.let { Arrays.fill(it, 0.toByte()) }
                state.isZvbBusy = false
            }
        }
    }

    val importZvbLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val pwd = state.pendingZvbPassword.clone()
        state.pendingZvbPassword.fill('\u0000')
        state.pendingZvbPassword = charArrayOf()
        val skSeed = state.pendingZvbSecretSeed?.copyOf()
        state.pendingZvbSecretSeed?.let { Arrays.fill(it, 0.toByte()) }
        state.pendingZvbSecretSeed = null

        if (uri == null) {
            pwd.fill('\u0000')
            skSeed?.let { Arrays.fill(it, 0.toByte()) }
            return@rememberLauncherForActivityResult
        }
        state.isZvbBusy = true
        state.statusMessage = "⏳ ИМПОРТ .ZVB / .ZVB2 АРХИВА..."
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
                val pqBadge = if (res.postQuantum) " [X-Wing]" else ""
                val skippedNote = if (res.skippedExpiredCount > 0) ", просрочено: ${res.skippedExpiredCount}" else ""
                state.statusMessage = "✅ ИМПОРТ ${res.format}$pqBadge: ${res.importedFilesCount} ФАЙЛ(ОВ)$skippedNote"
                triggerRefresh()
            } catch (e: Exception) {
                pwd.fill('\u0000')
                state.statusMessage = "ОШИБКА ИМПОРТА .ZVB: ${e.message}"
            } finally {
                skSeed?.let { Arrays.fill(it, 0.toByte()) }
                state.isZvbBusy = false
            }
        }
    }

    val quarantineMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        state.isImportingQuarantine = true
        state.statusMessage = "🛡️ 2-СЛОЙНЫЙ КАРАНТИН..."
        scope.launch {
            try {
                val targetProf = state.unlockedProfile ?: GhostCryptoVault.activeProfile
                val result = withContext(Dispatchers.IO) {
                    MediaQuarantineCoordinator.importUriThroughTwoLayerQuarantine(
                        context = context,
                        uri = uri,
                        targetProfile = targetProf
                    )
                }
                if (result.admitted) {
                    state.statusMessage = "✅ КАРАНТИН OK: ${result.layer2NoteRu}"
                    triggerRefresh()
                } else {
                    state.statusMessage = "⛔ ОТКЛОНЕНО КАРАНТИНОМ: ${result.layer2NoteRu}"
                }
            } catch (e: Exception) {
                state.statusMessage = "⛔ СБОЙ КАРАНТИНА: ${e.message}"
            } finally {
                state.isImportingQuarantine = false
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
                val raw = state.decryptedRawBytes ?: selectedVideoOrFileBytes(context, state.selectedFile, state.decryptedVideoFile)
                if (raw == null) {
                    state.statusMessage = "Нет открытого файла для сверки"
                    return@launch
                }
                val vr = withContext(Dispatchers.Default) {
                    GhostCryptoVault.verifyDetachedProofJson(raw, proofJson)
                }
                state.proofVerifyResult = vr
                state.statusMessage = if (vr.valid) "✅ ВНЕШНЯЯ ПОДПИСЬ СОВПАЛА" else "⚠ ПОДПИСЬ НЕ СОВПАЛА"
            } catch (e: Exception) {
                state.statusMessage = "Ошибка чтения подписи: ${e.message}"
            }
        }
    }

    Dialog(
        onDismissRequest = {
            state.cleanupPreviewMedia()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = !state.isPinBusy && !state.isWiping) {
            if (state.isViewingItem) {
                state.clearSelectionAndPreview()
            } else {
                state.cleanupPreviewMedia()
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
                .background(VaultTheme.Black.copy(alpha = 0.97f))
                .zverDialogSafeBarsPadding()
                .padding(14.dp)
        ) {
            if (!state.isConfigLoaded) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = VaultTheme.Green, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "ОТКРЫТИЕ СХРОНА...",
                        color = VaultTheme.Muted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            } else if (state.inSetupFlow) {
                GhostVaultSetupCard(context = context, scope = scope, state = state)
            } else if (state.unlockedProfile == null) {
                GhostVaultUnlockCard(
                    context = context,
                    scope = scope,
                    state = state,
                    scrambleEnabled = scrambleEnabled,
                    onDismiss = onDismiss
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, VaultTheme.Green.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LockOpen, contentDescription = "Сейф открыт", tint = VaultTheme.Green, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.unlockedProfile == GhostCryptoVault.VaultProfile.MAIN) "СХРОН: БОЕВОЙ" else "СХРОН: ПРИКРЫТИЕ",
                                color = VaultTheme.Green,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!state.isViewingItem) {
                                TextButton(
                                    onClick = { state.showPrivacyEditorStandalone = true },
                                    modifier = Modifier.testTag("vault_open_obscura_picker")
                                ) {
                                    Text("🎭 МАСКА", color = VaultTheme.Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                            if (state.unlockedProfile == GhostCryptoVault.VaultProfile.DECOY && !state.isViewingItem) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            val res = withContext(Dispatchers.Default) {
                                                BaitGalleryGenerator.seedDecoyBaitGallery(context)
                                            }
                                            state.statusMessage = "🎭 ДОБАВЛЕНО ПРИМАНОК: ${res.createdCount}"
                                            triggerRefresh()
                                        }
                                    },
                                    modifier = Modifier.testTag("vault_seed_decoy_bait_btn")
                                ) {
                                    Text("🎭 ПРИМАНКИ", color = VaultTheme.Amber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                }
                            }
                            IconButton(
                                onClick = {
                                    state.cleanupPreviewMedia()
                                    onDismiss()
                                },
                                modifier = Modifier.size(48.dp).testTag("vault_close_btn")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = VaultTheme.Muted)
                            }
                        }
                    }

                    if (!state.isViewingItem) {
                        VaultContourTabsRow(state = state)
                    }

                    state.statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            color = VaultTheme.Green,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    HorizontalDivider(color = VaultTheme.Border, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(8.dp))

                    if (state.isViewingItem) {
                        GhostVaultViewerPanel(
                            context = context,
                            scope = scope,
                            state = state,
                            onRefreshFiles = triggerRefresh
                        )
                    } else {
                        when (state.activeTab) {
                            VaultTab.MONOLITH -> VaultMonolithTabContent(
                                context = context,
                                scope = scope,
                                state = state,
                                onRefreshFiles = triggerRefresh
                            )
                            VaultTab.RAM -> VaultRamTabContent(
                                context = context,
                                scope = scope,
                                state = state,
                                onRefreshFiles = triggerRefresh
                            )
                            VaultTab.DISK -> VaultDiskTabContent(
                                context = context,
                                scope = scope,
                                state = state,
                                onRefreshFiles = triggerRefresh,
                                onLaunchQuarantinePicker = {
                                    quarantineMediaPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            GhostVaultExtraDialogs(
                context = context,
                scope = scope,
                state = state,
                onRefreshFiles = triggerRefresh,
                onLaunchExportZvb = { suggested -> exportZvbLauncher.launch(suggested) },
                onLaunchImportZvb = { importZvbLauncher.launch(arrayOf("*/*")) },
                onLaunchImportProof = { importProofLauncher.launch(arrayOf("application/json", "text/*", "*/*")) }
            )
        }
    }
}
