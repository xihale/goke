package app.goke.core

import app.goke.core.jxfw.JxfwGeneralCourseType
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeBreakdown
import app.goke.core.jxfw.JxfwGradeBreakdownRow
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwSync
import app.goke.core.jxfw.JxfwXkParse
import app.goke.core.jxfw.XkCourseItem
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JxfwGradesTest {
    @Test
    fun summarizeGradesComputesWeightedGpaAndCredits() {
        val emptySummary = JxfwParse.summarizeGrades(emptyList())
        assertEquals(0.0, emptySummary.totalCredits)
        assertEquals(0.0, emptySummary.gpaCredits)
        assertNull(emptySummary.weightedGpa)
        assertEquals(0, emptySummary.count)

        val grades =
            listOf(
                JxfwGrade(term = "202501", name = "高数", credit = 4.0, score = "90", gpa = 4.0),
                JxfwGrade(term = "202501", name = "线代", credit = 2.0, score = "80", gpa = 3.0),
                JxfwGrade(term = "202501", name = "军训", credit = 2.0, score = "优秀", gpa = null),
                JxfwGrade(term = "202501", name = "挂科选修", credit = 2.0, score = "45", gpa = 0.0),
                JxfwGrade(term = "202501", name = "无学分讲座", credit = 0.0, score = "合格", gpa = 4.0),
                JxfwGrade(term = "202501", name = "缺失学分", credit = null, score = "88", gpa = 3.8),
            )

        val summary = JxfwParse.summarizeGrades(grades)
        assertEquals(10.0, summary.totalCredits, 1e-9)
        assertEquals(8.0, summary.gpaCredits, 1e-9)
        assertEquals(2.75, summary.weightedGpa!!, 1e-9)
        assertEquals(6, summary.count)

        val noGpaSummary =
            JxfwParse.summarizeGrades(
                listOf(JxfwGrade(term = "202501", name = "体育", credit = 1.0, score = "良好", gpa = null)),
            )
        assertEquals(1.0, noGpaSummary.totalCredits, 1e-9)
        assertEquals(0.0, noGpaSummary.gpaCredits, 1e-9)
        assertNull(noGpaSummary.weightedGpa)
        assertEquals(1, noGpaSummary.count)
    }

    @Test
    fun termLabelFormatsStandardTermsAndFallsBackOtherwise() {
        assertEquals("2026-2027 第一学期", JxfwParse.termLabel("202601"))
        assertEquals("2026-2027 第二学期", JxfwParse.termLabel("202602"))
        assertEquals("2025-2026 第一学期", JxfwParse.termLabel(" 202501 "))
        assertEquals("202603", JxfwParse.termLabel("202603"))
        assertEquals("2026", JxfwParse.termLabel("2026"))
        assertEquals("abcd01", JxfwParse.termLabel("abcd01"))
        assertEquals("", JxfwParse.termLabel(""))
    }

    @Test
    fun jxfwGradeSerializesAndDeserializesRoundTrip() {
        val list =
            listOf(
                JxfwGrade(
                    term = "202501",
                    code = "CS101",
                    name = "程序设计",
                    credit = 3.5,
                    score = "89",
                    gpa = 3.9,
                    category = "专业必修",
                    studyMode = "初修",
                    examType = "正常考试",
                ),
            )
        val serializer = ListSerializer(JxfwGrade.serializer())
        val encoded = JxfwParse.json.encodeToString(serializer, list)
        val decoded = JxfwParse.json.decodeFromString(serializer, encoded)
        assertEquals(list, decoded)
    }

    @Test
    fun summarizeGradesSupportsFilterKeysCategoriesAndEarnedCredits() {
        val g1 = JxfwGrade(term = "202501", code = "CS101", name = "高数", credit = 4.0, score = "90", gpa = 4.0, category = "必修", studyMode = "初修")
        val g2 = JxfwGrade(term = "202501", code = "PE101", name = "体育", credit = 1.0, score = "优秀", gpa = null, category = "限选", studyMode = "初修")
        val g3 = JxfwGrade(term = "202501", code = "EN101", name = "英语", credit = 2.0, score = "45", gpa = 0.0, category = "必修", studyMode = "重修")
        val g4 = JxfwGrade(term = "202501", code = "AR101", name = "美育", credit = 1.0, score = "不及格", gpa = null, category = "通识", studyMode = "初修")
        val all = listOf(g1, g2, g3, g4)

        assertEquals("202501|CS101|高数", g1.filterKey)
        assertEquals(listOf("必修", "初修", "限选", "重修", "通识"), JxfwParse.gradeCategories(all))

        val full = JxfwParse.summarizeGrades(all)
        assertEquals(8.0, full.totalCredits, 1e-9)
        assertEquals(5.0, full.earnedCredits, 1e-9)
        assertEquals(6.0, full.gpaCredits, 1e-9)
        assertEquals(16.0 / 6.0, full.weightedGpa!!, 1e-9)
        assertEquals(4, full.count)

        val byKey = JxfwParse.summarizeGrades(all, excludedKeys = setOf(g3.filterKey))
        assertEquals(6.0, byKey.totalCredits, 1e-9)
        assertEquals(5.0, byKey.earnedCredits, 1e-9)
        assertEquals(4.0, byKey.gpaCredits, 1e-9)
        assertEquals(4.0, byKey.weightedGpa!!, 1e-9)
        assertEquals(3, byKey.count)

        val byCat = JxfwParse.summarizeGrades(all, excludedCategories = setOf("通识", "重修"))
        assertEquals(5.0, byCat.totalCredits, 1e-9)
        assertEquals(5.0, byCat.earnedCredits, 1e-9)
        assertEquals(4.0, byCat.gpaCredits, 1e-9)
        assertEquals(4.0, byCat.weightedGpa!!, 1e-9)
        assertEquals(2, byCat.count)
    }

    @Test
    fun generalCourseTypeNormalizesAndSummarizesCredits() {
        assertEquals(JxfwGeneralCourseType.HUMANITIES, JxfwGeneralCourseType.fromSubCategory("人文与社会科学类"))
        assertEquals(JxfwGeneralCourseType.HUMANITIES, JxfwGeneralCourseType.fromSubCategory("人文社科"))
        assertEquals(JxfwGeneralCourseType.NATURAL_SCIENCE, JxfwGeneralCourseType.fromSubCategory("自然科学与工程技术类"))
        assertEquals(JxfwGeneralCourseType.NATURAL_SCIENCE, JxfwGeneralCourseType.fromSubCategory("科学素养"))
        assertNull(JxfwGeneralCourseType.fromSubCategory("艺术鉴赏和评论类"))
        assertNull(JxfwGeneralCourseType.fromSubCategory(""))

        val grades =
            listOf(
                JxfwGrade(
                    term = "202501",
                    code = "TMP7184",
                    name = "工程伦理",
                    credit = 1.5,
                    score = "90",
                    gpa = 4.0,
                    category = "公共选修课",
                    subCategory = "人文与社会科学类",
                ),
                JxfwGrade(
                    term = "202501",
                    code = "TMP7185",
                    name = "工程管理",
                    credit = 2.0,
                    score = "88",
                    gpa = 3.8,
                    category = "公共选修课",
                    subCategory = "自然科学与工程技术类",
                ),
                JxfwGrade(
                    term = "202501",
                    code = "TMP9999",
                    name = "未通过自然课",
                    credit = 1.5,
                    score = "40",
                    gpa = 0.0,
                    category = "公共选修课",
                    subCategory = "自然科学类",
                ),
                JxfwGrade(
                    term = "202501",
                    code = "TMP12222",
                    name = "大学美育(1)",
                    credit = 1.5,
                    score = "95",
                    gpa = 4.5,
                    category = "公共选修课",
                    subCategory = "艺术鉴赏和评论类",
                ),
            )
        val summary = JxfwParse.summarizeGrades(grades)
        assertEquals(1.5, summary.humanitiesCredits, 1e-9)
        assertEquals(2.0, summary.naturalScienceCredits, 1e-9)

        val xkItems =
            listOf(
                XkCourseItem(kcrwdm = "rw1", name = "工程伦理", credit = 1.5, subCategory = "人文与社会科学类"),
                XkCourseItem(kcrwdm = "rw1", name = "工程伦理", credit = 1.5, subCategory = "人文与社会科学类"),
                XkCourseItem(kcrwdm = "rw2", name = "工程管理", credit = 2.0, subCategory = "自然科学与工程技术类"),
                XkCourseItem(kcrwdm = "rw3", name = "大学美育", credit = 1.5, subCategory = "艺术鉴赏和评论类"),
            )
        val (hum, nat) = JxfwXkParse.summarizeGeneralCredits(xkItems)
        assertEquals(1.5, hum, 1e-9)
        assertEquals(2.0, nat, 1e-9)
    }

    @Test
    fun summarizeGradesExcludesDeferredUngradedAndSupersededZeroRows() {
        val deferredZero =
            JxfwGrade(
                term = "202502",
                code = "EE201",
                name = "电路分析基础",
                credit = 2.5,
                score = "0",
                gpa = 0.0,
                examType = "正常考试",
            )
        val deferredPassed =
            JxfwGrade(
                term = "202601",
                code = "EE201",
                name = "电路分析基础",
                credit = 2.5,
                score = "64",
                gpa = 1.4,
                examType = "正常考试",
            )
        val explicitDeferred =
            JxfwGrade(
                term = "202601",
                code = "MA202",
                name = "复变函数",
                credit = 2.0,
                score = "0",
                gpa = 0.0,
                status = "缓考",
            )
        val ungraded =
            JxfwGrade(
                term = "202601",
                code = "MA203",
                name = "复变函数与积分变换",
                credit = 2.0,
                score = "",
                gpa = null,
            )

        val all = listOf(deferredZero, deferredPassed, explicitDeferred, ungraded)
        val superseded = JxfwParse.supersededGradeKeys(all)
        assertEquals(setOf(deferredZero.filterKey), superseded)

        val summary = JxfwParse.summarizeGrades(all)
        assertEquals(2.5, summary.totalCredits, 1e-9)
        assertEquals(2.5, summary.earnedCredits, 1e-9)
        assertEquals(2.5, summary.gpaCredits, 1e-9)
        assertEquals(1.4, summary.weightedGpa!!, 1e-9)
        assertEquals(4, summary.count)

        val termOnlySummary = JxfwParse.summarizeGrades(listOf(deferredZero), supersededKeys = superseded)
        assertEquals(0.0, termOnlySummary.totalCredits, 1e-9)
        assertEquals(0.0, termOnlySummary.gpaCredits, 1e-9)
        assertNull(termOnlySummary.weightedGpa)
    }

    @Test
    fun deriveGpaFromScoreMatchesGdutFormulaAndFiveLevelFallback() {
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("0")!!, 1e-9)
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("59.9")!!, 1e-9)
        assertEquals(1.0, JxfwParse.deriveGpaFromScore("60")!!, 1e-9)
        assertEquals(1.5, JxfwParse.deriveGpaFromScore("65")!!, 1e-9)
        assertEquals(1.9, JxfwParse.deriveGpaFromScore("69")!!, 1e-9)
        assertEquals(2.2, JxfwParse.deriveGpaFromScore("72")!!, 1e-9)
        assertEquals(2.6, JxfwParse.deriveGpaFromScore("76")!!, 1e-9)
        assertEquals(3.0, JxfwParse.deriveGpaFromScore("80")!!, 1e-9)
        assertEquals(4.1, JxfwParse.deriveGpaFromScore(" 91 ")!!, 1e-9)
        assertEquals(4.5, JxfwParse.deriveGpaFromScore("95")!!, 1e-9)
        assertEquals(4.6, JxfwParse.deriveGpaFromScore("96")!!, 1e-9)
        assertEquals(5.0, JxfwParse.deriveGpaFromScore("100")!!, 1e-9)
        assertEquals(5.0, JxfwParse.deriveGpaFromScore("105")!!, 1e-9)
        assertEquals(3.23, JxfwParse.deriveGpaFromScore("82.34")!!, 1e-9)

        assertEquals(4.5, JxfwParse.deriveGpaFromScore("优秀")!!, 1e-9)
        assertEquals(3.5, JxfwParse.deriveGpaFromScore("良好")!!, 1e-9)
        assertEquals(2.5, JxfwParse.deriveGpaFromScore("中等")!!, 1e-9)
        assertEquals(1.5, JxfwParse.deriveGpaFromScore("及格")!!, 1e-9)
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("不及格")!!, 1e-9)

        assertNull(JxfwParse.deriveGpaFromScore(""))
        assertNull(JxfwParse.deriveGpaFromScore("缓考"))
        assertNull(JxfwParse.deriveGpaFromScore("合格"))
    }

    @Test
    fun breakdownActiveComponentsPreservesRealZeroAndSkipsInactiveWeights() {
        val bd =
            JxfwGradeBreakdown(
                usualScore = "0",
                usualWeight = "10",
                labScore = "67.96",
                labWeight = "20",
                midtermScore = null,
                midtermWeight = "0",
                finalScore = "",
                finalWeight = "70",
                recordedAt = "2026-11-30 19:46:32",
                recordedBy = "某教师",
            )
        val active = bd.activeComponents()
        assertEquals(3, active.size)
        assertEquals(JxfwGradeBreakdown.Component(JxfwGradeBreakdown.Kind.USUAL, "0", "10"), active[0])
        assertEquals(JxfwGradeBreakdown.Component(JxfwGradeBreakdown.Kind.LAB, "67.96", "20"), active[1])
        assertEquals(JxfwGradeBreakdown.Component(JxfwGradeBreakdown.Kind.FINAL, null, "70"), active[2])
        assertTrue(bd.hasAnyDetail())

        val emptyBd = JxfwGradeBreakdown(midtermWeight = "0", finalWeight = "0.0")
        assertTrue(emptyBd.activeComponents().isEmpty())
        assertFalse(emptyBd.hasAnyDetail())
    }

    @Test
    fun mergeGradeBreakdownsUnlocksWpjProtectsFiveLevelAndMatchesFallbacks() {
        val wpjGrade =
            JxfwGrade(
                term = "202601",
                code = "TMP5799",
                name = "西方哲学导论",
                credit = 1.5,
                score = "",
                gpa = null,
                examType = "正常考试",
                unevaluated = true,
            )
        val fiveLevelGrade =
            JxfwGrade(
                term = "202501",
                code = "TMP7484",
                name = "程序设计课程设计",
                credit = 1.0,
                score = "优秀",
                gpa = 4.5,
                examType = "五级制",
                unevaluated = false,
            )
        val noCodeGrade =
            JxfwGrade(
                term = "202502",
                code = "",
                name = "军事理论",
                credit = 2.0,
                score = "80",
                gpa = 3.0,
                examType = "正常考试",
            )

        val wpjBreakdown =
            JxfwGradeBreakdown(
                usualScore = "90",
                usualWeight = "10",
                labScore = "93",
                labWeight = "20",
                finalScore = "90",
                finalWeight = "70",
                recordedAt = "2026-11-30 19:46:32",
                recordedBy = "某教师",
            )
        val fiveLevelBreakdown =
            JxfwGradeBreakdown(
                usualScore = "95",
                usualWeight = "100",
                recordedAt = "2026-01-10 12:00:00",
            )
        val noCodeBreakdown =
            JxfwGradeBreakdown(
                finalScore = "80",
                finalWeight = "100",
            )

        val rows =
            listOf(
                JxfwGradeBreakdownRow(
                    term = "202601",
                    code = "TMP5799",
                    name = "西方哲学导论",
                    examType = "正常考试",
                    score = "91",
                    breakdown = wpjBreakdown,
                ),
                JxfwGradeBreakdownRow(
                    term = "202501",
                    code = "TMP7484",
                    name = "程序设计课程设计",
                    examType = "正常考试",
                    score = "95",
                    breakdown = fiveLevelBreakdown,
                ),
                JxfwGradeBreakdownRow(
                    term = "202502",
                    code = "",
                    name = "军事理论",
                    examType = "正常考试",
                    score = "80",
                    breakdown = noCodeBreakdown,
                ),
            )

        val merged = JxfwParse.mergeGradeBreakdowns(listOf(wpjGrade, fiveLevelGrade, noCodeGrade), rows)
        assertEquals(3, merged.size)

        // 1. wpj=1 行成功解锁并附加分项
        assertFalse(merged[0].unevaluated)
        assertEquals("91", merged[0].score)
        assertEquals(4.1, merged[0].gpa!!, 1e-9)
        assertEquals(wpjBreakdown, merged[0].breakdown)

        // 2. 五级制课程（通过唯一 (term, code) 回退命中）绝不被 "95" 覆盖，且附加分项
        assertEquals("优秀", merged[1].score)
        assertEquals(4.5, merged[1].gpa!!, 1e-9)
        assertEquals(fiveLevelBreakdown, merged[1].breakdown)

        // 3. 无 code 课程按 (term, name) 回退命中并附加分项
        assertEquals(noCodeBreakdown, merged[2].breakdown)
    }

    @Test
    fun legacyGradeCacheWithoutBreakdownDeserializesCleanly() {
        val legacyJson =
            """[{"term":"202501","code":"CS101","name":"程序设计","credit":3.5,"score":"89","gpa":3.9}]"""
        val serializer = ListSerializer(JxfwGrade.serializer())
        val decoded = JxfwParse.json.decodeFromString(serializer, legacyJson)
        assertEquals(1, decoded.size)
        assertNull(decoded[0].breakdown)
        assertEquals("89", decoded[0].score)

        val withBreakdown =
            listOf(
                decoded[0].copy(
                    breakdown = JxfwGradeBreakdown(usualScore = "90", usualWeight = "30", finalScore = "88.5", finalWeight = "70"),
                ),
            )
        val roundTripped = JxfwParse.json.decodeFromString(serializer, JxfwParse.json.encodeToString(serializer, withBreakdown))
        assertEquals(withBreakdown, roundTripped)
    }

    @Test
    fun deriveGpaFromScoreSupportsAllFourScalesAndGradeGpaFallback() {
        // Standard 4.0
        assertEquals(4.0, JxfwParse.deriveGpaFromScore("95", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(4.0, JxfwParse.deriveGpaFromScore("90", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(3.0, JxfwParse.deriveGpaFromScore("85", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(2.0, JxfwParse.deriveGpaFromScore("75", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(1.0, JxfwParse.deriveGpaFromScore("60", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("59", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(4.0, JxfwParse.deriveGpaFromScore("优秀", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)
        assertEquals(3.0, JxfwParse.deriveGpaFromScore("良好", app.goke.core.jxfw.GpaScale.STANDARD_4)!!, 1e-9)

        // WES 4.0
        assertEquals(4.0, JxfwParse.deriveGpaFromScore("85", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(3.0, JxfwParse.deriveGpaFromScore("84", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(3.0, JxfwParse.deriveGpaFromScore("75", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(2.0, JxfwParse.deriveGpaFromScore("74", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(2.0, JxfwParse.deriveGpaFromScore("60", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("59", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)
        assertEquals(3.5, JxfwParse.deriveGpaFromScore("良好", app.goke.core.jxfw.GpaScale.WES_4)!!, 1e-9)

        // 100-point weighted average
        assertEquals(88.6, JxfwParse.deriveGpaFromScore("88.6", app.goke.core.jxfw.GpaScale.PERCENTAGE_100)!!, 1e-9)
        assertEquals(100.0, JxfwParse.deriveGpaFromScore("105", app.goke.core.jxfw.GpaScale.PERCENTAGE_100)!!, 1e-9)
        assertEquals(0.0, JxfwParse.deriveGpaFromScore("-5", app.goke.core.jxfw.GpaScale.PERCENTAGE_100)!!, 1e-9)
        assertEquals(95.0, JxfwParse.deriveGpaFromScore("优秀", app.goke.core.jxfw.GpaScale.PERCENTAGE_100)!!, 1e-9)

        // gradeGpa keeps non-GPA (gpa == null) excluded on all scales
        val nonGpaCourse = JxfwGrade(term = "202501", name = "军训", credit = 2.0, score = "优秀", gpa = null)
        for (scale in app.goke.core.jxfw.GpaScale.entries) {
            assertNull(JxfwParse.gradeGpa(nonGpaCourse, scale))
        }

        // gradeGpa summarizes consistently across scales
        val grades =
            listOf(
                JxfwGrade(term = "202501", code = "A", name = "高数", credit = 4.0, score = "92", gpa = 4.2),
                JxfwGrade(term = "202501", code = "B", name = "英语", credit = 2.0, score = "86", gpa = 3.6),
            )
        val s5 = JxfwParse.summarizeGrades(grades, scale = app.goke.core.jxfw.GpaScale.GDUT_5)
        val s4 = JxfwParse.summarizeGrades(grades, scale = app.goke.core.jxfw.GpaScale.STANDARD_4)
        val sWes = JxfwParse.summarizeGrades(grades, scale = app.goke.core.jxfw.GpaScale.WES_4)
        val s100 = JxfwParse.summarizeGrades(grades, scale = app.goke.core.jxfw.GpaScale.PERCENTAGE_100)
        assertEquals((4.0 * 4.2 + 2.0 * 3.6) / 6.0, s5.weightedGpa!!, 1e-9)
        assertEquals((4.0 * 4.0 + 2.0 * 3.0) / 6.0, s4.weightedGpa!!, 1e-9)
        assertEquals((4.0 * 4.0 + 2.0 * 4.0) / 6.0, sWes.weightedGpa!!, 1e-9)
        assertEquals((4.0 * 92.0 + 2.0 * 86.0) / 6.0, s100.weightedGpa!!, 1e-9)
    }

    @Test
    fun summarizeTermTrendsOrdersChronologicallyAndHonorsPlanAndSupersededRules() {
        val grades =
            listOf(
                // Unsorted input order
                JxfwGrade(term = "202502", code = "CS201", name = "操作系统", credit = 4.0, score = "90", gpa = 4.0),
                JxfwGrade(term = "202401", code = "MA101", name = "高数", credit = 4.0, score = "80", gpa = 3.0),
                // Superseded deferred placeholder in 202402 (should be skipped)
                JxfwGrade(term = "202402", code = "EE101", name = "电路", credit = 2.0, score = "0", gpa = 0.0, status = "缓考"),
                JxfwGrade(term = "202402", code = "CS101", name = "数据结构", credit = 2.0, score = "86", gpa = 3.6),
                // Outside plan non-elective (should be excluded when planCourseCodes is provided)
                JxfwGrade(term = "202401", code = "OLD01", name = "原专业课", credit = 3.0, score = "70", gpa = 2.0),
                // Public elective outside plan (still counted)
                JxfwGrade(term = "202501", code = "GE01", name = "音乐鉴赏", credit = 2.0, score = "95", gpa = 4.5, category = JxfwParse.ELECTIVE_CATEGORY),
                // Later passed retake for EE101 in 202501
                JxfwGrade(term = "202501", code = "EE101", name = "电路", credit = 2.0, score = "85", gpa = 3.5),
            )

        val planCodes = listOf("MA101", "CS101", "EE101", "CS201")
        val trends = JxfwParse.summarizeTermTrends(grades, planCourseCodes = planCodes)
        assertEquals(listOf("202401", "202402", "202501", "202502"), trends.map { it.term })

        // 202401: MA101 (4cr, 3.0)
        assertEquals(3.0, trends[0].termGpa, 1e-9)
        assertEquals(3.0, trends[0].cumulativeGpa, 1e-9)
        assertEquals(4.0, trends[0].termCredits, 1e-9)

        // 202402: CS101 (2cr, 3.6) -> cum = (12 + 7.2) / 6 = 3.2
        assertEquals(3.6, trends[1].termGpa, 1e-9)
        assertEquals(3.2, trends[1].cumulativeGpa, 1e-9)
        assertEquals(2.0, trends[1].termCredits, 1e-9)

        // 202501: GE01 (2cr, 4.5) + EE101 (2cr, 3.5) -> term = 4.0, cum = (19.2 + 16.0) / 10 = 3.52
        assertEquals(4.0, trends[2].termGpa, 1e-9)
        assertEquals(3.52, trends[2].cumulativeGpa, 1e-9)

        // 202502: CS201 (4cr, 4.0) -> term = 4.0, cum = (35.2 + 16.0) / 14
        assertEquals(4.0, trends[3].termGpa, 1e-9)
        assertEquals(51.2 / 14.0, trends[3].cumulativeGpa, 1e-9)

        // Scale conversion on trend points
        val trends4 = JxfwParse.summarizeTermTrends(grades, planCourseCodes = planCodes, scale = app.goke.core.jxfw.GpaScale.STANDARD_4)
        assertEquals(3.0, trends4[0].termGpa, 1e-9) // 80 -> 3.0
        assertEquals(3.0, trends4[1].termGpa, 1e-9) // 86 -> 3.0
        assertEquals(3.5, trends4[2].termGpa, 1e-9) // 95 (4.0) + 85 (3.0) -> 3.5
        assertEquals(4.0, trends4[3].termGpa, 1e-9) // 90 -> 4.0
    }

    @Test
    fun applySimulationOverlaysOverridesAndHypotheticalsWithoutMutatingOriginals() {
        val original =
            listOf(
                JxfwGrade(term = "202502", code = "CS101", name = "数据结构", credit = 4.0, score = "84", gpa = 3.4),
                JxfwGrade(term = "202502", code = "CS102", name = "操作系统", credit = 2.0, score = "", gpa = null, unevaluated = true),
            )
        val overrides =
            mapOf(
                original[0].filterKey to "95",
                original[1].filterKey to "90",
            )
        val hypotheticals =
            listOf(
                app.goke.core.jxfw
                    .JxfwHypotheticalGrade(id = "h1", name = "机器学习", credit = 3.0, score = "90"),
            )

        val simulated = JxfwParse.applySimulation(original, scoreOverrides = overrides, hypotheticals = hypotheticals)
        // Original untouched
        assertEquals("84", original[0].score)
        assertEquals(3.4, original[0].gpa!!, 1e-9)
        assertTrue(original[1].unevaluated)

        // Simulated contains override + unlocked unevaluated + hypothetical
        assertEquals(3, simulated.size)
        assertEquals("95", simulated[0].score)
        assertEquals(4.5, simulated[0].gpa!!, 1e-9)
        assertFalse(simulated[1].unevaluated)
        assertEquals(4.0, simulated[1].gpa!!, 1e-9)
        assertEquals("机器学习", simulated[2].name)
        assertEquals(4.0, simulated[2].gpa!!, 1e-9)

        val summary = JxfwParse.summarizeGrades(simulated)
        assertEquals(9.0, summary.gpaCredits, 1e-9)
        assertEquals((4.0 * 4.5 + 2.0 * 4.0 + 3.0 * 4.0) / 9.0, summary.weightedGpa!!, 1e-9)
    }

    @Test
    fun solveTargetGpaHandlesBoundaryCasesAcrossScales() {
        // Achievable: current 3.80 over 60 cr, want 3.90 over +12 cr -> need (3.9*72 - 3.8*60)/12 = 4.40
        val achievable =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 60.0,
                currentWeightedGpa = 3.80,
                targetGpa = 3.90,
                plannedCredits = 12.0,
                scale = app.goke.core.jxfw.GpaScale.GDUT_5,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.ACHIEVABLE, achievable.status)
        assertEquals(4.40, achievable.requiredGpa!!, 1e-9)

        // Impossible on 4.0 scale: need 4.40 > 4.0
        val impossible =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 60.0,
                currentWeightedGpa = 3.80,
                targetGpa = 3.90,
                plannedCredits = 12.0,
                scale = app.goke.core.jxfw.GpaScale.STANDARD_4,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.IMPOSSIBLE, impossible.status)
        assertEquals(4.40, impossible.requiredGpa!!, 1e-9)

        // Already met: current 4.0 over 60 cr, target 3.0 over +10 cr -> required = (210 - 240)/10 = -3.0 <= 0
        val alreadyMet =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 60.0,
                currentWeightedGpa = 4.0,
                targetGpa = 3.0,
                plannedCredits = 10.0,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.ALREADY_MET, alreadyMet.status)
        assertEquals(0.0, alreadyMet.requiredGpa!!, 1e-9)

        // Invalid inputs: zero credits or target > scale max
        val zeroCredits =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 60.0,
                currentWeightedGpa = 3.8,
                targetGpa = 3.9,
                plannedCredits = 0.0,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.INVALID_INPUT, zeroCredits.status)
        assertNull(zeroCredits.requiredGpa)

        val aboveMax =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 60.0,
                currentWeightedGpa = 3.8,
                targetGpa = 4.5,
                plannedCredits = 10.0,
                scale = app.goke.core.jxfw.GpaScale.STANDARD_4,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.INVALID_INPUT, aboveMax.status)

        // Zero current credits -> required == target
        val freshStudent =
            JxfwParse.solveTargetGpa(
                currentGpaCredits = 0.0,
                currentWeightedGpa = null,
                targetGpa = 88.5,
                plannedCredits = 15.0,
                scale = app.goke.core.jxfw.GpaScale.PERCENTAGE_100,
            )
        assertEquals(app.goke.core.jxfw.JxfwTargetGpaResult.Status.ACHIEVABLE, freshStudent.status)
        assertEquals(88.5, freshStudent.requiredGpa!!, 1e-9)
    }
}
