package app.goke.core.todo

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.Recurrence
import app.goke.core.model.Semester
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.recurrence.RecurrenceEngine
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.LocalDate
import java.time.LocalDateTime

enum class SmartList { TODAY, PLANNED, ALL, DONE, OVERDUE }

/** 桌面待办小组件的显示时间范围。 */
enum class TodoWidgetRange { TODAY, THIS_WEEK, THIS_MONTH }

/** 待办时间线的分区，顺序即显示顺序。 */
enum class Bucket { OVERDUE, TODAY, TOMORROW, THIS_WEEK, LATER, INBOX, DONE }

data class TimelineSection(
    val bucket: Bucket,
    val tasks: List<Task>,
)

/** 艾森豪威尔四象限，顺序即 2x2 网格展示顺序。 */
enum class MatrixQuadrant {
    /** 重要且紧急 */
    Q1,

    /** 重要不紧急 */
    Q2,

    /** 紧急不重要 */
    Q3,

    /** 不重要不紧急 */
    Q4,
}

data class MatrixSection(
    val quadrant: MatrixQuadrant,
    val tasks: List<Task>,
)

object TaskLogic {
    /** 只看顶层任务（子任务挂在父任务下）。 */
    fun topLevel(tasks: List<Task>): List<Task> = tasks.filter { it.deletedAt == null && it.parentId == null }

    fun subtasks(
        tasks: List<Task>,
        parentId: String,
    ): List<Task> = tasks.filter { it.deletedAt == null && it.parentId == parentId }.sortedBy { it.sortOrder }

    /** 子任务进度 (完成数, 总数)。 */
    fun progress(
        tasks: List<Task>,
        parentId: String,
    ): Pair<Int, Int> {
        val subs = subtasks(tasks, parentId)
        return subs.count { it.done } to subs.size
    }

    fun dueDate(t: Task): LocalDate? = t.due?.toLocalDate()

    fun isOverdue(
        t: Task,
        now: LocalDateTime,
    ): Boolean {
        if (t.done || t.blockStart != null) return false
        val d = t.due ?: return false
        return if (t.dueHasTime) d.isBefore(now) else d.toLocalDate().isBefore(now.toLocalDate())
    }

    fun filter(
        tasks: List<Task>,
        which: SmartList,
        now: LocalDateTime,
    ): List<Task> {
        val today = now.toLocalDate()
        val top = topLevel(tasks)
        val list =
            when (which) {
                // 已完成的今天任务保留在区内（排序沉底、划线），与「今日」页行为一致，勾选不消失
                SmartList.TODAY -> top.filter { (!it.done && isOverdue(it, now)) || dueDate(it) == today || it.startDate == today || it.blockStart?.toLocalDate() == today }

                SmartList.PLANNED -> top.filter { !it.done && dueDate(it)?.let { d -> d.isAfter(today) && !d.isAfter(today.plusDays(7)) } == true }

                SmartList.ALL -> top.filter { !it.done }

                SmartList.DONE -> top.filter { it.done }

                SmartList.OVERDUE -> top.filter { isOverdue(it, now) }
            }
        return list.sortedWith(compareBy<Task>({ it.done }, { it.due == null }, { it.due }, { -it.priority }, { it.sortOrder }))
    }

