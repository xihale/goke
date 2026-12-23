package app.goke.core.importer

import app.goke.core.model.Course
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** WakeUp `.wakeup_schedule` 解析结果：课程列表 + 可选学期与节次建议。 */
data class WakeUpImport(
    val timetable: TimetableImport,
    val suggestedWeek1Monday: LocalDate? = null,
    val suggestedTotalWeeks: Int? = null,
    val suggestedPeriods: List<PeriodTime> = emptyList(),
    val tableName: String? = null,
) {
    val courses: List<Course> get() = timetable.courses
    val maxWeek: Int get() = timetable.maxWeek
    val skipped: List<String> get() = timetable.skipped
}

@Serializable
private data class WakeUpTimeDetail(
    val node: Int = 0,
    val startTime: String = "",
    val endTime: String = "",
)

@Serializable
private data class WakeUpTableConfig(
    val startDate: String = "",
    val maxWeek: Int = 0,
    val nodes: Int = 0,
    val tableName: String = "",
)

@Serializable
private data class WakeUpCourseBase(
    val id: Int = -1,
    val courseName: String = "",
    val note: String = "",
)

@Serializable
private data class WakeUpCourseDetail(
    val id: Int = -1,
    val day: Int = 0,
    val startNode: Int = 0,
    val step: Int = 1,
    val startWeek: Int = 0,
    val endWeek: Int = 0,
    val type: Int = 0,
    val room: String = "",
    val teacher: String = "",
    val ownTime: Boolean = false,
    val startTime: String = "",
    val endTime: String = "",
)

/**
 * WakeUp 课程表原生备份文件（`.wakeup_schedule`）解析器。
 *
 * WakeUp 备份文件由 5 行独立 JSON 组成：
 * 1. 课表时间表配置（JSON Object）
 * 2. 节次时间列表（JSON Array）
 * 3. 学期与显示设置（JSON Object，含 `startDate` / `maxWeek` / `tableName`）
 * 4. 课程基础信息列表（JSON Array，含 `id` / `courseName` / `note`）
 * 5. 课程上课时间槽列表（JSON Array，含 `id` / `day` / `startNode` / `step` / `startWeek` / `endWeek` / `type`）
 */
object WakeUpImporter {
    private const val MAX_WEEK = 60

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

    private fun nonBlankLines(rawText: String): List<String> =
        rawText
            .removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

    /** 快速判断文本是否为 WakeUp `.wakeup_schedule` 5 行 JSON 备份格式。 */
    fun looksLikeWakeUp(rawText: String): Boolean {
        val lines = nonBlankLines(rawText)
        if (lines.size < 5) return false
        val shapesMatch =
            lines[0].startsWith('{') && lines[0].endsWith('}') &&
                lines[1].startsWith('[') && lines[1].endsWith(']') &&
                lines[2].startsWith('{') && lines[2].endsWith('}') &&
                lines[3].startsWith('[') && lines[3].endsWith(']') &&
                lines[4].startsWith('[') && lines[4].endsWith(']')
        if (!shapesMatch) return false
        return lines[2].contains("\"startDate\"") ||
            lines[2].contains("\"maxWeek\"") ||
            lines[2].contains("\"nodes\"") ||
            lines[3].contains("\"courseName\"") ||
            lines[4].contains("\"startNode\"")
    }

