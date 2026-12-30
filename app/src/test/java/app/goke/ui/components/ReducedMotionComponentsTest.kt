package app.goke.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ReducedMotionComponentsTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun pressScaleNodeKeepsFullScaleWhenReduceMotionEnabled() {
        val source = MutableInteractionSource()
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(
                        modifier = Modifier.size(120.dp).background(Color.White).testTag("container"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(100.dp)
                                    .mintPressScale(source = source, pressedScale = 0.5f)
                                    .background(Color.Red)
                                    .testTag("target"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        runBlocking { source.emit(PressInteraction.Press(Offset.Zero)) }
        rule.mainClock.advanceTimeBy(200)
        rule.waitForIdle()

        val bitmap = rule.onNodeWithTag("target").captureToImage().asAndroidBitmap()
        // At scale 1f, corners remain red; if scaled to 0.5f, corners would show the white backdrop.
        assertEquals(Color.Red.toArgb(), bitmap.getPixel(4, 4))
    }

    @Test
    fun pressScaleNodeScalesOnPressWhenReduceMotionDisabled() {
        val source = MutableInteractionSource()
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(
                        modifier = Modifier.size(120.dp).background(Color.White).testTag("container"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(100.dp)
                                    .mintPressScale(source = source, pressedScale = 0.5f)
                                    .background(Color.Red)
                                    .testTag("target"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        runBlocking { source.emit(PressInteraction.Press(Offset.Zero)) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()

        val bitmap = rule.onNodeWithTag("target").captureToImage().asAndroidBitmap()
        // At scale 0.5f centered inside 100dp, corner (4, 4) shows white while center remains red.
        assertEquals(Color.White.toArgb(), bitmap.getPixel(4, 4))
        assertEquals(Color.Red.toArgb(), bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
    }

    @Test
    fun mintBottomSheetConfirmDismissReboundSnapsWhenReduceMotionEnabled() {
        var confirmCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            needsConfirmOnDismiss = true,
                            onDismissConfirmRequest = { confirmCalls++ },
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
                                Text("Editor Sheet")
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

        // Drag down past the 96dp dismiss threshold via nested scroll.
        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 450f))
            up()
        }
        // Advance a single frame (no spring duration): reduced motion must snap back immediately.
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        assertTrue("Expected confirm callback to be invoked", confirmCalls >= 1)
        val afterTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected sheet to snap back to restingTop=$restingTop without animation, but got $afterTop",
            abs(afterTop - restingTop) < 1f,
        )
    }

    @Test
    fun mintBottomSheetConfirmDismissReboundAnimatesWhenReduceMotionDisabled() {
        var confirmCalls = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(Modifier.fillMaxSize()) {
                        MintSheetOverlay(
                            visible = true,
                            onDismissRequest = {},
                            needsConfirmOnDismiss = true,
                            onDismissConfirmRequest = { confirmCalls++ },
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
                                Text("Editor Sheet")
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

        rule.onNodeWithTag("sheet-body").performTouchInput {
            down(center)
            moveBy(Offset(0f, 450f))
            up()
        }
        // Advance just 16ms: with reduced motion off, spring rebound is still in progress.
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()

        assertTrue("Expected confirm callback to be invoked", confirmCalls >= 1)
        val midAnimTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected sheet rebound to still be animating at 16ms (restingTop=$restingTop, midAnimTop=$midAnimTop)",
            midAnimTop > restingTop + 5f,
        )

        // Advance enough time for spring rebound to settle.
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val settledTop =
            rule
                .onNodeWithTag("sheet-body")
                .getUnclippedBoundsInRoot()
                .top.value
        assertTrue(
            "Expected sheet to settle at restingTop=$restingTop, but got $settledTop",
            abs(settledTop - restingTop) < 1f,
        )
    }

    @Test
    fun mintProgressIndicatorRendersStaticArcWhenReduceMotionEnabled() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(
                        modifier = Modifier.size(60.dp).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        MintProgressIndicator(
                            modifier = Modifier.size(40.dp).testTag("circular-static"),
                            color = Color.Red,
                            trackColor = Color.Transparent,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val node = rule.onNodeWithTag("circular-static")
        node.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate,
            ),
        )
        val frame1 = node.captureToImage().asAndroidBitmap()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        val frame2 = node.captureToImage().asAndroidBitmap()

        assertTrue("Expected MintProgressIndicator to remain static under reduced motion", frame1.sameAs(frame2))
    }

    @Test
    fun mintProgressIndicatorAnimatesWhenReduceMotionDisabled() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(
                        modifier = Modifier.size(60.dp).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        MintProgressIndicator(
                            modifier = Modifier.size(40.dp).testTag("circular-anim"),
                            color = Color.Red,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val frame1 = rule.onNodeWithTag("circular-anim").captureToImage().asAndroidBitmap()

        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val frame2 = rule.onNodeWithTag("circular-anim").captureToImage().asAndroidBitmap()

        assertFalse("Expected MintProgressIndicator to animate when reduced motion is disabled", frame1.sameAs(frame2))
    }

    @Test
    fun mintLinearProgressIndicatorRendersStaticBarWhenReduceMotionEnabled() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(
                        modifier = Modifier.width(220.dp).height(24.dp).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        MintLinearProgressIndicator(
                            modifier = Modifier.width(200.dp).height(2.dp).testTag("linear-static"),
                            color = Color.Red,
                            trackColor = Color.Transparent,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val node = rule.onNodeWithTag("linear-static")
        node.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ProgressBarRangeInfo,
                ProgressBarRangeInfo.Indeterminate,
            ),
        )
        val bounds = node.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected custom 2.dp height to be preserved, got ${bounds.height}",
            abs(bounds.height.value - 2f) < 0.5f,
        )

        val frame1 = node.captureToImage().asAndroidBitmap()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        val frame2 = node.captureToImage().asAndroidBitmap()

        assertTrue("Expected MintLinearProgressIndicator to remain static under reduced motion", frame1.sameAs(frame2))
        val midY = frame1.height / 2
        assertEquals(Color.Red.toArgb(), frame1.getPixel(frame1.width / 2, midY))
        // Transparent trackColor falls back to color.copy(alpha = 0.2f), so track edge is tinted over white.
        assertNotEquals(Color.White.toArgb(), frame1.getPixel(10, midY))
    }

    @Test
    fun mintLinearProgressIndicatorAnimatesWhenReduceMotionDisabled() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Box(
                        modifier = Modifier.width(220.dp).height(24.dp).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        MintLinearProgressIndicator(
                            modifier = Modifier.width(200.dp).height(4.dp).testTag("linear-anim"),
                            color = Color.Red,
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val frame1 = rule.onNodeWithTag("linear-anim").captureToImage().asAndroidBitmap()

        rule.mainClock.advanceTimeBy(350)
        rule.waitForIdle()
        val frame2 = rule.onNodeWithTag("linear-anim").captureToImage().asAndroidBitmap()

        assertFalse("Expected MintLinearProgressIndicator to animate when reduced motion is disabled", frame1.sameAs(frame2))
    }

    @Test
    fun mintDialogOverlayRendersFullAlphaOnFrameOneAndReopenUnderReduceMotion() {
        var visible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        MintDialogOverlay(
                            visible = visible,
                            onDismissRequest = { visible = false },
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(160.dp)
                                        .background(Color.Red)
                                        .testTag("dialog-frame1-body"),
                            )
                        }
                    }
                }
            }
        }
        // Capture immediately before advancing frames: dialog must already be fully opaque on frame 1.
        val firstOpenBmp = rule.onNodeWithTag("dialog-frame1-body").captureToImage().asAndroidBitmap()
        assertEquals(
            "Expected MintDialogOverlay at full alpha on frame 1 under reduced motion",
            Color.Red.toArgb(),
            firstOpenBmp.getPixel(firstOpenBmp.width / 2, firstOpenBmp.height / 2),
        )

        // Close and re-open while mounted to confirm zero-alpha flash does not recur.
        visible = false
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        visible = true
        val reopenBmp = rule.onNodeWithTag("dialog-frame1-body").captureToImage().asAndroidBitmap()
        assertEquals(
            "Expected MintDialogOverlay at full alpha on re-open frame 1 under reduced motion",
            Color.Red.toArgb(),
            reopenBmp.getPixel(reopenBmp.width / 2, reopenBmp.height / 2),
        )
    }

    @Test
    fun mintSheetOverlayRendersFullAlphaOnFrameOneAndReopenUnderReduceMotion() {
        var visible by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        MintSheetOverlay(
                            visible = visible,
                            onDismissRequest = { visible = false },
                            containerColor = Color.Red,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .background(Color.Red)
                                        .testTag("sheet-frame1-body"),
                            )
                        }
                    }
                }
            }
        }
        val firstOpenBmp = rule.onNodeWithTag("sheet-frame1-body").captureToImage().asAndroidBitmap()
        assertEquals(
            "Expected MintSheetOverlay at full alpha on frame 1 under reduced motion",
            Color.Red.toArgb(),
            firstOpenBmp.getPixel(firstOpenBmp.width / 2, firstOpenBmp.height / 2),
        )

        visible = false
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        visible = true
        val reopenBmp = rule.onNodeWithTag("sheet-frame1-body").captureToImage().asAndroidBitmap()
        assertEquals(
            "Expected MintSheetOverlay at full alpha on re-open frame 1 under reduced motion",
            Color.Red.toArgb(),
            reopenBmp.getPixel(reopenBmp.width / 2, reopenBmp.height / 2),
        )
    }

    @Test
    fun holdDragMenuRendersFullAlphaOnFrameOneAndReopenUnderReduceMotion() {
        var selected by mutableStateOf("a")
        val options =
            listOf(
                HoldDragOption(value = "a", label = "Option A"),
                HoldDragOption(value = "b", label = "Option B"),
            )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        HoldDragMenu(
                            options = options,
                            selected = selected,
                            onSelect = { selected = it },
                            modifier = Modifier.testTag("hold-drag-trigger"),
                        ) {
                            Text("Trigger")
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        // Tap trigger to open while mounted; verify popup renders at full alpha on frame 1.
        rule.onNodeWithTag("hold-drag-trigger").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val firstPopupBmp = rule.onNodeWithText("Option A").captureToImage().asAndroidBitmap()
        val firstAlpha = android.graphics.Color.alpha(firstPopupBmp.getPixel(firstPopupBmp.width / 2, firstPopupBmp.height / 2))
        assertEquals("Expected HoldDragMenu popup at full alpha on frame 1 under reduced motion", 255, firstAlpha)

        // Select an option to close, then re-open and verify frame 1 again.
        rule.onNodeWithText("Option B").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertEquals("b", selected)

        rule.onNodeWithTag("hold-drag-trigger").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val reopenPopupBmp = rule.onNodeWithText("Option A").captureToImage().asAndroidBitmap()
        val reopenAlpha = android.graphics.Color.alpha(reopenPopupBmp.getPixel(reopenPopupBmp.width / 2, reopenPopupBmp.height / 2))
        assertEquals("Expected HoldDragMenu popup at full alpha on re-open frame 1 under reduced motion", 255, reopenAlpha)
    }
}
