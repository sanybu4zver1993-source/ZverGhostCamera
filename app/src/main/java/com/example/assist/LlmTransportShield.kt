package com.example.assist

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.Dns
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Per-provider and per-key network route policy for carrier / DPI / tower-level exposure control.
 *
 * Honest non-root (UID 2000) note:
 * An app cannot hide radio packets from a cellular tower directly.
 * Real carrier protection requires tunneling traffic through VPN (e.g., Riseup VPN) or Tor (Orbot SOCKS5).
 * Fail-closed policies refuse to send a single byte if the required tunnel is down.
 */
enum class TransportRoutePolicy(
    val id: String,
    val titleRu: String,
    val shortRu: String,
    val subtitleRu: String
) {
    INHERIT_GLOBAL(
        id = "inherit",
        titleRu = "Как в общих",
        shortRu = "Общий",
        subtitleRu = "Использовать глобальный режим транспорта"
    ),
    TOR_ONLY_FAIL_CLOSED(
        id = "tor_only",
        titleRu = "Только Tor (блок)",
        shortRu = "Tor жёстко",
        subtitleRu = "Только SOCKS5 Tor; при сбое — жёсткая блокировка отправки"
    ),
    VPN_OR_TOR_ONLY(
        id = "vpn_or_tor",
        titleRu = "VPN или Tor (блок)",
        shortRu = "VPN/Tor",
        subtitleRu = "Требует активный VPN или Tor; без них — блокировка"
    ),
    DIRECT_ALLOWED(
        id = "direct_ok",
        titleRu = "Прямой (риск)",
        shortRu = "Прямо",
        subtitleRu = "Разрешён прямой выход (оператор видит IP и домен)"
    );

    companion object {
        fun fromId(raw: String?): TransportRoutePolicy {
            if (raw.isNullOrBlank()) return INHERIT_GLOBAL
            val clean = raw.trim().lowercase(Locale.ROOT)
            return values().firstOrNull {
                it.id == clean || it.name.lowercase(Locale.ROOT) == clean
            } ?: INHERIT_GLOBAL
        }
    }
}

data class TransportShieldSnapshot(
    val effectivePolicy: TransportRoutePolicy,
    val globalMode: ByokManager.TransportMode,
    val vpnActive: Boolean,
    val socks5Reachable: Boolean,
    val allowed: Boolean,
    val isLocalLoopback: Boolean,
    val routeBadgeRu: String,
    val carrierRiskWarningRu: String? = null,
    val blockReasonRu: String? = null
)

data class LlmFailure(
    val provider: AiProvider,
    val keyLabel: String = "",
    val httpCode: Int = 0,
    val retryAfterMs: Long? = null,
    val errorType: String? = null,
    val errorCode: String? = null,
    val contentType: String? = null,
    val cfRay: String? = null,
    val requestId: String? = null,
    val messageRu: String,
    val isThinkingParamError: Boolean = false,
    val isRateLimit: Boolean = false,
    val isAuthOrForbidden: Boolean = false,
    val isTransportBlocked: Boolean = false,
    val isTimeoutOrNetwork: Boolean = false
) {
    fun diagnosticTags(): List<String> = buildList {
        if (httpCode > 0) add("HTTP $httpCode")
        if (!contentType.isNullOrBlank()) add(contentType.substringBefore(';').trim())
        if (!errorType.isNullOrBlank()) add("type=$errorType")
        if (!errorCode.isNullOrBlank()) add("code=$errorCode")
        if (!cfRay.isNullOrBlank()) add("cf-ray=$cfRay")
        if (!requestId.isNullOrBlank()) add("req=$requestId")
        if (retryAfterMs != null && retryAfterMs > 0L) add("повтор через ${(retryAfterMs / 1000L).coerceAtLeast(1L)}с")
    }
}

class LlmFailureException(val failure: LlmFailure) : IllegalStateException(failure.messageRu)

