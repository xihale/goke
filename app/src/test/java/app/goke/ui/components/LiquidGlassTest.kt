package app.goke.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class LiquidGlassTest {
    @get:Rule val rule = createComposeRule()

    private val liquidGlassSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
            liquidGlass = true,
        )

    @Test
    fun backdropRefcountAndGenerationTransitionsClampSafely() {
        var backdrop: LiquidGlassBackdrop? = null
        rule.setContent {
            backdrop = rememberLiquidGlassBackdrop()
        }
        rule.waitForIdle()

        val target = assertNotNull(backdrop).let { backdrop!! }
        assertEquals(0, target.activeConsumers)
        assertEquals(0L, target.recordingGeneration)
        assertFalse(target.hasRecording)

        // Unregistering at zero clamps safely at zero.
        target.unregisterConsumer()
        assertEquals(0, target.activeConsumers)

        target.registerConsumer()
        target.registerConsumer()
        assertEquals(2, target.activeConsumers)

        target.unregisterConsumer()
        assertEquals(1, target.activeConsumers)

        target.unregisterConsumer()
        assertEquals(0, target.activeConsumers)

        target.unregisterConsumer()
        assertEquals(0, target.activeConsumers)

        target.markRecorded()
        assertEquals(1L, target.recordingGeneration)
        assertTrue(target.hasRecording)

        target.markRecorded()
        assertEquals(2L, target.recordingGeneration)
        assertTrue(target.hasRecording)
    }

    @Test
    fun sourceRecordingPredicateGatesAllConditions() {
        assertTrue(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = true,
                activeConsumers = 1,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.R,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = true,
                activeConsumers = 1,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.O,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = true,
                activeConsumers = 2,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = false,
                reduceMotion = false,
                active = true,
                activeConsumers = 1,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = true,
                reduceMotion = true,
                active = true,
                activeConsumers = 1,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = false,
                activeConsumers = 1,
            ),
        )
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = true,
                activeConsumers = 0,
            ),
        )
    }

    @Test
    fun blurCacheStateHitsWhenUnchangedAndInvalidatesOnAnyKeyChange() {
        val state = LiquidGlassBlurCacheState()
        val baseKey =
            LiquidGlassBlurCacheKey(
                recordingGeneration = 1L,
                relX = 12f,
                relY = 24f,
                width = 200,
                height = 64,
                blurPx = 36f,
                baseBackground = Color.White,
            )

        assertNull(state.lastKey)
        assertTrue(state.needsRecord(baseKey))

        state.markRecorded(baseKey)
        assertEquals(baseKey, state.lastKey)
        assertFalse(state.needsRecord(baseKey.copy()))

        assertTrue(state.needsRecord(baseKey.copy(recordingGeneration = 2L)))
        assertTrue(state.needsRecord(baseKey.copy(relX = 13f)))
        assertTrue(state.needsRecord(baseKey.copy(relY = 25f)))
        assertTrue(state.needsRecord(baseKey.copy(width = 201)))
        assertTrue(state.needsRecord(baseKey.copy(height = 65)))
        assertTrue(state.needsRecord(baseKey.copy(blurPx = 40f)))
        assertTrue(state.needsRecord(baseKey.copy(baseBackground = Color.Black)))

        state.invalidate()
        assertNull(state.lastKey)
        assertTrue(state.needsRecord(baseKey))
    }

    @Test
    fun consumerRegistrationTracksLifecycleFlagsAndBackdropOverrideSwaps() {
        var showConsumer by mutableStateOf(false)
        var consumerEnabled by mutableStateOf(true)
        var globalEnabled by mutableStateOf(true)
        var reduceMotion by mutableStateOf(false)
        var useSecondBackdrop by mutableStateOf(false)
        var firstBackdrop: LiquidGlassBackdrop? = null
        var secondBackdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val b1 = rememberLiquidGlassBackdrop()
                val b2 = rememberLiquidGlassBackdrop()
                firstBackdrop = b1
                secondBackdrop = b2
                CompositionLocalProvider(
                    LocalLiquidGlassEnabled provides globalEnabled,
                    LocalReduceMotion provides reduceMotion,
                    LocalLiquidGlassBackdrop provides b1,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().liquidGlassSource(b1).background(Color.White))
                        Box(Modifier.fillMaxSize().liquidGlassSource(b2).background(Color.LightGray))
                        if (showConsumer) {
                            Box(
                                Modifier
                                    .size(120.dp, 48.dp)
                                    .liquidGlass(
                                        shape = RoundedCornerShape(16.dp),
                                        enabled = consumerEnabled,
                                        backdropOverride = if (useSecondBackdrop) b2 else null,
                                    ),
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        val b1 = firstBackdrop!!
        val b2 = secondBackdrop!!
        assertEquals(0, b1.activeConsumers)
        assertEquals(0, b2.activeConsumers)
        assertFalse(b1.hasRecording)
        assertEquals(0L, b1.recordingGeneration)

        // Mounting consumer registers with b1 and activates source recording.
        showConsumer = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(1, b1.activeConsumers)
        assertEquals(0, b2.activeConsumers)
        assertTrue(b1.hasRecording)
        assertTrue(b1.recordingGeneration >= 1L)

        // Swapping backdropOverride transfers refcount cleanly from b1 to b2.
        useSecondBackdrop = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, b1.activeConsumers)
        assertEquals(1, b2.activeConsumers)
        assertFalse(b1.hasRecording)
        assertTrue(b2.hasRecording)

        // Disabling consumer via reduceMotion unregisters and stops recording.
        reduceMotion = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, b2.activeConsumers)
        assertFalse(b2.hasRecording)

        reduceMotion = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(1, b2.activeConsumers)
        assertTrue(b2.hasRecording)

        // Disabling via LocalLiquidGlassEnabled unregisters.
        globalEnabled = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, b2.activeConsumers)
        assertFalse(b2.hasRecording)

        globalEnabled = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(1, b2.activeConsumers)

        // Disabling via modifier enabled parameter unregisters.
        consumerEnabled = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, b2.activeConsumers)

        consumerEnabled = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(1, b2.activeConsumers)

        // Unmounting consumer returns all counts to zero.
        showConsumer = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, b1.activeConsumers)
        assertEquals(0, b2.activeConsumers)
        assertFalse(b1.hasRecording)
        assertFalse(b2.hasRecording)
    }

    @Test
    fun sourceActiveFlagSuppressesAndResumesRecording() {
        var sourceActive by mutableStateOf(false)
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val b = rememberLiquidGlassBackdrop()
                backdrop = b
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides b) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .liquidGlassSource(b, active = sourceActive)
                                .background(Color.White),
                        )
                        Box(
                            Modifier
                                .size(120.dp, 48.dp)
                                .liquidGlass(shape = RoundedCornerShape(16.dp)),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()

        val target = backdrop!!
        assertEquals(1, target.activeConsumers)
        assertFalse(target.hasRecording)
        assertEquals(0L, target.recordingGeneration)

        sourceActive = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertTrue(target.hasRecording)
        val genAfterResume = target.recordingGeneration
        assertTrue(genAfterResume >= 1L)

        sourceActive = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertFalse(target.hasRecording)
        assertEquals(genAfterResume, target.recordingGeneration)
    }

    @Test
    fun resolvePillDragReleaseProjectsFastFlickAndClampsVelocity() {
        val rightFlick =
            resolvePillDragRelease(
                currentIndex = 0.15f,
                velocityPxPerSec = 1200f,
                slotWidthPx = 200f,
                lastIndex = 3,
                reduceMotion = false,
            )
        assertEquals(1, rightFlick.targetIndex)
        assertEquals(6f, rightFlick.initialSlotVelocity, 0.001f)

        val leftFlick =
            resolvePillDragRelease(
                currentIndex = 1.85f,
                velocityPxPerSec = -1200f,
                slotWidthPx = 200f,
                lastIndex = 3,
                reduceMotion = false,
            )
        assertEquals(1, leftFlick.targetIndex)
        assertEquals(-6f, leftFlick.initialSlotVelocity, 0.001f)

        val slowDrag =
            resolvePillDragRelease(
                currentIndex = 0.25f,
                velocityPxPerSec = 100f,
                slotWidthPx = 200f,
                lastIndex = 3,
                reduceMotion = false,
            )
        assertEquals(0, slowDrag.targetIndex)
        assertEquals(0.5f, slowDrag.initialSlotVelocity, 0.001f)

        val clamped =
            resolvePillDragRelease(
                currentIndex = 0.2f,
                velocityPxPerSec = 50_000f,
                slotWidthPx = 200f,
                lastIndex = 2,
                reduceMotion = false,
            )
        assertEquals(2, clamped.targetIndex)
        assertEquals(12f, clamped.initialSlotVelocity, 0.001f)

        val reduced =
            resolvePillDragRelease(
                currentIndex = 0.15f,
                velocityPxPerSec = 1200f,
                slotWidthPx = 200f,
                lastIndex = 3,
                reduceMotion = true,
            )
        assertEquals(0, reduced.targetIndex)
        assertEquals(0f, reduced.initialSlotVelocity, 0.001f)
    }

    @Test
    fun segmentedPillFastShortFlickAdvancesSlotAndReduceMotionIgnoresFlick() {
        var selected by mutableStateOf("A")
        var reduceMotion by mutableStateOf(false)
        val options = listOf("A" to "Alpha", "B" to "Beta", "C" to "Gamma")

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    SegmentedPill(
                        options = options,
                        selected = selected,
                        onSelect = { selected = it },
                        modifier = Modifier.testTag("segmented-pill"),
                    )
                }
            }
        }
        rule.waitForIdle()

        // Short fast flick (< half a slot width) advances from A -> B.
        rule.onNodeWithTag("segmented-pill").performTouchInput {
            swipe(
                start = Offset(left + 40f, centerY),
                end = Offset(left + 160f, centerY),
                durationMillis = 40L,
            )
        }
        rule.waitForIdle()
        assertEquals("B", selected)

        // Under reduceMotion, the same short flick does not project to C.
        reduceMotion = true
        rule.waitForIdle()
        rule.onNodeWithTag("segmented-pill").performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX + 100f, centerY),
                durationMillis = 40L,
            )
        }
        rule.waitForIdle()
        assertEquals("B", selected)
    }

    @Test
    fun floatingNavBarFastShortFlickAdvancesTab() {
        var currentTab by mutableStateOf(Tab.TODAY)

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    FloatingNavBar(
                        tab = currentTab,
                        onTab = { currentTab = it },
                        modifier = Modifier.testTag("floating-nav"),
                    )
                }
            }
        }
        rule.waitForIdle()

        // Short fast flick inside the padded island (< half a tab slot) advances from TODAY -> TIMETABLE.
        rule.onNodeWithTag("floating-nav").performTouchInput {
            swipe(
                start = Offset(left + 80f, centerY),
                end = Offset(left + 170f, centerY),
                durationMillis = 40L,
            )
        }
        rule.waitForIdle()
        assertEquals(Tab.TIMETABLE, currentTab)
    }
}
