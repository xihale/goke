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
        weeks: Set<Int>? = null,
        customColor: Int? = c.customColor,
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
        weeks = weeks,
        customColor = customColor,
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

    @Test
    fun editAllSimilarUpdatesWeekSetAtomicallyAndMigratesTasksAndExceptions() {
        val seg1 = baseCourse(id = "c1", room = "教1-101", weeks = (1..8).toSet(), source = Source.IMPORT)
        val seg2 = baseCourse(id = "c2", room = "教2-202", weeks = (9..16).toSet(), source = Source.MANUAL)
        val exKept = CourseException(id = "ex-kept", courseId = seg2.id, week = 10, type = ExceptionType.CANCEL)
        val exDropped = CourseException(id = "ex-drop", courseId = seg2.id, week = 15, type = ExceptionType.CANCEL)
        val taskKept = Task(id = "t-kept", title = "第10周作业").withCourseLink(seg2.id, 10)
        val taskGeneral = Task(id = "t-gen", title = "课程总作业").withCourseLink(seg2.id, null)
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(seg1, seg2),
                exceptions = listOf(exKept, exDropped),
                tasks = listOf(taskKept, taskGeneral),
            )

        val desiredWeeks = (1..12).toSet() + setOf(18)
        val changes =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = seg1.id,
                focusWeek = 4,
                scope = CourseEditScope.ALL_SIMILAR,
                patch = patchOf(seg1, room = "教3-303", weeks = desiredWeeks),
                ids = seqIds("wk"),
            )
        val after = snap.apply(ChangeSet("cs-wk", changes = changes), 1000L)

        val liveCourses = after.courses.filter { it.deletedAt == null }
        assertEquals(1, liveCourses.size)
        val merged = liveCourses.single()
        assertEquals(seg1.id, merged.id)
        assertEquals("教3-303", merged.room)
        assertEquals(desiredWeeks, merged.weeks)
        assertTrue(merged.userModified)

        // 保留周次的异常随课程合并迁移，被移除周次的异常自动清理
        val liveExceptions = after.exceptions.filter { it.deletedAt == null }
        assertEquals(1, liveExceptions.size)
        assertEquals("ex-kept", liveExceptions.single().id)
        assertEquals(seg1.id, liveExceptions.single().courseId)

        // 关联待办随合并迁移到保留课程
        assertEquals(seg1.id, after.tasks.single { it.id == "t-kept" }.courseId)
        assertEquals(10, after.tasks.single { it.id == "t-kept" }.courseWeek)
        assertEquals(seg1.id, after.tasks.single { it.id == "t-gen" }.courseId)
    }

    @Test
    fun customWeeksIgnoredOnSplittingScopesAndAllowedOnSingleWeekCourse() {
        val multi = baseCourse(id = "c1", weeks = (1..8).toSet())
        val snapMulti = Snapshot(semesters = listOf(sem), courses = listOf(multi))

        // 多周课程在 THIS_WEEK 作用域下忽略自定义 weeks，保持单周切分不冲突
        val splitChanges =
            CourseEditPlanner.planSave(
                snap = snapMulti,
                targetId = multi.id,
                focusWeek = 3,
                scope = CourseEditScope.THIS_WEEK,
                patch = patchOf(multi, room = "教9-901", weeks = (1..16).toSet()),
                ids = seqIds("sp"),
            )
        val afterSplit = snapMulti.apply(ChangeSet("cs-sp", changes = splitChanges), 1000L)
        val liveMulti = afterSplit.courses.filter { it.deletedAt == null }
        assertEquals(2, liveMulti.size)
        assertEquals((1..8).toSet() - 3, liveMulti.single { it.id == multi.id }.weeks)
        assertEquals(setOf(3), liveMulti.single { it.id == "sp-1" }.weeks)

        // 空周次集合安全返回空变更
        val emptyChanges =
            CourseEditPlanner.planSave(
                snap = snapMulti,
                targetId = multi.id,
                focusWeek = 3,
                scope = CourseEditScope.ALL_SIMILAR,
                patch = patchOf(multi, weeks = emptySet()),
            )
        assertTrue(emptyChanges.isEmpty())

        // 单周课程允许直接扩展周次集合而不新建分片
        val single = baseCourse(id = "s1", weeks = setOf(5))
        val snapSingle = Snapshot(semesters = listOf(sem), courses = listOf(single))
        val expandChanges =
            CourseEditPlanner.planSave(
                snap = snapSingle,
                targetId = single.id,
                focusWeek = 5,
                scope = CourseEditScope.THIS_WEEK,
                patch = patchOf(single, weeks = setOf(5, 6, 7)),
            )
        val afterExpand = snapSingle.apply(ChangeSet("cs-exp", changes = expandChanges), 2000L)
        val liveSingle = afterExpand.courses.filter { it.deletedAt == null }
        assertEquals(1, liveSingle.size)
        assertEquals(single.id, liveSingle.single().id)
        assertEquals(setOf(5, 6, 7), liveSingle.single().weeks)
    }

    @Test
    fun editAllSimilarCustomWeeksCoalescesWithIdenticalNonOverlappingCourse() {
        val c1 = baseCourse(id = "c1", room = "教1-101", dow = 1, weeks = setOf(1, 2), source = Source.IMPORT)
        val c2 = baseCourse(id = "c2", room = "教1-101", dow = 2, weeks = setOf(5, 6), source = Source.MANUAL)
        val taskC2 = Task(id = "t5", title = "第5周作业").withCourseLink(c2.id, 5)
        val exC2 = CourseException(id = "ex5", courseId = c2.id, week = 5, type = ExceptionType.CANCEL)
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(c1, c2), exceptions = listOf(exC2), tasks = listOf(taskC2))

        // 把 c2 移到周一并调整周次为 3..5，与 c1（周一 1..2 周）属性一致且周次不重叠，应自动合并保留 IMPORT id
        val changes =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = c2.id,
                focusWeek = 5,
                scope = CourseEditScope.ALL_SIMILAR,
                patch = patchOf(c2, dow = 1, weeks = setOf(3, 4, 5)),
            )
        val after = snap.apply(ChangeSet("cs-coal", changes = changes), 1000L)
        val live = after.courses.filter { it.deletedAt == null }
        assertEquals(1, live.size)
        assertEquals(c1.id, live.single().id)
        assertEquals(setOf(1, 2, 3, 4, 5), live.single().weeks)
        assertEquals(c1.id, after.exceptions.single { it.deletedAt == null }.courseId)
        assertEquals(c1.id, after.tasks.single { it.id == "t5" }.courseId)
    }

    @Test
    fun initialSlotForScopeResolvesRescheduleOnThisWeekAndFallsBackOnOtherScopes() {
        val math = baseCourse(dow = 2, sp = 3, ep = 4, room = "教1-101", weeks = (1..8).toSet())
        val ex5 =
            CourseException(
                id = "ex5",
                courseId = math.id,
                week = 5,
                type = ExceptionType.RESCHEDULE,
                newWeek = 5,
                newDayOfWeek = 5,
                newStartPeriod = 7,
                newEndPeriod = 8,
                newRoom = "实验楼-302",
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(math), exceptions = listOf(ex5))

        assertEquals(
            ScopeInitialSlot(dayOfWeek = 5, startPeriod = 7, endPeriod = 8, room = "实验楼-302"),
            CourseEditPlanner.initialSlotForScope(snap, math, focusWeek = 5, scope = CourseEditScope.THIS_WEEK, periodCount = 12),
        )
        assertEquals(
            ScopeInitialSlot(dayOfWeek = 2, startPeriod = 3, endPeriod = 4, room = "教1-101"),
            CourseEditPlanner.initialSlotForScope(snap, math, focusWeek = 5, scope = CourseEditScope.ALL_SIMILAR, periodCount = 12),
        )
        assertEquals(
            ScopeInitialSlot(dayOfWeek = 2, startPeriod = 3, endPeriod = 4, room = "教1-101"),
            CourseEditPlanner.initialSlotForScope(snap, math, focusWeek = 5, scope = CourseEditScope.THIS_AND_FOLLOWING, periodCount = 12),
        )
        // Clamps out-of-range rescheduled periods to periodCount
        assertEquals(
            ScopeInitialSlot(dayOfWeek = 5, startPeriod = 6, endPeriod = 6, room = "实验楼-302"),
            CourseEditPlanner.initialSlotForScope(snap, math, focusWeek = 5, scope = CourseEditScope.THIS_WEEK, periodCount = 6),
        )
    }

    @Test
    fun resolveSlotOnScopeSwitchPreservesUserEditedFieldsAndRefreshesUneditedFields() {
        val current = ScopeInitialSlot(dayOfWeek = 2, startPeriod = 9, endPeriod = 10, room = "教1-101")
        val rescheduled = ScopeInitialSlot(dayOfWeek = 5, startPeriod = 5, endPeriod = 6, room = "实验楼-302")

        // User manually changed startPeriod/endPeriod before switching scope; dayOfWeek & room stay unedited
        val resolved =
            CourseEditPlanner.resolveSlotOnScopeSwitch(
                current = current,
                nextScopeInitial = rescheduled,
                dayOfWeekEdited = false,
                startPeriodEdited = true,
                endPeriodEdited = true,
                roomEdited = false,
            )
        assertEquals(
            ScopeInitialSlot(dayOfWeek = 5, startPeriod = 9, endPeriod = 10, room = "实验楼-302"),
            resolved,
        )

        // Switching back with room edited keeps room and restores unedited dayOfWeek/periods
        val back =
            CourseEditPlanner.resolveSlotOnScopeSwitch(
                current = ScopeInitialSlot(dayOfWeek = 5, startPeriod = 5, endPeriod = 6, room = "自习室-201"),
                nextScopeInitial = ScopeInitialSlot(dayOfWeek = 2, startPeriod = 3, endPeriod = 4, room = "教1-101"),
                dayOfWeekEdited = false,
                startPeriodEdited = false,
                endPeriodEdited = false,
                roomEdited = true,
            )
        assertEquals(
            ScopeInitialSlot(dayOfWeek = 2, startPeriod = 3, endPeriod = 4, room = "自习室-201"),
            back,
        )
    }

    @Test
    fun editThisWeekWithCrossWeekReschedulePlacesSplitCourseInNewWeekAndConsumesException() {
        val math = baseCourse(dow = 2, sp = 3, ep = 4, room = "教1-101", weeks = (1..8).toSet())
        val crossWeekEx =
            CourseException(
                id = "ex5to6",
                courseId = math.id,
                week = 5,
                type = ExceptionType.RESCHEDULE,
                newWeek = 6,
                newDayOfWeek = 5,
                newStartPeriod = 5,
                newEndPeriod = 6,
                newRoom = "教5-501",
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(math), exceptions = listOf(crossWeekEx))

        val changes =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = math.id,
                focusWeek = 5,
                scope = CourseEditScope.THIS_WEEK,
                patch = patchOf(math, dow = 5, sp = 5, ep = 6, room = "教6-601"),
                ids = seqIds("cw"),
            )
        val after = snap.apply(ChangeSet("cs-cw", changes = changes), 1000L)

        assertTrue(after.exceptions.none { it.deletedAt == null })
        val live = after.courses.filter { it.deletedAt == null }
        assertEquals(2, live.size)
        val remaining = live.single { it.id == math.id }
        val split = live.single { it.id == "cw-1" }
        assertEquals((1..8).toSet() - 5, remaining.weeks)
        assertEquals(setOf(6), split.weeks)
        assertEquals(5, split.dayOfWeek)
        assertEquals(5, split.startPeriod)
        assertEquals(6, split.endPeriod)
        assertEquals("教6-601", split.room)
    }

    @Test
    fun customColorSyncsToOtherSlotsMasksAlphaAndPreventsMergingDifferentColors() {
        val mon = baseCourse(id = "c-mon", dow = 1, sp = 1, ep = 2, weeks = setOf(1, 2, 3, 4))
        val wed = baseCourse(id = "c-wed", dow = 3, sp = 3, ep = 4, weeks = setOf(1, 2, 3, 4))
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(mon, wed))

        // Sync customColor (with translucent alpha) to other slots
        val syncChanges =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = mon.id,
                focusWeek = 2,
                scope = CourseEditScope.ALL_SIMILAR,
                patch = patchOf(mon, syncOther = true, customColor = 0x33E55353),
                ids = seqIds("cc"),
            )
        val afterSync = snap.apply(ChangeSet("cs-sync", changes = syncChanges), 1000L)
        val liveSync = afterSync.courses.filter { it.deletedAt == null }.associateBy { it.id }
        assertEquals(0xFFE55353.toInt(), liveSync.getValue(mon.id).customColor)
        assertEquals(0xFFE55353.toInt(), liveSync.getValue(wed.id).customColor)

        // Editing THIS_WEEK with a different customColor splits without coalescing back into mon
        val splitChanges =
            CourseEditPlanner.planSave(
                snap = afterSync,
                targetId = mon.id,
                focusWeek = 2,
                scope = CourseEditScope.THIS_WEEK,
                patch = patchOf(liveSync.getValue(mon.id), customColor = 0xFF1E9B9B.toInt()),
                ids = seqIds("cc2"),
            )
        val afterSplit = afterSync.apply(ChangeSet("cs-split", changes = splitChanges), 2000L)
        val monGroup = afterSplit.courses.filter { it.deletedAt == null && it.dayOfWeek == 1 }
        assertEquals(2, monGroup.size)
        val splitWeek2 = monGroup.single { it.weeks == setOf(2) }
        val remainMon = monGroup.single { it.id == mon.id }
        assertEquals(0xFF1E9B9B.toInt(), splitWeek2.customColor)
        assertEquals(0xFFE55353.toInt(), remainMon.customColor)
    }
}
