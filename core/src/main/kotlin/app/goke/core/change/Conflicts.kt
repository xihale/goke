package app.goke.core.change

import app.goke.core.model.Course
import app.goke.core.model.Event
import app.goke.core.model.Freq
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.EventExpander
import app.goke.core.time.SemesterCalendar
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class Conflict(
    val aId: String,
    val aTitle: String,
    val bId: String,
    val bTitle: String,
    val start: LocalDateTime,
)

/** 冲突检测：同时考虑课程、日程（不含全天）。只报告涉及 [focusIds] 的冲突。 */
object Conflicts {
    private data class Slot(
        val ownerId: String,
        val title: String,
        val start: LocalDateTime,
        val end: LocalDateTime,
    )

    fun detect(
        snapshot: Snapshot,
        focusIds: Set<String>,
        limit: Int = 30,
    ): List<Conflict> {
        if (focusIds.isEmpty() || limit <= 0) return emptyList()
        val live = snapshot.live()
        val semester = live.currentSemester ?: return emptyList()
        val cal = SemesterCalendar(semester)
        val from = cal.weekStart(1)
        val to = cal.weekEnd(cal.totalWeeks)
        val slotsByDate = HashMap<LocalDate, MutableList<Slot>>()
        val focus = mutableListOf<Slot>()

        fun addSlot(slot: Slot) {
            if (slot.ownerId in focusIds) focus += slot
            forEachOccupiedDate(slot.start, slot.end) { day ->
                slotsByDate.getOrPut(day) { mutableListOf() }.add(slot)
            }
        }
        for (o in CourseExpander.occurrences(semester, live.courses, live.exceptions, from, to)) {
            addSlot(Slot(o.course.id, o.course.name, o.start, o.end))
        }
        for (e in live.events) {
            if (e.allDay) continue
            for (o in EventExpander.occurrences(e, from, to)) {
                addSlot(Slot(e.id, e.title, o.start, o.end))
            }
        }
        if (focus.isEmpty()) return emptyList()
        val result = mutableListOf<Conflict>()
        val seen = HashSet<String>()
        for (a in focus) {
            val aDate = a.start.toLocalDate()
            var day = aDate
            val lastDay = occupiedEndDate(a.start, a.end)
            while (!day.isAfter(lastDay)) {
                val bucket = slotsByDate[day]
                if (bucket != null) {
                    for (b in bucket) {
                        if (a.ownerId == b.ownerId) continue
                        if (a.start < b.end && b.start < a.end) {
                            val key =
                                if (a.ownerId <= b.ownerId) {
                                    "${a.ownerId}|${b.ownerId}$aDate"
                                } else {
                                    "${b.ownerId}|${a.ownerId}$aDate"
                                }
                            if (seen.add(key)) {
                                result += Conflict(a.ownerId, a.title, b.ownerId, b.title, maxOf(a.start, b.start))
                                if (result.size >= limit) return result
                            }
                        }
                    }
                }
                day = day.plusDays(1)
            }
        }
        return result
    }

    fun focusIds(cs: ChangeSet): Set<String> =
        cs.changes
            .filter { it !is Change.Remove }
            .map { it.record }
            .filter { it is Course || it is Event }
            .map { it.id }
            .toSet()
}

private fun occupiedEndDate(
    start: LocalDateTime,
    end: LocalDateTime,
): LocalDate = if (end.isAfter(start)) end.minusNanos(1).toLocalDate() else start.toLocalDate()

private inline fun forEachOccupiedDate(
    start: LocalDateTime,
    end: LocalDateTime,
    action: (LocalDate) -> Unit,
) {
    var day = start.toLocalDate()
    val lastDay = occupiedEndDate(start, end)
    while (!day.isAfter(lastDay)) {
        action(day)
        day = day.plusDays(1)
    }
}

private data class Occ(
    val ownerId: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val course: Boolean,
)

/** 时间块与别的事重叠的一次：[title] 是被挡住的那位（课程名或另一条待办）。 */
data class SlotClash(
    val at: LocalDateTime,
    val title: String,
    val course: Boolean,
)

