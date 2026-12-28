package app.goke

import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.goke.core.change.Edits
import app.goke.core.habit.HabitLogic
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
import app.goke.core.model.Snapshot
import app.goke.data.MintDb
import app.goke.data.Repository
import app.goke.data.Settings
import app.goke.notify.ReminderScheduler
import app.goke.ui.screens.WidgetSpec
import app.goke.widget.HabitHeatmapWidgetProvider
import app.goke.widget.TodayHabitsWidgetProvider
import app.goke.widget.TodayHabitsWidgetService
import app.goke.widget.WidgetKit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class HabitReminderAndWidgetTest {
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun habitAndCheckInPersistThroughMintDbAndRepositoryWithoutTouchingTasks() =
        runBlocking {
            val dbName = "habit_repo_test_${System.nanoTime()}.db"
            val db = MintDb(app, dbName)
            try {
                val repo = Repository(db)
                repo.load()
                val initialTaskCount = repo.snapshot.value.tasks.size

                val habit =
                    Habit(
                        id = "hab-db-1",
                        name = "喝水 2000ml",
                        checkInMode = HabitCheckInMode.AUTO_INCREMENT,
                        targetAmount = 2000,
                        incrementAmount = 500,
                        unit = "ml",
                        reminderTimes = listOf(LocalTime.of(9, 0), LocalTime.of(15, 0)),
                        updatedAt = 1000L,
                    )
                repo.commit(Edits.save(repo.snapshot.value, habit, "create habit", 1000L))
                val today = LocalDate.of(2026, 4, 20)
                repo.commit(
                    Edits.quickCheckInHabit(
                        s = repo.snapshot.value,
                        habit = habit,
                        date = today,
                        description = "check in 1",
                        now = 2000L,
                    ),
                )

                // Reload in a fresh Repository instance backed by the same SQLite DB
                val reloaded = Repository(db)
                reloaded.load()
                val snap = reloaded.snapshot.value
                assertEquals(initialTaskCount, snap.tasks.size)
                assertEquals(1, snap.live().habits.size)
                assertEquals(
                    "喝水 2000ml",
                    snap
                        .live()
                        .habits
                        .single()
                        .name,
                )
                assertEquals(1, snap.live().habitCheckIns.size)
                assertEquals(
                    500,
                    snap
                        .live()
                        .habitCheckIns
                        .single()
                        .amount,
                )
                assertEquals(
                    HabitCheckInStatus.PARTIAL,
                    snap
                        .live()
                        .habitCheckIns
                        .single()
                        .status,
                )

                // Cascading delete + undo
                reloaded.commit(Edits.delete(snap, habit, "delete habit", 3000L))
                assertTrue(
                    reloaded.snapshot.value
                        .live()
                        .habits
                        .isEmpty(),
                )
                assertTrue(
                    reloaded.snapshot.value
                        .live()
                        .habitCheckIns
                        .isEmpty(),
                )

                reloaded.undo()
                assertEquals(
                    1,
                    reloaded.snapshot.value
                        .live()
                        .habits.size,
                )
                assertEquals(
                    1,
                    reloaded.snapshot.value
                        .live()
                        .habitCheckIns.size,
                )
            } finally {
                db.close()
                app.deleteDatabase(dbName)
            }
        }

    @Test
    fun reminderSchedulerComputesMultiTimeHabitRemindersAndOmitsCompletedSkippedOrArchived() {
        val today = LocalDate.of(2026, 4, 20)
        val now = LocalDateTime.of(today, LocalTime.of(8, 0))
        val habit =
            Habit(
                id = "hab-rem-1",
                name = "早起背单词",
                scheduleType = HabitScheduleType.DAILY,
                reminderTimes = listOf(LocalTime.of(9, 0), LocalTime.of(21, 30)),
                updatedAt = 1000L,
            )
        val settings = Settings()

        // 1. Multi-time reminders scheduled for today
        val snapOpen = Snapshot(habits = listOf(habit))
        val scheduled =
            ReminderScheduler
                .compute(app, snapOpen, settings, now = now)
                .filter { it.habitId == habit.id && it.habitDate == today }
        assertEquals(2, scheduled.size)
        assertEquals(
            listOf(LocalDateTime.of(today, LocalTime.of(9, 0)), LocalDateTime.of(today, LocalTime.of(21, 30))),
            scheduled.map { it.triggerAt }.sorted(),
        )

        // 2. Editing reminderTimes updates scheduled times
        val editedHabit = habit.copy(reminderTimes = listOf(LocalTime.of(12, 15)))
        val editedReminders =
            ReminderScheduler
                .compute(app, Snapshot(habits = listOf(editedHabit)), settings, now = now)
                .filter { it.habitId == habit.id && it.habitDate == today }
        assertEquals(1, editedReminders.size)
        assertEquals(LocalDateTime.of(today, LocalTime.of(12, 15)), editedReminders.single().triggerAt)

        // 3. Completed today -> omitted for today
        val completedCi = HabitLogic.buildCheckIn(habit, null, today, HabitCheckInStatus.COMPLETED, 1, "", 2000L)
        val afterComplete =
            ReminderScheduler
                .compute(app, Snapshot(habits = listOf(habit), habitCheckIns = listOf(completedCi)), settings, now = now)
                .filter { it.habitId == habit.id && it.habitDate == today }
        assertTrue(afterComplete.isEmpty())

        // 4. Skipped today -> omitted for today
        val skippedCi = HabitLogic.buildCheckIn(habit, null, today, HabitCheckInStatus.SKIPPED, 0, "", 2000L)
        val afterSkip =
            ReminderScheduler
                .compute(app, Snapshot(habits = listOf(habit), habitCheckIns = listOf(skippedCi)), settings, now = now)
                .filter { it.habitId == habit.id && it.habitDate == today }
        assertTrue(afterSkip.isEmpty())

        // 5. Archived -> omitted completely
        val archivedHabit = habit.copy(archived = true)
        val afterArchive =
            ReminderScheduler
                .compute(app, Snapshot(habits = listOf(archivedHabit)), settings, now = now)
                .filter { it.habitId == habit.id }
        assertTrue(afterArchive.isEmpty())
    }

    @Test
    fun habitWidgetsRenderAndPlanRefreshWithoutDuplicatingTasks() {
        val today = LocalDate.of(2026, 4, 20)
        val habit =
            Habit(
                id = "hab-w-1",
                name = "阅读 30 分钟",
                checkInMode = HabitCheckInMode.COMPLETE_ALL,
                colorIndex = 2,
                updatedAt = 1000L,
            )
        val snapBefore = Snapshot(habits = listOf(habit))
        val checkIn = HabitLogic.nextQuickCheckIn(habit, null, today, 2000L)
        val snapAfter = snapBefore.put(checkIn)

        // WidgetSpec exposes both habit widgets
        assertTrue(WidgetSpec.entries.contains(WidgetSpec.HABIT_TODAY))
        assertTrue(WidgetSpec.entries.contains(WidgetSpec.HABIT_HEATMAP))

        // WidgetKit.planRefresh targets both habit widgets on habitCheckIns change
        val plan = WidgetKit.planRefresh(snapBefore, snapAfter, Settings(), Settings())
        assertTrue(WidgetKit.WidgetTarget.HABIT_TODAY in plan.targets)
        assertTrue(WidgetKit.WidgetTarget.HABIT_HEATMAP in plan.targets)
        assertFalse(WidgetKit.WidgetTarget.TODO in plan.targets)

        // TodayHabitsWidgetProvider renders summary & RemoteViews cleanly
        val summary = TodayHabitsWidgetProvider.buildSummary(app, snapAfter, today)
        assertEquals(1, summary.completedCount)
        assertEquals(1, summary.totalCount)
        val todayRv = TodayHabitsWidgetProvider.build(app, widgetId = 1, snap = snapAfter, date = today)
        val host = FrameLayout(app)
        val todayView = todayRv.apply(app, host)
        assertEquals("1/1", todayView.findViewById<TextView>(R.id.widget_progress).text.toString())

        val itemRv = TodayHabitsWidgetService.itemView(app, summary.rows.single(), compact = false)
        val itemView = itemRv.apply(app, host)
        assertEquals("阅读 30 分钟", itemView.findViewById<TextView>(R.id.item_title).text.toString())

        // HabitHeatmapWidgetProvider renders bitmap & RemoteViews cleanly
        val heatmapRv = HabitHeatmapWidgetProvider.build(app, snapAfter, Settings(), date = today)
        val heatmapView = heatmapRv.apply(app, host)
        assertNotNull(heatmapView.findViewById(R.id.widget_heatmap_image))
        assertTrue(heatmapView.findViewById<TextView>(R.id.widget_summary).text.isNotBlank())

        // No tasks were created
        assertTrue(snapAfter.tasks.isEmpty())
    }
}
