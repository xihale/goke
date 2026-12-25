package app.goke.core.workstudy

import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** 单次本地排班课次展开结果。 */
data class LocalShiftOccurrence(
    val courseId: String,
    val week: Int,
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val hours: Double,
    val worked: Boolean = false,
)

/** 单月本地排班工时与薪酬汇总（区分已上工与本月预计）。 */
data class WorkStudyMonthSummary(
    val month: YearMonth,
    val shifts: List<LocalShiftOccurrence>,
    val workedHours: Double,
    val workedWage: Double,
    val totalHours: Double,
    val hourlyWage: Double,
    val estimatedWage: Double,
)

/** 待提交到勤工俭学系统的单日工时计划条目。 */
data class PlannedTimesheetEntry(
    val workDate: String,
    val timeSequence: List<String>,
    val hours: Double,
    val evaluation: String = WorkStudyLogic.DEFAULT_EVALUATION,
)

/** 本地「排班」快照变化摘要，用于驱动本地 → 云端双向同步钩子。 */
data class LocalShiftDelta(
    /** 新增、恢复或同日增班的日期集合。 */
    val addedDates: Set<LocalDate> = emptySet(),
    /** 变更前有排班、变更后当天已彻底无排班的日期集合。 */
    val emptiedDates: Set<LocalDate> = emptySet(),
) {
    val isEmpty: Boolean get() = addedDates.isEmpty() && emptiedDates.isEmpty()

    val affectedMonths: Set<YearMonth>
        get() = (addedDates + emptiedDates).mapTo(linkedSetOf()) { YearMonth.from(it) }
}

/** 单月本地 → 云端增量同步计划（只补报缺失日期 + 仅删除本地已彻底清空的远端记录，绝不覆盖已有记录）。 */
data class BidirectionalPushPlan(
    val toSubmit: List<PlannedTimesheetEntry> = emptyList(),
    val toDeleteIds: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = toSubmit.isEmpty() && toDeleteIds.isEmpty()
}

/** 本地与云端月度总工时对比结果。 */
data class WorkStudyHoursDiff(
    val remoteHours: Double,
    val localHours: Double,
    val isMatched: Boolean,
)

/**
 * 勤工俭学纯领域逻辑：本地排班月度工时/金额统计（已上工 + 本月预计），
 * 以及本地排班转工时报送计划（可选按「1 节 = 1 小时」前后对称扩充时段）。
 */
object WorkStudyLogic {
    const val DEFAULT_COURSE_TITLE: String = "排班"
    const val DEFAULT_EVALUATION: String = "well"
    const val HOURS_EPSILON: Double = 1e-4

    private val HHMM_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** 识别排班课程：优先按 [Course.isShift]（`EventKind.SHIFT`），并兼容旧版名称包含「排班」的课程。 */
    fun isShiftCourse(
        course: Course,
        fallbackKeyword: String = DEFAULT_COURSE_TITLE,
    ): Boolean =
        course.isShift ||
            (fallbackKeyword.isNotBlank() && course.name.contains(fallbackKeyword, ignoreCase = true))

    /** 严格推送闸门：仅当本地工时严格大于云端工时时允许推送。 */
    fun canPushToCloud(
        localHours: Double,
        remoteHours: Double,
    ): Boolean = localHours > remoteHours + HOURS_EPSILON

