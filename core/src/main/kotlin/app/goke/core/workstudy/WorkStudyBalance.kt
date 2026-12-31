package app.goke.core.workstudy

import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.SyncDiffReport
import app.goke.core.campus.WorkStudyTimesheetItem
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 勤工俭学削峰填谷与跨月结转策略。 */
data class WorkStudyPolicy(
    val weeklyCapHours: Double = DEFAULT_WEEKLY_CAP_HOURS,
    val monthlyCapHours: Double = DEFAULT_MONTHLY_CAP_HOURS,
    val dailySoftCapHours: Double = DEFAULT_DAILY_SOFT_CAP_HOURS,
    val dailyHardCapHours: Double = DEFAULT_DAILY_HARD_CAP_HOURS,
    val enabled: Boolean = true,
) {
    val weeklyCapMinutes: Int get() = (weeklyCapHours.coerceAtLeast(1.0) * 60.0).roundToInt()
    val monthlyCapMinutes: Int get() = (monthlyCapHours.coerceAtLeast(1.0) * 60.0).roundToInt()
    val dailySoftCapMinutes: Int get() = (dailySoftCapHours.coerceAtLeast(1.0) * 60.0).roundToInt()
    val dailyHardCapMinutes: Int get() = (dailyHardCapHours.coerceAtLeast(dailySoftCapHours.coerceAtLeast(1.0)) * 60.0).roundToInt()

    companion object {
        const val DEFAULT_WEEKLY_CAP_HOURS: Double = 8.0
        const val DEFAULT_MONTHLY_CAP_HOURS: Double = 32.0
        const val DEFAULT_DAILY_SOFT_CAP_HOURS: Double = 4.0
        const val DEFAULT_DAILY_HARD_CAP_HOURS: Double = 8.0
    }
}

/** 结转记录来源：报送后自动锁定记录，或用户手动录入/修正。 */
@Serializable
enum class WorkStudyCarryoverSource {
    SUBMITTED,
    MANUAL,
}

/** 跨月结转台账条目（以源月份 `sourceMonth` 唯一标识，避免重复累计）。 */
@Serializable
data class WorkStudyCarryoverRecord(
    val sourceMonth: String,
    val targetMonth: String,
    val minutes: Int,
    val sourceActualMinutes: Int = 0,
    val sourceReportedMinutes: Int = 0,
    val source: WorkStudyCarryoverSource = WorkStudyCarryoverSource.SUBMITTED,
    val updatedAt: Long = 0L,
) {
    val hours: Double get() = minutes / 60.0
}

/** 当月某自然周片段（周一至周日，裁切到当月范围内）的工时分解。 */
data class WorkStudyWeekBreakdown(
    val weekStart: LocalDate,
    val weekEnd: LocalDate,
    val rawMinutes: Int,
    val lockedMinutes: Int,
    val plannedMinutes: Int,
    val overCap: Boolean,
    val lockedOverCap: Boolean,
) {
    val rawHours: Double get() = rawMinutes / 60.0
    val lockedHours: Double get() = lockedMinutes / 60.0
    val plannedHours: Double get() = plannedMinutes / 60.0
}

/** 单条削峰填谷或结转调剂记录类型。 */
enum class WorkStudyAdjustmentKind {
    /** 当周超过周上限，从该日削峰移出。 */
    SHAVED_IN_MONTH,

    /** 填谷：承接本月其他周削峰出来的工时。 */
    FILLED_FROM_WEEK,

    /** 填谷：承接上月结转过来的工时。 */
    FILLED_FROM_CARRY_IN,

    /** 当月超出月上限，结转到下月填报。 */
    CARRIED_OUT_NEXT,

    /** 受限于截止日期（如仅报送截至今天），待本月后续日期填补。 */
    PENDING_IN_MONTH,
}

/** 调剂明细（用于在页面和报送确认抽屉中透明说明每一笔工时挪动）。 */
data class WorkStudyAdjustment(
    val kind: WorkStudyAdjustmentKind,
    val date: LocalDate? = null,
    val sourceDate: LocalDate? = null,
    val sourceMonth: YearMonth? = null,
    val targetMonth: YearMonth? = null,
    val minutes: Int,
    val timeRange: String? = null,
) {
    val hours: Double get() = minutes / 60.0
}

/** 结转进入目标月份的工时来源信息。 */
data class WorkStudyCarryInInfo(
    val sourceMonth: YearMonth,
    val minutes: Int,
    val isRecorded: Boolean,
    val sourceKind: WorkStudyCarryoverSource? = null,
) {
    val hours: Double get() = minutes / 60.0
}

/** 报送条目的调剂元数据（供确认抽屉显示「含调剂 / 含结转」标签）。 */
data class WorkStudyEntryMeta(
    val originalMinutes: Int,
    val shavedMinutes: Int = 0,
    val filledFromWeekMinutes: Int = 0,
    val filledFromCarryInMinutes: Int = 0,
) {
    val isAdjusted: Boolean get() = shavedMinutes > 0 || filledFromWeekMinutes > 0 || filledFromCarryInMinutes > 0
}

/** 单月削峰填谷与跨月结转规划结果。 */
data class WorkStudyBalancePlan(
    val month: YearMonth,
    val policy: WorkStudyPolicy,
    val actualMinutes: Int,
    val inScopeActualMinutes: Int,
    val carryInMinutes: Int,
    val carryInSources: List<WorkStudyCarryInInfo>,
    val plannedEntries: List<PlannedTimesheetEntry>,
    val entryMetaByDate: Map<String, WorkStudyEntryMeta>,
    val plannedSubmitMinutes: Int,
    val totalReportableMinutes: Int,
    val unplacedInMonthMinutes: Int,
    val carryOutMinutes: Int,
    val carryOutTargetMonth: YearMonth,
    val weeks: List<WorkStudyWeekBreakdown>,
    val adjustments: List<WorkStudyAdjustment>,
    val lockedOverCapWeeks: Int,
    val suggestedCarryoverRecord: WorkStudyCarryoverRecord?,
) {
    val actualHours: Double get() = actualMinutes / 60.0
    val inScopeActualHours: Double get() = inScopeActualMinutes / 60.0
    val carryInHours: Double get() = carryInMinutes / 60.0
    val totalReportableHours: Double get() = totalReportableMinutes / 60.0
    val unplacedInMonthHours: Double get() = unplacedInMonthMinutes / 60.0
    val carryOutHours: Double get() = carryOutMinutes / 60.0

    val hasBalancedChanges: Boolean
        get() =
            adjustments.isNotEmpty() ||
                carryInMinutes > 0 ||
                carryOutMinutes > 0 ||
                unplacedInMonthMinutes > 0 ||
                lockedOverCapWeeks > 0
}

/**
 * 勤工俭学「削峰填谷 + 跨月结转」纯领域规划器。
 *
 * 原则：
 * 1. 绝不修改本地排班课表，只在报送计划与结转台账层进行调剂；
 * 2. 内部全程使用整数分钟计算，杜绝浮点舍入漂移；
 * 3. 云端已报记录严格锁定（不覆写、不删除），计入对应自然周与月度已用额度；
 * 4. 周超额优先在当月其他空闲且未满额的自然周填补；月超额先记录并结转至下月填报。
 */
