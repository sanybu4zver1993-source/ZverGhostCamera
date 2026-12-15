package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.camera.ExifStripper
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * ZverPrefs:
 * Lightweight local tactical configuration + security automation policies + CyberVisor pulse metrics.
 */
object ZverPrefs {
    private const val PREFS_NAME = "zver_tactical_prefs"

    private const val KEY_COMPRESSION_PRESET = "compression_preset"
    private const val KEY_ANTI_PRNU = "anti_prnu_enabled"
    private const val KEY_RAM_ONLY = "ram_only_mode"
    private const val KEY_PIN_SCRAMBLE = "pin_scramble_enabled"
    private const val KEY_SNATCH_PROTECTION = "snatch_protection_enabled"
    private const val KEY_FLIP_DISGUISE = "flip_disguise_enabled"
    private const val KEY_MUTE_VIDEO_AUDIO = "mute_video_audio"
    private const val KEY_SCREEN_REC_BLOCK = "screen_rec_block_v2"
    private const val KEY_AUTO_LOCK_BG = "auto_lock_on_background"

    private const val KEY_DEAD_MAN_DAYS = "dead_man_days"
    private const val KEY_LAST_ACTIVITY_MS = "last_activity_epoch_ms"
    private const val KEY_FAILED_PIN_ATTEMPTS = "failed_pin_attempts"
    private const val KEY_MAX_FAILED_PIN_WIPE = "max_failed_pin_wipe"
    private const val KEY_LOCKOUT_UNTIL_MS = "pin_lockout_until_ms"

    private const val KEY_LAST_PULSE_BPM = "visor_last_pulse_bpm"
    private const val KEY_LAST_PULSE_TS = "visor_last_pulse_ts"
    private const val KEY_LAST_HRV_MS = "visor_last_hrv_ms"
    private const val KEY_PHOTO_IQ_PROFILE = "photo_iq_profile"
    private const val KEY_ZOOM_IQ_ENABLED = "zoom_iq_enabled"
    private const val KEY_ZEBRA_THRESHOLD = "zebra_luma_threshold"
    private const val KEY_SMART_COMPRESSION = "smart_compression_enabled"
    private const val KEY_MULTI_FRAME_MODE = "multi_frame_stack_mode"
    private const val KEY_VOLUME_KEY_ACTION = "volume_key_action"
    private const val KEY_GYRO_EIS_ENABLED = "gyro_eis_lite_enabled"
    private const val KEY_TIMELAPSE_INTERVAL_MS = "timelapse_interval_ms"
    private const val KEY_LAST_CRASH_BREADCRUMB = "last_crash_breadcrumb"
    private const val KEY_SENTINEL_LINGER_SEC = "sentinel_linger_sec"
    private const val KEY_SENTINEL_COOLDOWN_SEC = "sentinel_cooldown_sec"
    private const val KEY_SENTINEL_MOTION_PCT = "sentinel_motion_pct"
    private const val KEY_SENTINEL_KNOCK = "sentinel_knock_enabled"
    private const val KEY_SENTINEL_NIGHT_CLAHE = "sentinel_night_clahe"
    private const val KEY_SENTINEL_AI_TRIAGE = "sentinel_ai_triage"
    private const val KEY_SENTINEL_TWO_STAGE_CROP = "sentinel_two_stage_crop"
    private const val KEY_EXTERNAL_BRIDGE_ENABLED = "external_bridge_enabled"
    private const val KEY_GCF3_ENVELOPE_ENABLED = "gcf3_envelope_enabled"
    private const val KEY_MP4_FASTSTART_ENABLED = "mp4_faststart_enabled"
    private const val KEY_MONO_ALLOCATION_MODE = "mono_allocation_mode"
    private const val KEY_OPSEC_BASELINE_JSON = "opsec_baseline_json"
    private const val KEY_SCREEN_PANIC_MODE = "screen_panic_mode"
    private const val KEY_LAST_SCREEN_PANIC_SUMMARY = "last_screen_panic_summary"
    private const val KEY_ZVB2_PQ_ENABLED = "zvb2_pq_enabled"
    private const val KEY_ZVB2_PEER_XWING_PK = "zvb2_peer_xwing_pk"
    private const val KEY_ALWAYS_CALCULATOR_GATE = "always_calculator_gate_enabled"
    private const val KEY_AUTOMATION_ENABLED = "external_automation_enabled"
    private const val KEY_AUTOMATION_TOKEN_CT = "automation_token_ct"
    private const val KEY_AUTOMATION_TOKEN_IV = "automation_token_iv"
    private const val KEY_ALIAS_AUTOMATION_TOKEN = "ks_zver_automation_token"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_GCM = "AES/GCM/NoPadding"

