package app.goke.core

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.apply
import app.goke.core.change.canRedo
import app.goke.core.change.canUndo
import app.goke.core.change.record
import app.goke.core.change.undo
import app.goke.core.export.ExportBundle
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Event
import app.goke.core.model.ExceptionType
import app.goke.core.model.Record
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.util.MintJson
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SnapshotBatchTest {
    private val sem1 = Semester("sem-1", "2026 秋", LocalDate.of(2026, 8, 31), isCurrent = true)
    private val sem2 = Semester("sem-2", "2027 春", LocalDate.of(2027, 2, 22), isCurrent = false)
    private val course1 = Course("c-1", sem1.id, "高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1, 2))
    private val course2 = Course("c-2", sem1.id, "线代", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(1, 2))
    private val ex1 = CourseException("ex-1", course1.id, 2, ExceptionType.CANCEL)
    private val event1 =
        Event(
            id = "ev-1",
            title = "班会",
            start = LocalDateTime.of(2026, 9, 1, 14, 0),
            end = LocalDateTime.of(2026, 9, 1, 15, 0),
        )
    private val list1 = TaskList("l-1", "学习")
    private val task1 = Task("t-1", "作业 1", listId = list1.id)
    private val task2 = Task("t-2", "作业 2", listId = list1.id)
    private val task3 = Task("t-3", "作业 3", listId = list1.id, deletedAt = 50L)

    private val base =
        Snapshot(
            semesters = listOf(sem1, sem2),
            courses = listOf(course1, course2),
            exceptions = listOf(ex1),
            events = listOf(event1),
            tasks = listOf(task1, task2, task3),
            lists = listOf(list1),
        )

    private fun sequentialApply(
        snap: Snapshot,
        cs: ChangeSet,
        at: Long = cs.createdAt,
    ): Snapshot {
        var s = snap
        for (c in cs.changes) {
            s =
                when (c) {
                    is Change.Add -> s.put(c.after.withMeta(at, null))
                    is Change.Modify -> s.put(c.after.withMeta(at, c.after.deletedAt))
                    is Change.Remove -> s.put(c.before.withMeta(at, at))
                }
        }
        return s
    }

    private fun sequentialUndo(
        snap: Snapshot,
        cs: ChangeSet,
        at: Long,
    ): Snapshot {
        var s = snap
        for (c in cs.changes.asReversed()) {
            s =
                when (c) {
                    is Change.Add -> s.purge(c.after)
                    is Change.Modify -> s.put(c.before.withMeta(at, c.before.deletedAt))
                    is Change.Remove -> s.put(c.before.withMeta(at, null))
                }
        }
        return s
    }

    @Test
    fun `find resolves all six entity types and matches firstOrNull semantics`() {
        for (r in base.allRecords()) {
            assertEquals(r, base.find(r.id))
        }
        assertNull(base.find("does-not-exist"))
        assertNull(Snapshot().find("any"))

        // Duplicate ID across lists: first in canonical allRecords() order wins
        val dupCourse = course1.copy(id = "dup-id", name = "course-first")
        val dupTask = task1.copy(id = "dup-id", title = "task-second")
        val dupSnap = Snapshot(courses = listOf(dupCourse), tasks = listOf(dupTask))
        assertEquals(dupCourse, dupSnap.find("dup-id"))
        assertEquals(dupSnap.allRecords().firstOrNull { it.id == "dup-id" }, dupSnap.find("dup-id"))
    }

    @Test
    fun `allRecords preserves canonical six-list concatenation order`() {
        assertEquals(
            listOf<Record>(sem1, sem2, course1, course2, ex1, event1, task1, task2, task3, list1),
            base.allRecords(),
        )
        assertTrue(Snapshot().allRecords().isEmpty())
    }

    @Test
    fun `apply and undo match sequential put and purge across all entity types and repeated IDs`() {
        val sem1Edited = sem1.copy(name = "2026 秋（改）")
        val sem3 = Semester("sem-3", "2027 秋", LocalDate.of(2027, 9, 1))
        val course3v1 = Course("c-3", sem1.id, "物理 v1", dayOfWeek = 3, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val course3v2 = course3v1.copy(name = "物理 v2")
        val ex2 = CourseException("ex-2", course2.id, 3, ExceptionType.CANCEL)
        val event1Edited = event1.copy(title = "班会（改）")
        val event2 = event1.copy(id = "ev-2", title = "讲座")
        val list2 = TaskList("l-2", "生活")
        val task1v1 = task1.copy(title = "作业 1 v1")
        val task1v2 = task1.copy(title = "作业 1 v2")
        val task2Readded = task2.copy(title = "作业 2 重建")
        val task3Restored = task3.copy(title = "作业 3 恢复", deletedAt = null)
        val task4v1 = Task("t-4", "临时任务 v1")
        val task4v2 = Task("t-4", "临时任务 v2")

        val cs =
            ChangeSet(
                id = "cs-complex",
                description = "mixed batch with duplicate ids",
                source = Source.IMPORT,
                createdAt = 1_000L,
                changes =
                    listOf(
                        // All 6 record kinds
                        Change.Modify(sem1, sem1Edited),
                        Change.Add(sem3),
                        Change.Remove(course2),
                        // Repeated ID: Add -> Modify
                        Change.Add(course3v1),
                        Change.Modify(course3v1, course3v2),
                        Change.Add(ex2),
                        Change.Modify(event1, event1Edited),
                        Change.Add(event2),
                        Change.Add(list2),
                        // Repeated ID: Modify -> Modify -> Remove
                        Change.Modify(task1, task1v1),
                        Change.Modify(task1v1, task1v2),
                        Change.Remove(task1v2),
                        // Repeated ID: Remove -> Add (undo purges then appends)
                        Change.Remove(task2),
                        Change.Add(task2Readded),
                        // Soft-deleted record modified back to live
                        Change.Modify(task3, task3Restored),
                        // Repeated ID: Add -> Modify -> Remove
                        Change.Add(task4v1),
                        Change.Modify(task4v1, task4v2),
                        Change.Remove(task4v2),
                    ),
            )

        val expectedApplied = sequentialApply(base, cs, at = 2_000L)
        val actualApplied = base.apply(cs, at = 2_000L)
        assertEquals(expectedApplied, actualApplied)
        assertEquals(expectedApplied.allRecords(), actualApplied.allRecords())
        assertTrue(actualApplied.canUndo(cs))

        // Verify soft-delete timestamps and updatedAt
        assertEquals(2_000L, actualApplied.find("t-1")?.deletedAt)
        assertEquals(2_000L, actualApplied.find("t-1")?.updatedAt)
        assertNull(actualApplied.find("t-3")?.deletedAt)
        assertEquals(2_000L, actualApplied.find("t-4")?.deletedAt)

        val expectedUndone = sequentialUndo(actualApplied, cs, at = 3_000L)
        val actualUndone = actualApplied.undo(cs, at = 3_000L)
        assertEquals(expectedUndone, actualUndone)
        assertEquals(expectedUndone.allRecords(), actualUndone.allRecords())
        assertNull(actualUndone.find("c-3"))
        assertNull(actualUndone.find("t-4"))
        assertEquals(50L, actualUndone.find("t-3")?.deletedAt)
    }

    @Test
    fun `apply and undo handle empty and single-change sets identically to sequential calls`() {
        val emptyCs = ChangeSet("empty", changes = emptyList())
        assertSame(base, base.apply(emptyCs, 100L))
        assertSame(base, base.undo(emptyCs, 200L))

        val singleAdd = ChangeSet("s-add", changes = listOf(Change.Add(Task("t-new", "新"))))
        val afterAdd = base.apply(singleAdd, 100L)
        assertEquals(sequentialApply(base, singleAdd, 100L), afterAdd)
        assertEquals(sequentialUndo(afterAdd, singleAdd, 200L), afterAdd.undo(singleAdd, 200L))

        val singleRemove = ChangeSet("s-rem", changes = listOf(Change.Remove(task1)))
        val afterRem = base.apply(singleRemove, 100L)
        assertEquals(sequentialApply(base, singleRemove, 100L), afterRem)
        assertEquals(sequentialUndo(afterRem, singleRemove, 200L), afterRem.undo(singleRemove, 200L))
    }

    @Test
    fun `putAll and purgeAll match sequential put and purge and reuse untouched lists`() {
        assertSame(base, base.putAll(emptyList()))
        assertSame(base, base.purgeAll(emptyList()))

        val updates = listOf<Record>(task2.copy(title = "改 2"), Task("t-new", "新任务"), task1.copy(title = "改 1"))
        val expectedPut = updates.fold(base) { acc, r -> acc.put(r) }
        val actualPut = base.putAll(updates)
        assertEquals(expectedPut, actualPut)
        assertSame(base.semesters, actualPut.semesters)
        assertSame(base.courses, actualPut.courses)
        assertSame(base.exceptions, actualPut.exceptions)
        assertSame(base.events, actualPut.events)
        assertSame(base.lists, actualPut.lists)

        val toPurge = listOf<Record>(task1, task3, course2, Task("missing", "不存在"))
        val expectedPurge = toPurge.fold(base) { acc, r -> acc.purge(r) }
        val actualPurge = base.purgeAll(toPurge)
        assertEquals(expectedPurge, actualPurge)
        assertSame(base.semesters, actualPurge.semesters)
        assertSame(base.exceptions, actualPurge.exceptions)
        assertSame(base.events, actualPurge.events)
        assertSame(base.lists, actualPurge.lists)
    }

    @Test
    fun `snapshot equality copy and ExportBundle serialization stay unchanged`() {
        // Trigger lazy byId on base before equality/copy/serialization checks
        assertEquals(task1, base.find(task1.id))

        val identical =
            Snapshot(
                semesters = base.semesters,
                courses = base.courses,
                exceptions = base.exceptions,
                events = base.events,
                tasks = base.tasks,
                lists = base.lists,
            )
        assertEquals(base, identical)
        assertEquals(base.hashCode(), identical.hashCode())

        val copied = base.copy(tasks = base.tasks + Task("t-copy", "复制后新增"))
        assertNotEquals(base, copied)
        assertNull(base.find("t-copy"))
        assertEquals("复制后新增", (copied.find("t-copy") as? Task)?.title)

        val bundle = ExportBundle(exportedAt = 123_456L, snapshot = base)
        val json = bundle.toJson(pretty = false)
        val snapshotKeys =
            MintJson
                .parseToJsonElement(json)
                .jsonObject
                .getValue("snapshot")
                .jsonObject
                .keys
        assertEquals(
            setOf(
                "semesters",
                "courses",
                "exceptions",
                "events",
                "tasks",
                "lists",
                "focusSessions",
                "taskTemplates",
                "habits",
                "habitCheckIns",
            ),
            snapshotKeys,
        )
        val decoded = ExportBundle.fromJson(json)
        assertEquals(bundle, decoded)
        assertEquals(task2, decoded.snapshot.find(task2.id))
    }

    @Test
    fun `bulk apply find undo and purgeAll stay linear on 2000 records and 300 changes`() {
        val tasks = List(2_000) { i -> Task("t-$i", "Task $i") }
        val snap = Snapshot(semesters = listOf(sem1), tasks = tasks)

        val changes =
            buildList {
                for (i in 0 until 100) {
                    val orig = tasks[i * 10]
                    add(Change.Modify(orig, orig.copy(title = "Modified $i")))
                }
                for (i in 0 until 100) {
                    add(Change.Add(Task("new-$i", "New $i")))
                }
                for (i in 0 until 100) {
                    add(Change.Remove(tasks[1_000 + i * 5]))
                }
            }
        val cs = ChangeSet("bulk", "bulk import", Source.IMPORT, 1_000L, changes)
        val changedIds = changes.map { it.record.id }

        // Warmup JIT
        repeat(5) {
            val next = snap.apply(cs, 2_000L)
            for (id in changedIds) next.find(id)
        }

        val samplesMs =
            DoubleArray(15) {
                val t0 = System.nanoTime()
                val next = snap.apply(cs, 2_000L)
                var found = 0
                for (id in changedIds) {
                    if (next.find(id) != null) found++
                }
                assertEquals(300, found)
                (System.nanoTime() - t0) / 1_000_000.0
            }.sortedArray()

        val medianMs = samplesMs[samplesMs.size / 2]
        assertTrue(
            medianMs < 25.0,
            "Expected linear O(N + M) bulk apply + 300 finds to complete well under 25 ms, got median=${"%.3f".format(medianMs)} ms",
        )

        val applied = snap.apply(cs, 2_000L)
        assertTrue(applied.canUndo(cs))
        val undone = applied.undo(cs, 3_000L)
        assertFalse(undone.canUndo(cs))
        assertTrue(undone.canRedo(cs))
        assertEquals(2_000, undone.tasks.size)

        val toPurge = tasks.take(300)
        val purged = snap.purgeAll(toPurge)
        assertEquals(1_700, purged.tasks.size)
        assertNull(purged.find("t-0"))
        assertEquals(tasks[300], purged.find("t-300"))
    }
}
