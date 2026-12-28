package app.goke.core.recurrence

import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger

/** 课程在某一周某一天的一次具体出现。 */
data class CourseOccurrence(
    val course: Course,
    val week: Int,
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val room: String,
    val rescheduled: Boolean,
    val originalWeek: Int = week,
    val dayOverrideId: String? = null,
)

/** 某一周被单周停课（`ExceptionType.CANCEL`）的课程出现，专供课表恢复条与幽灵卡使用，绝不进入活跃课表展开结果。 */
data class CancelledCourseOccurrence(
    val course: Course,
    val exception: CourseException,
    val week: Int,
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val room: String,
)

/**
 * 面向单次调度/渲染过程的不可变课程出现索引：
 * 一次性预计算 [SemesterCalendar]、有效课程映射、有效例外映射以及经 `promoteExamOccurrences` 归并并排序后的整学期课次，
 * 避免在 `TaskLogic.effectiveDue` / `TaskLogic.forOccurrence` / `TaskLogic.targetOccurrence` 中重复展开整学期课程。
 */
class CourseOccurrenceIndex(
    val semester: Semester,
    courses: List<Course>,
    exceptions: List<CourseException>,
) {
    private data class GroupKey(
        val semesterId: String,
        val trimmedName: String,
    )

    private data class GroupDateKey(
        val group: GroupKey,
        val date: LocalDate,
    )

    val calendar: SemesterCalendar = SemesterCalendar(semester)
    private val semesterEnd: LocalDate = calendar.weekEnd(calendar.totalWeeks)

    private val liveCourseById: Map<String, Course>
    private val coursesByGroup: Map<GroupKey, List<Course>>
    private val exceptionsByKey: Map<Pair<String, Int>, CourseException>
    private val byCourseAndOriginalWeek: Map<Pair<String, Int>, CourseOccurrence>
    private val groupOccurrences: Map<GroupKey, List<CourseOccurrence>>
    private val groupOccurrencesByDate: Map<GroupDateKey, List<CourseOccurrence>>

    init {
        val byId = HashMap<String, Course>(courses.size)
        val byGroup = HashMap<GroupKey, MutableList<Course>>()
        for (c in courses) {
            if (c.deletedAt != null || c.semesterId != semester.id) continue
            byId[c.id] = c
            val gk = GroupKey(c.semesterId, c.name.trim())
            byGroup.getOrPut(gk) { mutableListOf() }.add(c)
        }
        liveCourseById = byId
        coursesByGroup = byGroup

        val exMap = HashMap<Pair<String, Int>, CourseException>(exceptions.size)
        for (ex in exceptions) {
            if (ex.deletedAt != null) continue
            exMap[ex.courseId to ex.week] = ex
        }
        exceptionsByKey = exMap

        val dayOverridesBySource = DayScheduleOverrides.indexBySourceDate(semester.dayOverrides)
        val bySession = HashMap<Pair<String, Int>, CourseOccurrence>()
        val rawByGroup = HashMap<GroupKey, MutableList<CourseOccurrence>>(byGroup.size)
        for ((gk, groupCourses) in byGroup) {
            val raw = mutableListOf<CourseOccurrence>()
            for (c in groupCourses) {
                for (w in c.weeks) {
                    val ex = if (exMap.isEmpty()) null else exMap[c.id to w]
                    val occ = CourseExpander.expandOne(calendar, c, w, ex, dayOverridesBySource) ?: continue
                    bySession[c.id to w] = occ
                    raw.add(occ)
                }
            }
            rawByGroup[gk] = raw
        }
        byCourseAndOriginalWeek = bySession

        val occComparator = compareBy<CourseOccurrence>({ it.start }, { it.course.name })
        val sortedByGroup = HashMap<GroupKey, List<CourseOccurrence>>(rawByGroup.size)
        val byGroupDate = HashMap<GroupDateKey, MutableList<CourseOccurrence>>()
        for ((gk, raw) in rawByGroup) {
            val promoted = CourseExpander.promoteExamOccurrences(raw).sortedWith(occComparator)
            sortedByGroup[gk] = promoted
            for (occ in promoted) {
                byGroupDate.getOrPut(GroupDateKey(gk, occ.date)) { mutableListOf() }.add(occ)
            }
        }
        groupOccurrences = sortedByGroup
        groupOccurrencesByDate = byGroupDate
    }

    /** O(1) 查询课程 [courseId] 在原教学周 [originalWeek] 的具体课次（已取消或不在排课周内返回 null）。 */
    fun occurrence(
        courseId: String,
        originalWeek: Int,
    ): CourseOccurrence? = byCourseAndOriginalWeek[courseId to originalWeek]

    /** O(1) 查询课程 [courseId]（含同学期同名多时段槽位）在指定日期 [date] 的全部已排序课次。 */
    fun occurrencesOnDate(
        courseId: String,
        date: LocalDate,
    ): List<CourseOccurrence> {
        val anchor = liveCourseById[courseId] ?: return emptyList()
        val gk = GroupKey(anchor.semesterId, anchor.name.trim())
        return groupOccurrencesByDate[GroupDateKey(gk, date)].orEmpty()
    }

    /** 二分查找课程 [courseId]（含同学期同名多时段槽位）严格晚于 [after] 且不超过学期末的下一次上课。 */
    fun nextOccurrence(
        courseId: String,
        after: LocalDateTime,
    ): CourseOccurrence? {
        val anchor = liveCourseById[courseId] ?: return null
        val gk = GroupKey(anchor.semesterId, anchor.name.trim())
        val list = groupOccurrences[gk] ?: return null
        if (list.isEmpty()) return null
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].start.isAfter(after)) {
                hi = mid
            } else {
                lo = mid + 1
            }
        }
        if (lo >= list.size) return null
        val candidate = list[lo]
        return if (candidate.date.isAfter(semesterEnd)) null else candidate
    }
}

