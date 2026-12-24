package app.goke.ui

import android.content.Context
import app.goke.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun Context.weekdayShort(dow: Int): String = resources.getStringArray(R.array.weekday_short)[(dow - 1).coerceIn(0, 6)]

fun Context.weekdayFull(dow: Int): String = resources.getStringArray(R.array.weekday_full)[(dow - 1).coerceIn(0, 6)]

fun Context.monthDay(d: LocalDate): String = getString(R.string.fmt_month_day, d.monthValue, d.dayOfMonth)

fun Context.monthDayWeekday(d: LocalDate): String = getString(R.string.fmt_month_day_weekday, d.monthValue, d.dayOfMonth, weekdayFull(d.dayOfWeek.value))

fun Context.yearMonth(d: LocalDate): String = getString(R.string.fmt_year_month, d.year, d.monthValue)

fun Context.fullDate(d: LocalDate): String = getString(R.string.fmt_full_date, d.year, d.monthValue, d.dayOfMonth, weekdayFull(d.dayOfWeek.value))

private val HM = DateTimeFormatter.ofPattern("HH:mm")

fun LocalTime.hm(): String = format(HM)

fun LocalDateTime.hm(): String = format(HM)

/** 时长文本：不足一小时显示「N 分钟」，超过显示「N 小时 M 分」。 */
fun Context.durationLabel(millis: Long): String {
    val m = (millis + 59_999) / 60_000
    return if (m >= 60) getString(R.string.dur_h_m, m / 60, m % 60) else getString(R.string.dur_min, m)
}

/** 列表里的紧凑日期：今天 / 明天 / 10月22日，带时间则追加 HH:mm。 */
fun Context.dueLabel(
    dt: LocalDateTime,
    hasTime: Boolean,
    today: LocalDate,
): String {
    val d = dt.toLocalDate()
    val day =
        when (d) {
            today -> getString(R.string.today)
            today.plusDays(1) -> getString(R.string.tomorrow)
            today.minusDays(1) -> getString(R.string.yesterday)
            else -> monthDay(d)
        }
    return if (hasTime) "$day ${dt.hm()}" else day
}

/** 列表/小组件里的任务时间标签：时间块任务显示开始时间与时长区间，普通任务显示截止时间。 */
fun Context.taskTimeLabel(
    blockStart: LocalDateTime?,
    blockMinutes: Int?,
    due: LocalDateTime?,
    dueHasTime: Boolean,
    today: LocalDate,
): String? {
    if (blockStart != null) {
        val startLabel = dueLabel(blockStart, true, today)
        return if (blockMinutes != null && blockMinutes > 0) {
            "$startLabel–${blockStart.plusMinutes(blockMinutes.toLong()).hm()}"
        } else {
            startLabel
        }
    }
    return due?.let { dueLabel(it, dueHasTime, today) }
}

private val ROOM_SPLIT_RE = Regex("""[,，/、;；]+""")

/** 多教室智能折叠：超过 maxInline 间时折叠为「首间 等 N 处」，避免实验室长串截断噪音。 */
fun Context.formatRooms(
    room: String,
    maxInline: Int = 2,
): String {
    val parts = room.split(ROOM_SPLIT_RE).map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> ""
        parts.size <= maxInline -> parts.joinToString(" / ")
        else -> getString(R.string.fmt_rooms_folded, parts.first(), parts.size)
    }
}

/** 详情卡完整地点展示：不折叠多教室，保留全部地点。 */
fun formatAllRooms(room: String): String =
    room
        .split(ROOM_SPLIT_RE)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" / ")
        .ifEmpty { room.trim() }
