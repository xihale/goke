package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.Settings
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class HistoryScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun `HistoryScreen renders precomputed undo and redo states and executes undo and redo`() {
        runBlocking {
            app.repo.load()
            app.repo.replaceAll(Snapshot())

            val t1 = Task("h-1", "Task 1")
            app.repo.commit(
                ChangeSet(
                    id = "hist-1",
                    description = "Add task 1",
                    source = Source.MANUAL,
                    changes = listOf(Change.Add(t1)),
                ),
            )
            val savedT1 =
                app.repo.snapshot.value
                    .find("h-1") as Task
            app.repo.commit(
                ChangeSet(
                    id = "hist-2",
                    description = "Edit task 1",
                    source = Source.MANUAL,
                    changes = listOf(Change.Modify(savedT1, savedT1.copy(title = "Task 1 edited"))),
                ),
            )
            val cs3 =
                ChangeSet(
                    id = "hist-3",
                    description = "Add task 2",
                    source = Source.AI,
                    changes = listOf(Change.Add(Task("h-2", "Task 2"))),
                )
            app.repo.commit(cs3)
            app.repo.undo(cs3.id)
        }

        rule.setContent {
            val scope = rememberCoroutineScope()
            val nav = Nav()
            val actions = Actions(app, scope, nav)
            CompositionLocalProvider(
                LocalApp provides app,
                LocalNav provides nav,
                LocalActions provides actions,
            ) {
                GokeTheme(settings = Settings()) {
                    HistoryScreen(onBack = {})
                }
            }
        }

        val undoLabel = ctx.getString(R.string.undo)
        val redoLabel = ctx.getString(R.string.redo)

        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Edit task 1").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText(undoLabel).fetchSemanticsNodes().size == 1 &&
                rule.onAllNodesWithText(redoLabel).fetchSemanticsNodes().size == 1
        }

        rule.onNodeWithText("Add task 1").assertIsDisplayed()
        rule.onNodeWithText("Edit task 1").assertIsDisplayed()
        rule.onNodeWithText("Add task 2").assertIsDisplayed()

        // Undo "Edit task 1" -> reverts Task 1 title and unlocks undo on "Add task 1".
        rule.onNodeWithText(undoLabel).performClick()
        rule.waitUntil(5_000) {
            (
                app.repo.snapshot.value
                    .find("h-1") as? Task
            )?.title == "Task 1" &&
                rule.onAllNodesWithText(undoLabel).fetchSemanticsNodes().size == 1 &&
                rule.onAllNodesWithText(redoLabel).fetchSemanticsNodes().size == 2
        }
        assertEquals(
            "Task 1",
            (
                app.repo.snapshot.value
                    .find("h-1") as? Task
            )?.title,
        )

        // Redo "Add task 2" -> restores Task 2.
        rule.onAllNodesWithText(redoLabel)[0].performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value
                .find("h-2") != null
        }
        assertNotNull(
            app.repo.snapshot.value
                .find("h-2"),
        )
    }
}
