package app.goke.core.change

import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.CourseNotes
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.LocalTime

/** 单课编辑的作用范围。 */
enum class CourseEditScope {
    /** 仅修改当前聚焦的那一周。 */
    THIS_WEEK,

    /** 修改当前周及之后的同类周次。 */
    THIS_AND_FOLLOWING,

    /** 同时修改同槽位（同课名、同星期、同节次）的全部前后同类周次（多周课程默认）。 */
    ALL_SIMILAR,
}

/** 单课编辑表单提交的属性补丁。 */
data class SingleCoursePatch(
    val name: String,
    val teacher: String,
    val room: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val colorIndex: Int,
    val kind: EventKind,
    val remindMinutesList: List<Int>,
    val remindPersistent: Boolean,
    val note: String,
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    /** 是否把课名与颜色同步到同学期其他星期/节次的同名课程。 */
    val syncNameColorToOtherSlots: Boolean = false,
    /** 可选的自定义周次集合；仅在作用域覆盖全部同类周次（[CourseEditScope.ALL_SIMILAR] 或单周课程）时生效。 */
    val weeks: Set<Int>? = null,
    /** 可选的自定义不透明 ARGB 课程色；为 null 时清除自定义色并回退预设色板。 */
    val customColor: Int? = null,
)

/** 单课编辑表单在指定作用范围下的初始时段与教室。 */
data class ScopeInitialSlot(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val room: String,
)

/**
 * 单课直接编辑规划器：
 * - 根据作用范围（仅本周 / 本周及之后 / 全部同类周次）自动切分或批量更新课程；
 * - 保存前自动合并同属性、周次不重叠的前后分片，避免课表碎片化；
 * - 同步迁移关联待办（`Task.courseId`/`courseWeek`）与调停课异常（`CourseException`）；
 * - 全部操作打包为纯 `List<Change>`，保证单次 `ChangeSet` 原子提交与一键撤销。
 */
object CourseEditPlanner {
    private data class MergeKey(
        val semesterId: String,
        val name: String,
        val teacher: String,
        val room: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val colorIndex: Int,
        val customColor: Int?,
        val kind: EventKind,
        val remindMinutesList: List<Int>,
        val remindPersistent: Boolean,
        val startTime: LocalTime?,
        val endTime: LocalTime?,
    )

    private fun Course.mergeKey(): MergeKey =
        MergeKey(
            semesterId = semesterId,
            name = name,
            teacher = teacher,
            room = room,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            colorIndex = colorIndex,
            customColor = Course.normalizeCustomColor(customColor),
            kind = kind,
            remindMinutesList = effectiveRemindMinutes,
            remindPersistent = remindPersistent,
            startTime = startTime,
            endTime = endTime,
        )

    /** 找出与 [target] 同槽位（同学期、同课名、同星期、同节次）的前后同类存活课程。 */
    fun similarGroup(
        snap: Snapshot,
        target: Course,
    ): List<Course> {
        val matches =
            snap.courses
                .filter {
                    it.deletedAt == null &&
                        it.semesterId == target.semesterId &&
                        it.name == target.name &&
                        it.dayOfWeek == target.dayOfWeek &&
                        it.startPeriod == target.startPeriod &&
                        it.endPeriod == target.endPeriod
                }.sortedBy { it.weeks.minOrNull() ?: Int.MAX_VALUE }
        return if (matches.any { it.id == target.id }) matches else listOf(target)
    }

    /** 找出同学期同名、但位于其他星期或节次的存活课程。 */
    fun otherNamedSlots(
        snap: Snapshot,
        target: Course,
    ): List<Course> {
        val groupIds = similarGroup(snap, target).mapTo(HashSet()) { it.id }
        return snap.courses.filter {
            it.deletedAt == null &&
                it.semesterId == target.semesterId &&
                it.name == target.name &&
                it.id !in groupIds
        }
    }

