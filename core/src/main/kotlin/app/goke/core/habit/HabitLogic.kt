package app.goke.core.habit

import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** 单月打卡表格中的单日单元格。 */
data class MonthlyHabitDayCell(
    val date: LocalDate,
    val status: HabitCheckInStatus?,
    val amount: Int,
    val targetAmount: Int,
    val note: String,
    val scheduled: Boolean,
    val isFuture: Boolean,
    val intensityLevel: Int,
)

/** 单月习惯复盘表格模型。 */
data class MonthlyHabitTable(
    val yearMonth: YearMonth,
    val days: List<MonthlyHabitDayCell>,
    val completedDays: Int,
    val partialDays: Int,
    val skippedDays: Int,
    val scheduledDays: Int,
    val totalAmount: Int,
    val completionRate: Float,
)

/** 365 天热力图中的单日单元格（intensityLevel 范围 0..4）。 */
data class HabitHeatmapDay(
    val date: LocalDate,
    val intensityLevel: Int,
    val achievedCount: Int,
    val totalAmount: Int,
    val skipped: Boolean = false,
)

/** 365 天年度热力图数据模型。 */
data class YearlyHabitHeatmap(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val days: List<HabitHeatmapDay>,
    val activeDays: Int,
    val totalCompleted: Int,
)

/** 习惯统计摘要。 */
data class HabitStats(
    val currentStreak: Int,
    val longestStreak: Int,
    val totalCompletedDays: Int,
    val totalAmount: Int,
    val completionRate30d: Float,
    val monthCompletedDays: Int,
)

/** 纯 JVM 习惯计算引擎：连胜、完成率、月度打卡表与 365 天热力图。 */
object HabitLogic {
    const val HEATMAP_DAYS = 365

    /** 返回活的、未归档且按排序规则排列的习惯列表。 */
    fun activeHabits(habits: List<Habit>): List<Habit> =
        habits
            .filter { it.deletedAt == null && !it.archived }
            .sortedWith(compareBy<Habit> { it.sortOrder }.thenBy { it.name })

    /** 返回已归档（未删除）习惯列表。 */
    fun archivedHabits(habits: List<Habit>): List<Habit> =
        habits
            .filter { it.deletedAt == null && it.archived }
            .sortedWith(compareBy<Habit> { it.sortOrder }.thenBy { it.name })

    /** 判断某一天是否在该习惯的计划日内。 */
    fun isScheduledOn(
        habit: Habit,
        date: LocalDate,
    ): Boolean {
        val start = habit.startDate
        if (start != null && date.isBefore(start)) return false
        return when (habit.scheduleType) {
            HabitScheduleType.DAILY -> {
                true
            }

            HabitScheduleType.WEEKDAYS -> {
                val allowed = habit.weekdays.ifEmpty { setOf(1, 2, 3, 4, 5, 6, 7) }
                date.dayOfWeek.value in allowed
            }

            HabitScheduleType.WEEKLY_COUNT -> {
                true
            }
        }
    }

    /** 将全部活打卡记录一次遍历按习惯与日期索引（同习惯同日多条时取最新 updatedAt）。 */
    fun checkInMapsByHabit(checkIns: List<HabitCheckIn>): Map<String, Map<LocalDate, HabitCheckIn>> {
        val result = HashMap<String, HashMap<LocalDate, HabitCheckIn>>()
        for (ci in checkIns) {
            if (ci.deletedAt != null) continue
            val byDate = result.getOrPut(ci.habitId) { HashMap() }
            val prev = byDate[ci.date]
            if (prev == null || ci.updatedAt >= prev.updatedAt) {
                byDate[ci.date] = ci
            }
        }
        return result
    }

    /** 将单习惯的活打卡记录按日期索引（同日多条时取最新 updatedAt）。 */
    fun checkInMapFor(
        habitId: String,
        checkIns: List<HabitCheckIn>,
    ): Map<LocalDate, HabitCheckIn> {
        val map = HashMap<LocalDate, HabitCheckIn>()
        for (ci in checkIns) {
            if (ci.deletedAt != null || ci.habitId != habitId) continue
            val prev = map[ci.date]
            if (prev == null || ci.updatedAt >= prev.updatedAt) {
                map[ci.date] = ci
            }
        }
        return map
    }

