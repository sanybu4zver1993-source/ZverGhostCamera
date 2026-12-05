package com.example.security

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityManager
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * OpsecSurfaceScanner (Часть Е + Часть Л):
 * 100% non-privileged, permission-minimal live hardware/environment OPSEC audit for Android 15 (Redmi 13C):
 * - External / Virtual / Presentation displays (detects Cast, Wi-Fi Display, scrcpy mirrors).
 * - Enabled Accessibility services (potential UI-tree readers / overlay watchers).
 * - USB data cable, ADB debugging, and Developer Options status.
 * - Active VPN / Tor tunnel & Private DNS (DoT) status via already-declared ACCESS_NETWORK_STATE.
 * - Live hardware sensor count inventory.
 * - Часть Л: EOL-Shield (API + SECURITY_PATCH age + test-keys), Shizuku & WebView hygiene audit,
 *   and baseline OPSEC Drift detection.
 */
object OpsecSurfaceScanner {

    const val STALE_PATCH_THRESHOLD_DAYS = 180
    const val EOL_PATCH_THRESHOLD_DAYS = 365
    const val STALE_WEBVIEW_THRESHOLD_DAYS = 90

    data class EolShieldReport(
        val apiLevel: Int,
        val androidRelease: String,
        val securityPatchLevel: String,
        val patchAgeDays: Int,
        val isPatchStaleOver180d: Boolean,
        val isEolOrOver365d: Boolean,
        val isTestKeysBuild: Boolean,
        val deviceModelLabel: String,
        val summaryRu: String
    )

    data class ShizukuAuditReport(
        val installed: Boolean,
        val versionName: String?,
        val versionCode: Long,
        val adbEnabled: Boolean,
        val zverRequestsShizukuPerm: Boolean,
        val summaryRu: String
    )

    data class WebViewHygieneReport(
        val providerPackage: String?,
        val versionName: String?,
        val majorVersion: Int?,
        val lastUpdateAgeDays: Int,
        val isStaleOver90d: Boolean,
        val zverEmbedsZeroWebViews: Boolean,
        val summaryRu: String
    )

    data class OpsecDriftItem(
        val key: String,
        val labelRu: String,
        val baselineValue: String,
        val currentValue: String,
        val isRiskIncrease: Boolean
    )

    data class OpsecDriftReport(
        val hasBaseline: Boolean,
        val capturedAtMs: Long,
        val driftItems: List<OpsecDriftItem>,
        val summaryRu: String
    ) {
        val hasDrift: Boolean get() = driftItems.isNotEmpty()
        val hasHighRiskDrift: Boolean get() = driftItems.any { it.isRiskIncrease }
    }

