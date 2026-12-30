package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class FloatingNavBarPressScaleTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun countDifferentPixels(
        a: Bitmap,
        b: Bitmap,
    ): Int {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var diff = 0
        // Inspect the upper 60% of the tab slot where the 24.dp icon is rendered.
        val iconRegionHeight = (a.height * 0.6f).toInt().coerceAtLeast(1)
        for (y in 0 until iconRegionHeight) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) {
                    diff++
                }
            }
        }
        return diff
    }

    @Test
    fun pressingActiveTabScalesVisibleIconAndReboundsOnRelease() {
        var currentTab by mutableStateOf(Tab.TIMETABLE)
        val timetableLabel = context.getString(R.string.tab_timetable)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalReduceMotion provides false,
                    LocalLiquidGlassEnabled provides false,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        FloatingNavBar(
                            tab = currentTab,
                            onTab = { currentTab = it },
                            modifier = Modifier.testTag("floating-nav"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val activeTabNode = rule.onNodeWithText(timetableLabel)
        val resting = activeTabNode.captureToImage().asAndroidBitmap()

        activeTabNode.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val pressed = activeTabNode.captureToImage().asAndroidBitmap()

        val pressedDiff = countDifferentPixels(resting, pressed)
        assertTrue(
            "Expected active tab icon in ClipOp.Intersect layer to scale on press, but icon pixels were unchanged",
            pressedDiff > 0,
        )

        activeTabNode.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val released = activeTabNode.captureToImage().asAndroidBitmap()

        val reboundDiff = countDifferentPixels(resting, released)
        assertEquals("Expected active tab icon to rebound cleanly to resting scale after release", 0, reboundDiff)
    }

    @Test
    fun pressingUnselectedTabScalesPreservesSingleSemanticsAndDispatchesOnce() {
        var currentTab by mutableStateOf(Tab.TODAY)
        val dispatched = mutableListOf<Tab>()
        val timetableLabel = context.getString(R.string.tab_timetable)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalReduceMotion provides false,
                    LocalLiquidGlassEnabled provides false,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        FloatingNavBar(
                            tab = currentTab,
                            onTab = {
                                dispatched += it
                                currentTab = it
                            },
                            modifier = Modifier.testTag("floating-nav"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        // Only the base layer exposes Role.Tab semantics; active lens layer stays non-semantic.
        rule
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertCountEquals(Tab.entries.size)

        val unselectedTabNode = rule.onNodeWithText(timetableLabel)
        val resting = unselectedTabNode.captureToImage().asAndroidBitmap()

        unselectedTabNode.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val pressed = unselectedTabNode.captureToImage().asAndroidBitmap()

        val pressedDiff = countDifferentPixels(resting, pressed)
        assertTrue(
            "Expected unselected tab icon to scale on press, but icon pixels were unchanged",
            pressedDiff > 0,
        )

        unselectedTabNode.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()

        assertEquals(listOf(Tab.TIMETABLE), dispatched)
        assertEquals(Tab.TIMETABLE, currentTab)
    }

    @Test
    fun pressingActiveTabDoesNotScaleWhenReduceMotionEnabled() {
        val timetableLabel = context.getString(R.string.tab_timetable)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalReduceMotion provides true,
                    LocalLiquidGlassEnabled provides false,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        FloatingNavBar(
                            tab = Tab.TIMETABLE,
                            onTab = {},
                            modifier = Modifier.testTag("floating-nav"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val activeTabNode = rule.onNodeWithText(timetableLabel)
        val resting = activeTabNode.captureToImage().asAndroidBitmap()

        activeTabNode.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val pressed = activeTabNode.captureToImage().asAndroidBitmap()

        assertEquals(0, countDifferentPixels(resting, pressed))
        activeTabNode.performTouchInput { up() }
    }
}
