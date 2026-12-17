package app.goke.core

import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeBreakdown
import app.goke.core.jxfw.JxfwGradeBreakdownRow
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwSync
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
    fun shouldClassifyCourseAsExamDetectsExamRemarksAndExcludesCourseTopics() {
        assertTrue(JxfwSync.shouldClassifyCourseAsExam("高等数学", "第8周：期中考试"))
        assertTrue(JxfwSync.shouldClassifyCourseAsExam("随堂测验", ""))
        assertFalse(JxfwSync.shouldClassifyCourseAsExam("软件测试", "第4周：黑盒测试"))
        assertFalse(JxfwSync.shouldClassifyCourseAsExam("操作系统", "第16周：考前复习与答疑"))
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
}
