package app.goke.focus

import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState

/**
 * Procedurally synthesized ambient soundscapes available during focus sessions.
 * All non-OFF profiles are synthesized procedurally via [AmbientNoiseSynthesizer] with zero bundled audio assets.
 */
enum class FocusAmbientSound {
    OFF,
    WHITE_NOISE,
    PINK_NOISE,
    BROWN_NOISE,
    SOFT_RAIN,
    WIND,
}

/**
 * Observable live playback state of [FocusAmbientAudio].
 */
enum class FocusAmbientPlaybackState {
    /** Ambient sound is disabled ([FocusAmbientSound.OFF]). */
    OFF,

    /** A soundscape is selected, but the focus timer is idle or paused and preview is not active. */
    IDLE_DEFERRED,

    /** Ambient audio is actively playing (either for a running focus session or sheet preview). */
    PLAYING,

    /** Playback was stopped by permanent audio focus loss or becoming noisy and awaits user resume. */
    INTERRUPTED,

    /** Playback is temporarily paused due to transient audio focus loss and will auto-resume on gain. */
    TRANSIENT_PAUSED,

    /** Playback is muted because the Pomodoro timer is in a break phase with mute-on-break enabled. */
    MUTED_ON_BREAK,
}

/**
 * Persisted user preferences for focus timer ambient audio playback.
 */
data class FocusAmbientConfig(
    val sound: FocusAmbientSound = FocusAmbientSound.OFF,
    val volume: Float = DEFAULT_VOLUME,
    val muteOnBreak: Boolean = true,
) {
    fun normalized(): FocusAmbientConfig = copy(volume = volume.coerceIn(0f, 1f))

    companion object {
        const val DEFAULT_VOLUME = 0.5f
    }
}

/**
 * Pure policy determining whether ambient audio should be actively playing for the given timer state and config.
 */
internal fun shouldPlayAmbient(
    active: FocusTimerState?,
    config: FocusAmbientConfig,
): Boolean {
    if (active == null || !active.isRunning) return false
    if (config.sound == FocusAmbientSound.OFF) return false
    if (config.volume <= 0f) return false
    if (active.phase == FocusPhase.BREAK && config.muteOnBreak) return false
    return true
}
