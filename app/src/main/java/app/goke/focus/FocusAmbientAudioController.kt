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
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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
 * Abstraction over Android [AudioTrack] so [FocusAmbientAudioController] can be verified
 * deterministically in JVM/Robolectric unit tests without audio hardware.
 */
interface AmbientAudioOutput {
    fun play()

    fun write(
        buffer: ShortArray,
        offset: Int,
        size: Int,
    ): Int

    fun stopAndRelease()
}

/** Factory creating a streaming 16-bit mono PCM [AmbientAudioOutput]. */
fun interface AmbientAudioOutputFactory {
    fun create(sampleRate: Int): AmbientAudioOutput?
}

/**
 * Real Android [AudioTrack] output configured with [AudioAttributes.USAGE_MEDIA] and
 * [AudioAttributes.CONTENT_TYPE_MUSIC] in streaming mode for gapless playback.
 */
private class AndroidAudioTrackOutput(
    private val track: AudioTrack,
) : AmbientAudioOutput {
    override fun play() {
        runCatching { track.play() }
    }

    override fun write(
        buffer: ShortArray,
        offset: Int,
        size: Int,
    ): Int =
        runCatching {
            track.write(buffer, offset, size, AudioTrack.WRITE_BLOCKING)
        }.getOrDefault(-1)

    override fun stopAndRelease() {
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        }
        runCatching { track.release() }
    }

    companion object {
        fun create(sampleRate: Int): AmbientAudioOutput? =
            runCatching {
                val minBufBytes =
                    AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                if (minBufBytes <= 0) return null
                val targetBufBytes = maxOf(minBufBytes * 2, FocusAmbientAudioController.CHUNK_SAMPLES * 2 * 4)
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
                        .setBufferSizeInBytes(targetBufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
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
    private val synthesizerFactory: () -> AmbientNoiseSynthesizer = { AmbientNoiseSynthesizer() },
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
    private var playbackJob: Job? = null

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

    internal val isPlaying: Boolean
        get() = synchronized(lock) { desiredPlaying && playbackJob?.isActive == true }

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
        synchronized(lock) {
            activeTimer = null
            previewActive = false
            desiredPlaying = false
            pausedByTransientFocusLoss = false
            suppressedByInterruption = false
            duckMultiplier = 1f
            unregisterNoisyReceiverLocked()
            abandonAudioFocusLocked()
            playbackJob?.cancel()
            playbackJob = null
            updatePlaybackStateLocked()
        }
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
        if (config.sound == FocusAmbientSound.OFF) return false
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
        if (active.phase == FocusPhase.BREAK && config.muteOnBreak) {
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
            ensurePlaybackLoopLocked()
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
        updatePlaybackStateLocked()
        // If playbackJob is active, it will render a smooth fade-out tail and then stopAndRelease() the AudioTrack.
    }

    private fun ensurePlaybackLoopLocked() {
        if (playbackJob?.isActive == true) return
        playbackJob =
            scope.launch(dispatcher) {
                val selfJob = coroutineContext[Job] ?: return@launch
                runPlaybackLoop(selfJob)
            }
    }

    private fun runPlaybackLoop(selfJob: Job) {
        val output = outputFactory.create(AmbientNoiseSynthesizer.SAMPLE_RATE)
        if (output == null) {
            synchronized(lock) {
                if (playbackJob === selfJob) {
                    desiredPlaying = false
                    previewActive = false
                    unregisterNoisyReceiverLocked()
                    abandonAudioFocusLocked()
                    playbackJob = null
                    updatePlaybackStateLocked()
                }
            }
            return
        }

        val synth = synthesizerFactory()
        val buffer = ShortArray(CHUNK_SAMPLES)
        var lastActiveSound = config.sound.takeIf { it != FocusAmbientSound.OFF } ?: FocusAmbientSound.WHITE_NOISE
        synth.resetEnvelope(initialGain = effectiveGain())

        try {
            output.play()
            while (scope.isActive && selfJob.isActive) {
                val playing = desiredPlaying
                val currentSound = config.sound
                if (currentSound != FocusAmbientSound.OFF) {
                    lastActiveSound = currentSound
                }
                val renderSound = if (playing) currentSound else lastActiveSound
                val targetEnv = if (playing && currentSound != FocusAmbientSound.OFF) 1f else 0f
                val reachedTarget =
                    synth.render(
                        sound = renderSound,
                        buffer = buffer,
                        count = CHUNK_SAMPLES,
                        targetEnvelope = targetEnv,
                        targetGain = effectiveGain(),
                        fadeDurationMs = fadeDurationMs,
                    )
                val written = output.write(buffer, 0, CHUNK_SAMPLES)
                if (written < 0) {
                    break
                }
                if (targetEnv == 0f && reachedTarget) {
                    // Fade-out tail finished; exit cleanly unless playback was resumed during the last chunk.
                    if (!desiredPlaying) {
                        break
                    }
                }
            }
        } finally {
            output.stopAndRelease()
            synchronized(lock) {
                if (playbackJob === selfJob) {
                    playbackJob = null
                    if (desiredPlaying && shouldPlayEffectiveLocked()) {
                        ensurePlaybackLoopLocked()
                    }
                }
            }
        }
    }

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
        internal const val CHUNK_SAMPLES = 2048
        internal const val DUCK_VOLUME_MULTIPLIER = 0.25f
    }
}
