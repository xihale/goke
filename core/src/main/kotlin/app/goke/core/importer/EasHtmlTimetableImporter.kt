package app.goke.core.importer

import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.IdGenerator
import app.goke.core.util.Ids
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 离线教务网页（HTML）课表解析器。
 *
 * - 支持 UTF-8（含/不含 BOM）与 GBK / GB2312 / GB18030 自动编码检测。
 * - 支持正方（旧正方 / 新正方）、强智（`kbcontent`）、URP（网格表 / 列表）及广工教务（JXFW 表格 / 内嵌 JSON）。
 * - 全程离线、零外部依赖，异常单元格记录警告并跳过，不崩溃。
 */
object EasHtmlTimetableImporter {
    private val GB18030: Charset = Charset.forName("GB18030")
    private val JSON = Json { ignoreUnknownKeys = true }

    private val META_CHARSET_RE =
        Regex(
            """charset\s*=\s*["']?\s*([A-Za-z0-9_\-]+)""",
            RegexOption.IGNORE_CASE,
        )
    private val COMMENT_RE = Regex("""<!--[\s\S]*?-->""")
    private val SCRIPT_RE = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_RE = Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val TABLE_RE = Regex("""<table\b[^>]*>[\s\S]*?</table>""", RegexOption.IGNORE_CASE)
    private val TR_RE = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val CELL_RE = Regex("""<(td|th)\b([^>]*)>([\s\S]*?)</\1>""", RegexOption.IGNORE_CASE)
    private val ROWSPAN_RE = Regex("""rowspan\s*=\s*["']?(\d+)""", RegexOption.IGNORE_CASE)
    private val COLSPAN_RE = Regex("""colspan\s*=\s*["']?(\d+)""", RegexOption.IGNORE_CASE)
    private val KBCONTENT_RE = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\bkbcontent\b[^"']*["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val TIMETABLE_CON_RE = Regex("""<div\b[^>]*class\s*=\s*["'][^"']*\btimetable_con\b[^"']*["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val FONT_TITLE_RE = Regex("""<font\b[^>]*title\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</font>""", RegexOption.IGNORE_CASE)
    private val BLOCK_BREAK_RE = Regex("""<(?:br\s*/?|/p|/div|/li|/tr|/h[1-6])\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TAG_RE = Regex("""<[^>]+>""")
    private val NUM_ENTITY_RE = Regex("""&#(\d+);""")
    private val HEX_ENTITY_RE = Regex("""&#x([0-9a-fA-F]+);""")

    private val DAY_HEADER_RE = Regex("""(?:星期|周)([一二三四五六日天])""")
    private val PERIOD_RANGE_RE = Regex("""(?:第\s*)?(\d{1,2})\s*[-~～—–至到,，、]\s*(\d{1,2})\s*节""")
    private val PERIOD_SINGLE_RE = Regex("""第?\s*(\d{1,2})\s*节""")
    private val CN_PERIOD_RE = Regex("""第?([一二三四五六七八九十]{1,3})大?节""")
    private val BARE_PERIOD_RE = Regex("""^0?(\d{1,2})(?:\s*[-~～—–]\s*0?(\d{1,2}))?$""")
    private val BRACKET_PERIOD_RE = Regex("""[\[(（]\s*0?(\d{1,2})(?:\s*[-~～—–,，]\s*0?(\d{1,2}))?\s*节?\s*[\])）]""")
    private val WEEK_EXPR_RE =
        Regex(
            """(?:\{[^}]*周[^}]*\}|(?:第\s*)?\d{1,2}(?:\s*[-~～—–至到]\s*\d{1,2})?(?:\s*[,，、]\s*\d{1,2}(?:\s*[-~～—–至到]\s*\d{1,2})?)*\s*(?:\(?\s*周\s*\)?|周)?\s*(?:\(\s*[单双]周?\s*\)|[单双]周?)?)""",
        )
    private val HAS_WEEK_TOKEN_RE = Regex("""(?:\d{1,2}\s*[-~～—–至到]\s*\d{1,2}|\d{1,2})\s*(?:\(\s*周\s*\)|周|\|\s*[单双]周)""")
    private val DIVIDER_LINE_RE = Regex("""^[-─—=]{4,}$""")
    private val JXFW_JSON_ARRAY_RE = Regex("""\[\s*\{[\s\S]*?"kcmc"[\s\S]*?\}\s*]""")
    private val ROOM_HINT_RE = Regex("""(?:[教实楼室馆厅场区号室楼栋幢座]|[A-Za-z]\d{2,4}|\d{3,4})""")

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

    private val CN_NUM_MAP =
        mapOf(
            "一" to 1,
            "二" to 2,
            "三" to 3,
            "四" to 4,
            "五" to 5,
            "六" to 6,
            "七" to 7,
            "八" to 8,
            "九" to 9,
            "十" to 10,
            "十一" to 11,
            "十二" to 12,
        )

    private data class HtmlCell(
        val rawHtml: String,
        val rowSpan: Int,
        val colSpan: Int,
    )

    private data class GridCell(
        val rawHtml: String,
        val rowSpan: Int,
        val colSpan: Int,
        val isOrigin: Boolean,
    )

    private data class ParsedCourseItem(
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val teacher: String,
        val room: String,
        val weeks: Set<Int>,
    )

    /** 自动识别 UTF-8（含 BOM）与 GBK/GB2312/GB18030 并解码为字符串。 */
    fun decodeHtmlBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }

        val headLen = minOf(bytes.size, 4096)
        val asciiHead = String(bytes, 0, headLen, Charsets.ISO_8859_1)
        val declaredCharset =
            META_CHARSET_RE
                .find(asciiHead)
                ?.groupValues
                ?.get(1)
                ?.lowercase()

        if (declaredCharset != null && (declaredCharset.startsWith("gb") || declaredCharset == "cp936")) {
            return String(bytes, GB18030)
        }
        if (declaredCharset == "utf-8" || declaredCharset == "utf8") {
            return decodeStrictUtf8OrNull(bytes) ?: String(bytes, GB18030)
        }
        return decodeStrictUtf8OrNull(bytes) ?: String(bytes, GB18030)
    }