object CourseExpander {
    internal val expandOneCounter: ThreadLocal<AtomicInteger?> = ThreadLocal()

    /** 统计 [block] 在当前线程执行期间调用单课次展开的次数（用于性能与缓存回归测试）。 */
    fun measureExpansions(block: () -> Unit): Int {
        val prev = expandOneCounter.get()
        val counter = AtomicInteger(0)
        expandOneCounter.set(counter)
        try {
            block()
        } finally {
            if (prev != null) {
                expandOneCounter.set(prev)
            } else {
                expandOneCounter.remove()
            }
        }
        return counter.get()
    }

    /** 展开 [from, to]（含）内所有课程出现，按开始时间排序。课程按「规则」存储，查询时按周展开。 */
    fun occurrences(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        from: LocalDate,
        to: LocalDate,
    ): List<CourseOccurrence> {
        if (from.isAfter(to)) return emptyList()
        val cal = SemesterCalendar(semester)
        val minWeek = cal.weekOf(from)
        val maxWeek = cal.weekOf(to)
        val exByKey = HashMap<Pair<String, Int>, CourseException>()
        val rescheduledOutsideByCourse = HashMap<String, MutableList<Int>>()
        if (exceptions.isNotEmpty()) {
            for (ex in exceptions) {
                if (ex.deletedAt != null) continue
                exByKey[ex.courseId to ex.week] = ex
            }
            for (ex in exByKey.values) {
                if (ex.type == ExceptionType.RESCHEDULE && (ex.week < minWeek || ex.week > maxWeek)) {
                    rescheduledOutsideByCourse.getOrPut(ex.courseId) { mutableListOf() }.add(ex.week)
                }
            }
        }
        val dayOverridesBySource = DayScheduleOverrides.indexBySourceDate(semester.dayOverrides)
        val overrideExtraWeeks = HashSet<Int>()
        if (dayOverridesBySource.isNotEmpty()) {
            for (ov in dayOverridesBySource.values) {
                if (ov.mode != DayScheduleOverrideMode.MOVE) continue
                val targetDate = ov.targetDate ?: continue
                if (!targetDate.isBefore(from) && !targetDate.isAfter(to)) {
                    val sourceWeek = cal.weekOf(ov.sourceDate)
                    if (sourceWeek < minWeek || sourceWeek > maxWeek) {
                        overrideExtraWeeks += sourceWeek
                    }
                }
            }
        }
        val weekSpan = maxWeek - minWeek + 1
        val out = mutableListOf<CourseOccurrence>()
        for (c in courses) {
            if (c.deletedAt != null || c.semesterId != semester.id) continue
            if (weekSpan <= c.weeks.size) {
                for (w in minWeek..maxWeek) {
                    if (w !in c.weeks) continue
                    val ex = if (exByKey.isEmpty()) null else exByKey[c.id to w]
                    val occ = expandOne(cal, c, w, ex, dayOverridesBySource) ?: continue
                    if (occ.date.isBefore(from) || occ.date.isAfter(to)) continue
                    out += occ
                }
                val extraWeeks = rescheduledOutsideByCourse[c.id]
                if (extraWeeks != null) {
                    for (w in extraWeeks) {
                        if (w !in c.weeks) continue
                        val ex = exByKey[c.id to w]
                        val occ = expandOne(cal, c, w, ex, dayOverridesBySource) ?: continue
                        if (occ.date.isBefore(from) || occ.date.isAfter(to)) continue
                        out += occ
                    }
                }
                if (overrideExtraWeeks.isNotEmpty()) {
                    for (w in overrideExtraWeeks) {
                        if (w !in c.weeks) continue
                        if (extraWeeks != null && w in extraWeeks) continue
                        val ex = if (exByKey.isEmpty()) null else exByKey[c.id to w]
                        val occ = expandOne(cal, c, w, ex, dayOverridesBySource) ?: continue
                        if (occ.date.isBefore(from) || occ.date.isAfter(to)) continue
                        out += occ
                    }
                }
            } else {
                for (w in c.weeks) {
                    val inRange = w in minWeek..maxWeek
                    val ex = if (exByKey.isEmpty()) null else exByKey[c.id to w]
                    if (!inRange && ex?.type != ExceptionType.RESCHEDULE && w !in overrideExtraWeeks) continue
                    val occ = expandOne(cal, c, w, ex, dayOverridesBySource) ?: continue
                    if (occ.date.isBefore(from) || occ.date.isAfter(to)) continue
                    out += occ
                }
            }
        }
        return promoteExamOccurrences(out).sortedWith(compareBy({ it.start }, { it.course.name }))
    }

