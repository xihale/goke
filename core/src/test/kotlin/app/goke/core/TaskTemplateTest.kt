package app.goke.core

import app.goke.core.change.Change
import app.goke.core.change.Edits
import app.goke.core.change.TemplateDraftOverride
import app.goke.core.change.apply
import app.goke.core.change.canUndo
import app.goke.core.change.undo
import app.goke.core.export.ExportBundle
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.EntityType
import app.goke.core.model.Freq
import app.goke.core.model.Record
import app.goke.core.model.Recurrence
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.model.displayTitle
import app.goke.core.model.entityType
import app.goke.core.todo.TaskLogic
import app.goke.core.util.IdGenerator
import app.goke.core.util.MintJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class TaskTemplateTest {
    private fun seqIds(prefix: String = "id"): IdGenerator {
        var n = 0
        return IdGenerator { "$prefix-${++n}" }
    }

    @Test
    fun `TaskTemplate serializes polymorphically and legacy Snapshot JSON without taskTemplates decodes cleanly`() {
        val tpl =
            TaskTemplate(
                id = "tpl-1",
                name = "物理实验报告模板",
                title = "物理实验报告",
                note = "附带误差分析表",
                listId = "list-lab",
                tags = listOf("实验", "物理"),
                priority = 2,
                estimateMinutes = 90,
                courseId = "course-phy",
                dueBeforeNextClass = true,
                remindMinutesList = listOf(30, 10, 30),
                remindPersistent = true,
                important = true,
                subtaskTitles = listOf("预习原理", "整理数据", "提交报告"),
                updatedAt = 1_000L,
            )

        assertEquals(EntityType.TASK_TEMPLATE, tpl.entityType)
        assertEquals("物理实验报告模板", tpl.displayTitle)
        assertEquals(listOf(10, 30), tpl.effectiveRemindMinutes)

        val recordJson = MintJson.encodeToString(Record.serializer(), tpl)
        val decodedRecord = MintJson.decodeFromString(Record.serializer(), recordJson)
        assertEquals(tpl, decodedRecord)

        val legacyBundleJson =
            """
            {
              "app": "goke",
              "version": 1,
              "exportedAt": 5000,
              "snapshot": {
                "semesters": [],
                "courses": [],
                "exceptions": [],
                "events": [],
                "tasks": [{"id": "t1", "title": "旧任务"}],
                "lists": [],
                "focusSessions": []
              }
            }
            """.trimIndent()
        val legacyBundle = ExportBundle.fromJson(legacyBundleJson)
        assertTrue(legacyBundle.snapshot.taskTemplates.isEmpty())
        assertEquals(1, legacyBundle.snapshot.tasks.size)

        val newBundle = ExportBundle(exportedAt = 6_000L, snapshot = Snapshot(taskTemplates = listOf(tpl)))
        val exportedJson = newBundle.toJson(pretty = false)
        val reimported = ExportBundle.fromJson(exportedJson)
        assertEquals(listOf(tpl), reimported.snapshot.taskTemplates)
    }

    @Test
    fun `Snapshot put purge batch live find and soft delete undo work for TaskTemplate`() {
        val tpl1 = TaskTemplate(id = "tpl-1", name = "模板一", title = "任务一", updatedAt = 10L)
        val tpl2 = TaskTemplate(id = "tpl-2", name = "模板二", title = "任务二", updatedAt = 20L)

        var snap = Snapshot().put(tpl1).put(tpl2)
        assertEquals(2, snap.taskTemplates.size)
        assertEquals(tpl1, snap.find("tpl-1"))
        assertTrue(snap.allRecords().containsAll(listOf(tpl1, tpl2)))

        val batched =
            snap.batch {
                put(tpl1.copy(name = "模板一改"))
                purge(tpl2)
            }
        assertEquals(1, batched.taskTemplates.size)
        assertEquals("模板一改", (batched.find("tpl-1") as TaskTemplate).name)
        assertNull(batched.find("tpl-2"))

        val deleteCs = Edits.delete(snap, tpl1, "删除模板", now = 100L, ids = seqIds("cs"))
        val afterDelete = snap.apply(deleteCs, 100L)
        assertNotNull((afterDelete.find("tpl-1") as TaskTemplate).deletedAt)
        assertEquals(1, afterDelete.live().taskTemplates.size)
        assertEquals(
            "tpl-2",
            afterDelete
                .live()
                .taskTemplates
                .single()
                .id,
        )

        assertTrue(afterDelete.canUndo(deleteCs))
        val afterUndo = afterDelete.undo(deleteCs, 200L)
        assertNull((afterUndo.find("tpl-1") as TaskTemplate).deletedAt)
        assertEquals(2, afterUndo.live().taskTemplates.size)
    }

    @Test
    fun `saveAsTemplate retains reusable metadata and subtask order while clearing transient state and attachments`() {
        val list = TaskList(id = "list-1", name = "课程任务")
        val course = Course(id = "c-1", semesterId = "s-1", name = "大学物理", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val parent =
            Task(
                id = "t-parent",
                title = "第三次实验报告",
                note = "需要手画光路图",
                listId = list.id,
                tags = listOf("实验", "物理"),
                priority = 3,
                startDate = LocalDate.of(2026, 10, 1),
                due = LocalDateTime.of(2026, 10, 5, 18, 0),
                dueHasTime = true,
                estimateMinutes = 120,
                done = true,
                doneAt = 9_999L,
                dropped = true,
                remindMinutes = 15,
                remindMinutesList = listOf(60, 15),
                remindPersistent = true,
                courseId = course.id,
                dueBeforeNextClass = true,
                blockStart = LocalDateTime.of(2026, 10, 4, 14, 0),
                blockMinutes = 90,
                attachments = listOf(Attachment("report.pdf", "application/pdf", "abc.pdf")),
                important = true,
            )
        val subB = Task(id = "t-sub-2", title = "第二步：分析误差", parentId = parent.id, sortOrder = 2, done = true, doneAt = 8_000L)
        val subA = Task(id = "t-sub-1", title = "第一步：录入数据", parentId = parent.id, sortOrder = 1, done = true, doneAt = 7_000L)
        val snap = Snapshot(courses = listOf(course), lists = listOf(list), tasks = listOf(parent, subB, subA))

        val cs =
            Edits.saveAsTemplate(
                s = snap,
                task = parent,
                templateName = "实验报告通用模板",
                description = "保存模板",
                now = 5_000L,
                ids = seqIds("save"),
            )
        val next = snap.apply(cs, 5_000L)
        val saved = next.live().taskTemplates.single()

        assertEquals("实验报告通用模板", saved.name)
        assertEquals("第三次实验报告", saved.title)
        assertEquals("需要手画光路图", saved.note)
        assertEquals(list.id, saved.listId)
        assertEquals(listOf("实验", "物理"), saved.tags)
        assertEquals(3, saved.priority)
        assertEquals(120, saved.estimateMinutes)
        assertEquals(course.id, saved.courseId)
        assertTrue(saved.dueBeforeNextClass)
        assertEquals(listOf(15, 60), saved.remindMinutesList)
        assertTrue(saved.remindPersistent)
        assertTrue(saved.important)
        assertEquals(listOf("第一步：录入数据", "第二步：分析误差"), saved.subtaskTitles)
    }

    @Test
    fun `instantiateTemplate creates parent and subtasks atomically with fresh IDs and supports single-step undo`() {
        val list = TaskList(id = "list-1", name = "学业")
        val course = Course(id = "c-1", semesterId = "s-1", name = "高等数学", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(1))
        val tpl =
            TaskTemplate(
                id = "tpl-1",
                name = "作业模板",
                title = "高数课后作业",
                note = "写清步骤",
                listId = list.id,
                tags = listOf("数学"),
                priority = 2,
                estimateMinutes = 45,
                courseId = course.id,
                dueBeforeNextClass = true,
                remindMinutesList = listOf(30),
                remindPersistent = true,
                important = true,
                subtaskTitles = listOf("复习例题", "完成习题", "拍照提交"),
            )
        val snap = Snapshot(courses = listOf(course), lists = listOf(list), taskTemplates = listOf(tpl))

        val cs = Edits.instantiateTemplate(snap, tpl, "从模板创建", now = 1_000L, ids = seqIds("inst"))
        assertEquals(4, cs.changes.size)
        assertTrue(cs.changes.all { it is Change.Add })

        val next = snap.apply(cs, 1_000L)
        val topTasks = next.live().tasks.filter { it.parentId == null }
        assertEquals(1, topTasks.size)
        val parent = topTasks.single()
        assertEquals("高数课后作业", parent.title)
        assertEquals("写清步骤", parent.note)
        assertEquals(list.id, parent.listId)
        assertEquals(listOf("数学"), parent.tags)
        assertEquals(2, parent.priority)
        assertEquals(45, parent.estimateMinutes)
        assertEquals(course.id, parent.courseId)
        assertTrue(parent.dueBeforeNextClass)
        assertEquals(listOf(30), parent.effectiveRemindMinutes)
        assertTrue(parent.remindPersistent)
        assertTrue(parent.important)
        assertFalse(parent.done)
        assertFalse(parent.dropped)
        assertNull(parent.doneAt)
        assertNull(parent.due)
        assertNull(parent.startDate)
        assertNull(parent.blockStart)
        assertTrue(parent.attachments.isEmpty())

        val subs = TaskLogic.subtasks(next.live().tasks, parent.id)
        assertEquals(listOf("复习例题", "完成习题", "拍照提交"), subs.map { it.title })
        assertTrue(subs.all { !it.done && it.listId == list.id && it.parentId == parent.id })

        // Single-step undo removes parent and all subtasks
        assertTrue(next.canUndo(cs))
        val undone = next.undo(cs, 2_000L)
        assertTrue(undone.live().tasks.isEmpty())

        // Dangling list/course references are safely cleared when absent from snapshot
        val orphanSnap = Snapshot(taskTemplates = listOf(tpl))
        val orphanCs = Edits.instantiateTemplate(orphanSnap, tpl, "从模板创建", now = 3_000L, ids = seqIds("orphan"))
        val orphanParent =
            orphanSnap
                .apply(orphanCs, 3_000L)
                .live()
                .tasks
                .first { it.parentId == null }
        assertNull(orphanParent.listId)
        assertNull(orphanParent.courseId)
        assertFalse(orphanParent.dueBeforeNextClass)
    }

    @Test
    fun `duplicateTask clones task and subtasks as incomplete with fresh IDs and single-step undo`() {
        val parent =
            Task(
                id = "orig-parent",
                title = "数据结构作业",
                note = "二叉树遍历",
                listId = "list-cs",
                tags = listOf("CS"),
                priority = 2,
                done = true,
                doneAt = 5_000L,
                dropped = true,
                attachments = listOf(Attachment("a.png", "image/png", "a.png")),
            )
        val sub1 = Task(id = "orig-s1", title = "写代码", parentId = parent.id, sortOrder = 1, done = true, doneAt = 4_000L)
        val sub2 = Task(id = "orig-s2", title = "跑单测", parentId = parent.id, sortOrder = 2, done = false)
        val snap = Snapshot(tasks = listOf(parent, sub1, sub2))

        val cs = Edits.duplicateTask(snap, parent, "复制待办", now = 9_000L, ids = seqIds("dup"))
        assertEquals(3, cs.changes.size)

        val next = snap.apply(cs, 9_000L)
        val clonedParent = next.live().tasks.first { it.parentId == null && it.id != parent.id }
        assertNotEquals(parent.id, clonedParent.id)
        assertEquals("数据结构作业", clonedParent.title)
        assertEquals("二叉树遍历", clonedParent.note)
        assertEquals("list-cs", clonedParent.listId)
        assertEquals(listOf("CS"), clonedParent.tags)
        assertEquals(2, clonedParent.priority)
        assertFalse(clonedParent.done)
        assertFalse(clonedParent.dropped)
        assertNull(clonedParent.doneAt)
        assertTrue(clonedParent.attachments.isEmpty())

        val clonedSubs = TaskLogic.subtasks(next.live().tasks, clonedParent.id)
        assertEquals(listOf("写代码", "跑单测"), clonedSubs.map { it.title })
        assertTrue(clonedSubs.all { !it.done && !it.dropped && it.doneAt == null && it.parentId == clonedParent.id })
        assertTrue(clonedSubs.none { it.id == sub1.id || it.id == sub2.id })

        val undone = next.undo(cs, 10_000L)
        assertEquals(3, undone.live().tasks.size)
        assertNull(undone.find(clonedParent.id))
    }

    @Test
    fun `instantiateTemplate merges TemplateDraftOverride fields while keeping template subtasks and fallbacks`() {
        val listA = TaskList(id = "list-a", name = "学业")
        val listB = TaskList(id = "list-b", name = "实验")
        val courseA = Course(id = "c-a", semesterId = "s-1", name = "大学物理", dayOfWeek = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))
        val courseB = Course(id = "c-b", semesterId = "s-1", name = "高等数学", dayOfWeek = 2, startPeriod = 3, endPeriod = 4, weeks = setOf(1))
        val tpl =
            TaskTemplate(
                id = "tpl-merge",
                name = "实验模板",
                title = "物理实验报告",
                note = "附原始数据",
                listId = listA.id,
                tags = listOf("物理", "实验"),
                priority = 1,
                estimateMinutes = 90,
                courseId = courseA.id,
                dueBeforeNextClass = true,
                remindMinutesList = listOf(30),
                remindPersistent = true,
                important = true,
                subtaskTitles = listOf("预习", "记录数据", "提交"),
            )
        val snap = Snapshot(courses = listOf(courseA, courseB), lists = listOf(listA, listB), taskTemplates = listOf(tpl))

        // 1) Full draft override: title, schedule, block, repeat, reminders, tags, priority, list
        val due = LocalDateTime.of(2026, 11, 5, 16, 0)
        val blockStart = LocalDateTime.of(2026, 11, 5, 14, 30)
        val repeat = Recurrence(freq = Freq.WEEKLY, interval = 2, byDays = setOf(4))
        val draftCs =
            Edits.instantiateTemplate(
                s = snap,
                template = tpl,
                description = "草稿合并创建",
                now = 1_000L,
                ids = seqIds("merge"),
                listIdOverride = listA.id,
                draftOverride =
                    TemplateDraftOverride(
                        title = "光学实验3",
                        due = due,
                        dueHasTime = true,
                        blockStart = blockStart,
                        blockMinutes = 90,
                        repeat = repeat,
                        remindMinutesList = listOf(15, 5),
                        remindPersistent = false,
                        tags = listOf("光学", "物理"),
                        priority = 3,
                        listId = listB.id,
                    ),
            )
        val next = snap.apply(draftCs, 1_000L)
        val parent = next.live().tasks.first { it.parentId == null }
        assertEquals("光学实验3", parent.title)
        assertEquals("附原始数据", parent.note)
        assertEquals(listB.id, parent.listId)
        assertEquals(listOf("物理", "实验", "光学"), parent.tags)
        assertEquals(3, parent.priority)
        assertEquals(90, parent.estimateMinutes)
        assertEquals(due, parent.due)
        assertTrue(parent.dueHasTime)
        assertEquals(blockStart, parent.blockStart)
        assertEquals(90, parent.blockMinutes)
        assertEquals(repeat, parent.repeat)
        assertEquals(listOf(5, 15), parent.effectiveRemindMinutes)
        assertFalse(parent.remindPersistent)
        assertEquals(courseA.id, parent.courseId)
        assertFalse(parent.dueBeforeNextClass)
        assertTrue(parent.important)

        val subs = TaskLogic.subtasks(next.live().tasks, parent.id)
        assertEquals(listOf("预习", "记录数据", "提交"), subs.map { it.title })
        assertTrue(subs.all { it.listId == listB.id })

        assertTrue(next.canUndo(draftCs))
        assertTrue(
            next
                .undo(draftCs, 2_000L)
                .live()
                .tasks
                .isEmpty(),
        )

        // 2) Partial draft (blank title, no reminders/priority/list) falls back to template defaults
        val partialCs =
            Edits.instantiateTemplate(
                s = snap,
                template = tpl,
                description = "部分草稿",
                now = 3_000L,
                ids = seqIds("partial"),
                draftOverride =
                    TemplateDraftOverride(
                        title = "   ",
                        due = LocalDateTime.of(2026, 11, 6, 23, 59),
                        dueHasTime = false,
                    ),
            )
        val partialParent =
            snap
                .apply(partialCs, 3_000L)
                .live()
                .tasks
                .first { it.parentId == null }
        assertEquals("物理实验报告", partialParent.title)
        assertEquals(listA.id, partialParent.listId)
        assertEquals(1, partialParent.priority)
        assertEquals(listOf(30), partialParent.effectiveRemindMinutes)
        assertTrue(partialParent.remindPersistent)
        assertEquals(LocalDateTime.of(2026, 11, 6, 23, 59), partialParent.due)
        assertFalse(partialParent.dueHasTime)

        // 3) Draft course override clears schedule and sets dueBeforeNextClass
        val courseCs =
            Edits.instantiateTemplate(
                s = snap,
                template = tpl,
                description = "课程草稿",
                now = 4_000L,
                ids = seqIds("course"),
                draftOverride =
                    TemplateDraftOverride(
                        title = "高数预习",
                        due = due,
                        dueHasTime = true,
                        courseId = courseB.id,
                    ),
            )
        val courseParent =
            snap
                .apply(courseCs, 4_000L)
                .live()
                .tasks
                .first { it.parentId == null }
        assertEquals("高数预习", courseParent.title)
        assertEquals(courseB.id, courseParent.courseId)
        assertTrue(courseParent.dueBeforeNextClass)
        assertNull(courseParent.due)
        assertFalse(courseParent.dueHasTime)
        assertNull(courseParent.blockStart)
    }
}
