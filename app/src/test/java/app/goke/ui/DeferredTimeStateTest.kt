package app.goke.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.NextUps
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.todo.SmartList
import app.goke.core.todo.TaskLogic
import app.goke.data.Settings
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.TodayScreen
import app.goke.ui.screens.TodoScreen
import app.goke.ui.screens.todoIndexOf
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 验证四张主 Tab 将 30 秒时间状态读取下沉到叶作用域与边界键控状态后的行为：
 * 1. 同日 30 秒心跳不触发主 Tab 根作用域与非本周 WeekGrid 重组；
 * 2. 跨午夜时 `rememberTodayGated` 通过 `derivedStateOf` 触发四张主 Tab 刷新日期相关视图；
 * 3. `rememberTimeBoundaryEpoch` 与五项粗粒度计算在边界前后输出一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class DeferredTimeStateTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun seedSnapshot(
        app: GokeApp,
        baseDate: LocalDate,
    ): Snapshot =
        runBlocking {
            app.repo.load()
            val ts = System.currentTimeMillis()
            val existing =
                app.repo.snapshot.value
                    .live()
            val sem =
                (existing.currentSemester ?: Semester(id = "sem-defer-test", name = "2026-2027-1", week1Monday = baseDate, totalWeeks = 16, updatedAt = ts))
                    .copy(
                        week1Monday = baseDate.with(java.time.DayOfWeek.MONDAY),
                        totalWeeks = 16,
                        updatedAt = ts,
                    )
            val morningCourse =
                Course(
                    id = "course-morning",
                    semesterId = sem.id,
                    name = "高等数学",
                    teacher = "张老师",
                    room = "教1-101",
                    dayOfWeek = baseDate.dayOfWeek.value,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                    colorIndex = 0,
                    updatedAt = ts,
                )
            val afternoonCourse =
                Course(
                    id = "course-afternoon",
                    semesterId = sem.id,
                    name = "数据结构",
                    teacher = "李老师",
                    room = "教2-202",
                    dayOfWeek = baseDate.dayOfWeek.value,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = (1..16).toSet(),
                    colorIndex = 1,
                    updatedAt = ts,
                )
            val timedTask =
                Task(
                    id = "task-timed",
                    title = "提交实验报告",
                    due = LocalDateTime.of(baseDate, java.time.LocalTime.of(18, 0)),
                    dueHasTime = true,
                    updatedAt = ts,
                )
            val courseTask =
                Task(
                    id = "task-course-next",
                    title = "高数习题",
                    courseId = morningCourse.id,
                    dueBeforeNextClass = true,
                    updatedAt = ts,
                )
            val overdueTask =
                Task(
                    id = "task-overdue",
                    title = "补交作业",
                    due = LocalDateTime.of(baseDate.minusDays(1), java.time.LocalTime.of(20, 0)),
                    dueHasTime = true,
                    updatedAt = ts,
                )
            val changes =
                buildList {
                    existing.currentSemester?.let { add(Change.Modify(it, sem)) } ?: add(Change.Add(sem))
                    existing.courses.forEach { add(Change.Remove(it)) }
                    existing.tasks.forEach { add(Change.Remove(it)) }
                    add(Change.Add(morningCourse))
                    add(Change.Add(afternoonCourse))
                    add(Change.Add(timedTask))
                    add(Change.Add(courseTask))
                    add(Change.Add(overdueTask))
                }
            app.repo.commit(ChangeSet("seed-defer-$ts", "seed", Source.MANUAL, ts, changes))
            app.repo.snapshot.value
                .live()
        }

    private fun mountTab(
        app: GokeApp,
        nowState: MutableState<LocalDateTime>,
        counts: MutableMap<String, Int>,
        content: @Composable () -> Unit,
    ) {
        val visibleState = mutableStateOf(true)
        rule.setContent {
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings()) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides visibleState,
                    LocalNowOverride provides nowState,
                    LocalRecompositionCounter provides { key ->
                        counts[key] = (counts[key] ?: 0) + 1
                    },
                ) {
                    content()
                }
            }
        }
        // 等待首帧与延迟预加载（beyondViewport）稳定
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
    }

    @Test
    fun rememberTodayGatedUsesDerivedStateOfAndUpdatesAtMidnight() {
        val baseDate = LocalDate.of(2026, 9, 7)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(9, 10, 0)))
        var recompositions = 0
        var observedDate: LocalDate? = null

        rule.setContent {
            CompositionLocalProvider(LocalNowOverride provides fakeNow) {
                val nowState = rememberNowGatedState()
                val today by rememberTodayGated(nowState)
                recompositions++
                observedDate = today
                Text("date:$today")
            }
        }
        rule.waitForIdle()
        val baseline = recompositions
        assertEquals(baseDate, observedDate)

        // 同日多次 30 秒心跳不触发重组
        fakeNow.value = fakeNow.value.plusSeconds(30)
        rule.waitForIdle()
        fakeNow.value = fakeNow.value.plusSeconds(30)
        rule.waitForIdle()
        fakeNow.value = LocalDateTime.of(baseDate, java.time.LocalTime.of(23, 59, 30))
        rule.waitForIdle()
        assertEquals("Same-day ticks must not recompose rememberTodayGated reader", baseline, recompositions)
        assertEquals(baseDate, observedDate)

        // 跨午夜后刷新
        val nextDay = baseDate.plusDays(1)
        fakeNow.value = LocalDateTime.of(nextDay, java.time.LocalTime.of(0, 0, 0))
        rule.waitForIdle()
        assertTrue("Midnight rollover must recompose rememberTodayGated reader", recompositions > baseline)
        assertEquals(nextDay, observedDate)
        rule.onNodeWithText("date:$nextDay").assertExists()
    }

    @Test
    fun timetableScreenZeroRootRecompositionsOnSameDayTicksAndRefreshesAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        seedSnapshot(app, baseDate)
        // 选在 09:00（上课中），不跨越任何课程开始/结束或午夜边界
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(9, 0, 0)))
        val counts = mutableMapOf<String, Int>()

        mountTab(app, fakeNow, counts) { TimetableScreen() }

        val rootBaseline = counts["TimetableScreen"] ?: 0
        val week1Baseline = counts["WeekGrid:1"] ?: 0
        val week2Baseline = counts["WeekGrid:2"] ?: 0
        assertTrue("TimetableScreen should have composed initially", rootBaseline > 0)

        repeat(3) {
            fakeNow.value = fakeNow.value.plusSeconds(30)
            rule.waitForIdle()
        }

        assertEquals("TimetableScreen root must not recompose on same-day 30s ticks", rootBaseline, counts["TimetableScreen"] ?: 0)
        assertEquals("Current week WeekGrid must not recompose on same-day 30s ticks", week1Baseline, counts["WeekGrid:1"] ?: 0)
        assertEquals("Non-current week WeekGrid must not recompose on same-day 30s ticks", week2Baseline, counts["WeekGrid:2"] ?: 0)

        // 跨午夜刷新
        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), java.time.LocalTime.of(0, 0, 30))
        rule.waitForIdle()
        assertTrue("TimetableScreen must refresh on midnight rollover", (counts["TimetableScreen"] ?: 0) > rootBaseline)
    }

    @Test
    fun todoScreenZeroRootRecompositionsOnSameDayTicksAndRefreshesAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        seedSnapshot(app, baseDate)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(10, 30, 0)))
        val counts = mutableMapOf<String, Int>()

        mountTab(app, fakeNow, counts) { TodoScreen() }

        val rootBaseline = counts["TodoScreen"] ?: 0
        assertTrue("TodoScreen should have composed initially", rootBaseline > 0)

        repeat(3) {
            fakeNow.value = fakeNow.value.plusSeconds(30)
            rule.waitForIdle()
        }

        assertEquals("TodoScreen root must not recompose on same-day 30s ticks", rootBaseline, counts["TodoScreen"] ?: 0)

        // 跨午夜刷新
        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), java.time.LocalTime.of(0, 0, 30))
        rule.waitForIdle()
        assertTrue("TodoScreen must refresh on midnight rollover", (counts["TodoScreen"] ?: 0) > rootBaseline)
    }

    @Test
    fun todayScreenZeroRootRecompositionsOnSameDayTicksAndRefreshesAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        seedSnapshot(app, baseDate)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(10, 30, 0)))
        val counts = mutableMapOf<String, Int>()

        mountTab(app, fakeNow, counts) { TodayScreen() }

        val rootBaseline = counts["TodayScreen"] ?: 0
        assertTrue("TodayScreen should have composed initially", rootBaseline > 0)

        repeat(3) {
            fakeNow.value = fakeNow.value.plusSeconds(30)
            rule.waitForIdle()
        }

        assertEquals("TodayScreen root must not recompose on same-day 30s ticks", rootBaseline, counts["TodayScreen"] ?: 0)

        // 跨午夜刷新
        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), java.time.LocalTime.of(0, 0, 30))
        rule.waitForIdle()
        assertTrue("TodayScreen must refresh on midnight rollover", (counts["TodayScreen"] ?: 0) > rootBaseline)
    }

    @Test
    fun calendarScreenZeroRootRecompositionsOnSameDayTicksAndRefreshesAtMidnight() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        seedSnapshot(app, baseDate)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(10, 30, 0)))
        val counts = mutableMapOf<String, Int>()

        mountTab(app, fakeNow, counts) { CalendarScreen() }

        val rootBaseline = counts["CalendarScreen"] ?: 0
        assertTrue("CalendarScreen should have composed initially", rootBaseline > 0)

        repeat(3) {
            fakeNow.value = fakeNow.value.plusSeconds(30)
            rule.waitForIdle()
        }

        assertEquals("CalendarScreen root must not recompose on same-day 30s ticks", rootBaseline, counts["CalendarScreen"] ?: 0)

        // 跨午夜刷新
        fakeNow.value = LocalDateTime.of(baseDate.plusDays(1), java.time.LocalTime.of(0, 0, 30))
        rule.waitForIdle()
        assertTrue("CalendarScreen must refresh on midnight rollover", (counts["CalendarScreen"] ?: 0) > rootBaseline)
    }

    @Test
    fun calendarScreenDateTapsZeroRootRecompositionsAndQuickAddUsesTappedDate() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        seedSnapshot(app, baseDate)
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(10, 30, 0)))
        val counts = mutableMapOf<String, Int>()

        mountTab(app, fakeNow, counts) { CalendarScreen() }

        val rootBaseline = counts["CalendarScreen"] ?: 0
        assertTrue("CalendarScreen should have composed initially", rootBaseline > 0)

        val weekdayFull = app.resources.getStringArray(R.array.weekday_full)

        fun fullDatePrefix(d: LocalDate): String =
            app.getString(
                R.string.fmt_full_date,
                d.year,
                d.monthValue,
                d.dayOfMonth,
                weekdayFull[(d.dayOfWeek.value - 1).coerceIn(0, 6)],
            )

        val firstDate = LocalDate.of(2026, 9, 10)
        val secondDate = LocalDate.of(2026, 9, 15)
        rule.onNodeWithContentDescription(fullDatePrefix(firstDate), substring = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(fullDatePrefix(secondDate), substring = true).performClick()
        rule.waitForIdle()

        assertEquals(
            "CalendarScreen root must not recompose when tapping dates while QuickAddSheet is closed",
            rootBaseline,
            counts["CalendarScreen"] ?: 0,
        )

        rule.onNodeWithContentDescription(app.getString(R.string.shortcut_add_task)).performClick()
        rule.mainClock.advanceTimeBy(500L)
        rule.waitForIdle()

        val expectedAnchorLabel = app.dueLabel(secondDate.atStartOfDay(), false, baseDate)
        rule.onNodeWithText(expectedAnchorLabel).assertExists()
    }

    @Test
    fun boundaryEpochOnlyInvalidatesWhenCrossingThresholdsAndComputationsMatch() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val baseDate = LocalDate.of(2026, 9, 7)
        val snap = seedSnapshot(app, baseDate)
        val sem = snap.currentSemester!!

        val inclusiveBoundary = LocalDateTime.of(baseDate, java.time.LocalTime.of(14, 0, 0))
        val strictBoundary = LocalDateTime.of(baseDate, java.time.LocalTime.of(18, 0, 0))
        val fakeNow = mutableStateOf(LocalDateTime.of(baseDate, java.time.LocalTime.of(13, 0, 0)))
        var recomputations = 0
        var lastEpoch = -1L

        rule.setContent {
            val epoch by rememberTimeBoundaryEpoch(
                nowState = fakeNow,
                inclusiveBoundaries = listOf(inclusiveBoundary),
                strictBoundaries = listOf(strictBoundary),
            )
            recomputations++
            lastEpoch = epoch
        }
        rule.waitForIdle()
        val baseline = recomputations

        // 未跨界：30 秒心跳不触发重算
        fakeNow.value = LocalDateTime.of(baseDate, java.time.LocalTime.of(13, 0, 30))
        rule.waitForIdle()
        fakeNow.value = LocalDateTime.of(baseDate, java.time.LocalTime.of(13, 59, 30))
        rule.waitForIdle()
        assertEquals(baseline, recomputations)

        // 精确命中 inclusive 边界（now == 14:00:00）触发更新
        fakeNow.value = inclusiveBoundary
        rule.waitForIdle()
        assertEquals(baseline + 1, recomputations)
        val afterInclusive = lastEpoch

        // 命中 strict 边界 exact（18:00:00，due.isBefore(now) 仍为 false）不触发
        fakeNow.value = strictBoundary
        rule.waitForIdle()
        assertEquals(afterInclusive, lastEpoch)

        // 超过 strict 边界（18:00:30，due.isBefore(now) 为 true）触发更新
        fakeNow.value = strictBoundary.plusSeconds(30)
        rule.waitForIdle()
        assertEquals(baseline + 2, recomputations)

        // 验证五项核心计算与 TodoIndex 结构等价性保持一致
        val t1 = LocalDateTime.of(baseDate, java.time.LocalTime.of(10, 30, 0))
        val t2 = t1.plusSeconds(30)
        assertEquals(
            TaskLogic.occurrenceCounts(snap.tasks, sem, snap.courses, snap.exceptions, t1),
            TaskLogic.occurrenceCounts(snap.tasks, sem, snap.courses, snap.exceptions, t2),
        )
        val idx1 = todoIndexOf(snap, t1)
        val idx2 = todoIndexOf(snap, t2)
        assertEquals(idx1, idx2)
        assertEquals(
            TaskLogic.timeline(idx1.topTasks, t1) { idx1.due[it.id] },
            TaskLogic.timeline(idx2.topTasks, t2) { idx2.due[it.id] },
        )
        assertEquals(
            TaskLogic.filter(snap.tasks, SmartList.OVERDUE, t1),
            TaskLogic.filter(snap.tasks, SmartList.OVERDUE, t2),
        )
        assertEquals(
            NextUps.find(snap, t1),
            NextUps.find(snap, t2),
        )

        // 跨过 18:00 逾期边界后，TaskLogic.filter(OVERDUE) 正确纳入 task-timed
        val afterDue = strictBoundary.plusSeconds(30)
        val overdueAfter = TaskLogic.filter(snap.tasks, SmartList.OVERDUE, afterDue).map { it.id }.toSet()
        assertTrue("task-timed must become overdue after 18:00", "task-timed" in overdueAfter)
    }
}