    /** 计算当前聚焦周可选的作用范围（自动省略语义等价的选项）。 */
    fun availableScopes(
        snap: Snapshot,
        target: Course,
        focusWeek: Int,
    ): List<CourseEditScope> {
        val allWeeks = similarGroup(snap, target).flatMapTo(HashSet()) { it.weeks }
        if (allWeeks.size <= 1) return listOf(CourseEditScope.THIS_WEEK)
        val hasBefore = allWeeks.any { it < focusWeek }
        val hasAfter = allWeeks.any { it > focusWeek }
        return buildList {
            add(CourseEditScope.THIS_WEEK)
            if (hasBefore && hasAfter) add(CourseEditScope.THIS_AND_FOLLOWING)
            add(CourseEditScope.ALL_SIMILAR)
        }
    }

    /** 计算指定作用范围对应的周次集合，供 UI 预览提示。 */
    fun affectedWeeksForScope(
        snap: Snapshot,
        target: Course,
        focusWeek: Int,
        scope: CourseEditScope,
    ): Set<Int> {
        val group = similarGroup(snap, target)
        return when (scope) {
            CourseEditScope.THIS_WEEK -> setOf(focusWeek)
            CourseEditScope.THIS_AND_FOLLOWING -> group.flatMap { it.weeks }.filter { it >= focusWeek }.toSet()
            CourseEditScope.ALL_SIMILAR -> group.flatMap { it.weeks }.toSet()
        }
    }

    /** 计算某个作用范围在表单中应展示的初始备注文本。 */
    fun initialNoteForScope(
        snap: Snapshot,
        target: Course,
        focusWeek: Int,
        scope: CourseEditScope,
        maxWeeks: Int = 30,
    ): String {
        val group = similarGroup(snap, target)
        return when (scope) {
            CourseEditScope.THIS_WEEK -> {
                CourseNotes.summaryForWeek(target.note, focusWeek, maxWeeks)
            }

            CourseEditScope.THIS_AND_FOLLOWING -> {
                val segments =
                    group.mapNotNull { c ->
                        val ws = c.weeks.filter { it >= focusWeek }.toSet()
                        if (ws.isEmpty()) {
                            null
                        } else {
                            val (_, splitNote) = CourseNotes.splitForWeeks(c.note, c.weeks - ws, ws, maxWeeks)
                            ws to splitNote
                        }
                    }
                CourseNotes.mergeNotes(segments, maxWeeks)
            }

            CourseEditScope.ALL_SIMILAR -> {
                CourseNotes.mergeNotes(group.map { it.weeks to it.note }, maxWeeks)
            }
        }
    }

    /** 计算某个作用范围在表单中应展示的初始星期、节次与教室（仅本周时优先采用该周的调课异常）。 */
    fun initialSlotForScope(
        snap: Snapshot,
        target: Course,
        focusWeek: Int,
        scope: CourseEditScope,
        periodCount: Int? = null,
    ): ScopeInitialSlot {
        val weekException =
            if (scope == CourseEditScope.THIS_WEEK) {
                snap.exceptions.firstOrNull {
                    it.deletedAt == null &&
                        it.courseId == target.id &&
                        it.week == focusWeek &&
                        it.type == ExceptionType.RESCHEDULE
                }
            } else {
                null
            }
        val rawDow = weekException?.newDayOfWeek ?: target.dayOfWeek
        val rawStart = weekException?.newStartPeriod ?: target.startPeriod
        val rawEnd = weekException?.newEndPeriod ?: target.endPeriod
        val rawRoom = weekException?.newRoom ?: target.room
        val clampedStart =
            if (periodCount != null) {
                rawStart.coerceIn(1, periodCount.coerceAtLeast(1))
            } else {
                rawStart
            }
        val clampedEnd =
            if (periodCount != null) {
                rawEnd.coerceIn(clampedStart, periodCount.coerceAtLeast(1))
            } else {
                rawEnd.coerceAtLeast(clampedStart)
            }
        return ScopeInitialSlot(
            dayOfWeek = rawDow,
            startPeriod = clampedStart,
            endPeriod = clampedEnd,
            room = rawRoom,
        )
    }