    data class OpsecSurfaceReport(
        val externalDisplayNames: List<String>,
        val accessibilityServiceLabels: List<String>,
        val adbEnabled: Boolean,
        val devOptionsEnabled: Boolean,
        val usbPlugged: Boolean,
        val vpnActive: Boolean,
        val privateDnsHost: String?,
        val isPrivateDnsStrictOrAuto: Boolean,
        val sensorCount: Int,
        val hasHighRiskExposure: Boolean,
        val notesRu: List<String>,
        val eolShield: EolShieldReport = EolShieldReport(
            apiLevel = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: "?",
            securityPatchLevel = readSecurityPatchLevel(),
            patchAgeDays = -1,
            isPatchStaleOver180d = false,
            isEolOrOver365d = false,
            isTestKeysBuild = false,
            deviceModelLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            summaryRu = "API ${Build.VERSION.SDK_INT}"
        ),
        val shizukuAudit: ShizukuAuditReport = ShizukuAuditReport(
            installed = false,
            versionName = null,
            versionCode = 0L,
            adbEnabled = false,
            zverRequestsShizukuPerm = false,
            summaryRu = "Shizuku: не обнаружен"
        ),
        val webViewHygiene: WebViewHygieneReport = WebViewHygieneReport(
            providerPackage = null,
            versionName = null,
            majorVersion = null,
            lastUpdateAgeDays = -1,
            isStaleOver90d = false,
            zverEmbedsZeroWebViews = true,
            summaryRu = "WebView: 0 в Zver"
        ),
        val driftReport: OpsecDriftReport = OpsecDriftReport(
            hasBaseline = false,
            capturedAtMs = 0L,
            driftItems = emptyList(),
            summaryRu = "Эталон OPSEC не снят"
        )
    ) {
        fun formatCompactSummaryRu(): String = buildString {
            appendLine("🛡️ СКАНЕР ПОВЕРХНОСТИ УГРОЗ (OPSEC):")
            appendLine("• Экраны/трансляция: ${if (externalDisplayNames.isEmpty()) "чисто (только основной экран)" else "ВНИМАНИЕ (${externalDisplayNames.joinToString()})"}")
            appendLine("• Accessibility-наблюдатели: ${if (accessibilityServiceLabels.isEmpty()) "0 активных" else "активно ${accessibilityServiceLabels.size}: ${accessibilityServiceLabels.take(3).joinToString()}"}")
            appendLine("• USB-кабель: ${if (usbPlugged) "ПОДКЛЮЧЁН" else "нет"} | ADB: ${if (adbEnabled) "ВКЛ" else "выкл"} | Dev: ${if (devOptionsEnabled) "ВКЛ" else "выкл"}")
            val dnsLabel = when {
                !privateDnsHost.isNullOrBlank() -> "Private DNS ($privateDnsHost)"
                isPrivateDnsStrictOrAuto -> "Авто/Системный DNS"
                else -> "Обычный/Не задан"
            }
            appendLine("• Туннель: VPN/Tor=${if (vpnActive) "АКТИВЕН" else "нет"} | $dnsLabel | Датчиков: $sensorCount")
            appendLine("• EOL-Щит: ${eolShield.summaryRu}")
            appendLine("• WebView/Shizuku: ${webViewHygiene.summaryRu} | ${shizukuAudit.summaryRu}")
            appendLine("• Дрейф OPSEC: ${driftReport.summaryRu}")
            if (notesRu.isNotEmpty()) {
                notesRu.forEach { appendLine("  ⚠ $it") }
            }
        }.trimEnd()
    }

    fun scanSurface(context: Context): OpsecSurfaceReport =
        scanSurface(context, System.currentTimeMillis())

    fun scanSurface(context: Context, nowMs: Long): OpsecSurfaceReport {
        val externalDisplays = detectExternalDisplays(context)
        val a11yLabels = detectEnabledAccessibilityServices(context)
        val adbEnabled = readGlobalInt(context, Settings.Global.ADB_ENABLED) == 1
        val devOptions = readGlobalInt(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) == 1
        val usbPlugged = isUsbCablePlugged(context)
        val (vpnActive, privateDnsHost, dnsAuto) = inspectNetworkPrivacy(context)
        val sensorCount = countHardwareSensors(context)

        val eolShield = evaluateEolShield(nowMs = nowMs)
        val shizukuAudit = inspectShizukuHygiene(context, adbEnabled)
        val webViewHygiene = inspectWebViewHygiene(context, nowMs)

        val notes = mutableListOf<String>()
        if (externalDisplays.isNotEmpty()) {
            notes += "Обнаружен второй/виртуальный дисплей — возможен захват экрана или Cast"
        }
        if (a11yLabels.isNotEmpty()) {
            notes += "Активны службы Accessibility (${a11yLabels.size}) — могут читать содержимое интерфейса"
        }
        if (adbEnabled && usbPlugged) {
            notes += "ADB включён и подключён USB-кабель — высокий риск дампа по проводу"
        } else if (adbEnabled) {
            notes += "Отладка по USB (ADB) включена в системе"
        }
        if (!vpnActive && privateDnsHost.isNullOrBlank()) {
            notes += "При выходе в сеть не активны ни VPN/Tor, ни явно заданный Private DNS"
        }
        if (eolShield.isEolOrOver365d) {
            notes += "EOL-Щит: патч безопасности старше 365 дн. или устаревший API (<33) — держите Сейф и PIN включёнными"
        } else if (eolShield.isPatchStaleOver180d) {
            notes += "EOL-Щит: патч безопасности старше 180 дн. (${eolShield.securityPatchLevel})"
        }
        if (webViewHygiene.isStaleOver90d) {
            notes += "Системный WebView не обновлялся >90 дн. (в Zver 0 embedded WebViews)"
        }
        if (shizukuAudit.installed && adbEnabled) {
            notes += "Shizuku + ADB активны — отключайте беспроводную отладку после настройки"
        }

        val partialReport = OpsecSurfaceReport(
            externalDisplayNames = externalDisplays,
            accessibilityServiceLabels = a11yLabels,
            adbEnabled = adbEnabled,
            devOptionsEnabled = devOptions,
            usbPlugged = usbPlugged,
            vpnActive = vpnActive,
            privateDnsHost = privateDnsHost,
            isPrivateDnsStrictOrAuto = dnsAuto,
            sensorCount = sensorCount,
            hasHighRiskExposure = externalDisplays.isNotEmpty() || (adbEnabled && usbPlugged),
            notesRu = notes,
            eolShield = eolShield,
            shizukuAudit = shizukuAudit,
            webViewHygiene = webViewHygiene
        )
        val driftReport = evaluateDrift(context, partialReport)
        if (driftReport.hasHighRiskDrift) {
            notes += "Зафиксирован рискованный дрейф OPSEC от эталона: ${
                driftReport.driftItems.filter { it.isRiskIncrease }.joinToString { it.labelRu }
            }"
        }

