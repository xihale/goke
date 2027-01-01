package app.goke.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Attachment
import app.goke.data.Attachments
import app.goke.data.CURRENT_TELEMETRY_NOTICE_VERSION
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.GokeRoot
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class StaleGestureCaptureRegressionTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun pngBytes(): ByteArray =
        Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
        )

    @Test
    fun segmentedPillHorizontalDragSelectsUpdatedOptionWhenSizeUnchanged() {
        var options by mutableStateOf(listOf("v1_a" to "Left", "v1_b" to "Right"))
        var selected by mutableStateOf("v1_a")
        val selectedEvents = mutableListOf<String>()

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxWidth().padding(16.dp)) {
                        SegmentedPill(
                            options = options,
                            selected = selected,
                            onSelect = {
                                selected = it
                                selectedEvents.add(it)
                            },
                            modifier = Modifier.testTag("seg_pill"),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        // Replace option values while keeping options.size == 2.
        options = listOf("v2_a" to "Left", "v2_b" to "Right")
        selected = "v2_a"
        rule.waitForIdle()

        // Drag horizontally from the first segment to the second segment.
        rule.onNodeWithTag("seg_pill").performTouchInput {
            swipe(
                start = Offset(width * 0.2f, centerY),
                end = Offset(width * 0.85f, centerY),
                durationMillis = 120L,
            )
        }
        rule.waitForIdle()

        assertEquals(listOf("v2_b"), selectedEvents)
        assertEquals("v2_b", selected)
    }

    @Test
    fun timeWheelsSettledScrollUsesUpdatedSelectedAndOnSelectCallback() {
        val hoursLabel = app.getString(R.string.dial_hours)
        var hour by mutableIntStateOf(8)
        var listenerGeneration by mutableIntStateOf(1)
        val callbacks = mutableListOf<Pair<Int, Int>>()

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    val gen = listenerGeneration
                    TimeWheels(
                        hour = hour,
                        minute = 0,
                        onHour = { next ->
                            callbacks.add(gen to next)
                            hour = next
                        },
                        onMinute = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        // Externally update both selected value and onHour callback after LaunchedEffect(state) started.
        hour = 10
        listenerGeneration = 2
        rule.waitForIdle()

        // Scroll the hour wheel upward so a new hour settles at center.
        rule.onNodeWithContentDescription("$hoursLabel 10").performTouchInput {
            swipe(
                start = Offset(centerX, bottom - 12f),
                end = Offset(centerX, top + 12f),
                durationMillis = 120L,
            )
        }
        rule.waitForIdle()

        assertTrue("Expected settled wheel scroll to invoke updated callback", callbacks.isNotEmpty())
        assertTrue(
            "Expected all callbacks after listener update to come from generation 2, got $callbacks",
            callbacks.all { (gen, _) -> gen == 2 },
        )
        assertTrue("Expected hour to change from 10, got $hour", hour != 10)
    }

    @Test
    fun attachmentEditorTapOpensUpdatedIndexAfterLeadingItemRemoved() {
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        val imgA = Attachment(name = "photo-a.png", file = "stale_idx_a.png", mime = "image/png")
        val imgB = Attachment(name = "photo-b.png", file = "stale_idx_b.png", mime = "image/png")
        val imgC = Attachment(name = "photo-c.png", file = "stale_idx_c.png", mime = "image/png")
        listOf(imgA, imgB, imgC).forEach { att ->
            Attachments.path(app, att)?.let { f ->
                f.parentFile?.mkdirs()
                f.writeBytes(pngBytes())
            }
        }
        var items by mutableStateOf(listOf(imgA, imgB, imgC))

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalReduceMotion provides true,
                ) {
                    AttachmentEditor(
                        items = items,
                        onChange = { items = it },
                        imageColumns = 3,
                    )
                }
            }
        }
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.onAllNodesWithContentDescription("photo-b.png").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        // Remove the leading attachment so photo-b shifts from index 1 -> 0 while keeping the same file key.
        items = listOf(imgB, imgC)
        rule.waitForIdle()

        // Tap photo-b; ImageViewerDialog should open at index 0 (photo-b), not stale index 1 (photo-c).
        val closeLabel = app.getString(R.string.close)
        rule.onNodeWithContentDescription("photo-b.png").performClick()
        rule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                rule.onNodeWithContentDescription(closeLabel).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        rule.waitForIdle()

        rule.onNodeWithText("1 / 2").assertIsDisplayed()
        rule.onNodeWithContentDescription(closeLabel).performClick()
        rule.waitForIdle()
    }

    @Test
    fun flatOptionRowTogglesSelectionWithoutCompositionGatingRegression() {
        var selected by mutableStateOf(false)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    FlatOptionRow(
                        label = "Option Alpha",
                        selected = selected,
                        onClick = { selected = !selected },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Option Alpha").assertIsNotSelected().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Option Alpha").assertIsSelected().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Option Alpha").assertIsNotSelected()
    }

    @Test
    fun gokeRootSkipsPerFrameRecompositionDuringRouteTransitionWhenFocusPillHidden() {
        app.focusTimer.cancelActive()
        app.settings.update {
            it.copy(
                darkMode = DarkMode.LIGHT,
                telemetryNoticeVersion = CURRENT_TELEMETRY_NOTICE_VERSION,
            )
        }
        val counts = mutableMapOf<String, Int>()
        lateinit var navRef: Nav

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            navRef = nav
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalReduceMotion provides false,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    GokeRoot(
                        app = app,
                        incoming = null,
                        initialTab = Tab.ME,
                        nav = nav,
                        onIncomingHandled = {},
                    )
                }
            }
        }
        rule.waitUntil(5_000L) { app.repo.ready.value }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { navRef.push(Route.About) }
        rule.mainClock.advanceTimeByFrame()
        val afterPushCount = counts["GokeRoot"] ?: 0

        // Advance across 10 animation frames of the route transition; GokeRoot must not recompose per frame.
        repeat(10) {
            rule.mainClock.advanceTimeBy(16L)
        }
        val afterFramesCount = counts["GokeRoot"] ?: 0
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertTrue(
            "Expected GokeRoot not to recompose per frame during route transition (afterPush=$afterPushCount, afterFrames=$afterFramesCount)",
            afterFramesCount - afterPushCount <= 1,
        )
    }
}
