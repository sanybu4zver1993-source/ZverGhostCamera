package com.example.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * RecordingSessionCoordinator (Part 2 — CameraX Stabilization):
 * Single source of truth for video recording sessions (CameraX HAL, Visor recorder, TimeLapse).
 *
 * Design guarantees:
 * - Monotonic [sessionId] rejects stale [VideoRecordEvent.Finalize] or late stop callbacks.
 * - Separates MEDIA_FINALIZED (encoder/CameraX released the file handle — safe to rebind camera)
 *   from VAULT_SAVING (MP4 sanitization + AES-256-GCM encryption on a managed Application-like IO scope).
 * - Replaces fragile 10-second timeout hacks and 30-step busy-wait loops with event-driven
 *   [CompletableDeferred] signaling.
 * - Tracks a monotonic panic generation so crypto-shred during recording or saving aborts
 *   persistence and shreds temp files instead of re-creating vault entries.
 */
class RecordingSessionCoordinator(
    private val saveScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    enum class RecordingSource {
        CAMERA_HAL,
        VISOR_RECORDER,
        TIMELAPSE
    }

    enum class RecordingPhase {
        IDLE,
        STARTING,
        RECORDING,
        STOPPING,
        MEDIA_FINALIZED,
        VAULT_SAVING,
        COMPLETED,
        FAILED
    }

    data class RecordingSessionSnapshot(
        val sessionId: Long = 0L,
        val source: RecordingSource? = null,
        val phase: RecordingPhase = RecordingPhase.IDLE,
        val rawFilePath: String? = null,
        val errorMessage: String? = null,
        val startedAtMs: Long = 0L,
        val finalizedAtMs: Long = 0L,
        val panicCancelled: Boolean = false
    ) {
        val isRecordingActive: Boolean
            get() = phase == RecordingPhase.STARTING || phase == RecordingPhase.RECORDING

        val isCameraReleaseInFlight: Boolean
            get() = phase == RecordingPhase.STARTING ||
                phase == RecordingPhase.RECORDING ||
                phase == RecordingPhase.STOPPING

        val isSavingInFlight: Boolean
            get() = phase == RecordingPhase.MEDIA_FINALIZED || phase == RecordingPhase.VAULT_SAVING

        val isBusy: Boolean
            get() = isCameraReleaseInFlight || isSavingInFlight

        val canRebindCamera: Boolean
            get() = !isCameraReleaseInFlight
    }

    private val lock = Any()
    private val sessionSeq = AtomicLong(0L)
    private val panicGeneration = AtomicLong(0L)

    private var activePanicGenAtSessionStart: Long = 0L
    private var mediaReleasedDeferred: CompletableDeferred<Unit>? = null
    private val activeSaveDeferreds = mutableMapOf<Long, CompletableDeferred<Unit>>()

    private val _stateFlow = MutableStateFlow(RecordingSessionSnapshot())
    val stateFlow: StateFlow<RecordingSessionSnapshot> = _stateFlow.asStateFlow()

    val current: RecordingSessionSnapshot
        get() = _stateFlow.value

    fun canRebindCamera(): Boolean = synchronized(lock) { _stateFlow.value.canRebindCamera }

    fun isRecordingActive(): Boolean = synchronized(lock) { _stateFlow.value.isRecordingActive }

    fun isBusy(): Boolean = synchronized(lock) { _stateFlow.value.isBusy }

    fun isSessionPanicCancelled(sessionId: Long): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (cur.sessionId == sessionId && cur.panicCancelled) return true
        // Also abort if panic fired after this session started, even if another session started later.
        sessionId != 0L && panicGeneration.get() != sessionPanicGenMap[sessionId]
    }

    private val sessionPanicGenMap = mutableMapOf<Long, Long>()

    private fun pruneOldSessionMapEntries(latestId: Long) {
        val cutoff = latestId - 32L
        if (sessionPanicGenMap.size > 32) {
            val iter = sessionPanicGenMap.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().key < cutoff) iter.remove()
            }
        }
    }

    /**
     * Begins a new recording session if no camera capture or save is currently active.
     * Returns the assigned [sessionId], or `null` if another session is already in progress.
     */
    fun beginStarting(
        source: RecordingSource,
        rawFile: File? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Long? = synchronized(lock) {
        val cur = _stateFlow.value
        if (cur.isBusy) return null
        val id = sessionSeq.incrementAndGet()
        val pGen = panicGeneration.get()
        activePanicGenAtSessionStart = pGen
        sessionPanicGenMap[id] = pGen
        pruneOldSessionMapEntries(id)
        mediaReleasedDeferred = CompletableDeferred()
        _stateFlow.value = RecordingSessionSnapshot(
            sessionId = id,
            source = source,
            phase = RecordingPhase.STARTING,
            rawFilePath = rawFile?.absolutePath,
            startedAtMs = nowMs,
            panicCancelled = false
        )
        id
    }

    /**
     * Marks [sessionId] as actively recording once CameraX/MediaCodec confirms start.
     */
    fun markRecording(sessionId: Long): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (cur.sessionId != sessionId || cur.phase != RecordingPhase.STARTING) return false
        if (cur.panicCancelled || panicGeneration.get() != activePanicGenAtSessionStart) return false
        _stateFlow.value = cur.copy(phase = RecordingPhase.RECORDING)
        true
    }

    /**
     * Transitions [sessionId] into STOPPING. Idempotent: duplicate calls return `false`.
     */
    fun markStopping(sessionId: Long? = null): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        val targetId = sessionId ?: cur.sessionId
        if (targetId == 0L || cur.sessionId != targetId) return false
        if (cur.phase != RecordingPhase.STARTING && cur.phase != RecordingPhase.RECORDING) return false
        _stateFlow.value = cur.copy(phase = RecordingPhase.STOPPING)
        true
    }

    /**
     * Marks that CameraX/MediaCodec has released the raw output file handle.
     * Immediately unblocks [awaitMediaReleased] and permits camera rebinding while vault saving
     * continues asynchronously on [saveScope].
     *
     * Returns `true` if accepted for saving, or `false` if stale, panicked, or unusable.
     */
    fun markMediaFinalized(
        sessionId: Long,
        rawFile: File? = null,
        hasUsableMedia: Boolean,
        errorMessage: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (sessionId == 0L || cur.sessionId != sessionId) return false
        if (cur.phase == RecordingPhase.MEDIA_FINALIZED ||
            cur.phase == RecordingPhase.VAULT_SAVING ||
            cur.phase == RecordingPhase.COMPLETED ||
            cur.phase == RecordingPhase.FAILED ||
            cur.phase == RecordingPhase.IDLE
        ) {
            return false
        }

        val panicked = cur.panicCancelled || (panicGeneration.get() != sessionPanicGenMap[sessionId])
        if (panicked) {
            _stateFlow.value = cur.copy(
                phase = RecordingPhase.FAILED,
                rawFilePath = rawFile?.absolutePath ?: cur.rawFilePath,
                errorMessage = "Отменено экстренным шредером",
                finalizedAtMs = nowMs,
                panicCancelled = true
            )
            mediaReleasedDeferred?.complete(Unit)
            mediaReleasedDeferred = null
            return false
        }

        if (!hasUsableMedia) {
            _stateFlow.value = cur.copy(
                phase = RecordingPhase.FAILED,
                rawFilePath = rawFile?.absolutePath ?: cur.rawFilePath,
                errorMessage = errorMessage ?: "Пустой или повреждённый видеофайл",
                finalizedAtMs = nowMs
            )
            mediaReleasedDeferred?.complete(Unit)
            mediaReleasedDeferred = null
            return false
        }

        _stateFlow.value = cur.copy(
            phase = RecordingPhase.MEDIA_FINALIZED,
            rawFilePath = rawFile?.absolutePath ?: cur.rawFilePath,
            errorMessage = null,
            finalizedAtMs = nowMs
        )
        mediaReleasedDeferred?.complete(Unit)
        mediaReleasedDeferred = null
        true
    }

    /**
     * Transitions [sessionId] from MEDIA_FINALIZED into VAULT_SAVING.
     */
    fun beginVaultSaving(sessionId: Long): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (sessionId == 0L || cur.sessionId != sessionId) return false
        if (cur.panicCancelled || panicGeneration.get() != sessionPanicGenMap[sessionId]) {
            _stateFlow.value = cur.copy(
                phase = RecordingPhase.FAILED,
                errorMessage = "Отменено экстренным шредером",
                panicCancelled = true
            )
            return false
        }
        if (cur.phase != RecordingPhase.MEDIA_FINALIZED) return false
        _stateFlow.value = cur.copy(phase = RecordingPhase.VAULT_SAVING)
        true
    }

    /**
     * Completes a session after vault encryption finishes successfully.
     */
    fun completeVaultSaving(sessionId: Long): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (sessionId == 0L || cur.sessionId != sessionId) return false
        if (cur.phase != RecordingPhase.VAULT_SAVING && cur.phase != RecordingPhase.MEDIA_FINALIZED) {
            return false
        }
        val panicked = cur.panicCancelled || panicGeneration.get() != sessionPanicGenMap[sessionId]
        _stateFlow.value = cur.copy(
            phase = if (panicked) RecordingPhase.FAILED else RecordingPhase.COMPLETED,
            errorMessage = if (panicked) "Отменено экстренным шредером" else null,
            panicCancelled = panicked
        )
        mediaReleasedDeferred?.complete(Unit)
        mediaReleasedDeferred = null
        !panicked
    }

    /**
     * Marks [sessionId] failed and releases any waiters waiting for the camera handle.
     */
    fun failSession(sessionId: Long, errorMessage: String?): Boolean = synchronized(lock) {
        val cur = _stateFlow.value
        if (sessionId == 0L || cur.sessionId != sessionId) return false
        if (cur.phase == RecordingPhase.COMPLETED || cur.phase == RecordingPhase.FAILED || cur.phase == RecordingPhase.IDLE) {
            return false
        }
        _stateFlow.value = cur.copy(
            phase = RecordingPhase.FAILED,
            errorMessage = errorMessage
        )
        mediaReleasedDeferred?.complete(Unit)
        mediaReleasedDeferred = null
        true
    }

    /**
     * Resets terminal states back to IDLE if no work is in progress.
     */
    fun resetIfTerminal() = synchronized(lock) {
        val cur = _stateFlow.value
        if (!cur.isBusy && cur.phase != RecordingPhase.IDLE) {
            _stateFlow.value = RecordingSessionSnapshot()
        }
    }

    /**
     * Called on panic shred / duress wipe: invalidates all active and in-flight sessions so
     * pending background saves abort and shred temporary files instead of re-populating the vault.
     */
    fun onPanicShredTriggered() = synchronized(lock) {
        panicGeneration.incrementAndGet()
        val cur = _stateFlow.value
        if (cur.isBusy) {
            _stateFlow.value = cur.copy(
                phase = RecordingPhase.FAILED,
                errorMessage = "Уничтожено экстренным шредером",
                panicCancelled = true
            )
            mediaReleasedDeferred?.complete(Unit)
            mediaReleasedDeferred = null
        }
    }

    /**
     * Event-driven wait until the encoder/CameraX releases the output file handle.
     * Avoids polling loops and releases immediately once [markMediaFinalized] or [failSession] runs.
     */
    suspend fun awaitMediaReleased(timeoutMs: Long = 2_500L): Boolean {
        val (waiter, waitedSessionId) = synchronized(lock) {
            val cur = _stateFlow.value
            if (cur.canRebindCamera) return true
            val d = mediaReleasedDeferred ?: CompletableDeferred<Unit>().also { mediaReleasedDeferred = it }
            d to cur.sessionId
        }
        val completed = withTimeoutOrNull(timeoutMs) { waiter.await() } != null
        if (!completed) {
            synchronized(lock) {
                val cur = _stateFlow.value
                // Only force-release if the exact same session is still stuck waiting on vendor HAL.
                if (cur.sessionId == waitedSessionId && cur.phase == RecordingPhase.STOPPING) {
                    _stateFlow.value = cur.copy(
                        phase = RecordingPhase.FAILED,
                        errorMessage = "Таймаут финализации HAL (${timeoutMs} мс)"
                    )
                    mediaReleasedDeferred?.complete(Unit)
                    mediaReleasedDeferred = null
                }
            }
        }
        return completed
    }

    /**
     * Runs vault persistence on the coordinator's managed [saveScope], decoupled from UI disposal.
     * Checks panic state before starting and ensures [onCleanup] shreds temp files on abort/error.
     */
    fun launchVaultSave(
        sessionId: Long,
        onCleanupOnAbortOrError: () -> Unit = {},
        block: suspend (isAborted: () -> Boolean) -> Unit
    ) {
        if (!beginVaultSaving(sessionId)) {
            saveScope.launch {
                try {
                    onCleanupOnAbortOrError()
                } catch (_: Throwable) {}
            }
            return
        }
        val done = CompletableDeferred<Unit>()
        synchronized(lock) { activeSaveDeferreds[sessionId] = done }
        saveScope.launch {
            try {
                block { isSessionPanicCancelled(sessionId) }
                if (isSessionPanicCancelled(sessionId)) {
                    try { onCleanupOnAbortOrError() } catch (_: Throwable) {}
                    failSession(sessionId, "Отменено экстренным шредером")
                } else {
                    completeVaultSaving(sessionId)
                }
            } catch (t: Throwable) {
                try { onCleanupOnAbortOrError() } catch (_: Throwable) {}
                failSession(sessionId, t.message ?: t.javaClass.simpleName)
            } finally {
                synchronized(lock) { activeSaveDeferreds.remove(sessionId) }
                done.complete(Unit)
            }
        }
    }

    /**
     * Awaits completion of an in-flight save for deterministic JVM testing.
     */
    suspend fun awaitSaveFinished(sessionId: Long, timeoutMs: Long = 5_000L): Boolean {
        val deferred = synchronized(lock) { activeSaveDeferreds[sessionId] } ?: return true
        return withTimeoutOrNull(timeoutMs) { deferred.await() } != null
    }
}
