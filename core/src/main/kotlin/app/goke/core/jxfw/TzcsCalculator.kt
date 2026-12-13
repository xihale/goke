package app.goke.core.jxfw

import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** 体测性别。 */
enum class TzcsGender {
    MALE,
    FEMALE,
}

/** 大学年级（《国家学生体质健康标准（2014年修订）》中大一/大二同标准，大三/大四同标准）。 */
enum class TzcsGradeLevel {
    FRESHMAN,
    SOPHOMORE,
    JUNIOR,
    SENIOR,
    ;

    val isUpperClass: Boolean
        get() = this == JUNIOR || this == SENIOR
}

/** 体测成绩评定等级。 */
enum class TzcsRating {
    EXCELLENT,
    GOOD,
    PASS,
    FAIL,
}

/** 大学体测 7 项标准指标及权重（总权重 1.0）。 */
enum class TzcsMetric(
    val weight: Double,
) {
    BMI(0.15),
    VITAL_CAPACITY(0.15),
    SPRINT_50M(0.20),
    SIT_AND_REACH(0.10),
    STANDING_LONG_JUMP(0.10),
    STRENGTH(0.10),
    ENDURANCE(0.20),
}

/** 体测成绩计算器输入（未填项为 null）。 */
data class TzcsCalcInput(
    val gender: TzcsGender = TzcsGender.MALE,
    val gradeLevel: TzcsGradeLevel = TzcsGradeLevel.FRESHMAN,
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val vitalCapacityMl: Double? = null,
    val sprint50mSec: Double? = null,
    val sitAndReachCm: Double? = null,
    val standingLongJumpCm: Double? = null,
    val strengthCount: Int? = null,
    val enduranceSec: Int? = null,
)

/** 单项计算结果。 */
data class TzcsCalcItemResult(
    val metric: TzcsMetric,
    val weight: Double,
    val score: Int?,
    val rating: TzcsRating?,
    val weightedScore: Double,
    val bonusScore: Int,
)

/** 体测总分计算结果。 */
data class TzcsCalcResult(
    val bmi: Double?,
    val items: List<TzcsCalcItemResult>,
    val completedCount: Int,
    val standardScore: Double,
    val bonusScore: Int,
    val totalScore: Double,
    val rating: TzcsRating?,
)

/**
 * 《国家学生体质健康标准（2014年修订）》大学版纯函数计算器。
 *
 * - 支持大一/大二、大三/大四两组标准及男女生全 7 项评分。
 * - 支持附加分计算（男生：引体向上、1000米跑；女生：1分钟仰卧起坐、800米跑；单项上限 +10，总附加分上限 +20）。
 * - 总分 = 标准分（各项分数 × 权重之和，满分 100）+ 附加分（满分 20），最高 120 分。
 */
object TzcsCalculator {
    private const val MAX_TOTAL_BONUS = 20

    private data class Step(
        val threshold: Double,
        val score: Int,
    )

    // ─── 肺活量 (ml)，越大越好 ──────────────────────────────────────────────────

    private val VITAL_MALE_LOWER =
        listOf(
            Step(5040.0, 100),
            Step(4920.0, 95),
            Step(4800.0, 90),
            Step(4550.0, 85),
            Step(4300.0, 80),
            Step(4180.0, 78),
            Step(4060.0, 76),
            Step(3940.0, 74),
            Step(3820.0, 72),
            Step(3700.0, 70),
            Step(3580.0, 68),
            Step(3460.0, 66),
            Step(3340.0, 64),
            Step(3220.0, 62),
            Step(3100.0, 60),
            Step(2940.0, 50),
            Step(2780.0, 40),
            Step(2620.0, 30),
            Step(2460.0, 20),
            Step(2300.0, 10),
        )

    private val VITAL_MALE_UPPER =
        listOf(
            Step(5140.0, 100),
            Step(5020.0, 95),
            Step(4900.0, 90),
            Step(4650.0, 85),
            Step(4400.0, 80),
            Step(4280.0, 78),
            Step(4160.0, 76),
            Step(4040.0, 74),
            Step(3920.0, 72),
            Step(3800.0, 70),
            Step(3680.0, 68),
            Step(3560.0, 66),
            Step(3440.0, 64),
            Step(3320.0, 62),
            Step(3200.0, 60),
            Step(3030.0, 50),
            Step(2860.0, 40),
            Step(2690.0, 30),
            Step(2520.0, 20),
            Step(2350.0, 10),
        )

