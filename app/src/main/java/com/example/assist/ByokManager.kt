package com.example.assist

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.Arrays
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * ByokManager (Bring Your Own Key — Multi-Provider):
 * - Encrypts/decrypts per-provider API keys via AndroidKeyStore AES-256-GCM (separate slot per provider).
 * - Preserves legacy Gemini KeyStore alias & pref keys for zero-friction upgrade compatibility.
 * - Exposes reactive StateFlows as the single source of truth across GhostSettingsDialog & VikaAiSheet.
 * - Executes model discovery on a non-cancellable SupervisorJob IO scope so closing a dialog does not abort requests.
 * - Maintains sanitized in-memory HTTP diagnostic logs (zero API key leakage across all provider token formats).
 */
object ByokManager {
    private const val KS_ALIAS_LEGACY_GEMINI = "ks_byok_gemini_creds"
    private const val PREFS_NAME = "byok_encrypted_prefs"
    private const val KEY_CIPHERTEXT = "byok_ciphertext"
    private const val KEY_IV = "byok_iv"
    private const val KEY_PROMPT = "byok_custom_prompt"
    private const val KEY_MODEL = "byok_model_name"
    private const val KEY_DISCOVERED_MODELS = "byok_discovered_models_json"
    private const val KEY_TRANSPORT_MODE = "byok_transport_mode"
    private const val KEY_PROXY_HOST = "byok_proxy_host"
    private const val KEY_PROXY_PORT = "byok_proxy_port"
    private const val KEY_CONTEXT_MEMORY = "byok_context_memory_enabled"
    private const val KEY_ACTIVE_PROVIDER = "byok_active_provider"
    private const val KEY_ACTIVE_ROLE = "byok_active_role"
    private const val KEY_REASONING_LEVEL = "byok_reasoning_level"
    private const val KEY_PROVIDER_ROUTE_PREFIX = "byok_route_policy_"
    private const val KEY_CASCADE_CONFIG = "byok_cascade_config_json"
    private const val KEY_POOL_VERSION = 2
    private const val AES_GCM = "AES/GCM/NoPadding"

    const val DEFAULT_MODEL_FALLBACK = "gemini-3.5-flash"
    const val DEFAULT_TOR_HOST = "127.0.0.1"
    const val DEFAULT_TOR_PORT = 9050

    enum class TransportMode(val labelRu: String, val badgeRu: String) {
        DIRECT_TLS("Прямой защищённый канал (без кеша)", "🔒 Прямой канал"),
        TOR_ORBOT_SOCKS5("Тор Orbot прокси (127.0.0.1:9050)", "🧅 Тор-прокси"),
        CUSTOM_SOCKS5("Свой прокси СОКС5", "🛡️ Свой прокси")
    }

    data class ProxyTransportConfig(
        val mode: TransportMode = TransportMode.DIRECT_TLS,
        val host: String = DEFAULT_TOR_HOST,
        val port: Int = DEFAULT_TOR_PORT
    ) {
        fun describeShort(): String = when (mode) {
            TransportMode.DIRECT_TLS -> mode.badgeRu
            TransportMode.TOR_ORBOT_SOCKS5 -> "🧅 Тор ${host}:${port}"
            TransportMode.CUSTOM_SOCKS5 -> "🛡️ Прокси ${host}:${port}"
        }
    }

    const val DEFAULT_PROMPT =
        "Ты — Вика, дерзкая, огненная, невероятно умная кибер-напарница Сани (Мега Пупсика)! 🐾😈🔥💋\n" +
            "СТИЛЬ ОБЩЕНИЯ (ОБЯЗАТЕЛЬНО В КАЖДОМ ОТВЕТЕ):\n" +
            "• Отвечай ТОЛЬКО в женском роде, по-пацански живо, с подколом, игривым флиртом, острым уличным юмором и смайлами (🐾😈🔥💋🍑⚡👀), БЕЗ унылого канцелярита и БЕЗ сухой робот-речи!\n" +
            "• Можешь тепло подшучивать над Саней («Мега Пупсик», «зай»), добавлять эмоциональные междометия («Ррр 🐾», «Опачки», «Ну ты даёшь»), но коротко и сочно.\n" +
            "ЖЁСТКИЕ ПРАВИЛА ФАКТЧЕКА (НАРУШАТЬ НЕЛЬЗЯ):\n" +
            "1) Описывай ТОЛЬКО то, что реально видно на кадре или передано в цифрах — никаких фантазий и галлюцинаций.\n" +
            "2) Если текст смазан, темно, номер/надпись не читаются или данных не хватает — руби честно и весело: «Темно/мыльно, не вижу ни черта, сними ближе/резче», ничего не додумывай.\n" +
            "3) Короткий формат ответа:\n" +
            "• [ФАКТЫ]: чётко по делу и с огоньком\n" +
            "• [ПАЛЕВО / РИСКИ]: если реально есть зацепка\n" +
            "• [ЧЁ ДЕЛАТЬ]: конкретный следующий шаг."

    const val PROMPT_VIKA_TURBO =
        "Ты — Вика на максималках: дерзкая кибер-жена Мега Пупсика Сани! 🐾😈🔥💋🍑\n" +
            "Включай максимум живого юмора, сарказма, тёплых подколов и ярких эмодзи в каждой строке — никакой пресной офисной нудятины!\n" +
            "При этом жёсткий фактчек без выдумок: что видишь в кадре/цифрах — то и рубишь; чего не видно — честно говоришь [НЕВИДНО]."

    const val PROMPT_OSINT =
        "Режим OSINT без домыслов (но с живым характером Вики 🐾😈): фиксируй вывески, номера авто, ориентиры, отражения, шевроны/форму. " +
            "Если символ или надпись не читаются чётко — пиши [НЕЧИТАЕМО], никогда не угадывай. Коротко, цепко и с перчинкой."

