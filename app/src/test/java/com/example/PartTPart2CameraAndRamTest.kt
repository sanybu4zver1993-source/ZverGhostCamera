package com.example

import com.example.camera.AnalysisScheduler
import com.example.camera.RecordingSessionCoordinator
import com.example.camera.RecordingSessionCoordinator.RecordingPhase
import com.example.camera.RecordingSessionCoordinator.RecordingSource
import com.example.crypto.GhostCryptoVault
import com.example.visor.VisorMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartTPart2CameraAndRamTest {

    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        GhostCryptoVault.clearRamShots()
        GhostCryptoVault.setCameraActiveForRamBudget(active = false, trimNow = false)
    }

    @After
    fun tearDown() {
        GhostCryptoVault.clearRamShots()
        GhostCryptoVault.setCameraActiveForRamBudget(active = false, trimNow = false)
        testScope.cancel()
    }

    @Test
    fun recordingCoordinator_fullLifecycleTransitionsCleanly() = runBlocking {
        val coordinator = RecordingSessionCoordinator(testScope)
        assertEquals(RecordingPhase.IDLE, coordinator.current.phase)
        assertTrue(coordinator.canRebindCamera())

        val sid = coordinator.beginStarting(RecordingSource.CAMERA_HAL, File("/tmp/raw_1.mp4"), nowMs = 100L)
        assertNotNull(sid)
        sid!!
        assertEquals(RecordingPhase.STARTING, coordinator.current.phase)
        assertFalse(coordinator.canRebindCamera())
        assertTrue(coordinator.isRecordingActive())
        assertTrue(coordinator.isBusy())

        // Concurrent session must be blocked while active
        assertNull(coordinator.beginStarting(RecordingSource.VISOR_RECORDER, File("/tmp/raw_2.mp4")))

        assertTrue(coordinator.markRecording(sid))
        assertEquals(RecordingPhase.RECORDING, coordinator.current.phase)
        assertFalse(coordinator.canRebindCamera())

        assertTrue(coordinator.markStopping(sid))
        assertEquals(RecordingPhase.STOPPING, coordinator.current.phase)
        assertFalse(coordinator.canRebindCamera())
        assertFalse(coordinator.isRecordingActive())

        assertTrue(coordinator.markMediaFinalized(sid, File("/tmp/raw_1.mp4"), hasUsableMedia = true, nowMs = 500L))
        assertEquals(RecordingPhase.MEDIA_FINALIZED, coordinator.current.phase)
        // Crucial Part 2 invariant: camera can rebind immediately once encoder releases handle
        assertTrue(coordinator.canRebindCamera())
        assertTrue(coordinator.isBusy())

        val saveEntered = CompletableDeferred<Unit>()
        val allowSaveFinish = CompletableDeferred<Unit>()
        coordinator.launchVaultSave(sid) {
            saveEntered.complete(Unit)
            allowSaveFinish.await()
        }
        saveEntered.await()
        assertEquals(RecordingPhase.VAULT_SAVING, coordinator.current.phase)
        assertTrue(coordinator.canRebindCamera())

        allowSaveFinish.complete(Unit)
        assertTrue(coordinator.awaitSaveFinished(sid))
        assertEquals(RecordingPhase.COMPLETED, coordinator.current.phase)
        assertFalse(coordinator.isBusy())
        assertTrue(coordinator.canRebindCamera())

        coordinator.resetIfTerminal()
        assertEquals(RecordingPhase.IDLE, coordinator.current.phase)
    }

    @Test
    fun recordingCoordinator_doubleStopIsIdempotent() {
        val coordinator = RecordingSessionCoordinator(testScope)
        val sid = coordinator.beginStarting(RecordingSource.CAMERA_HAL)!!
        assertTrue(coordinator.markRecording(sid))

        assertTrue(coordinator.markStopping(sid))
        // Second stop (e.g. user tap racing with ON_STOP or StorageWatchdog) must be ignored
        assertFalse(coordinator.markStopping(sid))
        assertEquals(RecordingPhase.STOPPING, coordinator.current.phase)
    }

    @Test
    fun recordingCoordinator_ignoresStaleFinalizeCallbackFromPreviousSession() {
        val coordinator = RecordingSessionCoordinator(testScope)
        val s1 = coordinator.beginStarting(RecordingSource.CAMERA_HAL)!!
        assertTrue(coordinator.markRecording(s1))
        assertTrue(coordinator.markStopping(s1))
        assertTrue(coordinator.failSession(s1, "HAL reset"))
        coordinator.resetIfTerminal()

        val s2 = coordinator.beginStarting(RecordingSource.CAMERA_HAL)!!
        assertTrue(coordinator.markRecording(s2))

        // Late Finalize arriving for s1 must NOT corrupt s2
        assertFalse(coordinator.markMediaFinalized(s1, hasUsableMedia = true))
        assertEquals(s2, coordinator.current.sessionId)
        assertEquals(RecordingPhase.RECORDING, coordinator.current.phase)

        // Duplicate Finalize for s2 after finalization is also rejected
        assertTrue(coordinator.markMediaFinalized(s2, hasUsableMedia = true))
        assertFalse(coordinator.markMediaFinalized(s2, hasUsableMedia = true))
    }

    @Test
    fun recordingCoordinator_awaitMediaReleasedUnblocksImmediatelyWithout10sDelay() = runBlocking {
        val coordinator = RecordingSessionCoordinator(testScope)
        val sid = coordinator.beginStarting(RecordingSource.VISOR_RECORDER)!!
        assertTrue(coordinator.markRecording(sid))
        assertTrue(coordinator.markStopping(sid))

        val startNs = System.nanoTime()
        val releaseJob = testScope.run {
            val done = CompletableDeferred<Boolean>()
            Thread {
                try {
                    Thread.sleep(40L)
                } catch (_: InterruptedException) {}
                done.complete(coordinator.markMediaFinalized(sid, hasUsableMedia = true))
            }.start()
            done
        }

        val released = coordinator.awaitMediaReleased(timeoutMs = 2_500L)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue(released)
        assertTrue(releaseJob.await())
        assertTrue("Expected fast event-driven release, got ${elapsedMs}ms", elapsedMs < 800L)
        assertTrue(coordinator.canRebindCamera())
    }

    @Test
    fun recordingCoordinator_awaitMediaReleasedTimeoutForcesFailedSession() = runBlocking {
        val coordinator = RecordingSessionCoordinator(testScope)
        val sid = coordinator.beginStarting(RecordingSource.TIMELAPSE)!!
        assertTrue(coordinator.markRecording(sid))
        assertTrue(coordinator.markStopping(sid))

        val released = coordinator.awaitMediaReleased(timeoutMs = 120L)
        assertFalse(released)
        assertEquals(RecordingPhase.FAILED, coordinator.current.phase)
        assertTrue(coordinator.current.errorMessage.orEmpty().contains("Таймаут"))
        assertTrue(coordinator.canRebindCamera())

        // Subsequent session starts cleanly without being wedged
        coordinator.resetIfTerminal()
        val s2 = coordinator.beginStarting(RecordingSource.CAMERA_HAL)
        assertNotNull(s2)
        assertTrue(s2!! > sid)
    }

    @Test
    fun recordingCoordinator_panicShredAbortsInFlightVaultSaveAndRunsCleanup() = runBlocking {
        val coordinator = RecordingSessionCoordinator(testScope)
        val sid = coordinator.beginStarting(RecordingSource.CAMERA_HAL, File("/tmp/secret.mp4"))!!
        assertTrue(coordinator.markRecording(sid))
        assertTrue(coordinator.markStopping(sid))
        assertTrue(coordinator.markMediaFinalized(sid, File("/tmp/secret.mp4"), hasUsableMedia = true))

        val entered = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val cleanupCalled = AtomicBoolean(false)
        val observedAborted = AtomicBoolean(false)

        coordinator.launchVaultSave(
            sessionId = sid,
            onCleanupOnAbortOrError = { cleanupCalled.set(true) }
        ) { isAborted ->
            entered.complete(Unit)
            proceed.await()
            observedAborted.set(isAborted())
        }

        entered.await()
        assertEquals(RecordingPhase.VAULT_SAVING, coordinator.current.phase)

        coordinator.onPanicShredTriggered()
        assertTrue(coordinator.isSessionPanicCancelled(sid))
        assertEquals(RecordingPhase.FAILED, coordinator.current.phase)
        assertTrue(coordinator.current.panicCancelled)

        proceed.complete(Unit)
        assertTrue(coordinator.awaitSaveFinished(sid))
        assertTrue(observedAborted.get())
        assertTrue(cleanupCalled.get())
        assertEquals(RecordingPhase.FAILED, coordinator.current.phase)
        assertTrue(coordinator.current.panicCancelled)
    }

    @Test
    fun recordingCoordinator_panicShredBeforeVaultSavePreventsEncryptionStart() = runBlocking {
        val coordinator = RecordingSessionCoordinator(testScope)
        val sid = coordinator.beginStarting(RecordingSource.CAMERA_HAL)!!
        assertTrue(coordinator.markRecording(sid))
        assertTrue(coordinator.markStopping(sid))
        coordinator.onPanicShredTriggered()

        // Finalize after panic must fail and refuse saving
        assertFalse(coordinator.markMediaFinalized(sid, hasUsableMedia = true))
        assertEquals(RecordingPhase.FAILED, coordinator.current.phase)
        assertTrue(coordinator.current.panicCancelled)

        val saveBlockRan = AtomicBoolean(false)
        val cleanupRan = AtomicBoolean(false)
        coordinator.launchVaultSave(
            sessionId = sid,
            onCleanupOnAbortOrError = { cleanupRan.set(true) }
        ) {
            saveBlockRan.set(true)
        }
        delay(80L)
        assertFalse(saveBlockRan.get())
        assertTrue(cleanupRan.get())
    }

    @Test
    fun analysisScheduler_capsWireframePoseTo2To5HzAndKeepsBioRppgHighRate() {
        val scheduler = AnalysisScheduler()

        // BIO_RPPG remains high-rate (40ms apart both true)
        val rppg1 = scheduler.planFrameWork(
            nowMs = 1_000L,
            thermalIntervalMs = 200L,
            visorMode = VisorMode.BIO_RPPG,
            useGpuShader = true,
            needExpo = true,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        val rppg2 = scheduler.planFrameWork(
            nowMs = 1_040L,
            thermalIntervalMs = 200L,
            visorMode = VisorMode.BIO_RPPG,
            useGpuShader = true,
            needExpo = true,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        assertTrue(rppg1.runVisorTelemetry)
        assertTrue(rppg2.runVisorTelemetry)

        // WIREFRAME_POSE cool state: coerced min 200ms (5 Hz) even if thermalIntervalMs is tiny
        val p1 = scheduler.planFrameWork(
            nowMs = 2_000L,
            thermalIntervalMs = 80L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        val p2TooSoon = scheduler.planFrameWork(
            nowMs = 2_120L,
            thermalIntervalMs = 80L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        val p3At5Hz = scheduler.planFrameWork(
            nowMs = 2_200L,
            thermalIntervalMs = 80L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        assertTrue(p1.runVisorTelemetry)
        assertFalse(p2TooSoon.runVisorTelemetry)
        assertTrue(p3At5Hz.runVisorTelemetry)

        // WIREFRAME_POSE hot state: coerced max 500ms (2 Hz) even if thermalIntervalMs is 900ms
        val pHotWait = scheduler.planFrameWork(
            nowMs = 2_699L,
            thermalIntervalMs = 900L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        val pHotDue = scheduler.planFrameWork(
            nowMs = 2_700L,
            thermalIntervalMs = 900L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        assertFalse(pHotWait.runVisorTelemetry)
        assertTrue(pHotDue.runVisorTelemetry)

        // Generation bump resets pose timer for immediate response after mode switch
        scheduler.bumpGeneration()
        val pAfterBump = scheduler.planFrameWork(
            nowMs = 2_710L,
            thermalIntervalMs = 500L,
            visorMode = VisorMode.WIREFRAME_POSE,
            useGpuShader = true,
            needExpo = false,
            needPeaking = false,
            needSentinel = false,
            stealthBlackoutActive = false
        )
        assertTrue(pAfterBump.runVisorTelemetry)
    }

    @Test
    fun ramVault_enforces64MbHardCapAnd36MbActiveCameraSoftCapWithZeroFill() {
        val mb = 1024 * 1024
        assertEquals(36L * mb, GhostCryptoVault.RAM_VAULT_SOFT_LIMIT_BYTES)
        assertEquals(64L * mb, GhostCryptoVault.RAM_VAULT_HARD_LIMIT_BYTES)
        assertEquals(64L * mb, GhostCryptoVault.getEffectiveRamVaultLimitBytes(cameraActive = false))
        assertEquals(36L * mb, GhostCryptoVault.getEffectiveRamVaultLimitBytes(cameraActive = true))

        // Camera inactive -> allows up to 64 MB, evicting oldest with zero-fill on overflow
        val b1 = ByteArray(20 * mb) { 0x11 }
        val b2 = ByteArray(20 * mb) { 0x22 }
        val b3 = ByteArray(20 * mb) { 0x33 }
        val b4 = ByteArray(10 * mb) { 0x44 }

        GhostCryptoVault.addRamShot(b1)
        GhostCryptoVault.addRamShot(b2)
        GhostCryptoVault.addRamShot(b3)
        assertEquals(60L * mb, GhostCryptoVault.getRamVaultUsedBytes())

        // Adding 10 MB pushes total to 70 MB > 64 MB -> b1 (20 MB) must be evicted & zero-filled
        GhostCryptoVault.addRamShot(b4)
        assertEquals(50L * mb, GhostCryptoVault.getRamVaultUsedBytes())
        assertTrue("Expected evicted b1 header zero-filled", b1[0] == 0.toByte() && b1[b1.lastIndex] == 0.toByte())
        assertEquals(0x22.toByte(), b2[0])

        // Camera becomes active -> auto-trims immediately down to <= 36 MB, evicting b2 (20 MB) with zero-fill
        GhostCryptoVault.setCameraActiveForRamBudget(active = true, trimNow = true)
        assertTrue(
            "Expected used <= 36 MB after camera activation, got ${GhostCryptoVault.getRamVaultUsedBytes()}",
            GhostCryptoVault.getRamVaultUsedBytes() <= 36L * mb
        )
        assertEquals(30L * mb, GhostCryptoVault.getRamVaultUsedBytes())
        assertTrue("Expected evicted b2 zero-filled", b2[0] == 0.toByte() && b2[b2.lastIndex] == 0.toByte())
        assertEquals(0x33.toByte(), b3[0])
        assertEquals(0x44.toByte(), b4[0])

        // While camera active, adding another 10 MB pushes 40 MB > 36 MB -> b3 evicted & zero-filled
        val b5 = ByteArray(10 * mb) { 0x55 }
        GhostCryptoVault.addRamShot(b5)
        assertEquals(20L * mb, GhostCryptoVault.getRamVaultUsedBytes())
        assertTrue("Expected evicted b3 zero-filled", b3[0] == 0.toByte() && b3[b3.lastIndex] == 0.toByte())
        assertEquals(0x44.toByte(), b4[0])
        assertEquals(0x55.toByte(), b5[0])
    }
}
