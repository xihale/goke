package app.goke.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.recurrence.CourseExpander
import app.goke.core.todo.Bucket
import app.goke.core.todo.TaskLogic
import app.goke.core.todo.TodoGroupBy
import app.goke.core.todo.TodoSearch
import app.goke.core.todo.TodoSectionKind
import app.goke.core.todo.TodoSortBy
import app.goke.ui.EmptyPoetry
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.HoldDragMenu
import app.goke.ui.components.HoldDragOption
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintFab
import app.goke.ui.components.MintOverflowMenu
import app.goke.ui.components.MintSearchBar
import app.goke.ui.components.NavClearance
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.FilterList
import app.goke.ui.icons.Flag
import app.goke.ui.icons.FolderOpen
import app.goke.ui.icons.History
import app.goke.ui.icons.LocalOffer
import app.goke.ui.icons.Tune
import app.goke.ui.icons.Widgets
import app.goke.ui.isClearingTodayTasks
import app.goke.ui.liveSnapshot
import app.goke.ui.peek
import app.goke.ui.reduceMotion
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTimeBoundaryEpoch
import app.goke.ui.rememberTodayGated
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import java.util.Locale

private val DROPPABLE = listOf(Bucket.TODAY, Bucket.TOMORROW, Bucket.THIS_WEEK, Bucket.LATER, Bucket.INBOX)
private val FilterTrayShape = RoundedCornerShape(18.dp)

/**
 * 待办页：一条时间线（逾期 / 今天 / 明天 / 本周 / 之后 / 收集箱 / 已完成），分区可折叠，
 * 顶部有「下一件事」与逾期整理；右滑完成、左滑改期、长按进入多选（勾选后底部批量条改期/改清单/完成/删除）、
 * 顶栏按钮也可进入多选，搜索支持 `#清单 @标签 !高`。
 */
