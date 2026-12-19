package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.example.audio.OfflineVoiceChanger
import com.example.camera.ExifStripper
import com.example.crypto.BaitGalleryGenerator
import com.example.crypto.EncryptedMediaDataSource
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
import java.util.Arrays

internal object VaultTheme {
    val Black = Color(0xFF090D10)
    val Surface = Color(0xFF131A21)
    val Border = Color(0xFF223240)
    val Green = Color(0xFF00FF66)
    val Cyan = Color(0xFF00E5FF)
    val Red = Color(0xFFFF3366)
    val Amber = Color(0xFFFFC107)
    val Muted = Color(0xFF8A9BA8)
}

internal enum class VaultTab {
    DISK,
    RAM,
    MONOLITH
}

@Stable
internal class GhostVaultUiState(
    forceSetupFlow: Boolean,
    initialUnlockedProfile: GhostCryptoVault.VaultProfile?,
    initialActiveTab: VaultTab
) {
    var isConfigLoaded by mutableStateOf(false)
    var inSetupFlow by mutableStateOf(forceSetupFlow)
    var setupStep by mutableIntStateOf(1) // 1: Main, 2: Decoy, 3: Duress
    var setupMainPin by mutableStateOf(charArrayOf())
    var setupDecoyPin by mutableStateOf<CharArray?>(null)

    var unlockedProfile by mutableStateOf(initialUnlockedProfile)
    var enteredPinChars by mutableStateOf(charArrayOf())
    var pinErrorText by mutableStateOf<String?>(null)
    var lockoutRemainingSec by mutableIntStateOf(0)
    var isPinBusy by mutableStateOf(false)
    var isWiping by mutableStateOf(false)
    var pendingSingleShred by mutableStateOf(false)
    var pendingGalleryExportConfirm by mutableStateOf(false)

    var activeTab by mutableStateOf(initialActiveTab)

    var vaultFiles by mutableStateOf(emptyList<File>())
    var isVaultLoading by mutableStateOf(false)
    var hasLoadedVaultOnce by mutableStateOf(false)
    var vaultIndexMap by mutableStateOf(emptyMap<String, VaultIndexEngine.VaultItemMeta>())
    var searchQuery by mutableStateOf("")
    var filterType by mutableStateOf(VaultIndexEngine.VaultFilterType.ALL)
    var ramShots by mutableStateOf<List<GhostCryptoVault.RamShot>>(emptyList())
    var monoRecords by mutableStateOf(emptyList<MonoVaultEngine.StoredRecord>())
    var monoStats by mutableStateOf<MonoVaultEngine.ZoneStats?>(null)
    var monoAllocStats by mutableStateOf<MonoVaultEngine.ContainerAllocationStats?>(null)
    var formatBreakdown by mutableStateOf<VaultMigrator.FormatBreakdown?>(null)
    var freeSpaceBadge by mutableStateOf("")
    var isMigratingGcf3 by mutableStateOf(false)
    var migrationProgressText by mutableStateOf<String?>(null)
    var isResizingMono by mutableStateOf(false)

    var selectedFile by mutableStateOf<File?>(null)
    var selectedRamId by mutableStateOf<String?>(null)
    var selectedMonoId by mutableStateOf<String?>(null)
    var selectedMonoSigValid by mutableStateOf<Boolean?>(null)
    var decryptedBitmap by mutableStateOf<Bitmap?>(null)
    var decryptedVideoFile by mutableStateOf<File?>(null)
    var streamingVideoDataSource by mutableStateOf<EncryptedMediaDataSource?>(null)
    var decryptedRawBytes by mutableStateOf<ByteArray?>(null)
    var isDecrypting by mutableStateOf(false)

    // Offline Voice Changer & Decrypt Recovery states
    var selectedVoicePreset by mutableStateOf(OfflineVoiceChanger.VoicePreset.CHIPMUNK)
    var voicePreviewFile by mutableStateOf<File?>(null)
    var isTransformingVoice by mutableStateOf(false)
    var voiceTransformProgress by mutableStateOf(0f)
    var showVoicePanel by mutableStateOf(false)
    var lastDecryptError by mutableStateOf<Throwable?>(null)
    var legacyPinInput by mutableStateOf("")
    var legacyPinProbeMessage by mutableStateOf<String?>(null)
    var isProbingLegacyPin by mutableStateOf(false)

    // Modal overlays inside Vault
    var showWipeConfirm by mutableStateOf(false)
    var showPrivacyEditor by mutableStateOf(false)
    var showPrivacyEditorStandalone by mutableStateOf(false)
    var showPhotoEditor by mutableStateOf(false)
    var showPcbLab by mutableStateOf(false)
    var showVikaAi by mutableStateOf(false)
    var showStegoDialog by mutableStateOf(false)
    var showSplitKeyDialog by mutableStateOf(false)
    var showMetaTtlDialog by mutableStateOf(false)
    var zvbPasswordPromptMode by mutableStateOf<String?>(null) // "EXPORT" | "IMPORT" | null
    var pendingZvbPassword by mutableStateOf(charArrayOf())
    var pendingZvbUseV2 by mutableStateOf(false)
    var pendingZvbRecipientPk by mutableStateOf<ByteArray?>(null)
    var pendingZvbSecretSeed by mutableStateOf<ByteArray?>(null)
    var isZvbBusy by mutableStateOf(false)
    var auditDialogReport by mutableStateOf<ExifStripper.AuditReport?>(null)
    var proofVerifyResult by mutableStateOf<GhostCryptoVault.ProofVerificationResult?>(null)
    var vaultDiagReportText by mutableStateOf<String?>(null)
    var isRunningVaultDiag by mutableStateOf(false)
    var isImportingQuarantine by mutableStateOf(false)
    var statusMessage by mutableStateOf<String?>(null)
    var visibleGalleryMirrorKeys by mutableStateOf(emptySet<String>())

    val visibleGalleryMirrorsCount: Int
        get() = visibleGalleryMirrorKeys.size

    fun currentGalleryMirrorKey(): String? =
        selectedFile?.name
            ?: selectedRamId?.let { "ram_$it" }
            ?: selectedMonoId?.let { "mono_$it" }

    fun isCurrentItemVisibleInGallery(): Boolean {
        val key = currentGalleryMirrorKey() ?: return false
        return key in visibleGalleryMirrorKeys
    }

    fun refreshGalleryMirrors(context: Context) {
        visibleGalleryMirrorKeys = VaultCleanExporter.listVisibleGalleryMirrorKeys(context)
    }

    val isViewingItem: Boolean
        get() = selectedFile != null || selectedRamId != null || selectedMonoId != null

    fun clearSelectionAndPreview() {
        cleanupPreviewMedia()
        selectedFile = null
        selectedRamId = null
        selectedMonoId = null
        selectedMonoSigValid = null
    }

    fun cleanupPreviewMedia() {
        try {
            decryptedBitmap?.let { if (!it.isRecycled) it.recycle() }
        } catch (_: Throwable) {}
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

    fun openSelectedDiskFile(
        context: Context,
        scope: CoroutineScope,
        file: File
    ) {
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
                        decodePreviewBitmap(raw, maxDim = 2048)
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

    fun refreshFiles(
        context: Context,
        scope: CoroutineScope,
        onVaultUpdated: () -> Unit
    ) {
        isVaultLoading = true
        scope.launch {
            try {
                val snap = withContext(Dispatchers.IO) {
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
                    val mirrorKeys = VaultCleanExporter.listVisibleGalleryMirrorKeys(context)
                    VaultSnapshot(f, idx, r, m, purged, mStats, allocStats, fmtBreakdown, freeBadge, mirrorKeys)
                }
                vaultFiles = snap.files
                vaultIndexMap = snap.indexMap
                ramShots = snap.ramShots
                monoRecords = snap.monoRecords
                monoStats = snap.monoStats
                monoAllocStats = snap.monoAllocStats
                formatBreakdown = snap.formatBreakdown
                freeSpaceBadge = snap.freeBadge
                visibleGalleryMirrorKeys = snap.visibleMirrorKeys
                if (snap.purgedCount > 0) {
                    statusMessage = "⏳ АВТО-ШРЕДЕР TTL: УНИЧТОЖЕНО ${snap.purgedCount} ФАЙЛ(ОВ)"
                }
                onVaultUpdated()
            } catch (e: Exception) {
                statusMessage = "ОШИБКА ОБНОВЛЕНИЯ СЕЙФА: ${e.message}"
            } finally {
                isVaultLoading = false
                hasLoadedVaultOnce = true
            }
        }
    }

    fun finishSetupWith(
        context: Context,
        scope: CoroutineScope,
        duressPin: CharArray?
    ) {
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
            } catch (e: Exception) {
                statusMessage = "ОШИБКА ИНИЦИАЛИЗАЦИИ КЛЮЧЕЙ: ${e.message}"
            } finally {
                isPinBusy = false
            }
        }
    }
}

