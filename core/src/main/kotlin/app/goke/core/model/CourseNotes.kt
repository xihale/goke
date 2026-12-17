package app.goke.core.model

import app.goke.core.time.WeekSets
import app.goke.core.util.HtmlEntities

/**
 * 课程备注解析与整理：把教务按周导入的「第X周：授课内容」与用户手动备注分离，
 * 便于课程详情卡片优先呈现当周详情，同时保留全部备注查看与快速补充能力。
 */
object CourseNotes {
    private val WEEK_LINE_RE = Regex("""^第([\d,\-]+)周：(.*)$""")
    private const val MAX_WEEKS = 30

    data class Parsed(
        val currentWeekNotes: List<String>,
        val generalNotes: List<String>,
        val otherWeekLines: List<String>,
    ) {
        val focusedNotes: List<String>
            get() = (currentWeekNotes + generalNotes).distinct()

        val hasOtherWeeks: Boolean
            get() = otherWeekLines.isNotEmpty()
    }

    fun parse(
        note: String,
        week: Int?,
        maxWeeks: Int = MAX_WEEKS,
    ): Parsed {
        if (note.isBlank()) return Parsed(emptyList(), emptyList(), emptyList())
        val currentWeek = mutableListOf<String>()
        val general = mutableListOf<String>()
        val otherWeeks = mutableListOf<String>()
        for (raw in note.lines()) {
            val line = HtmlEntities.decode(raw).trim()
            if (line.isEmpty()) continue
            val m = WEEK_LINE_RE.matchEntire(line)
            if (m == null) {
                general += line
                continue
            }
            val ws = WeekSets.parse(m.groupValues[1], maxWeeks)
            val text = m.groupValues[2].trim()
            if (week != null && week in ws) {
                if (text.isNotEmpty()) currentWeek += text
            } else {
                otherWeeks += line
            }
        }
        return Parsed(
            currentWeekNotes = currentWeek.distinct(),
            generalNotes = general.distinct(),
            otherWeekLines = otherWeeks.distinct(),
        )
    }

    fun summaryForWeek(
        note: String,
        week: Int?,
        maxWeeks: Int = MAX_WEEKS,
    ): String = parse(note, week, maxWeeks).focusedNotes.joinToString("\n")

    fun isWeekLine(line: String): Boolean = WEEK_LINE_RE.matches(line.trim())

    fun isCurrentWeekLine(
        line: String,
        week: Int?,
        maxWeeks: Int = MAX_WEEKS,
    ): Boolean {
        if (week == null) return false
        val m = WEEK_LINE_RE.matchEntire(line.trim()) ?: return false
        val ws = WeekSets.parse(m.groupValues[1], maxWeeks)
        return week in ws && m.groupValues[2].trim().isNotEmpty()
    }

    fun stripWeekPrefix(line: String): String {
        val trimmed = line.trim()
        val m = WEEK_LINE_RE.matchEntire(trimmed) ?: return trimmed
        return m.groupValues[2].trim()
    }

    fun appendUserNote(
        existingNote: String,
        addition: String,
    ): String {
        val clean = addition.trim()
        if (clean.isEmpty()) return existingNote
        val cur = existingNote.trim()
        if (cur.isEmpty()) return clean
        val existingLines = cur.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (clean in existingLines) return existingNote
        return "$cur\n$clean"
    }

    /**
     * 将课程备注按周次集合拆分为两部分（`keptWeeks` 保留部分与 `splitWeeks` 切出部分）。
     * 通用备注（无 `第X周：` 前缀）两边都保留；按周备注按周次归属拆分。
     */
    fun splitForWeeks(
        note: String,
        keptWeeks: Set<Int>,
        splitWeeks: Set<Int>,
        maxWeeks: Int = MAX_WEEKS,
    ): Pair<String, String> {
        if (note.isBlank()) return "" to ""
        val keptLines = mutableListOf<String>()
        val splitLines = mutableListOf<String>()
        for (raw in note.lines()) {
            val line = HtmlEntities.decode(raw).trim()
            if (line.isEmpty()) continue
            val m = WEEK_LINE_RE.matchEntire(line)
            if (m == null) {
                if (line !in keptLines) keptLines += line
                if (line !in splitLines) splitLines += line
                continue
            }
            val ws = WeekSets.parse(m.groupValues[1], maxWeeks)
            val text = m.groupValues[2].trim()
            if (text.isEmpty()) continue
            val inKept = ws.intersect(keptWeeks)
            val inSplit = ws.intersect(splitWeeks)
            if (inKept.isNotEmpty()) {
                val formatted = if (keptWeeks.size == 1 && inKept == keptWeeks) text else "第${WeekSets.format(inKept)}周：$text"
                if (formatted !in keptLines) keptLines += formatted
            }
            if (inSplit.isNotEmpty()) {
                val formatted = if (splitWeeks.size == 1 && inSplit == splitWeeks) text else "第${WeekSets.format(inSplit)}周：$text"
                if (formatted !in splitLines) splitLines += formatted
            }
        }
        return keptLines.joinToString("\n") to splitLines.joinToString("\n")
    }

    /**
     * 将多条待合并课程的备注无损合并为一条备注。
     * 若全部备注相同直接去重；否则合并按周备注与通用备注，覆盖全部合并周次的条目自动省略周次前缀。
     */
    fun mergeNotes(
        segments: List<Pair<Set<Int>, String>>,
        maxWeeks: Int = MAX_WEEKS,
    ): String {
        val nonEmpty = segments.map { it.first to it.second.trim() }.filter { it.first.isNotEmpty() }
        if (nonEmpty.isEmpty()) return ""
        val distinctNotes = nonEmpty.map { it.second }.distinct()
        if (distinctNotes.size == 1) return distinctNotes.single()

        val allWeeks = nonEmpty.flatMap { it.first }.toSet()
        val byText = LinkedHashMap<String, LinkedHashSet<Int>>()
        for ((weeks, note) in nonEmpty) {
            if (note.isEmpty()) continue
            for (raw in note.lines()) {
                val line = HtmlEntities.decode(raw).trim()
                if (line.isEmpty()) continue
                val m = WEEK_LINE_RE.matchEntire(line)
                if (m == null) {
                    byText.getOrPut(line) { linkedSetOf() } += weeks
                } else {
                    val ws = WeekSets.parse(m.groupValues[1], maxWeeks).intersect(weeks)
                    val text = m.groupValues[2].trim()
                    if (text.isNotEmpty() && ws.isNotEmpty()) {
                        byText.getOrPut(text) { linkedSetOf() } += ws
                    }
                }
            }
        }
        if (byText.isEmpty()) return ""
        return byText.entries.joinToString("\n") { (text, ws) ->
            if (ws == allWeeks) text else "第${WeekSets.format(ws)}周：$text"
        }
    }
}
