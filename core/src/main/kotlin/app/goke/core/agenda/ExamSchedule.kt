package app.goke.core.agenda

import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

enum class ExamSourceKind {
    COURSE,
    EVENT,
    TASK,
}

enum class ExamStatus {
    IN_PROGRESS,
    UPCOMING,
    DEFERRED,
    FINISHED,
}

/** 考试安排展示条目（汇聚课程考试、日程考试与考试待办，支持缓考识别与状态分组）。 */
data class ExamEntry(
    val key: String,
    val sourceKind: ExamSourceKind,
    val sourceId: String,
    val semesterId: String?,
    val rawTitle: String,
    val title: String,
    val badge: String,
    val isScheduledDeferredSitting: Boolean,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val week: Int?,
    val room: String,
    val seat: String?,
    val note: String,
    val teacher: String,
    val status: ExamStatus,
    val deferredByGrade: Boolean,
    val deferredManual: Boolean,
) {
    val isDeferred: Boolean get() = status == ExamStatus.DEFERRED
    val isFinished: Boolean get() = status == ExamStatus.FINISHED
    val isUpcomingOrInProgress: Boolean get() = status == ExamStatus.UPCOMING || status == ExamStatus.IN_PROGRESS
}

/** 考试安排聚合结果（已按待考、缓考、已考完分好组并排好序）。 */
data class ExamScheduleState(
    val upcoming: List<ExamEntry> = emptyList(),
    val deferred: List<ExamEntry> = emptyList(),
    val finished: List<ExamEntry> = emptyList(),
) {
    val totalCount: Int get() = upcoming.size + deferred.size + finished.size
    val isEmpty: Boolean get() = totalCount == 0
    val nextExam: ExamEntry? get() = upcoming.firstOrNull()
}

object ExamSchedule {
    private data class RawExam(
        val key: String,
        val sourceKind: ExamSourceKind,
        val sourceId: String,
        val semesterId: String?,
        val rawTitle: String,
        val title: String,
        val badge: String,
        val isScheduledDeferredSitting: Boolean,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val week: Int?,
        val room: String,
        val seat: String?,
        val note: String,
        val teacher: String,
    )

    /** 收集并分组当前快照中的考试安排；[semesterId] 非空时仅包含该学期的考试课程（日程/待办按日期归属）。 */
    fun build(
        snap: Snapshot,
        now: LocalDateTime,
        grades: List<JxfwGrade> = emptyList(),
        manualDeferredKeys: Set<String> = emptySet(),
        dismissedAutoDeferredKeys: Set<String> = emptySet(),
        semesterId: String? = null,
        fallbackBadge: String = "考试",
    ): ExamScheduleState {
        val raw = collectRaw(snap, semesterId, fallbackBadge)
        if (raw.isEmpty()) return ExamScheduleState()

        val activeDeferredGradeCourses = activeDeferredGradeCourseNames(grades)
        val latestStartByCourse = HashMap<String, LocalDateTime>()
        for (item in raw) {
            val norm = JxfwSync.normalizeCourseNameForExam(item.rawTitle)
            if (norm.isNotEmpty()) {
                val prev = latestStartByCourse[norm]
                if (prev == null || item.start.isAfter(prev)) {
                    latestStartByCourse[norm] = item.start
                }
            }
        }

        val upcoming = ArrayList<ExamEntry>()
        val deferred = ArrayList<ExamEntry>()
        val finished = ArrayList<ExamEntry>()

        for (item in raw) {
            val norm = JxfwSync.normalizeCourseNameForExam(item.rawTitle)
            val hasLaterExam = norm.isNotEmpty() && latestStartByCourse[norm]?.isAfter(item.start) == true
            val deferredManual = item.key in manualDeferredKeys
            val deferredByGrade =
                !item.isScheduledDeferredSitting &&
                    norm.isNotEmpty() &&
                    norm in activeDeferredGradeCourses &&
                    !hasLaterExam &&
                    item.key !in dismissedAutoDeferredKeys

            val status =
                when {
                    deferredManual || deferredByGrade -> ExamStatus.DEFERRED
                    !now.isBefore(item.start) && now.isBefore(item.end) -> ExamStatus.IN_PROGRESS
                    now.isBefore(item.start) -> ExamStatus.UPCOMING
                    else -> ExamStatus.FINISHED
                }

            val entry =
                ExamEntry(
                    key = item.key,
                    sourceKind = item.sourceKind,
                    sourceId = item.sourceId,
                    semesterId = item.semesterId,
                    rawTitle = item.rawTitle,
                    title = item.title,
                    badge = item.badge,
                    isScheduledDeferredSitting = item.isScheduledDeferredSitting,
                    start = item.start,
                    end = item.end,
                    week = item.week,
                    room = item.room,
                    seat = item.seat,
                    note = item.note,
                    teacher = item.teacher,
                    status = status,
                    deferredByGrade = deferredByGrade,
                    deferredManual = deferredManual,
                )

            when (status) {
                ExamStatus.IN_PROGRESS, ExamStatus.UPCOMING -> upcoming += entry
                ExamStatus.DEFERRED -> deferred += entry
                ExamStatus.FINISHED -> finished += entry
            }
        }

        upcoming.sortWith(compareBy<ExamEntry> { it.start }.thenBy { it.title })
        deferred.sortWith(compareByDescending<ExamEntry> { it.start }.thenBy { it.title })
        finished.sortWith(compareByDescending<ExamEntry> { it.end }.thenBy { it.title })

        return ExamScheduleState(
            upcoming = upcoming,
            deferred = deferred,
            finished = finished,
        )
    }

