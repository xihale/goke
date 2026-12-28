package app.goke.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class AmbientNoiseSynthesizerTest {
    @Test
    fun offSoundscapeRendersPureSilence() {
        val synth = AmbientNoiseSynthesizer(random = Random(42))
        val buffer = ShortArray(2048) { 123 }
        val reached = synth.render(FocusAmbientSound.OFF, buffer, targetEnvelope = 1f, targetGain = 1f)
        assertTrue(reached)
        assertEquals(0f, synth.envelope, 1e-6f)
        assertTrue("OFF must produce all-zero samples", buffer.all { it == 0.toShort() })
    }

    @Test
    fun allFiveSoundscapesProduceNonSilentBoundedNonConstantPcm() {
        val activeSounds = FocusAmbientSound.entries.filter { it != FocusAmbientSound.OFF }
        assertEquals(5, activeSounds.size)

        for (sound in activeSounds) {
            val synth = AmbientNoiseSynthesizer(random = Random(1337))
            synth.resetEnvelope(initialGain = 0.8f)
            // Render ~0.5s so fade-in finishes and filters settle
            val totalSamples = AmbientNoiseSynthesizer.SAMPLE_RATE / 2
            val buffer = ShortArray(totalSamples)
            synth.render(
                sound = sound,
                buffer = buffer,
                targetEnvelope = 1f,
                targetGain = 0.8f,
                fadeDurationMs = 250,
            )

            // Inspect the steady-state tail (second half)
            val tailStart = totalSamples / 2
            var sumSq = 0.0
            var peak = 0
            val distinct = HashSet<Short>()
            for (i in tailStart until totalSamples) {
                val sample = buffer[i].toInt()
                val mag = abs(sample)
                if (mag > peak) peak = mag
                sumSq += sample.toDouble() * sample.toDouble()
                distinct += buffer[i]
            }
            val rms = sqrt(sumSq / (totalSamples - tailStart))

            assertTrue("$sound must be non-silent (rms=$rms)", rms > 80.0)
            assertTrue("$sound must be bounded within 16-bit PCM (peak=$peak)", peak in 100..Short.MAX_VALUE)
            assertTrue("$sound must be non-constant (distinct=${distinct.size})", distinct.size > 50)
        }
    }

    @Test
    fun fadeInAndFadeOutRampsPreventClicks() {
        val synth = AmbientNoiseSynthesizer(random = Random(7))
        synth.resetEnvelope(initialGain = 1f)

        // First 2048 samples (~46ms of a 250ms fade-in) should not yet reach full envelope
        val fadeInChunk = ShortArray(2048)
        val reachedAfterOneChunk =
            synth.render(
                sound = FocusAmbientSound.WHITE_NOISE,
                buffer = fadeInChunk,
                targetEnvelope = 1f,
                targetGain = 1f,
                fadeDurationMs = 250,
            )
        assertFalse("Fade-in must take longer than one 46ms chunk", reachedAfterOneChunk)
        assertTrue("Envelope should be partially ramped", synth.envelope in 0.1f..0.3f)
        // First few samples near zero
        assertTrue("First sample should start near zero", abs(fadeInChunk[0].toInt()) < 32)

        // Complete the 250ms fade-in
        val remainingFadeIn = ShortArray(12_000)
        val reachedFull =
            synth.render(
                sound = FocusAmbientSound.WHITE_NOISE,
                buffer = remainingFadeIn,
                targetEnvelope = 1f,
                targetGain = 1f,
                fadeDurationMs = 250,
            )
        assertTrue("Envelope should reach 1f after 250ms", reachedFull)
        assertEquals(1f, synth.envelope, 1e-6f)

        // Now fade out over 250ms
        val fadeOutChunk = ShortArray(2048)
        val reachedZeroEarly =
            synth.render(
                sound = FocusAmbientSound.WHITE_NOISE,
                buffer = fadeOutChunk,
                targetEnvelope = 0f,
                targetGain = 1f,
                fadeDurationMs = 250,
            )
        assertFalse("Fade-out must ramp gradually across chunks", reachedZeroEarly)
        assertTrue("Envelope should decrease during fade-out", synth.envelope in 0.7f..0.9f)

        val tailFadeOut = ShortArray(12_000)
        val reachedZero =
            synth.render(
                sound = FocusAmbientSound.WHITE_NOISE,
                buffer = tailFadeOut,
                targetEnvelope = 0f,
                targetGain = 1f,
                fadeDurationMs = 250,
            )
        assertTrue("Envelope should reach 0f after 250ms fade-out", reachedZero)
        assertEquals(0f, synth.envelope, 1e-6f)
        assertEquals("Final sample after fade-out must be silent", 0.toShort(), tailFadeOut.last())
    }

    @Test
    fun brownNoiseIsSmootherThanWhiteNoise() {
        val whiteSynth = AmbientNoiseSynthesizer(random = Random(99))
        val brownSynth = AmbientNoiseSynthesizer(random = Random(99))
        val whiteBuf = ShortArray(16_384)
        val brownBuf = ShortArray(16_384)
        whiteSynth.resetEnvelope(initialGain = 1f)
        brownSynth.resetEnvelope(initialGain = 1f)
        whiteSynth.render(FocusAmbientSound.WHITE_NOISE, whiteBuf, targetEnvelope = 1f, targetGain = 1f, fadeDurationMs = 10)
        brownSynth.render(FocusAmbientSound.BROWN_NOISE, brownBuf, targetEnvelope = 1f, targetGain = 1f, fadeDurationMs = 10)

        fun normalizedRoughness(buf: ShortArray): Double {
            var diffSq = 0.0
            var valSq = 0.0
            for (i in 1024 until buf.size) {
                val cur = buf[i].toDouble()
                val prev = buf[i - 1].toDouble()
                val d = cur - prev
                diffSq += d * d
                valSq += cur * cur
            }
            return sqrt(diffSq / valSq.coerceAtLeast(1.0))
        }

        val whiteRoughness = normalizedRoughness(whiteBuf)
        val brownRoughness = normalizedRoughness(brownBuf)
        assertTrue(
            "Brown noise ($brownRoughness) should have much lower sample-to-sample roughness than white noise ($whiteRoughness)",
            brownRoughness < whiteRoughness * 0.25,
        )
    }

    @Test
    fun seamlessLoopForOffReturnsPureSilence() {
        val synth = AmbientNoiseSynthesizer(random = Random(42))
        val loop = synth.renderSeamlessLoop(FocusAmbientSound.OFF, durationSeconds = 1)
        assertEquals(AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE, loop.size)
        assertTrue("OFF loop must produce all-zero samples", loop.all { it == 0.toShort() })
    }

    @Test
    fun seamlessLoopProducesBoundedNonSilentSmoothlyCrossfadedPcmForAllFiveSoundscapes() {
        val activeSounds = FocusAmbientSound.entries.filter { it != FocusAmbientSound.OFF }
        assertEquals(5, activeSounds.size)

        val expectedSamples =
            AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE * AmbientNoiseSynthesizer.DEFAULT_LOOP_DURATION_SECONDS
        val crossfadeSamples =
            (AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE * AmbientNoiseSynthesizer.DEFAULT_CROSSFADE_MS) / 1000
        assertTrue("Static PCM buffer must stay under 1 MB", expectedSamples * Short.SIZE_BYTES < 1_000_000)

        for (sound in activeSounds) {
            val synth = AmbientNoiseSynthesizer(random = Random(2026))
            val loop = synth.renderSeamlessLoop(sound)
            assertEquals("$sound loop length must match 12s at 22,050 Hz", expectedSamples, loop.size)

            var sumSq = 0.0
            var peak = 0
            val distinct = HashSet<Short>()
            for (sample in loop) {
                val value = sample.toInt()
                val mag = abs(value)
                if (mag > peak) peak = mag
                sumSq += value.toDouble() * value.toDouble()
                if (distinct.size < 200) distinct += sample
            }
            val rms = sqrt(sumSq / loop.size)

            assertTrue("$sound loop must be non-silent (rms=$rms)", rms > 80.0)
            assertTrue("$sound loop must be bounded within 16-bit PCM (peak=$peak)", peak in 100..Short.MAX_VALUE)
            assertTrue("$sound loop must be non-constant (distinct=${distinct.size})", distinct.size > 50)

            // Verify equal-power crossfade maintains steady energy across the seam without a dip
            var headSumSq = 0.0
            for (i in 0 until crossfadeSamples) {
                val v = loop[i].toDouble()
                headSumSq += v * v
            }
            val headRms = sqrt(headSumSq / crossfadeSamples)
            assertTrue(
                "$sound cross-fade region RMS ($headRms) should stay close to overall RMS ($rms)",
                headRms in (rms * 0.45)..(rms * 1.65),
            )

            // Verify wrap-around boundary discontinuity (last -> first) is bounded like interior steps
            var maxInteriorStep = 0
            for (i in crossfadeSamples until (crossfadeSamples + 4096)) {
                val step = abs(loop[i].toInt() - loop[i - 1].toInt())
                if (step > maxInteriorStep) maxInteriorStep = step
            }
            val seamStep = abs(loop.first().toInt() - loop.last().toInt())
            assertTrue(
                "$sound wrap-around seam step ($seamStep) should be smooth relative to interior max step ($maxInteriorStep)",
                seamStep <= maxInteriorStep.coerceAtLeast(1) * 2,
            )
        }
    }
}
