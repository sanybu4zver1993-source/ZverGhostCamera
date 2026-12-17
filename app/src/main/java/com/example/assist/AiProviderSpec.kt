package com.example.assist

import java.net.URI
import java.util.Locale

enum class AiProtocol {
    GEMINI_NATIVE,
    ANTHROPIC_MESSAGES,
    OPENAI_COMPATIBLE
}

enum class AiProvider(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val protocol: AiProtocol,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyPlaceholder: String,
    val requiresAccountId: Boolean = false,
    val requiresCustomBaseUrl: Boolean = false,
    val noteRu: String = ""
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        shortBadge = "Gemini",
        protocol = AiProtocol.GEMINI_NATIVE,
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.5-flash",
        keyPlaceholder = "Ключ Gemini (AIza...)",
        noteRu = "Нативный протокол v1beta • фото WebP/JPEG, быстрый thinkingBudget"
    ),
    CLAUDE(
        id = "claude",
        displayName = "Anthropic Claude",
        shortBadge = "Claude",
        protocol = AiProtocol.ANTHROPIC_MESSAGES,
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-7-sonnet-20250219",
        keyPlaceholder = "Ключ Anthropic (sk-ant-...)",
        noteRu = "Протокол Messages v1 • текст и фото, точный анализ"
    ),
    GROQ(
        id = "groq",
        displayName = "Groq Cloud",
        shortBadge = "Groq",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "meta-llama/llama-4-scout-17b-16e-instruct",
        keyPlaceholder = "Ключ Groq (gsk_...)",
        noteRu = "Сверхбыстрый LPU • Llama 4 Scout (зрение) и Llama 3.3 70B"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        shortBadge = "OpenRouter",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "google/gemini-2.5-flash",
        keyPlaceholder = "Ключ OpenRouter (sk-or-...)",
        noteRu = "Агрегатор 200+ моделей (включая :free тарифы и vision)"
    ),
    NVIDIA(
        id = "nvidia",
        displayName = "NVIDIA NIM",
        shortBadge = "NVIDIA",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
        defaultModel = "meta/llama-3.2-90b-vision-instruct",
        keyPlaceholder = "Ключ NVIDIA (nvapi-...)",
        noteRu = "NIM API • бесплатные тест-лимиты, Nemotron и Llama Vision"
    ),
    CLOUDFLARE(
        id = "cloudflare",
        displayName = "Cloudflare Workers AI",
        shortBadge = "Cloudflare",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.cloudflare.com/client/v4",
        defaultModel = "@cf/meta/llama-3.2-11b-vision-instruct",
        keyPlaceholder = "Токен Cloudflare Workers AI",
        requiresAccountId = true,
        noteRu = "Требует Account ID из панели Cloudflare • 10k нейронов/день"
    ),
    CUSTOM_OPENAI(
        id = "custom_openai",
        displayName = "Свой OpenAI API",
        shortBadge = "Свой API",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        keyPlaceholder = "Токен Bearer (sk-...)",
        requiresCustomBaseUrl = true,
        noteRu = "Любой OpenAI-совместимый HTTPS (или localhost / 127.0.0.1)"
    );

    companion object {
        fun fromId(raw: String?): AiProvider {
            if (raw.isNullOrBlank()) return GEMINI
            val clean = raw.trim().lowercase(Locale.ROOT)
            return values().firstOrNull { it.id == clean || it.name.lowercase(Locale.ROOT) == clean } ?: GEMINI
        }
    }
}