    private val VITAL_FEMALE_LOWER =
        listOf(
            Step(3400.0, 100),
            Step(3350.0, 95),
            Step(3300.0, 90),
            Step(3150.0, 85),
            Step(3000.0, 80),
            Step(2900.0, 78),
            Step(2800.0, 76),
            Step(2700.0, 74),
            Step(2600.0, 72),
            Step(2500.0, 70),
            Step(2400.0, 68),
            Step(2300.0, 66),
            Step(2200.0, 64),
            Step(2100.0, 62),
            Step(2000.0, 60),
            Step(1960.0, 50),
            Step(1920.0, 40),
            Step(1880.0, 30),
            Step(1840.0, 20),
            Step(1800.0, 10),
        )

    private val VITAL_FEMALE_UPPER =
        listOf(
            Step(3450.0, 100),
            Step(3400.0, 95),
            Step(3350.0, 90),
            Step(3200.0, 85),
            Step(3050.0, 80),
            Step(2950.0, 78),
            Step(2850.0, 76),
            Step(2750.0, 74),
            Step(2650.0, 72),
            Step(2550.0, 70),
            Step(2450.0, 68),
            Step(2350.0, 66),
            Step(2250.0, 64),
            Step(2150.0, 62),
            Step(2050.0, 60),
            Step(2010.0, 50),
            Step(1970.0, 40),
            Step(1930.0, 30),
            Step(1890.0, 20),
            Step(1850.0, 10),
        )

    // ─── 50米跑 (s)，越小越好 ────────────────────────────────────────────────────

    private val SPRINT_MALE_LOWER =
        listOf(
            Step(6.7, 100),
            Step(6.8, 95),
            Step(6.9, 90),
            Step(7.0, 85),
            Step(7.1, 80),
            Step(7.3, 78),
            Step(7.5, 76),
            Step(7.7, 74),
            Step(7.9, 72),
            Step(8.1, 70),
            Step(8.3, 68),
            Step(8.5, 66),
            Step(8.7, 64),
            Step(8.9, 62),
            Step(9.1, 60),
            Step(9.3, 50),
            Step(9.5, 40),
            Step(9.7, 30),
            Step(9.9, 20),
            Step(10.1, 10),
        )

    private val SPRINT_MALE_UPPER =
        listOf(
            Step(6.6, 100),
            Step(6.7, 95),
            Step(6.8, 90),
            Step(6.9, 85),
            Step(7.0, 80),
            Step(7.2, 78),
            Step(7.4, 76),
            Step(7.6, 74),
            Step(7.8, 72),
            Step(8.0, 70),
            Step(8.2, 68),
            Step(8.4, 66),
            Step(8.6, 64),
            Step(8.8, 62),
            Step(9.0, 60),
            Step(9.2, 50),
            Step(9.4, 40),
            Step(9.6, 30),
            Step(9.8, 20),
            Step(10.0, 10),
        )

    private val SPRINT_FEMALE_LOWER =
        listOf(
            Step(7.5, 100),
            Step(7.6, 95),
            Step(7.7, 90),
            Step(8.0, 85),
            Step(8.3, 80),
            Step(8.5, 78),
            Step(8.7, 76),
            Step(8.9, 74),
            Step(9.1, 72),
            Step(9.3, 70),
            Step(9.5, 68),
            Step(9.7, 66),
            Step(9.9, 64),
            Step(10.1, 62),
            Step(10.3, 60),
            Step(10.5, 50),
            Step(10.7, 40),
            Step(10.9, 30),
            Step(11.1, 20),
            Step(11.3, 10),
        )

    private val SPRINT_FEMALE_UPPER =
        listOf(
            Step(7.4, 100),
            Step(7.5, 95),
            Step(7.6, 90),
            Step(7.9, 85),
            Step(8.2, 80),
            Step(8.4, 78),
            Step(8.6, 76),
            Step(8.8, 74),
            Step(9.0, 72),
            Step(9.2, 70),
            Step(9.4, 68),
            Step(9.6, 66),
            Step(9.8, 64),
            Step(10.0, 62),
            Step(10.2, 60),
            Step(10.4, 50),
            Step(10.6, 40),
            Step(10.8, 30),
            Step(11.0, 20),
            Step(11.2, 10),
        )

    // ─── 坐位体前屈 (cm)，越大越好 ──────────────────────────────────────────────

