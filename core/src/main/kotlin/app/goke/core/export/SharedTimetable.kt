package app.goke.core.export

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.importer.ImportError
import app.goke.core.importer.ImportPlanner
import app.goke.core.importer.ImportResult
import app.goke.core.importer.ImportWarning
import app.goke.core.importer.Palette
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 结构化课表分享载荷（`goke.timetable.v1`），不含任何账号/凭证字段。 */
@Serializable
data class SharedTimetablePayload(
    val schema: String = SCHEMA_V1,
    val code: String? = null,
    val name: String,
    val updatedAt: Long,
    val expiresAt: Long? = null,
    val semester: SharedSemester,
    val courses: List<SharedCourse>,
    val exceptions: List<SharedCourseException> = emptyList(),
) {
    fun toJson(): String = SharedTimetable.toJson(this)

    companion object {
        const val SCHEMA_V1 = "goke.timetable.v1"
    }
}

@Serializable
data class SharedSemester(
    val name: String,
    val week1Monday: String,
    val totalWeeks: Int,
    val periods: List<SharedPeriodTime>,
)

@Serializable
data class SharedPeriodTime(
    val index: Int,
    val start: String,
    val end: String,
)

@Serializable
data class SharedCourse(
    val name: String,
    val teacher: String,
    val room: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int>,
    val colorIndex: Int,
    val kind: String,
    val note: String,
    val startTime: String? = null,
    val endTime: String? = null,
    val customColor: Int? = null,
)

@Serializable
data class SharedCourseException(
    val courseIndex: Int,
    val week: Int,
    val type: String,
    val newWeek: Int? = null,
    val newDayOfWeek: Int? = null,
    val newStartPeriod: Int? = null,
    val newEndPeriod: Int? = null,
    val newRoom: String? = null,
)

object SharedTimetable {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun fromSnapshot(
        snap: Snapshot,
        displayName: String,
        updatedAt: Long = System.currentTimeMillis(),
        expiresAt: Long? = null,
        code: String? = null,
        semesterId: String? = null,
    ): SharedTimetablePayload {
        val live = snap.live()
        val sem = live.resolveSemester(semesterId) ?: error(if (semesterId != null) "semester_not_found" else "no_current_semester")
        val liveCourses = live.courses.filter { it.semesterId == sem.id && it.deletedAt == null }
        val courseIndexById = liveCourses.withIndex().associate { (idx, c) -> c.id to idx }
        val liveExceptions =
            live.exceptions.mapNotNull { ex ->
                if (ex.deletedAt != null) return@mapNotNull null
                val idx = courseIndexById[ex.courseId] ?: return@mapNotNull null
                SharedCourseException(
                    courseIndex = idx,
                    week = ex.week,
                    type = ex.type.name,
                    newWeek = ex.newWeek,
                    newDayOfWeek = ex.newDayOfWeek,
                    newStartPeriod = ex.newStartPeriod,
                    newEndPeriod = ex.newEndPeriod,
                    newRoom = ex.newRoom,
                )
            }
        return SharedTimetablePayload(
            schema = SharedTimetablePayload.SCHEMA_V1,
            code = code,
            name = displayName,
            updatedAt = updatedAt,
            expiresAt = expiresAt,
            semester =
                SharedSemester(
                    name = sem.name,
                    week1Monday = sem.week1Monday.toString(),
                    totalWeeks = sem.totalWeeks,
                    periods =
                        sem.periods
                            .sortedBy { it.index }
                            .map { SharedPeriodTime(it.index, it.start.toString(), it.end.toString()) },
                ),
            courses =
                liveCourses.map { c ->
                    SharedCourse(
                        name = c.name,
                        teacher = c.teacher,
                        room = c.room,
                        dayOfWeek = c.dayOfWeek,
                        startPeriod = c.startPeriod,
                        endPeriod = c.endPeriod,
                        weeks = c.weeks.sorted(),
                        colorIndex = c.colorIndex,
                        kind = c.kind.name,
                        note = c.note,
                        startTime = c.startTime?.toString(),
                        endTime = c.endTime?.toString(),
                        customColor = Course.normalizeCustomColor(c.customColor),
                    )
                },
            exceptions = liveExceptions,
        )
    }

    fun toJson(payload: SharedTimetablePayload): String = json.encodeToString(payload)

    fun fromJson(raw: String): SharedTimetablePayload = json.decodeFromString(raw)

