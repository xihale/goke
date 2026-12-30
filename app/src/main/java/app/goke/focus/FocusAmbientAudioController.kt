package app.goke.focus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.core.content.ContextCompat
import app.goke.core.focus.FocusTimerState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Lifecycle boundary used by [FocusTimerManager] to coordinate ambient audio with focus timer state.
 */
interface FocusAmbientAudio {
    val playbackState: StateFlow<FocusAmbientPlaybackState>

    val isPreviewActive: StateFlow<Boolean>

    fun syncTimerState(active: FocusTimerState?)

    fun updateConfig(config: FocusAmbientConfig)

    fun resumeFromInterruption()

    fun startPreview()

    fun stopPreview()

    fun release()
}

/** No-op implementation used as the default in isolated [FocusTimerManager] unit tests. */
object NoOpFocusAmbientAudio : FocusAmbientAudio {
    private val _playbackState = MutableStateFlow(FocusAmbientPlaybackState.OFF)
    private val _isPreviewActive = MutableStateFlow(false)

    override val playbackState: StateFlow<FocusAmbientPlaybackState> = _playbackState.asStateFlow()

    override val isPreviewActive: StateFlow<Boolean> = _isPreviewActive.asStateFlow()

    override fun syncTimerState(active: FocusTimerState?) = Unit

    override fun updateConfig(config: FocusAmbientConfig) = Unit

    override fun resumeFromInterruption() = Unit

    override fun startPreview() = Unit

    override fun stopPreview() = Unit

    override fun release() = Unit
}

/**
 * Abstraction over Android [AudioTrack] in static loop mode so [FocusAmbientAudioController]
 * can be verified deterministically in JVM/Robolectric unit tests without audio hardware.
 */
interface AmbientAudioOutput {
    fun loadStaticBuffer(buffer: ShortArray): Boolean

    fun setLoopPoints(
        startInFrames: Int,
        endInFrames: Int,
        loopCount: Int,
    ): Boolean

    fun setVolume(gain: Float)

    fun play()

    fun stopAndRelease()
}

/** Factory creating a static 16-bit mono PCM [AmbientAudioOutput] sized for [bufferSizeInBytes]. */
fun interface AmbientAudioOutputFactory {
    fun create(
        sampleRate: Int,
        bufferSizeInBytes: Int,
    ): AmbientAudioOutput?
}

/**
 * Real Android [AudioTrack] output configured with [AudioAttributes.USAGE_MEDIA],
 * [AudioAttributes.CONTENT_TYPE_MUSIC], [AudioTrack.MODE_STATIC], and
 * [AudioTrack.PERFORMANCE_MODE_POWER_SAVING] for zero-CPU steady-state looping.
 */
private class AndroidAudioTrackOutput(
    private val track: AudioTrack,
) : AmbientAudioOutput {
    override fun loadStaticBuffer(buffer: ShortArray): Boolean =
        runCatching {
            var offset = 0
            while (offset < buffer.size) {
                val written = track.write(buffer, offset, buffer.size - offset, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) return@runCatching false
                offset += written
            }
            true
        }.getOrDefault(false)

    override fun setLoopPoints(
        startInFrames: Int,
        endInFrames: Int,
        loopCount: Int,
    ): Boolean =
        runCatching {
            track.setLoopPoints(startInFrames, endInFrames, loopCount) == AudioTrack.SUCCESS
        }.getOrDefault(false)

    override fun setVolume(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        runCatching { track.setVolume(clamped) }
    }

    override fun play() {
        runCatching { track.play() }
    }

    override fun stopAndRelease() {
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
            }
            track.stop()
        }
        runCatching { track.release() }
    }

    companion object {
        fun create(
            sampleRate: Int,
            bufferSizeInBytes: Int,
        ): AmbientAudioOutput? =
            runCatching {
                if (bufferSizeInBytes <= 0) return null
                val attrs =
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                val format =
                    AudioFormat
                        .Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                val track =
                    AudioTrack
                        .Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufferSizeInBytes)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                        .build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { track.release() }
                    return null
                }
                AndroidAudioTrackOutput(track)
            }.getOrNull()
    }
}

/**
 * Manages procedural ambient audio playback, Android [AudioManager] focus transitions,
 * and [AudioManager.ACTION_AUDIO_BECOMING_NOISY] (headphone disconnect) handling.
 */