    private val SIT_REACH_MALE_LOWER =
        listOf(
            Step(24.9, 100),
            Step(23.1, 95),
            Step(21.3, 90),
            Step(19.5, 85),
            Step(17.7, 80),
            Step(16.3, 78),
            Step(14.9, 76),
            Step(13.5, 74),
            Step(12.1, 72),
            Step(10.7, 70),
            Step(9.3, 68),
            Step(7.9, 66),
            Step(6.5, 64),
            Step(5.1, 62),
            Step(3.7, 60),
            Step(2.7, 50),
            Step(1.7, 40),
            Step(0.7, 30),
            Step(-0.3, 20),
            Step(-1.3, 10),
        )

    private val SIT_REACH_MALE_UPPER =
        listOf(
            Step(25.1, 100),
            Step(23.3, 95),
            Step(21.5, 90),
            Step(19.9, 85),
            Step(18.2, 80),
            Step(16.8, 78),
            Step(15.4, 76),
            Step(14.0, 74),
            Step(12.6, 72),
            Step(11.2, 70),
            Step(9.8, 68),
            Step(8.4, 66),
            Step(7.0, 64),
            Step(5.6, 62),
            Step(4.2, 60),
            Step(3.2, 50),
            Step(2.2, 40),
            Step(1.2, 30),
            Step(0.2, 20),
            Step(-0.8, 10),
        )

    private val SIT_REACH_FEMALE_LOWER =
        listOf(
            Step(25.8, 100),
            Step(24.0, 95),
            Step(22.2, 90),
            Step(20.6, 85),
            Step(19.0, 80),
            Step(17.7, 78),
            Step(16.4, 76),
            Step(15.1, 74),
            Step(13.8, 72),
            Step(12.5, 70),
            Step(11.2, 68),
            Step(9.9, 66),
            Step(8.6, 64),
            Step(7.3, 62),
            Step(6.0, 60),
            Step(5.2, 50),
            Step(4.4, 40),
            Step(3.6, 30),
            Step(2.8, 20),
            Step(2.0, 10),
        )

    private val SIT_REACH_FEMALE_UPPER =
        listOf(
            Step(26.3, 100),
            Step(24.4, 95),
            Step(22.4, 90),
            Step(21.0, 85),
            Step(19.5, 80),
            Step(18.2, 78),
            Step(16.9, 76),
            Step(15.6, 74),
            Step(14.3, 72),
            Step(13.0, 70),
            Step(11.7, 68),
            Step(10.4, 66),
            Step(9.1, 64),
            Step(7.8, 62),
            Step(6.5, 60),
            Step(5.7, 50),
            Step(4.9, 40),
            Step(4.1, 30),
            Step(3.3, 20),
            Step(2.5, 10),
        )

    // ─── 立定跳远 (cm)，越大越好 ────────────────────────────────────────────────

    private val JUMP_MALE_LOWER =
        listOf(
            Step(273.0, 100),
            Step(268.0, 95),
            Step(263.0, 90),
            Step(256.0, 85),
            Step(248.0, 80),
            Step(244.0, 78),
            Step(240.0, 76),
            Step(236.0, 74),
            Step(232.0, 72),
            Step(228.0, 70),
            Step(224.0, 68),
            Step(220.0, 66),
            Step(216.0, 64),
            Step(212.0, 62),
            Step(208.0, 60),
            Step(203.0, 50),
            Step(198.0, 40),
            Step(193.0, 30),
            Step(188.0, 20),
            Step(183.0, 10),
        )

    private val JUMP_MALE_UPPER =
        listOf(
            Step(275.0, 100),
            Step(270.0, 95),
            Step(265.0, 90),
            Step(258.0, 85),
            Step(250.0, 80),
            Step(246.0, 78),
            Step(242.0, 76),
            Step(238.0, 74),
            Step(234.0, 72),
            Step(230.0, 70),
            Step(226.0, 68),
            Step(222.0, 66),
            Step(218.0, 64),
            Step(214.0, 62),
            Step(210.0, 60),
            Step(205.0, 50),
            Step(200.0, 40),
            Step(195.0, 30),
            Step(190.0, 20),
            Step(185.0, 10),
        )

    private val JUMP_FEMALE_LOWER =
        listOf(
            Step(207.0, 100),
            Step(201.0, 95),
            Step(195.0, 90),
            Step(188.0, 85),
            Step(181.0, 80),
            Step(178.0, 78),
            Step(175.0, 76),
            Step(172.0, 74),
            Step(169.0, 72),
            Step(166.0, 70),
            Step(163.0, 68),
            Step(160.0, 66),
            Step(157.0, 64),
            Step(154.0, 62),
            Step(151.0, 60),
            Step(146.0, 50),
            Step(141.0, 40),
            Step(136.0, 30),
            Step(131.0, 20),
            Step(126.0, 10),
        )

