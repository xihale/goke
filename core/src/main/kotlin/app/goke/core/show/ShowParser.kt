package app.goke.core.show

import app.goke.core.parcel.ParcelParser
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 从演出提醒短信/通知中解析出的结构化信息。 */
data class ShowInfo(
    val title: String,
    val start: LocalDateTime,
    val platform: String,
    val venue: String,
    val ticketUrl: String,
    val raw: String,
) {
    /** 用于查重的稳定键：平台 + 开演时间 + 票夹链接或标题。 */
    val dedupKey: String
        get() = "${platform.trim()}|$start|${ticketUrl.ifBlank { title.trim() }}"
}

/**
 * 演出短信/通知本地解析器（纯本地规则，不上传）。
 * 覆盖秀动、大麦、猫眼、票星球、摩天轮、纷玩岛、保利票务、正在现场等常见演出开演提醒。
 */
object ShowParser {
    /** 噪声词：命中则一律忽略（验证码、抢票/开票/预售营销、退票/取消通知）。 */
    private val REJECT_WORDS =
        listOf(
            "验证码",
            "动态码",
            "校验码",
            "开抢",
            "抢票",
            "预售",
            "开售",
            "开票",
            "退票",
            "退款",
            "已取消",
            "会员",
            "续费",
            "回复R",
        )

    private val KNOWN_PLATFORMS =
        setOf(
            "秀动",
            "秀动ShowStart",
            "大麦",
            "大麦网",
            "猫眼",
            "猫眼演出",
            "猫眼电影",
            "摩天轮",
            "摩天轮票务",
            "票星球",
            "纷玩岛",
            "保利票务",
            "永乐票务",
            "聚橙",
            "聚橙网",
            "正在现场",
            "会员购",
            "哔哩哔哩会员购",
            "网易云演出",
            "大眼睛票务",
        )

    private val BRACKET_TAG_REGEX = Regex("【([^】]{1,24})】")
    private val BOOK_TITLE_REGEX = Regex("《([^》]{2,60})》")
    private val CORNER_TITLE_REGEX = Regex("「([^」]{2,60})」")
    private val URL_REGEX = Regex("https?://[^\\s，,。！!；;）》」]+")

    /** 明确的开演/演出提醒触发词的公共词干，用于正则前 O(n) 预过滤。 */
    private val STRONG_SHOW_STEMS = arrayOf("开演", "演出", "将于", "检票", "上演")

    /** 明确的开演/演出提醒触发词。 */
    private val STRONG_SHOW_REGEX =
        Regex("开演|演出开始|演出将于|演唱会将于|音乐节将于|音乐会将于|话剧将于|脱口秀将于|现场将于|检票入场|准时上演|将于[^。！？\n]{1,36}上演")

    /** 搭配已知票务平台签名时的演出上下文词。 */
    private val PLATFORM_CONTEXT_REGEX =
        Regex("演出|开演|门票|票夹|入场|检票|演唱会|音乐节|音乐会|话剧|脱口秀|Livehouse|livehouse|剧场|剧院|体育馆|体育场")

    /**
     * 匹配日期 + 时刻：
     * - 2026-12-25 20:30 / 2026/12/25 20:30 / 2026.12.25 20:30
     * - 2026年12月25日 20:30
     * - 12-25 20:30 / 12/25 20:30 / 12月25日 20:30（可含「周五」「(周五)」「星期五」）
     */
    private val DATE_TIME_REGEX =
        Regex(
            "(?:(?<year>20\\d{2})\\s*[-/.年]\\s*)?" +
                "(?<month>1[0-2]|0?[1-9])\\s*(?:[-/.]|月)\\s*" +
                "(?<day>3[01]|[12]\\d|0?[1-9])(?:日|号)?" +
                "(?:\\s*[（(]?(?:周|星期)[一二三四五六日天][）)]?)?" +
                "\\s*(?<hour>[01]?\\d|2[0-3])[:：](?<minute>[0-5]\\d)",
        )

    /** 场馆/地点抽取：「在XXX开演/上演/举行」或「场馆/地点：XXX」。 */
    private val VENUE_IN_REGEX =
        Regex("在([^\\s，,。！!；;（(]{2,40}?)(?:开演|上演|举行|准时|入场|检票|演出)")
    private val VENUE_LABEL_REGEX =
        Regex("(?:演出地点|演出场馆|地点|场馆)[：:]\\s*([^\\n，,。！!；;]{2,40})")

