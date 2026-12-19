package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AiProtocol
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ByokManager
import com.example.assist.MultiProviderAiClient
import com.example.assist.VikaRolePreset
import com.example.ui.GhostSettingsDialog
import com.example.ui.VikaAiSheet
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartRMultiProviderAiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resetByokPrefs()
    }

    @After
    fun tearDown() {
        resetByokPrefs()
    }

    private fun resetByokPrefs() {
        ByokManager.clearSessionMemory()
        context.getSharedPreferences("byok_encrypted_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ByokManager.syncFromPrefs(context)
    }

    @Test
    fun providerCatalogValidatesUrlsAndCloudflareAccountIdsStrictly() {
        for (p in AiProvider.values()) {
            val models = AiProviderCatalog.curatedModelsFor(p)
            assertTrue("Expected curated models for ${p.id}", models.isNotEmpty())
        }

        // Valid HTTPS and loopback URLs
        assertEquals(
            "https://api.example.com/v1",
            AiProviderCatalog.validateAndNormalizeBaseUrl("  https://api.example.com/v1/ ").getOrThrow()
        )
        assertEquals(
            "http://127.0.0.1:11434/v1",
            AiProviderCatalog.validateAndNormalizeBaseUrl("http://127.0.0.1:11434/v1").getOrThrow()
        )
        assertEquals(
            "http://localhost:8080/v1",
            AiProviderCatalog.validateAndNormalizeBaseUrl("http://localhost:8080/v1/").getOrThrow()
        )

        // Rejected unsafe URLs
        assertTrue(AiProviderCatalog.validateAndNormalizeBaseUrl("").isFailure)
        assertTrue(AiProviderCatalog.validateAndNormalizeBaseUrl("http://remote-host.example/v1").isFailure)
        assertTrue(AiProviderCatalog.validateAndNormalizeBaseUrl("https://user:pass@api.example.com/v1").isFailure)
        assertTrue(AiProviderCatalog.validateAndNormalizeBaseUrl("https://bad host.com/v1").isFailure)

        // Cloudflare Account ID & URL restrictions
        val cfUrl = AiProviderCatalog.resolveCloudflareOpenAiBaseUrl("0123456789abcdef0123456789abcdef").getOrThrow()
        assertEquals("https://api.cloudflare.com/client/v4/accounts/0123456789abcdef0123456789abcdef/ai/v1", cfUrl)
        assertTrue(AiProviderCatalog.resolveCloudflareOpenAiBaseUrl("https://evil.example.com/accounts/123/ai/v1").isFailure)
        assertTrue(AiProviderCatalog.resolveCloudflareOpenAiBaseUrl("bad id with spaces").isFailure)
    }

    @Test
    fun byokManagerIsolatesProviderSlotsModelsEndpointsRolesAndRedactsSecrets() {
        // Provider slot isolation (models, discovered lists, endpoints, and configured flags)
        ByokManager.selectProvider(context, AiProvider.CLAUDE)
        ByokManager.saveModelName(context, "claude-sonnet-4-20250514", AiProvider.CLAUDE)
        ByokManager.saveDiscoveredModels(
            context,
            listOf(ByokManager.DiscoveredModel("claude-sonnet-4-20250514", "Claude Sonnet 4", "", 200_000, 16_384)),
            AiProvider.CLAUDE
        )

        ByokManager.selectProvider(context, AiProvider.CLOUDFLARE)
        ByokManager.saveProviderEndpointConfig(context, "abcdef0123456789abcdef0123456789", AiProvider.CLOUDFLARE)
        ByokManager.saveModelName(context, "@cf/meta/llama-3.2-11b-vision-instruct", AiProvider.CLOUDFLARE)

        // Simulate saved encrypted slots for CLAUDE & GROQ without relying on hardware AndroidKeyStore in JVM sandbox
        context.getSharedPreferences("byok_encrypted_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("byok_ct_claude", "cipher_claude")
            .putString("byok_iv_claude", "iv_claude")
            .putString("byok_ct_groq", "cipher_groq")
            .putString("byok_iv_groq", "iv_groq")
            .commit()

        ByokManager.selectProvider(context, AiProvider.CLAUDE)
        assertEquals(AiProvider.CLAUDE, ByokManager.activeProviderFlow.value)
        assertEquals("claude-sonnet-4-20250514", ByokManager.selectedModelFlow.value)
        assertEquals(1, ByokManager.discoveredModelsFlow.value.size)
        assertTrue(ByokManager.hasKeyFlow.value)
        assertEquals(setOf(AiProvider.CLAUDE, AiProvider.GROQ), ByokManager.configuredProvidersFlow.value)

        ByokManager.selectProvider(context, AiProvider.CLOUDFLARE)
        assertEquals("abcdef0123456789abcdef0123456789", ByokManager.providerEndpointFlow.value)
        assertEquals("@cf/meta/llama-3.2-11b-vision-instruct", ByokManager.selectedModelFlow.value)
        assertFalse(ByokManager.hasKeyFlow.value)

        // Deleting Groq slot leaves Claude slot completely untouched
        ByokManager.deleteKey(context, AiProvider.GROQ)
        assertEquals(setOf(AiProvider.CLAUDE), ByokManager.getConfiguredProviders(context))
        assertTrue(ByokManager.hasKey(context, AiProvider.CLAUDE))

        // Role preset switching & custom prompt auto-detection
        ByokManager.selectRolePreset(context, VikaRolePreset.OCR)
        assertEquals(VikaRolePreset.OCR, ByokManager.activeRoleFlow.value)
        assertEquals(ByokManager.PROMPT_OCR, ByokManager.customPromptFlow.value)

        ByokManager.saveCustomPrompt(context, "Мой кастомный системный промпт")
        assertEquals(VikaRolePreset.CUSTOM, ByokManager.activeRoleFlow.value)

        // Log sanitizer across all key formats
        val leaky = "headers: key=AIzaSyDummySecret12345 x-api-key: sk-ant-api03-abcdef123456 " +
            "or=sk-or-v1-1234567890 groq=gsk_superSecretKey99 nvidia=nvapi-1234567890 " +
            "Authorization: Bearer tok_secret_value_999"
        val clean = ByokManager.sanitizeForLog(leaky, secretKey = "tok_secret_value_999")
        assertFalse(clean.contains("AIzaSyDummySecret12345"))
        assertFalse(clean.contains("sk-ant-api03-abcdef123456"))
        assertFalse(clean.contains("sk-or-v1-1234567890"))
        assertFalse(clean.contains("gsk_superSecretKey99"))
        assertFalse(clean.contains("nvapi-1234567890"))
        assertFalse(clean.contains("tok_secret_value_999"))
    }

    @Test
    fun multiProviderClientBuildsAndParsesPayloadsAndTranscodesWebpToJpeg() {
        val sampleJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02)

        // Anthropic Messages request + response parsing
        val anthropicReq = MultiProviderAiClient.buildAnthropicRequestJson(
            modelId = "claude-3-7-sonnet-20250219",
            systemPrompt = "Системка Вики",
            userPrompt = "Что на кадре?",
            primaryImage = sampleJpg to "image/jpeg",
            historyTurns = listOf("Привет" to "Ррр, на месте!")
        )
        assertEquals("claude-3-7-sonnet-20250219", anthropicReq.getString("model"))
        assertEquals("Системка Вики", anthropicReq.getString("system"))
        val aMsgs = anthropicReq.getJSONArray("messages")
        assertEquals(3, aMsgs.length())
        assertEquals("image", aMsgs.getJSONObject(2).getJSONArray("content").getJSONObject(0).getString("type"))

        val anthropicRespJson = """
            {
              "model": "claude-3-7-sonnet-20250219",
              "content": [{"type": "text", "text": "Вижу чистый стол."}],
              "usage": {"input_tokens": 120, "output_tokens": 30}
            }
        """.trimIndent()
        val parsedClaude = MultiProviderAiClient.parseAnthropicResponseJson(anthropicRespJson, "claude-3-7-sonnet-20250219", 42L)
        assertEquals("Вижу чистый стол.", parsedClaude.text)
        assertEquals(150, parsedClaude.totalTokens)

        // Anthropic models parsing
        val claudeModels = MultiProviderAiClient.parseAnthropicModelsJson(
            """{"data":[{"id":"claude-sonnet-4-20250514","display_name":"Claude Sonnet 4"}]}"""
        )
        assertEquals(1, claudeModels.size)
        assertEquals("claude-sonnet-4-20250514", claudeModels[0].id)

        // OpenAI chat request (multimodal) + response + reasoning_content fallback + model filter
        val openAiReq = MultiProviderAiClient.buildOpenAiChatRequestJson(
            modelId = "meta-llama/llama-4-scout-17b-16e-instruct",
            systemPrompt = "Вика OSINT",
            userPrompt = "Проверь номера",
            primaryImage = sampleJpg to "image/jpeg"
        )
        val oMsgs = openAiReq.getJSONArray("messages")
        assertEquals("system", oMsgs.getJSONObject(0).getString("role"))
        val userParts = oMsgs.getJSONObject(1).getJSONArray("content")
        assertEquals("image_url", userParts.getJSONObject(0).getString("type"))
        assertTrue(userParts.getJSONObject(0).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"))

        val reasoningFallback = MultiProviderAiClient.parseOpenAiChatResponseJson(
            """{"model":"r1","choices":[{"message":{"content":"","reasoning_content":"Шаг 1: всё тихо"}}],"usage":{"prompt_tokens":10,"completion_tokens":5}}""",
            "r1",
            15L
        )
        assertEquals("Шаг 1: всё тихо", reasoningFallback.text)
        assertEquals(15, reasoningFallback.totalTokens)

        val parsedOpenAiModels = MultiProviderAiClient.parseOpenAiModelsJson(
            """{"data":[{"id":"text-embedding-3-small"},{"id":"whisper-large-v3"},{"id":"qwen/qwen2.5-vl-72b-instruct:free","context_length":32768}]}""",
            AiProvider.OPENROUTER
        )
        assertEquals(1, parsedOpenAiModels.size)
        assertEquals("qwen/qwen2.5-vl-72b-instruct:free", parsedOpenAiModels[0].id)

        // Vision error message extraction
        val visionErr = MultiProviderAiClient.extractGenericApiError(
            """{"error":{"message":"Model does not support image input"}}""",
            400,
            AiProvider.GROQ
        )
        assertTrue(visionErr.contains("не поддерживает картинки"))

        // WebP -> JPEG transcoding for OPENAI_COMPATIBLE vs WebP preservation for GEMINI/ANTHROPIC
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        val webpBytes = ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, baos)
            baos.toByteArray()
        }
        bmp.recycle()

        val (_, geminiMime) = MultiProviderAiClient.ensureVisionCompatibleImage(webpBytes, "image/webp", AiProtocol.GEMINI_NATIVE)
        assertEquals("image/webp", geminiMime)

        val (openAiBytes, openAiMime) = MultiProviderAiClient.ensureVisionCompatibleImage(webpBytes, "image/webp", AiProtocol.OPENAI_COMPATIBLE)
        assertEquals("image/jpeg", openAiMime)
        assertTrue("Expected JPEG SOI header (0xFF 0xD8)", openAiBytes.size > 4 && openAiBytes[0] == 0xFF.toByte() && openAiBytes[1] == 0xD8.toByte())
    }

    @Test
    fun multiProviderClientExecutesLiveCustomOpenAiLoopbackAndSanitizesLogs() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val capturedAuthHeaders = mutableListOf<String>()
        val secretToken = "sk-test-loopback-super-secret-9988"

        val serverThread = thread(start = true) {
            repeat(2) {
                try {
                    server.accept().use { sock ->
                        val inp = sock.getInputStream()
                        val headerBuf = ByteArrayOutputStream()
                        var prev3 = 0
                        var prev2 = 0
                        var prev1 = 0
                        while (true) {
                            val b = inp.read()
                            if (b == -1) break
                            headerBuf.write(b)
                            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                                break
                            }
                            prev3 = prev2
                            prev2 = prev1
                            prev1 = b
                        }
                        val headerText = headerBuf.toString(Charsets.US_ASCII.name())
                        val lines = headerText.split("\r\n")
                        val requestLine = lines.firstOrNull().orEmpty()
                        var contentLength = 0
                        for (h in lines.drop(1)) {
                            if (h.startsWith("Authorization:", ignoreCase = true)) {
                                capturedAuthHeaders.add(h.substringAfter(":").trim())
                            }
                            if (h.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = h.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        var remainingBytes = contentLength
                        val discardBuf = ByteArray(1024)
                        while (remainingBytes > 0) {
                            val r = inp.read(discardBuf, 0, minOf(remainingBytes, discardBuf.size))
                            if (r <= 0) break
                            remainingBytes -= r
                        }

                        val jsonResp = if (requestLine.contains("/models")) {
                            """{"data":[{"id":"local-vision-pro","name":"Local Vision Pro","context_length":65536}]}"""
                        } else {
                            """{"model":"local-vision-pro","choices":[{"message":{"content":"Локальный шлюз отвечает чётко!"}}],"usage":{"prompt_tokens":22,"completion_tokens":11,"total_tokens":33}}"""
                        }
                        val bytes = jsonResp.toByteArray(Charsets.UTF_8)
                        val httpOut = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: application/json\r\n")
                            append("Content-Length: ${bytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        sock.getOutputStream().write(httpOut.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().write(bytes)
                        sock.getOutputStream().flush()
                    }
                } catch (_: Exception) {}
            }
        }

        val baseUrl = "http://127.0.0.1:$port/v1"
        val modelsRes = MultiProviderAiClient.fetchAvailableModels(
            provider = AiProvider.CUSTOM_OPENAI,
            apiKeyChars = secretToken.toCharArray(),
            endpointOrAccountId = baseUrl
        )
        assertTrue("Expected live /models success: ${modelsRes.exceptionOrNull()}", modelsRes.isSuccess)
        assertEquals("local-vision-pro", modelsRes.getOrThrow().first().id)

        val chatRes = MultiProviderAiClient.generateContent(
            provider = AiProvider.CUSTOM_OPENAI,
            apiKeyChars = secretToken.toCharArray(),
            modelId = "local-vision-pro",
            systemPrompt = ByokManager.DEFAULT_PROMPT,
            userPrompt = "Проверка связи",
            endpointOrAccountId = baseUrl
        )
        serverThread.join(2500)
        server.close()

        assertTrue("Expected live /chat/completions success: ${chatRes.exceptionOrNull()}", chatRes.isSuccess)
        val gen = chatRes.getOrThrow()
        assertEquals("Локальный шлюз отвечает чётко!", gen.text)
        assertEquals(33, gen.totalTokens)
        assertEquals(2, capturedAuthHeaders.size)
        assertTrue(capturedAuthHeaders.all { it == "Bearer $secretToken" })

        val logs = ByokManager.getHttpLogs()
        assertTrue(logs.size >= 2)
        assertFalse("Secret token must never appear in HTTP logs", logs.any { it.detail.contains(secretToken) || it.endpoint.contains(secretToken) })
    }

    @Test
    fun vikaAiSheetAndSettingsExposeAccessibleProviderModelRoleTriangleDropdowns() {
        composeRule.setContent {
            VikaAiSheet(
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeRule.waitForIdle()

        // Compact selector strip and >=48dp dropdown triggers visible on 360dp width
        composeRule.onNodeWithTag("vika_selector_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("vika_provider_dropdown_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("vika_model_dropdown_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("vika_role_dropdown_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        // Open provider dropdown and select Claude
        composeRule.onNodeWithTag("vika_provider_dropdown_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_provider_option_claude").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AiProvider.CLAUDE, ByokManager.activeProviderFlow.value)
        assertEquals(AiProvider.CLAUDE.defaultModel, ByokManager.selectedModelFlow.value)

        // Open role dropdown and switch to OSINT
        composeRule.onNodeWithTag("vika_role_dropdown_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_role_option_osint").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(VikaRolePreset.OSINT, ByokManager.activeRoleFlow.value)

        // Switch to Cloudflare via provider dropdown, then open Keys tab to set Account ID
        composeRule.onNodeWithTag("vika_provider_dropdown_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_provider_option_cloudflare").performClick()
        composeRule.waitForIdle()
        assertEquals(AiProvider.CLOUDFLARE, ByokManager.activeProviderFlow.value)

        composeRule.onNodeWithText("🔑 Ключи").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_keys_provider_dropdown_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("byok_provider_endpoint_input").assertIsDisplayed()
            .performTextInput("0123456789abcdef0123456789abcdef")
        composeRule.onNodeWithTag("byok_provider_endpoint_save_btn").assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        assertEquals("0123456789abcdef0123456789abcdef", ByokManager.providerEndpointFlow.value)

        // Open Model dropdown inside Keys tab and select another model
        composeRule.onNodeWithTag("vika_keys_model_dropdown_btn").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_model_option_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("@cf/meta/llama-3.3-70b-instruct-fp8-fast", ByokManager.selectedModelFlow.value)
    }

    @Test
    fun ghostSettingsDialogAiVikaTabShowsReadOnlySummaryAndOpenButton() {
        var openedVika = false
        var dismissed = false
        composeRule.setContent {
            GhostSettingsDialog(
                onDismiss = { dismissed = true },
                onStatusMessage = {},
                onOpenVikaSheet = { openedVika = true }
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("🧠 Нейросеть (Вика)").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_ai_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_provider_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_model_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_role_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_open_vika_ai_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertTrue(dismissed)
        assertTrue(openedVika)
    }
}
