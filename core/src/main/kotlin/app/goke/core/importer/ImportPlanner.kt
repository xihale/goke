package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.DayOfWeek
import java.time.LocalDate

/** 把导入结果与现有数据对比，生成变更集（重复导入时更新而不是叠加）。 */
object ImportPlanner {
    /** 当本地尚无当前学期时，为课表文件导入自动构造一个激活的默认学期。 */
    fun defaultSemester(
        name: String,
        week1Monday: LocalDate,
        now: Long,
        maxWeek: Int = 0,
        id: String = Ids.next(),
    ): Semester =
        Semester(
            id = id,
            name = name,
            week1Monday = week1Monday.with(DayOfWeek.MONDAY),
            totalWeeks = maxOf(20, maxWeek),
            periods = GdutPeriods.default,
            isCurrent = true,
            updatedAt = now,
        )

    /**
     * 将课表导入变更集与自动新建学期合并：
     * 仅当变更集非空时，在最前插入 [Change.Add] 学期（并按 [maxWeek] 扩展总周数）。
     */
    fun withAutoSemester(
        cs: ChangeSet,
        autoSemester: Semester,
        maxWeek: Int,
    ): ChangeSet {
        if (cs.isEmpty) return cs
        val finalSem = autoSemester.copy(totalWeeks = maxOf(autoSemester.totalWeeks, maxWeek))
        return cs.copy(changes = listOf<Change>(Change.Add(finalSem)) + cs.changes)
    }

    fun planCourses(
        snapshot: Snapshot,
        semester: Semester,
        imported: List<Course>,
        now: Long,
        description: String,
        replaceImported: Boolean = true,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val existing = snapshot.courses.filter { it.deletedAt == null && it.semesterId == semester.id && it.source == Source.IMPORT }
        val pool = if (replaceImported) existing.toMutableList() else mutableListOf()
        val changes = mutableListOf<Change>()
        for (c in imported) {
            val match = pool.firstOrNull { it.name == c.name && it.dayOfWeek == c.dayOfWeek && it.startPeriod == c.startPeriod && it.endPeriod == c.endPeriod }
            if (match != null) {
                pool.remove(match)
                val merged = c.copy(id = match.id, colorIndex = match.colorIndex)
                if (merged.withMeta(0, null) != match.withMeta(0, null)) changes += Change.Modify(match, merged)
            } else {
                changes += Change.Add(c)
            }
        }
        for (left in pool) changes += Change.Remove(left)
        return ChangeSet(id = ids.next(), description = description, source = Source.IMPORT, createdAt = now, changes = changes)
    }

    fun planAdds(
        records: List<app.goke.core.model.Record>,
        now: Long,
        description: String,
        ids: IdGenerator = Ids,
    ): ChangeSet = ChangeSet(ids.next(), description, Source.IMPORT, now, records.map { Change.Add(it) })
}