    /** 将 `goke.timetable.v1` 分享载荷映射为可导入的课程、调停课例外与学期建议。 */
    fun toImport(
        payload: SharedTimetablePayload,
        semester: Semester,
        now: Long,
        ids: IdGenerator = Ids,
    ): ImportResult<SharedTimetableImport> {
        if (payload.schema != SharedTimetablePayload.SCHEMA_V1) {
            return ImportResult.failure(ImportError.UnsupportedSchema)
        }
        val warnings = mutableListOf<ImportWarning>()
        val skipped = mutableListOf<String>()
        val courses = mutableListOf<Course>()
        val courseIdByIndex = HashMap<Int, String>()
        var maxWeek = 0

        for ((idx, sc) in payload.courses.withIndex()) {
            val name = sc.name.trim()
            if (name.isEmpty()) {
                skipped += "#$idx"
                warnings += ImportWarning.SkippedUnnamedCourse
                continue
            }
            if (sc.dayOfWeek !in 1..7 || sc.startPeriod < 1 || sc.endPeriod < sc.startPeriod) {
                skipped += name
                warnings += ImportWarning.SkippedInvalidSchedule(name)
                continue
            }
            val validWeeks = sc.weeks.filter { it >= 1 }.toSortedSet()
            if (validWeeks.isEmpty()) {
                skipped += name
                warnings += ImportWarning.SkippedEmptyWeeks(name)
                continue
            }
            val kind = runCatching { EventKind.valueOf(sc.kind.uppercase()) }.getOrDefault(EventKind.NORMAL)
            val startTime =
                sc.startTime
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            val endTime =
                sc.endTime
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            val courseId = ids.next()
            courseIdByIndex[idx] = courseId
            maxWeek = maxOf(maxWeek, validWeeks.last())
            courses +=
                Course(
                    id = courseId,
                    semesterId = semester.id,
                    name = name,
                    teacher = sc.teacher.trim(),
                    room = sc.room.trim(),
                    dayOfWeek = sc.dayOfWeek,
                    startPeriod = sc.startPeriod,
                    endPeriod = sc.endPeriod,
                    weeks = validWeeks,
                    colorIndex = ((sc.colorIndex % Palette.SIZE) + Palette.SIZE) % Palette.SIZE,
                    note = sc.note.trim(),
                    source = Source.IMPORT,
                    updatedAt = now,
                    kind = kind,
                    startTime = startTime,
                    endTime = endTime,
                    customColor = Course.normalizeCustomColor(sc.customColor),
                )
        }

        val exceptions = mutableListOf<CourseException>()
        for (ex in payload.exceptions) {
            val mappedCourseId = courseIdByIndex[ex.courseIndex]
            if (mappedCourseId == null) {
                warnings += ImportWarning.SkippedUnlinkedException
                continue
            }
            if (ex.week < 1) {
                warnings += ImportWarning.SkippedInvalidExceptionWeek
                continue
            }
            val type = runCatching { ExceptionType.valueOf(ex.type.uppercase()) }.getOrNull()
            if (type == null) {
                warnings += ImportWarning.SkippedUnknownExceptionType
                continue
            }
            if (ex.newWeek != null) maxWeek = maxOf(maxWeek, ex.newWeek)
            exceptions +=
                CourseException(
                    id = ids.next(),
                    courseId = mappedCourseId,
                    week = ex.week,
                    type = type,
                    newWeek = ex.newWeek,
                    newDayOfWeek = ex.newDayOfWeek,
                    newStartPeriod = ex.newStartPeriod,
                    newEndPeriod = ex.newEndPeriod,
                    newRoom = ex.newRoom?.trim()?.takeIf { it.isNotEmpty() },
                    updatedAt = now,
                )
        }

        val suggestedWeek1Monday =
            runCatching { LocalDate.parse(payload.semester.week1Monday.trim()) }
                .getOrNull()
                ?.with(DayOfWeek.MONDAY)
        val suggestedTotalWeeks = payload.semester.totalWeeks.takeIf { it in 1..30 }
        val suggestedPeriods =
            payload.semester.periods
                .sortedBy { it.index }
                .mapNotNull { p ->
                    if (p.index < 1) return@mapNotNull null
                    val s = runCatching { LocalTime.parse(p.start.trim()) }.getOrNull() ?: return@mapNotNull null
                    val e = runCatching { LocalTime.parse(p.end.trim()) }.getOrNull() ?: return@mapNotNull null
                    if (!e.isAfter(s)) return@mapNotNull null
                    PeriodTime(index = p.index, start = s, end = e)
                }

        return ImportResult(
            value =
                SharedTimetableImport(
                    courses = courses,
                    exceptions = exceptions,
                    suggestedWeek1Monday = suggestedWeek1Monday,
                    suggestedTotalWeeks = suggestedTotalWeeks,
                    suggestedPeriods = suggestedPeriods,
                    semesterName = payload.semester.name.trim(),
                    displayName = payload.name.trim(),
                    maxWeek = maxWeek,
                    skipped = skipped,
                ),
            warnings = warnings,
        )
    }