    /**
     * 汇总 [month] 内当前学期的本地排班（支持 [Course.isShift] 以及名称包含 [courseTitle] 的旧排班）。
     *
     * - [now] 用于区分「已上工」（结束时间 <= now）与「本月预计」（整月全部排班）。
     * - [onePeriodOneHour] 为 false（默认）时按课表实际起止分钟数折算；
     *   为 true（特殊班种手动开启）时按 `1 节课 = 1 小时` 计工时。
     */
    fun summarizeMonth(
        snapshot: Snapshot,
        month: YearMonth,
        hourlyWage: Double,
        courseTitle: String = DEFAULT_COURSE_TITLE,
        onePeriodOneHour: Boolean = false,
        now: LocalDateTime = LocalDateTime.now(),
    ): WorkStudyMonthSummary {
        val live = snapshot.live()
        val semester = live.currentSemester
        val keyword = courseTitle.trim()
        if (semester == null) {
            return WorkStudyMonthSummary(
                month = month,
                shifts = emptyList(),
                workedHours = 0.0,
                workedWage = 0.0,
                totalHours = 0.0,
                hourlyWage = hourlyWage,
                estimatedWage = 0.0,
            )
        }

        val matchingCourses =
            live.courses.filter { c ->
                c.semesterId == semester.id && isShiftCourse(c, keyword)
            }
        if (matchingCourses.isEmpty()) {
            return WorkStudyMonthSummary(
                month = month,
                shifts = emptyList(),
                workedHours = 0.0,
                workedWage = 0.0,
                totalHours = 0.0,
                hourlyWage = hourlyWage,
                estimatedWage = 0.0,
            )
        }

        val occurrences =
            CourseExpander.occurrences(
                semester = semester,
                courses = matchingCourses,
                exceptions = live.exceptions,
                from = month.atDay(1),
                to = month.atEndOfMonth(),
            )

        var workedHours = 0.0
        var totalHours = 0.0
        val shifts =
            occurrences.mapNotNull { occ ->
                val startTime = occ.start.toLocalTime()
                val endTime = occ.end.toLocalTime()
                val literalMinutes = Duration.between(startTime, endTime).toMinutes()
                if (literalMinutes <= 0L) return@mapNotNull null
                val hours =
                    if (onePeriodOneHour) {
                        (occ.endPeriod - occ.startPeriod + 1).coerceAtLeast(0).toDouble()
                    } else {
                        literalMinutes / 60.0
                    }
                if (hours <= 0.0) return@mapNotNull null
                val isWorked = !LocalDateTime.of(occ.date, endTime).isAfter(now)
                totalHours += hours
                if (isWorked) workedHours += hours
                LocalShiftOccurrence(
                    courseId = occ.course.id,
                    week = occ.originalWeek,
                    date = occ.date,
                    startPeriod = occ.startPeriod,
                    endPeriod = occ.endPeriod,
                    startTime = startTime,
                    endTime = endTime,
                    hours = hours,
                    worked = isWorked,
                )
            }

        return WorkStudyMonthSummary(
            month = month,
            shifts = shifts,
            workedHours = workedHours,
            workedWage = workedHours * hourlyWage,
            totalHours = totalHours,
            hourlyWage = hourlyWage,
            estimatedWage = totalHours * hourlyWage,
        )
    }

