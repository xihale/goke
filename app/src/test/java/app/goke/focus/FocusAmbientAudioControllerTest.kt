package app.goke.focus

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import app.goke.SmokeTestApp
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class FocusAmbientAudioControllerTest {
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()
    private val scopes = mutableListOf<CoroutineScope>()

    private class FakeAudioOutput(
        val sampleRate: Int,
        val bufferSizeInBytes: Int,
        private val failLoad: Boolean = false,
        private val failLoopPoints: Boolean = false,
    ) : AmbientAudioOutput {
        val loadCount = AtomicInteger(0)
        val loadedFrames = AtomicInteger(0)
        val nonZeroSamples = AtomicLong(0)
        val loopPointCalls = AtomicInteger(0)
        val loopStart = AtomicInteger(-1)
        val loopEnd = AtomicInteger(-1)
        val loopCount = AtomicInteger(0)
        val playCount = AtomicInteger(0)
        val releaseCount = AtomicInteger(0)
        val volumeHistory = CopyOnWriteArrayList<Float>()
        val lastVolume = AtomicReference<Float?>(null)

        override fun loadStaticBuffer(buffer: ShortArray): Boolean {
            loadCount.incrementAndGet()
            if (failLoad) return false
            loadedFrames.set(buffer.size)
            var nonZero = 0L
            for (sample in buffer) {
                if (sample != 0.toShort()) nonZero++
            }
            nonZeroSamples.set(nonZero)
            return true
        }

        override fun setLoopPoints(
            startInFrames: Int,
            endInFrames: Int,
            loopCount: Int,
        ): Boolean {
            loopPointCalls.incrementAndGet()
            if (failLoopPoints) return false
            loopStart.set(startInFrames)
            loopEnd.set(endInFrames)
            this.loopCount.set(loopCount)
            return true
        }

        override fun setVolume(gain: Float) {
            volumeHistory += gain
            lastVolume.set(gain)
        }

        override fun play() {
            playCount.incrementAndGet()
        }

        override fun stopAndRelease() {
            releaseCount.incrementAndGet()
        }
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        app.focusTimer.cancelActive()
    }

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }

    private fun waitUntil(
        timeoutMs: Long = 2_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L)
        }
    }

    @Test
    fun shouldPlayAmbientPolicyCoversAllTimerAndConfigStates() {
        val workRunning =
            FocusTimerState(
                taskId = "t1",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 1_000L,
            )
        val workPaused = workRunning.pause(2_000L)
        val breakRunning = workRunning.copy(phase = FocusPhase.BREAK)
        val longBreakRunning = workRunning.copy(phase = FocusPhase.LONG_BREAK)

        val rainMuteBreak = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.7f, muteOnBreak = true)
        val rainKeepBreak = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.7f, muteOnBreak = false)
        val offConfig = FocusAmbientConfig(FocusAmbientSound.OFF, 0.7f, muteOnBreak = true)
        val zeroVolumeConfig = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0f, muteOnBreak = true)
        val negativeVolumeConfig = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, -0.2f, muteOnBreak = true)

        assertFalse(shouldPlayAmbient(null, rainMuteBreak))
        assertFalse(shouldPlayAmbient(workRunning, offConfig))
        assertFalse(shouldPlayAmbient(workRunning, zeroVolumeConfig))
        assertFalse(shouldPlayAmbient(workRunning, negativeVolumeConfig))
        assertTrue(shouldPlayAmbient(workRunning, rainMuteBreak))
        assertFalse(shouldPlayAmbient(workPaused, rainMuteBreak))
        assertFalse(shouldPlayAmbient(breakRunning, rainMuteBreak))
        assertTrue(shouldPlayAmbient(breakRunning, rainKeepBreak))
        assertFalse(shouldPlayAmbient(longBreakRunning, rainMuteBreak))
        assertTrue(shouldPlayAmbient(longBreakRunning, rainKeepBreak))
    }

    @Test
    fun settingsStorePersistsAmbientSoundVolumeAndMuteOnBreak() {
        val sp = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        sp.edit().clear().commit()

        val store1 = SettingsStore(app)
        assertEquals(FocusAmbientSound.OFF, store1.value.focusAmbientSound)
        assertEquals(FocusAmbientConfig.DEFAULT_VOLUME, store1.value.focusAmbientVolume, 1e-4f)
        assertTrue(store1.value.focusAmbientMuteOnBreak)

        store1.update {
            it.copy(
                focusAmbientSound = FocusAmbientSound.SOFT_RAIN,
                focusAmbientVolume = 0.72f,
                focusAmbientMuteOnBreak = false,
            )
        }

        val store2 = SettingsStore(app)
        assertEquals(FocusAmbientSound.SOFT_RAIN, store2.value.focusAmbientSound)
        assertEquals(0.72f, store2.value.focusAmbientVolume, 1e-4f)
        assertFalse(store2.value.focusAmbientMuteOnBreak)
        assertEquals(
            FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.72f, muteOnBreak = false),
            store2.value.focusAmbientConfig,
        )

        // Volume clamping bounds check
        store2.update { it.copy(focusAmbientVolume = 2.5f) }
        assertEquals(1f, store2.value.focusAmbientVolume, 1e-4f)
        store2.update { it.copy(focusAmbientVolume = -0.3f) }
        assertEquals(0f, store2.value.focusAmbientVolume, 1e-4f)
    }

    @Test
    fun timerLifecycleStartsPausesResumesMutesBreakAndStopsAudioCleanly() =
        runBlocking {
            val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
            val controller =
                FocusAmbientAudioController(
                    context = app,
                    scope = newScope(),
                    initialConfig = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.65f, muteOnBreak = true),
                    dispatcher = Dispatchers.Default,
                    outputFactory =
                        AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                            FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                        },
                    synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(123)) },
                    fadeDurationMs = 20,
                )
            val now = AtomicLong(10_000L)
            val manager =
                FocusTimerManager(
                    context = app,
                    repo = app.repo,
                    scope = newScope(),
                    uiActive = MutableStateFlow(false),
                    alarmScheduler =
                        object : FocusAlarmScheduler {
                            override fun schedule(triggerAtMs: Long) = Unit

                            override fun cancel() = Unit
                        },
                    clock = now::get,
                    ambientAudio = controller,
                )

            // 1. Start work session -> AudioTrack loads static loop once and plays
            manager.start(
                taskId = "t-audio",
                taskTitle = "Study",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 25,
            )
            waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
            assertTrue("Ambient audio should be playing while work session runs", controller.isPlaying)
            assertEquals(1, outputs[0].playCount.get())
            assertEquals(1, outputs[0].loadCount.get())
            assertEquals(1, outputs[0].loopPointCalls.get())
            assertEquals(0, outputs[0].loopStart.get())
            assertEquals(outputs[0].loadedFrames.get(), outputs[0].loopEnd.get())
            assertEquals(-1, outputs[0].loopCount.get())
            assertTrue(outputs[0].nonZeroSamples.get() > 100L)

            // 2. Pause -> fades out and releases AudioTrack
            now.addAndGet(10_000L)
            manager.togglePauseResume()
            waitUntil { outputs[0].releaseCount.get() == 1 }
            assertFalse("Ambient audio must pause when timer pauses", controller.isPlaying)
            assertEquals(1, outputs[0].releaseCount.get())

            // 3. Resume -> starts a fresh AudioTrack
            now.addAndGet(5_000L)
            manager.togglePauseResume()
            waitUntil { outputs.size >= 2 && outputs[1].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
            assertTrue("Ambient audio must resume when timer resumes", controller.isPlaying)

            // 4. Cancel -> stops and releases AudioTrack
            manager.cancelActive()
            waitUntil { outputs[1].releaseCount.get() == 1 }
            assertFalse("Ambient audio must stop on cancel", controller.isPlaying)

            // 5. Start BREAK with muteOnBreak = true -> stays silent
            val countBeforeBreak = outputs.size
            manager.start(
                taskId = "t-audio",
                taskTitle = "Break",
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                breakMinutes = 5,
                phase = FocusPhase.BREAK,
            )
            Thread.sleep(50L)
            assertFalse("Break phase must stay muted when muteOnBreak is true", controller.isPlaying)
            assertEquals(countBeforeBreak, outputs.size)

            // 6. Toggle muteOnBreak = false -> starts playing during break
            controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.WIND, 0.5f, muteOnBreak = false))
            waitUntil { outputs.size > countBeforeBreak && outputs.last().playCount.get() == 1 }
            assertTrue("Break phase should play when muteOnBreak is disabled", controller.isPlaying)

            // 7. Stop and save -> releases AudioTrack cleanly
            val breakOutput = outputs.last()
            manager.stopAndSave()
            waitUntil { breakOutput.releaseCount.get() == 1 }
            assertFalse(controller.isPlaying)
            controller.release()
        }

    @Test
    fun audioFocusDuckTransientLossPermanentLossAndBecomingNoisyHandledCleanly() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.PINK_NOISE, 0.8f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(456)) },
                fadeDurationMs = 20,
            )
        val runningTimer =
            FocusTimerState(
                taskId = "t-focus-audio",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 50_000L,
            )

        controller.syncTimerState(runningTimer)
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPlaying)
        assertEquals(1f, controller.currentDuckMultiplier, 1e-4f)
        assertEquals(0.8f, outputs[0].lastVolume.get() ?: -1f, 1e-4f)

        // 1. Ducking on transient duckable focus loss adjusts hardware volume without recreating AudioTrack
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(FocusAmbientAudioController.DUCK_VOLUME_MULTIPLIER, controller.currentDuckMultiplier, 1e-4f)
        assertTrue("Ducking should keep playback active", controller.isPlaying)
        assertEquals(1, outputs.size)
        assertEquals(0.8f * FocusAmbientAudioController.DUCK_VOLUME_MULTIPLIER, outputs[0].lastVolume.get() ?: -1f, 1e-4f)

        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1f, controller.currentDuckMultiplier, 1e-4f)
        assertEquals(1, outputs.size)
        assertEquals(0.8f, outputs[0].lastVolume.get() ?: -1f, 1e-4f)

        // 2. Transient focus loss (e.g. phone call or ReminderAlertService) pauses and later resumes on GAIN
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        waitUntil { outputs[0].releaseCount.get() == 1 }
        assertFalse("Transient focus loss must pause playback", controller.isPlaying)

        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        waitUntil { outputs.size >= 2 && outputs[1].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue("AUDIOFOCUS_GAIN after transient loss must resume playback", controller.isPlaying)

        // 3. Becoming noisy (headphones unplugged) pauses cleanly without auto-resuming
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        controller.onBecomingNoisy()
        waitUntil { outputs[1].releaseCount.get() == 1 }
        assertFalse("Becoming noisy must stop ambient playback", controller.isPlaying)

        // User selecting another soundscape clears interruption suppression and resumes
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.BROWN_NOISE, 0.7f, muteOnBreak = true))
        waitUntil { outputs.size >= 3 && outputs[2].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPlaying)

        // 4. Permanent audio focus loss stops playback and stays stopped
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        waitUntil { outputs[2].releaseCount.get() == 1 }
        assertFalse("Permanent focus loss must stop ambient playback", controller.isPlaying)

        controller.release()
    }

    @Test
    fun playbackStateTransitionsCoverAllStatesAndInterruptionRecovery() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.OFF, 0.6f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(789)) },
                fadeDurationMs = 20,
            )
        val runningWork =
            FocusTimerState(
                taskId = "t-state",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 100_000L,
            )
        val runningBreak = runningWork.copy(phase = FocusPhase.BREAK)

        // Initial OFF
        assertEquals(FocusAmbientPlaybackState.OFF, controller.playbackState.value)

        // Select sound while idle -> IDLE_DEFERRED
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.WHITE_NOISE, 0.6f, muteOnBreak = true))
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)

        // Start running work session -> PLAYING
        controller.syncTimerState(runningWork)
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)

        // Transient focus loss -> TRANSIENT_PAUSED -> AUDIOFOCUS_GAIN -> PLAYING
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        waitUntil { outputs[0].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.TRANSIENT_PAUSED, controller.playbackState.value)

        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        waitUntil { outputs.size >= 2 && outputs[1].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)

        // Permanent focus loss -> INTERRUPTED -> explicit resumeFromInterruption() -> PLAYING
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        waitUntil { outputs[1].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.INTERRUPTED, controller.playbackState.value)
        assertFalse(controller.isPlaying)

        controller.resumeFromInterruption()
        waitUntil { outputs.size >= 3 && outputs[2].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)
        assertTrue(controller.isPlaying)

        // Becoming noisy -> INTERRUPTED -> volume adjustment -> PLAYING
        controller.onBecomingNoisy()
        waitUntil { outputs[2].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.INTERRUPTED, controller.playbackState.value)
        assertFalse(controller.isPlaying)

        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.WHITE_NOISE, 0.75f, muteOnBreak = true))
        waitUntil { outputs.size >= 4 && outputs[3].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)
        assertTrue(controller.isPlaying)

        // Break with muteOnBreak = true -> MUTED_ON_BREAK -> muteOnBreak = false -> PLAYING
        controller.syncTimerState(runningBreak)
        waitUntil { outputs[3].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.MUTED_ON_BREAK, controller.playbackState.value)

        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.WHITE_NOISE, 0.75f, muteOnBreak = false))
        waitUntil { outputs.size >= 5 && outputs[4].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)

        // Switch to OFF -> OFF
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.OFF, 0.75f, muteOnBreak = false))
        waitUntil { outputs[4].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.OFF, controller.playbackState.value)

        controller.release()
    }

    @Test
    fun previewPlaysWhileIdleOrPausedAndStopsOnDismissOffOrInterruption() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.OFF, 0.5f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(321)) },
                fadeDurationMs = 20,
            )

        // Preview while OFF stays OFF
        controller.startPreview()
        assertEquals(FocusAmbientPlaybackState.OFF, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)
        assertTrue(outputs.isEmpty())

        // Select sound while idle -> IDLE_DEFERRED, then startPreview -> PLAYING
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.5f, muteOnBreak = true))
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)

        controller.startPreview()
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)
        assertTrue(controller.isPreviewActive.value)
        assertTrue(controller.isPlaying)

        // Switching soundscape releases old static loop and prepares a fresh static loop for WIND
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.WIND, 0.8f, muteOnBreak = true))
        waitUntil { outputs[0].releaseCount.get() == 1 && outputs.size >= 2 && outputs[1].playCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)
        assertTrue(controller.isPreviewActive.value)

        // stopPreview (sheet dismissal) stops playback and releases active output
        controller.stopPreview()
        waitUntil { outputs[1].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)
        assertFalse(controller.isPlaying)

        // Selecting OFF while previewing stops preview cleanly
        controller.startPreview()
        waitUntil { outputs.size >= 3 && outputs[2].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPreviewActive.value)

        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.OFF, 0.8f, muteOnBreak = true))
        waitUntil { outputs[2].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.OFF, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)

        // Becoming noisy stops preview cleanly without auto-resuming
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.PINK_NOISE, 0.6f, muteOnBreak = true))
        controller.startPreview()
        waitUntil { outputs.size >= 4 && outputs[3].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPreviewActive.value)

        controller.onBecomingNoisy()
        waitUntil { outputs[3].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)
        assertFalse(controller.isPlaying)

        // AUDIOFOCUS_LOSS stops preview cleanly
        controller.startPreview()
        waitUntil { outputs.size >= 5 && outputs[4].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPreviewActive.value)

        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        waitUntil { outputs[4].releaseCount.get() == 1 }
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)
        assertFalse(controller.isPreviewActive.value)

        // release() stops preview cleanly
        controller.startPreview()
        waitUntil { outputs.size >= 6 && outputs[5].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPreviewActive.value)

        controller.release()
        waitUntil { outputs[5].releaseCount.get() == 1 }
        assertFalse(controller.isPreviewActive.value)
        assertFalse(controller.isPlaying)
    }

    @Test
    fun zeroVolumeStopsAndReleasesTrackAndResumesWhenVolumeRises() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.6f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(555)) },
                fadeDurationMs = 20,
            )
        val runningWork =
            FocusTimerState(
                taskId = "t-zero-vol",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 200_000L,
            )

        controller.syncTimerState(runningWork)
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPlaying)
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)

        // Dropping volume to 0% stops and releases AudioTrack immediately with zero active synthesis
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0f, muteOnBreak = true))
        waitUntil { outputs[0].releaseCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertFalse(controller.isPlaying)
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, controller.playbackState.value)
        assertEquals(1, outputs.size)

        // Rising volume above 0% resumes playback with a fresh static loop
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.45f, muteOnBreak = true))
        waitUntil { outputs.size >= 2 && outputs[1].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertTrue(controller.isPlaying)
        assertEquals(FocusAmbientPlaybackState.PLAYING, controller.playbackState.value)
        assertEquals(0.45f, outputs[1].lastVolume.get() ?: -1f, 1e-4f)

        controller.release()
    }

    @Test
    fun steadyStateUsesSingleStaticLoadHardwareVolumeAndZeroBackgroundJobs() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val synthCreations = AtomicInteger(0)
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.BROWN_NOISE, 0.5f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = {
                    synthCreations.incrementAndGet()
                    AmbientNoiseSynthesizer(random = Random(888))
                },
                fadeDurationMs = 20,
            )
        val runningWork =
            FocusTimerState(
                taskId = "t-steady",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 300_000L,
            )

        controller.syncTimerState(runningWork)
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }

        val output = outputs[0]
        assertEquals(AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE, output.sampleRate)
        assertTrue("Static buffer must stay under 1 MB", output.bufferSizeInBytes < 1_000_000)
        assertEquals(1, output.loadCount.get())
        assertEquals(1, output.loopPointCalls.get())
        assertEquals(0, output.loopStart.get())
        assertEquals(output.loadedFrames.get(), output.loopEnd.get())
        assertEquals(-1, output.loopCount.get())
        assertEquals(1, synthCreations.get())
        assertFalse("Setup coroutine must exit once fade-in completes", controller.hasActiveBackgroundJob)
        assertTrue(controller.isPlaying)

        // Volume updates invoke hardware setVolume() without recreating AudioTrack or re-synthesizing PCM
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.BROWN_NOISE, 0.85f, muteOnBreak = true))
        assertEquals(1, outputs.size)
        assertEquals(1, output.loadCount.get())
        assertEquals(1, synthCreations.get())
        assertEquals(0.85f, output.lastVolume.get() ?: -1f, 1e-4f)
        assertFalse(controller.hasActiveBackgroundJob)

        // Ducking also adjusts hardware gain directly
        controller.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(1, outputs.size)
        assertEquals(1, output.loadCount.get())
        assertEquals(0.85f * FocusAmbientAudioController.DUCK_VOLUME_MULTIPLIER, output.lastVolume.get() ?: -1f, 1e-4f)

        controller.release()
    }

    @Test
    fun staticTrackAllocationFailureFallsBackToShorterLoopAndRecoversCleanly() {
        val requestedByteSizes = CopyOnWriteArrayList<Int>()
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val primaryBytes =
            AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE *
                AmbientNoiseSynthesizer.DEFAULT_LOOP_DURATION_SECONDS *
                Short.SIZE_BYTES
        val fallbackBytes =
            AmbientNoiseSynthesizer.LOOP_SAMPLE_RATE *
                AmbientNoiseSynthesizer.FALLBACK_LOOP_DURATION_SECONDS *
                Short.SIZE_BYTES

        // 1. Primary 12s buffer rejected -> retries with 8s fallback and succeeds
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.WIND, 0.6f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        requestedByteSizes += bufferSizeInBytes
                        if (bufferSizeInBytes >= primaryBytes) {
                            null
                        } else {
                            FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                        }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(999)) },
                fadeDurationMs = 15,
            )
        val runningWork =
            FocusTimerState(
                taskId = "t-fallback",
                mode = FocusMode.POMODORO,
                phase = FocusPhase.WORK,
                startedAtMs = 400_000L,
            )

        controller.syncTimerState(runningWork)
        waitUntil { outputs.isNotEmpty() && outputs[0].playCount.get() == 1 && !controller.hasActiveBackgroundJob }
        assertEquals(listOf(primaryBytes, fallbackBytes), requestedByteSizes.toList())
        assertTrue(controller.isPlaying)
        assertEquals(fallbackBytes, outputs[0].bufferSizeInBytes)
        controller.release()

        // 2. Both primary and fallback fail -> controller cleans up gracefully without crashing
        val failingAttempts = AtomicInteger(0)
        val failingController =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.WIND, 0.6f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { _, _ ->
                        failingAttempts.incrementAndGet()
                        null
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(1000)) },
                fadeDurationMs = 15,
            )
        failingController.syncTimerState(runningWork)
        waitUntil { failingAttempts.get() == 2 && !failingController.hasActiveBackgroundJob }
        assertEquals(2, failingAttempts.get())
        assertFalse(failingController.isPlaying)
        assertEquals(FocusAmbientPlaybackState.IDLE_DEFERRED, failingController.playbackState.value)
        failingController.release()
    }

    @Test
    fun ambientPlaybackStartAndStopDuringRunningSessionNotifiesFocusTimerService() {
        val outputs = CopyOnWriteArrayList<FakeAudioOutput>()
        val controller =
            FocusAmbientAudioController(
                context = app,
                scope = newScope(),
                initialConfig = FocusAmbientConfig(FocusAmbientSound.OFF, 0.5f, muteOnBreak = true),
                dispatcher = Dispatchers.Default,
                outputFactory =
                    AmbientAudioOutputFactory { sampleRate, bufferSizeInBytes ->
                        FakeAudioOutput(sampleRate, bufferSizeInBytes).also { outputs += it }
                    },
                synthesizerFactory = { AmbientNoiseSynthesizer(random = Random(2025)) },
                fadeDurationMs = 15,
            )
        val now = AtomicLong(100_000L)
        val manager =
            FocusTimerManager(
                context = app,
                repo = app.repo,
                scope = newScope(),
                uiActive = MutableStateFlow(false),
                alarmScheduler =
                    object : FocusAlarmScheduler {
                        override fun schedule(triggerAtMs: Long) = Unit

                        override fun cancel() = Unit
                    },
                clock = now::get,
                ambientAudio = controller,
            )

        manager.start(
            taskId = "t-fgs-ambient",
            taskTitle = "Ambient FGS sync",
            courseId = null,
            courseName = null,
            mode = FocusMode.POMODORO,
            workMinutes = 25,
        )
        shadowOf(app).clearStartedServices()

        // Turn ambient sound ON mid-session -> notifies FocusTimerService.startOrUpdate
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.SOFT_RAIN, 0.6f, muteOnBreak = true))
        waitUntil {
            controller.isPlaying &&
                shadowOf(app).peekNextStartedService()?.action == FocusTimerService.ACTION_START_OR_UPDATE
        }
        val onIntent = shadowOf(app).nextStartedService
        assertEquals(FocusTimerService::class.java.name, onIntent?.component?.className)
        assertEquals(FocusTimerService.ACTION_START_OR_UPDATE, onIntent?.action)

        shadowOf(app).clearStartedServices()

        // Turn ambient sound OFF mid-session -> notifies FocusTimerService.startOrUpdate to narrow FGS type
        controller.updateConfig(FocusAmbientConfig(FocusAmbientSound.OFF, 0.6f, muteOnBreak = true))
        waitUntil {
            !controller.isPlaying &&
                shadowOf(app).peekNextStartedService()?.action == FocusTimerService.ACTION_START_OR_UPDATE
        }
        val offIntent = shadowOf(app).nextStartedService
        assertEquals(FocusTimerService::class.java.name, offIntent?.component?.className)
        assertEquals(FocusTimerService.ACTION_START_OR_UPDATE, offIntent?.action)

        controller.release()
    }
}