        val highRisk = partialReport.hasHighRiskExposure || driftReport.hasHighRiskDrift
        return partialReport.copy(
            hasHighRiskExposure = highRisk,
            notesRu = notes,
            driftReport = driftReport
        )
    }

    fun readSecurityPatchLevel(): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() } ?: "unknown"
            } else {
                "unknown"
            }
        } catch (_: Throwable) {
            "unknown"
        }
    }

    fun evaluateEolShield(
        apiLevel: Int = Build.VERSION.SDK_INT,
        androidRelease: String = Build.VERSION.RELEASE ?: "?",
        securityPatch: String = readSecurityPatchLevel(),
        buildTags: String = Build.TAGS ?: "",
        deviceModelLabel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        nowMs: Long = System.currentTimeMillis()
    ): EolShieldReport {
        val patchAgeDays = parsePatchAgeDays(securityPatch, nowMs)
        val isStale180 = patchAgeDays > STALE_PATCH_THRESHOLD_DAYS
        val isEol = (apiLevel < Build.VERSION_CODES.TIRAMISU) || (patchAgeDays > EOL_PATCH_THRESHOLD_DAYS)
        val isTestKeys = buildTags.contains("test-keys", ignoreCase = true)

        val ageText = if (patchAgeDays >= 0) "${patchAgeDays} дн." else "возраст Н/Д"
        val verdict = when {
            isEol -> "РИСК EOL"
            isStale180 -> "УСТАР. ПАТЧ"
            else -> "АКТУАЛЬНО"
        }
        val summary = "Android $androidRelease (SDK $apiLevel) | Патч $securityPatch ($ageText) -> $verdict"

        return EolShieldReport(
            apiLevel = apiLevel,
            androidRelease = androidRelease,
            securityPatchLevel = securityPatch,
            patchAgeDays = patchAgeDays,
            isPatchStaleOver180d = isStale180,
            isEolOrOver365d = isEol,
            isTestKeysBuild = isTestKeys,
            deviceModelLabel = deviceModelLabel.ifBlank { "Android" },
            summaryRu = summary
        )
    }

    private fun parsePatchAgeDays(securityPatch: String, nowMs: Long): Int {
        if (securityPatch.isBlank() || securityPatch == "unknown") return -1
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val parsed = sdf.parse(securityPatch.trim()) ?: return -1
            val diffDays = ((nowMs - parsed.time) / 86_400_000L).toInt()
            diffDays.coerceAtLeast(0)
        } catch (_: Throwable) {
            -1
        }
    }

    fun inspectShizukuHygiene(context: Context, adbEnabled: Boolean): ShizukuAuditReport {
        val pkg = "moe.shizuku.privileged.api"
        val info = queryPackageInfoCompat(context.packageManager, pkg)
        val installed = info != null
        val versionName = info?.versionName?.takeIf { it.isNotBlank() }
        val versionCode = info?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()
        } ?: 0L
        val zverReq = hasDeclaredPermission(context, "moe.shizuku.manager.permission.API_V23")

        val summary = when {
            installed && adbEnabled -> "Shizuku ${versionName ?: "?"} + отладка по проводу ВКЛ (приложение не запрашивает права Shizuku)"
            installed -> "Shizuku ${versionName ?: "?"} найден (приложение не использует права Shizuku)"
            else -> "Shizuku не установлен (приложение работает автономно)"
        }
        return ShizukuAuditReport(
            installed = installed,
            versionName = versionName,
            versionCode = versionCode,
            adbEnabled = adbEnabled,
            zverRequestsShizukuPerm = zverReq,
            summaryRu = summary
        )
    }

    fun inspectWebViewHygiene(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): WebViewHygieneReport {
        var pkgInfo: PackageInfo? = null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                pkgInfo = WebView.getCurrentWebViewPackage()
            }
        } catch (_: Throwable) {
            pkgInfo = null
        }

        if (pkgInfo == null) {
            val candidates = listOf(
                "com.google.android.webview",
                "com.android.webview",
                "com.android.chrome"
            )
            for (c in candidates) {
                pkgInfo = queryPackageInfoCompat(context.packageManager, c)
                if (pkgInfo != null) break
            }
        }

        val providerPkg = pkgInfo?.packageName
        val verName = pkgInfo?.versionName?.takeIf { it.isNotBlank() }
        val major = verName?.substringBefore('.')?.toIntOrNull()
        val updateTime = pkgInfo?.lastUpdateTime ?: 0L
        val ageDays = if (updateTime > 0L && nowMs >= updateTime) {
            ((nowMs - updateTime) / 86_400_000L).toInt()
        } else {
            -1
        }
        val stale = ageDays > STALE_WEBVIEW_THRESHOLD_DAYS

        val summary = if (providerPkg != null) {
            val ageTxt = if (ageDays >= 0) ", обновлялся ${ageDays} дн. назад" else ""
            "Встроенный браузер: не используется (системный $providerPkg v${verName ?: "?"}$ageTxt)"
        } else {
            "Встроенный браузер: не используется (системный модуль не найден)"
        }
        return WebViewHygieneReport(
            providerPackage = providerPkg,
            versionName = verName,
            majorVersion = major,
            lastUpdateAgeDays = ageDays,
            isStaleOver90d = stale,
            zverEmbedsZeroWebViews = true,
            summaryRu = summary
        )
    }

    fun captureBaselineJson(
        context: Context,
        surface: OpsecSurfaceReport = scanSurface(context),
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("schema", 1)
            put("capturedAtMs", nowMs)
            put("adbEnabled", surface.adbEnabled)
            put("devOptionsEnabled", surface.devOptionsEnabled)
            put("vpnActive", surface.vpnActive)
            put("privateDnsHost", surface.privateDnsHost ?: "")
            put("externalDisplays", JSONArray(surface.externalDisplayNames.sorted()))
            put("accessibilityServices", JSONArray(surface.accessibilityServiceLabels.sorted()))
            put("shizukuInstalled", surface.shizukuAudit.installed)
            put("shizukuVersion", surface.shizukuAudit.versionName ?: "")
            put("webViewVersion", surface.webViewHygiene.versionName ?: "")
            put("externalBridgeEnabled", BridgeManager.isAnyBridgeAliasEnabled(context))
            put("screenRecBlockEnabled", ZverPrefs.isScreenRecBlockEnabled(context))
        }
        return root.toString()
    }

    fun saveOpsecBaseline(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): OpsecDriftReport {
        val surface = scanSurface(context, nowMs)
        val json = captureBaselineJson(context, surface, nowMs)
        ZverPrefs.setOpsecBaselineJson(context, json)
        return evaluateDrift(context, surface)
    }

    fun evaluateDrift(context: Context, current: OpsecSurfaceReport): OpsecDriftReport {
        val raw = ZverPrefs.getOpsecBaselineJson(context)
            ?: return OpsecDriftReport(
                hasBaseline = false,
                capturedAtMs = 0L,
                driftItems = emptyList(),
                summaryRu = "Эталон OPSEC не снят (нажми «ЭТАЛОН»)"
            )

        return try {
            val obj = JSONObject(raw)
            val capturedAtMs = obj.optLong("capturedAtMs", 0L)
            val drifts = mutableListOf<OpsecDriftItem>()

            val baseAdb = obj.optBoolean("adbEnabled", false)
            if (baseAdb != current.adbEnabled) {
                drifts += OpsecDriftItem(
                    key = "adb",
                    labelRu = "ADB отладка",
                    baselineValue = if (baseAdb) "ВКЛ" else "выкл",
                    currentValue = if (current.adbEnabled) "ВКЛ" else "выкл",
                    isRiskIncrease = !baseAdb && current.adbEnabled
                )
            }

            val baseDev = obj.optBoolean("devOptionsEnabled", false)
            if (baseDev != current.devOptionsEnabled) {
                drifts += OpsecDriftItem(
                    key = "dev_options",
                    labelRu = "Режим разработчика",
                    baselineValue = if (baseDev) "ВКЛ" else "выкл",
                    currentValue = if (current.devOptionsEnabled) "ВКЛ" else "выкл",
                    isRiskIncrease = !baseDev && current.devOptionsEnabled
                )
            }

            val baseVpn = obj.optBoolean("vpnActive", false)
            if (baseVpn != current.vpnActive) {
                drifts += OpsecDriftItem(
                    key = "vpn",
                    labelRu = "VPN / Tor туннель",
                    baselineValue = if (baseVpn) "АКТИВЕН" else "нет",
                    currentValue = if (current.vpnActive) "АКТИВЕН" else "нет",
                    isRiskIncrease = baseVpn && !current.vpnActive
                )
            }

            val baseDns = obj.optString("privateDnsHost", "")
            val curDns = current.privateDnsHost ?: ""
            if (baseDns != curDns) {
                drifts += OpsecDriftItem(
                    key = "private_dns",
                    labelRu = "Private DNS",
                    baselineValue = baseDns.ifBlank { "нет" },
                    currentValue = curDns.ifBlank { "нет" },
                    isRiskIncrease = baseDns.isNotBlank() && curDns.isBlank()
                )
            }

            val baseDisplays = jsonArrayToSortedList(obj.optJSONArray("externalDisplays"))
            val curDisplays = current.externalDisplayNames.sorted()
            if (baseDisplays != curDisplays) {
                drifts += OpsecDriftItem(
                    key = "external_displays",
                    labelRu = "Внешние дисплеи",
                    baselineValue = if (baseDisplays.isEmpty()) "0" else baseDisplays.joinToString(),
                    currentValue = if (curDisplays.isEmpty()) "0" else curDisplays.joinToString(),
                    isRiskIncrease = curDisplays.size > baseDisplays.size || (curDisplays - baseDisplays.toSet()).isNotEmpty()
                )
            }

            val baseA11y = jsonArrayToSortedList(obj.optJSONArray("accessibilityServices"))
            val curA11y = current.accessibilityServiceLabels.sorted()
            if (baseA11y != curA11y) {
                drifts += OpsecDriftItem(
                    key = "accessibility",
                    labelRu = "Службы Accessibility",
                    baselineValue = baseA11y.size.toString(),
                    currentValue = curA11y.size.toString(),
                    isRiskIncrease = (curA11y - baseA11y.toSet()).isNotEmpty()
                )
            }

            val baseShizuku = "${obj.optBoolean("shizukuInstalled", false)}:${obj.optString("shizukuVersion", "")}"
            val curShizuku = "${current.shizukuAudit.installed}:${current.shizukuAudit.versionName ?: ""}"
            if (baseShizuku != curShizuku) {
                drifts += OpsecDriftItem(
                    key = "shizuku",
                    labelRu = "Shizuku",
                    baselineValue = obj.optString("shizukuVersion", "").ifBlank { if (obj.optBoolean("shizukuInstalled")) "уст." else "нет" },
                    currentValue = current.shizukuAudit.versionName ?: if (current.shizukuAudit.installed) "уст." else "нет",
                    isRiskIncrease = !obj.optBoolean("shizukuInstalled", false) && current.shizukuAudit.installed
                )
            }

            val baseWebView = obj.optString("webViewVersion", "")
            val curWebView = current.webViewHygiene.versionName ?: ""
            if (baseWebView != curWebView) {
                drifts += OpsecDriftItem(
                    key = "webview",
                    labelRu = "Системный WebView",
                    baselineValue = baseWebView.ifBlank { "н/д" },
                    currentValue = curWebView.ifBlank { "н/д" },
                    isRiskIncrease = false
                )
            }

            val baseBridge = obj.optBoolean("externalBridgeEnabled", false)
            val curBridge = BridgeManager.isAnyBridgeAliasEnabled(context)
            if (baseBridge != curBridge) {
                drifts += OpsecDriftItem(
                    key = "external_bridge",
                    labelRu = "Внешний Мост (Intents)",
                    baselineValue = if (baseBridge) "ВКЛ" else "выкл",
                    currentValue = if (curBridge) "ВКЛ" else "выкл",
                    isRiskIncrease = !baseBridge && curBridge
                )
            }

            val baseRec = obj.optBoolean("screenRecBlockEnabled", false)
            val curRec = ZverPrefs.isScreenRecBlockEnabled(context)
            if (baseRec != curRec) {
                drifts += OpsecDriftItem(
                    key = "screen_rec_block",
                    labelRu = "Блок скриншотов/записи",
                    baselineValue = if (baseRec) "ВКЛ" else "выкл",
                    currentValue = if (curRec) "ВКЛ" else "выкл",
                    isRiskIncrease = baseRec && !curRec
                )
            }

            val summary = when {
                drifts.isEmpty() -> "Чисто: 0 отклонений от эталона"
                drifts.any { it.isRiskIncrease } -> "ВНИМАНИЕ: ${drifts.size} сдвиг(ов) [${drifts.joinToString { it.labelRu }}]"
                else -> "Изменения (${drifts.size}): ${drifts.joinToString { it.labelRu }}"
            }

            OpsecDriftReport(
                hasBaseline = true,
                capturedAtMs = capturedAtMs,
                driftItems = drifts,
                summaryRu = summary
            )
        } catch (_: Throwable) {
            OpsecDriftReport(
                hasBaseline = false,
                capturedAtMs = 0L,
                driftItems = emptyList(),
                summaryRu = "Эталон OPSEC повреждён — переснимите"
            )
        }
    }

    private fun jsonArrayToSortedList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "")
            if (s.isNotBlank()) list += s
        }
        return list.sorted()
    }

    @Suppress("DEPRECATION")
    private fun queryPackageInfoCompat(pm: PackageManager, pkg: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageInfo(pkg, 0)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasDeclaredPermission(context: Context, permissionName: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions?.any { it == permissionName } == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectExternalDisplays(context: Context): List<String> {
        return try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
            dm.displays
                .filter { it.displayId != Display.DEFAULT_DISPLAY }
                .map { d ->
                    val name = d.name?.takeIf { it.isNotBlank() } ?: "Display#${d.displayId}"
                    val isPresentation = (d.flags and Display.FLAG_PRESENTATION) != 0
                    if (isPresentation) "$name (Presentation)" else name
                }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun detectEnabledAccessibilityServices(context: Context): List<String> {
        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return emptyList()
            val pm = context.packageManager
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .mapNotNull { info ->
                    val si = info.resolveInfo?.serviceInfo
                    val label = try {
                        si?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
                    } catch (_: Throwable) {
                        null
                    }
                    label ?: si?.packageName ?: info.id
                }
                .distinct()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readGlobalInt(context: Context, key: String): Int {
        return try {
            Settings.Global.getInt(context.contentResolver, key, 0)
        } catch (_: Throwable) {
            0
        }
    }

    private fun isUsbCablePlugged(context: Context): Boolean {
        return try {
            val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun inspectNetworkPrivacy(context: Context): Triple<Boolean, String?, Boolean> {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return Triple(false, null, false)
            val active = cm.activeNetwork ?: return Triple(false, null, false)
            val caps = cm.getNetworkCapabilities(active)
            val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val lp = cm.getLinkProperties(active)
            val dnsServer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp?.privateDnsServerName
            } else null
            val isPrivateDnsActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp?.isPrivateDnsActive == true
            } else false
            Triple(vpn, dnsServer, isPrivateDnsActive)
        } catch (_: Throwable) {
            Triple(false, null, false)
        }
    }

    private fun countHardwareSensors(context: Context): Int {
        return try {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return 0
            sm.getSensorList(android.hardware.Sensor.TYPE_ALL)?.size ?: 0
        } catch (_: Throwable) {
            0
        }
    }
}
