package com.example.assist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Proxy
import java.net.URI
import java.util.Arrays
import java.util.Locale

/**
 * MultiProviderAiClient:
 * Unified BYOK REST client across 7 providers / 3 protocols:
 * - GEMINI_NATIVE -> GeminiByokClient
 * - ANTHROPIC_MESSAGES -> Claude (/v1/messages, /v1/models)
 * - OPENAI_COMPATIBLE -> Groq, OpenRouter, NVIDIA NIM, Cloudflare Workers AI, Custom OpenAI
 *
 * Security & privacy guarantees:
 * - Uses GeminiByokClient.buildClientForTransport (TLS 1.3/1.2, no redirects, no HTTP cache, Tor/SOCKS5 support).
 * - Sanitizes all HTTP logs & exceptions against token leakage.
 * - Transcodes clean WebP/arbitrary bitmaps into clean JPEG (zero EXIF) for OpenAI/Anthropic vision compatibility.
 */
object MultiProviderAiClient {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val ANONYMOUS_USER_AGENT = "Zver/1.0"
    private const val ANTHROPIC_VERSION = "2023-06-01"

    internal fun buildClientForEndpoint(
        transportConfig: ByokManager.ProxyTransportConfig,
        baseUrl: String
    ): OkHttpClient {
        val baseClient = GeminiByokClient.buildClientForTransport(transportConfig)
        if (!baseUrl.startsWith("http://", ignoreCase = true)) {
            return baseClient
        }
        val host = try {
            URI(baseUrl).host?.lowercase(Locale.ROOT).orEmpty()
        } catch (_: Exception) {
            ""
        }
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        return if (isLoopback) {
            baseClient.newBuilder()
                .connectionSpecs(listOf(okhttp3.ConnectionSpec.CLEARTEXT))
                .proxy(Proxy.NO_PROXY)
                .dns(okhttp3.Dns.SYSTEM)
                .build()
        } else {
            baseClient
        }
    }

    internal fun resolveBaseUrl(
        provider: AiProvider,
        endpointOrAccountId: String = ""
    ): Result<String> {
        return AiProviderCatalog.validateBaseUrlForProvider(provider, endpointOrAccountId)
    }

    private fun isThinkingStyleModel(modelId: String): Boolean {
        val low = modelId.lowercase(Locale.ROOT)
        return low.contains("r1") ||
            low.contains("qwq") ||
            low.contains("thinking") ||
            low.contains("reasoning") ||
            low.contains("reasoner") ||
            low.contains("gpt-oss") ||
            low.contains("o1-") ||
            low.contains("o3-") ||
            low == "o1" ||
            low == "o3" ||
            low.contains("nemotron-3-ultra") ||
            low.contains("glm-4.5") ||
            low.contains("glm-4.6") ||
            low.contains("glm-4.7") ||
            low.contains("glm-5") ||
            low.contains("kimi-k") ||
            low.contains("step-5") ||
            low.contains("inkling") ||
            low.contains("claude-3-7") ||
            low.contains("sonnet-4")
    }

    /**
     * Converts clean image bytes into a JPEG/PNG payload safe for OpenAI-compatible or Anthropic endpoints.
     * Note: Gemini supports WebP natively; OpenAI/Groq/NVIDIA/Cloudflare vision endpoints mostly require JPEG/PNG.
     */
    internal fun ensureVisionCompatibleImage(
        rawBytes: ByteArray,
        mimeType: String,
        targetProtocol: AiProtocol
    ): Pair<ByteArray, String> {
        if (targetProtocol == AiProtocol.GEMINI_NATIVE) {
            return rawBytes to mimeType
        }
        val lowMime = mimeType.lowercase(Locale.ROOT)
        if (lowMime == "image/jpeg" || lowMime == "image/jpg") {
            return rawBytes to "image/jpeg"
        }
        if (lowMime == "image/png") {
            return rawBytes to "image/png"
        }
        if (targetProtocol == AiProtocol.ANTHROPIC_MESSAGES && lowMime == "image/webp") {
            return rawBytes to "image/webp"
        }
        // Re-encode WebP/other clean image bytes into clean in-memory JPEG (no EXIF)
        val bmp = try {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        } catch (_: Exception) {
            null
        } ?: return rawBytes to "image/jpeg"
        return try {
            val baos = ByteArrayOutputStream(32_768)
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos)
            baos.toByteArray() to "image/jpeg"
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    suspend fun fetchAvailableModels(
        provider: AiProvider,
        apiKeyChars: CharArray,
        endpointOrAccountId: String = "",
        transportConfig: ByokManager.ProxyTransportConfig = ByokManager.ProxyTransportConfig()
    ): Result<List<ByokManager.DiscoveredModel>> = withContext(Dispatchers.IO) {
        if (provider == AiProvider.GEMINI) {
            return@withContext GeminiByokClient.fetchAvailableModels(apiKeyChars, transportConfig)
        }

        val keyCopy = apiKeyChars.clone()
        val keyString = String(keyCopy).trim()
        try {
            if (keyString.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("API-ключ для ${provider.shortBadge} пустой"))
            }
            val baseUrl = resolveBaseUrl(provider, endpointOrAccountId).getOrElse {
                return@withContext Result.failure(it)
            }
            val activeClient = buildClientForEndpoint(transportConfig, baseUrl)

            when (provider.protocol) {
                AiProtocol.ANTHROPIC_MESSAGES -> fetchAnthropicModels(activeClient, baseUrl, keyString)
                AiProtocol.OPENAI_COMPATIBLE -> fetchOpenAiCompatibleModels(activeClient, provider, baseUrl, keyString)
                AiProtocol.GEMINI_NATIVE -> Result.success(AiProviderCatalog.curatedModelsFor(provider))
            }
        } finally {
            Arrays.fill(keyCopy, '0')
        }
    }