    /**
     * 使用 [ImportPlanner.planCourses] 生成可撤销的导入 [ChangeSet]，并同步处理课程关联的 [CourseException] 与可选学期设置。
     */
    fun planImport(
        snapshot: Snapshot,
        semester: Semester,
        imported: SharedTimetableImport,
        now: Long,
        description: String,
        applySemesterMetadata: Boolean = false,
        replaceImported: Boolean = true,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val targetSemester =
            if (applySemesterMetadata) {
                semester.copy(
                    week1Monday = imported.suggestedWeek1Monday ?: semester.week1Monday,
                    totalWeeks = imported.suggestedTotalWeeks ?: semester.totalWeeks,
                    periods = imported.suggestedPeriods.ifEmpty { semester.periods },
                    updatedAt = now,
                )
            } else {
                semester
            }

        val normalizedCourses =
            imported.courses.map { c ->
                if (c.semesterId == targetSemester.id) c else c.copy(semesterId = targetSemester.id)
            }

        val coursePlan =
            ImportPlanner.planCourses(
                snapshot = snapshot,
                semester = targetSemester,
                imported = normalizedCourses,
                now = now,
                description = description,
                replaceImported = replaceImported,
                ids = ids,
            )

        // 当 ImportPlanner 将导入课程就地合并到已有课程 ID 时，把对应的 CourseException.courseId 也重映射过去
        val idRemap = HashMap<String, String>()
        val existingImported =
            snapshot.courses.filter { it.deletedAt == null && it.semesterId == targetSemester.id && it.source == Source.IMPORT }
        val pool = if (replaceImported) existingImported.toMutableList() else mutableListOf()
        for (c in normalizedCourses) {
            val match = pool.firstOrNull { it.name == c.name && it.dayOfWeek == c.dayOfWeek && it.startPeriod == c.startPeriod && it.endPeriod == c.endPeriod }
            if (match != null) {
                pool.remove(match)
                idRemap[c.id] = match.id
            } else {
                idRemap[c.id] = c.id
            }
        }

        val changes = mutableListOf<Change>()
        if (targetSemester.withMeta(0, null) != semester.withMeta(0, null)) {
            changes += Change.Modify(semester, targetSemester)
        }
        changes += coursePlan.changes

        val affectedCourseIds =
            buildSet {
                addAll(idRemap.values)
                for (left in pool) add(left.id)
            }
        if (replaceImported && affectedCourseIds.isNotEmpty()) {
            for (ex in snapshot.exceptions) {
                if (ex.deletedAt == null && ex.courseId in affectedCourseIds) {
                    changes += Change.Remove(ex)
                }
            }
        }

        for (ex in imported.exceptions) {
            val mappedId = idRemap[ex.courseId] ?: ex.courseId
            changes += Change.Add(ex.copy(courseId = mappedId))
        }

        return ChangeSet(
            id = ids.next(),
            description = description,
            source = Source.IMPORT,
            createdAt = now,
            changes = changes,
        )
    }

