package com.example.security

import android.content.Context
import com.example.assist.ByokManager
import com.example.crypto.GhostCryptoVault

/**
 * ScreenStealthGuard (Часть Л):
 * Unified panic handler for Android 14+ screenshot capture (`Activity.ScreenCaptureCallback`)
 * and Android 15+ active screen recording (`WindowManager.addScreenRecordingCallback`).
 *
 * Strictly non-destructive to `.gcf` / `storage_block.bin` Vault disk files so accidental
 * system screenshots never wipe encrypted archives. When `screenRecBlock` is OFF and the
 * Vault dialog is closed, triggers remain disarmed so normal user screenshots work.
 */
object ScreenStealthGuard {

    enum class ScreenPanicMode(val labelRu: String, val shortRu: String) {
        BLACKOUT_ONLY("Только стелс-экран", "Стелс-экран"),
        STEALTH_LOCK_VAULT("Стелс + Блок Сейфа", "Стелс + Блок"),
        PANIC_RAM_SHRED("Стелс + Блок + Зачистка ОЗУ", "Стелс + ОЗУ-сброс")
    }

    data class StealthPanicOutcome(
        val triggered: Boolean,
        val reason: String,
        val modeApplied: ScreenPanicMode,
        val sessionLocked: Boolean,
        val ramShotsCleared: Int,
        val clipboardCleared: Boolean,
        val summaryRu: String
    )

    data class ScreenStealthStatus(
        val mode: ScreenPanicMode,
        val globalBlockEnabled: Boolean,
        val activeRecordingDetected: Boolean,
        val captureDetectionCount: Int,
        val recordingDetectionCount: Int,
        val lastEventTimestampMs: Long,
        val lastActionSummary: String
    )

    @Volatile
    private var captureDetectionCount: Int = 0

    @Volatile
    private var recordingDetectionCount: Int = 0

    @Volatile
    private var lastCaptureDetectedMs: Long = 0L

    @Volatile
    private var lastRecordingDetectedMs: Long = 0L

    @Volatile
    private var activeRecordingDetected: Boolean = false

    @Volatile
    private var lastActionSummary: String = "Ожидание (срабатываний: 0)"

    fun isStealthTriggerArmed(context: Context, vaultForceSecure: Boolean): Boolean {
        return vaultForceSecure || ZverPrefs.isScreenRecBlockEnabled(context)
    }

    fun handleScreenshotCapture(
        context: Context,
        vaultForceSecure: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        onStealthBlackout: (() -> Unit)? = null,
        onLockToCamouflage: (() -> Unit)? = null
    ): StealthPanicOutcome {
        return executeStealthResponse(
            context = context,
            isRecordingEvent = false,
            vaultForceSecure = vaultForceSecure,
            nowMs = nowMs,
            onStealthBlackout = onStealthBlackout,
            onLockToCamouflage = onLockToCamouflage
        )
    }

    fun handleScreenRecordingState(
        context: Context,
        isRecordingVisible: Boolean,
        vaultForceSecure: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        onStealthBlackout: (() -> Unit)? = null,
        onLockToCamouflage: (() -> Unit)? = null
    ): StealthPanicOutcome {
        val armed = isStealthTriggerArmed(context, vaultForceSecure)
        activeRecordingDetected = isRecordingVisible && armed
        if (!isRecordingVisible) {
            val mode = ZverPrefs.getScreenPanicMode(context)
            return StealthPanicOutcome(
                triggered = false,
                reason = "recording_stopped",
                modeApplied = mode,
                sessionLocked = false,
                ramShotsCleared = 0,
                clipboardCleared = false,
                summaryRu = "Запись экрана остановлена"
            )
        }
        return executeStealthResponse(
            context = context,
            isRecordingEvent = true,
            vaultForceSecure = vaultForceSecure,
            nowMs = nowMs,
            onStealthBlackout = onStealthBlackout,
            onLockToCamouflage = onLockToCamouflage
        )
    }