@Composable
fun TodoScreen() {
    LocalRecompositionCounter.current?.invoke("TodoScreen")
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val gokeApp = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val snap = liveSnapshot()
    val settings = settingsState()
    val nowState = rememberNowGatedState()
    val today by rememberTodayGated(nowState)

    var listFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var priorityFilter by rememberSaveable { mutableIntStateOf(0) }
    var queryText by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedCsv by rememberSaveable { mutableStateOf("") }
    var collapsedCsv by rememberSaveable { mutableStateOf("LATER,DONE") }
    var expandedCsv by rememberSaveable { mutableStateOf("") }
    var addTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var focusSignal by rememberSaveable { mutableIntStateOf(0) }
    var quickAddOpen by rememberSaveable { mutableStateOf(false) }
    var rescheduleFor by remember { mutableStateOf<List<String>?>(null) }
    var tidy by remember { mutableStateOf(false) }
    var listMenu by remember { mutableStateOf(false) }
    var tagMenu by remember { mutableStateOf(false) }
    var viewOptionsOpen by remember { mutableStateOf(false) }
    var creatingList by remember { mutableStateOf(false) }
    var managingList by remember { mutableStateOf<TaskList?>(null) }
    var renamingList by remember { mutableStateOf<TaskList?>(null) }
    var deletingList by remember { mutableStateOf<TaskList?>(null) }
    var templateSheetOpen by remember { mutableStateOf(false) }
    var renamingTemplate by remember { mutableStateOf<TaskTemplate?>(null) }
    var deletingTemplate by remember { mutableStateOf<TaskTemplate?>(null) }
    var savingStarterTemplate by remember { mutableStateOf<TaskTemplate?>(null) }
    var focusSubAddFor by remember { mutableStateOf<String?>(null) }
    val searchFocus = remember { FocusRequester() }
    var bulkBarHeight by remember { mutableIntStateOf(0) }
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 底部留白：多选时给批量条让位；否则给底部添加入口让位
    val bottomSpace =
        with(density) {
            (if (selecting) bulkBarHeight else 0).toDp()
        }.coerceAtLeast(if (selecting) 96.dp else 160.dp + navBottomPadding)
    val listContentPadding = remember(bottomSpace) { PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = bottomSpace) }

    // 行级索引：progress/due/清单/课程/子任务一次算好，整页行共享（原来每行各自全量扫描）
    val todoIndexBoundaries =
        remember(snap, today) {
            val sem = snap.currentSemester
            val hasNextClassTask =
                sem != null &&
                    snap.tasks.any { t ->
                        t.deletedAt == null && t.parentId == null && t.dueBeforeNextClass && t.courseId != null && t.courseWeek == null
                    }
            if (hasNextClassTask) {
                CourseExpander
                    .occurrences(sem, snap.courses, snap.exceptions, today, today)
                    .map { it.start }
                    .distinct()
            } else {
                emptyList()
            }
        }
    val todoIndexEpoch by rememberTimeBoundaryEpoch(nowState = nowState, inclusiveBoundaries = todoIndexBoundaries)
    val todoIndex = remember(snap, today, todoIndexEpoch) { todoIndexOf(snap, nowState.peek()) }
    val workspaceTags = remember(snap.tasks) { TodoSearch.workspaceTags(snap.tasks) }
    val q = remember(queryText) { TodoSearch.parse(queryText) }
    val queryMatchesAnyTask =
        remember(todoIndex, q) {
            q.isEmpty ||
                todoIndex.topTasks.any { t ->
                    TodoSearch.matches(q, t, todoIndex.subtasksByParent[t.id].orEmpty(), todoIndex.listById[t.listId]?.name)
                }
        }
    val filtered =
        remember(todoIndex, listFilter, tagFilter, priorityFilter, q) {
            val top = todoIndex.topTasks
            if (listFilter == null && tagFilter == null && priorityFilter == 0 && q.isEmpty) {
                top
            } else {
                val activeTag = tagFilter
                top.filter { t ->
                    (listFilter == null || t.listId == listFilter) &&
                        (activeTag == null || TodoSearch.matchesTag(t, activeTag)) &&
                        (priorityFilter == 0 || t.priority == priorityFilter) &&
                        TodoSearch.matches(q, t, todoIndex.subtasksByParent[t.id].orEmpty(), todoIndex.listById[t.listId]?.name)
                }
            }
        }
    val timelineBoundaries =
        remember(filtered, todoIndex, today) {
            filtered
                .mapNotNull { t ->
                    if (t.done) return@mapNotNull null
                    val due = todoIndex.due[t.id] ?: return@mapNotNull null
                    val hasTime = t.dueHasTime || t.dueBeforeNextClass
                    if (hasTime && due.toLocalDate() == today) due else null
                }.distinct()
        }
    val timelineEpoch by rememberTimeBoundaryEpoch(nowState = nowState, strictBoundaries = timelineBoundaries)
    val groupBy = settings.todoGroupBy
    val sortBy = settings.todoSortBy
    val sections =
        remember(snap, filtered, today, timelineEpoch, todoIndex, groupBy, sortBy) {
            val n = nowState.peek()
            TaskLogic.sections(
                tasks = filtered,
                now = n,
                groupBy = groupBy,
                sortBy = sortBy,
                lists = snap.lists,
                courses = snap.courses,
                locale = Locale.getDefault(),
            ) {
                if (it.id in todoIndex.due) {
                    todoIndex.due[it.id]
                } else {
                    val courseIndex = if (it.dueBeforeNextClass && it.courseId != null) snap.courseOccurrenceIndex else null
                    TaskLogic.effectiveDue(it, courseIndex, n)
                }
            }
        }
    val needTaskLookup = selecting || rescheduleFor != null
    val taskById =
        remember(snap, needTaskLookup) {
            if (needTaskLookup) snap.tasks.associateBy { it.id } else emptyMap()
        }
    val overdueTasks =
        remember(sections) {
            sections
                .firstOrNull { it.kind == TodoSectionKind.DATE_BUCKET && it.bucket == Bucket.OVERDUE }
                ?.tasks
                .orEmpty()
        }
    val dropBuckets =
        remember(today) {
            DROPPABLE.filter { TaskLogic.dropDate(it, today) != TaskLogic.NO_DROP }.toSet()
        }

    val expanded = remember(expandedCsv) { csvToSet(expandedCsv) }
    val collapsed = remember(collapsedCsv) { csvToSet(collapsedCsv) }
    val selected = remember(selectedCsv) { csvToSet(selectedCsv) }
    val searchActive = !q.isEmpty

    fun toggleIn(
        csv: String,
        key: String,
    ): String {
        val s = csvToSet(csv)
        return (if (key in s) s - key else s + key).toCsv()
    }

    fun exitSelect() {
        selecting = false
        selectedCsv = ""
    }

    val currentSnap by rememberUpdatedState(snap)
    val onToggleTask: (Task, Boolean) -> Unit =
        remember(actions, nowState) {
            { t, d ->
                toggle(actions, currentSnap, t, d, nowState.value, resources.getString(R.string.done_toast, t.title))
            }
        }
    val currentSelecting by rememberUpdatedState(selecting)
    val currentSelectedCsv by rememberUpdatedState(selectedCsv)
    val onTaskClick: (Task) -> Unit =
        remember(nav) {
            { t ->
                if (currentSelecting) {
                    if (!t.done) selectedCsv = toggleIn(currentSelectedCsv, t.id)
                } else {
                    nav.openTask(t.id)
                }
            }
        }
    val currentSelected by rememberUpdatedState(selected)
    val onTaskLongClick: (Task) -> Unit =
        remember {
            { t ->
                if (!t.done) {
                    quickAddOpen = false
                    selecting = true
                    if (t.id !in currentSelected) selectedCsv = (currentSelected + t.id).toCsv()
                }
            }
        }
    val onTaskSwipeLeft: (Task) -> Unit =
        remember {
            { t -> rescheduleFor = listOf(t.id) }
        }
    val currentExpandedCsv by rememberUpdatedState(expandedCsv)
    val onToggleExpand: (String) -> Unit =
        remember {
            { id -> expandedCsv = toggleIn(currentExpandedCsv, id) }
        }
    val onAddSubtaskFor: (Task) -> Unit =
        remember {
            { t ->
                if (!t.done) {
                    exitSelect()
                    val current = csvToSet(currentExpandedCsv)
                    if (t.id !in current) {
                        expandedCsv = (current + t.id).toCsv()
                    }
                    focusSubAddFor = t.id
                }
            }
        }
    val currentCollapsedCsv by rememberUpdatedState(collapsedCsv)
    val currentSearchActive by rememberUpdatedState(searchActive)
    val onToggleSection: (String) -> Unit =
        remember {
            { key ->
                if (!currentSearchActive) {
                    collapsedCsv = toggleIn(currentCollapsedCsv, key)
                }
            }
        }
    val onAddSection: (Bucket) -> Unit =
        remember(focusManager) {
            { b ->
                focusManager.clearFocus()
                addTarget = b.name
                quickAddOpen = true
                focusSignal++
            }
        }
    val sectionAddCallbacks =
        remember {
            Bucket.entries.associateWith { b -> { onAddSection(b) } }
        }
    val overdueTidyAction: @Composable () -> Unit =
        remember {
            {
                // 动作跟着分区语义色走，别在红色分区里冒一个蓝色按钮
                TextButton(
                    onClick = { tidy = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MintTheme.colors.removed),
                ) { Text(stringResource(R.string.todo_tidy)) }
            }
        }
    val currentSections by rememberUpdatedState(sections)
    val onSelectAll: () -> Unit =
        remember {
            {
                selectedCsv =
                    currentSections
                        .filter { it.kind != TodoSectionKind.DONE }
                        .flatMap { s -> s.tasks.map { it.id } }
                        .toSet()
                        .toCsv()
            }
        }
    val onExitSelect: () -> Unit = remember { { exitSelect() } }
    val currentSearching by rememberUpdatedState(searching)
    val onToggleSearch: () -> Unit =
        remember(focusManager) {
            {
                val next = !currentSearching
                searching = next
                if (!next) {
                    quickAddOpen = false
                    queryText = ""
                    focusManager.clearFocus()
                }
            }
        }
    val onEnterSelect: () -> Unit =
        remember {
            {
                quickAddOpen = false
                selecting = true
            }
        }
    val onQueryChange: (String) -> Unit = remember { { queryText = it } }
    val onClearQuery: () -> Unit = remember { { queryText = "" } }
    val onClearNonSearchFilters: () -> Unit =
        remember {
            {
                listFilter = null
                tagFilter = null
                priorityFilter = 0
                listMenu = false
                tagMenu = false
            }
        }
    val onClearFilters: () -> Unit =
        remember(focusManager) {
            {
                listFilter = null
                tagFilter = null
                priorityFilter = 0
                queryText = ""
                searching = false
                listMenu = false
                tagMenu = false
                focusManager.clearFocus()
            }
        }
    val onSearchSubmit: () -> Unit = remember(focusManager) { { focusManager.clearFocus() } }
    val currentListMenu by rememberUpdatedState(listMenu)
    val onToggleListMenu: () -> Unit =
        remember {
            {
                val next = !currentListMenu
                listMenu = next
                if (next) tagMenu = false
            }
        }
    val currentTagMenu by rememberUpdatedState(tagMenu)
    val onToggleTagMenu: () -> Unit =
        remember {
            {
                val next = !currentTagMenu
                tagMenu = next
                if (next) listMenu = false
            }
        }
    val onPriorityMenuOpenChange: (Boolean) -> Unit =
        remember {
            { open ->
                if (open) {
                    listMenu = false
                    tagMenu = false
                }
            }
        }
    val onPickListFilter: (String?) -> Unit =
        remember {
            { id ->
                listFilter = id
                listMenu = false
            }
        }
    val onPickTagFilter: (String?) -> Unit =
        remember {
            { tag ->
                tagFilter = tag
                tagMenu = false
            }
        }
    val onPickPriorityFilter: (Int) -> Unit =
        remember {
            { v ->
                priorityFilter = v
            }
        }
    val onOpenViewOptions: () -> Unit =
        remember {
            {
                listMenu = false
                tagMenu = false
                viewOptionsOpen = true
            }
        }
    val onOpenQuickAddDefault: () -> Unit =
        remember(focusManager) {
            {
                focusManager.clearFocus()
                addTarget = null
                quickAddOpen = true
            }
        }
    val onDismissQuickAdd: () -> Unit = remember { { quickAddOpen = false } }
    val defaultAddBucket =
        remember(addTarget) {
            addTarget?.let { runCatching { Bucket.valueOf(it) }.getOrNull() }
        }
    val selectedList =
        remember(todoIndex.listById, listFilter) {
            listFilter?.let { todoIndex.listById[it] }
        }
    val selectedListName = selectedList?.name
    LaunchedEffect(listFilter, snap.lists) {
        if (listFilter != null && snap.lists.none { it.id == listFilter }) {
            listFilter = null
        }
    }
    LaunchedEffect(tagFilter, workspaceTags) {
        val current = tagFilter
        if (current != null) {
            val matched = workspaceTags.firstOrNull { it.equals(current.trim(), ignoreCase = true) }
            if (matched != current) {
                tagFilter = matched
            }
        }
        if (workspaceTags.isEmpty() && tagMenu) {
            tagMenu = false
        }
    }

    val quickAddVisible = quickAddOpen && !selecting
    BackHandler(enabled = LocalTabVisible.current.value && !quickAddVisible && !viewOptionsOpen && (selecting || searching || listMenu || tagMenu)) {
        when {
            listMenu -> {
                listMenu = false
            }

            tagMenu -> {
                tagMenu = false
            }

            selecting -> {
                exitSelect()
            }

            else -> {
                searching = false
                queryText = ""
                focusManager.clearFocus()
            }
        }
    }

    val reduce = reduceMotion()
    val listState = rememberLazyListState()
    LaunchedEffect(nav.reselect, reduce) {
        if (nav.reselect > 0 && nav.tab == Tab.TODO) {
            if (reduce) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(searching) { if (searching) searchFocus.requestFocus() }

    val selectedTasks = if (selecting) selected.mapNotNull { taskById[it] } else emptyList()

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(
            state = listState,
            // 列表铺满整屏：底部留白放进行内边距，行可以滚到岛下面，滚到底再让出底栏和批量条
            modifier = Modifier.fillMaxSize(),
            contentPadding = listContentPadding,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "top", contentType = "header_top") {
                TodoTopBar(
                    selecting = selecting,
                    selectedCount = if (selecting) selected.size else 0,
                    searching = searching,
                    priorityFilter = priorityFilter,
                    onSelectAll = onSelectAll,
                    onExitSelect = onExitSelect,
                    onToggleSearch = onToggleSearch,
                    onPickPriorityFilter = onPickPriorityFilter,
                    onPriorityMenuOpenChange = onPriorityMenuOpenChange,
                    onEnterSelect = onEnterSelect,
                    onOpenFocusStats = { nav.push(Route.FocusStats) },
                    onOpenGlobalSearch = { nav.openGlobalSearch() },
                    onOpenTemplates = {
                        quickAddOpen = false
                        templateSheetOpen = true
                    },
                )
            }
            item(key = "filters", contentType = "filters") {
                TodoFilterBar(
                    searching = searching,
                    queryText = queryText,
                    selectedList = selectedList,
                    listFilter = listFilter,
                    listMenu = listMenu,
                    lists = if (listMenu) snap.lists else emptyList(),
                    tagFilter = tagFilter,
                    tagMenu = tagMenu,
                    workspaceTags = workspaceTags,
                    groupBy = groupBy,
                    sortBy = sortBy,
                    viewOptionsOpen = viewOptionsOpen,
                    searchFocus = searchFocus,
                    onQueryChange = onQueryChange,
                    onClearQuery = onClearQuery,
                    onSearchSubmit = onSearchSubmit,
                    onToggleListMenu = onToggleListMenu,
                    onPickListFilter = onPickListFilter,
                    onToggleTagMenu = onToggleTagMenu,
                    onPickTagFilter = onPickTagFilter,
                    onOpenViewOptions = onOpenViewOptions,
                    onCreateList = { creatingList = true },
                    onRenameList = { l -> renamingList = l },
                    onDeleteList = { l -> deletingList = l },
                    onManageList = { l -> managingList = l },
                )
            }
            if (!selecting && !searchActive) {
                item(key = "habits-entry", contentType = "habits_entry") {
                    HabitEntryCard(
                        snap = snap,
                        date = today,
                        onOpenHabits = { nav.push(Route.Habits) },
                        onOpenDetail = { nav.push(Route.HabitDetail(it)) },
                        onQuickCheckIn = { habit ->
                            actions.commit(
                                Edits.quickCheckInHabit(
                                    s = snap,
                                    habit = habit,
                                    date = today,
                                    description = resources.getString(R.string.habit_checkin_desc, habit.name),
                                    now = System.currentTimeMillis(),
                                ),
                            )
                        },
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                }
            }
            if (sections.isEmpty()) {
                // 有搜索词或清单/标签/优先级筛选时是「没匹配到」，否则是真空白；有筛选时优先给「清除筛选」与新建两条出路
                val hasNonSearchFilter = listFilter != null || tagFilter != null || priorityFilter != 0
                val hasActiveFilter = searchActive || hasNonSearchFilter
                // 搜索词本身能命中任务、只是被清单/标签/优先级筛选挡住时，只清除非搜索筛选并保留搜索词；
                // 搜索词本身无命中时直接清空全部筛选并退出搜索。
                val clearNonSearchFiltersOnly = searchActive && hasNonSearchFilter && queryMatchesAnyTask
                val emptyPrimaryAction =
                    when {
                        clearNonSearchFiltersOnly -> onClearNonSearchFilters
                        hasActiveFilter -> onClearFilters
                        else -> onOpenQuickAddDefault
                    }
                item(key = "empty", contentType = "empty") {
                    EmptyState(
                        if (hasActiveFilter) {
                            stringResource(R.string.todo_search_empty)
                        } else {
                            EmptyPoetry.rememberPoem(EmptyPoetry.Kind.TODO_ALL)
                        },
                        hint = null,
                        actionLabel = stringResource(if (hasActiveFilter) R.string.todo_clear_filter else R.string.shortcut_add_task),
                        onAction = emptyPrimaryAction,
                        secondaryLabel = if (hasActiveFilter) stringResource(R.string.shortcut_add_task) else null,
                        onSecondary = if (hasActiveFilter) onOpenQuickAddDefault else null,
                    )
                }
            }
            sections.forEachIndexed { secIdx, sec ->
                val isDateSection = sec.kind == TodoSectionKind.DATE_BUCKET
                val isDoneSection = sec.kind == TodoSectionKind.DONE
                val showHeader = sec.kind != TodoSectionKind.ALL_ACTIVE
                val isCollapsed = showHeader && !searchActive && sec.key in collapsed
                if (showHeader) {
                    val titleRes = sectionTitleRes(sec)
                    val dateBucket = if (isDateSection) sec.bucket else null
                    item(key = "h-${sec.key}", contentType = "section_header") {
                        val sectionTitle = titleRes?.let { stringResource(it) } ?: sec.label.orEmpty()
                        SectionHeader(
                            title = sectionTitle,
                            count = sec.tasks.size,
                            collapsed = isCollapsed,
                            onToggle = { onToggleSection(sec.key) },
                            onAdd =
                                if (dateBucket != null && dateBucket in dropBuckets && !selecting) {
                                    sectionAddCallbacks[dateBucket]
                                } else {
                                    null
                                },
                            modifier =
                                Modifier
                                    .animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ).padding(top = if (secIdx == 0) 4.dp else 14.dp, bottom = 2.dp),
                            isOverdue = isDateSection && dateBucket == Bucket.OVERDUE,
                            isMuted = isDoneSection,
                            // 逾期的批量整理挂在分区标题上，不再单独占一张红色提醒卡
                            action =
                                if (isDateSection && dateBucket == Bucket.OVERDUE && sec.tasks.size >= 2 && !selecting) {
                                    overdueTidyAction
                                } else {
                                    null
                                },
                        )
                    }
                }
                if (!isCollapsed) {
                    val isDoneTruncated = isDoneSection && sec.tasks.size > 100
                    val tasksToShow = if (isDoneTruncated) sec.tasks.take(100) else sec.tasks
                    val groupCount = tasksToShow.size
                    tasksToShow.forEachIndexed { taskIdx, t ->
                        val subs = todoIndex.subtasksByParent[t.id].orEmpty()
                        val open = t.id in expanded && (subs.isNotEmpty() || !t.done)
                        item(key = t.id, contentType = "todo_row") {
                            val isSelected = t.id in selected
                            val isExpanded = open
                            val itemShape = expressiveItemShape(taskIdx, groupCount)
                            val cardColor = MaterialTheme.colorScheme.surfaceContainerLow
                            val model =
                                remember(t, todoIndex.due[t.id], todoIndex.progress[t.id], todoIndex.listById[t.listId], today, timelineEpoch) {
                                    buildTodoRowModel(
                                        task = t,
                                        snap = snap,
                                        now = nowState.peek(),
                                        index = todoIndex,
                                        expanded = false,
                                        selected = false,
                                        context = ctx,
                                    )
                                }
                            ExpressiveGroupItem(
                                index = taskIdx,
                                count = groupCount,
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ),
                                color = cardColor,
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    TodoRow(
                                        model = model,
                                        expanded = isExpanded,
                                        selected = isSelected,
                                        swipeEnabled = !selecting,
                                        selectMode = selecting,
                                        swapSwipe = settings.swapSwipe,
                                        onToggle = onToggleTask,
                                        onClick = onTaskClick,
                                        onLongClick = onTaskLongClick,
                                        onSwipeLeft = onTaskSwipeLeft,
                                        onToggleExpand = onToggleExpand,
                                        onAddSubtask = onAddSubtaskFor,
                                        onStartFocus = { nav.push(Route.FocusTimer(it.id)) },
                                        shape = itemShape,
                                        containerColor = cardColor,
                                    )
                                    AnimatedVisibility(
                                        visible = open,
                                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                        exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                        label = "todo-subtasks",
                                    ) {
                                        Column(Modifier.fillMaxWidth()) {
                                            subs.forEach { s ->
                                                SubRow(
                                                    sub = s,
                                                    snap = snap,
                                                    nowState = nowState,
                                                )
                                            }
                                            InlineSubAdd(
                                                parent = t,
                                                snap = snap,
                                                autoFocus = focusSubAddFor == t.id,
                                                onAutoFocusHandled = {
                                                    if (focusSubAddFor == t.id) focusSubAddFor = null
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isDoneTruncated) {
                        item(key = "done-truncated", contentType = "done_truncated") {
                            Text(
                                text = stringResource(R.string.todo_done_truncated, 100, sec.tasks.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        val frozenSnap = remember { snap }
        QuickAddSheet(
            snap = if (quickAddVisible || nav.pendingAddText != null) snap else frozenSnap,
            nowState = nowState,
            listFilter = listFilter,
            defaultBucket = defaultAddBucket,
            focusSignal = focusSignal,
            visible = quickAddVisible,
            onDismiss = onDismissQuickAdd,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxSize(),
        )
        MintFab(
            visible = !selecting && !searching && !quickAddOpen,
            onClick = onOpenQuickAddDefault,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = NavClearance + navBottomPadding),
            description = stringResource(R.string.add),
        )
        AnimatedVisibility(
            visible = selecting,
            enter = fadeIn(MintTheme.effects()) + slideInVertically(MintTheme.spec()) { it / 2 },
            exit = fadeOut(MintTheme.fastEffects()) + slideOutVertically(MintTheme.tuckExit()) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
            label = "todo-bulk-bar",
        ) {
            val singleActiveTask = selectedTasks.singleOrNull()?.takeIf { !it.done }
            BulkBar(
                snap = snap,
                onReschedule = { if (selected.isNotEmpty()) rescheduleFor = selected.toList() },
                onAddSubtask = singleActiveTask?.let { t -> { onAddSubtaskFor(t) } },
                onList = { id ->
                    if (selectedTasks.isNotEmpty()) {
                        actions.feedback(FeedbackEvent.SOFT_TICK)
                        actions.commit(
                            Edits.updateTasks(selectedTasks, resources.getString(R.string.todo_bulk_desc, selectedTasks.size), System.currentTimeMillis()) { it.copy(listId = id) },
                            resources.getString(R.string.todo_bulk_toast, selectedTasks.size),
                        )
                        exitSelect()
                    }
                },
                onPriority = { p ->
                    if (selectedTasks.isNotEmpty()) {
                        actions.feedback(FeedbackEvent.SOFT_TICK)
                        actions.commit(
                            Edits.updateTasks(selectedTasks, resources.getString(R.string.todo_bulk_desc, selectedTasks.size), System.currentTimeMillis()) { it.copy(priority = p) },
                            resources.getString(R.string.todo_bulk_toast, selectedTasks.size),
                        )
                        exitSelect()
                    }
                },
                onDone = {
                    val todo = selectedTasks.filter { !it.done }
                    if (todo.isNotEmpty()) {
                        val ms = System.currentTimeMillis()
                        val currentNow = nowState.value
                        val clearedToday = isClearingTodayTasks(snap, todo.mapTo(mutableSetOf()) { it.id }, currentNow)
                        val desc = resources.getString(R.string.todo_bulk_done_desc, todo.size)
                        val toastMsg =
                            if (clearedToday) {
                                resources.getString(R.string.today_all_done_toast)
                            } else {
                                resources.getString(R.string.todo_bulk_toast, todo.size)
                            }
                        actions.feedback(if (clearedToday || todo.size >= 2) FeedbackEvent.CELEBRATE else FeedbackEvent.TASK_COMPLETE)
                        actions.commit(
                            mergeChangeSets(desc, todo.map { Edits.toggleTask(snap, it, true, ms, currentNow, desc) }),
                            toastMsg,
                        )
                        exitSelect()
                    }
                },
                onDelete = {
                    if (selectedTasks.isNotEmpty()) {
                        val ms = System.currentTimeMillis()
                        val desc = resources.getString(R.string.todo_bulk_delete_desc, selectedTasks.size)
                        actions.feedback(FeedbackEvent.DELETE)
                        actions.commit(
                            mergeChangeSets(desc, selectedTasks.map { Edits.delete(snap, it, desc, ms) }),
                            desc,
                        )
                        exitSelect()
                    }
                },
                modifier =
                    Modifier
                        .onSizeChanged { bulkBarHeight = it.height }
                        .navigationBarsPadding()
                        .padding(bottom = NavClearance),
            )
        }
    }

    rescheduleFor?.let { ids ->
        val ts = ids.mapNotNull { taskById[it] }
        if (ts.isEmpty()) {
            rescheduleFor = null
        } else {
            RescheduleSheet(ts, snap, onDismiss = { rescheduleFor = null }, onDone = { if (selecting) exitSelect() })
        }
    }
    if (tidy) MorningSheet(overdueTasks, nowState, onDismiss = { tidy = false })
    if (viewOptionsOpen) {
        TodoViewOptionsSheet(
            groupBy = groupBy,
            sortBy = sortBy,
            onSelectGroupBy = { next ->
                gokeApp.settings.update { it.copy(todoGroupBy = next) }
            },
            onSelectSortBy = { next ->
                gokeApp.settings.update { it.copy(todoSortBy = next) }
            },
            onReset = {
                gokeApp.settings.update {
                    it.copy(
                        todoGroupBy = TodoGroupBy.DATE,
                        todoSortBy = TodoSortBy.DUE_DATE,
                    )
                }
            },
            onDismiss = { viewOptionsOpen = false },
        )
    }
    if (creatingList) {
        NameInputDialog(
            title = stringResource(R.string.list_new_title),
            placeholder = stringResource(R.string.list_name_hint),
            confirmLabel = stringResource(R.string.list_create_action),
            onConfirm = { trimmed ->
                val nowMs = System.currentTimeMillis()
                val created = createTaskListRecord(snap, trimmed, nowMs) ?: return@NameInputDialog
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(
                    Edits.save(snap, created, resources.getString(R.string.list_created_desc, created.name), nowMs),
                    resources.getString(R.string.list_created_toast, created.name),
                    undoable = true,
                )
            },
            onDismiss = { creatingList = false },
        )
    }
    managingList?.let { target ->
        TaskListManageDialog(
            list = target,
            onRename = { renamingList = target },
            onDelete = { deletingList = target },
            onDismiss = { managingList = null },
        )
    }
    renamingList?.let { target ->
        NameInputDialog(
            title = stringResource(R.string.list_rename_title),
            placeholder = stringResource(R.string.list_name_hint),
            initialName = target.name,
            confirmLabel = stringResource(R.string.save),
            onConfirm = { trimmed ->
                if (trimmed != target.name) {
                    val nowMs = System.currentTimeMillis()
                    val updated = target.copy(name = trimmed, updatedAt = nowMs)
                    actions.feedback(FeedbackEvent.SOFT_TICK)
                    actions.commit(
                        Edits.save(snap, updated, resources.getString(R.string.list_renamed_desc, trimmed), nowMs),
                        resources.getString(R.string.list_renamed_toast, trimmed),
                        undoable = true,
                    )
                }
            },
            onDismiss = { renamingList = null },
        )
    }
    deletingList?.let { target ->
        DeleteTaskListDialog(
            list = target,
            onConfirm = {
                val nowMs = System.currentTimeMillis()
                actions.feedback(FeedbackEvent.DELETE)
                actions.commit(
                    Edits.delete(snap, target, resources.getString(R.string.list_deleted_desc, target.name), nowMs),
                    resources.getString(R.string.list_deleted_toast, target.name),
                    undoable = true,
                )
                if (listFilter == target.id) {
                    listFilter = null
                }
            },
            onDismiss = { deletingList = null },
        )
    }
    if (templateSheetOpen) {
        TaskTemplateLibrarySheet(
            savedTemplates = snap.taskTemplates,
            onInstantiate = { tpl ->
                val nowMs = System.currentTimeMillis()
                val desc = resources.getString(R.string.template_instantiated_desc, tpl.name)
                val cs =
                    Edits.instantiateTemplate(
                        s = snap,
                        template = tpl,
                        description = desc,
                        now = nowMs,
                        listIdOverride = listFilter,
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(
                    cs,
                    resources.getString(R.string.template_instantiated_toast, tpl.name),
                    undoable = true,
                )
                templateSheetOpen = false
            },
            onRename = { tpl -> renamingTemplate = tpl },
            onDelete = { tpl -> deletingTemplate = tpl },
            onSaveStarter = { tpl -> savingStarterTemplate = tpl },
            onDismiss = { templateSheetOpen = false },
        )
    }
    deletingTemplate?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.template_delete_confirm_title),
            text = stringResource(R.string.template_delete_confirm_message, target.name),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                val nowMs = System.currentTimeMillis()
                actions.feedback(FeedbackEvent.DELETE)
                actions.commit(
                    Edits.delete(snap, target, resources.getString(R.string.template_deleted_desc, target.name), nowMs),
                    resources.getString(R.string.template_deleted_toast, target.name),
                    undoable = true,
                )
                templateSheetOpen = false
            },
            onDismiss = { deletingTemplate = null },
            danger = true,
        )
    }
    renamingTemplate?.let { target ->
        NameInputDialog(
            title = stringResource(R.string.template_rename_title),
            placeholder = stringResource(R.string.template_name_hint),
            confirmLabel = stringResource(R.string.save),
            initialName = target.name,
            onConfirm = { trimmed ->
                if (trimmed != target.name || trimmed != target.title) {
                    val nowMs = System.currentTimeMillis()
                    val updated = target.copy(name = trimmed, title = trimmed, updatedAt = nowMs)
                    actions.feedback(FeedbackEvent.SOFT_TICK)
                    actions.commit(
                        Edits.save(snap, updated, resources.getString(R.string.template_renamed_desc, trimmed), nowMs),
                        resources.getString(R.string.template_renamed_toast, trimmed),
                        undoable = true,
                    )
                }
            },
            onDismiss = { renamingTemplate = null },
        )
    }
    savingStarterTemplate?.let { starter ->
        NameInputDialog(
            title = stringResource(R.string.template_save_starter_title),
            placeholder = stringResource(R.string.template_name_hint),
            confirmLabel = stringResource(R.string.template_save_confirm),
            initialName = starter.name,
            onConfirm = { trimmed ->
                val nowMs = System.currentTimeMillis()
                val saved =
                    starter.copy(
                        id =
                            app.goke.core.util.Ids
                                .next(),
                        name = trimmed,
                        title = trimmed,
                        updatedAt = nowMs,
                        deletedAt = null,
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(
                    Edits.save(snap, saved, resources.getString(R.string.template_saved_desc, trimmed), nowMs),
                    resources.getString(R.string.template_saved_toast, trimmed),
                    undoable = true,
                )
            },
            onDismiss = { savingStarterTemplate = null },
        )
    }
}

@Composable
private fun TodoTopBar(
    selecting: Boolean,
    selectedCount: Int,
    searching: Boolean,
    priorityFilter: Int,
    onSelectAll: () -> Unit,
    onExitSelect: () -> Unit,
    onToggleSearch: () -> Unit,
    onPickPriorityFilter: (Int) -> Unit,
    onPriorityMenuOpenChange: (Boolean) -> Unit,
    onEnterSelect: () -> Unit,
    onOpenFocusStats: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenTemplates: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    val density = LocalDensity.current
    val reduce = reduceMotion()
    val titleText = stringResource(R.string.tab_todo)
    val titleStyle = MaterialTheme.typography.titleLarge
    val measurer = rememberTextMeasurer()
    var measuredWidthPx by remember { mutableIntStateOf(0) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    val actionSlots =
        remember(measuredWidthPx, measurer, titleText, titleStyle, density) {
            if (measuredWidthPx <= 0) {
                4
            } else {
                with(density) {
                    val titleWidthPx = measurer.measure(titleText, titleStyle).size.width + 8.dp.roundToPx()
                    val availablePx = (measuredWidthPx - titleWidthPx).coerceAtLeast(0)
                    (availablePx / 48.dp.roundToPx()).coerceAtLeast(1)
                }
            }
        }
    val showPriorityInline = actionSlots >= 4
    val showFilterInline = actionSlots >= 3
    val showGlobalSearchInline = actionSlots >= 2
    val priorityOptions =
        listOf(
            HoldDragOption(3, stringResource(R.string.priority_3), dotColor = colors.priorityColor(3)),
            HoldDragOption(2, stringResource(R.string.priority_2), dotColor = colors.priorityColor(2)),
            HoldDragOption(1, stringResource(R.string.priority_1), dotColor = colors.priorityColor(1)),
            HoldDragOption(0, stringResource(R.string.todo_priority_all), dotColor = scheme.outline),
        )
    MintContentSwap(
        targetState = selecting,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .onSizeChanged { measuredWidthPx = it.width },
        contentAlignment = Alignment.CenterStart,
        label = "todo-top-bar",
    ) { isSelecting ->
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelecting) {
                Text(
                    stringResource(R.string.todo_selected_count, selectedCount),
                    style = titleStyle.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSelectAll) {
                    Text(stringResource(R.string.todo_select_all), maxLines = 1)
                }
                TextButton(onClick = onExitSelect) {
                    Text(stringResource(R.string.cancel), maxLines = 1)
                }
            } else {
                Text(
                    titleText,
                    style = titleStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showPriorityInline) {
                    val priorityDesc = stringResource(R.string.label_priority)
                    val flagScale = remember { Animatable(1f) }
                    var priorityPopReady by remember { mutableStateOf(false) }
                    val flagPopSpec = MintTheme.expressivePop<Float>()
                    LaunchedEffect(priorityFilter) {
                        if (!priorityPopReady) {
                            priorityPopReady = true
                            return@LaunchedEffect
                        }
                        if (reduce) {
                            flagScale.snapTo(1f)
                        } else {
                            flagScale.snapTo(0.86f)
                            flagScale.animateTo(1f, flagPopSpec, initialVelocity = 3.0f)
                        }
                    }
                    HoldDragMenu(
                        options = priorityOptions,
                        selected = priorityFilter,
                        onSelect = onPickPriorityFilter,
                        onOpenChange = onPriorityMenuOpenChange,
                    ) { expanded ->
                        val flagTint by animateColorAsState(
                            if (expanded) scheme.primary else (colors.priorityColor(priorityFilter) ?: LocalContentColor.current),
                            MintTheme.fastEffects(),
                            label = "todo-flag-tint",
                        )
                        Box(
                            Modifier
                                .size(48.dp)
                                .semantics { contentDescription = priorityDesc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Flag,
                                null,
                                tint = flagTint,
                                modifier =
                                    Modifier.graphicsLayer {
                                        val s = flagScale.value
                                        scaleX = s
                                        scaleY = s
                                    },
                            )
                        }
                    }
                }
                if (showFilterInline) {
                    IconButton(onClick = onToggleSearch) {
                        MintContentSwap(
                            targetState = searching,
                            contentAlignment = Alignment.Center,
                            label = "todo-search-icon",
                        ) { isSearching ->
                            Icon(
                                if (isSearching) Icons.Rounded.Close else Icons.Rounded.FilterList,
                                stringResource(if (isSearching) R.string.cancel else R.string.todo_search),
                            )
                        }
                    }
                }
                if (showGlobalSearchInline) {
                    IconButton(onClick = onOpenGlobalSearch) {
                        Icon(
                            Icons.Rounded.Search,
                            stringResource(R.string.global_search_open),
                        )
                    }
                }
                Box {
                    val activeOverflowFilter = !showPriorityInline && priorityFilter != 0
                    IconButton(onClick = { moreMenuOpen = true }) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            stringResource(R.string.more_options),
                            tint = if (activeOverflowFilter) (colors.priorityColor(priorityFilter) ?: LocalContentColor.current) else LocalContentColor.current,
                        )
                    }
                    MintOverflowMenu(
                        expanded = moreMenuOpen,
                        onDismissRequest = { moreMenuOpen = false },
                    ) {
                        if (!showGlobalSearchInline) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.global_search_open)) },
                                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                                onClick = {
                                    moreMenuOpen = false
                                    onOpenGlobalSearch()
                                },
                            )
                        }
                        if (!showFilterInline) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (searching) R.string.cancel else R.string.todo_search)) },
                                leadingIcon = { Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.FilterList, null) },
                                onClick = {
                                    moreMenuOpen = false
                                    onToggleSearch()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.todo_multi_select)) },
                            leadingIcon = { Icon(Icons.Rounded.Checklist, null) },
                            onClick = {
                                moreMenuOpen = false
                                onEnterSelect()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.template_manage_title)) },
                            leadingIcon = { Icon(Icons.Rounded.Widgets, null) },
                            onClick = {
                                moreMenuOpen = false
                                onOpenTemplates()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.focus_stats_title)) },
                            leadingIcon = { Icon(Icons.Rounded.History, null) },
                            onClick = {
                                moreMenuOpen = false
                                onOpenFocusStats()
                            },
                        )
                        if (!showPriorityInline) {
                            Text(
                                stringResource(R.string.label_priority),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                            )
                            priorityOptions.forEach { opt ->
                                val selected = opt.value == priorityFilter
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            opt.label,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) scheme.primary else scheme.onSurface,
                                        )
                                    },
                                    leadingIcon = {
                                        Box(
                                            Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(opt.dotColor ?: scheme.outline),
                                        )
                                    },
                                    onClick = {
                                        moreMenuOpen = false
                                        onPickPriorityFilter(opt.value)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoFilterBar(
    searching: Boolean,
    queryText: String,
    selectedList: TaskList?,
    listFilter: String?,
    listMenu: Boolean,
    lists: List<TaskList>,
    tagFilter: String?,
    tagMenu: Boolean,
    workspaceTags: List<String>,
    groupBy: TodoGroupBy,
    sortBy: TodoSortBy,
    viewOptionsOpen: Boolean,
    searchFocus: FocusRequester,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSearchSubmit: () -> Unit,
    onToggleListMenu: () -> Unit,
    onPickListFilter: (String?) -> Unit,
    onToggleTagMenu: () -> Unit,
    onPickTagFilter: (String?) -> Unit,
    onOpenViewOptions: () -> Unit,
    onCreateList: () -> Unit,
    onRenameList: (TaskList) -> Unit,
    onDeleteList: (TaskList) -> Unit,
    onManageList: (TaskList) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val trayColor = scheme.surfaceContainerLow
    val panelEnter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects())
    val panelExit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects())
    val selectedListName = selectedList?.name
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AnimatedVisibility(
            visible = searching,
            enter = panelEnter,
            exit = panelExit,
        ) {
            MintSearchBar(
                value = queryText,
                onValueChange = onQueryChange,
                placeholder = stringResource(R.string.todo_search_hint),
                clearContentDescription = stringResource(R.string.todo_clear),
                onClear = onClearQuery,
                onSearch = onSearchSubmit,
                focusRequester = searchFocus,
            )
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterPill(
                icon = Icons.Rounded.FolderOpen,
                label = selectedListName ?: stringResource(R.string.todo_all_lists),
                active = selectedListName != null || listMenu,
                expanded = listMenu,
                onClick = onToggleListMenu,
            )
            if (workspaceTags.isNotEmpty()) {
                FilterPill(
                    icon = Icons.Outlined.LocalOffer,
                    label = tagFilter ?: stringResource(R.string.todo_all_tags),
                    active = tagFilter != null || tagMenu,
                    expanded = tagMenu,
                    onClick = onToggleTagMenu,
                )
            }
            val hasCustomGroup = groupBy != TodoGroupBy.DATE
            val hasCustomSort = sortBy != TodoSortBy.DUE_DATE
            val hasCustomView = hasCustomGroup || hasCustomSort
            val viewLabel =
                when {
                    hasCustomGroup && hasCustomSort -> {
                        stringResource(
                            R.string.todo_view_options_active_both,
                            stringResource(groupByRes(groupBy)),
                            stringResource(sortByRes(sortBy)),
                        )
                    }

                    hasCustomGroup -> {
                        stringResource(groupByRes(groupBy))
                    }

                    hasCustomSort -> {
                        stringResource(sortByRes(sortBy))
                    }

                    else -> {
                        stringResource(R.string.todo_view_options)
                    }
                }
            FilterPill(
                icon = Icons.Rounded.Tune,
                label = viewLabel,
                active = hasCustomView || viewOptionsOpen,
                expanded = viewOptionsOpen,
                onClick = onOpenViewOptions,
            )
        }
        // 同窗口内轻量展开筛选条，彻底消除弹窗 Window 的 Binder 阻塞
        val allListsLabel = stringResource(R.string.todo_all_lists)
        val sortedLists = remember(lists) { lists.sortedBy { it.sort } }
        val listOptions =
            remember(sortedLists, allListsLabel) {
                buildList {
                    add(null to allListsLabel)
                    sortedLists.forEach { l -> add(l.id to l.name) }
                }
            }
        AnimatedVisibility(
            visible = listMenu,
            enter = panelEnter,
            exit = panelExit,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(FilterTrayShape)
                    .background(trayColor),
            ) {
                InlineTabStrip(
                    options = listOptions,
                    selected = listFilter,
                    onSelect = onPickListFilter,
                    onLongSelect = { id ->
                        if (id != null) {
                            sortedLists.firstOrNull { it.id == id }?.let(onManageList)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onCreateList) {
                        Text(stringResource(R.string.quick_add_new_list))
                    }
                    if (selectedList != null) {
                        TextButton(onClick = { onRenameList(selectedList) }) {
                            Text(stringResource(R.string.list_rename_action))
                        }
                        TextButton(
                            onClick = { onDeleteList(selectedList) },
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                        ) {
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
        val allTagsLabel = stringResource(R.string.todo_all_tags)
        val tagOptions =
            remember(workspaceTags, allTagsLabel) {
                buildList {
                    add(null to allTagsLabel)
                    workspaceTags.forEach { tag -> add(tag to tag) }
                }
            }
        AnimatedVisibility(
            visible = tagMenu && workspaceTags.isNotEmpty(),
            enter = panelEnter,
            exit = panelExit,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(FilterTrayShape)
                    .background(trayColor),
            ) {
                InlineTabStrip(
                    options = tagOptions,
                    selected = tagFilter,
                    onSelect = onPickTagFilter,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun FilterPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    expanded: Boolean = false,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (active) scheme.primaryContainer else scheme.surfaceContainerLow,
        MintTheme.fastEffects(),
        label = "filter-pill-bg",
    )
    val fg by animateColorAsState(
        if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        MintTheme.fastEffects(),
        label = "filter-pill-fg",
    )
    val labelColor by animateColorAsState(
        if (active) scheme.onPrimaryContainer else scheme.onSurface,
        MintTheme.fastEffects(),
        label = "filter-pill-label",
    )
    val chevronRot by animateFloatAsState(
        if (expanded) 180f else 0f,
        MintTheme.spec(),
        label = "filter-pill-chevron",
    )
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, Modifier.size(15.dp), tint = fg)
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = labelColor,
                maxLines = 1,
                softWrap = false,
            )
            if (showChevron) {
                Icon(
                    Icons.Rounded.ExpandMore,
                    null,
                    Modifier.size(15.dp).graphicsLayer { rotationZ = chevronRot },
                    tint = fg,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodoViewOptionsSheet(
    groupBy: TodoGroupBy,
    sortBy: TodoSortBy,
    onSelectGroupBy: (TodoGroupBy) -> Unit,
    onSelectSortBy: (TodoSortBy) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isCustom = groupBy != TodoGroupBy.DATE || sortBy != TodoSortBy.DUE_DATE
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.todo_view_options_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                if (isCustom) {
                    TextButton(onClick = onReset) {
                        Text(stringResource(R.string.todo_view_options_reset))
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.todo_view_options_group_by),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TodoGroupBy.entries.forEach { option ->
                        ViewOptionChip(
                            label = stringResource(groupByRes(option)),
                            isSelected = option == groupBy,
                            onClick = { onSelectGroupBy(option) },
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.todo_view_options_sort_by),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TodoSortBy.entries.forEach { option ->
                        ViewOptionChip(
                            label = stringResource(sortByRes(option)),
                            isSelected = option == sortBy,
                            onClick = { onSelectSortBy(option) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewOptionChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        MintTheme.fastEffects(),
        label = "view-option-chip-bg",
    )
    val fg by animateColorAsState(
        if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
        MintTheme.fastEffects(),
        label = "view-option-chip-fg",
    )
    Box(
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .semantics { selected = isSelected }
                .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier =
                Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