    private val JUMP_FEMALE_UPPER =
        listOf(
            Step(208.0, 100),
            Step(202.0, 95),
            Step(196.0, 90),
            Step(189.0, 85),
            Step(182.0, 80),
            Step(179.0, 78),
            Step(176.0, 76),
            Step(173.0, 74),
            Step(170.0, 72),
            Step(167.0, 70),
            Step(164.0, 68),
            Step(161.0, 66),
            Step(158.0, 64),
            Step(155.0, 62),
            Step(152.0, 60),
            Step(147.0, 50),
            Step(142.0, 40),
            Step(137.0, 30),
            Step(132.0, 20),
            Step(127.0, 10),
        )

    // ─── 引体向上 (男, 次) / 1分钟仰卧起坐 (女, 次)，越大越好 ────────────────────

    private val PULLUP_MALE_LOWER =
        listOf(
            Step(19.0, 100),
            Step(18.0, 95),
            Step(17.0, 90),
            Step(16.0, 85),
            Step(15.0, 80),
            Step(14.0, 76),
            Step(13.0, 72),
            Step(12.0, 68),
            Step(11.0, 64),
            Step(10.0, 60),
            Step(9.0, 50),
            Step(8.0, 40),
            Step(7.0, 30),
            Step(6.0, 20),
            Step(5.0, 10),
        )

    private val PULLUP_MALE_UPPER =
        listOf(
            Step(20.0, 100),
            Step(19.0, 95),
            Step(18.0, 90),
            Step(17.0, 85),
            Step(16.0, 80),
            Step(15.0, 76),
            Step(14.0, 72),
            Step(13.0, 68),
            Step(12.0, 64),
            Step(11.0, 60),
            Step(10.0, 50),
            Step(9.0, 40),
            Step(8.0, 30),
            Step(7.0, 20),
            Step(6.0, 10),
        )

    private val SITUP_FEMALE_LOWER =
        listOf(
            Step(56.0, 100),
            Step(54.0, 95),
            Step(52.0, 90),
            Step(49.0, 85),
            Step(46.0, 80),
            Step(44.0, 78),
            Step(42.0, 76),
            Step(40.0, 74),
            Step(38.0, 72),
            Step(36.0, 70),
            Step(34.0, 68),
            Step(32.0, 66),
            Step(30.0, 64),
            Step(28.0, 62),
            Step(26.0, 60),
            Step(24.0, 50),
            Step(22.0, 40),
            Step(20.0, 30),
            Step(18.0, 20),
            Step(16.0, 10),
        )

    private val SITUP_FEMALE_UPPER =
        listOf(
            Step(57.0, 100),
            Step(55.0, 95),
            Step(53.0, 90),
            Step(50.0, 85),
            Step(47.0, 80),
            Step(45.0, 78),
            Step(43.0, 76),
            Step(41.0, 74),
            Step(39.0, 72),
            Step(37.0, 70),
            Step(35.0, 68),
            Step(33.0, 66),
            Step(31.0, 64),
            Step(29.0, 62),
            Step(27.0, 60),
            Step(25.0, 50),
            Step(23.0, 40),
            Step(21.0, 30),
            Step(19.0, 20),
            Step(17.0, 10),
        )

    // ─── 1000米跑 (男, 秒) / 800米跑 (女, 秒)，越小越好 ──────────────────────────

    private val RUN1000_MALE_LOWER =
        listOf(
            Step(197.0, 100),
            Step(202.0, 95),
            Step(207.0, 90),
            Step(214.0, 85),
            Step(222.0, 80),
            Step(227.0, 78),
            Step(232.0, 76),
            Step(237.0, 74),
            Step(242.0, 72),
            Step(247.0, 70),
            Step(252.0, 68),
            Step(257.0, 66),
            Step(262.0, 64),
            Step(267.0, 62),
            Step(272.0, 60),
            Step(292.0, 50),
            Step(312.0, 40),
            Step(332.0, 30),
            Step(352.0, 20),
            Step(372.0, 10),
        )

    private val RUN1000_MALE_UPPER =
        listOf(
            Step(195.0, 100),
            Step(200.0, 95),
            Step(205.0, 90),
            Step(212.0, 85),
            Step(220.0, 80),
            Step(225.0, 78),
            Step(230.0, 76),
            Step(235.0, 74),
            Step(240.0, 72),
            Step(245.0, 70),
            Step(250.0, 68),
            Step(255.0, 66),
            Step(260.0, 64),
            Step(265.0, 62),
            Step(270.0, 60),
            Step(290.0, 50),
            Step(310.0, 40),
            Step(330.0, 30),
            Step(350.0, 20),
            Step(370.0, 10),
        )