    /**
     * 将月度本地排班按日合并为待报送条目，自动跳过 [existingDates] 中已有记录的日期。
     *
     * - [onePeriodOneHour] 为 false 时直接使用课表实际起止时间。
     * - [onePeriodOneHour] 为 true 时，将每段排班前后对称扩充至 `节次数 × 60 分钟`
     *   （例如 3 节课 13:45-16:05 共 140 分钟 → 前后各扩 20 分钟为 13:25-16:25，恰好 3 小时），
     *   同时避免与当天前一段重叠并限制在 00:00–23:59 内。
     */
    fun planFromLocalShifts(
        summary: WorkStudyMonthSummary,
        existingDates: Set<String> = emptySet(),
        evaluation: String = DEFAULT_EVALUATION,
        onePeriodOneHour: Boolean = false,
        onlyWorked: Boolean = false,
        maxDate: LocalDate? = null,
    ): List<PlannedTimesheetEntry> {
        val skippedDates = existingDates.map { it.trim() }.toSet()
        return summary.shifts
            .filter { shift ->
                (maxDate == null || !shift.date.isAfter(maxDate)) &&
                    (!onlyWorked || shift.worked)
            }.groupBy { it.date.toString() }
            .entries
            .filter { (workDate, _) -> workDate !in skippedDates }
            .sortedBy { it.key }
            .map { (workDate, dayShifts) ->
                val sorted = dayShifts.sortedWith(compareBy({ it.startTime }, { it.startPeriod }))
                if (!onePeriodOneHour) {
                    val minutes = sorted.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                    val sequence =
                        sorted.map { "${it.startTime.format(HHMM_FORMAT)} - ${it.endTime.format(HHMM_FORMAT)}" }
                    PlannedTimesheetEntry(
                        workDate = workDate,
                        timeSequence = sequence,
                        hours = minutes / 60.0,
                        evaluation = evaluation,
                    )
                } else {
                    var prevEndMin = 0L
                    var totalMinutes = 0L
                    val maxMin = 23 * 60 + 59L
                    val sequence =
                        sorted.map { shift ->
                            val startMin = shift.startTime.hour * 60L + shift.startTime.minute
                            val endMin = shift.endTime.hour * 60L + shift.endTime.minute
                            val actualMin = (endMin - startMin).coerceAtLeast(0L)
                            val targetMin = ((shift.endPeriod - shift.startPeriod + 1) * 60L).coerceAtLeast(actualMin)
                            val deficit = (targetMin - actualMin).coerceAtLeast(0L)
                            val padBefore = deficit / 2L
                            var expandedStart = (startMin - padBefore).coerceAtLeast(prevEndMin)
                            if (expandedStart + targetMin > maxMin) {
                                expandedStart = (maxMin - targetMin).coerceAtLeast(prevEndMin)
                            }
                            val expandedEnd = (expandedStart + targetMin).coerceAtMost(maxMin)
                            prevEndMin = expandedEnd
                            totalMinutes += (expandedEnd - expandedStart).coerceAtLeast(0L)
                            val s = LocalTime.of((expandedStart / 60).toInt(), (expandedStart % 60).toInt())
                            val e = LocalTime.of((expandedEnd / 60).toInt(), (expandedEnd % 60).toInt())
                            "${s.format(HHMM_FORMAT)} - ${e.format(HHMM_FORMAT)}"
                        }
                    PlannedTimesheetEntry(
                        workDate = workDate,
                        timeSequence = sequence,
                        hours = totalMinutes / 60.0,
                        evaluation = evaluation,
                    )
                }
            }
    }

    /**
     * 对比前后两份快照中的本地排班展开结果，识别新增日期与已彻底清空的日期。
     * 若当前学期切换或任一快照无学期，返回空变化（绝不把切学期误判为批量删除）。
     */
    fun diffLocalShiftSnapshots(
        before: Snapshot,
        after: Snapshot,
        courseTitle: String = DEFAULT_COURSE_TITLE,
    ): LocalShiftDelta {
        if (
            before === after ||
            (
                before.semesters === after.semesters &&
                    before.courses === after.courses &&
                    before.exceptions === after.exceptions
            )
        ) {
            return LocalShiftDelta()
        }
        val beforeLive = before.live()
        val afterLive = after.live()
        val beforeSem = beforeLive.currentSemester ?: return LocalShiftDelta()
        val afterSem = afterLive.currentSemester ?: return LocalShiftDelta()
        if (beforeSem.id != afterSem.id) return LocalShiftDelta()
        val keyword = courseTitle.trim()

        val beforeCal = SemesterCalendar(beforeSem)
        val afterCal = SemesterCalendar(afterSem)
        val from = minOf(beforeCal.weekStart(1), afterCal.weekStart(1))
        val to =
            maxOf(
                beforeCal.weekEnd(beforeSem.totalWeeks.coerceAtLeast(1)),
                afterCal.weekEnd(afterSem.totalWeeks.coerceAtLeast(1)),
            )

        val beforeByDate = expandShiftDates(beforeLive, beforeSem, keyword, from, to)
        val afterByDate = expandShiftDates(afterLive, afterSem, keyword, from, to)

        val addedDates = linkedSetOf<LocalDate>()
        for ((date, afterCount) in afterByDate) {
            val beforeCount = beforeByDate[date] ?: 0
            if (beforeCount == 0 || afterCount > beforeCount) {
                addedDates += date
            }
        }
        val emptiedDates =
            beforeByDate.keys
                .filterTo(linkedSetOf()) { it !in afterByDate }
        return LocalShiftDelta(addedDates = addedDates, emptiedDates = emptiedDates)
    }

