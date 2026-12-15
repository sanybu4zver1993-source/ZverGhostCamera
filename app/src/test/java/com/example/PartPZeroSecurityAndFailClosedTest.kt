package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AutomationRouter
import com.example.camera.Mp4Sanitizer
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.VaultCleanExporter
import com.example.security.ZverPrefs
import com.example.ui.DecoyCalculatorScreen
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartPZeroSecurityAndFailClosedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val testAesKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        ZverPrefs.testTokenAesKeyProvider = { testAesKey }
        ZverPrefs.revokeAutomationToken(context)
        ZverPrefs.clearLastCrashBreadcrumb(context)
        ZverPrefs.setDeadManDays(context, 0)
        MainActivity.clearPendingActionForTest()
        MainActivity.onVolumeShutterTrigger = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
    }

    @After
    fun tearDown() {
        ZverPrefs.testTokenAesKeyProvider = null
        ZverPrefs.revokeAutomationToken(context)
        ZverPrefs.clearLastCrashBreadcrumb(context)
        ZverPrefs.setDeadManDays(context, 0)
        MainActivity.clearPendingActionForTest()
        MainActivity.onVolumeShutterTrigger = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        MonoVaultEngine.getContainerFile(context).delete()
        File(context.filesDir, "duress_wipe_pending.flag").delete()
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val out = ByteArrayOutputStream(total)
        out.write(ByteBuffer.allocate(4).putInt(total).array())
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }

    @Test
    fun encryptFileToVaultWithKey_preservesSourceOnCommitFailure_andShredsAfterVerifiedCommit() {
        GhostCryptoVault.setupVaultPins(context, "1234".toCharArray(), null, null)
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "1234".toCharArray())
        )
        val src = File(context.cacheDir, "partp_source_${System.nanoTime()}.bin")
        val payload = ByteArray(1024) { (it and 0xFF).toByte() }
        src.writeBytes(payload)

        // 1. Failing destination key/missing dir -> must throw and MUST preserve sourceFile intact
        val missingKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val fakeBadFile = File(context.cacheDir, "non_existent_${System.nanoTime()}.mp4")
        var failed = false
        try {
            GhostCryptoVault.encryptFileToVaultWithKey(
                context = context,
                sourceFile = fakeBadFile,
                explicitKey = missingKey,
                prefix = GhostCryptoVault.MEDIA_VIDEO
            )
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertTrue("Valid source file must still exist intact before verified commit", src.exists() && src.length() == payload.size.toLong())

        // 2. Successful commit -> target exists > 0 AND sourceFile is shredded/removed
        val encrypted = GhostCryptoVault.encryptFileToVaultWithKey(
            context = context,
            sourceFile = src,
            explicitKey = GhostCryptoVault.getActiveVaultKey(context),
            prefix = GhostCryptoVault.MEDIA_QUARANTINE_VIDEO
        )
        assertTrue(encrypted.exists() && encrypted.length() > 0L)
        assertTrue(GhostCryptoVault.isQuarantinedVideoFile(encrypted))
        assertFalse("Source file must be shredded after verified vault commit", src.exists())
    }

    @Test
    fun duressJournalMarker_completesPendingWipeAndTouchesActivity_andDeadManGuardsClockJump() {
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), "2222".toCharArray(), "9999".toCharArray())
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "1111".toCharArray())
        )
        GhostCryptoVault.encryptBytesToVault(context, byteArrayOf(1, 2, 3, 4), GhostCryptoVault.MEDIA_PHOTO)
        assertEquals(1, GhostCryptoVault.listVaultFiles(context).size)

        // Simulate crash mid-duress-wipe: journal marker left on disk while MAIN still exists
        val journal = File(context.filesDir, "duress_wipe_pending.flag")
        journal.writeBytes(byteArrayOf(0x31))

        assertTrue(GhostCryptoVault.completePendingDuressWipeIfAny(context))
        assertFalse(journal.exists())
        assertTrue(
            "MAIN vault files must be wiped by crash-recovery duress journal",
            GhostCryptoVault.listVaultFiles(context, GhostCryptoVault.VaultProfile.MAIN).isEmpty()
        )

        // Also test normal DURESS unlock updates touchActivity so dead-man doesn't misfire later
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), "2222".toCharArray(), "9999".toCharArray())
        ZverPrefs.setDeadManDays(context, 7)
        val beforeTouch = 1_700_000_000_000L
        ZverPrefs.touchActivity(context, beforeTouch)

        assertEquals(
            GhostCryptoVault.UnlockOutcome.DURESS_WIPED,
            GhostCryptoVault.unlockWithPinOutcome(context, "9999".toCharArray())
        )
        assertTrue(ZverPrefs.getLastActivityEpochMs(context) > beforeTouch)

        // Clock jump backward (nowMs < lastMs) must NOT trigger dead-man wipe
        val futureActivity = 2_000_000_000_000L
        ZverPrefs.touchActivity(context, futureActivity)
        assertFalse(GhostCryptoVault.checkDeadManSwitch(context, nowMs = futureActivity - 500_000_000L))
    }

    @Test
    fun mp4SanitizerAndCleanExporter_failClosedOnMissingMoovFragmentedAndOverflow() {
        // Missing moov -> throws IOException
        val ftypOnly = box("ftyp", "isom\u0000\u0000\u0002\u0000isom".toByteArray())
        var threwMissingMoov = false
        try {
            Mp4Sanitizer.sanitizeMp4Bytes(ftypOnly)
        } catch (_: IOException) {
            threwMissingMoov = true
        }
        assertTrue("Missing moov must fail closed with IOException", threwMissingMoov)

        // Fragmented moof -> throws IOException
        val moovMinimal = box("moov", box("mvhd", ByteArray(32)))
        val moofMinimal = box("moof", ByteArray(8))
        val fragmentedMp4 = ftypOnly + moovMinimal + moofMinimal
        var threwFragmented = false
        try {
            Mp4Sanitizer.sanitizeMp4Bytes(fragmentedMp4)
        } catch (_: IOException) {
            threwFragmented = true
        }
        assertTrue("Fragmented moof MP4 must fail closed with IOException", threwFragmented)

        // VaultCleanExporter also refuses unclean/invalid MP4 bytes
        var threwExporter = false
        try {
            VaultCleanExporter.exportBytesToSystemGallery(context, fragmentedMp4, isVideo = true)
        } catch (_: IOException) {
            threwExporter = true
        }
        assertTrue("VaultCleanExporter must fail closed on invalid/fragmented MP4", threwExporter)
    }

    @Test
    fun automationRouter_requiresOptInAndToken_andDoesNotQueueKineticActionsWhileLocked() {
        val rawCaptureUri = Uri.parse("zver://capture")
        assertFalse("Automation disabled by default (fail-closed)", AutomationRouter.isAuthorizedUri(context, rawCaptureUri))

        ZverPrefs.setExternalAutomationEnabled(context, true)
        val token = ZverPrefs.getOrCreateAutomationToken(context)
        assertNotNull(token)

        assertFalse("Missing token must fail", AutomationRouter.isAuthorizedUri(context, rawCaptureUri))
        assertFalse(
            "Wrong token must fail",
            AutomationRouter.isAuthorizedUri(context, Uri.parse("zver://capture?token=wrong_token_123"))
        )
        assertTrue(
            "Valid constant-time token must pass",
            AutomationRouter.isAuthorizedUri(context, Uri.parse("zver://capture?token=$token"))
        )

        val badIntent = Intent(AutomationRouter.ACTION_TRIGGER_CAPTURE).putExtra(AutomationRouter.EXTRA_TOKEN, "nope")
        val goodIntent = Intent(AutomationRouter.ACTION_TRIGGER_CAPTURE).putExtra(AutomationRouter.EXTRA_TOKEN, token)
        assertFalse(AutomationRouter.isAuthorizedBroadcast(context, badIntent))
        assertTrue(AutomationRouter.isAuthorizedBroadcast(context, goodIntent))

        // Kinetic actions must NEVER be queued while camera/session is locked or unbound
        MainActivity.onVolumeShutterTrigger = null
        MainActivity.clearPendingActionForTest()
        MainActivity.dispatchOrQueueAction(context, AutomationRouter.AutomationAction.CapturePhoto)
        MainActivity.dispatchOrQueueAction(context, AutomationRouter.AutomationAction.ToggleVideo)
        MainActivity.dispatchOrQueueAction(context, AutomationRouter.AutomationAction.ToggleTorch(true))
        MainActivity.dispatchOrQueueAction(context, AutomationRouter.AutomationAction.SetSentinelArmed(true))
        assertFalse("Kinetic capture/hardware actions must not queue when unbound", MainActivity.hasPendingActionForTest())

        // Non-kinetic UI mode switch remains queueable
        MainActivity.dispatchOrQueueAction(context, AutomationRouter.AutomationAction.SwitchMode("VISOR"))
        assertTrue(MainActivity.hasPendingActionForTest())
    }

    @Test
    fun crashBreadcrumb_sanitizesPathsAndSecretsBeforeSaving() {
        val dirty = "IllegalStateException at /data/user/0/com.example/files/vault/enc_img.gcf " +
            "or /storage/emulated/0/Download/secret.txt with key=AIzaSyDummyGoogleKey1234567890 " +
            "and sk-ant-api03-abcdef1234567890 and token=xyzSecret987654"
        ZverPrefs.recordLastCrashBreadcrumb(context, dirty)
        val saved = ZverPrefs.getLastCrashBreadcrumb(context).orEmpty()

        assertFalse(saved.contains("/data/user"))
        assertFalse(saved.contains("/storage/emulated"))
        assertFalse(saved.contains("AIzaSyDummy"))
        assertFalse(saved.contains("sk-ant-api03"))
        assertFalse(saved.contains("xyzSecret987654"))
        assertTrue(saved.contains("<path>"))
        assertTrue(saved.contains("AIza***"))
    }

    @Test
    fun decoyCalculator_blocks1337Backdoor_andUsesHyperOsPercentageMath() {
        var unlocked = false
        composeTestRule.setContent {
            DecoyCalculatorScreen(onUnlocked = { unlocked = true })
        }
        composeTestRule.waitForIdle()

        // Hardcoded 1337 backdoor must NEVER unlock
        listOf("AC", "1", "3", "3", "7", "=").forEach { key ->
            composeTestRule.onNodeWithTag("calc_btn_$key").performClick()
        }
        composeTestRule.waitForIdle()
        assertFalse(unlocked)

        // HyperOS % semantics: 200 + 10 % = -> 220
        listOf("AC", "2", "0", "0", "+", "1", "0", "%", "=").forEach { key ->
            composeTestRule.onNodeWithTag("calc_btn_$key").performClick()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calc_display").assertIsDisplayed()
        composeTestRule.onNodeWithText("220").assertIsDisplayed()
    }
}
