package app.goke.widget

import android.appwidget.AppWidgetManager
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
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CountdownWidgetTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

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
            )
        val view = renderRemoteViews(rv, 320, 180)
        assertEquals("CET-6", view.findViewById<TextView>(R.id.countdown_title).text.toString())
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.countdown_fallback_hint).visibility)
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
}
