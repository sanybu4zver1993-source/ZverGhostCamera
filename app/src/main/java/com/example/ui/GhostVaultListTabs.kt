package com.example.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.StorageBudget
import com.example.crypto.VaultCleanExporter
import com.example.crypto.VaultIndexEngine
import com.example.crypto.VaultMigrator
import com.example.security.ZverPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun VaultContourTabsRow(state: GhostVaultUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val diskCountStr = if (state.isVaultLoading && !state.hasLoadedVaultOnce) "…" else state.vaultFiles.size.toString()
        val diskSel = state.activeTab == VaultTab.DISK
        Text(
            text = ".GCF ($diskCountStr)",
            color = if (diskSel) Color.Black else VaultTheme.Muted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(if (diskSel) VaultTheme.Green else VaultTheme.Surface)
                .border(1.dp, if (diskSel) VaultTheme.Green else VaultTheme.Border, RoundedCornerShape(6.dp))
                .clickable { state.activeTab = VaultTab.DISK }
                .padding(vertical = 6.dp)
        )
        val ramSel = state.activeTab == VaultTab.RAM
        Text(
            text = "ОЗУ (${state.ramShots.size})",
            color = if (ramSel) Color.Black else VaultTheme.Cyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(if (ramSel) VaultTheme.Cyan else VaultTheme.Surface)
                .border(1.dp, if (ramSel) VaultTheme.Cyan else VaultTheme.Border, RoundedCornerShape(6.dp))
                .clickable { state.activeTab = VaultTab.RAM }
                .padding(vertical = 6.dp)
        )
        val monoCountStr = if (state.isVaultLoading && !state.hasLoadedVaultOnce) "…" else state.monoRecords.size.toString()
        val monoSel = state.activeTab == VaultTab.MONOLITH
        Text(
            text = "МОНОЛИТ ($monoCountStr)",
            color = if (monoSel) Color.Black else VaultTheme.Amber,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(if (monoSel) VaultTheme.Amber else VaultTheme.Surface)
                .border(1.dp, if (monoSel) VaultTheme.Amber else VaultTheme.Border, RoundedCornerShape(6.dp))
                .clickable { state.activeTab = VaultTab.MONOLITH }
                .padding(vertical = 6.dp)
                .testTag("vault_tab_monolith")
        )
    }
}