    /**
     * 桌面待办小组件按显示范围过滤未完成顶层任务：
     * - [TodoWidgetRange.TODAY]：逾期 + 今天（含截止/开始/时间块在今天）；
     * - [TodoWidgetRange.THIS_WEEK]：逾期 + 本周（周一至周日）内；
     * - [TodoWidgetRange.THIS_MONTH]：逾期 + 本月内。
     * 按「逾期优先 → 截止时间升序（无截止沉底）→ 优先级降序 → sortOrder」排序。
     */
    fun forWidgetRange(
        tasks: List<Task>,
        range: TodoWidgetRange,
        now: LocalDateTime,
    ): List<Task> {
        val today = now.toLocalDate()
        val endDate =
            when (range) {
                TodoWidgetRange.TODAY -> today
                TodoWidgetRange.THIS_WEEK -> endOfWeek(today)
                TodoWidgetRange.THIS_MONTH -> today.withDayOfMonth(today.lengthOfMonth())
            }
        return topLevel(tasks)
            .filter { t ->
                if (t.done) return@filter false
                if (isOverdue(t, now)) return@filter true
                val due = dueDate(t)
                if (due != null && !due.isBefore(today) && !due.isAfter(endDate)) return@filter true
                val start = t.startDate
                if (start != null && !start.isBefore(today) && !start.isAfter(endDate)) return@filter true
                val block = t.blockStart?.toLocalDate()
                block != null && !block.isBefore(today) && !block.isAfter(endDate)
            }.sortedWith(
                compareBy<Task>(
                    { !isOverdue(it, now) },
                    { it.due == null },
                    { it.due },
                    { -it.priority },
                    { it.sortOrder },
                ),
            )
    }

    /** 任务落在哪个分区。[due] 传「生效截止」（已考虑下节课前）。 */
    fun bucketOf(
        task: Task,
        due: LocalDateTime?,
        now: LocalDateTime,
    ): Bucket {
        if (task.done) return Bucket.DONE
        val today = now.toLocalDate()
        if (due != null) {
            val hasTime = task.dueHasTime || task.dueBeforeNextClass
            val date = due.toLocalDate()
            return when {
                if (hasTime) due.isBefore(now) else date.isBefore(today) -> Bucket.OVERDUE
                date == today -> Bucket.TODAY
                date == today.plusDays(1) -> Bucket.TOMORROW
                !date.isAfter(endOfWeek(today)) -> Bucket.THIS_WEEK
                else -> Bucket.LATER
            }
        }
        val start = task.startDate ?: task.blockStart?.toLocalDate()
        if (start != null) {
            return when {
                !start.isAfter(today) -> Bucket.TODAY
                start == today.plusDays(1) -> Bucket.TOMORROW
                !start.isAfter(endOfWeek(today)) -> Bucket.THIS_WEEK
                else -> Bucket.LATER
            }
        }
        return Bucket.INBOX
    }

    private fun endOfWeek(today: LocalDate): LocalDate = today.with(java.time.DayOfWeek.SUNDAY)

    /**
     * 单一时间线：逾期 / 今天 / 明天 / 本周 / 之后 / 收集箱（无日期）/ 已完成，只返回非空分区。
     * 只含顶层任务；[dueOf] 用于「下节课前」这类生效截止。
     */
    fun timeline(
        tasks: List<Task>,
        now: LocalDateTime,
        dueOf: (Task) -> LocalDateTime? = { it.due },
    ): List<TimelineSection> {
        val groups = HashMap<Bucket, MutableList<Pair<Task, LocalDateTime?>>>()
        for (task in topLevel(tasks)) {
            val resolvedDue = dueOf(task)
            val bucket = bucketOf(task, resolvedDue, now)
            groups.getOrPut(bucket) { mutableListOf() }.add(task to resolvedDue)
        }
        return Bucket.entries.mapNotNull { b ->
            val list = groups[b]
            if (list.isNullOrEmpty()) {
                null
            } else {
                val sorted =
                    if (b == Bucket.DONE) {
                        list.sortedByDescending { it.first.doneAt ?: 0L }.map { it.first }
                    } else {
                        list
                            .sortedWith(
                                compareBy<Pair<Task, LocalDateTime?>>(
                                    { it.second == null },
                                    { it.second },
                                    { -it.first.priority },
                                    { it.first.sortOrder },
                                ),
                            ).map { it.first }
                    }
                TimelineSection(b, sorted)
            }
        }
    }

