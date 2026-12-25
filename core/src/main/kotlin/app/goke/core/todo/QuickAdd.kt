package app.goke.core.todo

import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Reminders
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class QuickAddConfig(
    /** 触发普通/持续提醒的关键词（去空白；为空表示禁用关键词简写）。默认「提醒」。 */
    val remindKeyword: String = DEFAULT_REMIND_KEYWORD,
    /** 命中普通「提醒」时的默认提前分钟列表（自动去重排序，空则回退到 [DEFAULT_REMIND_MINUTES]）。 */
    val remindMinutesList: List<Int> = DEFAULT_REMIND_MINUTES,
    /** 命中「提醒!」/「提醒！」/「重要提醒」/「持续提醒」时的提前分钟列表（空则沿用 [effectiveRemindMinutes]）。 */
    val persistentRemindMinutesList: List<Int> = DEFAULT_REMIND_MINUTES,
    /** 「提醒!」/「提醒！」/「重要提醒」/「持续提醒」是否开启持续提醒（一直响，直到完成或关掉）。 */
    val bangPersistent: Boolean = true,
) {
    val normalizedKeyword: String get() = remindKeyword.trim()
    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(null, remindMinutesList).ifEmpty { DEFAULT_REMIND_MINUTES }
    val effectivePersistentRemindMinutes: List<Int>
        get() = Reminders.normalize(null, persistentRemindMinutesList).ifEmpty { effectiveRemindMinutes }

    companion object {
        const val DEFAULT_REMIND_KEYWORD = "提醒"

        /** 15 分钟前 + 准时（经 Reminders.normalize 升序归一化为 [0, 15]）。 */
        val DEFAULT_REMIND_MINUTES: List<Int> = listOf(0, 15)
        val DEFAULT = QuickAddConfig()
    }
}

data class QuickAddResult(
    val title: String,
    val due: LocalDateTime?,
    val dueHasTime: Boolean,
    val priority: Int,
    val listName: String?,
    val tags: List<String>,
    /** 「/课程名」= 下节该课前截止（调用方按名字匹配课程）。 */
    val courseName: String? = null,
    /** 被识别并从标题里剔除的原文片段（供输入框高亮、点标签回写）。 */
    val tokens: List<QuickToken> = emptyList(),
    /** 由快速输入解析出的提前提醒分钟列表（已归一化升序）；空表示未写提醒语法。 */
    val remindMinutesList: List<Int> = emptyList(),
    /** 是否开启持续提醒（需配合非空 [remindMinutesList] 生效）。 */
    val remindPersistent: Boolean = false,
    /** 由快速输入解析出的重复规则；null 表示非重复任务。 */
    val repeat: Recurrence? = null,
    /** 由快速输入时间段解析出的日历时间块开始时间；单时刻或无时间输入时为 null。 */
    val blockStart: LocalDateTime? = null,
    /** 由快速输入时间段解析出的日历时间块持续分钟数（正整数）；单时刻或无时间输入时为 null。 */
    val blockMinutes: Int? = null,
)

enum class QuickTokenKind { DATE, TIME, PRIORITY, LIST, TAG, COURSE, REMIND, REPEAT }

/** 输入里被识别的一段原文。 */
data class QuickToken(
    val text: String,
    val kind: QuickTokenKind,
)

