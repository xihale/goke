package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.time.SemesterCalendar
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class ShiftEntry(
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int,
    val person: String,
)

data class ParsedShiftSchedule(
    val entries: List<ShiftEntry>,
    /** 按班次数降序、同数按首次出现顺序排列的人员名单。 */
    val people: List<String>,
    val shiftCounts: Map<String, Int>,
)

enum class ShiftMatchSource { REMEMBERED, SHARE_NAME, ONLY_ONE }

data class ShiftPersonMatch(
    val name: String,
    val source: ShiftMatchSource,
)

data class ShiftPlan(
    val changeSet: ChangeSet,
    val shiftCount: Int,
    val dateRange: Pair<LocalDate, LocalDate>?,
    val skippedDates: List<LocalDate>,
    val maxWeek: Int,
)

/**
 * 排班 CSV / 制表符表格导入器。
 * 支持多周重复表头格式（如 `节次\星期,周二 12/1,周三 12/2,...` 后接 `1..N` 节次行），
 * 合并同一人同一天的连续节次，并按所选人员生成非破坏性课表 [ChangeSet]。
 */
object ShiftCsvImporter {
    private val DATE_RE = Regex("(?:(\\d{4})[/\\-.])?(\\d{1,2})[/\\-.月](\\d{1,2})日?")
    private val PERIOD_RE = Regex("^\\D*(\\d+)")
    private val PERSON_SPLIT_RE = Regex("[/、,&，;；]+")
    private val WEEKDAY_MAP =
        mapOf(
            "一" to DayOfWeek.MONDAY,
            "二" to DayOfWeek.TUESDAY,
            "三" to DayOfWeek.WEDNESDAY,
            "四" to DayOfWeek.THURSDAY,
            "五" to DayOfWeek.FRIDAY,
            "六" to DayOfWeek.SATURDAY,
            "日" to DayOfWeek.SUNDAY,
            "天" to DayOfWeek.SUNDAY,
        )
    private val WEEKDAY_RE = Regex("(?:星期|周)([一二三四五六日天])")

    fun looksLikeShiftCsv(text: String): Boolean {
        val rows = parseRows(text)
        if (rows.size < 2) return false
        var hasHeader = false
        var hasPeriodRow = false
        for (row in rows) {
            if (row.size < 2) continue
            val dateCols = row.drop(1).count { DATE_RE.containsMatchIn(it.trim()) }
            if (dateCols >= 2) {
                hasHeader = true
            } else if (hasHeader && parsePeriod(row[0]) != null) {
                hasPeriodRow = true
                break
            }
        }
        return hasHeader && hasPeriodRow
    }

    fun parse(
        text: String,
        semester: Semester,
    ): ParsedShiftSchedule? {
        val rows = parseRows(text)
        if (rows.isEmpty()) return null
        val semStart = semester.week1Monday.with(DayOfWeek.MONDAY)
        val semEnd = semStart.plusWeeks(semester.totalWeeks.toLong()).minusDays(1)
        val semMid = semStart.plusDays(semester.totalWeeks * 7L / 2)

        data class RawSlot(
            val date: LocalDate,
            val period: Int,
            val person: String,
        )

        val raw = mutableListOf<RawSlot>()
        val firstOrder = LinkedHashMap<String, Int>()
        var colDates = emptyMap<Int, LocalDate>()

        for (row in rows) {
            if (row.size < 2) continue
            val headerDates = parseHeaderDates(row, semStart, semEnd, semMid)
            if (headerDates.size >= 2) {
                colDates = headerDates
                continue
            }
            if (colDates.isEmpty()) continue
            val period = parsePeriod(row[0]) ?: continue
            for ((col, date) in colDates) {
                val cell = row.getOrNull(col)?.trim().orEmpty()
                if (cell.isEmpty()) continue
                for (part in cell.split(PERSON_SPLIT_RE)) {
                    val person = part.trim()
                    if (person.isEmpty()) continue
                    firstOrder.putIfAbsent(person, firstOrder.size)
                    raw += RawSlot(date, period, person)
                }
            }
        }
        if (raw.isEmpty()) return null

        // 合并同一人同一天的连续节次
        val entries = mutableListOf<ShiftEntry>()
        for ((key, slots) in raw.groupBy { it.person to it.date }) {
            val (person, date) = key
            val sorted = slots.map { it.period }.distinct().sorted()
            var start = sorted[0]
            var end = start
            for (p in sorted.drop(1)) {
                if (p == end + 1) {
                    end = p
                } else {
                    entries += ShiftEntry(date, start, end, person)
                    start = p
                    end = p
                }
            }
            entries += ShiftEntry(date, start, end, person)
        }
        entries.sortWith(compareBy({ it.date }, { it.startPeriod }, { it.person }))

        val counts = entries.groupingBy { it.person }.eachCount()
        val people =
            firstOrder.keys.sortedWith(
                compareByDescending<String> { counts[it] ?: 0 }.thenBy { firstOrder[it] ?: Int.MAX_VALUE },
            )
        return ParsedShiftSchedule(entries = entries, people = people, shiftCounts = counts)
    }

