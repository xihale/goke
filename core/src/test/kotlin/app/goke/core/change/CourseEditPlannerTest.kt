package app.goke.core.change

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.IdGenerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CourseEditPlannerTest {
    private val sem = Semester(id = "sem1", name = "2026秋", week1Monday = LocalDate.of(2026, 8, 31))

    private fun seqIds(prefix: String = "gen"): IdGenerator =
        object : IdGenerator {
            private var n = 0

            override fun next(): String = "$prefix-${++n}"
        }

    private fun baseCourse(
        id: String = "c1",
        name: String = "高等数学",
        teacher: String = "张三",
        room: String = "教1-101",
        dow: Int = 2,
        sp: Int = 3,
        ep: Int = 4,
        weeks: Set<Int> = (1..16).toSet(),
        note: String = "",
        source: Source = Source.IMPORT,
    ) = Course(
        id = id,
        semesterId = sem.id,
        name = name,
        teacher = teacher,
        room = room,
        dayOfWeek = dow,
        startPeriod = sp,
        endPeriod = ep,
        weeks = weeks,
        colorIndex = 1,
        note = note,
        source = source,
    )

    private fun patchOf(
        c: Course,
        name: String = c.name,
        teacher: String = c.teacher,
        room: String = c.room,
        dow: Int = c.dayOfWeek,
        sp: Int = c.startPeriod,
        ep: Int = c.endPeriod,
        colorIndex: Int = c.colorIndex,
        kind: EventKind = c.kind,
        note: String = c.note,
        syncOther: Boolean = false,
    ) = SingleCoursePatch(
        name = name,
        teacher = teacher,
        room = room,
        dayOfWeek = dow,
        startPeriod = sp,
        endPeriod = ep,
        colorIndex = colorIndex,
        kind = kind,
        remindMinutesList = c.effectiveRemindMinutes,
        remindPersistent = c.remindPersistent,
        note = note,
        startTime = c.startTime,
        endTime = c.endTime,
        syncNameColorToOtherSlots = syncOther,
    )

    @Test
    fun editThisWeekSplitsCourseAndMigratesTaskAndNote() {
        val math = baseCourse(note = "第1-7周：微积分\n第8周：随堂讨论\n第9-16周：级数")
        val hw8 = Task(id = "t8", title = "第8周作业").withCourseLink(math.id, 8)
        val hw9 = Task(id = "t9", title = "第9周作业").withCourseLink(math.id, 9)
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(math), tasks = listOf(hw8, hw9))

        val changes =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = math.id,
                focusWeek = 8,
                scope = CourseEditScope.THIS_WEEK,
                patch = patchOf(math, room = "教2-202", note = "带实验报告"),
                ids = seqIds("split"),
            )
        val after = snap.apply(ChangeSet("cs1", changes = changes), 1000L)

        val live = after.courses.filter { it.deletedAt == null }
        assertEquals(2, live.size)
        val main = live.single { it.id == math.id }
        val specialized = live.single { it.id == "split-1" }

        assertEquals((1..16).toSet() - 8, main.weeks)
        assertTrue(main.userModified)
        assertEquals("第1-7周：微积分\n第9-16周：级数", main.note)

        assertEquals(setOf(8), specialized.weeks)
        assertEquals("教2-202", specialized.room)
        assertEquals("带实验报告", specialized.note)
        assertTrue(specialized.userModified)

        // 第 8 周待办随特化课程迁移，第 9 周待办留在原课程
        assertEquals("split-1", after.tasks.single { it.id == "t8" }.courseId)
        assertEquals(8, after.tasks.single { it.id == "t8" }.courseWeek)
        assertEquals(math.id, after.tasks.single { it.id == "t9" }.courseId)
    }

    @Test
    fun editingSplitCourseBackToSameAttributesAutoMergesAndPreservesImportId() {
        val math = baseCourse(weeks = (1..16).toSet())
        val hw8 = Task(id = "t8", title = "作业").withCourseLink(math.id, 8)
        val snap0 = Snapshot(semesters = listOf(sem), courses = listOf(math), tasks = listOf(hw8))

        // 先切分第 8 周换教室
        val c1 =
            CourseEditPlanner.planSave(
                snap0,
                math.id,
                8,
                CourseEditScope.THIS_WEEK,
                patchOf(math, room = "教2-202"),
                seqIds("split"),
            )
        val snap1 = snap0.apply(ChangeSet("cs1", changes = c1), 1000L)
        assertEquals(2, snap1.courses.count { it.deletedAt == null })

        // 再把第 8 周改回教1-101，应自动合并回原 ID (c1)
        val specialized = snap1.courses.single { it.deletedAt == null && it.id == "split-1" }
        val c2 =
            CourseEditPlanner.planSave(
                snap1,
                specialized.id,
                8,
                CourseEditScope.THIS_WEEK,
                patchOf(specialized, room = "教1-101"),
                seqIds("split2"),
            )
        val snap2 = snap1.apply(ChangeSet("cs2", changes = c2), 2000L)

        val live = snap2.courses.filter { it.deletedAt == null }
        assertEquals(1, live.size)
        assertEquals(math.id, live.single().id)
        assertEquals((1..16).toSet(), live.single().weeks)
        assertEquals(math.id, snap2.tasks.single { it.id == "t8" }.courseId)
    }

    @Test
    fun editThisAndFollowingAndAllSimilarMergeAcrossPriorSplits() {
        val seg1 = baseCourse(id = "c1", room = "教1-101", weeks = (1..7).toSet())
        val seg2 = baseCourse(id = "c2", room = "教2-202", weeks = setOf(8), source = Source.MANUAL)
        val seg3 = baseCourse(id = "c3", room = "教1-101", weeks = (9..16).toSet(), source = Source.MANUAL)
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(seg1, seg2, seg3))

        // 可用范围：第 8 周前后都有课，应有 3 项
        assertEquals(
            listOf(CourseEditScope.THIS_WEEK, CourseEditScope.THIS_AND_FOLLOWING, CourseEditScope.ALL_SIMILAR),
            CourseEditPlanner.availableScopes(snap, seg2, 8),
        )

        // 从第 8 周起全部改为教3-303
        val c1 =
            CourseEditPlanner.planSave(
                snap,
                seg2.id,
                8,
                CourseEditScope.THIS_AND_FOLLOWING,
                patchOf(seg2, room = "教3-303"),
                seqIds("f"),
            )
        val afterFollowing = snap.apply(ChangeSet("cs1", changes = c1), 1000L)
        val liveFollowing = afterFollowing.courses.filter { it.deletedAt == null }.sortedBy { it.weeks.min() }
        assertEquals(2, liveFollowing.size)
        assertEquals((1..7).toSet(), liveFollowing[0].weeks)
        assertEquals("教1-101", liveFollowing[0].room)
        assertEquals((8..16).toSet(), liveFollowing[1].weeks)
        assertEquals("教3-303", liveFollowing[1].room)

        // 再选「全部同类周次」全部统一为教4-404，应合为 1 条
        val c2 =
            CourseEditPlanner.planSave(
                afterFollowing,
                liveFollowing[1].id,
                8,
                CourseEditScope.ALL_SIMILAR,
                patchOf(liveFollowing[1], room = "教4-404"),
                seqIds("a"),
            )
        val afterAll = afterFollowing.apply(ChangeSet("cs2", changes = c2), 2000L)
        val liveAll = afterAll.courses.filter { it.deletedAt == null }
        assertEquals(1, liveAll.size)
        assertEquals((1..16).toSet(), liveAll.single().weeks)
        assertEquals("教4-404", liveAll.single().room)
    }

    @Test
    fun editThisWeekConsumesRescheduleExceptionAndPlanDeleteRespectsScope() {
        val math = baseCourse(weeks = (1..4).toSet())
        val ex2 =
            CourseException(
                id = "ex2",
                courseId = math.id,
                week = 2,
                type = ExceptionType.RESCHEDULE,
                newWeek = 2,
                newDayOfWeek = 5,
                newStartPeriod = 5,
                newEndPeriod = 6,
                newRoom = "教5-501",
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(math), exceptions = listOf(ex2))

        // 在第 2 周仅本周编辑并保存调课后的状态，应消费掉旧异常
        val c1 =
            CourseEditPlanner.planSave(
                snap,
                math.id,
                2,
                CourseEditScope.THIS_WEEK,
                patchOf(math, dow = 5, sp = 5, ep = 6, room = "教5-501"),
                seqIds("sp"),
            )
        val afterEdit = snap.apply(ChangeSet("cs1", changes = c1), 1000L)
        assertTrue(afterEdit.exceptions.none { it.deletedAt == null })
        val week2 = afterEdit.courses.single { it.deletedAt == null && it.id == "sp-1" }
        assertEquals(5, week2.dayOfWeek)
        assertEquals("教5-501", week2.room)

        // 按仅本周删除原课的第 3 周
        val cDel = CourseEditPlanner.planDelete(afterEdit, math.id, 3, CourseEditScope.THIS_WEEK)
        val afterDel = afterEdit.apply(ChangeSet("cs2", changes = cDel), 2000L)
        val remaining = afterDel.courses.single { it.deletedAt == null && it.id == math.id }
        assertEquals(setOf(1, 4), remaining.weeks)
    }
}
