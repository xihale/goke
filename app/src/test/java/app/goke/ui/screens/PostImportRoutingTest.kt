package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.importer.CourseCsvImporter
import app.goke.core.importer.ImportTargetMode
import app.goke.core.model.Course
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
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class PostImportRoutingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun seedSemesters(
        primary: Semester,
        vararg others: Semester,
        courses: List<Course> = emptyList(),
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
        val allSemesters = listOf(primary) + others
        app.repo.commit(
            ChangeSet(
                id = "seed-${System.nanoTime()}",
                description = "seed",
                source = Source.MANUAL,
                createdAt = 100L,
                changes = allSemesters.map { Change.Add(it) } + courses.map { Change.Add(it) },
            ),
        )
    }

    @Test
    fun `resolveImportTargetSemesterId returns existing or new semester id by target mode`() {
        assertEquals(
            "sem-existing",
            resolveImportTargetSemesterId(
                mode = ImportTargetMode.EXISTING_SEMESTER,
                selectedExistingSemesterId = "sem-existing",
                newSemesterId = "sem-new",
            ),
        )
        assertNull(
            resolveImportTargetSemesterId(
                mode = ImportTargetMode.EXISTING_SEMESTER,
                selectedExistingSemesterId = null,
                newSemesterId = "sem-new",
            ),
        )
        assertEquals(
            "sem-new",
            resolveImportTargetSemesterId(
                mode = ImportTargetMode.NEW_REFERENCE,
                selectedExistingSemesterId = "sem-existing",
                newSemesterId = "sem-new",
            ),
        )
        assertEquals(
            "sem-new",
            resolveImportTargetSemesterId(
                mode = ImportTargetMode.AUTO_PRIMARY,
                selectedExistingSemesterId = "sem-existing",
                newSemesterId = "sem-new",
            ),
        )
    }

    @Test
    fun `finishImportNavigation sets pendingSemesterId only for Tab TIMETABLE and clears stack`() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Data)
        nav.push(Route.Import(uri = null))

        finishImportNavigation(nav, Tab.TIMETABLE, targetSemesterId = "sem-ref-1")

        assertEquals(Tab.TIMETABLE, nav.tab)
        assertEquals("sem-ref-1", nav.pendingSemesterId)
        assertFalse(nav.onRoute)

        val calNav = Nav(initialTab = Tab.ME)
        calNav.push(Route.Import(uri = null))
        finishImportNavigation(calNav, Tab.CALENDAR, targetSemesterId = "should-be-ignored")

        assertEquals(Tab.CALENDAR, calNav.tab)
        assertNull(calNav.pendingSemesterId)
        assertFalse(calNav.onRoute)
    }

    @Test
    fun `ImportActionFooter exposes both preview and direct apply with double-submit guard`() {
        val course =
            Course(
                id = "c-1",
                semesterId = "sem-1",
                name = "软件工程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1, 2),
                source = Source.IMPORT,
                updatedAt = 10L,
            )
        val cs =
            ChangeSet(
                id = "cs-footer",
                description = "import",
                source = Source.IMPORT,
                createdAt = 10L,
                changes = listOf(Change.Add(course)),
            )
        var previewClicks = 0
        var applyClicks = 0

        rule.setContent {
            GokeTheme(Settings()) {
                var committed by remember { mutableStateOf(false) }
                Column(Modifier.padding(16.dp)) {
                    ImportActionFooter(
                        cs = cs,
                        committed = committed,
                        canPreview = true,
                        applyLabelRes = R.string.apply_changes,
                        onPreview = { previewClicks++ },
                        onApply = {
                            if (committed) return@ImportActionFooter
                            committed = true
                            applyClicks++
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        val previewBtn = rule.onNodeWithText(ctx.getString(R.string.shift_preview_on_timetable))
        val applyBtn = rule.onNodeWithText(ctx.getString(R.string.apply_changes))
        previewBtn.assertIsDisplayed()
        applyBtn.assertIsDisplayed()

        // Capture visual verification screenshot of the unified action footer
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("/tmp/import_action_footer_existing_semester.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 0L)

        previewBtn.performClick()
        assertEquals(1, previewClicks)

        applyBtn.performClick()
        rule.waitForIdle()
        assertEquals(1, applyClicks)
        applyBtn.assertIsNotEnabled()
        previewBtn.assertIsNotEnabled()
    }

    @Test
    fun `ImportScreen CSV existing-semester import shows both preview and direct apply and targets selected semester`() {
        val primary =
            Semester(
                id = "sem-primary-csv",
                name = "2026 主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        val secondary =
            Semester(
                id = "sem-secondary-csv",
                name = "2026 备选学期",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = false,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary, secondary)

        val csvFile = File(ctx.cacheDir, "courses_test.csv")
        csvFile.writeText(CourseCsvImporter.templateCsv())

        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Import(uri = Uri.fromFile(csvFile).toString(), targetSemesterId = secondary.id))

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    ImportScreen(
                        uri = Uri.fromFile(csvFile).toString(),
                        onBack = { nav.pop() },
                        targetSemesterId = secondary.id,
                    )
                }
            }
        }

        val previewLabel = ctx.getString(R.string.shift_preview_on_timetable)
        val applyLabel = ctx.getString(R.string.apply_changes)
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(previewLabel).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText(applyLabel).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText(previewLabel).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(applyLabel).performScrollTo().assertIsDisplayed()

        // Capture visual verification screenshot of ImportScreen non-JSON existing-semester buttons
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("/tmp/import_screen_csv_existing_semester.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 0L)

        rule.onNodeWithText(applyLabel).performClick()
        rule.waitForIdle()

        assertEquals(Tab.TIMETABLE, nav.tab)
        assertEquals(secondary.id, nav.pendingSemesterId)
        assertFalse(nav.onRoute)
    }

    @Test
    fun `ImportScreen non-course ICS import routes to Tab CALENDAR without setting pendingSemesterId`() {
        val primary =
            Semester(
                id = "sem-primary-ics",
                name = "2026 主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val icsContent =
            """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//Goke//Test//EN
            BEGIN:VEVENT
            UID:exam-1@goke.test
            DTSTART:20261015T090000Z
            DTEND:20261015T110000Z
            SUMMARY:期末考试复习
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()
        val icsFile = File(ctx.cacheDir, "events_test.ics")
        icsFile.writeText(icsContent)

        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Import(uri = Uri.fromFile(icsFile).toString()))

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    ImportScreen(
                        uri = Uri.fromFile(icsFile).toString(),
                        onBack = { nav.pop() },
                    )
                }
            }
        }

        val applyLabel = ctx.getString(R.string.apply_changes)
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(applyLabel).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onAllNodesWithText(ctx.getString(R.string.shift_preview_on_timetable)).assertCountEquals(0)
        rule.onNodeWithText(applyLabel).performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(Tab.CALENDAR, nav.tab)
        assertNull(nav.pendingSemesterId)
        assertFalse(nav.onRoute)
    }

    @Test
    fun `TimetableScreen keeps pendingSemesterId until async commit lands then switches and clears it`() {
        val primary =
            Semester(
                id = "sem-primary-async",
                name = "主课表学期",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        val pendingRefId = "sem-ref-async-1"
        nav.pendingSemesterId = pendingRefId

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()

        // Commit has not landed yet, so pendingSemesterId must NOT be cleared prematurely
        assertEquals(pendingRefId, nav.pendingSemesterId)

        // Now simulate the async repository commit landing with the new reference semester
        val refSem =
            Semester(
                id = pendingRefId,
                name = "同学参考课表",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = false,
                isReference = true,
                updatedAt = 20L,
            )
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "cs-async-ref",
                    description = "add ref",
                    source = Source.IMPORT,
                    createdAt = 20L,
                    changes = listOf(Change.Add(refSem)),
                ),
            )
        }

        rule.waitUntil(5_000) {
            nav.pendingSemesterId == null &&
                rule.onAllNodesWithText(refSem.name).fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(nav.pendingSemesterId)
    }

    @Test
    fun `TimetableScreen clears pendingSemesterId when user discards preview or returns to primary`() {
        val primary =
            Semester(
                id = "sem-primary-discard",
                name = "主课表",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val previewCourse =
            Course(
                id = "c-preview-1",
                semesterId = primary.id,
                name = "预览课程",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = setOf(1),
                source = Source.IMPORT,
                updatedAt = 20L,
            )
        val previewCs =
            ChangeSet(
                id = "cs-preview-discard",
                description = "preview",
                source = Source.IMPORT,
                createdAt = 20L,
                changes = listOf(Change.Add(previewCourse)),
            )
        app.advanced.stagePreview(previewCs, showOnTimetable = true)

        val nav = Nav(initialTab = Tab.TIMETABLE)
        nav.pendingSemesterId = "sem-preview-uncommitted"

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    TimetableScreen()
                }
            }
        }
        rule.waitForIdle()
        assertEquals("sem-preview-uncommitted", nav.pendingSemesterId)

        rule.onNodeWithText(ctx.getString(R.string.discard)).performClick()
        rule.waitForIdle()

        assertNull(nav.pendingSemesterId)
        assertFalse(app.advanced.state.value.previewOnTimetable)
    }

    @Test
    fun `ImportScreen timetable JSON renders shared plan section, metadata switch, week warning, and commits`() {
        val primary =
            Semester(
                id = "sem-primary-json",
                name = "2026 主课表",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 16,
                isCurrent = true,
                isReference = false,
                updatedAt = 10L,
            )
        seedSemesters(primary)

        val payload =
            SharedTimetablePayload(
                name = "软件工程课表",
                updatedAt = 20L,
                semester =
                    SharedSemester(
                        name = "2026 秋季",
                        week1Monday = "2026-09-07",
                        totalWeeks = 20,
                        periods = emptyList(),
                    ),
                courses =
                    listOf(
                        SharedCourse(
                            name = "编译原理",
                            teacher = "张老师",
                            room = "A201",
                            dayOfWeek = 2,
                            startPeriod = 3,
                            endPeriod = 4,
                            weeks = listOf(1, 2, 18),
                            colorIndex = 0,
                            kind = "COURSE",
                            note = "",
                        ),
                    ),
            )
        val jsonFile = File(ctx.cacheDir, "timetable_share.json")
        jsonFile.writeText(payload.toJson())

        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Import(uri = Uri.fromFile(jsonFile).toString(), targetSemesterId = primary.id))

        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = remember(nav) { Actions(app, scope, nav) }
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(Settings()) {
                    ImportScreen(
                        uri = Uri.fromFile(jsonFile).toString(),
                        onBack = { nav.pop() },
                        targetSemesterId = primary.id,
                    )
                }
            }
        }

        val subtitle = ctx.getString(R.string.import_kind_timetable_json)
        val weeksExceed = ctx.getString(R.string.import_weeks_exceed, 18, 16)
        val metaToggle = ctx.getString(R.string.import_wakeup_apply_meta)
        val applyLabel = ctx.getString(R.string.apply_changes)
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(subtitle).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText(metaToggle).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText(subtitle).assertIsDisplayed()
        rule.onNodeWithText(weeksExceed).assertIsDisplayed()
        rule.onNodeWithText(metaToggle).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_pick_again)).performScrollTo().assertIsDisplayed()

        // Capture visual verification screenshot of TimetableImportPlanSection
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("/tmp/import_screen_timetable_json_plan.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 0L)

        // Enabling semester metadata toggle clears the week-overflow warning
        rule.onNodeWithText(metaToggle).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(weeksExceed).assertCountEquals(0)

        rule.onNodeWithText(applyLabel).performScrollTo().performClick()
        rule.waitForIdle()

        assertEquals(Tab.TIMETABLE, nav.tab)
        assertEquals(primary.id, nav.pendingSemesterId)
        assertFalse(nav.onRoute)
    }
}
