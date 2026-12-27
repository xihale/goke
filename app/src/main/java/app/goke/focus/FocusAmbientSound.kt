package app.goke.focus

import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState

/**
 * Procedurally synthesized ambient soundscapes available during focus sessions.
 * All non-OFF profiles are rendered in real time via [AmbientNoiseSynthesizer] with zero bundled audio assets.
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
    if (active.phase == FocusPhase.BREAK && config.muteOnBreak) return false
    return true
}