/**
 * 待办时间块（含重复展开）与课程 / 其它已排待办的重叠检查。
 * [instances] 是要落地的日期（重复规则已展开）；[excludeId] 是正在编辑的待办自己。
 */
fun clashesOf(
    snapshot: Snapshot,
    excludeId: String?,
    instances: List<LocalDate>,
    start: LocalTime,
    minutes: Int,
    limit: Int = 6,
): List<SlotClash> {
    if (instances.isEmpty() || minutes <= 0 || limit <= 0) return emptyList()
    val sortedInstances = instances.distinct().sorted()
    val live = snapshot.live()
    val from = sortedInstances.first()
    val lastStart = LocalDateTime.of(sortedInstances.last(), start)
    val to = occupiedEndDate(lastStart, lastStart.plusMinutes(minutes.toLong()))
    val takenByDate = HashMap<LocalDate, MutableList<Occ>>()

    fun addTaken(occ: Occ) {
        val occStart = occ.start.toLocalDate()
        val occEnd = occupiedEndDate(occ.start, occ.end)
        if (occEnd.isBefore(from) || occStart.isAfter(to)) return
        var day = if (occStart.isBefore(from)) from else occStart
        val lastDay = if (occEnd.isAfter(to)) to else occEnd
        while (!day.isAfter(lastDay)) {
            takenByDate.getOrPut(day) { mutableListOf() }.add(occ)
            day = day.plusDays(1)
        }
    }
    live.currentSemester?.let { sem ->
        for (o in CourseExpander.occurrences(sem, live.courses, live.exceptions, from, to)) {
            addTaken(Occ(o.course.id, o.course.name, o.start, o.end, course = true))
        }
    }
    for (t in live.tasks) {
        if (t.id == excludeId || t.done) continue
        val b = t.blockStart ?: continue
        addTaken(Occ(t.id, t.title, b, b.plusMinutes((t.blockMinutes ?: 60).toLong()), course = false))
    }
    if (takenByDate.isEmpty()) return emptyList()
    val out = mutableListOf<SlotClash>()
    val seen = HashSet<String>()
    val durationMinutes = minutes.toLong()
    for (d in sortedInstances) {
        val a0 = LocalDateTime.of(d, start)
        if (out.size >= limit && out.count { it.at < a0 } >= limit) break
        val a1 = a0.plusMinutes(durationMinutes)
        var day = d
        val lastDay = occupiedEndDate(a0, a1)
        while (!day.isAfter(lastDay)) {
            val bucket = takenByDate[day]
            if (bucket != null) {
                for (s in bucket) {
                    if (a0 < s.end && s.start < a1 && seen.add(s.ownerId + d)) {
                        out += SlotClash(maxOf(a0, s.start), s.title, s.course)
                    }
                }
            }
            day = day.plusDays(1)
        }
    }
    return out.sortedBy { it.at }.take(limit)
}

/** 把重复规则展开成要落地的日期（含起始日），最多 [cap] 个、最多往后半年。 */
fun repeatInstances(
    date: LocalDate,
    freq: Freq?,
    until: LocalDate?,
    cap: Int = 60,
): List<LocalDate> {
    if (freq == null) return listOf(date)
    val end = minOf(until ?: date.plusMonths(6), date.plusMonths(6))
    val step = until?.plusDays(1)?.let { ChronoUnit.DAYS.between(date, it) } ?: Long.MAX_VALUE
    val out = mutableListOf<LocalDate>()
    var i = 0L
    while (out.size < cap) {
        val d =
            when (freq) {
                Freq.DAILY -> date.plusDays(i)
                Freq.WEEKLY -> date.plusWeeks(i)
                Freq.MONTHLY -> date.plusMonths(i)
                Freq.YEARLY -> date.plusYears(i)
            }
        if (d > end || i >= step) break
        out += d
        i++
    }
    return out.ifEmpty { listOf(date) }
}
