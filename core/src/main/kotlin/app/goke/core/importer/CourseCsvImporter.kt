package app.goke.core.importer

import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids

/**
 * 通用课程 CSV/TSV 导入器与 7 列标准模板（兼容 WakeUp CSV 格式）。
 *
 * 标准 7 列：`课程名称,星期,开始节数,结束节数,老师,地点,周数`
 * 支持带引号字段、逗号或制表符分隔、单周/范围/多段/单双周后缀，以及 UTF-8 BOM。
 */
object CourseCsvImporter {
    const val TEMPLATE_FILENAME: String = "goke-course-template.csv"

    private const val UTF8_BOM: String = "\uFEFF"
    private const val MIN_PERIOD: Int = 1
    private const val MAX_PERIOD: Int = 20
    private const val MIN_WEEK: Int = 1
    private const val MAX_WEEK: Int = 52

    private val NAME_HEADERS = setOf("课程名称", "课程名", "课程", "course", "coursename", "name", "title")
    private val DAY_HEADERS = setOf("星期", "周几", "星期几", "day", "weekday", "dayofweek")
    private val START_HEADERS = setOf("开始节数", "开始节次", "起始节", "起始节数", "开始节", "start", "startperiod", "startnode")
    private val END_HEADERS = setOf("结束节数", "结束节次", "结束节", "end", "endperiod", "endnode")
    private val PERIOD_HEADERS = setOf("节次", "节数", "上课节次", "period", "periods", "node")
    private val TEACHER_HEADERS = setOf("老师", "教师", "任课教师", "授课教师", "teacher", "instructor")
    private val ROOM_HEADERS = setOf("地点", "教室", "上课地点", "room", "location", "classroom")
    private val WEEKS_HEADERS = setOf("周数", "周次", "上课周数", "上课周次", "weeks", "week")

    private val WEEK_SEGMENT_SPLIT_RE = Regex("[,，、;；\\s]+")
    private val WEEK_RANGE_RE = Regex("(\\d{1,2})\\s*[-~～—–至到]\\s*(\\d{1,2})")
    private val FIRST_INT_RE = Regex("(\\d{1,2})")
    private val PERIOD_PAIR_RE = Regex("(\\d{1,2})\\s*[-~～—–至到,，、]\\s*(\\d{1,2})")

    private val DAY_CHAR_MAP =
        mapOf(
            "一" to 1,
            "二" to 2,
            "三" to 3,
            "四" to 4,
            "五" to 5,
            "六" to 6,
            "日" to 7,
            "天" to 7,
        )

    private data class ColumnMap(
        val name: Int,
        val day: Int,
        val start: Int?,
        val end: Int?,
        val period: Int?,
        val teacher: Int?,
        val room: Int?,
        val weeks: Int,
    )

    private data class RawEntry(
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val teacher: String,
        val room: String,
        val weeks: Set<Int>,
    )

    /** 生成带 UTF-8 BOM 的 7 列课程模板文本（含 1 条示例课程，可直接回导）。 */
    fun templateCsv(): String =
        buildString {
            append(UTF8_BOM)
            append("课程名称,星期,开始节数,结束节数,老师,地点,周数\r\n")
            append("高等数学,1,1,2,张老师,教1-201,1-16\r\n")
        }

    /** 生成模板 UTF-8 字节（含 BOM）。 */
    fun templateBytes(): ByteArray = templateCsv().toByteArray(Charsets.UTF_8)

    /** 根据表头列识别是否为通用课程 CSV/TSV（与排班表 CSV 互斥）。 */
    fun looksLikeCourseCsv(text: String): Boolean {
        val rows = parseCsvRows(text)
        if (rows.isEmpty()) return false
        return resolveColumns(rows.first()) != null
    }

    /** 解析课程 CSV/TSV 文本为 [TimetableImport]；异常行记录到警告与跳过列表，不崩溃。 */
    fun import(
        text: String,
        semester: Semester,
        now: Long,
        ids: IdGenerator = Ids,
    ): ImportResult<TimetableImport> {
        val rows = parseCsvRows(text)
        if (rows.isEmpty()) return ImportResult.failure("empty_csv")

        val cols = resolveColumns(rows.first()) ?: return ImportResult.failure("missing_course_csv_header")
        val warnings = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val entries = mutableListOf<RawEntry>()

        for (index in 1 until rows.size) {
            val row = rows[index]
            if (row.all { it.isBlank() }) continue
            val rowNum = index + 1

            val name = row.getOrNull(cols.name)?.trim().orEmpty()
            if (name.isEmpty()) {
                warnings += "第 $rowNum 行：缺少课程名称，已跳过"
                skipped += "第 $rowNum 行"
                continue
            }

            val dayRaw = row.getOrNull(cols.day)?.trim().orEmpty()
            val dayOfWeek = parseDayOfWeek(dayRaw)
            if (dayOfWeek == null) {
                warnings += "第 $rowNum 行（$name）：星期「$dayRaw」无法识别，已跳过"
                skipped += name
                continue
            }

            val periodPair = parsePeriods(row, cols)
            if (periodPair == null) {
                warnings += "第 $rowNum 行（$name）：节次范围无效，已跳过"
                skipped += name
                continue
            }
            val (startPeriod, endPeriod) = periodPair

            val weeksRaw = row.getOrNull(cols.weeks)?.trim().orEmpty()
            val weeks = parseWeeks(weeksRaw)
            if (weeks.isEmpty()) {
                warnings += "第 $rowNum 行（$name）：周数「$weeksRaw」无效，已跳过"
                skipped += name
                continue
            }

            val teacher = cols.teacher?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()
            val room = cols.room?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()

            entries +=
                RawEntry(
                    name = name,
                    dayOfWeek = dayOfWeek,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    teacher = teacher,
                    room = room,
                    weeks = weeks,
                )
        }

        if (entries.isEmpty()) {
            return ImportResult(null, warnings, listOf("no_courses"))
        }

        return ImportResult(buildTimetableImport(entries, semester, now, ids, skipped), warnings)
    }

