package app.goke.core.jxfw

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.round

/** 课程分项成绩构成（源自查卷申请明细 `xscjsq!getCjDataList.action`，无分项时为 null）。 */
@Serializable
data class JxfwGradeBreakdown(
    val usualScore: String? = null,
    val usualWeight: String? = null,
    val labScore: String? = null,
    val labWeight: String? = null,
    val midtermScore: String? = null,
    val midtermWeight: String? = null,
    val finalScore: String? = null,
    val finalWeight: String? = null,
    val recordedAt: String? = null,
    val recordedBy: String? = null,
) {
    /** 单个有效分项（平时/实验/期中/期末）。 */
    data class Component(
        val kind: Kind,
        val score: String?,
        val weight: String?,
    )

    enum class Kind { USUAL, LAB, MIDTERM, FINAL }

    /**
     * 返回所有活跃分项：某分项仅当 `score` 非空 或 (`weight` 非空且不为 0) 时视为有效。
     * 注意：`score="0", weight="10"` 是真实 0 分，必须保留展示。
     */
    fun activeComponents(): List<Component> =
        listOfNotNull(
            componentIfActive(Kind.USUAL, usualScore, usualWeight),
            componentIfActive(Kind.LAB, labScore, labWeight),
            componentIfActive(Kind.MIDTERM, midtermScore, midtermWeight),
            componentIfActive(Kind.FINAL, finalScore, finalWeight),
        )

    /** 是否有任一活跃分项或录入信息（录入时间 / 录入教师）。 */
    fun hasAnyDetail(): Boolean =
        activeComponents().isNotEmpty() ||
            !recordedAt.isNullOrBlank() ||
            !recordedBy.isNullOrBlank()

    companion object {
        /** 某分项仅当 `score` 非空 或 (`weight` 非空且不为 0) 时视为有效。 */
        fun isActiveComponent(
            score: String?,
            weight: String?,
        ): Boolean {
            val s = score?.trim().orEmpty()
            if (s.isNotEmpty()) return true
            val w = weight?.trim().orEmpty()
            if (w.isEmpty()) return false
            val num = w.toDoubleOrNull()
            return if (num != null) num != 0.0 else w != "0"
        }

        private fun componentIfActive(
            kind: Kind,
            score: String?,
            weight: String?,
        ): Component? {
            if (!isActiveComponent(score, weight)) return null
            return Component(
                kind = kind,
                score = score?.trim()?.takeIf { it.isNotEmpty() },
                weight = weight?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }
}

/** 查卷申请明细单行（协议无关 DTO，用于与直查成绩合并解锁与附加分项）。 */
data class JxfwGradeBreakdownRow(
    val term: String,
    val code: String = "",
    val name: String = "",
    val examType: String = "",
    val score: String = "",
    val breakdown: JxfwGradeBreakdown? = null,
)

/** 通识/课程细分归属类型（基于教务 `kcflmc` 课程分类字段归一化）。 */
@Serializable
enum class JxfwGeneralCourseType {
    /** 人文与社会科学类（如「人文与社会科学类」「人文社科」「人文」）。 */
    HUMANITIES,

    /** 自然科学与工程技术类（如「自然科学与工程技术类」「自然科学类」「科学素养」）。 */
    NATURAL_SCIENCE,
    ;

    companion object {
        /** 从教务 `kcflmc` 细分分类文案推断人文 / 自然类型；未匹配时返回 null。 */
        fun fromSubCategory(subCategory: String): JxfwGeneralCourseType? {
            val s = subCategory.trim()
            if (s.isEmpty()) return null
            return when {
                s.contains("人文") || s.contains("社会科学") || s.contains("社科") -> HUMANITIES
                s.contains("自然") || s.contains("科学素养") || s.contains("工程技术") -> NATURAL_SCIENCE
                else -> null
            }
        }
    }
}

/** 课程成绩条目（供成绩查询与加权均绩统计展示）。 */
@Serializable
data class JxfwGrade(
    val term: String,
    val code: String = "",
    val name: String,
    val credit: Double? = null,
    val score: String = "",
    val gpa: Double? = null,
    val category: String = "",
    val studyMode: String = "",
    val examType: String = "",
    val status: String = "",
    /** 教务标记为「未评教」（`wpj=1`）：成绩被服务端隐藏，评教后才会返回。 */
    val unevaluated: Boolean = false,
    /** 课程分项成绩与录入详情（查卷申请明细补充；无明细或旧缓存时为 null）。 */
    val breakdown: JxfwGradeBreakdown? = null,
    /** 教务课程细分分类（`kcflmc`，如「人文与社会科学类」「自然科学与工程技术类」；旧缓存为空）。 */
    val subCategory: String = "",
) {
    val filterKey: String get() = "$term|$code|$name"

    /** 由 [subCategory] 归一化得到的人文 / 自然类型；未匹配或旧缓存为空时为 null。 */
    val generalType: JxfwGeneralCourseType?
        get() = JxfwGeneralCourseType.fromSubCategory(subCategory)
}

/** 当前专业培养方案（教务 `xsjxjhxx!getKcDataList.action` 的只读快照，仅本机缓存）。 */
@Serializable
data class JxfwStudyPlan(
    /** 培养方案代码（`jxjhdm`）。 */
    val id: String = "",
    /** 方案内课程编号（`kcbh`，与成绩行 `code` 同一套编号）。 */
    val courseCodes: List<String> = emptyList(),
)

/** 教务通知来源：公开教务处官网公告或登录态站内个人消息。 */
@Serializable
enum class JxfwNoticeSource {
    PUBLIC,
    INTERNAL,
}

/** 教务通知条目（数据源无关；仅本机缓存，不入 Repository/Sync）。 */
@Serializable
data class JxfwNotice(
    val id: String,
    val title: String,
    val date: String = "",
    val url: String = "",
    val source: JxfwNoticeSource = JxfwNoticeSource.PUBLIC,
)

/** 教务通知增量去重与多源合并纯函数工具（不含任何协议与网络细节）。 */
object JxfwNoticeDiff {
    const val MAX_SEEN_IDS = 100
    const val MAX_CACHED_NOTICES = 30

    data class DiffResult(
        val newNotices: List<JxfwNotice>,
        val updatedSeenIds: List<String>,
    )

    /**
     * 计算新增通知并更新已见 ID 集合（保序去重，最多保留 [maxSeenIds] 条）。
     *
     * - [isInitialBaseline] 为 true 时视为首次基线：全部写入已见集合，不产生新增提醒。
     * - 严格按 [JxfwNotice.id] 去重，不假设列表日期单调递减（兼容置顶公告）。
     */
    fun diffNew(
        incoming: List<JxfwNotice>,
        seenIds: List<String>,
        isInitialBaseline: Boolean,
        maxSeenIds: Int = MAX_SEEN_IDS,
    ): DiffResult {
        val seenSet = seenIds.toHashSet()
        val dedupedIncoming = incoming.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val newOnes =
            if (isInitialBaseline) {
                emptyList()
            } else {
                dedupedIncoming.filter { it.id !in seenSet }
            }
        val merged = LinkedHashSet<String>()
        for (item in dedupedIncoming) {
            merged += item.id
        }
        for (id in seenIds) {
            if (id.isNotBlank()) merged += id
        }
        val limit = maxSeenIds.coerceAtLeast(dedupedIncoming.size)
        return DiffResult(
            newNotices = newOnes,
            updatedSeenIds = merged.take(limit),
        )
    }

    /** 合并公开公告与站内消息：站内消息优先置前，按 [JxfwNotice.id] 去重，保留最近 [maxItems] 条。 */
    fun mergeSources(
        publicNotices: List<JxfwNotice>,
        internalNotices: List<JxfwNotice>,
        maxItems: Int = MAX_CACHED_NOTICES,
    ): List<JxfwNotice> {
        val seen = HashSet<String>()
        val result = ArrayList<JxfwNotice>()
        for (item in internalNotices) {
            if (item.id.isNotBlank() && seen.add(item.id)) result += item
        }
        for (item in publicNotices) {
            if (item.id.isNotBlank() && seen.add(item.id)) result += item
        }
        return result.take(maxItems)
    }
}

/** 绩点换算制式（默认广工 5.0，支持标准 4.0、WES 4.0 与百分制加权均分）。 */
@Serializable
enum class GpaScale(
    val maxValue: Double,
    val fractionDigits: Int,
) {
    GDUT_5(maxValue = 5.0, fractionDigits = 2),
    STANDARD_4(maxValue = 4.0, fractionDigits = 2),
    WES_4(maxValue = 4.0, fractionDigits = 2),
    PERCENTAGE_100(maxValue = 100.0, fractionDigits = 1),
}

/** 单学期与累计绩点趋势数据点（按学年学期升序排列）。 */
data class JxfwTermGpaTrendPoint(
    val term: String,
    val termGpa: Double,
    val cumulativeGpa: Double,
    val termCredits: Double,
    val cumulativeCredits: Double,
    val courseCount: Int,
)

/** 绩点试算中的临时计划课程（仅存于内存，不写回教务缓存）。 */
data class JxfwHypotheticalGrade(
    val id: String,
    val name: String,
    val credit: Double,
    val score: String,
    val category: String = "",
) {
    fun toJxfwGrade(): JxfwGrade =
        JxfwGrade(
            term = "",
            code = "SIM-$id",
            name = name,
            credit = credit,
            score = score,
            gpa = JxfwParse.deriveGpaFromScore(score, GpaScale.GDUT_5),
            category = category,
        )
}

/** 目标均绩求解结果。 */
data class JxfwTargetGpaResult(
    val status: Status,
    val requiredGpa: Double?,
    val maxScaleGpa: Double,
) {
    enum class Status {
        ALREADY_MET,
        ACHIEVABLE,
        IMPOSSIBLE,
        INVALID_INPUT,
    }
}

/** 成绩汇总统计（总学分、已修/通过学分、参评学分、加权均绩、课程数及人文/自然已修学分）。 */
data class JxfwGradeSummary(
    val totalCredits: Double,
    val gpaCredits: Double,
    val weightedGpa: Double?,
    val count: Int,
    val earnedCredits: Double = 0.0,
    val humanitiesCredits: Double = 0.0,
    val naturalScienceCredits: Double = 0.0,
)

/** 学年学期与成绩统计纯本地计算工具（不含任何协议解析）。 */
object JxfwParse {
    val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

    /**
     * 由日期推导学年学期代码：8–12 月为当年第 1 学期（YYYY01），1 月仍属上学期开头，
     * 2–7 月为第 2 学期（(YYYY-1)02）。例：2026-10-25 → "202601"，2027-01-05 → "202601"，2027-03-01 → "202602"。
     */
    fun currentTerm(today: LocalDate): String =
        when {
            today.monthValue >= 8 -> "${today.year}01"
            today.monthValue == 1 -> "${today.year - 1}01"
            else -> "${today.year - 1}02"
        }

    private val FAIL_SCORE_TOKENS =
        setOf("不及格", "不合格", "不通过", "未通过", "缺考", "旷考", "作弊", "违纪", "取消资格", "缓考")

    private val PLACEHOLDER_ZERO_SCORES = setOf("", "0", "0.0", "缓考", "缺考", "旷考")

    /** 成绩条目是否明确标记为缓考。 */
    fun isDeferredGrade(grade: JxfwGrade): Boolean =
        grade.status.contains("缓考") ||
            grade.examType.contains("缓考") ||
            grade.score.trim() == "缓考"

    /** 成绩条目是否尚无分数（既无成绩文本也无绩点，如待出分或缓考占位）。 */
    fun isUngradedGrade(grade: JxfwGrade): Boolean = grade.score.isBlank() && grade.gpa == null

    /**
     * 按指定绩点制式由总评成绩推导绩点（默认广工 5.0 制式，兼容查卷接口解锁未评教行补全 `gpa`）。
     *
     * - 广工 5.0：`< 60 -> 0.0`；`>= 60 -> round(((v - 50) / 10).coerceIn(0, 5) * 100) / 100`；五级制 4.5/3.5/2.5/1.5/0.0。
     * - 标准 4.0：`>= 90 -> 4.0`、`>= 80 -> 3.0`、`>= 70 -> 2.0`、`>= 60 -> 1.0`、`< 60 -> 0.0`；五级制 4.0/3.0/2.0/1.0/0.0。
     * - WES 4.0：`>= 85 -> 4.0`、`>= 75 -> 3.0`、`>= 60 -> 2.0`、`< 60 -> 0.0`；五级制 4.0/3.5/3.0/2.0/0.0。
     * - 百分制：数值分裁剪至 `[0, 100]` 保留两位小数；五级制 95/85/75/65/0。
     * - 其余无法识别文本返回 `null`。
     */
    @JvmOverloads
    fun deriveGpaFromScore(
        raw: String,
        scale: GpaScale = GpaScale.GDUT_5,
    ): Double? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { v ->
            return deriveNumericGpa(v, scale)
        }
        return when (scale) {
            GpaScale.GDUT_5 -> {
                when (s) {
                    "优秀" -> 4.5
                    "良好" -> 3.5
                    "中等" -> 2.5
                    "及格" -> 1.5
                    "不及格" -> 0.0
                    else -> null
                }
            }

            GpaScale.STANDARD_4 -> {
                when (s) {
                    "优秀" -> 4.0
                    "良好" -> 3.0
                    "中等" -> 2.0
                    "及格" -> 1.0
                    "不及格" -> 0.0
                    else -> null
                }
            }

            GpaScale.WES_4 -> {
                when (s) {
                    "优秀" -> 4.0
                    "良好" -> 3.5
                    "中等" -> 3.0
                    "及格" -> 2.0
                    "不及格" -> 0.0
                    else -> null
                }
            }

            GpaScale.PERCENTAGE_100 -> {
                when (s) {
                    "优秀" -> 95.0
                    "良好" -> 85.0
                    "中等" -> 75.0
                    "及格" -> 65.0
                    "不及格" -> 0.0
                    else -> null
                }
            }
        }
    }

    private fun deriveNumericGpa(
        score: Double,
        scale: GpaScale,
    ): Double =
        when (scale) {
            GpaScale.GDUT_5 -> {
                if (score < 60.0) {
                    0.0
                } else {
                    val rawGpa = ((score - 50.0) / 10.0).coerceIn(0.0, 5.0)
                    round(rawGpa * 100.0) / 100.0
                }
            }

            GpaScale.STANDARD_4 -> {
                when {
                    score >= 90.0 -> 4.0
                    score >= 80.0 -> 3.0
                    score >= 70.0 -> 2.0
                    score >= 60.0 -> 1.0
                    else -> 0.0
                }
            }

            GpaScale.WES_4 -> {
                when {
                    score >= 85.0 -> 4.0
                    score >= 75.0 -> 3.0
                    score >= 60.0 -> 2.0
                    else -> 0.0
                }
            }

            GpaScale.PERCENTAGE_100 -> {
                round(score.coerceIn(0.0, 100.0) * 100.0) / 100.0
            }
        }

    /**
     * 获取单门课程在指定制式下的绩点值（保持非参评课程 `gpa == null` 不参与均绩统计的既有规则）。
     */
    @JvmOverloads
    fun gradeGpa(
        grade: JxfwGrade,
        scale: GpaScale = GpaScale.GDUT_5,
    ): Double? {
        val officialGpa = grade.gpa ?: return null
        if (scale == GpaScale.GDUT_5) return officialGpa
        deriveGpaFromScore(grade.score, scale)?.let { return it }
        val inferredScore = if (officialGpa <= 0.0) 0.0 else (officialGpa * 10.0 + 50.0).coerceIn(60.0, 100.0)
        return deriveNumericGpa(inferredScore, scale)
    }

    /**
     * 将查卷申请成绩明细合并至直查成绩列表（纯只读互补：免教评解锁 + 附加平时/实验/期中/期末分项）。
     *
     * - 关联键：优先 `(term, code, examType)`；未命中且 `(term, code)` 唯一时回退 `(term, code)`；
     *   若 `code` 为空回退 `(term, name)`。
     * - 免教评解锁：仅当主行 `unevaluated == true && score.isBlank()` 且查卷行 `score` 非空时，
     *   用查卷 `score` 填充 `score`、`deriveGpaFromScore` 填充 `gpa`，并将 `unevaluated` 置为 false。
     * - 五级制防覆盖：若主行 `score` 已有值（如 `"优秀"`），绝不用查卷行数字分（如 `"95"`）覆盖 `score` 或 `gpa`。
     * - 分项附加：匹配到的行只要有任一活跃分项或录入信息，即附加 `breakdown`。
     */
    fun mergeGradeBreakdowns(
        grades: List<JxfwGrade>,
        breakdowns: List<JxfwGradeBreakdownRow>,
    ): List<JxfwGrade> {
        if (grades.isEmpty() || breakdowns.isEmpty()) return grades

        val mainTermCodeCounts =
            grades
                .filter { it.code.trim().isNotEmpty() }
                .groupingBy { it.term.trim() to it.code.trim() }
                .eachCount()

        val byTermCodeExam = HashMap<Triple<String, String, String>, MutableList<JxfwGradeBreakdownRow>>()
        val byTermCode = HashMap<Pair<String, String>, MutableList<JxfwGradeBreakdownRow>>()
        val byTermName = HashMap<Pair<String, String>, MutableList<JxfwGradeBreakdownRow>>()

        for (row in breakdowns) {
            val t = row.term.trim()
            val c = row.code.trim()
            val n = row.name.trim()
            val e = row.examType.trim()
            if (c.isNotEmpty()) {
                if (e.isNotEmpty()) {
                    byTermCodeExam.getOrPut(Triple(t, c, e)) { ArrayList() }.add(row)
                }
                byTermCode.getOrPut(t to c) { ArrayList() }.add(row)
            }
            if (n.isNotEmpty()) {
                byTermName.getOrPut(t to n) { ArrayList() }.add(row)
            }
        }

        return grades.map { grade ->
            val t = grade.term.trim()
            val c = grade.code.trim()
            val n = grade.name.trim()
            val e = grade.examType.trim()

            val matched: JxfwGradeBreakdownRow? =
                if (c.isNotEmpty()) {
                    val exact =
                        if (e.isNotEmpty()) {
                            byTermCodeExam[Triple(t, c, e)]?.firstOrNull()
                        } else {
                            null
                        }
                    exact ?: run {
                        val candidates = byTermCode[t to c]
                        if (candidates != null && candidates.size == 1 && (mainTermCodeCounts[t to c] ?: 0) == 1) {
                            candidates[0]
                        } else {
                            null
                        }
                    }
                } else {
                    val candidates = byTermName[t to n]
                    when {
                        candidates.isNullOrEmpty() -> {
                            null
                        }

                        e.isNotEmpty() -> {
                            candidates.firstOrNull { it.examType.trim() == e }
                                ?: candidates.singleOrNull()
                        }

                        else -> {
                            candidates.singleOrNull()
                        }
                    }
                }

            if (matched == null) return@map grade

            val matchedScore = matched.score.trim()
            val shouldUnlock = grade.unevaluated && grade.score.isBlank() && matchedScore.isNotEmpty()
            val nextScore = if (shouldUnlock) matchedScore else grade.score
            val nextGpa = if (shouldUnlock) (grade.gpa ?: deriveGpaFromScore(matchedScore)) else grade.gpa
            val nextUnevaluated = if (shouldUnlock) false else grade.unevaluated
            val nextBreakdown = matched.breakdown?.takeIf { it.hasAnyDetail() } ?: grade.breakdown

            if (
                nextScore == grade.score &&
                nextGpa == grade.gpa &&
                nextUnevaluated == grade.unevaluated &&
                nextBreakdown == grade.breakdown
            ) {
                grade
            } else {
                grade.copy(
                    score = nextScore,
                    gpa = nextGpa,
                    unevaluated = nextUnevaluated,
                    breakdown = nextBreakdown,
                )
            }
        }
    }

    /** 找出被后续通过成绩替代的缓考/零分占位记录 `filterKey`。 */
    fun supersededGradeKeys(grades: List<JxfwGrade>): Set<String> {
        if (grades.size < 2) return emptySet()
        val result = HashSet<String>()
        val byCourse = grades.groupBy { it.code.trim().ifEmpty { it.name.trim() } }
        for ((courseKey, group) in byCourse) {
            if (courseKey.isEmpty() || group.size < 2) continue
            if (group.none { isPassedGrade(it) }) continue
            for (g in group) {
                val isZeroPlaceholder = g.gpa == 0.0 && g.score.trim() in PLACEHOLDER_ZERO_SCORES
                if (isDeferredGrade(g) || isUngradedGrade(g) || isZeroPlaceholder) {
                    result += g.filterKey
                }
            }
        }
        return result
    }

    /** 判断某条成绩是否已取得学分（正学分且绩点 > 0 或成绩通过）。 */
    fun isPassedGrade(grade: JxfwGrade): Boolean {
        if (isDeferredGrade(grade)) return false
        val c = grade.credit ?: return false
        if (c <= 0.0) return false
        grade.gpa?.let { return it > 0.0 }
        val s = grade.score.trim()
        if (s.isEmpty()) return false
        s.toDoubleOrNull()?.let { return it >= 60.0 }
        return s !in FAIL_SCORE_TOKENS
    }

    /** 列出成绩列表里所有非空课程类别与修读方式（去重保序）。 */
    fun gradeCategories(grades: List<JxfwGrade>): List<String> =
        grades
            .flatMap { listOf(it.category.trim(), it.studyMode.trim()) }
            .filter { it.isNotEmpty() }
            .distinct()

    /** 按排除键与排除类别过滤成绩列表。 */
    fun filterGrades(
        grades: List<JxfwGrade>,
        excludedKeys: Set<String> = emptySet(),
        excludedCategories: Set<String> = emptySet(),
    ): List<JxfwGrade> {
        if (excludedKeys.isEmpty() && excludedCategories.isEmpty()) return grades
        return grades.filter { g ->
            g.filterKey !in excludedKeys &&
                (g.category.isBlank() || g.category !in excludedCategories) &&
                (g.studyMode.isBlank() || g.studyMode !in excludedCategories)
        }
    }

    /** 汇总成绩列表的总学分、已修学分、参评绩点学分、学分加权均绩与课程数量（自动跳过缓考、未出分与已替代记录）。 */
    @JvmOverloads
    fun summarizeGrades(
        grades: List<JxfwGrade>,
        excludedKeys: Set<String> = emptySet(),
        excludedCategories: Set<String> = emptySet(),
        supersededKeys: Set<String> = supersededGradeKeys(grades),
        scale: GpaScale = GpaScale.GDUT_5,
    ): JxfwGradeSummary {
        val active = filterGrades(grades, excludedKeys, excludedCategories)
        var totalCredits = 0.0
        var earnedCredits = 0.0
        var humanitiesCredits = 0.0
        var naturalScienceCredits = 0.0
        var gpaCredits = 0.0
        var weightedPoints = 0.0
        for (g in active) {
            if (isDeferredGrade(g) || isUngradedGrade(g) || g.filterKey in supersededKeys) continue
            val c = g.credit ?: continue
            if (c <= 0.0) continue
            totalCredits += c
            if (isPassedGrade(g)) {
                earnedCredits += c
                when (g.generalType) {
                    JxfwGeneralCourseType.HUMANITIES -> humanitiesCredits += c
                    JxfwGeneralCourseType.NATURAL_SCIENCE -> naturalScienceCredits += c
                    null -> Unit
                }
            }
            val p = gradeGpa(g, scale) ?: continue
            gpaCredits += c
            weightedPoints += c * p
        }
        val weightedGpa = if (gpaCredits > 0.0) weightedPoints / gpaCredits else null
        return JxfwGradeSummary(
            totalCredits = totalCredits,
            gpaCredits = gpaCredits,
            weightedGpa = weightedGpa,
            count = active.size,
            earnedCredits = earnedCredits,
            humanitiesCredits = humanitiesCredits,
            naturalScienceCredits = naturalScienceCredits,
        )
    }

    /** 计算学分加权百分制均分（自动跳过缓考、未出分、已替代及非数值成绩；无正学分时退回算术均分）。 */
    @JvmOverloads
    fun weightedAverageScore(
        grades: List<JxfwGrade>,
        excludedKeys: Set<String> = emptySet(),
        excludedCategories: Set<String> = emptySet(),
        supersededKeys: Set<String> = supersededGradeKeys(grades),
    ): Double? {
        val active = filterGrades(grades, excludedKeys, excludedCategories)
        var weightedSum = 0.0
        var creditSum = 0.0
        var plainSum = 0.0
        var plainCount = 0
        for (g in active) {
            if (isDeferredGrade(g) || isUngradedGrade(g) || g.filterKey in supersededKeys) continue
            val numeric =
                g.score
                    .trim()
                    .toDoubleOrNull()
                    ?.takeIf { it.isFinite() } ?: continue
            plainSum += numeric
            plainCount += 1
            val c = g.credit
            if (c != null && c > 0.0) {
                weightedSum += numeric * c
                creditSum += c
            }
        }
        if (creditSum > 0.0) return weightedSum / creditSum
        return if (plainCount > 0) plainSum / plainCount else null
    }

    /**
     * 按学年学期升序计算各学期的学期均绩、累计均绩与学分趋势（遵循培养方案分组与已替代记录排除规则）。
     */
    @JvmOverloads
    fun summarizeTermTrends(
        grades: List<JxfwGrade>,
        planCourseCodes: Collection<String> = emptyList(),
        excludedKeys: Set<String> = emptySet(),
        excludedCategories: Set<String> = emptySet(),
        supersededKeys: Set<String> = supersededGradeKeys(grades),
        scale: GpaScale = GpaScale.GDUT_5,
    ): List<JxfwTermGpaTrendPoint> {
        val scoped =
            if (planCourseCodes.isNotEmpty()) {
                val counted = countedGradeKeys(planCourseCodes, grades)
                grades.filter { it.filterKey in counted }
            } else {
                grades
            }
        val active = filterGrades(scoped, excludedKeys, excludedCategories)
        val byTerm =
            active
                .filter { it.term.trim().isNotEmpty() }
                .groupBy { it.term.trim() }
        if (byTerm.isEmpty()) return emptyList()

        val sortedTerms = byTerm.keys.sorted()
        val points = ArrayList<JxfwTermGpaTrendPoint>(sortedTerms.size)
        var cumulativeCredits = 0.0
        var cumulativeWeightedPoints = 0.0

        for (term in sortedTerms) {
            var termCredits = 0.0
            var termWeightedPoints = 0.0
            var termCount = 0
            for (g in byTerm[term].orEmpty()) {
                if (isDeferredGrade(g) || isUngradedGrade(g) || g.filterKey in supersededKeys) continue
                val c = g.credit ?: continue
                if (c <= 0.0) continue
                val p = gradeGpa(g, scale) ?: continue
                termCredits += c
                termWeightedPoints += c * p
                termCount += 1
            }
            if (termCredits <= 0.0) continue
            cumulativeCredits += termCredits
            cumulativeWeightedPoints += termWeightedPoints
            points +=
                JxfwTermGpaTrendPoint(
                    term = term,
                    termGpa = termWeightedPoints / termCredits,
                    cumulativeGpa = cumulativeWeightedPoints / cumulativeCredits,
                    termCredits = termCredits,
                    cumulativeCredits = cumulativeCredits,
                    courseCount = termCount,
                )
        }
        return points
    }

    /**
     * 纯内存叠加模拟改分与临时计划课程，不修改输入列表中的任何官方成绩对象。
     */
    fun applySimulation(
        grades: List<JxfwGrade>,
        scoreOverrides: Map<String, String> = emptyMap(),
        hypotheticals: List<JxfwHypotheticalGrade> = emptyList(),
    ): List<JxfwGrade> {
        if (scoreOverrides.isEmpty() && hypotheticals.isEmpty()) return grades
        val overridden =
            if (scoreOverrides.isEmpty()) {
                grades
            } else {
                grades.map { grade ->
                    val rawOverride = scoreOverrides[grade.filterKey]?.trim()
                    if (rawOverride.isNullOrEmpty()) {
                        grade
                    } else {
                        val derivedGpa = deriveGpaFromScore(rawOverride, GpaScale.GDUT_5)
                        grade.copy(
                            score = rawOverride,
                            gpa = derivedGpa ?: grade.gpa,
                            unevaluated = false,
                            status = if (isDeferredGrade(grade)) "" else grade.status,
                            examType = if (grade.examType.contains("缓考")) "" else grade.examType,
                        )
                    }
                }
            }
        if (hypotheticals.isEmpty()) return overridden
        return overridden + hypotheticals.map { it.toJxfwGrade() }
    }

    /**
     * 计算在后续 [plannedCredits] 学分中需达到的平均绩点，以使总均绩达到 [targetGpa]。
     */
    @JvmOverloads
    fun solveTargetGpa(
        currentGpaCredits: Double,
        currentWeightedGpa: Double?,
        targetGpa: Double,
        plannedCredits: Double,
        scale: GpaScale = GpaScale.GDUT_5,
    ): JxfwTargetGpaResult {
        val maxScale = scale.maxValue
        if (
            !targetGpa.isFinite() ||
            !plannedCredits.isFinite() ||
            plannedCredits <= 0.0 ||
            targetGpa < 0.0 ||
            targetGpa > maxScale
        ) {
            return JxfwTargetGpaResult(
                status = JxfwTargetGpaResult.Status.INVALID_INPUT,
                requiredGpa = null,
                maxScaleGpa = maxScale,
            )
        }
        val effectiveCredits = if (currentGpaCredits > 0.0 && currentWeightedGpa != null && currentWeightedGpa.isFinite()) currentGpaCredits else 0.0
        val currentPoints = if (effectiveCredits > 0.0) effectiveCredits * (currentWeightedGpa ?: 0.0) else 0.0
        val required = (targetGpa * (effectiveCredits + plannedCredits) - currentPoints) / plannedCredits
        return when {
            required <= 1e-9 -> {
                JxfwTargetGpaResult(
                    status = JxfwTargetGpaResult.Status.ALREADY_MET,
                    requiredGpa = 0.0,
                    maxScaleGpa = maxScale,
                )
            }

            required > maxScale + 1e-9 -> {
                JxfwTargetGpaResult(
                    status = JxfwTargetGpaResult.Status.IMPOSSIBLE,
                    requiredGpa = required,
                    maxScaleGpa = maxScale,
                )
            }

            else -> {
                JxfwTargetGpaResult(
                    status = JxfwTargetGpaResult.Status.ACHIEVABLE,
                    requiredGpa = required.coerceIn(0.0, maxScale),
                    maxScaleGpa = maxScale,
                )
            }
        }
    }

    /** 官方成绩单口径：公共选修课即使不在培养方案内也会计入。 */
    const val ELECTIVE_CATEGORY = "公共选修课"

    /** 培养方案拉取失败后的重试冷却（天）。 */
    const val PLAN_RETRY_COOLDOWN_DAYS = 7L

    /**
     * 官方成绩单口径下「计入汇总」的课程 [JxfwGrade.filterKey] 集合。
     *
     * 教务官方成绩单只统计当前专业培养方案内的课程，外加跨专业通用的公共选修课；
     * 未通过 / 0 分 / 未出分的行没有绩点，自然不计入；同一门课重修或跨学期修读多次时，
     * 官方只取绩点最高的那一次（并列时取学期较新的一次），因此这里返回的是「被计入的那一行」。
     *
     * 旧口径（按学籍异动 + 转专业前学期 + 课程性质推断）已实测会误判 3 门，故整体废弃。
     */
    fun countedGradeKeys(
        planCourseCodes: Collection<String>,
        grades: List<JxfwGrade>,
    ): Set<String> {
        val planCodes = planCourseCodes.mapTo(HashSet()) { it.trim() }
        val candidates =
            grades.filter { g ->
                val code = g.code.trim()
                val inPlan = code.isNotEmpty() && code in planCodes
                val isElective = g.category.trim() == ELECTIVE_CATEGORY
                (inPlan || isElective) && (g.gpa ?: 0.0) > 0.0
            }
        if (candidates.isEmpty()) return emptySet()
        val best =
            candidates
                .groupBy { it.code.trim().ifEmpty { it.name.trim() } }
                .values
                .mapTo(HashSet()) { group ->
                    group.maxWith(compareBy<JxfwGrade> { it.gpa ?: 0.0 }.thenBy { it.term }).filterKey
                }
        // 按原始成绩顺序保序输出，调用方拿去过滤时不会打乱展示顺序。
        return grades.filter { it.filterKey in best }.mapTo(LinkedHashSet()) { it.filterKey }
    }

    /**
     * 「转专业前」课程的 [JxfwGrade.filterKey] 集合：不在当前专业培养方案内、且不是公共选修课的课程。
     *
     * 当前专业方案里没有、又不是跨专业通用的公共选修课，只可能是转专业（或大类分专业）之前在原专业修的。
     * 判定只看方案命中与课程类别，不依赖学籍异动记录；方案为空（抓不到）时返回空集，调用方不分组。
     */
    fun preTransferGradeKeys(
        planCourseCodes: Collection<String>,
        grades: List<JxfwGrade>,
    ): Set<String> {
        if (planCourseCodes.isEmpty()) return emptySet()
        val planCodes = planCourseCodes.mapTo(HashSet()) { it.trim() }
        return grades
            .filter { g ->
                val code = g.code.trim()
                val inPlan = code.isNotEmpty() && code in planCodes
                val isElective = g.category.trim() == ELECTIVE_CATEGORY
                !inPlan && !isElective
            }.mapTo(LinkedHashSet()) { it.filterKey }
    }

    /**
     * 是否需要（重新）拉取培养方案课程明细。
     *
     * 静默、克制：平时不动，只在方案可能变了（转专业 / 大类分专业）或一年一次的新学年培养方案更新时拉。
     * 判断顺序：
     * 1. [currentPlanId] 为空 → false（无法判定，保持缓存）；
     * 2. 距上次尝试不足 [PLAN_RETRY_COOLDOWN_DAYS] 天 → false（失败后不重试风暴）；
     * 3. [cachedPlanId] 与 [currentPlanId] 不同 → true（方案变了，要立刻重拉）；
     * 4. [lastFetchedAt] 为 null（从未成功）→ true；
     * 5. 今天早于当年 9 月 15 日 → false；
     * 6. 否则仅当 [lastFetchedAt] 早于当年 9 月 1 日才 true（一年一次）。
     */
    fun shouldFetchPlan(
        cachedPlanId: String,
        currentPlanId: String,
        lastFetchedAt: LocalDate?,
        lastAttemptAt: LocalDate?,
        today: LocalDate,
    ): Boolean {
        if (currentPlanId.isBlank()) return false
        if (lastAttemptAt != null && today.isBefore(lastAttemptAt.plusDays(PLAN_RETRY_COOLDOWN_DAYS))) return false
        if (cachedPlanId != currentPlanId) return true
        if (lastFetchedAt == null) return true
        if (today.isBefore(LocalDate.of(today.year, 9, 15))) return false
        return lastFetchedAt.isBefore(LocalDate.of(today.year, 9, 1))
    }

    /** 学年学期代码转中文标签："202601" → "2026-2027 第一学期"，未知格式原样返回。 */
    fun termLabel(termCode: String): String {
        val trimmed = termCode.trim()
        if (trimmed.length != 6) return termCode
        val year = trimmed.substring(0, 4).toIntOrNull() ?: return termCode
        return when (trimmed.substring(4, 6)) {
            "01" -> "$year-${year + 1} 第一学期"
            "02" -> "$year-${year + 1} 第二学期"
            else -> termCode
        }
    }
}