    fun import(
        rawText: String,
        semester: Semester,
        now: Long,
        ids: IdGenerator = Ids,
    ): ImportResult<WakeUpImport> {
        val lines = nonBlankLines(rawText)
        if (lines.size < 5) {
            return ImportResult.failure("wakeup_invalid_format")
        }

        val timeDetails =
            runCatching { json.decodeFromString<List<WakeUpTimeDetail>>(lines[1]) }
                .getOrElse { return ImportResult.failure("wakeup_invalid_periods") }
        val tableConfig =
            runCatching { json.decodeFromString<WakeUpTableConfig>(lines[2]) }
                .getOrElse { return ImportResult.failure("wakeup_invalid_settings") }
        val courseBases =
            runCatching { json.decodeFromString<List<WakeUpCourseBase>>(lines[3]) }
                .getOrElse { return ImportResult.failure("wakeup_invalid_courses") }
        val courseDetails =
            runCatching { json.decodeFromString<List<WakeUpCourseDetail>>(lines[4]) }
                .getOrElse { return ImportResult.failure("wakeup_invalid_slots") }

        val suggestedPeriods = parsePeriods(timeDetails)
        val suggestedWeek1Monday = parseFlexibleDate(tableConfig.startDate)?.with(DayOfWeek.MONDAY)
        val suggestedTotalWeeks = tableConfig.maxWeek.takeIf { it in 1..30 }
        val tableName = tableConfig.tableName.trim().takeIf { it.isNotEmpty() }

        val baseById = courseBases.associateBy { it.id }
        val warnings = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        data class SlotKey(
            val name: String,
            val teacher: String,
            val room: String,
            val dayOfWeek: Int,
            val startPeriod: Int,
            val endPeriod: Int,
            val note: String,
            val startTime: LocalTime?,
            val endTime: LocalTime?,
        )

        val weeksByKey = LinkedHashMap<SlotKey, MutableSet<Int>>()
        var maxWeek = 0

        for (detail in courseDetails) {
            val base = baseById[detail.id]
            val name = base?.courseName?.trim().orEmpty()
            if (name.isEmpty()) {
                skipped += "#${detail.id}"
                warnings += "跳过无名称课程（id=${detail.id}）"
                continue
            }
            if (detail.day !in 1..7) {
                skipped += name
                warnings += "跳过星期无效的课程：$name（day=${detail.day}）"
                continue
            }
            val startPeriod = detail.startNode
            val step = detail.step.coerceAtLeast(1)
            val endPeriod = startPeriod + step - 1
            if (startPeriod < 1 || endPeriod < startPeriod) {
                skipped += name
                warnings += "跳过节次无效的课程：$name"
                continue
            }
            val weeks = expandWeeks(detail.startWeek, detail.endWeek, detail.type)
            if (weeks.isEmpty()) {
                skipped += name
                warnings += "跳过周次为空的课程：$name"
                continue
            }
            val customStart = if (detail.ownTime) parseFlexibleTime(detail.startTime) else null
            val customEnd = if (detail.ownTime) parseFlexibleTime(detail.endTime) else null
            val validCustomTimes =
                if (customStart != null && customEnd != null && customEnd.isAfter(customStart)) {
                    customStart to customEnd
                } else {
                    null to null
                }

            val key =
                SlotKey(
                    name = name,
                    teacher = detail.teacher.trim(),
                    room = detail.room.trim(),
                    dayOfWeek = detail.day,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    note = base?.note?.trim().orEmpty(),
                    startTime = validCustomTimes.first,
                    endTime = validCustomTimes.second,
                )
            val weekSet = weeksByKey.getOrPut(key) { linkedSetOf() }
            weekSet += weeks
            maxWeek = maxOf(maxWeek, weeks.max())
        }

        if (weeksByKey.isEmpty()) {
            return ImportResult(null, warnings, listOf("wakeup_no_courses"))
        }

        val colors = Palette.assign(weeksByKey.keys.map { it.name })
        val courses =
            weeksByKey.map { (k, w) ->
                Course(
                    id = ids.next(),
                    semesterId = semester.id,
                    name = k.name,
                    teacher = k.teacher,
                    room = k.room,
                    dayOfWeek = k.dayOfWeek,
                    startPeriod = k.startPeriod,
                    endPeriod = k.endPeriod,
                    weeks = w.toSortedSet(),
                    colorIndex = colors[k.name] ?: 0,
                    note = k.note,
                    source = Source.IMPORT,
                    updatedAt = now,
                    startTime = k.startTime,
                    endTime = k.endTime,
                )
            }

        return ImportResult(
            value =
                WakeUpImport(
                    timetable = TimetableImport(courses = courses, maxWeek = maxWeek, skipped = skipped),
                    suggestedWeek1Monday = suggestedWeek1Monday,
                    suggestedTotalWeeks = suggestedTotalWeeks,
                    suggestedPeriods = suggestedPeriods,
                    tableName = tableName,
                ),
            warnings = warnings,
        )
    }

    private fun expandWeeks(
        startWeek: Int,
        endWeek: Int,
        type: Int,
    ): Set<Int> {
        if (startWeek < 1 || endWeek < startWeek || endWeek > MAX_WEEK) return emptySet()
        val out = linkedSetOf<Int>()
        for (w in startWeek..endWeek) {
            val include =
                when (type) {
                    1 -> w % 2 == 1
                    2 -> w % 2 == 0
                    else -> true
                }
            if (include) out += w
        }
        return out
    }

    private fun parsePeriods(details: List<WakeUpTimeDetail>): List<PeriodTime> {
        val byIndex = LinkedHashMap<Int, PeriodTime>()
        for (d in details.sortedBy { it.node }) {
            if (d.node < 1) continue
            val start = parseFlexibleTime(d.startTime) ?: continue
            val end = parseFlexibleTime(d.endTime) ?: continue
            if (!end.isAfter(start)) continue
            byIndex.putIfAbsent(d.node, PeriodTime(index = d.node, start = start, end = end))
        }
        return byIndex.values.sortedBy { it.index }
    }

    private fun parseFlexibleDate(raw: String): LocalDate? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('-', '/', '.')
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, m, d) }.getOrNull()
    }

    private fun parseFlexibleTime(raw: String): LocalTime? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(':')
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, m) }.getOrNull()
    }
}
