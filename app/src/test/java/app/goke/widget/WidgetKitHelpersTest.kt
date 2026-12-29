package app.goke.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.subscription.SubscribedEvent
import app.goke.data.CourseColorMode
import app.goke.data.Settings
import app.goke.data.ThemeContrast
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.ui.theme.mintColors
import app.goke.ui.theme.resolveColorScheme
import app.goke.ui.theme.resolveCustomCourseColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetKitHelpersTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val ultraCompact = WidgetKit.sizeClassFor(widthDp = 80, heightDp = 70)
    private val compactRegular = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 70)
    private val compactTallSingleRow = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 120)
    private val wideTallSingleRow = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 120)
    private val defaultRegular = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 70)

    private fun <T> awaitAsyncBroadcast(
        count: Int = 1,
        action: () -> T,
    ): T {
        val latch = CountDownLatch(count)
        WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> latch.countDown() }
        return try {
            action().also {
                assertTrue("Async widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
            }
        } finally {
            WidgetKit.onAsyncBroadcastFinishedForTest = null
        }
    }

    @Test
    fun miniPaddingDpMatchesEmptyAndNextProfileAcrossAllTiers() {
        assertEquals(WidgetKit.MiniPaddingDp(8, 8, 8), WidgetKit.miniPaddingDp(ultraCompact))
        assertEquals(WidgetKit.MiniPaddingDp(14, 12, 8), WidgetKit.miniPaddingDp(compactRegular))
        assertEquals(WidgetKit.MiniPaddingDp(18, 16, 14), WidgetKit.miniPaddingDp(compactTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(18, 16, 14), WidgetKit.miniPaddingDp(wideTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(14, 12, 8), WidgetKit.miniPaddingDp(defaultRegular))
    }

    @Test
    fun miniPaddingDpMatchesScheduleAndNonCheckableTodayProfileAcrossAllTiers() {
        fun calc(size: WidgetKit.SizeClass) = WidgetKit.miniPaddingDp(size = size, ultraCompactVerticalDp = 6)

        assertEquals(WidgetKit.MiniPaddingDp(8, 8, 6), calc(ultraCompact))
        assertEquals(WidgetKit.MiniPaddingDp(14, 12, 8), calc(compactRegular))
        assertEquals(WidgetKit.MiniPaddingDp(18, 16, 14), calc(compactTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(18, 16, 14), calc(wideTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(14, 12, 8), calc(defaultRegular))
    }

    @Test
    fun miniPaddingDpMatchesActiveTodoAndCheckableTodayProfileAcrossAllTiers() {
        fun calc(size: WidgetKit.SizeClass) =
            WidgetKit.miniPaddingDp(
                size = size,
                compactStartDp = 8,
                tallSingleRowStartDp = 14,
                defaultStartDp = 10,
                ultraCompactVerticalDp = 6,
            )

        assertEquals(WidgetKit.MiniPaddingDp(8, 8, 6), calc(ultraCompact))
        assertEquals(WidgetKit.MiniPaddingDp(8, 12, 8), calc(compactRegular))
        assertEquals(WidgetKit.MiniPaddingDp(8, 16, 14), calc(compactTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(14, 16, 14), calc(wideTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(10, 12, 8), calc(defaultRegular))
    }

    @Test
    fun miniPaddingDpMatchesActiveParcelProfileAndCompactPrecedenceOverTallSingleRow() {
        fun calc(size: WidgetKit.SizeClass) =
            WidgetKit.miniPaddingDp(
                size = size,
                compactStartDp = 4,
                tallSingleRowStartDp = 14,
                defaultStartDp = 10,
                compactEndDp = 8,
                ultraCompactVerticalDp = 6,
            )

        assertEquals(WidgetKit.MiniPaddingDp(8, 8, 6), calc(ultraCompact))
        assertEquals(WidgetKit.MiniPaddingDp(4, 8, 8), calc(compactRegular))
        // compactWidth takes precedence over isTallSingleRow for start (4) and end (8), while vertical uses tallSingleRow (14)
        assertEquals(WidgetKit.MiniPaddingDp(4, 8, 14), calc(compactTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(14, 16, 14), calc(wideTallSingleRow))
        assertEquals(WidgetKit.MiniPaddingDp(10, 12, 8), calc(defaultRegular))
    }

    @Test
    fun applyMiniPaddingSetsExpectedPixelsOnDefaultAndCustomViewIds() {
        val parcelRv = RemoteViews(ctx.packageName, R.layout.widget_parcel_mini)
        WidgetKit.applyMiniPadding(
            ctx = ctx,
            views = parcelRv,
            size = compactTallSingleRow,
            compactStartDp = 4,
            tallSingleRowStartDp = 14,
            defaultStartDp = 10,
            compactEndDp = 8,
            ultraCompactVerticalDp = 6,
        )
        val parcelRoot = parcelRv.apply(ctx, FrameLayout(ctx)).findViewById<View>(R.id.widget_root)
        assertEquals(WidgetKit.dp(ctx, 4), parcelRoot.paddingLeft)
        assertEquals(WidgetKit.dp(ctx, 14), parcelRoot.paddingTop)
        assertEquals(WidgetKit.dp(ctx, 8), parcelRoot.paddingRight)
        assertEquals(WidgetKit.dp(ctx, 14), parcelRoot.paddingBottom)

        val nextRv = RemoteViews(ctx.packageName, R.layout.widget_next)
        WidgetKit.applyMiniPadding(ctx, nextRv, wideTallSingleRow, viewId = R.id.next_content)
        val nextContent = nextRv.apply(ctx, FrameLayout(ctx)).findViewById<View>(R.id.next_content)
        assertEquals(WidgetKit.dp(ctx, 18), nextContent.paddingLeft)
        assertEquals(WidgetKit.dp(ctx, 14), nextContent.paddingTop)
        assertEquals(WidgetKit.dp(ctx, 16), nextContent.paddingRight)
        assertEquals(WidgetKit.dp(ctx, 14), nextContent.paddingBottom)
    }

    @Test
    fun syncTickAlarmIgnoresDoneBlocksAllDayEventsPlainTasksAndRollsOverOvernight() {
        val day = LocalDate.of(2026, 9, 14)
        val timedEvent =
            Event(
                id = "e1",
                title = "Seminar",
                start = day.atTime(14, 0),
                end = day.atTime(15, 0),
                allDay = false,
            )
        val allDayEvent =
            Event(
                id = "e2",
                title = "Holiday",
                start = day.atStartOfDay(),
                end = day.plusDays(1).atStartOfDay(),
                allDay = true,
            )
        val overnightEvent =
            Event(
                id = "e3",
                title = "Late lab",
                start = day.atTime(23, 0),
                end = day.plusDays(1).atTime(1, 0),
                allDay = false,
            )
        val doneBlockTask =
            Task(
                id = "t_done_block",
                title = "Done block",
                done = true,
                blockStart = day.atTime(11, 0),
                blockMinutes = 60,
            )
        val plainTask =
            Task(
                id = "t_plain",
                title = "Due task",
                done = false,
                due = day.atTime(12, 30),
                dueHasTime = true,
            )
        val activeBlockTask =
            Task(
                id = "t_active_block",
                title = "Study",
                done = false,
                blockStart = day.atTime(16, 0),
                blockMinutes = 60,
            )
        val snap =
            Snapshot(
                events = listOf(timedEvent, allDayEvent, overnightEvent),
                tasks = listOf(doneBlockTask, plainTask, activeBlockTask),
            )
        val activeToday = setOf(WidgetKit.WidgetTarget.TODAY)

        // Done block (11:00-12:00), all-day event, and plain due task (12:30) must not trigger a tick
        assertEquals(
            day.atTime(14, 0),
            WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = day.atTime(10, 30), activeWidgets = activeToday),
        )
        // Active timed event end boundary and active block start boundary still schedule normally
        assertEquals(
            day.atTime(15, 0),
            WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = day.atTime(14, 30), activeWidgets = activeToday),
        )
        assertEquals(
            day.atTime(16, 0),
            WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = day.atTime(15, 30), activeWidgets = activeToday),
        )
        // Overnight interval ending after midnight still rolls over at 00:01 the next day
        assertEquals(
            day.plusDays(1).atTime(0, 1),
            WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = day.atTime(23, 30), activeWidgets = activeToday),
        )
    }

    @Test
    fun allSixWidgetMetadataFilesDisableOsPolling() {
        val infoXmls =
            listOf(
                R.xml.widget_today_info,
                R.xml.widget_schedule_info,
                R.xml.widget_weekly_timetable_info,
                R.xml.widget_parcel_info,
                R.xml.widget_todo_info,
                R.xml.widget_next_info,
                R.xml.widget_hotwater_info,
            )
        for (xmlRes in infoXmls) {
            ctx.resources.getXml(xmlRes).use { parser ->
                var event = parser.eventType
                var found = false
                while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "appwidget-provider") {
                        found = true
                        val attrs = android.util.Xml.asAttributeSet(parser)
                        val period =
                            ctx.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.updatePeriodMillis)).let { ta ->
                                try {
                                    ta.getInt(0, -1)
                                } finally {
                                    ta.recycle()
                                }
                            }
                        assertEquals("Expected updatePeriodMillis=0 for xmlRes=$xmlRes", 0, period)
                    }
                    event = parser.next()
                }
                assertTrue("appwidget-provider tag missing in xmlRes=$xmlRes", found)
            }
        }
    }

    @Test
    fun syncTickAlarmCoalescesActiveProvidersIntoSingleBoundaryRtcAlarmAndCancelsOnDisabled() {
        val day = LocalDate.of(2026, 9, 14)
        val now = day.atTime(9, 10)
        val ongoingEvent =
            Event(
                id = "e_ongoing",
                title = "Lab",
                start = day.atTime(9, 0),
                end = day.atTime(10, 0),
                allDay = false,
            )
        val snap = Snapshot(events = listOf(ongoingEvent))
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)
        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))

        // Pin Today, Schedule, and Next together
        awaitAsyncBroadcast(count = 3) {
            shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
            shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
        }

        // Calling syncTickAlarm multiple times still leaves exactly ONE shared RTC alarm
        WidgetKit.syncTickAlarm(ctx, snap, Settings(), now)
        WidgetKit.syncTickAlarm(ctx, snap, Settings(), now)

        assertEquals(1, shadowAm.scheduledAlarms.size)
        val scheduled = shadowAm.peekNextScheduledAlarm()
        assertNotNull(scheduled)
        assertEquals(AlarmManager.RTC, scheduled!!.getType())
        val expectedBoundaryMillis =
            day
                .atTime(10, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        assertEquals(expectedBoundaryMillis, scheduled.triggerAtMs)

        val tick =
            PendingIntent.getBroadcast(
                ctx,
                WidgetTickReceiver.REQUEST_CODE,
                Intent(ctx, WidgetTickReceiver::class.java).setAction(WidgetTickReceiver.ACTION_TICK),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
        val shadowPi = Shadows.shadowOf(requireNotNull(tick))
        assertEquals(WidgetTickReceiver.REQUEST_CODE, shadowPi.requestCode)
        assertEquals(PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT, shadowPi.flags)
        assertEquals(WidgetTickReceiver.ACTION_TICK, shadowPi.savedIntent.action)
        assertEquals(WidgetTickReceiver::class.java.name, shadowPi.savedIntent.component?.className)

        // Remove all pinned instances (simulated by passing excludingProvider on a single active provider)
        WidgetKit.cancelTickAlarm(ctx)
        assertEquals(0, shadowAm.scheduledAlarms.size)
        assertNull(shadowAm.peekNextScheduledAlarm())
    }

    @Test
    fun todoAndParcelWidgetsScheduleMidnightRolloverAndOnDisabledCancelsWhenLastRemoved() {
        val day = LocalDate.of(2026, 9, 14)
        val now = day.atTime(9, 10)
        val ongoingEvent =
            Event(
                id = "e_ongoing",
                title = "Lab",
                start = day.atTime(9, 0),
                end = day.atTime(10, 0),
                allDay = false,
            )
        val snap = Snapshot(events = listOf(ongoingEvent))
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)
        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))

        // No widgets pinned -> zero alarms
        assertNull(WidgetKit.syncTickAlarm(ctx, snap, Settings(), now))
        assertEquals(0, shadowAm.scheduledAlarms.size)

        // Pin TodoWidgetProvider -> schedules 00:01 midnight rollover (ignores intraday event)
        shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
        val scheduledAt = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now)
        assertEquals(day.plusDays(1).atTime(0, 1), scheduledAt)
        assertEquals(1, shadowAm.scheduledAlarms.size)

        // Removing the last TodoWidgetProvider via onDisabled cancels the shared alarm
        TodoWidgetProvider().onDisabled(ctx)
        assertEquals(0, shadowAm.scheduledAlarms.size)
        assertNull(shadowAm.peekNextScheduledAlarm())
    }

    @Test
    fun planRefreshRoutesOnlyAffectedWidgetsPerSnapshotSliceAndSettings() {
        val baseSem = Semester(id = "sem1", name = "2026 Fall", week1Monday = LocalDate.of(2026, 9, 1))
        val baseCourse =
            Course(
                id = "c1",
                semesterId = "sem1",
                name = "Algorithms",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
            )
        val baseTask = Task(id = "t1", title = "Read paper", done = false)
        val baseParcel =
            Task(
                id = "p1",
                title = "取件 12-34",
                source = Source.PARCEL,
                extra = mapOf("code" to "12-34"),
            )
        val baseList = TaskList(id = "l1", name = "Study")
        val baseSnap =
            Snapshot(
                semesters = listOf(baseSem),
                courses = listOf(baseCourse),
                tasks = listOf(baseTask, baseParcel),
                lists = listOf(baseList),
            )
        val baseSettings = Settings()

        // 1. Initial emission refreshes all 5 providers and reschedules tick
        val initialPlan = WidgetKit.planRefresh(null, baseSnap, null, baseSettings)
        assertEquals(WidgetKit.WidgetTarget.entries.toSet(), initialPlan.targets)
        assertTrue(initialPlan.rescheduleTick)

        // 2. No-op emission produces empty plan
        val noopPlan = WidgetKit.planRefresh(baseSnap, baseSnap, baseSettings, baseSettings)
        assertTrue(noopPlan.isEmpty)

        // 3. Mutating only non-parcel tasks refreshes Todo, Today, Next, Exam (skips Schedule and Parcel)
        val nonParcelSnap = baseSnap.put(baseTask.copy(done = true))
        val nonParcelPlan = WidgetKit.planRefresh(baseSnap, nonParcelSnap, baseSettings, baseSettings)
        assertEquals(
            setOf(WidgetKit.WidgetTarget.TODO, WidgetKit.WidgetTarget.TODAY, WidgetKit.WidgetTarget.NEXT, WidgetKit.WidgetTarget.EXAM),
            nonParcelPlan.targets,
        )
        assertTrue(nonParcelPlan.rescheduleTick)

        // 4. Mutating only parcel tasks refreshes Parcel, Todo, Today, Next (skips Schedule)
        val parcelSnap = baseSnap.put(baseParcel.copy(done = true))
        val parcelPlan = WidgetKit.planRefresh(baseSnap, parcelSnap, baseSettings, baseSettings)
        assertEquals(
            setOf(
                WidgetKit.WidgetTarget.PARCEL,
                WidgetKit.WidgetTarget.TODO,
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
            ),
            parcelPlan.targets,
        )
        assertTrue(parcelPlan.rescheduleTick)

        // 5. Mutating only courses, semesters, or exceptions refreshes Schedule, Today, Next (skips Todo and Parcel)
        val coursePlan = WidgetKit.planRefresh(baseSnap, baseSnap.put(baseCourse.copy(name = "OS")), baseSettings, baseSettings)
        val semesterPlan = WidgetKit.planRefresh(baseSnap, baseSnap.put(baseSem.copy(name = "2026 Winter")), baseSettings, baseSettings)
        val exceptionPlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap.put(CourseException(id = "ex1", courseId = "c1", week = 1, type = ExceptionType.CANCEL)),
                baseSettings,
                baseSettings,
            )
        val expectedCourseTargets =
            setOf(
                WidgetKit.WidgetTarget.SCHEDULE,
                WidgetKit.WidgetTarget.WEEKLY,
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
                WidgetKit.WidgetTarget.EXAM,
            )
        val expectedCourseAppearanceOnlyTargets =
            setOf(
                WidgetKit.WidgetTarget.SCHEDULE,
                WidgetKit.WidgetTarget.WEEKLY,
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
            )
        assertEquals(expectedCourseTargets, coursePlan.targets)
        assertEquals(expectedCourseTargets, semesterPlan.targets)
        assertEquals(expectedCourseTargets, exceptionPlan.targets)
        assertTrue(coursePlan.rescheduleTick)
        assertTrue(semesterPlan.rescheduleTick)
        assertTrue(exceptionPlan.rescheduleTick)

        // 6. Mutating only events refreshes Today, Next, Exam, and Countdown
        val eventSnap =
            baseSnap.put(
                Event(
                    id = "e1",
                    title = "Talk",
                    start = LocalDate.of(2026, 9, 14).atTime(15, 0),
                    end = LocalDate.of(2026, 9, 14).atTime(16, 0),
                ),
            )
        val eventPlan = WidgetKit.planRefresh(baseSnap, eventSnap, baseSettings, baseSettings)
        assertEquals(
            setOf(
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
                WidgetKit.WidgetTarget.EXAM,
                WidgetKit.WidgetTarget.COUNTDOWN,
            ),
            eventPlan.targets,
        )
        assertTrue(eventPlan.rescheduleTick)

        // 7. Mutating only lists refreshes Todo, Today, Next without rescheduling alarm
        val listPlan = WidgetKit.planRefresh(baseSnap, baseSnap.put(baseList.copy(name = "Work")), baseSettings, baseSettings)
        assertEquals(
            setOf(WidgetKit.WidgetTarget.TODO, WidgetKit.WidgetTarget.TODAY, WidgetKit.WidgetTarget.NEXT),
            listPlan.targets,
        )
        assertFalse(listPlan.rescheduleTick)

        // 8. Widget-affecting settings vs unrelated settings
        val blockSettingsPlan =
            WidgetKit.planRefresh(baseSnap, baseSnap, baseSettings, baseSettings.copy(defaultBlockMinutes = 45))
        assertEquals(setOf(WidgetKit.WidgetTarget.TODAY, WidgetKit.WidgetTarget.NEXT), blockSettingsPlan.targets)
        assertTrue(blockSettingsPlan.rescheduleTick)

        val teacherPlan =
            WidgetKit.planRefresh(baseSnap, baseSnap, baseSettings, baseSettings.copy(showTeacher = !baseSettings.showTeacher))
        assertEquals(expectedCourseAppearanceOnlyTargets, teacherPlan.targets)
        assertFalse(teacherPlan.rescheduleTick)

        val themeScopePlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                baseSettings,
                baseSettings.copy(themeScopeWidgets = !baseSettings.themeScopeWidgets),
            )
        assertEquals(
            expectedCourseTargets +
                WidgetKit.WidgetTarget.COUNTDOWN +
                WidgetKit.WidgetTarget.FOCUS +
                WidgetKit.WidgetTarget.HABIT_TODAY +
                WidgetKit.WidgetTarget.HABIT_HEATMAP,
            themeScopePlan.targets,
        )
        assertFalse(themeScopePlan.rescheduleTick)

        val colorModePlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                baseSettings,
                baseSettings.copy(courseColorMode = CourseColorMode.PLANT_CLASSIC),
            )
        assertEquals(expectedCourseAppearanceOnlyTargets, colorModePlan.targets)
        assertFalse(colorModePlan.rescheduleTick)

        val deferredExamPlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                baseSettings,
                baseSettings.copy(deferredExamKeys = setOf("course:c1:1")),
            )
        assertEquals(setOf(WidgetKit.WidgetTarget.EXAM), deferredExamPlan.targets)
        assertTrue(deferredExamPlan.rescheduleTick)

        val unrelatedSettingsPlan =
            WidgetKit.planRefresh(
                baseSnap,
                baseSnap,
                baseSettings,
                baseSettings.copy(autoBackup = !baseSettings.autoBackup, remindCourse = !baseSettings.remindCourse),
            )
        assertTrue(unrelatedSettingsPlan.isEmpty)
    }

    @Test
    fun widgetListFactoryHandlesLifecycleStableIdsViewTypeCountAndOutOfBoundsFallback() {
        var sourceRows = listOf("alpha" to "Row A", "beta" to "Row B")
        val rendered = mutableListOf<String>()
        val factory =
            WidgetListFactory(
                ctx = ctx,
                fallbackLayoutRes = R.layout.widget_todo_item,
                viewTypeCount = 2,
                loadRows = { sourceRows },
                stableKey = { it.first },
                renderItem = { (_, title) ->
                    rendered += title
                    RemoteViews(ctx.packageName, R.layout.widget_todo_item)
                },
            )

        assertTrue(factory.hasStableIds())
        assertNull(factory.loadingView)
        assertEquals(2, factory.viewTypeCount)
        assertEquals(0, factory.count)
        assertEquals(3L, factory.getItemId(3))

        factory.onCreate()
        factory.onDataSetChanged()
        assertEquals(2, factory.count)
        assertEquals("alpha".hashCode().toLong(), factory.getItemId(0))
        assertEquals("beta".hashCode().toLong(), factory.getItemId(1))
        assertEquals(5L, factory.getItemId(5))

        val validView = factory.getViewAt(0)
        assertEquals(listOf("Row A"), rendered)
        assertEquals(R.layout.widget_todo_item, validView.layoutId)

        val fallbackView = factory.getViewAt(99)
        assertEquals(listOf("Row A"), rendered)
        assertEquals(R.layout.widget_todo_item, fallbackView.layoutId)

        sourceRows = emptyList()
        factory.onDataSetChanged()
        assertEquals(0, factory.count)
        factory.onDestroy()
    }

    @Test
    fun refreshAffectedWidgetsTargetsOnlyHabitWidgetsOnHabitCheckInWithoutTickReschedule() {
        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)

        awaitAsyncBroadcast(count = 2) {
            shadowMgr.createWidget(TodayHabitsWidgetProvider::class.java, R.layout.widget_habit_today)
            shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
        }
        WidgetKit.cancelTickAlarm(ctx)
        assertEquals(0, shadowAm.scheduledAlarms.size)

        val habit = Habit(id = "h1", name = "Drink Water")
        val prevSnap = Snapshot(habits = listOf(habit))
        val currSnap =
            prevSnap.copy(
                habitCheckIns =
                    listOf(
                        HabitCheckIn(
                            id = "c1",
                            habitId = habit.id,
                            date = LocalDate.of(2026, 9, 14),
                        ),
                    ),
            )

        val plan = WidgetKit.refreshAffectedWidgets(ctx, prevSnap, currSnap, Settings())
        assertEquals(
            setOf(WidgetKit.WidgetTarget.HABIT_TODAY, WidgetKit.WidgetTarget.HABIT_HEATMAP),
            plan.targets,
        )
        assertFalse("Habit check-in must not reschedule the shared widget tick alarm", plan.rescheduleTick)
        assertEquals(0, shadowAm.scheduledAlarms.size)
    }

    @Test
    fun refreshAffectedWidgetsTargetsOnlyAffectedWidgetsOnTaskCompletion() {
        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))
        shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
        awaitAsyncBroadcast(count = 1) {
            shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
        }

        val regularTask = Task(id = "t1", title = "Submit report", done = false)
        val parcelTask =
            Task(
                id = "p1",
                title = "取件 8-12",
                source = Source.PARCEL,
                extra = mapOf("code" to "8-12"),
                done = false,
            )
        val baseSnap = Snapshot(tasks = listOf(regularTask, parcelTask))

        val taskPlan = WidgetKit.refreshAffectedWidgets(ctx, baseSnap, baseSnap.put(regularTask.copy(done = true)), Settings())
        assertEquals(
            setOf(
                WidgetKit.WidgetTarget.TODO,
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
                WidgetKit.WidgetTarget.EXAM,
            ),
            taskPlan.targets,
        )
        assertTrue(taskPlan.rescheduleTick)

        val parcelPlan = WidgetKit.refreshAffectedWidgets(ctx, baseSnap, baseSnap.put(parcelTask.copy(done = true)), Settings())
        assertEquals(
            setOf(
                WidgetKit.WidgetTarget.PARCEL,
                WidgetKit.WidgetTarget.TODO,
                WidgetKit.WidgetTarget.TODAY,
                WidgetKit.WidgetTarget.NEXT,
            ),
            parcelPlan.targets,
        )
        assertTrue(parcelPlan.rescheduleTick)
    }

    @Test
    fun evaluateDebouncedSyncDeduplicatesQuickActionAndPreservesSideEffectsAndForegroundSweep() {
        val st = Settings()
        val habit = Habit(id = "h1", name = "Read")
        val s0 = Snapshot(habits = listOf(habit))
        val s1 =
            s0.copy(
                habitCheckIns =
                    listOf(
                        HabitCheckIn(id = "hc1", habitId = habit.id, date = LocalDate.of(2026, 9, 14)),
                    ),
            )

        // 1. Quick action with reminders + widgets synced -> collector skips both, keeps side effects
        val fullImmediate =
            GokeApp.Companion.ImmediateSyncState(
                widgetBaseSnap = s0,
                snap = s1,
                settings = st,
                subscribedEvents = emptyList(),
                remindersSynced = true,
                widgetsSynced = true,
            )
        val dedupFull =
            GokeApp.evaluateDebouncedSync(
                isInitial = false,
                runForegroundSweep = false,
                prevSnap = s0,
                currSnap = s1,
                prevSettings = st,
                currSettings = st,
                prevGrades = emptyList(),
                currGrades = emptyList(),
                prevSubscribedEvents = emptyList(),
                currSubscribedEvents = emptyList(),
                immediateSync = fullImmediate,
            )
        assertFalse(dedupFull.runReminders)
        assertTrue(dedupFull.runSideEffects)
        assertFalse(dedupFull.runWidgets)

        // 2. Overlay commit without reminder reschedule -> collector still runs reminders, skips widgets
        val overlayImmediate =
            GokeApp.Companion.ImmediateSyncState(
                widgetBaseSnap = s0,
                snap = s1,
                settings = st,
                subscribedEvents = null,
                remindersSynced = false,
                widgetsSynced = true,
            )
        val dedupOverlay =
            GokeApp.evaluateDebouncedSync(
                isInitial = false,
                runForegroundSweep = false,
                prevSnap = s0,
                currSnap = s1,
                prevSettings = st,
                currSettings = st,
                prevGrades = emptyList(),
                currGrades = emptyList(),
                prevSubscribedEvents = emptyList(),
                currSubscribedEvents = emptyList(),
                immediateSync = overlayImmediate,
            )
        assertTrue(dedupOverlay.runReminders)
        assertTrue(dedupOverlay.runSideEffects)
        assertFalse(dedupOverlay.runWidgets)

        // 3. Foreground sweep after background quick action must still run full sweep
        val sweepDecision =
            GokeApp.evaluateDebouncedSync(
                isInitial = false,
                runForegroundSweep = true,
                prevSnap = s0,
                currSnap = s1,
                prevSettings = st,
                currSettings = st,
                prevGrades = emptyList(),
                currGrades = emptyList(),
                prevSubscribedEvents = emptyList(),
                currSubscribedEvents = emptyList(),
                immediateSync = fullImmediate,
            )
        assertTrue(sweepDecision.runReminders)
        assertTrue(sweepDecision.runSideEffects)
        assertTrue(sweepDecision.runWidgets)
        assertNull(sweepDecision.widgetPrevSnap)
        assertNull(sweepDecision.widgetPrevSettings)
        assertNull(sweepDecision.widgetPrevGrades)

        // 4. Subscribed events change during debounce window still triggers reminders without re-rendering widgets
        val subEvent =
            SubscribedEvent(
                subscriptionId = "feed-1",
                subscriptionTitle = "Holidays",
                event =
                    Event(
                        id = "sub-1",
                        title = "Holiday",
                        start = LocalDate.of(2026, 9, 15).atStartOfDay(),
                        end = LocalDate.of(2026, 9, 16).atStartOfDay(),
                        allDay = true,
                    ),
            )
        val subChangedDecision =
            GokeApp.evaluateDebouncedSync(
                isInitial = false,
                runForegroundSweep = false,
                prevSnap = s0,
                currSnap = s1,
                prevSettings = st,
                currSettings = st,
                prevGrades = emptyList(),
                currGrades = emptyList(),
                prevSubscribedEvents = emptyList(),
                currSubscribedEvents = listOf(subEvent),
                immediateSync = fullImmediate,
            )
        assertTrue(subChangedDecision.runReminders)
        assertFalse(subChangedDecision.runWidgets)
    }

    @Test
    fun rapidBackToBackCommitsChainOrDiffFromLastImmediatelySyncedSnapshot() {
        val app = ctx as SmokeTestApp
        val st = Settings()
        val habit = Habit(id = "h1", name = "Meditate")
        val task = Task(id = "t1", title = "Finish lab", done = false)
        val s0 = Snapshot(habits = listOf(habit), tasks = listOf(task))
        val s1 =
            s0.copy(
                habitCheckIns =
                    listOf(
                        HabitCheckIn(id = "hc1", habitId = habit.id, date = LocalDate.of(2026, 9, 14)),
                    ),
            )
        val s2 = s1.put(task.copy(done = true))

        try {
            // 1. Two consecutive quick actions S0 -> S1 -> S2 chain widgetBaseSnap to S0 and deduplicate fully
            app.clearImmediateSyncState()
            app.recordImmediateSync(s0, s1, st, emptyList(), remindersSynced = true, widgetsSynced = true)
            app.recordImmediateSync(s1, s2, st, emptyList(), remindersSynced = true, widgetsSynced = true)
            val chained = app.peekImmediateSyncStateForTest()
            assertEquals(s0, chained?.widgetBaseSnap)
            assertEquals(s2, chained?.snap)

            val chainedDecision =
                GokeApp.evaluateDebouncedSync(
                    isInitial = false,
                    runForegroundSweep = false,
                    prevSnap = s0,
                    currSnap = s2,
                    prevSettings = st,
                    currSettings = st,
                    prevGrades = emptyList(),
                    currGrades = emptyList(),
                    prevSubscribedEvents = emptyList(),
                    currSubscribedEvents = emptyList(),
                    immediateSync = chained,
                )
            assertFalse(chainedDecision.runReminders)
            assertTrue(chainedDecision.runSideEffects)
            assertFalse(chainedDecision.runWidgets)

            // 2. Quick action S0 -> S1 followed by normal commit S1 -> S2 diffs widgets from S1 -> S2 only
            app.clearImmediateSyncState()
            app.recordImmediateSync(s0, s1, st, emptyList(), remindersSynced = true, widgetsSynced = true)
            val afterFirstOnly = app.peekImmediateSyncStateForTest()
            val followUpDecision =
                GokeApp.evaluateDebouncedSync(
                    isInitial = false,
                    runForegroundSweep = false,
                    prevSnap = s0,
                    currSnap = s2,
                    prevSettings = st,
                    currSettings = st,
                    prevGrades = emptyList(),
                    currGrades = emptyList(),
                    prevSubscribedEvents = emptyList(),
                    currSubscribedEvents = emptyList(),
                    immediateSync = afterFirstOnly,
                )
            assertTrue(followUpDecision.runReminders)
            assertTrue(followUpDecision.runSideEffects)
            assertTrue(followUpDecision.runWidgets)
            assertEquals(s1, followUpDecision.widgetPrevSnap)

            val deltaPlan = WidgetKit.planRefresh(followUpDecision.widgetPrevSnap, s2, st, st)
            assertEquals(
                setOf(
                    WidgetKit.WidgetTarget.TODO,
                    WidgetKit.WidgetTarget.TODAY,
                    WidgetKit.WidgetTarget.NEXT,
                    WidgetKit.WidgetTarget.EXAM,
                ),
                deltaPlan.targets,
            )

            // 3. Normal commit S0 -> S1 followed by quick action S1 -> S2 preserves S0 -> S1 diff so no widget update is lost
            app.clearImmediateSyncState()
            app.recordImmediateSync(s1, s2, st, emptyList(), remindersSynced = true, widgetsSynced = true)
            val gapped = app.peekImmediateSyncStateForTest()
            val gappedDecision =
                GokeApp.evaluateDebouncedSync(
                    isInitial = false,
                    runForegroundSweep = false,
                    prevSnap = s0,
                    currSnap = s2,
                    prevSettings = st,
                    currSettings = st,
                    prevGrades = emptyList(),
                    currGrades = emptyList(),
                    prevSubscribedEvents = emptyList(),
                    currSubscribedEvents = emptyList(),
                    immediateSync = gapped,
                )
            assertFalse(gappedDecision.runReminders)
            assertTrue(gappedDecision.runWidgets)
            assertEquals(s0, gappedDecision.widgetPrevSnap)

            val fullGapPlan = WidgetKit.planRefresh(gappedDecision.widgetPrevSnap, s2, st, st)
            assertTrue(WidgetKit.WidgetTarget.HABIT_TODAY in fullGapPlan.targets)
            assertTrue(WidgetKit.WidgetTarget.TODO in fullGapPlan.targets)
        } finally {
            app.clearImmediateSyncState()
        }
    }

    private fun contextWithNightMode(dark: Boolean): Context {
        val cfg =
            Configuration(ctx.resources.configuration).apply {
                uiMode =
                    (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
        return ctx.createConfigurationContext(cfg)
    }

    @Test
    fun courseColorsMatchesUncachedResolutionAcrossModesThemesAndCustomColor() {
        val settingsVariants =
            listOf(
                Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, themeScopeWidgets = true),
                Settings(courseColorMode = CourseColorMode.THEME_HARMONIZED, themeScopeWidgets = true, themeSource = ThemeSource.DYNAMIC),
                Settings(courseColorMode = CourseColorMode.MONET_TONAL, themeScopeWidgets = true, themeSource = ThemeSource.DYNAMIC),
                Settings(courseColorMode = CourseColorMode.MONET_TONAL, themeScopeWidgets = false, themeSource = ThemeSource.DYNAMIC),
                Settings(
                    courseColorMode = CourseColorMode.MONET_TONAL,
                    themeScopeWidgets = true,
                    themeSource = ThemeSource.CUSTOM,
                    seedColor = 0xFFD97706.toInt(),
                ),
                Settings(
                    courseColorMode = CourseColorMode.THEME_HARMONIZED,
                    themeScopeWidgets = true,
                    themeSource = ThemeSource.CUSTOM,
                    seedColor = 0xFF2E9E6B.toInt(),
                    amoledBlack = true,
                ),
            )
        val customColors = listOf(0xFFE55353.toInt(), 0xFF2E9E6B.toInt())

        try {
            WidgetKit.invalidateCoursePaletteCache()
            for (dark in listOf(false, true)) {
                val modeCtx = contextWithNightMode(dark)
                for (st in settingsVariants) {
                    val effectiveMode = if (st.themeScopeWidgets) st.courseColorMode else CourseColorMode.PLANT_CLASSIC
                    val expectedScheme =
                        if (effectiveMode == CourseColorMode.PLANT_CLASSIC) {
                            null
                        } else {
                            resolveColorScheme(modeCtx, st, dark, preferSystemDynamic = true)
                        }
                    val expectedPalette = mintColors(dark, expectedScheme, effectiveMode)
                    for (idx in 0 until 8) {
                        val expected =
                            expectedPalette.resolveBg(idx, null).toArgb() to expectedPalette.resolveFg(idx, null).toArgb()
                        val actual = WidgetKit.courseColors(modeCtx, idx, st)
                        assertEquals("Mismatch for dark=$dark, st=$st, idx=$idx", expected, actual)
                    }
                    val cachedPalette = WidgetKit.resolveCoursePalette(modeCtx, st)
                    for (customArgb in customColors) {
                        val (rawBg, rawFg) = resolveCustomCourseColors(customArgb, dark)
                        val expectedCustom = rawBg.toArgb() to rawFg.toArgb()
                        assertEquals(expectedCustom, WidgetKit.courseColors(modeCtx, 0, st, customColor = customArgb))
                        assertEquals(expectedCustom, WidgetKit.resolveCourseArgb(cachedPalette, 0, customColor = customArgb))
                    }
                }
            }
        } finally {
            WidgetKit.invalidateCoursePaletteCache()
        }
    }

    @Test
    fun courseColorsCachesPaletteAndInvalidatesOnThemeDarkModeOrDynamicSeedChange() {
        val lightCtx = contextWithNightMode(dark = false)
        val darkCtx = contextWithNightMode(dark = true)
        var builds = 0
        var dynamicSeed = 0xFF2B6CB0.toInt()

        try {
            WidgetKit.invalidateCoursePaletteCache()
            WidgetKit.onBuildCoursePaletteForTest = { builds++ }
            WidgetKit.systemDynamicSeedProviderForTest = { dynamicSeed }

            val base =
                Settings(
                    themeSource = ThemeSource.DYNAMIC,
                    courseColorMode = CourseColorMode.MONET_TONAL,
                    themeScopeWidgets = true,
                    paletteStyle = ThemePaletteStyle.TONAL_SPOT,
                    contrastLevel = ThemeContrast.DEFAULT,
                    amoledBlack = false,
                )

            // Non-null customColor short-circuits without building a palette
            WidgetKit.courseColors(lightCtx, 0, base, customColor = 0xFFE55353.toInt())
            assertEquals("customColor must not build a course palette", 0, builds)

            // Repeated calls across all 8 color indices reuse the single cached palette
            for (idx in 0 until 8) {
                WidgetKit.courseColors(lightCtx, idx, base)
            }
            assertEquals(1, builds)

            // Changing courseColorMode invalidates cache
            val harmonized = base.copy(courseColorMode = CourseColorMode.THEME_HARMONIZED)
            WidgetKit.courseColors(lightCtx, 0, harmonized)
            WidgetKit.courseColors(lightCtx, 1, harmonized)
            assertEquals(2, builds)

            // Disabling themeScopeWidgets invalidates cache
            val scopeOff = harmonized.copy(themeScopeWidgets = false)
            WidgetKit.courseColors(lightCtx, 0, scopeOff)
            WidgetKit.courseColors(lightCtx, 2, scopeOff)
            assertEquals(3, builds)

            // Switching to CUSTOM themeSource invalidates cache
            val customSource = base.copy(themeSource = ThemeSource.CUSTOM, seedColor = 0xFF2B6CB0.toInt())
            WidgetKit.courseColors(lightCtx, 0, customSource)
            WidgetKit.courseColors(lightCtx, 3, customSource)
            assertEquals(4, builds)

            // Changing seedColor invalidates cache
            val newSeed = customSource.copy(seedColor = 0xFFD97706.toInt())
            WidgetKit.courseColors(lightCtx, 0, newSeed)
            assertEquals(5, builds)

            // Changing paletteStyle invalidates cache
            val newStyle = newSeed.copy(paletteStyle = ThemePaletteStyle.VIBRANT)
            WidgetKit.courseColors(lightCtx, 0, newStyle)
            assertEquals(6, builds)

            // Changing contrastLevel invalidates cache
            val newContrast = newStyle.copy(contrastLevel = ThemeContrast.HIGH)
            WidgetKit.courseColors(lightCtx, 0, newContrast)
            assertEquals(7, builds)

            // Changing amoledBlack invalidates cache
            val amoled = newContrast.copy(amoledBlack = true)
            WidgetKit.courseColors(darkCtx, 0, amoled)
            assertEquals(8, builds)

            // Switching back to DYNAMIC in light mode
            WidgetKit.courseColors(lightCtx, 0, base)
            assertEquals(9, builds)

            // Changing dark mode invalidates cache
            WidgetKit.courseColors(darkCtx, 0, base)
            WidgetKit.courseColors(darkCtx, 4, base)
            assertEquals(10, builds)

            // Changing Android 12+ system dynamic seed invalidates cache
            dynamicSeed = 0xFF2E9E6B.toInt()
            WidgetKit.courseColors(darkCtx, 0, base)
            WidgetKit.courseColors(darkCtx, 5, base)
            assertEquals(11, builds)
        } finally {
            WidgetKit.onBuildCoursePaletteForTest = null
            WidgetKit.systemDynamicSeedProviderForTest = null
            WidgetKit.invalidateCoursePaletteCache()
        }
    }

    @Test
    fun weeklyTimetableRendererHoistsCoursePaletteOncePerRender() {
        val sem = Semester(id = "sem1", name = "2026 Fall", week1Monday = LocalDate.of(2026, 9, 7))
        val courses =
            (0 until 10).map { i ->
                Course(
                    id = "c$i",
                    semesterId = "sem1",
                    name = "Course $i",
                    dayOfWeek = (i % 5) + 1,
                    startPeriod = if (i < 5) 1 else 5,
                    endPeriod = if (i < 5) 2 else 6,
                    weeks = setOf(1),
                    colorIndex = i % 8,
                    customColor = if (i == 9) 0xFFE55353.toInt() else null,
                )
            }
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val settings = Settings(themeSource = ThemeSource.DYNAMIC, courseColorMode = CourseColorMode.MONET_TONAL, themeScopeWidgets = true)
        val now = LocalDate.of(2026, 9, 8).atTime(10, 0)
        var builds = 0

        try {
            WidgetKit.invalidateCoursePaletteCache()
            WidgetKit.onBuildCoursePaletteForTest = { builds++ }

            val tallResult =
                WeeklyTimetableRenderer.render(
                    ctx = ctx,
                    snap = snap,
                    settings = settings,
                    size = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 360),
                    now = now,
                )
            assertEquals(10, tallResult.placements.size)
            assertEquals("10-block render must build course palette at most once", 1, builds)

            val minimapResult =
                WeeklyTimetableRenderer.render(
                    ctx = ctx,
                    snap = snap,
                    settings = settings,
                    size = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 120),
                    now = now,
                )
            assertEquals(10, minimapResult.placements.size)
            assertEquals("Second render with identical theme must reuse cached palette", 1, builds)
        } finally {
            WidgetKit.onBuildCoursePaletteForTest = null
            WidgetKit.invalidateCoursePaletteCache()
        }
    }
}
