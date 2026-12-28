package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.GpaScale
import app.goke.core.jxfw.JxfwGrade
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.SettingsStore
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class GradesSimulatorAndTrendTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private val sampleGrades =
        listOf(
            JxfwGrade(
                term = "202401",
                code = "CS101",
                name = "高等数学 A",
                category = "公共基础课",
                credit = 4.0,
                score = "84",
                gpa = 3.4,
            ),
            JxfwGrade(
                term = "202402",
                code = "CS201",
                name = "数据结构与算法",
                category = "专业基础课",
                credit = 4.0,
                score = "91",
                gpa = 4.1,
            ),
            JxfwGrade(
                term = "202501",
                code = "CS301",
                name = "操作系统原理",
                category = "专业核心课",
                credit = 3.0,
                score = "88",
                gpa = 3.8,
            ),
            JxfwGrade(
                term = "202502",
                code = "CS401",
                name = "计算机网络",
                category = "专业核心课",
                credit = 3.0,
                score = "95",
                gpa = 4.5,
            ),
        )

    private fun render(
        grades: List<JxfwGrade> = sampleGrades,
        darkMode: DarkMode = DarkMode.LIGHT,
    ) {
        rule.setContent {
            GokeTheme(Settings(darkMode = darkMode)) {
                GradesContent(
                    loggedIn = true,
                    gradesState = JxfwGradesState(grades = grades),
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onOpenEval = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    private fun addPlannedCourseInSheet(
        name: String,
        credit: String,
        score: String,
    ) {
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_add_planned)).performScrollTo().performClick()
        rule.waitForIdle()
        val allInputs = rule.onAllNodes(hasSetTextAction())
        val count = allInputs.fetchSemanticsNodes().size
        assertTrue("Expected at least 3 inputs in sheet, got $count", count >= 3)
        allInputs[count - 3].performTextInput(name)
        allInputs[count - 2].performTextClearance()
        allInputs[count - 2].performTextInput(credit)
        allInputs[count - 1].performTextClearance()
        allInputs[count - 1].performTextInput(score)
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_save)).performClick()
        rule.waitForIdle()
    }

    @Test
    fun scaleSwitcherChangesDisplayedGpaAcrossAllFourScales() {
        render()

        // Default GDUT 5.0: (4*3.4 + 4*4.1 + 3*3.8 + 3*4.5) / 14 = 54.9 / 14 = 3.92
        rule.onNodeWithText("3.92").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.grades_scale_gdut_5)).assertIsDisplayed()

        // Switch to Standard 4.0: (4*3.0 + 4*4.0 + 3*3.0 + 3*4.0) / 14 = 49 / 14 = 3.50
        rule.onNodeWithContentDescription(ctx.getString(R.string.grades_scale_switcher_cd)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_scale_standard_4)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3.50").assertIsDisplayed()

        // Switch to WES 4.0: (4*3.0 + 4*4.0 + 3*4.0 + 3*4.0) / 14 = 52 / 14 = 3.71
        rule.onNodeWithContentDescription(ctx.getString(R.string.grades_scale_switcher_cd)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_scale_wes_4)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3.71").assertIsDisplayed()

        // Switch to 100-point weighted average: (4*84 + 4*91 + 3*88 + 3*95) / 14 = 1249 / 14 = 89.2
        rule.onNodeWithContentDescription(ctx.getString(R.string.grades_scale_switcher_cd)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_scale_percentage_100)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("89.2").assertIsDisplayed()
    }

    @Test
    fun trendCardHidesForSingleTerm() {
        render(grades = sampleGrades.take(1))
        rule.onAllNodesWithText(ctx.getString(R.string.grades_trend_title)).assertCountEquals(0)
    }

    @Test
    fun trendCardShowsAndCollapsesForMultipleTerms() {
        render(grades = sampleGrades)
        rule.onNodeWithText(ctx.getString(R.string.grades_trend_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.grades_trend_term_legend)).assertIsDisplayed()

        // Collapse trend chart
        rule.onNodeWithText(ctx.getString(R.string.grades_trend_title)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_trend_term_legend)).assertCountEquals(0)
    }

    @Test
    fun simulatorScoreOverrideAndHypotheticalCourseUpdateDeltaAndResetCleanly() {
        val officialGrades = sampleGrades.toList()
        render(grades = officialGrades)

        // Enable simulator
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        // Add a hypothetical course
        addPlannedCourseInSheet(name = "机器学习基础", credit = "3", score = "95")

        // Simulated GPA header and planned course row should be visible
        rule.onNodeWithText(ctx.getString(R.string.grades_simulated_gpa)).performScrollTo().assertIsDisplayed()
        rule
            .onNodeWithText(ctx.getString(R.string.grades_sim_planned_name_prefix, "机器学习基础"))
            .performScrollTo()
            .assertIsDisplayed()

        // Reset simulator requires confirmation before returning to official baseline
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset)).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset_confirm_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset_confirm_action)).performClick()
        rule.waitForIdle()
        rule
            .onAllNodesWithText(ctx.getString(R.string.grades_sim_planned_name_prefix, "机器学习基础"))
            .assertCountEquals(0)
        rule.onNodeWithText("3.92").performScrollTo().assertIsDisplayed()

        // Official source grades list remains completely unmutated
        assertEquals("84", officialGrades.first().score)
        assertEquals(4, officialGrades.size)
    }

    @Test
    fun captureLightSimulatorScreenshot() {
        render(darkMode = DarkMode.LIGHT)
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        addPlannedCourseInSheet(name = "机器学习基础", credit = "4", score = "96")
        rule.onNodeWithText(ctx.getString(R.string.grades_simulated_gpa)).performScrollTo()
        rule.waitForIdle()
        saveShot("grades_simulator_trend_light")
    }

    @Test
    fun captureDarkSimulatorScreenshot() {
        render(darkMode = DarkMode.DARK)
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        addPlannedCourseInSheet(name = "机器学习基础", credit = "4", score = "96")
        rule.onNodeWithText(ctx.getString(R.string.grades_simulated_gpa)).performScrollTo()
        rule.waitForIdle()
        saveShot("grades_simulator_trend_dark")
    }

    private fun pressBack() {
        rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
    }

    private fun scrollListToText(text: String) {
        rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text))
        rule.waitForIdle()
    }

    @Test
    fun toggleOffSuspendsSimulationAndToggleOnRestoresDrafts() {
        render(grades = sampleGrades)

        // Official baseline: 3.92
        rule.onNodeWithText("3.92").assertIsDisplayed()

        // Enable simulator
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        // Override score on "高等数学 A" (official 84 -> simulated 98)
        scrollListToText("高等数学 A")
        rule.onNodeWithText("高等数学 A").performClick()
        rule.waitForIdle()
        val detailInputs = rule.onAllNodes(hasSetTextAction())
        val detailInputCount = detailInputs.fetchSemanticsNodes().size
        assertTrue("Expected override text input in detail sheet", detailInputCount >= 1)
        detailInputs[detailInputCount - 1].performTextClearance()
        detailInputs[detailInputCount - 1].performTextInput("98")
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_override_apply)).performClick()
        rule.waitForIdle()
        pressBack()

        // Add a planned hypothetical course
        scrollListToText(ctx.getString(R.string.grades_sim_add_planned))
        addPlannedCourseInSheet(name = "机器学习基础", credit = "3", score = "95")

        val overrideBadge = ctx.getString(R.string.grades_sim_score_override_badge, "98", "84")
        val plannedRowTitle = ctx.getString(R.string.grades_sim_planned_name_prefix, "机器学习基础")

        // Verify simulated state is active
        scrollListToText(ctx.getString(R.string.grades_simulated_gpa))
        rule.onNodeWithText(ctx.getString(R.string.grades_simulated_gpa)).assertIsDisplayed()
        scrollListToText(plannedRowTitle)
        rule.onNodeWithText(plannedRowTitle).assertIsDisplayed()
        scrollListToText(overrideBadge)
        rule.onNodeWithText(overrideBadge).assertIsDisplayed()

        // Toggle simulator off: official grades must immediately return while drafts stay paused
        scrollListToText(ctx.getString(R.string.grades_sim_title))
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        scrollListToText(ctx.getString(R.string.grades_weighted_gpa))
        rule.onNodeWithText(ctx.getString(R.string.grades_weighted_gpa)).assertIsDisplayed()
        rule.onNodeWithText("3.92").assertIsDisplayed()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_simulated_gpa)).assertCountEquals(0)
        rule.onAllNodesWithText(plannedRowTitle).assertCountEquals(0)
        rule.onAllNodesWithText(overrideBadge).assertCountEquals(0)
        scrollListToText(ctx.getString(R.string.grades_sim_paused_draft_hint))
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_paused_draft_hint)).assertIsDisplayed()
        scrollListToText(ctx.getString(R.string.grades_weighted_gpa))
        saveShot("grades_simulator_paused_draft")

        // Course row shows official score and detail sheet does not apply hidden override
        scrollListToText("高等数学 A")
        rule.onNodeWithText("高等数学 A").assertIsDisplayed()
        rule.onNodeWithText("84").assertIsDisplayed()
        rule.onNodeWithText("高等数学 A").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_sim_override_section)).assertCountEquals(0)
        pressBack()

        // Independent category filter still works when simulator is off
        scrollListToText("公共基础课")
        rule.onNodeWithText("公共基础课").performClick()
        rule.waitForIdle()
        scrollListToText(ctx.getString(R.string.grades_filtered_gpa))
        rule.onNodeWithText(ctx.getString(R.string.grades_filtered_gpa)).assertIsDisplayed()
        scrollListToText(ctx.getString(R.string.grades_filter_all))
        rule.onNodeWithText(ctx.getString(R.string.grades_filter_all)).performClick()
        rule.waitForIdle()
        scrollListToText(ctx.getString(R.string.grades_weighted_gpa))
        rule.onNodeWithText(ctx.getString(R.string.grades_weighted_gpa)).assertIsDisplayed()

        // Toggle simulator back on: drafts are restored without re-entry
        scrollListToText(ctx.getString(R.string.grades_sim_title))
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()

        scrollListToText(ctx.getString(R.string.grades_simulated_gpa))
        rule.onNodeWithText(ctx.getString(R.string.grades_simulated_gpa)).assertIsDisplayed()
        scrollListToText(plannedRowTitle)
        rule.onNodeWithText(plannedRowTitle).assertIsDisplayed()
        scrollListToText(overrideBadge)
        rule.onNodeWithText(overrideBadge).assertIsDisplayed()

        // Reset clears drafts after confirmation so toggling off afterward hides the paused-draft subtitle
        scrollListToText(ctx.getString(R.string.grades_sim_reset))
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset_confirm_action)).performClick()
        rule.waitForIdle()
        scrollListToText(ctx.getString(R.string.grades_sim_title))
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(ctx.getString(R.string.grades_sim_paused_draft_hint)).assertCountEquals(0)
    }

    @Test
    fun selectedScalePersistsAcrossReloadViaSettingsStore() {
        ctx
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        var activeStore by mutableStateOf(SettingsStore(ctx))
        var reloadGeneration by mutableIntStateOf(0)

        rule.setContent {
            val store = activeStore
            val settings by store.flow.collectAsStateWithLifecycle()
            GokeTheme(settings) {
                key(reloadGeneration) {
                    GradesContent(
                        loggedIn = true,
                        gradesState = JxfwGradesState(grades = sampleGrades),
                        selectedScale = settings.gpaScale,
                        onSelectScale = { scale -> store.update { it.copy(gpaScale = scale) } },
                        onBack = {},
                        onOpenJxfw = {},
                        onRefresh = {},
                        onOpenEval = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        // Initial default is GDUT 5.0 (3.92)
        assertEquals(GpaScale.GDUT_5, activeStore.value.gpaScale)
        rule.onNodeWithText("3.92").assertIsDisplayed()

        // Switch to Standard 4.0 (3.50)
        rule.onNodeWithContentDescription(ctx.getString(R.string.grades_scale_switcher_cd)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_scale_standard_4)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("3.50").assertIsDisplayed()
        assertEquals(GpaScale.STANDARD_4, activeStore.value.gpaScale)

        // Simulate app restart / screen recreation with a fresh SettingsStore reading SharedPreferences
        val reloadedStore = SettingsStore(ctx)
        assertEquals(GpaScale.STANDARD_4, reloadedStore.value.gpaScale)
        rule.runOnUiThread {
            activeStore = reloadedStore
            reloadGeneration += 1
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.grades_scale_standard_4)).assertIsDisplayed()
        rule.onNodeWithText("3.50").assertIsDisplayed()
    }
}