    /** 把任务拖进某分区时应设置的日期；null = 清除日期（收集箱）；该分区无法落点（逾期 / 已完成 / 本周已无可选日）返回 [NO_DROP]。 */
    fun dropDate(
        bucket: Bucket,
        today: LocalDate,
    ): LocalDate? =
        when (bucket) {
            Bucket.TODAY -> today
            Bucket.TOMORROW -> today.plusDays(1)
            Bucket.THIS_WEEK -> endOfWeek(today).takeIf { !it.isBefore(today.plusDays(2)) } ?: NO_DROP
            Bucket.LATER -> today.plusDays(7)
            Bucket.INBOX -> null
            Bucket.OVERDUE, Bucket.DONE -> NO_DROP
        }

    /** [dropDate] 的「不可落点」哨兵。 */
    val NO_DROP: LocalDate = LocalDate.MIN

    /** 四象限默认紧急窗口天数（覆盖逾期、今天与明天）。 */
    const val DEFAULT_URGENCY_WINDOW_DAYS: Int = 2

    /** 艾森豪威尔四象限重要性判定：显式标记重要（含考试）或优先级 >= 中（2）。 */
    fun isMatrixImportant(task: Task): Boolean = task.isImportant || task.priority >= 2

    /**
     * 艾森豪威尔四象限紧急性判定：生效截止（或开始/时间块日期）逾期、今天或落在紧急窗口内。
     * 默认 [urgencyWindowDays] = 2（包含逾期、今天、明天）。
     */
    fun isMatrixUrgent(
        task: Task,
        due: LocalDateTime?,
        now: LocalDateTime,
        urgencyWindowDays: Int = DEFAULT_URGENCY_WINDOW_DAYS,
    ): Boolean {
        val window = urgencyWindowDays.coerceAtLeast(1)
        val today = now.toLocalDate()
        val cutoff = today.plusDays((window - 1).toLong())
        if (due != null) {
            val hasTime = task.dueHasTime || task.dueBeforeNextClass
            if (hasTime && due.isBefore(now)) return true
            return !due.toLocalDate().isAfter(cutoff)
        }
        val start = task.startDate ?: task.blockStart?.toLocalDate() ?: return false
        return !start.isAfter(cutoff)
    }

    /** 将单条任务映射到艾森豪威尔四象限之一。 */
    fun quadrantOf(
        task: Task,
        due: LocalDateTime?,
        now: LocalDateTime,
        urgencyWindowDays: Int = DEFAULT_URGENCY_WINDOW_DAYS,
    ): MatrixQuadrant {
        val urgent = isMatrixUrgent(task, due, now, urgencyWindowDays)
        val important = isMatrixImportant(task)
        return when {
            urgent && important -> MatrixQuadrant.Q1
            !urgent && important -> MatrixQuadrant.Q2
            urgent -> MatrixQuadrant.Q3
            else -> MatrixQuadrant.Q4
        }
    }

    /**
     * 将未完成顶层任务（默认隐藏已完成与已放弃）按艾森豪威尔四象限分组，始终返回 Q1..Q4 四个分区。
     * 象限内按「有截止优先 → 生效截止升序 → 优先级降序 → sortOrder 升序」排序。
     */
    fun eisenhowerMatrix(
        tasks: List<Task>,
        now: LocalDateTime,
        urgencyWindowDays: Int = DEFAULT_URGENCY_WINDOW_DAYS,
        dueOf: (Task) -> LocalDateTime? = { it.due },
    ): List<MatrixSection> {
        val groups = HashMap<MatrixQuadrant, MutableList<Pair<Task, LocalDateTime?>>>()
        for (task in topLevel(tasks)) {
            if (task.done || task.dropped) continue
            val resolvedDue = dueOf(task)
            val quadrant = quadrantOf(task, resolvedDue, now, urgencyWindowDays)
            groups.getOrPut(quadrant) { mutableListOf() }.add(task to resolvedDue)
        }
        return MatrixQuadrant.entries.map { q ->
            val sorted =
                groups[q]
                    .orEmpty()
                    .sortedWith(
                        compareBy<Pair<Task, LocalDateTime?>>(
                            { it.second == null },
                            { it.second },
                            { -it.first.priority },
                            { it.first.sortOrder },
                        ),
                    ).map { it.first }
            MatrixSection(q, sorted)
        }
    }