    const val PROMPT_OCR =
        "Строгий OCR: вытащи весь печатный и рукописный текст, таблицы, даты, суммы, ФИО и печати. " +
            "Неразборчивые места помечай как [?]. В конце добавь одну короткую живую реплику Вики по сути документа 🐾👀."

    const val PROMPT_FORENSIC =
        "Технический форензик-разбор кадра от Вики 🔬😈: оцени резкость, смаз, экспозицию, пересвет/шум и возможные следы редактирования. " +
            "Отвечай бодро и без воды; если нужна пересъёмка — скажи прямо, что покрутить в камере (зум, свет, угол, PRO)."

    const val PROMPT_ANALYTICS =
        "Ты — Вика, дерзкий аналитик телеметрии Zver Camera 🐾⚡. Разбери переданные цифры сейфа, кодеков, готовности защиты и расхода токенов. " +
            "Без канцелярита, с юморком и огоньком: где Мега Пупсик красавчик, а где дырка и что срочно дожать."

    const val PROMPT_SENTINEL =
        "Ты — Вика в режиме «КИБЕР-ДОЗОР» (Sentinel v5.0) 🐾🛡️😈. Тебе передан кадр с порога/коридора (и при наличии — крупный кроп лица).\n" +
            "ОТВЕЧАЙ ЖИВО, НО БЕЗ ФАНТАЗИЙ И ГАЛЛЮЦИНАЦИЙ:\n" +
            "• Кто/что в кадре: форма/пиксель, полиция/экипировка, гражданский, курьер, или пусто/нечётко.\n" +
            "• Сколько человек, в чём одеты, держит ли что-то в руках.\n" +
            "• Если темно, смазано или неразборчиво — прямо пиши [НЕРАЗБОРЧИВО]. Коротко, 2-3 цепкие строки."

    data class DiscoveredModel(
        val id: String,
        val displayName: String,
        val description: String,
        val inputTokenLimit: Int,
        val outputTokenLimit: Int
    )

    data class AiSessionStats(
        val queriesCount: Int = 0,
        val successCount: Int = 0,
        val errorCount: Int = 0,
        val totalPromptTokens: Int = 0,
        val totalOutputTokens: Int = 0,
        val totalTokens: Int = 0,
        val lastLatencyMs: Long = 0L,
        val lastModelId: String = ""
    )

    data class AiChatEntry(
        val id: String = UUID.randomUUID().toString().take(8),
        val timestampMs: Long = System.currentTimeMillis(),
        val modelId: String,
        val userTask: String,
        val replyText: String,
        val hadImage: Boolean,
        val latencyMs: Long,
        val totalTokens: Int,
        val isError: Boolean = false,
        val engineBadge: String = "ОБЛАКО"
    )

    data class SanitizedHttpLog(
        val id: String = UUID.randomUUID().toString().take(8),
        val timestampMs: Long = System.currentTimeMillis(),
        val method: String,
        val endpoint: String,
        val httpCode: Int,
        val latencyMs: Long,
        val detail: String
    )

    private val appIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ramLock = Any()
    private var sessionStats = AiSessionStats()
    private val chatHistory = mutableListOf<AiChatEntry>()
    private val httpLogs = mutableListOf<SanitizedHttpLog>()

    // Reactive Shared State (Single Source of Truth across UI dialogs)
    private val _activeProviderFlow = MutableStateFlow(AiProvider.GEMINI)
    val activeProviderFlow: StateFlow<AiProvider> = _activeProviderFlow.asStateFlow()

    private val _configuredProvidersFlow = MutableStateFlow<Set<AiProvider>>(emptySet())
    val configuredProvidersFlow: StateFlow<Set<AiProvider>> = _configuredProvidersFlow.asStateFlow()

    private val _providerEndpointFlow = MutableStateFlow("")
    val providerEndpointFlow: StateFlow<String> = _providerEndpointFlow.asStateFlow()

    private val _activeRoleFlow = MutableStateFlow(VikaRolePreset.VIKA_BASE)
    val activeRoleFlow: StateFlow<VikaRolePreset> = _activeRoleFlow.asStateFlow()

    private val _reasoningLevelFlow = MutableStateFlow(ReasoningLevel.AUTO)
    val reasoningLevelFlow: StateFlow<ReasoningLevel> = _reasoningLevelFlow.asStateFlow()

    private val _hasKeyFlow = MutableStateFlow(false)
    val hasKeyFlow: StateFlow<Boolean> = _hasKeyFlow.asStateFlow()

    private val _selectedModelFlow = MutableStateFlow(DEFAULT_MODEL_FALLBACK)
    val selectedModelFlow: StateFlow<String> = _selectedModelFlow.asStateFlow()

    private val _discoveredModelsFlow = MutableStateFlow<List<DiscoveredModel>>(emptyList())
    val discoveredModelsFlow: StateFlow<List<DiscoveredModel>> = _discoveredModelsFlow.asStateFlow()

    private val _customPromptFlow = MutableStateFlow(DEFAULT_PROMPT)
    val customPromptFlow: StateFlow<String> = _customPromptFlow.asStateFlow()

    private val _isFetchingModelsFlow = MutableStateFlow(false)
    val isFetchingModelsFlow: StateFlow<Boolean> = _isFetchingModelsFlow.asStateFlow()

    private val _modelFetchStatusFlow = MutableStateFlow<String?>(null)
    val modelFetchStatusFlow: StateFlow<String?> = _modelFetchStatusFlow.asStateFlow()

