package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CalendarTimelinePolishTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedBusyDayAndInboxData(
        app: GokeApp,
        includeInboxTask: Boolean,
    ) {
        val today = LocalDate.now()
        val nowHour = LocalTime.now().hour.coerceIn(1, 20)
        val week1Monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val periods =
            listOf(
                PeriodTime(1, LocalTime.of(nowHour, 0), LocalTime.of(nowHour, 45)),
                PeriodTime(2, LocalTime.of(nowHour + 1, 0), LocalTime.of(nowHour + 1, 45)),
            )
        val sem = Semester(id = "sem-polish", name = "2026秋", week1Monday = week1Monday, totalWeeks = 18, periods = periods)
        val course =
            Course(
                id = "c-polish",
                semesterId = sem.id,
                name = "编译原理",
                teacher = "张教授",
                room = "教一-402",
                dayOfWeek = today.dayOfWeek.value,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..18).toSet(),
                colorIndex = 2,
            )
        val events =
            listOf(
                Event(id = "ev-1", title = "全天事件1", start = today.atStartOfDay(), end = today.atStartOfDay(), allDay = true),
                Event(id = "ev-2", title = "全天事件2", start = today.atStartOfDay(), end = today.atStartOfDay(), allDay = true),
                Event(id = "ev-3", title = "全天事件3", start = today.atStartOfDay(), end = today.atStartOfDay(), allDay = true),
            )
        val tasks =
            buildList {
                // 2 done tasks due today so they appear in all-day items (total 5) without adding to TODAY unscheduled count
                add(Task(id = "t-allday-4", title = "全天任务4", due = today.atTime(23, 0), done = true))
                add(Task(id = "t-allday-5", title = "全天任务5", due = today.atTime(23, 30), done = true))
                if (includeInboxTask) {
                    add(Task(id = "t-inbox-1", title = "收集箱待整理", estimateMinutes = 45))
                }
            }
        app.settings.update { it.copy(unifiedTasks = true) }
        runBlocking {
            app.repo.load()
            val sem0 = app.repo.snapshot.value.currentSemester
            val semChange = if (sem0 != null) Change.Modify(sem0, sem.copy(id = sem0.id)) else Change.Add(sem)
            val resolvedSemId = sem0?.id ?: sem.id
            val changes =
                buildList<Change> {
                    add(semChange)
                    add(Change.Add(course.copy(semesterId = resolvedSemId)))
                    events.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            app.repo.commit(ChangeSet("seed-polish", "seed", Source.MANUAL, System.currentTimeMillis(), changes), record = false)
        }
    }

    @Test
    fun allDayOverflowSheetCourseSheetAndDrawerFilterEmptyState() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedBusyDayAndInboxData(app, includeInboxTask = true)

        lateinit var capturedNav: Nav
        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.CALENDAR)
            capturedNav = nav
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CalendarScreen()
                }
            }
        }
        rule.waitForIdle()

        // Switch to Day mode
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()
        // 进入 Day 模式后 all-day 条等首帧快照/自动滚动落定，三枚事件 chip 与溢出徽标都进入语义树后再断言
        rule.waitUntil(timeoutMillis = 5_000) {
            listOf("全天事件1", "全天事件2", "全天事件3", "+2").all { label ->
                rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
        }

        // 5 all-day items -> 3 visible chips + "+2" overflow badge
        rule.onNodeWithText("全天事件1").assertIsDisplayed()
        rule.onNodeWithText("全天事件2").assertIsDisplayed()
        rule.onNodeWithText("全天事件3").assertIsDisplayed()
        rule.onNodeWithText("+2").assertIsDisplayed()
        rule.onAllNodesWithText("全天任务4").assertCountEquals(0)
        rule.onAllNodesWithText("全天任务5").assertCountEquals(0)
        saveShot("android_timeline_allday_overflow_strip")

        // Tap "+2" to open the day-scoped all-day overflow bottom sheet
        rule.onNodeWithText("+2").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("全天任务4").assertIsDisplayed()
        rule.onNodeWithText("全天任务5").assertIsDisplayed()
        saveShot("android_timeline_allday_overflow_sheet")

        // Tapping a task in the sheet opens task route
        rule.onNodeWithText("全天任务4").performClick()
        rule.waitForIdle()
        assertEquals(Route.TodoEdit("t-allday-4"), capturedNav.stack.lastOrNull()?.route)
        capturedNav.pop()
        rule.waitForIdle()

        // Expand Unscheduled Todo Drawer (total = 1 in INBOX, TODAY = 0)
        rule.onNodeWithText("未排期 (1)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("今天暂无未排期任务").assertIsDisplayed()
        rule.onNodeWithText("查看全部 (1)").assertIsDisplayed()
        saveShot("android_timeline_drawer_filter_empty")

        // Tap "查看全部 (1)" switches to ALL and displays the inbox task
        rule.onNodeWithText("查看全部 (1)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("收集箱待整理").assertIsDisplayed()

        // Collapse drawer and tap course block -> opens CourseSheet instead of pushing Route.CourseEdit
        rule.onNodeWithText("未排期 (1)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("编译原理").performClick()
        rule.waitForIdle()
        assertEquals(null, capturedNav.stack.lastOrNull()?.route)
        rule.onNodeWithText("张教授").assertIsDisplayed()
        saveShot("android_timeline_course_sheet")
    }

    @Test
    fun drawerShowsGlobalEmptyWithoutSwitchButtonWhenZeroTotalUnscheduled() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedBusyDayAndInboxData(app, includeInboxTask = false)

        val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.CALENDAR)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CalendarScreen()
                }
            }
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("未排期 (0)").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("暂无未排期任务").assertIsDisplayed()
        rule.onAllNodesWithText("今天暂无未排期任务").assertCountEquals(0)
        rule.onAllNodesWithText("查看全部 (0)").assertCountEquals(0)
    }
}