    /** 按「上次记忆 > 课表分享名 > 唯一人员」自动匹配当前用户。 */
    fun matchPerson(
        people: List<String>,
        remembered: String,
        shareDisplayName: String,
    ): ShiftPersonMatch? {
        if (people.isEmpty()) return null
        val rem = remembered.trim()
        if (rem.isNotEmpty()) {
            people.firstOrNull { it.equals(rem, ignoreCase = true) }?.let {
                return ShiftPersonMatch(it, ShiftMatchSource.REMEMBERED)
            }
        }
        val share = shareDisplayName.trim()
        if (share.isNotEmpty()) {
            people.firstOrNull { it.equals(share, ignoreCase = true) }?.let {
                return ShiftPersonMatch(it, ShiftMatchSource.SHARE_NAME)
            }
            val contained = people.filter { it.length >= 2 && share.contains(it, ignoreCase = true) }
            if (contained.size == 1) {
                return ShiftPersonMatch(contained[0], ShiftMatchSource.SHARE_NAME)
            }
        }
        if (people.size == 1) {
            return ShiftPersonMatch(people[0], ShiftMatchSource.ONLY_ONE)
        }
        return null
    }

    /** 为所选人员生成非破坏性变更集：不删除已有课程，仅新增或向同位置已有排班合并周次。 */
    fun planForPerson(
        schedule: ParsedShiftSchedule,
        person: String,
        snapshot: Snapshot,
        semester: Semester,
        now: Long,
        courseTitle: String,
        description: String,
        ids: IdGenerator = Ids,
    ): ShiftPlan {
        val cal = SemesterCalendar(semester)
        val mine = schedule.entries.filter { it.person == person }
        val skipped = mutableListOf<LocalDate>()
        var maxWeek = 0

        data class SlotKey(
            val dow: Int,
            val sp: Int,
            val ep: Int,
        )

        val bySlot = LinkedHashMap<SlotKey, MutableSet<Int>>()
        val validDates = mutableListOf<LocalDate>()
        for (e in mine) {
            val w = cal.weekOf(e.date)
            if (w > maxWeek) maxWeek = w
            if (w !in 1..semester.totalWeeks) {
                skipped += e.date
                continue
            }
            validDates += e.date
            bySlot.getOrPut(SlotKey(e.date.dayOfWeek.value, e.startPeriod, e.endPeriod)) { linkedSetOf() } += w
        }

        val existingShifts =
            snapshot.courses.filter {
                it.deletedAt == null &&
                    it.semesterId == semester.id &&
                    it.source == Source.IMPORT &&
                    it.name == courseTitle
            }
        val colorIndex = existingShifts.firstOrNull()?.colorIndex ?: ((courseTitle.hashCode() and 0x7fffffff) % Palette.SIZE)
        val changes = mutableListOf<Change>()
        for ((slot, weeks) in bySlot) {
            val match =
                existingShifts.firstOrNull {
                    it.dayOfWeek == slot.dow && it.startPeriod == slot.sp && it.endPeriod == slot.ep
                }
            if (match != null) {
                val mergedWeeks = match.weeks + weeks
                if (mergedWeeks != match.weeks) {
                    changes += Change.Modify(match, match.copy(weeks = mergedWeeks))
                }
            } else {
                changes +=
                    Change.Add(
                        Course(
                            id = ids.next(),
                            semesterId = semester.id,
                            name = courseTitle,
                            dayOfWeek = slot.dow,
                            startPeriod = slot.sp,
                            endPeriod = slot.ep,
                            weeks = weeks,
                            colorIndex = colorIndex,
                            source = Source.IMPORT,
                            updatedAt = now,
                        ),
                    )
            }
        }
        val dateRange = if (validDates.isNotEmpty()) validDates.min() to validDates.max() else null
        val cs = ChangeSet(id = ids.next(), description = description, source = Source.IMPORT, createdAt = now, changes = changes)
        return ShiftPlan(
            changeSet = cs,
            shiftCount = validDates.size,
            dateRange = dateRange,
            skippedDates = skipped.distinct().sorted(),
            maxWeek = maxWeek,
        )
    }

