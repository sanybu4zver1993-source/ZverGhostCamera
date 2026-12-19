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
        defaultModel = "gemini-3.5-flash",
        keyPlaceholder = "Ключ Gemini (AIza...)",
        noteRu = "Нативный v1beta • в аудите 6/6 ключей тянут gemini-3.5-flash/lite и 3.1-flash-lite"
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
        noteRu = "⚠️ В аудите 4/4 ключа вернули 403 — проверь через щит Tor/VPN и смотри причину в журнале"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        shortBadge = "OpenRouter",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openrouter/free",
        keyPlaceholder = "Ключ OpenRouter (sk-or-...)",
        noteRu = "Каталог 460+ • сразу показаны бесплатные рабочие :free модели из аудита"
    ),
    NVIDIA(
        id = "nvidia",
        displayName = "NVIDIA NIM",
        shortBadge = "NVIDIA",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
        defaultModel = "nvidia/nemotron-3.5-super-vl-120b-a12b",
        keyPlaceholder = "Ключ NVIDIA (nvapi-...)",
        noteRu = "NIM API • 14 рабочих моделей из аудита (Nemotron VL/Omni/Ultra, Kimi, Mistral)"
    ),
    CLOUDFLARE(
        id = "cloudflare",
        displayName = "Cloudflare Workers AI",
        shortBadge = "Cloudflare",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.cloudflare.com/client/v4",
        defaultModel = "@cf/meta/llama-4-scout-17b-16e-instruct",
        keyPlaceholder = "Токен Cloudflare Workers AI",
        requiresAccountId = true,
        noteRu = "Нужен Account ID • 14 рабочих моделей из аудита (Llama 4 Scout, GPT-OSS, GLM 4.7)"
    ),
    COHERE(
        id = "cohere",
        displayName = "Cohere",
        shortBadge = "Cohere",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.cohere.ai/compatibility/v1",
        defaultModel = "command-a-03-2025",
        keyPlaceholder = "Ключ Cohere",
        noteRu = "OpenAI-совм. шлюз • 9 рабочих моделей из аудита (Command A/Vision, Aya)"
    ),
    GLM(
        id = "glm",
        displayName = "Z.AI / GLM",
        shortBadge = "GLM",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.z.ai/api/paas/v4",
        defaultModel = "glm-4.7-flash",
        keyPlaceholder = "Ключ Z.AI / GLM",
        noteRu = "Z.AI OpenAI-совм. шлюз • нажми «Обновить» после ввода ключа (подтянет живые 13 моделей)"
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

enum class VisionSupport(val shortRu: String, val badgeRu: String) {
    YES("Фото", "Vision: ДА"),
    NO("Текст", "Vision: НЕТ"),
    UNKNOWN("?", "Vision: ?")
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
    fun inferVisionSupport(
        provider: AiProvider,
        modelId: String,
        description: String = ""
    ): VisionSupport {
        val hay = "$modelId $description".lowercase(Locale.ROOT)
        if (hay.contains("vision") ||
            hay.contains("-vl") ||
            hay.contains("vl-") ||
            hay.contains("-omni") ||
            hay.contains("scout") ||
            hay.contains("maverick") ||
            hay.contains("gpt-4o") ||
            hay.contains("4o-mini") ||
            hay.contains("gemini") ||
            hay.contains("gemma-4") ||
            hay.contains("claude-3") ||
            hay.contains("claude-4") ||
            hay.contains("sonnet-4") ||
            hay.contains("opus-4") ||
            hay.contains("haiku-4") ||
            hay.contains("pixtral") ||
            hay.contains("llava") ||
            hay.contains("aya-vision") ||
            hay.contains("command-a-vision") ||
            hay.contains("glm-4v") ||
            hay.contains("glm-4.5v") ||
            hay.contains("glm-4.6v") ||
            hay.contains("glm-5v") ||
            hay.contains("mistral-small-3.1") ||
            hay.contains("image") ||
            hay.contains("multimodal")
        ) {
            return VisionSupport.YES
        }
        if (hay.contains("gpt-oss") ||
            hay.contains("llama-guard") ||
            hay.contains("content-safety") ||
            hay.contains("riva-translate") ||
            hay.contains("command-a-translate") ||
            hay.contains("lfm-3") ||
            hay.contains("laguna-xs") ||
            hay.contains("qwen2.5-coder") ||
            hay.contains("glm-4.7") ||
            hay.contains("glm-4.5-flash") ||
            hay.contains("mistral-7b")
        ) {
            return VisionSupport.NO
        }
        return when (provider) {
            AiProvider.GEMINI -> if (hay.contains("gemma")) VisionSupport.UNKNOWN else VisionSupport.YES
            AiProvider.CLAUDE -> VisionSupport.YES
            AiProvider.COHERE -> {
                if (hay.contains("command-r") || hay.contains("command-a-03") || hay.contains("command-light") || hay.contains("aya-expanse")) {
                    VisionSupport.NO
                } else {
                    VisionSupport.UNKNOWN
                }
            }
            AiProvider.GROQ -> {
                if (hay.contains("llama-3.3") || hay.contains("llama-3.1") || hay.contains("mixtral") || hay.contains("gemma") || hay.contains("deepseek") || hay.contains("qwen")) {
                    VisionSupport.NO
                } else {
                    VisionSupport.UNKNOWN
                }
            }
            AiProvider.CLOUDFLARE -> {
                if (hay.contains("qwq") || hay.contains("llama-3.3") || hay.contains("deepseek") || hay.contains("granite") || hay.contains("phonellm")) {
                    VisionSupport.NO
                } else {
                    VisionSupport.UNKNOWN
                }
            }
            AiProvider.OPENROUTER,
            AiProvider.NVIDIA -> {
                if (hay.contains("deepseek-chat") || hay.contains("deepseek-r1") || hay.contains("llama-3.3") || hay.contains("nemotron") || hay.contains("qwq")) {
                    VisionSupport.NO
                } else {
                    VisionSupport.UNKNOWN
                }
            }
            AiProvider.GLM -> {
                if (hay.contains("glm-4.5") || hay.contains("glm-4.6") || hay.contains("glm-4.7") || hay.contains("glm-5")) {
                    VisionSupport.NO
                } else {
                    VisionSupport.UNKNOWN
                }
            }
            AiProvider.CUSTOM_OPENAI -> VisionSupport.UNKNOWN
        }
    }

    /**
     * Filters out non-chat/non-vision noise models (TTS, transcription, music, image-gen, safety/embedding/research)
     * so live model discovery lists models that can actually answer chat prompts.
     */
    fun isChatGenerationModel(provider: AiProvider, modelId: String): Boolean {
        val low = modelId.lowercase(Locale.ROOT)
        if (low.contains("embed") ||
            low.contains("whisper") ||
            low.contains("moderation") ||
            low.contains("rerank") ||
            low.contains("aqa") ||
            low.contains("-tts") ||
            low.endsWith("tts") ||
            low.contains("transcribe") ||
            low.contains("lyria") ||
            low.contains("antigravity") ||
            low.contains("deep-research") ||
            low.contains("computer-use")
        ) {
            return false
        }
        if (provider == AiProvider.GEMINI &&
            (low.contains("-image") || low.contains("nano-banana") || low.contains("omni-"))
        ) {
            return false
        }
        return true
    }

    /**
     * Returns the honest list of ReasoningLevel choices actually supported by this model.
     */
    fun supportedReasoningLevels(provider: AiProvider, modelId: String): List<ReasoningLevel> {
        val low = modelId.lowercase(Locale.ROOT)
        return when {
            provider == AiProvider.GEMINI && (low.contains("gemini-3") || low.contains("gemini-4") || low.contains("hydrogen")) ->
                listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF, ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
            provider == AiProvider.GEMINI && low.contains("2.5-pro") ->
                listOf(ReasoningLevel.AUTO, ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
            provider == AiProvider.GEMINI && low.contains("2.5-flash") ->
                listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF, ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
            provider == AiProvider.CLAUDE && (low.contains("claude-3-7") || low.contains("sonnet-4") || low.contains("opus-4") || low.contains("haiku-4")) ->
                listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF, ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
            low.contains("gpt-oss") ||
                low.contains("o1") ||
                low.contains("o3") ||
                low.contains("r1") ||
                low.contains("qwq") ||
                low.contains("reasoning") ||
                low.contains("thinking") ||
                low.contains("nemotron-3-ultra") ||
                low.contains("glm-4.5") ||
                low.contains("glm-4.6") ||
                low.contains("glm-4.7") ||
                low.contains("glm-5") ||
                low.contains("kimi-k") ||
                low.contains("step-5") ||
                low.contains("inkling") ->
                listOf(ReasoningLevel.AUTO, ReasoningLevel.OFF, ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH)
            else -> listOf(ReasoningLevel.AUTO)
        }
    }

    /**
     * Returns exact Russian label + real API parameter hint for a given model and ReasoningLevel.
     */
    fun reasoningOptionLabel(provider: AiProvider, modelId: String, level: ReasoningLevel): Pair<String, String> {
        val low = modelId.lowercase(Locale.ROOT)
        val supported = supportedReasoningLevels(provider, modelId)
        if (supported.size == 1) {
            return "Без рассуждения (Авто)" to "Эта модель отвечает напрямую, без параметра thinking"
        }
        return when {
            provider == AiProvider.GEMINI && (low.contains("gemini-3") || low.contains("gemini-4") || low.contains("hydrogen")) -> when (level) {
                ReasoningLevel.AUTO -> "Авто (быстро)" to "thinkingBudget: 0 • максимум скорости"
                ReasoningLevel.OFF -> "Минимум (minimal)" to "thinkingLevel = minimal"
                ReasoningLevel.LOW -> "Низкое (low)" to "thinkingLevel = low"
                ReasoningLevel.MEDIUM -> "Среднее (medium)" to "thinkingLevel = medium"
                ReasoningLevel.HIGH -> "Максимум (high)" to "thinkingLevel = high"
            }
            provider == AiProvider.GEMINI && low.contains("2.5") -> when (level) {
                ReasoningLevel.AUTO -> "Авто (быстро)" to if (low.contains("pro")) "budget: 128" else "budget: 0 (без задержки)"
                ReasoningLevel.OFF -> if (low.contains("pro")) "Минимум (128)" to "thinkingBudget = 128" else "Выкл (0)" to "thinkingBudget = 0"
                ReasoningLevel.LOW -> "Низкое (1024)" to "thinkingBudget = 1024"
                ReasoningLevel.MEDIUM -> "Среднее (4096)" to "thinkingBudget = 4096"
                ReasoningLevel.HIGH -> "Максимум (8192)" to "thinkingBudget = 8192"
            }
            provider == AiProvider.CLAUDE -> when (level) {
                ReasoningLevel.AUTO -> "Авто (без thinking)" to "Обычный быстрый ответ"
                ReasoningLevel.OFF -> "Выкл (обычный)" to "Без блока thinking"
                ReasoningLevel.LOW -> "Низкое (1024)" to "thinking.budget_tokens = 1024"
                ReasoningLevel.MEDIUM -> "Среднее (4096)" to "thinking.budget_tokens = 4096"
                ReasoningLevel.HIGH -> "Максимум (8192)" to "thinking.budget_tokens = 8192"
            }
            else -> when (level) {
                ReasoningLevel.AUTO -> "Авто (по умолч.)" to "Запас 2048 ток., без принудительного effort"
                ReasoningLevel.OFF -> "Минимум / выкл" to "Без reasoning_effort (быстро)"
                ReasoningLevel.LOW -> "Низкое (low)" to "reasoning_effort = low"
                ReasoningLevel.MEDIUM -> "Среднее (medium)" to "reasoning_effort = medium"
                ReasoningLevel.HIGH -> "Максимум (high)" to "reasoning_effort = high"
            }
        }
    }

    fun curatedModelsFor(provider: AiProvider): List<ByokManager.DiscoveredModel> = when (provider) {
        AiProvider.GEMINI -> listOf(
            ByokManager.DiscoveredModel("gemini-3.5-flash", "Gemini 3.5 Flash • 6/6 ключей", "OK на всех 6 ключах • фото и текст", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite • 6/6", "OK на всех 6 ключах • сверхбыстрая", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3-flash-preview", "Gemini 3 Flash Preview • 6/6", "OK на всех 6 ключах • thinkingLevel", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.1-flash-lite-preview", "Gemini 3.1 Flash Lite Prev • 6/6", "OK на всех 6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite • 6/6", "OK на всех 6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-flash-lite-latest", "Gemini Flash Lite Latest • 6/6", "OK на всех 6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemma-4-31b-it", "Gemma 4 31B IT • 5/6", "OK на 5/6 ключах • открытая модель", 128_000, 8_192),
            ByokManager.DiscoveredModel("gemma-4-26b-a4b-it", "Gemma 4 26B A4B • 4/6", "OK на 4/6 ключах • лёгкая MoE", 128_000, 8_192),
            ByokManager.DiscoveredModel("gemini-4-hydrogen", "Gemini 4 Hydrogen • 4/6", "OK на 4/6 ключах • мощный флагман", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.6-flash", "Gemini 3.6 Flash • 4/6", "OK на 4/6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.8-flash", "Gemini 3.8 Flash • 3/6", "OK на 3/6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-flash-latest", "Gemini Flash Latest • 2/6", "OK на 2/6 ключах", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-2.5-flash", "Gemini 2.5 Flash • 2/6", "Работает на Бункере и Звонилке", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite • 2/6", "Работает на Бункере и Звонилке", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-3.7-flash", "Gemini 3.7 Flash • 1/6", "OK на Звонилке", 1_000_000, 65_536),
            ByokManager.DiscoveredModel("gemini-robotics-er-2-preview", "Gemini Robotics ER 2 • 6/6", "OK на всех 6 ключах • геометрия/сцены", 1_000_000, 65_536)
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
            ByokManager.DiscoveredModel("openrouter/free", "OpenRouter Free Auto", "Автовыбор рабочей бесплатной модели • OK", 128_000, 8_192),
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-super-vl:free", "Nemotron 3.5 Super VL (:free)", "Бесплатное зрение + текст • OK 4/4", 128_000, 8_192),
            ByokManager.DiscoveredModel("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", "Nemotron 3 Nano Omni (:free)", "Зрение + рассуждения • OK 4/4", 128_000, 8_192),
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-lightning:free", "Nemotron 3.5 Lightning (:free)", "Быстрый текст • OK 4/4", 128_000, 8_192),
            ByokManager.DiscoveredModel("nvidia/nemotron-3-ultra-550b-a55b:free", "Nemotron 3 Ultra 550B (:free)", "Мощное рассуждение • OK 4/4", 128_000, 8_192),
            ByokManager.DiscoveredModel("meta/muse-ember-1.1:free", "Meta Muse Ember 1.1 (:free)", "OK 4/4 в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("recursive/flint-v1.1:free", "Recursive Flint v1.1 (:free)", "OK 4/4 в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("~recursive/flint-latest:free", "Recursive Flint Latest (:free)", "OK 4/4 в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("liquid/lfm-3-1.7b:free", "Liquid LFM 3 1.7B (:free)", "Ультралёгкая текстовая • OK 4/4", 64_000, 4_096)
        )
        AiProvider.NVIDIA -> listOf(
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-super-vl-120b-a12b", "Nemotron 3.5 Super VL 120B", "Vision • OK в аудите", 128_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "Nemotron 3 Nano Omni Reasoning", "Vision + рассуждения • OK в аудите", 128_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-lightning-30b-a3b", "Nemotron 3.5 Lightning 30B", "Быстрая • OK в аудите", 128_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/nemotron-3-ultra-550b-a55b", "Nemotron 3 Ultra 550B", "Тяжёлое рассуждение • OK в аудите", 128_000, 4_096),
            ByokManager.DiscoveredModel("moonshotai/kimi-k3.1-pro", "Kimi K3.1 Pro", "Сильный анализ • OK в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("mistralai/mistral-large-4-1t-a52b", "Mistral Large 4 1T", "Флагман Mistral • OK в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("minimaxai/minimax-m3.1-flash", "MiniMax M3.1 Flash", "Быстрая • OK в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("stepfun-ai/step-5-preview", "Step 5 Preview", "Рассуждения • OK в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("thinkingmachines/inkling-2-mini", "Inkling 2 Mini", "Компактное рассуждение • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("thinkingmachines/inkling-2-small", "Inkling 2 Small", "Рассуждение • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-bolt-e4b", "Nemotron 3.5 Bolt E4B", "Ультрабыстрая • OK", 64_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/riva-translate-4b-instruct-v2", "Riva Translate 4B v2", "Перевод • OK", 32_000, 4_096),
            ByokManager.DiscoveredModel("poolside/laguna-xs-2.1", "Poolside Laguna XS 2.1", "Код/текст • OK", 64_000, 4_096),
            ByokManager.DiscoveredModel("nvidia/nemotron-3.5-content-safety", "Nemotron Content Safety", "Проверка контента • OK", 32_000, 2_048)
        )
        AiProvider.CLOUDFLARE -> listOf(
            ByokManager.DiscoveredModel("@cf/meta/llama-4-scout-17b-16e-instruct", "Llama 4 Scout 17B (Vision)", "Vision + текст • OK в аудите", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/meta/llama-3.3-70b-instruct-fp8-fast", "Llama 3.3 70B FP8 Fast", "Быстрый текст • OK в аудите", 24_000, 4_096),
            ByokManager.DiscoveredModel("@cf/openai/gpt-oss-120b", "GPT-OSS 120B (CF)", "Мощное рассуждение • OK", 128_000, 8_192),
            ByokManager.DiscoveredModel("@cf/openai/gpt-oss-20b", "GPT-OSS 20B (CF)", "Быстрое рассуждение • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/zai-org/glm-4.7-flash", "GLM 4.7 Flash (CF)", "Бесплатный GLM на edge • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/google/gemma-4-26b-a4b-it", "Gemma 4 26B A4B (CF)", "Vision/мультимодал • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/mistralai/mistral-small-3.1-24b-instruct", "Mistral Small 3.1 24B (CF)", "Vision • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("@cf/qwen/qwen3.8-27b", "Qwen 3.8 27B (CF)", "Сильный текст • OK", 64_000, 4_096),
            ByokManager.DiscoveredModel("@cf/qwen/qwen2.5-coder-32b-instruct", "Qwen 2.5 Coder 32B (CF)", "Код/скрипты • OK", 32_000, 4_096),
            ByokManager.DiscoveredModel("@cf/aisingapore/gemma-sea-lion-v4-27b-it", "Gemma Sea-Lion v4 27B", "OK в аудите", 32_000, 4_096),
            ByokManager.DiscoveredModel("@cf/ibm-granite/granite-4.0-h-micro", "IBM Granite 4.0 Micro", "Лёгкий текст • OK", 32_000, 4_096),
            ByokManager.DiscoveredModel("@cf/mistral/mistral-7b-instruct-v0.2-lora", "Mistral 7B Instruct v0.2", "OK в аудите", 32_000, 4_096),
            ByokManager.DiscoveredModel("@cf/daily-co/phonellm-mini-alpha-2", "PhoneLLM Mini Alpha 2", "Быстрые короткие ответы • OK", 16_000, 2_048),
            ByokManager.DiscoveredModel("@cf/meta/llama-guard-3-8b", "Llama Guard 3 8B", "Фильтр безопасности • OK", 16_000, 2_048)
        )
        AiProvider.COHERE -> listOf(
            ByokManager.DiscoveredModel("command-a-03-2025", "Command A (03-2025)", "Флагман текста • OK в аудите", 256_000, 8_192),
            ByokManager.DiscoveredModel("command-a-vision-07-2025", "Command A Vision", "Vision + OCR • OK в аудите", 128_000, 8_192),
            ByokManager.DiscoveredModel("c4ai-aya-vision-32b", "Aya Vision 32B", "Мультиязычный Vision • OK", 16_000, 4_096),
            ByokManager.DiscoveredModel("c4ai-aya-expanse-32b", "Aya Expanse 32B", "Сильный мультиязычный текст • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("command-a-translate-08-2025", "Command A Translate", "Точный перевод • OK", 16_000, 4_096),
            ByokManager.DiscoveredModel("command-r-plus-08-2024", "Command R+ (08-2024)", "Точный текстовый разбор • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("command-r-08-2024", "Command R (08-2024)", "Быстрый текст • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("command-r7b-12-2024", "Command R7B (12-2024)", "Сверхлёгкая • OK", 128_000, 4_096),
            ByokManager.DiscoveredModel("command-r7b-arabic-02-2025", "Command R7B Arabic", "OK в аудите", 128_000, 4_096)
        )
        AiProvider.GLM -> listOf(
            ByokManager.DiscoveredModel("glm-4.7-flash", "GLM 4.7 Flash (Free)", "Бесплатная быстрая • рассуждения", 128_000, 8_192),
            ByokManager.DiscoveredModel("glm-4.6v-flash", "GLM 4.6V Flash (Vision)", "Бесплатное зрение и OCR", 128_000, 8_192),
            ByokManager.DiscoveredModel("glm-4.7", "GLM 4.7", "Флагман Z.AI • гибридное мышление", 128_000, 8_192),
            ByokManager.DiscoveredModel("glm-4.5v", "GLM 4.5V (Vision)", "Мультимодальный разбор", 64_000, 8_192),
            ByokManager.DiscoveredModel("glm-4.5-flash", "GLM 4.5 Flash", "Лёгкий резерв", 128_000, 8_192),
            ByokManager.DiscoveredModel("glm-4.5", "GLM 4.5", "Текстовый флагман", 128_000, 8_192)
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

    /**
     * Strict host/origin key binding: prevents a key stored for one provider from being
     * redirected to an unrelated third-party host via endpointOverride.
     */
    fun validateBaseUrlForProvider(provider: AiProvider, rawUrl: String): Result<String> {
        return when (provider) {
            AiProvider.CLOUDFLARE -> resolveCloudflareOpenAiBaseUrl(rawUrl)
            AiProvider.CUSTOM_OPENAI -> validateAndNormalizeBaseUrl(rawUrl)
            AiProvider.GLM -> {
                if (rawUrl.isBlank()) return Result.success(provider.defaultBaseUrl)
                val normalized = validateAndNormalizeBaseUrl(rawUrl).getOrElse { return Result.failure(it) }
                val actualHost = try { URI(normalized).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
                val isLoopback = actualHost == "127.0.0.1" || actualHost == "localhost" || actualHost == "::1" || actualHost == "[::1]"
                if (actualHost != "api.z.ai" && actualHost != "open.bigmodel.cn" && !isLoopback) {
                    Result.failure(IllegalArgumentException("Ключ GLM привязан к api.z.ai / open.bigmodel.cn (отклонён хост $actualHost)"))
                } else {
                    Result.success(normalized)
                }
            }
            else -> {
                if (rawUrl.isBlank()) return Result.success(provider.defaultBaseUrl)
                val normalized = validateAndNormalizeBaseUrl(rawUrl).getOrElse { return Result.failure(it) }
                val expectedHost = try { URI(provider.defaultBaseUrl).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
                val actualHost = try { URI(normalized).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Exception) { "" }
                val isLoopback = actualHost == "127.0.0.1" || actualHost == "localhost" || actualHost == "::1" || actualHost == "[::1]"
                if (actualHost != expectedHost && !isLoopback) {
                    Result.failure(IllegalArgumentException("Ключ ${provider.shortBadge} привязан к $expectedHost (отклонён хост $actualHost)"))
                } else {
                    Result.success(normalized)
                }
            }
        }
    }
}
