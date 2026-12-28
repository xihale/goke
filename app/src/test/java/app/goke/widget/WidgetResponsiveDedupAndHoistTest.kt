package app.goke.widget

import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.parcel.ParcelInfo
import app.goke.core.todo.TodoWidgetRange
import app.goke.core.util.Ids
import app.goke.data.Settings
import app.goke.notify.ParcelTasks
import app.goke.ui.EmptyPoetry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class WidgetResponsiveDedupAndHoistTest {
    private val app: GokeApp get() = ApplicationProvider.getApplicationContext()

    private fun optionsWithSizes(vararg sizes: SizeF): Bundle =
        Bundle().apply {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, ArrayList(sizes.toList()))
        }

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

    private fun seedRealisticData(): Pair<Snapshot, LocalDateTime> =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val today = LocalDate.now()
            val now = LocalDateTime.of(today, LocalTime.of(8, 45))
            val snap0 = app.repo.snapshot.value
            val sem0 = snap0.currentSemester!!
            val sem = sem0.copy(week1Monday = today.minusWeeks(2).with(DayOfWeek.MONDAY))
            val ts = System.currentTimeMillis()
            app.repo.commit(ChangeSet("sem", "sem", Source.MANUAL, ts, listOf(Change.Modify(sem0, sem))))

            val dow = today.dayOfWeek.value
            val courses =
                (0 until 4).map { idx ->
                    Course(
                        id = Ids.next(),
                        semesterId = sem.id,
                        name = "Course $idx",
                        room = "Room ${101 + idx}",
                        teacher = "Teacher $idx",
                        dayOfWeek = dow,
                        startPeriod = idx * 2 + 1,
                        endPeriod = idx * 2 + 2,
                        weeks = (1..16).toSet(),
                        colorIndex = idx % 8,
                    )
                }
            val events =
                (0 until 4).map { idx ->
                    Event(
                        id = Ids.next(),
                        title = "Event $idx",
                        start = today.atTime(12 + idx, 0),
                        end = today.atTime(12 + idx, 45),
                        location = "Hall $idx",
                        colorIndex = idx % 8,
                    )
                }
            val tasks =
                (0 until 12).map { idx ->
                    Task(
                        id = Ids.next(),
                        title = "Task $idx",
                        priority = idx % 4,
                        due = today.plusDays((idx % 3).toLong()).atTime(18, 0),
                        dueHasTime = true,
                    )
                }
            val parcels =
                (0 until 4).map { idx ->
                    ParcelTasks.build(
                        app,
                        ParcelInfo(
                            code = "${idx + 1}-2-108$idx",
                            place = "East Gate Station $idx",
                            company = "Express",
                            deadline = today.atTime(21, 0),
                            raw = "Pickup code ${idx + 1}-2-108$idx",
                            ruleId = "builtin",
                        ),
                    )
                }
            app.repo.commit(
                Edits.saveAll(
                    app.repo.snapshot.value,
                    courses + events + tasks + parcels,
                    "seed-dedup-hoist",
                    ts,
                ),
            )
            app.repo.snapshot.value to now
        }

    @Test
    fun sizeClassLayoutBucketKeyCapturesAllDiscreteDimensions() {
        // Two distinct wide multi-row non-tall non-square sizes map to the same layout bucket
        val a = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 180)
        val b = WidgetKit.sizeClassFor(widthDp = 300, heightDp = 190)
        assertEquals(a.layoutBucketKey, b.layoutBucketKey)

        // compactWidth / poetryTier (SHORT vs MEDIUM vs WIDE)
        val wide = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 180)
        val medium = WidgetKit.sizeClassFor(widthDp = 220, heightDp = 180)
        val compact = WidgetKit.sizeClassFor(widthDp = 150, heightDp = 180)
        val ultraCompact = WidgetKit.sizeClassFor(widthDp = 80, heightDp = 180)
        assertNotEquals(wide.layoutBucketKey, medium.layoutBucketKey)
        assertNotEquals(medium.layoutBucketKey, compact.layoutBucketKey)
        assertNotEquals(compact.layoutBucketKey, ultraCompact.layoutBucketKey)

        // compactHeight & isMultiRowCard
        val singleRow = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 70)
        val tallSingleRow = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 120)
        assertNotEquals(singleRow.layoutBucketKey, tallSingleRow.layoutBucketKey)
        assertNotEquals(tallSingleRow.layoutBucketKey, wide.layoutBucketKey)

        // isTall (heightDp >= 220 vs < 220)
        val tallMultiRow = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 240)
        assertNotEquals(wide.layoutBucketKey, tallMultiRow.layoutBucketKey)

        // isSquare (280x210 is ratio 1.33 <= 1.35 square; 320x210 is ratio 1.52 > 1.35 non-square)
        val squareWide = WidgetKit.sizeClassFor(widthDp = 280, heightDp = 210)
        val nonSquareWide = WidgetKit.sizeClassFor(widthDp = 320, heightDp = 210)
        assertTrue(squareWide.isSquare)
        assertTrue(!nonSquareWide.isSquare)
        assertNotEquals(squareWide.layoutBucketKey, nonSquareWide.layoutBucketKey)
    }

    @Test
    fun buildResponsiveInvokesBuilderOncePerDistinctLayoutBucket() {
        // 4 SizeF entries all in the same bucket (wide, single-row, non-tall-single-row)
        val sameBucketOptions =
            optionsWithSizes(
                SizeF(270f, 64f),
                SizeF(290f, 70f),
                SizeF(310f, 76f),
                SizeF(340f, 82f),
            )
        var sameBucketCalls = 0
        val sameRv =
            WidgetKit.buildResponsive(app, sameBucketOptions) {
                sameBucketCalls++
                RemoteViews(app.packageName, R.layout.widget_next)
            }
        assertEquals(1, sameBucketCalls)
        sameRv.apply(app, FrameLayout(app))

        // 4 SizeF entries collapsing into 2 distinct buckets (2 single-row + 2 tall-single-row)
        val twoBucketOptions =
            optionsWithSizes(
                SizeF(280f, 68f),
                SizeF(320f, 72f),
                SizeF(280f, 115f),
                SizeF(320f, 125f),
            )
        var twoBucketCalls = 0
        WidgetKit.buildResponsive(app, twoBucketOptions) {
            twoBucketCalls++
            RemoteViews(app.packageName, R.layout.widget_next)
        }
        assertEquals(2, twoBucketCalls)

        // 4 SizeF entries in 4 distinct buckets (ultraCompact 1x1, compact 2x1, medium 3x2, wide 4x3)
        val fourBucketOptions =
            optionsWithSizes(
                SizeF(72f, 72f),
                SizeF(150f, 70f),
                SizeF(220f, 180f),
                SizeF(300f, 260f),
            )
        var fourBucketCalls = 0
        WidgetKit.buildResponsive(app, fourBucketOptions) {
            fourBucketCalls++
            RemoteViews(app.packageName, R.layout.widget_next)
        }
        assertEquals(4, fourBucketCalls)
    }

    @Test
    fun nextWidgetProviderHoistsSummariesAndResolvesEmptyPoetryPerTier() {
        val (snap, now) = seedRealisticData()
        val st = app.settings.value
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)

        val (id1, id2) =
            awaitAsyncBroadcast(count = 2) {
                shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next) to
                    shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next)
            }
        val fourSizes =
            optionsWithSizes(
                SizeF(72f, 160f), // vertical strip (MICRO)
                SizeF(150f, 70f), // compact single-row (SHORT)
                SizeF(220f, 180f), // medium multi-row (MEDIUM)
                SizeF(300f, 260f), // wide tall multi-row (WIDE)
            )
        awaitAsyncBroadcast(count = 2) {
            mgr.updateAppWidgetOptions(id1, fourSizes)
            mgr.updateAppWidgetOptions(id2, fourSizes)
        }

        var calls = 0
        NextWidgetProvider.onPickSummariesForTest = { calls++ }
        try {
            val provider = NextWidgetProvider()
            awaitAsyncBroadcast {
                provider.onUpdate(app, mgr, intArrayOf(id1, id2))
            }
            assertEquals("onUpdate should compute summaries once across 2 widgets x 4 sizes", 1, calls)

            calls = 0
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, id1, fourSizes)
            }
            assertEquals("onAppWidgetOptionsChanged should compute summaries once across 4 sizes", 1, calls)

            calls = 0
            NextWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
            assertEquals("refreshAll should compute summaries once across 2 widgets x 4 sizes", 1, calls)
        } finally {
            NextWidgetProvider.onPickSummariesForTest = null
        }

        // Verify hoisted build produces identical EmptyPoetry titles per tier when empty
        val emptySnap = Snapshot()
        val precomputedEmpty =
            NextWidgetProvider.pickSummaries(
                app,
                emptySnap,
                st,
                now,
                limit = NextWidgetProvider.MAX_PREVIEW_SUMMARIES,
            )
        val tierSizes =
            listOf(
                WidgetKit.sizeClassFor(72, 72) to EmptyPoetry.WidthTier.MICRO,
                WidgetKit.sizeClassFor(150, 70) to EmptyPoetry.WidthTier.SHORT,
                WidgetKit.sizeClassFor(220, 70) to EmptyPoetry.WidthTier.MEDIUM,
                WidgetKit.sizeClassFor(300, 70) to EmptyPoetry.WidthTier.WIDE,
            )
        for ((sc, expectedTier) in tierSizes) {
            val expectedTitle = EmptyPoetry.pick(app, EmptyPoetry.Kind.NEXT, expectedTier, now.toLocalDate(), multiline = false)
            val hoistedView =
                NextWidgetProvider
                    .build(app, emptySnap, st, now = now, size = sc, precomputedSummaries = precomputedEmpty)
                    .apply(app, FrameLayout(app))
            val directView =
                NextWidgetProvider
                    .build(app, emptySnap, st, now = now, size = sc)
                    .apply(app, FrameLayout(app))
            assertEquals(expectedTitle, hoistedView.findViewById<TextView>(R.id.next_title).text.toString())
            assertEquals(
                directView.findViewById<TextView>(R.id.next_title).text.toString(),
                hoistedView.findViewById<TextView>(R.id.next_title).text.toString(),
            )
        }

        // Vertical strip empty state must still use MICRO poetry
        val verticalStrip = WidgetKit.sizeClassFor(72, 180)
        val stripHoisted =
            NextWidgetProvider
                .build(app, emptySnap, st, now = now, size = verticalStrip, precomputedSummaries = precomputedEmpty)
                .apply(app, FrameLayout(app))
        assertEquals(
            EmptyPoetry.pick(app, EmptyPoetry.Kind.NEXT, EmptyPoetry.WidthTier.MICRO, now.toLocalDate(), multiline = false),
            stripHoisted.findViewById<TextView>(R.id.next_title0).text.toString(),
        )

        // Populated multi-row and vertical strip must match direct build identically
        val precomputedPopulated =
            NextWidgetProvider.pickSummaries(
                app,
                snap,
                st,
                now,
                limit = NextWidgetProvider.MAX_PREVIEW_SUMMARIES,
            )
        val tallMultiRow = WidgetKit.sizeClassFor(300, 260)
        val multiDirect = NextWidgetProvider.build(app, snap, st, now = now, size = tallMultiRow).apply(app, FrameLayout(app))
        val multiHoisted =
            NextWidgetProvider
                .build(app, snap, st, now = now, size = tallMultiRow, precomputedSummaries = precomputedPopulated)
                .apply(app, FrameLayout(app))
        assertEquals(
            multiDirect.findViewById<TextView>(R.id.next_title).text.toString(),
            multiHoisted.findViewById<TextView>(R.id.next_title).text.toString(),
        )
        assertEquals(
            multiDirect.findViewById<TextView>(R.id.next_row1_title).text.toString(),
            multiHoisted.findViewById<TextView>(R.id.next_row1_title).text.toString(),
        )
        assertEquals(
            multiDirect.findViewById<TextView>(R.id.next_row2_title).text.toString(),
            multiHoisted.findViewById<TextView>(R.id.next_row2_title).text.toString(),
        )
    }

    @Test
    fun todayAndScheduleProvidersSkipBuildRowsForNonMiniAndHoistForMini() {
        val (snap, _) = seedRealisticData()
        val st = app.settings.value
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)

        val nonMiniOptions =
            optionsWithSizes(
                SizeF(200f, 180f),
                SizeF(240f, 200f),
                SizeF(300f, 220f),
                SizeF(340f, 260f),
            )
        val miniOptions =
            optionsWithSizes(
                SizeF(72f, 72f),
                SizeF(150f, 70f),
                SizeF(280f, 70f),
                SizeF(300f, 120f),
            )

        // TodayWidgetProvider
        val (todayId1, todayId2) =
            awaitAsyncBroadcast(count = 2) {
                shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today) to
                    shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today)
            }
        var todayCalls = 0
        TodayWidgetProvider.onBuildRowsForTest = { todayCalls++ }
        try {
            val provider = TodayWidgetProvider()

            // Non-mini: 0 calls
            awaitAsyncBroadcast(count = 2) {
                mgr.updateAppWidgetOptions(todayId1, nonMiniOptions)
                mgr.updateAppWidgetOptions(todayId2, nonMiniOptions)
            }
            awaitAsyncBroadcast {
                provider.onUpdate(app, mgr, intArrayOf(todayId1, todayId2))
            }
            assertEquals("Today onUpdate non-mini should perform 0 buildRows calls", 0, todayCalls)
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, todayId1, nonMiniOptions)
            }
            assertEquals("Today onAppWidgetOptionsChanged non-mini should perform 0 buildRows calls", 0, todayCalls)
            TodayWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
            assertEquals("Today refreshAll non-mini should perform 0 buildRows calls", 0, todayCalls)

            // Mini: 1 call per refresh pass
            awaitAsyncBroadcast(count = 2) {
                mgr.updateAppWidgetOptions(todayId1, miniOptions)
                mgr.updateAppWidgetOptions(todayId2, miniOptions)
            }
            todayCalls = 0
            awaitAsyncBroadcast {
                provider.onUpdate(app, mgr, intArrayOf(todayId1, todayId2))
            }
            assertEquals("Today onUpdate mini should perform 1 buildRows call", 1, todayCalls)

            todayCalls = 0
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, todayId1, miniOptions)
            }
            assertEquals("Today onAppWidgetOptionsChanged mini should perform 1 buildRows call", 1, todayCalls)

            todayCalls = 0
            TodayWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
            assertEquals("Today refreshAll mini should perform 1 buildRows call", 1, todayCalls)
        } finally {
            TodayWidgetProvider.onBuildRowsForTest = null
        }

        // ScheduleWidgetProvider
        val (schedId1, schedId2) =
            awaitAsyncBroadcast(count = 2) {
                shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule) to
                    shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule)
            }
        var schedCalls = 0
        ScheduleWidgetProvider.onBuildRowsForTest = { schedCalls++ }
        try {
            val provider = ScheduleWidgetProvider()

            // Non-mini: 0 calls
            awaitAsyncBroadcast(count = 2) {
                mgr.updateAppWidgetOptions(schedId1, nonMiniOptions)
                mgr.updateAppWidgetOptions(schedId2, nonMiniOptions)
            }
            awaitAsyncBroadcast {
                provider.onUpdate(app, mgr, intArrayOf(schedId1, schedId2))
            }
            assertEquals("Schedule onUpdate non-mini should perform 0 buildRows calls", 0, schedCalls)
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, schedId1, nonMiniOptions)
            }
            assertEquals("Schedule onAppWidgetOptionsChanged non-mini should perform 0 buildRows calls", 0, schedCalls)
            ScheduleWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
            assertEquals("Schedule refreshAll non-mini should perform 0 buildRows calls", 0, schedCalls)

            // Mini: 1 call per refresh pass
            awaitAsyncBroadcast(count = 2) {
                mgr.updateAppWidgetOptions(schedId1, miniOptions)
                mgr.updateAppWidgetOptions(schedId2, miniOptions)
            }
            schedCalls = 0
            awaitAsyncBroadcast {
                provider.onUpdate(app, mgr, intArrayOf(schedId1, schedId2))
            }
            assertEquals("Schedule onUpdate mini should perform 1 buildRows call", 1, schedCalls)

            schedCalls = 0
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, schedId1, miniOptions)
            }
            assertEquals("Schedule onAppWidgetOptionsChanged mini should perform 1 buildRows call", 1, schedCalls)

            schedCalls = 0
            ScheduleWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
            assertEquals("Schedule refreshAll mini should perform 1 buildRows call", 1, schedCalls)
        } finally {
            ScheduleWidgetProvider.onBuildRowsForTest = null
        }
    }

    @Test
    fun todoWidgetProviderMemoizesLoadRowsPerRangeWithinRefreshPass() {
        seedRealisticData()
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)

        val todoId1 = shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
        val todoId2 = shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo)
        val fourSizes =
            optionsWithSizes(
                SizeF(72f, 72f),
                SizeF(150f, 70f),
                SizeF(220f, 180f),
                SizeF(300f, 240f),
            )
        awaitAsyncBroadcast(count = 2) {
            mgr.updateAppWidgetOptions(todoId1, fourSizes)
            mgr.updateAppWidgetOptions(todoId2, fourSizes)
        }

        var calls = 0
        TodoWidgetProvider.onLoadRowsForTest = { calls++ }
        try {
            val provider = TodoWidgetProvider()

            // Both widgets use TODAY -> 1 loadRows call per pass
            TodoWidgetPrefs.setRange(app, todoId1, TodoWidgetRange.TODAY)
            TodoWidgetPrefs.setRange(app, todoId2, TodoWidgetRange.TODAY)

            calls = 0
            provider.onUpdate(app, mgr, intArrayOf(todoId1, todoId2))
            assertEquals("Todo onUpdate same range should run loadRows once", 1, calls)

            calls = 0
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, todoId1, fourSizes)
            }
            assertEquals("Todo onAppWidgetOptionsChanged should run loadRows once", 1, calls)

            calls = 0
            TodoWidgetProvider.refreshWidget(app, todoId1)
            assertEquals("Todo refreshWidget should run loadRows once", 1, calls)

            calls = 0
            TodoWidgetProvider.refreshAll(app, rescheduleTick = false)
            assertEquals("Todo refreshAll same range should run loadRows once", 1, calls)

            // Distinct ranges (TODAY + THIS_WEEK) -> 2 loadRows calls per pass
            TodoWidgetPrefs.setRange(app, todoId2, TodoWidgetRange.THIS_WEEK)

            calls = 0
            provider.onUpdate(app, mgr, intArrayOf(todoId1, todoId2))
            assertEquals("Todo onUpdate with 2 distinct ranges should run loadRows twice", 2, calls)

            calls = 0
            TodoWidgetProvider.refreshAll(app, rescheduleTick = false)
            assertEquals("Todo refreshAll with 2 distinct ranges should run loadRows twice", 2, calls)
        } finally {
            TodoWidgetProvider.onLoadRowsForTest = null
        }
    }

    @Test
    fun parcelWidgetProviderHoistsRowsOncePerRefreshPass() {
        seedRealisticData()
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)

        val parcelId1 = shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel)
        val parcelId2 = shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel)
        val fourSizes =
            optionsWithSizes(
                SizeF(72f, 72f),
                SizeF(150f, 70f),
                SizeF(220f, 180f),
                SizeF(300f, 240f),
            )
        awaitAsyncBroadcast(count = 2) {
            mgr.updateAppWidgetOptions(parcelId1, fourSizes)
            mgr.updateAppWidgetOptions(parcelId2, fourSizes)
        }

        var calls = 0
        ParcelWidgetProvider.onRowsForTest = { calls++ }
        try {
            val provider = ParcelWidgetProvider()

            calls = 0
            provider.onUpdate(app, mgr, intArrayOf(parcelId1, parcelId2))
            assertEquals("Parcel onUpdate should run rows once across 2 widgets x 4 sizes", 1, calls)

            calls = 0
            awaitAsyncBroadcast {
                provider.onAppWidgetOptionsChanged(app, mgr, parcelId1, fourSizes)
            }
            assertEquals("Parcel onAppWidgetOptionsChanged should run rows once across 4 sizes", 1, calls)

            calls = 0
            ParcelWidgetProvider.refreshAll(app, rescheduleTick = false)
            assertEquals("Parcel refreshAll should run rows once across 2 widgets x 4 sizes", 1, calls)
        } finally {
            ParcelWidgetProvider.onRowsForTest = null
        }
    }

    @Test
    fun benchmarkMultiWidgetMultiSizeRefreshReducesDerivationsAndWallClockTime() {
        val (snap, now) = seedRealisticData()
        val st = app.settings.value
        val mgr = AppWidgetManager.getInstance(app)
        val shadowMgr = Shadows.shadowOf(mgr)

        // 4 launcher SizeF entries that collapse into 2 layout buckets (2 single-row + 2 tall-single-row)
        val miniSizes =
            listOf(
                SizeF(280f, 68f),
                SizeF(320f, 72f),
                SizeF(280f, 115f),
                SizeF(320f, 125f),
            )
        val miniOpts = optionsWithSizes(*miniSizes.toTypedArray())

        // 2 widget instances per provider
        val nextIds =
            awaitAsyncBroadcast(count = 2) {
                listOf(
                    shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next),
                    shadowMgr.createWidget(NextWidgetProvider::class.java, R.layout.widget_next),
                )
            }
        val todayIds =
            awaitAsyncBroadcast(count = 2) {
                listOf(
                    shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today),
                    shadowMgr.createWidget(TodayWidgetProvider::class.java, R.layout.widget_today),
                )
            }
        val schedIds =
            awaitAsyncBroadcast(count = 2) {
                listOf(
                    shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule),
                    shadowMgr.createWidget(ScheduleWidgetProvider::class.java, R.layout.widget_schedule),
                )
            }
        val todoIds = listOf(shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo), shadowMgr.createWidget(TodoWidgetProvider::class.java, R.layout.widget_todo))
        val parcelIds = listOf(shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel), shadowMgr.createWidget(ParcelWidgetProvider::class.java, R.layout.widget_parcel))

        val allIds = nextIds + todayIds + schedIds + todoIds + parcelIds
        awaitAsyncBroadcast(count = allIds.size) {
            allIds.forEach { mgr.updateAppWidgetOptions(it, miniOpts) }
        }
        todoIds.forEach { TodoWidgetPrefs.setRange(app, it, TodoWidgetRange.TODAY) }

        var nextCount = 0
        var todayCount = 0
        var schedCount = 0
        var todoCount = 0
        var parcelCount = 0

        NextWidgetProvider.onPickSummariesForTest = { nextCount++ }
        TodayWidgetProvider.onBuildRowsForTest = { todayCount++ }
        ScheduleWidgetProvider.onBuildRowsForTest = { schedCount++ }
        TodoWidgetProvider.onLoadRowsForTest = { todoCount++ }
        ParcelWidgetProvider.onRowsForTest = { parcelCount++ }

        try {
            fun runUnoptimizedBaseline() {
                for (id in nextIds) {
                    RemoteViews(miniSizes.associateWith { sz -> NextWidgetProvider.build(app, snap, st, now = now, size = WidgetKit.sizeClassFor(sz.width.toInt(), sz.height.toInt())) })
                }
                for (id in todayIds) {
                    RemoteViews(miniSizes.associateWith { sz -> TodayWidgetProvider.build(app, id, snap, st, now = now, size = WidgetKit.sizeClassFor(sz.width.toInt(), sz.height.toInt())) })
                }
                for (id in schedIds) {
                    RemoteViews(miniSizes.associateWith { sz -> ScheduleWidgetProvider.build(app, id, snap, st, now = now, size = WidgetKit.sizeClassFor(sz.width.toInt(), sz.height.toInt())) })
                }
                for (id in todoIds) {
                    RemoteViews(miniSizes.associateWith { sz -> TodoWidgetProvider.build(app, id, now = now, size = WidgetKit.sizeClassFor(sz.width.toInt(), sz.height.toInt())) })
                }
                for (id in parcelIds) {
                    RemoteViews(miniSizes.associateWith { sz -> ParcelWidgetProvider.build(app, id, now = now, size = WidgetKit.sizeClassFor(sz.width.toInt(), sz.height.toInt())) })
                }
            }

            fun runOptimizedRefreshAll() {
                NextWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
                TodayWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
                ScheduleWidgetProvider.refreshAll(app, snap, st, rescheduleTick = false)
                TodoWidgetProvider.refreshAll(app, rescheduleTick = false)
                ParcelWidgetProvider.refreshAll(app, rescheduleTick = false)
            }

            // Warmup
            runUnoptimizedBaseline()
            runOptimizedRefreshAll()

            // Measure single-pass derivation counts
            nextCount = 0
            todayCount = 0
            schedCount = 0
            todoCount = 0
            parcelCount = 0
            runUnoptimizedBaseline()
            val baselineCounts = listOf(nextCount, todayCount, schedCount, todoCount, parcelCount)
            assertEquals(listOf(8, 8, 8, 8, 8), baselineCounts)

            nextCount = 0
            todayCount = 0
            schedCount = 0
            todoCount = 0
            parcelCount = 0
            runOptimizedRefreshAll()
            val optimizedCounts = listOf(nextCount, todayCount, schedCount, todoCount, parcelCount)
            assertEquals(listOf(1, 1, 1, 1, 1), optimizedCounts)

            // Wall-clock benchmark over multiple iterations
            val iterations = 25
            val baselineStart = System.nanoTime()
            repeat(iterations) { runUnoptimizedBaseline() }
            val baselineNanos = System.nanoTime() - baselineStart

            val optimizedStart = System.nanoTime()
            repeat(iterations) { runOptimizedRefreshAll() }
            val optimizedNanos = System.nanoTime() - optimizedStart

            val baselineMs = baselineNanos / 1_000_000.0
            val optimizedMs = optimizedNanos / 1_000_000.0
            println(
                "Widget refresh benchmark ($iterations iters, 2 widgets x 4 SizeF -> 2 buckets): " +
                    "derivations/pass 40 -> 5 (8 -> 1 per provider), " +
                    "baseline=${"%.2f".format(baselineMs)}ms, optimized=${"%.2f".format(optimizedMs)}ms, " +
                    "speedup=${"%.2f".format(baselineMs / optimizedMs.coerceAtLeast(0.01))}x",
            )
            assertTrue(
                "Expected optimized refresh (${optimizedMs}ms) to be faster than unoptimized baseline (${baselineMs}ms)",
                optimizedNanos < baselineNanos,
            )
        } finally {
            NextWidgetProvider.onPickSummariesForTest = null
            TodayWidgetProvider.onBuildRowsForTest = null
            ScheduleWidgetProvider.onBuildRowsForTest = null
            TodoWidgetProvider.onLoadRowsForTest = null
            ParcelWidgetProvider.onRowsForTest = null
        }
    }
}
