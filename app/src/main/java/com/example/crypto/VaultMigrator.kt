package com.example.crypto

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey

/**
 * VaultMigrator:
 * Crash-safe 1-by-1 migrator upgrading legacy GCF1 & GCF2 vault entries -> GCF3 envelopes
 * within the same [GhostCryptoVault.VaultProfile] (never crossing MAIN <-> DECOY).
 *
 * Safety invariants:
 * 1. Checks [StorageBudget.requireSpaceForMigration] BEFORE touching each file.
 * 2. Streams GCF2 chunk-by-chunk (256 KB RAM) without writing plaintext to flash.
 * 3. Computes SHA-256 of the plaintext stream, runs a mandatory full read-back + AES-GCM
 *    verify pass on the written `.gcf3.tmp`, and checks MessageDigest.isEqual(srcSha, dstSha)
 *    BEFORE rotating originals.
 * 4. Optionally copies original encrypted bytes into `noBackupFilesDir/migration_rollback_<ts>/`
 *    when [keepBackupCopy] = true, and swaps atomically via `.orig.bak` so filename (and
 *    [VaultIndexEngine] tags/notes/TTL) remain 100% intact.
 */
object VaultMigrator {

    data class FormatBreakdown(
        val gcf1Count: Int,
        val gcf2Count: Int,
        val gcf3Count: Int,
        val unknownCount: Int,
        val totalBytes: Long
    ) {
        val migratableCount: Int get() = gcf1Count + gcf2Count
        val totalCount: Int get() = gcf1Count + gcf2Count + gcf3Count + unknownCount
    }

    data class SingleFileResult(
        val fileName: String,
        val sourceFormat: String,
        val migrated: Boolean,
        val skippedAlreadyGcf3: Boolean = false,
        val errorMessage: String? = null,
        val backupFile: File? = null
    )

    data class BatchMigrationResult(
        val totalScanned: Int,
        val migratedCount: Int,
        val skippedGcf3Count: Int,
        val failedCount: Int,
        val stoppedDueToLowSpace: Boolean,
        val rollbackBackupDir: File?,
        val fileResults: List<SingleFileResult>
    ) {
        fun summaryRu(): String = buildString {
            append("Миграция GCF3: обновлено $migratedCount")
            if (skippedGcf3Count > 0) append(", уже GCF3: $skippedGcf3Count")
            if (failedCount > 0) append(", ошибок: $failedCount")
            if (stoppedDueToLowSpace) append(" (остановлено: мало памяти < 250 МБ)")
        }
    }

    fun inspectFormatBreakdown(
        context: Context,
        profile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile
    ): FormatBreakdown {
        val files = GhostCryptoVault.listVaultFiles(context, profile)
        var gcf1 = 0
        var gcf2 = 0
        var gcf3 = 0
        var unknown = 0
        var totalBytes = 0L
        for (f in files) {
            totalBytes += f.length()
            when {
                GhostCryptoVault.isGcf3File(f) -> gcf3++
                GhostCryptoVault.isGcf2File(f) -> gcf2++
                GhostCryptoVault.inspectGcfHeader(f).hasValidMagic -> gcf1++
                else -> unknown++
            }
        }
        return FormatBreakdown(
            gcf1Count = gcf1,
            gcf2Count = gcf2,
            gcf3Count = gcf3,
            unknownCount = unknown,
            totalBytes = totalBytes
        )
    }

    fun migrateProfileToGcf3(
        context: Context,
        profile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile,
        keepBackupCopy: Boolean = true,
        targetMasterKey: SecretKey = GhostCryptoVault.getVaultKeyForProfile(context, profile),
        onProgress: ((current: Int, total: Int, fileName: String) -> Unit)? = null
    ): BatchMigrationResult {
        val allFiles = GhostCryptoVault.listVaultFiles(context, profile)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val rollbackDir = if (keepBackupCopy) {
            File(context.noBackupFilesDir, "migration_rollback_${profile.name.lowercase()}_$ts")
        } else {
            null
        }

        val results = mutableListOf<SingleFileResult>()
        var migratedCount = 0
        var skippedGcf3 = 0
        var failedCount = 0
        var stoppedLowSpace = false

        allFiles.forEachIndexed { idx, file ->
            onProgress?.invoke(idx + 1, allFiles.size, file.name)
            if (GhostCryptoVault.isGcf3File(file)) {
                skippedGcf3++
                results.add(
                    SingleFileResult(
                        fileName = file.name,
                        sourceFormat = "GCF3",
                        migrated = false,
                        skippedAlreadyGcf3 = true
                    )
                )
                return@forEachIndexed
            }

            try {
                val res = migrateSingleFileInternal(
                    context = context,
                    sourceFile = file,
                    profile = profile,
                    targetMasterKey = targetMasterKey,
                    rollbackDir = rollbackDir
                )
                results.add(res)
                if (res.migrated) migratedCount++ else failedCount++
            } catch (e: StorageBudget.InsufficientStorageException) {
                stoppedLowSpace = true
                failedCount++
                results.add(
                    SingleFileResult(
                        fileName = file.name,
                        sourceFormat = if (GhostCryptoVault.isGcf2File(file)) "GCF2" else "GCF1",
                        migrated = false,
                        errorMessage = e.message
                    )
                )
                return BatchMigrationResult(
                    totalScanned = allFiles.size,
                    migratedCount = migratedCount,
                    skippedGcf3Count = skippedGcf3,
                    failedCount = failedCount,
                    stoppedDueToLowSpace = true,
                    rollbackBackupDir = rollbackDir?.takeIf { it.exists() && (it.listFiles()?.isNotEmpty() == true) },
                    fileResults = results
                )
            } catch (e: Exception) {
                failedCount++
                results.add(
                    SingleFileResult(
                        fileName = file.name,
                        sourceFormat = if (GhostCryptoVault.isGcf2File(file)) "GCF2" else "GCF1",
                        migrated = false,
                        errorMessage = e.message ?: e.javaClass.simpleName
                    )
                )
            }
        }

        return BatchMigrationResult(
            totalScanned = allFiles.size,
            migratedCount = migratedCount,
            skippedGcf3Count = skippedGcf3,
            failedCount = failedCount,
            stoppedDueToLowSpace = stoppedLowSpace,
            rollbackBackupDir = rollbackDir?.takeIf { it.exists() && (it.listFiles()?.isNotEmpty() == true) },
            fileResults = results
        )
    }

