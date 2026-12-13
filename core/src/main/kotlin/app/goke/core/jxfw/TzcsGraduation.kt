package app.goke.core.jxfw

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 大学体测毕业总分评估状态（依据《国家学生体质健康标准（2014年修订）》：
 * 毕业总分 = 大一~大三平均分 × 50% + 大四学年总分 × 50%，达 50.0 分方可毕业，60.0 分为及格）。
 */
enum class TzcsGraduationStatus {
    /** 暂无任何学年成绩。 */
    NO_DATA,

    /** 全部 4 学年已出分：优秀（>= 90）。 */
    FINAL_EXCELLENT,

    /** 全部 4 学年已出分：良好（>= 80）。 */
    FINAL_GOOD,

    /** 全部 4 学年已出分：及格（>= 60）。 */
    FINAL_PASS,

    /** 全部 4 学年已出分：已达毕业线（>= 50）但未达及格线（< 60）。 */
    FINAL_GRAD_ONLY,

    /** 全部 4 学年已出分：未达 50 分毕业线。 */
    FINAL_FAIL,

    /** 已有成绩的加权贡献已 >= 50.0 分，即使剩余学年得 0 分也可稳过毕业线。 */
    SAFE_GRADUATED,

    /** 剩余学年均分 <= 60.0 分即可达毕业线，进度稳健。 */
    COMFORTABLE,

    /** 剩余学年均分需在 (60.0, 80.0] 分区间，需认真准备。 */
    MODERATE,

    /** 剩余学年均分需在 (80.0, 100.0] 分区间，压力较大。 */
    HIGH_RISK,

    /** 剩余学年均分需 > 100.0 分（须争取附加分或难以单靠常规项补齐）。 */
    CRITICAL,
}

/** 毕业体测总分预估结果。 */
data class TzcsGraduationEstimate(
    /** 四学年成绩槽位：[大一, 大二, 大三, 大四]，未测或未填为 null。 */
    val yearScores: List<Double?>,
    /** 已记录学年数（0..4）。 */
    val recordedCount: Int,
    /** 剩余待测学年数（0..4）。 */
    val remainingCount: Int,
    /** 大一~大三已有成绩的算术平均分（无记录时为 null）。 */
    val lowerAvg: Double?,
    /** 大四成绩（未记录时为 null）。 */
    val seniorScore: Double?,
    /** 当前已锁定的毕业总分加权贡献（按各学年最终权重折算，满分 100+）。 */
    val currentWeightedProgress: Double,
    /** 仅在全部 4 学年均有成绩时非空：最终毕业总分。 */
    val finalScore: Double?,
    /** 剩余每学年（均分口径）至少需要考到的分数以达到 50.0 毕业线；已结清或已稳过时为 0.0。 */
    val neededPerRemainingForGrad: Double,
    /** 剩余每学年（均分口径）至少需要考到的分数以达到 60.0 及格线；已结清或已稳过时为 0.0。 */
    val neededPerRemainingForPass: Double,
    /** 若剩余低年级维持当前大一~大三均分，大四至少需考到的毕业线分数（大四已测或无低年级记录时为 null）。 */
    val neededSeniorIfKeepPaceForGrad: Double?,
    /** 若剩余低年级维持当前大一~大三均分，大四至少需考到的及格线分数（大四已测或无低年级记录时为 null）。 */
    val neededSeniorIfKeepPaceForPass: Double?,
    /** 综合评估状态，用于 UI 映射文案与配色。 */
    val status: TzcsGraduationStatus,
) {
    /** 是否仅剩大四最后一次体测。 */
    val isOnlySeniorRemaining: Boolean
        get() = remainingCount == 1 && seniorScore == null
}

/**
 * 大学体测毕业成绩预估器（纯函数）。
 *
 * 规则：毕业总分 = (大一 + 大二 + 大三) / 3 × 50% + 大四 × 50%。
 * - 毕业红线：>= 50.0 分（< 50.0 按结业或肄业处理）
 * - 及格线：>= 60.0 分；良好：>= 80.0 分；优秀：>= 90.0 分
 */
object TzcsGraduationEstimator {
    const val GRADUATION_THRESHOLD = 50.0
    const val PASS_THRESHOLD = 60.0
    const val GOOD_THRESHOLD = 80.0
    const val EXCELLENT_THRESHOLD = 90.0

    /**
     * 将已拉取的历年体测报告映射为 `[大一, 大二, 大三, 大四]` 四个槽位。
     *
     * 优先按学号入学年份（如 `3122...` -> 2022）对齐；无法推断时按已出分学年升序依次填入前 N 个槽位。
     */
    fun scoresFromReports(
        reports: List<TzcsYearReport>,
        studentNo: String? = null,
    ): List<Double?> {
        val valid =
            reports
                .mapNotNull { r ->
                    val s =
                        r.totalScore
                            .trim()
                            .toDoubleOrNull()
                            ?.takeIf { it.isFinite() && it > 0.0 }
                    if (s != null) r.year to s else null
                }.sortedBy { it.first }

        if (valid.isEmpty()) return listOf(null, null, null, null)

        val slots = MutableList<Double?>(4) { null }
        val entryYear = inferEntryYear(studentNo ?: reports.firstOrNull { it.studentNo.isNotBlank() }?.studentNo)
        if (entryYear != null && valid.all { (y, _) -> y - entryYear in 0..3 }) {
            for ((y, score) in valid) {
                slots[y - entryYear] = score
            }
            return slots
        }

        val recent = valid.takeLast(4)
        recent.forEachIndexed { idx, (_, score) ->
            slots[idx] = score
        }
        return slots
    }

