package com.example

import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AiProvider
import com.example.assist.ByokManager
import com.example.assist.GeminiByokClient
import com.example.assist.MultiProviderAiClient
import com.example.assist.ReasoningLevel
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.security.SentinelEngine
import com.example.security.ZverPrefs
import com.example.ui.CyberVisorControlCard
import com.example.ui.GhostSettingsDialog
import com.example.ui.SentinelControlCard
import com.example.ui.VikaAiSheet
import com.example.visor.VisorMode
import com.example.visor.VisorTelemetry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartSTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        GeminiByokClient.testBaseUrlOverride = null
        resetByokPrefs()
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
    }

    @After
    fun tearDown() {
        GeminiByokClient.testBaseUrlOverride = null
        resetByokPrefs()
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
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
    fun reasoningLevelPersistenceAndPayloadBuildersAcrossProviders() {
        // Enum lookup & persistence
        assertEquals(ReasoningLevel.AUTO, ReasoningLevel.fromId(null))
        assertEquals(ReasoningLevel.AUTO, ReasoningLevel.fromId("unknown_id"))
        assertEquals(ReasoningLevel.HIGH, ReasoningLevel.fromId("high"))

        assertEquals(ReasoningLevel.AUTO, ByokManager.getReasoningLevel(context))
        ByokManager.selectReasoningLevel(context, ReasoningLevel.MEDIUM)
        assertEquals(ReasoningLevel.MEDIUM, ByokManager.reasoningLevelFlow.value)
        assertEquals(ReasoningLevel.MEDIUM, ByokManager.getReasoningLevel(context))
        ByokManager.syncFromPrefs(context)
        assertEquals(ReasoningLevel.MEDIUM, ByokManager.reasoningLevelFlow.value)

        // Gemini 2.5 series uses integer thinkingBudget + scaled maxOutputTokens (2048 on AUTO for thinking headroom)
        val g25Auto = GeminiByokClient.buildGenerationConfig("gemini-2.5-flash", reasoningLevel = ReasoningLevel.AUTO)
        assertEquals(2048, g25Auto.getInt("maxOutputTokens"))
        assertEquals(0, g25Auto.getJSONObject("thinkingConfig").getInt("thinkingBudget"))

        val g25ProOff = GeminiByokClient.buildGenerationConfig("gemini-2.5-pro", reasoningLevel = ReasoningLevel.OFF)
        assertEquals(128, g25ProOff.getJSONObject("thinkingConfig").getInt("thinkingBudget"))

        val g25High = GeminiByokClient.buildGenerationConfig("gemini-2.5-flash", reasoningLevel = ReasoningLevel.HIGH)
        assertEquals(8192, g25High.getInt("maxOutputTokens"))
        assertEquals(8192, g25High.getJSONObject("thinkingConfig").getInt("thinkingBudget"))

        // Gemini 3 / 4 series uses string thinkingLevel for explicit levels, budget on AUTO
        val g3Off = GeminiByokClient.buildGenerationConfig("gemini-3-flash-preview", reasoningLevel = ReasoningLevel.OFF)
        assertEquals("minimal", g3Off.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals(1200, g3Off.getInt("maxOutputTokens"))

        val g3Med = GeminiByokClient.buildGenerationConfig("gemini-4-hydrogen", reasoningLevel = ReasoningLevel.MEDIUM)
        assertEquals("medium", g3Med.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals(4096, g3Med.getInt("maxOutputTokens"))

        val g3High = GeminiByokClient.buildGenerationConfig("gemini-3.1-pro-preview", reasoningLevel = ReasoningLevel.HIGH)
        assertEquals("high", g3High.getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals(8192, g3High.getInt("maxOutputTokens"))

        // Anthropic Messages: AUTO omits thinking & keeps temperature; HIGH adds thinking, bumps max_tokens, omits temperature
        val claudeAuto = MultiProviderAiClient.buildAnthropicRequestJson(
            modelId = "claude-sonnet-4-20250514",
            systemPrompt = "sys",
            userPrompt = "hi",
            reasoningLevel = ReasoningLevel.AUTO
        )
        assertFalse(claudeAuto.has("thinking"))
        assertTrue(claudeAuto.has("temperature"))
        assertEquals(2048, claudeAuto.getInt("max_tokens"))

        val claudeHigh = MultiProviderAiClient.buildAnthropicRequestJson(
            modelId = "claude-sonnet-4-20250514",
            systemPrompt = "sys",
            userPrompt = "hi",
            reasoningLevel = ReasoningLevel.HIGH
        )
        assertFalse("Anthropic extended thinking must omit temperature", claudeHigh.has("temperature"))
        assertEquals(12288, claudeHigh.getInt("max_tokens"))
        val thinkingObj = claudeHigh.getJSONObject("thinking")
        assertEquals("enabled", thinkingObj.getString("type"))
        assertEquals(8192, thinkingObj.getInt("budget_tokens"))

        // OpenAI-compatible: AUTO/OFF omit reasoning_effort; LOW/MEDIUM/HIGH set reasoning_effort + scale max_tokens
        val oaiAuto = MultiProviderAiClient.buildOpenAiChatRequestJson(
            modelId = "gpt-4o",
            systemPrompt = "sys",
            userPrompt = "hi",
            reasoningLevel = ReasoningLevel.AUTO
        )
        assertFalse(oaiAuto.has("reasoning_effort"))
        assertEquals(1200, oaiAuto.getInt("max_tokens"))

        val oaiLow = MultiProviderAiClient.buildOpenAiChatRequestJson(
            modelId = "o3-mini",
            systemPrompt = "sys",
            userPrompt = "hi",
            reasoningLevel = ReasoningLevel.LOW
        )
        assertEquals("low", oaiLow.getString("reasoning_effort"))
        assertEquals(2048, oaiLow.getInt("max_tokens"))
    }

    @Test
    fun geminiAndOpenAiAutoFallbackOnHttp400UnsupportedReasoningParam() = runBlocking {
        // 1. Gemini HTTP 400 retry stripping thinkingConfig
        val geminiBodies = mutableListOf<JSONObject>()
        val gServer = ServerSocket(0)
        val gPort = gServer.localPort
        val gThread = thread(start = true) {
            repeat(2) { idx ->
                try {
                    gServer.accept().use { sock ->
                        val bodyStr = readHttpRequestBody(sock.getInputStream())
                        geminiBodies.add(JSONObject(bodyStr))
                        val (status, respJson) = if (idx == 0) {
                            "400 Bad Request" to """{"error":{"message":"Unknown name \"thinkingLevel\" at 'generation_config.thinking_config'"}}"""
                        } else {
                            "200 OK" to """{"candidates":[{"content":{"parts":[{"text":"Ответ без thinkingConfig"}]}}],"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15}}"""
                        }
                        writeHttpResponse(sock.getOutputStream(), status, respJson)
                    }
                } catch (_: Exception) {}
            }
        }

        GeminiByokClient.testBaseUrlOverride = "http://127.0.0.1:$gPort/v1beta"
        val gemRes = GeminiByokClient.generateContent(
            apiKeyChars = "AIzaTestLoopbackKey123".toCharArray(),
            modelId = "gemini-3-flash-preview",
            systemPrompt = "sys",
            userPrompt = "ping",
            reasoningLevel = ReasoningLevel.HIGH
        )
        gThread.join(2500)
        gServer.close()
        GeminiByokClient.testBaseUrlOverride = null

        assertTrue("Expected Gemini retry success: ${gemRes.exceptionOrNull()}", gemRes.isSuccess)
        assertEquals("Ответ без thinkingConfig", gemRes.getOrThrow().text)
        assertEquals(2, geminiBodies.size)
        assertTrue(geminiBodies[0].getJSONObject("generationConfig").has("thinkingConfig"))
        assertFalse(geminiBodies[1].getJSONObject("generationConfig").has("thinkingConfig"))

        // 2. OpenAI-compatible HTTP 400 retry stripping reasoning_effort
        val oaiBodies = mutableListOf<JSONObject>()
        val oServer = ServerSocket(0)
        val oPort = oServer.localPort
        val oThread = thread(start = true) {
            repeat(2) { idx ->
                try {
                    oServer.accept().use { sock ->
                        val bodyStr = readHttpRequestBody(sock.getInputStream())
                        oaiBodies.add(JSONObject(bodyStr))
                        val (status, respJson) = if (idx == 0) {
                            "400 Bad Request" to """{"error":{"message":"Unsupported parameter: reasoning_effort"}}"""
                        } else {
                            "200 OK" to """{"model":"local-llm","choices":[{"message":{"content":"Фоллбэк OpenAI сработал"}}],"usage":{"prompt_tokens":8,"completion_tokens":4,"total_tokens":12}}"""
                        }
                        writeHttpResponse(sock.getOutputStream(), status, respJson)
                    }
                } catch (_: Exception) {}
            }
        }

        val oaiRes = MultiProviderAiClient.generateContent(
            provider = AiProvider.CUSTOM_OPENAI,
            apiKeyChars = "sk-local-test-key".toCharArray(),
            modelId = "local-llm",
            systemPrompt = "sys",
            userPrompt = "ping",
            endpointOrAccountId = "http://127.0.0.1:$oPort/v1",
            reasoningLevel = ReasoningLevel.HIGH
        )
        oThread.join(2500)
        oServer.close()

        assertTrue("Expected OpenAI retry success: ${oaiRes.exceptionOrNull()}", oaiRes.isSuccess)
        assertEquals("Фоллбэк OpenAI сработал", oaiRes.getOrThrow().text)
        assertEquals(2, oaiBodies.size)
        assertEquals("high", oaiBodies[0].getString("reasoning_effort"))
        assertFalse(oaiBodies[1].has("reasoning_effort"))
    }

    @Test
    fun vaultGcf3EnvelopeParityMatchesForVisorAndPcbPathsWhenEnabled() {
        GhostCryptoVault.setupVaultPins(context, "1234".toCharArray(), null, null)
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())
        )
        ZverPrefs.setGcf3EnvelopeEnabled(context, true)

        val visorBytes = "VISOR_GCF3_PAYLOAD_12345".toByteArray()
        val pcbBytes = "PCB_LAB_GCF3_PAYLOAD_67890".toByteArray()

        val visorFile = GhostCryptoVault.writeDecryptedBytesToGcfCopy(
            context = context,
            plainBytes = visorBytes,
            prefix = GhostCryptoVault.MEDIA_PHOTO
        )
        val pcbFile = GhostCryptoVault.encryptBytesToVault(
            context = context,
            plainBytes = pcbBytes,
            prefix = GhostCryptoVault.MEDIA_PHOTO
        )

        assertTrue("Expected GCF3 header on Visor photo", GhostCryptoVault.isGcf3File(visorFile))
        assertTrue("Expected GCF3 header on PCB photo", GhostCryptoVault.isGcf3File(pcbFile))
        assertArrayEquals(visorBytes, GhostCryptoVault.decryptToRam(context, visorFile))
        assertArrayEquals(pcbBytes, GhostCryptoVault.decryptToRam(context, pcbFile))
    }

    @Test
    fun vikaSheetSettingsAndHudEnforceReasoningDropdownAnd48dpTouchTargets() {
        // 1. VikaAiSheet strip + Keys tab reasoning dropdowns
        composeRule.setContent {
            VikaAiSheet(
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vika_reasoning_dropdown_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_reasoning_option_high").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ReasoningLevel.HIGH, ByokManager.reasoningLevelFlow.value)

        composeRule.onNodeWithText("🔑 Ключи").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_keys_reasoning_dropdown_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vika_reasoning_option_low").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ReasoningLevel.LOW, ByokManager.reasoningLevelFlow.value)
    }

    @Test
    fun ghostSettingsAndCameraHudCardsHave48dpTouchTargetsAndReasoningSummary() {
        // GhostSettingsDialog AI_VIKA tab shows read-only reasoning summary + Open Vika AI CTA
        ByokManager.selectReasoningLevel(ApplicationProvider.getApplicationContext(), ReasoningLevel.MEDIUM)
        composeRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("🧠 Нейросеть (Вика)").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_ai_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_reasoning_dropdown_btn").assertDoesNotExist()
        composeRule.onNodeWithText(ReasoningLevel.MEDIUM.titleRu).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_open_vika_ai_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun sentinelAndVisorHudInteractiveTargetsMeet48dpMinimum() {
        composeRule.setContent {
            androidx.compose.foundation.layout.Column {
                SentinelControlCard(
                    armed = false,
                    config = SentinelEngine.SentinelConfig(),
                    motionScore = 12,
                    avgLuma = 90,
                    isNight = false,
                    stepLabel = "IDLE",
                    hasByokKey = true,
                    events = emptyList(),
                    onToggleArmed = {},
                    onCycleLinger = {},
                    onToggleKnock = {},
                    onToggleClaheNight = {},
                    onToggleTwoStageCrop = {},
                    onToggleAiTriage = {},
                    onClearEvents = {},
                    onStealthGuard = {}
                )
                CyberVisorControlCard(
                    activeMode = VisorMode.BIO_RPPG,
                    telemetry = VisorTelemetry(mode = VisorMode.BIO_RPPG, estimatedBpm = 72, signalQuality = 0.8f),
                    hasVisorFrame = true,
                    onSelectVisorMode = {},
                    onSavePulseMetrics = { _, _ -> },
                    onSaveVisorSnapshot = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sentinel_card_toggle_button").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("sentinel_arm_button").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("sentinel_linger_chip").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("visor_snapshot_button").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("visor_card_toggle_button").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("visor_mode_bio_rppg").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("visor_save_bpm_button").assertHeightIsAtLeast(48.dp)
    }

    private fun readHttpRequestBody(inp: java.io.InputStream): String {
        val headerBuf = ByteArrayOutputStream()
        var prev3 = 0
        var prev2 = 0
        var prev1 = 0
        while (true) {
            val b = inp.read()
            if (b == -1) break
            headerBuf.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }
        val headerText = headerBuf.toString(Charsets.US_ASCII.name())
        var contentLength = 0
        for (line in headerText.split("\r\n")) {
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            }
        }
        val bodyBuf = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        var rem = contentLength
        while (rem > 0) {
            val r = inp.read(buf, 0, minOf(rem, buf.size))
            if (r <= 0) break
            bodyBuf.write(buf, 0, r)
            rem -= r
        }
        return bodyBuf.toString(Charsets.UTF_8.name())
    }

    private fun writeHttpResponse(out: java.io.OutputStream, status: String, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: application/json\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }
}
