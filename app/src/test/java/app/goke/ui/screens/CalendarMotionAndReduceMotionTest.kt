package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalTabVisible
import app.goke.ui.Tab
import app.goke.ui.fullDate
import app.goke.ui.monthDayWeekday
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.yearMonth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CalendarMotionAndReduceMotionTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("/tmp/$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 5_000L)
    }

    private fun seedTasks(
        app: GokeApp,
        vararg tasks: Task,
    ) {
        runBlocking {
            app.repo.load()
            val nowMs = System.currentTimeMillis()
            val snap =
                app.repo.snapshot.value
                    .live()
            snap.tasks.forEach { t ->
                app.repo.commit(Edits.delete(app.repo.snapshot.value, t, "cleanup task", nowMs))
            }
            if (tasks.isNotEmpty()) {
                app.repo.commit(Edits.saveAll(app.repo.snapshot.value, tasks.toList(), "seed tasks", nowMs))
            }
        }
    }

    private fun setCalendarScreen(
        app: GokeApp,
        reduceMotion: Boolean,
    ) {
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.CALENDAR)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalReduceMotion provides reduceMotion,
                ) {
                    CalendarScreen()
                }
            }
        }
    }

    private fun pickDistinctDayInSameMonth(today: LocalDate): LocalDate = if (today.dayOfMonth <= 15) today.plusDays(3) else today.minusDays(3)

    @Test
    fun calendarMonthSwipeAndDayTapAnimateTitleAndDayAgenda() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        val otherDay = pickDistinctDayInSameMonth(today)
        val todayTask = Task(id = "cal-t-today", title = "提交电路实验报告", due = today.atStartOfDay(), dueHasTime = false)
        val otherTask = Task(id = "cal-t-other", title = "准备线性代数小测", due = otherDay.atStartOfDay(), dueHasTime = false)
        seedTasks(app, todayTask, otherTask)

        setCalendarScreen(app, reduceMotion = false)
        rule.waitForIdle()

        val currentMonthTitle = app.yearMonth(today)
        val nextMonthTitle = app.yearMonth(today.plusMonths(1))
        rule.onNodeWithText(currentMonthTitle).assertIsDisplayed()
        rule.onNodeWithText(app.monthDayWeekday(today)).assertIsDisplayed()
        rule.onNodeWithText("提交电路实验报告").assertIsDisplayed()
        saveShot("calendar_motion_today")

        // Tap another day in the same month -> DayAgendaSection crossfades heading, counts, and agenda
        rule.onAllNodesWithContentDescription(app.fullDate(otherDay), substring = true).onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.monthDayWeekday(otherDay)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.cal_day_todo_count, 1)).assertIsDisplayed()
        rule.onNodeWithText("准备线性代数小测").assertIsDisplayed()
        rule.onNodeWithText("提交电路实验报告").assertDoesNotExist()
        saveShot("calendar_motion_other_day")

        // Swipe forward to next month -> CalendarTitle animates to next month
        rule.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.85f, height * 0.25f),
                end = Offset(width * 0.15f, height * 0.25f),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText(nextMonthTitle).assertIsDisplayed()
        saveShot("calendar_motion_next_month")

        // Swipe backward -> CalendarTitle animates back to current month
        rule.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.15f, height * 0.25f),
                end = Offset(width * 0.85f, height * 0.25f),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText(currentMonthTitle).assertIsDisplayed()
    }

    @Test
    fun calendarReduceMotionSnapsTitleAndDayAgendaImmediately() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val today = LocalDate.now()
        val otherDay = pickDistinctDayInSameMonth(today)
        val todayTask = Task(id = "cal-rm-today", title = "整理高数错题", due = today.atStartOfDay(), dueHasTime = false)
        val otherTask = Task(id = "cal-rm-other", title = "完成编译原理作业", due = otherDay.atStartOfDay(), dueHasTime = false)
        seedTasks(app, todayTask, otherTask)

        rule.mainClock.autoAdvance = false
        setCalendarScreen(app, reduceMotion = true)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(app.monthDayWeekday(today)).assertIsDisplayed()
        rule.onNodeWithText("整理高数错题").assertIsDisplayed()

        // Tap another day -> under reduce motion, DayAgendaSection swaps immediately on next frame
        rule.onAllNodesWithContentDescription(app.fullDate(otherDay), substring = true).onFirst().performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithText(app.monthDayWeekday(otherDay)).assertIsDisplayed()
        rule.onNodeWithText("完成编译原理作业").assertIsDisplayed()
        rule.onNodeWithText("整理高数错题").assertDoesNotExist()
    }
}