    /** 归一化某日打卡状态：定量模式按 amount 与 targetAmount 自动对齐 COMPLETED / PARTIAL。 */
    fun effectiveStatus(
        habit: Habit,
        checkIn: HabitCheckIn?,
    ): HabitCheckInStatus? {
        if (checkIn == null || checkIn.deletedAt != null) return null
        return when (checkIn.status) {
            HabitCheckInStatus.SKIPPED -> {
                HabitCheckInStatus.SKIPPED
            }

            HabitCheckInStatus.UNACHIEVED -> {
                HabitCheckInStatus.UNACHIEVED
            }

            HabitCheckInStatus.COMPLETED -> {
                if (habit.checkInMode == HabitCheckInMode.COMPLETE_ALL) {
                    HabitCheckInStatus.COMPLETED
                } else {
                    val target = habit.effectiveTarget
                    if (checkIn.amount >= target || checkIn.amount == 0) {
                        HabitCheckInStatus.COMPLETED
                    } else {
                        HabitCheckInStatus.PARTIAL
                    }
                }
            }

            HabitCheckInStatus.PARTIAL -> {
                val target = habit.effectiveTarget
                when {
                    checkIn.amount >= target -> HabitCheckInStatus.COMPLETED
                    checkIn.amount > 0 -> HabitCheckInStatus.PARTIAL
                    else -> HabitCheckInStatus.UNACHIEVED
                }
            }
        }
    }

    /** 该日是否达成目标。 */
    fun isAchieved(
        habit: Habit,
        checkIn: HabitCheckIn?,
    ): Boolean = effectiveStatus(habit, checkIn) == HabitCheckInStatus.COMPLETED

    /** 该日进度比（0f..1f）。 */
    fun progressRatio(
        habit: Habit,
        checkIn: HabitCheckIn?,
    ): Float {
        val status = effectiveStatus(habit, checkIn) ?: return 0f
        if (status == HabitCheckInStatus.COMPLETED) return 1f
        if (status == HabitCheckInStatus.SKIPPED || status == HabitCheckInStatus.UNACHIEVED) return 0f
        val target = habit.effectiveTarget.toFloat()
        return (checkIn!!.amount.coerceAtLeast(0) / target).coerceIn(0f, 1f)
    }

    /** 当日有效完成量（COMPLETED 且未填 amount 时按目标值计）。 */
    fun effectiveAmount(
        habit: Habit,
        checkIn: HabitCheckIn?,
    ): Int {
        if (checkIn == null || checkIn.deletedAt != null) return 0
        val status = effectiveStatus(habit, checkIn)
        return when (status) {
            HabitCheckInStatus.COMPLETED -> if (checkIn.amount > 0) checkIn.amount else habit.effectiveTarget
            HabitCheckInStatus.PARTIAL -> checkIn.amount.coerceAtLeast(0)
            HabitCheckInStatus.SKIPPED, HabitCheckInStatus.UNACHIEVED, null -> 0
        }
    }

    /**
     * 计算当前连胜天数：
     * - `SKIPPED` 不中断连胜、也不增加连胜计数；
     * - 非计划日（`WEEKDAYS` 未选中星期）不中断连胜；
     * - 今日尚未打卡或仅部分完成时，从昨日回溯以保留进行中的连胜；今日显式标记 `UNACHIEVED` 则连胜归零；
     * - `WEEKLY_COUNT` 模式下，每周内若已达成每周目标天数，该周内其余未打卡日不中断连胜。
     */
    fun currentStreak(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        today: LocalDate,
    ): Int = currentStreak(habit, checkInMapFor(habit.id, checkIns), today)

