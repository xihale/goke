package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.DayOfWeek
import java.time.LocalDate

/** 课表导入的目标模式：新建独立参考课表、导入到已有课表、或在零学期时自动创建主学期。 */
enum class ImportTargetMode {
    NEW_REFERENCE,
    EXISTING_SEMESTER,
    AUTO_PRIMARY,
}

/** 把导入结果与现有数据对比，生成变更集（重复导入时更新而不是叠加）。 */
object ImportPlanner {
    /** 根据已有学期列表、入口类型与可选预选学期 ID 计算默认导入目标模式。 */
    fun defaultTargetMode(
        activeSemesters: List<Semester>,
        isShareImport: Boolean,
        targetSemesterId: String? = null,
    ): ImportTargetMode {
        if (targetSemesterId != null && activeSemesters.any { it.id == targetSemesterId }) {
            return ImportTargetMode.EXISTING_SEMESTER
        }
        if (activeSemesters.isEmpty()) {
            return ImportTargetMode.AUTO_PRIMARY
        }
        return if (isShareImport) ImportTargetMode.NEW_REFERENCE else ImportTargetMode.EXISTING_SEMESTER
    }

    /**
     * 按目标模式构造用于导入规划的目标 [Semester]。
     * - [ImportTargetMode.NEW_REFERENCE]：始终新建 `isReference = true, isCurrent = false` 的独立参考学期，
     *   若开启 [applyMetadata] 则将导入元数据直接落到该新参考学期，绝不修改主学期。
     * - [ImportTargetMode.AUTO_PRIMARY]：自动新建 `isCurrent = true, isReference = false` 的主学期，
     *   自动带入导入元数据。
     * - [ImportTargetMode.EXISTING_SEMESTER]：基于所选已有学期，仅在 [applyMetadata] 时修改该学期的元数据。
     */
    fun resolveTargetSemester(
        mode: ImportTargetMode,
        existingSemester: Semester?,
        baseFallbackSemester: Semester?,
        newSemesterId: String,
        referenceName: String,
        autoPrimaryName: String,
        fallbackWeek1Monday: LocalDate,
        now: Long,
        applyMetadata: Boolean = false,
        suggestedWeek1Monday: LocalDate? = null,
        suggestedTotalWeeks: Int? = null,
        suggestedPeriods: List<PeriodTime> = emptyList(),
        maxWeek: Int = 0,
    ): Semester {
        val fallbackMonday = (baseFallbackSemester?.week1Monday ?: fallbackWeek1Monday).with(DayOfWeek.MONDAY)
        val fallbackWeeks = baseFallbackSemester?.totalWeeks ?: 20
        val fallbackPeriods = baseFallbackSemester?.periods?.ifEmpty { GdutPeriods.default } ?: GdutPeriods.default

        return when (mode) {
            ImportTargetMode.NEW_REFERENCE -> {
                val week1 = (if (applyMetadata) suggestedWeek1Monday else null) ?: fallbackMonday
                val baseWeeks = (if (applyMetadata) suggestedTotalWeeks else null) ?: fallbackWeeks
                val periods = (if (applyMetadata) suggestedPeriods.ifEmpty { null } else null) ?: fallbackPeriods
                Semester(
                    id = newSemesterId,
                    name = referenceName,
                    week1Monday = week1.with(DayOfWeek.MONDAY),
                    totalWeeks = maxOf(baseWeeks, maxWeek),
                    periods = periods,
                    isCurrent = false,
                    isReference = true,
                    updatedAt = now,
                )
            }

            ImportTargetMode.AUTO_PRIMARY -> {
                val week1 = suggestedWeek1Monday ?: fallbackWeek1Monday
                val baseWeeks = suggestedTotalWeeks ?: 20
                val periods = suggestedPeriods.ifEmpty { GdutPeriods.default }
                Semester(
                    id = newSemesterId,
                    name = autoPrimaryName,
                    week1Monday = week1.with(DayOfWeek.MONDAY),
                    totalWeeks = maxOf(baseWeeks, maxWeek),
                    periods = periods,
                    isCurrent = true,
                    isReference = false,
                    updatedAt = now,
                )
            }

            ImportTargetMode.EXISTING_SEMESTER -> {
                val target =
                    existingSemester
                        ?: defaultSemester(
                            name = autoPrimaryName,
                            week1Monday = suggestedWeek1Monday ?: fallbackWeek1Monday,
                            now = now,
                            maxWeek = maxWeek,
                            id = newSemesterId,
                        )
                if (applyMetadata) {
                    target.copy(
                        week1Monday = (suggestedWeek1Monday ?: target.week1Monday).with(DayOfWeek.MONDAY),
                        totalWeeks = suggestedTotalWeeks ?: target.totalWeeks,
                        periods = suggestedPeriods.ifEmpty { target.periods },
                        updatedAt = now,
                    )
                } else {
                    target
                }
            }
        }
    }

    /** 将课程导入 [ChangeSet] 按目标模式补齐学期新增/修改变更。 */
    fun finalizeTimetableChangeSet(
        cs: ChangeSet,
        mode: ImportTargetMode,
        existingSemester: Semester?,
        usedSemester: Semester,
        maxWeek: Int,
    ): ChangeSet {
        if (cs.isEmpty) return cs
        return when (mode) {
            ImportTargetMode.NEW_REFERENCE -> {
                val adjusted = usedSemester.copy(totalWeeks = maxOf(usedSemester.totalWeeks, maxWeek))
                cs.copy(changes = listOf<Change>(Change.Add(adjusted)) + cs.changes)
            }

            ImportTargetMode.AUTO_PRIMARY -> {
                withAutoSemester(cs, usedSemester, maxWeek)
            }

            ImportTargetMode.EXISTING_SEMESTER -> {
                if (existingSemester == null) {
                    withAutoSemester(cs, usedSemester, maxWeek)
                } else if (usedSemester.withMeta(0, null) != existingSemester.withMeta(0, null)) {
                    cs.copy(changes = listOf<Change>(Change.Modify(existingSemester, usedSemester)) + cs.changes)
                } else {
                    cs
                }
            }
        }
    }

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
        for (raw in imported) {
            val c = if (raw.semesterId == semester.id) raw else raw.copy(semesterId = semester.id)
            val match = pool.firstOrNull { it.name == c.name && it.dayOfWeek == c.dayOfWeek && it.startPeriod == c.startPeriod && it.endPeriod == c.endPeriod }
            if (match != null) {
                pool.remove(match)
                val merged =
                    c.copy(
                        id = match.id,
                        semesterId = semester.id,
                        colorIndex = match.colorIndex,
                        customColor = match.customColor,
                    )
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