object WorkStudyBalancePlanner {
    private const val DAY_MAX_MIN = 23 * 60 + 59
    private const val MIN_FILL_CHUNK_MIN = 15
    private const val MAX_FILL_PERIOD_INDEX = 7
    private const val WINDOW_BREAK_GAP_MIN = 30

    private val HHMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val json = Json { ignoreUnknownKeys = true }

    /** 默认日间工作窗口（对应广工作息 1~7 节：下午 5~7 节 → 上午 1~4 节，不包含第 8 节及晚修）。 */
    private val DEFAULT_PREFERRED_WINDOWS =
        listOf(
            (13 * 60 + 50) to (16 * 60 + 15),
            (8 * 60 + 30) to (12 * 60),
        )

    private data class MinuteRange(
        val start: Int,
        val end: Int,
    ) {
        val length: Int get() = (end - start).coerceAtLeast(0)

        fun format(): String = "${formatMin(start)} - ${formatMin(end)}"
    }

    private class MutableDay(
        val date: LocalDate,
        val originalMinutes: Int,
        val ranges: MutableList<MinuteRange>,
        var shavedMinutes: Int = 0,
        var filledFromWeekMinutes: Int = 0,
        var filledFromCarryInMinutes: Int = 0,
    ) {
        val totalMinutes: Int get() = ranges.sumOf { it.length }
    }

    private data class OverflowToken(
        val minutes: Int,
        val sourceDate: LocalDate? = null,
        val sourceMonth: YearMonth? = null,
    )

    /** 序列化结转台账列表。 */
    fun encodeCarryovers(records: List<WorkStudyCarryoverRecord>): String =
        if (records.isEmpty()) {
            ""
        } else {
            runCatching { json.encodeToString(records) }.getOrDefault("")
        }

