package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ReasoningLevel
import com.example.assist.VisionSupport
import com.example.ui.ModelTriangleDropdown
import com.example.ui.ProviderTriangleDropdown
import com.example.ui.ReasoningTriangleDropdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartWFreeModelsAndGlmTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun glmProviderBindingAndCuratedModelsAreValid() {
        assertEquals("https://api.z.ai/api/paas/v4", AiProvider.GLM.defaultBaseUrl)
        assertEquals("glm-4.7-flash", AiProvider.GLM.defaultModel)
        assertTrue(AiProviderCatalog.validateBaseUrlForProvider(AiProvider.GLM, "").isSuccess)
        assertTrue(
            AiProviderCatalog.validateBaseUrlForProvider(
                AiProvider.GLM,
                "https://api.z.ai/api/paas/v4"
            ).isSuccess
        )
        assertTrue(
            AiProviderCatalog.validateBaseUrlForProvider(
                AiProvider.GLM,
                "https://open.bigmodel.cn/api/paas/v4"
            ).isSuccess
        )
        assertTrue(
            AiProviderCatalog.validateBaseUrlForProvider(
                AiProvider.GLM,
                "http://127.0.0.1:8080/v1"
            ).isSuccess
        )
        assertTrue(
            AiProviderCatalog.validateBaseUrlForProvider(
                AiProvider.GLM,
                "https://evil.example.com/v1"
            ).isFailure
        )

        val glmModels = AiProviderCatalog.curatedModelsFor(AiProvider.GLM)
        assertEquals(6, glmModels.size)
        assertEquals(
            VisionSupport.NO,
            AiProviderCatalog.inferVisionSupport(AiProvider.GLM, "glm-4.7-flash")
        )
        assertEquals(
            VisionSupport.YES,
            AiProviderCatalog.inferVisionSupport(AiProvider.GLM, "glm-4.6v-flash")
        )
    }

    @Test
    fun auditCuratedListsMatchVerifiedWorkingCounts() {
        assertEquals("gemini-3.5-flash", AiProvider.GEMINI.defaultModel)
        assertEquals(16, AiProviderCatalog.curatedModelsFor(AiProvider.GEMINI).size)
        assertEquals(9, AiProviderCatalog.curatedModelsFor(AiProvider.OPENROUTER).size)
        assertEquals(14, AiProviderCatalog.curatedModelsFor(AiProvider.NVIDIA).size)
        assertEquals(14, AiProviderCatalog.curatedModelsFor(AiProvider.CLOUDFLARE).size)
        assertEquals(
            "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
            AiProviderCatalog.curatedModelsFor(AiProvider.CLOUDFLARE)[1].id
        )
        assertEquals(9, AiProviderCatalog.curatedModelsFor(AiProvider.COHERE).size)
        assertTrue(AiProvider.GROQ.noteRu.contains("403"))
    }

    @Test
    fun chatModelFilterDropsNonChatNoiseModels() {
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "gemini-2.5-flash-preview-tts"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "gemini-2.5-flash-image"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "nano-banana-pro-preview"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "omni-alpha"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "gemini-transcribe-001"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "antigravity-agent"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "deep-research-pro"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "computer-use-preview"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.OPENROUTER, "google/lyria-3-pro-preview"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.NVIDIA, "nvidia/nv-embedqa-e5-v5"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GROQ, "whisper-large-v3"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.COHERE, "rerank-v3.5"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.CUSTOM_OPENAI, "omni-moderation-latest"))
        assertFalse(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "aqa"))

        assertTrue(AiProviderCatalog.isChatGenerationModel(AiProvider.GEMINI, "gemini-3.5-flash"))
        assertTrue(AiProviderCatalog.isChatGenerationModel(AiProvider.OPENROUTER, "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free"))
        assertTrue(AiProviderCatalog.isChatGenerationModel(AiProvider.GLM, "glm-4.7-flash"))
        assertTrue(AiProviderCatalog.isChatGenerationModel(AiProvider.GLM, "glm-4.6v-flash"))
    }

    @Test
    fun supportedReasoningLevelsAndLabelsAreHonestPerModel() {
        val g35 = AiProviderCatalog.supportedReasoningLevels(AiProvider.GEMINI, "gemini-3.5-flash")
        assertEquals(5, g35.size)
        assertEquals(
            "Минимум (minimal)",
            AiProviderCatalog.reasoningOptionLabel(AiProvider.GEMINI, "gemini-3.5-flash", ReasoningLevel.OFF).first
        )

        val g25Pro = AiProviderCatalog.supportedReasoningLevels(AiProvider.GEMINI, "gemini-2.5-pro")
        assertFalse(g25Pro.contains(ReasoningLevel.OFF))
        assertEquals(4, g25Pro.size)

        val gemma4 = AiProviderCatalog.supportedReasoningLevels(AiProvider.GEMINI, "gemma-4-31b-it")
        assertEquals(listOf(ReasoningLevel.AUTO), gemma4)
        assertTrue(
            AiProviderCatalog.reasoningOptionLabel(AiProvider.GEMINI, "gemma-4-31b-it", ReasoningLevel.AUTO).first
                .contains("Без рассуждения")
        )

        val commandA = AiProviderCatalog.supportedReasoningLevels(AiProvider.COHERE, "command-a-03-2025")
        assertEquals(listOf(ReasoningLevel.AUTO), commandA)

        val glmFlash = AiProviderCatalog.supportedReasoningLevels(AiProvider.GLM, "glm-4.7-flash")
        assertEquals(5, glmFlash.size)
        val gptOss = AiProviderCatalog.supportedReasoningLevels(AiProvider.CLOUDFLARE, "@cf/openai/gpt-oss-120b")
        assertEquals(5, gptOss.size)
    }

    @Test
    fun providerDropdownShowsPoolCountsAndGroq403Hint() {
        composeRule.setContent {
            ProviderTriangleDropdown(
                activeProvider = AiProvider.GLM,
                configuredProviders = setOf(AiProvider.GEMINI, AiProvider.GLM),
                keyCounts = mapOf(AiProvider.GEMINI to 6, AiProvider.GLM to 4),
                hasActiveKey = true,
                buttonTag = "test_provider_btn",
                compact = false,
                onSelectProvider = {}
            )
        }
        composeRule.onNodeWithTag("test_provider_btn").performClick()
        composeRule.onNodeWithText("🔑 6 кл. в пуле").assertIsDisplayed()
        composeRule.onNodeWithText("🔑 4 кл. в пуле").assertIsDisplayed()
        composeRule.onNodeWithText("Нет ключа • в аудите был 403").assertIsDisplayed()
    }

    @Test
    fun modelDropdownShowsCountHeaderAndFreeBadge() {
        composeRule.setContent {
            ModelTriangleDropdown(
                activeProvider = AiProvider.GLM,
                selectedModel = "glm-4.7-flash",
                discoveredModels = emptyList(),
                buttonTag = "test_model_btn",
                compact = true,
                onSelectModel = {}
            )
        }
        composeRule.onNodeWithTag("test_model_btn").performClick()
        composeRule.onNodeWithText("GLM • МОДЕЛЕЙ: 6").assertIsDisplayed()
        composeRule.onAllNodesWithText("FREE", substring = false).onFirst().assertExists()
    }

    @Test
    fun reasoningDropdownAdaptsToModelCapabilities() {
        composeRule.setContent {
            androidx.compose.foundation.layout.Column {
                ReasoningTriangleDropdown(
                    activeProvider = AiProvider.GEMINI,
                    selectedModel = "gemma-4-31b-it",
                    reasoningLevel = ReasoningLevel.AUTO,
                    buttonTag = "test_reasoning_gemma",
                    compact = true,
                    onSelectReasoning = {}
                )
                ReasoningTriangleDropdown(
                    activeProvider = AiProvider.GEMINI,
                    selectedModel = "gemini-3.5-flash",
                    reasoningLevel = ReasoningLevel.OFF,
                    buttonTag = "test_reasoning_g35",
                    compact = false,
                    onSelectReasoning = {}
                )
            }
        }
        composeRule.onNodeWithText("Думка: нет").assertIsDisplayed()
        composeRule.onNodeWithTag("test_reasoning_g35").performClick()
        composeRule.onAllNodesWithText("Минимум (minimal)").onFirst().assertIsDisplayed()
    }
}
