package app.goke.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ModalOverlayGesturesTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun fallbackMintBottomSheetDismissesOnScrimTapAfterExitTransition() {
        var dismissCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize().testTag("root")) {
                        MintBottomSheet(onDismissRequest = { dismissCalls++ }) {
                            Box(Modifier.fillMaxWidth().height(220.dp).testTag("sheet-body")) {
                                Text("Fallback Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        // Tap the dimmed scrim near the top of the viewport.
        rule.onNodeWithTag("root").performTouchInput {
            click(Offset(centerX, 24f))
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()
        assertEquals("Fallback sheet should play exit transition before invoking onDismissRequest", 0, dismissCalls)

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("Fallback sheet should invoke onDismissRequest once after exit", 1, dismissCalls)
    }

    @Test
    fun fallbackMintBottomSheetDismissesOnNestedScrollDrag() {
        var dismissCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize()) {
                        MintBottomSheet(onDismissRequest = { dismissCalls++ }) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Draggable Fallback Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 450f))
            up()
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        assertEquals("Fallback sheet should dismiss on nested-scroll drag", 1, dismissCalls)
    }

    @Test
    fun fallbackMintDialogDismissesOnScrimTapAfterExitTransition() {
        var dismissCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize().testTag("root")) {
                        MintDialog(onDismissRequest = { dismissCalls++ }) {
                            Surface(Modifier.fillMaxWidth().height(160.dp)) {
                                Text("Fallback Dialog")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        rule.onNodeWithTag("root").performTouchInput {
            click(Offset(centerX, 24f))
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()
        assertEquals("Fallback dialog should play exit transition before invoking onDismissRequest", 0, dismissCalls)

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("Fallback dialog should invoke onDismissRequest once after exit", 1, dismissCalls)
    }

    @Test
    fun hostedMintSheetOverlayBlocksMidExitTapAndContinuesSmoothlyFromDragOffset() {
        var visible by mutableStateOf(true)
        var dismissCalls = 0
        var exitedCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize().testTag("root")) {
                        MintSheetOverlay(
                            visible = visible,
                            onDismissRequest = {
                                dismissCalls++
                                visible = false
                            },
                            onExited = { exitedCalls++ },
                            dragHandle = true,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Hosted Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        val restingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value

        // Drag down past the 96dp threshold and release.
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 360f))
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val draggedTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue("Expected sheet to follow downward drag", draggedTop > restingTop + 80f)

        rule.onNodeWithTag("sheet-body").performTouchInput {
            up()
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()

        assertEquals("Expected single dismiss request on drag release", 1, dismissCalls)
        val exitingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected exit animation to continue downward from release offset ($draggedTop), got $exitingTop",
            exitingTop >= draggedTop - 2f,
        )

        // Tap scrim mid-exit: must be ignored because visible is now false.
        rule.onNodeWithTag("root").performTouchInput {
            click(Offset(centerX, 24f))
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()
        assertEquals("Mid-exit scrim tap must not re-invoke onDismissRequest", 1, dismissCalls)

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals("Expected onExited once exit transition completes", 1, exitedCalls)
    }

    @Test
    fun mintSheetOverlayUsesUpdatedReduceMotionOnDragSettle() {
        var reduce by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduce) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            dragHandle = true,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Dynamic Reduce Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        val restingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value

        // Flip reduced motion on after initial composition.
        reduce = true
        rule.waitForIdle()

        // Drag below dismiss threshold and release: must snap back immediately using currentReduce.
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f))
            up()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val afterTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected immediate snap back to restingTop=$restingTop with updated reduce=true, got $afterTop",
            abs(afterTop - restingTop) < 1f,
        )
    }

    @Test
    fun overlayPredictiveBackSuppressesMotionUnderReduceMotionAndStillCommits() {
        var dismissCalls = 0
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = { dismissCalls++ },
                            dragHandle = true,
                        ) {
                            Box(Modifier.fillMaxWidth().height(220.dp).testTag("sheet-body")) {
                                Text("Reduced Back Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val restingBounds = rule.onNodeWithTag("sheet-body").getUnclippedBoundsInRoot()
        val backDispatcher = requireNotNull(dispatcher)

        rule.runOnUiThread {
            backDispatcher.dispatchOnBackStarted(
                BackEventCompat(0f, 200f, 0f, BackEventCompat.EDGE_LEFT),
            )
            backDispatcher.dispatchOnBackProgressed(
                BackEventCompat(120f, 200f, 0.75f, BackEventCompat.EDGE_LEFT),
            )
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val duringBackBounds = rule.onNodeWithTag("sheet-body").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected static vertical bounds under reduced motion: resting=${restingBounds.top}, during=${duringBackBounds.top}",
            abs(duringBackBounds.top.value - restingBounds.top.value) < 0.5f,
        )
        assertTrue(
            "Expected static horizontal bounds under reduced motion: resting=${restingBounds.left}, during=${duringBackBounds.left}",
            abs(duringBackBounds.left.value - restingBounds.left.value) < 0.5f,
        )

        rule.runOnUiThread {
            backDispatcher.onBackPressed()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        assertEquals("Predictive back commit must still invoke onDismissRequest under reduced motion", 1, dismissCalls)
    }

    @Test
    fun mintSheetOverlayClampsUpwardDragUnderReduceMotion() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            dragHandle = true,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Reduced Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val restingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value

        // Drag upward past top bound: under reduced motion, sheet must stay strictly at restingTop (zero overshoot).
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, -180f))
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val duringUpDragTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertEquals(
            "Expected zero upward overshoot under reduced motion",
            restingTop,
            duringUpDragTop,
            0.5f,
        )
    }

    @Test
    fun mintSheetOverlayAccumulatesRapidNestedScrollDeltasWithoutSnapRace() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            dragHandle = true,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Rapid Delta Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val restingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value

        // Dispatch multiple rapid downward deltas within a single touch gesture before any frame settles.
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 40f), delayMillis = 0L)
            moveBy(Offset(0f, 60f), delayMillis = 0L)
            moveBy(Offset(0f, 60f), delayMillis = 0L)
            moveBy(Offset(0f, 60f), delayMillis = 0L)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val draggedTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        // Touch slop consumes ~24px (~8dp) from the first move; remaining ~196px (~65dp) must accumulate,
        // NOT collapse to only the last 60px (~20dp) delta.
        assertTrue(
            "Expected rapid consecutive nested-scroll deltas to accumulate past 45dp (resting=$restingTop, got=$draggedTop)",
            draggedTop - restingTop > 45f,
        )
    }

    @Test
    fun mintSheetOverlayUnwindsUpwardRubberBandInPreScrollWhenReduceMotionDisabled() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            dragHandle = true,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(260.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("sheet-body"),
                            ) {
                                Text("Rubber Band Sheet")
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        val restingTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value

        // Drag upward to engage upward rubber-band offset (negative dragOffsetY).
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, -200f))
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val rubberTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected upward rubber-band overshoot when reduced motion is off (resting=$restingTop, got=$rubberTop)",
            rubberTop < restingTop - 2f,
        )

        // Reverse drag downward: onPreScroll should unwind the negative rubber-band offset smoothly back to restingTop.
        rule.onNodeWithTag("sheet-body").performTouchInput {
            moveBy(Offset(0f, 30f))
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val unwoundTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected downward drag to unwind upward rubber-band offset (rubberTop=$rubberTop, unwoundTop=$unwoundTop, resting=$restingTop)",
            unwoundTop > rubberTop + 1f,
        )
    }
}
