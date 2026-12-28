package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.resolveCustomCourseColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class GlobalSearchSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun courseSearchHitRendersCustomCourseColorAndSectionLabel() {
        val customArgb = 0xFFE55353.toInt()
        val expectedBg = resolveCustomCourseColors(customArgb, dark = false).first.toArgb()
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 20,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 1L,
            )
        val course =
            Course(
                id = "course-custom-1",
                semesterId = sem.id,
                name = "编译原理",
                teacher = "张老师",
                room = "教1-201",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 0,
                customColor = customArgb,
                source = Source.MANUAL,
                updatedAt = 1L,
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses = listOf(course),
            )

        rule.setContent {
            val nav = rememberNav()
            GokeTheme(settings = Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalNav provides nav) {
                    GlobalSearchSheet(snap = snap, onDismiss = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNode(hasSetTextAction()).performTextInput("编译")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("global-search-results").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        val expectedSection =
            ctx.getString(
                R.string.global_search_section_count,
                ctx.getString(R.string.global_search_cat_courses),
                1,
            )
        rule.onNodeWithTag("global-search-results").assertIsDisplayed()
        rule.onNodeWithText(expectedSection).assertIsDisplayed()
        rule.onNodeWithText("编译原理").assertIsDisplayed()

        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val shot = File("/tmp/global_search_custom_color.png")
        shot.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val targetR = android.graphics.Color.red(expectedBg)
        val targetG = android.graphics.Color.green(expectedBg)
        val targetB = android.graphics.Color.blue(expectedBg)
        var matchedPixels = 0
        for (y in 0 until bmp.height step 2) {
            for (x in 0 until bmp.width step 2) {
                val px = bmp.getPixel(x, y)
                if (
                    abs(android.graphics.Color.red(px) - targetR) <= 4 &&
                    abs(android.graphics.Color.green(px) - targetG) <= 4 &&
                    abs(android.graphics.Color.blue(px) - targetB) <= 4
                ) {
                    matchedPixels++
                }
            }
        }
        assertTrue(
            "Expected custom course badge color pixels in GlobalSearchSheet, found $matchedPixels",
            matchedPixels > 20,
        )
    }

    @Test
    fun stateTransitionsResetFooterAndReducedMotionWorkCleanly() {
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 20,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 1L,
            )
        val course =
            Course(
                id = "course-1",
                semesterId = sem.id,
                name = "操作系统",
                teacher = "李老师",
                room = "教2-101",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                colorIndex = 1,
                source = Source.MANUAL,
                updatedAt = 1L,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(course))

        rule.setContent {
            val nav = rememberNav()
            GokeTheme(settings = Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalNav provides nav, LocalReduceMotion provides true) {
                    GlobalSearchSheet(snap = snap, onDismiss = {})
                }
            }
        }
        rule.waitForIdle()

        // Blank query shows hint and hides Reset footer
        val hintText = ctx.getString(R.string.global_search_hint)
        val resetText = ctx.getString(R.string.global_search_reset)
        val emptyText = ctx.getString(R.string.global_search_empty)
        rule.onNodeWithText(hintText).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText(resetText).fetchSemanticsNodes().isEmpty())

        // Typing a matching query swaps to results and reveals Reset footer
        rule.onNode(hasSetTextAction()).performTextInput("操作")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("global-search-results").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText("操作系统").assertIsDisplayed()
        rule.onNodeWithText(resetText).assertIsDisplayed()

        // Typing an unmatched query swaps to empty state
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("完全不存在的课程")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(emptyText).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText(emptyText).assertIsDisplayed()

        // Tapping Reset returns to hint state and collapses Reset footer
        val resetButtons = rule.onAllNodesWithText(resetText)
        resetButtons[resetButtons.fetchSemanticsNodes().lastIndex].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(hintText).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText(resetText).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun tappingCurrentSemesterCourseStillSetsPendingSemesterIdAndMultiSemesterShowsSemesterSubtitle() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 20,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 2L,
            )
        val pastSem =
            Semester(
                id = "sem-past",
                name = "2026春",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 20,
                periods = GdutPeriods.default,
                isCurrent = false,
                updatedAt = 1L,
            )
        val currentCourse =
            Course(
                id = "course-current",
                semesterId = currentSem.id,
                name = "高等数学",
                teacher = "陈老师",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                colorIndex = 0,
                source = Source.MANUAL,
                updatedAt = 2L,
            )
        val pastCourse =
            Course(
                id = "course-past",
                semesterId = pastSem.id,
                name = "高等数学",
                teacher = "刘老师",
                room = "教3-202",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                colorIndex = 1,
                source = Source.MANUAL,
                updatedAt = 1L,
            )
        val snap = Snapshot(semesters = listOf(currentSem, pastSem), courses = listOf(currentCourse, pastCourse))
        val nav = Nav(initialTab = Tab.TODO)
        var dismissed = false

        rule.setContent {
            GokeTheme(settings = Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalNav provides nav, LocalReduceMotion provides true) {
                    GlobalSearchSheet(snap = snap, onDismiss = { dismissed = true })
                }
            }
        }
        rule.waitForIdle()

        rule.onNode(hasSetTextAction()).performTextInput("高等数学")
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("陈老师 · 教1-101 · 2026秋").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText("刘老师 · 教3-202 · 2026春").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        rule.onNodeWithText("陈老师 · 教1-101 · 2026秋").assertIsDisplayed()
        rule.onNodeWithText("刘老师 · 教3-202 · 2026春").assertIsDisplayed()

        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val shot = File("/tmp/global_search_multi_semester.png")
        shot.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        rule.onNodeWithText("陈老师 · 教1-101 · 2026秋").performClick()
        rule.waitForIdle()

        assertTrue(dismissed)
        assertEquals(currentSem.id, nav.pendingSemesterId)
        assertEquals(currentCourse.id, nav.pendingCourseId)
        assertEquals(Tab.TIMETABLE, nav.tab)
    }
}