    private fun migrateSingleFileInternal(
        context: Context,
        sourceFile: File,
        profile: GhostCryptoVault.VaultProfile,
        targetMasterKey: SecretKey,
        rollbackDir: File?
    ): SingleFileResult {
        if (!sourceFile.exists()) {
            throw IOException("Файл не найден: ${sourceFile.name}")
        }
        val origLastModified = sourceFile.lastModified()
        val keepBackup = rollbackDir != null
        StorageBudget.requireSpaceForMigration(context, sourceFile.length(), keepBackup)

        val isGcf2 = GhostCryptoVault.isGcf2File(sourceFile)
        val sourceFormat = if (isGcf2) "GCF2" else "GCF1"
        val tmpGcf3 = File(sourceFile.parentFile, "${sourceFile.name}.gcf3.tmp")
        val origBak = File(sourceFile.parentFile, "${sourceFile.name}.orig.bak")

        var backupFile: File? = null
        val srcDigest = MessageDigest.getInstance("SHA-256")
        try {
            if (isGcf2) {
                val h2 = GcfChunkedCodec.readHeader(sourceFile)
                    ?: throw IOException("Повреждён заголовок GCF2: ${sourceFile.name}")
                val sourceKey = GhostCryptoVault.resolveAuthorizedSameProfileKeyForGcf2(context, sourceFile, profile)
                    ?: throw AEADBadTagException("Нет подходящего ключа профиля ${profile.name} для ${sourceFile.name}")

                GcfChunkedCodec.Gcf3StreamingWriter(
                    targetTmpFile = tmpGcf3,
                    totalPlainSize = h2.totalPlainSize,
                    masterKey = targetMasterKey,
                    chunkSize = h2.chunkSize
                ).use { writer ->
                    RandomAccessFile(sourceFile, "r").use { raf ->
                        for (i in 0 until h2.chunkCount) {
                            val plainChunk = GcfChunkedCodec.decryptChunk(raf, h2, i, sourceKey)
                            try {
                                if (plainChunk.isNotEmpty()) {
                                    srcDigest.update(plainChunk)
                                }
                                writer.writeNextChunk(plainChunk, plainChunk.size)
                            } finally {
                                Arrays.fill(plainChunk, 0.toByte())
                            }
                        }
                    }
                    writer.finishAndSync()
                }
            } else {
                val plain = GhostCryptoVault.decryptToRamAuthorized(context, sourceFile, profile)
                try {
                    srcDigest.update(plain)
                    GcfChunkedCodec.encryptBytesAtomicallyGcf3(plain, tmpGcf3, targetMasterKey)
                } finally {
                    Arrays.fill(plain, 0.toByte())
                }
            }

            // Mandatory full read-back cryptographic + SHA-256 verification before altering original
            val srcSha = srcDigest.digest()
            val dstSha = GcfChunkedCodec.verifyGcf3FileAndComputeSha256(tmpGcf3, targetMasterKey)
            if (!MessageDigest.isEqual(srcSha, dstSha)) {
                throw IOException("SHA-256 mismatch after GCF3 re-encryption of ${sourceFile.name}")
            }

            // Optional rollback copy of original encrypted blob
            if (rollbackDir != null) {
                if (!rollbackDir.exists()) rollbackDir.mkdirs()
                val bakTarget = File(rollbackDir, sourceFile.name)
                FileInputStream(sourceFile).use { ins ->
                    FileOutputStream(bakTarget).use { out ->
                        ins.copyTo(out)
                        out.fd.sync()
                    }
                }
                if (bakTarget.length() != sourceFile.length()) {
                    throw IOException("Rollback backup length mismatch for ${sourceFile.name}")
                }
                backupFile = bakTarget
            }

            // Crash-safe two-step rename swap preserving exact filename for VaultIndexEngine
            if (origBak.exists()) GhostCryptoVault.shredFile(origBak)
            if (!sourceFile.renameTo(origBak)) {
                throw IOException("Не удалось переименовать оригинал в .orig.bak для ${sourceFile.name}")
            }
            if (!tmpGcf3.renameTo(sourceFile)) {
                // Rollback swap immediately!
                origBak.renameTo(sourceFile)
                throw IOException("Не удалось завершить замену на GCF3 для ${sourceFile.name}")
            }
            try {
                sourceFile.setLastModified(origLastModified)
            } catch (_: Exception) {}
            GhostCryptoVault.shredFile(origBak)

            return SingleFileResult(
                fileName = sourceFile.name,
                sourceFormat = sourceFormat,
                migrated = true,
                backupFile = backupFile
            )
        } catch (e: Exception) {
            GhostCryptoVault.shredFile(tmpGcf3)
            if (!sourceFile.exists() && origBak.exists()) {
                origBak.renameTo(sourceFile)
            }
            throw e
        }
    }
}
