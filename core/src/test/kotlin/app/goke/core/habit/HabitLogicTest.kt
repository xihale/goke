package app.goke.core.habit

import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.change.undo
import app.goke.core.export.ExportBundle
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
import app.goke.core.model.Record
import app.goke.core.model.Snapshot
import app.goke.core.sync.SnapshotMerger
import app.goke.core.util.IdGenerator
import app.goke.core.util.MintJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

class HabitLogicTest {
    private fun seqIds(prefix: String = "id"): IdGenerator {
        var n = 0
        return IdGenerator { "$prefix-${++n}" }
    }

    @Test
    fun `streaks preserve planned skipped days and reset on unachieved or missed days`() {
        val today = LocalDate.of(2026, 10, 10)
        val habit =
            Habit(
                id = "h1",
                name = "Vocabulary",
                checkInMode = HabitCheckInMode.COMPLETE_ALL,
                scheduleType = HabitScheduleType.DAILY,
            )
        val checkIns =
            listOf(
                HabitCheckIn("c1", "h1", today.minusDays(4), HabitCheckInStatus.COMPLETED, 1, updatedAt = 100),
                HabitCheckIn("c2", "h1", today.minusDays(3), HabitCheckInStatus.COMPLETED, 1, updatedAt = 101),
                HabitCheckIn("c3", "h1", today.minusDays(2), HabitCheckInStatus.SKIPPED, 0, updatedAt = 102),
                HabitCheckIn("c4", "h1", today.minusDays(1), HabitCheckInStatus.COMPLETED, 1, updatedAt = 103),
                HabitCheckIn("c5", "h1", today, HabitCheckInStatus.COMPLETED, 1, updatedAt = 104),
            )

        assertEquals(4, HabitLogic.currentStreak(habit, checkIns, today))
        assertEquals(4, HabitLogic.longestStreak(habit, checkIns, today))

        // Marking today explicitly UNACHIEVED resets current streak to 0 while longest remains 3 (days -4, -3, -1).
        val withUnachieved =
            checkIns.dropLast(1) +
                HabitCheckIn("c5", "h1", today, HabitCheckInStatus.UNACHIEVED, 0, updatedAt = 200)
        assertEquals(0, HabitLogic.currentStreak(habit, withUnachieved, today))
        assertEquals(3, HabitLogic.longestStreak(habit, withUnachieved, today))
    }

    @Test
    fun `weekday schedule skips unscheduled days without breaking streak`() {
        // 2026-10-05 Mon, 10-07 Wed, 10-09 Fri
        val mon = LocalDate.of(2026, 10, 5)
        val wed = LocalDate.of(2026, 10, 7)
        val fri = LocalDate.of(2026, 10, 9)
        val sat = LocalDate.of(2026, 10, 10)
        val habit =
            Habit(
                id = "h-mwf",
                name = "Gym",
                scheduleType = HabitScheduleType.WEEKDAYS,
                weekdays = setOf(1, 3, 5),
            )
        val checkIns =
            listOf(
                HabitCheckIn("c1", "h-mwf", mon, HabitCheckInStatus.COMPLETED, 1),
                HabitCheckIn("c2", "h-mwf", wed, HabitCheckInStatus.COMPLETED, 1),
                HabitCheckIn("c3", "h-mwf", fri, HabitCheckInStatus.COMPLETED, 1),
            )
        assertFalse(HabitLogic.isScheduledOn(habit, sat))
        assertEquals(3, HabitLogic.currentStreak(habit, checkIns, sat))
        assertEquals(1.0f, HabitLogic.completionRate(habit, checkIns, mon, sat), 0.001f)
    }