@Composable
internal fun ColumnScope.VaultMonolithTabContent(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit
) {
    state.monoStats?.let { st ->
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
                .background(VaultTheme.Surface, RoundedCornerShape(6.dp))
                .border(1.dp, VaultTheme.Amber.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("vault_mono_stats_banner")
        ) {
            Text(
                text = "ЗОНА ${st.volume.name} [${st.allocationMode.badgeRu}] • ЗАПИСЕЙ: ${st.recordCount} • ДАННЫЕ: $usedKb КБ / $capMb МБ",
                color = VaultTheme.Amber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
            Text(
                text = "Контейнер storage_block.bin: ${if (st.containerExists) "${fileMb} МБ ($sparseLabel) • Подпись ECDSA" else "не создан • ${state.freeSpaceBadge}"}",
                color = VaultTheme.Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp
            )
        }
    }
    val activeMonoMode = state.monoStats?.allocationMode
        ?: state.monoAllocStats?.mode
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
                    .background(if (isSel) VaultTheme.Amber else VaultTheme.Surface)
                    .border(1.dp, if (isSel) VaultTheme.Amber else VaultTheme.Border, RoundedCornerShape(6.dp))
                    .clickable(enabled = !state.isResizingMono) {
                        state.isResizingMono = true
                        state.statusMessage = "⏳ ПЕРЕРАЗМЕР МОНОЛИТА: ${mode.badgeRu}..."
                        scope.launch {
                            try {
                                val newAlloc = MonoVaultEngine.resizeOrInitializeContainer(context, mode)
                                state.monoAllocStats = newAlloc
                                state.statusMessage = "✅ МОНОЛИТ: ${mode.labelRu}"
                                onRefreshFiles()
                            } catch (e: Exception) {
                                state.statusMessage = "⛔ МОНОЛИТ: ${e.message}"
                            } finally {
                                state.isResizingMono = false
                            }
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("vault_mono_mode_${mode.name.lowercase()}")
            ) {
                Text(
                    text = if (state.isResizingMono && isSel) "…" else mode.badgeRu,
                    color = if (isSel) Color.Black else VaultTheme.Amber,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
        }
    }
    if (state.monoRecords.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = "В МОНОЛИТНОМ КОНТЕЙНЕРЕ ПОКА НЕТ ЗАПИСЕЙ.\nВсе новые снимки автоматически зеркалируются в скрытую зону storage_block.bin с цифровой подписью.",
                color = VaultTheme.Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    } else {
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(state.monoRecords, key = { it.id }) { rec ->
                val dateStr = remember(rec.timestamp) {
                    SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(rec.timestamp))
                }
                val kb = rec.sizeBytes / 1024
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(VaultTheme.Surface, RoundedCornerShape(6.dp))
                        .border(1.dp, VaultTheme.Amber.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable {
                            state.selectedMonoId = rec.id
                            state.selectedMonoSigValid = null
                            state.isDecrypting = true
                            scope.launch {
                                try {
                                    state.cleanupPreviewMedia()
                                    val vol = if (state.unlockedProfile == GhostCryptoVault.VaultProfile.MAIN) {
                                        MonoVaultEngine.VolumeType.MASTER
                                    } else {
                                        MonoVaultEngine.VolumeType.DECOY
                                    }
                                    val (bytes, sigOk) = withContext(Dispatchers.IO) {
                                        MonoVaultEngine.readRecord(context, vol, rec.id)
                                    }
                                    state.decryptedRawBytes = bytes
                                    state.selectedMonoSigValid = sigOk
                                    state.decryptedBitmap = withContext(Dispatchers.Default) {
                                        decodePreviewBitmap(bytes, maxDim = 2048)
                                    }
                                    state.statusMessage = if (sigOk) {
                                        "МОНОЛИТ: ПОДПИСЬ ECDSA ПОДТВЕРЖДЕНА"
                                    } else {
                                        "МОНОЛИТ: ВНИМАНИЕ — ПОДПИСЬ НЕ СОВПАЛА"
                                    }
                                } catch (e: Exception) {
                                    state.statusMessage = "ОШИБКА МОНОЛИТА: ${e.message}"
                                } finally {
                                    state.isDecrypting = false
                                }
                            }
                        }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Запись монолита", tint = VaultTheme.Amber, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "🧱 MONO_${rec.id}",
                                color = VaultTheme.Amber,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text("$dateStr | $kb КБ | ЗАЩИТА+ECDSA", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        }
                    }
                    Icon(Icons.Default.Visibility, contentDescription = "Открыть", tint = VaultTheme.Amber, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(6.dp))
    Button(
        onClick = { state.showWipeConfirm = true },
        colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Red),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp)
    ) {
        Icon(Icons.Default.Warning, contentDescription = "Экстренный сброс", tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("УНИЧТОЖИТЬ МОНОЛИТ И КЛЮЧИ", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
internal fun ColumnScope.VaultRamTabContent(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit
) {
    if (state.ramShots.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = "В ОПЕРАТИВКЕ ПУСТО.\nВключи «Режим только в памяти» в настройках для съёмки без записи на накопитель.",
                color = VaultTheme.Muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    } else {
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(state.ramShots, key = { it.id }) { shot ->
                val dateStr = remember(shot.timestamp) {
                    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(shot.timestamp))
                }
                val kb = shot.bytes.size / 1024
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(VaultTheme.Surface, RoundedCornerShape(6.dp))
                        .border(1.dp, VaultTheme.Cyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable {
                            state.selectedRamId = shot.id
                            state.isDecrypting = true
                            scope.launch {
                                try {
                                    state.cleanupPreviewMedia()
                                    val bytes = shot.bytes.clone()
                                    state.decryptedRawBytes = bytes
                                    if (shot.isVideo) {
                                        state.decryptedVideoFile = withContext(Dispatchers.IO) {
                                            GhostCryptoVault.createEphemeralShareBytes(context, bytes, "mp4")
                                        }
                                    } else {
                                        state.decryptedBitmap = withContext(Dispatchers.Default) {
                                            decodePreviewBitmap(bytes, maxDim = 2048)
                                        }
                                    }
                                } catch (e: Exception) {
                                    state.statusMessage = "ОШИБКА ОЗУ: ${e.message}"
                                } finally {
                                    state.isDecrypting = false
                                }
                            }
                        }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⚡ RAM_${shot.id} | $dateStr | ${kb} КБ",
                        color = VaultTheme.Cyan,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Icon(Icons.Default.Visibility, contentDescription = "Открыть", tint = VaultTheme.Cyan, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = {
                val cleared = GhostCryptoVault.clearRamShots()
                state.statusMessage = "ОЗУ ЗАТЁРТО ($cleared КАДРОВ)"
                onRefreshFiles()
            },
            colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("ОЧИСТИТЬ ВСЁ ОЗУ", color = VaultTheme.Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun ColumnScope.VaultDiskTabContent(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    onRefreshFiles: () -> Unit,
    onLaunchQuarantinePicker: () -> Unit
) {
    val bd = state.formatBreakdown
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(VaultTheme.Surface, RoundedCornerShape(6.dp))
            .border(1.dp, VaultTheme.Border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("vault_storage_format_bar"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = state.freeSpaceBadge,
            color = if (state.freeSpaceBadge.startsWith("⛔")) VaultTheme.Red else if (state.freeSpaceBadge.startsWith("⚠")) VaultTheme.Amber else VaultTheme.Green,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp
        )
        Text(
            text = if (bd != null) "GCF3:${bd.gcf3Count}  GCF2:${bd.gcf2Count}  GCF1:${bd.gcf1Count}" else "GCF: …",
            color = VaultTheme.Cyan,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp
        )
    }

    if (state.visibleGalleryMirrorsCount > 0) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .testTag("vault_gallery_mirrors_bar"),
            color = VaultTheme.Amber.copy(alpha = 0.12f),
            shape = RoundedCornerShape(8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, VaultTheme.Amber.copy(alpha = 0.55f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "Видно в галерее",
                        tint = VaultTheme.Amber,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "В галерее (Fossify): ${state.visibleGalleryMirrorsCount}",
                        color = VaultTheme.Amber,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) {
                                VaultCleanExporter.purgeExportedGalleryCopies(context)
                            }
                            state.refreshGalleryMirrors(context)
                            state.statusMessage = "🙈 СКРЫТО ИЗ ГАЛЕРЕИ ($removed КОП.) • ОРИГИНАЛЫ В СЕЙФЕ"
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vault_hide_all_gallery_btn")
                ) {
                    Text(
                        text = "СКРЫТЬ ВСЕ",
                        color = VaultTheme.Amber,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }

    if ((bd?.migratableCount ?: 0) > 0) {
        OutlinedButton(
            enabled = !state.isMigratingGcf3,
            onClick = {
                state.isMigratingGcf3 = true
                state.migrationProgressText = "Подготовка обновления GCF3..."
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
                                    state.migrationProgressText = "GCF3 [$cur/$tot]: $fname"
                                }
                            }
                        }
                        state.statusMessage = result.summaryRu()
                        onRefreshFiles()
                    } catch (e: Exception) {
                        state.statusMessage = "ОШИБКА ОБНОВЛЕНИЯ GCF3: ${e.message}"
                    } finally {
                        state.isMigratingGcf3 = false
                        state.migrationProgressText = null
                    }
                }
            },
            shape = RoundedCornerShape(6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, VaultTheme.Green.copy(alpha = 0.65f)),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .heightIn(min = 48.dp)
                .testTag("vault_migrate_gcf3_btn")
        ) {
            Text(
                text = state.migrationProgressText ?: "⬆️ АПГРЕЙД В GCF3 (SHA-256) • ${bd?.migratableCount ?: 0} ФАЙЛ(ОВ)",
                color = VaultTheme.Green,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (state.vaultFiles.isNotEmpty()) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = { state.searchQuery = it },
            placeholder = { Text("Поиск по тегам, заметке, имени...", fontSize = 11.sp, color = VaultTheme.Muted) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Поиск", tint = VaultTheme.Cyan, modifier = Modifier.size(16.dp)) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { state.searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Очистить", tint = VaultTheme.Muted, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("vault_search_input"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = VaultTheme.Cyan,
                unfocusedBorderColor = VaultTheme.Border,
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
                val sel = state.filterType == ft
                Text(
                    text = ft.labelRu,
                    color = if (sel) Color.Black else VaultTheme.Muted,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) VaultTheme.Cyan else VaultTheme.Surface)
                        .border(1.dp, if (sel) VaultTheme.Cyan else VaultTheme.Border, RoundedCornerShape(6.dp))
                        .clickable { state.filterType = ft }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }

    val filteredVaultFiles = remember(state.vaultFiles, state.vaultIndexMap, state.searchQuery, state.filterType) {
        state.vaultFiles.filter { f ->
            VaultIndexEngine.matchesFilter(f, state.vaultIndexMap[f.name], state.searchQuery, state.filterType)
        }
    }

    if (state.isVaultLoading && state.vaultFiles.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = VaultTheme.Green, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text("РАСШИФРОВКА СПИСКА СЕЙФА...", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    } else if (filteredVaultFiles.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Shield, contentDescription = "Пусто", tint = VaultTheme.Muted, modifier = Modifier.size(40.dp))
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    when {
                        state.vaultFiles.isNotEmpty() -> "ПО ФИЛЬТРУ НИЧЕГО НЕ НАЙДЕНО"
                        state.unlockedProfile == GhostCryptoVault.VaultProfile.DECOY -> "ЛОЖНЫЙ СХРОН ПУСТ"
                        else -> "В СЕЙФЕ ПОКА НЕТ ФАЙЛОВ"
                    },
                    color = VaultTheme.Muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                )
            }
        }
    } else {
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(filteredVaultFiles, key = { it.name }) { file ->
                VaultDiskFileRow(
                    file = file,
                    meta = state.vaultIndexMap[file.name],
                    onOpen = { state.openSelectedDiskFile(context, scope, file) }
                )
            }
        }
    }

    if (state.vaultFiles.isNotEmpty()) {
        Spacer(modifier = Modifier.height(6.dp))
        VaultDiskDiagnosticsRow(context = context, scope = scope, state = state)
    }

    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            enabled = !state.isZvbBusy && state.vaultFiles.isNotEmpty(),
            onClick = { state.zvbPasswordPromptMode = "EXPORT" },
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("vault_zvb_export_btn")
        ) {
            Text(
                "🔐 ЭКСПОРТ .ZVB",
                color = if (state.vaultFiles.isNotEmpty()) VaultTheme.Green else VaultTheme.Muted,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        OutlinedButton(
            enabled = !state.isZvbBusy,
            onClick = { state.zvbPasswordPromptMode = "IMPORT" },
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("vault_zvb_import_btn")
        ) {
            Text(
                "📥 ИМПОРТ .ZVB",
                color = VaultTheme.Cyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        OutlinedButton(
            onClick = { state.showSplitKeyDialog = true },
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(0.85f).defaultMinSize(minHeight = 48.dp).testTag("vault_open_split_key")
        ) {
            Text(
                "🔑 СПЛИТ",
                color = VaultTheme.Amber,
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
        enabled = !state.isImportingQuarantine && !state.isZvbBusy,
        onClick = onLaunchQuarantinePicker,
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, VaultTheme.Cyan.copy(alpha = 0.7f)),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("vault_quarantine_import_btn")
    ) {
        Text(
            text = if (state.isImportingQuarantine) "⏳ ОЧИСТКА В ПЕСОЧНИЦЕ..." else "🛡️ БЕЗОПАСНЫЙ ИМПОРТ (БЕЗ СЛЕДОВ)",
            color = VaultTheme.Cyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    Spacer(modifier = Modifier.height(8.dp))
    Button(
        onClick = { state.showWipeConfirm = true },
        colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Red),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp)
    ) {
        Icon(Icons.Default.Warning, contentDescription = "Экстренный сброс", tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("ЭКСТРЕННО СТЕРЕТЬ ВСЕ ДАННЫЕ", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
private fun VaultDiskFileRow(
    file: File,
    meta: VaultIndexEngine.VaultItemMeta?,
    onOpen: () -> Unit
) {
    val dateStr = remember(file) {
        SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(file.lastModified()))
    }
    val sizeKb = remember(file) { file.length() / 1024 }
    val isVideo = remember(file) { GhostCryptoVault.isVideoFile(file) }
    val isQuarantined = remember(file) { GhostCryptoVault.isQuarantinedVideoFile(file) }
    val isGcf3 = remember(file) { GhostCryptoVault.isGcf3File(file) }
    val isGcf2 = remember(file) { GhostCryptoVault.isGcf2File(file) }
    val ttlText = meta?.takeIf { it.hasTtl() }?.formatRemainingRu() ?: ""
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(VaultTheme.Surface, RoundedCornerShape(6.dp))
            .border(
                1.dp,
                when {
                    isQuarantined -> VaultTheme.Red.copy(alpha = 0.7f)
                    ttlText.isNotEmpty() -> VaultTheme.Amber.copy(alpha = 0.5f)
                    else -> VaultTheme.Border
                },
                RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onOpen)
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.Photo,
                contentDescription = if (isVideo) "Видео" else "Фото",
                tint = if (isVideo) VaultTheme.Red else VaultTheme.Green,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        isQuarantined -> "⚠ ${file.name} (КАРАНТИН)"
                        isVideo -> "🎥 ${file.name}"
                        else -> "📸 ${file.name}"
                    },
                    color = if (isQuarantined) VaultTheme.Amber else Color.White,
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
                val quarantinePart = if (isQuarantined) " | НЕ ОЧИЩЕН (ЭКСПОРТ ЗАПРЕЩЁН)" else ""
                val ttlPart = if (ttlText.isNotEmpty()) " | ⏳$ttlText" else ""
                Text(
                    text = "$dateStr | $sizeKb КБ | $containerLabel$quarantinePart$ttlPart",
                    color = if (isQuarantined || ttlText.isNotEmpty()) VaultTheme.Amber else VaultTheme.Muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp
                )
                if (meta != null && (meta.tags.isNotEmpty() || meta.note.isNotEmpty())) {
                    val tagStr = meta.tags.joinToString(" ") { "#$it" }
                    val notePart = if (meta.note.isNotEmpty()) " • ${meta.note}" else ""
                    Text(
                        text = "$tagStr$notePart".trim(),
                        color = VaultTheme.Cyan,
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
            contentDescription = if (isVideo) "Воспроизвести" else "Открыть",
            tint = VaultTheme.Green,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun VaultDiskDiagnosticsRow(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = {
                if (!state.isRunningVaultDiag) {
                    state.isRunningVaultDiag = true
                    scope.launch {
                        try {
                            val list = withContext(Dispatchers.IO) {
                                GhostCryptoVault.diagnoseVaultDirectory(context)
                            }
                            val grouped = list.groupingBy { it.matchedKeyKind }.eachCount()
                            state.vaultDiagReportText = buildString {
                                appendLine("ПРОВЕРКА КЛЮЧЕЙ СЕЙФА (${list.size} файлов)")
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
                        } finally {
                            state.isRunningVaultDiag = false
                        }
                    }
                }
            },
            enabled = !state.isRunningVaultDiag,
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("vault_diagnose_all_btn")
        ) {
            Text(
                if (state.isRunningVaultDiag) "СКАН..." else "🩺 КЛЮЧИ (${state.vaultFiles.size})",
                color = VaultTheme.Cyan,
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
                        state.statusMessage = "РЕЗЕРВНАЯ КОПИЯ (READ-ONLY): ${res.copiedFilesCount} ФАЙЛОВ (${res.copiedBytes / 1024} КБ)"
                    } catch (e: Exception) {
                        state.statusMessage = "ОШИБКА РЕЗЕРВНОЙ КОПИИ: ${e.message}"
                    }
                }
            },
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("vault_backup_readonly_btn")
        ) {
            Text(
                "📦 ЛОК.КОПИЯ",
                color = VaultTheme.Green,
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
                        context.startActivity(Intent.createChooser(intent, "Экспорт списка подписей (.json)"))
                        state.statusMessage = "СПИСОК ПОДПИСЕЙ (.JSON) СФОРМИРОВАН (${state.vaultFiles.size} ФАЙЛОВ)"
                    } catch (e: Exception) {
                        state.statusMessage = "ОШИБКА ЭКСПОРТА СПИСКА: ${e.message}"
                    }
                }
            },
            shape = RoundedCornerShape(6.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("vault_export_chain_manifest_btn")
        ) {
            Text(
                "⛓️ ПОДПИСИ",
                color = VaultTheme.Amber,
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