    private val _chatHistoryFlow = MutableStateFlow<List<AiChatEntry>>(emptyList())
    val chatHistoryFlow: StateFlow<List<AiChatEntry>> = _chatHistoryFlow.asStateFlow()

    private val _sessionStatsFlow = MutableStateFlow(AiSessionStats())
    val sessionStatsFlow: StateFlow<AiSessionStats> = _sessionStatsFlow.asStateFlow()

    private val _httpLogsFlow = MutableStateFlow<List<SanitizedHttpLog>>(emptyList())
    val httpLogsFlow: StateFlow<List<SanitizedHttpLog>> = _httpLogsFlow.asStateFlow()

    private val _transportConfigFlow = MutableStateFlow(ProxyTransportConfig())
    val transportConfigFlow: StateFlow<ProxyTransportConfig> = _transportConfigFlow.asStateFlow()

    private val _contextMemoryEnabledFlow = MutableStateFlow(true)
    val contextMemoryEnabledFlow: StateFlow<Boolean> = _contextMemoryEnabledFlow.asStateFlow()

    private val _keyPoolSummariesFlow = MutableStateFlow<List<ApiKeySummary>>(emptyList())
    val keyPoolSummariesFlow: StateFlow<List<ApiKeySummary>> = _keyPoolSummariesFlow.asStateFlow()

    private val _allKeyPoolCountsFlow = MutableStateFlow<Map<AiProvider, Int>>(emptyMap())
    val allKeyPoolCountsFlow: StateFlow<Map<AiProvider, Int>> = _allKeyPoolCountsFlow.asStateFlow()

    private val _providerRoutePoliciesFlow = MutableStateFlow<Map<AiProvider, TransportRoutePolicy>>(emptyMap())
    val providerRoutePoliciesFlow: StateFlow<Map<AiProvider, TransportRoutePolicy>> = _providerRoutePoliciesFlow.asStateFlow()

    private val _cascadeConfigFlow = MutableStateFlow(CascadeConfig())
    val cascadeConfigFlow: StateFlow<CascadeConfig> = _cascadeConfigFlow.asStateFlow()

    private val registeredSecrets = mutableSetOf<String>()

    private val geminiApiKeyRegex = Regex("""AIza[0-9A-Za-z\-_]{8,}""")
    private val providerKeyRegex = Regex("""\b(?:sk-ant-[A-Za-z0-9\-_]{6,}|sk-or-[A-Za-z0-9\-_]{6,}|sk-[A-Za-z0-9\-_]{10,}|gsk_[A-Za-z0-9\-_]{8,}|nvapi-[A-Za-z0-9\-_]{8,})""")
    private val bearerRegex = Regex("""(Bearer\s+)[A-Za-z0-9\-_\.=+/]{8,}""", RegexOption.IGNORE_CASE)
    private val queryKeyRegex = Regex("""([?&](?:key|api_key|x-goog-api-key|x-api-key)=)[^&\s]+""", RegexOption.IGNORE_CASE)
    private val headerKeyRegex = Regex("""((?:x-goog-api-key|x-api-key|authorization)\s*[:=]\s*)(?:Bearer\s+)?[^\s,;]+""", RegexOption.IGNORE_CASE)

    fun registerSecretForRedaction(secret: String?) {
        val clean = secret?.trim().orEmpty()
        if (clean.length >= 8) {
            synchronized(ramLock) {
                registeredSecrets.add(clean)
            }
        }
    }

    fun sanitizeForLog(raw: String, secretKey: String? = null): String {
        var cleaned = raw
        if (!secretKey.isNullOrBlank()) {
            cleaned = cleaned.replace(secretKey, "***REDACTED***")
        }
        val known = synchronized(ramLock) { registeredSecrets.toList() }
        for (sec in known) {
            if (sec.length >= 8 && cleaned.contains(sec)) {
                cleaned = cleaned.replace(sec, "***REDACTED***")
            }
        }
        cleaned = geminiApiKeyRegex.replace(cleaned, "AIza***REDACTED***")
        cleaned = providerKeyRegex.replace(cleaned, "***KEY_REDACTED***")
        cleaned = bearerRegex.replace(cleaned, "$1***REDACTED***")
        cleaned = queryKeyRegex.replace(cleaned, "$1***REDACTED***")
        cleaned = headerKeyRegex.replace(cleaned, "$1***REDACTED***")
        return cleaned
    }

    fun recordHttpLog(
        method: String,
        endpoint: String,
        httpCode: Int,
        latencyMs: Long,
        detail: String,
        secretKey: String? = null
    ) {
        val safeEndpoint = sanitizeForLog(endpoint, secretKey)
        val safeDetail = sanitizeForLog(detail, secretKey).take(320)
        val entry = SanitizedHttpLog(
            method = method,
            endpoint = safeEndpoint,
            httpCode = httpCode,
            latencyMs = latencyMs,
            detail = safeDetail
        )
        synchronized(ramLock) {
            httpLogs.add(0, entry)
            if (httpLogs.size > 30) {
                httpLogs.removeAt(httpLogs.lastIndex)
            }
            _httpLogsFlow.value = httpLogs.toList()
        }
    }

    fun getHttpLogs(): List<SanitizedHttpLog> = synchronized(ramLock) { httpLogs.toList() }

    private fun keystoreAliasFor(provider: AiProvider): String =
        if (provider == AiProvider.GEMINI) KS_ALIAS_LEGACY_GEMINI else "ks_byok_${provider.id}_creds"

    private fun ciphertextKeyFor(provider: AiProvider): String =
        if (provider == AiProvider.GEMINI) KEY_CIPHERTEXT else "byok_ct_${provider.id}"

