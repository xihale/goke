package app.goke.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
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
import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseOccurrence
import app.goke.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetKitHelpersTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val ultraCompact = WidgetKit.sizeClassFor(widthDp = 80, heightDp = 70)
    private val compactRegular = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 70)
    private val compactTallSingleRow = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 120)
    private val wideTallSingleRow = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 120)
    private val defaultRegular = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 70)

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
    fun nextTickTimeHandlesUpcomingOngoingCompletedAndEmptyCases() {
        val day = LocalDate.of(2026, 9, 14)

        // Upcoming item: wakes at earliest future start
        val nowUpcoming = day.atTime(8, 0)
        val intervalsUpcoming =
            listOf(
                day.atTime(10, 0) to day.atTime(11, 35),
                day.atTime(8, 30) to day.atTime(10, 5),
            )
        assertEquals(day.atTime(8, 30), WidgetKit.nextTickTime(intervalsUpcoming, nowUpcoming))

        // Ongoing item with >5 min remaining: clamps to now + ONGOING_TICK_MINUTES
        val nowOngoingClamped = day.atTime(9, 0)
        val ongoingInterval = listOf(day.atTime(8, 30) to day.atTime(10, 5))
        assertEquals(
            nowOngoingClamped.plusMinutes(WidgetKit.ONGOING_TICK_MINUTES),
            WidgetKit.nextTickTime(ongoingInterval, nowOngoingClamped),
        )

        // Ongoing item with <5 min remaining: wakes at exact end time
        val nowOngoingEndingSoon = day.atTime(10, 2)
        assertEquals(day.atTime(10, 5), WidgetKit.nextTickTime(ongoingInterval, nowOngoingEndingSoon))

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
    fun scheduleTickRegistersRtcAlarmWithExpectedActionRequestCodeAndFlags() {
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

        NextWidgetProvider.scheduleTick(ctx, snap, Settings(), now)

        val scheduled = shadowAm.nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(AlarmManager.RTC, scheduled!!.type)
        val expectedMillis =
            now
                .plusMinutes(WidgetKit.ONGOING_TICK_MINUTES)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        assertEquals(expectedMillis, scheduled.triggerAtTime)

        val shadowPi = Shadows.shadowOf(scheduled.operation)
        assertEquals(27, shadowPi.requestCode)
        assertEquals(PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT, shadowPi.flags)
        assertEquals(NextWidgetProvider.ACTION_TICK, shadowPi.savedIntent.action)
        assertEquals(NextWidgetProvider::class.java.name, shadowPi.savedIntent.component?.className)
    }
}