    /** 列出快照中有考试课程的学期（按开学日期降序）。 */
    fun semestersWithExams(snap: Snapshot): List<Semester> {
        val semIds =
            snap.courses
                .asSequence()
                .filter { it.deletedAt == null && it.isExam }
                .map { it.semesterId }
                .toHashSet()
        return snap.semesters
            .filter { it.deletedAt == null && it.id in semIds }
            .sortedByDescending { it.week1Monday }
    }

    /** 计算距考试开始日期的天数差（今天为 0，明天为 1）。 */
    fun daysUntil(
        now: LocalDateTime,
        examStart: LocalDateTime,
    ): Long = ChronoUnit.DAYS.between(now.toLocalDate(), examStart.toLocalDate())

    private fun activeDeferredGradeCourseNames(grades: List<JxfwGrade>): Set<String> {
        if (grades.isEmpty()) return emptySet()
        val superseded = JxfwParse.supersededGradeKeys(grades)
        val out = HashSet<String>()
        for (g in grades) {
            if (g.filterKey in superseded) continue
            if (JxfwParse.isDeferredGrade(g)) {
                val norm = JxfwSync.normalizeCourseNameForExam(g.name)
                if (norm.isNotEmpty()) out += norm
            }
        }
        return out
    }

    private fun collectRaw(
        snap: Snapshot,
        semesterId: String?,
        fallbackBadge: String,
    ): List<RawExam> {
        val out = ArrayList<RawExam>()
        val semesters =
            snap.semesters.filter {
                it.deletedAt == null && (semesterId == null || it.id == semesterId)
            }
        val activeCourses = snap.courses.filter { it.deletedAt == null }
        val activeExceptions = snap.exceptions.filter { it.deletedAt == null }

        for (sem in semesters) {
            val semExamCourses = activeCourses.filter { it.semesterId == sem.id && it.isExam }
            if (semExamCourses.isEmpty()) continue
            val cal = SemesterCalendar(sem)
            val allWeeks = semExamCourses.flatMap { it.weeks }
            val minWeek = (allWeeks.minOrNull() ?: 1).coerceAtMost(1)
            val maxWeek = (allWeeks.maxOrNull() ?: sem.totalWeeks).coerceAtLeast(sem.totalWeeks)
            val from = cal.weekStart(minWeek)
            val to = cal.weekEnd(maxWeek)
            val occs =
                CourseExpander
                    .occurrences(sem, semExamCourses, activeExceptions, from, to)
                    .filter { it.course.isExam }
            for (occ in occs) {
                val c = occ.course
                val display = JxfwSync.splitExamDisplay(c.name, fallbackBadge)
                val scheduledDeferred = isDeferredSittingText(c.name, c.note, display.badgeShort)
                out +=
                    RawExam(
                        key = "course:${c.id}:${occ.originalWeek}",
                        sourceKind = ExamSourceKind.COURSE,
                        sourceId = c.id,
                        semesterId = sem.id,
                        rawTitle = c.name,
                        title = display.title,
                        badge = display.badgeShort,
                        isScheduledDeferredSitting = scheduledDeferred,
                        start = occ.start,
                        end = occ.end,
                        week = occ.week,
                        room = occ.room.trim(),
                        seat = JxfwSync.extractExamSeat(c.note),
                        note = c.note.trim(),
                        teacher = c.teacher.trim(),
                    )
            }
        }

        // 日程考试与手动考试待办（仅在「全部」或归属所选学期日期范围内展示）
        val semRanges =
            if (semesterId == null) {
                null
            } else {
                semesters.firstOrNull()?.let { sem ->
                    val cal = SemesterCalendar(sem)
                    cal.weekStart(1) to cal.weekEnd(sem.totalWeeks)
                }
            }

        for (e in snap.events) {
            if (e.deletedAt != null || e.kind != EventKind.EXAM) continue
            if (semRanges != null) {
                val d = e.start.toLocalDate()
                if (d.isBefore(semRanges.first) || d.isAfter(semRanges.second)) continue
            }
            val display = JxfwSync.splitExamDisplay(e.title, fallbackBadge)
            out +=
                RawExam(
                    key = "event:${e.id}",
                    sourceKind = ExamSourceKind.EVENT,
                    sourceId = e.id,
                    semesterId = semesterId,
                    rawTitle = e.title,
                    title = display.title,
                    badge = display.badgeShort,
                    isScheduledDeferredSitting = isDeferredSittingText(e.title, e.note, display.badgeShort),
                    start = e.start,
                    end = e.end,
                    week = null,
                    room = e.location.trim(),
                    seat = JxfwSync.extractExamSeat(e.note),
                    note = e.note.trim(),
                    teacher = "",
                )
        }

        for (t in snap.tasks) {
            if (t.deletedAt != null || !t.isExam || t.dropped) continue
            val start: LocalDateTime
            val end: LocalDateTime
            when {
                t.blockStart != null -> {
                    start = t.blockStart
                    end = t.blockStart.plusMinutes((t.blockMinutes ?: 120).coerceAtLeast(1).toLong())
                }

                t.due != null -> {
                    start = t.due
                    end = if (t.dueHasTime) t.due.plusMinutes(120) else t.due.toLocalDate().atTime(LocalTime.of(23, 59))
                }

                t.startDate != null -> {
                    start = t.startDate.atStartOfDay()
                    end = t.startDate.atTime(LocalTime.of(23, 59))
                }

                else -> {
                    continue
                }
            }
            if (semRanges != null) {
                val d = start.toLocalDate()
                if (d.isBefore(semRanges.first) || d.isAfter(semRanges.second)) continue
            }
            val display = JxfwSync.splitExamDisplay(t.title, fallbackBadge)
            out +=
                RawExam(
                    key = "task:${t.id}",
                    sourceKind = ExamSourceKind.TASK,
                    sourceId = t.id,
                    semesterId = semesterId,
                    rawTitle = t.title,
                    title = display.title,
                    badge = display.badgeShort,
                    isScheduledDeferredSitting = isDeferredSittingText(t.title, t.note, display.badgeShort),
                    start = start,
                    end = end,
                    week = null,
                    room = t.extra["location"].orEmpty().trim(),
                    seat = JxfwSync.extractExamSeat(t.note),
                    note = t.note.trim(),
                    teacher = "",
                )
        }

        return out
    }

    private fun isDeferredSittingText(
        rawTitle: String,
        note: String,
        badgeShort: String,
    ): Boolean = badgeShort == "缓考" || rawTitle.contains("缓考") || note.contains("缓考")
}
