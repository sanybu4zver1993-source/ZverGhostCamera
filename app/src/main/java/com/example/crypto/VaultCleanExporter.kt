package com.example.crypto

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import java.io.IOException
import java.util.UUID

/**
 * VaultCleanExporter:
 * Play-Policy-compliant (zero storage permissions on Android 10-15 / Scoped Storage) helper
 * that exports an explicit user-chosen 0-EXIF photo or sanitized MP4 into MediaStore
 * (Pictures/ZverClean or Movies/ZverClean) so Android System Photo Picker / Telegram / AI chats
 * can pick it directly, and allows purging all app-owned ZverClean exports in one tap.
 */
object VaultCleanExporter {

    const val EXPORT_SUBDIR = "ZverClean"
    internal const val PREFS_GALLERY_MIRRORS = "zver_gallery_mirror_prefs"
    private const val KEY_MIRROR_MAP = "mirror_entries"

    data class GalleryExportResult(
        val uri: Uri,
        val displayName: String,
        val mimeType: String,
        val bytesWritten: Int
    )

    data class MirrorEntry(
        val vaultKey: String,
        val uriString: String,
        val displayName: String,
        val isVideo: Boolean
    )

    private fun mirrorPrefs(context: Context) =
        context.getSharedPreferences(PREFS_GALLERY_MIRRORS, Context.MODE_PRIVATE)

    internal fun encodeMirrorEntry(entry: MirrorEntry): String =
        "${entry.uriString}|${entry.displayName}|${if (entry.isVideo) "1" else "0"}"

    internal fun decodeMirrorEntry(vaultKey: String, raw: String): MirrorEntry? {
        val parts = raw.split("|")
        if (parts.size < 3 || parts[0].isBlank()) return null
        return MirrorEntry(
            vaultKey = vaultKey,
            uriString = parts[0],
            displayName = parts[1],
            isVideo = parts[2] == "1"
        )
    }

    internal fun saveMirrorRecord(context: Context, entry: MirrorEntry) {
        val prefs = mirrorPrefs(context)
        prefs.edit().putString("k_${entry.vaultKey}", encodeMirrorEntry(entry)).apply()
    }

    internal fun removeMirrorRecord(context: Context, vaultKey: String) {
        mirrorPrefs(context).edit().remove("k_$vaultKey").apply()
    }

    fun listVisibleGalleryMirrorKeys(context: Context): Set<String> {
        val all = mirrorPrefs(context).all
        return all.keys
            .filter { it.startsWith("k_") }
            .map { it.removePrefix("k_") }
            .toSet()
    }

    fun getVisibleGalleryMirrorsCount(context: Context): Int =
        listVisibleGalleryMirrorKeys(context).size

    fun isGalleryMirrorVisible(context: Context, vaultKey: String): Boolean =
        mirrorPrefs(context).contains("k_$vaultKey")

    fun getMirrorEntry(context: Context, vaultKey: String): MirrorEntry? {
        val raw = mirrorPrefs(context).getString("k_$vaultKey", null) ?: return null
        return decodeMirrorEntry(vaultKey, raw)
    }

    /**
     * Publishes a clean sanitized mirror copy into MediaStore (Pictures/ZverClean or Movies/ZverClean)
     * so Fossify Gallery ("Васиха") or any Android 10-15 Photo Picker sees it immediately, while
     * recording the MediaStore URI so the user can hide/remove it again without touching the Vault master.
     */
    fun publishToGalleryReversible(
        context: Context,
        vaultKey: String,
        plainBytes: ByteArray,
        isVideo: Boolean
    ): GalleryExportResult {
        // Avoid leaving duplicate mirrors for the same vault item
        if (isGalleryMirrorVisible(context, vaultKey)) {
            hideFromGalleryReversible(context, vaultKey)
        }
        val exported = exportBytesToSystemGallery(context, plainBytes, isVideo)
        saveMirrorRecord(
            context,
            MirrorEntry(
                vaultKey = vaultKey,
                uriString = exported.uri.toString(),
                displayName = exported.displayName,
                isVideo = isVideo
            )
        )
        return exported
    }

