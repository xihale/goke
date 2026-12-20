package app.goke.core.parcel

/**
 * 快递取件地址的重点片段提取器。
 *
 * 从取件地点文本中定位最关键的具体落点（如方位/楼层/编号 + 丰巢/蜂巢/菜鸟/快递柜/驿站/代收点/货架/岗亭/摊位等），
 * 供列表行、悬浮卡与桌面小组件高亮显示，让用户一眼看到「左侧/右侧几号丰巢」「几号蜂巢柜前」等精确位置。
 */
object ParcelPlaceHighlight {
    /**
     * [text] 中的一个重点地址区间（`start` 含、`endExclusive` 不含，满足 `0 <= start < endExclusive <= text.length`）。
     */
    data class HighlightSpan(
        val start: Int,
        val endExclusive: Int,
    ) {
        fun slice(text: String): String = text.substring(start, endExclusive)
    }

    // 数字 / 中文数字 / 字母编号（支持 1-2、1、2 等范围）
    private const val NUM = "(?:[0-9]{1,3}(?:[-/、][0-9]{1,3})?|[一二三四五六七八九十两]{1,3})"
    private const val ALPHA_NUM = "(?:[A-Za-z][0-9]{0,2}|$NUM)"

    // 方位 / 门 / 侧 / 区域（放在设施前的定位修饰词）
    private const val DIRECTION = "(?:(?:左|右|东|西|南|北|前|后|正|侧)(?:侧|边|面|门|口))"
    private const val ZONE = "(?:(?:东|西|南|北|中|[A-Za-z]|[0-9]{1,2}|[一二三四五六七八九十]{1,2})区)"

    // 楼栋 / 楼层 / 排 / 编号（带负向后行断言避免误吃日期「11月3号」）
    private const val BLDG_OR_NUM = "(?:(?<![0-9月])$ALPHA_NUM(?:号楼|栋|座|单元|号门|楼|层|排|列|组|号)|负[一二三1-3][楼层])"

    // 紧邻设施前的地标参照（如「岗亭旁」「保安室旁」「电梯口」）
    private const val LANDMARK_MOD = "(?:(?:岗亭|保安室|值班室|门卫室|大厅|大堂|楼梯口|电梯口|架空层)(?:旁|边|前|后|侧|口|内|对面)?)"

    private const val PREFIX = "(?:$ZONE|$DIRECTION|$BLDG_OR_NUM|$LANDMARK_MOD)"

    // 主设施核心：丰巢/蜂巢柜、其他品牌/通用快递柜、编号柜（如 B柜 / 3号柜）、各类驿站/代收点/货架/摊位、编号门店、地标旁
    private const val LOCKER_BRAND = "(?:(?:丰巢|蜂巢)(?:智能)?(?:快递)?柜?)"
    private const val LOCKER_GENERIC = "(?:(?:智能|自助|自提|快递|近邻宝|速递易|格格|中邮)柜)"
    private const val LOCKER_NUMBERED = "(?:(?<![0-9月])$ALPHA_NUM" + "号?柜)"
    private const val STATION =
        "(?:(?:菜鸟|妈妈|兔喜|快宝|近邻宝|熊猫|小兵|蓝店|多多|京东|顺丰|韵达|中通|圆通|申通|极兔)?(?:驿站|代收点|快递点|取件点|自提点|快递超市|服务站|服务点|摊位|送?档口|人工?货架|货架|柜台))"
    private const val NUMBERED_SHOP = "(?:(?<![0-9月])$NUM" + "号店)"
    private const val LANDMARK_ANCHOR = "(?:(?:岗亭|保安室|值班室|门卫室)(?:旁|边|前|后|侧|口|内|对面))"

    private const val SPECIFIC_CORE = "(?:$LOCKER_BRAND|$LOCKER_GENERIC|$LOCKER_NUMBERED|$STATION|$LANDMARK_ANCHOR)"
    private const val CORE = "(?:$SPECIFIC_CORE|$NUMBERED_SHOP)"