    /**
     * 按统一目标模式生成分享课表导入的 [ChangeSet]：
     * - [app.goke.core.importer.ImportTargetMode.NEW_REFERENCE]：新建独立参考课表并写入分享元数据，绝不修改主学期。
     * - [app.goke.core.importer.ImportTargetMode.AUTO_PRIMARY]：零学期首次导入时自动创建主学期并写入分享元数据。
     * - [app.goke.core.importer.ImportTargetMode.EXISTING_SEMESTER]：导入到选定已有学期，按 [replaceImported]（默认 false）合并或替换，
     *   且 [applySemesterMetadata] 仅作用于所选目标学期。
     */
    fun planImportForDestination(
        snapshot: Snapshot,
        mode: app.goke.core.importer.ImportTargetMode,
        existingSemester: Semester?,
        baseFallbackSemester: Semester?,
        imported: SharedTimetableImport,
        now: Long,
        description: String,
        newSemesterId: String,
        referenceName: String,
        autoPrimaryName: String,
        fallbackWeek1Monday: LocalDate,
        applySemesterMetadata: Boolean = false,
        replaceImported: Boolean = false,
        ids: IdGenerator = Ids,
    ): ChangeSet {
        val isNewSemester =
            mode == app.goke.core.importer.ImportTargetMode.NEW_REFERENCE ||
                mode == app.goke.core.importer.ImportTargetMode.AUTO_PRIMARY ||
                existingSemester == null
        val effectiveApplyMeta = if (isNewSemester) true else applySemesterMetadata
        val targetSemester =
            ImportPlanner.resolveTargetSemester(
                mode = mode,
                existingSemester = existingSemester,
                baseFallbackSemester = baseFallbackSemester,
                newSemesterId = newSemesterId,
                referenceName = referenceName,
                autoPrimaryName = autoPrimaryName,
                fallbackWeek1Monday = fallbackWeek1Monday,
                now = now,
                applyMetadata = effectiveApplyMeta,
                suggestedWeek1Monday = imported.suggestedWeek1Monday,
                suggestedTotalWeeks = imported.suggestedTotalWeeks,
                suggestedPeriods = imported.suggestedPeriods,
                maxWeek = imported.maxWeek,
            )

        val basePlan =
            planImport(
                snapshot = snapshot,
                semester = if (isNewSemester) targetSemester else existingSemester,
                imported = imported,
                now = now,
                description = description,
                applySemesterMetadata = if (isNewSemester) false else applySemesterMetadata,
                replaceImported = if (isNewSemester) false else replaceImported,
                ids = ids,
            )

        if (!isNewSemester || basePlan.isEmpty) {
            return basePlan
        }
        return basePlan.copy(changes = listOf<Change>(Change.Add(targetSemester)) + basePlan.changes)
    }
}

/** `goke.timetable.v1` 解析后的导入结构（含课程、调停课例外与学期建议）。 */
data class SharedTimetableImport(
    val courses: List<Course>,
    val exceptions: List<CourseException>,
    val suggestedWeek1Monday: LocalDate? = null,
    val suggestedTotalWeeks: Int? = null,
    val suggestedPeriods: List<PeriodTime> = emptyList(),
    val semesterName: String = "",
    val displayName: String = "",
    val maxWeek: Int = 0,
    val skipped: List<String> = emptyList(),
)

data class ShareExpiryPreset(
    val key: String,
    val date: LocalDate,
    val expiresAt: Long,
)

/** 课表分享有效期上限与预设计算。 */
object ShareExpiry {
    const val DEFAULT_MAX_DAYS: Long = 210L

    fun semesterEnd(sem: Semester): LocalDate = sem.week1Monday.plusWeeks(sem.totalWeeks.toLong())

    fun nextSemesterStart(sem: Semester): LocalDate {
        val semEnd = semesterEnd(sem)
        val gapWeeks = if (sem.week1Monday.monthValue in 8..12) 6L else 8L
        return semEnd.plusWeeks(gapWeeks)
    }

    fun maxDate(
        sem: Semester,
        today: LocalDate = LocalDate.now(),
        maxDays: Long = DEFAULT_MAX_DAYS,
    ): LocalDate {
        val cap = today.plusDays(maxDays)
        val minAllowed = today.plusDays(1)
        return minOf(nextSemesterStart(sem), cap).coerceAtLeast(minAllowed).coerceAtMost(cap)
    }

    fun endOfDayMillis(
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long =
        date
            .atTime(LocalTime.of(23, 59, 59, 999_000_000))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    fun maxMillis(
        sem: Semester,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        maxDays: Long = DEFAULT_MAX_DAYS,
    ): Long = endOfDayMillis(maxDate(sem, today, maxDays), zone)

    fun presets(
        sem: Semester,
        today: LocalDate = LocalDate.now(),
        maxDays: Long = DEFAULT_MAX_DAYS,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ShareExpiryPreset> {
        val minDate = today.plusDays(1)
        val max = maxDate(sem, today, maxDays)
        val candidates =
            listOf(
                "1d" to today.plusDays(1),
                "7d" to today.plusDays(7),
                "30d" to today.plusDays(30),
                "semesterEnd" to semesterEnd(sem),
                "nextSemesterStart" to nextSemesterStart(sem),
            )
        val seen = HashSet<LocalDate>()
        val out = mutableListOf<ShareExpiryPreset>()
        for ((key, rawDate) in candidates) {
            val clamped = rawDate.coerceIn(minDate, max)
            if (seen.add(clamped)) {
                out += ShareExpiryPreset(key = key, date = clamped, expiresAt = endOfDayMillis(clamped, zone))
            }
        }
        return out
    }
}