    /**
     * 计算将任务移动到目标象限后的新副本：
     * - 调整 `important` / `priority` / `due` 使其落入 [target] 象限；
     * - 保护考试任务，绝不剥离 `extra["kind"] == "EXAM"` 标记；
     * - 若紧急性已满足目标象限，保留原有日期与时间排期。
     */
    fun movedToQuadrant(
        task: Task,
        target: MatrixQuadrant,
        currentDue: LocalDateTime?,
        now: LocalDateTime,
        nowMillis: Long,
        urgencyWindowDays: Int = DEFAULT_URGENCY_WINDOW_DAYS,
    ): Task {
        val wantImportant = target == MatrixQuadrant.Q1 || target == MatrixQuadrant.Q2
        val wantUrgent = target == MatrixQuadrant.Q1 || target == MatrixQuadrant.Q3
        val alreadyUrgent = isMatrixUrgent(task, currentDue, now, urgencyWindowDays)
        val today = now.toLocalDate()
        val window = urgencyWindowDays.coerceAtLeast(1)

        val nextPriority =
            if (wantImportant) {
                if (task.priority < 2) {
                    if (target == MatrixQuadrant.Q1) 3 else 2
                } else {
                    task.priority
                }
            } else {
                if (task.priority >= 2) {
                    if (target == MatrixQuadrant.Q3) 1 else 0
                } else {
                    task.priority
                }
            }
        val nextExtra =
            if (!wantImportant && task.extra.containsKey("important")) {
                task.extra - "important"
            } else {
                task.extra
            }

        var next =
            task.copy(
                priority = nextPriority,
                important = wantImportant,
                extra = nextExtra,
                updatedAt = nowMillis,
            )

        if (wantUrgent && !alreadyUrgent) {
            val origTime = if (task.dueHasTime) task.due?.toLocalTime() else null
            val dropPastTime = origTime != null && LocalDateTime.of(today, origTime).isBefore(now)
            val resolvedTime = if (origTime != null && !dropPastTime) origTime else java.time.LocalTime.of(23, 59)
            next =
                next.copy(
                    due = LocalDateTime.of(today, resolvedTime),
                    dueHasTime = task.dueHasTime && !dropPastTime,
                    startDate = null,
                    blockStart = null,
                    dueBeforeNextClass = false,
                )
        } else if (!wantUrgent && alreadyUrgent) {
            if (target == MatrixQuadrant.Q2) {
                val targetDate = today.plusDays(maxOf(7, window).toLong())
                val origTime = if (task.dueHasTime) task.due?.toLocalTime() else null
                val resolvedTime = origTime ?: java.time.LocalTime.of(23, 59)
                next =
                    next.copy(
                        due = LocalDateTime.of(targetDate, resolvedTime),
                        dueHasTime = task.dueHasTime && origTime != null,
                        startDate = null,
                        blockStart = null,
                        dueBeforeNextClass = false,
                    )
            } else {
                next =
                    next.copy(
                        due = null,
                        dueHasTime = false,
                        startDate = null,
                        blockStart = null,
                        dueBeforeNextClass = false,
                    )
            }
        }
        return next
    }

