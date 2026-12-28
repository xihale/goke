package app.goke.focus

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Lightweight, real-time procedural PCM synthesizer for focus ambient soundscapes.
 *
 * Generates continuous, gapless, non-repetitive 16-bit mono PCM at [SAMPLE_RATE] Hz with
 * sample-accurate gain slewing and fade-in/fade-out envelopes to prevent clicks.
 */
class AmbientNoiseSynthesizer(
    private val random: Random = Random.Default,
    private val sampleRate: Int = SAMPLE_RATE,
) {
    // Paul Kellet 7-stage pink noise filter state
    private var p0 = 0f
    private var p1 = 0f
    private var p2 = 0f
    private var p3 = 0f
    private var p4 = 0f
    private var p5 = 0f
    private var p6 = 0f

    // Brown noise leaky integrator state
    private var brown = 0f

    // Soft rain state (filtered rain bed + resonant droplet impulses + slow swell)
    private var rainLow = 0f
    private var rainHigh = 0f
    private var rainPrevWhite = 0f
    private var dropEnv = 0f
    private var dropPhase = 0f
    private var dropFreqRad = 0f
    private var rainSwellPhase = 0.0

    // Wind state (dual-LFO modulated 2-pole low-pass filter)
    private var windLp1 = 0f
    private var windLp2 = 0f
    private var windLfo1 = 0.0
    private var windLfo2 = 1.7

    // Smooth gain and fade envelope state
    private var currentEnvelope = 0f
    private var currentGain = 0f

    /** Resets envelope to 0 so the next rendered frames fade in smoothly over [fadeDurationMs]. */
    fun resetEnvelope(initialGain: Float = 0f) {
        currentEnvelope = 0f
        currentGain = initialGain.coerceIn(0f, 1f)
    }

    /** Current envelope value in [0f, 1f]. Exposed for fade-out completion checks and tests. */
    val envelope: Float
        get() = currentEnvelope

    /**
     * Fills [buffer] with [count] 16-bit mono PCM samples for [sound].
     *
     * @param targetEnvelope 1f when playing, 0f when fading out to pause/stop.
     * @param targetGain effective volume multiplier (user volume * duck factor), clamped to [0f, 1f].
     * @param fadeDurationMs duration of fade-in/fade-out ramp in milliseconds.
     * @return true if [currentEnvelope] has reached [targetEnvelope] by the end of the buffer.
     */
    fun render(
        sound: FocusAmbientSound,
        buffer: ShortArray,
        count: Int = buffer.size,
        targetEnvelope: Float = 1f,
        targetGain: Float = 1f,
        fadeDurationMs: Int = DEFAULT_FADE_DURATION_MS,
    ): Boolean {
        val clampedCount = count.coerceIn(0, buffer.size)
        val clampedTargetEnv = targetEnvelope.coerceIn(0f, 1f)
        val clampedTargetGain = targetGain.coerceIn(0f, 1f)
        val fadeSamples = ((sampleRate.toLong() * fadeDurationMs.coerceAtLeast(1)) / 1000L).coerceAtLeast(1L)
        val envStep = 1f / fadeSamples.toFloat()
        val gainSlewSamples = ((sampleRate.toLong() * GAIN_SLEW_MS) / 1000L).coerceAtLeast(1L)
        val gainStep = 1f / gainSlewSamples.toFloat()

        if (sound == FocusAmbientSound.OFF) {
            for (i in 0 until clampedCount) {
                buffer[i] = 0
            }
            currentEnvelope = 0f
            return true
        }

        for (i in 0 until clampedCount) {
            currentEnvelope = approach(currentEnvelope, clampedTargetEnv, envStep)
            currentGain = approach(currentGain, clampedTargetGain, gainStep)
            val raw = nextSample(sound, sampleRate)
            val scaled = (raw * currentEnvelope * currentGain).coerceIn(-1f, 1f)
            buffer[i] = (scaled * Short.MAX_VALUE).toInt().toShort()
        }
        return currentEnvelope == clampedTargetEnv
    }

    /**
     * Pre-renders a seamless, loopable 16-bit mono PCM buffer for [sound] at [loopSampleRate] Hz.
     *
     * Uses an equal-power (cosine/sine) overlap-add cross-fade blending an extra tail into the head
     * so that the loop wrap-around boundary (`last -> first`) is sample-continuous and maintains
     * constant RMS power without audible clicks or volume dips.
     */
    fun renderSeamlessLoop(
        sound: FocusAmbientSound,
        durationSeconds: Int = DEFAULT_LOOP_DURATION_SECONDS,
        crossfadeMs: Int = DEFAULT_CROSSFADE_MS,
        loopSampleRate: Int = LOOP_SAMPLE_RATE,
    ): ShortArray {
        val safeRate = loopSampleRate.coerceAtLeast(8_000)
        val safeDuration = durationSeconds.coerceAtLeast(1)
        val loopSamples = safeRate * safeDuration
        val output = ShortArray(loopSamples)
        if (sound == FocusAmbientSound.OFF) {
            return output
        }

        val requestedCrossfade = ((safeRate.toLong() * crossfadeMs.coerceAtLeast(1)) / 1000L).toInt()
        val crossfadeSamples = requestedCrossfade.coerceIn(1, (loopSamples / 4).coerceAtLeast(1))

        // Warm up IIR filter state so the loop starts in steady state.
        val warmupSamples = (safeRate / 2).coerceAtLeast(1)
        for (i in 0 until warmupSamples) {
            nextSample(sound, safeRate)
        }

        // Capture head samples for equal-power cross-fading with the post-loop tail.
        val head = FloatArray(crossfadeSamples)
        for (i in 0 until crossfadeSamples) {
            head[i] = nextSample(sound, safeRate)
        }

        // Render interior samples directly into the output PCM buffer.
        for (i in crossfadeSamples until loopSamples) {
            val raw = nextSample(sound, safeRate).coerceIn(-1f, 1f)
            output[i] = (raw * Short.MAX_VALUE).toInt().toShort()
        }

        // Blend the continuous post-loop tail into the head using equal-power gains:
        // at i = 0, cos(0) = 1, sin(0) = 0 -> output[0] == tail[0], directly following output[loopSamples - 1].
        val halfPi = PI / 2.0
        for (i in 0 until crossfadeSamples) {
            val tailSample = nextSample(sound, safeRate)
            val angle = (i.toDouble() / crossfadeSamples.toDouble()) * halfPi
            val blended =
                (tailSample * cos(angle).toFloat() + head[i] * sin(angle).toFloat())
                    .coerceIn(-1f, 1f)
            output[i] = (blended * Short.MAX_VALUE).toInt().toShort()
        }

        return output
    }

    private fun nextSample(
        sound: FocusAmbientSound,
        activeSampleRate: Int,
    ): Float =
        when (sound) {
            FocusAmbientSound.OFF -> 0f
            FocusAmbientSound.WHITE_NOISE -> nextWhiteSample()
            FocusAmbientSound.PINK_NOISE -> nextPinkSample()
            FocusAmbientSound.BROWN_NOISE -> nextBrownSample()
            FocusAmbientSound.SOFT_RAIN -> nextSoftRainSample(activeSampleRate)
            FocusAmbientSound.WIND -> nextWindSample(activeSampleRate)
        }

    private fun nextWhiteUnit(): Float = random.nextFloat() * 2f - 1f

    /** Soft triangular-PDF white noise attenuated to comfortable listening level. */
    private fun nextWhiteSample(): Float = (nextWhiteUnit() + nextWhiteUnit()) * 0.14f

    /** Paul Kellet 7-stage IIR pink noise (-3 dB/octave). */
    private fun nextPinkSample(): Float {
        val white = nextWhiteUnit()
        p0 = 0.99886f * p0 + white * 0.0555179f
        p1 = 0.99332f * p1 + white * 0.0750759f
        p2 = 0.96900f * p2 + white * 0.1538520f
        p3 = 0.86650f * p3 + white * 0.3104856f
        p4 = 0.55000f * p4 + white * 0.5329522f
        p5 = -0.7616f * p5 - white * 0.0168980f
        val pink = p0 + p1 + p2 + p3 + p4 + p5 + p6 + white * 0.5362f
        p6 = white * 0.115926f
        return tanh((pink * 0.065f).toDouble()).toFloat()
    }

    /** Leaky integrator brown noise (-6 dB/octave) for warm low-frequency masking. */
    private fun nextBrownSample(): Float {
        val white = nextWhiteUnit()
        brown = (brown + 0.02f * white) / 1.02f
        return tanh((brown * 3.4f).toDouble()).toFloat() * 0.72f
    }

    /** Layered rain bed (band-shaped pink noise) + sparse soft droplet pings + slow organic swell. */
    private fun nextSoftRainSample(activeSampleRate: Int): Float {
        val white = nextWhiteUnit()
        val pink = nextPinkSample()
        // High-pass shimmer mixed with warm pink rain bed
        val hp = (white - rainPrevWhite) * 0.25f
        rainPrevWhite = white
        rainHigh += 0.12f * (hp - rainHigh)
        rainLow += 0.04f * (pink - rainLow)

        // Occasional soft water droplet impulse
        if (dropEnv < 0.002f && random.nextFloat() < DROPLET_TRIGGER_PROBABILITY) {
            dropEnv = 0.08f + random.nextFloat() * 0.14f
            dropPhase = 0f
            val freqHz = 900f + random.nextFloat() * 1_600f
            dropFreqRad = (2.0 * PI * freqHz / activeSampleRate).toFloat()
        }
        val droplet =
            if (dropEnv >= 0.0005f) {
                dropPhase += dropFreqRad
                dropEnv *= 0.9965f
                sin(dropPhase.toDouble()).toFloat() * dropEnv
            } else {
                dropEnv = 0f
                0f
            }

        rainSwellPhase += (2.0 * PI * 0.055) / activeSampleRate
        if (rainSwellPhase > TWO_PI) rainSwellPhase -= TWO_PI
        val swell = 0.86f + 0.14f * sin(rainSwellPhase).toFloat()

        val mix = (rainLow * 0.75f + pink * 0.35f + rainHigh * 0.28f + droplet) * swell
        return tanh((mix * 1.15f).toDouble()).toFloat() * 0.78f
    }

    /** Dual-LFO modulated resonant low-pass noise producing gentle, non-repetitive wind gusts. */
    private fun nextWindSample(activeSampleRate: Int): Float {
        val white = nextWhiteUnit()
        windLfo1 += (2.0 * PI * 0.067) / activeSampleRate
        windLfo2 += (2.0 * PI * 0.113) / activeSampleRate
        if (windLfo1 > TWO_PI) windLfo1 -= TWO_PI
        if (windLfo2 > TWO_PI) windLfo2 -= TWO_PI

        val gust = 0.5f + 0.32f * sin(windLfo1).toFloat() + 0.18f * sin(windLfo2).toFloat()
        // Smoothly sweep cutoff alpha between ~0.015 (deep hush) and ~0.095 (airy gust)
        val alpha = (0.015f + gust * 0.08f).coerceIn(0.01f, 0.15f)
        windLp1 += alpha * (white - windLp1)
        windLp2 += alpha * (windLp1 - windLp2)

        val amp = 0.45f + 0.55f * gust
        return tanh((windLp2 * 2.8f * amp).toDouble()).toFloat() * 0.75f
    }

    private fun approach(
        current: Float,
        target: Float,
        step: Float,
    ): Float =
        when {
            current < target -> (current + step).coerceAtMost(target)
            current > target -> (current - step).coerceAtLeast(target)
            else -> target
        }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val LOOP_SAMPLE_RATE = 22_050
        const val DEFAULT_LOOP_DURATION_SECONDS = 12
        const val FALLBACK_LOOP_DURATION_SECONDS = 8
        const val DEFAULT_CROSSFADE_MS = 500
        const val DEFAULT_FADE_DURATION_MS = 250
        private const val GAIN_SLEW_MS = 50L
        private const val DROPLET_TRIGGER_PROBABILITY = 0.00045f
        private const val TWO_PI = 2.0 * PI
    }
}
