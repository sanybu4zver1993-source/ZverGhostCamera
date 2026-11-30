package com.example.sandbox

import android.os.Bundle
import android.os.IBinder

/**
 * MediaQuarantineContract (Часть Л):
 * Typed raw-Binder contract for Layer 1 untrusted media sanitization inside
 * `:sandbox_media` (`android:isolatedProcess="true"`).
 */
object MediaQuarantineContract {

    const val DESCRIPTOR = "com.example.sandbox.IMediaQuarantine"
    const val TRANSACTION_SANITIZE_MEDIA = IBinder.FIRST_CALL_TRANSACTION + 1

    const val MAX_QUARANTINE_INPUT_BYTES = 48 * 1024 * 1024
    const val MAX_IMAGE_DIMENSION = 8192
    const val MAX_IMAGE_PIXELS = 40_000_000L

    private const val KEY_ACCEPTED = "accepted"
    private const val KEY_ISOLATED = "isolated"
    private const val KEY_SANDBOX_UID = "sandbox_uid"
    private const val KEY_FORMAT = "format"
    private const val KEY_META_STRIPPED = "meta_stripped"
    private const val KEY_FASTSTART = "faststart"
    private const val KEY_CLEAN_SIZE = "clean_size"
    private const val KEY_SHA256 = "sha256"
    private const val KEY_THREAT_REASON = "threat_reason"
    private const val KEY_ELAPSED_MS = "elapsed_ms"

    data class QuarantineVerdict(
        val accepted: Boolean,
        val isolatedProcessConfirmed: Boolean,
        val sandboxUid: Int,
        val formatDetected: String,
        val metadataBytesStripped: Int,
        val faststartApplied: Boolean,
        val cleanSizeBytes: Int,
        val cleanSha256Hex: String,
        val threatReason: String?,
        val elapsedMs: Long
    ) {
        fun toBundle(): Bundle = Bundle().apply {
            putBoolean(KEY_ACCEPTED, accepted)
            putBoolean(KEY_ISOLATED, isolatedProcessConfirmed)
            putInt(KEY_SANDBOX_UID, sandboxUid)
            putString(KEY_FORMAT, formatDetected)
            putInt(KEY_META_STRIPPED, metadataBytesStripped)
            putBoolean(KEY_FASTSTART, faststartApplied)
            putInt(KEY_CLEAN_SIZE, cleanSizeBytes)
            putString(KEY_SHA256, cleanSha256Hex)
            putString(KEY_THREAT_REASON, threatReason)
            putLong(KEY_ELAPSED_MS, elapsedMs)
        }

        companion object {
            fun fromBundle(bundle: Bundle?): QuarantineVerdict {
                if (bundle == null) {
                    return QuarantineVerdict(
                        accepted = false,
                        isolatedProcessConfirmed = false,
                        sandboxUid = -1,
                        formatDetected = "UNKNOWN",
                        metadataBytesStripped = 0,
                        faststartApplied = false,
                        cleanSizeBytes = 0,
                        cleanSha256Hex = "",
                        threatReason = "Пустой ответ от песочницы",
                        elapsedMs = 0L
                    )
                }
                return QuarantineVerdict(
                    accepted = bundle.getBoolean(KEY_ACCEPTED, false),
                    isolatedProcessConfirmed = bundle.getBoolean(KEY_ISOLATED, false),
                    sandboxUid = bundle.getInt(KEY_SANDBOX_UID, -1),
                    formatDetected = bundle.getString(KEY_FORMAT, "UNKNOWN").orEmpty(),
                    metadataBytesStripped = bundle.getInt(KEY_META_STRIPPED, 0),
                    faststartApplied = bundle.getBoolean(KEY_FASTSTART, false),
                    cleanSizeBytes = bundle.getInt(KEY_CLEAN_SIZE, 0),
                    cleanSha256Hex = bundle.getString(KEY_SHA256, "").orEmpty(),
                    threatReason = bundle.getString(KEY_THREAT_REASON),
                    elapsedMs = bundle.getLong(KEY_ELAPSED_MS, 0L)
                )
            }
        }
    }

    data class Layer2AdmissionResult(
        val admitted: Boolean,
        val vaultFileName: String?,
        val isVideo: Boolean,
        val layer1Verdict: QuarantineVerdict,
        val layer2CleanBytesCount: Int,
        val layer2NoteRu: String
    )
}