    @Volatile
    internal var testTokenAesKeyProvider: ((String) -> SecretKey)? = null

    private val tokenRandom = SecureRandom()
    private val pathScrubRegex = Regex("""/(?:data|storage|sdcard|mnt|system|vendor)/[^\s,;:\)\]"']+""")
    private val googleKeyRegex = Regex("""AIza[0-9A-Za-z_-]{12,}""")
    private val prefixedSecretRegex = Regex("""\b(?:sk|rk|pk|gsk|xai|nvapi|hf)[_-][0-9A-Za-z_-]{10,}\b""")
    private val keyValueSecretRegex = Regex(
        """(?i)\b(token|api[_-]?key|secret|pin|password|authorization|bearer)\b\s*([=:\s]+)\s*([^\s&;,\)\]"']+)"""
    )
    private val longOpaqueBlobRegex = Regex("""\b[A-Za-z0-9+/=_-]{32,}\b""")

    enum class VolumeKeyAction(val labelRu: String) {
        SHUTTER_OR_VIDEO("Кадр / Видео"),
        STEALTH_BLACKOUT("Стелс-экран"),
        PANIC_LOCK_GATE("Блок / Скрыть"),
        TORCH_TOGGLE("Фонарик")
    }

    fun getVolumeKeyAction(context: Context): VolumeKeyAction {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_VOLUME_KEY_ACTION, VolumeKeyAction.SHUTTER_OR_VIDEO.name)
        return try {
            VolumeKeyAction.valueOf(raw ?: VolumeKeyAction.SHUTTER_OR_VIDEO.name)
        } catch (_: Exception) {
            VolumeKeyAction.SHUTTER_OR_VIDEO
        }
    }

    fun setVolumeKeyAction(context: Context, action: VolumeKeyAction) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_VOLUME_KEY_ACTION, action.name).apply()
    }

    fun isGyroEisEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_GYRO_EIS_ENABLED, false)

    fun setGyroEisEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_GYRO_EIS_ENABLED, enabled).apply()
    }

    fun getTimeLapseIntervalMs(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_TIMELAPSE_INTERVAL_MS, 2000L).coerceIn(500L, 10_000L)

    fun setTimeLapseIntervalMs(context: Context, intervalMs: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_TIMELAPSE_INTERVAL_MS, intervalMs.coerceIn(500L, 10_000L)).apply()
    }

    fun isSmartCompressionEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SMART_COMPRESSION, true)

    fun setSmartCompressionEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SMART_COMPRESSION, enabled).apply()
    }

    fun getMultiFrameMode(context: Context): com.example.camera.MultiFrameStacker.StackMode? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_MULTI_FRAME_MODE, null) ?: return null
        return try {
            com.example.camera.MultiFrameStacker.StackMode.valueOf(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun setMultiFrameMode(context: Context, mode: com.example.camera.MultiFrameStacker.StackMode?) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (mode == null) {
            editor.remove(KEY_MULTI_FRAME_MODE)
        } else {
            editor.putString(KEY_MULTI_FRAME_MODE, mode.name)
        }
        editor.apply()
    }

    fun getPhotoIqProfile(context: Context): com.example.camera.PhotoIqEngine.PhotoIqProfile {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PHOTO_IQ_PROFILE, com.example.camera.PhotoIqEngine.PhotoIqProfile.AUTO_IQ.name)
        return try {
            com.example.camera.PhotoIqEngine.PhotoIqProfile.valueOf(
                raw ?: com.example.camera.PhotoIqEngine.PhotoIqProfile.AUTO_IQ.name
            )
        } catch (_: Exception) {
            com.example.camera.PhotoIqEngine.PhotoIqProfile.AUTO_IQ
        }
    }

    fun setPhotoIqProfile(context: Context, profile: com.example.camera.PhotoIqEngine.PhotoIqProfile) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PHOTO_IQ_PROFILE, profile.name).apply()
    }

    fun isZoomIqEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ZOOM_IQ_ENABLED, true)

    fun setZoomIqEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ZOOM_IQ_ENABLED, enabled).apply()
    }

    fun getZebraThreshold(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ZEBRA_THRESHOLD, 240).coerceIn(210, 252)

    fun setZebraThreshold(context: Context, threshold: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_ZEBRA_THRESHOLD, threshold.coerceIn(210, 252)).apply()
    }

    fun getCompressionPreset(context: Context): ExifStripper.CompressionPreset {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_COMPRESSION_PRESET, ExifStripper.CompressionPreset.ULTRA_TINY.name)
        return try {
            ExifStripper.CompressionPreset.valueOf(raw ?: ExifStripper.CompressionPreset.ULTRA_TINY.name)
        } catch (_: Exception) {
            ExifStripper.CompressionPreset.ULTRA_TINY
        }
    }

    fun setCompressionPreset(context: Context, preset: ExifStripper.CompressionPreset) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_COMPRESSION_PRESET, preset.name).apply()
    }

    fun isAntiPrnuEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ANTI_PRNU, true)

    fun setAntiPrnuEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ANTI_PRNU, enabled).apply()
    }

    fun isRamOnlyMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_RAM_ONLY, false)

    fun setRamOnlyMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_RAM_ONLY, enabled).apply()
    }

    fun isPinScrambleEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PIN_SCRAMBLE, true)

    fun setPinScrambleEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PIN_SCRAMBLE, enabled).apply()
    }

    fun isSnatchProtectionEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SNATCH_PROTECTION, true)

    fun setSnatchProtectionEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SNATCH_PROTECTION, enabled).apply()
    }

    fun isFlipToDisguiseEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FLIP_DISGUISE, false)

    fun setFlipToDisguiseEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FLIP_DISGUISE, enabled).apply()
    }

    fun isMuteVideoAudio(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_MUTE_VIDEO_AUDIO, false)

    fun setMuteVideoAudio(context: Context, muted: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MUTE_VIDEO_AUDIO, muted).apply()
    }

    fun isScreenRecBlockEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SCREEN_REC_BLOCK, false)

    fun setScreenRecBlockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SCREEN_REC_BLOCK, enabled).apply()
    }

    fun isAutoLockOnBackground(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_LOCK_BG, true)

    fun setAutoLockOnBackground(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_LOCK_BG, enabled).apply()
    }

    fun getDeadManDays(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DEAD_MAN_DAYS, 0)

    fun setDeadManDays(context: Context, days: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_DEAD_MAN_DAYS, days.coerceAtLeast(0))
            .putLong(KEY_LAST_ACTIVITY_MS, System.currentTimeMillis())
            .apply()
    }

    fun getLastActivityEpochMs(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_ACTIVITY_MS, 0L)

    fun touchActivity(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_ACTIVITY_MS, nowMs).apply()
    }

    fun getFailedPinAttempts(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_FAILED_PIN_ATTEMPTS, 0)

    fun incrementFailedPinAttempts(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getInt(KEY_FAILED_PIN_ATTEMPTS, 0) + 1
        val lockoutMs = when {
            next >= 6 -> 60_000L
            next >= 3 -> 15_000L
            else -> 0L
        }
        val editor = prefs.edit().putInt(KEY_FAILED_PIN_ATTEMPTS, next)
        if (lockoutMs > 0L) {
            editor.putLong(KEY_LOCKOUT_UNTIL_MS, System.currentTimeMillis() + lockoutMs)
        }
        editor.apply()
        return next
    }

    fun resetFailedPinAttempts(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_FAILED_PIN_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .apply()
    }

    fun getLockoutUntilMs(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LOCKOUT_UNTIL_MS, 0L)

    fun getMaxFailedPinWipe(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_MAX_FAILED_PIN_WIPE, 0)

    fun setMaxFailedPinWipe(context: Context, maxAttempts: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_MAX_FAILED_PIN_WIPE, maxAttempts.coerceAtLeast(0)).apply()
    }

    fun saveLastPulseBpm(
        context: Context,
        bpm: Int,
        timestampMs: Long = System.currentTimeMillis(),
        hrvMs: Int = 0
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_PULSE_BPM, bpm.coerceIn(30, 220))
            .putInt(KEY_LAST_HRV_MS, hrvMs.coerceIn(0, 300))
            .putLong(KEY_LAST_PULSE_TS, timestampMs)
            .apply()
    }

    fun getLastPulseBpm(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_PULSE_BPM, 0)

    fun getLastHrvMs(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_HRV_MS, 0)

    fun getLastPulseTimestampMs(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_PULSE_TS, 0L)

    fun clearLastPulseBpm(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_PULSE_BPM, 0)
            .putInt(KEY_LAST_HRV_MS, 0)
            .putLong(KEY_LAST_PULSE_TS, 0L)
            .apply()
    }

    fun sanitizeCrashSummary(raw: String): String {
        var scrubbed = raw
            .replace(pathScrubRegex, "<path>")
            .replace(googleKeyRegex, "AIza***")
            .replace(prefixedSecretRegex, "<key>")
            .replace(keyValueSecretRegex) { m -> "${m.groupValues[1]}${m.groupValues[2]}<redacted>" }
        scrubbed = scrubbed.replace(longOpaqueBlobRegex) { m ->
            val v = m.value
            if (v.contains('.') || v.contains("Exception") || v.contains("Error")) v else "<secret>"
        }
        return scrubbed.take(360)
    }

    fun recordLastCrashBreadcrumb(context: Context, summary: String) {
        try {
            val safe = sanitizeCrashSummary(summary)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_CRASH_BREADCRUMB, safe)
                .commit()
        } catch (_: Throwable) {}
    }

    fun getLastCrashBreadcrumb(context: Context): String? =
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_CRASH_BREADCRUMB, null)
                ?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }

    fun clearLastCrashBreadcrumb(context: Context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_LAST_CRASH_BREADCRUMB)
                .apply()
        } catch (_: Throwable) {}
    }

    fun loadSentinelConfig(context: Context): SentinelEngine.SentinelConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return SentinelEngine.SentinelConfig(
            lingerThresholdSec = prefs.getInt(KEY_SENTINEL_LINGER_SEC, 4).coerceIn(1, 15),
            cooldownSec = prefs.getInt(KEY_SENTINEL_COOLDOWN_SEC, 25).coerceIn(5, 120),
            motionPercentThreshold = prefs.getInt(KEY_SENTINEL_MOTION_PCT, 8).coerceIn(2, 40),
            knockTriggerEnabled = prefs.getBoolean(KEY_SENTINEL_KNOCK, true),
            autoNightClaheEnabled = prefs.getBoolean(KEY_SENTINEL_NIGHT_CLAHE, true),
            aiTriageEnabled = prefs.getBoolean(KEY_SENTINEL_AI_TRIAGE, false),
            twoStageFaceCropEnabled = prefs.getBoolean(KEY_SENTINEL_TWO_STAGE_CROP, true)
        )
    }

    fun saveSentinelConfig(context: Context, config: SentinelEngine.SentinelConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SENTINEL_LINGER_SEC, config.lingerThresholdSec.coerceIn(1, 15))
            .putInt(KEY_SENTINEL_COOLDOWN_SEC, config.cooldownSec.coerceIn(5, 120))
            .putInt(KEY_SENTINEL_MOTION_PCT, config.motionPercentThreshold.coerceIn(2, 40))
            .putBoolean(KEY_SENTINEL_KNOCK, config.knockTriggerEnabled)
            .putBoolean(KEY_SENTINEL_NIGHT_CLAHE, config.autoNightClaheEnabled)
            .putBoolean(KEY_SENTINEL_AI_TRIAGE, config.aiTriageEnabled)
            .putBoolean(KEY_SENTINEL_TWO_STAGE_CROP, config.twoStageFaceCropEnabled)
            .apply()
    }

    fun isExternalBridgeEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EXTERNAL_BRIDGE_ENABLED, false)

    fun setExternalBridgeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_EXTERNAL_BRIDGE_ENABLED, enabled).apply()
    }

    fun isGcf3EnvelopeEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_GCF3_ENVELOPE_ENABLED, false)

    fun setGcf3EnvelopeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_GCF3_ENVELOPE_ENABLED, enabled).apply()
    }

    fun isMp4FaststartEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_MP4_FASTSTART_ENABLED, true)

    fun setMp4FaststartEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MP4_FASTSTART_ENABLED, enabled).apply()
    }

    fun getMonoAllocationMode(context: Context): com.example.crypto.MonoVaultEngine.ContainerAllocationMode {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(
                KEY_MONO_ALLOCATION_MODE,
                com.example.crypto.MonoVaultEngine.ContainerAllocationMode.FULL_1GB.name
            )
        return try {
            com.example.crypto.MonoVaultEngine.ContainerAllocationMode.valueOf(
                raw ?: com.example.crypto.MonoVaultEngine.ContainerAllocationMode.FULL_1GB.name
            )
        } catch (_: Exception) {
            com.example.crypto.MonoVaultEngine.ContainerAllocationMode.FULL_1GB
        }
    }

    fun setMonoAllocationMode(
        context: Context,
        mode: com.example.crypto.MonoVaultEngine.ContainerAllocationMode
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_MONO_ALLOCATION_MODE, mode.name).apply()
    }

    fun getOpsecBaselineJson(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_OPSEC_BASELINE_JSON, null)
            ?.takeIf { it.isNotBlank() }

    fun setOpsecBaselineJson(context: Context, json: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_OPSEC_BASELINE_JSON, json).apply()
    }

    fun clearOpsecBaseline(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_OPSEC_BASELINE_JSON).apply()
    }

    fun getScreenPanicMode(context: Context): ScreenStealthGuard.ScreenPanicMode {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(
                KEY_SCREEN_PANIC_MODE,
                ScreenStealthGuard.ScreenPanicMode.STEALTH_LOCK_VAULT.name
            )
        return try {
            ScreenStealthGuard.ScreenPanicMode.valueOf(
                raw ?: ScreenStealthGuard.ScreenPanicMode.STEALTH_LOCK_VAULT.name
            )
        } catch (_: Exception) {
            ScreenStealthGuard.ScreenPanicMode.STEALTH_LOCK_VAULT
        }
    }

    fun setScreenPanicMode(context: Context, mode: ScreenStealthGuard.ScreenPanicMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_SCREEN_PANIC_MODE, mode.name).apply()
    }

    fun recordLastScreenPanicSummary(context: Context, summary: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_SCREEN_PANIC_SUMMARY, summary.take(220)).apply()
    }

    fun getLastScreenPanicSummary(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SCREEN_PANIC_SUMMARY, null)
            ?.takeIf { it.isNotBlank() }

    fun isZvb2Enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ZVB2_PQ_ENABLED, true)

    fun setZvb2Enabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ZVB2_PQ_ENABLED, enabled).apply()
    }

    fun getZvb2PeerPublicKey(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ZVB2_PEER_XWING_PK, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun setZvb2PeerPublicKey(context: Context, encodedPk: String?) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        val clean = encodedPk?.trim().orEmpty()
        if (clean.isEmpty()) {
            editor.remove(KEY_ZVB2_PEER_XWING_PK)
        } else {
            editor.putString(KEY_ZVB2_PEER_XWING_PK, clean)
        }
        editor.apply()
    }

    fun isAlwaysCalculatorGateEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALWAYS_CALCULATOR_GATE, false)

    fun setAlwaysCalculatorGateEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ALWAYS_CALCULATOR_GATE, enabled).apply()
    }

    fun isExternalAutomationEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTOMATION_ENABLED, false)

    fun setExternalAutomationEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTOMATION_ENABLED, enabled).apply()
    }

    private fun getOrCreateAutomationAesKey(): SecretKey {
        testTokenAesKeyProvider?.let { return it(KEY_ALIAS_AUTOMATION_TOKEN) }
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS_AUTOMATION_TOKEN, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS_AUTOMATION_TOKEN,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    fun peekAutomationTokenIfPresent(context: Context): String? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val ctB64 = prefs.getString(KEY_AUTOMATION_TOKEN_CT, null) ?: return null
            val ivB64 = prefs.getString(KEY_AUTOMATION_TOKEN_IV, null) ?: return null
            val ct = Base64.decode(ctB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val key = getOrCreateAutomationAesKey()
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct)
            String(plain, Charsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    fun getOrCreateAutomationToken(context: Context): String? {
        peekAutomationTokenIfPresent(context)?.let { return it }
        return rotateAutomationToken(context)
    }

    fun rotateAutomationToken(context: Context): String? {
        return try {
            val raw = ByteArray(32)
            tokenRandom.nextBytes(raw)
            val token = Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val key = getOrCreateAutomationAesKey()
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val ct = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_AUTOMATION_TOKEN_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
                .putString(KEY_AUTOMATION_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            token
        } catch (_: Throwable) {
            null
        }
    }

    fun revokeAutomationToken(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTOMATION_ENABLED, false)
            .remove(KEY_AUTOMATION_TOKEN_CT)
            .remove(KEY_AUTOMATION_TOKEN_IV)
            .apply()
    }

    fun verifyAutomationToken(context: Context, candidate: String?): Boolean {
        if (!isExternalAutomationEnabled(context)) return false
        val clean = candidate?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val expected = peekAutomationTokenIfPresent(context) ?: return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            clean.toByteArray(Charsets.UTF_8)
        )
    }
}