    private val RUN800_FEMALE_LOWER =
        listOf(
            Step(198.0, 100),
            Step(203.0, 95),
            Step(208.0, 90),
            Step(215.0, 85),
            Step(223.0, 80),
            Step(228.0, 78),
            Step(233.0, 76),
            Step(238.0, 74),
            Step(243.0, 72),
            Step(248.0, 70),
            Step(253.0, 68),
            Step(258.0, 66),
            Step(263.0, 64),
            Step(268.0, 62),
            Step(274.0, 60),
            Step(284.0, 50),
            Step(294.0, 40),
            Step(304.0, 30),
            Step(314.0, 20),
            Step(324.0, 10),
        )

    private val RUN800_FEMALE_UPPER =
        listOf(
            Step(196.0, 100),
            Step(201.0, 95),
            Step(206.0, 90),
            Step(213.0, 85),
            Step(221.0, 80),
            Step(226.0, 78),
            Step(231.0, 76),
            Step(236.0, 74),
            Step(241.0, 72),
            Step(246.0, 70),
            Step(251.0, 68),
            Step(256.0, 66),
            Step(261.0, 64),
            Step(266.0, 62),
            Step(272.0, 60),
            Step(282.0, 50),
            Step(292.0, 40),
            Step(302.0, 30),
            Step(312.0, 20),
            Step(322.0, 10),
        )

    // ─── 附加分加分表（超过 100 分基准的差值）──────────────────────────────────

    // 男生引体向上：超出 100 分基准的次数 -> 附加分 (1..10)
    private val BONUS_PULLUP_EXTRA =
        listOf(
            Step(10.0, 10),
            Step(9.0, 9),
            Step(8.0, 8),
            Step(7.0, 7),
            Step(6.0, 6),
            Step(5.0, 5),
            Step(4.0, 4),
            Step(3.0, 3),
            Step(2.0, 2),
            Step(1.0, 1),
        )

    // 男生 1000米跑：快于 100 分基准的秒数 -> 附加分 (1..10)
    private val BONUS_RUN1000_FASTER_SEC =
        listOf(
            Step(35.0, 10),
            Step(32.0, 9),
            Step(29.0, 8),
            Step(26.0, 7),
            Step(23.0, 6),
            Step(20.0, 5),
            Step(16.0, 4),
            Step(12.0, 3),
            Step(8.0, 2),
            Step(4.0, 1),
        )

    // 女生 1分钟仰卧起坐：超出 100 分基准的次数 -> 附加分 (1..10)
    private val BONUS_SITUP_EXTRA =
        listOf(
            Step(13.0, 10),
            Step(12.0, 9),
            Step(11.0, 8),
            Step(10.0, 7),
            Step(9.0, 6),
            Step(8.0, 5),
            Step(7.0, 4),
            Step(6.0, 3),
            Step(4.0, 2),
            Step(2.0, 1),
        )

    // 女生 800米跑：快于 100 分基准的秒数 -> 附加分 (1..10)
    private val BONUS_RUN800_FASTER_SEC =
        listOf(
            Step(50.0, 10),
            Step(45.0, 9),
            Step(40.0, 8),
            Step(35.0, 7),
            Step(30.0, 6),
            Step(25.0, 5),
            Step(20.0, 4),
            Step(15.0, 3),
            Step(10.0, 2),
            Step(5.0, 1),
        )

