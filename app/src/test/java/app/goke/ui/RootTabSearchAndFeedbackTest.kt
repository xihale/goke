package app.goke.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.components.copyPlainText
import app.goke.ui.screens.CalendarScreen
import app.goke.ui.screens.SettingsScreen
import app.goke.ui.screens.TimetableScreen
import app.goke.ui.screens.TodayScreen
import app.goke.ui.screens.TodoScreen
import app.goke.ui.theme.GokeTheme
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
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class RootTabSearchAndFeedbackTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    @Test
    fun allFiveRootTabsOpenGlobalSearchFromSearchIcon() {
        runBlocking {
            app.repo.ready.first { it }
            if (app.repo.snapshot.value.semesters
                    .none { it.deletedAt == null }
            ) {
                val sem = Semester(id = "sem-root-test", name = "2026秋", week1Monday = LocalDate.now().minusWeeks(2), updatedAt = 1L)
                app.repo.commit(
                    ChangeSet("seed-sem", "seed", Source.MANUAL, 1L, listOf(Change.Add(sem))),
                    record = false,
                )
            }
        }
        val activeTab = mutableStateOf(Tab.TODAY)
        val nav = Nav(initialTab = Tab.TODAY)
        val actions = Actions(app, app.scope, nav)
        val lightSettings = Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    when (activeTab.value) {
                        Tab.TODAY -> TodayScreen()
                        Tab.TIMETABLE -> TimetableScreen()
                        Tab.CALENDAR -> CalendarScreen()
                        Tab.TODO -> TodoScreen()
                        Tab.ME -> SettingsScreen()
                    }
                }
            }
        }

        val globalSearchDesc = ctx.getString(R.string.global_search_open)
        for (tab in Tab.entries) {
            rule.runOnIdle {
                nav.globalSearchOpen = false
                nav.tab = tab
                activeTab.value = tab
            }
            rule.waitForIdle()
            if (tab in setOf(Tab.TODAY, Tab.CALENDAR, Tab.TODO, Tab.ME)) {
                saveShot("root_tab_${tab.name.lowercase()}")
            }
            rule.onNodeWithContentDescription(globalSearchDesc).assertIsDisplayed().performClick()
            rule.waitForIdle()
            assertTrue("Expected Global Search to open from $tab", nav.globalSearchOpen)
        }
    }

    @Test
    fun todoAndMeLocalFilterToggleOpenAndCloseCleanly() {
        runBlocking { app.repo.ready.first { it } }
        val activeTab = mutableStateOf(Tab.ME)
        val nav = Nav(initialTab = Tab.ME)
        val actions = Actions(app, app.scope, nav)

        rule.setContent {
            GokeTheme(settings = Settings(darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                ) {
                    when (activeTab.value) {
                        Tab.ME -> SettingsScreen()
                        Tab.TODO -> TodoScreen()
                        else -> Unit
                    }
                }
            }
        }
        rule.waitForIdle()

        // Me local filter toggle
        rule.onNodeWithTag("settings_search_toggle").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("settings_search_input").assertIsDisplayed()
        rule.onNodeWithContentDescription(ctx.getString(R.string.settings_search_close_cd)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("settings_search_input").assertCountEquals(0)

        // Todo local filter toggle
        rule.runOnIdle {
            nav.tab = Tab.TODO
            activeTab.value = Tab.TODO
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(ctx.getString(R.string.todo_search)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(ctx.getString(R.string.cancel)).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(ctx.getString(R.string.todo_search)).assertIsDisplayed()
    }

    @Test
    fun clipboardHelpersWriteClipFireSoftTickAndDispatchMainLooperToast() {
        ShadowToast.reset()
        val played = mutableListOf<FeedbackEvent>()
        app.feedback.onEventPlayedForTest = { played += it }
        try {
            val nav = Nav(initialTab = Tab.TODAY)
            val actions = Actions(app, app.scope, nav)
            val cm = ctx.getSystemService(ClipboardManager::class.java)!!

            // 1. Actions.copyToClipboard
            actions.copyToClipboard("test_label", "copy-value-1", "已复制 1")
            ShadowLooper.idleMainLooper()
            assertEquals(
                "copy-value-1",
                cm.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
            assertEquals(listOf(FeedbackEvent.SOFT_TICK), played)
            assertEquals("已复制 1", ShadowToast.getTextOfLatestToast())

            // 2. Non-composable copyPlainText invoked from a background thread
            played.clear()
            val latch = CountDownLatch(1)
            Thread {
                try {
                    copyPlainText(ctx, "bg_label", "copy-value-2", "已复制 2")
                } finally {
                    latch.countDown()
                }
            }.start()
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            ShadowLooper.idleMainLooper()
            assertEquals(
                "copy-value-2",
                cm.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
            assertEquals(listOf(FeedbackEvent.SOFT_TICK), played)
            assertEquals("已复制 2", ShadowToast.getTextOfLatestToast())
        } finally {
            app.feedback.onEventPlayedForTest = null
        }
    }
}
