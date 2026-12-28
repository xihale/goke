package app.goke.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLink
import app.goke.DeepLinks
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class ExamCountdownWidgetTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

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

    private fun renderRemoteViews(
        rv: RemoteViews,
        widthDp: Int,
        heightDp: Int,
        shotName: String? = null,
    ): View {
        val wPx = WidgetKit.dp(ctx, widthDp)
        val hPx = WidgetKit.dp(ctx, heightDp)
        val host = FrameLayout(ctx)
        val view = rv.apply(ctx, host)
        host.addView(view, FrameLayout.LayoutParams(wPx, hPx))
        host.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, wPx, hPx)
        if (shotName != null) {
            val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
            host.draw(Canvas(bmp))
            val dir = File("build/shots").apply { mkdirs() }
            File(dir, "$shotName.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    private fun sampleSnapshot(): Snapshot {
        val sem =
            Semester(
                id = "sem_2026s",
                name = "2026 春",
                week1Monday = LocalDate.of(2026, 6, 15),
                totalWeeks = 20,
                periods = GdutPeriods.default,
            )
        val mathCourse =
            Course(
                id = "exam_math",
                semesterId = sem.id,
                name = "期末考试：高等数学",
                room = "教3-208",
                dayOfWeek = 4, // 2026-06-18 周四
                startPeriod = 1,
                endPeriod = 3,
                weeks = setOf(1),
                colorIndex = 1,
                note = "大学城 · 座位号 34",
                source = Source.IMPORT,
                kind = EventKind.EXAM,
                startTime = LocalTime.of(9, 0),
                endTime = LocalTime.of(11, 0),
            )
        val physicsEvent =
            Event(
                id = "exam_physics",
                title = "考试：大学物理",
                start = LocalDateTime.of(2026, 6, 21, 14, 0),
                end = LocalDateTime.of(2026, 6, 21, 16, 0),
                location = "教4-101",
                note = "座位号 12",
                kind = EventKind.EXAM,
                source = Source.MANUAL,
            )
        val algebraTask =
            Task(
                id = "exam_algebra",
                title = "考试：线性代数",
                blockStart = LocalDateTime.of(2026, 6, 24, 9, 0),
                blockMinutes = 120,
                note = "座位号 08",
                extra = mapOf("kind" to EventKind.EXAM.name, "location" to "实验楼B-305"),
            )
        val englishEvent =
            Event(
                id = "exam_english",
                title = "考试：大学英语",
                start = LocalDateTime.of(2026, 6, 26, 14, 30),
                end = LocalDateTime.of(2026, 6, 26, 16, 30),
                location = "教2-104",
                note = "座位号 22",
                kind = EventKind.EXAM,
                source = Source.MANUAL,
            )
        return Snapshot(
            semesters = listOf(sem),
            courses = listOf(mathCourse),
            events = listOf(physicsEvent, englishEvent),
            tasks = listOf(algebraTask),
        )
    }

    @Test
    fun wideMultiRowLayoutRendersNextExamTotalAndTwoFollowingExams() {
        val snap = sampleSnapshot()
        val now = LocalDateTime.of(2026, 6, 15, 8, 30)
        val size = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 180)
        val rv = ExamWidgetProvider.build(ctx, snap, Settings(themeScopeWidgets = false), now = now, size = size)
        val view = renderRemoteViews(rv, 320, 180, "exam_widget_wide")

        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_content_group).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.exam_empty_group).visibility)
        assertEquals("高等数学", view.findViewById<TextView>(R.id.exam_title).text.toString())
        assertEquals("期末 · 06/18 周四 09:00–11:00 · 教3-208 · 34座", view.findViewById<TextView>(R.id.exam_meta).text.toString())
        assertEquals("3 天", view.findViewById<TextView>(R.id.exam_countdown).text.toString())
        assertEquals("共 4 场待考", view.findViewById<TextView>(R.id.exam_total).text.toString())
        assertEquals(ctx.getColor(R.color.widget_accent), view.findViewById<TextView>(R.id.exam_countdown).currentTextColor)

        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_following_group).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_row1).visibility)
        assertEquals("大学物理", view.findViewById<TextView>(R.id.exam_row1_title).text.toString())
        assertEquals("06/21 · 教4-101 · 12座", view.findViewById<TextView>(R.id.exam_row1_sub).text.toString())
        assertEquals("6 天", view.findViewById<TextView>(R.id.exam_row1_countdown).text.toString())

        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.exam_row2).visibility)
        assertEquals("线性代数", view.findViewById<TextView>(R.id.exam_row2_title).text.toString())
        assertEquals("06/24 · 实验楼B-305 · 08座", view.findViewById<TextView>(R.id.exam_row2_sub).text.toString())
        assertEquals("9 天", view.findViewById<TextView>(R.id.exam_row2_countdown).text.toString())
    }

    @Test
    fun wideSingleRowLayoutHidesFollowingGroup() {
        val snap = sampleSnapshot()
        val now = LocalDateTime.of(2026, 6, 17, 10, 0) // 明天
        val size = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 96)
        val rv = ExamWidgetProvider.build(ctx, snap, Settings(themeScopeWidgets = false), now = now, size = size)
        val view = renderRemoteViews(rv, 320, 96)

        assertEquals("高等数学", view.findViewById<TextView>(R.id.exam_title).text.toString())
        assertEquals("明天", view.findViewById<TextView>(R.id.exam_countdown).text.toString())
        assertEquals(View.GONE, view.findViewById<View>(R.id.exam_following_group).visibility)
    }

    @Test
    fun compactLayoutRendersSameDayUrgentAndInProgressStates() {
        val sameDayExam =
            Event(
                id = "e_today",
                title = "考试：大学英语",
                start = LocalDateTime.of(2026, 6, 15, 14, 30),
                end = LocalDateTime.of(2026, 6, 15, 16, 30),
                location = "教2-104",
                note = "座位号 22",
                kind = EventKind.EXAM,
                source = Source.MANUAL,
            )
        val snap = Snapshot(events = listOf(sameDayExam))
        val compactSize = WidgetKit.sizeClassFor(widthDp = 156, heightDp = 156)
        val st = Settings(themeScopeWidgets = false)

        // Same-day upcoming -> "今天" with urgent color
        val todayRv =
            ExamWidgetProvider.build(
                ctx,
                snap,
                st,
                now = LocalDateTime.of(2026, 6, 15, 9, 41),
                size = compactSize,
            )
        val todayView = renderRemoteViews(todayRv, 156, 156, "exam_widget_compact_urgent")
        assertEquals("考试 · 06/15 14:30", todayView.findViewById<TextView>(R.id.exam_meta).text.toString())
        assertEquals("大学英语", todayView.findViewById<TextView>(R.id.exam_title).text.toString())
        assertEquals("教2-104 · 22座", todayView.findViewById<TextView>(R.id.exam_venue).text.toString())
        assertEquals("距离开考", todayView.findViewById<TextView>(R.id.exam_caption).text.toString())
        assertEquals("今天", todayView.findViewById<TextView>(R.id.exam_countdown).text.toString())
        assertEquals(ctx.getColor(R.color.widget_overdue), todayView.findViewById<TextView>(R.id.exam_countdown).currentTextColor)

        // In-progress -> "进行中" with "考试状态" caption and urgent color
        val ongoingRv =
            ExamWidgetProvider.build(
                ctx,
                snap,
                st,
                now = LocalDateTime.of(2026, 6, 15, 15, 0),
                size = compactSize,
            )
        val ongoingView = renderRemoteViews(ongoingRv, 156, 156)
        assertEquals("考试状态", ongoingView.findViewById<TextView>(R.id.exam_caption).text.toString())
        assertEquals("进行中", ongoingView.findViewById<TextView>(R.id.exam_countdown).text.toString())
        assertEquals(ctx.getColor(R.color.widget_overdue), ongoingView.findViewById<TextView>(R.id.exam_countdown).currentTextColor)
    }

    @Test
    fun deferredExamsExcludedManuallyAndByGrade() {
        val snap = sampleSnapshot()
        val now = LocalDateTime.of(2026, 6, 15, 8, 30)
        val wideSize = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 180)

        // Manually defer the first exam (course:exam_math:1)
        val manualDeferred = Settings(deferredExamKeys = setOf("course:exam_math:1"), themeScopeWidgets = false)
        val rvManual = ExamWidgetProvider.build(ctx, snap, manualDeferred, now = now, size = wideSize)
        val viewManual = renderRemoteViews(rvManual, 320, 180)
        assertEquals("大学物理", viewManual.findViewById<TextView>(R.id.exam_title).text.toString())
        assertEquals("共 3 场待考", viewManual.findViewById<TextView>(R.id.exam_total).text.toString())

        // Grade-deferred first exam
        val deferredGrade = listOf(JxfwGrade(term = "202602", name = "高等数学", status = "缓考"))
        val rvGrade = ExamWidgetProvider.build(ctx, snap, Settings(themeScopeWidgets = false), now = now, size = wideSize, grades = deferredGrade)
        val viewGrade = renderRemoteViews(rvGrade, 320, 180)
        assertEquals("大学物理", viewGrade.findViewById<TextView>(R.id.exam_title).text.toString())
        assertEquals("共 3 场待考", viewGrade.findViewById<TextView>(R.id.exam_total).text.toString())

        // Dismissed auto-deferred restores the exam
        val dismissed = Settings(dismissedAutoDeferredExamKeys = setOf("course:exam_math:1"), themeScopeWidgets = false)
        val rvRestored = ExamWidgetProvider.build(ctx, snap, dismissed, now = now, size = wideSize, grades = deferredGrade)
        val viewRestored = renderRemoteViews(rvRestored, 320, 180)
        assertEquals("高等数学", viewRestored.findViewById<TextView>(R.id.exam_title).text.toString())
    }

    @Test
    fun emptyStateRendersCleanlyInWideAndCompactLayouts() {
        val now = LocalDateTime.of(2026, 6, 15, 8, 30)
        val wideRv = ExamWidgetProvider.build(ctx, Snapshot(), Settings(), now = now, size = WidgetKit.sizeClassFor(320, 180))
        val wideView = renderRemoteViews(wideRv, 320, 180, "exam_widget_empty")
        assertEquals(View.GONE, wideView.findViewById<View>(R.id.exam_content_group).visibility)
        assertEquals(View.VISIBLE, wideView.findViewById<View>(R.id.exam_empty_group).visibility)
        assertEquals("暂无待考安排", wideView.findViewById<TextView>(R.id.exam_empty_title).text.toString())
        assertEquals(View.VISIBLE, wideView.findViewById<View>(R.id.exam_empty_hint).visibility)

        val compactRv = ExamWidgetProvider.build(ctx, Snapshot(), Settings(), now = now, size = WidgetKit.sizeClassFor(156, 156))
        val compactView = renderRemoteViews(compactRv, 156, 156)
        assertEquals(View.GONE, compactView.findViewById<View>(R.id.exam_content_group).visibility)
        assertEquals(View.VISIBLE, compactView.findViewById<View>(R.id.exam_empty_group).visibility)
        assertEquals("暂无待考安排", compactView.findViewById<TextView>(R.id.exam_empty_title).text.toString())
    }

    @Test
    fun deepLinkExamsParsesAndWidgetClickOpensExamsScreen() {
        val uri = DeepLinks.examsUri()
        assertEquals("goke://exams", uri.toString())
        assertEquals(DeepLink.Exams, DeepLinks.parseUri(uri))
        assertEquals(DeepLink.Exams, DeepLinks.parse(Intent(Intent.ACTION_VIEW, uri)))

        val rv = ExamWidgetProvider.build(ctx, sampleSnapshot(), Settings(), now = LocalDateTime.of(2026, 6, 15, 8, 30))
        val view = renderRemoteViews(rv, 320, 180)
        view.findViewById<View>(R.id.widget_root).performClick()
        val launched = shadowOf(ctx as SmokeTestApp).nextStartedActivity
        assertNotNull(launched)
        assertEquals(MainActivity::class.java.name, launched.component?.className)
        assertEquals(DeepLinks.examsUri(), launched.data)
    }

    @Test
    fun syncTickAlarmSchedulesExamTransitionsAndMidnightRollover() {
        val appWidgetManager = AppWidgetManager.getInstance(ctx)
        val shadowAwm = shadowOf(appWidgetManager)
        val provider = ComponentName(ctx, ExamWidgetProvider::class.java)
        awaitAsyncBroadcast {
            shadowAwm.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide)
        }
        assertTrue(WidgetKit.WidgetTarget.EXAM in WidgetKit.activeTimeAwareWidgets(ctx))

        val sameDayExam =
            Event(
                id = "e_tick",
                title = "考试：操作系统",
                start = LocalDateTime.of(2026, 6, 15, 14, 0),
                end = LocalDateTime.of(2026, 6, 15, 16, 0),
                kind = EventKind.EXAM,
            )
        val futureExam =
            Event(
                id = "e_future",
                title = "考试：计算机网络",
                start = LocalDateTime.of(2026, 6, 18, 9, 0),
                end = LocalDateTime.of(2026, 6, 18, 11, 0),
                kind = EventKind.EXAM,
            )
        val snap = Snapshot(events = listOf(sameDayExam, futureExam))

        // Before exam start -> schedules at 14:00
        val beforeStart = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = LocalDateTime.of(2026, 6, 15, 10, 0))
        assertEquals(LocalDateTime.of(2026, 6, 15, 14, 0), beforeStart)

        // During exam -> schedules at 16:00
        val duringExam = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = LocalDateTime.of(2026, 6, 15, 14, 30))
        assertEquals(LocalDateTime.of(2026, 6, 15, 16, 0), duringExam)

        // After today's exam ends (only future exam remains) -> schedules midnight rollover at 00:01
        val afterExam = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = LocalDateTime.of(2026, 6, 15, 16, 5))
        assertEquals(LocalDateTime.of(2026, 6, 16, 0, 1), afterExam)

        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertNotNull(shadowOf(am).peekNextScheduledAlarm())

        // Excluding ExamWidgetProvider cancels the tick alarm when no other widget is active
        val disabled = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = LocalDateTime.of(2026, 6, 15, 16, 5), excludingProvider = ExamWidgetProvider::class.java)
        assertNull(disabled)
        assertFalse(WidgetKit.WidgetTarget.EXAM in WidgetKit.activeTimeAwareWidgets(ctx, excludingProvider = ExamWidgetProvider::class.java))
        assertTrue(appWidgetManager.getAppWidgetIds(provider).isNotEmpty())
    }

    @Test
    fun planRefreshTargetsOnlyExamAndReschedulesTickWhenOnlyGradesChange() {
        val snap = sampleSnapshot()
        val st = Settings()
        val initialGrades = emptyList<JxfwGrade>()
        val deferredGrades = listOf(JxfwGrade(term = "202602", name = "高等数学", status = "缓考"))

        val noopPlan =
            WidgetKit.planRefresh(
                prevSnap = snap,
                currSnap = snap,
                prevSettings = st,
                currSettings = st,
                prevGrades = initialGrades,
                currGrades = initialGrades,
            )
        assertTrue("Unchanged grades must produce an empty plan", noopPlan.isEmpty)

        val gradePlan =
            WidgetKit.planRefresh(
                prevSnap = snap,
                currSnap = snap,
                prevSettings = st,
                currSettings = st,
                prevGrades = initialGrades,
                currGrades = deferredGrades,
            )
        assertEquals(setOf(WidgetKit.WidgetTarget.EXAM), gradePlan.targets)
        assertTrue("Grade changes must reschedule the shared tick alarm", gradePlan.rescheduleTick)
        assertFalse(WidgetKit.WidgetTarget.TODAY in gradePlan.targets)
        assertFalse(WidgetKit.WidgetTarget.SCHEDULE in gradePlan.targets)
        assertFalse(WidgetKit.WidgetTarget.WEEKLY in gradePlan.targets)
        assertFalse(WidgetKit.WidgetTarget.NEXT in gradePlan.targets)
        assertFalse(WidgetKit.WidgetTarget.TODO in gradePlan.targets)
        assertFalse(WidgetKit.WidgetTarget.PARCEL in gradePlan.targets)
    }

    @Test
    fun computeStateSignatureAndColdStartPlanRefreshInvalidateWhenGradesChange() {
        val snap = sampleSnapshot()
        val st = Settings()
        val now = LocalDateTime.of(2026, 6, 15, 8, 30)
        val emptyGrades = emptyList<JxfwGrade>()
        val deferredGrades = listOf(JxfwGrade(term = "202602", name = "高等数学", status = "缓考"))

        val sigWithoutGrades = WidgetKit.computeStateSignature(ctx, snap, st, now, bootCount = 1, grades = emptyGrades)
        val sigWithGrades = WidgetKit.computeStateSignature(ctx, snap, st, now, bootCount = 1, grades = deferredGrades)
        assertFalse("State signature must change when cached grades change", sigWithoutGrades == sigWithGrades)

        awaitAsyncBroadcast {
            shadowOf(AppWidgetManager.getInstance(ctx))
                .createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide)
        }
        WidgetKit.clearPersistedSignature(ctx)
        val initialPlan = WidgetKit.planRefresh(ctx, null, snap, null, st, now, currGrades = emptyGrades)
        assertFalse(initialPlan.isEmpty)
        WidgetKit.applyRefreshPlan(ctx, initialPlan, snap, st, now, grades = emptyGrades)

        val unchangedColdPlan = WidgetKit.planRefresh(ctx, null, snap, null, st, now, currGrades = emptyGrades)
        assertTrue("Matching persisted signature with unchanged grades must skip cold-start refresh", unchangedColdPlan.isEmpty)

        val changedGradesColdPlan = WidgetKit.planRefresh(ctx, null, snap, null, st, now, currGrades = deferredGrades)
        assertFalse("Changed cached grades must invalidate the persisted cold-start signature", changedGradesColdPlan.isEmpty)
        assertTrue(WidgetKit.WidgetTarget.EXAM in changedGradesColdPlan.targets)
        assertTrue(changedGradesColdPlan.rescheduleTick)
    }
}
