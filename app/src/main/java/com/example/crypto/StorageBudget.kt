package com.example.crypto

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * StorageBudget:
 * ENOSPC guard for low-storage devices (Redmi 13C / ~6 GB free eMMC 5.1).
 * Keeps at least [MIN_SYSTEM_RESERVE_BYTES] (250 MB) free before Vault writes,
 * 1-by-1 GCF3 migration, Monolith allocations, or portable .ZVB backup exports.
 */
object StorageBudget {
    const val MIN_SYSTEM_RESERVE_BYTES: Long = 250L * 1024L * 1024L // 250 MB
    const val LOW_STORAGE_WARN_BYTES: Long = 1024L * 1024L * 1024L  // 1 GB

    /**
     * Test hook for deterministic ENOSPC verification under Robolectric.
     * Production code leaves this null and queries [StatFs] / POSIX usableSpace.
     */
    @Volatile
    var availableBytesProviderOverride: ((File) -> Long)? = null

    class InsufficientStorageException(
        val availableBytes: Long,
        val requiredBytes: Long,
        message: String
    ) : IOException(message)

    data class BudgetCheckResult(
        val allowed: Boolean,
        val availableBytes: Long,
        val totalBytes: Long,
        val requiredWithReserveBytes: Long,
        val isLowWarning: Boolean,
        val summaryRu: String
    ) {
        val availableMb: Long get() = availableBytes / (1024L * 1024L)
        val requiredMb: Long get() = requiredWithReserveBytes / (1024L * 1024L)
    }

    fun getAvailableBytes(dir: File): Long {
        availableBytesProviderOverride?.let { override ->
            return override(dir).coerceAtLeast(0L)
        }
        val target = resolveExistingAncestor(dir)
        val stat = try {
            StatFs(target.absolutePath)
        } catch (_: Throwable) {
            null
        }
        val statTotal = stat?.totalBytes ?: 0L
        val statAvail = stat?.availableBytes ?: 0L
        // On Android devices StatFs.totalBytes > 0. Under unshadowed Robolectric JVM,
        // ShadowStatFs returns 0 so fall back cleanly to File.usableSpace (POSIX statvfs).
        return if (statTotal > 0L) {
            statAvail.coerceAtLeast(0L)
        } else {
            target.usableSpace.coerceAtLeast(0L)
        }
    }

    fun getTotalBytes(dir: File): Long {
        val target = resolveExistingAncestor(dir)
        val stat = try {
            StatFs(target.absolutePath)
        } catch (_: Throwable) {
            null
        }
        val statTotal = stat?.totalBytes ?: 0L
        return if (statTotal > 0L) statTotal else target.totalSpace.coerceAtLeast(0L)
    }

    private fun resolveExistingAncestor(file: File): File {
        var cur: File? = file
        while (cur != null && !cur.exists()) {
            cur = cur.parentFile
        }
        return cur ?: File("/")
    }

    fun evaluateBudget(
        availableBytes: Long,
        requiredOperationBytes: Long,
        totalBytes: Long = availableBytes,
        reserveBytes: Long = MIN_SYSTEM_RESERVE_BYTES
    ): BudgetCheckResult {
        val safeAvail = availableBytes.coerceAtLeast(0L)
        val safeReqOp = requiredOperationBytes.coerceAtLeast(0L)
        val neededWithReserve = safeReqOp.saturatingAdd(reserveBytes.coerceAtLeast(0L))
        val allowed = safeAvail >= neededWithReserve
        val isLowWarn = safeAvail < LOW_STORAGE_WARN_BYTES
        val availMb = safeAvail / (1024L * 1024L)
        val neededMb = neededWithReserve / (1024L * 1024L)
        val summary = if (allowed) {
            if (isLowWarn) {
                "Свободно $availMb МБ (мало места < 1 ГБ, минимум $neededMb МБ)"
            } else {
                "Свободно ${formatSizeHuman(safeAvail)} (OK)"
            }
        } else {
            "Недостаточно памяти: свободно $availMb МБ, нужно $neededMb МБ (с резервом 250 МБ)"
        }
        return BudgetCheckResult(
            allowed = allowed,
            availableBytes = safeAvail,
            totalBytes = totalBytes.coerceAtLeast(safeAvail),
            requiredWithReserveBytes = neededWithReserve,
            isLowWarning = isLowWarn,
            summaryRu = summary
        )
    }

    fun checkDirectoryBudget(
        dir: File,
        requiredOperationBytes: Long,
        reserveBytes: Long = MIN_SYSTEM_RESERVE_BYTES
    ): BudgetCheckResult {
        val avail = getAvailableBytes(dir)
        val total = getTotalBytes(dir)
        return evaluateBudget(avail, requiredOperationBytes, total, reserveBytes)
    }

    fun requireSpaceForOperation(
        context: Context,
        requiredOperationBytes: Long,
        operationLabel: String,
        reserveBytes: Long = MIN_SYSTEM_RESERVE_BYTES
    ): BudgetCheckResult {
        val check = checkDirectoryBudget(context.filesDir, requiredOperationBytes, reserveBytes)
        if (!check.allowed) {
            throw InsufficientStorageException(
                availableBytes = check.availableBytes,
                requiredBytes = check.requiredWithReserveBytes,
                message = "ENOSPC защита ($operationLabel): ${check.summaryRu}"
            )
        }
        return check
    }

    fun requireSpaceForMigration(
        context: Context,
        sourceFileBytes: Long,
        keepBackupCopy: Boolean
    ): BudgetCheckResult {
        val overheadBytes = if (keepBackupCopy) {
            sourceFileBytes.saturatingMultiply(2L) + 64L * 1024L
        } else {
            sourceFileBytes + 64L * 1024L
        }
        return requireSpaceForOperation(
            context = context,
            requiredOperationBytes = overheadBytes,
            operationLabel = "миграция в GCF3"
        )
    }

    fun requireSpaceForMonolith(
        context: Context,
        targetContainerBytes: Long
    ): BudgetCheckResult {
        val existingFile = MonoVaultEngine.getContainerFile(context)
        val existingBytes = if (existingFile.exists()) existingFile.length() else 0L
        val netDelta = (targetContainerBytes - existingBytes).coerceAtLeast(4L * 1024L * 1024L)
        return requireSpaceForOperation(
            context = context,
            requiredOperationBytes = netDelta,
            operationLabel = "Монолит ${targetContainerBytes / (1024L * 1024L)} МБ"
        )
    }

    fun formatFreeSpaceBadge(context: Context): String {
        val avail = getAvailableBytes(context.filesDir)
        val statusIcon = when {
            avail < MIN_SYSTEM_RESERVE_BYTES -> "⛔"
            avail < LOW_STORAGE_WARN_BYTES -> "⚠"
            else -> "💾"
        }
        return "$statusIcon ${formatSizeHuman(avail)} свободно"
    }

    fun formatSizeHuman(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> {
                val gb = safe.toDouble() / (1024.0 * 1024.0 * 1024.0)
                String.format(Locale.US, "%.2f ГБ", gb)
            }
            safe >= 1024L * 1024L -> "${safe / (1024L * 1024L)} МБ"
            safe >= 1024L -> "${safe / 1024L} КБ"
            else -> "$safe Б"
        }
    }

    private fun Long.saturatingAdd(other: Long): Long {
        if (this > 0 && other > Long.MAX_VALUE - this) return Long.MAX_VALUE
        return this + other
    }

    private fun Long.saturatingMultiply(factor: Long): Long {
        if (this == 0L || factor == 0L) return 0L
        if (this > Long.MAX_VALUE / factor) return Long.MAX_VALUE
        return this * factor
    }
}
