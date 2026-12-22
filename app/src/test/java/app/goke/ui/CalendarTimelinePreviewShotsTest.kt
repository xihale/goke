package app.goke.ui

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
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
class CalendarTimelinePreviewShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val buildDir = File("build/shots").apply { mkdirs() }
        val buildFile = File(buildDir, "$name.png")
        buildFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", buildFile.exists() && buildFile.length() > 10_000L)
    }

    private fun seedTimelineData(app: GokeApp) {
        val today = LocalDate.now()
        val week1Monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val tomorrow = today.plusDays(1)
        val periods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 0), LocalTime.of(8, 45)),
                PeriodTime(2, LocalTime.of(8, 55), LocalTime.of(9, 40)),
                PeriodTime(3, LocalTime.of(10, 0), LocalTime.of(10, 45)),
                PeriodTime(4, LocalTime.of(10, 55), LocalTime.of(11, 40)),
                PeriodTime(5, LocalTime.of(14, 0), LocalTime.of(14, 45)),
                PeriodTime(6, LocalTime.of(14, 55), LocalTime.of(15, 40)),
            )
        val sem = Semester(id = "sem-tl", name = "2026秋", week1Monday = week1Monday, totalWeeks = 18, periods = periods)
        val todayDow = today.dayOfWeek.value
        val tomorrowDow = tomorrow.dayOfWeek.value
        val courses =
            listOf(
                Course(
                    id = "c-algo",
                    semesterId = sem.id,
                    name = "数据结构与算法",
                    room = "教二-301",
                    dayOfWeek = todayDow,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..18).toSet(),
                    colorIndex = 1,
                ),
                Course(
                    id = "c-os",
                    semesterId = sem.id,
                    name = "操作系统",
                    room = "教三-204",
                    dayOfWeek = todayDow,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = (1..18).toSet(),
                    colorIndex = 2,
                ),
                Course(
                    id = "c-net",
                    semesterId = sem.id,
                    name = "计算机网络",
                    room = "信院-108",
                    dayOfWeek = tomorrowDow,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = (1..18).toSet(),
                    colorIndex = 4,
                ),
            )
        val events =
            listOf(
                Event(
                    id = "ev-allday",
                    title = "学院学术讲座日",
                    start = today.atStartOfDay(),
                    end = today.atStartOfDay(),
                    allDay = true,
                ),
                Event(
                    id = "ev-overlap",
                    title = "小组讨论",
                    location = "图书馆研讨室",
                    start = today.atTime(9, 0),
                    end = today.atTime(10, 30),
                    allDay = false,
                ),
            )
        val tasks =
            listOf(
                Task(
                    id = "t-blocked",
                    title = "复习动态规划习题",
                    blockStart = today.atTime(15, 0),
                    blockMinutes = 90,
                ),
                Task(
                    id = "t-blocked-tomorrow",
                    title = "整理计网笔记",
                    blockStart = tomorrow.atTime(14, 30),
                    blockMinutes = 60,
                ),
                Task(
                    id = "t-unscheduled-1",
                    title = "高数第5章作业",
                    due = today.atTime(22, 0),
                    dueHasTime = true,
                    estimateMinutes = 60,
                ),
                Task(
                    id = "t-unscheduled-2",
                    title = "整理实验报告",
                    estimateMinutes = 45,
                ),
                Task(
                    id = "t-unscheduled-3",
                    title = "背英语六级词汇",
                    due = today.atTime(23, 0),
                    estimateMinutes = 30,
                ),
            )
        runBlocking {
            val sem0 = app.repo.snapshot.value.currentSemester
            val semChange = if (sem0 != null) Change.Modify(sem0, sem.copy(id = sem0.id)) else Change.Add(sem)
            val resolvedSemId = sem0?.id ?: sem.id
            val changes =
                buildList<Change> {
                    add(semChange)
                    courses.forEach { add(Change.Add(it.copy(semesterId = resolvedSemId))) }
                    events.forEach { add(Change.Add(it)) }
                    tasks.forEach { add(Change.Add(it)) }
                }
            app.repo.commit(ChangeSet("seed-tl", "seed", Source.MANUAL, System.currentTimeMillis(), changes), record = false)
        }
    }

    @Test
    fun renderDayAndThreeDayTimelineAndDrawer() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedTimelineData(app)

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

        // Switch to Day mode
        rule.onAllNodesWithText("日").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("学院学术讲座日").assertIsDisplayed()
        saveShot("android_calendar_day")

        // Expand Unscheduled Todo Drawer
        rule.onNodeWithText("未排期 (3)").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("高数第5章作业").onLast().assertIsDisplayed()
        saveShot("android_calendar_drawer")

        // Tap a task in the drawer to enter tap-to-place mode
        rule.onAllNodesWithText("高数第5章作业").onLast().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("轻触时间格放置「高数第5章作业」").assertIsDisplayed()

        // Cancel tap-to-place and switch to 3-Day mode
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3日").performClick()
        rule.waitForIdle()
        saveShot("android_calendar_3day")
    }
}
