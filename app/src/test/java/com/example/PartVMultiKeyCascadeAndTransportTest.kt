package com.example

import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AiProtocol
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ApiKeyEntry
import com.example.assist.ByokManager
import com.example.assist.CascadeConfig
import com.example.assist.GeminiByokClient
import com.example.assist.LlmFailureException
import com.example.assist.MultiProviderAiClient
import com.example.assist.ReasoningLevel
import com.example.assist.StrictProxyDns
import com.example.assist.TransportRoutePolicy
import com.example.assist.TransportShieldGuard
import com.example.assist.VisionSupport
import com.example.ui.ModelTriangleDropdown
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
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartVMultiKeyCascadeAndTransportTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ByokManager.testKeyPoolStoreOverride = mutableMapOf()
        TransportShieldGuard.testVpnActiveOverride = null
        TransportShieldGuard.testSocksProbeOverride = null
        GeminiByokClient.testBaseUrlOverride = null
        ByokManager.clearSessionMemory()
        context.getSharedPreferences("byok_encrypted_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ByokManager.syncFromPrefs(context)
    }

    @After
    fun tearDown() {
        ByokManager.testKeyPoolStoreOverride = null
        TransportShieldGuard.testVpnActiveOverride = null
        TransportShieldGuard.testSocksProbeOverride = null
        GeminiByokClient.testBaseUrlOverride = null
        ByokManager.clearSessionMemory()
    }

    @Test
    fun cohereProviderVisionSupportAndHostBindingAreEnforced() {
        val cohere = AiProvider.COHERE
        assertEquals("cohere", cohere.id)
        assertEquals(AiProtocol.OPENAI_COMPATIBLE, cohere.protocol)
        assertEquals("https://api.cohere.ai/compatibility/v1", cohere.defaultBaseUrl)
        assertTrue(AiProviderCatalog.curatedModelsFor(cohere).isNotEmpty())

        assertEquals(VisionSupport.YES, AiProviderCatalog.inferVisionSupport(cohere, "command-a-vision-07-2025"))
        assertEquals(VisionSupport.NO, AiProviderCatalog.inferVisionSupport(cohere, "command-a-03-2025"))
        assertEquals(VisionSupport.YES, AiProviderCatalog.inferVisionSupport(AiProvider.GROQ, "meta-llama/llama-4-scout-17b-16e-instruct"))
        assertEquals(VisionSupport.NO, AiProviderCatalog.inferVisionSupport(AiProvider.GROQ, "llama-3.3-70b-versatile"))
        assertEquals(VisionSupport.UNKNOWN, AiProviderCatalog.inferVisionSupport(AiProvider.CUSTOM_OPENAI, "my-secret-local-llm"))

        // Strict host/origin key binding
        assertTrue(AiProviderCatalog.validateBaseUrlForProvider(AiProvider.GROQ, "https://evil.example.com/v1").isFailure)
        assertTrue(AiProviderCatalog.validateBaseUrlForProvider(AiProvider.COHERE, "https://api.cohere.ai/compatibility/v1").isSuccess)
        assertTrue(AiProviderCatalog.validateBaseUrlForProvider(AiProvider.COHERE, "https://evil.example.com/v1").isFailure)
        assertTrue(AiProviderCatalog.validateBaseUrlForProvider(AiProvider.CUSTOM_OPENAI, "http://127.0.0.1:8080/v1").isSuccess)
    }

    @Test
    fun keyPoolJsonRoundTripLegacyMigrationAndSecretRedactionWork() {
        // Legacy plaintext key parses transparently as 1-key pool
        val legacy = ByokManager.parseKeyPoolPayload("cohere_secret_token_987654321")
        assertEquals(1, legacy.size)
        assertEquals("legacy", legacy[0].id)
        assertEquals("cohere_secret_token_987654321", legacy[0].secret)

        // V2 multi-key pool round trip preserves per-key endpointOverride & routePolicy
        val pool = listOf(
            ApiKeyEntry(
                id = "k1",
                label = "Cloudflare Main",
                secret = "cf_secret_alpha_11112222",
                endpointOverride = "abcdef0123456789abcdef0123456789",
                routePolicy = TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED,
                cooldownUntilMs = 123456L,
                lastHttpCode = 429,
                lastErrorSummary = "limit",
                enabled = true
            ),
            ApiKeyEntry(
                id = "k2",
                label = "Cloudflare Backup",
                secret = "cf_secret_beta_33334444",
                endpointOverride = "11112222333344445555666677778888",
                routePolicy = TransportRoutePolicy.VPN_OR_TOR_ONLY,
                enabled = false
            )
        )
        val json = ByokManager.serializeKeyPool(pool)
        val parsed = ByokManager.parseKeyPoolPayload(json)
        assertEquals(2, parsed.size)
        assertEquals("Cloudflare Main", parsed[0].label)
        assertEquals(TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED, parsed[0].routePolicy)
        assertEquals("abcdef0123456789abcdef0123456789", parsed[0].endpointOverride)
        assertEquals(TransportRoutePolicy.VPN_OR_TOR_ONLY, parsed[1].routePolicy)
        assertFalse(parsed[1].enabled)

        // Prefixless Cohere/custom secret registered in pool is masked in sanitizeForLog
        val rawCohereKey = "CoherePlainSecretZZ99887766"
        ByokManager.addKeyToPool(context, AiProvider.COHERE, "Cohere #1", rawCohereKey.toCharArray())
        val cleaned = ByokManager.sanitizeForLog("Failed auth with token $rawCohereKey on gateway")
        assertFalse("Secret leaked into sanitized log: $cleaned", cleaned.contains(rawCohereKey))
        assertTrue(cleaned.contains("REDACTED"))
    }

    @Test
    fun typedHttpFailureDiagnosesGroqHtml403Json403AndRetryAfter429() {
        val html403 = TransportShieldGuard.buildHttpFailure(
            provider = AiProvider.GROQ,
            keyLabel = "Groq #1",
            httpCode = 403,
            body = "<!DOCTYPE html><html><head><title>Attention Required! | Cloudflare</title></head></html>",
            contentType = "text/html; charset=UTF-8",
            cfRay = "8a1b2c3d4e-WAW",
            secretKey = "gsk_secret_123456789"
        )
        assertTrue(html403.isAuthOrForbidden)
        assertEquals("8a1b2c3d4e-WAW", html403.cfRay)
        assertTrue(html403.messageRu.contains("HTML-блок"))
        assertTrue(html403.messageRu.contains("cf-ray=8a1b2c3d4e-WAW"))

        val json403 = TransportShieldGuard.buildHttpFailure(
            provider = AiProvider.GROQ,
            keyLabel = "Groq #2",
            httpCode = 403,
            body = """{"error":{"message":"Access denied for project","type":"permissions_error","code":"model_not_allowed"}}""",
            contentType = "application/json",
            requestId = "req_xyz_99"
        )
        assertEquals("permissions_error", json403.errorType)
        assertEquals("model_not_allowed", json403.errorCode)
        assertEquals("req_xyz_99", json403.requestId)

        val rate429 = TransportShieldGuard.buildHttpFailure(
            provider = AiProvider.COHERE,
            keyLabel = "Cohere #1",
            httpCode = 429,
            body = """{"error":{"message":"Rate limit reached"}}""",
            retryAfterHeader = "42"
        )
        assertTrue(rate429.isRateLimit)
        assertEquals(42_000L, rate429.retryAfterMs)
    }

    @Test
    fun transportShieldBlocksFailClosedAndStrictProxyDnsNeverLeaksRemoteHosts() = runBlocking {
        // StrictProxyDns rejects remote hostnames (prevents carrier DNS leak)
        var dnsThrew = false
        try {
            StrictProxyDns.lookup("api.groq.com")
        } catch (_: UnknownHostException) {
            dnsThrew = true
        }
        assertTrue("Expected StrictProxyDns to block remote DNS lookup", dnsThrew)
        assertEquals("127.0.0.1", StrictProxyDns.lookup("127.0.0.1").first().hostAddress)

        val directGlobal = ByokManager.ProxyTransportConfig(mode = ByokManager.TransportMode.DIRECT_TLS)

        // TOR_ONLY_FAIL_CLOSED blocks when Tor is down
        TransportShieldGuard.testVpnActiveOverride = true
        TransportShieldGuard.testSocksProbeOverride = {
            GeminiByokClient.ProxyProbeResult(false, false, 10L, "refused")
        }
        val torBlocked = TransportShieldGuard.evaluateShield(
            context = context,
            globalConfig = directGlobal,
            providerPolicy = TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED,
            keyPolicy = TransportRoutePolicy.INHERIT_GLOBAL,
            targetBaseUrl = "https://api.groq.com/openai/v1"
        )
        assertFalse("TOR_ONLY must block when SOCKS5 is unreachable", torBlocked.allowed)
        assertNotNull(torBlocked.blockReasonRu)

        // TOR_ONLY_FAIL_CLOSED allows when Tor handshake succeeds
        TransportShieldGuard.testSocksProbeOverride = {
            GeminiByokClient.ProxyProbeResult(true, true, 12L, "ok")
        }
        val torAllowed = TransportShieldGuard.evaluateShield(
            context = context,
            globalConfig = directGlobal,
            providerPolicy = TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED,
            keyPolicy = TransportRoutePolicy.INHERIT_GLOBAL,
            targetBaseUrl = "https://api.groq.com/openai/v1"
        )
        assertTrue(torAllowed.allowed)

        // VPN_OR_TOR_ONLY blocks when both VPN and Tor are down, allows when VPN is up
        TransportShieldGuard.testVpnActiveOverride = false
        TransportShieldGuard.testSocksProbeOverride = {
            GeminiByokClient.ProxyProbeResult(false, false, 10L, "down")
        }
        val vpnOrTorBlocked = TransportShieldGuard.evaluateShield(
            context = context,
            globalConfig = directGlobal,
            providerPolicy = TransportRoutePolicy.VPN_OR_TOR_ONLY,
            keyPolicy = TransportRoutePolicy.INHERIT_GLOBAL,
            targetBaseUrl = "https://api.cohere.ai/compatibility/v1"
        )
        assertFalse(vpnOrTorBlocked.allowed)

        TransportShieldGuard.testVpnActiveOverride = true
        val vpnOrTorOk = TransportShieldGuard.evaluateShield(
            context = context,
            globalConfig = directGlobal,
            providerPolicy = TransportRoutePolicy.VPN_OR_TOR_ONLY,
            keyPolicy = TransportRoutePolicy.INHERIT_GLOBAL,
            targetBaseUrl = "https://api.cohere.ai/compatibility/v1"
        )
        assertTrue(vpnOrTorOk.allowed)

        // Direct mode exposes honest carrier warning
        TransportShieldGuard.testVpnActiveOverride = false
        val directSnap = TransportShieldGuard.evaluateShield(
            context = context,
            globalConfig = directGlobal,
            providerPolicy = TransportRoutePolicy.DIRECT_ALLOWED,
            keyPolicy = TransportRoutePolicy.INHERIT_GLOBAL,
            targetBaseUrl = "https://api.cohere.ai/compatibility/v1"
        )
        assertTrue(directSnap.allowed)
        assertNotNull(directSnap.carrierRiskWarningRu)
    }

    @Test
    fun cascadeRotatesOn429HonorsCapAndBlocksUnoptedVisionFallback() = runBlocking {
        val hitCount = AtomicInteger(0)
        val server = ServerSocket(0)
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val sock = server.accept()
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                    var line = reader.readLine()
                    var contentLength = 0
                    var authHeader = ""
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("Content-Length:", ignoreCase = true)) {
                            contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                        if (line.startsWith("Authorization:", ignoreCase = true)) {
                            authHeader = line.substringAfter(":").trim()
                        }
                        line = reader.readLine()
                    }
                    if (contentLength > 0) {
                        val buf = CharArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val r = reader.read(buf, read, contentLength - read)
                            if (r <= 0) break
                            read += r
                        }
                    }
                    val n = hitCount.incrementAndGet()
                    val out = sock.getOutputStream()
                    if (authHeader.contains("key_rate_limited")) {
                        val body = """{"error":{"message":"Too many requests","type":"rate_limit_error"}}"""
                        val resp = "HTTP/1.1 429 Too Many Requests\r\nContent-Type: application/json\r\nRetry-After: 45\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        out.write(resp.toByteArray())
                    } else if (n <= 4 && authHeader.contains("key_always_429")) {
                        val body = """{"error":{"message":"Limit"}}"""
                        val resp = "HTTP/1.1 429 Too Many Requests\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        out.write(resp.toByteArray())
                    } else {
                        val body = """{"model":"test-model","choices":[{"message":{"content":"Успех через резервный ключ!"}}],"usage":{"prompt_tokens":5,"completion_tokens":7,"total_tokens":12}}"""
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                        out.write(resp.toByteArray())
                    }
                    out.flush()
                    sock.close()
                }
            } catch (_: Exception) {
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:$port/v1"
            ByokManager.saveKeyPool(
                context,
                AiProvider.CUSTOM_OPENAI,
                listOf(
                    ApiKeyEntry(id = "k1", label = "Ключ #1", secret = "key_rate_limited_1", endpointOverride = baseUrl),
                    ApiKeyEntry(id = "k2", label = "Ключ #2", secret = "key_ok_2", endpointOverride = baseUrl)
                )
            )
            val res = MultiProviderAiClient.generateWithCascade(
                context = context,
                primaryProvider = AiProvider.CUSTOM_OPENAI,
                primaryModelId = "test-model",
                systemPrompt = "sys",
                userPrompt = "hello",
                cascadeConfig = CascadeConfig(enabled = true, maxAttempts = 3)
            )
            val ok = res.getOrThrow()
            assertEquals("Ключ #2", ok.keyLabel)
            assertEquals(2, ok.attemptsUsed)
            assertEquals("Успех через резервный ключ!", ok.response.text)
            val k1After = ByokManager.getKeyPoolEntries(context, AiProvider.CUSTOM_OPENAI).first { it.id == "k1" }
            assertTrue("Expected key #1 to enter cooldown after 429", k1After.isInCooldown())

            // Verify 3-attempt hard cap even with 5 pooled keys
            hitCount.set(0)
            ByokManager.saveKeyPool(
                context,
                AiProvider.CUSTOM_OPENAI,
                (1..5).map { i ->
                    ApiKeyEntry(id = "cap$i", label = "Cap #$i", secret = "key_always_429_$i", endpointOverride = baseUrl)
                }
            )
            val cappedRes = MultiProviderAiClient.generateWithCascade(
                context = context,
                primaryProvider = AiProvider.CUSTOM_OPENAI,
                primaryModelId = "test-model",
                systemPrompt = "sys",
                userPrompt = "hello",
                cascadeConfig = CascadeConfig(enabled = true, maxAttempts = 3)
            )
            assertTrue(cappedRes.isFailure)
            assertEquals(3, hitCount.get())

            // Verify fail-closed TransportShield prevents bypassing a blocked route in cascade
            ByokManager.saveKeyPool(
                context,
                AiProvider.GROQ,
                listOf(ApiKeyEntry(id = "g1", label = "Groq Tor", secret = "gsk_123456789", routePolicy = TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED))
            )
            TransportShieldGuard.testSocksProbeOverride = {
                GeminiByokClient.ProxyProbeResult(false, false, 10L, "tor down")
            }
            val blockedRes = MultiProviderAiClient.generateWithCascade(
                context = context,
                primaryProvider = AiProvider.GROQ,
                primaryModelId = "llama-3.3-70b-versatile",
                systemPrompt = "sys",
                userPrompt = "hello",
                cascadeConfig = CascadeConfig(enabled = true, maxAttempts = 3, allowCrossProviderFallback = true)
            )
            val failure = (blockedRes.exceptionOrNull() as? LlmFailureException)?.failure
            assertNotNull(failure)
            assertTrue("Expected fail-closed transport block", failure!!.isTransportBlocked)
        } finally {
            server.close()
            serverThread.interrupt()
        }
    }

    @Test
    fun thinkingModelsRaiseAutoOutputBudgetTo2048() {
        val geminiCfg = GeminiByokClient.buildGenerationConfig(
            modelId = "gemini-2.5-flash",
            allowThinkingConfig = true,
            reasoningLevel = ReasoningLevel.AUTO
        )
        assertEquals(2048, geminiCfg.getInt("maxOutputTokens"))

        val openAiCfg = MultiProviderAiClient.buildOpenAiChatRequestJson(
            modelId = "deepseek/deepseek-r1",
            systemPrompt = "sys",
            userPrompt = "hi",
            reasoningLevel = ReasoningLevel.AUTO
        )
        assertEquals(2048, openAiCfg.getInt("max_tokens"))
    }

    @Test
    fun engineSheetManagesKeyPoolAndShieldCard() {
        TransportShieldGuard.testVpnActiveOverride = false
        TransportShieldGuard.testSocksProbeOverride = {
            GeminiByokClient.ProxyProbeResult(false, false, 5L, "down")
        }

        composeRule.setContent {
            VikaAiSheet(onDismiss = {})
        }

        composeRule.onNodeWithTag("vika_open_engine_sheet_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        composeRule.onNodeWithTag("vika_engine_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("vika_engine_shield_card").assertIsDisplayed()

        // Add key into pool via Engine sheet
        composeRule.onNodeWithTag("vika_pool_label_input").performScrollTo().performTextInput("Тест #1")
        composeRule.onNodeWithTag("vika_pool_secret_input").performScrollTo().performTextInput("sk_test_pool_key_9988")
        composeRule.onNodeWithTag("vika_pool_add_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(1, ByokManager.getKeyPoolEntries(context, ByokManager.getActiveProvider(context)).size)
        composeRule.onNodeWithTag("vika_pool_key_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vika_engine_sheet_close").performClick()
    }

    @Test
    fun modelDropdownShowsSearchOver10ItemsAndVisionBadge() {
        val manyModels = (1..14).map { i ->
            ByokManager.DiscoveredModel("model-$i-vision", "Model $i Vision", "test", 64_000, 4_096)
        }
        composeRule.setContent {
            ModelTriangleDropdown(
                activeProvider = AiProvider.OPENROUTER,
                selectedModel = manyModels.first().id,
                discoveredModels = manyModels,
                buttonTag = "test_model_btn",
                compact = false,
                onSelectModel = {}
            )
        }
        composeRule.onNodeWithTag("test_model_btn").performClick()
        composeRule.onNodeWithTag("vika_model_search_input").assertIsDisplayed()
        composeRule.onAllNodesWithText("Фото", substring = false).onFirst().assertExists()
    }
}