    private fun expandShiftDates(
        live: Snapshot,
        semester: Semester,
        keyword: String,
        from: LocalDate,
        to: LocalDate,
    ): Map<LocalDate, Int> {
        val matching =
            live.courses.filter { c ->
                c.semesterId == semester.id && isShiftCourse(c, keyword)
            }
        if (matching.isEmpty()) return emptyMap()
        val occs = CourseExpander.occurrences(semester, matching, live.exceptions, from, to)
        val counts = LinkedHashMap<LocalDate, Int>()
        for (occ in occs) {
            val literalMinutes = Duration.between(occ.start.toLocalTime(), occ.end.toLocalTime()).toMinutes()
            if (literalMinutes <= 0L) continue
            counts[occ.date] = (counts[occ.date] ?: 0) + 1
        }
        return counts
    }

    /**
     * 基于最新快照、变化量 [delta] 与实时拉取的远端月度记录 [remoteItems]，规划本地 → 云端增量同步动作（严格单调追加）：
     * - 仅当本月截至 [today] 的本地工时严格大于远端工时（[canPushToCloud]）时，
     *   才提交 [delta.addedDates] 中截至 [today] 且远端缺失的日期（绝不覆盖已有远端日期）；
     * - 绝不自动删除或篡改云端已有记录（若本地请假导致工时低于云端，保留云端原样并由界面安静提示）。
     */
    fun planLocalToCloudSync(
        snapshot: Snapshot,
        month: YearMonth,
        delta: LocalShiftDelta,
        remoteItems: List<WorkStudyTimesheetItem>,
        hourlyWage: Double,
        onePeriodOneHour: Boolean = false,
        today: LocalDate = LocalDate.now(),
        courseTitle: String = DEFAULT_COURSE_TITLE,
        remoteTotalHours: Double = remoteItems.sumOf { it.workingHours },
        balancePolicy: WorkStudyPolicy = WorkStudyPolicy(enabled = false),
        carryInMinutes: Int = 0,
    ): BidirectionalPushPlan {
        val summary =
            summarizeMonth(
                snapshot = snapshot,
                month = month,
                hourlyWage = hourlyWage,
                courseTitle = courseTitle,
                onePeriodOneHour = onePeriodOneHour,
            )
        if (!WorkStudyBalancePlanner.isSafeForSilentSync(summary, remoteItems, carryInMinutes, onePeriodOneHour, balancePolicy, today)) {
            return BidirectionalPushPlan(toSubmit = emptyList(), toDeleteIds = emptyList())
        }
        val remoteDates = remoteItems.map { it.workDate.trim() }.toSet()

        val localHoursUpToToday =
            summary.shifts
                .filter { !it.date.isAfter(today) }
                .sumOf { it.hours }
        val addedInMonth =
            delta.addedDates
                .asSequence()
                .filter { YearMonth.from(it) == month && !it.isAfter(today) }
                .map { it.toString() }
                .toSet()
        val toSubmit =
            if (addedInMonth.isEmpty() || !canPushToCloud(localHoursUpToToday, remoteTotalHours)) {
                emptyList()
            } else {
                planFromLocalShifts(
                    summary = summary,
                    existingDates = remoteDates,
                    onePeriodOneHour = onePeriodOneHour,
                    maxDate = today,
                ).filter { it.workDate in addedInMonth }
            }

        return BidirectionalPushPlan(
            toSubmit = toSubmit,
            toDeleteIds = emptyList(),
        )
    }

    /** 对比云端月度总工时与本地统计（已上工或整月预计任一吻合即视为一致）。 */
    fun compareWithRemote(
        summary: WorkStudyMonthSummary,
        remoteHours: Double,
    ): WorkStudyHoursDiff {
        val matchesWorked = abs(remoteHours - summary.workedHours) < 0.05
        val matchesTotal = abs(remoteHours - summary.totalHours) < 0.05
        val matched = matchesWorked || matchesTotal
        val localRef =
            when {
                matchesTotal -> summary.totalHours
                matchesWorked -> summary.workedHours
                summary.workedHours > 0.0 || summary.totalHours == 0.0 -> summary.workedHours
                else -> summary.totalHours
            }
        return WorkStudyHoursDiff(
            remoteHours = remoteHours,
            localHours = localRef,
            isMatched = matched,
        )
    }
}
