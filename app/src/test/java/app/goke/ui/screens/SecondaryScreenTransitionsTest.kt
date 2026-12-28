package app.goke.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.GpaScale
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwTermGpaTrendPoint
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class SecondaryScreenTransitionsTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun assignStableGradeKeysDisambiguatesDuplicateRecords() {
        val dup =
            JxfwGrade(
                term = "202501",
                code = "CS101",
                name = "Algorithms",
                credit = 3.0,
                score = "88",
                gpa = 3.8,
                examType = "正常考试",
                studyMode = "初修",
                status = "正常",
            )
        val retake = dup.copy(examType = "补考", score = "92", gpa = 4.0)
        val keyed = assignStableGradeKeys(listOf(dup, dup, retake), sectionPrefix = "g")

        val keys = keyed.map { it.first }
        assertEquals(3, keys.size)
        assertEquals(3, keys.toSet().size)
        assertTrue(keys[0].endsWith("|0"))
        assertTrue(keys[1].endsWith("|1"))
        assertTrue(keys[2].endsWith("|0"))
    }

    @Test
    fun assignStableGradeKeysRemainsStableAcrossFiltering() {
        val math = JxfwGrade(term = "202501", code = "MA101", name = "Calculus", score = "90")
        val physics = JxfwGrade(term = "202501", code = "PH101", name = "Physics", score = "85")
        val english = JxfwGrade(term = "202502", code = "EN101", name = "English", score = "95")

        val allKeyed = assignStableGradeKeys(listOf(math, physics, english), sectionPrefix = "g")
        val filteredKeyed = assignStableGradeKeys(listOf(physics, english), sectionPrefix = "g")

        assertEquals(allKeyed[1].first, filteredKeyed[0].first)
        assertEquals(allKeyed[2].first, filteredKeyed[1].first)
    }

    @Test
    fun assignStableGradeKeysIsolatesSections() {
        val grade = JxfwGrade(term = "202501", code = "CS101", name = "Algorithms", score = "88")
        val mainKey = assignStableGradeKeys(listOf(grade), sectionPrefix = "g").single().first
        val preKey = assignStableGradeKeys(listOf(grade), sectionPrefix = "pre").single().first
        val exKey = assignStableGradeKeys(listOf(grade), sectionPrefix = "ex").single().first

        assertEquals(3, setOf(mainKey, preKey, exKey).size)
    }

    @Test
    fun gradesTrendCardAccordionSnapsImmediatelyWhenReduceMotionEnabled() {
        val context = ApplicationProvider.getApplicationContext<SmokeTestApp>()
        val legendText = context.getString(R.string.grades_trend_term_legend)
        val points =
            listOf(
                JxfwTermGpaTrendPoint(
                    term = "202401",
                    termGpa = 3.6,
                    cumulativeGpa = 3.6,
                    termCredits = 20.0,
                    cumulativeCredits = 20.0,
                    courseCount = 6,
                ),
                JxfwTermGpaTrendPoint(
                    term = "202402",
                    termGpa = 3.9,
                    cumulativeGpa = 3.75,
                    termCredits = 22.0,
                    cumulativeCredits = 42.0,
                    courseCount = 7,
                ),
            )
        var expanded by mutableStateOf(false)
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    GradesTrendCard(
                        points = points,
                        scale = GpaScale.STANDARD_4,
                        selectedTerm = null,
                        expanded = expanded,
                        onToggleExpanded = { expanded = !expanded },
                        onSelectTerm = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(legendText).assertDoesNotExist()

        rule.runOnUiThread {
            expanded = true
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(legendText).assertIsDisplayed()

        rule.runOnUiThread {
            expanded = false
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(legendText).assertDoesNotExist()
    }
}
