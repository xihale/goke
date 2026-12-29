package app.goke.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.model.TaskList
import app.goke.core.todo.TodoSearch
import app.goke.core.todo.TodoWidgetFilter
import app.goke.core.todo.TodoWidgetListScope
import app.goke.core.todo.TodoWidgetRange
import app.goke.gokeApp
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.MintScreen
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.SyncSystemBarsEffect

/** 待办小组件配置页：按小组件实例配置时间范围、清单（含收集箱）、标签与优先级筛选。 */
class TodoWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appWidgetId = requireAppWidgetIdOrFinish() ?: return

        val initialFilter = TodoWidgetPrefs.getFilter(this, appWidgetId)
        val app = gokeApp

        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            val snap by app.repo.snapshot.collectAsStateWithLifecycle()
            val repoReady by app.repo.ready.collectAsStateWithLifecycle()
            SyncSystemBarsEffect(settings.darkMode)
            val liveLists =
                remember(snap) {
                    snap.live().lists.sortedWith(compareBy<TaskList>({ it.sort }, { it.name }))
                }
            val workspaceTags =
                remember(snap) {
                    TodoSearch.workspaceTags(snap.tasks)
                }
            GokeTheme(settings) {
                TodoWidgetConfigScreen(
                    initialFilter = initialFilter,
                    lists = liveLists,
                    tags = workspaceTags,
                    isReady = repoReady,
                    onBack = { finish() },
                    onSave = { selected ->
                        TodoWidgetPrefs.setFilter(this, appWidgetId, selected)
                        TodoWidgetProvider.refreshWidget(this, appWidgetId)
                        finishWithWidgetResult(appWidgetId)
                    },
                )
            }
        }
    }
}

@Composable
internal fun TodoWidgetConfigScreen(
    initialFilter: TodoWidgetFilter,
    lists: List<TaskList> = emptyList(),
    tags: List<String> = emptyList(),
    isReady: Boolean = true,
    onBack: () -> Unit,
    onSave: (TodoWidgetFilter) -> Unit,
) {
    val normalizedInitial = remember(initialFilter) { initialFilter.normalized() }
    val normalizedListScope =
        remember(normalizedInitial.listScope, lists, isReady) {
            when (val scope = normalizedInitial.listScope) {
                is TodoWidgetListScope.Specific -> {
                    if (!isReady || lists.any { it.id == scope.listId }) {
                        scope
                    } else {
                        TodoWidgetListScope.All
                    }
                }

                else -> {
                    scope
                }
            }
        }
    val tagOptions =
        remember(tags, normalizedInitial.tag) {
            val savedTag = normalizedInitial.tag
            if (savedTag != null && tags.none { it.equals(savedTag, ignoreCase = true) }) {
                tags + savedTag
            } else {
                tags
            }
        }

    var selectedRange by remember(normalizedInitial.range) { mutableStateOf(normalizedInitial.range) }
    var selectedListScope by remember(normalizedListScope) { mutableStateOf(normalizedListScope) }
    var selectedTag by remember(normalizedInitial.tag) { mutableStateOf(normalizedInitial.tag) }
    var selectedMinPriority by remember(normalizedInitial.minPriority) { mutableIntStateOf(normalizedInitial.minPriority) }

    MintScreen(
        title = stringResource(R.string.widget_todo_config_title),
        onBack = onBack,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
        ) {
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ExpressiveGroup(
                    title = stringResource(R.string.widget_todo_config_range_label),
                ) {
                    TodoWidgetRange.entries.forEach { range ->
                        item {
                            FlatOptionRow(
                                label = stringResource(TodoWidgetProvider.rangeLabelRes(range)),
                                detail = stringResource(rangeDescRes(range)),
                                selected = selectedRange == range,
                                onClick = { selectedRange = range },
                            )
                        }
                    }
                }

                ExpressiveGroup(
                    title = stringResource(R.string.widget_todo_config_list_label),
                ) {
                    item {
                        FlatOptionRow(
                            label = stringResource(R.string.todo_all_lists),
                            selected = selectedListScope == TodoWidgetListScope.All,
                            onClick = { selectedListScope = TodoWidgetListScope.All },
                        )
                    }
                    item {
                        FlatOptionRow(
                            label = stringResource(R.string.bucket_inbox),
                            detail = stringResource(R.string.widget_todo_config_list_inbox_desc),
                            selected = selectedListScope == TodoWidgetListScope.Inbox,
                            onClick = { selectedListScope = TodoWidgetListScope.Inbox },
                        )
                    }
                    lists.forEach { list ->
                        val scope = TodoWidgetListScope.Specific(list.id)
                        item {
                            FlatOptionRow(
                                label = list.name,
                                selected = selectedListScope == scope,
                                onClick = { selectedListScope = scope },
                            )
                        }
                    }
                }

                ExpressiveGroup(
                    title = stringResource(R.string.widget_todo_config_tag_label),
                ) {
                    item {
                        FlatOptionRow(
                            label = stringResource(R.string.todo_all_tags),
                            selected = selectedTag == null,
                            onClick = { selectedTag = null },
                        )
                    }
                    tagOptions.forEach { tag ->
                        item {
                            FlatOptionRow(
                                label = tag,
                                selected = selectedTag?.equals(tag, ignoreCase = true) == true,
                                onClick = { selectedTag = tag },
                            )
                        }
                    }
                }

                ExpressiveGroup(
                    title = stringResource(R.string.widget_todo_config_priority_label),
                ) {
                    PRIORITY_OPTIONS.forEach { level ->
                        item {
                            FlatOptionRow(
                                label = stringResource(priorityOptionLabelRes(level)),
                                selected = selectedMinPriority == level,
                                onClick = { selectedMinPriority = level },
                            )
                        }
                    }
                }
            }

            Button(
                onClick = {
                    val effectiveListScope =
                        when (val scope = selectedListScope) {
                            is TodoWidgetListScope.Specific -> {
                                if (!isReady || lists.any { it.id == scope.listId }) {
                                    scope
                                } else {
                                    TodoWidgetListScope.All
                                }
                            }

                            else -> {
                                scope
                            }
                        }
                    onSave(
                        TodoWidgetFilter(
                            range = selectedRange,
                            listScope = effectiveListScope,
                            tag = selectedTag,
                            minPriority = selectedMinPriority,
                        ).normalized(),
                    )
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = stringResource(R.string.save),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private val PRIORITY_OPTIONS = listOf(0, 1, 2, 3)

private fun rangeDescRes(range: TodoWidgetRange): Int =
    when (range) {
        TodoWidgetRange.TODAY -> R.string.widget_todo_range_today_desc
        TodoWidgetRange.THIS_WEEK -> R.string.widget_todo_range_week_desc
        TodoWidgetRange.THIS_MONTH -> R.string.widget_todo_range_month_desc
        TodoWidgetRange.ALL -> R.string.widget_todo_range_all_desc
    }

private fun priorityOptionLabelRes(level: Int): Int =
    when (level) {
        1 -> R.string.widget_todo_priority_low_up
        2 -> R.string.widget_todo_priority_mid_up
        3 -> R.string.widget_todo_priority_high
        else -> R.string.todo_priority_all
    }