    /** 切换作用范围时，仅用目标范围的初始值刷新用户尚未手动修改的时段与教室字段。 */
    fun resolveSlotOnScopeSwitch(
        current: ScopeInitialSlot,
        nextScopeInitial: ScopeInitialSlot,
        dayOfWeekEdited: Boolean,
        startPeriodEdited: Boolean,
        endPeriodEdited: Boolean,
        roomEdited: Boolean,
    ): ScopeInitialSlot {
        val nextDow = if (dayOfWeekEdited) current.dayOfWeek else nextScopeInitial.dayOfWeek
        val nextStart = if (startPeriodEdited) current.startPeriod else nextScopeInitial.startPeriod
        val rawEnd = if (endPeriodEdited) current.endPeriod else nextScopeInitial.endPeriod
        val nextEnd = rawEnd.coerceAtLeast(nextStart)
        val nextRoom = if (roomEdited) current.room else nextScopeInitial.room
        return ScopeInitialSlot(
            dayOfWeek = nextDow,
            startPeriod = nextStart,
            endPeriod = nextEnd,
            room = nextRoom,
        )
    }

    /** 规划单课编辑保存的全部变更（含切分、批量更新、自动合并、异常与待办迁移）。 */
    fun planSave(
        snap: Snapshot,
        targetId: String,
        focusWeek: Int,
        scope: CourseEditScope,
        patch: SingleCoursePatch,
        ids: IdGenerator = Ids,
        maxWeeks: Int = 30,
    ): List<Change> {
        val target = snap.courses.firstOrNull { it.id == targetId && it.deletedAt == null } ?: return emptyList()
        val cleanName = patch.name.trim()
        if (cleanName.isEmpty()) return emptyList()
        val cleanTeacher = patch.teacher.trim()
        val cleanRoom = patch.room.trim()
        val cleanNote = patch.note.trim()
        val normalizedRemind = patch.remindMinutesList.distinct().sortedDescending()

        val origCourses = snap.courses.filter { it.deletedAt == null }.associateBy { it.id }
        val origExceptions = snap.exceptions.filter { it.deletedAt == null }.associateBy { it.id }
        val origTasks = snap.tasks.filter { it.deletedAt == null }.associateBy { it.id }

        val courses = origCourses.toMutableMap()
        val exceptions = origExceptions.toMutableMap()
        val tasks = origTasks.toMutableMap()

        val group = similarGroup(snap, target)
        val groupIds = group.mapTo(HashSet()) { it.id }
        val allGroupWeeks = group.flatMapTo(HashSet()) { it.weeks }
        val customWeeks = patch.weeks
        val useCustomWeeks =
            customWeeks != null &&
                (scope == CourseEditScope.ALL_SIMILAR || (scope == CourseEditScope.THIS_WEEK && allGroupWeeks.size <= 1))

        val affectedCourses: List<Course>
        val origAffectedWeeks: Set<Int>
        val targetWeeks: Set<Int>
        if (useCustomWeeks && customWeeks != null) {
            val desired = customWeeks.filter { it >= 1 }.toSet()
            if (desired.isEmpty()) return emptyList()
            affectedCourses = group
            origAffectedWeeks = allGroupWeeks
            targetWeeks = desired
        } else {
            when (scope) {
                CourseEditScope.THIS_WEEK -> {
                    affectedCourses = listOf(target)
                    origAffectedWeeks = setOf(focusWeek)
                    val activeReschedule =
                        origExceptions.values.firstOrNull {
                            it.courseId == target.id &&
                                it.week == focusWeek &&
                                it.type == ExceptionType.RESCHEDULE
                        }
                    val rescheduledWeek = activeReschedule?.newWeek?.takeIf { it >= 1 && it != focusWeek }
                    targetWeeks = setOf(rescheduledWeek ?: focusWeek)
                }

                CourseEditScope.THIS_AND_FOLLOWING -> {
                    affectedCourses = group.filter { c -> c.weeks.any { it >= focusWeek } }
                    origAffectedWeeks = affectedCourses.flatMap { it.weeks }.filter { it >= focusWeek }.toSet()
                    targetWeeks = origAffectedWeeks
                }

                CourseEditScope.ALL_SIMILAR -> {
                    affectedCourses = group
                    origAffectedWeeks = allGroupWeeks
                    targetWeeks = origAffectedWeeks
                }
            }
        }
        if (targetWeeks.isEmpty()) return emptyList()

        // 记录 (原 courseId, week) -> 新 courseId 的迁移路径
        val weekMigration = mutableMapOf<Pair<String, Int>, String>()
        // 记录整条被移除的 courseId -> 承接 courseId（用于未钉死 courseWeek 的待办迁移）
        val courseMigration = mutableMapOf<String, String>()
        // 仅本周编辑时，如果当前周原本有调课/改教室异常，用户已经把最终状态写入特化课程，消费该异常
        val consumedExceptions = mutableSetOf<Pair<String, Int>>()
        if (scope == CourseEditScope.THIS_WEEK) {
            consumedExceptions += (target.id to focusWeek)
        }
        // 自定义周次集合移除的周次，对应单周调停课异常应一并清理
        val droppedExceptionPairs = mutableSetOf<Pair<String, Int>>()
        val removedWeeks = if (useCustomWeeks) origAffectedWeeks - targetWeeks else emptySet()

        // 判断是否可以直接复用 target.id（当 target 整条都被纳入本次范围时优先复用）
        val targetStayWeeks = if (useCustomWeeks) emptySet() else target.weeks - origAffectedWeeks
        val reuseTarget = targetStayWeeks.isEmpty()
        val editedId = if (reuseTarget) target.id else ids.next()

        // 1. 切分或移除受影响的源课程
        for (c in affectedCourses) {
            if (useCustomWeeks) {
                for (w in c.weeks.intersect(removedWeeks)) {
                    droppedExceptionPairs += (c.id to w)
                }
                if (c.id != editedId) {
                    courses.remove(c.id)
                    courseMigration[c.id] = editedId
                    for (w in c.weeks.intersect(targetWeeks)) {
                        weekMigration[c.id to w] = editedId
                    }
                }
            } else {
                val stayWeeks = c.weeks - origAffectedWeeks
                val moveWeeks = c.weeks.intersect(origAffectedWeeks)
                if (stayWeeks.isNotEmpty()) {
                    val (keptNote, _) = CourseNotes.splitForWeeks(c.note, stayWeeks, moveWeeks, maxWeeks)
                    val updatedStay =
                        c.copy(
                            weeks = stayWeeks,
                            note = keptNote,
                            userModified = c.userModified || c.source == Source.IMPORT,
                        )
                    courses[c.id] = updatedStay
                    for (w in moveWeeks) {
                        weekMigration[c.id to w] = editedId
                    }
                } else {
                    if (c.id != editedId) {
                        courses.remove(c.id)
                        courseMigration[c.id] = editedId
                        for (w in moveWeeks) {
                            weekMigration[c.id to w] = editedId
                        }
                    }
                }
            }
        }

        // 2. 构造编辑后的课程记录
        val normalizedCustomColor = Course.normalizeCustomColor(patch.customColor)
        val editedBase = if (reuseTarget) target else null
        val candidate =
            if (editedBase != null) {
                val next =
                    editedBase.copy(
                        name = cleanName,
                        teacher = cleanTeacher,
                        room = cleanRoom,
                        dayOfWeek = patch.dayOfWeek,
                        startPeriod = patch.startPeriod,
                        endPeriod = patch.endPeriod,
                        weeks = targetWeeks,
                        colorIndex = patch.colorIndex,
                        customColor = normalizedCustomColor,
                        remindMinutes = normalizedRemind.firstOrNull(),
                        remindMinutesList = normalizedRemind,
                        note = cleanNote,
                        kind = patch.kind,
                        remindPersistent = patch.remindPersistent,
                        startTime = patch.startTime,
                        endTime = patch.endTime,
                    )
                val markModified =
                    editedBase.userModified ||
                        (editedBase.source == Source.IMPORT && JxfwSync.hasAcademicFieldDiff(editedBase, next))
                if (markModified != next.userModified) next.copy(userModified = markModified) else next
            } else {
                Course(
                    id = editedId,
                    semesterId = target.semesterId,
                    name = cleanName,
                    teacher = cleanTeacher,
                    room = cleanRoom,
                    dayOfWeek = patch.dayOfWeek,
                    startPeriod = patch.startPeriod,
                    endPeriod = patch.endPeriod,
                    weeks = targetWeeks,
                    colorIndex = patch.colorIndex,
                    customColor = normalizedCustomColor,
                    remindMinutes = normalizedRemind.firstOrNull(),
                    remindMinutesList = normalizedRemind,
                    note = cleanNote,
                    source = Source.MANUAL,
                    kind = patch.kind,
                    remindPersistent = patch.remindPersistent,
                    startTime = patch.startTime,
                    endTime = patch.endTime,
                    userModified = true,
                )
            }
        courses[editedId] = candidate

        // 3. 可选：将课名与颜色同步到同学期其他星期/节次的同名课程
        if (patch.syncNameColorToOtherSlots) {
            for (other in origCourses.values) {
                if (other.semesterId != target.semesterId || other.name != target.name || other.id in groupIds) continue
                val current = courses[other.id] ?: continue
                val updated =
                    current.copy(
                        name = cleanName,
                        colorIndex = patch.colorIndex,
                        customColor = normalizedCustomColor,
                        userModified =
                            current.userModified ||
                                (current.source == Source.IMPORT && current.name != cleanName),
                    )
                courses[other.id] = updated
            }
        }

        // 4. 自动合并（Coalesce）：将与 editedCourse 拥有相同属性且周次不重叠的同类分片合为一条
        val editedKey = candidate.mergeKey()
        val sameKeyCourses =
            courses.values
                .filter { it.mergeKey() == editedKey }
                .sortedWith(
                    compareByDescending<Course> { it.source == Source.IMPORT }
                        .thenByDescending { it.id == target.id }
                        .thenByDescending { it.weeks.size }
                        .thenBy { it.weeks.minOrNull() ?: Int.MAX_VALUE },
                )
        if (sameKeyCourses.size > 1) {
            val mergedWeeks = linkedSetOf<Int>()
            var hasOverlap = false
            for (c in sameKeyCourses) {
                if (c.weeks.any { it in mergedWeeks }) {
                    hasOverlap = true
                    break
                }
                mergedWeeks += c.weeks
            }
            if (!hasOverlap) {
                val keeper = sameKeyCourses.first()
                val mergedNote = CourseNotes.mergeNotes(sameKeyCourses.map { it.weeks to it.note }, maxWeeks)
                val mergedCourse =
                    keeper.copy(
                        weeks = mergedWeeks.toSet(),
                        note = mergedNote,
                        userModified = sameKeyCourses.any { it.userModified },
                    )
                courses[keeper.id] = mergedCourse
                for (absorbed in sameKeyCourses.drop(1)) {
                    courses.remove(absorbed.id)
                    courseMigration[absorbed.id] = keeper.id
                    for (w in absorbed.weeks) {
                        weekMigration[absorbed.id to w] = keeper.id
                    }
                    // 链式重写此前指向 absorbed.id 的迁移记录
                    weekMigration.entries.forEach { entry ->
                        if (entry.value == absorbed.id) entry.setValue(keeper.id)
                    }
                    courseMigration.entries.forEach { entry ->
                        if (entry.value == absorbed.id) entry.setValue(keeper.id)
                    }
                }
            }
        }

        // 5. 迁移或清理 CourseException
        for (ex in origExceptions.values) {
            val pair = ex.courseId to ex.week
            if (pair in consumedExceptions || pair in droppedExceptionPairs) {
                exceptions.remove(ex.id)
                continue
            }
            val destId = weekMigration[pair] ?: courseMigration[ex.courseId]
            if (destId != null && destId != ex.courseId) {
                exceptions[ex.id] = ex.copy(courseId = destId)
            } else if (ex.courseId !in courses) {
                exceptions.remove(ex.id)
            }
        }

        // 6. 迁移关联待办 Task
        for (t in origTasks.values) {
            val cid = t.courseId ?: continue
            val cw = t.courseWeek
            val destId =
                if (cw != null) {
                    weekMigration[cid to cw] ?: courseMigration[cid]
                } else {
                    courseMigration[cid]
                }
            if (destId != null && destId != cid && destId in courses) {
                tasks[t.id] = t.withCourseLink(destId, cw)
            }
        }

        return diffChanges(origCourses, courses, origExceptions, exceptions, origTasks, tasks)
    }

