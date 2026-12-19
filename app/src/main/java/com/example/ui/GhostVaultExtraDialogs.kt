package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.PostQuantumXWing
import com.example.crypto.VaultCleanExporter
import com.example.crypto.VaultIndexEngine
import com.example.crypto.ZverBackupEngine
import com.example.security.SecureClipboard
import com.example.security.ZverPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale

@Composable
internal fun GhostVaultExtraDialogs(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit,
    onLaunchExportZvb: (String) -> Unit,
    onLaunchImportZvb: () -> Unit,
    onLaunchImportProof: () -> Unit
) {
    state.vaultDiagReportText?.let { diagText ->
        AlertDialog(
            onDismissRequest = { state.vaultDiagReportText = null },
            title = {
                Text(
                    "ПРОВЕРКА КЛЮЧЕЙ СЕЙФА",
                    color = VaultTheme.Cyan,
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
                    SecureClipboard.copySensitive(context, "Zver Vault Diag", diagText)
                    state.statusMessage = "ОТЧЁТ ПРОВЕРКИ СКОПИРОВАН (45с)"
                    state.vaultDiagReportText = null
                }) {
                    Text("КОПИРОВАТЬ", color = VaultTheme.Green, fontFamily = FontFamily.Monospace)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.vaultDiagReportText = null }) {
                    Text("ЗАКРЫТЬ", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace)
                }
            },
            containerColor = VaultTheme.Surface
        )
    }

    if (state.pendingGalleryExportConfirm) {
        BackHandler { state.pendingGalleryExportConfirm = false }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(VaultTheme.Black.copy(alpha = 0.82f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { state.pendingGalleryExportConfirm = false },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = VaultTheme.Surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, VaultTheme.Amber.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .widthIn(max = 460.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "ВЫГРУЗИТЬ В ОТКРЫТУЮ ГАЛЕРЕЮ?",
                        color = VaultTheme.Amber,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        "Чистая копия (0 EXIF) появится в папке ZverClean, и её сразу увидит Fossify / системная галерея.\n\nЗашифрованный оригинал останется в Сейфе. В любой момент нажми «СКРЫТЬ» — копия исчезнет из галереи.",
                        color = Color.White,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { state.pendingGalleryExportConfirm = false },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vault_cancel_gallery_export_btn")
                        ) {
                            Text("ОТМЕНА", color = VaultTheme.Muted, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                state.pendingGalleryExportConfirm = false
                                val isQuarantined = (state.selectedFile != null && GhostCryptoVault.isQuarantinedVideoFile(state.selectedFile!!)) ||
                                    (state.selectedRamId != null && state.ramShots.firstOrNull { it.id == state.selectedRamId }?.isUncleanQuarantine == true)
                                if (isQuarantined) {
                                    state.statusMessage = "⛔ ЭКСПОРТ ЗАПРЕЩЁН: ФАЙЛ В КАРАНТИНЕ (НЕ ОЧИЩЕН ОТ МЕТАДАННЫХ)"
                                    return@Button
                                }
                                val vaultKey = state.currentGalleryMirrorKey()
                                if (vaultKey == null) {
                                    state.statusMessage = "ОШИБКА: ФАЙЛ НЕ ВЫБРАН"
                                    return@Button
                                }
                                scope.launch {
                                    try {
                                        val isVideo = state.selectedFile?.let { GhostCryptoVault.isVideoFile(it) }
                                            ?: (state.selectedRamId?.let { id -> state.ramShots.firstOrNull { it.id == id }?.isVideo } ?: false)
                                        val exported = withContext(Dispatchers.IO) {
                                            val rawBytes = when {
                                                state.selectedFile != null -> GhostCryptoVault.decryptToRamAuthorized(context, state.selectedFile!!)
                                                state.selectedMonoId != null -> state.decryptedRawBytes?.clone()
                                                    ?: throw IllegalStateException("Блок монолита не расшифрован")
                                                else -> GhostCryptoVault.getRamShotBytes(state.selectedRamId!!)
                                                    ?: throw IllegalStateException("Кадр не найден в ОЗУ")
                                            }
                                            try {
                                                VaultCleanExporter.publishToGalleryReversible(
                                                    context = context,
                                                    vaultKey = vaultKey,
                                                    plainBytes = rawBytes,
                                                    isVideo = isVideo
                                                )
                                            } finally {
                                                Arrays.fill(rawBytes, 0.toByte())
                                            }
                                        }
                                        state.refreshGalleryMirrors(context)
                                        state.statusMessage = "👁 В ГАЛЕРЕЕ / FOSSIFY (0 МЕТОК): ${exported.displayName}"
                                    } catch (e: Exception) {
                                        state.statusMessage = "ОШИБКА ЭКСПОРТА В ГАЛЕРЕЮ: ${e.message}"
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vault_confirm_gallery_export_btn")
                        ) {
                            Text("ПОКАЗАТЬ", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (state.pendingSingleShred) {
        AlertDialog(
            onDismissRequest = { state.pendingSingleShred = false },
            title = { Text("УНИЧТОЖИТЬ ФАЙЛ?", color = VaultTheme.Red, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = { Text("Файл будет затёрт случайным шумом и удалён без возможности восстановления.", color = Color.White, fontSize = 12.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        val targetF = state.selectedFile
                        val targetRam = state.selectedRamId
                        state.pendingSingleShred = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                targetF?.let {
                                    GhostCryptoVault.shredFile(it)
                                    VaultIndexEngine.removeMeta(context, GhostCryptoVault.activeProfile, it.name)
                                }
                                targetRam?.let { GhostCryptoVault.shredRamShot(it) }
                            }
                            state.clearSelectionAndPreview()
                            state.statusMessage = "ФАЙЛ УНИЧТОЖЕН"
                            onRefreshFiles()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Red)
                ) { Text("СТЕРЕТЬ", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { state.pendingSingleShred = false }) { Text("ОТМЕНА", color = VaultTheme.Muted) }
            },
            containerColor = VaultTheme.Surface
        )
    }

    if (state.showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { if (!state.isWiping) state.showWipeConfirm = false },
            title = { Text("УНИЧТОЖИТЬ ВСЕ КЛЮЧИ И СХРОН", color = VaultTheme.Red, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = { Text("Отзывает ключи защиты, затирает монолит и файлы во всех контурах.", color = Color.White, fontSize = 12.sp) },
            confirmButton = {
                Button(
                    enabled = !state.isWiping,
                    onClick = {
                        state.isWiping = true
                        scope.launch {
                            try {
                                val count = withContext(Dispatchers.IO) {
                                    val c = GhostCryptoVault.cryptoShred(context)
                                    MonoVaultEngine.cryptoShredMonolith(context)
                                    c
                                }
                                state.clearSelectionAndPreview()
                                state.showWipeConfirm = false
                                state.statusMessage = "УНИЧТОЖЕНО $count ЭЛЕМЕНТОВ И ВСЕ КЛЮЧИ"
                                onRefreshFiles()
                            } finally {
                                state.isWiping = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Red)
                ) { Text(if (state.isWiping) "ЗАТИРАНИЕ..." else "ДА, УНИЧТОЖИТЬ", color = Color.White) }
            },
            dismissButton = {
                TextButton(enabled = !state.isWiping, onClick = { state.showWipeConfirm = false }) {
                    Text("ОТМЕНА", color = VaultTheme.Muted)
                }
            },
            containerColor = VaultTheme.Surface
        )
    }

    if (state.showPrivacyEditor && (state.decryptedBitmap != null || state.decryptedVideoFile != null)) {
        PrivacyEditorDialog(
            sourceBitmap = state.decryptedBitmap,
            sourceVideoFile = state.voicePreviewFile ?: state.decryptedVideoFile,
            onDismiss = { state.showPrivacyEditor = false },
            onSavedToVault = { msg ->
                state.showPrivacyEditor = false
                state.statusMessage = msg
                onRefreshFiles()
            }
        )
    }

    if (state.showPrivacyEditorStandalone) {
        PrivacyEditorDialog(
            sourceBitmap = null,
            sourceVideoFile = null,
            onDismiss = { state.showPrivacyEditorStandalone = false },
            onSavedToVault = { msg ->
                state.showPrivacyEditorStandalone = false
                state.statusMessage = msg
                onRefreshFiles()
            }
        )
    }

    if (state.showPhotoEditor && state.decryptedBitmap != null) {
        VaultPhotoEditorDialog(
            sourceBitmap = state.decryptedBitmap!!,
            onDismiss = { state.showPhotoEditor = false },
            onSavedCopyToVault = { msg ->
                state.showPhotoEditor = false
                state.statusMessage = msg
                onRefreshFiles()
            }
        )
    }

    if (state.showPcbLab && state.decryptedBitmap != null) {
        PcbLabDialog(
            initialBitmap = state.decryptedBitmap!!,
            onSavedToVault = { msg ->
                state.showPcbLab = false
                state.statusMessage = msg
                onRefreshFiles()
            },
            onDismiss = { state.showPcbLab = false }
        )
    }

    if (state.showVikaAi && (state.decryptedBitmap != null || state.decryptedVideoFile != null)) {
        VikaAiSheet(
            initialTab = VikaSheetTab.TASKS,
            externalBitmap = state.decryptedBitmap,
            externalVideoFile = state.decryptedVideoFile,
            onStatusMessage = { msg -> state.statusMessage = msg },
            onDismiss = { state.showVikaAi = false }
        )
    }

    if (state.showStegoDialog && state.decryptedBitmap != null) {
        StegoCarrierDialog(
            sourceBitmap = state.decryptedBitmap!!,
            onSavedToVault = { msg ->
                state.showStegoDialog = false
                state.statusMessage = msg
                onRefreshFiles()
            },
            onDismiss = { state.showStegoDialog = false }
        )
    }

    if (state.showSplitKeyDialog) {
        SecretSplitDialog(
            onStatusMessage = { state.statusMessage = it },
            onDismiss = { state.showSplitKeyDialog = false }
        )
    }

    state.auditDialogReport?.let { rep ->
        AlertDialog(
            onDismissRequest = {
                state.auditDialogReport = null
                state.proofVerifyResult = null
            },
            title = {
                Text(
                    text = if (rep.isClean) "✅ ПРОВЕРКА: 0 СКРЫТЫХ МЕТОК" else "⚠ НАЙДЕНЫ СКРЫТЫЕ МЕТКИ",
                    color = if (rep.isClean) VaultTheme.Green else VaultTheme.Red,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Формат: ${rep.format} • Размер: ${rep.totalBytes / 1024} КБ", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    Text("Скрытые метки: ${rep.metadataBytes} байт", color = if (rep.metadataBytes == 0) VaultTheme.Green else VaultTheme.Red, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    rep.notes.forEach { n ->
                        Text("• $n", color = VaultTheme.Cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                    state.proofVerifyResult?.let { vr ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(VaultTheme.Black, RoundedCornerShape(6.dp))
                                .border(1.dp, if (vr.valid) VaultTheme.Green else VaultTheme.Amber, RoundedCornerShape(6.dp))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = if (vr.valid) "🔐 ПОДПИСЬ ПОДТВЕРЖДЕНА (ECDSA + SHA-256)" else "⚠ ПРОВЕРКА ПОДПИСИ: ${vr.detailRu}",
                                color = if (vr.valid) VaultTheme.Green else VaultTheme.Amber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                            Text("Контрольная сумма совпала: ${if (vr.sha256Matches) "ДА" else "НЕТ"}", color = Color.LightGray, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                            Text("Цифровая подпись: ${if (vr.signatureValid) "ВАЛИДНА" else "НЕТ"}", color = Color.LightGray, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                            Text("Отпечаток: ${vr.actualSha256.take(24)}...", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Структура файла:", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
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
                                    val raw = state.decryptedRawBytes ?: selectedVideoOrFileBytes(context, state.selectedFile, state.decryptedVideoFile)
                                    if (raw != null) {
                                        val vr = withContext(Dispatchers.Default) {
                                            val proofJson = GhostCryptoVault.generateDetachedProofJson(raw, rep)
                                            GhostCryptoVault.verifyDetachedProofJson(raw, proofJson)
                                        }
                                        state.proofVerifyResult = vr
                                    }
                                } catch (e: Exception) {
                                    state.statusMessage = "Ошибка проверки подписи: ${e.message}"
                                }
                            }
                        },
                        modifier = Modifier.testTag("vault_verify_proof_btn")
                    ) {
                        Text("ПРОВЕРИТЬ", color = VaultTheme.Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val raw = state.decryptedRawBytes ?: selectedVideoOrFileBytes(context, state.selectedFile, state.decryptedVideoFile)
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
                                    state.statusMessage = "Ошибка подписи: ${e.message}"
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Green)
                    ) {
                        Text("ЭКСПОРТ .PROOF", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onLaunchImportProof,
                        modifier = Modifier.testTag("vault_import_proof_btn")
                    ) {
                        Text("📂 СВЕРКА", color = VaultTheme.Amber, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                    TextButton(onClick = {
                        state.auditDialogReport = null
                        state.proofVerifyResult = null
                    }) {
                        Text("ЗАКРЫТЬ", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace)
                    }
                }
            },
            containerColor = VaultTheme.Surface
        )
    }

    if (state.showMetaTtlDialog && state.selectedFile != null) {
        val targetFile = state.selectedFile!!
        val existingMeta = remember(targetFile.name, state.vaultIndexMap) {
            state.vaultIndexMap[targetFile.name] ?: VaultIndexEngine.VaultItemMeta(fileName = targetFile.name)
        }
        var tagsInput by remember { mutableStateOf(existingMeta.tags.joinToString(", ")) }
        var noteInput by remember { mutableStateOf(existingMeta.note) }
        AlertDialog(
            onDismissRequest = { state.showMetaTtlDialog = false },
            title = {
                Text(
                    "ТЕГИ, ЗАМЕТКА И ТАЙМЕР УДАЛЕНИЯ",
                    color = VaultTheme.Amber,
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
                            focusedBorderColor = VaultTheme.Cyan,
                            unfocusedBorderColor = VaultTheme.Border,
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
                            focusedBorderColor = VaultTheme.Cyan,
                            unfocusedBorderColor = VaultTheme.Border,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Text("Авто-удаление файла через время:", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultIndexEngine.TtlPreset.values().forEach { preset ->
                            Text(
                                text = preset.labelRu,
                                color = VaultTheme.Amber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(VaultTheme.Black)
                                    .border(1.dp, VaultTheme.Amber.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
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
                                            state.statusMessage = "⏳ ТАЙМЕР УСТАНОВЛЕН: ${preset.labelRu}"
                                            onRefreshFiles()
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
                        state.showMetaTtlDialog = false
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
                            state.statusMessage = "🏷️ ТЕГИ И ЗАМЕТКА СОХРАНЕНЫ"
                            onRefreshFiles()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Green)
                ) {
                    Text("СОХРАНИТЬ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.showMetaTtlDialog = false }) {
                    Text("ЗАКРЫТЬ", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace)
                }
            },
            containerColor = VaultTheme.Surface
        )
    }

    state.zvbPasswordPromptMode?.let { mode ->
        ZvbBackupOverlay(
            context = context,
            mode = mode,
            state = state,
            onLaunchExportZvb = onLaunchExportZvb,
            onLaunchImportZvb = onLaunchImportZvb
        )
    }
}

@Composable
private fun ZvbBackupOverlay(
    context: Context,
    mode: String,
    state: GhostVaultUiState,
    onLaunchExportZvb: (String) -> Unit,
    onLaunchImportZvb: () -> Unit
) {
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

    BackHandler { state.zvbPasswordPromptMode = null }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VaultTheme.Black.copy(alpha = 0.82f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { state.zvbPasswordPromptMode = null },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = VaultTheme.Surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                1.dp,
                if (isExport) VaultTheme.Green.copy(alpha = 0.55f) else VaultTheme.Cyan.copy(alpha = 0.55f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .heightIn(max = 640.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isExport) "ЭКСПОРТ АРХИВА .ZVB / .ZVB2" else "ИМПОРТ АРХИВА .ZVB / .ZVB2",
                    color = if (isExport) VaultTheme.Green else VaultTheme.Cyan,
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
                            "ZVB2 сочетает усиленную защиту X-Wing и пароль для безопасного переноса на ноутбук (zvb2_chromebook.py) или другой телефон."
                        } else {
                            "Формат определится автоматически. Если архив зашифрован на этот телефон, ключ подставится сам; для ключей с ноутбука вставь ZVER-XWING-SK1."
                        },
                        color = Color.White,
                        fontSize = 11.sp
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(VaultTheme.Black, RoundedCornerShape(8.dp))
                            .border(1.dp, VaultTheme.Cyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = localKeyPair?.let {
                                "🔑 Ключ X-Wing телефона: ${it.fingerprintHex}"
                            } ?: "⏳ Генерация ключа X-Wing...",
                            color = VaultTheme.Cyan,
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
                                    state.statusMessage = "📋 КЛЮЧ X-Wing (${kp.fingerprintHex}) СКОПИРОВАН (45с)"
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
                                text = "📋 КОПИРОВАТЬ СВОЙ КЛЮЧ X-WING",
                                color = VaultTheme.Cyan,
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
                                border = BorderStroke(1.dp, if (useZvb2Mode) VaultTheme.Green else VaultTheme.Border),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("zvb_mode_zvb2_chip")
                            ) {
                                Text(
                                    text = "ZVB2 PQ",
                                    color = if (useZvb2Mode) VaultTheme.Green else VaultTheme.Muted,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                            OutlinedButton(
                                onClick = { useZvb2Mode = false },
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, if (!useZvb2Mode) VaultTheme.Amber else VaultTheme.Border),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("zvb_mode_zvb1_chip")
                            ) {
                                Text(
                                    text = "ZVB1 КЛАССИКА",
                                    color = if (!useZvb2Mode) VaultTheme.Amber else VaultTheme.Muted,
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
                                    "Пароль (необязат. при X-Wing или >=4 симв.)"
                                } else {
                                    "Пароль архива (мин. 4 символа)"
                                },
                                fontSize = 10.sp
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("zvb_password_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = VaultTheme.Green,
                            unfocusedBorderColor = VaultTheme.Border,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    if (isExport) {
                        OutlinedTextField(
                            value = pwdConfirm,
                            onValueChange = { pwdConfirm = it },
                            label = { Text("Повтори пароль", fontSize = 10.sp) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("zvb_password_confirm_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VaultTheme.Green,
                                unfocusedBorderColor = VaultTheme.Border,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        if (useZvb2Mode) {
                            OutlinedTextField(
                                value = recipientPkInput,
                                onValueChange = { recipientPkInput = it },
                                label = { Text("Публичный ключ получателя (ZVER-XWING-PK1:...)", fontSize = 9.5.sp) },
                                singleLine = true,
                                isError = recipientInvalid,
                                modifier = Modifier.fillMaxWidth().testTag("zvb_recipient_pk_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = VaultTheme.Cyan,
                                    unfocusedBorderColor = VaultTheme.Border,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Text(
                                text = when {
                                    recipientInvalid -> "⚠ Некорректный ZVER-XWING-PK1 (ожидается 1216 Б)"
                                    parsedRecipientPk != null -> "✅ Ключ получателя fp=${PostQuantumXWing.fingerprintPkHex(parsedRecipientPk)}"
                                    else -> "ℹ Без ключа получателя создастся ZVB2 только с паролем"
                                },
                                color = if (recipientInvalid) VaultTheme.Red else if (parsedRecipientPk != null) VaultTheme.Green else VaultTheme.Muted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = secretKeyInput,
                            onValueChange = { secretKeyInput = it },
                            label = { Text("Секретный ключ ноутбука (ZVER-XWING-SK1, опц.)", fontSize = 9.5.sp) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            isError = secretInvalid,
                            modifier = Modifier.fillMaxWidth().testTag("zvb_secret_key_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VaultTheme.Cyan,
                                unfocusedBorderColor = VaultTheme.Border,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        if (secretInvalid) {
                            Text(
                                text = "⚠ Некорректный ZVER-XWING-SK1 (ожидается 32 Б seed)",
                                color = VaultTheme.Red,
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
                        onClick = { state.zvbPasswordPromptMode = null },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("ОТМЕНА", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace)
                    }
                    Button(
                        enabled = canProceed,
                        onClick = {
                            state.pendingZvbPassword.fill('\u0000')
                            state.pendingZvbPassword = pwdText.toCharArray()
                            state.pendingZvbUseV2 = useZvb2Mode
                            state.pendingZvbRecipientPk?.let { Arrays.fill(it, 0.toByte()) }
                            state.pendingZvbRecipientPk = parsedRecipientPk?.copyOf()
                            state.pendingZvbSecretSeed?.let { Arrays.fill(it, 0.toByte()) }
                            state.pendingZvbSecretSeed = parsedSecretSeed?.copyOf()

                            if (isExport && useZvb2Mode) {
                                ZverPrefs.setZvb2PeerPublicKey(context, recipientPkInput.takeIf { parsedRecipientPk != null })
                            }

                            pwdText = ""
                            pwdConfirm = ""
                            secretKeyInput = ""
                            state.zvbPasswordPromptMode = null
                            if (isExport) {
                                val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                val ext = if (useZvb2Mode) "zvb2" else "zvb"
                                onLaunchExportZvb("zver_vault_${GhostCryptoVault.activeProfile.name.lowercase()}_$ts.$ext")
                            } else {
                                onLaunchImportZvb()
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("zvb_confirm_action_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = if (isExport) VaultTheme.Green else VaultTheme.Cyan)
                    ) {
                        Text(if (isExport) "ВЫБРАТЬ ФАЙЛ" else "ОТКРЫТЬ .ZVB", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