    // 设施后的位置/延伸点/格口修饰（如「丰巢柜前代收点」「蜂巢柜前」「驿站门口」「菜鸟驿站3号货架」「丰巢柜左侧」）
    private const val SUFFIX_POS = "(?:(?:左|右|东|西|南|北)(?:侧|边)|前面?|后面?|旁边?|门口|侧|口|内|里|对面)"
    private const val SUFFIX_PLACE = "(?:代收点|取件点|自提点|驿站|摊位|送?档口)"
    private const val SUFFIX_SLOT = "(?:(?:[0-9]{1,4}|[一二三四五六七八九十两]{1,2}|[A-Za-z][0-9]{0,2})号?(?:货架|格口|号柜|柜|排|层|区|架))"
    private const val SUFFIX = "(?:$SUFFIX_POS|$SUFFIX_PLACE|$SUFFIX_SLOT)"

    /** 主规则：前缀定位（0+）+ 取件设施核心 + 后缀方位/格口（0+）。 */
    private val PRIMARY_REGEX = Regex("$PREFIX*$CORE$SUFFIX*")
    private val SPECIFIC_PRIMARY_REGEX = Regex("$PREFIX*$SPECIFIC_CORE$SUFFIX*")

    /**
     * 兜底规则：文本中无显式柜/驿站词时，仍高亮明确的方位/楼栋/楼层/排/门组合（如「梅苑三号楼一层」「教学楼右侧」）。
     * 不匹配纯快递公司名、日期或无关短词。
     */
    private val FALLBACK_REGEX =
        Regex(
            "(?:$ZONE|$DIRECTION|(?<![0-9月])$ALPHA_NUM(?:号楼|栋|座|单元|号门|楼|层|排|架)|负[一二三1-3][楼层])+" +
                "(?:(?<![0-9月])$NUM" + "号)?$SUFFIX_POS*",
        )

    /**
     * 提取 [text] 中需要重点高亮的区间列表（按位置升序、互不重叠）。
     * 若文本为空或不含可识别的重点位置词（如仅有快递公司名「顺丰」），返回空列表。
     */
    fun findHighlights(text: String): List<HighlightSpan> {
        if (text.isBlank()) return emptyList()
        val primary = collectMerged(PRIMARY_REGEX, text)
        if (primary.isNotEmpty()) return primary
        return collectMerged(FALLBACK_REGEX, text)
    }

    /**
     * 仅提取 [text] 中的重点取件地址片段并用空格连接（供空间受限的桌面小组件直接显示）；
     * 若不含可识别的重点位置词，则回退返回裁剪后的原文本。
     */
    fun extractKeyLocation(text: String): String {
        val spans = findHighlights(text)
        if (spans.isEmpty()) return text.trim()
        return spans.joinToString(" ") { it.slice(text) }
    }

    /** 地址具体度：0 无关键位置，1 兜底楼栋/方位，2 编号门店，3 明确取件设施（柜/驿站/快递点/摊位/岗亭旁）。 */
    internal fun locationRank(text: String): Int =
        when {
            text.isBlank() -> 0
            SPECIFIC_PRIMARY_REGEX.containsMatchIn(text) -> 3
            PRIMARY_REGEX.containsMatchIn(text) -> 2
            FALLBACK_REGEX.containsMatchIn(text) -> 1
            else -> 0
        }

    private fun collectMerged(
        regex: Regex,
        text: String,
    ): List<HighlightSpan> {
        val result = mutableListOf<HighlightSpan>()
        for (match in regex.findAll(text)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (start >= end) continue
            val prev = result.lastOrNull()
            if (prev != null && prev.endExclusive >= start) {
                result[result.lastIndex] = HighlightSpan(prev.start, maxOf(prev.endExclusive, end))
            } else {
                result += HighlightSpan(start, end)
            }
        }
        return result
    }
}