    private fun executeStealthResponse(
        context: Context,
        isRecordingEvent: Boolean,
        vaultForceSecure: Boolean,
        nowMs: Long,
        onStealthBlackout: (() -> Unit)?,
        onLockToCamouflage: (() -> Unit)?
    ): StealthPanicOutcome {
        val mode = ZverPrefs.getScreenPanicMode(context)
        if (!isStealthTriggerArmed(context, vaultForceSecure)) {
            return StealthPanicOutcome(
                triggered = false,
                reason = if (isRecordingEvent) "recording_disarmed" else "capture_disarmed",
                modeApplied = mode,
                sessionLocked = false,
                ramShotsCleared = 0,
                clipboardCleared = false,
                summaryRu = "Щит записи/скриншотов выключен — игнор"
            )
        }

        if (isRecordingEvent) {
            recordingDetectionCount++
            lastRecordingDetectedMs = nowMs
        } else {
            captureDetectionCount++
            lastCaptureDetectedMs = nowMs
        }

        var sessionLocked = false
        var ramCleared = 0
        var clipCleared = false

        when (mode) {
            ScreenPanicMode.BLACKOUT_ONLY -> {
                onStealthBlackout?.invoke()
            }
            ScreenPanicMode.STEALTH_LOCK_VAULT -> {
                GhostCryptoVault.lockSession()
                ByokManager.clearSessionMemory()
                SentinelEngine.clearSession()
                clipCleared = SecureClipboard.clearIfOwned(context)
                sessionLocked = true
                onStealthBlackout?.invoke()
                onLockToCamouflage?.invoke()
            }
            ScreenPanicMode.PANIC_RAM_SHRED -> {
                GhostCryptoVault.lockSession()
                ramCleared = GhostCryptoVault.clearRamShots()
                ByokManager.clearSessionMemory()
                SentinelEngine.clearSession()
                clipCleared = SecureClipboard.clearIfOwned(context)
                sessionLocked = true
                onStealthBlackout?.invoke()
                onLockToCamouflage?.invoke()
            }
        }

        val eventName = if (isRecordingEvent) "ЗАПИСЬ ЭКРАНА" else "СКРИНШОТ"
        val summary = "$eventName -> ${mode.shortRu}" +
            if (sessionLocked) " (Сейф закрыт" + (if (ramCleared > 0) ", ОЗУ -$ramCleared" else "") + ")" else ""
        lastActionSummary = summary
        ZverPrefs.recordLastScreenPanicSummary(context, summary)

        return StealthPanicOutcome(
            triggered = true,
            reason = if (isRecordingEvent) "screen_recording_visible" else "screen_capture_detected",
            modeApplied = mode,
            sessionLocked = sessionLocked,
            ramShotsCleared = ramCleared,
            clipboardCleared = clipCleared,
            summaryRu = summary
        )
    }

    fun getStatus(context: Context): ScreenStealthStatus {
        val persisted = ZverPrefs.getLastScreenPanicSummary(context)
        return ScreenStealthStatus(
            mode = ZverPrefs.getScreenPanicMode(context),
            globalBlockEnabled = ZverPrefs.isScreenRecBlockEnabled(context),
            activeRecordingDetected = activeRecordingDetected,
            captureDetectionCount = captureDetectionCount,
            recordingDetectionCount = recordingDetectionCount,
            lastEventTimestampMs = maxOf(lastCaptureDetectedMs, lastRecordingDetectedMs),
            lastActionSummary = persisted ?: lastActionSummary
        )
    }

    fun resetForTest() {
        captureDetectionCount = 0
        recordingDetectionCount = 0
        lastCaptureDetectedMs = 0L
        lastRecordingDetectedMs = 0L
        activeRecordingDetected = false
        lastActionSummary = "Ожидание (срабатываний: 0)"
    }
}
