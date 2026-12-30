package app.goke.widget

import android.appwidget.AppWidgetManager
import android.os.Bundle
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Habit
import app.goke.core.model.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class RepoWidgetProviderTest {
    private lateinit var app: SmokeTestApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        WidgetKit.onAsyncBroadcastFinishedForTest = null
    }

    @After
    fun tearDown() {
        WidgetKit.coldStartHydrationTimeoutMs = WidgetKit.COLD_START_HYDRATION_TIMEOUT_MS
        WidgetKit.onColdStartHydrationFinishedForTest = null
        WidgetKit.asyncBroadcastDispatcher = Dispatchers.IO
        WidgetKit.onAsyncBroadcastFinishedForTest = null
        readyFlow().value = true
    }

    @Test
    fun allSevenRepoProvidersExtendRepoWidgetProviderAndInheritLifecycleMethods() {
        val providers: List<RepoWidgetProvider<*>> =
            listOf(
                CountdownWidgetProvider(),
                ExamWidgetProvider(),
                NextWidgetProvider(),
                ScheduleWidgetProvider(),
                TodayWidgetProvider(),
                HabitHeatmapWidgetProvider(),
                TodayHabitsWidgetProvider(),
            )
        for (provider in providers) {
            val clazz = provider::class.java
            assertEquals(
                "${clazz.simpleName} must inherit onUpdate from RepoWidgetProvider",
                RepoWidgetProvider::class.java,
                clazz
                    .getMethod(
                        "onUpdate",
                        android.content.Context::class.java,
                        AppWidgetManager::class.java,
                        IntArray::class.java,
                    ).declaringClass,
            )
            assertEquals(
                "${clazz.simpleName} must inherit onAppWidgetOptionsChanged from RepoWidgetProvider",
                RepoWidgetProvider::class.java,
                clazz
                    .getMethod(
                        "onAppWidgetOptionsChanged",
                        android.content.Context::class.java,
                        AppWidgetManager::class.java,
                        Int::class.javaPrimitiveType,
                        Bundle::class.java,
                    ).declaringClass,
            )
            assertEquals(
                "${clazz.simpleName} must inherit onDisabled from RepoWidgetProvider",
                RepoWidgetProvider::class.java,
                clazz
                    .getMethod(
                        "onDisabled",
                        android.content.Context::class.java,
                    ).declaringClass,
            )
        }
    }

    @Test
    fun habitProvidersResizeAsyncViaRepoWidgetProviderAndWaitForColdStartHydration() =
        runBlocking {
            val habit = Habit(id = "hab-resize-1", name = "早起拉伸")
            seedSnapshot(Snapshot(habits = listOf(habit)))
            readyFlow().value = true

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val initDone = CountDownLatch(2)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> initDone.countDown() }
            val heatmapId = shadowMgr.createWidget(HabitHeatmapWidgetProvider::class.java, R.layout.widget_habit_heatmap)
            val todayHabitsId = shadowMgr.createWidget(TodayHabitsWidgetProvider::class.java, R.layout.widget_habit_today)
            assertTrue("Initial createWidget broadcasts must complete", initDone.await(5, TimeUnit.SECONDS))
            WidgetKit.onAsyncBroadcastFinishedForTest = null

            val executor = Executors.newSingleThreadExecutor()
            WidgetKit.asyncBroadcastDispatcher = executor.asCoroutineDispatcher()
            try {
                val cases: List<Pair<RepoWidgetProvider<*>, Int>> =
                    listOf(
                        HabitHeatmapWidgetProvider() to heatmapId,
                        TodayHabitsWidgetProvider() to todayHabitsId,
                    )
                for ((provider, widgetId) in cases) {
                    val finished = CountDownLatch(1)
                    val finishedOnMain = AtomicBoolean(true)
                    WidgetKit.onAsyncBroadcastFinishedForTest = { receiver ->
                        if (receiver === provider) {
                            finishedOnMain.set(Looper.getMainLooper().isCurrentThread)
                            finished.countDown()
                        }
                    }

                    readyFlow().value = false
                    val opts =
                        Bundle().apply {
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260)
                            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)
                        }
                    provider.onAppWidgetOptionsChanged(app, mgr, widgetId, opts)

                    assertTrue(
                        "${provider.javaClass.simpleName}.onAppWidgetOptionsChanged must call goAsync()",
                        shadowOf(provider).wentAsync(),
                    )
                    Thread.sleep(60)
                    assertEquals(
                        "${provider.javaClass.simpleName} must wait for repo hydration before finishing",
                        1L,
                        finished.count,
                    )

                    readyFlow().value = true
                    assertTrue(
                        "${provider.javaClass.simpleName} async resize must complete after repo ready",
                        finished.await(5, TimeUnit.SECONDS),
                    )
                    assertFalse(
                        "${provider.javaClass.simpleName} async resize must execute off main thread",
                        finishedOnMain.get(),
                    )
                    assertNotNull(shadowMgr.getViewFor(widgetId))
                }
            } finally {
                executor.shutdownNow()
            }

            val todayHabitsView = shadowMgr.getViewFor(todayHabitsId)
            assertEquals("0/1", todayHabitsView.findViewById<TextView>(R.id.widget_progress)?.text?.toString())
        }

    @Test
    fun countdownWidgetOnDeletedStillRemovesPinnedPrefs() {
        val widgetId = 9001
        CountdownWidgetPrefs.setEventId(app, widgetId, "event-pinned")
        assertEquals("event-pinned", CountdownWidgetPrefs.getEventId(app, widgetId))

        CountdownWidgetProvider().onDeleted(app, intArrayOf(widgetId))
        assertNull(CountdownWidgetPrefs.getEventId(app, widgetId))
    }

    private suspend fun seedSnapshot(snap: Snapshot) {
        app.repo.load()
        val snapField =
            app.repo.javaClass
                .getDeclaredField("_snapshot")
                .apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val snapFlow = snapField.get(app.repo) as MutableStateFlow<Snapshot>
        snapFlow.value = snap
    }

    private fun readyFlow(): MutableStateFlow<Boolean> {
        val readyField =
            app.repo.javaClass
                .getDeclaredField("_ready")
                .apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        return readyField.get(app.repo) as MutableStateFlow<Boolean>
    }
}
