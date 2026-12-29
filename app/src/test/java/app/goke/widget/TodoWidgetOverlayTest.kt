package app.goke.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TodoWidgetOverlayTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private val usedWidgetIds = mutableListOf<Int>()

    @After
    fun tearDown() {
        if (usedWidgetIds.isNotEmpty()) {
            TodoWidgetPrefs.deleteAll(ctx, usedWidgetIds.toIntArray())
            usedWidgetIds.clear()
        }
    }

    private fun saveFilter(
        widgetId: Int,
        filter: TodoWidgetFilter,
    ) {
        usedWidgetIds += widgetId
        TodoWidgetPrefs.setFilter(ctx, widgetId, filter)
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 5_000L)
    }

    private fun sampleSnapshot(now: LocalDateTime): Snapshot {
        val today = now.toLocalDate()
        return Snapshot(
            lists =
                listOf(
                    TaskList(id = "calc", name = "Calculus", sort = 0),
                    TaskList(id = "os", name = "Operating Systems", sort = 1),
                ),
            tasks =
                listOf(
                    Task(
                        id = "calc-exam-1",
                        title = "Midterm Review",
                        listId = "calc",
                        tags = listOf("exam"),
                        priority = 3,
                        due = today.atTime(18, 0),
                        dueHasTime = true,
                    ),
                    Task(
                        id = "calc-exam-2",
                        title = "Practice Sheet",
                        listId = "calc",
                        tags = listOf("exam"),
                        priority = 3,
                        due = today.plusDays(2).atTime(20, 0),
                        dueHasTime = true,
                    ),
                    Task(
                        id = "calc-low",
                        title = "Homework 1",
                        listId = "calc",
                        tags = listOf("hw"),
                        priority = 1,
                        due = today.atTime(19, 0),
                        dueHasTime = true,
                    ),
                    Task(
                        id = "os-exam",
                        title = "Kernel Lab Quiz",
                        listId = "os",
                        tags = listOf("exam"),
                        priority = 3,
                        due = today.plusDays(1).atTime(14, 0),
                        dueHasTime = true,
                    ),
                    Task(
                        id = "inbox-undated",
                        title = "Buy Notebook",
                        listId = null,
                        priority = 0,
                    ),
                ),
        )
    }

    @Test
    fun resolveWidgetStateHandlesSavedFilterDeletedListFallbackAndInvalidWidgetId() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val snap = sampleSnapshot(now)

        // 1. Saved list + tag + priority + range filter
        val widgetId = 701
        val filter =
            TodoWidgetFilter(
                range = TodoWidgetRange.THIS_WEEK,
                listScope = TodoWidgetListScope.Specific("calc"),
                tag = "exam",
                minPriority = 3,
            )
        saveFilter(widgetId, filter)
        val state = TodoWidgetProvider.resolveWidgetState(ctx, widgetId, snap)
        assertEquals(filter, state.filter)
        assertEquals("Calculus", state.resolvedListName)
        assertEquals("Calculus", state.headerTitle)
        assertEquals(
            "${ctx.getString(R.string.widget_todo_range_week)} · @exam · ${ctx.getString(R.string.widget_todo_priority_high_short)}",
            state.headerSubtitle,
        )

        // 2. Deleted list falls back to All while keeping range, tag, and priority
        val deletedWidgetId = 702
        saveFilter(
            deletedWidgetId,
            TodoWidgetFilter(
                range = TodoWidgetRange.THIS_WEEK,
                listScope = TodoWidgetListScope.Specific("deleted-list"),
                tag = "exam",
                minPriority = 3,
            ),
        )
        val fallbackState = TodoWidgetProvider.resolveWidgetState(ctx, deletedWidgetId, snap)
        assertEquals(TodoWidgetListScope.All, fallbackState.filter.listScope)
        assertEquals(TodoWidgetRange.THIS_WEEK, fallbackState.filter.range)
        assertEquals("exam", fallbackState.filter.tag)
        assertEquals(3, fallbackState.filter.minPriority)
        assertNull(fallbackState.resolvedListName)
        assertEquals(ctx.getString(R.string.tab_todo), fallbackState.headerTitle)
        assertEquals(
            "${ctx.getString(R.string.widget_todo_range_week)} · @exam · ${ctx.getString(R.string.widget_todo_priority_high_short)}",
            fallbackState.headerSubtitle,
        )

        // 3. Invalid widget ID falls back to default TodoWidgetFilter
        val invalidState = TodoWidgetProvider.resolveWidgetState(ctx, AppWidgetManager.INVALID_APPWIDGET_ID, snap)
        assertEquals(TodoWidgetFilter(), invalidState.filter)
        assertNull(invalidState.resolvedListName)
        assertEquals(ctx.getString(R.string.tab_todo), invalidState.headerTitle)
        assertEquals(ctx.getString(R.string.widget_todo_range_today), invalidState.headerSubtitle)
    }

    @Test
    fun overlayWidgetListCardMatchesFilteredTodoRowsAndTwoTierHeader() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val snap = sampleSnapshot(now)
        val widgetId = 703
        val filter =
            TodoWidgetFilter(
                range = TodoWidgetRange.THIS_WEEK,
                listScope = TodoWidgetListScope.Specific("calc"),
                tag = "exam",
                minPriority = 3,
            )
        saveFilter(widgetId, filter)

        val (expectedRows, expectedCount) = TodoWidgetProvider.buildRows(ctx, snap, now, filter)
        assertEquals(2, expectedCount)
        assertEquals(listOf("calc-exam-1", "calc-exam-2"), expectedRows.map { it.id })

        val expectedSubtitle =
            "${ctx.getString(R.string.widget_todo_range_week)} · @exam · ${ctx.getString(R.string.widget_todo_priority_high_short)}"
        val expectedCountBadge = ctx.getString(R.string.widget_overlay_list_count, expectedCount)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        OverlayWidgetListCard(
                            snap = snap,
                            settings = lightSettings,
                            kind = WidgetListKind.TODO,
                            widgetId = widgetId,
                            onToggleTask = { _, _ -> },
                            onOpenTarget = {},
                            onOpenInApp = {},
                            now = now,
                        )
                    }
                }
            }
        }

        val titleNode = rule.onNodeWithText("Calculus")
        val subtitleNode = rule.onNodeWithText(expectedSubtitle)
        titleNode.assertIsDisplayed()
        subtitleNode.assertIsDisplayed()
        rule.onNodeWithText(expectedCountBadge).assertIsDisplayed()

        // Verify two-tier header: subtitle renders strictly below title
        val titleBounds = titleNode.getUnclippedBoundsInRoot()
        val subtitleBounds = subtitleNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected subtitle (${subtitleBounds.top}) below title (${titleBounds.bottom})",
            subtitleBounds.top >= titleBounds.bottom,
        )

        // Matching tasks are displayed; non-matching tasks are excluded
        rule.onNodeWithText("Midterm Review").assertIsDisplayed()
        rule.onNodeWithText("Practice Sheet").assertIsDisplayed()
        rule.onNodeWithText("Homework 1").assertDoesNotExist()
        rule.onNodeWithText("Kernel Lab Quiz").assertDoesNotExist()
        rule.onNodeWithText("Buy Notebook").assertDoesNotExist()

        saveShot("todo_widget_overlay_filtered")
    }

    @Test
    fun overlayWidgetListCardHandlesDeletedListFallbackAndPreservesConstraints() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val snap = sampleSnapshot(now)
        val widgetId = 704
        val filter =
            TodoWidgetFilter(
                range = TodoWidgetRange.THIS_WEEK,
                listScope = TodoWidgetListScope.Specific("missing-list"),
                tag = "exam",
                minPriority = 3,
            )
        saveFilter(widgetId, filter)

        val (_, expectedCount) = TodoWidgetProvider.buildRows(ctx, snap, now, filter)
        assertEquals(3, expectedCount)

        val expectedTitle = ctx.getString(R.string.tab_todo)
        val expectedSubtitle =
            "${ctx.getString(R.string.widget_todo_range_week)} · @exam · ${ctx.getString(R.string.widget_todo_priority_high_short)}"
        val expectedCountBadge = ctx.getString(R.string.widget_overlay_list_count, expectedCount)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        OverlayWidgetListCard(
                            snap = snap,
                            settings = lightSettings,
                            kind = WidgetListKind.TODO,
                            widgetId = widgetId,
                            onToggleTask = { _, _ -> },
                            onOpenTarget = {},
                            onOpenInApp = {},
                            now = now,
                        )
                    }
                }
            }
        }

        rule.onNodeWithText(expectedTitle).assertIsDisplayed()
        rule.onNodeWithText(expectedSubtitle).assertIsDisplayed()
        rule.onNodeWithText(expectedCountBadge).assertIsDisplayed()
        rule.onNodeWithText("Midterm Review").assertIsDisplayed()
        rule.onNodeWithText("Practice Sheet").assertIsDisplayed()
        rule.onNodeWithText("Kernel Lab Quiz").assertIsDisplayed()
        rule.onNodeWithText("Homework 1").assertDoesNotExist()
        rule.onNodeWithText("Buy Notebook").assertDoesNotExist()
    }

    @Test
    fun overlayWidgetListCardHandlesInboxAndInvalidWidgetIdDefaults() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val snap = sampleSnapshot(now)

        // Invalid widget ID falls back to default TODAY filter
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        OverlayWidgetListCard(
                            snap = snap,
                            settings = lightSettings,
                            kind = WidgetListKind.TODO,
                            widgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
                            onToggleTask = { _, _ -> },
                            onOpenTarget = {},
                            onOpenInApp = {},
                            now = now,
                        )
                    }
                }
            }
        }

        val (_, defaultCount) = TodoWidgetProvider.buildRows(ctx, snap, now, TodoWidgetFilter())
        assertEquals(2, defaultCount)
        rule.onNodeWithText(ctx.getString(R.string.tab_todo)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_todo_range_today)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_overlay_list_count, defaultCount)).assertIsDisplayed()
        rule.onNodeWithText("Midterm Review").assertIsDisplayed()
        rule.onNodeWithText("Homework 1").assertIsDisplayed()
        rule.onNodeWithText("Practice Sheet").assertDoesNotExist()
    }

    @Test
    fun overlayWidgetListCardHandlesInboxFilter() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val snap = sampleSnapshot(now)
        val widgetId = 706
        val inboxFilter = TodoWidgetFilter(range = TodoWidgetRange.TODAY, listScope = TodoWidgetListScope.Inbox)
        saveFilter(widgetId, inboxFilter)

        val (_, expectedCount) = TodoWidgetProvider.buildRows(ctx, snap, now, inboxFilter)
        assertEquals(1, expectedCount)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    Column(modifier = Modifier.padding(16.dp)) {
                        OverlayWidgetListCard(
                            snap = snap,
                            settings = lightSettings,
                            kind = WidgetListKind.TODO,
                            widgetId = widgetId,
                            onToggleTask = { _, _ -> },
                            onOpenTarget = {},
                            onOpenInApp = {},
                            now = now,
                        )
                    }
                }
            }
        }

        rule.onAllNodesWithText(ctx.getString(R.string.bucket_inbox)).onFirst().assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_todo_range_today)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_overlay_list_count, expectedCount)).assertIsDisplayed()
        rule.onNodeWithText("Buy Notebook").assertIsDisplayed()
        rule.onNodeWithText("Midterm Review").assertDoesNotExist()
    }

    @Test
    fun overlayWidgetListCardNarrowWidthKeepsMultiConstraintHeaderReadable() {
        val now = LocalDateTime.of(2026, 10, 21, 10, 0)
        val today = now.toLocalDate()
        val snap =
            Snapshot(
                lists = listOf(TaskList(id = "algo", name = "Advanced Algorithms & Data Structures", sort = 0)),
                tasks =
                    listOf(
                        Task(
                            id = "algo-1",
                            title = "Graph Shortest Path Proof",
                            listId = "algo",
                            tags = listOf("final-review"),
                            priority = 3,
                            due = today.atTime(21, 0),
                            dueHasTime = true,
                        ),
                    ),
            )
        val widgetId = 705
        saveFilter(
            widgetId,
            TodoWidgetFilter(
                range = TodoWidgetRange.THIS_MONTH,
                listScope = TodoWidgetListScope.Specific("algo"),
                tag = "final-review",
                minPriority = 3,
            ),
        )

        val expectedSubtitle =
            "${ctx.getString(R.string.widget_todo_range_month)} · @final-review · ${ctx.getString(R.string.widget_todo_priority_high_short)}"

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface(modifier = Modifier.width(280.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        OverlayWidgetListCard(
                            snap = snap,
                            settings = lightSettings,
                            kind = WidgetListKind.TODO,
                            widgetId = widgetId,
                            onToggleTask = { _, _ -> },
                            onOpenTarget = {},
                            onOpenInApp = {},
                            now = now,
                        )
                    }
                }
            }
        }

        rule.onNodeWithText("Advanced Algorithms & Data Structures").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_overlay_list_count, 1)).assertIsDisplayed()
        rule.onNodeWithText(expectedSubtitle).assertIsDisplayed()
        rule.onNodeWithText("Graph Shortest Path Proof").assertIsDisplayed()

        saveShot("todo_widget_overlay_narrow")
    }
}
