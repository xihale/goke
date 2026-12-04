package app.goke.core.jxfw

import java.math.BigDecimal
import java.math.RoundingMode

/** 单条待评/已评教师课程记录（对应 `xswjxx!getTeaDataList.action` 行）。 */
data class EvalItem(
    val pdm: String,
    val wjdm: String,
    val term: String,
    val targetType: String,
    val evalType: String,
    val targetId: String,
    val targetCode: String,
    val teacherName: String,
    val coursePlatformId: String,
    val courseName: String,
    val linkCode: String,
    val linkName: String,
    val scheduleType: String,
    val requireImpression: Boolean,
    val minScoreForReason: Int?,
    val maxScoreForReason: Int?,
    val impressionRatio: String,
    val impressionLabel: String,
    val hasComment: Boolean,
    val commentLabel: String,
    val questionnaireType: String,
    val surveyIndicator: String,
    val evaluatedCount: Int,
    val evaluated: Boolean,
)

/** 单个问卷选项（对应 `wtxm`）。 */
data class EvalOption(
    val id: String,
    val questionId: String,
    val order: Int,
    val label: String,
    val ratio: Int,
)

/** 单个问卷问题（对应 `wt`）。 */
data class EvalQuestion(
    val id: String,
    val number: String,
    val title: String,
    val type: String,
    val weight: Double,
    val options: List<EvalOption>,
)

/** 已加载的单门课程评教问卷。 */
data class EvalForm(
    val item: EvalItem,
    val questions: List<EvalQuestion>,
)

/** 一键评教档位预设（按选项序 / 分值比例选取）。 */
enum class EvalPreset(
    val targetRatio: Int,
    val impressionDefault: Int,
) {
    EXCELLENT(targetRatio = 100, impressionDefault = 98),
    GOOD(targetRatio = 80, impressionDefault = 85),
    AVERAGE(targetRatio = 60, impressionDefault = 70),
}

/** 单门课程评教提交载荷。 */
data class EvalSubmission(
    val item: EvalItem,
    val selectedOptionIds: Map<String, String>,
    val impressionScore: Int? = null,
    val comment: String = "",
    val scoreReason: String = "",
)

/** 一键批量评教结果。 */
data class EvalBatchResult(
    val submitted: Int,
    val failed: Int,
    val errors: List<Pair<String, String>> = emptyList(),
)

/** 评教纯逻辑：预设答题、分数计算与评分说明校验。 */
object EvalLogic {
    /** 按档位为问卷生成每题默认选中项（`questionId -> optionId`）。 */
    fun buildPresetAnswers(
        form: EvalForm,
        preset: EvalPreset,
    ): Map<String, String> =
        buildMap {
            for (q in form.questions) {
                val chosen = pickOption(q.options, preset.targetRatio) ?: continue
                put(q.id, chosen.id)
            }
        }

    /** 选取最接近目标分值比例的选项（同距优先较高项）。 */
    fun pickOption(
        options: List<EvalOption>,
        targetRatio: Int,
    ): EvalOption? {
        if (options.isEmpty()) return null
        return options.minWithOrNull(
            compareBy<EvalOption> { kotlin.math.abs(it.ratio - targetRatio) }
                .thenByDescending { it.ratio }
                .thenByDescending { it.order },
        )
    }

    /** 计算单题得分（与教务前端 `(fz * fzbl / 100).toFixed(2)` 一致）。 */
    fun questionScore(
        weight: Double,
        ratio: Int,
    ): BigDecimal =
        BigDecimal
            .valueOf(weight)
            .multiply(BigDecimal.valueOf(ratio.toLong()))
            .divide(BigDecimal.valueOf(100L), 2, RoundingMode.HALF_UP)

    /** 计算整份问卷当前总分。 */
    fun computeScore(
        form: EvalForm,
        selectedOptionIds: Map<String, String>,
    ): Double {
        var total = BigDecimal.ZERO
        for (q in form.questions) {
            val optId = selectedOptionIds[q.id] ?: continue
            val opt = q.options.firstOrNull { it.id == optId } ?: continue
            total = total.add(questionScore(q.weight, opt.ratio))
        }
        return total.setScale(2, RoundingMode.HALF_UP).toDouble()
    }

    /** 是否已为全部问题选择了选项。 */
    fun isComplete(
        form: EvalForm,
        selectedOptionIds: Map<String, String>,
    ): Boolean = form.questions.isNotEmpty() && form.questions.all { q -> selectedOptionIds[q.id] != null }

    /**
     * 与教务前端校验一致：当同时配置了最低/最高说明阈值且总分低于最低阈值时必填 `pfsm`。
     */
    fun requiresScoreReason(
        item: EvalItem,
        score: Double,
    ): Boolean {
        val min = item.minScoreForReason ?: return false
        if (item.maxScoreForReason == null) return false
        return score.toInt() < min
    }
}