    /** 通用文本字节解码（UTF-8 优先，非法 UTF-8 回退 GB18030），供 CSV 等本地文件使用。 */
    fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return decodeStrictUtf8OrNull(bytes) ?: String(bytes, GB18030)
    }

    private fun decodeStrictUtf8OrNull(bytes: ByteArray): String? =
        runCatching {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()

    /** 根据文件名或文本内容判断是否为 HTML 课表文件。 */
    fun looksLikeHtml(
        name: String,
        text: String,
    ): Boolean {
        if (name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true)) {
            return true
        }
        val trimmed = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val head = trimmed.take(512).lowercase()
        if (head.startsWith("<!doctype html") || head.startsWith("<html")) return true
        val lower = trimmed.lowercase()
        return lower.contains("<table") && lower.contains("</table>") && lower.contains("<tr") && lower.contains("<td")
    }

    /** 根据文件名或原始字节判断是否为 HTML 文件（支持 GBK 编码）。 */
    fun looksLikeHtmlBytes(
        name: String,
        bytes: ByteArray,
    ): Boolean {
        if (name.endsWith(".html", ignoreCase = true) || name.endsWith(".htm", ignoreCase = true)) {
            return true
        }
        val probeLen = minOf(bytes.size, 8192)
        val probe = String(bytes, 0, probeLen, Charsets.ISO_8859_1)
        return looksLikeHtml(name, probe)
    }

    /** 从原始字节（支持 UTF-8 / GBK）离线解析教务网页课表。 */
    fun import(
        bytes: ByteArray,
        semester: Semester,
        now: Long,
        ids: IdGenerator = Ids,
    ): ImportResult<TimetableImport> {
        if (bytes.isEmpty()) return ImportResult.failure("empty_html")
        val html = decodeHtmlBytes(bytes)
        return importHtml(html, semester, now, ids)
    }

    /** 从已解码的 HTML 字符串离线解析教务网页课表。 */
    fun importHtml(
        html: String,
        semester: Semester,
        now: Long,
        ids: IdGenerator = Ids,
    ): ImportResult<TimetableImport> {
        if (html.isBlank()) return ImportResult.failure("empty_html")

        val warnings = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val items = mutableListOf<ParsedCourseItem>()

        // 1. 优先尝试提取广工 JXFW 页面内嵌的课表 JSON（如 `var kbxx = [...]`）
        val embeddedJxfw = parseEmbeddedJxfwJson(html)
        if (embeddedJxfw.isNotEmpty()) {
            items += embeddedJxfw
        }

        // 2. 清理脚本/样式/注释，逐个解析 <table>
        if (items.isEmpty()) {
            val cleaned =
                html
                    .replace(COMMENT_RE, "")
                    .replace(SCRIPT_RE, "")
                    .replace(STYLE_RE, "")

            val tables = TABLE_RE.findAll(cleaned).map { it.value }.toList()
            for (tableHtml in tables) {
                val matrix = parseTableMatrix(tableHtml)
                if (matrix.size < 2) continue

                val gridResult = parseGridTable(matrix, warnings, skipped)
                if (gridResult.isNotEmpty()) {
                    items += gridResult
                    continue
                }

                val listResult = parseListTable(matrix, warnings, skipped)
                if (listResult.isNotEmpty()) {
                    items += listResult
                }
            }
        }

        if (items.isEmpty()) {
            return ImportResult(null, warnings, listOf("no_courses"))
        }

        return ImportResult(buildTimetableImport(items, semester, now, ids, skipped), warnings)
    }

    private fun parseEmbeddedJxfwJson(html: String): List<ParsedCourseItem> {
        if (!html.contains("\"kcmc\"")) return emptyList()
        val match = JXFW_JSON_ARRAY_RE.find(html) ?: return emptyList()
        val array = runCatching { JSON.parseToJsonElement(match.value) as? JsonArray }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ParsedCourseItem>()
        for (el in array) {
            val obj = el as? JsonObject ?: continue
            val name =
                obj["kcmc"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
                    .orEmpty()
            if (name.isEmpty()) continue
            val dow = obj["xq"]?.jsonPrimitive?.contentOrNull?.let { CourseCsvImporter.parseDayOfWeek(it) } ?: continue
            val jcdm = obj["jcdm2"]?.jsonPrimitive?.contentOrNull ?: obj["jcdm"]?.jsonPrimitive?.contentOrNull ?: ""
            val periods = parseJxfwPeriods(jcdm) ?: continue
            val zcs = obj["zcs"]?.jsonPrimitive?.contentOrNull ?: obj["zc"]?.jsonPrimitive?.contentOrNull ?: ""
            val weeks = CourseCsvImporter.parseWeeks(zcs)
            if (weeks.isEmpty()) continue
            val teacher =
                obj["teaxms"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
                    .orEmpty()
            val room =
                obj["jxcdmc"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
                    .orEmpty()
            out += ParsedCourseItem(name, dow, periods.first, periods.second, teacher, room, weeks)
        }
        return out
    }

    private fun parseJxfwPeriods(raw: String): Pair<Int, Int>? {
        val nums =
            raw
                .split(',', '，', '-', '~', ' ')
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..20 }
        if (nums.isEmpty()) return null
        return nums.min() to nums.max()
    }

    private fun parseTableMatrix(tableHtml: String): List<List<GridCell?>> {
        val trMatches = TR_RE.findAll(tableHtml).toList()
        if (trMatches.isEmpty()) return emptyList()

        val grid = mutableListOf<MutableList<GridCell?>>()
        for ((rowIdx, tr) in trMatches.withIndex()) {
            while (grid.size <= rowIdx) grid += mutableListOf<GridCell?>()
            val rowCells = CELL_RE.findAll(tr.groupValues[1]).toList()
            var colIdx = 0
            for (cellMatch in rowCells) {
                val attrs = cellMatch.groupValues[2]
                val body = cellMatch.groupValues[3]
                val rowSpan =
                    ROWSPAN_RE
                        .find(attrs)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull()
                        ?.coerceIn(1, 20) ?: 1
                val colSpan =
                    COLSPAN_RE
                        .find(attrs)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull()
                        ?.coerceIn(1, 14) ?: 1

                while (colIdx < grid[rowIdx].size && grid[rowIdx][colIdx] != null) {
                    colIdx++
                }
                for (dr in 0 until rowSpan) {
                    val targetRow = rowIdx + dr
                    while (grid.size <= targetRow) grid += mutableListOf<GridCell?>()
                    val rowList = grid[targetRow]
                    while (rowList.size < colIdx + colSpan) rowList += null
                    for (dc in 0 until colSpan) {
                        if (rowList[colIdx + dc] == null) {
                            rowList[colIdx + dc] =
                                GridCell(
                                    rawHtml = body,
                                    rowSpan = rowSpan,
                                    colSpan = colSpan,
                                    isOrigin = dr == 0 && dc == 0,
                                )
                        }
                    }
                }
                colIdx += colSpan
            }
        }
        return grid
    }

    private fun parseGridTable(
        matrix: List<List<GridCell?>>,
        warnings: MutableList<String>,
        skipped: MutableList<String>,
    ): List<ParsedCourseItem> {
        var headerRowIdx = -1
        var dayCols = emptyMap<Int, Int>() // colIdx -> dayOfWeek (1..7)

        for (r in 0 until minOf(matrix.size, 5)) {
            val found = LinkedHashMap<Int, Int>()
            matrix[r].forEachIndexed { c, cell ->
                if (cell == null || !cell.isOrigin) return@forEachIndexed
                val text = htmlToPlainText(cell.rawHtml).trim()
                val m = DAY_HEADER_RE.find(text) ?: return@forEachIndexed
                val dow = DAY_CHAR_MAP[m.groupValues[1]] ?: return@forEachIndexed
                if (dow !in found.values) {
                    found[c] = dow
                }
            }
            if (found.size >= 5) {
                headerRowIdx = r
                dayCols = found
                break
            }
        }
        if (headerRowIdx < 0 || dayCols.isEmpty()) return emptyList()

        val firstDayCol = dayCols.keys.min()
        val rowPeriods = HashMap<Int, IntRange>()
        var fallbackPeriod = 1
        for (r in (headerRowIdx + 1) until matrix.size) {
            val detected = detectRowPeriodRange(matrix[r], firstDayCol)
            if (detected != null) {
                rowPeriods[r] = detected
                fallbackPeriod = detected.last + 1
            } else {
                rowPeriods[r] = fallbackPeriod..fallbackPeriod
                fallbackPeriod++
            }
        }

        val items = mutableListOf<ParsedCourseItem>()
        for (r in (headerRowIdx + 1) until matrix.size) {
            val row = matrix[r]
            for ((col, dow) in dayCols) {
                val cell = row.getOrNull(col) ?: continue
                if (!cell.isOrigin) continue
                val baseRange = rowPeriods[r] ?: continue
                val endRowRange = rowPeriods[r + cell.rowSpan - 1]
                val cellPeriodRange =
                    if (cell.rowSpan > 1 && endRowRange != null && endRowRange.last >= baseRange.first) {
                        baseRange.first..endRowRange.last
                    } else if (cell.rowSpan > 1 && baseRange.first == baseRange.last) {
                        baseRange.first..(baseRange.first + cell.rowSpan - 1).coerceAtMost(20)
                    } else {
                        baseRange
                    }

                val parsed = parseGridCell(cell.rawHtml, dow, cellPeriodRange, warnings, skipped)
                items += parsed
            }
        }
        return items
    }

    private fun detectRowPeriodRange(
        row: List<GridCell?>,
        firstDayCol: Int,
    ): IntRange? {
        for (c in (firstDayCol - 1).coerceAtLeast(0) downTo 0) {
            val cell = row.getOrNull(c) ?: continue
            val text = htmlToPlainText(cell.rawHtml).replace("\n", " ").trim()
            if (text.isEmpty()) continue
            PERIOD_RANGE_RE.find(text)?.let { m ->
                val a = m.groupValues[1].toIntOrNull()
                val b = m.groupValues[2].toIntOrNull()
                if (a != null && b != null && a in 1..20 && b in a..20) return a..b
            }
            PERIOD_SINGLE_RE.find(text)?.let { m ->
                val p = m.groupValues[1].toIntOrNull()
                if (p != null && p in 1..20) return p..p
            }
            CN_PERIOD_RE.find(text)?.let { m ->
                val p = CN_NUM_MAP[m.groupValues[1]]
                if (p != null && p in 1..20) {
                    return if (text.contains("大节")) {
                        ((p - 1) * 2 + 1)..(p * 2)
                    } else {
                        p..p
                    }
                }
            }
            BARE_PERIOD_RE.matchEntire(text)?.let { m ->
                val a = m.groupValues[1].toIntOrNull()
                val b = m.groupValues[2].toIntOrNull() ?: a
                if (a != null && b != null && a in 1..20 && b in a..20) return a..b
            }
        }
        return null
    }

    private fun parseGridCell(
        rawHtml: String,
        defaultDow: Int,
        defaultPeriods: IntRange,
        warnings: MutableList<String>,
        skipped: MutableList<String>,
    ): List<ParsedCourseItem> {
        // 强智系统同一单元格常包含 `kbcontent1`（简版）和 `kbcontent`（全量），优先取 `kbcontent` 避免重复
        val kbContents = KBCONTENT_RE.findAll(rawHtml).map { it.groupValues[1] }.toList()
        if (kbContents.isNotEmpty()) {
            return kbContents.flatMap { parseQiangzhiContent(it, defaultDow, defaultPeriods, warnings, skipped) }
        }

        // 新正方 `div.timetable_con` 每个块对应一门课
        val timetableCons = TIMETABLE_CON_RE.findAll(rawHtml).map { it.groupValues[1] }.toList()
        if (timetableCons.isNotEmpty()) {
            return timetableCons.mapNotNull { parseGenericBlock(htmlToLines(it), defaultDow, defaultPeriods, warnings, skipped) }
        }

        // 通用网格单元格（旧正方 / URP / 广工 JXFW）
        val blocks = splitIntoCourseBlocks(rawHtml)
        return blocks.mapNotNull { lines -> parseGenericBlock(lines, defaultDow, defaultPeriods, warnings, skipped) }
    }

    private fun parseQiangzhiContent(
        contentHtml: String,
        defaultDow: Int,
        defaultPeriods: IntRange,
        warnings: MutableList<String>,
        skipped: MutableList<String>,
    ): List<ParsedCourseItem> {
        val rawBlocks = contentHtml.split(Regex("""-{4,}"""))
        val out = mutableListOf<ParsedCourseItem>()
        for (blockHtml in rawBlocks) {
            val plainLines = htmlToLines(blockHtml)
            if (plainLines.isEmpty()) continue

            var teacher = ""
            var room = ""
            var weekPeriodRaw = ""
            for (m in FONT_TITLE_RE.findAll(blockHtml)) {
                val title = decodeEntities(m.groupValues[1]).trim()
                val value = htmlToPlainText(m.groupValues[2]).trim()
                when {
                    title.contains("老师") || title.contains("教师") -> if (teacher.isEmpty()) teacher = value
                    title.contains("教室") || title.contains("地点") -> if (room.isEmpty()) room = value
                    title.contains("周次") || title.contains("节次") -> if (weekPeriodRaw.isEmpty()) weekPeriodRaw = value
                }
            }

            val name = plainLines.firstOrNull { !isNoiseLine(it) && it != teacher && it != room && it != weekPeriodRaw }
            if (name.isNullOrBlank()) continue

            val periods = extractPeriods(weekPeriodRaw) ?: extractPeriods(plainLines.joinToString(" ")) ?: (defaultPeriods.first to defaultPeriods.last)
            val weeks =
                extractWeeks(weekPeriodRaw)
                    .ifEmpty { extractWeeks(plainLines.joinToString(" ")) }
            if (weeks.isEmpty()) {
                warnings += "未能解析周次：$name"
                skipped += name
                continue
            }
            out += ParsedCourseItem(name, defaultDow, periods.first, periods.second, teacher, room, weeks)
        }
        return out
    }

    private fun splitIntoCourseBlocks(rawHtml: String): List<List<String>> {
        // 用 `<br><br>` 或 `----` 切分同一单元格内的多门课
        val normalized =
            rawHtml
                .replace(Regex("""(?:<br\s*/?>\s*){2,}""", RegexOption.IGNORE_CASE), "\n---COURSE_SPLIT---\n")
        val lines = htmlToLines(normalized)
        if (lines.isEmpty()) return emptyList()

        val blocks = mutableListOf<MutableList<String>>()
        var current = mutableListOf<String>()
        for (line in lines) {
            if (line == "---COURSE_SPLIT---" || DIVIDER_LINE_RE.matches(line)) {
                if (current.isNotEmpty()) {
                    blocks += current
                    current = mutableListOf()
                }
            } else {
                current += line
            }
        }
        if (current.isNotEmpty()) blocks += current
        return blocks
    }

    private fun parseGenericBlock(
        lines: List<String>,
        defaultDow: Int,
        defaultPeriods: IntRange,
        warnings: MutableList<String>,
        skipped: MutableList<String>,
    ): ParsedCourseItem? {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() && !isNoiseLine(it) }
        if (cleaned.isEmpty()) return null
        // 仅含单个短词（如"上午"/"下午"/"午休"）且无周次信息时直接忽略
        val joined = cleaned.joinToString(" ")
        val weeks = extractWeeks(joined)
        if (weeks.isEmpty()) {
            if (cleaned.size >= 2) {
                warnings += "未能解析周次：${cleaned.first()}"
                skipped += cleaned.first()
            }
            return null
        }

        val name = cleanCourseName(cleaned.first())
        if (name.isEmpty()) return null

        var dow = defaultDow
        var periods: Pair<Int, Int> = defaultPeriods.first to defaultPeriods.last
        var teacher = ""
        var room = ""
        val remaining = mutableListOf<String>()

        for (line in cleaned.drop(1)) {
            DAY_HEADER_RE.find(line)?.let { m ->
                DAY_CHAR_MAP[m.groupValues[1]]?.let { dow = it }
            }
            extractPeriods(line)?.let { periods = it }

            when {
                line.startsWith("教师：") || line.startsWith("教师:") || line.startsWith("老师：") || line.startsWith("老师:") -> {
                    teacher = line.substringAfter('：').substringAfter(':').trim()
                }

                line.startsWith("教室：") || line.startsWith("教室:") || line.startsWith("地点：") || line.startsWith("地点:") || line.startsWith("上课地点：") || line.startsWith("上课地点:") -> {
                    room = line.substringAfter('：').substringAfter(':').trim()
                }

                line.startsWith("周次：") || line.startsWith("周次:") || line.startsWith("节次：") || line.startsWith("节次:") -> {
                    // 已在上面提取周次/节次
                }

                HAS_WEEK_TOKEN_RE.containsMatchIn(line) || line.contains("{第") || PERIOD_RANGE_RE.containsMatchIn(line) -> {
                    // 时间/周次行；如果同行还附带教室/教师则剥离后保留
                }

                else -> {
                    remaining += line
                }
            }
        }

        // 旧正方常规顺序：第 1 行课程名，第 2 行时间周次，第 3 行教师，第 4 行教室
        if (teacher.isEmpty() && room.isEmpty() && remaining.size >= 2) {
            val firstLooksRoom = ROOM_HINT_RE.containsMatchIn(remaining[0]) && !ROOM_HINT_RE.containsMatchIn(remaining[1])
            if (firstLooksRoom) {
                room = remaining[0]
                teacher = remaining[1]
            } else {
                teacher = remaining[0]
                room = remaining[1]
            }
        } else if (remaining.size == 1) {
            val only = remaining[0]
            if (room.isEmpty() && ROOM_HINT_RE.containsMatchIn(only)) {
                room = only
            } else if (teacher.isEmpty()) {
                teacher = only
            } else if (room.isEmpty()) {
                room = only
            }
        }

        return ParsedCourseItem(
            name = name,
            dayOfWeek = dow,
            startPeriod = periods.first,
            endPeriod = periods.second,
            teacher = teacher,
            room = room,
            weeks = weeks,
        )
    }

    private fun parseListTable(
        matrix: List<List<GridCell?>>,
        warnings: MutableList<String>,
        skipped: MutableList<String>,
    ): List<ParsedCourseItem> {
        var headerRowIdx = -1
        var nameCol: Int? = null
        var dayCol: Int? = null
        var periodCol: Int? = null
        var countCol: Int? = null
        var weeksCol: Int? = null
        var teacherCol: Int? = null
        var roomCol: Int? = null
        var buildingCol: Int? = null

        for (r in 0 until minOf(matrix.size, 4)) {
            var nC: Int? = null
            var dC: Int? = null
            var pC: Int? = null
            var cC: Int? = null
            var wC: Int? = null
            var tC: Int? = null
            var rC: Int? = null
            var bC: Int? = null

            matrix[r].forEachIndexed { c, cell ->
                if (cell == null || !cell.isOrigin) return@forEachIndexed
                val h = htmlToPlainText(cell.rawHtml).replace(Regex("\\s+"), "")
                when {
                    nC == null && (h.contains("课程名") || h == "课程") -> nC = c
                    dC == null && (h == "星期" || h == "周几" || h == "星期几") -> dC = c
                    pC == null && (h == "节次" || h == "开始节次" || h == "起始节") -> pC = c
                    cC == null && (h == "节数" || h == "持续节数") -> cC = c
                    wC == null && (h.contains("周次") || h.contains("周数")) -> wC = c
                    tC == null && (h.contains("教师") || h.contains("老师")) -> tC = c
                    bC == null && h.contains("教学楼") -> bC = c
                    rC == null && (h.contains("教室") || h.contains("地点")) -> rC = c
                }
            }
            if (nC != null && dC != null && pC != null && wC != null) {
                headerRowIdx = r
                nameCol = nC
                dayCol = dC
                periodCol = pC
                countCol = cC
                weeksCol = wC
                teacherCol = tC
                roomCol = rC
                buildingCol = bC
                break
            }
        }
        if (headerRowIdx < 0 || nameCol == null || dayCol == null || periodCol == null || weeksCol == null) {
            return emptyList()
        }

        val out = mutableListOf<ParsedCourseItem>()
        for (r in (headerRowIdx + 1) until matrix.size) {
            val row = matrix[r]
            val name = row.getOrNull(nameCol)?.let { htmlToPlainText(it.rawHtml).trim() }.orEmpty()
            if (name.isEmpty()) continue
            val dayRaw = row.getOrNull(dayCol)?.let { htmlToPlainText(it.rawHtml).trim() }.orEmpty()
            val dow = CourseCsvImporter.parseDayOfWeek(dayRaw)
            if (dow == null) {
                warnings += "未能解析星期：$name"
                skipped += name
                continue
            }
            val periodRaw = row.getOrNull(periodCol)?.let { htmlToPlainText(it.rawHtml).trim() }.orEmpty()
            val countRaw = countCol?.let { row.getOrNull(it)?.let { c -> htmlToPlainText(c.rawHtml).trim() } }.orEmpty()
            val periods = parseListPeriods(periodRaw, countRaw)
            if (periods == null) {
                warnings += "未能解析节次：$name"
                skipped += name
                continue
            }
            val weeksRaw = row.getOrNull(weeksCol)?.let { htmlToPlainText(it.rawHtml).trim() }.orEmpty()
            val weeks = extractWeeks(weeksRaw).ifEmpty { CourseCsvImporter.parseWeeks(weeksRaw) }
            if (weeks.isEmpty()) {
                warnings += "未能解析周次：$name"
                skipped += name
                continue
            }
            val teacher = teacherCol?.let { row.getOrNull(it)?.let { c -> htmlToPlainText(c.rawHtml).trim() } }.orEmpty()
            val building = buildingCol?.let { row.getOrNull(it)?.let { c -> htmlToPlainText(c.rawHtml).trim() } }.orEmpty()
            val roomOnly = roomCol?.let { row.getOrNull(it)?.let { c -> htmlToPlainText(c.rawHtml).trim() } }.orEmpty()
            val room =
                when {
                    building.isNotEmpty() && roomOnly.isNotEmpty() && !roomOnly.startsWith(building) -> "$building $roomOnly"
                    roomOnly.isNotEmpty() -> roomOnly
                    else -> building
                }
            out += ParsedCourseItem(cleanCourseName(name), dow, periods.first, periods.second, teacher, room, weeks)
        }
        return out
    }

    private fun parseListPeriods(
        periodRaw: String,
        countRaw: String,
    ): Pair<Int, Int>? {
        extractPeriods(periodRaw)?.let { return it }
        val start =
            Regex("(\\d{1,2})")
                .find(periodRaw)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull() ?: return null
        if (start !in 1..20) return null
        val count =
            Regex("(\\d{1,2})")
                .find(countRaw)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull() ?: 1
        val end = (start + count - 1).coerceIn(start, 20)
        return start to end
    }

    private fun extractPeriods(text: String): Pair<Int, Int>? {
        PERIOD_RANGE_RE.find(text)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull()
            if (a != null && b != null && a in 1..20 && b in a..20) return a to b
        }
        BRACKET_PERIOD_RE.find(text)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull() ?: a
            if (a != null && b != null && a in 1..20 && b in a..20) return a to b
        }
        return null
    }

    private fun extractWeeks(text: String): Set<Int> {
        val out = sortedSetOf<Int>()
        // 优先匹配花括号 `{第1-16周|单周}`
        Regex("""\{([^}]*周[^}]*)\}""").findAll(text).forEach { m ->
            out += CourseCsvImporter.parseWeeks(m.groupValues[1].replace("|", ""))
        }
        if (out.isNotEmpty()) return out

        // 匹配 `1-16(周)` / `1-16周(双)` / `1-8,10-16周` / `第1-16周`
        val strippedPeriods =
            text
                .replace(BRACKET_PERIOD_RE, " ")
                .replace(PERIOD_RANGE_RE, " ")
                .replace(PERIOD_SINGLE_RE, " ")

        if (HAS_WEEK_TOKEN_RE.containsMatchIn(strippedPeriods) || strippedPeriods.contains("周")) {
            val cleaned =
                strippedPeriods
                    .replace(DAY_HEADER_RE, " ")
                    .replace(Regex("""\(\s*周\s*\)"""), "周")
            for (m in WEEK_EXPR_RE.findAll(cleaned)) {
                val candidate = m.value.trim()
                if (candidate.contains("周") || candidate.contains("单") || candidate.contains("双")) {
                    out += CourseCsvImporter.parseWeeks(candidate)
                }
            }
        }
        return out
    }

    private fun cleanCourseName(raw: String): String =
        raw
            .replace(Regex("""^[★☆●•·\s]+"""), "")
            .trim()

    private fun isNoiseLine(line: String): Boolean {
        val t = line.trim()
        return t.isEmpty() || t == "&nbsp;" || t == "\u00A0" || DIVIDER_LINE_RE.matches(t)
    }

    private fun htmlToLines(html: String): List<String> {
        val withBreaks = html.replace(BLOCK_BREAK_RE, "\n")
        val noTags = withBreaks.replace(TAG_RE, "")
        val decoded = decodeEntities(noTags)
        return decoded
            .split('\n')
            .map { it.replace('\u00A0', ' ').trim() }
            .filter { it.isNotEmpty() }
    }

    private fun htmlToPlainText(html: String): String = htmlToLines(html).joinToString("\n")

    internal fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        var out =
            text
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
        out =
            NUM_ENTITY_RE.replace(out) { m ->
                val code = m.groupValues[1].toIntOrNull()
                if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
            }
        out =
            HEX_ENTITY_RE.replace(out) { m ->
                val code = m.groupValues[1].toIntOrNull(16)
                if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
            }
        return out
    }

    private fun buildTimetableImport(
        items: List<ParsedCourseItem>,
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
        for (item in items) {
            val key = Key(item.name, item.room, item.teacher, item.dayOfWeek, item.startPeriod, item.endPeriod)
            byKey.getOrPut(key) { sortedSetOf() } += item.weeks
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
}
