package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CalendarTimelineQuickAddTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun mountCalendarScreen(app: GokeApp) {
        val settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT, defaultBlockMinutes = 45)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.CALENDAR)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = settings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CalendarScreen()
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun emptySlotTapInDayAndThreeDayOpensPreFilledQuickAddAndCreatesBlock() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        mountCalendarScreen(app)
        val today = LocalDate.now()

        // Switch to Day mode
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()

        // Tap an empty slot on today's column
        rule.onNodeWithTag("timeline_day_col_$today").performTouchInput {
            click(Offset(x = width * 0.5f, y = height * 0.1f))
        }
        rule.waitForIdle()

        // QuickAddSheet opens with pre-filled date/time range pill
        rule.onNodeWithContentDescription("确定").assertIsDisplayed()
        saveShot("android_timeline_empty_tap_quick_add")

        // Type title and submit
        rule.onNode(hasSetTextAction()).performTextInput("空槽位速记")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.title == "空槽位速记" && it.blockStart != null }
        }
        val expectedDefaultMinutes = app.settings.flow.value.defaultBlockMinutes
        val created =
            app.repo.snapshot.value.tasks
                .first { it.title == "空槽位速记" }
        assertEquals(today, created.blockStart?.toLocalDate())
        assertEquals(expectedDefaultMinutes, created.blockMinutes)
        assertEquals(0, (created.blockStart?.minute ?: -1) % 15)

        // Switch to 3-Day mode and tap tomorrow's column
        rule.onAllNodesWithText("3日").onFirst().performClick()
        rule.waitForIdle()
        val tomorrow = today.plusDays(1)
        rule.onNodeWithTag("timeline_day_col_$tomorrow").performTouchInput {
            click(Offset(x = width * 0.5f, y = height * 0.12f))
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("次日空槽位")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").performClick()

        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.title == "次日空槽位" && it.blockStart != null }
        }
        val tomorrowTask =
            app.repo.snapshot.value.tasks
                .first { it.title == "次日空槽位" }
        assertEquals(tomorrow, tomorrowTask.blockStart?.toLocalDate())
        assertEquals(expectedDefaultMinutes, tomorrowTask.blockMinutes)
    }

    @Test
    fun expandedDrawerProvidesQuickAddAndPreservesTapToPlace() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "seed-drawer-quickadd",
                    description = "seed",
                    source = Source.MANUAL,
                    createdAt = System.currentTimeMillis(),
                    changes =
                        listOf(
                            Change.Add(
                                Task(
                                    id = "t-unscheduled-1",
                                    title = "待排期任务",
                                    startDate = today,
                                    estimateMinutes = 30,
                                ),
                            ),
                        ),
                ),
                record = false,
            )
        }

        mountCalendarScreen(app)
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()

        // Expand unscheduled drawer
        rule.onNodeWithText("未排期 (1)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("待排期任务").assertIsDisplayed()
        rule.onNodeWithText("新建").assertIsDisplayed()
        saveShot("android_timeline_drawer_with_quick_add")

        // Tap "新建" inside expanded drawer -> collapses drawer & opens QuickAddSheet
        rule.onNodeWithText("新建").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").assertIsDisplayed()
        rule.onAllNodesWithText("待排期任务").assertCountEquals(0)

        // Submit a task from drawer quick-add
        rule.onNode(hasSetTextAction()).performTextInput("抽屉新建任务")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("确定").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.title == "抽屉新建任务" }
        }
        val drawerTask =
            app.repo.snapshot.value.tasks
                .first { it.title == "抽屉新建任务" }
        assertEquals(null, drawerTask.blockStart)

        // Re-expand drawer and select "待排期任务" for tap-to-place
        rule.onNodeWithText("未排期 (2)").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("待排期任务").performClick()
        rule.waitForIdle()

        // Tap column -> places selected task instead of opening QuickAddSheet
        rule.onNodeWithTag("timeline_day_col_$today").performTouchInput {
            click(Offset(x = width * 0.5f, y = height * 0.15f))
        }
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.tasks
                .any { it.id == "t-unscheduled-1" && it.blockStart != null }
        }
        val placed =
            app.repo.snapshot.value.tasks
                .first { it.id == "t-unscheduled-1" }
        assertNotNull(placed.blockStart)
        assertEquals(30, placed.blockMinutes)
        assertEquals(LocalDateTime.of(today, placed.blockStart!!.toLocalTime()), placed.blockStart)
        rule.onAllNodesWithContentDescription("确定").assertCountEquals(0)
    }
}
