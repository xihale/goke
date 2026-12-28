package app.goke.core.recurrence

import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import java.time.LocalDate

enum class DayOverrideValidationError {
    MISSING_TARGET_DATE,
    SAME_SOURCE_AND_TARGET,
    DUPLICATE_SOURCE_DATE,
    CIRCULAR_OVERRIDE,
}

data class DayOverrideConflict(
    val moved: CourseOccurrence,
    val existing: CourseOccurrence,
)

data class DayOverridePreview(
    val validationError: DayOverrideValidationError?,
    val affectedOccurrences: List<CourseOccurrence>,
    val targetExistingOccurrences: List<CourseOccurrence>,
    val conflicts: List<DayOverrideConflict>,
    val skippedByExceptionCount: Int,
    val excludedExamOrShiftCount: Int,
) {
    val isValid: Boolean
        get() = validationError == null
}

object DayScheduleOverrides {
    /** 建立按原日期索引的映射；若存在重复原日期，保留后者。 */
    fun indexBySourceDate(overrides: List<DayScheduleOverride>): Map<LocalDate, DayScheduleOverride> {
        if (overrides.isEmpty()) return emptyMap()
        val map = LinkedHashMap<LocalDate, DayScheduleOverride>(overrides.size)
        for (ov in overrides) {
            map[ov.sourceDate] = ov
        }
        return map
    }

    /**
     * 校验候选 [candidate] 相对已有 [existing] 是否合法：
     * - `MOVE` 必须具备目标日期且不能与原日期相同
     * - 同一原日期不可重复配置规则（同 id 编辑除外）
     * - `MOVE` 映射链不可形成环（如 A→B 且 B→A，或 A→B→C→A）
     */
    fun validate(
        existing: List<DayScheduleOverride>,
        candidate: DayScheduleOverride,
    ): DayOverrideValidationError? {
        if (candidate.mode == DayScheduleOverrideMode.MOVE) {
            val target = candidate.targetDate ?: return DayOverrideValidationError.MISSING_TARGET_DATE
            if (target == candidate.sourceDate) return DayOverrideValidationError.SAME_SOURCE_AND_TARGET
        }

        val others = existing.filter { it.id != candidate.id }
        if (others.any { it.sourceDate == candidate.sourceDate }) {
            return DayOverrideValidationError.DUPLICATE_SOURCE_DATE
        }

        if (candidate.mode == DayScheduleOverrideMode.MOVE) {
            val moveMap = HashMap<LocalDate, LocalDate>(others.size + 1)
            for (ov in others) {
                if (ov.mode == DayScheduleOverrideMode.MOVE && ov.targetDate != null) {
                    moveMap[ov.sourceDate] = ov.targetDate
                }
            }
            moveMap[candidate.sourceDate] = candidate.targetDate!!
            if (hasCycle(moveMap)) {
                return DayOverrideValidationError.CIRCULAR_OVERRIDE
            }
        }

        return null
    }

    private fun hasCycle(moveMap: Map<LocalDate, LocalDate>): Boolean {
        val state = HashMap<LocalDate, Int>(moveMap.size) // 1 = visiting, 2 = visited
        for (start in moveMap.keys) {
            if (state[start] == 2) continue
            var cur: LocalDate? = start
            val path = ArrayList<LocalDate>()
            while (cur != null) {
                when (state[cur]) {
                    1 -> {
                        return true
                    }

                    2 -> {
                        break
                    }

                    else -> {
                        state[cur] = 1
                        path.add(cur)
                        cur = moveMap[cur]
                    }
                }
            }
            for (node in path) {
                state[node] = 2
            }
        }
        return false
    }

    /** 预览新增/应用 [candidate] 后对原日期课程、目标日期冲突及跳过项的影响。 */
    fun preview(
        semester: Semester,
        courses: List<Course>,
        exceptions: List<CourseException>,
        candidate: DayScheduleOverride,
    ): DayOverridePreview {
        val validationError = validate(semester.dayOverrides, candidate)
        val cal = SemesterCalendar(semester)
        val sourceWeek = cal.weekOf(candidate.sourceDate)
        val sourceDow = candidate.sourceDate.dayOfWeek.value

        val exByKey = HashMap<Pair<String, Int>, CourseException>()
        for (ex in exceptions) {
            if (ex.deletedAt != null) continue
            exByKey[ex.courseId to ex.week] = ex
        }

        val affected = mutableListOf<CourseOccurrence>()
        var skippedByException = 0
        var excludedExamOrShift = 0

        for (c in courses) {
            if (c.deletedAt != null || c.semesterId != semester.id) continue
            if (c.dayOfWeek != sourceDow || sourceWeek !in c.weeks) continue

            val ex = exByKey[c.id to sourceWeek]
            if (ex != null) {
                skippedByException++
                continue
            }
            if (!candidate.appliesTo(c)) {
                excludedExamOrShift++
                continue
            }

            val baseOcc = CourseExpander.expandOne(cal, c, sourceWeek, null, emptyMap()) ?: continue
            affected += baseOcc
        }

        val sortedAffected =
            CourseExpander
                .promoteExamOccurrences(affected)
                .sortedWith(compareBy({ it.start }, { it.course.name }))

        val targetDate = candidate.targetDate
        if (candidate.mode != DayScheduleOverrideMode.MOVE || targetDate == null) {
            return DayOverridePreview(
                validationError = validationError,
                affectedOccurrences = sortedAffected,
                targetExistingOccurrences = emptyList(),
                conflicts = emptyList(),
                skippedByExceptionCount = skippedByException,
                excludedExamOrShiftCount = excludedExamOrShift,
            )
        }

        val targetExisting =
            CourseExpander.occurrences(
                semester = semester,
                courses = courses,
                exceptions = exceptions,
                from = targetDate,
                to = targetDate,
            )

        val targetWeek = cal.weekOf(targetDate)
        val conflicts = mutableListOf<DayOverrideConflict>()
        for (movedBase in sortedAffected) {
            val movedStart = targetDate.atTime(movedBase.start.toLocalTime())
            val movedEnd = targetDate.atTime(movedBase.end.toLocalTime())
            val movedOcc =
                movedBase.copy(
                    week = targetWeek,
                    date = targetDate,
                    start = movedStart,
                    end = movedEnd,
                    rescheduled = true,
                    dayOverrideId = candidate.id,
                )
            for (existingOcc in targetExisting) {
                if (overlaps(movedOcc, existingOcc)) {
                    conflicts += DayOverrideConflict(moved = movedOcc, existing = existingOcc)
                }
            }
        }

        return DayOverridePreview(
            validationError = validationError,
            affectedOccurrences = sortedAffected,
            targetExistingOccurrences = targetExisting,
            conflicts = conflicts,
            skippedByExceptionCount = skippedByException,
            excludedExamOrShiftCount = excludedExamOrShift,
        )
    }

    private fun overlaps(
        a: CourseOccurrence,
        b: CourseOccurrence,
    ): Boolean =
        (a.start.isBefore(b.end) && b.start.isBefore(a.end)) ||
            (a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod)
}