data class ApiKeyEntry(
    val id: String = UUID.randomUUID().toString().take(10),
    val label: String = "Основной ключ",
    val secret: String = "",
    val endpointOverride: String = "",
    val routePolicy: TransportRoutePolicy = TransportRoutePolicy.INHERIT_GLOBAL,
    val cooldownUntilMs: Long = 0L,
    val lastHttpCode: Int = 0,
    val lastErrorSummary: String = "",
    val enabled: Boolean = true
) {
    fun isInCooldown(nowMs: Long = System.currentTimeMillis()): Boolean = cooldownUntilMs > nowMs
    fun remainingCooldownSec(nowMs: Long = System.currentTimeMillis()): Long =
        ((cooldownUntilMs - nowMs).coerceAtLeast(0L) + 999L) / 1000L

    fun toSummary(nowMs: Long = System.currentTimeMillis()): ApiKeySummary {
        val clean = secret.trim()
        val tail = when {
            clean.length >= 4 -> "…${clean.takeLast(4)}"
            clean.isNotEmpty() -> "…****"
            else -> "пусто"
        }
        return ApiKeySummary(
            id = id,
            label = label.ifBlank { "Ключ" },
            maskedTail = tail,
            endpointOverride = endpointOverride,
            routePolicy = routePolicy,
            cooldownRemainingSec = remainingCooldownSec(nowMs),
            lastHttpCode = lastHttpCode,
            lastErrorSummary = lastErrorSummary,
            enabled = enabled
        )
    }
}

data class ApiKeySummary(
    val id: String,
    val label: String,
    val maskedTail: String,
    val endpointOverride: String,
    val routePolicy: TransportRoutePolicy,
    val cooldownRemainingSec: Long,
    val lastHttpCode: Int,
    val lastErrorSummary: String,
    val enabled: Boolean
) {
    val isHealthy: Boolean
        get() = enabled && cooldownRemainingSec <= 0L && lastHttpCode !in listOf(401, 403)
}

data class CascadeConfig(
    val enabled: Boolean = true,
    val maxAttempts: Int = 3,
    val allowCrossProviderFallback: Boolean = true,
    val allowVisionCrossProviderFallback: Boolean = false,
    val allowedFallbackProviders: Set<AiProvider> = emptySet()
)

data class CascadeAttemptRecord(
    val provider: AiProvider,
    val keyLabel: String,
    val routeBadgeRu: String,
    val httpCode: Int,
    val succeeded: Boolean,
    val summary: String
)

data class CascadeResult(
    val response: GeminiByokClient.GenerationResponse,
    val provider: AiProvider,
    val keyLabel: String,
    val routeBadgeRu: String,
    val attemptsUsed: Int,
    val usedFallbackProvider: Boolean,
    val attemptTrail: List<CascadeAttemptRecord> = emptyList()
)

/**
 * Fail-closed DNS implementation for proxied OkHttp clients.
 * Ensures remote hostnames are NEVER leaked to the carrier/ISP DNS resolver.
 * Proxy endpoints themselves (e.g. 127.0.0.1) remain reachable by IP literal.
 */
object StrictProxyDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val clean = hostname.trim().lowercase(Locale.ROOT)
        if (clean == "127.0.0.1" || clean == "localhost" || clean == "::1" || clean == "[::1]") {
            return listOf(InetAddress.getByAddress(hostname, byteArrayOf(127, 0, 0, 1)))
        }
        throw UnknownHostException("Локальный DNS заблокирован щитом прокси ($clean)")
    }
}

object TransportShieldGuard {
    const val DEADLINE_DIRECT_MS = 30_000L
    const val DEADLINE_TOR_MS = 50_000L

    @Volatile
    internal var testVpnActiveOverride: Boolean? = null

    @Volatile
    internal var testSocksProbeOverride: ((ByokManager.ProxyTransportConfig) -> GeminiByokClient.ProxyProbeResult)? = null

    fun isLoopbackUrl(url: String): Boolean {
        return try {
            val host = URI(url.trim()).host?.lowercase(Locale.ROOT).orEmpty()
            host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        } catch (_: Exception) {
            false
        }
    }

