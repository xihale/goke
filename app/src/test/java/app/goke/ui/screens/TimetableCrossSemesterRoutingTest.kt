package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TimetableCrossSemesterRoutingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun seedData(
        semesters: List<Semester>,
        courses: List<Course>,
    ) = runBlocking {
        app.repo.load()
        val existing =
            app.repo.snapshot.value
                .live()
        val clearChanges =
            existing.courses.map { Change.Remove(it) } +
                existing.semesters.map { Change.Remove(it) } +
                existing.tasks.map { Change.Remove(it) }
        if (clearChanges.isNotEmpty()) {
            app.repo.commit(
                ChangeSet(
                    id = "clear-${System.nanoTime()}",
                    description = "clear",
                    source = Source.MANUAL,
                    createdAt = 50L,
                    changes = clearChanges,
                ),
            )
        }
        app.repo.commit(
            ChangeSet(
                id = "seed-${System.nanoTime()}",
                description = "seed",
                source = Source.MANUAL,
                createdAt = 100L,
                changes = semesters.map { Change.Add(it) } + courses.map { Change.Add(it) },
            ),
        )
    }

    private fun mondayOfThisWeek(): LocalDate = LocalDate.now().with(DayOfWeek.MONDAY)

    private fun mountTimetable(nav: Nav) {
        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
                LocalReduceMotion provides true,
            ) {
                GokeTheme(Settings()) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `pending non-current semester course switches semester scrolls to week and opens CourseSheet`() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = mondayOfThisWeek(),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 10L,
            )
        val pastSem =
            Semester(
                id = "sem-past",
                name = "2025秋",
                week1Monday = mondayOfThisWeek().minusWeeks(30),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = false,
                updatedAt = 5L,
            )
        val pastCourse =
            Course(
                id = "course-past-only",
                semesterId = pastSem.id,
                name = "离散数学",
                teacher = "赵老师",
                room = "教四-401",
                dayOfWeek = 2,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(5, 6),
                source = Source.MANUAL,
                updatedAt = 5L,
            )
        seedData(semesters = listOf(currentSem, pastSem), courses = listOf(pastCourse))

        val nav = Nav(initialTab = Tab.TIMETABLE)
        mountTimetable(nav)

        // Simulate tapping pastCourse in GlobalSearchSheet (both pendingSemesterId and pendingCourseId set)
        rule.runOnIdle {
            nav.pendingSemesterId = pastSem.id
            nav.pendingCourseId = pastCourse.id
        }

        val teacherLabel = ctx.getString(R.string.label_teacher)
        val expectedWeekLabel = ctx.getString(R.string.week_n, 6)
        rule.waitUntil(5_000) {
            nav.pendingSemesterId == null &&
                nav.pendingCourseId == null &&
                rule.onAllNodesWithText(teacherLabel).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        assertFalse("Should open CourseSheet, not push Route.CourseEdit", nav.onRoute)
        assertNull(nav.pendingSemesterId)
        assertNull(nav.pendingCourseId)
        rule.onNodeWithText(pastSem.name).assertIsDisplayed()
        rule.onNodeWithText(expectedWeekLabel).assertIsDisplayed()
        rule.onNodeWithText(teacherLabel).assertIsDisplayed()
        rule.onAllNodesWithText("赵老师").onLast().assertIsDisplayed()

        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val shot = File("/tmp/timetable_cross_semester_course_sheet.png")
        shot.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `pending current-semester course while viewing past semester returns to primary and opens CourseSheet`() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = mondayOfThisWeek(),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 10L,
            )
        val pastSem =
            Semester(
                id = "sem-past",
                name = "2025秋",
                week1Monday = mondayOfThisWeek().minusWeeks(30),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = false,
                updatedAt = 5L,
            )
        val currentCourse =
            Course(
                id = "course-current-only",
                semesterId = currentSem.id,
                name = "操作系统",
                teacher = "孙老师",
                room = "教二-105",
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                weeks = setOf(1, 2),
                source = Source.MANUAL,
                updatedAt = 10L,
            )
        seedData(semesters = listOf(currentSem, pastSem), courses = listOf(currentCourse))

        val nav = Nav(initialTab = Tab.TIMETABLE)
        // Start viewing the past semester
        nav.pendingSemesterId = pastSem.id
        mountTimetable(nav)

        rule.waitUntil(5_000) {
            nav.pendingSemesterId == null &&
                rule.onAllNodesWithText(pastSem.name).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        // Simulate tapping currentCourse in GlobalSearchSheet while viewing pastSem
        rule.runOnIdle {
            nav.pendingSemesterId = currentSem.id
            nav.pendingCourseId = currentCourse.id
        }

        val teacherLabel = ctx.getString(R.string.label_teacher)
        rule.waitUntil(5_000) {
            nav.pendingSemesterId == null &&
                nav.pendingCourseId == null &&
                rule.onAllNodesWithText(teacherLabel).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        assertFalse("Should open CourseSheet, not push Route.CourseEdit", nav.onRoute)
        assertNull(nav.pendingSemesterId)
        assertNull(nav.pendingCourseId)
        // Non-primary banner for pastSem must be gone because viewedSemesterId reset to null (primary)
        assertTrue(rule.onAllNodesWithText(pastSem.name).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText(teacherLabel).assertIsDisplayed()
        rule.onAllNodesWithText("孙老师").onLast().assertIsDisplayed()
    }

    @Test
    fun `deep link course targeting another live semester switches semester and opens CourseSheet`() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = mondayOfThisWeek(),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 10L,
            )
        val otherSem =
            Semester(
                id = "sem-other",
                name = "2027春",
                week1Monday = mondayOfThisWeek().plusWeeks(25),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = false,
                updatedAt = 12L,
            )
        val otherCourse =
            Course(
                id = "course-deeplink-other",
                semesterId = otherSem.id,
                name = "人工智能导论",
                teacher = "周老师",
                room = "工学馆-302",
                dayOfWeek = 4,
                startPeriod = 5,
                endPeriod = 6,
                weeks = setOf(3, 4),
                source = Source.MANUAL,
                updatedAt = 12L,
            )
        seedData(semesters = listOf(currentSem, otherSem), courses = listOf(otherCourse))

        val nav = Nav(initialTab = Tab.TIMETABLE)
        mountTimetable(nav)

        // Simulate DeepLink.Course: sets only pendingCourseId without pendingSemesterId
        rule.runOnIdle {
            nav.pendingCourseId = otherCourse.id
        }

        val teacherLabel = ctx.getString(R.string.label_teacher)
        rule.waitUntil(5_000) {
            nav.pendingCourseId == null &&
                rule.onAllNodesWithText(teacherLabel).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        assertFalse("DeepLink.Course should open CourseSheet, not Route.CourseEdit", nav.onRoute)
        assertNull(nav.pendingCourseId)
        rule.onNodeWithText(otherSem.name).assertIsDisplayed()
        rule.onNodeWithText(teacherLabel).assertIsDisplayed()
        rule.onAllNodesWithText("周老师").onLast().assertIsDisplayed()
    }

    @Test
    fun `course in active semester with no occurrences falls back to Route CourseEdit and clears pendingCourseId`() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = mondayOfThisWeek(),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 10L,
            )
        val emptyWeeksCourse =
            Course(
                id = "course-no-weeks",
                semesterId = currentSem.id,
                name = "无周次课程",
                teacher = "钱老师",
                room = "教一-102",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = emptySet(),
                source = Source.MANUAL,
                updatedAt = 10L,
            )
        seedData(semesters = listOf(currentSem), courses = listOf(emptyWeeksCourse))

        val nav = Nav(initialTab = Tab.TIMETABLE)
        mountTimetable(nav)

        rule.runOnIdle {
            nav.pendingCourseId = emptyWeeksCourse.id
        }
        rule.waitUntil(5_000) { nav.pendingCourseId == null && nav.onRoute }
        rule.waitForIdle()

        assertNull(nav.pendingCourseId)
        assertEquals(Route.CourseEdit(id = emptyWeeksCourse.id), nav.topEntry?.route)
    }

    @Test
    fun `missing course id clears pendingCourseId and falls back to Route CourseEdit without looping`() {
        val currentSem =
            Semester(
                id = "sem-current",
                name = "2026秋",
                week1Monday = mondayOfThisWeek(),
                totalWeeks = 18,
                periods = GdutPeriods.default,
                isCurrent = true,
                updatedAt = 10L,
            )
        seedData(semesters = listOf(currentSem), courses = emptyList())

        val nav = Nav(initialTab = Tab.TIMETABLE)
        mountTimetable(nav)

        rule.runOnIdle {
            nav.pendingCourseId = "course-does-not-exist"
        }
        rule.waitUntil(5_000) { nav.pendingCourseId == null && nav.onRoute }
        rule.waitForIdle()

        assertNull(nav.pendingCourseId)
        assertEquals(Route.CourseEdit(id = "course-does-not-exist"), nav.topEntry?.route)
    }
}
