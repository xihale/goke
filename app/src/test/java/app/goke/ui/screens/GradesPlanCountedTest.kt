package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeBreakdown
import app.goke.core.jxfw.JxfwStudyPlan
import app.goke.data.Settings
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 成绩页培养方案口径：有方案时只汇总方案命中的课程，不计入的行仍渲染在计入课程之后；
 * 其中方案外且非公共选修课的课带「转专业前」标题，其余（未通过 / 重修旧记录）不带任何标题；
 * 抓不到方案时保持全课程口径、不分组。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class GradesPlanCountedTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    /** 方案内课程：计入汇总。 */
    private val planGrade =
        JxfwGrade(
            term = "202501",
            code = "A",
            name = "程序设计",
            category = "专业基础课",
            credit = 3.0,
            score = "96",
            gpa = 4.0,
        )

    /** 同一课程编号的重修旧记录（绩点更低）：不计入，但行仍渲染。 */
    private val retakeOldGrade =
        JxfwGrade(
            term = "202401",
            code = "A",
            name = "程序设计",
            category = "专业基础课",
            credit = 3.0,
            score = "80",
            gpa = 3.0,
        )

    /** 方案外非公共选修课：不计入。 */
    private val outsidePlanGrade =
        JxfwGrade(
            term = "202402",
            code = "B",
            name = "无机化学(2)",
            category = "专业基础课",
            credit = 2.5,
            score = "85",
            gpa = 3.5,
        )

    /** 绩点为 0（未通过）：不计入。 */
    private val zeroGpaGrade =
        JxfwGrade(
            term = "202402",
            code = "C",
            name = "大学英语",
            category = "公共基础课",
            credit = 2.0,
            score = "55",
            gpa = 0.0,
        )

    /** 方案外的公共选修课：按官方口径仍计入。 */
    private val publicElectiveGrade =
        JxfwGrade(
            term = "202402",
            code = "D",
            name = "音乐鉴赏",
            category = "公共选修课",
            credit = 1.0,
            score = "90",
            gpa = 4.0,
        )

    private val allGrades =
        listOf(planGrade, retakeOldGrade, outsidePlanGrade, zeroGpaGrade, publicElectiveGrade)

    private fun render(state: JxfwGradesState) {
        rule.setContent {
            GokeTheme(Settings()) {
                GradesContent(
                    loggedIn = true,
                    gradesState = state,
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onOpenEval = {},
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `有培养方案时只汇总方案命中的课程且不计入的行仍渲染`() {
        render(
            JxfwGradesState(
                grades = allGrades,
                plan = JxfwStudyPlan(id = "1", courseCodes = listOf("A", "C")),
            ),
        )

        // 页面不出现「不计入汇总」这类文字；「转专业前」标题只标方案外且非公共选修课的课（这里是 无机化学(2)）。
        rule.onAllNodesWithText("不计入汇总", substring = true).assertCountEquals(0)
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_pre_transfer_section, 1), substring = true)
            .assertCountEquals(1)

        // 计入的两门与不计入的三门行都渲染（重修旧记录与新记录同名，共两行）。
        rule.onAllNodesWithText("程序设计").assertCountEquals(2)
        rule.onAllNodesWithText("音乐鉴赏").assertCountEquals(1)
        rule.onAllNodesWithText("无机化学(2)").assertCountEquals(1)
        rule.onAllNodesWithText("大学英语").assertCountEquals(1)

        // 汇总只算计入的行：3 + 1 = 4 学分、2 门、GPA 4.00（全课程口径会是 11.5 学分 / 5 门）。
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_total_credits, "4"), substring = true)
            .assertCountEquals(1)
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_total_credits, "11.5"), substring = true)
            .assertCountEquals(0)
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_course_count, 2), substring = true)
            .assertCountEquals(1)
        rule.onAllNodesWithText("4.00").assertCountEquals(1)
    }

    @Test
    fun `抓不到培养方案时与现状一致`() {
        render(JxfwGradesState(grades = allGrades, plan = null))

        rule.onAllNodesWithText("不计入汇总", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("转专业前", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("无机化学(2)").assertCountEquals(1)
        rule.onAllNodesWithText("大学英语").assertCountEquals(1)
        // 全课程口径：3 + 3 + 2.5 + 2 + 1 = 11.5 学分、5 门。
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_total_credits, "11.5"), substring = true)
            .assertCountEquals(1)
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_course_count, 5), substring = true)
            .assertCountEquals(1)
    }

    @Test
    fun `切换类别筛选无顶部标题与清除按钮且不发生布局偏移`() {
        render(JxfwGradesState(grades = allGrades, plan = null))

        rule.onAllNodesWithText("按类别筛选").assertCountEquals(0)
        rule.onAllNodesWithText("重置筛选").assertCountEquals(0)

        val allTabTopBefore = rule.onNodeWithText(ctx.getString(R.string.grades_filter_all)).getUnclippedBoundsInRoot().top

        // 切换类别筛选：不出现重置筛选按钮，筛选栏顶部位置不偏移
        rule.onNodeWithText("公共选修课").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("重置筛选").assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_filtered_gpa)).assertCountEquals(1)
        val allTabTopAfterCategory = rule.onNodeWithText(ctx.getString(R.string.grades_filter_all)).getUnclippedBoundsInRoot().top
        assertEquals(allTabTopBefore, allTabTopAfterCategory)

        // 点击「全部」清除筛选并恢复全部课程
        rule.onNodeWithText(ctx.getString(R.string.grades_filter_all)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_weighted_gpa)).assertCountEquals(1)
        val allTabTopAfterReset = rule.onNodeWithText(ctx.getString(R.string.grades_filter_all)).getUnclippedBoundsInRoot().top
        assertEquals(allTabTopBefore, allTabTopAfterReset)
    }

    @Test
    fun `点击成绩条目弹出详情抽屉并按是否有分项决定是否展示成绩构成`() {
        val withBreakdown =
            planGrade.copy(
                breakdown =
                    JxfwGradeBreakdown(
                        usualScore = "0",
                        usualWeight = "10",
                        midtermScore = "85",
                        midtermWeight = "0",
                        finalScore = "95.5",
                        finalWeight = "90",
                        recordedAt = "2026-11-30 19:46:32",
                        recordedBy = "王老师",
                    ),
            )
        render(JxfwGradesState(grades = listOf(withBreakdown, publicElectiveGrade), plan = null))

        // 有分项的课程：点击弹出抽屉，展示「成绩构成」、真实 0 分、小数分项与录入信息，且权重为 0 时不显示 "0%"
        rule.onNodeWithText("程序设计").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_detail_breakdown_section)).assertCountEquals(1)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_detail_usual)).assertCountEquals(1)
        rule.onAllNodesWithText("10%").assertCountEquals(1)
        rule.onAllNodesWithText("0").assertCountEquals(1)
        rule.onAllNodesWithText("85").assertCountEquals(1)
        rule.onAllNodesWithText("0%").assertCountEquals(0)
        rule.onAllNodesWithText("95.5").assertCountEquals(1)
        rule.onAllNodesWithText("王老师").assertCountEquals(1)
        rule.onAllNodesWithText("2026-11-30 19:46:32").assertCountEquals(1)
    }

    @Test
    fun `无分项成绩点击弹出详情抽屉时隐藏成绩构成区块`() {
        render(JxfwGradesState(grades = listOf(publicElectiveGrade), plan = null))

        rule.onNodeWithText("音乐鉴赏").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_detail_breakdown_section)).assertCountEquals(0)
        rule.onAllNodesWithText(ctx.getString(R.string.grades_detail_course_section)).assertCountEquals(1)
    }
}