    /** 根据 4 学年槽位 `[大一, 大二, 大三, 大四]` 计算毕业总分预估与建议状态。 */
    fun estimate(rawYearScores: List<Double?>): TzcsGraduationEstimate {
        val slots = List(4) { i -> rawYearScores.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 } }
        val lower = slots.subList(0, 3)
        val recordedLower = lower.filterNotNull()
        val senior = slots[3]

        val recordedCount = recordedLower.size + (if (senior != null) 1 else 0)
        val remainingLowerCount = 3 - recordedLower.size
        val remainingCount = 4 - recordedCount
        val lowerAvg = if (recordedLower.isNotEmpty()) round1(recordedLower.average()) else null

        // 当前已锁定加权贡献：每个低年级权重 0.5 / 3，大四权重 0.5
        val securedRaw =
            0.5 * (recordedLower.sum() / 3.0) +
                (if (senior != null) 0.5 * senior else 0.0)
        val currentWeightedProgress = round1(securedRaw)

        if (recordedCount == 0) {
            return TzcsGraduationEstimate(
                yearScores = slots,
                recordedCount = 0,
                remainingCount = 4,
                lowerAvg = null,
                seniorScore = null,
                currentWeightedProgress = 0.0,
                finalScore = null,
                neededPerRemainingForGrad = GRADUATION_THRESHOLD,
                neededPerRemainingForPass = PASS_THRESHOLD,
                neededSeniorIfKeepPaceForGrad = null,
                neededSeniorIfKeepPaceForPass = null,
                status = TzcsGraduationStatus.NO_DATA,
            )
        }

        if (remainingCount == 0) {
            val finalScore = round1(0.5 * recordedLower.average() + 0.5 * senior!!)
            val status =
                when {
                    finalScore >= EXCELLENT_THRESHOLD -> TzcsGraduationStatus.FINAL_EXCELLENT
                    finalScore >= GOOD_THRESHOLD -> TzcsGraduationStatus.FINAL_GOOD
                    finalScore >= PASS_THRESHOLD -> TzcsGraduationStatus.FINAL_PASS
                    finalScore >= GRADUATION_THRESHOLD -> TzcsGraduationStatus.FINAL_GRAD_ONLY
                    else -> TzcsGraduationStatus.FINAL_FAIL
                }
            return TzcsGraduationEstimate(
                yearScores = slots,
                recordedCount = 4,
                remainingCount = 0,
                lowerAvg = lowerAvg,
                seniorScore = round1(senior),
                currentWeightedProgress = finalScore,
                finalScore = finalScore,
                neededPerRemainingForGrad = 0.0,
                neededPerRemainingForPass = 0.0,
                neededSeniorIfKeepPaceForGrad = null,
                neededSeniorIfKeepPaceForPass = null,
                status = status,
            )
        }

        val remainingWeight =
            0.5 * (remainingLowerCount / 3.0) +
                (if (senior == null) 0.5 else 0.0)

        val neededGrad =
            if (securedRaw >= GRADUATION_THRESHOLD - 1e-9) {
                0.0
            } else {
                round1Ceil(max(0.0, (GRADUATION_THRESHOLD - securedRaw) / remainingWeight))
            }
        val neededPass =
            if (securedRaw >= PASS_THRESHOLD - 1e-9) {
                0.0
            } else {
                round1Ceil(max(0.0, (PASS_THRESHOLD - securedRaw) / remainingWeight))
            }

        val keepPaceSeniorGrad: Double?
        val keepPaceSeniorPass: Double?
        if (senior == null && recordedLower.isNotEmpty()) {
            val projectedLowerAvg = recordedLower.average()
            keepPaceSeniorGrad = round1Ceil(max(0.0, 2.0 * GRADUATION_THRESHOLD - projectedLowerAvg))
            keepPaceSeniorPass = round1Ceil(max(0.0, 2.0 * PASS_THRESHOLD - projectedLowerAvg))
        } else {
            keepPaceSeniorGrad = null
            keepPaceSeniorPass = null
        }

        val status =
            when {
                securedRaw >= GRADUATION_THRESHOLD - 1e-9 -> TzcsGraduationStatus.SAFE_GRADUATED
                neededGrad <= PASS_THRESHOLD + 1e-9 -> TzcsGraduationStatus.COMFORTABLE
                neededGrad <= GOOD_THRESHOLD + 1e-9 -> TzcsGraduationStatus.MODERATE
                neededGrad <= 100.0 + 1e-9 -> TzcsGraduationStatus.HIGH_RISK
                else -> TzcsGraduationStatus.CRITICAL
            }

        return TzcsGraduationEstimate(
            yearScores = slots,
            recordedCount = recordedCount,
            remainingCount = remainingCount,
            lowerAvg = lowerAvg,
            seniorScore = senior?.let(::round1),
            currentWeightedProgress = currentWeightedProgress,
            finalScore = null,
            neededPerRemainingForGrad = neededGrad,
            neededPerRemainingForPass = neededPass,
            neededSeniorIfKeepPaceForGrad = keepPaceSeniorGrad,
            neededSeniorIfKeepPaceForPass = keepPaceSeniorPass,
            status = status,
        )
    }

    /** 从广工 10 位本科生学号（如 `3122001234` / `3223005678`）推断入学年份。 */
    internal fun inferEntryYear(studentNo: String?): Int? {
        val cleaned = studentNo?.trim().orEmpty()
        if (cleaned.length == 10 && cleaned.all { it.isDigit() } && (cleaned.startsWith("31") || cleaned.startsWith("32"))) {
            val yy = cleaned.substring(2, 4).toIntOrNull() ?: return null
            val year = 2000 + yy
            if (year in 2015..2040) return year
        }
        return null
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0

    private fun round1Ceil(v: Double): Double = ceil(v * 10.0 - 1e-9) / 10.0
}