    /**
     * Removes ONLY the public MediaStore mirror copy for the specified vault item.
     * The encrypted master inside the Vault stays untouched.
     */
    fun hideFromGalleryReversible(context: Context, vaultKey: String): Boolean {
        val entry = getMirrorEntry(context, vaultKey) ?: return false
        var removedFromMediaStore = false
        try {
            val count = context.contentResolver.delete(Uri.parse(entry.uriString), null, null)
            removedFromMediaStore = count > 0
        } catch (_: Exception) {}
        removeMirrorRecord(context, vaultKey)
        return removedFromMediaStore
    }

    fun exportBytesToSystemGallery(
        context: Context,
        plainBytes: ByteArray,
        isVideo: Boolean
    ): GalleryExportResult {
        if (plainBytes.isEmpty()) {
            throw IllegalArgumentException("Пустой файл не может быть экспортирован")
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw IllegalStateException("Прямой экспорт без разрешений поддерживается на Android 10+")
        }

        val resolver = context.contentResolver
        val payloadBytes: ByteArray
        val ext: String
        val mime: String
        val relPath: String
        val collectionUri: Uri

        if (isVideo) {
            payloadBytes = Mp4Sanitizer.sanitizeMp4Bytes(
                plainBytes,
                moveMoovToFront = com.example.security.ZverPrefs.isMp4FaststartEnabled(context)
            )
            if (!Mp4Sanitizer.auditMp4(payloadBytes).isClean) {
                throw IOException("Экспорт отменён: MP4 не прошёл очистку метаданных")
            }
            ext = "mp4"
            mime = "video/mp4"
            relPath = "${Environment.DIRECTORY_MOVIES}/$EXPORT_SUBDIR"
            collectionUri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            val detected = GhostCryptoVault.detectMediaExtension(plainBytes, isVideo = false)
            payloadBytes = if (detected == "jpg" && ExifStripper.auditBytes(plainBytes).metadataBytes > 0) {
                ExifStripper.processBitmapClean(
                    sourceBitmap = android.graphics.BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
                        ?: throw IOException("Не удалось декодировать изображение"),
                    recycleSource = true,
                    preset = ExifStripper.CompressionPreset.HIGH_QUALITY,
                    antiPrnu = false
                ).cleanBytes
            } else {
                plainBytes
            }
            ext = GhostCryptoVault.detectMediaExtension(payloadBytes, isVideo = false)
            mime = when (ext) {
                "webp" -> "image/webp"
                "png" -> "image/png"
                else -> "image/jpeg"
            }
            relPath = "${Environment.DIRECTORY_PICTURES}/$EXPORT_SUBDIR"
            collectionUri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        val displayName = "zver_clean_${UUID.randomUUID().toString().take(8)}.$ext"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val insertedUri = resolver.insert(collectionUri, values)
            ?: throw IOException("MediaStore отклонил создание записи")

        try {
            resolver.openOutputStream(insertedUri, "w")?.use { out ->
                out.write(payloadBytes)
                out.flush()
            } ?: throw IOException("Не удалось открыть поток MediaStore")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)
            return GalleryExportResult(
                uri = insertedUri,
                displayName = displayName,
                mimeType = mime,
                bytesWritten = payloadBytes.size
            )
        } catch (e: Exception) {
            try { resolver.delete(insertedUri, null, null) } catch (_: Exception) {}
            throw e
        }
    }

    /**
     * Deletes only app-owned items previously exported into ZverClean (zero storage permissions needed),
     * sweeping Images, Video, and Audio MediaStore collections and clearing tracked mirror entries.
     */
    fun purgeExportedGalleryCopies(context: Context): Int {
        var deleted = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collections = listOf(
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            )
            for (uri in collections) {
                try {
                    deleted += resolver.delete(
                        uri,
                        "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("zver_clean_%", "%$EXPORT_SUBDIR%")
                    )
                } catch (_: Exception) {}
            }
        }
        // Also delete any tracked mirror URIs directly in case a user moved/renamed display name
        val prefs = mirrorPrefs(context)
        val keys = prefs.all.keys.filter { it.startsWith("k_") }
        for (k in keys) {
            val raw = prefs.getString(k, null) ?: continue
            val entry = decodeMirrorEntry(k.removePrefix("k_"), raw) ?: continue
            try {
                deleted += context.contentResolver.delete(Uri.parse(entry.uriString), null, null)
            } catch (_: Exception) {}
        }
        prefs.edit().clear().apply()
        return deleted
    }
}
