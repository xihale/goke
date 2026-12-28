package app.goke.core.sync

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.FocusSession
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate

/**
 * Deterministic LWW merge result between a local snapshot (+ pending purge tombstones)
 * and a remote WebDAV snapshot.
 */
data class MergeResult(
    val mergedSnapshot: Snapshot,
    val toApplyLocally: List<Record>,
    val pulledCount: Int,
    val pushedCount: Int,
    val conflictCount: Int,
    val remoteNeedsUpdate: Boolean,
    val discardPristineLocal: Boolean = false,
)

/**
 * Per-record Last-Write-Wins (LWW) merger with soft-delete (`deletedAt`) and `purged` tombstone support.
 * Semantics match iOS `SnapshotMerger.swift` 1:1.
 */
object SnapshotMerger {
    fun merge(
        local: Snapshot,
        remote: Snapshot?,
        localPurged: List<Record> = emptyList(),
    ): MergeResult {
        if (remote == null) {
            val combined = combineLocalAndPurged(local, localPurged)
            val merged = buildSnapshot(combined.values)
            return MergeResult(
                mergedSnapshot = merged,
                toApplyLocally = emptyList(),
                pulledCount = 0,
                pushedCount = combined.size,
                conflictCount = 0,
                remoteNeedsUpdate = true,
            )
        }

        val remoteRecords = remote.allRecords()
        val pristineLocal = isPristineDefaultLocal(local, localPurged) && remote.semesters.any { it.deletedAt == null }
        if (pristineLocal) {
            return MergeResult(
                mergedSnapshot = remote,
                toApplyLocally = remoteRecords,
                pulledCount = remoteRecords.size,
                pushedCount = 0,
                conflictCount = 0,
                remoteNeedsUpdate = false,
                discardPristineLocal = true,
            )
        }

        val localMap = combineLocalAndPurged(local, localPurged)
        val remoteMap = LinkedHashMap<String, Record>(remoteRecords.size)
        for (r in remoteRecords) {
            val prev = remoteMap[r.id]
            remoteMap[r.id] = if (prev == null) r else pickWinner(prev, r)
        }

        val allIds = LinkedHashSet<String>(localMap.size + remoteMap.size)
        allIds.addAll(localMap.keys)
        allIds.addAll(remoteMap.keys)

        val mergedRecords = ArrayList<Record>(allIds.size)
        val toApplyLocally = ArrayList<Record>()
        var pulled = 0
        var pushed = 0
        var conflicts = 0
        var remoteNeedsUpdate = false

        for (id in allIds) {
            val l = localMap[id]
            val r = remoteMap[id]
            when {
                l != null && r == null -> {
                    mergedRecords.add(l)
                    pushed++
                    remoteNeedsUpdate = true
                }

                l == null && r != null -> {
                    mergedRecords.add(r)
                    toApplyLocally.add(r)
                    pulled++
                }

                l != null && r != null -> {
                    if (l == r) {
                        mergedRecords.add(l)
                    } else {
                        val winner = pickWinner(l, r)
                        mergedRecords.add(winner)
                        conflicts++
                        if (winner === r) {
                            toApplyLocally.add(r)
                            pulled++
                        } else {
                            pushed++
                            remoteNeedsUpdate = true
                        }
                    }
                }
            }
        }

        return MergeResult(
            mergedSnapshot = buildSnapshot(mergedRecords),
            toApplyLocally = toApplyLocally,
            pulledCount = pulled,
            pushedCount = pushed,
            conflictCount = conflicts,
            remoteNeedsUpdate = remoteNeedsUpdate,
        )
    }

    /**
     * Picks the winning record between [local] and [remote]:
     * 1. Strictly newer `updatedAt` wins.
     * 2. On equal `updatedAt`, a tombstone (`deletedAt != null`) beats a live record.
     * 3. Otherwise keep [local].
     */
    internal fun pickWinner(
        local: Record,
        remote: Record,
    ): Record =
        when {
            remote.updatedAt > local.updatedAt -> remote
            local.updatedAt > remote.updatedAt -> local
            remote.deletedAt != null && local.deletedAt == null -> remote
            else -> local
        }

    private fun combineLocalAndPurged(
        local: Snapshot,
        localPurged: List<Record>,
    ): LinkedHashMap<String, Record> {
        val localRecords = local.allRecords()
        val map = LinkedHashMap<String, Record>(localRecords.size + localPurged.size)
        for (r in localRecords) {
            map[r.id] = r
        }
        for (p in localPurged) {
            val existing = map[p.id]
            map[p.id] = if (existing == null) p else pickWinner(existing, p)
        }
        return map
    }

    private fun isPristineDefaultLocal(
        local: Snapshot,
        localPurged: List<Record>,
    ): Boolean =
        localPurged.isEmpty() &&
            local.courses.isEmpty() &&
            local.exceptions.isEmpty() &&
            local.events.isEmpty() &&
            local.tasks.isEmpty() &&
            local.lists.isEmpty() &&
            local.focusSessions.isEmpty() &&
            local.taskTemplates.isEmpty() &&
            local.habits.isEmpty() &&
            local.habitCheckIns.isEmpty() &&
            local.semesters.size <= 1

    private fun buildSnapshot(records: Collection<Record>): Snapshot {
        val semesters = ArrayList<Semester>()
        val courses = ArrayList<Course>()
        val exceptions = ArrayList<CourseException>()
        val events = ArrayList<Event>()
        val tasks = ArrayList<Task>()
        val lists = ArrayList<TaskList>()
        val focusSessions = ArrayList<FocusSession>()
        val taskTemplates = ArrayList<TaskTemplate>()
        val habits = ArrayList<Habit>()
        val habitCheckIns = ArrayList<HabitCheckIn>()
        for (r in records) {
            when (r) {
                is Semester -> semesters.add(r)
                is Course -> courses.add(r)
                is CourseException -> exceptions.add(r)
                is Event -> events.add(r)
                is Task -> tasks.add(r)
                is TaskList -> lists.add(r)
                is FocusSession -> focusSessions.add(r)
                is TaskTemplate -> taskTemplates.add(r)
                is Habit -> habits.add(r)
                is HabitCheckIn -> habitCheckIns.add(r)
            }
        }
        return Snapshot(semesters, courses, exceptions, events, tasks, lists, focusSessions, taskTemplates, habits, habitCheckIns)
    }
}