    /** 反序列化结转台账列表（容忍空串或损坏数据）。 */
    fun decodeCarryovers(raw: String): List<WorkStudyCarryoverRecord> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching { json.decodeFromString<List<WorkStudyCarryoverRecord>>(trimmed) }
            .getOrDefault(emptyList())
            .filter { parseYearMonth(it.sourceMonth) != null && parseYearMonth(it.targetMonth) != null && it.minutes >= 0 }
            .sortedBy { it.sourceMonth }
    }

    /** 按 `sourceMonth` 插入或更新结转记录。 */
    fun upsertCarryover(
        existing: List<WorkStudyCarryoverRecord>,
        record: WorkStudyCarryoverRecord,
    ): List<WorkStudyCarryoverRecord> =
        existing
            .filterNot { it.sourceMonth == record.sourceMonth }
            .plus(record)
            .sortedBy { it.sourceMonth }

    /** 移除指定源月份的结转记录（恢复为按本地排班自动计算）。 */
    fun removeCarryover(
        existing: List<WorkStudyCarryoverRecord>,
        sourceMonth: String,
    ): List<WorkStudyCarryoverRecord> = existing.filterNot { it.sourceMonth == sourceMonth }

    /**
     * 解析流转至 [targetMonth] 的上月结转工时：
     * - 从当前学期最早有排班的月份（或已持久化结转的最早源月份）向后逐月链式推演；
     * - 若某源月份存在显式保存的 [WorkStudyCarryoverRecord]，优先采用该记录（含手动归零 `minutes = 0`），绝不双重累计。
     */
    fun resolveCarryIn(
        snapshot: Snapshot,
        targetMonth: YearMonth,
        recordedCarryovers: List<WorkStudyCarryoverRecord>,
        hourlyWage: Double,
        courseTitle: String = WorkStudyLogic.DEFAULT_COURSE_TITLE,
        onePeriodOneHour: Boolean = false,
        policy: WorkStudyPolicy = WorkStudyPolicy(),
    ): List<WorkStudyCarryInInfo> {
        if (!policy.enabled) return emptyList()

        val recordedBySource = recordedCarryovers.associateBy { it.sourceMonth }
        val prevMonth = targetMonth.minusMonths(1)
        val live = snapshot.live()
        val semester = live.currentSemester

        // 若上月已有显式记录，直接使用上月记录（无需再回溯更早月份，避免双计）。
        recordedBySource[prevMonth.toString()]?.let { rec ->
            return if (rec.minutes > 0) {
                listOf(
                    WorkStudyCarryInInfo(
                        sourceMonth = prevMonth,
                        minutes = rec.minutes,
                        isRecorded = true,
                        sourceKind = rec.source,
                    ),
                )
            } else {
                emptyList()
            }
        }

        val semStartMonth = semester?.week1Monday?.let { YearMonth.from(it) }
        val earliestRecordedMonth =
            recordedCarryovers
                .mapNotNull { parseYearMonth(it.sourceMonth) }
                .minOrNull()
        val earliestMonth =
            listOfNotNull(semStartMonth, earliestRecordedMonth)
                .minOrNull()
                ?.takeIf { !it.isAfter(prevMonth) }
                ?: return emptyList()

        val monthlyCapMin = policy.monthlyCapMinutes
        var cur = earliestMonth
        var carryMin = 0
        while (!cur.isAfter(prevMonth)) {
            val recorded = recordedBySource[cur.toString()]
            if (recorded != null) {
                carryMin = recorded.minutes.coerceAtLeast(0)
            } else {
                val monthSummary =
                    WorkStudyLogic.summarizeMonth(
                        snapshot = snapshot,
                        month = cur,
                        hourlyWage = hourlyWage,
                        courseTitle = courseTitle,
                        onePeriodOneHour = onePeriodOneHour,
                    )
                val actualMin = summaryTotalMinutes(monthSummary.shifts, onePeriodOneHour)
                val demand = actualMin + carryMin
                carryMin = (demand - monthlyCapMin).coerceAtLeast(0)
            }
            cur = cur.plusMonths(1)
        }

        return if (carryMin > 0) {
            listOf(
                WorkStudyCarryInInfo(
                    sourceMonth = prevMonth,
                    minutes = carryMin,
                    isRecorded = false,
                    sourceKind = null,
                ),
            )
        } else {
            emptyList()
        }
    }

    /**
     * 判断当前月份在开启削峰填谷时是否可安全执行静默自动同步（仅在无结转、无超周、无超月时返回 true）。
     */
    fun isSafeForSilentSync(
        summary: WorkStudyMonthSummary,
        remoteItems: List<WorkStudyTimesheetItem>,
        carryInMinutes: Int,
        onePeriodOneHour: Boolean,
        policy: WorkStudyPolicy,
        today: LocalDate,
    ): Boolean {
        if (!policy.enabled) return true
        if (carryInMinutes > 0) return false
        val month = summary.month
        val lockedByDate = parseLockedMinutesByDate(remoteItems, month)
        val rawByDate = buildRawRangesByDate(summary.shifts, onePeriodOneHour, excludedDates = lockedByDate.keys, maxDate = today)
        val monthTotal = lockedByDate.values.sum() + rawByDate.values.sumOf { list -> list.sumOf { it.length } }
        if (monthTotal > policy.monthlyCapMinutes) return false

        val weeks = monthWeekSegments(month)
        val weeklyCapMin = policy.weeklyCapMinutes
        for ((wStart, wEnd) in weeks) {
            var weekMin = 0
            var d = wStart
            while (!d.isAfter(wEnd)) {
                weekMin += lockedByDate[d] ?: 0
                weekMin += rawByDate[d]?.sumOf { it.length } ?: 0
                d = d.plusDays(1)
            }
            if (weekMin > weeklyCapMin) return false
        }
        return true
    }

    /**
     * 生成单月削峰填谷与跨月结转规划。
     *
     * @param snapshot 用于提取常规课程占用时段，避免填谷时段与上课冲突（可为 `null`）。
     * @param summary [WorkStudyLogic.summarizeMonth] 的本地排班汇总。
     * @param remoteItems 云端已报记录（严格锁定，绝不覆盖或删除）。
     * @param carryIn 上月结转来源明细。
     * @param policy 周/月工时上限与开关策略。
     * @param onePeriodOneHour 是否按「1 节 = 1 小时」对称扩充时段。
     * @param maxDate 报送截止日期（`null` 表示整月，非空如 `today` 表示仅生成 `<= maxDate` 的条目）。
     * @param evaluation 报送评价字符串。
     * @param courseTitle 用于排除排班课程、只提取常规上课时间以避让冲突。
     */
    fun planMonth(
        snapshot: Snapshot?,
        summary: WorkStudyMonthSummary,
        remoteItems: List<WorkStudyTimesheetItem> = emptyList(),
        carryIn: List<WorkStudyCarryInInfo> = emptyList(),
        policy: WorkStudyPolicy = WorkStudyPolicy(),
        onePeriodOneHour: Boolean = false,
        maxDate: LocalDate? = null,
        evaluation: String = WorkStudyLogic.DEFAULT_EVALUATION,
        courseTitle: String = WorkStudyLogic.DEFAULT_COURSE_TITLE,
    ): WorkStudyBalancePlan {
        val month = summary.month
        val lockedByDate = parseLockedMinutesByDate(remoteItems, month)
        val lockedTotalMin = lockedByDate.values.sum()
        val carryInTotalMin = if (policy.enabled) carryIn.sumOf { it.minutes.coerceAtLeast(0) } else 0

        val allRawByDate = buildRawRangesByDate(summary.shifts, onePeriodOneHour, excludedDates = emptySet(), maxDate = null)
        val actualMinutes = allRawByDate.values.sumOf { list -> list.sumOf { it.length } }
        val inScopeAllByDate =
            buildRawRangesByDate(summary.shifts, onePeriodOneHour, excludedDates = emptySet(), maxDate = maxDate)
        val inScopeActualMinutes = inScopeAllByDate.values.sumOf { list -> list.sumOf { it.length } }

        val weeks = monthWeekSegments(month)

        // 策略关闭时退化为原样按日合并计划，不做削峰填谷或结转。
        if (!policy.enabled) {
            val entries =
                WorkStudyLogic.planFromLocalShifts(
                    summary = summary,
                    existingDates = lockedByDate.keys.map { it.toString() }.toSet(),
                    evaluation = evaluation,
                    onePeriodOneHour = onePeriodOneHour,
                    maxDate = maxDate,
                )
            val plannedByDate =
                entries.associate { entry ->
                    LocalDate.parse(entry.workDate) to (entry.hours * 60.0).roundToInt()
                }
            val meta =
                entries.associate { entry ->
                    val mins = (entry.hours * 60.0).roundToInt()
                    entry.workDate to WorkStudyEntryMeta(originalMinutes = mins)
                }
            val plannedSubmitMin = plannedByDate.values.sum()
            val weekBreakdowns =
                weeks.map { (wStart, wEnd) ->
                    var rawM = 0
                    var lockM = 0
                    var planM = 0
                    var d = wStart
                    while (!d.isAfter(wEnd)) {
                        rawM += allRawByDate[d]?.sumOf { it.length } ?: 0
                        lockM += lockedByDate[d] ?: 0
                        planM += (lockedByDate[d] ?: 0) + (plannedByDate[d] ?: 0)
                        d = d.plusDays(1)
                    }
                    WorkStudyWeekBreakdown(
                        weekStart = wStart,
                        weekEnd = wEnd,
                        rawMinutes = rawM,
                        lockedMinutes = lockM,
                        plannedMinutes = planM,
                        overCap = false,
                        lockedOverCap = false,
                    )
                }
            return WorkStudyBalancePlan(
                month = month,
                policy = policy,
                actualMinutes = actualMinutes,
                inScopeActualMinutes = inScopeActualMinutes,
                carryInMinutes = 0,
                carryInSources = emptyList(),
                plannedEntries = entries,
                entryMetaByDate = meta,
                plannedSubmitMinutes = plannedSubmitMin,
                totalReportableMinutes = lockedTotalMin + plannedSubmitMin,
                unplacedInMonthMinutes = 0,
                carryOutMinutes = 0,
                carryOutTargetMonth = month.plusMonths(1),
                weeks = weekBreakdowns,
                adjustments = emptyList(),
                lockedOverCapWeeks = 0,
                suggestedCarryoverRecord = null,
            )
        }

        val weeklyCapMin = policy.weeklyCapMinutes
        val monthlyCapMin = policy.monthlyCapMinutes
        val dailySoftMin = min(policy.dailySoftCapMinutes, weeklyCapMin)
        val dailyHardMin = min(policy.dailyHardCapMinutes, weeklyCapMin)

        // 先计算整月理论应结转至下月的工时（无论 maxDate 是否截断，都不误把当月后续周未满空间当成跨月溢出）。
        val fullMutableMin =
            allRawByDate.entries
                .filter { (d, _) -> d !in lockedByDate.keys }
                .sumOf { (_, list) -> list.sumOf { it.length } }
        val fullDemandMin = lockedTotalMin + fullMutableMin + carryInTotalMin
        val projectedCarryOutMin = (fullDemandMin - max(monthlyCapMin, lockedTotalMin)).coerceAtLeast(0)

        // 可变日程：仅包含未被云端锁定且在 maxDate 范围内的排班日。
        val mutableByDate = LinkedHashMap<LocalDate, MutableDay>()
        for ((date, ranges) in inScopeAllByDate) {
            if (date in lockedByDate.keys) continue
            val origMin = ranges.sumOf { it.length }
            if (origMin <= 0) continue
            mutableByDate[date] =
                MutableDay(
                    date = date,
                    originalMinutes = origMin,
                    ranges = ranges.toMutableList(),
                )
        }

        val adjustments = mutableListOf<WorkStudyAdjustment>()
        val weeklyOverflowTokens = mutableListOf<OverflowToken>()
        var lockedOverCapWeeks = 0

        // 1. 周削峰：超过周上限的部分从该周最晚/最长的可变排班末尾削出。
        for ((wStart, wEnd) in weeks) {
            val weekDates = datesBetween(wStart, wEnd)
            val weekLocked = weekDates.sumOf { lockedByDate[it] ?: 0 }
            if (weekLocked > weeklyCapMin) lockedOverCapWeeks++
            val weekMutableDays = weekDates.mapNotNull { mutableByDate[it] }
            val weekMutableMin = weekMutableDays.sumOf { it.totalMinutes }
            val excess = (weekLocked + weekMutableMin) - weeklyCapMin
            if (excess <= 0 || weekMutableMin <= 0) continue

            var remainingToShave = min(excess, weekMutableMin)
            val candidates =
                weekMutableDays.sortedWith(compareByDescending<MutableDay> { it.totalMinutes }.thenByDescending { it.date })
            for (day in candidates) {
                if (remainingToShave <= 0) break
                val shaved = trimDayFromEnd(day, remainingToShave)
                if (shaved > 0) {
                    day.shavedMinutes += shaved
                    remainingToShave -= shaved
                    weeklyOverflowTokens += OverflowToken(minutes = shaved, sourceDate = day.date)
                    adjustments +=
                        WorkStudyAdjustment(
                            kind = WorkStudyAdjustmentKind.SHAVED_IN_MONTH,
                            date = day.date,
                            minutes = shaved,
                        )
                }
            }
        }

        // 2. 月度上限削峰：若各周削峰后保留部分仍超月上限（如 5 周 × 8h = 40h），从月末倒序削出结转下月。
        var monthKeptMin = lockedTotalMin + mutableByDate.values.sumOf { it.totalMinutes }
        var carryOutFromDirectShave = 0
        if (monthKeptMin > monthlyCapMin) {
            var monthExcess = monthKeptMin - max(monthlyCapMin, lockedTotalMin)
            val daysLatestFirst =
                mutableByDate.values
                    .filter { it.totalMinutes > 0 }
                    .sortedByDescending { it.date }
            for (day in daysLatestFirst) {
                if (monthExcess <= 0) break
                val shaved = trimDayFromEnd(day, monthExcess)
                if (shaved > 0) {
                    day.shavedMinutes += shaved
                    monthExcess -= shaved
                    monthKeptMin -= shaved
                    carryOutFromDirectShave += shaved
                    adjustments +=
                        WorkStudyAdjustment(
                            kind = WorkStudyAdjustmentKind.SHAVED_IN_MONTH,
                            date = day.date,
                            minutes = shaved,
                        )
                }
            }
        }

        // 3. 划分「本月待填谷」与「结转下月」池：优先填补上月结转，其次填补本月周超额削峰。
        val carryInTokens =
            carryIn
                .filter { it.minutes > 0 }
                .map { OverflowToken(minutes = it.minutes, sourceMonth = it.sourceMonth) }
        val totalPoolMin = carryInTotalMin + weeklyOverflowTokens.sumOf { it.minutes }
        val roomInMonthMin = (monthlyCapMin - monthKeptMin).coerceAtLeast(0)
        val effectiveFillBudgetMin = min(totalPoolMin, roomInMonthMin)

        // 当 maxDate != null 时，未来日期尚未纳入本次提交范围，仍保持 projectedCarryOutMin 不误夸大跨月结转。
        var actualCarryOutMin =
            if (maxDate == null) {
                carryOutFromDirectShave + (totalPoolMin - effectiveFillBudgetMin).coerceAtLeast(0)
            } else {
                projectedCarryOutMin
            }

        // 4. 在本月符合条件且未锁定的日期内填谷（仅限 1~7 节工作时间，避让已有排班与常规上课时间）。
        val fillWindows = resolveFillWindows(snapshot)
        val classBusyByDate = extractClassBusyRanges(snapshot, month, courseTitle)
        val eligibleEnd = maxDate?.let { minOf(it, month.atEndOfMonth()) } ?: month.atEndOfMonth()
        val monthDates = datesBetween(month.atDay(1), eligibleEnd).filter { it !in lockedByDate.keys }

        var remainingFillBudget = effectiveFillBudgetMin
        var unplacedInMonthMin = 0

        val orderedTokens = carryInTokens + weeklyOverflowTokens
        for (token in orderedTokens) {
            if (token.minutes <= 0) continue
            val allocatable = min(token.minutes, remainingFillBudget)
            val overflowFromToken = token.minutes - allocatable
            if (allocatable > 0) {
                val placed =
                    fillTokenIntoMonth(
                        amount = allocatable,
                        token = token,
                        monthDates = monthDates,
                        weeks = weeks,
                        lockedByDate = lockedByDate,
                        mutableByDate = mutableByDate,
                        classBusyByDate = classBusyByDate,
                        fillWindows = fillWindows,
                        weeklyCapMin = weeklyCapMin,
                        dailySoftMin = dailySoftMin,
                        dailyHardMin = dailyHardMin,
                        adjustments = adjustments,
                    )
                remainingFillBudget -= placed
                val unplaced = allocatable - placed
                if (unplaced > 0) {
                    if (maxDate == null) {
                        actualCarryOutMin += unplaced
                    } else {
                        unplacedInMonthMin += unplaced
                    }
                }
            }
            if (overflowFromToken > 0 && maxDate != null) {
                // 在截断日期模式下，超出本月剩余额度的部分归入 projectedCarryOut 或 pending。
                val remainingCarryRoom = (actualCarryOutMin - carryOutFromDirectShave).coerceAtLeast(0)
                if (remainingCarryRoom == 0) {
                    unplacedInMonthMin += overflowFromToken
                }
            }
        }

        val targetNextMonth = month.plusMonths(1)
        if (actualCarryOutMin > 0) {
            adjustments +=
                WorkStudyAdjustment(
                    kind = WorkStudyAdjustmentKind.CARRIED_OUT_NEXT,
                    targetMonth = targetNextMonth,
                    minutes = actualCarryOutMin,
                )
        }
        if (unplacedInMonthMin > 0) {
            adjustments +=
                WorkStudyAdjustment(
                    kind = WorkStudyAdjustmentKind.PENDING_IN_MONTH,
                    minutes = unplacedInMonthMin,
                )
        }

        // 5. 生成有序、合并且无重叠的 PlannedTimesheetEntry 与元信息。
        val entries = mutableListOf<PlannedTimesheetEntry>()
        val metaMap = LinkedHashMap<String, WorkStudyEntryMeta>()
        for (date in mutableByDate.keys.sorted()) {
            val day = mutableByDate[date] ?: continue
            val merged = mergeRanges(day.ranges)
            val totalMin = merged.sumOf { it.length }
            if (totalMin <= 0) continue
            val workDate = date.toString()
            entries +=
                PlannedTimesheetEntry(
                    workDate = workDate,
                    timeSequence = merged.map { it.format() },
                    hours = totalMin / 60.0,
                    evaluation = evaluation,
                )
            metaMap[workDate] =
                WorkStudyEntryMeta(
                    originalMinutes = day.originalMinutes,
                    shavedMinutes = day.shavedMinutes,
                    filledFromWeekMinutes = day.filledFromWeekMinutes,
                    filledFromCarryInMinutes = day.filledFromCarryInMinutes,
                )
        }

        val plannedByDate =
            entries.associate { entry ->
                LocalDate.parse(entry.workDate) to (mutableByDate[LocalDate.parse(entry.workDate)]?.totalMinutes ?: 0)
            }
        val plannedSubmitMin = plannedByDate.values.sum()
        val totalReportableMin = lockedTotalMin + plannedSubmitMin

        val weekBreakdowns =
            weeks.map { (wStart, wEnd) ->
                val days = datesBetween(wStart, wEnd)
                val rawM = days.sumOf { allRawByDate[it]?.sumOf { r -> r.length } ?: 0 }
                val lockM = days.sumOf { lockedByDate[it] ?: 0 }
                val planM = days.sumOf { (lockedByDate[it] ?: 0) + (plannedByDate[it] ?: 0) }
                WorkStudyWeekBreakdown(
                    weekStart = wStart,
                    weekEnd = wEnd,
                    rawMinutes = rawM,
                    lockedMinutes = lockM,
                    plannedMinutes = planM,
                    overCap = rawM + lockM - days.sumOf { if (it in lockedByDate) (allRawByDate[it]?.sumOf { r -> r.length } ?: 0) else 0 } > weeklyCapMin,
                    lockedOverCap = lockM > weeklyCapMin,
                )
            }

        val suggestedRecord =
            if (actualCarryOutMin > 0) {
                WorkStudyCarryoverRecord(
                    sourceMonth = month.toString(),
                    targetMonth = targetNextMonth.toString(),
                    minutes = actualCarryOutMin,
                    sourceActualMinutes = actualMinutes,
                    sourceReportedMinutes = totalReportableMin,
                    source = WorkStudyCarryoverSource.SUBMITTED,
                )
            } else {
                null
            }

        return WorkStudyBalancePlan(
            month = month,
            policy = policy,
            actualMinutes = actualMinutes,
            inScopeActualMinutes = inScopeActualMinutes,
            carryInMinutes = carryInTotalMin,
            carryInSources = carryIn.filter { it.minutes > 0 },
            plannedEntries = entries,
            entryMetaByDate = metaMap,
            plannedSubmitMinutes = plannedSubmitMin,
            totalReportableMinutes = totalReportableMin,
            unplacedInMonthMinutes = unplacedInMonthMin,
            carryOutMinutes = actualCarryOutMin,
            carryOutTargetMonth = targetNextMonth,
            weeks = weekBreakdowns,
            adjustments = adjustments,
            lockedOverCapWeeks = lockedOverCapWeeks,
            suggestedCarryoverRecord = suggestedRecord,
        )
    }

    private fun fillTokenIntoMonth(
        amount: Int,
        token: OverflowToken,
        monthDates: List<LocalDate>,
        weeks: List<Pair<LocalDate, LocalDate>>,
        lockedByDate: Map<LocalDate, Int>,
        mutableByDate: LinkedHashMap<LocalDate, MutableDay>,
        classBusyByDate: Map<LocalDate, List<MinuteRange>>,
        fillWindows: List<Pair<Int, Int>>,
        weeklyCapMin: Int,
        dailySoftMin: Int,
        dailyHardMin: Int,
        adjustments: MutableList<WorkStudyAdjustment>,
    ): Int {
        var remaining = amount
        // 第一轮遵守 dailySoftMin（如 4h/天），若仍有剩余则放宽到 dailyHardMin（如 8h/天）。
        val passes = if (dailySoftMin < dailyHardMin) listOf(dailySoftMin, dailyHardMin) else listOf(dailyHardMin)
        for (dayCap in passes) {
            if (remaining <= 0) break
            while (remaining > 0) {
                val weekTotals =
                    weeks.associateWith { (wStart, wEnd) ->
                        datesBetween(wStart, wEnd).sumOf { (lockedByDate[it] ?: 0) + (mutableByDate[it]?.totalMinutes ?: 0) }
                    }

                // 挑选当前余量最大（工时最少）的周，优先空白日、工作日、较早日期。
                val candidate =
                    monthDates
                        .mapNotNull { date ->
                            val week = weeks.firstOrNull { (s, e) -> !date.isBefore(s) && !date.isAfter(e) } ?: return@mapNotNull null
                            val weekRoom = (weeklyCapMin - (weekTotals[week] ?: 0)).coerceAtLeast(0)
                            if (weekRoom <= 0) return@mapNotNull null
                            val curDayMin = mutableByDate[date]?.totalMinutes ?: 0
                            val dayRoom = (dayCap - curDayMin).coerceAtLeast(0)
                            if (dayRoom <= 0) return@mapNotNull null
                            val existingRanges = mutableByDate[date]?.ranges.orEmpty()
                            val freeSlot =
                                findFreeSlot(
                                    desiredMinutes = minOf(remaining, weekRoom, dayRoom),
                                    existingShifts = existingRanges,
                                    classBusy = classBusyByDate[date].orEmpty(),
                                    fillWindows = fillWindows,
                                ) ?: return@mapNotNull null
                            val slotLen = freeSlot.length
                            if (slotLen <= 0) return@mapNotNull null
                            if (slotLen < MIN_FILL_CHUNK_MIN && remaining >= MIN_FILL_CHUNK_MIN) return@mapNotNull null
                            CandidateSlot(
                                date = date,
                                weekTotal = weekTotals[week] ?: 0,
                                isBlankDay = curDayMin == 0,
                                isWeekday = date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY,
                                range = freeSlot,
                            )
                        }.minWithOrNull(
                            compareBy<CandidateSlot>(
                                { it.weekTotal },
                                { if (it.isBlankDay) 0 else 1 },
                                { if (it.isWeekday) 0 else 1 },
                                { it.date },
                            ),
                        ) ?: break

                val day =
                    mutableByDate.getOrPut(candidate.date) {
                        MutableDay(date = candidate.date, originalMinutes = 0, ranges = mutableListOf())
                    }
                day.ranges += candidate.range
                day.ranges.sortWith(compareBy({ it.start }, { it.end }))
                val placed = candidate.range.length
                remaining -= placed

                if (token.sourceMonth != null) {
                    day.filledFromCarryInMinutes += placed
                    adjustments +=
                        WorkStudyAdjustment(
                            kind = WorkStudyAdjustmentKind.FILLED_FROM_CARRY_IN,
                            date = candidate.date,
                            sourceMonth = token.sourceMonth,
                            minutes = placed,
                            timeRange = candidate.range.format(),
                        )
                } else {
                    day.filledFromWeekMinutes += placed
                    adjustments +=
                        WorkStudyAdjustment(
                            kind = WorkStudyAdjustmentKind.FILLED_FROM_WEEK,
                            date = candidate.date,
                            sourceDate = token.sourceDate,
                            minutes = placed,
                            timeRange = candidate.range.format(),
                        )
                }
            }
        }
        return amount - remaining
    }

    private data class CandidateSlot(
        val date: LocalDate,
        val weekTotal: Int,
        val isBlankDay: Boolean,
        val isWeekday: Boolean,
        val range: MinuteRange,
    )

    /** 提取 1~7 节工作窗口（按午休等 >30 分钟间隔拆段，偏好下午 → 上午，绝不使用第 8 节及之后）。 */
    private fun resolveFillWindows(snapshot: Snapshot?): List<Pair<Int, Int>> {
        val periods =
            snapshot
                ?.live()
                ?.currentSemester
                ?.periods
                ?.filter { it.index in 1..MAX_FILL_PERIOD_INDEX }
                ?.sortedBy { it.index }
                .orEmpty()
        if (periods.isEmpty()) return DEFAULT_PREFERRED_WINDOWS

        val segments = mutableListOf<Pair<Int, Int>>()
        var segStart = toMinutes(periods.first().start)
        var segEnd = toMinutes(periods.first().end)
        for (i in 1 until periods.size) {
            val pStart = toMinutes(periods[i].start)
            val pEnd = toMinutes(periods[i].end)
            if (pStart - segEnd > WINDOW_BREAK_GAP_MIN) {
                if (segEnd > segStart) segments += segStart to segEnd
                segStart = pStart
                segEnd = pEnd
            } else {
                segEnd = max(segEnd, pEnd)
            }
        }
        if (segEnd > segStart) segments += segStart to segEnd
        if (segments.isEmpty()) return DEFAULT_PREFERRED_WINDOWS
        return segments.asReversed()
    }

    private fun findFreeSlot(
        desiredMinutes: Int,
        existingShifts: List<MinuteRange>,
        classBusy: List<MinuteRange>,
        fillWindows: List<Pair<Int, Int>>,
    ): MinuteRange? {
        if (desiredMinutes <= 0) return null
        val shiftBusy = mergeRanges(existingShifts)
        val combinedBusy = mergeRanges(existingShifts + classBusy)

        // 1) 优先在 1~7 节工作窗口避开排班 + 课程
        for ((wStart, wEnd) in fillWindows) {
            val slot = firstGapInWindow(wStart, wEnd, combinedBusy, desiredMinutes)
            if (slot != null) return slot
        }
        // 2) 若 1~7 节课表全满，仅避开排班（仍严格限制在 1~7 节内，不填到第 8 节及晚修）
        for ((wStart, wEnd) in fillWindows) {
            val slot = firstGapInWindow(wStart, wEnd, shiftBusy, desiredMinutes)
            if (slot != null) return slot
        }
        return null
    }

    private fun firstGapInWindow(
        windowStart: Int,
        windowEnd: Int,
        busy: List<MinuteRange>,
        desiredMinutes: Int,
    ): MinuteRange? {
        var cursor = windowStart
        var best: MinuteRange? = null
        for (b in busy) {
            if (b.end <= cursor) continue
            if (b.start >= windowEnd) break
            if (b.start > cursor) {
                val gapEnd = min(b.start, windowEnd)
                val gapLen = gapEnd - cursor
                if (gapLen >= desiredMinutes) {
                    return MinuteRange(cursor, cursor + desiredMinutes)
                }
                if (best == null || gapLen > best.length) {
                    best = MinuteRange(cursor, gapEnd)
                }
            }
            cursor = max(cursor, b.end)
            if (cursor >= windowEnd) break
        }
        if (cursor < windowEnd) {
            val gapLen = windowEnd - cursor
            if (gapLen >= desiredMinutes) {
                return MinuteRange(cursor, cursor + desiredMinutes)
            }
            if (best == null || gapLen > best.length) {
                best = MinuteRange(cursor, windowEnd)
            }
        }
        return best?.takeIf { it.length >= min(desiredMinutes, MIN_FILL_CHUNK_MIN) }
    }

    private fun trimDayFromEnd(
        day: MutableDay,
        maxTrimMinutes: Int,
    ): Int {
        var remaining = maxTrimMinutes
        var shaved = 0
        while (remaining > 0 && day.ranges.isNotEmpty()) {
            val lastIdx = day.ranges.lastIndex
            val last = day.ranges[lastIdx]
            if (last.length <= remaining) {
                shaved += last.length
                remaining -= last.length
                day.ranges.removeAt(lastIdx)
            } else {
                val newEnd = last.end - remaining
                day.ranges[lastIdx] = MinuteRange(last.start, newEnd)
                shaved += remaining
                remaining = 0
            }
        }
        return shaved
    }

    private fun buildRawRangesByDate(
        shifts: List<LocalShiftOccurrence>,
        onePeriodOneHour: Boolean,
        excludedDates: Set<LocalDate>,
        maxDate: LocalDate?,
    ): Map<LocalDate, List<MinuteRange>> {
        val result = LinkedHashMap<LocalDate, List<MinuteRange>>()
        val filtered =
            shifts.filter { shift ->
                shift.date !in excludedDates && (maxDate == null || !shift.date.isAfter(maxDate))
            }
        for ((date, dayShifts) in filtered.groupBy { it.date }.toSortedMap()) {
            val sorted = dayShifts.sortedWith(compareBy({ it.startTime }, { it.startPeriod }))
            val ranges =
                if (!onePeriodOneHour) {
                    sorted.mapNotNull { s ->
                        val startMin = toMinutes(s.startTime)
                        val endMin = toMinutes(s.endTime)
                        if (endMin > startMin) MinuteRange(startMin, endMin) else null
                    }
                } else {
                    var prevEndMin = 0
                    sorted.mapNotNull { s ->
                        val startMin = toMinutes(s.startTime)
                        val endMin = toMinutes(s.endTime)
                        val actualMin = (endMin - startMin).coerceAtLeast(0)
                        val targetMin = ((s.endPeriod - s.startPeriod + 1) * 60).coerceAtLeast(actualMin)
                        val deficit = (targetMin - actualMin).coerceAtLeast(0)
                        val padBefore = deficit / 2
                        var expandedStart = (startMin - padBefore).coerceAtLeast(prevEndMin)
                        if (expandedStart + targetMin > DAY_MAX_MIN) {
                            expandedStart = (DAY_MAX_MIN - targetMin).coerceAtLeast(prevEndMin)
                        }
                        val expandedEnd = (expandedStart + targetMin).coerceAtMost(DAY_MAX_MIN)
                        prevEndMin = expandedEnd
                        if (expandedEnd > expandedStart) MinuteRange(expandedStart, expandedEnd) else null
                    }
                }
            if (ranges.isNotEmpty()) {
                result[date] = ranges
            }
        }
        return result
    }

    private fun summaryTotalMinutes(
        shifts: List<LocalShiftOccurrence>,
        onePeriodOneHour: Boolean,
    ): Int =
        buildRawRangesByDate(shifts, onePeriodOneHour, emptySet(), null)
            .values
            .sumOf { list -> list.sumOf { it.length } }

    private fun parseLockedMinutesByDate(
        remoteItems: List<WorkStudyTimesheetItem>,
        month: YearMonth,
    ): Map<LocalDate, Int> {
        val out = LinkedHashMap<LocalDate, Int>()
        for (item in remoteItems) {
            val date = runCatching { LocalDate.parse(item.workDate.trim()) }.getOrNull() ?: continue
            if (YearMonth.from(date) != month) continue
            val mins =
                if (item.workingHours > 0.0) {
                    (item.workingHours * 60.0).roundToInt()
                } else {
                    parseTimeSequenceMinutes(item.timeSequence)
                }
            out[date] = (out[date] ?: 0) + mins.coerceAtLeast(0)
        }
        return out
    }

    private fun parseTimeSequenceMinutes(timeSequence: List<String>): Int {
        var total = 0
        for (raw in timeSequence) {
            val parts = raw.split('-', '–', '—')
            if (parts.size != 2) continue
            val s = runCatching { LocalTime.parse(parts[0].trim()) }.getOrNull() ?: continue
            val e = runCatching { LocalTime.parse(parts[1].trim()) }.getOrNull() ?: continue
            val diff = Duration.between(s, e).toMinutes().toInt()
            if (diff > 0) total += diff
        }
        return total
    }

    private fun extractClassBusyRanges(
        snapshot: Snapshot?,
        month: YearMonth,
        courseTitle: String,
    ): Map<LocalDate, List<MinuteRange>> {
        val live = snapshot?.live() ?: return emptyMap()
        val semester = live.currentSemester ?: return emptyMap()
        val keyword = courseTitle.trim()
        val nonShiftCourses =
            live.courses.filter { c ->
                c.semesterId == semester.id && !WorkStudyLogic.isShiftCourse(c, keyword)
            }
        if (nonShiftCourses.isEmpty()) return emptyMap()
        val occs =
            CourseExpander.occurrences(
                semester = semester,
                courses = nonShiftCourses,
                exceptions = live.exceptions,
                from = month.atDay(1),
                to = month.atEndOfMonth(),
            )
        val out = LinkedHashMap<LocalDate, MutableList<MinuteRange>>()
        for (occ in occs) {
            val s = toMinutes(occ.start.toLocalTime())
            val e = toMinutes(occ.end.toLocalTime())
            if (e > s) {
                out.getOrPut(occ.date) { mutableListOf() } += MinuteRange(s, e)
            }
        }
        return out
    }

    private fun monthWeekSegments(month: YearMonth): List<Pair<LocalDate, LocalDate>> {
        val start = month.atDay(1)
        val end = month.atEndOfMonth()
        val segments = mutableListOf<Pair<LocalDate, LocalDate>>()
        var cur = start
        while (!cur.isAfter(end)) {
            val sunday = cur.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            val segEnd = minOf(sunday, end)
            segments += cur to segEnd
            cur = segEnd.plusDays(1)
        }
        return segments
    }

    private fun datesBetween(
        start: LocalDate,
        end: LocalDate,
    ): List<LocalDate> {
        if (start.isAfter(end)) return emptyList()
        val out = mutableListOf<LocalDate>()
        var d = start
        while (!d.isAfter(end)) {
            out += d
            d = d.plusDays(1)
        }
        return out
    }

    private fun mergeRanges(ranges: List<MinuteRange>): List<MinuteRange> {
        if (ranges.size <= 1) return ranges.filter { it.length > 0 }
        val sorted = ranges.filter { it.length > 0 }.sortedWith(compareBy({ it.start }, { it.end }))
        if (sorted.isEmpty()) return emptyList()
        val out = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            val prev = out.last()
            if (cur.start <= prev.end) {
                out[out.lastIndex] = MinuteRange(prev.start, max(prev.end, cur.end))
            } else {
                out += cur
            }
        }
        return out
    }

    private fun toMinutes(time: LocalTime): Int = time.hour * 60 + time.minute

    private fun formatMin(totalMinutes: Int): String {
        val clamped = totalMinutes.coerceIn(0, DAY_MAX_MIN)
        return LocalTime.of(clamped / 60, clamped % 60).format(HHMM_FMT)
    }

    private fun parseYearMonth(raw: String): YearMonth? = runCatching { YearMonth.parse(raw.trim()) }.getOrNull()

    /** 构建只读课表预览（用于直接复用课表的 `SyncDiffPreview` 覆盖层展示削峰/填谷/结转效果，绝不写入真实课表）。 */
    fun buildTimetablePreview(
        snapshot: Snapshot,
        summary: WorkStudyMonthSummary,
        plan: WorkStudyBalancePlan,
        labels: WorkStudyPreviewLabels = WorkStudyPreviewLabels(),
    ): WorkStudyTimetablePreview {
        val before = snapshot.live()
        val semester = before.currentSemester
        if (semester == null || (!plan.hasBalancedChanges && plan.plannedEntries.isEmpty())) {
            return WorkStudyTimetablePreview(before = before, after = before, report = SyncDiffReport(emptyList()))
        }
        val cal = SemesterCalendar(semester)
        val previewCourses = before.courses.toMutableList()
        val previewExceptions = before.exceptions.toMutableList()
        val diffEntries = mutableListOf<SyncDiffEntry>()

        // 1. 被削峰的日期：取消该日原排班实例，若当天仍有保留工时，则按保留时段叠加预览卡。
        val shiftsByDate = summary.shifts.groupBy { it.date }
        val shavedDates =
            plan.entryMetaByDate.entries
                .filter { (_, meta) -> meta.shavedMinutes > 0 }
                .mapNotNull { (d, _) -> runCatching { LocalDate.parse(d) }.getOrNull() }
                .toSet() +
                plan.adjustments
                    .filter { it.kind == WorkStudyAdjustmentKind.SHAVED_IN_MONTH }
                    .mapNotNull { it.date }
                    .toSet()

        val entryByDate =
            plan.plannedEntries.associateBy { entry ->
                runCatching { LocalDate.parse(entry.workDate) }.getOrNull()
            }

        for (date in shavedDates.sorted()) {
            val week = cal.weekOf(date)
            if (week !in 1..semester.totalWeeks) continue
            val dayShifts = shiftsByDate[date].orEmpty()
            if (dayShifts.isEmpty()) continue
            val meta = plan.entryMetaByDate[date.toString()]
            val plannedEntry = entryByDate[date]
            val keptMinutes =
                if (plannedEntry != null && meta != null) {
                    (meta.originalMinutes - meta.shavedMinutes).coerceAtLeast(0)
                } else {
                    0
                }
            val shavedMins = meta?.shavedMinutes ?: dayShifts.sumOf { (it.hours * 60.0).roundToInt() }

            // 取消原排班实例（仅作用于当前单周，不影响其他周）
            dayShifts.forEachIndexed { idx, s ->
                previewExceptions +=
                    CourseException(
                        id = "ws-prev-cancel-$date-$idx-${s.courseId}",
                        courseId = s.courseId,
                        week = s.week,
                        type = ExceptionType.CANCEL,
                    )
            }

            if (keptMinutes <= 0 || plannedEntry == null) {
                diffEntries +=
                    SyncDiffEntry(
                        id = "ws-diff-rem-$date",
                        kind = DiffKind.REMOVED,
                        courseName = labels.shavedOutName,
                        summary = "${formatHoursShort(shavedMins)}h · ${date.monthValue}/${date.dayOfMonth}",
                        weeks = setOf(week),
                    )
            } else {
                // 当天仍有保留时长：为每个保留时段创建单周预览排班卡（精确起止时间）
                val keptRanges =
                    plannedEntry.timeSequence
                        .mapNotNull(::parseMinuteRange)
                        .takeIf { it.isNotEmpty() }
                keptRanges?.forEachIndexed { idx, range ->
                    val (sp, ep) = mapRangeToPeriods(cal, range)
                    val sTime = LocalTime.of(range.start / 60, range.start % 60)
                    val eTime = LocalTime.of(range.end / 60, range.end % 60)
                    val name = labels.keptAfterShaveName(formatHoursShort(range.length))
                    previewCourses +=
                        Course(
                            id = "ws-prev-kept-$date-$idx",
                            semesterId = semester.id,
                            name = name,
                            dayOfWeek = date.dayOfWeek.value,
                            startPeriod = sp,
                            endPeriod = ep,
                            weeks = setOf(week),
                            colorIndex = 0,
                            source = Source.MANUAL,
                            kind = EventKind.SHIFT,
                            startTime = sTime,
                            endTime = eTime,
                        )
                }
                diffEntries +=
                    SyncDiffEntry(
                        id = "ws-diff-shave-$date",
                        kind = DiffKind.MODIFIED,
                        courseName = labels.shavedOutName,
                        summary = "${date.monthValue}/${date.dayOfMonth} −${formatHoursShort(shavedMins)}h",
                        weeks = setOf(week),
                    )
            }
        }

        // 2. 填谷与上月结转新增时段：在课表上叠加为绿色新增预览卡（避开原有排班和课程）。
        val filledAdjustments =
            plan.adjustments.filter {
                it.kind == WorkStudyAdjustmentKind.FILLED_FROM_WEEK ||
                    it.kind == WorkStudyAdjustmentKind.FILLED_FROM_CARRY_IN
            }
        filledAdjustments.forEachIndexed { idx, adj ->
            val date = adj.date ?: return@forEachIndexed
            val week = cal.weekOf(date)
            if (week !in 1..semester.totalWeeks) return@forEachIndexed
            val range = adj.timeRange?.let(::parseMinuteRange) ?: return@forEachIndexed
            val (sp, ep) = mapRangeToPeriods(cal, range)
            val sTime = LocalTime.of(range.start / 60, range.start % 60)
            val eTime = LocalTime.of(range.end / 60, range.end % 60)
            val isCarryIn = adj.kind == WorkStudyAdjustmentKind.FILLED_FROM_CARRY_IN
            val title =
                if (isCarryIn) {
                    labels.carryInSlotName(formatHoursShort(adj.minutes))
                } else {
                    labels.valleyFillSlotName(formatHoursShort(adj.minutes))
                }
            val sourceHint =
                when {
                    isCarryIn && adj.sourceMonth != null -> {
                        labels.fromMonthHint(adj.sourceMonth.monthValue)
                    }

                    adj.sourceDate != null -> {
                        labels.fromDateHint(adj.sourceDate.monthValue, adj.sourceDate.dayOfMonth)
                    }

                    else -> {
                        ""
                    }
                }
            previewCourses +=
                Course(
                    id = "ws-prev-fill-$date-$idx",
                    semesterId = semester.id,
                    name = title,
                    dayOfWeek = date.dayOfWeek.value,
                    startPeriod = sp,
                    endPeriod = ep,
                    weeks = setOf(week),
                    colorIndex = 0,
                    source = Source.MANUAL,
                    kind = EventKind.SHIFT,
                    startTime = sTime,
                    endTime = eTime,
                )
            diffEntries +=
                SyncDiffEntry(
                    id = "ws-diff-fill-$date-$idx",
                    kind = DiffKind.ADDED,
                    courseName = title,
                    summary = "${date.monthValue}/${date.dayOfMonth} ${adj.timeRange}$sourceHint",
                    weeks = setOf(week),
                )
        }

        val after = before.copy(courses = previewCourses, exceptions = previewExceptions)
        return WorkStudyTimetablePreview(
            before = before,
            after = after,
            report = SyncDiffReport(diffEntries),
        )
    }

    private fun parseMinuteRange(raw: String): MinuteRange? {
        val parts = raw.split('-', '–', '—')
        if (parts.size != 2) return null
        val s = runCatching { LocalTime.parse(parts[0].trim()) }.getOrNull() ?: return null
        val e = runCatching { LocalTime.parse(parts[1].trim()) }.getOrNull() ?: return null
        val sm = toMinutes(s)
        val em = toMinutes(e)
        return if (em > sm) MinuteRange(sm, em) else null
    }

    private fun mapRangeToPeriods(
        cal: SemesterCalendar,
        range: MinuteRange,
    ): Pair<Int, Int> {
        val periods = cal.periods
        if (periods.isEmpty()) return 1 to 1
        val overlapping =
            periods.filter { p ->
                val ps = toMinutes(p.start)
                val pe = toMinutes(p.end)
                pe > range.start && ps < range.end
            }
        if (overlapping.isNotEmpty()) {
            return overlapping.first().index to overlapping.last().index
        }
        val nearest =
            periods.minByOrNull { p ->
                val mid = (toMinutes(p.start) + toMinutes(p.end)) / 2
                abs(mid - (range.start + range.end) / 2)
            } ?: periods.first()
        return nearest.index to nearest.index
    }

    private fun formatHoursShort(minutes: Int): String {
        val h = minutes / 60.0
        val rounded = (h * 10.0).roundToInt() / 10.0
        return if (abs(rounded - rounded.roundToInt()) < 0.05) {
            rounded.roundToInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", rounded)
        }
    }
}