    /** 计算完整体测成绩与总评。 */
    fun calculate(input: TzcsCalcInput): TzcsCalcResult {
        val bmi = computeBmi(input.heightCm, input.weightKg)
        val upper = input.gradeLevel.isUpperClass

        val bmiItem =
            buildItem(
                metric = TzcsMetric.BMI,
                score = bmi?.let { scoreBmi(it, input.gender) },
                bonus = 0,
            )

        val vitalScore =
            input.vitalCapacityMl?.takeIf { it > 0.0 }?.let { v ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) VITAL_MALE_UPPER else VITAL_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) VITAL_FEMALE_UPPER else VITAL_FEMALE_LOWER
                    }
                scoreHigherBetter(v, table)
            }
        val vitalItem = buildItem(TzcsMetric.VITAL_CAPACITY, vitalScore, bonus = 0)

        val sprintScore =
            input.sprint50mSec?.takeIf { it > 0.0 }?.let { s ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) SPRINT_MALE_UPPER else SPRINT_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) SPRINT_FEMALE_UPPER else SPRINT_FEMALE_LOWER
                    }
                scoreLowerBetter(s, table)
            }
        val sprintItem = buildItem(TzcsMetric.SPRINT_50M, sprintScore, bonus = 0)

        val sitReachScore =
            input.sitAndReachCm?.let { cm ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) SIT_REACH_MALE_UPPER else SIT_REACH_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) SIT_REACH_FEMALE_UPPER else SIT_REACH_FEMALE_LOWER
                    }
                scoreHigherBetter(cm, table)
            }
        val sitReachItem = buildItem(TzcsMetric.SIT_AND_REACH, sitReachScore, bonus = 0)

        val jumpScore =
            input.standingLongJumpCm?.takeIf { it > 0.0 }?.let { cm ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) JUMP_MALE_UPPER else JUMP_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) JUMP_FEMALE_UPPER else JUMP_FEMALE_LOWER
                    }
                scoreHigherBetter(cm, table)
            }
        val jumpItem = buildItem(TzcsMetric.STANDING_LONG_JUMP, jumpScore, bonus = 0)

        val (strengthScore, strengthBonus) =
            input.strengthCount?.takeIf { it >= 0 }?.let { count ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) PULLUP_MALE_UPPER else PULLUP_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) SITUP_FEMALE_UPPER else SITUP_FEMALE_LOWER
                    }
                val s = scoreHigherBetter(count.toDouble(), table)
                val extra = count.toDouble() - table.first().threshold
                val b =
                    if (extra > 0.0) {
                        val bonusTable = if (input.gender == TzcsGender.MALE) BONUS_PULLUP_EXTRA else BONUS_SITUP_EXTRA
                        scoreHigherBetter(extra, bonusTable)
                    } else {
                        0
                    }
                s to b
            } ?: (null to 0)
        val strengthItem = buildItem(TzcsMetric.STRENGTH, strengthScore, bonus = strengthBonus)

        val (enduranceScore, enduranceBonus) =
            input.enduranceSec?.takeIf { it > 0 }?.let { sec ->
                val table =
                    when (input.gender) {
                        TzcsGender.MALE -> if (upper) RUN1000_MALE_UPPER else RUN1000_MALE_LOWER
                        TzcsGender.FEMALE -> if (upper) RUN800_FEMALE_UPPER else RUN800_FEMALE_LOWER
                    }
                val s = scoreLowerBetter(sec.toDouble(), table)
                val faster = table.first().threshold - sec.toDouble()
                val b =
                    if (faster > 0.0) {
                        val bonusTable =
                            if (input.gender == TzcsGender.MALE) BONUS_RUN1000_FASTER_SEC else BONUS_RUN800_FASTER_SEC
                        scoreHigherBetter(faster, bonusTable)
                    } else {
                        0
                    }
                s to b
            } ?: (null to 0)
        val enduranceItem = buildItem(TzcsMetric.ENDURANCE, enduranceScore, bonus = enduranceBonus)

        val items = listOf(bmiItem, vitalItem, sprintItem, sitReachItem, jumpItem, strengthItem, enduranceItem)
        val completedCount = items.count { it.score != null }
        val standardScore = round1(items.sumOf { it.weightedScore })
        val bonusScore = min(MAX_TOTAL_BONUS, items.sumOf { it.bonusScore })
        val totalScore = round1(standardScore + bonusScore)
        val rating = if (completedCount == 0) null else ratingFor(totalScore)

        return TzcsCalcResult(
            bmi = bmi,
            items = items,
            completedCount = completedCount,
            standardScore = standardScore,
            bonusScore = bonusScore,
            totalScore = totalScore,
            rating = rating,
        )
    }

    /** 根据身高(cm)与体重(kg)计算 BMI（保留 1 位小数）。 */
    fun computeBmi(
        heightCm: Double?,
        weightKg: Double?,
    ): Double? {
        if (heightCm == null || weightKg == null || heightCm <= 0.0 || weightKg <= 0.0) return null
        val hM = heightCm / 100.0
        return round1(weightKg / (hM * hM))
    }

    /** 体重指数（BMI）单项评分（大学不分年级，仅区分男女）。 */
    fun scoreBmi(
        bmi: Double,
        gender: TzcsGender,
    ): Int {
        val normalMin = if (gender == TzcsGender.MALE) 17.9 else 17.2
        return when {
            bmi >= normalMin && bmi <= 23.9 -> 100
            bmi < normalMin -> 80
            bmi <= 27.9 -> 80
            else -> 60
        }
    }

    /** 根据分数评定等级（优秀 ≥90 / 良好 ≥80 / 及格 ≥60 / 不及格 <60）。 */
    fun ratingFor(score: Double): TzcsRating =
        when {
            score >= 90.0 -> TzcsRating.EXCELLENT
            score >= 80.0 -> TzcsRating.GOOD
            score >= 60.0 -> TzcsRating.PASS
            else -> TzcsRating.FAIL
        }

    /** 解析用户输入的小数（兼容全角小数点、负号与空白）。 */
    fun parseDecimal(raw: String): Double? {
        val text = normalizeNumericText(raw)
        if (text.isEmpty()) return null
        return text.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** 解析用户输入的整数次数（兼容 `15.0` 等整数形式）。 */
    fun parseIntCount(raw: String): Int? {
        val text = normalizeNumericText(raw)
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it }
        val d = text.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val rounded = d.roundToInt()
        return if (kotlin.math.abs(d - rounded.toDouble()) < 1e-6) rounded else null
    }

    /** 若用户以米为单位输入身高（如 `1.75`），自动换算为厘米（`175.0`）。 */
    fun normalizeHeightCm(value: Double?): Double? = value?.let { v -> if (v in 1.0..2.5) round1(v * 100.0) else v }

    /** 若用户以米为单位输入立定跳远（如 `2.42`），自动换算为厘米（`242.0`）。 */
    fun normalizeJumpCm(value: Double?): Double? = value?.let { v -> if (v in 0.5..4.0) round1(v * 100.0) else v }

    /**
     * 解析耐力跑时长文本为总秒数。
     * 支持 `3'45"`、`3'45`、`3′45`、`3:45`、`3分45秒`、`3分45.2秒`、`4分`、`4'`、`3.45`（3分45秒）、`225` / `225 秒`（纯秒数）。
     */
    fun parseEnduranceSeconds(raw: String): Int? {
        val text = normalizeNumericText(raw)
        if (text.isEmpty()) return null

        // 匹配整分形式：4' / 4分 / 4分整 / 4:00
        val wholeMinRegex = Regex("""^(\d{1,2})\s*['′’分]\s*整?$""")
        wholeMinRegex.matchEntire(text)?.let { m ->
            val min = m.groupValues[1].toIntOrNull() ?: return null
            if (min in 1..15) return min * 60
            return null
        }

        // 匹配 分'秒 / 分:秒 / 分分秒秒（支持小数秒，按国家标准向上取整）
        val minSecRegex = Regex("""^(\d{1,2})\s*['′’分:：]\s*(\d{1,2}(?:\.\d+)?)\s*["″”秒sS]?$""")
        minSecRegex.matchEntire(text)?.let { m ->
            val min = m.groupValues[1].toIntOrNull() ?: return null
            val secVal = m.groupValues[2].toDoubleOrNull() ?: return null
            val sec = ceil(secVal - 1e-9).toInt()
            if (sec in 0..59 && min in 1..15) return min * 60 + sec
            if (sec == 60 && min in 1..14) return (min + 1) * 60
            return null
        }

        // 匹配 3.45 形式（部分体测系统导出格式）
        val dotRegex = Regex("""^(\d{1,2})\.(\d{1,2})$""")
        dotRegex.matchEntire(text)?.let { m ->
            val min = m.groupValues[1].toIntOrNull() ?: return null
            val secStr = m.groupValues[2]
            val sec = (if (secStr.length == 1) secStr.toInt() * 10 else secStr.toIntOrNull()) ?: return null
            if (sec in 0..59 && min in 1..15) return min * 60 + sec
            return null
        }

        // 纯秒数（例如 225 或 "225 秒" / "225 s"）
        val seconds =
            text
                .removeSuffix("秒")
                .removeSuffix("s")
                .removeSuffix("S")
                .trim()
                .toIntOrNull()
        if (seconds != null && seconds in 60..900) return seconds
        return null
    }

    /** 将总秒数格式化为 `m'ss"` 形式（如 `225 -> "3'45\""`）。 */
    fun formatEnduranceSeconds(totalSeconds: Int): String {
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        val sStr = if (s < 10) "0$s" else "$s"
        return "$m'$sStr\""
    }

    /**
     * 从已拉取的 [TzcsYearReport] 中提取各项实测值，用于计算器一键「从当前成绩填入」。
     */
    fun prefillFromReport(
        report: TzcsYearReport,
        fallbackGender: TzcsGender = TzcsGender.MALE,
        gradeLevel: TzcsGradeLevel = TzcsGradeLevel.FRESHMAN,
    ): TzcsCalcInput {
        var detectedGender: TzcsGender? = null
        var heightCm: Double? = null
        var weightKg: Double? = null
        var vitalCapacityMl: Double? = null
        var sprint50mSec: Double? = null
        var sitAndReachCm: Double? = null
        var standingLongJumpCm: Double? = null
        var strengthCount: Int? = null
        var enduranceSec: Int? = null

        for (item in report.items) {
            val name = item.name.trim()
            val raw = item.rawValue.trim()
            if (raw.isEmpty()) continue

            when {
                "身高" in name && "体重" in name -> {
                    val nums = extractAllNumbers(raw)
                    if (nums.size >= 2) {
                        heightCm = normalizeHeightCm(nums[0])
                        weightKg = nums[1]
                    }
                }

                "身高" in name && "体重" !in name -> {
                    extractNumber(raw)?.let { v ->
                        heightCm = normalizeHeightCm(v)
                    }
                }

                "体重" in name && "身高" !in name && "指数" !in name && "BMI" !in name.uppercase() -> {
                    extractNumber(raw)?.let { weightKg = it }
                }

                "肺活量" in name -> {
                    extractNumber(raw)?.let { vitalCapacityMl = it }
                }

                "50米" in name || "50m" in name.lowercase() -> {
                    extractNumber(raw)?.let { sprint50mSec = it }
                }

                "坐位体前屈" in name -> {
                    extractNumber(raw)?.let { sitAndReachCm = it }
                }

                "立定跳远" in name -> {
                    extractNumber(raw)?.let { v ->
                        standingLongJumpCm = if (v in 0.5..4.0) round1(v * 100.0) else v
                    }
                }

                "引体向上" in name -> {
                    detectedGender = TzcsGender.MALE
                    extractNumber(raw)?.let { strengthCount = it.roundToInt() }
                }

                "仰卧起坐" in name -> {
                    detectedGender = TzcsGender.FEMALE
                    extractNumber(raw)?.let { strengthCount = it.roundToInt() }
                }

                "1000米" in name || "1000m" in name.lowercase() -> {
                    detectedGender = TzcsGender.MALE
                    parseEnduranceSeconds(raw)?.let { enduranceSec = it }
                }

                "800米" in name || "800m" in name.lowercase() -> {
                    detectedGender = TzcsGender.FEMALE
                    parseEnduranceSeconds(raw)?.let { enduranceSec = it }
                }
            }
        }

        return TzcsCalcInput(
            gender = detectedGender ?: fallbackGender,
            gradeLevel = gradeLevel,
            heightCm = heightCm,
            weightKg = weightKg,
            vitalCapacityMl = vitalCapacityMl,
            sprint50mSec = sprint50mSec,
            sitAndReachCm = sitAndReachCm,
            standingLongJumpCm = standingLongJumpCm,
            strengthCount = strengthCount,
            enduranceSec = enduranceSec,
        )
    }

    private fun buildItem(
        metric: TzcsMetric,
        score: Int?,
        bonus: Int,
    ): TzcsCalcItemResult =
        TzcsCalcItemResult(
            metric = metric,
            weight = metric.weight,
            score = score,
            rating = score?.let { ratingFor(it.toDouble()) },
            weightedScore = if (score != null) score * metric.weight else 0.0,
            bonusScore = bonus,
        )

    private fun scoreHigherBetter(
        value: Double,
        table: List<Step>,
    ): Int {
        for (step in table) {
            if (value >= step.threshold - 1e-9) return step.score
        }
        return 0
    }

    private fun scoreLowerBetter(
        value: Double,
        table: List<Step>,
    ): Int {
        for (step in table) {
            if (value <= step.threshold + 1e-9) return step.score
        }
        return 0
    }

    private fun extractNumber(raw: String): Double? {
        val m = Regex("""-?\d+(?:\.\d+)?""").find(normalizeNumericText(raw)) ?: return null
        return m.value.toDoubleOrNull()
    }

    private fun extractAllNumbers(raw: String): List<Double> =
        Regex("""-?\d+(?:\.\d+)?""")
            .findAll(normalizeNumericText(raw))
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()

    private fun normalizeNumericText(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            when (ch) {
                in '０'..'９' -> sb.append(('0'.code + (ch.code - '０'.code)).toChar())
                '．', '。' -> sb.append('.')
                '－', '−', '—' -> sb.append('-')
                '：' -> sb.append(':')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
}
