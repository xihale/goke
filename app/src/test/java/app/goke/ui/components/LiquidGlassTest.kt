package app.goke.ui.components

import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalPowerSaveMode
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.RouteStackMotion
import app.goke.ui.Tabs
import app.goke.ui.UndoButton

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

    @Test
    fun backdropThrottlesRepeatedRecordingsWithinIntervalAndReusesBlurCache() {
        var nowNs = 1_000_000_000L
        var backdrop: LiquidGlassBackdrop? = null
        val intervalNs = 50_000_000L

        rule.setContent {
            val layer = rememberGraphicsLayer()
            backdrop = remember(layer) { LiquidGlassBackdrop(layer, minRecordIntervalNs = intervalNs, clockNanos = { nowNs }) }
        }
        rule.waitForIdle()

        val target = backdrop!!
        val token = Any()
        target.updateSourceBounds(Rect(0f, 0f, 400f, 800f))
        target.registerConsumer(token)
        target.updateConsumerBounds(token, Rect(20f, 700f, 380f, 780f))

        // First recording always runs immediately.
        assertTrue(target.shouldRecordNow(nowNs))
        target.markRecorded(nowNs)
        assertEquals(1L, target.recordingGeneration)

        val cacheState = LiquidGlassBlurCacheState()
        val initialKey =
            LiquidGlassBlurCacheKey(
                recordingGeneration = target.recordingGeneration,
                relX = 20f,
                relY = 700f,
                width = 360,
                height = 80,
                blurPx = 36f,
                baseBackground = Color.White,
            )
        cacheState.markRecorded(initialKey)

        // Repeated draws within the 50ms throttle window are skipped and reuse the cached blurLayer.
        nowNs += 16_000_000L
        assertFalse(target.shouldRecordNow(nowNs))
        assertEquals(1L, target.recordingGeneration)
        assertFalse(cacheState.needsRecord(initialKey.copy(recordingGeneration = target.recordingGeneration)))

        nowNs += 33_000_000L // total +49ms < 50ms
        assertFalse(target.shouldRecordNow(nowNs))
        assertEquals(1L, target.recordingGeneration)

        // Once the throttle interval elapses, recording is allowed again and invalidates the cache key.
        nowNs += 1_000_000L // total +50ms
        assertTrue(target.shouldRecordNow(nowNs))
        target.markRecorded(nowNs)
        assertEquals(2L, target.recordingGeneration)
        assertTrue(cacheState.needsRecord(initialKey.copy(recordingGeneration = target.recordingGeneration)))
    }

    @Test
    fun sourceModifierThrottlesDrawPassesUntilIntervalElapses() {
        var nowNs = 10_000_000_000L
        var bgColor by mutableStateOf(Color.White)
        var backdrop: LiquidGlassBackdrop? = null
        val intervalNs = 50_000_000L

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val layer = rememberGraphicsLayer()
                val b = remember(layer) { LiquidGlassBackdrop(layer, minRecordIntervalNs = intervalNs, clockNanos = { nowNs }) }
                backdrop = b
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides b) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().liquidGlassSource(b).background(bgColor))
                        Box(Modifier.size(120.dp, 48.dp).liquidGlass(shape = RoundedCornerShape(16.dp)))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()

        val target = backdrop!!
        assertTrue(target.hasRecording)
        val genAfterFirst = target.recordingGeneration
        assertTrue(genAfterFirst >= 1L)

        // Trigger a draw pass within the throttle window: recordingGeneration must stay unchanged.
        nowNs += 10_000_000L
        bgColor = Color.LightGray
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(genAfterFirst, target.recordingGeneration)

        // Advance past the throttle interval and redraw: recordingGeneration increments.
        nowNs += intervalNs
        bgColor = Color.Cyan
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(genAfterFirst + 1L, target.recordingGeneration)
    }

    @Test
    fun consumerBoundsGatingSkipsNonOverlappingConsumersAndRecordsOnOverlap() {
        var nowNs = 5_000_000_000L
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            val layer = rememberGraphicsLayer()
            backdrop = remember(layer) { LiquidGlassBackdrop(layer, minRecordIntervalNs = 50_000_000L, clockNanos = { nowNs }) }
        }
        rule.waitForIdle()

        val target = backdrop!!
        val token = Any()
        target.updateSourceBounds(Rect(0f, 0f, 400f, 800f))
        target.registerConsumer(token)

        // Offscreen consumer outside source bounds does not trigger recording.
        target.updateConsumerBounds(token, Rect(500f, 900f, 620f, 948f))
        assertFalse(target.hasOverlappingConsumer())
        assertFalse(target.shouldRecordNow(nowNs))

        // Empty consumer bounds also do not trigger recording.
        target.updateConsumerBounds(token, Rect.Zero)
        assertFalse(target.hasOverlappingConsumer())
        assertFalse(target.shouldRecordNow(nowNs))

        // Moving consumer into source bounds triggers immediate recording.
        target.updateConsumerBounds(token, Rect(100f, 700f, 300f, 760f))
        assertTrue(target.hasOverlappingConsumer())
        assertTrue(target.shouldRecordNow(nowNs))
        target.markRecorded(nowNs)
        assertEquals(1L, target.recordingGeneration)

        // Within throttle window, moving consumer to a new overlapping rect marks dirty and records immediately.
        nowNs += 5_000_000L
        assertFalse(target.shouldRecordNow(nowNs))
        target.updateConsumerBounds(token, Rect(100f, 680f, 300f, 740f))
        assertTrue(target.shouldRecordNow(nowNs))
        target.markRecorded(nowNs)
        assertEquals(2L, target.recordingGeneration)

        // Unregistering consumer removes its bounds and disables overlap.
        target.unregisterConsumer(token)
        assertEquals(0, target.activeConsumers)
        assertFalse(target.hasOverlappingConsumer())
        assertFalse(target.shouldRecordNow(nowNs + 100_000_000L))
    }

    @Test
    fun consumerOutsideSourceBoundsDoesNotRecordInCompose() {
        var consumerOffsetX by mutableStateOf(300.dp)
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val b = rememberLiquidGlassBackdrop()
                backdrop = b
                CompositionLocalProvider(LocalLiquidGlassBackdrop provides b) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.size(100.dp, 100.dp).liquidGlassSource(b).background(Color.White))
                        Box(
                            Modifier
                                .offset(x = consumerOffsetX, y = 0.dp)
                                .size(80.dp, 40.dp)
                                .liquidGlass(shape = RoundedCornerShape(12.dp)),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()

        val target = backdrop!!
        assertEquals(1, target.activeConsumers)
        assertFalse(target.hasOverlappingConsumer())
        assertFalse(target.hasRecording)
        assertEquals(0L, target.recordingGeneration)

        // Move consumer inside the 100x100 source region: recording activates.
        consumerOffsetX = 10.dp
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertTrue(target.hasOverlappingConsumer())
        assertTrue(target.hasRecording)
        assertTrue(target.recordingGeneration >= 1L)
    }

    @Test
    fun batterySaverDisablesSourceRecordingAndUsesMatteFallbackAlpha() {
        assertFalse(
            shouldRecordLiquidGlassSource(
                sdkInt = Build.VERSION_CODES.S,
                liquidGlassEnabled = true,
                reduceMotion = false,
                active = true,
                activeConsumers = 1,
                powerSaveMode = true,
            ),
        )

        for (style in LiquidGlassStyle.entries) {
            val spec = liquidGlassSpec(style)
            val lightAlpha =
                resolveLiquidGlassTintAlpha(
                    spec = spec,
                    dark = false,
                    style = style,
                    tintOverride = null,
                    reduceMotion = false,
                    powerSaveMode = true,
                    globalWallpaper = true,
                    globalCardOpacity = 0.32f,
                )
            val darkAlpha =
                resolveLiquidGlassTintAlpha(
                    spec = spec,
                    dark = true,
                    style = style,
                    tintOverride = null,
                    reduceMotion = false,
                    powerSaveMode = true,
                    globalWallpaper = true,
                    globalCardOpacity = 0.32f,
                )
            assertTrue("Expected light fallback alpha >= 0.86f for $style, got $lightAlpha", lightAlpha >= 0.86f)
            assertTrue("Expected dark fallback alpha >= 0.86f for $style, got $darkAlpha", darkAlpha >= 0.86f)
        }

        // Verify LocalPowerSaveMode unregisters consumers and stops backdrop recording in Compose.
        var powerSave by mutableStateOf(false)
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val b = rememberLiquidGlassBackdrop()
                backdrop = b
                CompositionLocalProvider(
                    LocalPowerSaveMode provides powerSave,
                    LocalLiquidGlassBackdrop provides b,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().liquidGlassSource(b).background(Color.White))
                        Box(Modifier.size(120.dp, 48.dp).liquidGlass(shape = RoundedCornerShape(16.dp)))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()

        val target = backdrop!!
        assertEquals(1, target.activeConsumers)
        assertTrue(target.hasRecording)

        powerSave = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(0, target.activeConsumers)
        assertFalse(target.hasRecording)
    }

    @Test
    fun gokeThemeReadsPowerManagerBatterySaverState() {
        val context = RuntimeEnvironment.getApplication()
        val powerManager = context.getSystemService(PowerManager::class.java)
        val shadowPowerManager = Shadows.shadowOf(powerManager)
        shadowPowerManager.setIsPowerSaveMode(true)

        var observedPowerSave = false
        var observedGlassEnabled = true
        try {
            rule.setContent {
                GokeTheme(settings = liquidGlassSettings) {
                    observedPowerSave = LocalPowerSaveMode.current
                    observedGlassEnabled = LocalLiquidGlassEnabled.current
                }
            }
            rule.waitForIdle()
            assertTrue(observedPowerSave)
            assertFalse(observedGlassEnabled)
        } finally {
            shadowPowerManager.setIsPowerSaveMode(false)
        }
    }

    @Test
    fun blurCacheStateInvalidatesOnBlurScaleAndBackdropOriginChanges() {
        val state = LiquidGlassBlurCacheState()
        val baseKey =
            LiquidGlassBlurCacheKey(
                recordingGeneration = 1L,
                relX = 12f,
                relY = 700f,
                width = 360,
                height = 64,
                blurPx = 54f,
                baseBackground = Color.White,
                blurScale = 0.25f,
                backdropOriginX = 0f,
                backdropOriginY = 646f,
            )

        state.markRecorded(baseKey)
        assertFalse(state.needsRecord(baseKey.copy()))
        assertTrue(state.needsRecord(baseKey.copy(blurScale = 0.375f)))
        assertTrue(state.needsRecord(baseKey.copy(backdropOriginX = 4f)))
        assertTrue(state.needsRecord(baseKey.copy(backdropOriginY = 600f)))
    }

    @Test
    fun blurScaleAndDownscaledSizeClampSafelyAcrossBlurRadii() {
        assertEquals(0.5f, resolveLiquidGlassBlurScale(0f), 0.0001f)
        assertEquals(0.5f, resolveLiquidGlassBlurScale(-5f), 0.0001f)
        assertEquals(0.5f, resolveLiquidGlassBlurScale(Float.NaN), 0.0001f)
        assertEquals(0.5f, resolveLiquidGlassBlurScale(12f), 0.0001f)
        assertEquals(0.375f, resolveLiquidGlassBlurScale(24f), 0.0001f)
        assertEquals(0.375f, resolveLiquidGlassBlurScale(36f), 0.0001f)
        assertEquals(0.25f, resolveLiquidGlassBlurScale(48f), 0.0001f)
        assertEquals(0.25f, resolveLiquidGlassBlurScale(54f), 0.0001f)
        assertEquals(0.25f, resolveLiquidGlassBlurScale(63f), 0.0001f)

        assertEquals(IntSize(240, 40), resolveLiquidGlassBlurSize(960f, 160f, 0.25f))
        assertEquals(IntSize(180, 32), resolveLiquidGlassBlurSize(360f, 64f, 0.5f))

        // Tiny, zero, negative, and non-finite inputs clamp safely to at least 1x1.
        assertEquals(IntSize(1, 1), resolveLiquidGlassBlurSize(1f, 1f, 0.25f))
        assertEquals(IntSize(1, 1), resolveLiquidGlassBlurSize(0f, 0f, 0.25f))
        assertEquals(IntSize(1, 1), resolveLiquidGlassBlurSize(-10f, Float.NaN, Float.POSITIVE_INFINITY))
    }

    @Test
    fun consumerUnionBoundsUnionsOverlappingConsumersPadsClampsAndShrinks() {
        var nowNs = 1_000_000_000L
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            val layer = rememberGraphicsLayer()
            backdrop = remember(layer) { LiquidGlassBackdrop(layer, minRecordIntervalNs = 50_000_000L, clockNanos = { nowNs }) }
        }
        rule.waitForIdle()

        val target = backdrop!!
        // Non-zero source origin in root coordinates: [10, 20, 410, 820] (400x800).
        target.updateSourceBounds(Rect(10f, 20f, 410f, 820f))
        assertNull(target.computeConsumerUnionBounds())
        assertNull(target.resolveRecordingRegion(IntSize(400, 800)))

        val navToken = Any()
        val offscreenToken = Any()
        val bannerToken = Any()

        target.registerConsumer(navToken)
        // Before bounds are reported, fallback covers full sourceBounds so consumer isn't clipped out.
        assertEquals(Rect(10f, 20f, 410f, 820f), target.computeConsumerUnionBounds())

        // Nav bar near bottom-left, padded by 30px blur margin -> left/bottom clamp to sourceBounds.
        target.updateConsumerBounds(navToken, Rect(20f, 740f, 320f, 810f), blurPx = 30f)
        target.registerConsumer(offscreenToken)
        target.updateConsumerBounds(offscreenToken, Rect(500f, 900f, 620f, 960f), blurPx = 30f)

        assertEquals(Rect(10f, 710f, 350f, 820f), target.computeConsumerUnionBounds())
        val navRegion = target.resolveRecordingRegion(IntSize(400, 800))
        assertNotNull(navRegion)
        assertEquals(Offset(0f, 690f), navRegion!!.origin)
        assertEquals(IntSize(340, 110), navRegion.size)

        target.markRecorded(nowNs, origin = navRegion.origin, size = navRegion.size)
        assertEquals(Offset(0f, 690f), target.recordingOrigin)
        assertEquals(IntSize(340, 110), target.recordingSize)

        // Adding a transient banner near the top expands the union bounds.
        target.registerConsumer(bannerToken)
        target.updateConsumerBounds(bannerToken, Rect(50f, 60f, 370f, 120f), blurPx = 20f)
        assertEquals(Rect(10f, 40f, 390f, 820f), target.computeConsumerUnionBounds())
        val expandedRegion = target.resolveRecordingRegion(IntSize(400, 800))
        assertNotNull(expandedRegion)
        assertEquals(Offset(0f, 20f), expandedRegion!!.origin)
        assertEquals(IntSize(380, 780), expandedRegion.size)

        nowNs += 5_000_000L
        assertTrue(target.shouldRecordNow(nowNs))
        target.markRecorded(nowNs, origin = expandedRegion.origin, size = expandedRegion.size)

        // Dismissing the banner marks dirty immediately and shrinks the union back to navToken.
        nowNs += 5_000_000L
        target.unregisterConsumer(bannerToken)
        assertTrue(target.shouldRecordNow(nowNs))
        assertEquals(Rect(10f, 710f, 350f, 820f), target.computeConsumerUnionBounds())

        // Zero-size source returns null safely.
        assertNull(target.resolveRecordingRegion(IntSize.Zero))
    }

    @Test
    fun clippedBackdropRecordingExpandsShrinksAndKeepsOnScreenContentUnclipped() {
        var showTopBanner by mutableStateOf(false)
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
                                .liquidGlassSource(b)
                                .background(Color.Red),
                        )
                        if (showTopBanner) {
                            Box(
                                Modifier
                                    .offset(x = 24.dp, y = 24.dp)
                                    .size(200.dp, 48.dp)
                                    .liquidGlass(shape = RoundedCornerShape(16.dp)),
                            )
                        }
                        Box(
                            Modifier
                                .offset(x = 40.dp, y = 760.dp)
                                .size(300.dp, 56.dp)
                                .liquidGlass(shape = RoundedCornerShape(24.dp)),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        val initialBitmap = rule.onRoot().captureToImage()

        val target = backdrop!!
        assertTrue(target.hasRecording)
        assertTrue(target.recordingSize.width > 0 && target.recordingSize.height > 0)
        // Backdrop recording must be clipped to the bottom consumer region, well below full source height.
        assertTrue(
            "Expected clipped backdrop height < sourceHeight/2, got ${target.recordingSize.height} vs ${target.sourceHeight}",
            target.recordingSize.height < (target.sourceHeight / 2f).toInt(),
        )
        assertTrue("Expected positive recordingOrigin.y for bottom consumer, got ${target.recordingOrigin.y}", target.recordingOrigin.y > 0f)

        // Top-left pixel outside the consumer union must still render unclipped red background on screen.
        val pixels = initialBitmap.toPixelMap()
        val topPixel = pixels[10, 10]
        assertTrue("Expected unclipped red background at (10,10), got $topPixel", topPixel.red > 0.9f && topPixel.green < 0.1f && topPixel.blue < 0.1f)

        val bottomOnlyHeight = target.recordingSize.height
        val bottomOnlyOriginY = target.recordingOrigin.y

        // Showing top transient overlay expands the backdrop recording region to cover both overlays.
        showTopBanner = true
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertTrue("Expected recordingOrigin.y to move up for top banner", target.recordingOrigin.y < bottomOnlyOriginY)
        assertTrue("Expected recordingSize.height to expand for top banner", target.recordingSize.height > bottomOnlyHeight)

        // Dismissing top transient overlay shrinks the backdrop recording region back down.
        showTopBanner = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals(bottomOnlyOriginY, target.recordingOrigin.y, 1f)
        assertEquals(bottomOnlyHeight, target.recordingSize.height)
    }

    @Test
    fun tabsDoesNotRecordBackdropOnRouteWhenUndoVisibleAndUndoButtonRenders() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TIMETABLE)
        nav.push(Route.Faq())
        val entry1 = requireNotNull(nav.topEntry)
        val actions = Actions(app, app.scope, nav)
        val motion = RouteStackMotion(initialEntry = null)
        // Start mid-push (depth 0 -> 1) so Tabs is still drawing while onRoute = true.
        motion.syncTarget(entry1, reduce = false)
        var onRoute by mutableStateOf(true)
        var backdrop: LiquidGlassBackdrop? = null

        rule.setContent {
            GokeTheme(settings = liquidGlassSettings) {
                val tabsBackdrop = rememberLiquidGlassBackdrop()
                backdrop = tabsBackdrop
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                    LocalPowerSaveMode provides false,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Tabs(
                            nav = nav,
                            onRoute = onRoute,
                            motion = motion,
                            backdrop = tabsBackdrop,
                        ) {
                            Box(Modifier.fillMaxSize().background(Color.White))
                        }
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides (if (onRoute) null else tabsBackdrop),
                        ) {
                            UndoButton(
                                label = "Deleted item",
                                token = 1L,
                                onUndo = {},
                                onTimeout = {},
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()

        val target = backdrop!!
        assertFalse("Tabs must not record into tabsBackdrop while onRoute is true", target.hasRecording)
        assertEquals(0L, target.recordingGeneration)
        rule.onNodeWithText("Deleted item").assertIsDisplayed()

        // Also verify when settled on the secondary route.
        rule.runOnUiThread {
            motion.inTransition = false
            motion.outgoingEntry = null
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertFalse("Tabs must not record into tabsBackdrop while settled on route", target.hasRecording)
        assertEquals(0L, target.recordingGeneration)
        rule.onNodeWithText("Deleted item").assertIsDisplayed()

        // Returning to root tabs resumes tabsBackdrop recording.
        nav.pop()
        rule.runOnUiThread {
            onRoute = false
            motion.syncTarget(null, reduce = true)
        }
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertTrue("Tabs should resume recording into tabsBackdrop on root tabs", target.hasRecording)
        assertTrue(target.recordingGeneration >= 1L)
    }
}