    private val GENERIC_BRACKET_TITLES = setOf("温馨提示", "演出提醒", "购票提醒", "入场提醒", "系统通知")

    internal fun hasTimeSeparator(raw: String): Boolean = raw.contains(':') || raw.contains('：')

    internal fun hasStrongShowStem(raw: String): Boolean {
        for (stem in STRONG_SHOW_STEMS) {
            if (raw.contains(stem)) return true
        }
        return false
    }

    fun parse(
        text: String,
        now: LocalDateTime,
    ): ShowInfo? {
        val raw = text.trim()
        if (raw.isEmpty() || !hasTimeSeparator(raw) || REJECT_WORDS.any { raw.contains(it) }) return null

        val bracketMatches = if (raw.contains('【')) BRACKET_TAG_REGEX.findAll(raw).toList() else emptyList()
        val platform =
            bracketMatches
                .firstOrNull()
                ?.groupValues
                ?.get(1)
                ?.trim()
                .orEmpty()
        val isKnownPlatform =
            platform.isNotEmpty() && (platform in KNOWN_PLATFORMS || KNOWN_PLATFORMS.any { platform.contains(it) })

        val hasStrongTrigger = hasStrongShowStem(raw) && STRONG_SHOW_REGEX.containsMatchIn(raw)
        val hasPlatformTrigger = !hasStrongTrigger && isKnownPlatform && PLATFORM_CONTEXT_REGEX.containsMatchIn(raw)
        if (!hasStrongTrigger && !hasPlatformTrigger) return null

        val dtMatch = DATE_TIME_REGEX.find(raw) ?: return null
        val start = parseDateTime(dtMatch, now) ?: return null

        val title = extractTitle(raw, bracketMatches, platform)
        val venue = extractVenue(raw)
        val ticketUrl = URL_REGEX.find(raw)?.value.orEmpty()

        return ShowInfo(
            title = title,
            start = start,
            platform = platform,
            venue = venue,
            ticketUrl = ticketUrl,
            raw = raw,
        )
    }

    fun redact(text: String): String = ParcelParser.redact(text)

    private fun parseDateTime(
        m: MatchResult,
        now: LocalDateTime,
    ): LocalDateTime? {
        val yearStr = m.groups["year"]?.value
        val month = m.groups["month"]?.value?.toIntOrNull() ?: return null
        val day = m.groups["day"]?.value?.toIntOrNull() ?: return null
        val hour = m.groups["hour"]?.value?.toIntOrNull() ?: return null
        val minute = m.groups["minute"]?.value?.toIntOrNull() ?: return null
        val time = runCatching { LocalTime.of(hour, minute) }.getOrNull() ?: return null

        if (yearStr != null) {
            val year = yearStr.toIntOrNull() ?: return null
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
            return LocalDateTime.of(date, time)
        }

        // 未写年份：若日期已早于昨天（例如年底收到次年 1 月演出），顺延到下一年
        val candidateYear = now.year
        val thisYearDate = runCatching { LocalDate.of(candidateYear, month, day) }.getOrNull()
        if (thisYearDate != null && !thisYearDate.isBefore(now.toLocalDate().minusDays(1))) {
            return LocalDateTime.of(thisYearDate, time)
        }
        val nextYearDate = runCatching { LocalDate.of(candidateYear + 1, month, day) }.getOrNull()
        return (nextYearDate ?: thisYearDate)?.let { LocalDateTime.of(it, time) }
    }

    private fun extractTitle(
        raw: String,
        brackets: List<MatchResult>,
        platform: String,
    ): String {
        BOOK_TITLE_REGEX
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }

        CORNER_TITLE_REGEX
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }

        brackets
            .drop(1)
            .map { it.groupValues[1].trim() }
            .firstOrNull { it.length >= 2 && it !in GENERIC_BRACKET_TITLES && it != platform }
            ?.let { return it }

        return if (platform.isNotBlank()) "${platform}演出" else "演出"
    }

    private fun extractVenue(raw: String): String {
        VENUE_LABEL_REGEX
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }

        VENUE_IN_REGEX
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.startsWith("票夹") }
            ?.let { return it }

        return ""
    }
}