    /** 规划按作用范围删除课程（仅本周 / 本周及之后 / 全部同类周次）。 */
    fun planDelete(
        snap: Snapshot,
        targetId: String,
        focusWeek: Int,
        scope: CourseEditScope,
        maxWeeks: Int = 30,
    ): List<Change> {
        val target = snap.courses.firstOrNull { it.id == targetId && it.deletedAt == null } ?: return emptyList()
        val origCourses = snap.courses.filter { it.deletedAt == null }.associateBy { it.id }
        val origExceptions = snap.exceptions.filter { it.deletedAt == null }.associateBy { it.id }
        val origTasks = snap.tasks.filter { it.deletedAt == null }.associateBy { it.id }

        val courses = origCourses.toMutableMap()
        val exceptions = origExceptions.toMutableMap()
        val group = similarGroup(snap, target)

        val affectedCourses: List<Course>
        val dropWeeks: Set<Int>
        when (scope) {
            CourseEditScope.THIS_WEEK -> {
                affectedCourses = listOf(target)
                dropWeeks = setOf(focusWeek)
            }

            CourseEditScope.THIS_AND_FOLLOWING -> {
                affectedCourses = group.filter { c -> c.weeks.any { it >= focusWeek } }
                dropWeeks = affectedCourses.flatMap { it.weeks }.filter { it >= focusWeek }.toSet()
            }

            CourseEditScope.ALL_SIMILAR -> {
                affectedCourses = group
                dropWeeks = group.flatMap { it.weeks }.toSet()
            }
        }

        val droppedPairs = mutableSetOf<Pair<String, Int>>()
        for (c in affectedCourses) {
            val stayWeeks = c.weeks - dropWeeks
            val removedWeeks = c.weeks.intersect(dropWeeks)
            for (w in removedWeeks) droppedPairs += (c.id to w)
            if (stayWeeks.isEmpty()) {
                courses.remove(c.id)
            } else {
                val (keptNote, _) = CourseNotes.splitForWeeks(c.note, stayWeeks, removedWeeks, maxWeeks)
                courses[c.id] =
                    c.copy(
                        weeks = stayWeeks,
                        note = keptNote,
                        userModified = c.userModified || c.source == Source.IMPORT,
                    )
            }
        }

        for (ex in origExceptions.values) {
            if (ex.courseId !in courses || (ex.courseId to ex.week) in droppedPairs) {
                exceptions.remove(ex.id)
            }
        }

        return diffChanges(origCourses, courses, origExceptions, exceptions, origTasks, origTasks)
    }

    private fun diffChanges(
        origCourses: Map<String, Course>,
        newCourses: Map<String, Course>,
        origExceptions: Map<String, CourseException>,
        newExceptions: Map<String, CourseException>,
        origTasks: Map<String, Task>,
        newTasks: Map<String, Task>,
    ): List<Change> {
        val changes = mutableListOf<Change>()
        for ((id, after) in newCourses) {
            val before = origCourses[id]
            when {
                before == null -> changes += Change.Add(after)
                after.withMeta(0, null) != before.withMeta(0, null) -> changes += Change.Modify(before, after)
            }
        }
        for ((id, before) in origCourses) {
            if (id !in newCourses) changes += Change.Remove(before)
        }
        for ((id, after) in newExceptions) {
            val before = origExceptions[id]
            if (before != null && after.withMeta(0, null) != before.withMeta(0, null)) {
                changes += Change.Modify(before, after)
            }
        }
        for ((id, before) in origExceptions) {
            if (id !in newExceptions) changes += Change.Remove(before)
        }
        for ((id, after) in newTasks) {
            val before = origTasks[id]
            if (before != null && after.withMeta(0, null) != before.withMeta(0, null)) {
                changes += Change.Modify(before, after)
            }
        }
        return changes
    }
}