class FocusAmbientAudioController(
    private val context: Context,
    private val scope: CoroutineScope,
    initialConfig: FocusAmbientConfig = FocusAmbientConfig(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val outputFactory: AmbientAudioOutputFactory = AmbientAudioOutputFactory(AndroidAudioTrackOutput::create),
    private val synthesizerFactory: () -> AmbientNoiseSynthesizer = {
        AmbientNoiseSynthesizer(sampleRate = AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE)
    },
    private val fadeDurationMs: Int = AmbientNoiseSynthesizer.DEFAULT_FADE_DURATION_MS,
) : FocusAmbientAudio {
    private val lock = Any()

    @Volatile
    private var config: FocusAmbientConfig = initialConfig.normalized()

    @Volatile
    private var activeTimer: FocusTimerState? = null

    @Volatile
    private var duckMultiplier: Float = 1f

    @Volatile
    private var desiredPlaying: Boolean = false

    private var pausedByTransientFocusLoss: Boolean = false
    private var suppressedByInterruption: Boolean = false
    private var previewActive: Boolean = false
    private var hasAudioFocus: Boolean = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered: Boolean = false
    private var activeOutput: AmbientAudioOutput? = null
    private var activeSound: FocusAmbientSound? = null
    private var currentAppliedGain: Float = 0f
    private var setupJob: Job? = null
    private var fadeOutJob: Job? = null
    private var playbackGeneration: Long = 0L

    private val _playbackState =
        MutableStateFlow(
            if (config.sound == FocusAmbientSound.OFF) {
                FocusAmbientPlaybackState.OFF
            } else {
                FocusAmbientPlaybackState.IDLE_DEFERRED
            },
        )
    override val playbackState: StateFlow<FocusAmbientPlaybackState> = _playbackState.asStateFlow()

    private val _isPreviewActive = MutableStateFlow(false)
    override val isPreviewActive: StateFlow<Boolean> = _isPreviewActive.asStateFlow()

    private val audioManager: AudioManager?
        get() = runCatching { context.getSystemService(AudioManager::class.java) }.getOrNull()

    private val noisyReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                ctx: Context?,
                intent: Intent?,
            ) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    onBecomingNoisy()
                }
            }
        }

    internal val currentConfig: FocusAmbientConfig
        get() = config

    internal val isPlaying: Boolean
        get() = synchronized(lock) { desiredPlaying && (activeOutput != null || setupJob?.isActive == true) }

    internal val hasActiveBackgroundJob: Boolean
        get() = synchronized(lock) { setupJob?.isActive == true || fadeOutJob?.isActive == true }

    internal val currentDuckMultiplier: Float
        get() = duckMultiplier

    override fun syncTimerState(active: FocusTimerState?) {
        synchronized(lock) {
            val prev = activeTimer
            activeTimer = active
            val sessionChanged =
                active == null ||
                    prev == null ||
                    prev.startedAtMs != active.startedAtMs ||
                    prev.phase != active.phase ||
                    prev.isRunning != active.isRunning
            if (active != null && active.isRunning) {
                previewActive = false
            }
            if (sessionChanged) {
                suppressedByInterruption = false
                if (active == null || !active.isRunning) {
                    pausedByTransientFocusLoss = false
                    duckMultiplier = 1f
                }
            }
            reconcileLocked()
        }
    }

    override fun updateConfig(config: FocusAmbientConfig) {
        synchronized(lock) {
            val normalized = config.normalized()
            val soundChanged = normalized.sound != this.config.sound
            val muteChanged = normalized.muteOnBreak != this.config.muteOnBreak
            val volumeChanged = normalized.volume != this.config.volume
            this.config = normalized
            if (normalized.sound == FocusAmbientSound.OFF) {
                previewActive = false
            }
            if (soundChanged || muteChanged || (volumeChanged && shouldPlayAmbient(activeTimer, normalized))) {
                suppressedByInterruption = false
            }
            reconcileLocked()
        }
    }

    override fun resumeFromInterruption() {
        synchronized(lock) {
            suppressedByInterruption = false
            pausedByTransientFocusLoss = false
            duckMultiplier = 1f
            reconcileLocked()
        }
    }

    override fun startPreview() {
        synchronized(lock) {
            if (config.sound == FocusAmbientSound.OFF) {
                previewActive = false
                reconcileLocked()
                return
            }
            previewActive = true
            suppressedByInterruption = false
            pausedByTransientFocusLoss = false
            duckMultiplier = 1f
            reconcileLocked()
        }
    }

    override fun stopPreview() {
        synchronized(lock) {
            if (!previewActive) return
            previewActive = false
            reconcileLocked()
        }
    }

    override fun release() {
        val outputToRelease: AmbientAudioOutput?
        synchronized(lock) {
            activeTimer = null
            previewActive = false
            desiredPlaying = false
            pausedByTransientFocusLoss = false
            suppressedByInterruption = false
            duckMultiplier = 1f
            playbackGeneration++
            unregisterNoisyReceiverLocked()
            abandonAudioFocusLocked()
            setupJob?.cancel()
            setupJob = null
            fadeOutJob?.cancel()
            fadeOutJob = null
            outputToRelease = activeOutput
            activeOutput = null
            activeSound = null
            currentAppliedGain = 0f
            updatePlaybackStateLocked()
        }
        outputToRelease?.stopAndRelease()
    }

    /** Handles [AudioManager.OnAudioFocusChangeListener] callbacks; exposed as internal for unit tests. */
    internal fun onAudioFocusChange(focusChange: Int) {
        synchronized(lock) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    hasAudioFocus = true
                    duckMultiplier = 1f
                    if (pausedByTransientFocusLoss) {
                        pausedByTransientFocusLoss = false
                        reconcileLocked()
                    } else {
                        applyEffectiveVolumeLocked()
                    }
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    hasAudioFocus = false
                    if (previewActive && !shouldPlayAmbient(activeTimer, config)) {
                        previewActive = false
                        pausedByTransientFocusLoss = false
                        stopPlaybackLocked(abandonFocus = true)
                    } else {
                        pausedByTransientFocusLoss = true
                        // Do NOT abandon audio focus here so AUDIOFOCUS_GAIN is delivered when interruption ends.
                        stopPlaybackLocked(abandonFocus = false)
                    }
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    duckMultiplier = DUCK_VOLUME_MULTIPLIER
                    applyEffectiveVolumeLocked()
                }

                AudioManager.AUDIOFOCUS_LOSS -> {
                    hasAudioFocus = false
                    pausedByTransientFocusLoss = false
                    previewActive = false
                    if (shouldPlayAmbient(activeTimer, config)) {
                        suppressedByInterruption = true
                    }
                    duckMultiplier = 1f
                    stopPlaybackLocked(abandonFocus = true)
                }
            }
        }
    }

    /** Handles [AudioManager.ACTION_AUDIO_BECOMING_NOISY] (e.g. headphones unplugged). */
    internal fun onBecomingNoisy() {
        synchronized(lock) {
            previewActive = false
            if (shouldPlayAmbient(activeTimer, config)) {
                suppressedByInterruption = true
            }
            pausedByTransientFocusLoss = false
            duckMultiplier = 1f
            stopPlaybackLocked(abandonFocus = true)
        }
    }

    private fun shouldPlayEffectiveLocked(): Boolean {
        if (config.sound == FocusAmbientSound.OFF || config.volume <= 0f) return false
        val normalPlay = shouldPlayAmbient(activeTimer, config)
        return (normalPlay || previewActive) && !pausedByTransientFocusLoss && !suppressedByInterruption
    }

    private fun computePlaybackStateLocked(): FocusAmbientPlaybackState {
        if (config.sound == FocusAmbientSound.OFF) {
            return FocusAmbientPlaybackState.OFF
        }
        if (desiredPlaying) {
            return FocusAmbientPlaybackState.PLAYING
        }
        val active = activeTimer
        if (active == null || !active.isRunning) {
            return FocusAmbientPlaybackState.IDLE_DEFERRED
        }
        if (active.phase.isBreak && config.muteOnBreak) {
            return FocusAmbientPlaybackState.MUTED_ON_BREAK
        }
        if (pausedByTransientFocusLoss) {
            return FocusAmbientPlaybackState.TRANSIENT_PAUSED
        }
        if (suppressedByInterruption) {
            return FocusAmbientPlaybackState.INTERRUPTED
        }
        return FocusAmbientPlaybackState.IDLE_DEFERRED
    }

    private fun updatePlaybackStateLocked() {
        _isPreviewActive.value = previewActive && desiredPlaying
        _playbackState.value = computePlaybackStateLocked()
    }

    private fun reconcileLocked() {
        val shouldPlay = shouldPlayEffectiveLocked()

        if (shouldPlay) {
            if (!hasAudioFocus) {
                val granted = requestAudioFocusLocked()
                if (!granted) {
                    if (previewActive && !shouldPlayAmbient(activeTimer, config)) {
                        previewActive = false
                    } else if (shouldPlayAmbient(activeTimer, config)) {
                        suppressedByInterruption = true
                    }
                    stopPlaybackLocked(abandonFocus = false)
                    return
                }
            }
            desiredPlaying = true
            registerNoisyReceiverLocked()
            ensureStaticPlaybackLocked()
            updatePlaybackStateLocked()
        } else {
            stopPlaybackLocked(abandonFocus = !pausedByTransientFocusLoss)
        }
    }

    private fun stopPlaybackLocked(abandonFocus: Boolean) {
        desiredPlaying = false
        unregisterNoisyReceiverLocked()
        if (abandonFocus) {
            abandonAudioFocusLocked()
        }
        playbackGeneration++
        setupJob?.cancel()
        setupJob = null
        val outputToStop = activeOutput
        val startGain = currentAppliedGain
        activeOutput = null
        activeSound = null
        currentAppliedGain = 0f
        if (outputToStop != null) {
            fadeOutAndReleaseLocked(outputToStop, startGain)
        }
        updatePlaybackStateLocked()
    }

    private fun ensureStaticPlaybackLocked() {
        val targetSound = config.sound
        if (targetSound == FocusAmbientSound.OFF) return

        // Already playing the requested soundscape: update hardware volume only.
        if (activeOutput != null && activeSound == targetSound && setupJob?.isActive != true) {
            applyEffectiveVolumeLocked()
            return
        }

        // Already preparing the requested soundscape: let the in-flight setup finish.
        if (setupJob?.isActive == true && activeSound == targetSound) {
            return
        }

        // Start a fresh static loop (or switch soundscapes by fading out the previous track).
        val generation = ++playbackGeneration
        setupJob?.cancel()
        val previousOutput = activeOutput
        val previousGain = currentAppliedGain
        activeOutput = null
        currentAppliedGain = 0f
        if (previousOutput != null) {
            fadeOutAndReleaseLocked(previousOutput, previousGain)
        }
        activeSound = targetSound
        setupJob =
            scope.launch(dispatcher) {
                val selfJob = coroutineContext[Job] ?: return@launch
                startStaticPlayback(selfJob, generation, targetSound)
            }
    }

    private suspend fun startStaticPlayback(
        selfJob: Job,
        generation: Long,
        sound: FocusAmbientSound,
    ) {
        val durations =
            listOf(
                AmbientNoiseSynthesizer.DEFAULT_LOOP_DURATION_SECONDS,
                AmbientNoiseSynthesizer.FALLBACK_LOOP_DURATION_SECONDS,
            )
        var preparedOutput: AmbientAudioOutput? = null

        for (durationSeconds in durations) {
            if (!isGenerationCurrent(generation)) return
            val synth = synthesizerFactory()
            val pcmLoop =
                synth.renderSeamlessLoop(
                    sound = sound,
                    durationSeconds = durationSeconds,
                    loopSampleRate = AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE,
                )
            if (!isGenerationCurrent(generation)) return

            val candidate =
                outputFactory.create(
                    sampleRate = AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE,
                    bufferSizeInBytes = pcmLoop.size * Short.SIZE_BYTES,
                ) ?: continue

            val loaded = candidate.loadStaticBuffer(pcmLoop)
            val looped = loaded && candidate.setLoopPoints(0, pcmLoop.size, LOOP_INFINITE)
            if (!looped) {
                candidate.stopAndRelease()
                continue
            }

            preparedOutput = candidate
            break
        }

        val output = preparedOutput
        if (output == null) {
            synchronized(lock) {
                if (playbackGeneration == generation && setupJob === selfJob) {
                    desiredPlaying = false
                    previewActive = false
                    activeSound = null
                    unregisterNoisyReceiverLocked()
                    abandonAudioFocusLocked()
                    setupJob = null
                    updatePlaybackStateLocked()
                }
            }
            return
        }

        val initialGain = if (fadeDurationMs <= 0) effectiveGain() else 0f
        output.setVolume(initialGain)
        val installed =
            synchronized(lock) {
                if (playbackGeneration != generation || !desiredPlaying || setupJob !== selfJob) {
                    false
                } else {
                    activeOutput = output
                    activeSound = sound
                    currentAppliedGain = initialGain
                    output.play()
                    true
                }
            }
        if (!installed) {
            output.stopAndRelease()
            return
        }

        try {
            if (fadeDurationMs > 0) {
                val steps = (fadeDurationMs / FADE_STEP_MS).coerceAtLeast(1)
                val stepDelayMs = (fadeDurationMs.toLong() / steps).coerceAtLeast(1L)
                for (step in 1..steps) {
                    delay(stepDelayMs)
                    val shouldContinue =
                        synchronized(lock) {
                            if (playbackGeneration != generation || activeOutput !== output || !desiredPlaying) {
                                false
                            } else {
                                val fraction = step.toFloat() / steps.toFloat()
                                val gain = (effectiveGain() * fraction).coerceIn(0f, 1f)
                                output.setVolume(gain)
                                currentAppliedGain = gain
                                true
                            }
                        }
                    if (!shouldContinue) return
                }
            }
        } finally {
            synchronized(lock) {
                if (setupJob === selfJob) {
                    setupJob = null
                }
            }
        }
    }

    private fun fadeOutAndReleaseLocked(
        output: AmbientAudioOutput,
        startGain: Float,
    ) {
        fadeOutJob?.cancel()
        if (fadeDurationMs <= 0 || startGain <= 0f) {
            output.setVolume(0f)
            output.stopAndRelease()
            fadeOutJob = null
            return
        }
        fadeOutJob =
            scope.launch(dispatcher) {
                val selfJob = coroutineContext[Job]
                try {
                    val steps = (fadeDurationMs / FADE_STEP_MS).coerceAtLeast(1)
                    val stepDelayMs = (fadeDurationMs.toLong() / steps).coerceAtLeast(1L)
                    for (step in 1..steps) {
                        delay(stepDelayMs)
                        val remaining = 1f - (step.toFloat() / steps.toFloat())
                        output.setVolume((startGain * remaining).coerceIn(0f, 1f))
                    }
                } finally {
                    output.setVolume(0f)
                    output.stopAndRelease()
                    synchronized(lock) {
                        if (fadeOutJob === selfJob) {
                            fadeOutJob = null
                        }
                    }
                }
            }
    }

    private fun applyEffectiveVolumeLocked() {
        val output = activeOutput ?: return
        if (setupJob?.isActive == true) return
        val gain = effectiveGain()
        output.setVolume(gain)
        currentAppliedGain = gain
    }

    private fun isGenerationCurrent(generation: Long): Boolean = synchronized(lock) { playbackGeneration == generation && desiredPlaying }

    private fun effectiveGain(): Float = (config.volume * duckMultiplier).coerceIn(0f, 1f)

    private fun requestAudioFocusLocked(): Boolean {
        val am = audioManager ?: return true
        val attrs =
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        val req =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { change -> onAudioFocusChange(change) }
                .build()
        val result = runCatching { am.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        return if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            audioFocusRequest = req
            hasAudioFocus = true
            true
        } else {
            hasAudioFocus = false
            false
        }
    }

    private fun abandonAudioFocusLocked() {
        val req = audioFocusRequest
        audioFocusRequest = null
        hasAudioFocus = false
        if (req != null) {
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
        }
    }

    private fun registerNoisyReceiverLocked() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            ContextCompat.registerReceiver(context, noisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiverLocked() {
        if (!noisyReceiverRegistered) return
        noisyReceiverRegistered = false
        runCatching { context.unregisterReceiver(noisyReceiver) }
    }

    companion object {
        internal const val DUCK_VOLUME_MULTIPLIER = 0.25f
        internal const val LOOP_INFINITE = -1
        private const val FADE_STEP_MS = 15
    }
}
