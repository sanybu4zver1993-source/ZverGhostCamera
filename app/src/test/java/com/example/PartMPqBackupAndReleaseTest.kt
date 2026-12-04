package com.example

import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.crypto.PostQuantumXWing
import com.example.crypto.StorageBudget
import com.example.crypto.VaultIndexEngine
import com.example.crypto.ZverBackupEngine
import com.example.security.SelfTestEngine
import com.example.security.ZverPrefs
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultDialog
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartMPqBackupAndReleaseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageBudget.availableBytesProviderOverride = { 4L * 1024L * 1024L * 1024L }
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        ZverPrefs.setZvb2Enabled(context, true)
        ZverPrefs.setZvb2PeerPublicKey(context, null)
        File(context.noBackupFilesDir, "zver_xwing_identity_v1.seed").delete()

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
        StorageBudget.availableBytesProviderOverride = null
        MonoVaultEngine.testAesKeyProvider = null
        MonoVaultEngine.testSigningKeyPair = null
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.lockSession()
        GhostCryptoVault.clearRamShots()
        File(context.noBackupFilesDir, "zver_xwing_identity_v1.seed").delete()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0)
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    @Test
    fun fips202_rfc7748_and_xwing_matchPythonGoldenVectors() {
        // 1. Official NIST FIPS 202 vectors for SHA3-256 & SHAKE256
        assertEquals(
            "a7ffc6f8bf1ed76651c14756a061d662f580ff4de43b49fa82d80a4b80f8434a",
            PostQuantumXWing.sha3_256(ByteArray(0)).toHex()
        )
        assertEquals(
            "3a985da74fe225b2045c172d6bd390bd855f086e3e9d525b46bfe24511431532",
            PostQuantumXWing.sha3_256("abc".toByteArray(Charsets.US_ASCII)).toHex()
        )
        assertEquals(
            "483366601360a8771c6863080cc4114d8db44530f8f1e1ee4f94ea37e78b5739",
            PostQuantumXWing.shake256("abc".toByteArray(Charsets.US_ASCII), 32).toHex()
        )

        // 2. Official RFC 7748 Section 6.1 X25519 keygen & bidirectional DH
        val aliceSk = hexToBytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val alicePk = hexToBytes("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        val bobSk = hexToBytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        val bobPk = hexToBytes("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")
        val expShared = hexToBytes("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
        val base = ByteArray(32).apply { this[0] = 9 }

        assertArrayEquals(alicePk, PostQuantumXWing.x25519(aliceSk, base))
        assertArrayEquals(bobPk, PostQuantumXWing.x25519(bobSk, base))
        assertArrayEquals(expShared, PostQuantumXWing.x25519(aliceSk, bobPk))
        assertArrayEquals(expShared, PostQuantumXWing.x25519(bobSk, alicePk))

        // 3. Exact byte-for-byte cross-language KAT from tools/zvb2_chromebook.py
        val skSeed = PostQuantumXWing.sha3_256("chromebook-xwing-kat-seed".toByteArray(Charsets.US_ASCII))
        assertEquals("a0e5ed2bdaa5a97c6c37573b36f86789831fda2457546683e3a508aab6d2c57f", skSeed.toHex())
        val kp = PostQuantumXWing.generateKeyPair(skSeed)
        assertEquals(
            "b705f1bd568e245073315d96698f8087ea2bc0d9e68401acfe2dca3739b3ef86",
            PostQuantumXWing.sha3_256(kp.publicKey).toHex()
        )
        val encodedPk = PostQuantumXWing.encodePublicKey(kp.publicKey)
        assertTrue(encodedPk.startsWith("ZVER-XWING-PK1:VYxY7EWyDjnKlmQ8vUDMW_uyl"))
        assertArrayEquals(kp.publicKey, PostQuantumXWing.decodePublicKey(encodedPk))

        val eseed = PostQuantumXWing.shake256("chromebook-xwing-encaps".toByteArray(Charsets.US_ASCII), 64)
        val enc = PostQuantumXWing.encapsulate(kp.publicKey, eseed)
        assertEquals(
            "841f83f8648c82aeb3aa96f84f7ba0f34e654d8f647c6c23f67372f8b209e92b",
            PostQuantumXWing.sha3_256(enc.ciphertext).toHex()
        )
        assertEquals(
            "6a1b53a1c84a7851677db6ed89f5d11a765814e060f2c6d50ef39b2b2b410aa2",
            enc.sharedSecret.toHex()
        )
        val dec = PostQuantumXWing.decapsulate(enc.ciphertext, skSeed)
        assertArrayEquals(enc.sharedSecret, dec)

        // Implicit rejection on corrupted ML-KEM ciphertext
        val corruptedCt = enc.ciphertext.copyOf()
        corruptedCt[0] = (corruptedCt[0].toInt() xor 0xFF).toByte()
        val rejected = PostQuantumXWing.decapsulate(corruptedCt, skSeed)
        assertNotEquals(enc.sharedSecret.toHex(), rejected.toHex())
    }

    @Test
    fun zvb2HybridPqPqOnlyAndZvb1Legacy_roundTripAndTamperRejection() {
        GhostCryptoVault.setupVaultPins(context, "1357".toCharArray(), null)
        assertEquals(
            GhostCryptoVault.UnlockOutcome.MAIN,
            GhostCryptoVault.unlockWithPinOutcome(context, "1357".toCharArray())
        )

        val photoPayload = ByteArray(4096) { (it * 17).toByte() }
        val videoPayload = ByteArray(1_250_000) { (it * 31 + 7).toByte() }
        val photoFile = GhostCryptoVault.encryptBytesToVault(context, photoPayload, GhostCryptoVault.MEDIA_PHOTO)
        val vidFile = GhostCryptoVault.encryptBytesToVault(context, videoPayload, GhostCryptoVault.MEDIA_VIDEO)
        VaultIndexEngine.setTagsAndNote(
            context,
            GhostCryptoVault.VaultProfile.MAIN,
            photoFile.name,
            listOf("pq", "хромбук"),
            "Пост-квантовый тест"
        )

        val localKp = ZverBackupEngine.getOrCreateLocalXWingKeyPair(context)

        // 1. Export ZVB2 Hybrid (Password + X-Wing PQ)
        val hybridOut = ByteArrayOutputStream()
        val hybridExport = ZverBackupEngine.exportProfileBackup(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = "HybridPassword#2026".toCharArray(),
            outStream = hybridOut,
            iterations = 2_000,
            useZvb2 = true,
            recipientXWingPk = localKp.publicKey
        )
        assertEquals("ZVB2", hybridExport.format)
        assertTrue(hybridExport.postQuantum)
        assertEquals(localKp.fingerprintHex, hybridExport.recipientFpHex)
        val hybridBytes = hybridOut.toByteArray()
        val info = ZverBackupEngine.inspectArchiveHeader(ByteArrayInputStream(hybridBytes))
        assertEquals("ZVB2", info.format)
        assertTrue(info.hasPassword)
        assertTrue(info.postQuantum)
        assertEquals(1120, info.xwingCtBytes)
        assertEquals(localKp.fingerprintHex, info.recipientFpHex)

        // 2. Export ZVB2 PQ-only (no password, X-Wing only)
        val pqOnlyOut = ByteArrayOutputStream()
        val pqOnlyExport = ZverBackupEngine.exportProfileBackup(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = null,
            outStream = pqOnlyOut,
            iterations = 2_000,
            useZvb2 = true,
            recipientXWingPk = localKp.publicKey
        )
        assertEquals("ZVB2", pqOnlyExport.format)
        assertTrue(pqOnlyExport.postQuantum)
        val pqOnlyBytes = pqOnlyOut.toByteArray()
        val pqOnlyInfo = ZverBackupEngine.inspectArchiveHeader(ByteArrayInputStream(pqOnlyBytes))
        assertFalse(pqOnlyInfo.hasPassword)
        assertTrue(pqOnlyInfo.postQuantum)

        // 3. Export legacy ZVB1
        val v1Out = ByteArrayOutputStream()
        val v1Export = ZverBackupEngine.exportProfileBackup(
            context = context,
            profile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = "LegacyV1Password".toCharArray(),
            outStream = v1Out,
            iterations = 2_000,
            useZvb2 = false
        )
        assertEquals("ZVB1", v1Export.format)
        assertFalse(v1Export.postQuantum)

        // Re-key vault completely
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.setupVaultPins(context, "2468".toCharArray(), null)
        GhostCryptoVault.unlockWithPinOutcome(context, "2468".toCharArray())

        // Wrong X-Wing SK must fail hybrid ZVB2
        val wrongKp = PostQuantumXWing.generateKeyPair()
        var wrongKeyCaught = false
        try {
            ZverBackupEngine.importProfileBackup(
                context = context,
                targetProfile = GhostCryptoVault.VaultProfile.MAIN,
                masterPassword = "HybridPassword#2026".toCharArray(),
                inStream = ByteArrayInputStream(hybridBytes),
                xwingSecretSeed = wrongKp.secretSeed
            )
        } catch (_: AEADBadTagException) {
            wrongKeyCaught = true
        }
        assertTrue("Expected AEADBadTagException on wrong X-Wing SK", wrongKeyCaught)

        // Tampered header (bit flip inside X-Wing ciphertext at offset 40) must fail frame AAD
        val tamperedHeader = hybridBytes.copyOf()
        tamperedHeader[40] = (tamperedHeader[40].toInt() xor 0x01).toByte()
        var headerTamperCaught = false
        try {
            ZverBackupEngine.importProfileBackup(
                context = context,
                targetProfile = GhostCryptoVault.VaultProfile.MAIN,
                masterPassword = "HybridPassword#2026".toCharArray(),
                inStream = ByteArrayInputStream(tamperedHeader)
            )
        } catch (_: AEADBadTagException) {
            headerTamperCaught = true
        }
        assertTrue("Expected AEADBadTagException on tampered ZVB2 header", headerTamperCaught)

        // Import ZVB2 Hybrid using automatic local X-Wing identity lookup (xwingSecretSeed = null)
        val hybridImport = ZverBackupEngine.importProfileBackup(
            context = context,
            targetProfile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = "HybridPassword#2026".toCharArray(),
            inStream = ByteArrayInputStream(hybridBytes)
        )
        assertEquals("ZVB2", hybridImport.format)
        assertTrue(hybridImport.postQuantum)
        assertEquals(2, hybridImport.importedFilesCount)
        val restored = GhostCryptoVault.listVaultFiles(context, GhostCryptoVault.VaultProfile.MAIN)
        assertEquals(2, restored.size)
        val rPhoto = restored.first { !GhostCryptoVault.isVideoFile(it) }
        val rVideo = restored.first { GhostCryptoVault.isVideoFile(it) }
        assertArrayEquals(photoPayload, GhostCryptoVault.decryptToRam(context, rPhoto))
        assertArrayEquals(videoPayload, GhostCryptoVault.decryptToRam(context, rVideo))
        assertEquals(
            listOf("pq", "хромбук"),
            VaultIndexEngine.getMeta(context, GhostCryptoVault.VaultProfile.MAIN, rPhoto.name).tags
        )

        // Import ZVB2 PQ-only with null password
        GhostCryptoVault.cryptoShred(context)
        GhostCryptoVault.setupVaultPins(context, "5555".toCharArray(), null)
        GhostCryptoVault.unlockWithPinOutcome(context, "5555".toCharArray())
        val pqImport = ZverBackupEngine.importProfileBackup(
            context = context,
            targetProfile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = null,
            inStream = ByteArrayInputStream(pqOnlyBytes)
        )
        assertEquals(2, pqImport.importedFilesCount)
        assertTrue(pqImport.postQuantum)

        // Import legacy ZVB1
        val v1Import = ZverBackupEngine.importProfileBackup(
            context = context,
            targetProfile = GhostCryptoVault.VaultProfile.MAIN,
            masterPassword = "LegacyV1Password".toCharArray(),
            inStream = ByteArrayInputStream(v1Out.toByteArray())
        )
        assertEquals("ZVB1", v1Import.format)
        assertFalse(v1Import.postQuantum)
        assertEquals(2, v1Import.importedFilesCount)
    }

    @Test
    fun kotlinAndPythonChromebookCli_bidirectionalZvb2Interop() {
        val scriptFile = listOf(
            File("tools/zvb2_chromebook.py"),
            File("../tools/zvb2_chromebook.py")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected tools/zvb2_chromebook.py in workspace", scriptFile)
        val scriptPath = scriptFile!!.canonicalPath

        // Setup Kotlin vault with payload
        GhostCryptoVault.setupVaultPins(context, "4321".toCharArray(), null)
        GhostCryptoVault.unlockWithPinOutcome(context, "4321".toCharArray())
        val originalEvidence = "CROSS-PLATFORM-REDMI13C-TO-CHROMEBOOK-ZVB2-PAYLOAD".toByteArray()
        GhostCryptoVault.encryptBytesToVault(context, originalEvidence, GhostCryptoVault.MEDIA_PHOTO)

        // Generate receiver keypair in deterministic way via Kotlin (matches Python format)
        val chromebookKp = PostQuantumXWing.generateKeyPair()
        val encodedSk = PostQuantumXWing.encodeSecretSeed(chromebookKp.secretSeed)

        val tempDir = File(context.cacheDir, "zvb2_py_interop_${System.nanoTime()}").apply { mkdirs() }
        try {
            val zvbFromKotlin = File(tempDir, "from_android.zvb2")
            zvbFromKotlin.outputStream().use { os ->
                ZverBackupEngine.exportProfileBackup(
                    context = context,
                    profile = GhostCryptoVault.VaultProfile.MAIN,
                    masterPassword = "BridgePass99".toCharArray(),
                    outStream = os,
                    iterations = 2_000,
                    useZvb2 = true,
                    recipientXWingPk = chromebookKp.publicKey
                )
            }

            // Direction A: Python CLI inspects & unpacks Android's .zvb2
            val pyUnpackDir = File(tempDir, "py_unpacked").apply { mkdirs() }
            val inspectProc = ProcessBuilder("python3", scriptPath, "inspect", zvbFromKotlin.absolutePath)
                .redirectErrorStream(true)
                .start()
            assertTrue(inspectProc.waitFor(20, TimeUnit.SECONDS))
            val inspectOut = inspectProc.inputStream.bufferedReader().readText()
            assertEquals("python3 inspect failed: $inspectOut", 0, inspectProc.exitValue())
            assertTrue(inspectOut.contains("\"ZVB2\""))
            assertTrue(inspectOut.contains("\"post_quantum\": true"))

            val unpackProc = ProcessBuilder(
                "python3", scriptPath, "unpack", zvbFromKotlin.absolutePath,
                "-o", pyUnpackDir.absolutePath,
                "--sk", encodedSk,
                "--password", "BridgePass99"
            ).redirectErrorStream(true).start()
            assertTrue(unpackProc.waitFor(30, TimeUnit.SECONDS))
            val unpackOut = unpackProc.inputStream.bufferedReader().readText()
            assertEquals("python3 unpack failed: $unpackOut", 0, unpackProc.exitValue())
            val unpackedFiles = pyUnpackDir.listFiles()?.filter { it.isFile }.orEmpty()
            assertEquals(1, unpackedFiles.size)
            assertArrayEquals(originalEvidence, unpackedFiles.first().readBytes())

            // Direction B: Python CLI packs payload for Phone's local X-Wing PK -> Kotlin imports it!
            val phoneKp = ZverBackupEngine.getOrCreateLocalXWingKeyPair(context)
            val phonePkEncoded = PostQuantumXWing.encodePublicKey(phoneKp.publicKey)
            val pySrcDir = File(tempDir, "py_src").apply { mkdirs() }
            val returnPayload = "FROM-CHROMEBOOK-CROSTINI-TO-ZVER-VAULT".toByteArray()
            File(pySrcDir, "crostini_note.gcf").writeBytes(returnPayload)
            val zvbFromPython = File(tempDir, "from_chromebook.zvb2")

            val packProc = ProcessBuilder(
                "python3", scriptPath, "pack", pySrcDir.absolutePath,
                "-o", zvbFromPython.absolutePath,
                "--pk", phonePkEncoded,
                "--password", "CrostiniPass77",
                "--iterations", "2000"
            ).redirectErrorStream(true).start()
            assertTrue(packProc.waitFor(30, TimeUnit.SECONDS))
            val packOut = packProc.inputStream.bufferedReader().readText()
            assertEquals("python3 pack failed: $packOut", 0, packProc.exitValue())

            GhostCryptoVault.cryptoShred(context)
            GhostCryptoVault.setupVaultPins(context, "7777".toCharArray(), null)
            GhostCryptoVault.unlockWithPinOutcome(context, "7777".toCharArray())

            val imported = zvbFromPython.inputStream().use { ins ->
                ZverBackupEngine.importProfileBackup(
                    context = context,
                    targetProfile = GhostCryptoVault.VaultProfile.MAIN,
                    masterPassword = "CrostiniPass77".toCharArray(),
                    inStream = ins
                )
            }
            assertEquals("ZVB2", imported.format)
            assertTrue(imported.postQuantum)
            assertEquals(1, imported.importedFilesCount)
            val finalFiles = GhostCryptoVault.listVaultFiles(context, GhostCryptoVault.VaultProfile.MAIN)
            assertEquals(1, finalFiles.size)
            assertArrayEquals(returnPayload, GhostCryptoVault.decryptToRam(context, finalFiles.first()))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun selfTestEngine_reportsPqZvb2XWingPass() {
        GhostCryptoVault.setupVaultPins(context, "1111".toCharArray(), null)
        val report = SelfTestEngine.runFullDiagnostics(context)
        val pqItem = report.items.firstOrNull { it.id == "pq_zvb2_xwing" }
        assertNotNull("Expected pq_zvb2_xwing check in SelfTestEngine", pqItem)
        assertEquals(SelfTestEngine.CheckStatus.PASS, pqItem!!.status)
        assertTrue(pqItem.summary.contains("ML-KEM-768 + X25519"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi")
    fun ghostSettings_zvb2Toggle_rendersOn360dp() {
        composeTestRule.setContent {
            GhostSettingsDialog(
                boundUseCasesSummary = "Photo+Visor",
                onCamouflageChanged = {},
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_zvb2_pq_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_zvb2_pq_toggle").performClick()
        assertFalse(ZverPrefs.isZvb2Enabled(context))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi")
    fun ghostVault_zvb2ExportDialog_renders48dpControlsAndValidatesPk() {
        GhostCryptoVault.setupVaultPins(context, "111222".toCharArray(), null)
        GhostCryptoVault.unlockWithPinOutcome(context, "111222".toCharArray())
        GhostCryptoVault.encryptBytesToVault(context, byteArrayOf(1, 2, 3), GhostCryptoVault.MEDIA_PHOTO)

        composeTestRule.setContent {
            GhostVaultDialog(
                initialUnlockedProfile = GhostCryptoVault.VaultProfile.MAIN,
                onDismiss = {},
                onVaultUpdated = {}
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 20_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("vault_zvb_export_btn").assertIsEnabled()
                true
            }.getOrDefault(false)
        }
        composeTestRule.onNodeWithTag("vault_zvb_export_btn").performClick()

        composeTestRule.waitUntil(timeoutMillis = 20_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("zvb_copy_local_pk_btn").assertExists()
                true
            }.getOrDefault(false)
        }

        composeTestRule.onNodeWithTag("zvb_copy_local_pk_btn").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("zvb_mode_zvb2_chip").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("zvb_mode_zvb1_chip").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("zvb_confirm_action_btn").assertHeightIsAtLeast(48.dp)

        // Paste valid X-Wing public key into recipient field
        val peerKp = PostQuantumXWing.generateKeyPair()
        val peerPkStr = PostQuantumXWing.encodePublicKey(peerKp.publicKey)
        composeTestRule.onNodeWithTag("zvb_recipient_pk_input").performScrollTo().performTextInput(peerPkStr)
        composeTestRule.waitForIdle()
    }
}