    /**
     * 完成任务。普通任务只标记完成；重复任务「完成后重新计算下一次」：本次标记完成，同时生成下一次实例。
     * 返回 (完成后的任务, 下一次实例或 null)。
     */
    fun complete(
        task: Task,
        nowMillis: Long,
        now: LocalDateTime,
        ids: IdGenerator = Ids,
    ): Pair<Task, Task?> {
        val rule: Recurrence? = task.repeat
        val finished = task.copy(done = true, doneAt = nowMillis, repeat = null, updatedAt = nowMillis)
        if (rule == null) return finished to null
        val anchorDate = (task.due?.toLocalDate() ?: task.blockStart?.toLocalDate() ?: task.startDate ?: now.toLocalDate())
        val nextDate = RecurrenceEngine.next(rule.copy(count = null), anchorDate, maxOf(anchorDate, now.toLocalDate().minusDays(0))) ?: return finished to null
        val shift =
            java.time.temporal.ChronoUnit.DAYS
                .between(anchorDate, nextDate)
        val next =
            task.copy(
                id = ids.next(),
                done = false,
                doneAt = null,
                due = task.due?.plusDays(shift),
                startDate = task.startDate?.plusDays(shift),
                blockStart = task.blockStart?.plusDays(shift),
                updatedAt = nowMillis,
                repeat = rule.copy(count = rule.count?.minus(1)).takeIf { rule.count == null || rule.count > 1 },
            )
        return finished to next
    }

    fun reopen(
        task: Task,
        nowMillis: Long,
    ): Task = task.copy(done = false, doneAt = null, dropped = false, repeat = null, updatedAt = nowMillis)

    /** 判断任务 [task] 是否关联到课程 [target]（按同 ID 或同学期同名多时段课程归并）。 */
    fun matchesCourse(
        task: Task,
        target: Course,
        courseById: Map<String, Course>,
    ): Boolean {
        val cid = task.courseId ?: return false
        if (cid == target.id) return true
        val linked = courseById[cid] ?: return false
        return linked.semesterId == target.semesterId && linked.name.trim() == target.name.trim()
    }

    /** 列出关联到课程 [target] 的顶层任务（默认仅未完成）。 */
    fun forCourse(
        tasks: List<Task>,
        courses: List<Course>,
        target: Course,
        includeDone: Boolean = false,
    ): List<Task> {
        val byId = courses.filter { it.deletedAt == null }.associateBy { it.id }
        return tasks.filter { t ->
            t.deletedAt == null &&
                t.parentId == null &&
                (includeDone || !t.done) &&
                matchesCourse(t, target, byId)
        }
    }

    /** 使用预构建 [CourseOccurrenceIndex] 解析任务 [task] 对应的单一具体课次；无关联或已取消/找不到时返回 null。 */
    fun targetOccurrence(
        task: Task,
        index: CourseOccurrenceIndex?,
        now: LocalDateTime,
    ): CourseOccurrence? {
        val cid = task.courseId ?: return null
        val idx = index ?: return null
        val cw = task.courseWeek
        if (cw != null) {
            return idx.occurrence(cid, cw)
        }
        if (task.dueBeforeNextClass || (task.due == null && task.blockStart == null)) {
            return idx.nextOccurrence(cid, now)
        }
        val anchor = task.blockStart ?: task.due ?: return null
        val onDate = idx.occurrencesOnDate(cid, anchor.toLocalDate())
        if (onDate.isNotEmpty()) {
            val sameSlot = onDate.filter { it.course.id == cid }
            val pool = sameSlot.ifEmpty { onDate }
            return pool.firstOrNull { !it.end.isBefore(anchor) } ?: pool.first()
        }
        return idx.nextOccurrence(cid, anchor.minusSeconds(1))
    }

