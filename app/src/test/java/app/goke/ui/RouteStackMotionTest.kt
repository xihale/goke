package app.goke.ui

import androidx.activity.BackEventCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.components.rememberLiquidGlassBackdrop
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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

    @Test
    fun isTabsOccludedCoversRootTransitionsDepthAndPredictiveBack() {
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val motion = RouteStackMotion(initialEntry = null)
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
        }
        rule.waitForIdle()

        // Root tabs (depth 0): never occluded.
        assertFalse(isTabsOccluded(motion))

        // Pushing depth 0 -> depth 1: Tabs slides out with parallax, not occluded.
        nav.push(Route.Faq())
        val entry1 = requireNotNull(nav.topEntry)
        motion.syncTarget(entry1, reduce = false)
        assertFalse(isTabsOccluded(motion))

        // Settled on depth 1: Tabs is occluded.
        motion.inTransition = false
        motion.outgoingEntry = null
        assertTrue(isTabsOccluded(motion))

        // Depth-1 predictive back at or below 0.001f threshold remains occluded.
        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry1.id,
                    progress = 0.001f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 0f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertTrue(isTabsOccluded(motion))

        // Depth-1 predictive back above 0.001f threshold unoccludes Tabs immediately.
        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry1.id,
                    progress = 0.15f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 12f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertFalse(isTabsOccluded(motion))

        // Canceling predictive back back to 0f re-occludes Tabs.
        rule.runOnUiThread {
            motion.cancelPredictive(entryId = entry1.id, scope = scope, reduce = true)
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertTrue(isTabsOccluded(motion))

        // Pushing depth 1 -> depth 2: Tabs stays occluded.
        nav.push(Route.About)
        val entry2 = requireNotNull(nav.topEntry)
        motion.syncTarget(entry2, reduce = false)
        assertTrue(isTabsOccluded(motion))

        // Settled on depth 2: Tabs stays occluded.
        motion.inTransition = false
        motion.outgoingEntry = null
        assertTrue(isTabsOccluded(motion))

        // Predictive back at depth 2 peeks at depth 1 (not Tabs), so Tabs stays occluded.
        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry2.id,
                    progress = 0.4f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 20f,
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertTrue(isTabsOccluded(motion))

        // Popping depth 2 -> depth 1: Tabs stays occluded.
        nav.pop()
        motion.syncTarget(entry1, reduce = false)
        assertTrue(isTabsOccluded(motion))

        // Settled back on depth 1: Tabs stays occluded.
        motion.inTransition = false
        motion.outgoingEntry = null
        assertTrue(isTabsOccluded(motion))

        // Popping depth 1 -> depth 0: Tabs becomes visible immediately.
        nav.pop()
        motion.syncTarget(null, reduce = false)
        assertFalse(isTabsOccluded(motion))

        // Settled back on root tabs: Tabs stays visible.
        motion.inTransition = false
        motion.outgoingEntry = null
        assertFalse(isTabsOccluded(motion))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tabsDrawSpySkipsWhenSettledOnSecondaryRouteAndResumesOnPredictiveBackOrPop() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = Actions(app, app.scope, nav)
        val motion = RouteStackMotion(initialEntry = null)
        var onRoute by mutableStateOf(false)
        var invalidateTick by mutableIntStateOf(0)
        var spyDrawCount = 0
        lateinit var scope: CoroutineScope

        fun drawFrame() {
            rule.runOnUiThread {
                Snapshot.sendApplyNotifications()
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.onRoot().captureToImage()
        }

        rule.mainClock.autoAdvance = false
        rule.setContent {
            scope = rememberCoroutineScope()
            val backdrop = rememberLiquidGlassBackdrop()
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides false,
                ) {
                    Tabs(
                        nav = nav,
                        onRoute = onRoute,
                        motion = motion,
                        backdrop = backdrop,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    // Read state so tests can trigger draw invalidation on demand.
                                    invalidateTick
                                    spyDrawCount += 1
                                    drawContent()
                                },
                        )
                    }
                }
            }
        }
        drawFrame()
        assertTrue("Expected Tabs draw spy to execute on root tabs", spyDrawCount > 0)

        // Settle on a depth-1 secondary route: Tabs draw spy must not execute.
        nav.push(Route.Faq())
        val entry1 = requireNotNull(nav.topEntry)
        rule.runOnUiThread {
            onRoute = true
            motion.syncTarget(entry1, reduce = true)
        }
        drawFrame()

        val countWhileSettled = spyDrawCount
        rule.runOnUiThread { invalidateTick += 1 }
        drawFrame()
        assertEquals(
            "Tabs draw spy must not execute while settled on a secondary route",
            countWhileSettled,
            spyDrawCount,
        )

        // Depth-1 predictive back resumes Tabs drawing immediately.
        rule.runOnUiThread {
            scope.launch {
                motion.onPredictiveProgress(
                    entryId = entry1.id,
                    progress = 0.25f,
                    swipeEdge = BackEventCompat.EDGE_LEFT,
                    deltaY = 16f,
                )
            }
        }
        drawFrame()
        assertTrue(
            "Expected Tabs draw spy to resume during depth-1 predictive back",
            spyDrawCount > countWhileSettled,
        )

        // Canceling predictive back stops Tabs drawing again.
        rule.runOnUiThread {
            motion.cancelPredictive(entryId = entry1.id, scope = scope, reduce = true)
        }
        drawFrame()
        val countAfterCancel = spyDrawCount
        rule.runOnUiThread { invalidateTick += 1 }
        drawFrame()
        assertEquals(
            "Tabs draw spy must skip again after predictive back settles back to 0",
            countAfterCancel,
            spyDrawCount,
        )

        // Popping back to root tabs resumes Tabs drawing immediately.
        nav.pop()
        rule.runOnUiThread {
            onRoute = false
            motion.syncTarget(null, reduce = false)
        }
        drawFrame()
        assertTrue(
            "Expected Tabs draw spy to resume immediately on pop back to depth 0",
            spyDrawCount > countAfterCancel,
        )
    }
}