    internal fun parseDayOfWeek(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { n ->
            if (n in 1..7) return n
        }
        val lower = s.lowercase()
        when {
            lower.startsWith("mon") -> return 1
            lower.startsWith("tue") -> return 2
            lower.startsWith("wed") -> return 3
            lower.startsWith("thu") -> return 4
            lower.startsWith("fri") -> return 5
            lower.startsWith("sat") -> return 6
            lower.startsWith("sun") -> return 7
        }
        val stripped =
            s
                .removePrefix("星期")
                .removePrefix("周")
                .removePrefix("礼拜")
                .trim()
        stripped.toIntOrNull()?.let { n ->
            if (n in 1..7) return n
        }
        return DAY_CHAR_MAP[stripped]
    }

    internal fun parseWeeks(raw: String): Set<Int> {
        val normalized =
            raw
                .trim()
                .replace('（', '(')
                .replace('）', ')')
                .replace('－', '-')
                .replace('—', '-')
                .replace('–', '-')
                .replace('～', '-')
                .replace('~', '-')
        if (normalized.isEmpty()) return emptySet()

        val parts = normalized.split(WEEK_SEGMENT_SPLIT_RE).map { it.trim() }.filter { it.isNotEmpty() }
        // 仅当存在不含数字的独立单/双周修饰词（如 "1-8,10-16 双周"）时才作用于全局
        val standaloneOdd = parts.any { !FIRST_INT_RE.containsMatchIn(it) && hasOddMarker(it) }
        val standaloneEven = parts.any { !FIRST_INT_RE.containsMatchIn(it) && hasEvenMarker(it) }

        val out = sortedSetOf<Int>()
        for (token in parts) {
            if (!FIRST_INT_RE.containsMatchIn(token)) continue
            val tokenOdd = hasOddMarker(token)
            val tokenEven = hasEvenMarker(token)
            val filterOdd = tokenOdd || (!tokenEven && standaloneOdd && !standaloneEven)
            val filterEven = tokenEven || (!tokenOdd && standaloneEven && !standaloneOdd)

            val rangeMatch = WEEK_RANGE_RE.find(token)
            if (rangeMatch != null) {
                val a = rangeMatch.groupValues[1].toIntOrNull() ?: continue
                val b = rangeMatch.groupValues[2].toIntOrNull() ?: continue
                if (a !in MIN_WEEK..MAX_WEEK || b !in a..MAX_WEEK) continue
                for (w in a..b) {
                    if (filterOdd && w % 2 == 0) continue
                    if (filterEven && w % 2 != 0) continue
                    out += w
                }
            } else {
                val single =
                    FIRST_INT_RE
                        .find(token)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull() ?: continue
                if (single !in MIN_WEEK..MAX_WEEK) continue
                if (filterOdd && single % 2 == 0) continue
                if (filterEven && single % 2 != 0) continue
                out += single
            }
        }
        return out
    }

