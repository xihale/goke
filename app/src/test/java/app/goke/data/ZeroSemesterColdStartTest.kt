package app.goke.data

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.importer.ImportPlanner
import app.goke.core.importer.ImportTargetMode
import app.goke.core.model.Snapshot
import app.goke.notify.ReminderScheduler
import app.goke.share.Sharing
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** 校验全新零学期冷启动不预置占位学期、loadIfEmpty 不重复读库、空态引导与空学期导出/提醒守卫。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class ZeroSemesterColdStartTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `clean repository load leaves semesters empty and loadIfEmpty avoids redundant reload`() =
        runBlocking {
            app.repo.load()
            assertTrue(app.repo.ready.value)
            assertTrue(
                app.repo.snapshot.value.semesters
                    .isEmpty(),
            )
            assertNull(app.repo.snapshot.value.currentSemester)

            val loadsBefore = app.repo.loadCount
            val campusHost = app.createCampusHost()
            campusHost.repo.loadIfEmpty()
            assertEquals("loadIfEmpty must not reload once ready == true", loadsBefore, app.repo.loadCount)

            // Default import routing activates AUTO_PRIMARY on zero-semester installs
            val activeSemesters =
                app.repo.snapshot.value.semesters
                    .filter { it.deletedAt == null }
            assertEquals(ImportTargetMode.AUTO_PRIMARY, ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = false))
            assertEquals(ImportTargetMode.AUTO_PRIMARY, ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = true))

            // Explicit ensureDefaultSemester still creates the default semester on demand
            campusHost.repo.ensureDefaultSemester()
            assertEquals(1, app.repo.snapshot.value.semesters.size)
            assertNotNull(app.repo.snapshot.value.currentSemester)
        }

    @Test
    fun `zero-semester exports and reminder scheduling handle null currentSemester cleanly`() =
        runBlocking {
            val emptySnap = Snapshot()
            assertNull(Sharing.exportTimetableXlsx(ctx, emptySnap))
            assertNull(Sharing.exportTimetableIcs(ctx, emptySnap))
            assertNull(Sharing.exportTimetableJson(ctx, emptySnap, "Empty"))
            assertNull(Sharing.exportTimetableImage(ctx, emptySnap, Settings(), week = 1))

            // Reminder scheduler handles zero-semester snapshot without throwing
            val scheduler = ReminderScheduler(ctx, bootCountProvider = { 1 })
            scheduler.reschedule(emptySnap, Settings(remindCourse = true, remindTask = true), LocalDateTime.of(2026, 9, 14, 8, 0))
        }

    @Test
    fun `timetable screen shows empty onboarding hub with four direct actions on clean install`() {
        runBlocking {
            app.repo.load()
        }
        val nav = Nav()
        rule.setContent {
            val scope = rememberCoroutineScope()
            val actions = Actions(app, scope, nav)
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(settings = Settings()) {
                    TimetableScreen()
                }
            }
        }

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_jw)).performClick()
        assertTrue(nav.topEntry?.route is Route.Jxfw)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_manual_title)).performClick()
        assertTrue(nav.topEntry?.route is Route.EditTimetable)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_file)).performClick()
        assertTrue(nav.topEntry?.route is Route.Import)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_share)).performClick()
        assertTrue(nav.topEntry?.route is Route.ShareImport)
    }
}