    /** 基于预索引单习惯打卡表计算当前连胜天数。 */
    fun currentStreak(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        today: LocalDate,
    ): Int {
        if (checkInMap.isEmpty()) return 0

        val todayStatus = effectiveStatus(habit, checkInMap[today])
        if (todayStatus == HabitCheckInStatus.UNACHIEVED) return 0

        val earliest =
            listOfNotNull(habit.startDate, checkInMap.keys.minOrNull())
                .minOrNull()
                ?.let { if (it.isAfter(today)) today else it }
                ?: return 0

        val weeklyAchievedCounts =
            if (habit.scheduleType == HabitScheduleType.WEEKLY_COUNT) {
                buildWeeklyAchievedCounts(habit, checkInMap)
            } else {
                emptyMap()
            }
        val weeklyTarget = habit.weeklyTargetDays.coerceIn(1, 7)

        var streak = 0
        var cursor =
            when (todayStatus) {
                HabitCheckInStatus.COMPLETED -> {
                    streak = 1
                    today.minusDays(1)
                }

                else -> {
                    today.minusDays(1)
                }
            }

        while (!cursor.isBefore(earliest)) {
            val ci = checkInMap[cursor]
            val st = effectiveStatus(habit, ci)
            when (st) {
                HabitCheckInStatus.COMPLETED -> {
                    streak++
                }

                HabitCheckInStatus.SKIPPED -> {
                    // Planned skip preserves streak without incrementing.
                }

                HabitCheckInStatus.UNACHIEVED -> {
                    break
                }

                HabitCheckInStatus.PARTIAL, null -> {
                    if (!isScheduledOn(habit, cursor)) {
                        // Unscheduled weekday preserves streak.
                    } else if (habit.scheduleType == HabitScheduleType.WEEKLY_COUNT) {
                        val weekStart = cursor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val countInWeek = weeklyAchievedCounts[weekStart] ?: 0
                        val isCurrentWeek = weekStart == today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        if (countInWeek >= weeklyTarget || isCurrentWeek) {
                            // Weekly target already met (or still in progress this week): don't break streak.
                        } else {
                            break
                        }
                    } else {
                        break
                    }
                }
            }
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /** 计算截至 [upTo] 的历史最长连胜天数。 */
    fun longestStreak(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        upTo: LocalDate,
    ): Int = longestStreak(habit, checkInMapFor(habit.id, checkIns), upTo)

    /** 基于预索引单习惯打卡表计算截至 [upTo] 的历史最长连胜天数。 */
    fun longestStreak(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        upTo: LocalDate,
    ): Int {
        val map = checkInMap.filterKeys { !it.isAfter(upTo) }
        if (map.isEmpty()) return 0

        val start =
            listOfNotNull(habit.startDate, map.keys.minOrNull())
                .minOrNull()
                ?: return 0
        val end = maxOf(upTo, map.keys.maxOrNull() ?: upTo).let { if (it.isAfter(upTo)) upTo else it }
        if (start.isAfter(end)) return 0

        val weeklyAchievedCounts =
            if (habit.scheduleType == HabitScheduleType.WEEKLY_COUNT) {
                buildWeeklyAchievedCounts(habit, map)
            } else {
                emptyMap()
            }
        val weeklyTarget = habit.weeklyTargetDays.coerceIn(1, 7)

        var best = 0
        var running = 0
        var cursor = start
        while (!cursor.isAfter(end)) {
            val st = effectiveStatus(habit, map[cursor])
            when (st) {
                HabitCheckInStatus.COMPLETED -> {
                    running++
                    if (running > best) best = running
                }

                HabitCheckInStatus.SKIPPED -> {
                    // Preserves running streak.
                }

                HabitCheckInStatus.UNACHIEVED -> {
                    running = 0
                }

                HabitCheckInStatus.PARTIAL, null -> {
                    if (!isScheduledOn(habit, cursor)) {
                        // Preserves running streak.
                    } else if (habit.scheduleType == HabitScheduleType.WEEKLY_COUNT) {
                        val weekStart = cursor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val countInWeek = weeklyAchievedCounts[weekStart] ?: 0
                        if (countInWeek < weeklyTarget) {
                            running = 0
                        }
                    } else {
                        running = 0
                    }
                }
            }
            cursor = cursor.plusDays(1)
        }
        return best
    }

    /** 计算 `[from, to]` 区间内的完成率（跳过日不计入分母）。 */
    fun completionRate(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        from: LocalDate,
        to: LocalDate,
    ): Float = if (from.isAfter(to)) 0f else completionRate(habit, checkInMapFor(habit.id, checkIns), from, to)

    /** 基于预索引单习惯打卡表计算 `[from, to]` 区间内的完成率（跳过日不计入分母）。 */
    fun completionRate(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        from: LocalDate,
        to: LocalDate,
    ): Float {
        if (from.isAfter(to)) return 0f
        var achieved = 0
        var denominator = 0
        var cursor = from
        while (!cursor.isAfter(to)) {
            if (isScheduledOn(habit, cursor)) {
                val st = effectiveStatus(habit, checkInMap[cursor])
                if (st != HabitCheckInStatus.SKIPPED) {
                    denominator++
                    if (st == HabitCheckInStatus.COMPLETED) {
                        achieved++
                    }
                }
            }
            cursor = cursor.plusDays(1)
        }
        if (denominator == 0) return 0f
        return (achieved.toFloat() / denominator.toFloat()).coerceIn(0f, 1f)
    }

    /** 汇总习惯统计数据（连胜、最佳、总完成天数、总量、近 30 天完成率与本月完成天数）。 */
    fun stats(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        today: LocalDate,
    ): HabitStats = stats(habit, checkInMapFor(habit.id, checkIns), today)

    /** 基于预索引单习惯打卡表汇总习惯统计数据。 */
    fun stats(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        today: LocalDate,
    ): HabitStats {
        var totalCompleted = 0
        var totalAmount = 0
        var monthCompleted = 0
        val currentMonth = YearMonth.from(today)
        for ((date, ci) in checkInMap) {
            if (date.isAfter(today)) continue
            val st = effectiveStatus(habit, ci)
            if (st == HabitCheckInStatus.COMPLETED) {
                totalCompleted++
                if (YearMonth.from(date) == currentMonth) monthCompleted++
            }
            totalAmount += effectiveAmount(habit, ci)
        }
        val windowStart =
            today.minusDays(29).let { thirtyDaysAgo ->
                val start = habit.startDate
                if (start != null && start.isAfter(thirtyDaysAgo) && !start.isAfter(today)) start else thirtyDaysAgo
            }
        return HabitStats(
            currentStreak = currentStreak(habit, checkInMap, today),
            longestStreak = longestStreak(habit, checkInMap, today),
            totalCompletedDays = totalCompleted,
            totalAmount = totalAmount,
            completionRate30d = completionRate(habit, checkInMap, windowStart, today),
            monthCompletedDays = monthCompleted,
        )
    }

    /** 生成单习惯的月度打卡复盘表。 */
    fun monthlyTable(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        yearMonth: YearMonth,
        today: LocalDate,
    ): MonthlyHabitTable = monthlyTable(habit, checkInMapFor(habit.id, checkIns), yearMonth, today)

    /** 基于预索引单习惯打卡表生成月度打卡复盘表。 */
    fun monthlyTable(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        yearMonth: YearMonth,
        today: LocalDate,
    ): MonthlyHabitTable {
        val daysCount = yearMonth.lengthOfMonth()
        val cells = ArrayList<MonthlyHabitDayCell>(daysCount)
        var completed = 0
        var partial = 0
        var skipped = 0
        var scheduled = 0
        var totalAmount = 0
        val target = habit.effectiveTarget

        for (dayOfMonth in 1..daysCount) {
            val date = yearMonth.atDay(dayOfMonth)
            val isFuture = date.isAfter(today)
            val isSched = isScheduledOn(habit, date)
            val ci = checkInMap[date]
            val st = effectiveStatus(habit, ci)
            val amt = effectiveAmount(habit, ci)
            if (!isFuture) {
                if (isSched && st != HabitCheckInStatus.SKIPPED) scheduled++
                when (st) {
                    HabitCheckInStatus.COMPLETED -> {
                        completed++
                    }

                    HabitCheckInStatus.PARTIAL -> {
                        partial++
                    }

                    HabitCheckInStatus.SKIPPED -> {
                        skipped++
                    }

                    HabitCheckInStatus.UNACHIEVED, null -> {}
                }
                totalAmount += amt
            }
            cells +=
                MonthlyHabitDayCell(
                    date = date,
                    status = st,
                    amount = amt,
                    targetAmount = target,
                    note = ci?.note.orEmpty(),
                    scheduled = isSched,
                    isFuture = isFuture,
                    intensityLevel = intensityForSingleHabit(habit, ci),
                )
        }
        val rate = if (scheduled == 0) 0f else (completed.toFloat() / scheduled.toFloat()).coerceIn(0f, 1f)
        return MonthlyHabitTable(
            yearMonth = yearMonth,
            days = cells,
            completedDays = completed,
            partialDays = partial,
            skippedDays = skipped,
            scheduledDays = scheduled,
            totalAmount = totalAmount,
            completionRate = rate,
        )
    }

    /** 生成单习惯的 365 天年度热力图。 */
    fun yearlyHeatmap(
        habit: Habit,
        checkIns: List<HabitCheckIn>,
        endDate: LocalDate,
        days: Int = HEATMAP_DAYS,
    ): YearlyHabitHeatmap = yearlyHeatmap(habit, checkInMapFor(habit.id, checkIns), endDate, days)

    /** 基于预索引单习惯打卡表生成 365 天年度热力图。 */
    fun yearlyHeatmap(
        habit: Habit,
        checkInMap: Map<LocalDate, HabitCheckIn>,
        endDate: LocalDate,
        days: Int = HEATMAP_DAYS,
    ): YearlyHabitHeatmap {
        val count = days.coerceAtLeast(1)
        val startDate = endDate.minusDays((count - 1).toLong())
        val out = ArrayList<HabitHeatmapDay>(count)
        var activeDays = 0
        var totalCompleted = 0
        var cursor = startDate
        while (!cursor.isAfter(endDate)) {
            val ci = checkInMap[cursor]
            val st = effectiveStatus(habit, ci)
            val level = intensityForSingleHabit(habit, ci)
            val achieved = if (st == HabitCheckInStatus.COMPLETED) 1 else 0
            val amt = effectiveAmount(habit, ci)
            if (level > 0) activeDays++
            totalCompleted += achieved
            out +=
                HabitHeatmapDay(
                    date = cursor,
                    intensityLevel = level,
                    achievedCount = achieved,
                    totalAmount = amt,
                    skipped = st == HabitCheckInStatus.SKIPPED,
                )
            cursor = cursor.plusDays(1)
        }
        return YearlyHabitHeatmap(
            startDate = startDate,
            endDate = endDate,
            days = out,
            activeDays = activeDays,
            totalCompleted = totalCompleted,
        )
    }

    /** 生成全部活跃习惯聚合的 365 天热力图（供桌面热力图小组件与总览使用）。 */
    fun aggregateHeatmap(
        habits: List<Habit>,
        checkIns: List<HabitCheckIn>,
        endDate: LocalDate,
        days: Int = HEATMAP_DAYS,
    ): YearlyHabitHeatmap {
        val liveHabits = habits.filter { it.deletedAt == null && !it.archived }
        val habitById = liveHabits.associateBy { it.id }
        val count = days.coerceAtLeast(1)
        val startDate = endDate.minusDays((count - 1).toLong())

        // 按 (date, habitId) 去重取最新记录
        val byDateAndHabit = HashMap<LocalDate, HashMap<String, HabitCheckIn>>()
        for (ci in checkIns) {
            if (ci.deletedAt != null || ci.habitId !in habitById) continue
            if (ci.date.isBefore(startDate) || ci.date.isAfter(endDate)) continue
            val dayMap = byDateAndHabit.getOrPut(ci.date) { HashMap() }
            val prev = dayMap[ci.habitId]
            if (prev == null || ci.updatedAt >= prev.updatedAt) {
                dayMap[ci.habitId] = ci
            }
        }

        val out = ArrayList<HabitHeatmapDay>(count)
        var activeDays = 0
        var totalCompleted = 0
        var cursor = startDate
        while (!cursor.isAfter(endDate)) {
            val dayMap = byDateAndHabit[cursor].orEmpty()
            var achieved = 0
            var partialSum = 0f
            var scheduledCount = 0
            var amtSum = 0
            for (h in liveHabits) {
                if (isScheduledOn(h, cursor)) scheduledCount++
                val ci = dayMap[h.id]
                val ratio = progressRatio(h, ci)
                if (isAchieved(h, ci)) achieved++
                partialSum += ratio
                amtSum += effectiveAmount(h, ci)
            }
            val denom = scheduledCount.coerceAtLeast(liveHabits.size).coerceAtLeast(1)
            val level =
                if (partialSum <= 0f) {
                    0
                } else {
                    val ratio = (partialSum / denom.toFloat()).coerceIn(0f, 1f)
                    when {
                        ratio >= 1f -> 4
                        ratio >= 0.66f -> 3
                        ratio >= 0.33f -> 2
                        else -> 1
                    }
                }
            if (level > 0) activeDays++
            totalCompleted += achieved
            out +=
                HabitHeatmapDay(
                    date = cursor,
                    intensityLevel = level,
                    achievedCount = achieved,
                    totalAmount = amtSum,
                )
            cursor = cursor.plusDays(1)
        }
        return YearlyHabitHeatmap(
            startDate = startDate,
            endDate = endDate,
            days = out,
            activeDays = activeDays,
            totalCompleted = totalCompleted,
        )
    }

    /** 根据习惯模式计算一键点击后的下一条打卡记录。 */
    fun nextQuickCheckIn(
        habit: Habit,
        existing: HabitCheckIn?,
        date: LocalDate,
        now: Long,
        ids: IdGenerator = Ids,
    ): HabitCheckIn {
        val id = existing?.id ?: ids.next()
        val note = existing?.note.orEmpty()
        val target = habit.effectiveTarget
        return when (habit.checkInMode) {
            HabitCheckInMode.COMPLETE_ALL -> {
                val alreadyDone = isAchieved(habit, existing)
                if (alreadyDone) {
                    HabitCheckIn(
                        id = id,
                        habitId = habit.id,
                        date = date,
                        status = HabitCheckInStatus.UNACHIEVED,
                        amount = 0,
                        note = note,
                        updatedAt = now,
                    )
                } else {
                    HabitCheckIn(
                        id = id,
                        habitId = habit.id,
                        date = date,
                        status = HabitCheckInStatus.COMPLETED,
                        amount = target,
                        note = note,
                        updatedAt = now,
                    )
                }
            }

            HabitCheckInMode.AUTO_INCREMENT -> {
                val base =
                    if (existing == null || existing.status == HabitCheckInStatus.SKIPPED || existing.status == HabitCheckInStatus.UNACHIEVED) {
                        0
                    } else {
                        effectiveAmount(habit, existing)
                    }
                val nextAmount = base + habit.effectiveIncrement
                val nextStatus = if (nextAmount >= target) HabitCheckInStatus.COMPLETED else HabitCheckInStatus.PARTIAL
                HabitCheckIn(
                    id = id,
                    habitId = habit.id,
                    date = date,
                    status = nextStatus,
                    amount = nextAmount,
                    note = note,
                    updatedAt = now,
                )
            }

            HabitCheckInMode.MANUAL -> {
                val alreadyDone = isAchieved(habit, existing)
                if (alreadyDone) {
                    HabitCheckIn(
                        id = id,
                        habitId = habit.id,
                        date = date,
                        status = HabitCheckInStatus.UNACHIEVED,
                        amount = 0,
                        note = note,
                        updatedAt = now,
                    )
                } else {
                    HabitCheckIn(
                        id = id,
                        habitId = habit.id,
                        date = date,
                        status = HabitCheckInStatus.COMPLETED,
                        amount = target,
                        note = note,
                        updatedAt = now,
                    )
                }
            }
        }
    }

    /** 构造手动/补签打卡记录，自动按定量目标校准 COMPLETED / PARTIAL。 */
    fun buildCheckIn(
        habit: Habit,
        existing: HabitCheckIn?,
        date: LocalDate,
        status: HabitCheckInStatus,
        amount: Int,
        note: String,
        now: Long,
        ids: IdGenerator = Ids,
    ): HabitCheckIn {
        val target = habit.effectiveTarget
        val cleanAmount = amount.coerceAtLeast(0)
        val resolvedStatus =
            when (status) {
                HabitCheckInStatus.SKIPPED -> {
                    HabitCheckInStatus.SKIPPED
                }

                HabitCheckInStatus.UNACHIEVED -> {
                    HabitCheckInStatus.UNACHIEVED
                }

                HabitCheckInStatus.COMPLETED -> {
                    if (habit.checkInMode == HabitCheckInMode.COMPLETE_ALL) {
                        HabitCheckInStatus.COMPLETED
                    } else if (cleanAmount >= target) {
                        HabitCheckInStatus.COMPLETED
                    } else if (cleanAmount > 0) {
                        HabitCheckInStatus.PARTIAL
                    } else {
                        HabitCheckInStatus.COMPLETED
                    }
                }

                HabitCheckInStatus.PARTIAL -> {
                    when {
                        cleanAmount >= target -> HabitCheckInStatus.COMPLETED
                        cleanAmount > 0 -> HabitCheckInStatus.PARTIAL
                        else -> HabitCheckInStatus.UNACHIEVED
                    }
                }
            }
        val resolvedAmount =
            when (resolvedStatus) {
                HabitCheckInStatus.COMPLETED -> if (cleanAmount > 0) cleanAmount else target
                HabitCheckInStatus.PARTIAL -> cleanAmount
                HabitCheckInStatus.SKIPPED, HabitCheckInStatus.UNACHIEVED -> 0
            }
        return HabitCheckIn(
            id = existing?.id ?: ids.next(),
            habitId = habit.id,
            date = date,
            status = resolvedStatus,
            amount = resolvedAmount,
            note = note.trim(),
            updatedAt = now,
        )
    }

    private fun intensityForSingleHabit(
        habit: Habit,
        checkIn: HabitCheckIn?,
    ): Int {
        val st = effectiveStatus(habit, checkIn) ?: return 0
        return when (st) {
            HabitCheckInStatus.SKIPPED, HabitCheckInStatus.UNACHIEVED -> {
                0
            }

            HabitCheckInStatus.COMPLETED -> {
                val target = habit.effectiveTarget
                val amt = effectiveAmount(habit, checkIn)
                if (habit.checkInMode == HabitCheckInMode.COMPLETE_ALL) {
                    4
                } else if (amt >= target * 2) {
                    4
                } else {
                    3
                }
            }

            HabitCheckInStatus.PARTIAL -> {
                val ratio = progressRatio(habit, checkIn)
                when {
                    ratio >= 0.66f -> 2
                    ratio > 0f -> 1
                    else -> 0
                }
            }
        }
    }

    private fun buildWeeklyAchievedCounts(
        habit: Habit,
        map: Map<LocalDate, HabitCheckIn>,
    ): Map<LocalDate, Int> {
        val counts = HashMap<LocalDate, Int>()
        for ((date, ci) in map) {
            if (isAchieved(habit, ci)) {
                val weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                counts[weekStart] = (counts[weekStart] ?: 0) + 1
            }
        }
        return counts
    }
}