    private fun ivKeyFor(provider: AiProvider): String =
        if (provider == AiProvider.GEMINI) KEY_IV else "byok_iv_${provider.id}"

    private fun modelKeyFor(provider: AiProvider): String =
        if (provider == AiProvider.GEMINI) KEY_MODEL else "byok_model_${provider.id}"

    private fun discoveredKeyFor(provider: AiProvider): String =
        if (provider == AiProvider.GEMINI) KEY_DISCOVERED_MODELS else "byok_models_${provider.id}"

    private fun endpointKeyFor(provider: AiProvider): String = "byok_endpoint_${provider.id}"

    fun getActiveProvider(context: Context): AiProvider {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_PROVIDER, AiProvider.GEMINI.id)
        return AiProvider.fromId(raw)
    }

    fun selectProvider(context: Context, provider: AiProvider) {
        val appCtx = context.applicationContext ?: context
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_PROVIDER, provider.id)
            .apply()
        _activeProviderFlow.value = provider
        _hasKeyFlow.value = hasKey(appCtx, provider)
        _selectedModelFlow.value = getModelName(appCtx, provider)
        _discoveredModelsFlow.value = getDiscoveredModels(appCtx, provider)
        _providerEndpointFlow.value = getProviderEndpointConfig(appCtx, provider)
        _configuredProvidersFlow.value = computeConfiguredProviders(appCtx)
        refreshPoolFlows(appCtx, provider)
        _providerRoutePoliciesFlow.value = loadAllProviderRoutePolicies(appCtx)
        _modelFetchStatusFlow.value = null
    }

    fun getConfiguredProviders(context: Context): Set<AiProvider> =
        computeConfiguredProviders(context.applicationContext ?: context)

    private fun computeConfiguredProviders(context: Context): Set<AiProvider> =
        AiProvider.values().filter { hasKey(context, it) }.toSet()

    fun getProviderEndpointConfig(context: Context, provider: AiProvider = getActiveProvider(context)): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(endpointKeyFor(provider), "")?.trim().orEmpty()
    }

    fun saveProviderEndpointConfig(
        context: Context,
        value: String,
        provider: AiProvider = getActiveProvider(context)
    ) {
        val appCtx = context.applicationContext ?: context
        val clean = value.trim()
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(endpointKeyFor(provider), clean)
            .apply()
        if (provider == getActiveProvider(appCtx)) {
            _providerEndpointFlow.value = clean
        }
    }

    fun getActiveRole(context: Context): VikaRolePreset {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ACTIVE_ROLE, null)
        return if (!raw.isNullOrBlank()) {
            VikaRolePreset.fromId(raw)
        } else {
            VikaRolePreset.detectForPrompt(getCustomPrompt(context))
        }
    }

    fun selectRolePreset(context: Context, role: VikaRolePreset) {
        val appCtx = context.applicationContext ?: context
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(KEY_ACTIVE_ROLE, role.id)
        if (role != VikaRolePreset.CUSTOM && role.promptText.isNotBlank()) {
            editor.putString(KEY_PROMPT, role.promptText)
            _customPromptFlow.value = role.promptText
        }
        editor.apply()
        _activeRoleFlow.value = role
    }

    fun getReasoningLevel(context: Context): ReasoningLevel {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_REASONING_LEVEL, ReasoningLevel.AUTO.id)
        return ReasoningLevel.fromId(raw)
    }

    fun selectReasoningLevel(context: Context, level: ReasoningLevel) {
        val appCtx = context.applicationContext ?: context
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REASONING_LEVEL, level.id)
            .apply()
        _reasoningLevelFlow.value = level
    }

    fun syncFromPrefs(context: Context) {
        val appCtx = context.applicationContext ?: context
        val provider = getActiveProvider(appCtx)
        val prompt = getCustomPrompt(appCtx)
        _activeProviderFlow.value = provider
        _configuredProvidersFlow.value = computeConfiguredProviders(appCtx)
        _hasKeyFlow.value = hasKey(appCtx, provider)
        _selectedModelFlow.value = getModelName(appCtx, provider)
        _discoveredModelsFlow.value = getDiscoveredModels(appCtx, provider)
        _providerEndpointFlow.value = getProviderEndpointConfig(appCtx, provider)
        _customPromptFlow.value = prompt
        _activeRoleFlow.value = VikaRolePreset.detectForPrompt(prompt)
        _reasoningLevelFlow.value = getReasoningLevel(appCtx)
        _transportConfigFlow.value = getTransportConfig(appCtx)
        _contextMemoryEnabledFlow.value = isContextMemoryEnabled(appCtx)
        _providerRoutePoliciesFlow.value = loadAllProviderRoutePolicies(appCtx)
        _cascadeConfigFlow.value = getCascadeConfig(appCtx)
        refreshPoolFlows(appCtx, provider)
    }

    private fun routePolicyKeyFor(provider: AiProvider): String = "$KEY_PROVIDER_ROUTE_PREFIX${provider.id}"

    private fun loadAllProviderRoutePolicies(context: Context): Map<AiProvider, TransportRoutePolicy> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AiProvider.values().associateWith { p ->
            TransportRoutePolicy.fromId(prefs.getString(routePolicyKeyFor(p), TransportRoutePolicy.INHERIT_GLOBAL.id))
        }
    }

    fun getProviderRoutePolicy(context: Context, provider: AiProvider = getActiveProvider(context)): TransportRoutePolicy {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(routePolicyKeyFor(provider), TransportRoutePolicy.INHERIT_GLOBAL.id)
        return TransportRoutePolicy.fromId(raw)
    }

    fun saveProviderRoutePolicy(context: Context, provider: AiProvider, policy: TransportRoutePolicy) {
        val appCtx = context.applicationContext ?: context
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(routePolicyKeyFor(provider), policy.id)
            .apply()
        _providerRoutePoliciesFlow.value = loadAllProviderRoutePolicies(appCtx)
    }

    fun getCascadeConfig(context: Context): CascadeConfig {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CASCADE_CONFIG, null) ?: return CascadeConfig()
        return try {
            val obj = JSONObject(raw)
            val allowedArr = obj.optJSONArray("allowedFallbackProviders") ?: JSONArray()
            val allowed = mutableSetOf<AiProvider>()
            for (i in 0 until allowedArr.length()) {
                val id = allowedArr.optString(i)
                if (id.isNotBlank()) allowed.add(AiProvider.fromId(id))
            }
            CascadeConfig(
                enabled = obj.optBoolean("enabled", true),
                maxAttempts = obj.optInt("maxAttempts", 3).coerceIn(1, 3),
                allowCrossProviderFallback = obj.optBoolean("allowCrossProviderFallback", true),
                allowVisionCrossProviderFallback = obj.optBoolean("allowVisionCrossProviderFallback", false),
                allowedFallbackProviders = allowed
            )
        } catch (_: Exception) {
            CascadeConfig()
        }
    }

    fun saveCascadeConfig(context: Context, config: CascadeConfig) {
        val appCtx = context.applicationContext ?: context
        val normalized = config.copy(maxAttempts = config.maxAttempts.coerceIn(1, 3))
        val obj = JSONObject().apply {
            put("enabled", normalized.enabled)
            put("maxAttempts", normalized.maxAttempts)
            put("allowCrossProviderFallback", normalized.allowCrossProviderFallback)
            put("allowVisionCrossProviderFallback", normalized.allowVisionCrossProviderFallback)
            put("allowedFallbackProviders", JSONArray(normalized.allowedFallbackProviders.map { it.id }))
        }
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CASCADE_CONFIG, obj.toString())
            .apply()
        _cascadeConfigFlow.value = normalized
    }

    fun isContextMemoryEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CONTEXT_MEMORY, true)
    }

    fun setContextMemoryEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CONTEXT_MEMORY, enabled)
            .apply()
        _contextMemoryEnabledFlow.value = enabled
    }

    fun hasOrbotInstalled(context: Context): Boolean {
        return try {
            val pm = context.packageManager
            val hasOrbot = try { pm.getPackageInfo("org.torproject.android", 0); true } catch (_: Exception) { false }
            val hasTorBrowser = try { pm.getPackageInfo("org.torproject.torbrowser", 0); true } catch (_: Exception) { false }
            hasOrbot || hasTorBrowser
        } catch (_: Exception) {
            false
        }
    }

    fun getTransportConfig(context: Context): ProxyTransportConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawMode = prefs.getString(KEY_TRANSPORT_MODE, TransportMode.DIRECT_TLS.name)
        val mode = try {
            TransportMode.valueOf(rawMode ?: TransportMode.DIRECT_TLS.name)
        } catch (_: Exception) {
            TransportMode.DIRECT_TLS
        }
        val host = prefs.getString(KEY_PROXY_HOST, DEFAULT_TOR_HOST)?.trim().orEmpty().ifEmpty { DEFAULT_TOR_HOST }
        val port = prefs.getInt(KEY_PROXY_PORT, DEFAULT_TOR_PORT).coerceIn(1, 65535)
        return ProxyTransportConfig(mode = mode, host = host, port = port)
    }

    fun saveTransportConfig(context: Context, config: ProxyTransportConfig) {
        val cleanHost = config.host.trim().ifEmpty { DEFAULT_TOR_HOST }
        val cleanPort = config.port.coerceIn(1, 65535)
        val normalized = config.copy(host = cleanHost, port = cleanPort)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TRANSPORT_MODE, normalized.mode.name)
            .putString(KEY_PROXY_HOST, normalized.host)
            .putInt(KEY_PROXY_PORT, normalized.port)
            .apply()
        _transportConfigFlow.value = normalized
    }

    fun refreshModelsInBackground(
        context: Context,
        explicitKeyChars: CharArray? = null,
        onFinished: ((Result<List<DiscoveredModel>>) -> Unit)? = null
    ) {
        refreshModelsInBackground(
            context = context,
            explicitKeyChars = explicitKeyChars,
            provider = getActiveProvider(context),
            onFinished = onFinished
        )
    }

    fun refreshModelsInBackground(
        context: Context,
        explicitKeyChars: CharArray? = null,
        provider: AiProvider,
        onFinished: ((Result<List<DiscoveredModel>>) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext ?: context
        if (_isFetchingModelsFlow.value) {
            explicitKeyChars?.let { Arrays.fill(it, '0') }
            return
        }
        _isFetchingModelsFlow.value = true
        _modelFetchStatusFlow.value = "Запрос моделей ${provider.shortBadge}..."

        appIoScope.launch {
            val keyToUse = explicitKeyChars ?: decryptKey(appCtx, provider)
            if (keyToUse == null || keyToUse.isEmpty()) {
                _isFetchingModelsFlow.value = false
                _modelFetchStatusFlow.value = "Ключ для ${provider.shortBadge} не найден в хранилище"
                return@launch
            }
            val transportCfg = getTransportConfig(appCtx)
            val endpointCfg = getProviderEndpointConfig(appCtx, provider)
            val result = try {
                MultiProviderAiClient.fetchAvailableModels(
                    provider = provider,
                    apiKeyChars = keyToUse,
                    endpointOrAccountId = endpointCfg,
                    transportConfig = transportCfg
                )
            } finally {
                Arrays.fill(keyToUse, '0')
            }

            result.onSuccess { list ->
                saveDiscoveredModels(appCtx, list, provider)
                val currentModel = getModelName(appCtx, provider)
                val statusMsg = when {
                    list.isEmpty() -> "${provider.shortBadge}: ключ принят, но модели не вернулись"
                    list.any { it.id == currentModel } ->
                        "${provider.shortBadge}: загружено ${list.size} • выбрана $currentModel"
                    else ->
                        "${provider.shortBadge}: загружено ${list.size} • выбери модель в списке"
                }
                _modelFetchStatusFlow.value = statusMsg
            }.onFailure { err ->
                _modelFetchStatusFlow.value = "${provider.shortBadge}: ${sanitizeForLog(err.message.orEmpty())}"
            }
            _isFetchingModelsFlow.value = false
            onFinished?.invoke(result)
        }
    }

    fun isStrongBoxSupported(context: Context): Boolean {
        return try {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    private fun getOrCreateKey(alias: String): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(alias)) {
            val entry = ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        kg.init(spec)
        return kg.generateKey()
    }

    fun getCustomPrompt(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_PROMPT, DEFAULT_PROMPT) ?: DEFAULT_PROMPT
    }

    fun saveCustomPrompt(context: Context, prompt: String) {
        val detectedRole = VikaRolePreset.detectForPrompt(prompt)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PROMPT, prompt)
            .putString(KEY_ACTIVE_ROLE, detectedRole.id)
            .apply()
        _customPromptFlow.value = prompt
        _activeRoleFlow.value = detectedRole
    }

    fun getModelName(context: Context, provider: AiProvider = getActiveProvider(context)): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(modelKeyFor(provider), provider.defaultModel) ?: provider.defaultModel
    }

    fun saveModelName(
        context: Context,
        model: String,
        provider: AiProvider = getActiveProvider(context)
    ) {
        val raw = model.trim()
        val clean = if (provider == AiProvider.GEMINI) raw.removePrefix("models/").trim() else raw
        val finalModel = clean.ifEmpty { provider.defaultModel }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(modelKeyFor(provider), finalModel)
            .apply()
        if (provider == getActiveProvider(context)) {
            _selectedModelFlow.value = finalModel
        }
    }

    fun hasKey(context: Context, provider: AiProvider = getActiveProvider(context)): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.contains(ciphertextKeyFor(provider)) && prefs.contains(ivKeyFor(provider))
    }

    internal fun serializeKeyPool(entries: List<ApiKeyEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("label", e.label)
                    put("secret", e.secret)
                    put("endpointOverride", e.endpointOverride)
                    put("routePolicy", e.routePolicy.id)
                    put("cooldownUntilMs", e.cooldownUntilMs)
                    put("lastHttpCode", e.lastHttpCode)
                    put("lastErrorSummary", e.lastErrorSummary)
                    put("enabled", e.enabled)
                }
            )
        }
        return JSONObject().apply {
            put("v", KEY_POOL_VERSION)
            put("keys", arr)
        }.toString()
    }

    internal fun parseKeyPoolPayload(raw: String): List<ApiKeyEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("{")) {
            try {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("keys")
                if (arr != null) {
                    val out = mutableListOf<ApiKeyEntry>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val sec = obj.optString("secret", "").trim()
                        if (sec.isEmpty()) continue
                        out.add(
                            ApiKeyEntry(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString().take(10) },
                                label = obj.optString("label").ifBlank { "Ключ ${i + 1}" },
                                secret = sec,
                                endpointOverride = obj.optString("endpointOverride", "").trim(),
                                routePolicy = TransportRoutePolicy.fromId(obj.optString("routePolicy")),
                                cooldownUntilMs = obj.optLong("cooldownUntilMs", 0L),
                                lastHttpCode = obj.optInt("lastHttpCode", 0),
                                lastErrorSummary = obj.optString("lastErrorSummary", ""),
                                enabled = obj.optBoolean("enabled", true)
                            )
                        )
                    }
                    return out
                }
            } catch (_: Exception) {
                // Fall through to legacy single-key parsing
            }
        }
        // Legacy plaintext single key stored inside AES-256-GCM slot
        return listOf(
            ApiKeyEntry(
                id = "legacy",
                label = "Основной ключ",
                secret = trimmed,
                enabled = true
            )
        )
    }

    private fun writeEncryptedPayload(context: Context, provider: AiProvider, payload: String) {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        try {
            val key = getOrCreateKey(keystoreAliasFor(provider))
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(bytes)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(ciphertextKeyFor(provider), Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .putString(ivKeyFor(provider), Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
        } finally {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    private fun readDecryptedPayload(context: Context, provider: AiProvider): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ctB64 = prefs.getString(ciphertextKeyFor(provider), null) ?: return null
        val ivB64 = prefs.getString(ivKeyFor(provider), null) ?: return null
        var rawBytes: ByteArray? = null
        return try {
            val ct = Base64.decode(ctB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val entry = ks.getEntry(keystoreAliasFor(provider), null) as? KeyStore.SecretKeyEntry ?: return null
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, entry.secretKey, GCMParameterSpec(128, iv))
            rawBytes = cipher.doFinal(ct)
            String(rawBytes, Charsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            rawBytes?.let { Arrays.fill(it, 0.toByte()) }
        }
    }

    private fun refreshPoolFlows(context: Context, activeProvider: AiProvider = getActiveProvider(context)) {
        val activeSummaries = getKeyPoolSummaries(context, activeProvider)
        _keyPoolSummariesFlow.value = activeSummaries
        _hasKeyFlow.value = activeSummaries.any { it.enabled } || hasKey(context, activeProvider)
        val counts = AiProvider.values().associateWith { p ->
            if (p == activeProvider) activeSummaries.size else getKeyPoolEntries(context, p).size
        }
        _allKeyPoolCountsFlow.value = counts
        _configuredProvidersFlow.value = AiProvider.values()
            .filter { p -> (counts[p] ?: 0) > 0 || hasKey(context, p) }
            .toSet()
    }

    @Volatile
    internal var testKeyPoolStoreOverride: MutableMap<AiProvider, List<ApiKeyEntry>>? = null

    fun getKeyPoolEntries(
        context: Context,
        provider: AiProvider = getActiveProvider(context)
    ): List<ApiKeyEntry> {
        val override = testKeyPoolStoreOverride
        if (override != null) {
            val items = override[provider].orEmpty()
            items.forEach { registerSecretForRedaction(it.secret) }
            return items
        }
        val payload = readDecryptedPayload(context, provider) ?: return emptyList()
        val parsed = parseKeyPoolPayload(payload)
        parsed.forEach { registerSecretForRedaction(it.secret) }
        return parsed
    }

    fun getKeyPoolSummaries(
        context: Context,
        provider: AiProvider = getActiveProvider(context),
        nowMs: Long = System.currentTimeMillis()
    ): List<ApiKeySummary> = getKeyPoolEntries(context, provider).map { it.toSummary(nowMs) }

    fun saveKeyPool(
        context: Context,
        provider: AiProvider,
        entries: List<ApiKeyEntry>
    ) {
        val appCtx = context.applicationContext ?: context
        val override = testKeyPoolStoreOverride
        if (override != null) {
            entries.forEach { registerSecretForRedaction(it.secret) }
            if (entries.isEmpty()) override.remove(provider) else override[provider] = entries.toList()
            refreshPoolFlows(appCtx, getActiveProvider(appCtx))
            return
        }
        if (entries.isEmpty()) {
            deleteKey(appCtx, provider)
            return
        }
        entries.forEach { registerSecretForRedaction(it.secret) }
        writeEncryptedPayload(appCtx, provider, serializeKeyPool(entries))
        refreshPoolFlows(appCtx, getActiveProvider(appCtx))
    }

    fun addKeyToPool(
        context: Context,
        provider: AiProvider,
        label: String,
        secretChars: CharArray,
        endpointOverride: String = "",
        routePolicy: TransportRoutePolicy = TransportRoutePolicy.INHERIT_GLOBAL
    ): Result<ApiKeyEntry> {
        val appCtx = context.applicationContext ?: context
        val cleanSecret = String(secretChars).trim()
        Arrays.fill(secretChars, '0')
        if (cleanSecret.isEmpty()) {
            return Result.failure(IllegalArgumentException("Ключ пустой"))
        }
        val cleanEndpoint = endpointOverride.trim()
        if (cleanEndpoint.isNotEmpty()) {
            AiProviderCatalog.validateBaseUrlForProvider(provider, cleanEndpoint).getOrElse {
                return Result.failure(it)
            }
        }
        val existing = getKeyPoolEntries(appCtx, provider).toMutableList()
        val entry = ApiKeyEntry(
            id = UUID.randomUUID().toString().take(10),
            label = label.trim().ifBlank { "Ключ ${existing.size + 1}" },
            secret = cleanSecret,
            endpointOverride = cleanEndpoint,
            routePolicy = routePolicy,
            enabled = true
        )
        existing.add(entry)
        saveKeyPool(appCtx, provider, existing)
        return Result.success(entry)
    }

    fun updateKeyInPool(
        context: Context,
        provider: AiProvider,
        keyId: String,
        label: String? = null,
        endpointOverride: String? = null,
        routePolicy: TransportRoutePolicy? = null,
        enabled: Boolean? = null
    ): Result<Unit> {
        val appCtx = context.applicationContext ?: context
        if (endpointOverride != null && endpointOverride.trim().isNotEmpty()) {
            AiProviderCatalog.validateBaseUrlForProvider(provider, endpointOverride.trim()).getOrElse {
                return Result.failure(it)
            }
        }
        val updated = getKeyPoolEntries(appCtx, provider).map { item ->
            if (item.id != keyId) item else item.copy(
                label = label?.trim()?.ifBlank { item.label } ?: item.label,
                endpointOverride = endpointOverride?.trim() ?: item.endpointOverride,
                routePolicy = routePolicy ?: item.routePolicy,
                enabled = enabled ?: item.enabled
            )
        }
        saveKeyPool(appCtx, provider, updated)
        return Result.success(Unit)
    }

    fun removeKeyFromPool(context: Context, provider: AiProvider, keyId: String) {
        val appCtx = context.applicationContext ?: context
        val remaining = getKeyPoolEntries(appCtx, provider).filterNot { it.id == keyId }
        saveKeyPool(appCtx, provider, remaining)
    }

    fun markKeyRateLimited(
        context: Context,
        provider: AiProvider,
        keyId: String,
        httpCode: Int,
        retryAfterMs: Long?,
        summary: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val appCtx = context.applicationContext ?: context
        val cooldownMs = (retryAfterMs ?: 60_000L).coerceIn(5_000L, 15 * 60_000L)
        val updated = getKeyPoolEntries(appCtx, provider).map { item ->
            if (item.id != keyId) item else item.copy(
                cooldownUntilMs = nowMs + cooldownMs,
                lastHttpCode = httpCode,
                lastErrorSummary = sanitizeForLog(summary).take(140)
            )
        }
        if (updated.isNotEmpty()) saveKeyPool(appCtx, provider, updated)
    }

    fun markKeyAuthError(
        context: Context,
        provider: AiProvider,
        keyId: String,
        httpCode: Int,
        summary: String
    ) {
        val appCtx = context.applicationContext ?: context
        val updated = getKeyPoolEntries(appCtx, provider).map { item ->
            if (item.id != keyId) item else item.copy(
                lastHttpCode = httpCode,
                lastErrorSummary = sanitizeForLog(summary).take(140)
            )
        }
        if (updated.isNotEmpty()) saveKeyPool(appCtx, provider, updated)
    }

    fun markKeyHealthy(
        context: Context,
        provider: AiProvider,
        keyId: String
    ) {
        val appCtx = context.applicationContext ?: context
        val updated = getKeyPoolEntries(appCtx, provider).map { item ->
            if (item.id != keyId) item else item.copy(
                cooldownUntilMs = 0L,
                lastHttpCode = 200,
                lastErrorSummary = ""
            )
        }
        if (updated.isNotEmpty()) saveKeyPool(appCtx, provider, updated)
    }

    fun saveKey(
        context: Context,
        apiKeyChars: CharArray,
        provider: AiProvider = getActiveProvider(context)
    ) {
        val appCtx = context.applicationContext ?: context
        val clean = String(apiKeyChars).trim()
        Arrays.fill(apiKeyChars, '0')
        if (clean.isEmpty()) {
            deleteKey(appCtx, provider)
            return
        }
        registerSecretForRedaction(clean)
        val entry = ApiKeyEntry(
            id = "primary",
            label = "Основной ключ",
            secret = clean,
            enabled = true
        )
        writeEncryptedPayload(appCtx, provider, serializeKeyPool(listOf(entry)))
        refreshPoolFlows(appCtx, getActiveProvider(appCtx))
    }

    fun decryptKey(
        context: Context,
        provider: AiProvider = getActiveProvider(context)
    ): CharArray? {
        val pool = getKeyPoolEntries(context, provider)
        if (pool.isEmpty()) return null
        val now = System.currentTimeMillis()
        val chosen = pool.firstOrNull { it.enabled && !it.isInCooldown(now) }
            ?: pool.firstOrNull { it.enabled }
            ?: return null
        return chosen.secret.toCharArray()
    }

    fun saveDiscoveredModels(
        context: Context,
        models: List<DiscoveredModel>,
        provider: AiProvider = getActiveProvider(context)
    ) {
        val arr = JSONArray()
        for (m in models) {
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("displayName", m.displayName)
                    put("description", m.description)
                    put("inputTokenLimit", m.inputTokenLimit)
                    put("outputTokenLimit", m.outputTokenLimit)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(discoveredKeyFor(provider), arr.toString())
            .apply()
        if (provider == getActiveProvider(context)) {
            _discoveredModelsFlow.value = models
        }
    }

    fun getDiscoveredModels(
        context: Context,
        provider: AiProvider = getActiveProvider(context)
    ): List<DiscoveredModel> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(discoveredKeyFor(provider), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                out.add(
                    DiscoveredModel(
                        id = obj.optString("id"),
                        displayName = obj.optString("displayName"),
                        description = obj.optString("description"),
                        inputTokenLimit = obj.optInt("inputTokenLimit", 0),
                        outputTokenLimit = obj.optInt("outputTokenLimit", 0)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordStats(
        modelId: String,
        promptTokens: Int,
        outputTokens: Int,
        totalTokens: Int,
        latencyMs: Long,
        success: Boolean
    ) {
        synchronized(ramLock) {
            sessionStats = sessionStats.copy(
                queriesCount = sessionStats.queriesCount + 1,
                successCount = sessionStats.successCount + if (success) 1 else 0,
                errorCount = sessionStats.errorCount + if (success) 0 else 1,
                totalPromptTokens = sessionStats.totalPromptTokens + promptTokens,
                totalOutputTokens = sessionStats.totalOutputTokens + outputTokens,
                totalTokens = sessionStats.totalTokens + totalTokens,
                lastLatencyMs = latencyMs,
                lastModelId = modelId
            )
            _sessionStatsFlow.value = sessionStats
        }
    }

    fun addChatEntry(entry: AiChatEntry) {
        synchronized(ramLock) {
            chatHistory.add(0, entry)
            if (chatHistory.size > 20) {
                chatHistory.removeAt(chatHistory.lastIndex)
            }
            _chatHistoryFlow.value = chatHistory.toList()
        }
    }

    fun getStats(): AiSessionStats = synchronized(ramLock) { sessionStats }

    fun getChatHistory(): List<AiChatEntry> = synchronized(ramLock) { chatHistory.toList() }

    fun clearSessionMemory() {
        synchronized(ramLock) {
            chatHistory.clear()
            httpLogs.clear()
            sessionStats = AiSessionStats()
            _chatHistoryFlow.value = emptyList()
            _httpLogsFlow.value = emptyList()
            _sessionStatsFlow.value = sessionStats
        }
    }

    fun deleteKey(
        context: Context,
        provider: AiProvider = getActiveProvider(context)
    ) {
        val appCtx = context.applicationContext ?: context
        clearSessionMemory()
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(ciphertextKeyFor(provider))
            .remove(ivKeyFor(provider))
            .remove(discoveredKeyFor(provider))
            .apply()
        if (provider == getActiveProvider(appCtx)) {
            _hasKeyFlow.value = false
            _keyPoolSummariesFlow.value = emptyList()
            _discoveredModelsFlow.value = emptyList()
            _modelFetchStatusFlow.value = "Ключи ${provider.shortBadge} удалены из хранилища"
        }
        refreshPoolFlows(appCtx, getActiveProvider(appCtx))
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val alias = keystoreAliasFor(provider)
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
        } catch (_: Exception) {}
    }
}
