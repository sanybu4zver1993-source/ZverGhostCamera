package com.example.security

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * CamouflageManager:
 * Changes the app launcher icon and display label at runtime (Tella/Fossify style)
 * by toggling <activity-alias> components without killing the process.
 */
object CamouflageManager {

    enum class CamouflageMode(
        val aliasSuffix: String,
        val displayName: String,
        val labelRu: String = displayName
    ) {
        ZVER("MainActivityDefault", "Zver Camera", "Zver Camera (Обычная)"),
        CALCULATOR("MainActivityCalculator", "Calculator", "Калькулятор"),
        SYSTEM_TOOLS("MainActivitySystem", "System Tools", "Системные утилиты"),
        WEATHER("MainActivityWeather", "Погода", "Прогноз погоды"),
        NOTES("MainActivityNotes", "Заметки", "Заметки");

        fun getComponentName(context: Context): ComponentName {
            val aliasPkg = com.example.MainActivity::class.java.`package`?.name ?: "com.example"
            return ComponentName(context.packageName, "$aliasPkg.$aliasSuffix")
        }
    }

    /**
     * Returns true when app launch, panic lock, and background auto-lock must open
     * the working Calculator decoy first:
     * - Always true for ANY disguised launcher icon (Calculator, System Tools, Weather, Notes).
     * - Also true in ZVER icon mode if user enabled "Всегда открывать калькулятор".
     */
    fun shouldShowCalculatorGate(context: Context): Boolean {
        return getCurrentCamouflage(context) != CamouflageMode.ZVER ||
            ZverPrefs.isAlwaysCalculatorGateEnabled(context)
    }

    fun getCurrentCamouflage(context: Context): CamouflageMode {
        val pm = context.packageManager
        for (mode in CamouflageMode.values()) {
            val component = mode.getComponentName(context)
            val state = pm.getComponentEnabledSetting(component)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                return mode
            }
        }
        return CamouflageMode.ZVER
    }

    fun setCamouflage(context: Context, targetMode: CamouflageMode) {
        val pm = context.packageManager
        for (mode in CamouflageMode.values()) {
            val component = mode.getComponentName(context)
            val state = if (mode == targetMode) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }

    fun syncTaskDescription(activity: Activity) {
        try {
            val mode = getCurrentCamouflage(activity)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                activity.setTaskDescription(
                    ActivityManager.TaskDescription.Builder()
                        .setLabel(mode.displayName)
                        .build()
                )
            } else {
                @Suppress("DEPRECATION")
                activity.setTaskDescription(ActivityManager.TaskDescription(mode.displayName))
            }
        } catch (_: Throwable) {}
    }

    fun verifyManifestAliases(context: Context): Map<CamouflageMode, Boolean> {
        val pm = context.packageManager
        return CamouflageMode.values().associateWith { mode ->
            try {
                @Suppress("DEPRECATION")
                pm.getActivityInfo(mode.getComponentName(context), PackageManager.MATCH_DISABLED_COMPONENTS)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
