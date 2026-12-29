package app.goke.share

private val FIVE_DAYS = listOf(1, 2, 3, 4, 5)
private val SEVEN_DAYS_MONDAY_FIRST = listOf(1, 2, 3, 4, 5, 6, 7)
private val SEVEN_DAYS_SUNDAY_FIRST = listOf(7, 1, 2, 3, 4, 5, 6)

/**
 * Resolves the ordered ISO weekday numbers (1 = Monday .. 7 = Sunday) displayed in timetable grids.
 *
 * - When [showWeekend] is false, always returns Monday..Friday (`[1, 2, 3, 4, 5]`).
 * - When [showWeekend] is true and [weekStartsMonday] is true, returns `[1, 2, 3, 4, 5, 6, 7]`.
 * - When [showWeekend] is true and [weekStartsMonday] is false, returns `[7, 1, 2, 3, 4, 5, 6]`.
 */
internal fun resolveTimetableVisibleDays(
    showWeekend: Boolean,
    weekStartsMonday: Boolean,
): List<Int> =
    when {
        !showWeekend -> FIVE_DAYS
        weekStartsMonday -> SEVEN_DAYS_MONDAY_FIRST
        else -> SEVEN_DAYS_SUNDAY_FIRST
    }

/** Maps a visual column span `col1..col2` (0-based, in either direction) to ordered ISO weekdays. */
internal fun resolveBoxSelectedDays(
    visibleDays: List<Int>,
    col1: Int,
    col2: Int,
): List<Int> {
    if (visibleDays.isEmpty()) return emptyList()
    val startCol = minOf(col1, col2).coerceIn(0, visibleDays.lastIndex)
    val endCol = maxOf(col1, col2).coerceIn(0, visibleDays.lastIndex)
    return (startCol..endCol).map { visibleDays[it] }
}

/** Maps a horizontal course drag delta in visual columns from [origDow] to the target ISO weekday. */
internal fun resolveCourseDragTargetDay(
    visibleDays: List<Int>,
    origDow: Int,
    colDelta: Int,
): Int {
    val origCol = visibleDays.indexOf(origDow)
    if (origCol < 0) return origDow
    val targetCol = (origCol + colDelta).coerceIn(0, visibleDays.lastIndex)
    return visibleDays[targetCol]
}
