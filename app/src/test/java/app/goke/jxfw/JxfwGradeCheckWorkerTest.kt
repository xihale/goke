package app.goke.jxfw

import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.sync.PeriodicSync
import app.goke.widget.ExamWidgetProvider
import app.goke.widget.WidgetKit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = SmokeTestApp::class)
class JxfwGradeCheckWorkerTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()
    private val workManager get() = WorkManager.getInstance(app)

    @Test
    fun followEnabledSchedules24HourWorkWith4HourFlexAndBatteryConstraint() {
        JxfwGradeCheckWorker.follow(app, enabled = true)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertEquals(1, infos.size)
        val work = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertTrue(work.constraints.requiresBatteryNotLow())
        val periodicity = work.periodicityInfo
        assertNotNull(periodicity)
        assertEquals(TimeUnit.HOURS.toMillis(24), periodicity!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), periodicity.flexIntervalMillis)
    }

    @Test
    fun followMigratesLegacyKeepWorkInPlaceViaUpdate() {
        val legacyConstraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        val legacyRequest =
            PeriodicWorkRequestBuilder<JxfwGradeCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(legacyConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(JxfwGradeCheckWorker.WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, legacyRequest)
            .result
            .get()

        val before = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get().single()
        assertEquals(NetworkType.CONNECTED, before.constraints.requiredNetworkType)
        assertFalse(before.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(24), before.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(24), before.periodicityInfo!!.flexIntervalMillis)

        JxfwGradeCheckWorker.follow(app, enabled = true)

        val afterInfos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertEquals(1, afterInfos.size)
        val after = afterInfos.single()
        assertEquals(before.id, after.id)
        assertEquals(WorkInfo.State.ENQUEUED, after.state)
        assertEquals(NetworkType.CONNECTED, after.constraints.requiredNetworkType)
        assertTrue(after.constraints.requiresBatteryNotLow())
        assertEquals(TimeUnit.HOURS.toMillis(24), after.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), after.periodicityInfo!!.flexIntervalMillis)
    }

    @Test
    fun followDisabledCancelsUniqueWork() {
        JxfwGradeCheckWorker.follow(app, enabled = true)
        assertEquals(
            WorkInfo.State.ENQUEUED,
            workManager
                .getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME)
                .get()
                .single()
                .state,
        )

        JxfwGradeCheckWorker.follow(app, enabled = false)

        val infos = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get()
        assertTrue(infos.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun doWorkRefreshesExamWidgetAndHidesAutoDeferredExamWhenGradesUpdate(): Unit =
        runBlocking {
            app.repo.load()
            val today = LocalDate.now()
            val pastExam =
                Event(
                    id = "e-past",
                    title = "期末考试：数据结构",
                    start = today.minusDays(10).atTime(9, 0),
                    end = today.minusDays(10).atTime(11, 0),
                    kind = EventKind.EXAM,
                    source = Source.IMPORT,
                )
            val upcomingDeferredExam =
                Event(
                    id = "e-upcoming-1",
                    title = "期末考试：高等数学",
                    start = today.plusDays(3).atTime(9, 0),
                    end = today.plusDays(3).atTime(11, 0),
                    kind = EventKind.EXAM,
                    source = Source.IMPORT,
                )
            val upcomingNextExam =
                Event(
                    id = "e-upcoming-2",
                    title = "期末考试：大学物理",
                    start = today.plusDays(5).atTime(14, 0),
                    end = today.plusDays(5).atTime(16, 0),
                    kind = EventKind.EXAM,
                    source = Source.IMPORT,
                )
            val snap = Snapshot(events = listOf(pastExam, upcomingDeferredExam, upcomingNextExam))
            val snapField =
                app.repo.javaClass
                    .getDeclaredField("_snapshot")
                    .apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (snapField.get(app.repo) as MutableStateFlow<Snapshot>).value = snap

            val mgr = AppWidgetManager.getInstance(app)
            val shadowMgr = shadowOf(mgr)
            val onUpdateDone = CountDownLatch(1)
            WidgetKit.onAsyncBroadcastFinishedForTest = { _ -> onUpdateDone.countDown() }
            val widgetId =
                try {
                    shadowMgr.createWidget(ExamWidgetProvider::class.java, R.layout.widget_exam_wide).also {
                        assertTrue(
                            "ExamWidgetProvider async onUpdate did not finish in time",
                            onUpdateDone.await(5, TimeUnit.SECONDS),
                        )
                    }
                } finally {
                    WidgetKit.onAsyncBroadcastFinishedForTest = null
                }
            mgr.updateAppWidget(
                widgetId,
                ExamWidgetProvider.build(app, snap, Settings(), size = WidgetKit.sizeClassFor(320, 180)),
            )
            assertEquals(
                "高等数学",
                shadowMgr
                    .getViewFor(widgetId)
                    .findViewById<TextView>(R.id.exam_title)
                    ?.text
                    ?.toString(),
            )

            val term =
                if (today.monthValue in 2..7) {
                    "${today.year - 1}02"
                } else if (today.monthValue == 1) {
                    "${today.year - 1}01"
                } else {
                    "${today.year}01"
                }
            val updatedGrades =
                listOf(
                    JxfwGrade(term = term, name = "高等数学", status = "缓考"),
                )

            val original = app.jxfw
            val stateFlow = MutableStateFlow(JxfwState(username = "student", autoGradeCheck = true))
            val gradesFlow = MutableStateFlow(JxfwGradesState(grades = emptyList(), fetchedAt = null))
            val fake =
                object : JxfwAdapter by original {
                    override val isSupported: Boolean = true
                    override val state: StateFlow<JxfwState> = stateFlow
                    override val gradesState: StateFlow<JxfwGradesState> = gradesFlow

                    override fun hydrate() = Unit

                    override fun hydrateGrades() = Unit

                    override suspend fun refreshGrades(
                        termCode: String,
                        includeBreakdowns: Boolean,
                        includePlan: Boolean,
                    ): Result<List<JxfwGrade>> {
                        gradesFlow.value = JxfwGradesState(grades = updatedGrades, fetchedAt = System.currentTimeMillis())
                        return Result.success(updatedGrades)
                    }
                }
            app.setJxfwForTest(fake)
            try {
                val worker = TestListenableWorkerBuilder<JxfwGradeCheckWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), worker.doWork())

                val refreshedView = shadowMgr.getViewFor(widgetId)
                assertEquals(
                    "Refreshed ExamWidgetProvider must hide the newly auto-deferred exam",
                    "大学物理",
                    refreshedView.findViewById<TextView>(R.id.exam_title)?.text?.toString(),
                )
            } finally {
                app.setJxfwForTest(null)
            }
        }

    @Test
    fun doWorkCallsRefreshGradesWithoutBreakdownsOrPlan() =
        runBlocking {
            app.repo.ready.first { it }
            val examEnd = LocalDateTime.now().minusDays(10)
            app.repo.commit(
                ChangeSet(
                    id = "seed-pending-exam",
                    changes =
                        listOf(
                            Change.Add(
                                Event(
                                    id = "jxfw-exam/202601/pending_1",
                                    title = "高等数学",
                                    start = examEnd.minusHours(2),
                                    end = examEnd,
                                    kind = EventKind.EXAM,
                                ),
                            ),
                        ),
                ),
            )

            val calls = mutableListOf<Triple<String, Boolean, Boolean>>()
            val original = app.jxfw
            val fake =
                object : JxfwAdapter by original {
                    override val isSupported: Boolean = true
                    override val state: StateFlow<JxfwState> =
                        MutableStateFlow(JxfwState(username = "student", autoGradeCheck = true))
                    override val gradesState: StateFlow<JxfwGradesState> =
                        MutableStateFlow(JxfwGradesState())

                    override fun hydrate() {}

                    override fun hydrateGrades() {}

                    override suspend fun refreshGrades(
                        termCode: String,
                        includeBreakdowns: Boolean,
                        includePlan: Boolean,
                    ): Result<List<JxfwGrade>> {
                        calls += Triple(termCode, includeBreakdowns, includePlan)
                        return Result.success(emptyList())
                    }
                }
            app.setJxfwForTest(fake)
            try {
                val worker = TestListenableWorkerBuilder<JxfwGradeCheckWorker>(app).build()
                assertEquals(ListenableWorker.Result.success(), worker.doWork())
            } finally {
                app.setJxfwForTest(null)
            }

            assertEquals(listOf(Triple("", false, false)), calls)
        }

    @Test
    fun followSkipsIdempotentCallsAndReactsToTransitions() {
        val sp = app.getSharedPreferences(PeriodicSync.GUARD_PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(JxfwGradeCheckWorker.KEY_GUARD_ENABLED).commit()

        assertTrue(JxfwGradeCheckWorker.follow(app, enabled = false))
        assertFalse(sp.getBoolean(JxfwGradeCheckWorker.KEY_GUARD_ENABLED, true))
        assertFalse(JxfwGradeCheckWorker.follow(app, enabled = false))

        assertTrue(JxfwGradeCheckWorker.follow(app, enabled = true))
        assertTrue(sp.getBoolean(JxfwGradeCheckWorker.KEY_GUARD_ENABLED, false))

        val probeReq =
            PeriodicWorkRequestBuilder<JxfwGradeCheckWorker>(6, TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        workManager
            .enqueueUniquePeriodicWork(JxfwGradeCheckWorker.WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, probeReq)
            .result
            .get()
        assertFalse(JxfwGradeCheckWorker.follow(app, enabled = true))
        val afterIdempotent = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get().single()
        assertEquals(TimeUnit.HOURS.toMillis(6), afterIdempotent.periodicityInfo!!.repeatIntervalMillis)

        assertTrue(JxfwGradeCheckWorker.follow(app, enabled = false))
        assertTrue(workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get().all { it.state == WorkInfo.State.CANCELLED })
        assertFalse(JxfwGradeCheckWorker.follow(app, enabled = false))

        assertTrue(JxfwGradeCheckWorker.follow(app, enabled = true))
        val reenabled = workManager.getWorkInfosForUniqueWork(JxfwGradeCheckWorker.WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, reenabled.state)
        assertEquals(TimeUnit.HOURS.toMillis(24), reenabled.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(TimeUnit.HOURS.toMillis(4), reenabled.periodicityInfo!!.flexIntervalMillis)
    }
}
