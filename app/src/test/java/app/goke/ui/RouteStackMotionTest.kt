package app.goke.ui

import androidx.activity.BackEventCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class RouteStackMotionTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun cancelPredictiveAnimatesVerticalDeltaSmoothlyWhenReduceMotionOff() {
        val nav = Nav(initialTab = Tab.TIMETABLE)
        nav.push(Route.Faq())
        val entry = requireNotNull(nav.topEntry)
        val motion = RouteStackMotion(entry)
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
        }
        rule.waitForIdle()

        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry.id,
                    progress = 0.6f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 120f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        assertEquals(0.6f, motion.livePredictiveProgress.value, 0.001f)
        assertEquals(120f, motion.liveDeltaY.value, 0.001f)

        rule.runOnUiThread {
            motion.cancelPredictive(entryId = entry.id, scope = scope, reduce = false)
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()

        assertTrue(
            "Expected liveDeltaY to animate smoothly instead of snapping to 0f at 16ms, got ${motion.liveDeltaY.value}",
            motion.liveDeltaY.value > 5f,
        )
        assertTrue(
            "Expected livePredictiveProgress to still be animating at 16ms, got ${motion.livePredictiveProgress.value}",
            motion.livePredictiveProgress.value > 0.05f,
        )

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        assertTrue("Expected liveDeltaY to settle to 0f, got ${motion.liveDeltaY.value}", abs(motion.liveDeltaY.value) < 1f)
        assertTrue(
            "Expected livePredictiveProgress to settle to 0f, got ${motion.livePredictiveProgress.value}",
            abs(motion.livePredictiveProgress.value) < 0.01f,
        )
        assertNull("Expected livePredictiveId cleared after cancel settle", motion.livePredictiveId)
    }

    @Test
    fun cancelPredictiveSnapsImmediatelyWhenReduceMotionOn() {
        val nav = Nav(initialTab = Tab.TIMETABLE)
        nav.push(Route.Faq())
        val entry = requireNotNull(nav.topEntry)
        val motion = RouteStackMotion(entry)
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
        }
        rule.waitForIdle()

        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry.id,
                    progress = 0.6f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 120f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnUiThread {
            motion.cancelPredictive(entryId = entry.id, scope = scope, reduce = true)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        assertEquals(0f, motion.liveDeltaY.value, 0.001f)
        assertEquals(0f, motion.livePredictiveProgress.value, 0.001f)
        assertNull(motion.livePredictiveId)
    }

    @Test
    fun recoverTabBackAnimatesTabDeltaYSmoothlyWhenAnimateTrue() {
        val motion = RouteStackMotion(initialEntry = null)
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
        }
        rule.waitForIdle()

        rule.runOnUiThread {
            scope.launch {
                motion.tabBackProgress.snapTo(0.5f)
                motion.tabDeltaY.snapTo(100f)
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnUiThread {
            motion.recoverTabBack(scope = scope, animate = true)
        }
        rule.mainClock.advanceTimeBy(16)
        rule.waitForIdle()

        assertTrue(
            "Expected tabDeltaY to animate smoothly instead of snapping to 0f at 16ms, got ${motion.tabDeltaY.value}",
            motion.tabDeltaY.value > 5f,
        )

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        assertTrue("Expected tabDeltaY to settle to 0f, got ${motion.tabDeltaY.value}", abs(motion.tabDeltaY.value) < 1f)
        assertTrue(
            "Expected tabBackProgress to settle to 0f, got ${motion.tabBackProgress.value}",
            abs(motion.tabBackProgress.value) < 0.01f,
        )
    }

    @Test
    fun routeStackHostAvoidsPerFrameRecompositionDuringPredictiveProgress() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TIMETABLE)
        nav.push(Route.Faq())
        nav.push(Route.About)
        val actions = Actions(app, app.scope, nav)
        val topEntry = requireNotNull(nav.topEntry)
        val motion = RouteStackMotion(topEntry)
        val counts = mutableMapOf<String, Int>()
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    RouteStackHost(
                        nav = nav,
                        modifier = Modifier.fillMaxSize(),
                        motion = motion,
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()

        // Cross the 0.001f threshold once to mount the PEEK layer.
        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = topEntry.id,
                    progress = 0.1f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 10f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val baseline = counts["RouteStackHost"] ?: 0
        assertTrue("Expected RouteStackHost to have composed", baseline > 0)

        // Update predictive progress across multiple mid-swipe frames: derivedStateOf must keep peekEntry stable.
        for (step in listOf(0.2f, 0.35f, 0.5f, 0.7f, 0.85f)) {
            rule.runOnUiThread {
                scope.launch {
                    motion.onPredictiveProgress(
                        entryId = topEntry.id,
                        progress = step,
                        swipeEdge = BackEventCompat.EDGE_LEFT,
                        deltaY = step * 80f,
                    )
                }
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }

        assertEquals(
            "RouteStackHost must not recompose per frame during predictive back progress",
            baseline,
            counts["RouteStackHost"] ?: 0,
        )
    }
}