    fun isVpnActive(context: Context?): Boolean {
        testVpnActiveOverride?.let { return it }
        if (context == null) return false
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val activeNet = cm.activeNetwork
            if (activeNet != null) {
                val activeCaps = cm.getNetworkCapabilities(activeNet)
                if (activeCaps != null && activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true
                }
            }
            @Suppress("DEPRECATION")
            cm.allNetworks.any { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun resolveEffectiveRoutePolicy(
        globalConfig: ByokManager.ProxyTransportConfig,
        providerPolicy: TransportRoutePolicy,
        keyPolicy: TransportRoutePolicy
    ): TransportRoutePolicy {
        val chosen = when {
            keyPolicy != TransportRoutePolicy.INHERIT_GLOBAL -> keyPolicy
            providerPolicy != TransportRoutePolicy.INHERIT_GLOBAL -> providerPolicy
            else -> TransportRoutePolicy.INHERIT_GLOBAL
        }
        return if (chosen == TransportRoutePolicy.INHERIT_GLOBAL) {
            when (globalConfig.mode) {
                ByokManager.TransportMode.DIRECT_TLS -> TransportRoutePolicy.DIRECT_ALLOWED
                ByokManager.TransportMode.TOR_ORBOT_SOCKS5 -> TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED
                ByokManager.TransportMode.CUSTOM_SOCKS5 -> TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED
            }
        } else {
            chosen
        }
    }

    /**
     * Resolves the SOCKS5 endpoint to probe when a strict policy is requested.
     * If global mode is DIRECT_TLS, defaults to Orbot local Tor (127.0.0.1:9050).
     */
    fun proxyConfigForPolicy(
        globalConfig: ByokManager.ProxyTransportConfig,
        effectivePolicy: TransportRoutePolicy
    ): ByokManager.ProxyTransportConfig {
        return when {
            effectivePolicy == TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED &&
                globalConfig.mode == ByokManager.TransportMode.DIRECT_TLS ->
                ByokManager.ProxyTransportConfig(
                    mode = ByokManager.TransportMode.TOR_ORBOT_SOCKS5,
                    host = ByokManager.DEFAULT_TOR_HOST,
                    port = ByokManager.DEFAULT_TOR_PORT
                )
            else -> globalConfig
        }
    }

    fun deadlineMsFor(
        globalConfig: ByokManager.ProxyTransportConfig,
        effectivePolicy: TransportRoutePolicy
    ): Long {
        val usesSocks = effectivePolicy == TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED ||
            globalConfig.mode != ByokManager.TransportMode.DIRECT_TLS
        return if (usesSocks) DEADLINE_TOR_MS else DEADLINE_DIRECT_MS
    }

    suspend fun evaluateShield(
        context: Context?,
        globalConfig: ByokManager.ProxyTransportConfig,
        providerPolicy: TransportRoutePolicy,
        keyPolicy: TransportRoutePolicy,
        targetBaseUrl: String,
        allowLoopbackBypass: Boolean = true
    ): TransportShieldSnapshot {
        val effective = resolveEffectiveRoutePolicy(globalConfig, providerPolicy, keyPolicy)
        if (allowLoopbackBypass && isLoopbackUrl(targetBaseUrl)) {
            return TransportShieldSnapshot(
                effectivePolicy = effective,
                globalMode = globalConfig.mode,
                vpnActive = isVpnActive(context),
                socks5Reachable = false,
                allowed = true,
                isLocalLoopback = true,
                routeBadgeRu = "Локально (127.0.0.1)"
            )
        }

        val vpnActive = isVpnActive(context)
        val probeCfg = proxyConfigForPolicy(globalConfig, effective)
        val needProbe = effective == TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED ||
            (effective == TransportRoutePolicy.VPN_OR_TOR_ONLY && !vpnActive) ||
            probeCfg.mode != ByokManager.TransportMode.DIRECT_TLS

        val socksOk = if (needProbe) {
            val override = testSocksProbeOverride
            val res = if (override != null) {
                override(probeCfg)
            } else {
                GeminiByokClient.probeSocks5Proxy(probeCfg, timeoutMs = 1500)
            }
            res.socks5HandshakeOk
        } else {
            false
        }

        return when (effective) {
            TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED -> {
                if (socksOk) {
                    TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = vpnActive,
                        socks5Reachable = true,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = if (vpnActive) "VPN+Tor ${probeCfg.host}:${probeCfg.port}" else "Tor ${probeCfg.host}:${probeCfg.port}"
                    )
                } else {
                    TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = vpnActive,
                        socks5Reachable = false,
                        allowed = false,
                        isLocalLoopback = false,
                        routeBadgeRu = "БЛОК (нет Tor)",
                        blockReasonRu = "БЛОК ЩИТА: Tor/SOCKS5 (${probeCfg.host}:${probeCfg.port}) недоступен. В сеть оператора ничего не отправлено."
                    )
                }
            }
            TransportRoutePolicy.VPN_OR_TOR_ONLY -> {
                when {
                    socksOk -> TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = vpnActive,
                        socks5Reachable = true,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = if (vpnActive) "VPN+Tor" else "Tor ${probeCfg.host}:${probeCfg.port}"
                    )
                    vpnActive -> TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = true,
                        socks5Reachable = false,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = "VPN активен"
                    )
                    else -> TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = false,
                        socks5Reachable = false,
                        allowed = false,
                        isLocalLoopback = false,
                        routeBadgeRu = "БЛОК (нет VPN/Tor)",
                        blockReasonRu = "БЛОК ЩИТА: нет активного VPN или Tor. Включи Riseup VPN или Orbot — прямой трафик запрещён."
                    )
                }
            }
            TransportRoutePolicy.DIRECT_ALLOWED,
            TransportRoutePolicy.INHERIT_GLOBAL -> {
                if (socksOk) {
                    TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = vpnActive,
                        socks5Reachable = true,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = "Tor ${probeCfg.host}:${probeCfg.port}"
                    )
                } else if (vpnActive) {
                    TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = true,
                        socks5Reachable = false,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = "VPN (TLS)"
                    )
                } else {
                    TransportShieldSnapshot(
                        effectivePolicy = effective,
                        globalMode = globalConfig.mode,
                        vpnActive = false,
                        socks5Reachable = false,
                        allowed = true,
                        isLocalLoopback = false,
                        routeBadgeRu = "Прямо (риск!)",
                        carrierRiskWarningRu = "Без VPN/Tor оператор связи видит IP и домен сервера."
                    )
                }
            }
        }
    }

    fun parseRetryAfterMs(headerValue: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1000L).coerceIn(1_000L, 15 * 60_000L)
        }
        return try {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val parsed = fmt.parse(raw)?.time ?: return null
            (parsed - nowMs).coerceIn(1_000L, 15 * 60_000L)
        } catch (_: Exception) {
            null
        }
    }

    fun buildHttpFailure(
        provider: AiProvider,
        keyLabel: String,
        httpCode: Int,
        body: String,
        contentType: String? = null,
        cfRay: String? = null,
        requestId: String? = null,
        retryAfterHeader: String? = null,
        secretKey: String? = null
    ): LlmFailure {
        val retryAfterMs = parseRetryAfterMs(retryAfterHeader)
        val cleanContentType = contentType?.trim()?.takeIf { it.isNotEmpty() }
        val isHtml = cleanContentType?.contains("text/html", ignoreCase = true) == true ||
            body.trimStart().startsWith("<!doctype html", ignoreCase = true) ||
            body.trimStart().startsWith("<html", ignoreCase = true)

        var errType: String? = null
        var errCode: String? = null
        var parsedMsg = ""

        if (!isHtml && body.trimStart().startsWith("{")) {
            try {
                val root = JSONObject(body)
                val errObj = root.optJSONObject("error")
                val cfErrors = root.optJSONArray("errors")
                when {
                    errObj != null -> {
                        errType = errObj.optString("type").takeIf { it.isNotBlank() }
                            ?: errObj.optString("status").takeIf { it.isNotBlank() }
                        errCode = errObj.optString("code").takeIf { it.isNotBlank() }
                        parsedMsg = errObj.optString("message").ifBlank { errType.orEmpty() }
                    }
                    cfErrors != null && cfErrors.length() > 0 -> {
                        val first = cfErrors.optJSONObject(0)
                        errCode = first?.optString("code")?.takeIf { it.isNotBlank() }
                        parsedMsg = first?.optString("message").orEmpty()
                    }
                    else -> {
                        parsedMsg = root.optString("message").ifBlank { root.optString("detail") }
                    }
                }
            } catch (_: Exception) {
                parsedMsg = body.take(180).trim()
            }
        } else if (isHtml) {
            val titleMatch = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(body)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim()
            parsedMsg = if (!titleMatch.isNullOrBlank()) {
                "HTML-блок/защита (${titleMatch.take(80)})"
            } else {
                "HTML-ответ (вероятно WAF/Cloudflare фильтр или блок региона/IP)"
            }
        } else {
            parsedMsg = body.take(180).trim()
        }

        val safeMsg = ByokManager.sanitizeForLog(parsedMsg, secretKey)
        val low = "${safeMsg} ${errType.orEmpty()} ${errCode.orEmpty()}".lowercase(Locale.ROOT)
        val isThinkingErr = httpCode == 400 && (
            low.contains("thinking") ||
                low.contains("budget") ||
                low.contains("reasoning") ||
                low.contains("effort") ||
                low.contains("temperature") ||
                low.contains("unknown name") ||
                low.contains("extra_forbidden") ||
                low.contains("not support") ||
                low.contains("unsupported")
            )

        val diagSuffix = buildList {
            if (!cleanContentType.isNullOrBlank() && httpCode == 403) add("тип=${cleanContentType.substringBefore(';')}")
            if (!errType.isNullOrBlank()) add("type=$errType")
            if (!errCode.isNullOrBlank()) add("code=$errCode")
            if (!cfRay.isNullOrBlank()) add("cf-ray=$cfRay")
            if (!requestId.isNullOrBlank()) add("req=$requestId")
            if (retryAfterMs != null && httpCode == 429) add("пауза=${(retryAfterMs / 1000L).coerceAtLeast(1L)}с")
        }.joinToString(", ")

        val baseRu = when {
            httpCode == 400 && (low.contains("image") || low.contains("vision") || low.contains("multimodal")) ->
                "${provider.shortBadge}: выбранная модель не поддерживает картинки (400). Переключись на «💬 ТЕКСТ» или vision-модель. $safeMsg"
            httpCode == 400 -> "${provider.shortBadge}: ошибка запроса (400): $safeMsg"
            httpCode == 401 -> "${provider.shortBadge}: ключ не принят (401): $safeMsg"
            httpCode == 403 && isHtml ->
                "${provider.shortBadge}: 403 HTML-блок (WAF/Cloudflare или блокировка IP/выходного узла Tor — смени ноду или VPN): $safeMsg"
            httpCode == 403 ->
                "${provider.shortBadge}: нет доступа к ключу/модели (403): $safeMsg"
            httpCode == 402 -> "${provider.shortBadge}: нужен баланс или бесплатный тариф (:free) (402): $safeMsg"
            httpCode == 404 -> "${provider.shortBadge}: модель или адрес не найдены (404): $safeMsg"
            httpCode == 429 -> "${provider.shortBadge}: лимит запросов исчерпан (429): $safeMsg"
            safeMsg.isNotBlank() -> "${provider.shortBadge} HTTP $httpCode: $safeMsg"
            else -> "${provider.shortBadge}: HTTP ошибка $httpCode"
        }

        val fullRu = if (diagSuffix.isNotBlank()) "$baseRu [$diagSuffix]" else baseRu

        return LlmFailure(
            provider = provider,
            keyLabel = keyLabel,
            httpCode = httpCode,
            retryAfterMs = retryAfterMs,
            errorType = errType,
            errorCode = errCode,
            contentType = cleanContentType,
            cfRay = cfRay?.trim()?.takeIf { it.isNotEmpty() },
            requestId = requestId?.trim()?.takeIf { it.isNotEmpty() },
            messageRu = ByokManager.sanitizeForLog(fullRu, secretKey),
            isThinkingParamError = isThinkingErr,
            isRateLimit = httpCode == 429,
            isAuthOrForbidden = httpCode == 401 || httpCode == 403,
            isTransportBlocked = false,
            isTimeoutOrNetwork = httpCode in listOf(408, 502, 503, 504)
        )
    }
}
