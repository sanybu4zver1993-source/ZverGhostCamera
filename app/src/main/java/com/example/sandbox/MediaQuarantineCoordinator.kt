package com.example.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import com.example.crypto.GhostCryptoVault
import com.example.crypto.StorageBudget
import com.example.security.ZverPrefs
import java.io.ByteArrayOutputStream
import java.util.Arrays
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * MediaQuarantineCoordinator (Часть Л, Слой 2 + IPC-мост):
 * Host-side coordinator for 2-layer media quarantine:
 *   Layer 1 -> `:sandbox_media` (`android:isolatedProcess="true"`) parses untrusted bytes & strips metadata.
 *   Layer 2 -> Host verifies SHA-256 integrity, performs canonical bitmap/MP4 validation + StorageBudget guard,
 *              then encrypts directly into `GhostCryptoVault`.
 */
object MediaQuarantineCoordinator {

    private const val SANDBOX_BIND_TIMEOUT_MS = 4000L
    private val pipeIoPool = Executors.newCachedThreadPool()

    @Volatile
    internal var testBinderOverride: IBinder? = null

    data class IsolatedManifestStatus(
        val declaredInManifest: Boolean,
        val isNonExported: Boolean,
        val isIsolatedProcessFlagSet: Boolean,
        val processName: String,
        val summaryRu: String
    ) {
        val isStrictlyIsolated: Boolean
            get() = declaredInManifest && isNonExported && isIsolatedProcessFlagSet && processName.endsWith(":sandbox_media")
    }

    data class QuarantineProbeResult(
        val success: Boolean,
        val manifestStatus: IsolatedManifestStatus,
        val verdict: MediaQuarantineContract.QuarantineVerdict?,
        val layer2Verified: Boolean,
        val summaryRu: String
    )