    /** 解析任务 [task] 对应的单一具体课次；无关联或已取消/找不到时返回 null。 */
    fun targetOccurrence(
        task: Task,
        semester: Semester?,
        courses: List<Course>,
        exceptions: List<CourseException>,
        now: LocalDateTime,
    ): CourseOccurrence? {
        val cid = task.courseId ?: return null
        val sem = semester ?: return null
        val cw = task.courseWeek
        if (cw != null) {
            return CourseExpander.occurrence(sem, courses, exceptions, cid, cw)
        }
        if (task.dueBeforeNextClass || (task.due == null && task.blockStart == null)) {
            return CourseExpander.nextOccurrence(sem, courses, exceptions, cid, now)
        }
        val anchor = task.blockStart ?: task.due ?: return null
        val anchorCourse = courses.firstOrNull { it.id == cid && it.deletedAt == null }
        val matching =
            courses.filter { c ->
                c.deletedAt == null &&
                    (
                        c.id == cid ||
                            (anchorCourse != null && c.semesterId == anchorCourse.semesterId && c.name.trim() == anchorCourse.name.trim())
                    )
            }
        val anchorDate = anchor.toLocalDate()
        val onDate = CourseExpander.occurrences(sem, matching, exceptions, anchorDate, anchorDate)
        if (onDate.isNotEmpty()) {
            val sameSlot = onDate.filter { it.course.id == cid }
            val pool = sameSlot.ifEmpty { onDate }
            return pool.firstOrNull { !it.end.isBefore(anchor) } ?: pool.first()
        }
        return CourseExpander.nextOccurrence(sem, courses, exceptions, cid, anchor.minusSeconds(1))
    }

    /** 使用预构建 [CourseOccurrenceIndex] 判断任务 [task] 是否属于具体课次 [occ]。 */
    fun matchesOccurrence(
        task: Task,
        occ: CourseOccurrence,
        index: CourseOccurrenceIndex?,
        now: LocalDateTime,
    ): Boolean {
        val cid = task.courseId ?: return false
        val cw = task.courseWeek
        if (cw != null) {
            return cid == occ.course.id && cw == occ.originalWeek
        }
        val target = targetOccurrence(task, index, now) ?: return false
        return target.course.id == occ.course.id && target.originalWeek == occ.originalWeek
    }

    /** 判断任务 [task] 是否属于具体课次 [occ]。 */
    fun matchesOccurrence(
        task: Task,
        occ: CourseOccurrence,
        semester: Semester?,
        courses: List<Course>,
        exceptions: List<CourseException>,
        now: LocalDateTime,
    ): Boolean {
        val cid = task.courseId ?: return false
        val cw = task.courseWeek
        if (cw != null) {
            return cid == occ.course.id && cw == occ.originalWeek
        }
        val target = targetOccurrence(task, semester, courses, exceptions, now) ?: return false
        return target.course.id == occ.course.id && target.originalWeek == occ.originalWeek
    }

    /** 使用预构建 [CourseOccurrenceIndex] 列出属于具体课次 [occ] 的顶层任务（默认仅未完成）。 */
    fun forOccurrence(
        tasks: List<Task>,
        index: CourseOccurrenceIndex?,
        occ: CourseOccurrence,
        now: LocalDateTime,
        includeDone: Boolean = false,
    ): List<Task> =
        tasks.filter { t ->
            t.deletedAt == null &&
                t.parentId == null &&
                (includeDone || !t.done) &&
                matchesOccurrence(t, occ, index, now)
        }

    /** 列出属于具体课次 [occ] 的顶层任务（默认仅未完成）。 */
    fun forOccurrence(
        tasks: List<Task>,
        semester: Semester?,
        courses: List<Course>,
        exceptions: List<CourseException>,
        occ: CourseOccurrence,
        now: LocalDateTime,
        includeDone: Boolean = false,
    ): List<Task> {
        var index: CourseOccurrenceIndex? = null
        return tasks.filter { t ->
            if (t.deletedAt != null || t.parentId != null || (!includeDone && t.done)) return@filter false
            val cid = t.courseId ?: return@filter false
            val cw = t.courseWeek
            if (cw != null) {
                cid == occ.course.id && cw == occ.originalWeek
            } else {
                val sem = semester ?: return@filter false
                val idx = index ?: CourseOccurrenceIndex(sem, courses, exceptions).also { index = it }
                matchesOccurrence(t, occ, idx, now)
            }
        }
    }