    internal fun expandOne(
        cal: SemesterCalendar,
        c: Course,
        w: Int,
        ex: CourseException?,
        dayOverridesBySource: Map<LocalDate, DayScheduleOverride> = emptyMap(),
    ): CourseOccurrence? {
        expandOneCounter.get()?.incrementAndGet()
        if (ex?.type == ExceptionType.CANCEL) return null
        val isSingleReschedule = ex?.type == ExceptionType.RESCHEDULE
        val sp = if (isSingleReschedule) ex.newStartPeriod ?: c.startPeriod else c.startPeriod
        val ep = if (isSingleReschedule) ex.newEndPeriod ?: c.endPeriod else c.endPeriod
        val week: Int
        val date: LocalDate
        val rescheduled: Boolean
        val dayOverrideId: String?
        if (isSingleReschedule) {
            week = ex.newWeek ?: w
            val dow = ex.newDayOfWeek ?: c.dayOfWeek
            date = cal.dateOf(week, dow)
            rescheduled = true
            dayOverrideId = null
        } else {
            val baseDate = cal.dateOf(w, c.dayOfWeek)
            val dayOverride = if (dayOverridesBySource.isEmpty()) null else dayOverridesBySource[baseDate]
            if (dayOverride != null && dayOverride.appliesTo(c)) {
                when (dayOverride.mode) {
                    DayScheduleOverrideMode.CANCEL -> {
                        return null
                    }

                    DayScheduleOverrideMode.MOVE -> {
                        val targetDate = dayOverride.targetDate ?: return null
                        date = targetDate
                        week = cal.weekOf(targetDate)
                        rescheduled = true
                        dayOverrideId = dayOverride.id
                    }
                }
            } else {
                week = w
                date = baseDate
                rescheduled = false
                dayOverrideId = null
            }
        }
        val useCustomClock =
            !isSingleReschedule ||
                (ex.newStartPeriod == null && ex.newEndPeriod == null)
        val startClock = (if (useCustomClock) c.startTime else null) ?: cal.startTime(sp)
        val endClock = (if (useCustomClock) c.endTime else null) ?: cal.endTime(ep)
        val s = startClock?.let { date.atTime(it) } ?: return null
        val e = endClock?.let { date.atTime(it) } ?: return null
        return CourseOccurrence(
            course = c,
            week = week,
            date = date,
            startPeriod = sp,
            endPeriod = ep,
            start = s,
            end = e,
            room = (if (isSingleReschedule) ex.newRoom else null) ?: c.room,
            rescheduled = rescheduled,
            originalWeek = w,
            dayOverrideId = dayOverrideId,
        )
    }

    /** 展开课程 [courseId] 在原教学周 [originalWeek] 的具体课次（已取消或不在排课周内返回 null）。 */
    fun occurrence(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        courseId: String,
        originalWeek: Int,
    ): CourseOccurrence? {
        val c =
            courses.firstOrNull {
                it.id == courseId && it.deletedAt == null && it.semesterId == semester.id && originalWeek in it.weeks
            } ?: return null
        val ex =
            exceptions
                .lastOrNull { it.deletedAt == null && it.courseId == c.id && it.week == originalWeek }
        val dayOverridesBySource = DayScheduleOverrides.indexBySourceDate(semester.dayOverrides)
        return expandOne(SemesterCalendar(semester), c, originalWeek, ex, dayOverridesBySource)
    }

