package me.rerere.tts.controller

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.rerere.tts.model.PlaybackState
import me.rerere.tts.model.PlaybackStatus
import me.rerere.tts.model.TTSResponse
import me.rerere.tts.provider.TTSManager
import me.rerere.tts.provider.TTSProviderSetting
import java.util.UUID

private const val TAG = "TtsController"

// A transient synthesis failure (one flaky network call) used to drop that chunk from the
// read-aloud text forever: awaitOrCreate never retried, and the failed Deferred stayed cached,
// so even a manual replay of the same chunk id would just replay the same old failure.
private const val MAX_SYNTHESIS_ATTEMPTS = 2

/**
 * Retries a cached suspending computation up to [maxAttempts] times, evicting the failed
 * [kotlinx.coroutines.Deferred] from [cache] before each retry so a fresh attempt (or a later
 * replay of the same [key]) actually resynthesizes instead of replaying the same cached
 * failure. Pulled out of [TtsController.awaitOrCreate] as a plain, generic helper - it touches
 * only the map and the Deferred it's given, never Context or Dispatchers.Main - so the
 * retry/eviction bookkeeping itself is unit testable without the Android runtime.
 */
internal suspend fun <K : Any, V> awaitWithRetry(
    cache: java.util.concurrent.ConcurrentMap<K, kotlinx.coroutines.Deferred<V>>,
    key: K,
    maxAttempts: Int,
    create: () -> kotlinx.coroutines.Deferred<V>
): V {
    var lastError: Throwable? = null
    repeat(maxAttempts) {
        val deferred = cache.computeIfAbsent(key) { create() }
        try {
            return deferred.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e
            cache.remove(key, deferred)
        }
    }
    throw lastError ?: IllegalStateException("Synthesis retries exhausted for key $key")
}

/**
 * TTS controller (refactored version)
 * - Responsible for text fragmentation, prefetch synthesis, queued playback and status reporting
 * - External API is compatible with the original version
 */