    private fun parseHeaderDates(
        row: List<String>,
        semStart: LocalDate,
        semEnd: LocalDate,
        semMid: LocalDate,
    ): Map<Int, LocalDate> {
        val map = LinkedHashMap<Int, LocalDate>()
        for (i in 1 until row.size) {
            val date = parseHeaderDate(row[i], semStart, semEnd, semMid) ?: continue
            map[i] = date
        }
        return map
    }

    private fun parseHeaderDate(
        raw: String,
        semStart: LocalDate,
        semEnd: LocalDate,
        semMid: LocalDate,
    ): LocalDate? {
        val s = raw.trim()
        val m = DATE_RE.find(s) ?: return null
        val yearStr = m.groupValues[1]
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        if (yearStr.isNotEmpty()) {
            return runCatching { LocalDate.of(yearStr.toInt(), month, day) }.getOrNull()
        }
        val expectedDow =
            WEEKDAY_RE
                .find(s)
                ?.groupValues
                ?.get(1)
                ?.let { WEEKDAY_MAP[it] }
        val candidates =
            listOf(semStart.year - 1, semStart.year, semStart.year + 1)
                .mapNotNull { y -> runCatching { LocalDate.of(y, month, day) }.getOrNull() }
        if (candidates.isEmpty()) return null
        return candidates.minWith(
            compareBy<LocalDate>(
                { if (!it.isBefore(semStart) && !it.isAfter(semEnd)) 0 else 1 },
                { if (expectedDow == null || it.dayOfWeek == expectedDow) 0 else 1 },
                { abs(ChronoUnit.DAYS.between(semMid, it)) },
            ),
        )
    }

    private fun parsePeriod(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty() || DATE_RE.containsMatchIn(s)) return null
        return PERIOD_RE
            .find(s)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?.takeIf { it in 1..20 }
    }

    private fun parseRows(text: String): List<List<String>> {
        val clean = text.removePrefix("\uFEFF")
        val lines = clean.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val delimiter = if (lines.any { it.contains(',') }) ',' else '\t'
        return lines.map { parseCsvLine(it, delimiter) }
    }

    private fun parseCsvLine(
        line: String,
        delimiter: Char,
    ): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    sb.append('"')
                    i++
                }

                ch == '"' -> {
                    inQuotes = !inQuotes
                }

                ch == delimiter && !inQuotes -> {
                    out += sb.toString()
                    sb.setLength(0)
                }

                else -> {
                    sb.append(ch)
                }
            }
            i++
        }
        out += sb.toString()
        return out
    }
}
