package app.goke.core.agenda

import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar

enum class CellKind { NORMAL, ADDED, MODIFIED, REMOVED }

data class TimetableCell(
    val occ: CourseOccurrence,
    val kind: CellKind,
)

/** 课表预览中新增/修改课次与已有课程的时间冲突明细。 */
data class PreviewConflict(
    val week: Int,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val incomingCourseId: String,
    val incomingName: String,
    val existingName: String,
)

/** 课表一周的单元格；传入 Dry Run 之后的快照时，标出新增 / 修改 / 删除（用于「在课表上预览」）。 */
object TimetableDiff {
    private fun occurrences(
        s: Snapshot,
        week: Int,
    ): List<CourseOccurrence> {
        val live = s.live()
        val sem = live.currentSemester ?: return emptyList()
        return CourseExpander.occurrencesInWeek(sem, live.courses, live.exceptions, week)
    }

    private fun sig(o: CourseOccurrence) = "${o.course.id}|${o.date}|${o.startPeriod}|${o.endPeriod}|${o.room}|${o.course.name}"

    fun week(
        before: Snapshot,
        after: Snapshot?,
        week: Int,
    ): List<TimetableCell> {
        val b = occurrences(before, week)
        if (after == null) return b.map { TimetableCell(it, CellKind.NORMAL) }
        val a = occurrences(after, week)
        val aSigs = a.map(::sig).toSet()
        val bSigs = b.map(::sig).toSet()
        val oldIds =
            before
                .live()
                .courses
                .map { it.id }
                .toSet()
        return b.map { TimetableCell(it, if (sig(it) in aSigs) CellKind.NORMAL else CellKind.REMOVED) } +
            a.filter { sig(it) !in bSigs }.map { TimetableCell(it, if (it.course.id in oldIds) CellKind.MODIFIED else CellKind.ADDED) }
    }

    fun previewConflicts(
        before: Snapshot,
        after: Snapshot,
    ): List<PreviewConflict> {
        val sem = after.live().currentSemester ?: before.live().currentSemester ?: return emptyList()
        val out = mutableListOf<PreviewConflict>()
        for (w in 1..sem.totalWeeks) {
            val cells = week(before, after, w)
            val incoming = cells.filter { it.kind == CellKind.ADDED || it.kind == CellKind.MODIFIED }
            if (incoming.isEmpty()) continue
            val existing = cells.filter { it.kind == CellKind.NORMAL }
            if (existing.isEmpty()) continue
            for (inc in incoming) {
                val io = inc.occ
                for (ex in existing) {
                    val eo = ex.occ
                    if (eo.course.id == io.course.id) continue
                    if (eo.date != io.date) continue
                    if (eo.startPeriod <= io.endPeriod && io.startPeriod <= eo.endPeriod) {
                        out +=
                            PreviewConflict(
                                week = w,
                                dayOfWeek = io.date.dayOfWeek.value,
                                startPeriod = maxOf(io.startPeriod, eo.startPeriod),
                                endPeriod = minOf(io.endPeriod, eo.endPeriod),
                                incomingCourseId = io.course.id,
                                incomingName = io.course.name,
                                existingName = eo.course.name,
                            )
                    }
                }
            }
        }
        return out
            .distinctBy { listOf(it.week, it.dayOfWeek, it.startPeriod, it.endPeriod, it.incomingCourseId, it.existingName) }
            .sortedWith(compareBy({ it.week }, { it.dayOfWeek }, { it.startPeriod }, { it.existingName }))
    }

    fun weekOfDate(
        s: Snapshot,
        date: java.time.LocalDate,
    ): Int? = s.live().currentSemester?.let { SemesterCalendar(it).weekOf(date) }
}
