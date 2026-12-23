package app.goke.core.importer

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.EventKind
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
 * 排班表导入器（支持 `.xlsx` Excel 表格与 CSV / 制表符文本）。
 * 支持单表多周重复表头与多工作表按周分表、合并单元格跨节展开、文本日期与 Excel 序列日期，
 * 合并同一人同一天的连续节次，并按所选人员生成非破坏性课表 [ChangeSet]。
 */
object ShiftCsvImporter {
    private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
    private const val MIN_EXCEL_SERIAL: Long = 36526L // 2000-01-01
    private const val MAX_EXCEL_SERIAL: Long = 73050L // 2099-12-31
    private val EXCEL_SERIAL_RE = Regex("^(\\d{5})(?:\\.\\d+)?$")
    private val DATE_RE = Regex("(?:(\\d{4})[/\\-.年])?(\\d{1,2})[/\\-.月](\\d{1,2})[日号]?")
    private val NON_PERIOD_DATE_HINT_RE = Regex("[/月.年]|\\d{4}")
    private val PERIOD_RANGE_RE = Regex("^\\D*(\\d{1,2})\\s*[-~～—–至到]\\s*(\\d{1,2})(?!\\s*[:：])")
    private val PERIOD_RE = Regex("^\\D*(\\d+)")
    private val PERSON_SPLIT_RE = Regex("[/、,&，;；\\r\\n]+")
    private val CLOCK_RANGE_RE = Regex("\\d{1,2}:\\d{2}\\s*[-–~]\\s*\\d{1,2}:\\d{2}")
    private val WEEK_SHEET_RE = Regex("^第\\d+周$")
    private val ROOM_HINT_RE = Regex("(\\d|[教实楼室馆厅场区号]|\\b[A-Za-z]-?\\d)")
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

    private data class RawSlot(
        val date: LocalDate,
        val period: Int,
        val person: String,
    )

    fun isZipBytes(bytes: ByteArray): Boolean = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    fun looksLikeShiftCsv(text: String): Boolean {
        val rows = parseRows(text)
        if (rows.size < 2) return false
        var hasHeader = false
        var hasPeriodRow = false
        for (row in rows) {
            if (row.size < 2) continue
            val dateCols = row.drop(1).count { looksLikeDateCell(it) }
            if (dateCols >= 2) {
                hasHeader = true
            } else if (hasHeader && parsePeriods(row[0]) != null) {
                hasPeriodRow = true
                break
            }
        }
        return hasHeader && hasPeriodRow
    }

    /**
     * 判断 `.xlsx` 字节是否为排班表（排除常规多行「课程+教室」课表导出文件）。
     */
    fun looksLikeShiftXlsx(bytes: ByteArray): Boolean {
        if (!isZipBytes(bytes)) return false
        val sheets = XlsxReader.read(bytes).value ?: return false
        if (sheets.isEmpty()) return false

        var hasShiftStructure = false
        var hasClockPeriodLabels = false
        val dataCells = mutableListOf<String>()

        for (sheet in sheets) {
            val (candidateRows, colsByRow) = candidateRowsAndCols(sheet)
            if (candidateRows.size < 2) continue

            var dateCols = emptyList<Int>()
            var headerRow = 0
            var firstDateCol = 2

            for (r in candidateRows) {
                val foundCols = mutableListOf<Int>()
                val distinctTokens = mutableSetOf<String>()
                for (c in colsByRow[r].orEmpty()) {
                    val text = rawHeaderText(sheet, r, c)
                    if (looksLikeDateCell(text)) {
                        foundCols += c
                        distinctTokens += text.trim()
                    }
                }
                if (foundCols.size >= 2 && distinctTokens.size >= 2) {
                    dateCols = foundCols
                    headerRow = r
                    firstDateCol = foundCols.first()
                    continue
                }
                if (dateCols.isEmpty()) continue

                val labelRaw = findLabelCellText(sheet, r, firstDateCol)
                if (labelRaw != null && CLOCK_RANGE_RE.containsMatchIn(labelRaw)) {
                    hasClockPeriodLabels = true
                }
                if (parseRowPeriods(sheet, r, firstDateCol) == null) continue
                hasShiftStructure = true

                for (col in dateCols) {
                    val cell = resolveDataCellText(sheet, r, col, headerRow, firstDateCol)
                    if (cell.isNotEmpty()) dataCells += cell
                }
            }
        }

        if (!hasShiftStructure || dataCells.isEmpty()) return false
        if (dataCells.any { it.contains("───") }) return false
        if (sheets.size >= 8 && sheets.all { WEEK_SHEET_RE.matches(it.name.trim()) } && hasClockPeriodLabels) {
            return false
        }
        val courseLikeCount = dataCells.count { looksLikeCourseCard(it) }
        if (courseLikeCount * 2 >= dataCells.size) return false
        return true
    }