/** 一行快速输入：识别日期 / 时间 / 清单（#）/ 标签（@）/ 优先级（!高 !中 !低）/ 提醒。 */
object QuickAdd {
    private val CN = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)

    private const val REMIND_LB = "(^|[\\s,，。.;；:：、(\\[【（])"
    private const val REMIND_BANG = "([!！](?!(?:高|中|低|[123])(?![0-9])))?"
    private const val REMIND_RB = "(?=$|[\\s,，。.;；:：、)\\]】）#@/]|[!！](?:高|中|低|[123])(?![0-9]))"
    private const val DUR_NUM = "(\\d{1,4}|[一二两三四五六七八九十]{1,3})"
    private const val DUR_UNIT = "(分钟|分|小时|时|天|min|m|h|d)"
    private const val PERIOD = "(清晨|早晨|早间|早上|上午|中午|午间|午后|下午|傍晚|晚间|晚上|夜间|夜里|半夜|深夜|凌晨)"
    private const val HOUR_PART = "(\\d{1,2}|[一二两三四五六七八九十]{1,3})"
    private const val CN_MIN = "(?:[零〇][一二三四五六七八九]|[一二三四五]?十[一二三四五六七八九]?|[一二三四五六七八九](?=分))"
    private const val MIN_PART = "(半|一刻|两刻|二刻|三刻|\\d{1,2}(?![A-Za-z])|$CN_MIN)"

    private val PM_PERIODS = setOf("下午", "午后", "傍晚", "晚上", "晚间", "夜间", "夜里")
    private val NIGHT_TWELVE_PERIODS = setOf("晚上", "夜间", "夜里")
    private val EARLY_MORNING_PERIODS = setOf("凌晨", "半夜", "深夜")
    private val LATE_NIGHT_PERIODS = setOf("半夜", "深夜")
    private val NOON_PERIODS = setOf("中午", "午间")
    private val WORKDAY_SET = setOf(1, 2, 3, 4, 5)
    private val EN_WEEKDAYS =
        mapOf(
            "monday" to 1,
            "mon" to 1,
            "tuesday" to 2,
            "tue" to 2,
            "tues" to 2,
            "wednesday" to 3,
            "wed" to 3,
            "thursday" to 4,
            "thu" to 4,
            "thur" to 4,
            "thurs" to 4,
            "friday" to 5,
            "fri" to 5,
            "saturday" to 6,
            "sat" to 6,
            "sunday" to 7,
            "sun" to 7,
        )
    private const val EN_REPEAT_LB = "(?<![A-Za-z0-9_])"
    private const val EN_REPEAT_RB = "(?![A-Za-z0-9_])"

    private class RemindRegexSet(
        keyword: String,
    ) {
        private val kwPattern = "(?:重要提醒|持续提醒|${Regex.escape(keyword)})"
        val prefix: Regex =
            Regex(
                "${REMIND_LB}(提前\\s*(?:(半)\\s*(?:小时|时)|${DUR_NUM}\\s*${DUR_UNIT})\\s*$kwPattern${REMIND_BANG})${REMIND_RB}",
                RegexOption.IGNORE_CASE,
            )
        val suffix: Regex =
            Regex(
                "${REMIND_LB}($kwPattern\\s*(?:(半)\\s*(?:小时|时)|${DUR_NUM}\\s*${DUR_UNIT})${REMIND_BANG})${REMIND_RB}",
                RegexOption.IGNORE_CASE,
            )
        val standalone: Regex = Regex("${REMIND_LB}($kwPattern${REMIND_BANG})${REMIND_RB}")
    }

    private val DEFAULT_REMIND_REGEXES = RemindRegexSet(QuickAddConfig.DEFAULT_REMIND_KEYWORD)

    @Volatile
    private var cachedCustomRemindRegexes: Pair<String, RemindRegexSet>? = null

    private fun remindRegexesFor(normalizedKeyword: String): RemindRegexSet {
        if (normalizedKeyword == QuickAddConfig.DEFAULT_REMIND_KEYWORD) {
            return DEFAULT_REMIND_REGEXES
        }
        val cached = cachedCustomRemindRegexes
        if (cached != null && cached.first == normalizedKeyword) {
            return cached.second
        }
        return RemindRegexSet(normalizedKeyword).also {
            cachedCustomRemindRegexes = normalizedKeyword to it
        }
    }

    private fun isPersistentAlias(tokenText: String): Boolean = tokenText.contains("重要提醒") || tokenText.contains("持续提醒")

    // Metadata regexes
    private val PRIORITY_REGEX = Regex("(?<![!！])[!！](高|中|低|[123])(?![0-9])")
    private val LIST_REGEX = Regex("#([^\\s#@!！，,。.？?]+)[，,。.？?]*")
    private val TAG_REGEX = Regex("@([^\\s#@!！，,。.？?]+)[，,。.？?]*")
    private val COURSE_REGEX = Regex("(?:^|\\s)/([^\\s#@!！/，,。.？?]+)")

    // Recurrence regexes
    private val MONTHLY_REPEAT_REGEX = Regex("每月(\\d{1,2})[号日]")
    private val WEEKLY_REPEAT_REGEX = Regex("每(?:周|星期|礼拜)([一二三四五六日天1-7])")
    private val WORKDAY_REPEAT_REGEX = Regex("${REMIND_LB}((?:每个?|每)?工作日)${REMIND_RB}")
    private val DAILY_REPEAT_REGEX = Regex("(每天|每日)")
    private val EN_WEEKLY_REPEAT_REGEX =
        Regex(
            "${EN_REPEAT_LB}every\\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)${EN_REPEAT_RB}",
            RegexOption.IGNORE_CASE,
        )
    private val EN_WORKDAY_REPEAT_REGEX = Regex("${EN_REPEAT_LB}every\\s+weekday${EN_REPEAT_RB}", RegexOption.IGNORE_CASE)
    private val EN_DAILY_REPEAT_REGEX = Regex("${EN_REPEAT_LB}every\\s+day${EN_REPEAT_RB}", RegexOption.IGNORE_CASE)

    // Date regexes
    private val WEEKEND_DATE_REGEX = Regex("(下下|下|这|本)?周末")
    private val WEEKDAY_DATE_REGEX = Regex("(下下|下|这|本)?(周|星期|礼拜)([一二三四五六日天1-7])")
    private val RELATIVE_DATE_REGEX = Regex("(大后天|后天|明天|明早|明晚|今天|今晚|今早|今日|明日)")
    private val NEXT_WEEK_DATE_REGEX = Regex("(下下|下)周(?!\\s*[一二三四五六日天])")
    private val DAYS_LATER_DATE_REGEX = Regex("(\\d{1,3}|[一二两三四五六七八九十]{1,3})天后")
    private val MONTH_END_DATE_REGEX = Regex("(这|本)?月底")
    private val CN_MONTH_DAY_REGEX = Regex("(\\d{1,2})月(\\d{1,2})[日号]?")
    private val ISO_DATE_REGEX = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
    private val SLASH_OR_DASH_DATE_REGEX = Regex("(?<![0-9:：])(\\d{1,2})[/-](\\d{1,2})(?![0-9:：])")
    private val DAY_OF_MONTH_REGEX = Regex("(\\d{1,2})\\s*号")

    // Time regexes
    private val SUB_TIME_REGEX =
        Regex("$PERIOD?\\s*差\\s*(一刻|半|\\d{1,2}|[零〇一二两三四五六七八九十]{1,3})\\s*(?:分钟|分)?\\s*(?:到)?\\s*$PERIOD?\\s*(\\d{1,2}|[一二两三四五六七八九十]{1,3})\\s*(?:点钟?|时)")
    private val STD_TIME_REGEX =
        Regex("$PERIOD?\\s*$HOUR_PART\\s*(?:(?:点|时)\\s*(?:过\\s*)?(?:$MIN_PART\\s*(?:分钟|分)?|整|钟)?|(?:[:：])\\s*(\\d{1,2}(?![A-Za-z]))\\s*(?:分钟|分)?)")
    private val TIME_RANGE_SEP_REGEX = Regex("\\s*[-–~～至到]\\s*")

    // Whitespace & multi-line list marker regexes
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val DASH_LINE_REGEX = Regex("^\\s*[-*]\\s+")
    private val LIST_MARKER_PREFIX_REGEX = Regex("^([-*•·]|\\d{1,2}[.、)）])\\s*")

    private fun synthesizeAnchorDate(
        repeat: Recurrence,
        startDay: LocalDate,
    ): LocalDate =
        when (repeat.freq) {
            Freq.DAILY -> {
                startDay
            }

            Freq.WEEKLY -> {
                if (repeat.byDays.isEmpty()) {
                    startDay
                } else {
                    (0L..6L)
                        .asSequence()
                        .map { startDay.plusDays(it) }
                        .firstOrNull { it.dayOfWeek.value in repeat.byDays }
                        ?: startDay
                }
            }

            Freq.MONTHLY -> {
                val targets = repeat.byDays.filter { it in 1..31 }.sorted()
                if (targets.isEmpty()) {
                    startDay
                } else {
                    val baseFirst = startDay.withDayOfMonth(1)
                    var found: LocalDate? = null
                    for (monthOffset in 0L..12L) {
                        val ym = baseFirst.plusMonths(monthOffset)
                        val maxDay = ym.lengthOfMonth()
                        val cand =
                            targets
                                .asSequence()
                                .filter { it <= maxDay }
                                .map { ym.withDayOfMonth(it) }
                                .firstOrNull { !it.isBefore(startDay) }
                        if (cand != null) {
                            found = cand
                            break
                        }
                    }
                    found ?: startDay
                }
            }

            Freq.YEARLY -> {
                startDay
            }
        }

    fun cnNumber(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        if (s.isEmpty()) return null
        val cleaned = s.trimStart('零', '〇')
        if (cleaned.isEmpty()) return 0
        if (cleaned == "十") return 10
        if (cleaned.startsWith("十")) {
            val b = cleaned.getOrNull(1) ?: return 10
            return if (cleaned.length == 2) 10 + (CN[b] ?: return null) else null
        }
        val ten = cleaned.indexOf('十')
        if (ten > 0) {
            val a = CN[cleaned[0]] ?: return null
            val b =
                when {
                    ten + 1 == cleaned.length -> 0
                    ten + 2 == cleaned.length -> CN[cleaned[ten + 1]] ?: return null
                    else -> return null
                }
            return a * 10 + b
        }
        return if (cleaned.length == 1) CN[cleaned[0]] else null
    }

    private fun parseDurationMinutes(
        numStr: String,
        unit: String,
    ): Int? {
        val n = cnNumber(numStr) ?: return null
        val mins =
            when (unit.lowercase()) {
                "分钟", "分", "min", "m" -> n
                "小时", "时", "h" -> n * 60
                "天", "d" -> n * 1440
                else -> return null
            }
        return mins.takeIf { it in 0..10080 }
    }

    private fun adjustHour(
        period: String,
        rawHour: Int,
        impliedPm: Boolean,
    ): Int? {
        if (rawHour !in 0..24) return null
        var h = rawHour
        when {
            period in PM_PERIODS -> {
                if (period in NIGHT_TWELVE_PERIODS && h == 12) {
                    h = 0
                } else if (h in 1..11) {
                    h += 12
                }
            }

            period in EARLY_MORNING_PERIODS -> {
                if (h == 12) {
                    h = 0
                } else if (period in LATE_NIGHT_PERIODS && h in 10..11) {
                    h += 12
                }
            }

            period in NOON_PERIODS -> {
                if (h in 1..10) h += 12
            }

            period.isEmpty() && impliedPm && h in 1..11 -> {
                h += 12
            }
        }
        if (h == 24) h = 0
        return h.takeIf { it in 0..23 }
    }

    private fun parseStdTime(
        period: String,
        hourStr: String,
        min1: String,
        min2: String,
        impliedPm: Boolean,
    ): LocalTime? {
        val hour = cnNumber(hourStr)?.let { adjustHour(period, it, impliedPm) } ?: return null
        val minStr = min1.ifEmpty { min2 }
        val mm =
            when (minStr) {
                "半", "两刻", "二刻" -> 30
                "一刻" -> 15
                "三刻" -> 45
                "" -> 0
                else -> cnNumber(minStr)?.takeIf { it in 0..59 }
            } ?: return null
        return LocalTime.of(hour, mm)
    }

    fun parse(
        input: String,
        now: LocalDateTime,
        config: QuickAddConfig = QuickAddConfig.DEFAULT,
        ignoredTokens: Set<QuickToken> = emptySet(),
    ): QuickAddResult {
        var text = input.trim()
        var priority = 0
        var listName: String? = null
        val tags = mutableListOf<String>()
        val tokens = mutableListOf<QuickToken>()
        var courseName: String? = null
        val remindOffsets = mutableListOf<Int>()
        var remindPersistent = false

        fun eat(
            src: String,
            value: String,
            kind: QuickTokenKind,
        ): String {
            tokens += QuickToken(value.trim(), kind)
            return src.replace(value, " ")
        }

        fun eatRange(
            src: String,
            range: IntRange,
            kind: QuickTokenKind,
        ): String {
            tokens += QuickToken(src.substring(range).trim(), kind)
            return src.replaceRange(range, " ")
        }

        val kw = config.normalizedKeyword
        if (kw.isNotEmpty()) {
            val remindRegexes = remindRegexesFor(kw)

            fun consumeOffsetPattern(regex: Regex) {
                var from = 0
                while (from <= text.length) {
                    val m = regex.find(text, from) ?: break
                    val mins =
                        if (m.groupValues[3] == "半") {
                            30
                        } else {
                            parseDurationMinutes(m.groupValues[4], m.groupValues[5])
                        }
                    val tokenRange = m.groups[2]!!.range
                    if (mins == null) {
                        from = tokenRange.last + 1
                        continue
                    }
                    remindOffsets += mins
                    val hasBang = m.groupValues[6].isNotEmpty() || isPersistentAlias(m.groupValues[2])
                    if (hasBang && config.bangPersistent) {
                        remindPersistent = true
                    }
                    text = eatRange(text, tokenRange, QuickTokenKind.REMIND)
                    from = 0
                }
            }

            consumeOffsetPattern(remindRegexes.prefix)
            consumeOffsetPattern(remindRegexes.suffix)

            while (true) {
                val m = remindRegexes.standalone.find(text) ?: break
                val hasBang = m.groupValues[3].isNotEmpty() || isPersistentAlias(m.groupValues[2])
                if (hasBang) {
                    remindOffsets += config.effectivePersistentRemindMinutes
                    if (config.bangPersistent) remindPersistent = true
                } else {
                    remindOffsets += config.effectiveRemindMinutes
                }
                text = eatRange(text, m.groups[2]!!.range, QuickTokenKind.REMIND)
            }
        }

        PRIORITY_REGEX.find(text)?.let {
            priority =
                when (it.groupValues[1]) {
                    "高", "3" -> 3
                    "中", "2" -> 2
                    else -> 1
                }
            text = eatRange(text, it.range, QuickTokenKind.PRIORITY)
        }
        LIST_REGEX.find(text)?.let {
            listName = it.groupValues[1]
            text = eat(text, it.value, QuickTokenKind.LIST)
        }
        TAG_REGEX.findAll(text).toList().forEach {
            tags += it.groupValues[1]
            text = eat(text, it.value, QuickTokenKind.TAG)
        }

        // 「/概率论」：必须在开头或空白之后，避免吃掉 10/26 这类日期
        COURSE_REGEX.find(text)?.let {
            courseName = it.groupValues[1]
            text = eat(text, it.value, QuickTokenKind.COURSE)
        }

        var date: LocalDate? = null
        var time: LocalTime? = null
        var repeat: Recurrence? = null
        var impliedPm = false
        val today = now.toLocalDate()
        var scan = text

        fun blankOf(range: IntRange): String = " ".repeat(range.last - range.first + 1)

        fun consumeToken(
            range: IntRange,
            kind: QuickTokenKind,
        ): Boolean {
            val tok = QuickToken(scan.substring(range).trim(), kind)
            val blank = blankOf(range)
            scan = scan.replaceRange(range, blank)
            if (tok in ignoredTokens) return false
            tokens += tok
            text = text.replaceRange(range, blank)
            return true
        }

        fun findRepeatToken(
            regex: Regex,
            groupIndex: Int = 0,
            onMatch: (MatchResult) -> Unit,
        ) {
            if (repeat != null) return
            while (true) {
                val m = regex.find(scan) ?: break
                val targetRange = if (groupIndex == 0) m.range else (m.groups[groupIndex]?.range ?: m.range)
                if (consumeToken(targetRange, QuickTokenKind.REPEAT)) {
                    onMatch(m)
                    break
                }
            }
        }

        // 重复规则先于日期解析，避免「每周五」「每月15号」被日期正则吃掉子串
        run {
            var from = 0
            while (repeat == null) {
                val m = MONTHLY_REPEAT_REGEX.find(scan, from) ?: break
                val day = m.groupValues[1].toIntOrNull()
                if (day == null || day !in 1..31) {
                    from = m.range.last + 1
                    continue
                }
                if (consumeToken(m.range, QuickTokenKind.REPEAT)) {
                    repeat = Recurrence(freq = Freq.MONTHLY, byDays = setOf(day))
                    break
                }
                from = m.range.last + 1
            }
        }
        findRepeatToken(WEEKLY_REPEAT_REGEX) { m ->
            val dow =
                when (m.groupValues[1]) {
                    "一", "1" -> 1
                    "二", "2" -> 2
                    "三", "3" -> 3
                    "四", "4" -> 4
                    "五", "5" -> 5
                    "六", "6" -> 6
                    else -> 7
                }
            repeat = Recurrence(freq = Freq.WEEKLY, byDays = setOf(dow))
        }
        findRepeatToken(WORKDAY_REPEAT_REGEX, groupIndex = 2) {
            repeat = Recurrence(freq = Freq.WEEKLY, byDays = WORKDAY_SET)
        }
        findRepeatToken(DAILY_REPEAT_REGEX) {
            repeat = Recurrence(freq = Freq.DAILY)
        }
        findRepeatToken(EN_WEEKLY_REPEAT_REGEX) { m ->
            EN_WEEKDAYS[m.groupValues[1].lowercase()]?.let { dow ->
                repeat = Recurrence(freq = Freq.WEEKLY, byDays = setOf(dow))
            }
        }
        findRepeatToken(EN_WORKDAY_REPEAT_REGEX) {
            repeat = Recurrence(freq = Freq.WEEKLY, byDays = WORKDAY_SET)
        }
        findRepeatToken(EN_DAILY_REPEAT_REGEX) {
            repeat = Recurrence(freq = Freq.DAILY)
        }

        fun findDateToken(
            regex: Regex,
            onMatch: (MatchResult) -> Unit,
        ) {
            while (true) {
                val m = regex.find(scan) ?: break
                if (consumeToken(m.range, QuickTokenKind.DATE)) {
                    onMatch(m)
                    break
                }
            }
        }

        // 「周末」先于「周X」处理，否则星期正则会把「末」当作未知字
        findDateToken(WEEKEND_DATE_REGEX) { m ->
            var d = today.with(DayOfWeek.SATURDAY)
            if (d.isBefore(today)) d = d.plusWeeks(1)
            date =
                d.plusWeeks(
                    when (m.groupValues[1]) {
                        "下" -> 1L
                        "下下" -> 2L
                        else -> 0L
                    },
                )
        }
        findDateToken(WEEKDAY_DATE_REGEX) { m ->
            val dow =
                when (m.groupValues[3]) {
                    "一", "1" -> 1
                    "二", "2" -> 2
                    "三", "3" -> 3
                    "四", "4" -> 4
                    "五", "5" -> 5
                    "六", "6" -> 6
                    else -> 7
                }
            val weekOffset =
                when (m.groupValues[1]) {
                    "下" -> 1L
                    "下下" -> 2L
                    else -> 0L
                }
            var d = today.with(DayOfWeek.MONDAY).plusWeeks(weekOffset).plusDays((dow - 1).toLong())
            if (weekOffset == 0L && d.isBefore(today)) d = d.plusWeeks(1)
            date = d
        }
        findDateToken(RELATIVE_DATE_REGEX) { relative ->
            date =
                when (relative.value) {
                    "大后天" -> today.plusDays(3)
                    "后天" -> today.plusDays(2)
                    "明天", "明日", "明早", "明晚" -> today.plusDays(1)
                    else -> today
                }
            if (relative.value.endsWith("晚")) {
                time = LocalTime.of(20, 0)
                impliedPm = true
            }
            if (relative.value.endsWith("早")) time = LocalTime.of(8, 0)
        }
        // 单说「下周」= 下周一（「下周三」这类已在上一步被吃掉）
        findDateToken(NEXT_WEEK_DATE_REGEX) { m ->
            date = today.with(DayOfWeek.MONDAY).plusWeeks(if (m.groupValues[1] == "下下") 2L else 1L)
        }
        findDateToken(DAYS_LATER_DATE_REGEX) { m ->
            cnNumber(m.groupValues[1])?.let { date = today.plusDays(it.toLong()) }
        }
        findDateToken(MONTH_END_DATE_REGEX) {
            date = today.withDayOfMonth(today.lengthOfMonth())
        }
        findDateToken(CN_MONTH_DAY_REGEX) { m ->
            val mo = m.groupValues[1].toInt()
            val da = m.groupValues[2].toInt()
            runCatching {
                var d = LocalDate.of(today.year, mo, da)
                if (d.isBefore(today)) d = d.plusYears(1)
                date = d
            }
        }
        findDateToken(ISO_DATE_REGEX) { m ->
            runCatching { date = LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        }
        // M/D、M-D（放在 ISO 之后，否则 2026-10-24 会被切成 10-24）
        findDateToken(SLASH_OR_DASH_DATE_REGEX) { m ->
            runCatching {
                var d = LocalDate.of(today.year, m.groupValues[1].toInt(), m.groupValues[2].toInt())
                if (d.isBefore(today)) d = d.plusYears(1)
                date = d
            }
        }
        // 「N号」= 本月 N 日，已过则下个月（「27号」）
        run {
            var from = 0
            while (true) {
                val m = DAY_OF_MONTH_REGEX.find(scan, from) ?: break
                val d =
                    runCatching {
                        var dd = LocalDate.of(today.year, today.month, m.groupValues[1].toInt())
                        if (!dd.isAfter(today)) dd = dd.plusMonths(1)
                        dd
                    }.getOrNull()
                if (d == null) {
                    from = m.range.last + 1
                    continue
                }
                if (consumeToken(m.range, QuickTokenKind.DATE)) {
                    date = d
                    break
                }
                from = m.range.last + 1
            }
        }
        // 时间：先解析起止时间段，再解析「差X分Y点」，最后解析标准单时刻
        var parsedExplicitTime = false
        var parsedBlockMinutes: Int? = null
        run {
            var from = 0
            while (from < scan.length) {
                val startMatch = STD_TIME_REGEX.find(scan, from) ?: break
                val sepMatch = TIME_RANGE_SEP_REGEX.matchAt(scan, startMatch.range.last + 1)
                val endMatch = sepMatch?.let { STD_TIME_REGEX.matchAt(scan, it.range.last + 1) }
                if (endMatch != null) {
                    val startPeriod = startMatch.groupValues[1]
                    val startTime =
                        parseStdTime(
                            period = startPeriod,
                            hourStr = startMatch.groupValues[2],
                            min1 = startMatch.groupValues[3],
                            min2 = startMatch.groupValues[4],
                            impliedPm = impliedPm,
                        )
                    val endPeriod = endMatch.groupValues[1].ifEmpty { startPeriod }
                    val endTime =
                        parseStdTime(
                            period = endPeriod,
                            hourStr = endMatch.groupValues[2],
                            min1 = endMatch.groupValues[3],
                            min2 = endMatch.groupValues[4],
                            impliedPm = impliedPm,
                        )
                    if (startTime != null && endTime != null) {
                        val startTotal = startTime.hour * 60 + startTime.minute
                        val endTotal = endTime.hour * 60 + endTime.minute
                        val dur = endTotal - startTotal
                        if (dur > 0) {
                            val fullRange = startMatch.range.first..endMatch.range.last
                            if (consumeToken(fullRange, QuickTokenKind.TIME)) {
                                time = startTime
                                parsedBlockMinutes = dur
                                parsedExplicitTime = true
                                break
                            }
                            from = fullRange.last + 1
                            continue
                        }
                    }
                }
                from = startMatch.range.last + 1
            }
        }
        if (!parsedExplicitTime) {
            var from = 0
            while (true) {
                val m = SUB_TIME_REGEX.find(scan, from) ?: break
                val period = m.groupValues[1].ifEmpty { m.groupValues[3] }
                val subMin =
                    when (val g = m.groupValues[2]) {
                        "一刻" -> 15
                        "半" -> 30
                        else -> cnNumber(g)
                    }
                val targetHour = cnNumber(m.groupValues[4])?.let { adjustHour(period, it, impliedPm) }
                if (subMin != null && subMin in 1..59 && targetHour != null) {
                    if (consumeToken(m.range, QuickTokenKind.TIME)) {
                        time = LocalTime.of(targetHour, 0).minusMinutes(subMin.toLong())
                        parsedExplicitTime = true
                        break
                    }
                }
                from = m.range.last + 1
            }
        }
        if (!parsedExplicitTime) {
            var from = 0
            while (true) {
                val m = STD_TIME_REGEX.find(scan, from) ?: break
                val parsedTime =
                    parseStdTime(
                        period = m.groupValues[1],
                        hourStr = m.groupValues[2],
                        min1 = m.groupValues[3],
                        min2 = m.groupValues[4],
                        impliedPm = impliedPm,
                    )
                if (parsedTime != null) {
                    if (consumeToken(m.range, QuickTokenKind.TIME)) {
                        time = parsedTime
                        break
                    }
                }
                from = m.range.last + 1
            }
        }
        val hasTime = time != null
        var due: LocalDateTime? = null
        var blockStart: LocalDateTime? = null
        var blockMinutes: Int? = null
        val parsedRepeat = repeat
        if (date != null || time != null || parsedRepeat != null) {
            val baseTime = time ?: LocalTime.MIDNIGHT
            val d =
                when {
                    date != null -> {
                        date
                    }

                    parsedRepeat != null -> {
                        val startDay =
                            if (time != null && LocalDateTime.of(today, time).isBefore(now)) {
                                today.plusDays(1)
                            } else {
                                today
                            }
                        synthesizeAnchorDate(parsedRepeat, startDay)
                    }

                    else -> {
                        if (time != null && LocalDateTime.of(today, time).isBefore(now)) {
                            today.plusDays(1)
                        } else {
                            today
                        }
                    }
                }
            val dur = parsedBlockMinutes
            if (time != null && dur != null && dur > 0) {
                val startDt = LocalDateTime.of(d, time)
                blockStart = startDt
                blockMinutes = dur
                due = startDt.plusMinutes(dur.toLong())
            } else {
                due = LocalDateTime.of(d, baseTime)
            }
        }
        val finalRemind = Reminders.normalize(null, remindOffsets)
        val finalPersistent = remindPersistent && finalRemind.isNotEmpty()
        val title = text.replace(WHITESPACE_REGEX, " ").trim().ifEmpty { input.trim() }
        return QuickAddResult(
            title = title,
            due = due,
            dueHasTime = hasTime,
            priority = priority,
            listName = listName,
            tags = tags,
            courseName = courseName,
            tokens = tokens,
            remindMinutesList = finalRemind,
            remindPersistent = finalPersistent,
            repeat = parsedRepeat,
            blockStart = blockStart,
            blockMinutes = blockMinutes,
        )
    }

    /**
     * 多行粘贴（群通知、老师发的作业清单）：每行一条；缩进或 `- ` 开头的行是上一条的子任务；
     * `1.`、`1、`、`•` 这类序号会被去掉。
     */
    fun parseLines(
        input: String,
        now: LocalDateTime,
        config: QuickAddConfig = QuickAddConfig.DEFAULT,
        ignoredTokens: Set<QuickToken> = emptySet(),
    ): List<QuickBatchItem> {
        val out = mutableListOf<QuickBatchItem>()
        var lastTop: Int? = null
        for (raw in input.lines()) {
            if (raw.isBlank()) continue
            val indented = raw.startsWith(" ") || raw.startsWith("\t") || raw.startsWith("　")
            val dash = DASH_LINE_REGEX.containsMatchIn(raw)
            val body = raw.trim().replace(LIST_MARKER_PREFIX_REGEX, "").trim()
            if (body.isEmpty()) continue
            val parent = if ((indented || dash) && lastTop != null) lastTop else null
            out += QuickBatchItem(parse(body, now, config, ignoredTokens), parent)
            if (parent == null) lastTop = out.lastIndex
        }
        return out
    }
}

/** 多行解析的一条；[parentIndex] 指向同一批里的父条目（子任务）。 */
data class QuickBatchItem(
    val result: QuickAddResult,
    val parentIndex: Int?,
)