    @Test
    fun `auto increment and manual quantitative threshold attainment`() {
        val today = LocalDate.of(2026, 10, 10)
        val ids = seqIds("auto")
        val vocabHabit =
            Habit(
                id = "h-vocab",
                name = "English Words",
                checkInMode = HabitCheckInMode.AUTO_INCREMENT,
                targetAmount = 20,
                incrementAmount = 10,
                unit = "words",
            )

        var snap = Snapshot(habits = listOf(vocabHabit))
        val cs1 = Edits.quickCheckInHabit(snap, vocabHabit, today, "step1", now = 1000L, ids = ids)
        snap = snap.apply(cs1, 1000L)
        val ci1 = snap.habitCheckIns.single()
        assertEquals(HabitCheckInStatus.PARTIAL, ci1.status)
        assertEquals(10, ci1.amount)
        assertFalse(HabitLogic.isAchieved(vocabHabit, ci1))
        assertEquals(0.5f, HabitLogic.progressRatio(vocabHabit, ci1), 0.001f)

        val cs2 = Edits.quickCheckInHabit(snap, vocabHabit, today, "step2", now = 2000L, ids = ids)
        snap = snap.apply(cs2, 2000L)
        val ci2 = snap.habitCheckIns.single()
        assertEquals(ci1.id, ci2.id)
        assertEquals(HabitCheckInStatus.COMPLETED, ci2.status)
        assertEquals(20, ci2.amount)
        assertTrue(HabitLogic.isAchieved(vocabHabit, ci2))

        // Retroactive edit for yesterday with manual amount and note
        val yesterday = today.minusDays(1)
        val cs3 =
            Edits.saveHabitCheckIn(
                s = snap,
                habit = vocabHabit,
                date = yesterday,
                status = HabitCheckInStatus.COMPLETED,
                amount = 25,
                note = "Reviewed unit 4",
                description = "retro",
                now = 3000L,
                ids = ids,
            )
        snap = snap.apply(cs3, 3000L)
        assertEquals(2, snap.habitCheckIns.size)
        assertEquals(2, HabitLogic.currentStreak(vocabHabit, snap.habitCheckIns, today))
        val stats = HabitLogic.stats(vocabHabit, snap.habitCheckIns, today)
        assertEquals(45, stats.totalAmount)
        assertEquals(2, stats.totalCompletedDays)
    }

    @Test
    fun `monthly table and 365-day yearly heatmap compute deterministically`() {
        val today = LocalDate.of(2026, 10, 15)
        val habit =
            Habit(
                id = "h-read",
                name = "Reading",
                checkInMode = HabitCheckInMode.MANUAL,
                targetAmount = 20,
                unit = "pages",
                startDate = LocalDate.of(2026, 10, 1),
            )
        val checkIns =
            listOf(
                HabitCheckIn("c1", "h-read", LocalDate.of(2026, 10, 1), HabitCheckInStatus.COMPLETED, 20),
                HabitCheckIn("c2", "h-read", LocalDate.of(2026, 10, 2), HabitCheckInStatus.PARTIAL, 10),
                HabitCheckIn("c3", "h-read", LocalDate.of(2026, 10, 3), HabitCheckInStatus.SKIPPED, 0),
                HabitCheckIn("c4", "h-read", LocalDate.of(2026, 10, 4), HabitCheckInStatus.COMPLETED, 45),
            )

        val table = HabitLogic.monthlyTable(habit, checkIns, YearMonth.of(2026, 10), today)
        assertEquals(31, table.days.size)
        assertEquals(2, table.completedDays)
        assertEquals(1, table.partialDays)
        assertEquals(1, table.skippedDays)
        assertEquals(75, table.totalAmount)
        // Days 1..15 = 15 days minus 1 skipped = 14 scheduled
        assertEquals(14, table.scheduledDays)

        val heatmap = HabitLogic.yearlyHeatmap(habit, checkIns, today)
        assertEquals(365, heatmap.days.size)
        assertEquals(today.minusDays(364), heatmap.startDate)
        assertEquals(today, heatmap.endDate)
        assertEquals(3, heatmap.activeDays)
        assertEquals(2, heatmap.totalCompleted)

        val byDate = heatmap.days.associateBy { it.date }
        assertEquals(3, byDate.getValue(LocalDate.of(2026, 10, 1)).intensityLevel)
        assertEquals(1, byDate.getValue(LocalDate.of(2026, 10, 2)).intensityLevel)
        assertEquals(0, byDate.getValue(LocalDate.of(2026, 10, 3)).intensityLevel)
        assertTrue(byDate.getValue(LocalDate.of(2026, 10, 3)).skipped)
        assertEquals(4, byDate.getValue(LocalDate.of(2026, 10, 4)).intensityLevel)

        val aggregate = HabitLogic.aggregateHeatmap(listOf(habit), checkIns, today)
        assertEquals(365, aggregate.days.size)
        assertEquals(3, aggregate.activeDays)
    }

