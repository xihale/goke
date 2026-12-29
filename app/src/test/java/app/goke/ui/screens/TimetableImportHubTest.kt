package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.jxfw.JxfwState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

/** 课表空状态统一导入中心与零课程横幅测试及截图验证。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TimetableImportHubTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    private fun clearAllSemesters() {
        runBlocking {
            app.repo.ready.first { it }
            val existing =
                app.repo.snapshot.value.semesters
                    .filter { it.deletedAt == null }
            if (existing.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet(
                        id = "cs-clear-semesters-${System.nanoTime()}",
                        description = "clear seeded semesters",
                        source = Source.MANUAL,
                        createdAt = 5L,
                        changes = existing.map { Change.Remove(it) },
                    ),
                )
            }
        }
    }

    @Test
    fun `无学期时展示统一导入中心且四个渠道均可一键直达`() {
        clearAllSemesters()
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(Settings(darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    Surface {
                        TimetableScreen()
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_subtitle)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_jw)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_share)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_file)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_manual_title)).assertIsDisplayed()

        saveShot("timetable_import_hub_light")

        rule.onNodeWithText(ctx.getString(R.string.import_jw)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Jxfw(), nav.topEntry?.route)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_share)).performClick()
        rule.waitForIdle()
        assertEquals(Route.ShareImport(), nav.topEntry?.route)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_file)).performClick()
        rule.waitForIdle()
        assertEquals(Route.Import(null), nav.topEntry?.route)
        nav.pop()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_manual_title)).performClick()
        rule.waitForIdle()
        assertEquals(Route.EditTimetable(), nav.topEntry?.route)
    }

    @Test
    fun `深色模式下统一导入中心正常渲染`() {
        clearAllSemesters()
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(Settings(darkMode = DarkMode.DARK)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    Surface {
                        TimetableScreen()
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_hub_title)).assertIsDisplayed()
        saveShot("timetable_import_hub_dark")
    }

    @Test
    fun `空学期横幅可打开统一导入中心抽屉并露出分享与文件渠道`() {
        runBlocking { app.repo.ready.first { it } }
        val sem =
            Semester(
                id = "sem-empty-hub-test",
                name = "2026-2027 第一学期",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
                updatedAt = 10L,
            )
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "cs-empty-sem-hub",
                    description = "seed empty semester",
                    source = Source.MANUAL,
                    createdAt = 10L,
                    changes = listOf(Change.Add(sem)),
                ),
            )
        }
        val nav = Nav(initialTab = Tab.TIMETABLE)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(Settings(darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    Surface {
                        TimetableScreen()
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_jxfw)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_more_channels)).assertIsDisplayed()
        saveShot("timetable_empty_banner_light")

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_more_channels)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_sheet_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.import_jw)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_share)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_file)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_import_shift)).assertIsDisplayed()
        saveShot("timetable_import_sheet_light")

        rule.onNodeWithText(ctx.getString(R.string.timetable_import_share)).performClick()
        rule.waitForIdle()
        assertEquals(Route.ShareImport(targetSemesterId = sem.id), nav.topEntry?.route)
    }

    @Test
    fun `已登录教务时零课程横幅与导入中心展示同步文案`() {
        runBlocking { app.repo.ready.first { it } }
        val sem =
            Semester(
                id = "sem-empty-hub-logged-in",
                name = "2026-2027 第一学期",
                week1Monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY),
                totalWeeks = 18,
                isCurrent = true,
                updatedAt = 20L,
            )
        runBlocking {
            app.repo.commit(
                ChangeSet(
                    id = "cs-empty-sem-logged-in",
                    description = "seed empty semester for logged in test",
                    source = Source.MANUAL,
                    createdAt = 20L,
                    changes = listOf(Change.Add(sem)),
                ),
            )
        }
        val stateFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = stateFlow.asStateFlow()
            }
        app.setJxfwForTest(fake)
        try {
            val nav = Nav(initialTab = Tab.TIMETABLE)
            val actions = Actions(app, app.scope, nav)

            rule.setContent {
                GokeTheme(Settings(darkMode = DarkMode.LIGHT)) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        Surface {
                            TimetableScreen()
                        }
                    }
                }
            }
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.timetable_sync_jxfw)).assertIsDisplayed()
            saveShot("timetable_empty_banner_logged_in_light")

            rule.onNodeWithText(ctx.getString(R.string.timetable_import_more_channels)).performClick()
            rule.waitForIdle()

            rule.onNodeWithText(ctx.getString(R.string.timetable_sync_jxfw_hub)).assertIsDisplayed()
            saveShot("timetable_import_sheet_logged_in_light")
        } finally {
            app.setJxfwForTest(null)
        }
    }
}
