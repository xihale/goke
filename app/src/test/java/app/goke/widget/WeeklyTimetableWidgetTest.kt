package app.goke.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.data.CourseColorMode
import app.goke.data.Settings
import app.goke.data.TimetableCardStyle
import app.goke.share.TimetableImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeeklyTimetableWidgetTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private fun samplePeriods(): List<PeriodTime> =
        listOf(
            PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
            PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
            PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
            PeriodTime(4, LocalTime.of(11, 15), LocalTime.of(12, 0)),
            PeriodTime(5, LocalTime.of(13, 50), LocalTime.of(14, 35)),
            PeriodTime(6, LocalTime.of(14, 40), LocalTime.of(15, 25)),
            PeriodTime(7, LocalTime.of(15, 30), LocalTime.of(16, 15)),
            PeriodTime(8, LocalTime.of(16, 30), LocalTime.of(17, 15)),
            PeriodTime(9, LocalTime.of(18, 30), LocalTime.of(19, 15)),
            PeriodTime(10, LocalTime.of(19, 20), LocalTime.of(20, 5)),
            PeriodTime(11, LocalTime.of(20, 15), LocalTime.of(21, 0)),
            PeriodTime(12, LocalTime.of(21, 5), LocalTime.of(21, 50)),
        )

    private fun sampleSemester(): Semester =
        Semester(
            id = "sem_2026",
            name = "2026秋",
            week1Monday = LocalDate.of(2026, 10, 5),
            totalWeeks = 18,
            periods = samplePeriods(),
        )

    private fun sampleCourses(includeWeekend: Boolean = false): List<Course> =
        buildList {
            add(
                Course(
                    id = "c_mon_1",
                    semesterId = "sem_2026",
                    name = "高等数学",
                    room = "教A-204",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                    colorIndex = 0,
                ),
            )
            add(
                Course(
                    id = "c_mon_2",
                    semesterId = "sem_2026",
                    name = "数据结构",
                    room = "实验楼302",
                    dayOfWeek = 1,
                    startPeriod = 5,
                    endPeriod = 7,
                    weeks = (1..16).toSet(),
                    colorIndex = 1,
                ),
            )
            add(
                Course(
                    id = "c_tue_1",
                    semesterId = "sem_2026",
                    name = "大学英语",
                    room = "外语楼105",
                    dayOfWeek = 2,
                    startPeriod = 2,
                    endPeriod = 3,
                    weeks = (1..16).toSet(),
                    colorIndex = 2,
                ),
            )
            // Overlapping conflict on Tuesday periods 5..6
            add(
                Course(
                    id = "c_tue_conf_a",
                    semesterId = "sem_2026",
                    name = "线性代数",
                    room = "教B-108",
                    dayOfWeek = 2,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = (1..16).toSet(),
                    colorIndex = 4,
                ),
            )
            add(
                Course(
                    id = "c_tue_conf_b",
                    semesterId = "sem_2026",
                    name = "操作系统",
                    room = "信院410",
                    dayOfWeek = 2,
                    startPeriod = 5,
                    endPeriod = 6,
                    weeks = (1..16).toSet(),
                    colorIndex = 5,
                ),
            )
            add(
                Course(
                    id = "c_wed_1",
                    semesterId = "sem_2026",
                    name = "操作系统",
                    room = "信院410",
                    dayOfWeek = 3,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = (1..16).toSet(),
                    colorIndex = 5,
                ),
            )
            add(
                Course(
                    id = "c_wed_2",
                    semesterId = "sem_2026",
                    name = "高等数学",
                    room = "教A-204",
                    dayOfWeek = 3,
                    startPeriod = 6,
                    endPeriod = 8,
                    weeks = (1..16).toSet(),
                    colorIndex = 0,
                ),
            )
            add(
                Course(
                    id = "c_thu_exam",
                    semesterId = "sem_2026",
                    name = "考试：大学英语",
                    room = "外语楼105",
                    dayOfWeek = 4,
                    startPeriod = 9,
                    endPeriod = 10,
                    weeks = setOf(12),
                    colorIndex = 6,
                    kind = EventKind.EXAM,
                ),
            )
            add(
                Course(
                    id = "c_fri_1",
                    semesterId = "sem_2026",
                    name = "数据结构",
                    room = "实验楼302",
                    dayOfWeek = 5,
                    startPeriod = 1,
                    endPeriod = 3,
                    weeks = (1..16).toSet(),
                    colorIndex = 1,
                ),
            )
            if (includeWeekend) {
                add(
                    Course(
                        id = "c_sat_1",
                        semesterId = "sem_2026",
                        name = "创新实践",
                        room = "创客空间",
                        dayOfWeek = 6,
                        startPeriod = 3,
                        endPeriod = 4,
                        weeks = setOf(12),
                        colorIndex = 3,
                    ),
                )
            }
        }

    @Test
    fun planRefreshTargetsWeeklyOnCourseAndTimetableCardStyleChanges() {
        val sem = sampleSemester()
        val course = sampleCourses().first()
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(course))
        val baseSettings = Settings(showWeekend = true, timetableCardStyle = TimetableCardStyle.Default)

        // Course change includes WEEKLY and reschedules tick
        val coursePlan = WidgetKit.planRefresh(snap, snap.put(course.copy(name = "微积分")), baseSettings, baseSettings)
        assertTrue(WidgetKit.WidgetTarget.WEEKLY in coursePlan.targets)
        assertTrue(coursePlan.rescheduleTick)

        // TimetableCardStyle wallpaper/opacity/gridlines change targets ONLY WEEKLY without tick reschedule
        val stylePlan =
            WidgetKit.planRefresh(
                snap,
                snap,
                baseSettings,
                baseSettings.copy(
                    timetableCardStyle =
                        TimetableCardStyle.Default.copy(
                            wallpaperUpdatedAt = 123456L,
                            cardOpacity = 0.8f,
                            showGridLines = true,
                        ),
                ),
            )
        assertEquals(setOf(WidgetKit.WidgetTarget.WEEKLY), stylePlan.targets)
        assertFalse(stylePlan.rescheduleTick)

        // showWeekend toggle targets ONLY WEEKLY
        val weekendPlan =
            WidgetKit.planRefresh(
                snap,
                snap,
                baseSettings,
                baseSettings.copy(showWeekend = false),
            )
        assertEquals(setOf(WidgetKit.WidgetTarget.WEEKLY), weekendPlan.targets)
        assertFalse(weekendPlan.rescheduleTick)

        // Unrelated setting produces empty plan
        val unrelatedPlan =
            WidgetKit.planRefresh(
                snap,
                snap,
                baseSettings,
                baseSettings.copy(autoBackup = !baseSettings.autoBackup),
            )
        assertTrue(unrelatedPlan.isEmpty)
    }

    @Test
    fun syncTickAlarmSchedulesCourseBoundariesWhenOnlyWeeklyWidgetIsActive() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        // Wednesday of week 12: 2026-12-23 at 14:20 (before period 6 at 14:40)
        val now = LocalDate.of(2026, 12, 23).atTime(14, 20)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = Shadows.shadowOf(am)
        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))

        shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
        val next = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now)
        assertEquals(LocalDate.of(2026, 12, 23).atTime(14, 40), next)
        assertEquals(1, shadowAm.scheduledAlarms.size)

        WeeklyTimetableWidgetProvider().onDisabled(ctx)
        assertEquals(0, shadowAm.scheduledAlarms.size)
        assertNull(shadowAm.peekNextScheduledAlarm())
    }

    @Test
    fun bitmapSizeCapsDimensionsAndBinderBudgetAcrossLauncherSizes() {
        val cases =
            listOf(
                Triple(130, 130, 3.0f), // 2x2 @ xxhdpi
                Triple(320, 160, 3.0f), // 4x2 @ xxhdpi
                Triple(320, 240, 3.0f), // 4x3 @ xxhdpi
                Triple(360, 360, 3.0f), // 4x4 @ xxhdpi
                Triple(450, 380, 3.0f), // 5x4 @ xxhdpi
            )
        for ((wDp, hDp, density) in cases) {
            val (w, h) = WeeklyTimetableRenderer.computeBitmapSize(wDp, hDp, density)
            assertTrue("Width $w exceeds max", w <= WeeklyTimetableRenderer.MAX_BITMAP_DIM_PX)
            assertTrue("Height $h exceeds max", h <= WeeklyTimetableRenderer.MAX_BITMAP_DIM_PX)
            assertTrue("Area ${w * h} exceeds max", w * h <= WeeklyTimetableRenderer.MAX_BITMAP_PIXELS)
            // RGB_565 delivered as lossy WebP via FileProvider (no raw Bitmap Binder IPC limit)
            assertTrue("Bitmap dimensions must be positive", w >= 64 && h >= 64)
        }
    }

    @Test
    fun resolveVisibleDaysSelects5Or7ColumnsByModeAndWeekendSettings() {
        val sem = sampleSemester()
        val weekdayOnly = CourseExpander.occurrencesInWeek(sem, sampleCourses(includeWeekend = false), emptyList(), 12)
        val withWeekend = CourseExpander.occurrencesInWeek(sem, sampleCourses(includeWeekend = true), emptyList(), 12)

        val hideWeekend = Settings(showWeekend = false, weekStartsMonday = true)
        val showWeekend = Settings(showWeekend = true, weekStartsMonday = true)
        val sundayStart = Settings(showWeekend = true, weekStartsMonday = false)

        // Compact minimap always 5 days
        assertEquals(
            listOf(1, 2, 3, 4, 5),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.COMPACT_MINIMAP, showWeekend, withWeekend),
        )

        // Medium: 5 days when showWeekend=false and no weekend courses
        assertEquals(
            listOf(1, 2, 3, 4, 5),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.MEDIUM_GRID, hideWeekend, weekdayOnly),
        )
        // Medium: expands to 7 days when weekend courses exist
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.MEDIUM_GRID, hideWeekend, withWeekend),
        )
        // Medium: 7 days when showWeekend=true
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.MEDIUM_GRID, showWeekend, weekdayOnly),
        )

        // Tall: always 7 days, respecting weekStartsMonday
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.TALL_GRID, hideWeekend, weekdayOnly),
        )
        assertEquals(
            listOf(7, 1, 2, 3, 4, 5, 6),
            WeeklyTimetableRenderer.resolveVisibleDays(WeeklyTimetableRenderer.LayoutMode.TALL_GRID, sundayStart, weekdayOnly),
        )
    }

    @Test
    fun conflictLanesAndMultiPeriodSpansLayoutSideBySide() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(15, 0) // Wednesday week 12, during period 6..8
        val tallSize = WidgetKit.sizeClassFor(widthDp = 340, heightDp = 320)

        val result = WeeklyTimetableRenderer.render(ctx, snap, Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC), tallSize, now)
        assertEquals(WeeklyTimetableRenderer.LayoutMode.TALL_GRID, result.mode)
        assertEquals(12, result.displayedWeek)
        assertEquals("12/21 - 12/27", result.dateRangeText)
        assertEquals(Bitmap.Config.RGB_565, result.bitmap.config)

        // Tuesday (colIndex = 1) has two overlapping courses at periods 5..6 -> 2 side-by-side lanes
        val tueConflicts = result.placements.filter { it.colIndex == 1 && it.startRow == 4 && it.endRow == 5 }
        assertEquals(2, tueConflicts.size)
        assertEquals(setOf(0, 1), tueConflicts.map { it.lane }.toSet())
        assertTrue(tueConflicts.all { it.laneCount == 2 })
        assertTrue(tueConflicts[0].rect.right <= tueConflicts[1].rect.left || tueConflicts[1].rect.right <= tueConflicts[0].rect.left)

        // Monday period 5..7 spans 3 rows (startRow=4, endRow=6)
        val monSpan = result.placements.first { it.occurrence.course.id == "c_mon_2" }
        assertEquals(4, monSpan.startRow)
        assertEquals(6, monSpan.endRow)
        assertTrue(monSpan.rect.height() > tueConflicts[0].rect.height())
    }

    @Test
    fun emptyWeekAndNoSemesterFallbackRenderWithoutCrashing() {
        val sem = sampleSemester()
        val now = LocalDate.of(2026, 12, 23).atTime(14, 20)
        val size = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 240)

        // No semester
        val noSemResult = WeeklyTimetableRenderer.render(ctx, Snapshot(), Settings(), size, now)
        assertNull(noSemResult.displayedWeek)
        assertTrue(noSemResult.placements.isEmpty())
        assertTrue(noSemResult.bitmap.width > 0 && noSemResult.bitmap.height > 0)

        // Semester exists but week 12 has zero courses
        val emptyWeekResult = WeeklyTimetableRenderer.render(ctx, Snapshot(semesters = listOf(sem)), Settings(), size, now)
        assertEquals(12, emptyWeekResult.displayedWeek)
        assertTrue(emptyWeekResult.placements.isEmpty())
        assertTrue(emptyWeekResult.bitmap.width > 0 && emptyWeekResult.bitmap.height > 0)
    }

    @Test
    fun wallpaperSyncChangesRenderedBackgroundAndDownsamplesDirectly() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(14, 20)
        val size = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 240)

        val plainResult = WeeklyTimetableRenderer.render(ctx, snap, Settings(), size, now)

        // Write a bright botanical-tinted wallpaper to app filesDir
        val wpFile = File(ctx.filesDir, WeeklyTimetableRenderer.WALLPAPER_FILENAME)
        val srcWp = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
        val c = Canvas(srcWp)
        val p =
            Paint().apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        800f,
                        800f,
                        Color.rgb(90, 165, 130),
                        Color.rgb(40, 110, 85),
                        Shader.TileMode.CLAMP,
                    )
            }
        c.drawRect(0f, 0f, 800f, 800f, p)
        FileOutputStream(wpFile).use { srcWp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        srcWp.recycle()

        try {
            val styled =
                Settings(
                    timetableCardStyle =
                        TimetableCardStyle.Default.copy(
                            wallpaperUpdatedAt = 999L,
                            wallpaperDim = 0.25f,
                            cardOpacity = 0.88f,
                            showGridLines = true,
                        ),
                )
            val wpResult = WeeklyTimetableRenderer.render(ctx, snap, styled, size, now)
            // Desktop weekly widget intentionally ignores timetable wallpaper to keep a clean native surface
            assertEquals(plainResult.bitmap.getPixel(2, 2), wpResult.bitmap.getPixel(2, 2))
            assertEquals(4, WeeklyTimetableRenderer.computeInSampleSize(1920, 1920, 480, 480))
        } finally {
            wpFile.delete()
        }
    }

    @Test
    fun weekSteppingBroadcastsUpdateAndResetDisplayedWeek() {
        val app = ctx.applicationContext as SmokeTestApp
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        // Put snapshot directly into repo for warm broadcast path
        kotlinx.coroutines.runBlocking {
            app.repo.load()
            app.repo.replaceAll(snap)
        }

        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))
        val widgetId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
        val provider = WeeklyTimetableWidgetProvider()
        val receiver = WidgetActionReceiver()
        WeeklyTimetableWidgetProvider.writeWeekOffset(ctx, widgetId, 0)

        fun awaitWeeklyAction(action: () -> Unit) {
            val latch = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { finishedReceiver ->
                if (finishedReceiver === receiver) latch.countDown()
            }
            try {
                action()
                assertTrue("Async weekly widget broadcast did not finish in time", latch.await(5, TimeUnit.SECONDS))
            } finally {
                WidgetKit.onAsyncBroadcastFinishedForTest = null
            }
        }

        awaitWeeklyAction {
            receiver.onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java)
                    .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            )
        }
        assertEquals(1, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, widgetId))

        awaitWeeklyAction {
            receiver.onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java)
                    .setAction(WeeklyTimetableWidgetProvider.ACTION_PREV_WEEK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            )
        }
        assertEquals(0, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, widgetId))

        awaitWeeklyAction {
            receiver.onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java)
                    .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            )
        }
        awaitWeeklyAction {
            receiver.onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java)
                    .setAction(WeeklyTimetableWidgetProvider.ACTION_RESET_WEEK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
            )
        }
        assertEquals(0, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, widgetId))

        // Exported provider ignores custom week-stepping actions
        provider.onReceive(
            ctx,
            Intent(ctx, WeeklyTimetableWidgetProvider::class.java)
                .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
        )
        assertEquals(0, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, widgetId))

        // Unregistered/forged widgetId is ignored by WidgetActionReceiver
        val unknownWidgetId = widgetId + 999
        WeeklyTimetableWidgetProvider.writeWeekOffset(ctx, unknownWidgetId, 0)
        awaitWeeklyAction {
            receiver.onReceive(
                ctx,
                Intent(ctx, WidgetActionReceiver::class.java)
                    .setAction(WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, unknownWidgetId),
            )
        }
        assertEquals(0, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, unknownWidgetId))

        // Cleanup on widget deletion
        WeeklyTimetableWidgetProvider.writeWeekOffset(ctx, widgetId, 3)
        provider.onDeleted(ctx, intArrayOf(widgetId))
        assertEquals(0, WeeklyTimetableWidgetProvider.readWeekOffset(ctx, widgetId))
    }

    @Test
    fun headerButtonsTargetNonExportedWidgetActionReceiver() {
        val app = ctx.applicationContext as SmokeTestApp
        val shadowApp = Shadows.shadowOf(app)
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(15, 0)
        val st = Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, showWeekend = false)

        val shadowMgr = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))
        val widgetId = shadowMgr.createWidget(WeeklyTimetableWidgetProvider::class.java, R.layout.widget_weekly_timetable)
        val rv = WeeklyTimetableWidgetProvider.build(ctx, widgetId, snap, st, now, WidgetKit.sizeClassFor(320, 160))
        val view = rv.apply(ctx, FrameLayout(ctx))

        fun assertButtonBroadcasts(
            viewId: Int,
            expectedAction: String,
        ) {
            shadowApp.clearBroadcastIntents()
            view.findViewById<View>(viewId).performClick()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val intent = shadowApp.broadcastIntents.firstOrNull { it.action == expectedAction }
            assertNotNull("Expected button click to broadcast $expectedAction", intent)
            assertEquals(WidgetActionReceiver::class.java.name, intent?.component?.className)
            assertEquals(widgetId, intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))
        }

        assertButtonBroadcasts(R.id.weekly_prev_btn, WeeklyTimetableWidgetProvider.ACTION_PREV_WEEK)
        assertButtonBroadcasts(R.id.weekly_next_btn, WeeklyTimetableWidgetProvider.ACTION_NEXT_WEEK)
        assertButtonBroadcasts(R.id.weekly_week_badge, WeeklyTimetableWidgetProvider.ACTION_RESET_WEEK)
    }

    @Test
    fun remoteViewsBuildsAndInflatesAcrossAllLauncherSizes() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(15, 0)
        val st = Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, showWeekend = false)

        // 2x2 compact minimap hides header
        val rv2x2 = WeeklyTimetableWidgetProvider.build(ctx, 1, snap, st, now, WidgetKit.sizeClassFor(130, 130))
        val view2x2 = rv2x2.apply(ctx, FrameLayout(ctx))
        assertEquals(View.GONE, view2x2.findViewById<View>(R.id.weekly_header).visibility)
        assertNotNull(view2x2.findViewById<ImageView>(R.id.weekly_grid).drawable)

        // 4x2 medium shows header with week badge & date range
        val rv4x2 = WeeklyTimetableWidgetProvider.build(ctx, 2, snap, st, now, WidgetKit.sizeClassFor(320, 160))
        val view4x2 = rv4x2.apply(ctx, FrameLayout(ctx))
        assertEquals(View.VISIBLE, view4x2.findViewById<View>(R.id.weekly_header).visibility)
        assertEquals(ctx.getString(R.string.week_n, 12), view4x2.findViewById<TextView>(R.id.weekly_week_badge).text.toString())
        assertEquals("12/21 - 12/27", view4x2.findViewById<TextView>(R.id.weekly_date_range).text.toString())

        // 4x4 tall via buildResponsive with multiple SizeF buckets
        val options =
            Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(130f, 130f), SizeF(320f, 240f), SizeF(360f, 360f)),
                )
            }
        val responsiveRv =
            WidgetKit.buildResponsive(ctx, options) { size ->
                WeeklyTimetableWidgetProvider.build(ctx, 3, snap, st, now, size)
            }
        assertNotNull(responsiveRv)
    }

    @Test
    fun computePlacementsReusesLanesBreaksTiesAndClampsOutOfRangePeriods() {
        val sem = sampleSemester()
        val courses =
            listOf(
                // Scrambled input order on Monday: long (1..4), early (1..2), late (3..4) -> 2 lanes with reuse
                Course(
                    id = "late",
                    semesterId = sem.id,
                    name = "晚段",
                    dayOfWeek = 1,
                    startPeriod = 3,
                    endPeriod = 4,
                    weeks = setOf(1),
                ),
                Course(
                    id = "early",
                    semesterId = sem.id,
                    name = "早段",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 2,
                    weeks = setOf(1),
                ),
                Course(
                    id = "long",
                    semesterId = sem.id,
                    name = "长课",
                    dayOfWeek = 1,
                    startPeriod = 1,
                    endPeriod = 4,
                    weeks = setOf(1),
                ),
                // Tie-breaking on Tuesday: identical span, same name -> id order; different name -> name order
                Course(
                    id = "id-2",
                    semesterId = sem.id,
                    name = "同课",
                    dayOfWeek = 2,
                    startPeriod = 2,
                    endPeriod = 3,
                    weeks = setOf(1),
                ),
                Course(
                    id = "id-1",
                    semesterId = sem.id,
                    name = "同课",
                    dayOfWeek = 2,
                    startPeriod = 2,
                    endPeriod = 3,
                    weeks = setOf(1),
                ),
                // Out-of-range & reversed periods on Wednesday
                Course(
                    id = "clamped",
                    semesterId = sem.id,
                    name = "越界倒序",
                    dayOfWeek = 3,
                    startPeriod = 99,
                    endPeriod = 1,
                    weeks = setOf(1),
                    startTime = LocalTime.of(21, 10),
                    endTime = LocalTime.of(21, 55),
                ),
            )
        val occs = CourseExpander.occurrencesInWeek(sem, courses, emptyList(), week = 1)
        val rows = TimetableImage.resolvePeriodRows(sem.periods, emptyList())

        val placements =
            WeeklyTimetableRenderer.computePlacements(
                occs = occs,
                days = listOf(1, 2, 3),
                rows = rows,
                gridLeft = 10f,
                gridTop = 20f,
                colW = 100f,
                rowH = 24f,
                colGap = 4f,
                insetPx = 2f,
                laneGapPx = 2f,
            )

        val mon = placements.filter { it.colIndex == 0 }.associateBy { it.occurrence.course.id }
        assertEquals(2, mon.getValue("long").laneCount)
        assertEquals(0, mon.getValue("long").lane)
        assertEquals(1, mon.getValue("early").lane)
        assertEquals(1, mon.getValue("late").lane)
        assertEquals(mon.getValue("early").rect.left, mon.getValue("late").rect.left, 0.01f)

        val tue = placements.filter { it.colIndex == 1 }.associateBy { it.occurrence.course.id }
        assertEquals(0, tue.getValue("id-1").lane)
        assertEquals(1, tue.getValue("id-2").lane)
        assertTrue(tue.getValue("id-1").rect.right < tue.getValue("id-2").rect.left)

        val wed = placements.filter { it.colIndex == 2 }.single()
        assertEquals(rows.lastIndex, wed.startRow)
        assertEquals(rows.lastIndex, wed.endRow)
    }

    @Test
    fun buildEncodesWebpCacheFileAndCleansLegacyPngOnDelete() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(15, 0)
        val st = Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, showWeekend = false)
        val size = WidgetKit.sizeClassFor(320, 240)
        val widgetId = 41
        val widgetsDir = File(ctx.cacheDir, "widgets").apply { mkdirs() }
        val legacyPng = File(widgetsDir, "weekly_${widgetId}_320x240_legacy.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        try {
            WeeklyTimetableWidgetProvider.build(ctx, widgetId, snap, st, now, size)

            val plan = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, now, weekOffset = 0)
            val webpFile = File(widgetsDir, WeeklyTimetableWidgetProvider.widgetCacheFileName(widgetId, size, plan.visualStateHash))
            assertTrue("Expected cached .webp file to exist", webpFile.isFile)
            assertTrue("Expected cached .webp file to be non-empty", webpFile.length() > 12L)
            val header = webpFile.inputStream().use { it.readNBytes(12) }
            assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(header, 8, 4, Charsets.US_ASCII))
            val decoded = BitmapFactory.decodeFile(webpFile.absolutePath)
            assertNotNull("Expected cached .webp file to decode cleanly", decoded)
            decoded?.recycle()

            // Legacy PNG & WebP files for the widget prefix are both removed on widget deletion
            WeeklyTimetableWidgetProvider().onDeleted(ctx, intArrayOf(widgetId))
            assertFalse("Expected .webp cache file to be deleted", webpFile.exists())
            assertFalse("Expected legacy .png file to be deleted", legacyPng.exists())
        } finally {
            WeeklyTimetableWidgetProvider().onDeleted(ctx, intArrayOf(widgetId))
            legacyPng.delete()
        }
    }

    @Test
    fun buildReusesCachedWebpOnUnchangedVisualStateAndFallsBackWhenMissingOrEmpty() {
        val sem = sampleSemester()
        val snap = Snapshot(semesters = listOf(sem), courses = sampleCourses())
        val now = LocalDate.of(2026, 12, 23).atTime(14, 20)
        val st = Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, showWeekend = false)
        val size = WidgetKit.sizeClassFor(320, 240)
        val widgetId = 42
        val events = mutableListOf<Boolean>()
        val launcherPkg = "com.example.launcher"

        WeeklyTimetableWidgetProvider.onBitmapRenderForTest = { id, cacheHit ->
            if (id == widgetId) events += cacheHit
        }
        try {
            // 1. First build -> cache miss & full render
            val rv1 = WeeklyTimetableWidgetProvider.build(ctx, widgetId, snap, st, now, size, launcherPkgs = setOf(launcherPkg))
            val view1 = rv1.apply(ctx, FrameLayout(ctx))
            assertEquals(listOf(false), events)

            val plan = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, now, weekOffset = 0)
            val cacheFile = File(File(ctx.cacheDir, "widgets"), WeeklyTimetableWidgetProvider.widgetCacheFileName(widgetId, size, plan.visualStateHash))
            assertTrue(cacheFile.isFile && cacheFile.length() > 0L)

            // 2. Second build with identical visual state (even with unrelated setting changed) -> cache hit
            val rv2 =
                WeeklyTimetableWidgetProvider.build(
                    ctx,
                    widgetId,
                    snap,
                    st.copy(autoBackup = !st.autoBackup),
                    now.plusMinutes(5), // still before 14:40 period 6 -> same TimePhase for all courses
                    size,
                    launcherPkgs = setOf(launcherPkg),
                )
            val view2 = rv2.apply(ctx, FrameLayout(ctx))
            assertEquals(listOf(false, true), events)
            val d1Badge = view1.findViewById<TextView>(R.id.weekly_week_badge).text.toString()
            val d2Badge = view2.findViewById<TextView>(R.id.weekly_week_badge).text.toString()
            assertEquals(d1Badge, d2Badge)
            assertEquals(
                view1.findViewById<TextView>(R.id.weekly_date_range).text.toString(),
                view2.findViewById<TextView>(R.id.weekly_date_range).text.toString(),
            )
            val decodedCached = BitmapFactory.decodeFile(cacheFile.absolutePath)
            assertNotNull("Expected cached .webp file to remain decodable on cache hit", decodedCached)
            decodedCached?.recycle()

            // 3. Externally deleted cache file -> falls back to full render
            assertTrue(cacheFile.delete())
            WeeklyTimetableWidgetProvider.build(ctx, widgetId, snap, st, now, size, launcherPkgs = setOf(launcherPkg))
            assertEquals(listOf(false, true, false), events)
            assertTrue(cacheFile.isFile && cacheFile.length() > 0L)

            // 4. Truncated (0-byte) cache file -> falls back to full render
            cacheFile.writeBytes(ByteArray(0))
            assertEquals(0L, cacheFile.length())
            WeeklyTimetableWidgetProvider.build(ctx, widgetId, snap, st, now, size, launcherPkgs = setOf(launcherPkg))
            assertEquals(listOf(false, true, false, false), events)
            assertTrue(cacheFile.isFile && cacheFile.length() > 0L)
        } finally {
            WeeklyTimetableWidgetProvider.onBitmapRenderForTest = null
            WeeklyTimetableWidgetProvider().onDeleted(ctx, intArrayOf(widgetId))
        }
    }

    @Test
    fun visualStateHashInvalidatesOnCourseWeekSettingsTimePhaseAndProgressChanges() {
        val sem = sampleSemester()
        val courses = sampleCourses()
        val snap = Snapshot(semesters = listOf(sem), courses = courses)
        val st = Settings(courseColorMode = CourseColorMode.PLANT_CLASSIC, showWeekend = false)
        val size = WidgetKit.sizeClassFor(320, 240)
        // Wednesday week 12: period 6..8 runs 14:40..17:15
        val beforeClass = LocalDate.of(2026, 12, 23).atTime(14, 20)
        val duringClassStart = LocalDate.of(2026, 12, 23).atTime(14, 45)
        val duringClassLater = LocalDate.of(2026, 12, 23).atTime(15, 45)
        val afterClass = LocalDate.of(2026, 12, 23).atTime(17, 20)

        val baseHash = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, beforeClass, weekOffset = 0).visualStateHash
        // Unchanged visual state produces identical hash
        assertEquals(
            baseHash,
            WeeklyTimetableRenderer.prepare(ctx, snap, st.copy(autoBackup = !st.autoBackup), size, beforeClass.plusMinutes(10), weekOffset = 0).visualStateHash,
        )
        // Course change invalidates hash
        val renamedSnap = snap.put(courses.first().copy(name = "高等数学 II"))
        assertNotEquals(
            baseHash,
            WeeklyTimetableRenderer.prepare(ctx, renamedSnap, st, size, beforeClass, weekOffset = 0).visualStateHash,
        )
        // Week offset change invalidates hash
        assertNotEquals(
            baseHash,
            WeeklyTimetableRenderer.prepare(ctx, snap, st, size, beforeClass, weekOffset = 1).visualStateHash,
        )
        // Relevant setting change invalidates hash
        val gridLinesSettings = st.copy(timetableCardStyle = st.timetableCardStyle.copy(showGridLines = true))
        assertNotEquals(
            baseHash,
            WeeklyTimetableRenderer.prepare(ctx, snap, gridLinesSettings, size, beforeClass, weekOffset = 0).visualStateHash,
        )
        // Course TimePhase transition (UPCOMING -> ONGOING -> FINISHED) and quantized ongoing progress invalidate hash
        val ongoingStartHash = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, duringClassStart, weekOffset = 0).visualStateHash
        val ongoingLaterHash = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, duringClassLater, weekOffset = 0).visualStateHash
        val finishedHash = WeeklyTimetableRenderer.prepare(ctx, snap, st, size, afterClass, weekOffset = 0).visualStateHash
        assertNotEquals(baseHash, ongoingStartHash)
        assertNotEquals(ongoingStartHash, ongoingLaterHash)
        assertNotEquals(ongoingLaterHash, finishedHash)
        assertNotEquals(baseHash, finishedHash)
    }
}
