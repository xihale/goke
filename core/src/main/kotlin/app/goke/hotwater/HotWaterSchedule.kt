package app.goke.hotwater

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** 宿舍热水供水时段类型。 */
enum class HotWaterSlotKind {
    /** 冬季早间（12.1–次年 3.1）：07:00–08:30。 */
    MORNING,

    /** 午间：12:00–14:00。 */
    NOON,

    /** 晚间：17:30–24:00。 */
    EVENING,
}

/** 单个供水时段，[startMinutes] 与 [endMinutes] 为当日分钟数（24:00 记作 1440）。 */
data class HotWaterWindow(
    val kind: HotWaterSlotKind,
    val startMinutes: Int,
    val endMinutes: Int,
) {
    val startLabel: String get() = HotWaterSchedule.formatMinutes(startMinutes)
    val endLabel: String get() = HotWaterSchedule.formatMinutes(endMinutes)
    val rangeLabel: String get() = "$startLabel–$endLabel"

    fun startDateTimeOn(date: LocalDate): LocalDateTime = date.atStartOfDay().plusMinutes(startMinutes.toLong())

    fun endDateTimeOn(date: LocalDate): LocalDateTime = date.atStartOfDay().plusMinutes(endMinutes.toLong())
}

/** 某时刻的供水状态快照，供页面与小组件复用。 */
data class HotWaterSupplyState(
    val isWinter: Boolean,
    val isSupplying: Boolean,
    val activeWindow: HotWaterWindow?,
    val minutesUntilEnd: Int?,
    val nextWindow: HotWaterWindow,
    val nextWindowStart: LocalDateTime,
    val todayWindows: List<HotWaterWindow>,
) {
    val isEndingSoon: Boolean
        get() = isSupplying && minutesUntilEnd != null && minutesUntilEnd in 1..HotWaterSchedule.ENDING_SOON_MINUTES
}

/**
 * 宿舍热水供水时间表：
 * - 午间：12:00–14:00
 * - 晚间：17:30–24:00
 * - 冬季（12.1–次年 3.1，含首尾）：07:00–08:30
 */
object HotWaterSchedule {
    const val ENDING_SOON_MINUTES = 20

    val WINTER_MORNING = HotWaterWindow(HotWaterSlotKind.MORNING, 7 * 60, 8 * 60 + 30)
    val NOON = HotWaterWindow(HotWaterSlotKind.NOON, 12 * 60, 14 * 60)
    val EVENING = HotWaterWindow(HotWaterSlotKind.EVENING, 17 * 60 + 30, 24 * 60)

    /** 冬季区间为每年 12 月 1 日至次年 3 月 1 日（含当天）。 */
    fun isWinterDate(date: LocalDate): Boolean {
        val m = date.monthValue
        return m == 12 || m == 1 || m == 2 || (m == 3 && date.dayOfMonth == 1)
    }

    fun windowsForDate(date: LocalDate): List<HotWaterWindow> =
        if (isWinterDate(date)) {
            listOf(WINTER_MORNING, NOON, EVENING)
        } else {
            listOf(NOON, EVENING)
        }

    /** 返回当日全部供水状态切换边界：各时段开始、停水前 [ENDING_SOON_MINUTES] 分钟与时段结束。 */
    fun transitionTimesForDate(date: LocalDate): List<LocalDateTime> =
        buildList {
            for (window in windowsForDate(date)) {
                val start = window.startDateTimeOn(date)
                val end = window.endDateTimeOn(date)
                val endingSoonStart = end.minusMinutes(ENDING_SOON_MINUTES.toLong())
                add(start)
                if (endingSoonStart.isAfter(start)) {
                    add(endingSoonStart)
                }
                add(end)
            }
        }

    fun statusAt(now: LocalDateTime): HotWaterSupplyState {
        val today = now.toLocalDate()
        val isWinter = isWinterDate(today)
        val todayWindows = windowsForDate(today)

        val active =
            todayWindows.firstOrNull { w ->
                !now.isBefore(w.startDateTimeOn(today)) && now.isBefore(w.endDateTimeOn(today))
            }
        val upcomingToday =
            todayWindows.firstOrNull { w ->
                now.isBefore(w.startDateTimeOn(today))
            }

        val (nextWindow, nextStart) =
            if (upcomingToday != null) {
                upcomingToday to upcomingToday.startDateTimeOn(today)
            } else {
                val tomorrow = today.plusDays(1)
                val firstTomorrow = windowsForDate(tomorrow).first()
                firstTomorrow to firstTomorrow.startDateTimeOn(tomorrow)
            }

        val minutesUntilEnd =
            active?.let { w ->
                minutesCeil(now, w.endDateTimeOn(today))
            }

        return HotWaterSupplyState(
            isWinter = isWinter,
            isSupplying = active != null,
            activeWindow = active,
            minutesUntilEnd = minutesUntilEnd,
            nextWindow = nextWindow,
            nextWindowStart = nextStart,
            todayWindows = todayWindows,
        )
    }

    fun formatMinutes(totalMinutes: Int): String {
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return "%02d:%02d".format(h, m)
    }

    private fun minutesCeil(
        from: LocalDateTime,
        to: LocalDateTime,
    ): Int {
        val seconds = ChronoUnit.SECONDS.between(from, to)
        if (seconds <= 0L) return 0
        return ((seconds + 59L) / 60L).toInt()
    }
}
