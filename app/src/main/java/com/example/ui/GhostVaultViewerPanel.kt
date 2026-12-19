package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.audio.OfflineVoiceChanger
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import com.example.crypto.GhostCryptoVault
import com.example.crypto.VaultCleanExporter
import com.example.crypto.VaultIndexEngine
import com.example.security.ZverPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Arrays

@Composable
internal fun ColumnScope.GhostVaultViewerPanel(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VaultViewerToolbar(context = context, scope = scope, state = state, onRefreshFiles = onRefreshFiles)
        Spacer(modifier = Modifier.height(6.dp))

        if (state.isDecrypting) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = VaultTheme.Green, strokeWidth = 2.dp)
            }
        } else if (state.decryptedVideoFile != null || state.streamingVideoDataSource != null) {
            VaultVideoViewerContent(context = context, scope = scope, state = state, onRefreshFiles = onRefreshFiles)
        } else if (state.decryptedBitmap != null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, VaultTheme.Border, RoundedCornerShape(8.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = state.decryptedBitmap!!.asImageBitmap(),
                    contentDescription = "Расшифрованное фото",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else if (state.selectedFile != null) {
            VaultDecryptRecoveryCard(
                context = context,
                scope = scope,
                state = state,
                failedFile = state.selectedFile!!,
                onRefreshFiles = onRefreshFiles
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when {
                state.selectedRamId != null -> "ТОЛЬКО В ПАМЯТИ // 0 БАЙТ НА НАКОПИТЕЛЕ"
                state.selectedMonoId != null -> {
                    val sigStr = when (state.selectedMonoSigValid) {
                        true -> "ПОДПИСЬ ECDSA P-256: ПОДТВЕРЖДЕНА"
                        false -> "ПОДПИСЬ ECDSA: ОШИБКА!"
                        null -> "МОНОЛИТ AES-256-GCM"
                    }
                    "МОНОЛИТ // $sigStr // ЗАПИСЬ #${state.selectedMonoId}"
                }
                else -> "ЗАШИФРОВАНО (AES-256-GCM) // БЕЗ МЕТОК И ГАЛЕРЕИ"
            },
            color = if (state.selectedMonoSigValid == false) VaultTheme.Red else VaultTheme.Muted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun VaultViewerToolbar(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(VaultTheme.Surface)
                .border(1.dp, VaultTheme.Border, RoundedCornerShape(6.dp))
                .clickable { state.clearSelectionAndPreview() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = "← НАЗАД",
                color = VaultTheme.Green,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
        }

        val isSelectedDiskVideo = state.selectedFile != null && GhostCryptoVault.isVideoFile(state.selectedFile!!)
        val isSelectedQuarantinedVideo = (state.selectedFile != null && GhostCryptoVault.isQuarantinedVideoFile(state.selectedFile!!)) ||
            (state.selectedRamId != null && state.ramShots.firstOrNull { it.id == state.selectedRamId }?.isUncleanQuarantine == true)
        if (state.decryptedBitmap != null || state.decryptedVideoFile != null || isSelectedDiskVideo) {
            Button(
                onClick = {
                    if (state.decryptedBitmap == null && state.decryptedVideoFile == null && state.selectedFile != null && isSelectedDiskVideo) {
                        scope.launch {
                            state.isDecrypting = true
                            try {
                                state.decryptedVideoFile = withContext(Dispatchers.IO) {
                                    GhostCryptoVault.decryptToEphemeralFileAuthorized(context, state.selectedFile!!)
                                }
                                state.showPrivacyEditor = true
                            } catch (e: Exception) {
                                state.statusMessage = "ОШИБКА ПОДГОТОВКИ ВИДЕО: ${e.message}"
                            } finally {
                                state.isDecrypting = false
                            }
                        }
                    } else {
                        state.showPrivacyEditor = true
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Cyan.copy(alpha = 0.2f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_open_obscura")
            ) {
                Icon(Icons.Default.Face, contentDescription = "Маска", modifier = Modifier.size(14.dp), tint = VaultTheme.Cyan)
                Spacer(modifier = Modifier.width(4.dp))
                Text("МАСКА", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Cyan)
            }
        }

        if (state.decryptedBitmap != null) {
            Button(
                onClick = { state.showPhotoEditor = true },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber.copy(alpha = 0.2f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_open_editor")
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Редактор", modifier = Modifier.size(14.dp), tint = VaultTheme.Amber)
                Spacer(modifier = Modifier.width(4.dp))
                Text("РЕДАКТОР", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Amber)
            }

            Button(
                onClick = { state.showPcbLab = true },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Cyan.copy(alpha = 0.16f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_open_pcb_lab")
            ) {
                Icon(Icons.Default.Memory, contentDescription = "Плата", modifier = Modifier.size(14.dp), tint = VaultTheme.Cyan)
                Spacer(modifier = Modifier.width(4.dp))
                Text("ПЛАТА", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Cyan)
            }

            Button(
                onClick = { state.showStegoDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_open_stego")
            ) {
                Icon(Icons.Default.EnhancedEncryption, contentDescription = "Скрытие в картинке", modifier = Modifier.size(14.dp), tint = VaultTheme.Amber)
                Spacer(modifier = Modifier.width(4.dp))
                Text("СТЕГО", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Amber)
            }
        }

        if (state.decryptedBitmap != null || state.decryptedVideoFile != null || isSelectedDiskVideo) {
            Button(
                onClick = {
                    if (state.decryptedVideoFile == null && state.selectedFile != null && isSelectedDiskVideo) {
                        scope.launch {
                            state.isDecrypting = true
                            try {
                                state.decryptedVideoFile = withContext(Dispatchers.IO) {
                                    GhostCryptoVault.decryptToEphemeralFileAuthorized(context, state.selectedFile!!)
                                }
                                state.showVikaAi = true
                            } catch (e: Exception) {
                                state.statusMessage = "ОШИБКА ПОДГОТОВКИ ВИДЕО: ${e.message}"
                            } finally {
                                state.isDecrypting = false
                            }
                        }
                    } else {
                        state.showVikaAi = true
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Green.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_open_vika_ai")
            ) {
                Icon(Icons.Default.Psychology, contentDescription = "Вика ИИ", modifier = Modifier.size(14.dp), tint = VaultTheme.Green)
                Spacer(modifier = Modifier.width(4.dp))
                Text("ВИКА ИИ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Green)
            }
        }

        if (state.selectedFile != null) {
            Button(
                onClick = { state.showMetaTtlDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_meta_ttl_btn")
            ) {
                Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Теги и таймер", modifier = Modifier.size(14.dp), tint = VaultTheme.Amber)
                Spacer(modifier = Modifier.width(4.dp))
                Text("ТЕГИ/TTL", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Amber)
            }
        }

        Button(
            onClick = {
                scope.launch {
                    val raw = state.decryptedRawBytes ?: selectedVideoOrFileBytes(context, state.selectedFile, state.decryptedVideoFile)
                    if (raw != null) {
                        state.auditDialogReport = withContext(Dispatchers.Default) {
                            ExifStripper.auditBytes(raw)
                        }
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Surface),
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("vault_audit_btn")
        ) {
            Icon(Icons.Default.VerifiedUser, contentDescription = "Проверка чистоты", modifier = Modifier.size(14.dp), tint = VaultTheme.Green)
            Spacer(modifier = Modifier.width(4.dp))
            Text("АУДИТ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Green)
        }

        Button(
            onClick = {
                if (isSelectedQuarantinedVideo) {
                    state.statusMessage = "⛔ ЭКСПОРТ ЗАБЛОКИРОВАН: MP4 В КАРАНТИНЕ (МЕТА НЕ ОЧИЩЕНА)"
                    return@Button
                }
                scope.launch {
                    try {
                        val isVideo = state.selectedFile?.let { GhostCryptoVault.isVideoFile(it) }
                            ?: (state.selectedRamId?.let { id -> state.ramShots.firstOrNull { it.id == id }?.isVideo } ?: false)
                        val shareTmp = withContext(Dispatchers.IO) {
                            when {
                                state.selectedFile != null -> GhostCryptoVault.createEphemeralShareFileAuthorized(context, state.selectedFile!!)
                                state.selectedMonoId != null -> {
                                    val bytes = state.decryptedRawBytes ?: throw IllegalStateException("Блок монолита не расшифрован")
                                    val ext = GhostCryptoVault.detectMediaExtension(bytes, isVideo = false)
                                    GhostCryptoVault.createEphemeralShareBytes(context, bytes, ext)
                                }
                                else -> {
                                    val bytes = GhostCryptoVault.getRamShotBytes(state.selectedRamId!!)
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
                        state.statusMessage = "ВРЕМЕННЫЙ ФАЙЛ (УДАЛИТСЯ ПОСЛЕ ВЫХОДА)"
                    } catch (e: Exception) {
                        state.statusMessage = "ОШИБКА: ${e.message}"
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Border),
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.Share, contentDescription = "Поделиться", modifier = Modifier.size(14.dp), tint = VaultTheme.Green)
            Spacer(modifier = Modifier.width(4.dp))
            Text("ОТПРАВИТЬ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Green)
        }

        // Reversible Gallery Visibility Mode for Fossify Gallery ("Васиха") / System Photo Picker
        val isVisibleInGallery = state.isCurrentItemVisibleInGallery()
        val activeMirrorKey = state.currentGalleryMirrorKey()
        Button(
            onClick = {
                when {
                    isSelectedQuarantinedVideo -> {
                        state.statusMessage = "⛔ В ГАЛЕРЕЮ ЗАПРЕЩЕНО: MP4 НЕ ПРОШЁЛ ОЧИСТКУ"
                    }
                    isVisibleInGallery && activeMirrorKey != null -> {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                VaultCleanExporter.hideFromGalleryReversible(context, activeMirrorKey)
                            }
                            state.refreshGalleryMirrors(context)
                            state.statusMessage = "🙈 СКРЫТО ИЗ ГАЛЕРЕИ / FOSSIFY (В СЕЙФЕ ОСТАЛОСЬ)"
                        }
                    }
                    else -> {
                        state.pendingGalleryExportConfirm = true
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = when {
                    isSelectedQuarantinedVideo -> VaultTheme.Red.copy(alpha = 0.25f)
                    isVisibleInGallery -> VaultTheme.Amber.copy(alpha = 0.24f)
                    else -> VaultTheme.Cyan.copy(alpha = 0.2f)
                }
            ),
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("vault_export_gallery_btn")
        ) {
            Icon(
                imageVector = when {
                    isSelectedQuarantinedVideo -> Icons.Default.Block
                    isVisibleInGallery -> Icons.Default.VisibilityOff
                    else -> Icons.Default.PhotoLibrary
                },
                contentDescription = if (isVisibleInGallery) "Скрыть из галереи" else "Показать в галерее",
                modifier = Modifier.size(14.dp),
                tint = when {
                    isSelectedQuarantinedVideo -> VaultTheme.Red
                    isVisibleInGallery -> VaultTheme.Amber
                    else -> VaultTheme.Cyan
                }
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = when {
                    isSelectedQuarantinedVideo -> "КАРАНТИН"
                    isVisibleInGallery -> "СКРЫТЬ"
                    else -> "В ГАЛЕРЕЮ"
                },
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = when {
                    isSelectedQuarantinedVideo -> VaultTheme.Red
                    isVisibleInGallery -> VaultTheme.Amber
                    else -> VaultTheme.Cyan
                }
            )
        }

        if (state.selectedMonoId != null && state.decryptedRawBytes != null) {
            Button(
                onClick = {
                    val raw = state.decryptedRawBytes ?: return@Button
                    scope.launch {
                        try {
                            val copied = withContext(Dispatchers.IO) {
                                GhostCryptoVault.writeDecryptedBytesToGcfCopy(
                                    context = context,
                                    plainBytes = raw,
                                    prefix = GhostCryptoVault.MEDIA_PHOTO
                                )
                            }
                            state.statusMessage = "✅ ВОССТАНОВЛЕНО В .GCF: ${copied.name}"
                            onRefreshFiles()
                        } catch (e: Exception) {
                            state.statusMessage = "ОШИБКА ПЕРЕНОСА В .GCF: ${e.message}"
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber.copy(alpha = 0.22f)),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_mono_restore_btn")
            ) {
                Icon(Icons.Default.Restore, contentDescription = "В .GCF", modifier = Modifier.size(14.dp), tint = VaultTheme.Amber)
                Spacer(modifier = Modifier.width(4.dp))
                Text("В .GCF", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = VaultTheme.Amber)
            }
        }

        if (state.selectedMonoId == null) {
            Button(
                onClick = { state.pendingSingleShred = true },
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Red),
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vault_shred_single_btn")
            ) {
                Icon(Icons.Default.DeleteForever, contentDescription = "Стереть", modifier = Modifier.size(14.dp), tint = Color.White)
                Spacer(modifier = Modifier.width(4.dp))
                Text("СТЕРЕТЬ", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = Color.White)
            }
        }
    }
}

@Composable
private fun ColumnScope.VaultVideoViewerContent(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit
) {
    val origVideoFile = state.decryptedVideoFile
    val activeVideo = state.voicePreviewFile ?: origVideoFile
    val activeDataSource = state.streamingVideoDataSource
    val isGcf2Stream = (state.voicePreviewFile == null && activeDataSource != null)
    val badgeLabel = when {
        state.voicePreviewFile != null -> "🎙 ГОЛОС: ${state.selectedVoicePreset.badgeRu}"
        isGcf2Stream -> "GCF2-ПОТОК"
        else -> "MP4 (ОФФЛАЙН)"
    }

    VaultVideoPlayer(
        dataSource = if (isGcf2Stream) activeDataSource else null,
        videoFile = if (isGcf2Stream) null else activeVideo,
        badgeLabel = badgeLabel,
        isVoicePanelOpen = state.showVoicePanel,
        onToggleVoicePanel = { state.showVoicePanel = !state.showVoicePanel },
        onError = { msg ->
            val targetFile = state.selectedFile
            if (isGcf2Stream && targetFile != null && state.decryptedVideoFile == null) {
                scope.launch {
                    try {
                        val eph = withContext(Dispatchers.IO) {
                            GhostCryptoVault.decryptToEphemeralFileAuthorized(context, targetFile)
                        }
                        try { state.streamingVideoDataSource?.close() } catch (_: Exception) {}
                        state.streamingVideoDataSource = null
                        state.decryptedVideoFile = eph
                        state.statusMessage = "▶ Резервный плеер MP4"
                    } catch (fallbackErr: Exception) {
                        state.lastDecryptError = fallbackErr
                        state.statusMessage = "$msg (${fallbackErr.message})"
                    }
                }
            } else {
                state.statusMessage = msg
            }
        },
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, VaultTheme.Border, RoundedCornerShape(8.dp))
    )

    if (state.showVoicePanel || state.voicePreviewFile != null || state.isTransformingVoice) {
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(VaultTheme.Surface)
                .border(1.dp, VaultTheme.Cyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (state.voicePreviewFile != null) "🎙 ГОЛОС: ${state.selectedVoicePreset.labelRu}" else "🎙 ОФФЛАЙН СМЕНА ГОЛОСА (MP4)",
                    color = VaultTheme.Cyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
                if (state.isTransformingVoice) {
                    Text(
                        text = "${(state.voiceTransformProgress * 100).toInt()}%",
                        color = VaultTheme.Green,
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
                    val sel = state.selectedVoicePreset == vp
                    Text(
                        text = vp.badgeRu,
                        color = if (sel) Color.Black else VaultTheme.Muted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) VaultTheme.Cyan else VaultTheme.Black)
                            .border(1.dp, if (sel) VaultTheme.Cyan else VaultTheme.Border, RoundedCornerShape(6.dp))
                            .clickable(enabled = !state.isTransformingVoice) {
                                state.selectedVoicePreset = vp
                                if (vp == OfflineVoiceChanger.VoicePreset.ORIGINAL && state.voicePreviewFile != null) {
                                    state.voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                                    state.voicePreviewFile = null
                                    state.statusMessage = "ВОССТАНОВЛЕН ОРИГИНАЛ"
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
                    enabled = !state.isTransformingVoice && state.selectedVoicePreset != OfflineVoiceChanger.VoicePreset.ORIGINAL,
                    onClick = {
                        state.isTransformingVoice = true
                        state.voiceTransformProgress = 0f
                        state.statusMessage = "ОБРАБОТКА ГОЛОСА (${state.selectedVoicePreset.badgeRu})..."
                        scope.launch {
                            try {
                                val inputMp4 = origVideoFile ?: withContext(Dispatchers.IO) {
                                    GhostCryptoVault.decryptToEphemeralFileAuthorized(context, state.selectedFile!!)
                                }.also { state.decryptedVideoFile = it }
                                val outStage = File(
                                    GhostCryptoVault.getVideoStageDir(context),
                                    "voice_${state.selectedVoicePreset.name.lowercase()}_${System.currentTimeMillis()}.mp4"
                                )
                                val res = withContext(Dispatchers.IO) {
                                    OfflineVoiceChanger.processMp4Offline(
                                        inputMp4 = inputMp4,
                                        outputMp4 = outStage,
                                        preset = state.selectedVoicePreset,
                                        onProgress = { p -> state.voiceTransformProgress = p }
                                    )
                                }
                                if (res.success && outStage.exists()) {
                                    state.voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                                    state.voicePreviewFile = outStage
                                    state.statusMessage = "✅ ${res.detailRu} (ПРЕДПРОСМОТР)"
                                } else {
                                    GhostCryptoVault.shredFile(outStage)
                                    state.statusMessage = "⚠ ${res.detailRu}"
                                }
                            } catch (e: Exception) {
                                state.statusMessage = "СБОЙ ГОЛОСА: ${e.message}"
                            } finally {
                                state.isTransformingVoice = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Cyan.copy(alpha = 0.22f)),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("voice_apply_btn")
                ) {
                    Text(
                        if (state.isTransformingVoice) "ОБРАБОТКА..." else "ПРИМЕНИТЬ ГОЛОС",
                        color = VaultTheme.Cyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }

                if (state.voicePreviewFile != null) {
                    OutlinedButton(
                        enabled = !state.isTransformingVoice,
                        onClick = {
                            state.voicePreviewFile?.let { GhostCryptoVault.shredFile(it) }
                            state.voicePreviewFile = null
                            state.statusMessage = "ВОССТАНОВЛЕН ОРИГИНАЛ"
                        },
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("ОРИГ", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    }

                    Button(
                        enabled = !state.isTransformingVoice,
                        onClick = {
                            val preview = state.voicePreviewFile ?: return@Button
                            state.isTransformingVoice = true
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
                                        val isClean = sanitized && cleanCopy.exists() && cleanCopy.length() > 0L
                                        val srcToStore = if (isClean) cleanCopy else preview.copyTo(cleanCopy, overwrite = true)
                                        if (ZverPrefs.isRamOnlyMode(context)) {
                                            val bytes = srcToStore.readBytes()
                                            val shot = GhostCryptoVault.addRamShot(
                                                bytes,
                                                isVideo = true,
                                                isUncleanQuarantine = !isClean
                                            )
                                            GhostCryptoVault.shredFile(cleanCopy)
                                            if (isClean) {
                                                "⚡ КОПИЯ С ГОЛОСОМ В ОЗУ (RAM_${shot.id})"
                                            } else {
                                                "⚠ КОПИЯ В ОЗУ [КАРАНТИН — ЭКСПОРТ ЗАПРЕЩЁН]"
                                            }
                                        } else {
                                            val prefix = if (isClean) {
                                                GhostCryptoVault.MEDIA_VIDEO
                                            } else {
                                                GhostCryptoVault.MEDIA_QUARANTINE_VIDEO
                                            }
                                            val savedFile = GhostCryptoVault.encryptFileToVault(context, srcToStore, prefix)
                                            GhostCryptoVault.shredFile(cleanCopy)
                                            if (isClean) {
                                                "💾 КОПИЯ С ГОЛОСОМ: ${savedFile.name}"
                                            } else {
                                                "⚠ КАРАНТИН (MP4 НЕ ОЧИЩЕН): ${savedFile.name}"
                                            }
                                        }
                                    }
                                    state.statusMessage = msg
                                    onRefreshFiles()
                                } catch (e: Exception) {
                                    state.statusMessage = "ОШИБКА СОХРАНЕНИЯ: ${e.message}"
                                } finally {
                                    state.isTransformingVoice = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Green),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("voice_save_copy_btn")
                    ) {
                        Text("В СЕЙФ", color = Color.Black, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.VaultDecryptRecoveryCard(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    failedFile: File,
    onRefreshFiles: () -> Unit
) {
    val failureInfo = remember(
        failedFile,
        state.lastDecryptError,
        state.unlockedProfile,
        state.vaultDiagReportText,
        state.legacyPinProbeMessage
    ) {
        GhostCryptoVault.classifyDecryptFailure(
            context = context,
            file = failedFile,
            profile = GhostCryptoVault.activeProfile,
            error = state.lastDecryptError
        )
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(VaultTheme.Surface)
            .border(1.dp, VaultTheme.Red.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.Lock,
            contentDescription = "Ошибка ключа",
            tint = VaultTheme.Red,
            modifier = Modifier.size(30.dp)
        )
        Text(
            text = failureInfo.verdict.titleRu,
            color = VaultTheme.Red,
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
                color = VaultTheme.Amber,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                textAlign = TextAlign.Center
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(VaultTheme.Black)
                .border(1.dp, VaultTheme.Amber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "🔑 ПОПРОБОВАТЬ СТАРЫЙ ПИН",
                color = VaultTheme.Amber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
            OutlinedTextField(
                value = state.legacyPinInput,
                onValueChange = { state.legacyPinInput = it },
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
                    focusedBorderColor = VaultTheme.Amber,
                    unfocusedBorderColor = VaultTheme.Border,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = VaultTheme.Amber,
                    unfocusedLabelColor = VaultTheme.Muted
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_legacy_pin_input")
            )
            Button(
                onClick = {
                    val pinChars = state.legacyPinInput.toCharArray()
                    state.legacyPinInput = ""
                    if (pinChars.isEmpty()) {
                        state.legacyPinProbeMessage = "Введите старый ПИН перед проверкой."
                        return@Button
                    }
                    state.isProbingLegacyPin = true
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
                            state.legacyPinProbeMessage = probe.detailRu
                            state.statusMessage = probe.detailRu
                            if (probe.fileAuthenticated) {
                                withContext(Dispatchers.IO) {
                                    VaultIndexEngine.setMatchedKeyHint(
                                        context = context,
                                        profile = GhostCryptoVault.activeProfile,
                                        fileName = failedFile.name,
                                        matchedKeyHint = probe.matchedKind?.labelRu ?: "Старый ПИН"
                                    )
                                }
                                state.openSelectedDiskFile(context, scope, failedFile)
                            }
                        } catch (e: Exception) {
                            state.legacyPinProbeMessage = "Ошибка проверки ПИН: ${e.message}"
                        } finally {
                            Arrays.fill(pinChars, '0')
                            state.isProbingLegacyPin = false
                        }
                    }
                },
                enabled = !state.isProbingLegacyPin && !state.isRunningVaultDiag,
                colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Amber),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("vault_legacy_pin_probe_btn")
            ) {
                Text(
                    if (state.isProbingLegacyPin) "ПРОВЕРКА КЛЮЧА..." else "ПРОВЕРИТЬ СТАРЫЙ ПИН",
                    color = Color.Black,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }
            state.legacyPinProbeMessage?.let { msg ->
                Text(
                    text = msg,
                    color = VaultTheme.Cyan,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp
                )
            }
        }

        Button(
            onClick = {
                state.isRunningVaultDiag = true
                scope.launch {
                    try {
                        val d = withContext(Dispatchers.IO) {
                            GhostCryptoVault.diagnoseDecryptKeySource(context, failedFile)
                        }
                        state.vaultDiagReportText = buildString {
                            appendLine("ДИАГНОСТИКА ФАЙЛА (оригинал НЕ изменён):")
                            appendLine("• Файл: ${d.headerInfo.fileName}")
                            appendLine("• Размер: ${d.headerInfo.sizeBytes} Б (данные ${d.headerInfo.ciphertextBytes} Б)")
                            appendLine("• Формат ${d.headerInfo.formatVersion}: ${if (d.headerInfo.hasValidMagic) "OK" else "ОШИБКА"}")
                            appendLine("• Вектор (IV): ${d.headerInfo.ivHex}")
                            appendLine("• Подошедший ключ: ${d.matchedKeyKind.labelRu}")
                            if (d.plaintextBytesLength > 0) {
                                appendLine("• Расшифровано в памяти: ${d.plaintextBytesLength} Б")
                            }
                            d.errorDetail?.let { appendLine("• Детали: $it") }
                        }
                    } finally {
                        state.isRunningVaultDiag = false
                    }
                }
            },
            enabled = !state.isRunningVaultDiag,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Cyan),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("vault_diagnose_single_btn")
        ) {
            Text(
                "ДИАГНОСТИКА КЛЮЧА (БЕЗ ИЗМЕНЕНИЙ)",
                color = Color.Black,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                textAlign = TextAlign.Center
            )
        }
        OutlinedButton(
            onClick = {
                state.isRunningVaultDiag = true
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
                        state.statusMessage = "✅ КОПИЯ ВОССТАНОВЛЕНА (${usedKind.labelRu}) -> ${copyFile.name}"
                        onRefreshFiles()
                    } catch (e: Exception) {
                        state.statusMessage = "ВОССТАНОВЛЕНИЕ НЕУДАЧНО: ${e.message}"
                    } finally {
                        state.isRunningVaultDiag = false
                    }
                }
            },
            enabled = !state.isRunningVaultDiag,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("vault_recover_copy_btn")
        ) {
            Text(
                "ВОССТАНОВИТЬ КОПИЮ (НОВЫЙ .GCF)",
                color = VaultTheme.Green,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