    fun verifyIsolatedManifestDeclaration(context: Context): IsolatedManifestStatus {
        return try {
            val comp = ComponentName(context, MediaQuarantineService::class.java)
            @Suppress("DEPRECATION")
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getServiceInfo(comp, PackageManager.ComponentInfoFlags.of(0L))
            } else {
                context.packageManager.getServiceInfo(comp, 0)
            }
            val isolated = (info.flags and ServiceInfo.FLAG_ISOLATED_PROCESS) != 0
            val nonExported = !info.exported
            val proc = info.processName.orEmpty()
            val ok = isolated && nonExported && proc.endsWith(":sandbox_media")
            IsolatedManifestStatus(
                declaredInManifest = true,
                isNonExported = nonExported,
                isIsolatedProcessFlagSet = isolated,
                processName = proc,
                summaryRu = if (ok) {
                    ":sandbox_media OK (isolatedProcess=true, exported=false)"
                } else {
                    "Нарушена конфигурация :sandbox_media (isolated=$isolated, exported=${info.exported}, proc=$proc)"
                }
            )
        } catch (e: Exception) {
            IsolatedManifestStatus(
                declaredInManifest = false,
                isNonExported = false,
                isIsolatedProcessFlagSet = false,
                processName = "",
                summaryRu = "Служба :sandbox_media не найдена в манифесте (${e.javaClass.simpleName})"
            )
        }
    }

    fun quarantineBytesThroughSandbox(
        context: Context,
        untrustedBytes: ByteArray,
        mimeHint: String? = null,
        moveMoovToFront: Boolean = ZverPrefs.isMp4FaststartEnabled(context)
    ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
        if (untrustedBytes.isEmpty() || untrustedBytes.size > MediaQuarantineContract.MAX_QUARANTINE_INPUT_BYTES) {
            return ByteArray(0) to MediaQuarantineContract.QuarantineVerdict(
                accepted = false,
                isolatedProcessConfirmed = false,
                sandboxUid = -1,
                formatDetected = if (untrustedBytes.isEmpty()) "EMPTY" else "OVERSIZED",
                metadataBytesStripped = 0,
                faststartApplied = false,
                cleanSizeBytes = 0,
                cleanSha256Hex = "",
                threatReason = if (untrustedBytes.isEmpty()) "Пустой входной поток" else "Файл больше 48 МБ",
                elapsedMs = 0L
            )
        }

        val overrideBinder = testBinderOverride
        if (overrideBinder != null) {
            return transactWithBinder(overrideBinder, untrustedBytes, mimeHint, moveMoovToFront)
        }

        val latch = CountDownLatch(1)
        var boundBinder: IBinder? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                boundBinder = service
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                boundBinder = null
            }
        }

        val intent = Intent(context, MediaQuarantineService::class.java)
        val bindRequested = try {
            context.applicationContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) {
            false
        }

        return try {
            if (!bindRequested || !latch.await(SANDBOX_BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS) || boundBinder == null) {
                ByteArray(0) to MediaQuarantineContract.QuarantineVerdict(
                    accepted = false,
                    isolatedProcessConfirmed = false,
                    sandboxUid = -1,
                    formatDetected = "IPC_TIMEOUT",
                    metadataBytesStripped = 0,
                    faststartApplied = false,
                    cleanSizeBytes = 0,
                    cleanSha256Hex = "",
                    threatReason = "Песочница :sandbox_media не ответила по Binder за ${SANDBOX_BIND_TIMEOUT_MS}мс",
                    elapsedMs = SANDBOX_BIND_TIMEOUT_MS
                )
            } else {
                transactWithBinder(boundBinder!!, untrustedBytes, mimeHint, moveMoovToFront)
            }
        } finally {
            if (bindRequested) {
                try {
                    context.applicationContext.unbindService(conn)
                } catch (_: Exception) {}
            }
        }
    }

    internal fun transactWithBinder(
        binder: IBinder,
        untrustedBytes: ByteArray,
        mimeHint: String?,
        moveMoovToFront: Boolean
    ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
        val inPipe = ParcelFileDescriptor.createPipe()
        val outPipe = ParcelFileDescriptor.createPipe()
        val inRead = inPipe[0]
        val inWrite = inPipe[1]
        val outRead = outPipe[0]
        val outWrite = outPipe[1]

        val writerFuture = pipeIoPool.submit {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(inWrite).use { os ->
                    os.write(untrustedBytes)
                    os.flush()
                }
            } catch (_: Exception) {
                try { inWrite.close() } catch (_: Exception) {}
            }
        }

        val isRobolectricPipe = testBinderOverride != null ||
            Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        if (isRobolectricPipe) {
            try { writerFuture.get(2000L, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        }

        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(MediaQuarantineContract.DESCRIPTOR)
            data.writeFileDescriptor(inRead.fileDescriptor)
            data.writeFileDescriptor(outWrite.fileDescriptor)
            data.writeString(mimeHint)
            data.writeInt(if (moveMoovToFront) 1 else 0)

            val ok = binder.transact(MediaQuarantineContract.TRANSACTION_SANITIZE_MEDIA, data, reply, 0)
            if (!ok) {
                return ByteArray(0) to MediaQuarantineContract.QuarantineVerdict(
                    accepted = false,
                    isolatedProcessConfirmed = false,
                    sandboxUid = -1,
                    formatDetected = "IPC_ERROR",
                    metadataBytesStripped = 0,
                    faststartApplied = false,
                    cleanSizeBytes = 0,
                    cleanSha256Hex = "",
                    threatReason = "Сбой транзакции Binder песочницы",
                    elapsedMs = 0L
                )
            }

            reply.readException()
            val verdict = MediaQuarantineContract.QuarantineVerdict.fromBundle(
                reply.readBundle(MediaQuarantineContract::class.java.classLoader)
            )
            try { outWrite.close() } catch (_: Exception) {}

            val cleanBytes = if (verdict.accepted) {
                ParcelFileDescriptor.AutoCloseInputStream(outRead).use { stream ->
                    MediaQuarantineService.readBoundedStream(
                        stream,
                        MediaQuarantineContract.MAX_QUARANTINE_INPUT_BYTES
                    ) ?: ByteArray(0)
                }
            } else {
                ByteArray(0)
            }

            try { writerFuture.get(2000L, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
            cleanBytes to verdict
        } finally {
            data.recycle()
            reply.recycle()
            try { inRead.close() } catch (_: Exception) {}
            try { outWrite.close() } catch (_: Exception) {}
            try { outRead.close() } catch (_: Exception) {}
        }
    }

    /**
     * Layer 2 Host Verification & Encryption:
     * Validates Layer 1 digest, bounds/re-encodes images (canonical Bitmap clean pass),
     * audits MP4 (0 metadata bytes), enforces StorageBudget, and writes into GhostCryptoVault.
     */
    fun admitCleanMediaToVault(
        context: Context,
        cleanBytes: ByteArray,
        verdict: MediaQuarantineContract.QuarantineVerdict,
        targetProfile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile
    ): MediaQuarantineContract.Layer2AdmissionResult {
        if (!verdict.accepted || cleanBytes.isEmpty()) {
            return MediaQuarantineContract.Layer2AdmissionResult(
                admitted = false,
                vaultFileName = null,
                isVideo = verdict.formatDetected == "MP4",
                layer1Verdict = verdict,
                layer2CleanBytesCount = 0,
                layer2NoteRu = verdict.threatReason ?: "Отклонено Слоем 1 песочницы"
            )
        }

        val actualSha = MediaQuarantineService.sha256Hex(cleanBytes)
        if (!actualSha.equals(verdict.cleanSha256Hex, ignoreCase = true)) {
            return MediaQuarantineContract.Layer2AdmissionResult(
                admitted = false,
                vaultFileName = null,
                isVideo = verdict.formatDetected == "MP4",
                layer1Verdict = verdict,
                layer2CleanBytesCount = 0,
                layer2NoteRu = "Сбой целостности SHA-256 между Слоем 1 и Хостом"
            )
        }

        val isVideo = verdict.formatDetected == "MP4"
        var finalBytes: ByteArray? = null
        return try {
            finalBytes = if (isVideo) {
                val mp4Audit = Mp4Sanitizer.auditMp4(cleanBytes)
                if (mp4Audit.metadataBytes > 0) {
                    return MediaQuarantineContract.Layer2AdmissionResult(
                        admitted = false,
                        vaultFileName = null,
                        isVideo = true,
                        layer1Verdict = verdict,
                        layer2CleanBytesCount = 0,
                        layer2NoteRu = "Слой 2 обнаружил остаточные метаданные MP4 (${mp4Audit.metadataBytes} Б)"
                    )
                }
                cleanBytes.clone()
            } else {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(cleanBytes, 0, cleanBytes.size, boundsOpts)
                val w = boundsOpts.outWidth
                val h = boundsOpts.outHeight
                if (w <= 0 || h <= 0 ||
                    w > MediaQuarantineContract.MAX_IMAGE_DIMENSION ||
                    h > MediaQuarantineContract.MAX_IMAGE_DIMENSION ||
                    w.toLong() * h.toLong() > MediaQuarantineContract.MAX_IMAGE_PIXELS
                ) {
                    return MediaQuarantineContract.Layer2AdmissionResult(
                        admitted = false,
                        vaultFileName = null,
                        isVideo = false,
                        layer1Verdict = verdict,
                        layer2CleanBytesCount = 0,
                        layer2NoteRu = "Слой 2 отклонил невалидный или чрезмерный кадр (${w}x${h})"
                    )
                }
                val bmp = BitmapFactory.decodeByteArray(cleanBytes, 0, cleanBytes.size)
                    ?: return MediaQuarantineContract.Layer2AdmissionResult(
                        admitted = false,
                        vaultFileName = null,
                        isVideo = false,
                        layer1Verdict = verdict,
                        layer2CleanBytesCount = 0,
                        layer2NoteRu = "Слой 2 не смог канонически декодировать изображение"
                    )
                ExifStripper.processBitmapClean(
                    sourceBitmap = bmp,
                    recycleSource = true,
                    preset = ZverPrefs.getCompressionPreset(context),
                    antiPrnu = false
                ).cleanBytes
            }

            StorageBudget.requireSpaceForOperation(
                context = context,
                requiredOperationBytes = finalBytes.size.toLong() + 8192L,
                operationLabel = "импорт из карантина"
            )

            val prevProfile = GhostCryptoVault.activeProfile
            val vaultFile = try {
                GhostCryptoVault.activeProfile = targetProfile
                GhostCryptoVault.encryptBytesToVault(
                    context = context,
                    plainBytes = finalBytes,
                    prefix = if (isVideo) GhostCryptoVault.MEDIA_VIDEO else GhostCryptoVault.MEDIA_PHOTO
                )
            } finally {
                GhostCryptoVault.activeProfile = prevProfile
            }

            MediaQuarantineContract.Layer2AdmissionResult(
                admitted = true,
                vaultFileName = vaultFile.name,
                isVideo = isVideo,
                layer1Verdict = verdict,
                layer2CleanBytesCount = finalBytes.size,
                layer2NoteRu = "Слой 1 (${verdict.formatDetected}, -${verdict.metadataBytesStripped} Б) + Слой 2 -> ${vaultFile.name}"
            )
        } catch (e: Exception) {
            MediaQuarantineContract.Layer2AdmissionResult(
                admitted = false,
                vaultFileName = null,
                isVideo = isVideo,
                layer1Verdict = verdict,
                layer2CleanBytesCount = 0,
                layer2NoteRu = "Ошибка Слоя 2 / Сейфа: ${e.message}"
            )
        } finally {
            finalBytes?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    fun importUriThroughTwoLayerQuarantine(
        context: Context,
        uri: Uri,
        targetProfile: GhostCryptoVault.VaultProfile = GhostCryptoVault.activeProfile
    ): MediaQuarantineContract.Layer2AdmissionResult {
        val mime = context.contentResolver.getType(uri)
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            MediaQuarantineService.readBoundedStream(
                stream,
                MediaQuarantineContract.MAX_QUARANTINE_INPUT_BYTES
            )
        } ?: return MediaQuarantineContract.Layer2AdmissionResult(
            admitted = false,
            vaultFileName = null,
            isVideo = mime?.startsWith("video/") == true,
            layer1Verdict = MediaQuarantineContract.QuarantineVerdict(
                accepted = false,
                isolatedProcessConfirmed = false,
                sandboxUid = -1,
                formatDetected = "READ_ERR",
                metadataBytesStripped = 0,
                faststartApplied = false,
                cleanSizeBytes = 0,
                cleanSha256Hex = "",
                threatReason = "Файл недоступен или превышает лимит 48 МБ",
                elapsedMs = 0L
            ),
            layer2CleanBytesCount = 0,
            layer2NoteRu = "Не удалось прочитать файл через Photo Picker"
        )

        return try {
            val (cleanBytes, verdict) = quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = raw,
                mimeHint = mime,
                moveMoovToFront = ZverPrefs.isMp4FaststartEnabled(context)
            )
            try {
                admitCleanMediaToVault(
                    context = context,
                    cleanBytes = cleanBytes,
                    verdict = verdict,
                    targetProfile = targetProfile
                )
            } finally {
                Arrays.fill(cleanBytes, 0.toByte())
            }
        } finally {
            Arrays.fill(raw, 0.toByte())
        }
    }

    fun runQuarantineSelfProbe(context: Context): QuarantineProbeResult {
        val manifest = verifyIsolatedManifestDeclaration(context)
        val dirtyJpeg = buildSyntheticDirtyJpegProbe()
        val (cleanBytes, verdict) = quarantineBytesThroughSandbox(
            context = context,
            untrustedBytes = dirtyJpeg,
            mimeHint = "image/jpeg",
            moveMoovToFront = false
        )
        val layer2Ok = verdict.accepted &&
            verdict.metadataBytesStripped > 0 &&
            cleanBytes.isNotEmpty() &&
            MediaQuarantineService.sha256Hex(cleanBytes).equals(verdict.cleanSha256Hex, ignoreCase = true) &&
            ExifStripper.auditBytes(cleanBytes).metadataBytes == 0

        val overallOk = manifest.isStrictlyIsolated && layer2Ok
        val summary = buildString {
            append(manifest.summaryRu)
            append(" | Слой 1: -${verdict.metadataBytesStripped} Б EXIF/COM")
            append(" | SHA256+Audit: ${if (layer2Ok) "OK" else "FAIL"}")
        }
        return QuarantineProbeResult(
            success = overallOk,
            manifestStatus = manifest,
            verdict = verdict,
            layer2Verified = layer2Ok,
            summaryRu = summary
        )
    }

    internal fun buildSyntheticDirtyJpegProbe(): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF00FF66.toInt())
        val baseOut = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, baseOut)
        bmp.recycle()
        val baseJpeg = baseOut.toByteArray()
        if (baseJpeg.size < 4) return baseJpeg

        val fakeExifPayload = "Exif\u0000\u0000Redmi13C-GPS-PROBE".toByteArray(Charsets.US_ASCII)
        val comPayload = "ZVER_QUARANTINE_PROBE_COMMENT".toByteArray(Charsets.US_ASCII)
        val out = ByteArrayOutputStream(baseJpeg.size + 80)
        out.write(baseJpeg, 0, 2) // SOI
        // Inject APP1
        val app1Len = fakeExifPayload.size + 2
        out.write(0xFF)
        out.write(0xE1)
        out.write((app1Len ushr 8) and 0xFF)
        out.write(app1Len and 0xFF)
        out.write(fakeExifPayload)
        // Inject COM
        val comLen = comPayload.size + 2
        out.write(0xFF)
        out.write(0xFE)
        out.write((comLen ushr 8) and 0xFF)
        out.write(comLen and 0xFF)
        out.write(comPayload)
        // Remainder of JPEG
        out.write(baseJpeg, 2, baseJpeg.size - 2)
        return out.toByteArray()
    }
}