enum class VikaRolePreset(
    val id: String,
    val titleRu: String,
    val subtitleRu: String,
    val promptText: String
) {
    VIKA_BASE(
        id = "vika_base",
        titleRu = "Вика База",
        subtitleRu = "Дерзкая напарница + строгий фактчек",
        promptText = ByokManager.DEFAULT_PROMPT
    ),
    VIKA_TURBO(
        id = "vika_turbo",
        titleRu = "🔥 Вика Юмор",
        subtitleRu = "Максимум драйва и острых подколов",
        promptText = ByokManager.PROMPT_VIKA_TURBO
    ),
    SENTINEL(
        id = "sentinel",
        titleRu = "🛡️ Кибер-Дозор",
        subtitleRu = "Триаж обстановки порога и коридора",
        promptText = ByokManager.PROMPT_SENTINEL
    ),
    OSINT(
        id = "osint",
        titleRu = "🚗 Поиск утечек",
        subtitleRu = "Номера, вывески, ориентиры, отражения",
        promptText = ByokManager.PROMPT_OSINT
    ),
    OCR(
        id = "ocr",
        titleRu = "📝 Строгий OCR",
        subtitleRu = "Текст, даты, суммы, печати без домыслов",
        promptText = ByokManager.PROMPT_OCR
    ),
    FORENSIC(
        id = "forensic",
        titleRu = "🔬 Форензик оптики",
        subtitleRu = "Резкость, смаз, свет, следы монтажа",
        promptText = ByokManager.PROMPT_FORENSIC
    ),
    ANALYTICS(
        id = "analytics",
        titleRu = "📊 Аналитик статы",
        subtitleRu = "Разбор телеметрии Сейфа и защиты",
        promptText = ByokManager.PROMPT_ANALYTICS
    ),
    CUSTOM(
        id = "custom",
        titleRu = "✍️ Своя инструкция",
        subtitleRu = "Твой ручной системный промпт",
        promptText = ""
    );

    companion object {
        fun detectForPrompt(prompt: String): VikaRolePreset {
            val normalized = prompt.trim()
            return values().firstOrNull {
                it != CUSTOM && it.promptText.trim() == normalized
            } ?: CUSTOM
        }

        fun fromId(raw: String?): VikaRolePreset {
            val clean = raw?.trim().orEmpty()
            return values().firstOrNull { it.id == clean } ?: VIKA_BASE
        }
    }
}

enum class ReasoningLevel(
    val id: String,
    val titleRu: String,
    val shortRu: String,
    val subtitleRu: String
) {
    AUTO("auto", "Авто (быстро)", "Авто", "Умный баланс скорости и точности"),
    OFF("off", "Выкл / минимум", "Выкл", "Максимальная скорость и экономия токенов"),
    LOW("low", "Лёгкое", "Лёгк", "Краткая проверка фактов"),
    MEDIUM("medium", "Среднее", "Сред", "Глубокий разбор деталей и текста"),
    HIGH("high", "Максимум", "Макс", "Полная цепь рассуждений (дольше ответ)");

    companion object {
        fun fromId(raw: String?): ReasoningLevel {
            if (raw.isNullOrBlank()) return AUTO
            val clean = raw.trim().lowercase(Locale.ROOT)
            return values().firstOrNull { it.id == clean || it.name.lowercase(Locale.ROOT) == clean } ?: AUTO
        }
    }
}

