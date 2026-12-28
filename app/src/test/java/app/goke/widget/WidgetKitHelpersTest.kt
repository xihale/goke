package app.goke.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.TaskItem
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.recurrence.CourseOccurrence
import app.goke.data.CourseColorMode
import app.goke.data.Settings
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
    fun nextTickTimeSchedulesStrictlyOnBoundariesAndMidnightRollover() {
        val day = LocalDate.of(2026, 9, 14)

        // Upcoming item: wakes at earliest future start
        val nowUpcoming = day.atTime(8, 0)
        val intervalsUpcoming =
            listOf(
                day.atTime(10, 0) to day.atTime(11, 35),
                day.atTime(8, 30) to day.atTime(10, 5),
            )
        assertEquals(day.atTime(8, 30), WidgetKit.nextTickTime(intervalsUpcoming, nowUpcoming))

        // Ongoing item with >5 min remaining: wakes strictly at exact end boundary (no 5-min clamp)
        val nowOngoing = day.atTime(9, 0)
        val ongoingInterval = listOf(day.atTime(8, 30) to day.atTime(10, 5))
        assertEquals(day.atTime(10, 5), WidgetKit.nextTickTime(ongoingInterval, nowOngoing))

        // Ongoing item with <5 min remaining: wakes at exact end time
        val nowOngoingEndingSoon = day.atTime(10, 2)
        assertEquals(day.atTime(10, 5), WidgetKit.nextTickTime(ongoingInterval, nowOngoingEndingSoon))

        // Overnight interval ending after midnight still rolls over at 00:01 next day
        val overnight = listOf(day.atTime(23, 0) to day.plusDays(1).atTime(1, 0))
        assertEquals(day.plusDays(1).atTime(0, 1), WidgetKit.nextTickTime(overnight, day.atTime(23, 30)))

        // Completed items only: falls back to 00:01 next day
        val nowAfterAll = day.atTime(12, 0)
        val completedOnly = listOf(day.atTime(8, 30) to day.atTime(10, 5))
        assertEquals(day.plusDays(1).atTime(0, 1), WidgetKit.nextTickTime(completedOnly, nowAfterAll))

        // Empty day: falls back to 00:01 next day
        assertEquals(day.plusDays(1).atTime(0, 1), WidgetKit.nextTickTime(emptyList(), nowUpcoming))
    }

    @Test
    fun timedIntervalsIgnoresDoneBlocksAllDayEventsAndPlainTasks() {
        val day = LocalDate.of(2026, 9, 14)
        val course =
            Course(
                id = "c1",
                semesterId = "sem1",
                name = "Algorithms",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
            )
        val courseOcc =
            CourseOccurrence(
                course = course,
                date = day,
                week = 1,
                startPeriod = 1,
                endPeriod = 2,
                start = day.atTime(8, 30),
                end = day.atTime(10, 5),
                room = "Room 101",
                rescheduled = false,
            )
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
        val activeBlockTask = Task(id = "t1", title = "Study", done = false)
        val doneBlockTask = Task(id = "t2", title = "Done block", done = true)
        val plainTask = Task(id = "t3", title = "Due task", done = false)

        val items =
            listOf(
                CourseItem(courseOcc),
                EventItem(timedEvent, timedEvent.start, timedEvent.end, allDay = false),
                EventItem(allDayEvent, allDayEvent.start, allDayEvent.end, allDay = true),
                BlockItem(activeBlockTask, day.atTime(16, 0), day.atTime(17, 0)),
                BlockItem(doneBlockTask, day.atTime(11, 0), day.atTime(12, 0)),
                TaskItem(plainTask, day.atTime(18, 0), hasTime = true),
            )

        val intervals = WidgetKit.timedIntervals(items)
        assertEquals(
            listOf(
                day.atTime(8, 30) to day.atTime(10, 5),
                day.atTime(14, 0) to day.atTime(15, 0),
                day.atTime(16, 0) to day.atTime(17, 0),
            ),
            intervals,
        )
        // Done block (11:00-12:00) and all-day event must not trigger an 11:00 tick
        assertEquals(day.atTime(14, 0), WidgetKit.nextTickTime(intervals, day.atTime(10, 30)))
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
}
