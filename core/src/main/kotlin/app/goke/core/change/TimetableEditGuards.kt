package app.goke.core.change

import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** 编辑课表页的学期表单草稿。 */
data class SemesterEditDraft(
    val name: String,
    val week1Monday: LocalDate,
    val totalWeeks: Int,
    val accentColorIndex: Int?,
    val showWeekendOverride: Boolean?,
)

/** 学期表单草稿解析结果：[updated] 非空时应提交；[keptPreviousName] 为 true 时表示因名称空白而保留了原名称。 */
data class SemesterDraftResolution(
    val updated: Semester?,
    val keptPreviousName: Boolean,
)

/** 课表与节次自动保存守卫：统一学期草稿兜底、深夜新增节次钳制与节次合法性校验。 */
object TimetableEditGuards {
    private const val MAX_MINUTE_OF_DAY = 23 * 60 + 59
    private const val DEFAULT_BREAK_MINUTES = 5
    private const val DEFAULT_DURATION_MINUTES = 45

    /**
     * 解析学期编辑草稿：
     * - 名称去除首尾空白；若为空白且已保存名称非空，则保留原名称并标记 [SemesterDraftResolution.keptPreviousName]，
     *   同时继续保存开学周一、总周数、主题色与周末显示等其余有效修改；
     * - 若所有字段均未变化，则返回 `updated = null` 以避免写入空变更。
     */
    fun resolveSemesterDraft(
        current: Semester,
        draft: SemesterEditDraft,
    ): SemesterDraftResolution {
        val trimmed = draft.name.trim()
        val keptPreviousName: Boolean
        val effectiveName: String
        if (trimmed.isBlank()) {
            if (current.name.isBlank()) {
                return SemesterDraftResolution(updated = null, keptPreviousName = false)
            }
            effectiveName = current.name
            keptPreviousName = true
        } else {
            effectiveName = trimmed
            keptPreviousName = false
        }

        val monday = draft.week1Monday.with(DayOfWeek.MONDAY)
        val changed =
            effectiveName != current.name ||
                monday != current.week1Monday ||
                draft.totalWeeks != current.totalWeeks ||
                draft.accentColorIndex != current.accentColorIndex ||
                draft.showWeekendOverride != current.showWeekendOverride

        val updated =
            if (changed) {
                current.copy(
                    name = effectiveName,
                    week1Monday = monday,
                    totalWeeks = draft.totalWeeks,
                    accentColorIndex = draft.accentColorIndex,
                    showWeekendOverride = draft.showWeekendOverride,
                )
            } else {
                null
            }
        return SemesterDraftResolution(updated = updated, keptPreviousName = keptPreviousName)
    }

    /**
     * 按当天分钟数计算下一节次候选时间，避免 `LocalTime.plusMinutes` 跨午夜回绕：
     * - 结束时间上限钳制在 `23:59`；
     * - 若上一节结束过晚导致在 `23:59` 前无法形成 `start < end` 的有效时段，则返回 `null`。
     */
    fun nextPeriodCandidate(
        periods: List<PeriodTime>,
        breakMinutes: Int = DEFAULT_BREAK_MINUTES,
        durationMinutes: Int = DEFAULT_DURATION_MINUTES,
    ): PeriodTime? {
        val last = periods.lastOrNull() ?: return null
        val lastEndMinute = last.end.hour * 60 + last.end.minute
        val startMinute = lastEndMinute + breakMinutes
        if (startMinute >= MAX_MINUTE_OF_DAY) return null
        val endMinute = minOf(startMinute + durationMinutes, MAX_MINUTE_OF_DAY)
        if (startMinute >= endMinute) return null
        return PeriodTime(
            index = last.index + 1,
            start = LocalTime.of(startMinute / 60, startMinute % 60),
            end = LocalTime.of(endMinute / 60, endMinute % 60),
        )
    }

    /** 校验节次列表非空且每一节均满足 `start.isBefore(end)`。 */
    fun areValidPeriods(periods: List<PeriodTime>): Boolean = periods.isNotEmpty() && periods.all { it.start.isBefore(it.end) }
}