    fun parseXlsx(
        bytes: ByteArray,
        semester: Semester,
    ): ParsedShiftSchedule? {
        if (!isZipBytes(bytes)) return null
        val sheets = XlsxReader.read(bytes).value ?: return null
        return parseXlsxSheets(sheets, semester)
    }

    internal fun parseXlsxSheets(
        sheets: List<XlsxSheet>,
        semester: Semester,
    ): ParsedShiftSchedule? {
        if (sheets.isEmpty()) return null
        val semStart = semester.week1Monday.with(DayOfWeek.MONDAY)
        val semEnd = semStart.plusWeeks(semester.totalWeeks.toLong()).minusDays(1)
        val semMid = semStart.plusDays(semester.totalWeeks * 7L / 2)

        val raw = mutableListOf<RawSlot>()
        val firstOrder = LinkedHashMap<String, Int>()

        for (sheet in sheets) {
            val (candidateRows, colsByRow) = candidateRowsAndCols(sheet)
            if (candidateRows.size < 2) continue

            var colDates = emptyMap<Int, LocalDate>()
            var headerRow = 0
            var firstDateCol = 2

            for (r in candidateRows) {
                val headerDates = LinkedHashMap<Int, LocalDate>()
                for (c in colsByRow[r].orEmpty()) {
                    val text = rawHeaderText(sheet, r, c)
                    if (text.isEmpty()) continue
                    val aboveHint = if (r > 1) rawHeaderText(sheet, r - 1, c) else null
                    val date = parseHeaderDate(text, semStart, semEnd, semMid, aboveHint) ?: continue
                    headerDates[c] = date
                }
                if (headerDates.size >= 2 && headerDates.values.distinct().size >= 2) {
                    colDates = headerDates
                    headerRow = r
                    firstDateCol = headerDates.keys.min()
                    continue
                }
                if (colDates.isEmpty()) continue
                val periods = parseRowPeriods(sheet, r, firstDateCol) ?: continue
                for ((col, date) in colDates) {
                    val cell = resolveDataCellText(sheet, r, col, headerRow, firstDateCol)
                    if (cell.isEmpty()) continue
                    for (part in cell.split(PERSON_SPLIT_RE)) {
                        val person = part.trim()
                        if (person.isEmpty()) continue
                        firstOrder.putIfAbsent(person, firstOrder.size)
                        for (p in periods) {
                            raw += RawSlot(date, p, person)
                        }
                    }
                }
            }
        }
        return buildSchedule(raw, firstOrder)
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
            val periods = parsePeriods(row[0]) ?: continue
            for ((col, date) in colDates) {
                val cell = row.getOrNull(col)?.trim().orEmpty()
                if (cell.isEmpty()) continue
                for (part in cell.split(PERSON_SPLIT_RE)) {
                    val person = part.trim()
                    if (person.isEmpty()) continue
                    firstOrder.putIfAbsent(person, firstOrder.size)
                    for (p in periods) {
                        raw += RawSlot(date, p, person)
                    }
                }
            }
        }
        return buildSchedule(raw, firstOrder)
    }

    private fun buildSchedule(
        raw: List<RawSlot>,
        firstOrder: LinkedHashMap<String, Int>,
    ): ParsedShiftSchedule? {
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

    /** 解析排班课程名称优先级：岗位名 > 兜底名（如「勤工俭学」）；不使用导入文件名。 */
    fun resolveShiftTitle(
        jobName: String,
        @Suppress("UNUSED_PARAMETER") fileName: String = "",
        fallback: String = "勤工俭学",
    ): String {
        val job = jobName.trim()
        if (job.isNotEmpty()) return job
        return fallback.trim().ifEmpty { "勤工俭学" }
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
                    (it.isShift || it.name == courseTitle)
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
                if (mergedWeeks != match.weeks || !match.isShift) {
                    changes += Change.Modify(match, match.copy(weeks = mergedWeeks, kind = EventKind.SHIFT))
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
                            kind = EventKind.SHIFT,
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
        weekdayHint: String? = null,
    ): LocalDate? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        parseExcelSerialDate(s)?.let { return it }
        val m = DATE_RE.find(s) ?: return null
        val yearStr = m.groupValues[1]
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        if (yearStr.isNotEmpty()) {
            return runCatching { LocalDate.of(yearStr.toInt(), month, day) }.getOrNull()
        }
        val expectedDow =
            (WEEKDAY_RE.find(s) ?: weekdayHint?.let { WEEKDAY_RE.find(it) })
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

    private fun parseExcelSerialDate(raw: String): LocalDate? {
        val m = EXCEL_SERIAL_RE.matchEntire(raw.trim()) ?: return null
        val serial = m.groupValues[1].toLongOrNull() ?: return null
        if (serial !in MIN_EXCEL_SERIAL..MAX_EXCEL_SERIAL) return null
        return EXCEL_EPOCH.plusDays(serial)
    }

    private fun looksLikeDateCell(raw: String): Boolean {
        val s = raw.trim()
        if (s.isEmpty()) return false
        if (parseExcelSerialDate(s) != null) return true
        val m = DATE_RE.find(s) ?: return false
        val month = m.groupValues[2].toIntOrNull() ?: return false
        val day = m.groupValues[3].toIntOrNull() ?: return false
        if (month !in 1..12 || day !in 1..31) return false
        val year = m.groupValues[1].toIntOrNull() ?: 2024
        return runCatching { LocalDate.of(year, month, day) }.isSuccess
    }

    private fun looksLikeCourseCard(cell: String): Boolean {
        val lines =
            cell
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        if (lines.size < 2) return false
        if (lines.size >= 3) {
            return lines.any { ROOM_HINT_RE.containsMatchIn(it) || it.length >= 4 }
        }
        return lines.drop(1).any { ROOM_HINT_RE.containsMatchIn(it) }
    }

    private fun candidateRowsAndCols(sheet: XlsxSheet): Pair<List<Int>, Map<Int, List<Int>>> {
        val rows = sortedSetOf<Int>()
        val colsByRow = HashMap<Int, MutableList<Int>>()
        for ((r, c) in sheet.cells.keys) {
            if (r !in 1..XlsxReader.MAX_ROW || c !in 1..XlsxReader.MAX_COL) continue
            rows += r
            colsByRow.getOrPut(r) { mutableListOf() }.add(c)
        }
        for (m in sheet.merges) {
            if (m.r1 !in 1..XlsxReader.MAX_ROW ||
                m.r2 !in m.r1..XlsxReader.MAX_ROW ||
                m.c1 !in 1..XlsxReader.MAX_COL ||
                m.c2 !in m.c1..XlsxReader.MAX_COL
            ) {
                continue
            }
            for (r in m.r1..m.r2) rows += r
        }
        for (cols in colsByRow.values) cols.sort()
        return rows.toList() to colsByRow
    }

    private fun rawHeaderText(
        sheet: XlsxSheet,
        r: Int,
        c: Int,
    ): String {
        val m = sheet.mergeAt(r, c)
        if (m != null && (m.r1 != r || m.c1 != c)) return ""
        return sheet.text(r, c).trim()
    }

    private fun findLabelCellText(
        sheet: XlsxSheet,
        r: Int,
        firstDateCol: Int,
    ): String? {
        for (c in (firstDateCol - 1).coerceAtLeast(1) downTo 1) {
            val m = sheet.mergeAt(r, c)
            if (m != null && m.c2 >= firstDateCol) return null
            val raw = if (m != null) sheet.text(m.r1, m.c1) else sheet.text(r, c)
            if (raw.isNotBlank()) return raw
        }
        return null
    }

    private fun parseRowPeriods(
        sheet: XlsxSheet,
        r: Int,
        firstDateCol: Int,
    ): IntRange? {
        for (c in (firstDateCol - 1).coerceAtLeast(1) downTo 1) {
            val m = sheet.mergeAt(r, c)
            if (m != null && m.c2 >= firstDateCol) return null
            val raw = if (m != null) sheet.text(m.r1, m.c1) else sheet.text(r, c)
            val range = parsePeriods(raw) ?: continue
            if (m != null && m.r2 > m.r1) {
                val span = m.r2 - m.r1 + 1
                val count = range.last - range.first + 1
                if (span == count) {
                    val p = range.first + (r - m.r1)
                    return p..p
                }
            }
            return range
        }
        return null
    }

    private fun resolveDataCellText(
        sheet: XlsxSheet,
        r: Int,
        col: Int,
        headerRow: Int,
        firstDateCol: Int,
    ): String {
        val m = sheet.mergeAt(r, col)
        if (m != null) {
            if (m.r1 <= headerRow || m.c1 < firstDateCol) return ""
            return sheet.text(m.r1, m.c1).trim()
        }
        return sheet.text(r, col).trim()
    }

    private fun parsePeriods(raw: String): IntRange? {
        val first =
            raw
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() } ?: return null
        if (parseExcelSerialDate(first) != null ||
            NON_PERIOD_DATE_HINT_RE.containsMatchIn(first) ||
            WEEKDAY_RE.containsMatchIn(first)
        ) {
            return null
        }
        PERIOD_RANGE_RE.find(first)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull()
            return if (a != null && b != null && a in 1..20 && b in a..20) a..b else null
        }
        val single =
            PERIOD_RE
                .find(first)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
                ?.takeIf { it in 1..20 } ?: return null
        return single..single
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