    @Test
    fun `habit and check-in round-trip through MintJson, ExportBundle, SnapshotMerger, and cascading delete undo`() {
        val ids = seqIds("rt")
        val habit =
            Habit(
                id = "h-rt",
                name = "Morning Study",
                note = "30m focus",
                colorIndex = 2,
                checkInMode = HabitCheckInMode.AUTO_INCREMENT,
                targetAmount = 30,
                incrementAmount = 15,
                unit = "min",
                scheduleType = HabitScheduleType.WEEKLY_COUNT,
                weeklyTargetDays = 5,
                reminderTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 30)),
                startDate = LocalDate.of(2026, 9, 1),
                updatedAt = 1000L,
            )
        val checkIn =
            HabitCheckIn(
                id = "ci-rt",
                habitId = "h-rt",
                date = LocalDate.of(2026, 10, 1),
                status = HabitCheckInStatus.COMPLETED,
                amount = 30,
                note = "Done early",
                updatedAt = 1100L,
            )

        // Polymorphic Record round-trip via MintJson
        val encodedHabit = MintJson.encodeToString(Record.serializer(), habit)
        val decodedHabit = MintJson.decodeFromString(Record.serializer(), encodedHabit)
        assertEquals(habit, decodedHabit)

        val encodedCi = MintJson.encodeToString(Record.serializer(), checkIn)
        val decodedCi = MintJson.decodeFromString(Record.serializer(), encodedCi)
        assertEquals(checkIn, decodedCi)

        // ExportBundle round-trip
        val snap = Snapshot(habits = listOf(habit), habitCheckIns = listOf(checkIn))
        val json = ExportBundle(exportedAt = 5000L, snapshot = snap).toJson()
        val restored = ExportBundle.fromJson(json)
        assertEquals(snap, restored.snapshot)

        // SnapshotMerger LWW merge
        val updatedRemoteCi = checkIn.copy(amount = 45, updatedAt = 2000L)
        val remoteSnap = Snapshot(habits = listOf(habit), habitCheckIns = listOf(updatedRemoteCi))
        val merged = SnapshotMerger.merge(local = snap, remote = remoteSnap)
        assertEquals(
            45,
            merged.mergedSnapshot.habitCheckIns
                .single()
                .amount,
        )
        assertEquals(1, merged.pulledCount)

        // Cascading soft-delete + undo in a single ChangeSet
        val delCs = Edits.delete(snap, habit, "delete habit", now = 3000L, ids = ids)
        assertEquals(2, delCs.changes.size)
        val afterDelete = snap.apply(delCs, 3000L)
        assertTrue(afterDelete.live().habits.isEmpty())
        assertTrue(afterDelete.live().habitCheckIns.isEmpty())
        assertNotNull(afterDelete.habits.single().deletedAt)
        assertNotNull(afterDelete.habitCheckIns.single().deletedAt)

        val afterUndo = afterDelete.undo(delCs, 4000L)
        assertEquals(1, afterUndo.live().habits.size)
        assertEquals(1, afterUndo.live().habitCheckIns.size)
        assertNull(afterUndo.habits.single().deletedAt)
        assertNull(afterUndo.habitCheckIns.single().deletedAt)
    }

    @Test
    fun `checkInMapsByHabit deduplicates by updatedAt and ignores soft-deleted rows`() {
        val d1 = LocalDate.of(2026, 10, 1)
        val d2 = LocalDate.of(2026, 10, 2)
        val checkIns =
            listOf(
                // Older entry for (h1, d1)
                HabitCheckIn("c1-old", "h1", d1, HabitCheckInStatus.PARTIAL, 5, updatedAt = 100L),
                // Newer entry for (h1, d1) should win
                HabitCheckIn("c1-new", "h1", d1, HabitCheckInStatus.COMPLETED, 20, updatedAt = 200L),
                // Stale entry arriving later should NOT overwrite newer updatedAt
                HabitCheckIn("c1-stale", "h1", d1, HabitCheckInStatus.UNACHIEVED, 0, updatedAt = 150L),
                // Equal updatedAt later in list should win (matches checkInMapFor >= semantics)
                HabitCheckIn("c1-tie", "h1", d1, HabitCheckInStatus.COMPLETED, 25, updatedAt = 200L),
                // Soft-deleted entry should be ignored even with higher updatedAt
                HabitCheckIn("c1-del", "h1", d1, HabitCheckInStatus.UNACHIEVED, 0, updatedAt = 999L, deletedAt = 1000L),
                HabitCheckIn("c2-del", "h1", d2, HabitCheckInStatus.COMPLETED, 20, updatedAt = 300L, deletedAt = 400L),
                // Separate habit entry
                HabitCheckIn("c3-h2", "h2", d2, HabitCheckInStatus.SKIPPED, 0, updatedAt = 500L),
            )

        val maps = HabitLogic.checkInMapsByHabit(checkIns)
        assertEquals(setOf("h1", "h2"), maps.keys)
        assertEquals(HabitLogic.checkInMapFor("h1", checkIns), maps["h1"])
        assertEquals(HabitLogic.checkInMapFor("h2", checkIns), maps["h2"])
        assertEquals("c1-tie", maps.getValue("h1").getValue(d1).id)
        assertEquals(25, maps.getValue("h1").getValue(d1).amount)
        assertFalse(maps.getValue("h1").containsKey(d2))
        assertEquals("c3-h2", maps.getValue("h2").getValue(d2).id)
    }

    @Test
    fun `map overloads match list overloads across streak, completionRate, stats, monthlyTable, and yearlyHeatmap`() {
        val today = LocalDate.of(2026, 10, 15)
        val dailyHabit =
            Habit(
                id = "h-daily",
                name = "Read",
                checkInMode = HabitCheckInMode.MANUAL,
                targetAmount = 20,
                startDate = LocalDate.of(2026, 10, 1),
            )
        val weeklyHabit =
            Habit(
                id = "h-weekly",
                name = "Run",
                scheduleType = HabitScheduleType.WEEKLY_COUNT,
                weeklyTargetDays = 3,
                startDate = LocalDate.of(2026, 10, 1),
            )
        val checkIns =
            listOf(
                HabitCheckIn("d1-old", "h-daily", LocalDate.of(2026, 10, 10), HabitCheckInStatus.PARTIAL, 5, updatedAt = 10L),
                HabitCheckIn("d1-new", "h-daily", LocalDate.of(2026, 10, 10), HabitCheckInStatus.COMPLETED, 20, updatedAt = 20L),
                HabitCheckIn("d2", "h-daily", LocalDate.of(2026, 10, 11), HabitCheckInStatus.SKIPPED, 0, updatedAt = 30L),
                HabitCheckIn("d3", "h-daily", LocalDate.of(2026, 10, 12), HabitCheckInStatus.COMPLETED, 40, updatedAt = 40L),
                HabitCheckIn("d4", "h-daily", LocalDate.of(2026, 10, 13), HabitCheckInStatus.COMPLETED, 20, updatedAt = 50L),
                HabitCheckIn("d5", "h-daily", LocalDate.of(2026, 10, 14), HabitCheckInStatus.COMPLETED, 20, updatedAt = 60L),
                HabitCheckIn("d6", "h-daily", LocalDate.of(2026, 10, 15), HabitCheckInStatus.PARTIAL, 10, updatedAt = 70L),
                // Future and soft-deleted rows to test filtering parity
                HabitCheckIn("d7-future", "h-daily", LocalDate.of(2026, 10, 20), HabitCheckInStatus.COMPLETED, 20, updatedAt = 80L),
                HabitCheckIn("d8-del", "h-daily", LocalDate.of(2026, 10, 14), HabitCheckInStatus.UNACHIEVED, 0, updatedAt = 90L, deletedAt = 95L),
                // Weekly count habit check-ins
                HabitCheckIn("w1", "h-weekly", LocalDate.of(2026, 10, 5), HabitCheckInStatus.COMPLETED, 1, updatedAt = 10L),
                HabitCheckIn("w2", "h-weekly", LocalDate.of(2026, 10, 7), HabitCheckInStatus.COMPLETED, 1, updatedAt = 20L),
                HabitCheckIn("w3", "h-weekly", LocalDate.of(2026, 10, 9), HabitCheckInStatus.COMPLETED, 1, updatedAt = 30L),
                HabitCheckIn("w4", "h-weekly", LocalDate.of(2026, 10, 13), HabitCheckInStatus.COMPLETED, 1, updatedAt = 40L),
            )

        val maps = HabitLogic.checkInMapsByHabit(checkIns)
        for (habit in listOf(dailyHabit, weeklyHabit)) {
            val map = maps[habit.id].orEmpty()
            assertEquals(
                HabitLogic.currentStreak(habit, checkIns, today),
                HabitLogic.currentStreak(habit, map, today),
            )
            assertEquals(
                HabitLogic.longestStreak(habit, checkIns, today),
                HabitLogic.longestStreak(habit, map, today),
            )
            assertEquals(
                HabitLogic.completionRate(habit, checkIns, LocalDate.of(2026, 10, 1), today),
                HabitLogic.completionRate(habit, map, LocalDate.of(2026, 10, 1), today),
                0.0001f,
            )
            assertEquals(
                0f,
                HabitLogic.completionRate(habit, map, today.plusDays(1), today),
                0.0001f,
            )
            assertEquals(
                HabitLogic.stats(habit, checkIns, today),
                HabitLogic.stats(habit, map, today),
            )
            assertEquals(
                HabitLogic.monthlyTable(habit, checkIns, YearMonth.of(2026, 10), today),
                HabitLogic.monthlyTable(habit, map, YearMonth.of(2026, 10), today),
            )
            assertEquals(
                HabitLogic.yearlyHeatmap(habit, checkIns, today, days = 90),
                HabitLogic.yearlyHeatmap(habit, map, today, days = 90),
            )
        }
    }
}