object AiProviderCatalog {
    fun curatedModelsFor(provider: AiProvider): List<ByokManager.DiscoveredModel> = when (provider) {
        AiProvider.GEMINI -> listOf(
            ByokManager.DiscoveredModel("gemini-2.5-flash", "Gemini 2.5 Flash", "Быстрая мультимодальная модель", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-2.5-pro", "Gemini 2.5 Pro", "Глубокий анализ и код", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", "Сверхлёгкая и быстрая", 1_000_000, 65_536)
        )
        AiProvider.CLAUDE -> listOf(
            ByokManager.DiscoveredModel("claude-3-7-sonnet-20250219", "Claude 3.7 Sonnet", "Баланс точности и зрения", 200_000, 8_192),
            ByokManager.DiscoveredModel("claude-sonnet-4-20250514", "Claude Sonnet 4", "Новое поколение Anthropic", 200_000, 16_384),
            ByokManager.DiscoveredModel("claude-3-5-haiku-20241022", "Claude 3.5 Haiku", "Быстрый отклик и экономия", 200_000, 8_192)
        )
        AiProvider.GROQ -> listOf(
            ByokManager.DiscoveredModel("meta-llama/llama-4-scout-17b-16e-instruct", "Llama 4 Scout 17B (Vision)", "Быстрое зрение + текст на LPU", 128_000, 8_192),
            ByokManager.DiscoveredModel("meta-llama/llama-4-maverick-17b-128e-instruct", "Llama 4 Maverick 17B (Vision)", "Сильная мультимодальная модель", 128_000, 8_192),
            ByokManager.DiscoveredModel("llama-3.3-70b-versatile", "Llama 3.3 70B Versatile", "Мощный текстовый разбор", 128_000, 32_768),
            ByokManager.DiscoveredModel("llama-3.1-8b-instant", "Llama 3.1 8B Instant", "Молниеносный текст", 128_000, 8_192)
        )
        AiProvider.OPENROUTER -> listOf(
            ByokManager.DiscoveredModel("google/gemini-2.5-flash", "Gemini 2.5 Flash (OR)", "Универсальная модель с фото", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("qwen/qwen2.5-vl-72b-instruct:free", "Qwen 2.5 VL 72B (:free)", "Бесплатное зрение и OCR", 32_000, 4_096),
            ByokManager.DiscoveredModel("meta-llama/llama-4-maverick:free", "Llama 4 Maverick (:free)", "Бесплатная мультимодальная", 128_000, 8_192),
            ByokManager.DiscoveredModel("deepseek/deepseek-chat-v3-0324:free", "DeepSeek V3 (:free)", "Бесплатный текстовый анализ", 64_000, 8_192),
            ByokManager.DiscoveredModel("anthropic/claude-3.7-sonnet", "Claude 3.7 Sonnet (OR)", "Через единый ключ OpenRouter", 200_000, 8_192)
        )
        AiProvider.NVIDIA -> listOf(
            ByokManager.DiscoveredModel("meta/llama-3.2-90b-vision-instruct", "Llama 3.2 90B Vision (NIM)", "Распознавание фото и текста", 128_000, 4_096),
            ByokManager.DiscoveredModel("meta/llama-3.3-70b-instruct", "Llama 3.3 70B (NIM)", "Быстрый текстовый анализ", 128_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/llama-3.1-nemotron-ultra-253b-v1", "Nemotron Ultra 253B", "Глубокое рассуждение", 128_000, 4_096),
            ByokManager.DiscoveredModel("qwen/qwen2.5-vl-7b-instruct", "Qwen 2.5 VL 7B (NIM)", "Лёгкий OCR и детали фото", 32_000, 4_096)
        )
        AiProvider.CLOUDFLARE -> listOf(
            ByokManager.DiscoveredModel("@cf/meta/llama-3.2-11b-vision-instruct", "Llama 3.2 11B Vision (CF)", "Анализ фото на edge Cloudflare", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/meta/llama-3.3-70b-instruct-fp8-fast", "Llama 3.3 70B FP8 Fast", "Текстовый разбор и отчёты", 24_000, 4_096),
            ByokManager.DiscoveredModel("@cf/qwen/qwq-32b", "Qwen QwQ 32B (CF)", "Логика и аудит текста", 24_000, 4_096)
        )
        AiProvider.CUSTOM_OPENAI -> listOf(
            ByokManager.DiscoveredModel("gpt-4o-mini", "GPT-4o Mini / Default", "Стандартная OpenAI-совместимая", 128_000, 16_384),
            ByokManager.DiscoveredModel("deepseek-chat", "DeepSeek Chat", "Если задан endpoint DeepSeek", 64_000, 8_192)
        )
    }

    /**
     * Validates and normalizes an OpenAI-compatible base URL.
     * - Requires HTTPS unless pointing to loopback (127.0.0.1, localhost, [::1]) for local Termux/Tor/LLM.
     * - Strips trailing slashes and rejects embedded userinfo/whitespace to prevent credential confusion.
     */
    fun validateAndNormalizeBaseUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Укажи Base URL для своего API (например https://api.openai.com/v1)"))
        }
        if (trimmed.any { it.isWhitespace() }) {
            return Result.failure(IllegalArgumentException("Base URL не должен содержать пробелы"))
        }
        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Некорректный формат URL: ${e.message}"))
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (host.isEmpty()) {
            return Result.failure(IllegalArgumentException("В URL отсутствует домен или IP-адрес"))
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Логин/пароль внутри URL запрещены"))
        }
        val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
        if (scheme != "https" && !(scheme == "http" && isLoopback)) {
            return Result.failure(IllegalArgumentException("Разрешён только HTTPS (или http://127.0.0.1 для локальных моделей)"))
        }
        return Result.success(trimmed)
    }

    fun resolveCloudflareOpenAiBaseUrl(accountIdOrUrl: String): Result<String> {
        val clean = accountIdOrUrl.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Для Cloudflare Workers AI укажи Account ID (32 символа из панели Cloudflare)"))
        }
        if (clean.startsWith("https://", ignoreCase = true) || clean.startsWith("http://", ignoreCase = true)) {
            val normalized = validateAndNormalizeBaseUrl(clean).getOrElse { return Result.failure(it) }
            val uriHost = try { URI(normalized).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
            if (uriHost != "api.cloudflare.com") {
                return Result.failure(IllegalArgumentException("Для Cloudflare разрешён только хост api.cloudflare.com"))
            }
            return Result.success(normalized)
        }
        if (!clean.matches(Regex("""^[A-Za-z0-9_-]{8,64}$"""))) {
            return Result.failure(IllegalArgumentException("Account ID Cloudflare содержит недопустимые символы"))
        }
        return Result.success("https://api.cloudflare.com/client/v4/accounts/$clean/ai/v1")
    }
}