/** 课表预览显示文案（Android 侧从 `strings.xml` 注入，保持 `:core` 零平台依赖）。 */
data class WorkStudyPreviewLabels(
    val shavedOutName: String = "Shaved",
    val keptAfterShaveTemplate: String = "Shift (%sh)",
    val valleyFillTemplate: String = "Fill (+%sh)",
    val carryInTemplate: String = "Carry (+%sh)",
    val fromMonthTemplate: String = " (%d)",
    val fromDateTemplate: String = " (%d/%d)",
) {
    fun keptAfterShaveName(hours: String): String = String.format(java.util.Locale.US, keptAfterShaveTemplate, hours)

    fun valleyFillSlotName(hours: String): String = String.format(java.util.Locale.US, valleyFillTemplate, hours)

    fun carryInSlotName(hours: String): String = String.format(java.util.Locale.US, carryInTemplate, hours)

    fun fromMonthHint(month: Int): String = String.format(java.util.Locale.US, fromMonthTemplate, month)

    fun fromDateHint(
        month: Int,
        day: Int,
    ): String = String.format(java.util.Locale.US, fromDateTemplate, month, day)
}

/** 可直接注入 `AdvancedController.stageSyncDiffPreview` 的只读课表预览载荷。 */
data class WorkStudyTimetablePreview(
    val before: Snapshot,
    val after: Snapshot,
    val report: SyncDiffReport,
) {
    val isEmpty: Boolean get() = report.isEmpty
}
