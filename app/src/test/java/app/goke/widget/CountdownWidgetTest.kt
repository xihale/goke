package app.goke.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.goke.DeepLink
import app.goke.DeepLinks
import app.goke.MainActivity
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CountdownWidgetTest {
    @get:Rule val composeRule = createEmptyComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val app: SmokeTestApp get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        CountdownWidgetProvider.onRefreshWidgetFinishedForTest = null
    }

    private val now = LocalDateTime.of(2026, 6, 1, 9, 0)

    private fun sampleSnapshot(): Snapshot {
        val today = now.toLocalDate()
        return Snapshot(
            events =
                listOf(
                    Event(
                        id = "cet6",
                        title = "CET-6",
                        start = today.plusDays(14).atStartOfDay(),
                        end = today.plusDays(14).atTime(LocalTime.of(23, 59)),
                        allDay = true,
                        category = "Exam",
                        kind = EventKind.COUNTDOWN,
                        source = Source.MANUAL,
                        important = true,
                    ),
                    Event(
                        id = "kaoyan",
                        title = "Graduate Entrance Exam",
                        start = today.plusDays(200).atStartOfDay(),
                        end = today.plusDays(200).atTime(LocalTime.of(23, 59)),
                        allDay = true,
                        category = "Goal",
                        kind = EventKind.COUNTDOWN,
                        source = Source.MANUAL,
                    ),
                    Event(
                        id = "os-exam",
                        title = "Operating Systems Final",
                        start = LocalDateTime.of(today.plusDays(5), LocalTime.of(9, 0)),
                        end = LocalDateTime.of(today.plusDays(5), LocalTime.of(11, 0)),
                        allDay = false,
                        kind = EventKind.EXAM,
                        source = Source.MANUAL,
                    ),
                ),
        )
    }

    private fun renderRemoteViews(
        rv: RemoteViews,
        widthDp: Int,
        heightDp: Int,
        shotPath: String? = null,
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
        if (shotPath != null) {
            val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            host.draw(canvas)
            File(shotPath).outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bmp.recycle()
        }
        return view
    }

    @Test
    fun twoWidgetInstancesPinDifferentMilestonesIndependently() {
        val snap = sampleSnapshot()
        val settings = Settings(themeScopeWidgets = false)
        CountdownWidgetPrefs.setEventId(ctx, 101, "cet6")
        CountdownWidgetPrefs.setEventId(ctx, 102, "kaoyan")

        val rv1 =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
                selectedEventId = CountdownWidgetPrefs.getEventId(ctx, 101),
            )
        val rv2 =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(156, 156),
                selectedEventId = CountdownWidgetPrefs.getEventId(ctx, 102),
            )

        val view1 = renderRemoteViews(rv1, 320, 180, "/tmp/android_countdown_widget_wide.png")
        val view2 = renderRemoteViews(rv2, 156, 156, "/tmp/android_countdown_widget_compact.png")

        assertEquals("CET-6", view1.findViewById<TextView>(R.id.countdown_title).text.toString())
        assertEquals(View.GONE, view1.findViewById<View>(R.id.countdown_fallback_hint).visibility)
        assertEquals("Graduate Entrance Exam", view2.findViewById<TextView>(R.id.countdown_title).text.toString())
        assertEquals(View.GONE, view2.findViewById<View>(R.id.countdown_fallback_hint).visibility)

        CountdownWidgetPrefs.deleteAll(ctx, intArrayOf(101, 102))
        assertEquals(null, CountdownWidgetPrefs.getEventId(ctx, 101))
    }

    @Test
    fun deletedPinnedMilestoneFallsBackToNextUpcomingWithReselectHint() {
        val snap = sampleSnapshot()
        val rv =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = Settings(themeScopeWidgets = false),
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
                selectedEventId = "removed-event-id",
                appWidgetId = 201,
            )
        val view = renderRemoteViews(rv, 320, 180)
        assertEquals("CET-6", view.findViewById<TextView>(R.id.countdown_title).text.toString())
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.countdown_fallback_hint).visibility)

        view.findViewById<View>(R.id.widget_root).performClick()
        val launched = shadowOf(app).nextStartedActivity
        assertEquals(CountdownWidgetConfigActivity::class.java.name, launched.component?.className)
        assertEquals(201, launched.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))
    }

    @Test
    fun twoFallbackWidgetsBindDistinctPerInstanceConfigIntentsWhileNormalAndEmptyOpenHub() {
        val snap = sampleSnapshot()
        val settings = Settings(themeScopeWidgets = false)

        val pi1 = CountdownWidgetProvider.configActivityIntent(ctx, 301)
        val pi2 = CountdownWidgetProvider.configActivityIntent(ctx, 302)
        assertNotEquals(pi1, pi2)
        assertNotEquals(shadowOf(pi1).requestCode, shadowOf(pi2).requestCode)
        assertNotEquals(shadowOf(pi1).savedIntent.data, shadowOf(pi2).savedIntent.data)

        val rv1 =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
                selectedEventId = "deleted-a",
                appWidgetId = 301,
            )
        val rv2 =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(156, 156),
                selectedEventId = "deleted-b",
                appWidgetId = 302,
            )
        val rvActive =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
                selectedEventId = "cet6",
                appWidgetId = 303,
            )
        val rvEmpty =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = Snapshot(),
                st = settings,
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
                selectedEventId = "deleted-empty",
                appWidgetId = 304,
            )

        renderRemoteViews(rv1, 320, 180).findViewById<View>(R.id.widget_root).performClick()
        val intent1 = shadowOf(app).nextStartedActivity
        assertEquals(CountdownWidgetConfigActivity::class.java.name, intent1.component?.className)
        assertEquals(301, intent1.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))

        renderRemoteViews(rv2, 156, 156).findViewById<View>(R.id.widget_root).performClick()
        val intent2 = shadowOf(app).nextStartedActivity
        assertEquals(CountdownWidgetConfigActivity::class.java.name, intent2.component?.className)
        assertEquals(302, intent2.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID))
        assertNotEquals(intent1.data, intent2.data)

        renderRemoteViews(rvActive, 320, 180).findViewById<View>(R.id.widget_root).performClick()
        val activeIntent = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, activeIntent.component?.className)
        assertEquals(DeepLink.Countdowns(openCreate = false), DeepLinks.parse(activeIntent))

        renderRemoteViews(rvEmpty, 320, 180).findViewById<View>(R.id.widget_root).performClick()
        val emptyIntent = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, emptyIntent.component?.className)
        assertEquals(DeepLink.Countdowns(openCreate = true), DeepLinks.parse(emptyIntent))
    }

    @Test
    fun compactModeRendersPassedDaysWithoutDuplicatingPassedLabel() {
        val today = now.toLocalDate()
        val pastEvent =
            Event(
                id = "past-cet4",
                title = "CET-4",
                start = today.minusDays(5).atStartOfDay(),
                end = today.minusDays(5).atTime(LocalTime.of(23, 59)),
                allDay = true,
                category = "Exam",
                kind = EventKind.COUNTDOWN,
                source = Source.MANUAL,
            )
        val snap = Snapshot(events = listOf(pastEvent))
        val rv =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = snap,
                st = Settings(themeScopeWidgets = false),
                now = now,
                size = WidgetKit.sizeClassFor(156, 156),
                selectedEventId = "past-cet4",
                appWidgetId = 401,
            )
        val view = renderRemoteViews(rv, 156, 156, "/tmp/android_countdown_widget_compact_past.png")
        val caption = view.findViewById<TextView>(R.id.countdown_caption).text.toString()
        val days = view.findViewById<TextView>(R.id.countdown_days).text.toString()

        assertEquals(ctx.getString(R.string.widget_countdown_label_passed), caption)
        assertEquals(ctx.getString(R.string.countdowns_days_left, 5), days)
        assertFalse("Compact past days must not duplicate 已过: $days", days.contains("已过"))
    }

    @Test
    fun configActivityNormalizesDeletedInitialEventIdShowsNoticeAndClearsPrefOnSave() =
        runBlocking {
            val today = LocalDate.now()
            val snap =
                Snapshot(
                    events =
                        listOf(
                            Event(
                                id = "upcoming-1",
                                title = "CET-6",
                                start = today.plusDays(14).atStartOfDay(),
                                end = today.plusDays(14).atTime(LocalTime.of(23, 59)),
                                allDay = true,
                                kind = EventKind.COUNTDOWN,
                                source = Source.MANUAL,
                            ),
                        ),
                )
            seedSnapshot(snap)
            val widgetId = shadowOf(AppWidgetManager.getInstance(ctx)).createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
            CountdownWidgetPrefs.setEventId(ctx, widgetId, "deleted-event-id")

            val launchIntent =
                Intent(ctx, CountdownWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            ActivityScenario.launch<CountdownWidgetConfigActivity>(launchIntent).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("countdown_widget_stale_notice").assertIsDisplayed()
                composeRule.onNodeWithText(ctx.getString(R.string.widget_countdown_config_stale_deleted_title)).assertIsDisplayed()
                composeRule.onNodeWithText(ctx.getString(R.string.widget_countdown_config_auto_title)).assertIsSelected()

                val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
                File("/tmp/android_countdown_widget_config_stale.png").outputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }

                composeRule.onNodeWithText(ctx.getString(R.string.save)).performClick()
                composeRule.waitForIdle()
            }

            assertNull("Saving normalized stale config must clear persisted event ID", CountdownWidgetPrefs.getEventId(ctx, widgetId))
            CountdownWidgetPrefs.deleteAll(ctx, intArrayOf(widgetId))
        }

    @Test
    fun configActivityNormalizesCompletedInitialEventIdShowsCompletedNoticeAndClearsPrefOnSave() =
        runBlocking {
            val today = LocalDate.now()
            val snap =
                Snapshot(
                    events =
                        listOf(
                            Event(
                                id = "upcoming-1",
                                title = "CET-6",
                                start = today.plusDays(14).atStartOfDay(),
                                end = today.plusDays(14).atTime(LocalTime.of(23, 59)),
                                allDay = true,
                                kind = EventKind.COUNTDOWN,
                                source = Source.MANUAL,
                            ),
                            Event(
                                id = "completed-1",
                                title = "Past Midterm",
                                start = today.minusDays(3).atStartOfDay(),
                                end = today.minusDays(3).atTime(LocalTime.of(23, 59)),
                                allDay = true,
                                kind = EventKind.COUNTDOWN,
                                source = Source.MANUAL,
                            ),
                        ),
                )
            seedSnapshot(snap)
            val widgetId = shadowOf(AppWidgetManager.getInstance(ctx)).createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
            CountdownWidgetPrefs.setEventId(ctx, widgetId, "completed-1")

            val launchIntent =
                Intent(ctx, CountdownWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            ActivityScenario.launch<CountdownWidgetConfigActivity>(launchIntent).use {
                composeRule.waitForIdle()
                composeRule.onNodeWithTag("countdown_widget_stale_notice").assertIsDisplayed()
                composeRule.onNodeWithText(ctx.getString(R.string.widget_countdown_config_stale_completed_title)).assertIsDisplayed()
                composeRule.onNodeWithText(ctx.getString(R.string.widget_countdown_config_auto_title)).assertIsSelected()

                composeRule.onNodeWithText(ctx.getString(R.string.save)).performClick()
                composeRule.waitForIdle()
            }

            assertNull("Saving normalized completed config must clear persisted event ID", CountdownWidgetPrefs.getEventId(ctx, widgetId))
            CountdownWidgetPrefs.deleteAll(ctx, intArrayOf(widgetId))
        }

    @Test
    fun emptyStateRendersCleanlyAndDeepLinksToCreate() {
        val rv =
            CountdownWidgetProvider.build(
                ctx = ctx,
                snap = Snapshot(),
                st = Settings(themeScopeWidgets = false),
                now = now,
                size = WidgetKit.sizeClassFor(320, 180),
            )
        val view = renderRemoteViews(rv, 320, 180)
        assertEquals(View.GONE, view.findViewById<View>(R.id.countdown_content_group).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.countdown_empty_group).visibility)

        val uri = DeepLinks.countdownsUri(openCreate = true)
        assertEquals(DeepLink.Countdowns(openCreate = true), DeepLinks.parseUri(uri))
        assertEquals(DeepLink.Countdowns(openCreate = false), DeepLinks.parseUri(DeepLinks.countdownsUri()))
        assertEquals(
            DeepLink.Countdowns(openCreate = true),
            DeepLinks.parse(Intent(Intent.ACTION_VIEW, uri)),
        )
    }

    @Test
    fun examWidgetProviderRemainsStrictlyExamOnlyWhileCountdownWidgetTracksMidnightAndEvents() {
        val snap = sampleSnapshot()
        val examState = ExamWidgetProvider.pickState(ctx, snap, Settings(), now)
        assertEquals(listOf("event:os-exam"), examState.upcoming.map { it.key })

        val plan = WidgetKit.planRefresh(prevSnap = Snapshot(), currSnap = snap, prevSettings = Settings(), currSettings = Settings())
        assertTrue(WidgetKit.WidgetTarget.COUNTDOWN in plan.targets)

        val shadowMgr = shadowOf(AppWidgetManager.getInstance(ctx))
        shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
        assertTrue(WidgetKit.WidgetTarget.COUNTDOWN in WidgetKit.activeTimeAwareWidgets(ctx))
        val nextTick = WidgetKit.syncTickAlarm(ctx, snap, Settings(), now = now)
        assertEquals(LocalDate.of(2026, 6, 2).atTime(0, 1), nextTick)
        assertFalse(
            WidgetKit.WidgetTarget.COUNTDOWN in
                WidgetKit.activeTimeAwareWidgets(ctx, excludingProvider = CountdownWidgetProvider::class.java),
        )
    }

    @Test
    fun refreshWidgetAsyncRunsOffMainThreadAndUpdatesPinnedMilestone() =
        runBlocking {
            seedSnapshot(sampleSnapshot())
            val mgr = AppWidgetManager.getInstance(ctx)
            val shadowMgr = shadowOf(mgr)
            val widgetId = shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)
            CountdownWidgetPrefs.setEventId(ctx, widgetId, "cet6")

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                val finishedOnMain = AtomicBoolean(true)
                executor.submit { gate.await(5, TimeUnit.SECONDS) }

                CountdownWidgetProvider.onRefreshWidgetFinishedForTest = {
                    finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                    finished.countDown()
                }

                CountdownWidgetProvider.refreshWidgetAsync(ctx, widgetId)
                assertEquals("refreshWidgetAsync must not execute synchronously on the main thread", 1L, finished.count)

                gate.countDown()
                assertTrue("refreshWidgetAsync must finish", finished.await(5, TimeUnit.SECONDS))
                assertFalse("refreshWidgetAsync must execute off the main thread", finishedOnMain.get())

                val view = shadowMgr.getViewFor(widgetId)
                assertEquals("CET-6", view.findViewById<TextView>(R.id.countdown_title).text.toString())
            } finally {
                executor.shutdownNow()
                CountdownWidgetPrefs.deleteAll(ctx, intArrayOf(widgetId))
            }
        }

    @Test
    fun configActivitySavePersistsEventDispatchesAsyncRefreshAndFinishesImmediately() =
        runBlocking {
            val mgr = AppWidgetManager.getInstance(ctx)
            val shadowMgr = shadowOf(mgr)
            val widgetId = shadowMgr.createWidget(CountdownWidgetProvider::class.java, R.layout.widget_countdown_wide)

            val launchIntent =
                Intent(ctx, CountdownWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            val controller = Robolectric.buildActivity(CountdownWidgetConfigActivity::class.java, launchIntent).setup()
            val activity = controller.get()
            seedSnapshot(sampleSnapshot())

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val gate = CountDownLatch(1)
                val finished = CountDownLatch(1)
                val finishedOnMain = AtomicBoolean(true)
                executor.submit { gate.await(5, TimeUnit.SECONDS) }

                CountdownWidgetProvider.onRefreshWidgetFinishedForTest = {
                    finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                    finished.countDown()
                }

                activity.saveSelection(widgetId, "kaoyan")

                assertEquals("kaoyan", CountdownWidgetPrefs.getEventId(ctx, widgetId))
                assertTrue("Config activity must finish immediately without waiting for widget refresh", activity.isFinishing)
                assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
                assertEquals("Widget refresh must still be queued on background dispatcher", 1L, finished.count)

                gate.countDown()
                assertTrue("Async widget refresh must complete after activity finishes", finished.await(5, TimeUnit.SECONDS))
                assertFalse("Countdown refresh must run off the main thread", finishedOnMain.get())

                val view = shadowMgr.getViewFor(widgetId)
                assertEquals("Graduate Entrance Exam", view.findViewById<TextView>(R.id.countdown_title).text.toString())
            } finally {
                executor.shutdownNow()
                CountdownWidgetPrefs.deleteAll(ctx, intArrayOf(widgetId))
            }
        }

    private suspend fun seedSnapshot(snap: Snapshot) {
        app.settings.update { it.copy(unifiedTasks = true) }
        app.repo.load()
        app.repo.ready.first { it }
        val snapField =
            app.repo.javaClass
                .getDeclaredField("_snapshot")
                .apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val snapFlow = snapField.get(app.repo) as MutableStateFlow<Snapshot>
        snapFlow.value = snap
    }
}