    /** 批量按目标课次 `(courseId, originalWeek)` 分组顶层课程待办（共享单次 [CourseOccurrenceIndex]）。 */
    fun tasksByOccurrence(
        tasks: List<Task>,
        index: CourseOccurrenceIndex?,
        now: LocalDateTime,
        includeDone: Boolean = false,
    ): Map<Pair<String, Int>, List<Task>> {
        val idx = index ?: return emptyMap()
        val result = HashMap<Pair<String, Int>, MutableList<Task>>()
        for (t in tasks) {
            if (t.deletedAt != null || t.parentId != null) continue
            if (!includeDone && t.done) continue
            if (t.courseId == null) continue
            val occ = targetOccurrence(t, idx, now) ?: continue
            result.getOrPut(occ.course.id to occ.originalWeek) { mutableListOf() }.add(t)
        }
        return result
    }

    /** 统计每个具体课次 `(courseId, originalWeek)` 上的未完成顶层课程待办数（复用预构建 [CourseOccurrenceIndex]）。 */
    fun occurrenceCounts(
        tasks: List<Task>,
        index: CourseOccurrenceIndex?,
        now: LocalDateTime,
    ): Map<Pair<String, Int>, Int> {
        val idx = index ?: return emptyMap()
        val counts = HashMap<Pair<String, Int>, Int>()
        for (t in tasks) {
            if (t.deletedAt != null || t.parentId != null || t.done) continue
            if (t.courseId == null) continue
            val occ = targetOccurrence(t, idx, now) ?: continue
            val occKey = occ.course.id to occ.originalWeek
            counts[occKey] = (counts[occKey] ?: 0) + 1
        }
        return counts
    }

    /** 统计每个具体课次 `(courseId, originalWeek)` 上的未完成顶层课程待办数。 */
    fun occurrenceCounts(
        tasks: List<Task>,
        semester: Semester?,
        courses: List<Course>,
        exceptions: List<CourseException>,
        now: LocalDateTime,
    ): Map<Pair<String, Int>, Int> {
        val sem = semester ?: return emptyMap()
        return occurrenceCounts(tasks, CourseOccurrenceIndex(sem, courses, exceptions), now)
    }

    /** 使用预构建 [CourseOccurrenceIndex] 计算「下节课前」任务的生效截止时间。 */
    fun effectiveDue(
        task: Task,
        index: CourseOccurrenceIndex?,
        now: LocalDateTime,
    ): LocalDateTime? {
        if (task.dueBeforeNextClass && task.courseId != null && index != null) {
            val cw = task.courseWeek
            if (cw != null) {
                return index.occurrence(task.courseId, cw)?.start ?: task.due
            }
            index.nextOccurrence(task.courseId, now)?.let { return it.start }
        }
        return task.due
    }

    /** 关联课程且「下节课前」的任务，截止为该课程指定课次或下一次上课的开始时间。 */
    fun effectiveDue(
        task: Task,
        semester: Semester?,
        courses: List<Course>,
        exceptions: List<CourseException>,
        now: LocalDateTime,
    ): LocalDateTime? {
        if (task.dueBeforeNextClass && task.courseId != null && semester != null) {
            val cw = task.courseWeek
            if (cw != null) {
                return CourseExpander.occurrence(semester, courses, exceptions, task.courseId, cw)?.start ?: task.due
            }
            CourseExpander.nextOccurrence(semester, courses, exceptions, task.courseId, now)?.let { return it.start }
        }
        return task.due
    }

    /** 时间块：结束时间 = 开始 + 预计耗时（未填则用默认分钟数）。 */
    fun blockEnd(
        task: Task,
        defaultMinutes: Int = 30,
    ): LocalDateTime? = task.blockStart?.plusMinutes((task.blockMinutes ?: task.estimateMinutes ?: defaultMinutes).toLong())
}