    private fun fetchAnthropicModels(
        client: OkHttpClient,
        baseUrl: String,
        keyString: String
    ): Result<List<ByokManager.DiscoveredModel>> {
        val startMs = System.currentTimeMillis()
        val endpointUrl = "$baseUrl/models?limit=50"
        return try {
            val req = Request.Builder()
                .url(endpointUrl)
                .get()
                .header("User-Agent", ANONYMOUS_USER_AGENT)
                .addHeader("x-api-key", keyString)
                .addHeader("anthropic-version", ANTHROPIC_VERSION)
                .build()

            client.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - startMs
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403) {
                        val failure = TransportShieldGuard.buildHttpFailure(
                            provider = AiProvider.CLAUDE,
                            keyLabel = "",
                            httpCode = resp.code,
                            body = body,
                            contentType = resp.header("Content-Type"),
                            cfRay = resp.header("cf-ray"),
                            requestId = resp.header("x-request-id") ?: resp.header("request-id"),
                            retryAfterHeader = resp.header("Retry-After"),
                            secretKey = keyString
                        )
                        ByokManager.recordHttpLog("GET", "/v1/models", resp.code, latency, failure.messageRu, keyString)
                        return Result.failure(LlmFailureException(failure))
                    }
                    // Older keys or restricted endpoints can fall back to curated Anthropic models
                    val fallback = AiProviderCatalog.curatedModelsFor(AiProvider.CLAUDE)
                    ByokManager.recordHttpLog("GET", "/v1/models", resp.code, latency, "fallback=${fallback.size}", keyString)
                    return Result.success(fallback)
                }
                val parsed = parseAnthropicModelsJson(body)
                val finalModels = (parsed + AiProviderCatalog.curatedModelsFor(AiProvider.CLAUDE)).distinctBy { it.id }
                ByokManager.recordHttpLog("GET", "/v1/models", resp.code, latency, "моделей=${finalModels.size}", keyString)
                Result.success(finalModels)
            }
        } catch (e: Exception) {
            val mapped = ByokManager.sanitizeForLog(mapProviderNetworkError(AiProvider.CLAUDE, e), keyString)
            ByokManager.recordHttpLog("GET", "/v1/models", -1, System.currentTimeMillis() - startMs, mapped, keyString)
            Result.failure(IllegalStateException(mapped))
        }
    }

    private fun fetchOpenAiCompatibleModels(
        client: OkHttpClient,
        provider: AiProvider,
        baseUrl: String,
        keyString: String
    ): Result<List<ByokManager.DiscoveredModel>> {
        val startMs = System.currentTimeMillis()
        val modelsUrl = "$baseUrl/models"
        val logEndpoint = if (provider == AiProvider.CLOUDFLARE) "/cloudflare/ai/v1/models" else "$baseUrl/models"
        return try {
            val reqBuilder = Request.Builder()
                .url(modelsUrl)
                .get()
                .header("User-Agent", ANONYMOUS_USER_AGENT)
                .addHeader("Authorization", "Bearer $keyString")
            if (provider == AiProvider.OPENROUTER) {
                reqBuilder.addHeader("X-Title", "Zver")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val latency = System.currentTimeMillis() - startMs
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403) {
                        val failure = TransportShieldGuard.buildHttpFailure(
                            provider = provider,
                            keyLabel = "",
                            httpCode = resp.code,
                            body = body,
                            contentType = resp.header("Content-Type"),
                            cfRay = resp.header("cf-ray"),
                            requestId = resp.header("x-request-id") ?: resp.header("request-id"),
                            retryAfterHeader = resp.header("Retry-After"),
                            secretKey = keyString
                        )
                        ByokManager.recordHttpLog("GET", logEndpoint, resp.code, latency, failure.messageRu, keyString)
                        return Result.failure(LlmFailureException(failure))
                    }
                    // Some OpenAI-compatible gateways (or Cloudflare scoped tokens) don't expose /models
                    if (resp.code == 404 || resp.code == 405) {
                        val curated = AiProviderCatalog.curatedModelsFor(provider)
                        ByokManager.recordHttpLog("GET", logEndpoint, resp.code, latency, "curated=${curated.size}", keyString)
                        return Result.success(curated)
                    }
                    val failure = TransportShieldGuard.buildHttpFailure(
                        provider = provider,
                        keyLabel = "",
                        httpCode = resp.code,
                        body = body,
                        contentType = resp.header("Content-Type"),
                        cfRay = resp.header("cf-ray"),
                        requestId = resp.header("x-request-id") ?: resp.header("request-id"),
                        retryAfterHeader = resp.header("Retry-After"),
                        secretKey = keyString
                    )
                    ByokManager.recordHttpLog("GET", logEndpoint, resp.code, latency, failure.messageRu, keyString)
                    return Result.failure(LlmFailureException(failure))
                }

                val parsed = parseOpenAiModelsJson(body, provider)
                val merged = if (parsed.isEmpty()) {
                    AiProviderCatalog.curatedModelsFor(provider)
                } else {
                    sortProviderModels(provider, parsed)
                }
                ByokManager.recordHttpLog("GET", logEndpoint, resp.code, latency, "моделей=${merged.size}", keyString)
                Result.success(merged)
            }
        } catch (e: Exception) {
            val mapped = ByokManager.sanitizeForLog(mapProviderNetworkError(provider, e), keyString)
            ByokManager.recordHttpLog("GET", logEndpoint, -1, System.currentTimeMillis() - startMs, mapped, keyString)
            Result.failure(IllegalStateException(mapped))
        }
    }

    suspend fun generateContent(
        provider: AiProvider,
        apiKeyChars: CharArray,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/webp",
        extraImages: List<Pair<ByteArray, String>> = emptyList(),
        endpointOrAccountId: String = "",
        transportConfig: ByokManager.ProxyTransportConfig = ByokManager.ProxyTransportConfig(),
        historyTurns: List<Pair<String, String>> = emptyList(),
        reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
        keyLabel: String = "",
        context: Context? = null,
        providerRoutePolicy: TransportRoutePolicy = TransportRoutePolicy.INHERIT_GLOBAL,
        keyRoutePolicy: TransportRoutePolicy = TransportRoutePolicy.INHERIT_GLOBAL
    ): Result<GeminiByokClient.GenerationResponse> = withContext(Dispatchers.IO) {
        if (provider == AiProvider.GEMINI) {
            return@withContext GeminiByokClient.generateContent(
                apiKeyChars = apiKeyChars,
                modelId = modelId,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                imageBytes = imageBytes,
                imageMimeType = imageMimeType,
                extraImages = extraImages,
                transportConfig = transportConfig,
                historyTurns = historyTurns,
                reasoningLevel = reasoningLevel,
                keyLabel = keyLabel,
                context = context,
                providerRoutePolicy = providerRoutePolicy,
                keyRoutePolicy = keyRoutePolicy
            )
        }

        val keyCopy = apiKeyChars.clone()
        val keyString = String(keyCopy).trim()
        val cleanModel = modelId.trim().ifEmpty { provider.defaultModel }
        val startMs = System.currentTimeMillis()
        val tempTranscoded = mutableListOf<ByteArray>()
        try {
            if (keyString.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("API-ключ для ${provider.shortBadge} пустой"))
            }
            val baseUrl = resolveBaseUrl(provider, endpointOrAccountId).getOrElse {
                return@withContext Result.failure(it)
            }
            val effectivePolicy = TransportShieldGuard.resolveEffectiveRoutePolicy(
                transportConfig,
                providerRoutePolicy,
                keyRoutePolicy
            )
            val effectiveTransport = if (TransportShieldGuard.isLoopbackUrl(baseUrl)) {
                transportConfig
            } else {
                val shield = TransportShieldGuard.evaluateShield(
                    context = context,
                    globalConfig = transportConfig,
                    providerPolicy = providerRoutePolicy,
                    keyPolicy = keyRoutePolicy,
                    targetBaseUrl = baseUrl
                )
                if (!shield.allowed) {
                    val msg = shield.blockReasonRu ?: "Блок щита связи"
                    ByokManager.recordHttpLog("POST", "/${provider.id}/chat", -2, 0L, msg, keyString)
                    return@withContext Result.failure(
                        LlmFailureException(
                            LlmFailure(
                                provider = provider,
                                keyLabel = keyLabel,
                                httpCode = 0,
                                messageRu = msg,
                                isTransportBlocked = true
                            )
                        )
                    )
                }
                TransportShieldGuard.proxyConfigForPolicy(transportConfig, effectivePolicy)
            }
            val activeClient = buildClientForEndpoint(effectiveTransport, baseUrl)

            // Prepare vision-safe image payloads (converting WebP -> clean JPEG when required)
            val safePrimary = if (imageBytes != null && imageBytes.isNotEmpty()) {
                ensureVisionCompatibleImage(imageBytes, imageMimeType, provider.protocol).also {
                    if (it.first !== imageBytes) tempTranscoded.add(it.first)
                }
            } else null

            val safeExtras = extraImages.mapNotNull { (bytes, mime) ->
                if (bytes.isEmpty()) null else {
                    ensureVisionCompatibleImage(bytes, mime, provider.protocol).also {
                        if (it.first !== bytes) tempTranscoded.add(it.first)
                    }
                }
            }

            when (provider.protocol) {
                AiProtocol.ANTHROPIC_MESSAGES -> {
                    var allowThinking = reasoningLevel in listOf(ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
                    for (attempt in 0..1) {
                        val payload = buildAnthropicRequestJson(
                            modelId = cleanModel,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            primaryImage = safePrimary,
                            extraImages = safeExtras,
                            historyTurns = historyTurns,
                            reasoningLevel = reasoningLevel,
                            allowThinkingConfig = allowThinking
                        )
                        val req = Request.Builder()
                            .url("$baseUrl/messages")
                            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                            .header("User-Agent", ANONYMOUS_USER_AGENT)
                            .addHeader("x-api-key", keyString)
                            .addHeader("anthropic-version", ANTHROPIC_VERSION)
                            .build()

                        activeClient.newCall(req).execute().use { resp ->
                            val latency = System.currentTimeMillis() - startMs
                            val body = resp.body?.string().orEmpty()
                            if (!resp.isSuccessful) {
                                val lowBody = body.lowercase(Locale.ROOT)
                                if (attempt == 0 && allowThinking && resp.code == 400 &&
                                    (lowBody.contains("thinking") ||
                                        lowBody.contains("budget") ||
                                        lowBody.contains("temperature") ||
                                        lowBody.contains("unsupported") ||
                                        lowBody.contains("not support"))
                                ) {
                                    allowThinking = false
                                    return@use
                                }
                                val failure = TransportShieldGuard.buildHttpFailure(
                                    provider = provider,
                                    keyLabel = keyLabel,
                                    httpCode = resp.code,
                                    body = body,
                                    contentType = resp.header("Content-Type"),
                                    cfRay = resp.header("cf-ray"),
                                    requestId = resp.header("x-request-id") ?: resp.header("request-id"),
                                    retryAfterHeader = resp.header("Retry-After"),
                                    secretKey = keyString
                                )
                                ByokManager.recordHttpLog("POST", "/v1/messages", resp.code, latency, failure.messageRu, keyString)
                                ByokManager.recordStats(cleanModel, 0, 0, 0, latency, success = false)
                                return@withContext Result.failure(LlmFailureException(failure))
                            }
                            val parsed = parseAnthropicResponseJson(body, cleanModel, latency)
                            ByokManager.recordHttpLog(
                                "POST",
                                "/v1/messages",
                                resp.code,
                                latency,
                                "токены=${parsed.totalTokens} (вход=${parsed.promptTokens}, выход=${parsed.outputTokens}), кадр=${if (safePrimary != null) "да" else "нет"}",
                                keyString
                            )
                            ByokManager.recordStats(cleanModel, parsed.promptTokens, parsed.outputTokens, parsed.totalTokens, latency, success = true)
                            return@withContext Result.success(parsed)
                        }
                    }
                    Result.failure(IllegalStateException("${provider.shortBadge}: запрос к $cleanModel не завершён"))
                }

                AiProtocol.OPENAI_COMPATIBLE -> {
                    var allowReasoningEffort = reasoningLevel in listOf(ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
                    val chatUrl = "$baseUrl/chat/completions"
                    val logEndpoint = if (provider == AiProvider.CLOUDFLARE) "/cloudflare/ai/v1/chat/completions" else "$baseUrl/chat/completions"
                    for (attempt in 0..1) {
                        val payload = buildOpenAiChatRequestJson(
                            modelId = cleanModel,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            primaryImage = safePrimary,
                            extraImages = safeExtras,
                            historyTurns = historyTurns,
                            reasoningLevel = reasoningLevel,
                            allowReasoningEffort = allowReasoningEffort
                        )
                        val reqBuilder = Request.Builder()
                            .url(chatUrl)
                            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                            .header("User-Agent", ANONYMOUS_USER_AGENT)
                            .addHeader("Authorization", "Bearer $keyString")
                        if (provider == AiProvider.OPENROUTER) {
                            reqBuilder.addHeader("X-Title", "Zver")
                        }

                        activeClient.newCall(reqBuilder.build()).execute().use { resp ->
                            val latency = System.currentTimeMillis() - startMs
                            val body = resp.body?.string().orEmpty()
                            if (!resp.isSuccessful) {
                                val lowBody = body.lowercase(Locale.ROOT)
                                if (attempt == 0 && allowReasoningEffort && resp.code == 400 &&
                                    (lowBody.contains("reasoning") ||
                                        lowBody.contains("effort") ||
                                        lowBody.contains("unsupported") ||
                                        lowBody.contains("unknown") ||
                                        lowBody.contains("extra_forbidden"))
                                ) {
                                    allowReasoningEffort = false
                                    return@use
                                }
                                val failure = TransportShieldGuard.buildHttpFailure(
                                    provider = provider,
                                    keyLabel = keyLabel,
                                    httpCode = resp.code,
                                    body = body,
                                    contentType = resp.header("Content-Type"),
                                    cfRay = resp.header("cf-ray"),
                                    requestId = resp.header("x-request-id") ?: resp.header("request-id"),
                                    retryAfterHeader = resp.header("Retry-After"),
                                    secretKey = keyString
                                )
                                ByokManager.recordHttpLog("POST", logEndpoint, resp.code, latency, failure.messageRu, keyString)
                                ByokManager.recordStats(cleanModel, 0, 0, 0, latency, success = false)
                                return@withContext Result.failure(LlmFailureException(failure))
                            }
                            val parsed = parseOpenAiChatResponseJson(body, cleanModel, latency)
                            ByokManager.recordHttpLog(
                                "POST",
                                logEndpoint,
                                resp.code,
                                latency,
                                "токены=${parsed.totalTokens} (вход=${parsed.promptTokens}, выход=${parsed.outputTokens}), кадр=${if (safePrimary != null) "да" else "нет"}",
                                keyString
                            )
                            ByokManager.recordStats(cleanModel, parsed.promptTokens, parsed.outputTokens, parsed.totalTokens, latency, success = true)
                            return@withContext Result.success(parsed)
                        }
                    }
                    Result.failure(IllegalStateException("${provider.shortBadge}: запрос к $cleanModel не завершён"))
                }

                AiProtocol.GEMINI_NATIVE -> Result.failure(IllegalStateException("Unexpected native branch"))
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - startMs
            val mapped = ByokManager.sanitizeForLog(mapProviderNetworkError(provider, e), keyString)
            ByokManager.recordHttpLog("POST", "/${provider.id}/chat", -1, latency, mapped, keyString)
            ByokManager.recordStats(cleanModel, 0, 0, 0, latency, success = false)
            Result.failure(IllegalStateException(mapped))
        } finally {
            Arrays.fill(keyCopy, '0')
            tempTranscoded.forEach { Arrays.fill(it, 0.toByte()) }
        }
    }

    /**
     * Smart auto-cascade across pooled keys of the active provider and (if enabled) fallback providers.
     *
     * Guarantees:
     * - Max 3 attempts total (`cascadeConfig.maxAttempts.coerceIn(1, 3)`).
     * - Strict total deadline: 30s direct/VPN, 50s Tor/SOCKS5.
     * - On 429: marks key on cooldown honoring `Retry-After` and rotates to next ready key.
     * - On 401/403: flags key health without deleting it.
     * - NEVER bypasses a fail-closed TransportShield block onto a weaker/direct route.
     * - Cross-provider Vision fallback requires explicit user opt-in AND VisionSupport.YES target model.
     */
    suspend fun generateWithCascade(
        context: Context,
        primaryProvider: AiProvider,
        primaryModelId: String,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/webp",
        extraImages: List<Pair<ByteArray, String>> = emptyList(),
        transportConfig: ByokManager.ProxyTransportConfig = ByokManager.getTransportConfig(context),
        historyTurns: List<Pair<String, String>> = emptyList(),
        reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
        cascadeConfig: CascadeConfig = ByokManager.getCascadeConfig(context)
    ): Result<CascadeResult> = withContext(Dispatchers.IO) {
        val hasImage = (imageBytes != null && imageBytes.isNotEmpty()) || extraImages.any { it.first.isNotEmpty() }
        val maxAttempts = if (cascadeConfig.enabled) cascadeConfig.maxAttempts.coerceIn(1, 3) else 1
        val nowMs = System.currentTimeMillis()
        val trail = mutableListOf<CascadeAttemptRecord>()

        data class CandidateTarget(
            val provider: AiProvider,
            val modelId: String,
            val keyEntry: ApiKeyEntry,
            val endpoint: String,
            val providerPolicy: TransportRoutePolicy,
            val isFallbackProvider: Boolean
        )

        val candidates = mutableListOf<CandidateTarget>()

        // 1. Active provider pool (healthy non-cooldown keys first)
        val primaryProviderPolicy = ByokManager.getProviderRoutePolicy(context, primaryProvider)
        val primarySharedEndpoint = ByokManager.getProviderEndpointConfig(context, primaryProvider)
        val primaryKeys = ByokManager.getKeyPoolEntries(context, primaryProvider)
            .filter { it.enabled && it.secret.isNotBlank() }
        val readyPrimary = primaryKeys.filter { !it.isInCooldown(nowMs) }
        val orderedPrimary = if (readyPrimary.isNotEmpty()) readyPrimary else primaryKeys.sortedBy { it.cooldownUntilMs }
        for (k in orderedPrimary) {
            candidates.add(
                CandidateTarget(
                    provider = primaryProvider,
                    modelId = primaryModelId.trim().ifEmpty { primaryProvider.defaultModel },
                    keyEntry = k,
                    endpoint = k.endpointOverride.ifBlank { primarySharedEndpoint },
                    providerPolicy = primaryProviderPolicy,
                    isFallbackProvider = false
                )
            )
        }

        // 2. Cross-provider fallback (strictly gated for images!)
        if (cascadeConfig.enabled && cascadeConfig.allowCrossProviderFallback) {
            val allowImages = !hasImage || cascadeConfig.allowVisionCrossProviderFallback
            if (allowImages) {
                val allowedPool = if (hasImage) {
                    cascadeConfig.allowedFallbackProviders
                } else {
                    if (cascadeConfig.allowedFallbackProviders.isNotEmpty()) {
                        cascadeConfig.allowedFallbackProviders
                    } else {
                        AiProvider.values().toSet()
                    }
                }
                for (fp in allowedPool) {
                    if (fp == primaryProvider) continue
                    val fbModel = ByokManager.getModelName(context, fp).ifBlank { fp.defaultModel }
                    if (hasImage && AiProviderCatalog.inferVisionSupport(fp, fbModel) != VisionSupport.YES) {
                        continue
                    }
                    val fbPolicy = ByokManager.getProviderRoutePolicy(context, fp)
                    val fbSharedEndpoint = ByokManager.getProviderEndpointConfig(context, fp)
                    val fbKeys = ByokManager.getKeyPoolEntries(context, fp)
                        .filter { it.enabled && it.secret.isNotBlank() && !it.isInCooldown(nowMs) }
                    for (k in fbKeys.take(1)) {
                        candidates.add(
                            CandidateTarget(
                                provider = fp,
                                modelId = fbModel,
                                keyEntry = k,
                                endpoint = k.endpointOverride.ifBlank { fbSharedEndpoint },
                                providerPolicy = fbPolicy,
                                isFallbackProvider = true
                            )
                        )
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            return@withContext Result.failure(
                LlmFailureException(
                    LlmFailure(
                        provider = primaryProvider,
                        messageRu = "Нет активных ключей для ${primaryProvider.shortBadge} (и резервных провайдеров)."
                    )
                )
            )
        }

        val primaryEffectivePolicy = TransportShieldGuard.resolveEffectiveRoutePolicy(
            transportConfig,
            primaryProviderPolicy,
            candidates.first().keyEntry.routePolicy
        )
        val deadlineMs = TransportShieldGuard.deadlineMsFor(transportConfig, primaryEffectivePolicy)
        var lastError: Throwable? = null

        val cappedCandidates = candidates.take(maxAttempts)
        val timedOutResult = withTimeoutOrNull(deadlineMs) {
            for ((idx, target) in cappedCandidates.withIndex()) {
                val effPolicy = TransportShieldGuard.resolveEffectiveRoutePolicy(
                    transportConfig,
                    target.providerPolicy,
                    target.keyEntry.routePolicy
                )
                val targetUrl = if (target.provider == AiProvider.GEMINI) {
                    GeminiByokClient.testBaseUrlOverride ?: target.provider.defaultBaseUrl
                } else {
                    resolveBaseUrl(target.provider, target.endpoint).getOrElse { err ->
                        lastError = err
                        trail.add(CascadeAttemptRecord(target.provider, target.keyEntry.label, effPolicy.shortRu, 0, false, err.message.orEmpty()))
                        continue
                    }
                }
                val shield = if (TransportShieldGuard.isLoopbackUrl(targetUrl)) {
                    TransportShieldSnapshot(
                        effectivePolicy = effPolicy,
                        globalMode = transportConfig.mode,
                        vpnActive = false,
                        socks5Reachable = false,
                        allowed = true,
                        isLocalLoopback = true,
                        routeBadgeRu = "Локально (127.0.0.1)"
                    )
                } else {
                    TransportShieldGuard.evaluateShield(
                        context = context,
                        globalConfig = transportConfig,
                        providerPolicy = target.providerPolicy,
                        keyPolicy = target.keyEntry.routePolicy,
                        targetBaseUrl = targetUrl
                    )
                }
                if (!shield.allowed) {
                    val blockMsg = shield.blockReasonRu ?: "Заблокировано щитом связи"
                    val blockedFailure = LlmFailure(
                        provider = target.provider,
                        keyLabel = target.keyEntry.label,
                        httpCode = 0,
                        messageRu = blockMsg,
                        isTransportBlocked = true
                    )
                    trail.add(CascadeAttemptRecord(target.provider, target.keyEntry.label, shield.routeBadgeRu, 0, false, blockMsg))
                    // Fail-closed: NEVER bypass a blocked shield to a weaker/direct route!
                    return@withTimeoutOrNull Result.failure<CascadeResult>(LlmFailureException(blockedFailure))
                }

                val keyChars = target.keyEntry.secret.toCharArray()
                val res = try {
                    generateContent(
                        provider = target.provider,
                        apiKeyChars = keyChars,
                        modelId = target.modelId,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        imageBytes = imageBytes,
                        imageMimeType = imageMimeType,
                        extraImages = extraImages,
                        endpointOrAccountId = target.endpoint,
                        transportConfig = transportConfig,
                        historyTurns = historyTurns,
                        reasoningLevel = reasoningLevel,
                        keyLabel = target.keyEntry.label,
                        context = context,
                        providerRoutePolicy = target.providerPolicy,
                        keyRoutePolicy = target.keyEntry.routePolicy
                    )
                } finally {
                    Arrays.fill(keyChars, '0')
                }

                val ok = res.getOrNull()
                if (ok != null) {
                    ByokManager.markKeyHealthy(context, target.provider, target.keyEntry.id)
                    trail.add(CascadeAttemptRecord(target.provider, target.keyEntry.label, shield.routeBadgeRu, 200, true, "OK"))
                    return@withTimeoutOrNull Result.success(
                        CascadeResult(
                            response = ok,
                            provider = target.provider,
                            keyLabel = target.keyEntry.label,
                            routeBadgeRu = shield.routeBadgeRu,
                            attemptsUsed = idx + 1,
                            usedFallbackProvider = target.isFallbackProvider,
                            attemptTrail = trail.toList()
                        )
                    )
                }

                val err = res.exceptionOrNull()
                lastError = err
                val failure = (err as? LlmFailureException)?.failure
                when {
                    failure?.isTransportBlocked == true -> {
                        trail.add(CascadeAttemptRecord(target.provider, target.keyEntry.label, shield.routeBadgeRu, 0, false, failure.messageRu))
                        return@withTimeoutOrNull Result.failure<CascadeResult>(LlmFailureException(failure))
                    }
                    failure?.isRateLimit == true -> {
                        ByokManager.markKeyRateLimited(
                            context = context,
                            provider = target.provider,
                            keyId = target.keyEntry.id,
                            httpCode = failure.httpCode,
                            retryAfterMs = failure.retryAfterMs,
                            summary = failure.messageRu
                        )
                    }
                    failure?.isAuthOrForbidden == true -> {
                        ByokManager.markKeyAuthError(
                            context = context,
                            provider = target.provider,
                            keyId = target.keyEntry.id,
                            httpCode = failure.httpCode,
                            summary = failure.messageRu
                        )
                    }
                }
                trail.add(
                    CascadeAttemptRecord(
                        provider = target.provider,
                        keyLabel = target.keyEntry.label,
                        routeBadgeRu = shield.routeBadgeRu,
                        httpCode = failure?.httpCode ?: -1,
                        succeeded = false,
                        summary = failure?.messageRu ?: err?.message.orEmpty()
                    )
                )
            }
            Result.failure(
                lastError ?: IllegalStateException("Все попытки каскада (${cappedCandidates.size}) завершились ошибкой")
            )
        }

        timedOutResult ?: Result.failure(
            LlmFailureException(
                LlmFailure(
                    provider = primaryProvider,
                    messageRu = "Таймаут каскада (${deadlineMs / 1000L}с) — ни один ключ не успел ответить.",
                    isTimeoutOrNetwork = true
                )
            )
        )
    }

    internal fun buildAnthropicRequestJson(
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        primaryImage: Pair<ByteArray, String>? = null,
        extraImages: List<Pair<ByteArray, String>> = emptyList(),
        historyTurns: List<Pair<String, String>> = emptyList(),
        reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
        allowThinkingConfig: Boolean = true
    ): JSONObject {
        val messages = JSONArray()
        for ((uTurn, aTurn) in historyTurns.takeLast(4)) {
            val uClean = uTurn.trim().take(400)
            val aClean = aTurn.trim().take(700)
            if (uClean.isNotEmpty() && aClean.isNotEmpty()) {
                messages.put(JSONObject().put("role", "user").put("content", uClean))
                messages.put(JSONObject().put("role", "assistant").put("content", aClean))
            }
        }

        val currentContent = JSONArray()
        if (primaryImage != null && primaryImage.first.isNotEmpty()) {
            currentContent.put(
                JSONObject().apply {
                    put("type", "image")
                    put(
                        "source",
                        JSONObject().apply {
                            put("type", "base64")
                            put("media_type", primaryImage.second)
                            put("data", Base64.encodeToString(primaryImage.first, Base64.NO_WRAP))
                        }
                    )
                }
            )
        }
        for ((bytes, mime) in extraImages) {
            if (bytes.isNotEmpty()) {
                currentContent.put(
                    JSONObject().apply {
                        put("type", "image")
                        put(
                            "source",
                            JSONObject().apply {
                                put("type", "base64")
                                put("media_type", mime)
                                put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                            }
                        )
                    }
                )
            }
        }
        currentContent.put(JSONObject().put("type", "text").put("text", userPrompt))
        messages.put(JSONObject().put("role", "user").put("content", currentContent))

        val budgetTokens = when (reasoningLevel) {
            ReasoningLevel.LOW -> 1024
            ReasoningLevel.MEDIUM -> 4096
            ReasoningLevel.HIGH -> 8192
            ReasoningLevel.AUTO, ReasoningLevel.OFF -> 0
        }
        val enableThinking = allowThinkingConfig && budgetTokens > 0
        val maxTokens = when (reasoningLevel) {
            ReasoningLevel.AUTO -> if (isThinkingStyleModel(modelId)) 2048 else 1200
            ReasoningLevel.OFF -> 1200
            ReasoningLevel.LOW -> 4096
            ReasoningLevel.MEDIUM -> 8192
            ReasoningLevel.HIGH -> 12288
        }

        return JSONObject().apply {
            put("model", modelId)
            put("max_tokens", maxTokens)
            if (enableThinking) {
                put(
                    "thinking",
                    JSONObject().apply {
                        put("type", "enabled")
                        put("budget_tokens", budgetTokens)
                    }
                )
            } else {
                put("temperature", 0.35)
            }
            if (systemPrompt.isNotBlank()) {
                put("system", systemPrompt)
            }
            put("messages", messages)
        }
    }

    internal fun buildOpenAiChatRequestJson(
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        primaryImage: Pair<ByteArray, String>? = null,
        extraImages: List<Pair<ByteArray, String>> = emptyList(),
        historyTurns: List<Pair<String, String>> = emptyList(),
        reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
        allowReasoningEffort: Boolean = true
    ): JSONObject {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        for ((uTurn, aTurn) in historyTurns.takeLast(4)) {
            val uClean = uTurn.trim().take(400)
            val aClean = aTurn.trim().take(700)
            if (uClean.isNotEmpty() && aClean.isNotEmpty()) {
                messages.put(JSONObject().put("role", "user").put("content", uClean))
                messages.put(JSONObject().put("role", "assistant").put("content", aClean))
            }
        }

        val hasAnyImage = (primaryImage != null && primaryImage.first.isNotEmpty()) ||
            extraImages.any { it.first.isNotEmpty() }

        if (!hasAnyImage) {
            messages.put(JSONObject().put("role", "user").put("content", userPrompt))
        } else {
            val contentArr = JSONArray()
            if (primaryImage != null && primaryImage.first.isNotEmpty()) {
                val dataUrl = "data:${primaryImage.second};base64,${Base64.encodeToString(primaryImage.first, Base64.NO_WRAP)}"
                contentArr.put(
                    JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().put("url", dataUrl))
                    }
                )
            }
            for ((bytes, mime) in extraImages) {
                if (bytes.isNotEmpty()) {
                    val dataUrl = "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
                    contentArr.put(
                        JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().put("url", dataUrl))
                        }
                    )
                }
            }
            contentArr.put(JSONObject().put("type", "text").put("text", userPrompt))
            messages.put(JSONObject().put("role", "user").put("content", contentArr))
        }

        val effort = when (reasoningLevel) {
            ReasoningLevel.LOW -> "low"
            ReasoningLevel.MEDIUM -> "medium"
            ReasoningLevel.HIGH -> "high"
            ReasoningLevel.AUTO, ReasoningLevel.OFF -> null
        }
        val maxTokens = when (reasoningLevel) {
            ReasoningLevel.AUTO -> if (isThinkingStyleModel(modelId)) 2048 else 1200
            ReasoningLevel.OFF -> 1200
            ReasoningLevel.LOW -> 2048
            ReasoningLevel.MEDIUM -> 4096
            ReasoningLevel.HIGH -> 8192
        }

        return JSONObject().apply {
            put("model", modelId)
            put("temperature", 0.35)
            put("max_tokens", maxTokens)
            if (allowReasoningEffort && effort != null) {
                put("reasoning_effort", effort)
            }
            put("messages", messages)
        }
    }

    internal fun parseAnthropicModelsJson(body: String): List<ByokManager.DiscoveredModel> {
        return try {
            val root = JSONObject(body)
            val arr = root.optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<ByokManager.DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                val display = obj.optString("display_name", id).ifBlank { id }
                out.add(ByokManager.DiscoveredModel(id, display, "Anthropic Claude", 200_000, 8_192))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseOpenAiModelsJson(body: String, provider: AiProvider): List<ByokManager.DiscoveredModel> {
        return try {
            val root = JSONObject(body)
            val arr = root.optJSONArray("data") ?: root.optJSONArray("result") ?: return emptyList()
            val out = mutableListOf<ByokManager.DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { obj.optString("name") }.trim()
                if (id.isEmpty()) continue
                val low = id.lowercase(Locale.ROOT)
                if (!AiProviderCatalog.isChatGenerationModel(provider, id)) {
                    continue
                }
                val name = obj.optString("name", obj.optString("display_name", id)).ifBlank { id }
                val ctxLen = obj.optInt("context_length", obj.optInt("context_window", 0))
                out.add(
                    ByokManager.DiscoveredModel(
                        id = id,
                        displayName = name,
                        description = obj.optString("description", provider.displayName).take(120),
                        inputTokenLimit = ctxLen,
                        outputTokenLimit = obj.optJSONObject("top_provider")?.optInt("max_completion_tokens", 0) ?: 0
                    )
                )
            }
            out.distinctBy { it.id }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun sortProviderModels(provider: AiProvider, models: List<ByokManager.DiscoveredModel>): List<ByokManager.DiscoveredModel> {
        return models.sortedWith(
            compareByDescending<ByokManager.DiscoveredModel> { modelScore(provider, it.id) }
                .thenBy { it.id }
        )
    }

    private fun modelScore(provider: AiProvider, id: String): Int {
        val low = id.lowercase(Locale.ROOT)
        var score = 0
        if (low.contains(":free") || low == "openrouter/free") score += 450
        if (low.contains("vision") || low.contains("-vl") || low.contains("-omni") || low.contains("scout") || low.contains("maverick") || low.contains("4o") || low.contains("gemini-3.5") || low.contains("gemini-2.5") || low.contains("claude-3.7") || low.contains("sonnet-4")) {
            score += 220
        }
        if (low.contains("glm-4.7-flash") || low.contains("glm-4.6v-flash")) score += 260
        if (low.contains("llama-4") || low.contains("llama-3.3") || low.contains("gpt-oss") || low.contains("nemotron-3")) score += 120
        if (low.contains("flash") || low.contains("mini") || low.contains("instant") || low.contains("lite")) score += 50
        if (provider == AiProvider.OPENROUTER && low.startsWith("nvidia/")) score += 40
        return score
    }

    internal fun parseAnthropicResponseJson(body: String, modelId: String, latencyMs: Long): GeminiByokClient.GenerationResponse {
        val root = JSONObject(body)
        val contentArr = root.optJSONArray("content")
        val sb = StringBuilder()
        if (contentArr != null) {
            for (i in 0 until contentArr.length()) {
                val part = contentArr.optJSONObject(i) ?: continue
                if (part.optString("type") == "text") {
                    val t = part.optString("text", "").trim()
                    if (t.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append("\n")
                        sb.append(t)
                    }
                }
            }
        }
        val usage = root.optJSONObject("usage")
        val inTok = usage?.optInt("input_tokens", 0) ?: 0
        val outTok = usage?.optInt("output_tokens", 0) ?: 0
        return GeminiByokClient.GenerationResponse(
            text = sb.toString().ifBlank { "Пустой ответ от Claude ($modelId)." },
            modelId = root.optString("model", modelId).ifBlank { modelId },
            promptTokens = inTok,
            outputTokens = outTok,
            totalTokens = inTok + outTok,
            latencyMs = latencyMs
        )
    }

    internal fun parseOpenAiChatResponseJson(body: String, modelId: String, latencyMs: Long): GeminiByokClient.GenerationResponse {
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices")
        val sb = StringBuilder()
        if (choices != null && choices.length() > 0) {
            val c0 = choices.optJSONObject(0)
            val msg = c0?.optJSONObject("message")
            val rawContent = msg?.opt("content")
            when (rawContent) {
                is String -> sb.append(rawContent.trim())
                is JSONArray -> {
                    for (i in 0 until rawContent.length()) {
                        val p = rawContent.optJSONObject(i) ?: continue
                        val t = p.optString("text", "").trim()
                        if (t.isNotEmpty()) {
                            if (sb.isNotEmpty()) sb.append("\n")
                            sb.append(t)
                        }
                    }
                }
            }
            if (sb.isEmpty()) {
                val reasoning = msg?.optString("reasoning_content", "").orEmpty().trim()
                if (reasoning.isNotEmpty()) sb.append(reasoning)
            }
        }
        val usage = root.optJSONObject("usage")
        val pTok = usage?.optInt("prompt_tokens", 0) ?: 0
        val oTok = usage?.optInt("completion_tokens", 0) ?: 0
        val tTok = usage?.optInt("total_tokens", pTok + oTok) ?: (pTok + oTok)
        return GeminiByokClient.GenerationResponse(
            text = sb.toString().ifBlank { "Пустой ответ от модели ($modelId)." },
            modelId = root.optString("model", modelId).ifBlank { modelId },
            promptTokens = pTok,
            outputTokens = oTok,
            totalTokens = tTok,
            latencyMs = latencyMs
        )
    }

    internal fun extractGenericApiError(body: String, httpCode: Int, provider: AiProvider): String {
        val rawMsg = try {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            val cfErrors = root.optJSONArray("errors")
            when {
                errObj != null -> errObj.optString("message").ifBlank { errObj.optString("type") }
                cfErrors != null && cfErrors.length() > 0 -> cfErrors.optJSONObject(0)?.optString("message").orEmpty()
                else -> root.optString("message").ifBlank { root.optString("detail") }
            }
        } catch (_: Exception) {
            body.take(180).trim()
        }
        val low = rawMsg.lowercase(Locale.ROOT)
        return when {
            httpCode == 400 && (low.contains("image") || low.contains("vision") || low.contains("multimodal")) ->
                "${provider.shortBadge}: выбранная модель не поддерживает картинки (400). Переключись на «💬 ТЕКСТ» или выбери vision-модель. $rawMsg"
            httpCode == 400 -> "${provider.shortBadge}: ошибка запроса (400): $rawMsg"
            httpCode == 401 || httpCode == 403 -> "${provider.shortBadge}: ключ отклонён или нет доступа ($httpCode): $rawMsg"
            httpCode == 402 -> "${provider.shortBadge}: нужен положительный баланс или бесплатный тариф (:free) ($httpCode): $rawMsg"
            httpCode == 404 -> "${provider.shortBadge}: модель или endpoint не найдены (404): $rawMsg"
            httpCode == 429 -> "${provider.shortBadge}: лимит запросов исчерпан (429): $rawMsg"
            rawMsg.isNotBlank() -> "${provider.shortBadge} HTTP $httpCode: $rawMsg"
            else -> "${provider.shortBadge}: HTTP ошибка $httpCode"
        }
    }

    private fun mapProviderNetworkError(provider: AiProvider, e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("Permission denied", ignoreCase = true) ->
                "Нет разрешения INTERNET в манифесте или блокировка фаерволом"
            msg.contains("Unable to resolve host", ignoreCase = true) ->
                "Нет сети или DNS не отвечает для ${provider.shortBadge} (проверь VPN / NextDNS)"
            msg.contains("timeout", ignoreCase = true) ->
                "Таймаут ответа от ${provider.shortBadge}"
            else -> msg.ifBlank { e.javaClass.simpleName }
        }
    }
}
