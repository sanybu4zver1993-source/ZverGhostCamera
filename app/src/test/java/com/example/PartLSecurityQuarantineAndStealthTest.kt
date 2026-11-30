package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.ByokManager
import com.example.camera.ExifStripper
import com.example.camera.Mp4Sanitizer
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.StorageBudget
import com.example.sandbox.MediaQuarantineContract
import com.example.sandbox.MediaQuarantineCoordinator
import com.example.sandbox.MediaQuarantineService
import com.example.security.OpsecSurfaceScanner
import com.example.security.ScreenStealthGuard
import com.example.security.SecureClipboard
import com.example.security.SelfTestEngine
import com.example.security.ZverPrefs
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultDialog
import com.example.ui.SelfTestDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartLSecurityQuarantineAndStealthTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        try {
            val startupProvider = androidx.startup.InitializationProvider()
            val startupInfo = android.content.pm.ProviderInfo().apply {
                authority = "${context.packageName}.androidx-startup"
                packageName = context.packageName
            }
            startupProvider.attachInfo(context, startupInfo)

            val mlKitProvider = com.google.mlkit.common.internal.MlKitInitProvider()
            val mlKitInfo = android.content.pm.ProviderInfo().apply {
                authority = "${context.packageName}.mlkitinitprovider"
                packageName = context.packageName
            }
            mlKitProvider.attachInfo(context, mlKitInfo)
        } catch (_: Throwable) {}
        StorageBudget.availableBytesProviderOverride = { 4L * 1024L * 1024L * 1024L }
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        MonoVaultEngine.getContainerFile(context).delete()
        ZverPrefs.clearOpsecBaseline(context)
        ZverPrefs.setScreenRecBlockEnabled(context, false)
        ZverPrefs.setScreenPanicMode(context, ScreenStealthGuard.ScreenPanicMode.STEALTH_LOCK_VAULT)
        ScreenStealthGuard.resetForTest()
        MediaQuarantineCoordinator.testBinderOverride = null
        Settings.Global.putInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0)
        Settings.Global.putInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)

        val keyMap = mutableMapOf<String, javax.crypto.SecretKey>()
        MonoVaultEngine.testAesKeyProvider = { alias ->
            keyMap.getOrPut(alias) {
                KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
            }
        }
        MonoVaultEngine.testSigningKeyPair = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
    }

    @After
    fun tearDown() {
        MediaQuarantineCoordinator.testBinderOverride = null
        StorageBudget.availableBytesProviderOverride = null
        ScreenStealthGuard.resetForTest()
        MonoVaultEngine.testAesKeyProvider = null
        MonoVaultEngine.testSigningKeyPair = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        MonoVaultEngine.getContainerFile(context).delete()
    }

    @Test
    fun eolShield_evaluatesFreshStale180dEol365dOldSdkAndTestKeys() {
        val nowMs = 1_796_000_000_000L // ~late 2026
        val fresh = OpsecSurfaceScanner.evaluateEolShield(
            apiLevel = 35,
            androidRelease = "15",
            securityPatch = "2026-10-01",
            buildTags = "release-keys",
            nowMs = nowMs
        )
        assertFalse(fresh.isPatchStaleOver180d)
        assertFalse(fresh.isEolOrOver365d)
        assertFalse(fresh.isTestKeysBuild)
        assertTrue(fresh.summaryRu.contains("АКТУАЛЬНО"))

        val stale200 = OpsecSurfaceScanner.evaluateEolShield(
            apiLevel = 35,
            androidRelease = "15",
            securityPatch = "2026-04-01",
            buildTags = "release-keys",
            nowMs = nowMs
        )
        assertTrue(stale200.patchAgeDays > 180)
        assertTrue(stale200.isPatchStaleOver180d)
        assertFalse(stale200.isEolOrOver365d)
        assertTrue(stale200.summaryRu.contains("УСТАР. ПАТЧ"))

        val eol400 = OpsecSurfaceScanner.evaluateEolShield(
            apiLevel = 35,
            androidRelease = "15",
            securityPatch = "2025-09-01",
            buildTags = "release-keys",
            nowMs = nowMs
        )
        assertTrue(eol400.patchAgeDays > 365)
        assertTrue(eol400.isPatchStaleOver180d)
        assertTrue(eol400.isEolOrOver365d)
        assertTrue(eol400.summaryRu.contains("РИСК EOL"))

        val oldSdk = OpsecSurfaceScanner.evaluateEolShield(
            apiLevel = 31,
            androidRelease = "12",
            securityPatch = "2026-11-01",
            buildTags = "test-keys",
            nowMs = nowMs
        )
        assertTrue(oldSdk.isEolOrOver365d)
        assertTrue(oldSdk.isTestKeysBuild)
    }

    @Test
    fun opsecSurfaceScanner_tracksWebViewShizukuAndDetectsBaselineDrift() {
        val initial = OpsecSurfaceScanner.scanSurface(context)
        assertTrue(initial.webViewHygiene.zverEmbedsZeroWebViews)
        assertFalse(initial.shizukuAudit.zverRequestsShizukuPerm)
        assertFalse(initial.driftReport.hasBaseline)

        val savedDrift = OpsecSurfaceScanner.saveOpsecBaseline(context)
        assertTrue(savedDrift.hasBaseline)
        assertFalse(savedDrift.hasDrift)

        // Introduce dangerous OPSEC drift: enable ADB & DevOptions
        Settings.Global.putInt(context.contentResolver, Settings.Global.ADB_ENABLED, 1)
        Settings.Global.putInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)

        val afterDrift = OpsecSurfaceScanner.scanSurface(context)
        assertTrue(afterDrift.driftReport.hasBaseline)
        assertTrue(afterDrift.driftReport.hasDrift)
        assertTrue(afterDrift.driftReport.hasHighRiskDrift)
        val keys = afterDrift.driftReport.driftItems.map { it.key }
        assertTrue(keys.contains("adb"))
        assertTrue(keys.contains("dev_options"))

        val diag = SelfTestEngine.runFullDiagnostics(context)
        val diagMap = diag.items.associateBy { it.id }
        assertNotNull(diagMap["eol_webview_shizuku"])
        assertEquals(SelfTestEngine.CheckStatus.FAIL, diagMap["opsec_drift"]?.status)
        assertNotNull(diagMap["sandbox_media"])
    }

    @Test
    fun sandboxMedia_manifestIsIsolatedAndNonExported_andBinderStripsJpegPngWebpMp4() {
        val manifest = MediaQuarantineCoordinator.verifyIsolatedManifestDeclaration(context)
        assertTrue(manifest.declaredInManifest)
        assertTrue(manifest.isNonExported)
        assertTrue(manifest.isIsolatedProcessFlagSet)
        assertTrue(manifest.processName.endsWith(":sandbox_media"))
        assertTrue(manifest.isStrictlyIsolated)

        val serviceController = Robolectric.buildService(MediaQuarantineService::class.java).create()
        val binder = serviceController.get().onBind(Intent(context, MediaQuarantineService::class.java))
        MediaQuarantineCoordinator.testBinderOverride = binder

        try {
            // 1. Dirty JPEG through live Binder IPC + Layer 2 admission into GhostCryptoVault
            val dirtyJpeg = MediaQuarantineCoordinator.buildSyntheticDirtyJpegProbe()
            val (cleanJpeg, jpegVerdict) = MediaQuarantineCoordinator.quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = dirtyJpeg,
                mimeHint = "image/jpeg",
                moveMoovToFront = false
            )
            assertTrue(jpegVerdict.accepted)
            assertEquals("JPEG", jpegVerdict.formatDetected)
            assertTrue(jpegVerdict.metadataBytesStripped > 20)
            assertEquals(0, ExifStripper.auditBytes(cleanJpeg).metadataBytes)

            GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), null, null)
            GhostCryptoVault.unlockWithPinOutcome(context, "1111".toCharArray())

            val admitted = MediaQuarantineCoordinator.admitCleanMediaToVault(
                context = context,
                cleanBytes = cleanJpeg,
                verdict = jpegVerdict,
                targetProfile = GhostCryptoVault.VaultProfile.MAIN
            )
            assertTrue("Admission note: ${admitted.layer2NoteRu}", admitted.admitted)
            assertNotNull(admitted.vaultFileName)
            assertEquals(1, GhostCryptoVault.listVaultFiles(context, GhostCryptoVault.VaultProfile.MAIN).size)

            // 2. Dirty PNG (eXIf + tEXt chunks injected)
            val dirtyPng = buildSyntheticDirtyPng()
            val (cleanPng, pngVerdict) = MediaQuarantineCoordinator.quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = dirtyPng,
                mimeHint = "image/png"
            )
            assertTrue(pngVerdict.accepted)
            assertEquals("PNG", pngVerdict.formatDetected)
            assertTrue(pngVerdict.metadataBytesStripped > 20)
            assertFalse(String(cleanPng, Charsets.ISO_8859_1).contains("tEXt"))
            assertFalse(String(cleanPng, Charsets.ISO_8859_1).contains("eXIf"))

            // 3. Dirty WebP (VP8L + EXIF + XMP chunks injected)
            val dirtyWebp = buildSyntheticDirtyWebp()
            val (cleanWebp, webpVerdict) = MediaQuarantineCoordinator.quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = dirtyWebp,
                mimeHint = "image/webp"
            )
            assertTrue("WebP rejected: ${webpVerdict.threatReason}", webpVerdict.accepted)
            assertEquals("WEBP", webpVerdict.formatDetected)
            assertTrue(webpVerdict.metadataBytesStripped > 12)
            assertEquals(0, ExifStripper.auditBytes(cleanWebp).metadataBytes)

            // 4. Dirty MP4 (mdat before moov + udta) -> stripped + Faststart
            val dirtyMp4 = buildSyntheticDirtyMp4()
            val (cleanMp4, mp4Verdict) = MediaQuarantineCoordinator.quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = dirtyMp4,
                mimeHint = "video/mp4",
                moveMoovToFront = true
            )
            assertTrue(mp4Verdict.accepted)
            assertEquals("MP4", mp4Verdict.formatDetected)
            assertTrue(mp4Verdict.faststartApplied)
            assertTrue(Mp4Sanitizer.isMoovBeforeMdat(cleanMp4))
            assertEquals(0, Mp4Sanitizer.auditMp4(cleanMp4).metadataBytes)

            // 5. Fail-closed checks: garbage bytes & PNG pixel-bomb
            val (_, junkVerdict) = MediaQuarantineCoordinator.quarantineBytesThroughSandbox(
                context = context,
                untrustedBytes = "NOT_A_MEDIA_PAYLOAD_EXECUTABLE".toByteArray(),
                mimeHint = "application/octet-stream"
            )
            assertFalse(junkVerdict.accepted)
            assertNotNull(junkVerdict.threatReason)

            val bombPng = buildPngPixelBomb(width = 25_000, height = 25_000)
            val (_, bombVerdict) = MediaQuarantineService.sanitizeUntrustedBytes(bombPng)
            assertFalse(bombVerdict.accepted)
            assertTrue(bombVerdict.threatReason?.contains("Анти-бомба") == true)
        } finally {
            serviceController.destroy()
        }
    }

    @Test
    fun screenStealthGuard_handlesModesSafelyAndPreservesDiskVaultFiles() {
        GhostCryptoVault.setupVaultPins(context, "2222".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray())
        val savedFile = GhostCryptoVault.encryptBytesToVault(context, ByteArray(128) { 7 }, GhostCryptoVault.MEDIA_PHOTO)
        GhostCryptoVault.addRamShot(ByteArray(64) { 3 }, isVideo = false)
        SecureClipboard.copySensitive(context, "secret", "TOP_SECRET_VALUE")
        assertTrue(SecureClipboard.isCurrentlyOwnedByZver(context))

        // When disarmed (screenRecBlock=false and outside vault), capture must be ignored
        val ignored = ScreenStealthGuard.handleScreenshotCapture(
            context = context,
            vaultForceSecure = false
        )
        assertFalse(ignored.triggered)
        assertTrue(GhostCryptoVault.hasUnlockedPinSession())
        assertEquals(1, GhostCryptoVault.listRamShots().size)

        // Armed inside Vault + BLACKOUT_ONLY keeps vault session unlocked
        var blackoutCount = 0
        ZverPrefs.setScreenPanicMode(context, ScreenStealthGuard.ScreenPanicMode.BLACKOUT_ONLY)
        val blackoutRes = ScreenStealthGuard.handleScreenshotCapture(
            context = context,
            vaultForceSecure = true,
            onStealthBlackout = { blackoutCount++ }
        )
        assertTrue(blackoutRes.triggered)
        assertEquals(1, blackoutCount)
        assertFalse(blackoutRes.sessionLocked)
        assertTrue(GhostCryptoVault.hasUnlockedPinSession())

        // STEALTH_LOCK_VAULT locks session, clears clipboard ownership, preserves RAM & disk .gcf
        ZverPrefs.setScreenPanicMode(context, ScreenStealthGuard.ScreenPanicMode.STEALTH_LOCK_VAULT)
        var lockCount = 0
        val lockRes = ScreenStealthGuard.handleScreenshotCapture(
            context = context,
            vaultForceSecure = true,
            onStealthBlackout = { blackoutCount++ },
            onLockToCamouflage = { lockCount++ }
        )
        assertTrue(lockRes.triggered)
        assertTrue(lockRes.sessionLocked)
        assertEquals(0, lockRes.ramShotsCleared)
        assertFalse(GhostCryptoVault.hasUnlockedPinSession())
        assertFalse(SecureClipboard.isCurrentlyOwnedByZver(context))
        assertEquals(1, GhostCryptoVault.listRamShots().size)
        assertTrue(savedFile.exists())

        // Re-unlock & test PANIC_RAM_SHRED clears RAM shots on recording start, STILL preserves disk .gcf
        GhostCryptoVault.unlockWithPinOutcome(context, "2222".toCharArray())
        ZverPrefs.setScreenPanicMode(context, ScreenStealthGuard.ScreenPanicMode.PANIC_RAM_SHRED)
        ZverPrefs.setScreenRecBlockEnabled(context, true)
        val recStart = ScreenStealthGuard.handleScreenRecordingState(
            context = context,
            isRecordingVisible = true,
            vaultForceSecure = false,
            onStealthBlackout = { blackoutCount++ },
            onLockToCamouflage = { lockCount++ }
        )
        assertTrue(recStart.triggered)
        assertTrue(recStart.sessionLocked)
        assertEquals(1, recStart.ramShotsCleared)
        assertEquals(0, GhostCryptoVault.listRamShots().size)
        assertTrue(savedFile.exists())

        val status = ScreenStealthGuard.getStatus(context)
        assertTrue(status.activeRecordingDetected)
        assertTrue(status.captureDetectionCount >= 2)
        assertTrue(status.recordingDetectionCount >= 1)

        val recStop = ScreenStealthGuard.handleScreenRecordingState(
            context = context,
            isRecordingVisible = false,
            vaultForceSecure = false
        )
        assertFalse(recStop.triggered)
        assertFalse(ScreenStealthGuard.getStatus(context).activeRecordingDetected)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun partLUi_settingsDialog_rendersPanicModes48dpAndHygieneBadge() {
        composeTestRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen_panic_mode_row").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_panic_mode_panic_ram_shred")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ScreenStealthGuard.ScreenPanicMode.PANIC_RAM_SHRED, ZverPrefs.getScreenPanicMode(context))
        composeTestRule.onNodeWithTag("settings_hygiene_badge").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun partLUi_selfTestDialog_rendersBaselineAndQuarantineProbe48dpButtons() {
        composeTestRule.setContent {
            SelfTestDialog(
                boundUseCasesSummary = "Preview+ImageCapture",
                eglRecordableOk = true,
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("selftest_save_opsec_baseline_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("selftest_probe_quarantine_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp")
    fun partLUi_vaultDialog_rendersQuarantineImportButton48dp() {
        GhostCryptoVault.setupVaultPins(context, "3333".toCharArray(), null, null)
        GhostCryptoVault.unlockWithPinOutcome(context, "3333".toCharArray())
        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vault_quarantine_import_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    private fun buildSyntheticDirtyPng(): ByteArray {
        val bmp = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF11AAFF.toInt())
        val baseOut = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baseOut)
        bmp.recycle()
        val png = baseOut.toByteArray()

        val textData = "Author\u0000Redmi13C-Leak-Tag".toByteArray(Charsets.US_ASCII)
        val exifData = "Exif\u0000\u0000GPS_LAT_LON".toByteArray(Charsets.US_ASCII)
        val iendPos = png.size - 12
        val out = ByteArrayOutputStream(png.size + 64)
        out.write(png, 0, iendPos)
        writePngChunk(out, "tEXt", textData)
        writePngChunk(out, "eXIf", exifData)
        out.write(png, iendPos, 12)
        return out.toByteArray()
    }

    private fun buildPngPixelBomb(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(width)
            putInt(height)
            put(8.toByte())
            put(6.toByte())
            put(0.toByte())
            put(0.toByte())
            put(0.toByte())
        }.array()
        writePngChunk(out, "IHDR", ihdr)
        writePngChunk(out, "IDAT", byteArrayOf(1, 2, 3, 4))
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, payload: ByteArray) {
        val len = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size).array()
        out.write(len)
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(payload)
        out.write(byteArrayOf(0, 0, 0, 0))
    }

    private fun buildSyntheticDirtyWebp(): ByteArray {
        val vp8lPayload = ByteArray(12).apply {
            this[0] = 0x2F.toByte() // VP8L signature
            val wMinus1 = 11
            val hMinus1 = 11
            val bits = (wMinus1 and 0x3FFF) or ((hMinus1 and 0x3FFF) shl 14)
            this[1] = (bits and 0xFF).toByte()
            this[2] = ((bits ushr 8) and 0xFF).toByte()
            this[3] = ((bits ushr 16) and 0xFF).toByte()
            this[4] = ((bits ushr 24) and 0xFF).toByte()
        }
        val exifPayload = "Exif\u0000\u0000SecretSerial".toByteArray(Charsets.US_ASCII)
        val xmpPayload = "<x:xmpmeta>Redmi13C</x:xmpmeta>".toByteArray(Charsets.US_ASCII)

        val out = ByteArrayOutputStream(128)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(ByteArray(4)) // patched below
        out.write("WEBP".toByteArray(Charsets.US_ASCII))

        fun writeChunk(fourCC: String, data: ByteArray) {
            out.write(fourCC.toByteArray(Charsets.US_ASCII))
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array())
            out.write(data)
            if ((data.size and 1) != 0) out.write(0)
        }

        writeChunk("VP8L", vp8lPayload)
        writeChunk("EXIF", exifPayload)
        writeChunk("XMP ", xmpPayload)

        val result = out.toByteArray()
        ByteBuffer.wrap(result, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(result.size - 8)
        return result
    }

    private fun buildSyntheticDirtyMp4(): ByteArray {
        val ftyp = box("ftyp", "isom\u0000\u0000\u0002\u0000isommp41".toByteArray(Charsets.US_ASCII))
        val mdatPayload = ByteArray(48) { (it + 1).toByte() }
        val mdat = box("mdat", mdatPayload)
        val stcoOffset = (ftyp.size + 8).toInt()
        val stco = fullBox("stco", ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(1).putInt(stcoOffset).array())
        val stbl = box("stbl", stco)
        val minf = box("minf", stbl)
        val mdia = box("mdia", minf)
        val trak = box("trak", mdia)
        val mvhd = fullBox("mvhd", ByteArray(20) { 0x11 })
        val udta = box("udta", "Redmi13C-GPS-TAG".toByteArray(Charsets.US_ASCII))
        val moov = box("moov", mvhd + trak + udta)
        return ftyp + mdat + moov
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        return ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(total)
            put(type.toByteArray(Charsets.US_ASCII))
            put(payload)
        }.array()
    }

    private fun fullBox(type: String, body: ByteArray): ByteArray {
        val fullPayload = ByteArray(4 + body.size)
        System.arraycopy(body, 0, fullPayload, 4, body.size)
        return box(type, fullPayload)
    }
}
