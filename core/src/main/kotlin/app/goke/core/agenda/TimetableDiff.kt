package app.goke.core.agenda

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets

enum class CellKind { NORMAL, ADDED, MODIFIED, REMOVED }

data class TimetableCell(
    val occ: CourseOccurrence,
    val kind: CellKind,
)

/** 结构化同步 Diff 类别：绿色新增、红色删除、蓝色修改。 */
enum class DiffKind { ADDED, MODIFIED, REMOVED }

/** 单字段前后对比（用于蓝色修改项明细）。 */
data class FieldDiff(
    val field: String,
    val before: String,
    val after: String,
)

/** 一条课表同步变更记录（对应课程、考试或单周调停课异常）。 */
data class SyncDiffEntry(
    val id: String,
    val kind: DiffKind,
    val courseName: String,
    val isExam: Boolean = false,
    val summary: String = "",
    val weeks: Set<Int> = emptySet(),
    val fieldDiffs: List<FieldDiff> = emptyList(),
)

/** 一次教务同步的结构化课表 Diff 报告。 */
data class SyncDiffReport(
    val entries: List<SyncDiffEntry>,
) {
    val addedCount: Int get() = entries.count { it.kind == DiffKind.ADDED }
    val modifiedCount: Int get() = entries.count { it.kind == DiffKind.MODIFIED }
    val removedCount: Int get() = entries.count { it.kind == DiffKind.REMOVED }
    val isEmpty: Boolean get() = entries.isEmpty()

    /** 受影响的所有周次（升序去重），便于预览时直接定位到首周变更。 */
    val affectedWeeks: List<Int>
        get() = entries.flatMap { it.weeks }.distinct().sorted()

    /** 用于通知栏或横幅的精简变更摘要（例如：`新增 1 项 · 修改 2 项 · 删除 1 项`）。 */
    fun notificationSummary(): String {
        val parts = mutableListOf<String>()
        if (addedCount > 0) parts += "新增 $addedCount 项"
        if (modifiedCount > 0) parts += "修改 $modifiedCount 项"
        if (removedCount > 0) parts += "删除 $removedCount 项"
        return parts.joinToString(" · ")
    }
}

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
    private val DAY_LABELS = arrayOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

    private fun dayLabel(dow: Int): String = DAY_LABELS.getOrElse(dow) { "周$dow" }

    private fun periodLabel(
        start: Int,
        end: Int,
    ): String = if (start == end) "第${start}节" else "$start–${end}节"

    private fun timeLabel(c: Course): String {
        val base = "${dayLabel(c.dayOfWeek)} ${periodLabel(c.startPeriod, c.endPeriod)}"
        val st = c.startTime
        val et = c.endTime
        return if (st != null && et != null) "$base (${"%02d:%02d".format(st.hour, st.minute)}–${"%02d:%02d".format(et.hour, et.minute)})" else base
    }

    private fun courseSummary(c: Course): String {
        val parts = mutableListOf(timeLabel(c))
        if (c.room.isNotBlank()) parts += c.room
        if (c.weeks.isNotEmpty()) parts += WeekSets.format(c.weeks)
        return parts.joinToString(" · ")
    }

    private fun computeCourseFieldDiffs(
        before: Course,
        after: Course,
    ): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()
        if (before.name != after.name) {
            diffs += FieldDiff("名称", before.name, after.name)
        }
        val beforeTime = timeLabel(before)
        val afterTime = timeLabel(after)
        if (beforeTime != afterTime) {
            diffs += FieldDiff("时间", beforeTime, afterTime)
        }
        if (before.room != after.room) {
            diffs += FieldDiff("教室", before.room.ifBlank { "无" }, after.room.ifBlank { "无" })
        }
        if (before.teacher != after.teacher) {
            diffs += FieldDiff("教师", before.teacher.ifBlank { "无" }, after.teacher.ifBlank { "无" })
        }
        if (before.weeks != after.weeks) {
            diffs += FieldDiff("周次", WeekSets.format(before.weeks), WeekSets.format(after.weeks))
        }
        if (before.note != after.note) {
            diffs += FieldDiff("备注", before.note.ifBlank { "无" }, after.note.ifBlank { "无" })
        }
        return diffs
    }

    /** 将 [ChangeSet] 中的课程、考试与调停课变更整理为结构化 [SyncDiffReport]。 */
    fun fromChangeSet(
        before: Snapshot,
        changeSet: ChangeSet,
    ): SyncDiffReport {
        val coursesById = before.courses.associateBy { it.id }.toMutableMap()
        for (ch in changeSet.changes) {
            if (ch is Change.Add && ch.after is Course) coursesById[ch.after.id] = ch.after
            if (ch is Change.Modify && ch.after is Course) coursesById[ch.after.id] = ch.after
        }
        val removedCourseIds =
            changeSet.changes
                .filterIsInstance<Change.Remove>()
                .mapNotNull { (it.before as? Course)?.id }
                .toSet()

        val entries = mutableListOf<SyncDiffEntry>()
        for (ch in changeSet.changes) {
            when (ch) {
                is Change.Add -> {
                    when (val rec = ch.after) {
                        is Course -> {
                            entries +=
                                SyncDiffEntry(
                                    id = "add:${rec.id}",
                                    kind = DiffKind.ADDED,
                                    courseName = rec.name,
                                    isExam = rec.isExam,
                                    summary = courseSummary(rec),
                                    weeks = rec.weeks,
                                )
                        }

                        is CourseException -> {
                            val parent = coursesById[rec.courseId]
                            val name = parent?.name ?: rec.courseId
                            val isExam = parent?.isExam == true
                            if (rec.type == ExceptionType.CANCEL) {
                                entries +=
                                    SyncDiffEntry(
                                        id = "ex-cancel:${rec.id}",
                                        kind = DiffKind.REMOVED,
                                        courseName = name,
                                        isExam = isExam,
                                        summary = "第${rec.week}周停课",
                                        weeks = setOf(rec.week),
                                    )
                            } else {
                                val diffs = buildExceptionFieldDiffs(parent, rec)
                                val affected = setOfNotNull(rec.week, rec.newWeek)
                                entries +=
                                    SyncDiffEntry(
                                        id = "ex-resched:${rec.id}",
                                        kind = DiffKind.MODIFIED,
                                        courseName = name,
                                        isExam = isExam,
                                        summary = "第${rec.week}周调课",
                                        weeks = affected,
                                        fieldDiffs = diffs,
                                    )
                            }
                        }

                        else -> {}
                    }
                }

                is Change.Remove -> {
                    when (val rec = ch.before) {
                        is Course -> {
                            entries +=
                                SyncDiffEntry(
                                    id = "rem:${rec.id}",
                                    kind = DiffKind.REMOVED,
                                    courseName = rec.name,
                                    isExam = rec.isExam,
                                    summary = courseSummary(rec),
                                    weeks = rec.weeks,
                                )
                        }

                        is CourseException -> {
                            if (rec.courseId in removedCourseIds) continue
                            val parent = coursesById[rec.courseId]
                            val name = parent?.name ?: rec.courseId
                            val isExam = parent?.isExam == true
                            if (rec.type == ExceptionType.CANCEL) {
                                entries +=
                                    SyncDiffEntry(
                                        id = "ex-restore:${rec.id}",
                                        kind = DiffKind.ADDED,
                                        courseName = name,
                                        isExam = isExam,
                                        summary = "第${rec.week}周恢复上课",
                                        weeks = setOf(rec.week),
                                    )
                            } else {
                                entries +=
                                    SyncDiffEntry(
                                        id = "ex-revert:${rec.id}",
                                        kind = DiffKind.MODIFIED,
                                        courseName = name,
                                        isExam = isExam,
                                        summary = "第${rec.week}周恢复原安排",
                                        weeks = setOfNotNull(rec.week, rec.newWeek),
                                        fieldDiffs = listOf(FieldDiff("调课", "已调课", "恢复原时间/教室")),
                                    )
                            }
                        }

                        else -> {}
                    }
                }

                is Change.Modify -> {
                    when {
                        ch.before is Course && ch.after is Course -> {
                            val diffs = computeCourseFieldDiffs(ch.before, ch.after)
                            if (diffs.isNotEmpty()) {
                                entries +=
                                    SyncDiffEntry(
                                        id = "mod:${ch.after.id}",
                                        kind = DiffKind.MODIFIED,
                                        courseName = ch.after.name,
                                        isExam = ch.after.isExam,
                                        summary = courseSummary(ch.after),
                                        weeks = ch.before.weeks + ch.after.weeks,
                                        fieldDiffs = diffs,
                                    )
                            }
                        }

                        ch.before is CourseException && ch.after is CourseException -> {
                            val parent = coursesById[ch.after.courseId]
                            val name = parent?.name ?: ch.after.courseId
                            val isExam = parent?.isExam == true
                            val diffs = buildExceptionFieldDiffs(parent, ch.after)
                            entries +=
                                SyncDiffEntry(
                                    id = "ex-mod:${ch.after.id}",
                                    kind = DiffKind.MODIFIED,
                                    courseName = name,
                                    isExam = isExam,
                                    summary = "第${ch.after.week}周调课更新",
                                    weeks = setOfNotNull(ch.before.week, ch.before.newWeek, ch.after.week, ch.after.newWeek),
                                    fieldDiffs = diffs,
                                )
                        }
                    }
                }
            }
        }
        val order = mapOf(DiffKind.ADDED to 0, DiffKind.MODIFIED to 1, DiffKind.REMOVED to 2)
        return SyncDiffReport(
            entries = entries.sortedWith(compareBy({ order[it.kind] ?: 9 }, { it.courseName }, { it.id })),
        )
    }

    private fun buildExceptionFieldDiffs(
        parent: Course?,
        ex: CourseException,
    ): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()
        val oldDay = parent?.dayOfWeek
        val oldSp = parent?.startPeriod
        val oldEp = parent?.endPeriod
        val newDay = ex.newDayOfWeek ?: oldDay
        val newSp = ex.newStartPeriod ?: oldSp
        val newEp = ex.newEndPeriod ?: oldEp
        if (ex.newWeek != null && ex.newWeek != ex.week) {
            diffs += FieldDiff("周次", "第${ex.week}周", "第${ex.newWeek}周")
        }
        if (oldDay != null && oldSp != null && oldEp != null && newDay != null && newSp != null && newEp != null &&
            (oldDay != newDay || oldSp != newSp || oldEp != newEp)
        ) {
            diffs += FieldDiff("时间", "${dayLabel(oldDay)} ${periodLabel(oldSp, oldEp)}", "${dayLabel(newDay)} ${periodLabel(newSp, newEp)}")
        }
        val newRoom = ex.newRoom
        if (newRoom != null && newRoom != (parent?.room ?: "")) {
            diffs += FieldDiff("教室", parent?.room?.ifBlank { "无" } ?: "原教室", newRoom.ifBlank { "无" })
        }
        return diffs
    }

    private fun occurrences(
        s: Snapshot,
        week: Int,
        semesterId: String? = null,
    ): List<CourseOccurrence> {
        val live = s.live()
        val sem =
            semesterId?.let { id -> live.semesters.firstOrNull { it.id == id } }
                ?: live.currentSemester
                ?: return emptyList()
        return CourseExpander.occurrencesInWeek(sem, live.courses, live.exceptions, week)
    }

    private fun sig(o: CourseOccurrence) = "${o.course.id}|${o.date}|${o.startPeriod}|${o.endPeriod}|${o.room}|${o.course.name}"

    private fun slotKey(o: CourseOccurrence) = "${o.course.id}|${o.date}|${o.startPeriod}|${o.endPeriod}"

    fun week(
        before: Snapshot,
        after: Snapshot?,
        week: Int,
        semesterId: String? = null,
    ): List<TimetableCell> {
        val b = occurrences(before, week, semesterId)
        if (after == null) return b.map { TimetableCell(it, CellKind.NORMAL) }
        val a = occurrences(after, week, semesterId)
        val aSigs = a.map(::sig).toSet()
        val bSigs = b.map(::sig).toSet()
        val aSlotKeys = a.map(::slotKey).toSet()
        val oldIds =
            before
                .live()
                .courses
                .map { it.id }
                .toSet()
        val beforeCells =
            b.mapNotNull { occ ->
                when {
                    sig(occ) in aSigs -> TimetableCell(occ, CellKind.NORMAL)

                    // 同课同格原地改教室/名称等：不再叠加 REMOVED，由下方 MODIFIED 单卡直接展示
                    slotKey(occ) in aSlotKeys -> null

                    else -> TimetableCell(occ, CellKind.REMOVED)
                }
            }
        val afterCells =
            a.filter { sig(it) !in bSigs }.map {
                TimetableCell(it, if (it.course.id in oldIds) CellKind.MODIFIED else CellKind.ADDED)
            }
        return beforeCells + afterCells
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