private data class VaultSnapshot(
    val files: List<File>,
    val indexMap: Map<String, VaultIndexEngine.VaultItemMeta>,
    val ramShots: List<GhostCryptoVault.RamShot>,
    val monoRecords: List<MonoVaultEngine.StoredRecord>,
    val purgedCount: Int,
    val monoStats: MonoVaultEngine.ZoneStats,
    val monoAllocStats: MonoVaultEngine.ContainerAllocationStats,
    val formatBreakdown: VaultMigrator.FormatBreakdown,
    val freeBadge: String,
    val visibleMirrorKeys: Set<String>
)

/**
 * Safely decodes preview bitmaps with inSampleSize downsampling so large photos
 * never stall or OOM on 4 GB Helio G85 devices.
 */
internal fun decodePreviewBitmap(bytes: ByteArray, maxDim: Int = 2048): Bitmap? {
    if (bytes.isEmpty()) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) {
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        var sample = 1
        while ((w / sample) > maxDim || (h / sample) > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    } catch (_: OutOfMemoryError) {
        try {
            val fallback = BitmapFactory.Options().apply {
                inSampleSize = 4
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, fallback)
        } catch (_: Throwable) {
            null
        }
    } catch (_: Throwable) {
        null
    }
}

internal suspend fun selectedVideoOrFileBytes(
    context: Context,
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