class TtsController(
    context: Context,
    private val ttsManager: TTSManager
) {
    // coroutine scope
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // components
    private val chunker = TextChunker(maxChunkLength = 160)
    private val synthesizer = TtsSynthesizer(ttsManager)
    private val audio = AudioPlayer(context)

    // Provider & Assignment
    private var currentProvider: TTSProviderSetting? = null
    private var workerJob: Job? = null
    private var isPaused = false

    // Queues and caches (based on stable IDs)
    private val queue: java.util.concurrent.ConcurrentLinkedQueue<TtsChunk> = java.util.concurrent.ConcurrentLinkedQueue()
    private val allChunks: MutableList<TtsChunk> = mutableListOf()
    private val cache = java.util.concurrent.ConcurrentHashMap<UUID, kotlinx.coroutines.Deferred<TTSResponse>>()

    // behavioral parameters
    private val chunkDelayMs = 120L
    private val prefetchCount = 2

    // State Flow (preserves legacy compatibility with StateFlow)
    private val _isAvailable = MutableStateFlow(false)
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _currentChunk = MutableStateFlow(0)
    val currentChunk: StateFlow<Int> = _currentChunk.asStateFlow()

    private val _totalChunks = MutableStateFlow(0)
    val totalChunks: StateFlow<Int> = _totalChunks.asStateFlow()

    // Unified playback status (fusion audio playback + fragmentation progress)
    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    init {
        // Synchronize the underlying player state to a unified state and add fragmentation information
        scope.launch {
            audio.playbackState.collectLatest { audioState ->
                _playbackState.update {
                    audioState.copy(
                        currentChunkIndex = _currentChunk.value,
                        totalChunks = _totalChunks.value,
                        status = if (!_isAvailable.value) PlaybackStatus.Idle else audioState.status
                    )
                }
            }
        }
    }

    /** Select/deselect Provider */
    fun setProvider(provider: TTSProviderSetting?) {
        currentProvider = provider
        _isAvailable.update { provider != null }
        if (provider == null) stop()
    }

    /**
     * Read text aloud
     * - flush=true: Clear the current progress and start again
     * - flush=false: continue the queue and add reading
     */
    fun speak(text: String, flush: Boolean = true) {
        if (text.isBlank()) return
        val provider = currentProvider
        if (provider == null) {
            _error.update { "No TTS provider selected" }
            return
        }

        val newChunks = chunker.split(text)
        if (newChunks.isEmpty()) return

        if (flush) {
            internalReset()
            allChunks.addAll(newChunks)
            queue.addAll(newChunks)
            _currentChunk.update { 0 }
        } else {
            // When appending, remap index to maintain global order
            val startIndex = (allChunks.lastOrNull()?.index ?: -1) + 1
            val remapped = newChunks.mapIndexed { i, c -> c.copy(index = startIndex + i) }
            allChunks.addAll(remapped)
            queue.addAll(remapped)
        }
        _totalChunks.update { queue.size }
        _error.update { null }

        _playbackState.update {
            it.copy(
                currentChunkIndex = _currentChunk.value,
                totalChunks = _totalChunks.value,
                status = PlaybackStatus.Buffering
            )
        }

        if (workerJob?.isActive != true) startWorker()
    }

    private fun internalReset() {
        // Reset current session while keeping provider availability
        workerJob?.cancel()
        audio.stop()
        audio.clear()
        isPaused = false
        queue.clear()
        allChunks.clear()
        cache.values.forEach { it.cancel(CancellationException("Reset")) }
        cache.clear()
        _isSpeaking.update { false }
        _currentChunk.update { 0 }
        _totalChunks.update { 0 }
        _error.update { null }
        _playbackState.update { PlaybackState(status = PlaybackStatus.Idle) }
    }

    /** Pause playback (preserve progress) */
    fun pause() {
        isPaused = true
        audio.pause()
        _playbackState.update { it.copy(status = PlaybackStatus.Paused) }
    }

    /** Resume playback */
    fun resume() {
        isPaused = false
        audio.resume()
        _playbackState.update { it.copy(status = PlaybackStatus.Playing) }
    }

    /** Fast forward current audio */
    fun fastForward(ms: Long = 5_000) {
        audio.seekBy(ms)
    }

    /** Set playback speed */
    fun setSpeed(speed: Float) {
        audio.setSpeed(speed)
    }

    /** Skip the next paragraph (without interrupting the currently playing) */
    fun skipNext() {
        val skipped = queue.poll()
        if (skipped != null) {
            cache.remove(skipped.id)
            _totalChunks.update { queue.size }
        }
    }

    /** Stop and clear status */
    fun stop() {
        workerJob?.cancel()
        audio.stop()
        audio.clear()
        isPaused = false
        queue.clear()
        allChunks.clear()
        cache.values.forEach { it.cancel(CancellationException("Stopped")) }
        cache.clear()
        _isSpeaking.update { false }
        _currentChunk.update { 0 }
        _totalChunks.update { 0 }
        _playbackState.update { PlaybackState(status = PlaybackStatus.Idle) }
    }

    /** Release resources */
    fun dispose() {
        stop()
        scope.cancel()
        audio.release()
    }

    // Inside region: playback schedule
    private fun startWorker() {
        val provider = currentProvider
        if (provider == null) {
            _error.update { "No TTS provider selected" }
            return
        }

        workerJob = scope.launch {
            _isSpeaking.update { true }
            var processedCount = _currentChunk.value
            try {
                while (isActive) {
                    if (isPaused) {
                        delay(80)
                        continue
                    }

                    val chunk = queue.poll() ?: break

                    // Update status (1-based)
                    _currentChunk.update { processedCount + 1 }
                    _totalChunks.update { queue.size + 1 }
                    _playbackState.update {
                        it.copy(
                            currentChunkIndex = _currentChunk.value,
                            totalChunks = _totalChunks.value
                        )
                    }

                    // Prefetch only the fixed window after the current shard
                    prefetchNextChunks(chunk.index)

                    val response = try {
                        awaitOrCreate(chunk, provider)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Synthesis error", e)
                        _error.update { e.message ?: "TTS synthesis error" }
                        processedCount++
                        continue
                    }

                    // play
                    try {
                        audio.play(response)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Playback error", e)
                        _error.update { e.message ?: "Audio playback error" }
                    } finally {
                        // Playback is strictly sequential and this chunk is now done, so its
                        // synthesized audio is never needed again: evict it instead of letting
                        // the cache grow for the rest of a long session.
                        cache.remove(chunk.id)
                    }

                    if (queue.isNotEmpty()) delay(chunkDelayMs)

                    processedCount++
                }
            } finally {
                _isSpeaking.update { false }
                if (queue.isEmpty()) {
                    _playbackState.update { it.copy(status = PlaybackStatus.Ended) }
                }
            }
        }
    }

    private fun prefetchNextChunks(currentIndex: Int) {
        val provider = currentProvider ?: return
        val begin = currentIndex + 1
        val endExclusive = (begin + prefetchCount).coerceAtMost(allChunks.size)
        if (begin >= endExclusive) return

        for (i in begin until endExclusive) {
            val chunk = allChunks.getOrNull(i) ?: continue
            getOrCreateSynthesis(chunk, provider)
        }
    }

    // Retry/eviction bookkeeping lives in the top-level awaitWithRetry (see
    // TtsControllerAwaitWithRetryTest); this call site just supplies this controller's cache,
    // key and synthesis lambda.
    private suspend fun awaitOrCreate(chunk: TtsChunk, provider: TTSProviderSetting): TTSResponse =
        awaitWithRetry(cache, chunk.id, MAX_SYNTHESIS_ATTEMPTS) {
            scope.async(Dispatchers.IO) { synthesizer.synthesize(provider, chunk) }
        }

    // Prefetch-only cache warm-up: no retry here on purpose. If this fails, the entry is never
    // populated (computeIfAbsent doesn't cache a value for a failed async build until awaited),
    // so the eventual awaitOrCreate call for this chunk goes through awaitWithRetry as usual.
    private fun getOrCreateSynthesis(
        chunk: TtsChunk,
        provider: TTSProviderSetting
    ): kotlinx.coroutines.Deferred<TTSResponse> {
        return cache.computeIfAbsent(chunk.id) {
            scope.async(Dispatchers.IO) { synthesizer.synthesize(provider, chunk) }
        }
    }
    // endregion

    // skipNext's cache.remove(skipped.id) and the playback finally block's cache.remove(chunk.id)
    // (both above) are one-line evictions against this controller's own live queue/cache/audio
    // pipeline; exercising them meaningfully needs a real Context, TTSManager and ExoPlayer, none
    // of which this JVM-only module can construct without Robolectric or mockk (neither is a
    // dependency here). They stay covered by the awaitWithRetry test only insofar as that proves
    // the eviction primitive itself is correct; the call sites are not separately unit tested.
}
