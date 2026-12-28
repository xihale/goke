package app.goke.core

import app.goke.core.agenda.Agenda
import app.goke.core.change.Change
import app.goke.core.change.ChangeOp
import app.goke.core.change.ChangeSet
import app.goke.core.change.ChangeViews
import app.goke.core.change.Conflicts
import app.goke.core.change.Edits
import app.goke.core.change.SnapshotDiff
import app.goke.core.change.Unify
import app.goke.core.change.apply
import app.goke.core.change.canRedo
import app.goke.core.change.canUndo
import app.goke.core.change.record
import app.goke.core.change.undo
import app.goke.core.export.ExportBundle
import app.goke.core.importer.ImportPlanner
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EntityType
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.FocusSessionStatus
import app.goke.core.model.Freq
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.PeriodTime
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.model.entityType
import app.goke.core.recurrence.CourseExpander
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.core.todo.SmartList
import app.goke.core.todo.TaskLogic
import app.goke.core.util.MintJson
import app.goke.core.util.SequentialIds
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChangeAndTodoTest {
    private val sem = TestUtil.semester

    private fun course(
        id: String,
        name: String,
        dow: Int = 1,
        sp: Int = 1,
        ep: Int = 2,
        weeks: Set<Int> = setOf(1, 2),
    ) = Course(id, sem.id, name, dayOfWeek = dow, startPeriod = sp, endPeriod = ep, weeks = weeks)

    private val base = Snapshot(semesters = listOf(sem), courses = listOf(course("a", "高数"), course("b", "英语", dow = 2)))

    @Test fun `apply and undo change set`() {
        val modified = course("a", "高等数学")
        val added = course("c", "物理", dow = 3)
        val cs =
            ChangeSet(
                "cs1",
                "test",
                Source.CODE,
                100L,
                listOf(Change.Modify(base.courses[0], modified), Change.Add(added), Change.Remove(base.courses[1])),
            )
        assertEquals(1, cs.addCount)
        assertEquals(1, cs.modifyCount)
        assertEquals(1, cs.removeCount)
        val after = base.apply(cs)
        val live = after.live()
        assertEquals(listOf("高等数学", "物理"), live.courses.map { it.name })
        assertNotNull(after.courses.single { it.id == "b" }.deletedAt)
        val undone = after.undo(cs, 200L).live()
        assertEquals(listOf("高数", "英语"), undone.courses.sortedBy { it.id }.map { it.name })
        // 幂等
        assertEquals(
            after.live().courses.map { it.name },
            after
                .apply(cs)
                .live()
                .courses
                .map { it.name },
        )
    }

    @Test fun `undo multiple steps out of order and redo`() {
        val c1 = ChangeSet("c1", "rename a", Source.MANUAL, 1L, listOf(Change.Modify(base.courses[0], course("a", "高等数学"))))
        val s1 = base.apply(c1, 10L)
        val c2 = ChangeSet("c2", "add c", Source.MANUAL, 2L, listOf(Change.Add(course("c", "物理", dow = 3))))
        val s2 = s1.apply(c2, 20L)
        val c3 = ChangeSet("c3", "rename a again", Source.MANUAL, 3L, listOf(Change.Modify(course("a", "高等数学"), course("a", "微积分"))))
        val s3 = s2.apply(c3, 30L)
        // c1 被 c3 覆盖，不能单独撤销；c2 与其他无关，可以乱序撤销
        assertFalse(s3.canUndo(c1))
        assertTrue(s3.canUndo(c2))
        assertTrue(s3.canUndo(c3))
        val noC = s3.undo(c2, 40L)
        assertEquals(
            listOf("a", "b"),
            noC
                .live()
                .courses
                .map { it.id }
                .sorted(),
        )
        assertTrue(noC.canRedo(c2))
        assertFalse(noC.canUndo(c2))
        // 连续撤销 c3 再撤销 c1
        val back3 = noC.undo(c3, 50L)
        assertTrue(back3.canUndo(c1))
        val back1 = back3.undo(c1, 60L)
        assertEquals(
            listOf("高数", "英语"),
            back1
                .live()
                .courses
                .sortedBy { it.id }
                .map { it.name },
        )
        // 重做 c1 → c3 → c2
        assertTrue(back1.canRedo(c1))
        assertFalse(back1.canRedo(c3))
        val r1 = back1.apply(c1, 70L)
        assertTrue(r1.canRedo(c3))
        val r2 = r1.apply(c3, 80L).apply(c2, 90L)
        assertEquals(
            listOf("微积分", "英语", "物理"),
            r2
                .live()
                .courses
                .sortedBy { it.id }
                .map { it.name },
        )
        assertTrue(r2.canUndo(c2))
        assertTrue(r2.canUndo(c3))
    }

    @Test fun `undo remove then restore`() {
        val cs = ChangeSet("r", "del b", Source.MANUAL, 1L, listOf(Change.Remove(base.courses[1])))
        val s = base.apply(cs, 10L)
        assertTrue(s.canUndo(cs))
        assertFalse(s.canRedo(cs))
        val u = s.undo(cs, 20L)
        assertFalse(u.canUndo(cs))
        assertTrue(u.canRedo(cs))
    }

    @Test fun `diff of snapshots`() {
        val after = base.copy(courses = listOf(course("a", "高数", weeks = setOf(1, 2, 3)), course("z", "新课", dow = 5)))
        val diff = SnapshotDiff.diff(base, after)
        assertEquals(1, diff.count { it is Change.Modify })
        assertEquals(1, diff.count { it is Change.Add })
        assertEquals(1, diff.count { it is Change.Remove })
        val views = ChangeViews.of(ChangeSet("x", changes = diff))
        val mod = views.single { it.op == ChangeOp.MODIFY }
        assertTrue(mod.summary.any { it.after == "1-3" })
    }

    @Test fun `diff of snapshots exhaustively covers all entity types in parent before child order`() {
        val semKeep = Semester("sem-mod", "Old Sem", LocalDate.of(2026, 9, 1), 16, GdutPeriods.default)
        val semDel = Semester("sem-del", "Del Sem", LocalDate.of(2026, 2, 1), 16, GdutPeriods.default)
        val semAdd = Semester("sem-add", "Add Sem", LocalDate.of(2027, 2, 1), 16, GdutPeriods.default)

        val listKeep = TaskList("list-mod", "Old List")
        val listDel = TaskList("list-del", "Del List")
        val listAdd = TaskList("list-add", "Add List")

        val courseKeep = course("course-mod", "Old Course")
        val courseDel = course("course-del", "Del Course")
        val courseAdd = course("course-add", "Add Course")

        val excKeep = CourseException("exc-mod", "course-mod", 1, ExceptionType.CANCEL)
        val excDel = CourseException("exc-del", "course-mod", 2, ExceptionType.CANCEL)
        val excAdd = CourseException("exc-add", "course-mod", 3, ExceptionType.CANCEL)

        val eventKeep = Event("ev-mod", "Old Event", LocalDateTime.of(2026, 9, 2, 9, 0), LocalDateTime.of(2026, 9, 2, 10, 0))
        val eventDel = Event("ev-del", "Del Event", LocalDateTime.of(2026, 9, 3, 9, 0), LocalDateTime.of(2026, 9, 3, 10, 0))
        val eventAdd = Event("ev-add", "Add Event", LocalDateTime.of(2026, 9, 4, 9, 0), LocalDateTime.of(2026, 9, 4, 10, 0))

        val taskKeep = Task("task-mod", "Old Task")
        val taskDel = Task("task-del", "Del Task")
        val taskAdd = Task("task-add", "Add Task")

        val fsKeep = FocusSession("fs-mod", taskId = "task-mod", startedAt = 1_000L, endedAt = 2_500L, focusedMinutes = 25)
        val fsDel = FocusSession("fs-del", taskId = "task-mod", startedAt = 3_000L, endedAt = 4_000L, focusedMinutes = 15)
        val fsAdd = FocusSession("fs-add", taskId = "task-mod", mode = FocusMode.STOPWATCH, startedAt = 5_000L, endedAt = 6_200L, focusedMinutes = 20, status = FocusSessionStatus.COMPLETED)

        val tplKeep = TaskTemplate("tpl-mod", name = "Old Tpl", title = "Old Tpl Title")
        val tplDel = TaskTemplate("tpl-del", name = "Del Tpl", title = "Del Tpl Title")
        val tplAdd = TaskTemplate("tpl-add", name = "Add Tpl", title = "Add Tpl Title", tags = listOf("lab"))

        val habitKeep = Habit("habit-mod", name = "Old Habit")
        val habitDel = Habit("habit-del", name = "Del Habit")
        val habitAdd = Habit("habit-add", name = "Add Habit")

        val checkInKeep = HabitCheckIn("hci-mod", habitId = "habit-mod", date = LocalDate.of(2026, 9, 1))
        val checkInDel = HabitCheckIn("hci-del", habitId = "habit-mod", date = LocalDate.of(2026, 9, 2))
        val checkInAdd = HabitCheckIn("hci-add", habitId = "habit-mod", date = LocalDate.of(2026, 9, 3))

        val before =
            Snapshot(
                semesters = listOf(semKeep, semDel),
                lists = listOf(listKeep, listDel),
                courses = listOf(courseKeep, courseDel),
                exceptions = listOf(excKeep, excDel),
                events = listOf(eventKeep, eventDel),
                tasks = listOf(taskKeep, taskDel),
                focusSessions = listOf(fsKeep, fsDel),
                taskTemplates = listOf(tplKeep, tplDel),
                habits = listOf(habitKeep, habitDel),
                habitCheckIns = listOf(checkInKeep, checkInDel),
            )
        val after =
            Snapshot(
                semesters = listOf(semKeep.copy(name = "New Sem"), semAdd),
                lists = listOf(listKeep.copy(name = "New List"), listAdd),
                courses = listOf(courseKeep.copy(name = "New Course"), courseAdd),
                exceptions = listOf(excKeep.copy(type = ExceptionType.RESCHEDULE, newRoom = "B201"), excAdd),
                events = listOf(eventKeep.copy(title = "New Event"), eventAdd),
                tasks = listOf(taskKeep.copy(title = "New Task"), taskAdd),
                focusSessions = listOf(fsKeep.copy(focusedMinutes = 40), fsAdd, fsDel.copy(id = "fs-tombstone", deletedAt = 9_999L)),
                taskTemplates = listOf(tplKeep.copy(name = "New Tpl"), tplAdd, tplDel.copy(id = "tpl-tombstone", deletedAt = 9_999L)),
                habits = listOf(habitKeep.copy(name = "New Habit"), habitAdd, habitDel.copy(id = "habit-tombstone", deletedAt = 9_999L)),
                habitCheckIns =
                    listOf(
                        checkInKeep.copy(status = HabitCheckInStatus.SKIPPED),
                        checkInAdd,
                        checkInDel.copy(id = "hci-tombstone", deletedAt = 9_999L),
                    ),
            )

        assertEquals(
            listOf(
                EntityType.SEMESTER,
                EntityType.LIST,
                EntityType.COURSE,
                EntityType.EXCEPTION,
                EntityType.EVENT,
                EntityType.TASK,
                EntityType.FOCUS_SESSION,
                EntityType.TASK_TEMPLATE,
                EntityType.HABIT,
                EntityType.HABIT_CHECK_IN,
            ),
            EntityType.entries,
        )
        assertEquals(before.semesters, before.recordsOf(EntityType.SEMESTER))
        assertEquals(before.lists, before.recordsOf(EntityType.LIST))
        assertEquals(before.courses, before.recordsOf(EntityType.COURSE))
        assertEquals(before.exceptions, before.recordsOf(EntityType.EXCEPTION))
        assertEquals(before.events, before.recordsOf(EntityType.EVENT))
        assertEquals(before.tasks, before.recordsOf(EntityType.TASK))
        assertEquals(before.focusSessions, before.recordsOf(EntityType.FOCUS_SESSION))
        assertEquals(before.taskTemplates, before.recordsOf(EntityType.TASK_TEMPLATE))
        assertEquals(before.habits, before.recordsOf(EntityType.HABIT))
        assertEquals(before.habitCheckIns, before.recordsOf(EntityType.HABIT_CHECK_IN))

        val diff = SnapshotDiff.diff(before, after)
        assertEquals(EntityType.entries.size * 3, diff.size)

        val typesInOrder = diff.map { it.record.entityType }.distinct()
        assertEquals(EntityType.entries, typesInOrder)

        for (type in EntityType.entries) {
            val typeChanges = diff.filter { it.record.entityType == type }
            assertEquals(1, typeChanges.count { it is Change.Add }, "Expected 1 Add for $type")
            assertEquals(1, typeChanges.count { it is Change.Modify }, "Expected 1 Modify for $type")
            assertEquals(1, typeChanges.count { it is Change.Remove }, "Expected 1 Remove for $type")
        }
        assertTrue(
            diff.none {
                it.record.id == "fs-tombstone" ||
                    it.record.id == "tpl-tombstone" ||
                    it.record.id == "habit-tombstone" ||
                    it.record.id == "hci-tombstone"
            },
        )
    }

    @Test fun `change set json round trip`() {
        val cs = ChangeSet("cs", "d", Source.AI, 5L, listOf(Change.Add(course("n", "新增")), Change.Remove(base.courses[0])), warnings = listOf("w"))
        val back = ChangeSet.fromJson(cs.toJson())
        assertEquals(cs, back)
        val bundle = ExportBundle(exportedAt = 1L, snapshot = base)
        assertEquals(base, ExportBundle.fromJson(bundle.toJson()).snapshot)
    }

    @Test fun `attachments survive json and old records still decode`() {
        // 老记录没有 attachments 字段，必须还能读
        val old = MintJson.decodeFromString(Task.serializer(), """{"id":"t1","title":"旧记录"}""")
        assertTrue(old.attachments.isEmpty())
        val a = Attachment("实验图.png", "image/png", "abc.png")
        val back = MintJson.decodeFromString(Task.serializer(), MintJson.encodeToString(Task.serializer(), old.copy(attachments = listOf(a))))
        assertEquals(listOf(a), back.attachments)
    }

    @Test fun `block rows snap a time window onto periods`() {
        val periods =
            listOf(
                PeriodTime(1, LocalTime.of(8, 30), LocalTime.of(9, 15)),
                PeriodTime(2, LocalTime.of(9, 20), LocalTime.of(10, 5)),
                PeriodTime(3, LocalTime.of(10, 25), LocalTime.of(11, 10)),
            )
        assertEquals(2..2, Agenda.blockRows(periods, LocalTime.of(9, 30), LocalTime.of(10, 0)))
        assertEquals(1..3, Agenda.blockRows(periods, LocalTime.of(8, 40), LocalTime.of(11, 0)))
        // 作息之外吸附到最近一节，课表上仍然看得见
        assertEquals(1..1, Agenda.blockRows(periods, LocalTime.of(7, 0), LocalTime.of(7, 30)))
        assertEquals(3..3, Agenda.blockRows(periods, LocalTime.of(22, 0), LocalTime.of(22, 30)))
        // 跨午夜时段持续到当日最后一节
        assertEquals(2..3, Agenda.blockRows(periods, LocalTime.of(9, 30), LocalTime.of(0, 30)))
        assertEquals(3..3, Agenda.blockRows(periods, LocalTime.of(23, 30), LocalTime.of(0, 30)))
    }

    @Test fun `block without duration defaults to 30 minutes`() {
        val t = Task("t", "写报告", blockStart = LocalDateTime.of(2026, 10, 23, 14, 0))
        assertEquals(LocalDateTime.of(2026, 10, 23, 14, 30), TaskLogic.blockEnd(t))
        assertEquals(LocalDateTime.of(2026, 10, 23, 15, 0), TaskLogic.blockEnd(t.copy(estimateMinutes = 60)))
    }

    @Test fun `conflict detection`() {
        val snap = base.copy(courses = base.courses + course("c", "冲突课", dow = 1, sp = 2, ep = 3, weeks = setOf(1)))
        val conflicts = Conflicts.detect(snap, setOf("c"))
        assertEquals(1, conflicts.size)
        assertEquals(setOf("高数", "冲突课"), setOf(conflicts[0].aTitle, conflicts[0].bTitle))
        assertTrue(Conflicts.detect(base, setOf("a")).isEmpty())
    }

    @Test fun `import planner updates instead of stacking`() {
        val existing = course("old", "高数").copy(source = Source.IMPORT, room = "A")
        val snap = base.copy(courses = listOf(existing, course("keep", "手动课", dow = 4)))
        val imported = listOf(course("n1", "高数").copy(source = Source.IMPORT, room = "B"), course("n2", "新").copy(source = Source.IMPORT, dayOfWeek = 2))
        val cs = ImportPlanner.planCourses(snap, sem, imported, 1L, "导入", ids = SequentialIds())
        assertEquals(1, cs.modifyCount)
        assertEquals(1, cs.addCount)
        assertEquals(0, cs.removeCount)
        val m = cs.changes.filterIsInstance<Change.Modify>().single()
        assertEquals("old", m.after.id)
        assertEquals("B", (m.after as Course).room)
        // 再次导入相同内容：没有变化
        val again = ImportPlanner.planCourses(snap.apply(cs), sem, imported.map { it.copy(id = "x" + it.id) }, 2L, "导入", ids = SequentialIds())
        assertTrue(again.isEmpty, again.changes.toString())
    }

    private val now = LocalDateTime.of(2026, 10, 23, 9, 0)

    @Test fun `quick add parses chinese date time priority list`() {
        val r = QuickAdd.parse("明天下午3点半 交概率论作业 #概率论 !高 @作业", now)
        assertEquals("交概率论作业", r.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 15, 30), r.due)
        assertTrue(r.dueHasTime)
        assertEquals(3, r.priority)
        assertEquals("概率论", r.listName)
        assertEquals(listOf("作业"), r.tags)
        // 被识别的原文片段按类别返回，供输入框高亮
        assertEquals(
            listOf("!高" to QuickTokenKind.PRIORITY, "#概率论" to QuickTokenKind.LIST, "@作业" to QuickTokenKind.TAG, "明天" to QuickTokenKind.DATE, "下午3点半" to QuickTokenKind.TIME),
            r.tokens.map { it.text to it.kind },
        )
        assertTrue(QuickAdd.parse("买牛奶", now).tokens.isEmpty())
        val r2 = QuickAdd.parse("下周三 写实验报告", now)
        assertEquals(LocalDate.of(2026, 10, 28), r2.due!!.toLocalDate())
        assertEquals(false, r2.dueHasTime)
        val r3 = QuickAdd.parse("11月5日 交材料", now)
        assertEquals(LocalDate.of(2026, 11, 5), r3.due!!.toLocalDate())
        val r4 = QuickAdd.parse("买牛奶", now)
        assertNull(r4.due)
        assertEquals("买牛奶", r4.title)
        assertEquals(LocalDateTime.of(2026, 10, 23, 20, 0), QuickAdd.parse("晚上八点开会", now).due)
        val r5 = QuickAdd.parse("27号18点 数学作业", now)
        assertEquals(LocalDateTime.of(2026, 10, 27, 18, 0), r5.due)
        assertEquals("数学作业", r5.title)
        // 本月已过的「N号」顺延到下个月
        val r6 = QuickAdd.parse("3号 交房租", now)
        assertEquals(LocalDate.of(2026, 11, 3), r6.due!!.toLocalDate())
        assertEquals("交房租", r6.title)
        // 「3D」的 3 不是「点」的分钟
        val r7 = QuickAdd.parse("后天早上 10 点 3D 打印", now)
        assertEquals(LocalDateTime.of(2026, 10, 25, 10, 0), r7.due)
        assertEquals("3D 打印", r7.title)
    }

    @Test fun `quick add understands more date forms`() {
        fun due(s: String) = QuickAdd.parse(s, now).due

        assertEquals("买菜", QuickAdd.parse("周末 买菜", now).title)
        assertEquals(LocalDate.of(2026, 10, 24), due("周末 买菜")!!.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 31), due("下周末 买菜")!!.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 26), due("下周 交表")!!.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 26), due("3天后 交表")!!.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 31), due("月底 结账")!!.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 26), due("10/26 交表")!!.toLocalDate())
        // 「今晚8点」不能当成早上八点；显式时刻仍以写出来的为准
        assertEquals(LocalDateTime.of(2026, 10, 23, 20, 0), due("今晚8点 跑步"))
        assertEquals(LocalDateTime.of(2026, 10, 24, 9, 45), due("明早九点三刻 跑步"))
        // 清单名后面的中文标点不算进名字
        assertEquals("课程", QuickAdd.parse("#课程，复习", now).listName)
        assertEquals("复习", QuickAdd.parse("#课程，复习", now).title)
    }

    @Test fun `quick add parses time ranges into calendar blocks`() {
        // now is 2026-10-23 (Friday) 10:00
        val r24 = QuickAdd.parse("明天 14:00-16:00 组会 #科研", now)
        assertEquals("组会", r24.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 0), r24.blockStart)
        assertEquals(120, r24.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 16, 0), r24.due)
        assertTrue(r24.dueHasTime)
        assertEquals("科研", r24.listName)
        assertTrue(r24.tokens.contains(QuickToken("14:00-16:00", QuickTokenKind.TIME)))

        // Period inheritance: end inherits start period 「下午」
        val cnPeriod = QuickAdd.parse("明天 下午2点-4点 写实验报告", now)
        assertEquals("写实验报告", cnPeriod.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 0), cnPeriod.blockStart)
        assertEquals(120, cnPeriod.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 16, 0), cnPeriod.due)
        assertTrue(cnPeriod.dueHasTime)
        assertTrue(cnPeriod.tokens.contains(QuickToken("下午2点-4点", QuickTokenKind.TIME)))

        // Tilde, fullwidth tilde, 至, 到 separators and half-hour / cross-period ranges
        val tilde = QuickAdd.parse("明天 9:30~11:00 自习", now)
        assertEquals("自习", tilde.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 9, 30), tilde.blockStart)
        assertEquals(90, tilde.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 11, 0), tilde.due)

        val fullTilde = QuickAdd.parse("明天 9:30～11:00 自习", now)
        assertEquals("自习", fullTilde.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 9, 30), fullTilde.blockStart)
        assertEquals(90, fullTilde.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 11, 0), fullTilde.due)

        val cnDao = QuickAdd.parse("明天 下午2点半到4点半 讨论", now)
        assertEquals("讨论", cnDao.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 30), cnDao.blockStart)
        assertEquals(120, cnDao.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 16, 30), cnDao.due)

        val cnZhi = QuickAdd.parse("明天 上午10点至下午2点 实验室", now)
        assertEquals("实验室", cnZhi.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 10, 0), cnZhi.blockStart)
        assertEquals(240, cnZhi.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 0), cnZhi.due)

        val impliedPmRange = QuickAdd.parse("明晚 7点-9点 复习", now)
        assertEquals("复习", impliedPmRange.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 19, 0), impliedPmRange.blockStart)
        assertEquals(120, impliedPmRange.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 21, 0), impliedPmRange.due)

        // Reversed or equal ranges must never produce non-positive blockMinutes
        val reversed = QuickAdd.parse("明天 16:00-14:00 开会", now)
        assertNull(reversed.blockStart)
        assertNull(reversed.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 16, 0), reversed.due)
        assertTrue(reversed.dueHasTime)

        val equal = QuickAdd.parse("明天 14:00-14:00 开会", now)
        assertNull(equal.blockStart)
        assertNull(equal.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 0), equal.due)
        assertTrue(equal.dueHasTime)

        // Single-time input leaves blockStart/blockMinutes null
        val single = QuickAdd.parse("明天 14:00 开会", now)
        assertEquals("开会", single.title)
        assertNull(single.blockStart)
        assertNull(single.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 14, 0), single.due)
        assertTrue(single.dueHasTime)

        // Date hyphen like 10-24 is parsed as a date, not a time range;
        // conversely 05-10 inside 9:05-10:30 is not falsely parsed as May 10.
        val dateHyphen = QuickAdd.parse("10-24 交报告", now)
        assertEquals("交报告", dateHyphen.title)
        assertEquals(LocalDate.of(2026, 10, 24), dateHyphen.due!!.toLocalDate())
        assertFalse(dateHyphen.dueHasTime)
        assertNull(dateHyphen.blockStart)
        assertNull(dateHyphen.blockMinutes)

        val dateLikeTimeRange = QuickAdd.parse("明天 9:05-10:30 晨会", now)
        assertEquals("晨会", dateLikeTimeRange.title)
        assertEquals(LocalDateTime.of(2026, 10, 24, 9, 5), dateLikeTimeRange.blockStart)
        assertEquals(85, dateLikeTimeRange.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 10, 24, 10, 30), dateLikeTimeRange.due)
        assertTrue(dateLikeTimeRange.dueHasTime)
    }

    @Test fun `smart lists and recurring completion`() {
        val tasks =
            listOf(
                Task("t1", "今天的", due = LocalDateTime.of(2026, 10, 23, 18, 0), dueHasTime = true),
                Task("t2", "逾期", due = LocalDateTime.of(2026, 10, 20, 0, 0)),
                Task("t3", "下周", due = LocalDateTime.of(2026, 10, 27, 0, 0)),
                Task("t4", "做完", done = true),
                Task("t5", "子", parentId = "t1"),
                Task("t6", "今天已完成", due = LocalDateTime.of(2026, 10, 23, 9, 0), dueHasTime = true, done = true),
            )
        assertEquals(listOf("t2", "t1", "t6"), TaskLogic.filter(tasks, SmartList.TODAY, now).map { it.id })
        assertEquals(listOf("t3"), TaskLogic.filter(tasks, SmartList.PLANNED, now).map { it.id })
        assertEquals(listOf("t6", "t4"), TaskLogic.filter(tasks, SmartList.DONE, now).map { it.id })
        assertEquals(listOf("t2"), TaskLogic.filter(tasks, SmartList.OVERDUE, now).map { it.id })
        val scheduledPast =
            Task(
                "b1",
                "已结束日程",
                blockStart = now.minusHours(2),
                blockMinutes = 60,
                due = now.minusHours(1),
                dueHasTime = true,
            )
        assertFalse(TaskLogic.isOverdue(scheduledPast, now))
        assertEquals(listOf("t2"), TaskLogic.filter(tasks + scheduledPast, SmartList.OVERDUE, now).map { it.id })
        val rec = Task("r", "每周日报", due = LocalDateTime.of(2026, 10, 23, 18, 0), dueHasTime = true, repeat = Recurrence(Freq.WEEKLY))
        val (done, next) = TaskLogic.complete(rec, 1L, now, SequentialIds())
        assertTrue(done.done)
        assertNull(done.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 30, 18, 0), next!!.due)
        assertEquals(false, next.done)
        assertEquals(Recurrence(Freq.WEEKLY), next.repeat)
        val recBlock =
            Task(
                "rb",
                "每周例会",
                blockStart = LocalDateTime.of(2026, 10, 23, 19, 0),
                blockMinutes = 60,
                due = LocalDateTime.of(2026, 10, 23, 20, 0),
                dueHasTime = true,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val (doneBlock, nextBlock) = TaskLogic.complete(recBlock, 1L, now, SequentialIds())
        assertTrue(doneBlock.done)
        assertNull(doneBlock.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 30, 19, 0), nextBlock!!.blockStart)
        assertEquals(LocalDateTime.of(2026, 10, 30, 20, 0), nextBlock.due)
        assertEquals(Recurrence(Freq.WEEKLY), nextBlock.repeat)
        val recBlockOnly =
            Task(
                "rbo",
                "仅时间块例会",
                blockStart = LocalDateTime.of(2026, 10, 23, 19, 0),
                blockMinutes = 60,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val (doneBlockOnly, nextBlockOnly) = TaskLogic.complete(recBlockOnly, 1L, now, SequentialIds())
        assertNull(doneBlockOnly.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 30, 19, 0), nextBlockOnly!!.blockStart)
        assertNull(nextBlockOnly.due)
        assertNull(TaskLogic.complete(Task("n", "x"), 1L, now).second)
    }

    @Test fun `reopening newly completed or legacy recurring task leaves one active repeating series`() {
        val ids = SequentialIds()
        val rec =
            Task(
                id = "r1",
                title = "每周复盘",
                due = LocalDateTime.of(2026, 10, 23, 18, 0),
                dueHasTime = true,
                repeat = Recurrence(Freq.WEEKLY, count = 3),
            )
        val initial = Snapshot(tasks = listOf(rec))
        val completeCs = Edits.toggleTask(initial, rec, done = true, now = 10L, nowDt = now, description = "complete", ids = ids)
        val afterComplete = initial.apply(completeCs)
        val finished = afterComplete.tasks.single { it.id == "r1" }
        val spawned = afterComplete.tasks.single { it.id != "r1" }
        assertTrue(finished.done)
        assertNull(finished.repeat)
        assertFalse(spawned.done)
        assertEquals(Recurrence(Freq.WEEKLY, count = 2), spawned.repeat)

        // Reopen newly completed task: restored as non-repeating while spawned task stays sole active series
        val reopenCs = Edits.toggleTask(afterComplete, finished, done = false, now = 20L, nowDt = now, description = "reopen", ids = ids)
        val afterReopen = afterComplete.apply(reopenCs)
        val reopened = afterReopen.tasks.single { it.id == "r1" }
        assertFalse(reopened.done)
        assertNull(reopened.repeat)
        assertEquals(1, afterReopen.tasks.count { !it.done && it.repeat != null })
        assertEquals(spawned.id, afterReopen.tasks.single { !it.done && it.repeat != null }.id)

        // Legacy completed recurring task still carrying repeat rule
        val legacyDone =
            Task(
                id = "legacy-done",
                title = "旧每周复盘",
                due = LocalDateTime.of(2026, 10, 16, 18, 0),
                dueHasTime = true,
                done = true,
                doneAt = 5L,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val legacyNext =
            Task(
                id = "legacy-next",
                title = "旧每周复盘",
                due = LocalDateTime.of(2026, 10, 23, 18, 0),
                dueHasTime = true,
                done = false,
                repeat = Recurrence(Freq.WEEKLY),
            )
        val legacySnap = Snapshot(tasks = listOf(legacyDone, legacyNext))
        val legacyReopenCs = Edits.toggleTask(legacySnap, legacyDone, done = false, now = 30L, nowDt = now, description = "reopen-legacy", ids = ids)
        val afterLegacyReopen = legacySnap.apply(legacyReopenCs)
        val reopenedLegacy = afterLegacyReopen.tasks.single { it.id == "legacy-done" }
        assertFalse(reopenedLegacy.done)
        assertNull(reopenedLegacy.repeat)
        assertEquals(1, afterLegacyReopen.tasks.count { !it.done && it.repeat != null })
        assertEquals("legacy-next", afterLegacyReopen.tasks.single { !it.done && it.repeat != null }.id)
    }

    @Test fun `due before next class`() {
        val c = course("c1", "数据结构", dow = 2, weeks = (1..20).toSet())
        val t = Task("t", "作业", courseId = "c1", dueBeforeNextClass = true)
        val due = TaskLogic.effectiveDue(t, sem, listOf(c), emptyList(), now)
        assertEquals(LocalDateTime.of(2026, 10, 27, 8, 30), due)
    }

    @Test fun `export bundle imports legacy mintcal-web json`() {
        val list = TaskList("l1", "学习")
        val task = Task("t1", "复习", listId = "l1")
        val c = course("c1", "线代")
        val recordsJson =
            listOf(sem, c, list, task).joinToString(",") {
                MintJson.encodeToString(
                    app.goke.core.model.Record
                        .serializer(),
                    it,
                )
            }
        val iso = "2026-11-21T08:00:00.000Z"
        val legacy = """{"app":"mintcal-web","exportedAt":"$iso","records":[$recordsJson]}"""
        val parsed = ExportBundle.fromJson(legacy)
        assertEquals(Instant.parse(iso).toEpochMilli(), parsed.exportedAt)
        assertEquals(listOf(sem), parsed.snapshot.semesters)
        assertEquals(listOf(c), parsed.snapshot.courses)
        assertEquals(listOf(list), parsed.snapshot.lists)
        assertEquals(listOf(task), parsed.snapshot.tasks)
    }

    @Test fun `unify eventToTask preserves kind location checkable tags and timing`() {
        val exam =
            Event(
                id = "e1",
                title = "高数期末",
                start = LocalDateTime.of(2026, 11, 27, 9, 0),
                end = LocalDateTime.of(2026, 11, 27, 11, 0),
                location = "教1-201",
                note = "闭卷",
                category = "考试",
                remindMinutes = 60,
                kind = EventKind.EXAM,
            )
        val examTask = Unify.eventToTask(exam, "t-exam", 1)
        assertEquals("闭卷", examTask.note)
        assertEquals(listOf("考试"), examTask.tags)
        assertEquals("EXAM", examTask.extra["kind"])
        assertEquals("false", examTask.extra["checkable"])
        assertEquals("教1-201", examTask.extra["location"])
        assertEquals(LocalDateTime.of(2026, 11, 27, 9, 0), examTask.blockStart)
        assertEquals(120, examTask.blockMinutes)
        assertEquals(LocalDateTime.of(2026, 11, 27, 11, 0), examTask.due)
        assertTrue(examTask.dueHasTime)

        val countdown =
            Event(
                id = "e2",
                title = "四级考试",
                start = LocalDateTime.of(2026, 12, 12, 0, 0),
                end = LocalDateTime.of(2026, 12, 13, 0, 0),
                allDay = true,
                category = "英语",
                kind = EventKind.COUNTDOWN,
            )
        val countdownTask = Unify.eventToTask(countdown, "t-cd", 2)
        assertEquals(listOf("倒数日", "英语"), countdownTask.tags)
        assertEquals("COUNTDOWN", countdownTask.extra["kind"])
        assertEquals("false", countdownTask.extra["checkable"])
        assertNull(countdownTask.blockStart)
        assertFalse(countdownTask.dueHasTime)

        val rec = Recurrence(Freq.WEEKLY, byDays = setOf(4))
        val normal =
            Event(
                id = "e3",
                title = "社团例会",
                start = LocalDateTime.of(2026, 11, 26, 19, 0),
                end = LocalDateTime.of(2026, 11, 26, 20, 30),
                location = "艺术楼",
                category = "社团",
                recurrence = rec,
            )
        val normalTask = Unify.eventToTask(normal, "t-norm", 3)
        assertEquals(listOf("社团"), normalTask.tags)
        assertNull(normalTask.extra["kind"])
        assertNull(normalTask.extra["checkable"])
        assertEquals("艺术楼", normalTask.extra["location"])
        assertEquals(rec, normalTask.repeat)
    }

    @Test fun `courseExpander prefers custom startTime and endTime unless periods rescheduled`() {
        val examCourse =
            Course(
                id = "exam-c1",
                semesterId = sem.id,
                name = "考试：高等数学",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2, 3),
                kind = EventKind.EXAM,
                startTime = LocalTime.of(9, 0),
                endTime = LocalTime.of(11, 0),
            )
        val roomReschedule =
            CourseException(
                id = "ex-room",
                courseId = examCourse.id,
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newRoom = "教2-101",
            )
        val periodReschedule =
            CourseException(
                id = "ex-period",
                courseId = examCourse.id,
                week = 3,
                type = ExceptionType.RESCHEDULE,
                newStartPeriod = 5,
                newEndPeriod = 6,
            )
        val occs =
            CourseExpander.occurrences(
                sem,
                listOf(examCourse),
                listOf(roomReschedule, periodReschedule),
                sem.week1Monday,
                sem.week1Monday.plusWeeks(3),
            )
        assertEquals(3, occs.size)
        assertEquals(LocalTime.of(9, 0), occs[0].start.toLocalTime())
        assertEquals(LocalTime.of(11, 0), occs[0].end.toLocalTime())
        assertEquals(LocalTime.of(9, 0), occs[1].start.toLocalTime())
        assertEquals(LocalTime.of(11, 0), occs[1].end.toLocalTime())
        assertEquals("教2-101", occs[1].room)
        assertEquals(LocalTime.of(13, 50), occs[2].start.toLocalTime())
        assertEquals(LocalTime.of(15, 25), occs[2].end.toLocalTime())
    }

    @Test fun `migrateExamTasksToCourses converts legacy official and course exam tasks cleanly`() {
        assertNull(JxfwSync.migrateExamTasksToCourses(base, 100L))

        val officialDate = sem.week1Monday.plusWeeks(2).plusDays(4)
        val officialTask =
            Task(
                id = "${JxfwSync.EXAM_PREFIX}202601/ks_01",
                title = "考试：高等数学",
                note = "大学城 · 学院停课考 · 座位号 18",
                tags = listOf("考试"),
                priority = 3,
                startDate = officialDate,
                due = officialDate.atTime(11, 0),
                dueHasTime = true,
                remindMinutes = 30,
                remindMinutesList = listOf(30),
                remindPersistent = true,
                blockStart = officialDate.atTime(9, 0),
                blockMinutes = 120,
                source = Source.IMPORT,
                extra = mapOf("kind" to EventKind.EXAM.name, "checkable" to "false", "location" to "教3-201"),
            )
        val remarkTask =
            Task(
                id = "${JxfwSync.COURSE_EXAM_PREFIX}202601/5/2/3-4/概率论",
                title = "期中考试：概率论",
                note = "期中考试",
                tags = listOf("考试"),
                remindPersistent = true,
                source = Source.IMPORT,
                extra = mapOf("kind" to EventKind.EXAM.name, "checkable" to "false", "location" to "教2-102"),
            )
        val tombstonedTarget =
            Course(
                id = "${JxfwSync.EXAM_COURSE_PREFIX}202601/ks_deleted",
                semesterId = sem.id,
                name = "已删除考试",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                deletedAt = 50L,
            )
        val legacyForDeleted =
            Task(
                id = "${JxfwSync.EXAM_PREFIX}202601/ks_deleted",
                title = "考试：已删除",
                startDate = officialDate,
                source = Source.IMPORT,
            )
        val snap =
            base.copy(
                courses = base.courses + tombstonedTarget,
                tasks = listOf(officialTask, remarkTask, legacyForDeleted),
            )
        val cs = JxfwSync.migrateExamTasksToCourses(snap, 200L, SequentialIds("m"))!!
        val after = snap.apply(cs, 200L)

        assertTrue(after.tasks.none { it.deletedAt == null })
        val migratedOfficial = after.courses.single { it.id == "${JxfwSync.EXAM_COURSE_PREFIX}202601/ks_01" }
        assertEquals("考试：高等数学", migratedOfficial.name)
        assertEquals(EventKind.EXAM, migratedOfficial.kind)
        assertEquals(JxfwSync.EXAM_COLOR_INDEX, migratedOfficial.colorIndex)
        assertEquals("教3-201", migratedOfficial.room)
        assertEquals(setOf(3), migratedOfficial.weeks)
        assertEquals(5, migratedOfficial.dayOfWeek)
        assertEquals(LocalTime.of(9, 0), migratedOfficial.startTime)
        assertEquals(LocalTime.of(11, 0), migratedOfficial.endTime)
        assertEquals(listOf(30), migratedOfficial.effectiveRemindMinutes)
        assertTrue(migratedOfficial.remindPersistent)

        val migratedRemark = after.courses.single { it.id == "${JxfwSync.COURSE_EXAM_COURSE_PREFIX}202601/5/2/3-4/概率论" }
        assertEquals("期中考试：概率论", migratedRemark.name)
        assertEquals(EventKind.EXAM, migratedRemark.kind)
        assertEquals("教2-102", migratedRemark.room)
        assertEquals(setOf(5), migratedRemark.weeks)
        assertEquals(2, migratedRemark.dayOfWeek)
        assertEquals(3, migratedRemark.startPeriod)
        assertEquals(4, migratedRemark.endPeriod)
        assertNull(migratedRemark.startTime)
        assertNull(migratedRemark.endTime)

        assertNotNull(after.courses.singleOrNull { it.id == tombstonedTarget.id && it.deletedAt != null })
        assertNull(JxfwSync.migrateExamTasksToCourses(after, 300L))
    }

    @Test fun `isSameCourseForExam normalizes prefixes suffixes and ignores distinct courses`() {
        assertTrue(JxfwSync.isSameCourseForExam("考试：高等数学", "高等数学"))
        assertTrue(JxfwSync.isSameCourseForExam("期中考试：大学英语(3)", "大学英语（3）"))
        assertTrue(JxfwSync.isSameCourseForExam("高等数学期末考试", "高等数学"))
        assertTrue(JxfwSync.isSameCourseForExam("随堂测验：概率论", "概率论"))
        assertFalse(JxfwSync.isSameCourseForExam("考试：大学物理", "大学物理实验"))
        assertEquals("软件测试", JxfwSync.normalizeCourseNameForExam("软件测试"))
    }

    @Test fun `courseExpander promotes overlapping same-course session to exam layer without conflict`() {
        val regular =
            Course(
                id = "c-math",
                semesterId = sem.id,
                name = "高等数学",
                room = "教1-201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
            )
        val sameCourseExam =
            Course(
                id = "c-math-exam",
                semesterId = sem.id,
                name = "随堂测验：高等数学",
                room = "",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(2),
                kind = EventKind.EXAM,
            )
        val otherCourse =
            Course(
                id = "c-eng",
                semesterId = sem.id,
                name = "大学英语",
                room = "教2-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(2),
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(regular, sameCourseExam))
        val w2 = sem.week1Monday.plusWeeks(1)
        val occs = CourseExpander.occurrences(sem, snap.courses, emptyList(), w2, w2)
        assertEquals(1, occs.size)
        assertEquals("c-math-exam", occs.single().course.id)
        assertEquals("教1-201", occs.single().room)
        assertTrue(Conflicts.detect(snap, setOf("c-math-exam", "c-math")).isEmpty())

        val withOther = Snapshot(semesters = listOf(sem), courses = listOf(regular, sameCourseExam, otherCourse))
        val conflicts = Conflicts.detect(withOther, setOf("c-math-exam"))
        assertEquals(1, conflicts.size)
        assertEquals("大学英语", conflicts.single().bTitle)
    }

    @Test fun `splitExamDisplay and vertical tokenizer strip prefixes and keep short suffixes upright`() {
        val pe = JxfwSync.splitExamDisplay("考试：体育（3）", "考试")
        assertEquals("考试", pe.badgeFull)
        assertEquals("考试", pe.badgeShort)
        assertEquals("体育(3)", pe.title)
        assertEquals(listOf("体", "育", "(3)"), JxfwSync.tokenizeVerticalTitle(pe.title))

        val mid = JxfwSync.splitExamDisplay("期中考试：概率论", "考试")
        assertEquals("期中考试", mid.badgeFull)
        assertEquals("期中", mid.badgeShort)
        assertEquals("概率论", mid.title)

        val quiz = JxfwSync.splitExamDisplay("随堂测验：数据结构与算法", "考试")
        assertEquals("随堂测验", quiz.badgeFull)
        assertEquals("随堂", quiz.badgeShort)
        assertEquals("数据结构与算法", quiz.title)
        assertEquals("数\n据\n结\n构\n与\n…", JxfwSync.formatVerticalText(quiz.title, 6))

        val makeup = JxfwSync.splitExamDisplay("补考：大学物理（2）", "考试")
        assertEquals("补考", makeup.badgeFull)
        assertEquals("补考", makeup.badgeShort)
        assertEquals("大学物理(2)", makeup.title)
        assertEquals(listOf("大", "学", "物", "理", "(2)"), JxfwSync.tokenizeVerticalTitle(makeup.title))

        val manual = JxfwSync.splitExamDisplay("高等数学", "考试")
        assertEquals("考试", manual.badgeFull)
        assertEquals("考试", manual.badgeShort)
        assertEquals("高等数学", manual.title)
    }
}
