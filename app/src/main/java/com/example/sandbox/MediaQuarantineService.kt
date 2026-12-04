package com.example.sandbox

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * MediaQuarantineService (Часть Л, Слой 1):
 * Runs inside `:sandbox_media` with `android:isolatedProcess="true"` and `android:exported="false"`.
 * Has ZERO access to KeyStore, Vault PINs, app private storage, or network.
 * Parses untrusted image/video byte streams strictly inside the sandbox, checks anti-bomb bounds,
 * strips JPEG/PNG/WebP/MP4 metadata + applies MP4 Faststart, and returns clean bytes via pipe FD.
 */
class MediaQuarantineService : Service() {

    private val ioPool = Executors.newCachedThreadPool()

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(MediaQuarantineContract.DESCRIPTOR)
                return true
            }
            if (code != MediaQuarantineContract.TRANSACTION_SANITIZE_MEDIA) {
                return super.onTransact(code, data, reply, flags)
            }
            data.enforceInterface(MediaQuarantineContract.DESCRIPTOR)
            val inPfd = data.readFileDescriptor()
            val outPfd = data.readFileDescriptor()
            val mimeHint = data.readString()
            val moveMoovToFront = data.readInt() != 0

            val verdict: MediaQuarantineContract.QuarantineVerdict
            val cleanBytes: ByteArray
            if (inPfd == null || outPfd == null) {
                try { inPfd?.close() } catch (_: Exception) {}
                try { outPfd?.close() } catch (_: Exception) {}
                cleanBytes = ByteArray(0)
                verdict = MediaQuarantineContract.QuarantineVerdict(
                    accepted = false,
                    isolatedProcessConfirmed = isIsolatedSafe(),
                    sandboxUid = Process.myUid(),
                    formatDetected = "NONE",
                    metadataBytesStripped = 0,
                    faststartApplied = false,
                    cleanSizeBytes = 0,
                    cleanSha256Hex = "",
                    threatReason = "Отсутствуют дескрипторы потока карантина",
                    elapsedMs = 0L
                )
            } else {
                val inputBytes = readBoundedFromPfd(
                    inPfd,
                    MediaQuarantineContract.MAX_QUARANTINE_INPUT_BYTES
                )
                if (inputBytes == null) {
                    cleanBytes = ByteArray(0)
                    verdict = MediaQuarantineContract.QuarantineVerdict(
                        accepted = false,
                        isolatedProcessConfirmed = isIsolatedSafe(),
                        sandboxUid = Process.myUid(),
                        formatDetected = "OVERSIZED",
                        metadataBytesStripped = 0,
                        faststartApplied = false,
                        cleanSizeBytes = 0,
                        cleanSha256Hex = "",
                        threatReason = "Превышен безопасный лимит размера карантина (48 МБ)",
                        elapsedMs = 0L
                    )
                    try { outPfd.close() } catch (_: Exception) {}
                } else {
                    val (sanitized, v) = sanitizeUntrustedBytes(
                        rawBytes = inputBytes,
                        mimeHint = mimeHint,
                        moveMoovToFront = moveMoovToFront
                    )
                    cleanBytes = sanitized
                    verdict = v
                    if (!v.accepted || cleanBytes.isEmpty()) {
                        try { outPfd.close() } catch (_: Exception) {}
                    } else if (
                        android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                        cleanBytes.size <= 4096
                    ) {
                        try {
                            ParcelFileDescriptor.AutoCloseOutputStream(outPfd).use { os ->
                                os.write(cleanBytes)
                                os.flush()
                            }
                        } catch (_: Exception) {
                            try { outPfd.close() } catch (_: Exception) {}
                        }
                    } else {
                        ioPool.execute {
                            try {
                                ParcelFileDescriptor.AutoCloseOutputStream(outPfd).use { os ->
                                    os.write(cleanBytes)
                                    os.flush()
                                }
                            } catch (_: Exception) {
                                try { outPfd.close() } catch (_: Exception) {}
                            }
                        }
                    }
                }
            }

            reply?.writeNoException()
            reply?.writeBundle(verdict.toBundle())
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        ioPool.shutdownNow()
    }

    companion object {
        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )

        private val PNG_STRIPPED_CHUNKS = setOf(
            "eXIf", "tEXt", "zTXt", "iTXt", "tIME", "pHYs", "iCCP"
        )

        private fun isIsolatedSafe(): Boolean {
            return try {
                Process.isIsolated()
            } catch (_: Throwable) {
                false
            }
        }

        private fun readBoundedFromPfd(pfd: ParcelFileDescriptor, maxBytes: Int): ByteArray? {
            return try {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { stream ->
                    readBoundedStream(stream, maxBytes)
                }
            } catch (_: Exception) {
                ByteArray(0)
            }
        }

        internal fun readBoundedStream(stream: InputStream, maxBytes: Int): ByteArray? {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        fun sanitizeUntrustedBytes(
            rawBytes: ByteArray,
            mimeHint: String? = null,
            moveMoovToFront: Boolean = true
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            val startMs = System.currentTimeMillis()
            val isolated = isIsolatedSafe()
            val uid = try { Process.myUid() } catch (_: Throwable) { -1 }

            fun reject(format: String, reason: String): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
                return ByteArray(0) to MediaQuarantineContract.QuarantineVerdict(
                    accepted = false,
                    isolatedProcessConfirmed = isolated,
                    sandboxUid = uid,
                    formatDetected = format,
                    metadataBytesStripped = 0,
                    faststartApplied = false,
                    cleanSizeBytes = 0,
                    cleanSha256Hex = "",
                    threatReason = reason,
                    elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                )
            }

            if (rawBytes.size < 12) {
                return reject("TOO_SMALL", "Файл слишком мал или пуст (${rawBytes.size} Б)")
            }
            if (rawBytes.size > MediaQuarantineContract.MAX_QUARANTINE_INPUT_BYTES) {
                return reject("OVERSIZED", "Размер превышает лимит песочницы 48 МБ")
            }

            return when {
                isJpeg(rawBytes) -> sanitizeJpeg(rawBytes, startMs, isolated, uid, ::reject)
                isPng(rawBytes) -> sanitizePng(rawBytes, startMs, isolated, uid, ::reject)
                isWebp(rawBytes) -> sanitizeWebp(rawBytes, startMs, isolated, uid, ::reject)
                isMp4(rawBytes) -> sanitizeMp4(rawBytes, moveMoovToFront, startMs, isolated, uid, ::reject)
                else -> reject("UNKNOWN", "Неподдерживаемая сигнатура (${mimeHint ?: "bin"})")
            }
        }

        private fun isJpeg(b: ByteArray): Boolean =
            b.size >= 4 && (b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xFF) == 0xD8

        private fun isPng(b: ByteArray): Boolean {
            if (b.size < 24) return false
            for (i in PNG_MAGIC.indices) {
                if (b[i] != PNG_MAGIC[i]) return false
            }
            return true
        }

        private fun isWebp(b: ByteArray): Boolean =
            b.size >= 16 &&
                b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() &&
                b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
                b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() &&
                b[10] == 'B'.code.toByte() && b[11] == 'P'.code.toByte()

        private fun isMp4(b: ByteArray): Boolean {
            if (b.size < 16) return false
            return b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() &&
                b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte()
        }

        private inline fun sanitizeJpeg(
            raw: ByteArray,
            startMs: Long,
            isolated: Boolean,
            uid: Int,
            reject: (String, String) -> Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict>
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            val dims = parseJpegSofDimensions(raw)
                ?: return reject("JPEG", "Повреждён заголовок JPEG (нет SOF-маркера)")
            val (w, h) = dims
            if (exceedsDimensionBudget(w, h)) {
                return reject("JPEG", "Анти-бомба: JPEG ${w}x${h} превышает безопасный порог")
            }
            val clean = try {
                ExifStripper.stripJpegSegments(raw)
            } catch (e: Exception) {
                return reject("JPEG", "Ошибка разбора JPEG: ${e.message}")
            }
            return accept("JPEG", raw.size, clean, faststart = false, startMs, isolated, uid)
        }

        private inline fun sanitizePng(
            raw: ByteArray,
            startMs: Long,
            isolated: Boolean,
            uid: Int,
            reject: (String, String) -> Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict>
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            val out = ByteArrayOutputStream(raw.size)
            out.write(raw, 0, 8)
            var p = 8
            var sawIhdr = false
            var sawIdat = false
            var sawIend = false
            while (p + 12 <= raw.size) {
                val len = readBeInt(raw, p)
                if (len < 0 || p.toLong() + 12L + len.toLong() > raw.size.toLong()) {
                    return reject("PNG", "Повреждённый PNG-блок (длина=$len)")
                }
                val type = String(raw, p + 4, 4, Charsets.US_ASCII)
                if (type == "IHDR") {
                    if (len < 13) return reject("PNG", "Битый IHDR в PNG")
                    val w = readBeInt(raw, p + 8)
                    val h = readBeInt(raw, p + 12)
                    if (exceedsDimensionBudget(w, h)) {
                        return reject("PNG", "Анти-бомба: PNG ${w}x${h} превышает безопасный порог")
                    }
                    sawIhdr = true
                }
                if (type == "IDAT") sawIdat = true
                if (type == "IEND") sawIend = true

                if (type !in PNG_STRIPPED_CHUNKS) {
                    out.write(raw, p, 12 + len)
                }
                p += 12 + len
                if (type == "IEND") break
            }
            if (!sawIhdr || !sawIdat || !sawIend) {
                return reject("PNG", "Неполная структура PNG (IHDR=$sawIhdr, IDAT=$sawIdat, IEND=$sawIend)")
            }
            val clean = out.toByteArray()
            return accept("PNG", raw.size, clean, faststart = false, startMs, isolated, uid)
        }

        private inline fun sanitizeWebp(
            raw: ByteArray,
            startMs: Long,
            isolated: Boolean,
            uid: Int,
            reject: (String, String) -> Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict>
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            val dims = parseWebpDimensions(raw)
                ?: return reject("WEBP", "Повреждённый заголовок WebP (нет кадра VP8/VP8L/VP8X)")
            val (w, h) = dims
            if (exceedsDimensionBudget(w, h)) {
                return reject("WEBP", "Анти-бомба: WebP ${w}x${h} превышает безопасный порог")
            }
            val clean = ExifStripper.stripWebpMetadataChunks(raw)
            return accept("WEBP", raw.size, clean, faststart = false, startMs, isolated, uid)
        }

        private inline fun sanitizeMp4(
            raw: ByteArray,
            moveMoovToFront: Boolean,
            startMs: Long,
            isolated: Boolean,
            uid: Int,
            reject: (String, String) -> Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict>
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            if (!hasValidMp4Boxes(raw)) {
                return reject("MP4", "Повреждённый MP4-контейнер (отсутствует moov или битые атомы)")
            }
            val clean = Mp4Sanitizer.sanitizeMp4Bytes(raw, moveMoovToFront = moveMoovToFront)
            val faststart = Mp4Sanitizer.isMoovBeforeMdat(clean)
            return accept("MP4", raw.size, clean, faststart = faststart, startMs, isolated, uid)
        }

        private fun accept(
            format: String,
            origSize: Int,
            clean: ByteArray,
            faststart: Boolean,
            startMs: Long,
            isolated: Boolean,
            uid: Int
        ): Pair<ByteArray, MediaQuarantineContract.QuarantineVerdict> {
            val sha = sha256Hex(clean)
            val stripped = (origSize - clean.size).coerceAtLeast(0)
            return clean to MediaQuarantineContract.QuarantineVerdict(
                accepted = true,
                isolatedProcessConfirmed = isolated,
                sandboxUid = uid,
                formatDetected = format,
                metadataBytesStripped = stripped,
                faststartApplied = faststart,
                cleanSizeBytes = clean.size,
                cleanSha256Hex = sha,
                threatReason = null,
                elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            )
        }

        private fun exceedsDimensionBudget(w: Int, h: Int): Boolean {
            if (w <= 0 || h <= 0) return true
            if (w > MediaQuarantineContract.MAX_IMAGE_DIMENSION || h > MediaQuarantineContract.MAX_IMAGE_DIMENSION) {
                return true
            }
            return w.toLong() * h.toLong() > MediaQuarantineContract.MAX_IMAGE_PIXELS
        }

        private fun parseJpegSofDimensions(b: ByteArray): Pair<Int, Int>? {
            var p = 2
            while (p + 3 < b.size) {
                if ((b[p].toInt() and 0xFF) != 0xFF) {
                    p++
                    continue
                }
                while (p < b.size && (b[p].toInt() and 0xFF) == 0xFF) p++
                if (p >= b.size) break
                val marker = b[p].toInt() and 0xFF
                p++
                if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD9) continue
                if (marker == 0xDA) break
                if (p + 1 >= b.size) break
                val len = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)
                if (len < 2 || p + len > b.size) break
                val isSof = marker in 0xC0..0xC3 || marker in 0xC5..0xC7 ||
                    marker in 0xC9..0xCB || marker in 0xCD..0xCF
                if (isSof && len >= 7) {
                    val h = ((b[p + 3].toInt() and 0xFF) shl 8) or (b[p + 4].toInt() and 0xFF)
                    val w = ((b[p + 5].toInt() and 0xFF) shl 8) or (b[p + 6].toInt() and 0xFF)
                    return w to h
                }
                p += len
            }
            return null
        }

        private fun parseWebpDimensions(b: ByteArray): Pair<Int, Int>? {
            var p = 12
            while (p + 8 <= b.size) {
                val tag = String(b, p, 4, Charsets.US_ASCII)
                val size = readLeInt(b, p + 4)
                if (size < 0 || p.toLong() + 8L + size.toLong() > b.size.toLong()) return null
                if (tag == "VP8X" && size >= 10) {
                    val wMinus1 = (b[p + 12].toInt() and 0xFF) or
                        ((b[p + 13].toInt() and 0xFF) shl 8) or
                        ((b[p + 14].toInt() and 0xFF) shl 16)
                    val hMinus1 = (b[p + 15].toInt() and 0xFF) or
                        ((b[p + 16].toInt() and 0xFF) shl 8) or
                        ((b[p + 17].toInt() and 0xFF) shl 16)
                    return (wMinus1 + 1) to (hMinus1 + 1)
                }
                if (tag == "VP8 " && size >= 10) {
                    val startCode = (b[p + 11].toInt() and 0xFF) == 0x9D &&
                        (b[p + 12].toInt() and 0xFF) == 0x01 &&
                        (b[p + 13].toInt() and 0xFF) == 0x2A
                    if (startCode) {
                        val w = ((b[p + 14].toInt() and 0xFF) or ((b[p + 15].toInt() and 0xFF) shl 8)) and 0x3FFF
                        val h = ((b[p + 16].toInt() and 0xFF) or ((b[p + 17].toInt() and 0xFF) shl 8)) and 0x3FFF
                        return w to h
                    }
                }
                if (tag == "VP8L" && size >= 5 && (b[p + 8].toInt() and 0xFF) == 0x2F) {
                    val bits = readLeInt(b, p + 9)
                    val w = (bits and 0x3FFF) + 1
                    val h = ((bits ushr 14) and 0x3FFF) + 1
                    return w to h
                }
                p += 8 + size + (size and 1)
            }
            return null
        }

        private fun hasValidMp4Boxes(b: ByteArray): Boolean {
            var p = 0L
            var hasFtyp = false
            var hasMoov = false
            while (p + 8L <= b.size.toLong()) {
                val boxSize = readBeUint32(b, p.toInt())
                val type = String(b, p.toInt() + 4, 4, Charsets.US_ASCII)
                val effectiveSize = if (boxSize == 1L && p + 16L <= b.size.toLong()) {
                    val hi = readBeUint32(b, p.toInt() + 8)
                    val lo = readBeUint32(b, p.toInt() + 12)
                    (hi shl 32) or lo
                } else {
                    boxSize
                }
                if (effectiveSize < 8L || p + effectiveSize > b.size.toLong()) return false
                if (type == "ftyp") hasFtyp = true
                if (type == "moov") hasMoov = true
                p += effectiveSize
            }
            return hasFtyp && hasMoov && p == b.size.toLong()
        }

        private fun readBeInt(b: ByteArray, off: Int): Int {
            return ((b[off].toInt() and 0xFF) shl 24) or
                ((b[off + 1].toInt() and 0xFF) shl 16) or
                ((b[off + 2].toInt() and 0xFF) shl 8) or
                (b[off + 3].toInt() and 0xFF)
        }

        private fun readBeUint32(b: ByteArray, off: Int): Long {
            return readBeInt(b, off).toLong() and 0xFFFF_FFFFL
        }

        private fun readLeInt(b: ByteArray, off: Int): Int {
            return (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)
        }

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