    private fun hasOddMarker(s: String): Boolean = s.contains("单") || Regex("\\bodd\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)

    private fun hasEvenMarker(s: String): Boolean = s.contains("双") || Regex("\\beven\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)

    private fun parsePeriods(
        row: List<String>,
        cols: ColumnMap,
    ): Pair<Int, Int>? {
        val startRaw = cols.start?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()
        val endRaw = cols.end?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()
        val combinedRaw = cols.period?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()

        if (startRaw.isNotEmpty() || endRaw.isNotEmpty()) {
            val s = parsePeriodInt(startRaw)
            val e = parsePeriodInt(endRaw)
            if (s != null && e != null) {
                return if (s in MIN_PERIOD..MAX_PERIOD && e in s..MAX_PERIOD) s to e else null
            }
            if (s != null && endRaw.isEmpty()) {
                PERIOD_PAIR_RE.find(startRaw)?.let { m ->
                    val a = m.groupValues[1].toIntOrNull()
                    val b = m.groupValues[2].toIntOrNull()
                    if (a != null && b != null && a in MIN_PERIOD..MAX_PERIOD && b in a..MAX_PERIOD) {
                        return a to b
                    }
                }
                return if (s in MIN_PERIOD..MAX_PERIOD) s to s else null
            }
            return null
        }

        if (combinedRaw.isNotEmpty()) {
            PERIOD_PAIR_RE.find(combinedRaw)?.let { m ->
                val a = m.groupValues[1].toIntOrNull()
                val b = m.groupValues[2].toIntOrNull()
                if (a != null && b != null && a in MIN_PERIOD..MAX_PERIOD && b in a..MAX_PERIOD) {
                    return a to b
                }
            }
            val single = parsePeriodInt(combinedRaw)
            if (single != null && single in MIN_PERIOD..MAX_PERIOD) {
                return single to single
            }
        }
        return null
    }

    private fun parsePeriodInt(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { return it }
        return FIRST_INT_RE
            .find(s)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
    }

    private fun resolveColumns(header: List<String>): ColumnMap? {
        if (header.size < 4) return null
        var nameCol: Int? = null
        var dayCol: Int? = null
        var startCol: Int? = null
        var endCol: Int? = null
        var periodCol: Int? = null
        var teacherCol: Int? = null
        var roomCol: Int? = null
        var weeksCol: Int? = null

        header.forEachIndexed { idx, raw ->
            val key = normalizeHeader(raw)
            when {
                nameCol == null && key in NAME_HEADERS -> nameCol = idx
                dayCol == null && key in DAY_HEADERS -> dayCol = idx
                startCol == null && key in START_HEADERS -> startCol = idx
                endCol == null && key in END_HEADERS -> endCol = idx
                periodCol == null && key in PERIOD_HEADERS -> periodCol = idx
                teacherCol == null && key in TEACHER_HEADERS -> teacherCol = idx
                roomCol == null && key in ROOM_HEADERS -> roomCol = idx
                weeksCol == null && key in WEEKS_HEADERS -> weeksCol = idx
            }
        }

        val hasPeriod = (startCol != null && endCol != null) || periodCol != null
        if (nameCol == null || dayCol == null || !hasPeriod || weeksCol == null) {
            return null
        }
        return ColumnMap(
            name = nameCol,
            day = dayCol,
            start = startCol,
            end = endCol,
            period = periodCol,
            teacher = teacherCol,
            room = roomCol,
            weeks = weeksCol,
        )
    }

    private fun normalizeHeader(raw: String): String =
        raw
            .removePrefix(UTF8_BOM)
            .trim()
            .lowercase()
            .replace(Regex("[\\s_\\-()（）]"), "")

    private fun buildTimetableImport(
        entries: List<RawEntry>,
        semester: Semester,
        now: Long,
        ids: IdGenerator,
        skipped: List<String>,
    ): TimetableImport {
        data class Key(
            val name: String,
            val room: String,
            val teacher: String,
            val dayOfWeek: Int,
            val startPeriod: Int,
            val endPeriod: Int,
        )

        val byKey = LinkedHashMap<Key, MutableSet<Int>>()
        for (e in entries) {
            val key = Key(e.name, e.room, e.teacher, e.dayOfWeek, e.startPeriod, e.endPeriod)
            byKey.getOrPut(key) { sortedSetOf() } += e.weeks
        }

        val colors = Palette.assign(byKey.keys.map { it.name })
        val courses =
            byKey.map { (k, weeks) ->
                Course(
                    id = ids.next(),
                    semesterId = semester.id,
                    name = k.name,
                    room = k.room,
                    teacher = k.teacher,
                    dayOfWeek = k.dayOfWeek,
                    startPeriod = k.startPeriod,
                    endPeriod = k.endPeriod,
                    weeks = weeks,
                    colorIndex = colors[k.name] ?: 0,
                    source = Source.IMPORT,
                    updatedAt = now,
                )
            }
        val maxWeek = courses.flatMap { it.weeks }.maxOrNull() ?: 0
        return TimetableImport(courses = courses, maxWeek = maxWeek, skipped = skipped)
    }

    /** RFC 4180 CSV/TSV 解析器：支持引号包裹字段、转义双引号及引号内逗号/换行。 */
    internal fun parseCsvRows(text: String): List<List<String>> {
        val clean = text.removePrefix(UTF8_BOM)
        if (clean.isBlank()) return emptyList()
        val delimiter = detectDelimiter(clean)
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < clean.length) {
            val ch = clean[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < clean.length && clean[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }

                ch == '"' && field.isEmpty() -> {
                    inQuotes = true
                }

                ch == delimiter -> {
                    row += field.toString()
                    field.setLength(0)
                }

                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && i + 1 < clean.length && clean[i + 1] == '\n') {
                        i++
                    }
                    row += field.toString()
                    field.setLength(0)
                    if (row.any { it.isNotBlank() }) {
                        rows += row
                    }
                    row = mutableListOf()
                }

                else -> {
                    field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            if (row.any { it.isNotBlank() }) {
                rows += row
            }
        }
        return rows
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        var commas = 0
        var tabs = 0
        var inQuotes = false
        for (ch in firstLine) {
            when (ch) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) commas++
                '\t' -> if (!inQuotes) tabs++
            }
        }
        return if (tabs > commas) '\t' else ','
    }
}