    /** 将同一天同课程且时间/节次重叠的常规课次提升并归并到考试层，消除随堂考与常规课的假性时间冲突。 */
    internal fun promoteExamOccurrences(out: List<CourseOccurrence>): List<CourseOccurrence> {
        val exams = out.filter { it.course.isExam }
        if (exams.isEmpty()) return out
        val examRooms = MutableList(exams.size) { exams[it].room }
        val suppressedIndices = HashSet<Int>()
        for ((idx, occ) in out.withIndex()) {
            if (occ.course.isExam) continue
            val examIdx =
                exams.indexOfFirst { e ->
                    e.date == occ.date &&
                        JxfwSync.isSameCourseForExam(e.course.name, occ.course.name) &&
                        ((occ.start < e.end && e.start < occ.end) || (occ.startPeriod <= e.endPeriod && e.startPeriod <= occ.endPeriod))
                }
            if (examIdx >= 0) {
                suppressedIndices += idx
                if (examRooms[examIdx].isBlank() && occ.room.isNotBlank()) {
                    examRooms[examIdx] = occ.room
                }
            }
        }
        if (suppressedIndices.isEmpty()) return out
        var nextExamIdx = 0
        val result = ArrayList<CourseOccurrence>(out.size - suppressedIndices.size)
        for ((idx, occ) in out.withIndex()) {
            if (idx in suppressedIndices) continue
            if (occ.course.isExam) {
                val room = examRooms[nextExamIdx++]
                result += if (room != occ.room) occ.copy(room = room) else occ
            } else {
                result += occ
            }
        }
        return result
    }

    fun occurrencesInWeek(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        week: Int,
    ): List<CourseOccurrence> {
        val cal = SemesterCalendar(semester)
        return occurrences(semester, courses, exceptions, cal.weekStart(week), cal.weekEnd(week))
    }

    /**
     * 查询指定学期与教学周内所有生效的 `ExceptionType.CANCEL` 停课记录，按原排课日期、节次与名称排序。
     * 与 [occurrences] / [occurrencesInWeek] 完全隔离，确保提醒、小组件、日历同步与冲突检查保持仅含活跃课次。
     */
    fun cancelledInWeek(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        week: Int,
    ): List<CancelledCourseOccurrence> {
        if (exceptions.isEmpty()) return emptyList()
        val cal = SemesterCalendar(semester)
        val exByCourse = HashMap<String, CourseException>()
        for (ex in exceptions) {
            if (ex.deletedAt != null || ex.week != week) continue
            exByCourse[ex.courseId] = ex
        }
        if (exByCourse.isEmpty()) return emptyList()
        val out = mutableListOf<CancelledCourseOccurrence>()
        for (c in courses) {
            if (c.deletedAt != null || c.semesterId != semester.id) continue
            if (week !in c.weeks) continue
            val ex = exByCourse[c.id] ?: continue
            if (ex.type != ExceptionType.CANCEL) continue
            val date = cal.dateOf(week, c.dayOfWeek)
            val startClock = c.startTime ?: cal.startTime(c.startPeriod) ?: continue
            val endClock = c.endTime ?: cal.endTime(c.endPeriod) ?: continue
            out +=
                CancelledCourseOccurrence(
                    course = c,
                    exception = ex,
                    week = week,
                    date = date,
                    startPeriod = c.startPeriod,
                    endPeriod = c.endPeriod,
                    start = date.atTime(startClock),
                    end = date.atTime(endClock),
                    room = c.room,
                )
        }
        return out.sortedWith(compareBy({ it.date }, { it.startPeriod }, { it.endPeriod }, { it.course.name }))
    }

    /** 某课程下一次上课（严格晚于 after），自动归并同学期同名的多时段课程。 */
    fun nextOccurrence(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        courseId: String,
        after: LocalDateTime,
    ): CourseOccurrence? {
        val cal = SemesterCalendar(semester)
        val anchor = courses.firstOrNull { it.id == courseId && it.deletedAt == null }
        val matching =
            courses.filter { c ->
                c.id == courseId ||
                    (anchor != null && c.deletedAt == null && c.semesterId == anchor.semesterId && c.name.trim() == anchor.name.trim())
            }
        val list =
            occurrences(
                semester,
                matching,
                exceptions,
                after.toLocalDate(),
                cal.weekEnd(cal.totalWeeks),
            )
        return list.firstOrNull { it.start.isAfter(after) }
    }
}
