package app.goke.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.calendar.CalendarSubscriptionStore
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.AgendaItem
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.NextUp
import app.goke.core.agenda.NextUps
import app.goke.core.agenda.TaskItem
import app.goke.core.agenda.TimetableCell
import app.goke.core.change.Edits
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.core.todo.Bucket
import app.goke.core.todo.SmartList
import app.goke.core.todo.TaskLogic
import app.goke.ui.EmptyPoetry
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.AgendaRow
import app.goke.ui.components.CourseSheet
import app.goke.ui.components.EmptyState
import app.goke.ui.components.EventDetailSheet
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintFab
import app.goke.ui.components.NavClearance
import app.goke.ui.components.NavListInset
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.TaskRow
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.components.mintFrostedSurface
import app.goke.ui.components.parcelCode
import app.goke.ui.dueLabel
import app.goke.ui.formatRooms
import app.goke.ui.fullDate
import app.goke.ui.hm
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.WbSunny
import app.goke.ui.isClearingTodayTasks
import app.goke.ui.liveSnapshot
import app.goke.ui.monthDayWeekday
import app.goke.ui.peek
import app.goke.ui.reduceMotion
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTimeBoundaryEpoch
import app.goke.ui.rememberTodayGated
import app.goke.ui.settingsState
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

private const val PAGE_CENTER = 3000

private val localDateSaver =
    Saver<LocalDate, String>(
        save = { it.toString() },
        restore = { LocalDate.parse(it) },
    )

@Composable
fun TodayScreen() {
    LocalRecompositionCounter.current?.invoke("TodayScreen")
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val snap = liveSnapshot()
    val settings = settingsState()
    val subManager by app.calendarSubscriptionsStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(subManager) {
        if (subManager != null || withContext(Dispatchers.IO) { CalendarSubscriptionStore.hasPersistedFile(ctx) }) {
            withContext(Dispatchers.IO) { app.calendarSubscriptions.ensureLoaded() }
        }
    }
    val subState = subManager?.state?.collectAsStateWithLifecycle()?.value
    val subscribedEvents = remember(subState) { subState?.enabledOverlayEvents.orEmpty() }
    val nowState = rememberNowGatedState()
    val today by rememberTodayGated(nowState)
    val reduce = reduceMotion()
    val scope = rememberCoroutineScope()

    val anchor = rememberSaveable(saver = localDateSaver) { today }
    val pager = rememberPagerState(initialPage = PAGE_CENTER) { PAGE_CENTER * 2 }

    fun dateOf(page: Int): LocalDate = anchor.plusDays((page - PAGE_CENTER).toLong())

    fun pageOf(d: LocalDate): Int = (PAGE_CENTER + ChronoUnit.DAYS.between(anchor, d)).toInt().coerceIn(0, PAGE_CENTER * 2 - 1)

    val currentDate = dateOf(pager.currentPage)

    var lastToday by remember { mutableStateOf(today) }
    LaunchedEffect(today) {
        if (today != lastToday) {
            if (dateOf(pager.currentPage) == lastToday) {
                pager.scrollToPage(pageOf(today))
            }
            lastToday = today
        }
    }

    val tabVisible = LocalTabVisible.current.value
    val powerSaveMode = LocalPowerSaveMode.current
    var beyondViewport by remember { mutableIntStateOf(0) }
    LaunchedEffect(tabVisible, powerSaveMode) {
        if (!tabVisible || powerSaveMode) {
            beyondViewport = 0
        } else {
            delay(350L)
            beyondViewport = 1
        }
    }
    LocalRecompositionCounter.current?.invoke("TodayBeyondViewport:$beyondViewport")

    val dayItemsCache = remember(snap, subscribedEvents, settings.defaultBlockMinutes) { HashMap<LocalDate, List<AgendaItem>>() }

    fun itemsFor(d: LocalDate): List<AgendaItem> = dayItemsCache.getOrPut(d) { Agenda.forDay(snap, d, settings.defaultBlockMinutes, subscribedEvents) }

    val listColors = remember(snap) { snap.lists.associate { it.id to it.colorIndex } }
    val sem = snap.currentSemester
    val overdueBoundaries =
        remember(snap, today) {
            snap.tasks
                .mapNotNull { t ->
                    if (t.deletedAt == null && t.parentId == null && !t.done && t.blockStart == null && t.dueHasTime) {
                        t.due?.takeIf { it.toLocalDate() == today }
                    } else {
                        null
                    }
                }.distinct()
        }
    val overdueEpoch by rememberTimeBoundaryEpoch(nowState = nowState, strictBoundaries = overdueBoundaries)
    val overdue =
        remember(snap, today, overdueEpoch) {
            TaskLogic.filter(snap.tasks, SmartList.OVERDUE, nowState.peek())
        }
    // 待取快递：未完成、不带父任务，靠来源或取件码认出来（与桌面小组件同一判定）
    val parcels =
        remember(snap) {
            snap.tasks.filter { t ->
                !t.done && t.parentId == null && t.deletedAt == null && (t.source == Source.PARCEL || t.parcelCode() != null)
            }
        }
    val parcelIds = remember(parcels) { parcels.map { it.id }.toSet() }
    val overdueIds = remember(overdue) { overdue.map { it.id }.toSet() }
    val nextUpBoundaries =
        remember(snap, sem, today) {
            if (sem == null) {
                emptyList()
            } else {
                CourseExpander
                    .occurrences(sem, snap.courses, snap.exceptions, today, today)
                    .flatMap { listOf(it.start, it.end) }
                    .distinct()
            }
        }
    val nextUpEpoch by rememberTimeBoundaryEpoch(nowState = nowState, inclusiveBoundaries = nextUpBoundaries)
    val nextUp =
        remember(snap, today, nextUpEpoch) {
            NextUps.find(snap, nowState.peek())
        }

    val currentItems = itemsFor(currentDate)
    val currentDayEmpty =
        if (currentDate == today) {
            currentItems.isEmpty() && overdue.isEmpty() && parcels.isEmpty()
        } else {
            currentItems.isEmpty()
        }

    var quickAddOpen by rememberSaveable { mutableStateOf(false) }
    var selectedEventId by remember { mutableStateOf<String?>(null) }
    var selectedCourse by remember { mutableStateOf<CourseOccurrence?>(null) }
    var rescheduleTaskId by remember { mutableStateOf<String?>(null) }
    var tidyOpen by remember { mutableStateOf(false) }
    var scrollToTopSignal by remember { mutableIntStateOf(0) }
    val courseSheetOpen = selectedCourse != null
    DisposableEffect(courseSheetOpen) {
        if (courseSheetOpen) nav.composerOpen = true
        onDispose { if (courseSheetOpen) nav.composerOpen = false }
    }

    val pagerSpec = MintTheme.spec<Float>()

    fun gotoToday() {
        val target = pageOf(today)
        if (pager.currentPage != target) {
            scope.launch {
                if (reduce) pager.scrollToPage(target) else pager.animateScrollToPage(target, animationSpec = pagerSpec)
            }
        }
    }

    LaunchedEffect(nav.reselect, reduce) {
        if (nav.reselect > 0 && nav.tab == Tab.TODAY) {
            val target = pageOf(today)
            if (pager.currentPage != target) {
                if (reduce) pager.scrollToPage(target) else pager.animateScrollToPage(target, animationSpec = pagerSpec)
            }
            scrollToTopSignal++
        }
    }

    val slideSpec = MintTheme.spec<IntOffset>()
    val fadeSpec = MintTheme.effects<Float>()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedContent(
                    targetState = pager.currentPage,
                    modifier = Modifier.weight(1f),
                    transitionSpec = {
                        val sign = if (targetState > initialState) 1 else -1
                        (
                            (slideInVertically(slideSpec) { sign * it / 2 } + fadeIn(fadeSpec)) togetherWith
                                (slideOutVertically(slideSpec) { -sign * it / 2 } + fadeOut(fadeSpec))
                        ).using(null)
                    },
                    label = "today-title",
                ) { page ->
                    val d = dateOf(page)
                    val title = if (d.year != today.year) ctx.fullDate(d) else ctx.monthDayWeekday(d)
                    val pageWeekLabel =
                        remember(sem, d, resources) {
                            sem
                                ?.let {
                                    val w = SemesterCalendar(it).weekOf(d)
                                    when {
                                        w < 1 -> resources.getString(R.string.semester_not_started)
                                        w > it.totalWeeks -> resources.getString(R.string.semester_ended)
                                        else -> resources.getString(R.string.week_n, w)
                                    }
                                }.orEmpty()
                        }
                    val deltaDays = ChronoUnit.DAYS.between(today, d)
                    val relLabel =
                        when {
                            deltaDays == 0L -> null
                            deltaDays == -1L -> stringResource(R.string.yesterday)
                            deltaDays == 1L -> stringResource(R.string.tomorrow)
                            deltaDays < 0L -> stringResource(R.string.today_days_ago, (-deltaDays).toInt())
                            else -> stringResource(R.string.today_days_later, deltaDays.toInt())
                        }
                    val subtitle = listOfNotNull(relLabel, pageWeekLabel.takeIf { it.isNotEmpty() }).joinToString(" · ")
                    Column {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("today-title"),
                        )
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("today-subtitle"),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = currentDate != today,
                    enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                    exit = fadeOut(MintTheme.effects()) + shrinkHorizontally(MintTheme.spec()),
                ) {
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .mintClickable(pressedScale = 0.96f, role = Role.Button) { gotoToday() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .heightIn(min = 32.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(R.string.back_today),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { nav.openGlobalSearch() },
                    modifier = Modifier.testTag("today-global-search-btn"),
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.global_search_open),
                    )
                }
            }

            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("today-pager"),
                beyondViewportPageCount = beyondViewport,
                key = { it },
            ) { page ->
                val date = dateOf(page)
                LocalRecompositionCounter.current?.invoke("TodayDayPage:$date")
                TodayDayPage(
                    date = date,
                    today = today,
                    nowState = nowState,
                    snap = snap,
                    items = itemsFor(date),
                    showTeacher = settings.showTeacher,
                    listColors = listColors,
                    overdue = if (date == today) overdue else emptyList(),
                    overdueIds = if (date == today) overdueIds else emptySet(),
                    parcels = if (date == today) parcels else emptyList(),
                    parcelIds = if (date == today) parcelIds else emptySet(),
                    nextUp = if (date == today) nextUp else null,
                    scrollToTopSignal = scrollToTopSignal,
                    reduce = reduce,
                    onOpenQuickAdd = { quickAddOpen = true },
                    onSelectCourse = { selectedCourse = it },
                    onSelectEvent = { selectedEventId = it },
                    onRescheduleTask = { rescheduleTaskId = it.id },
                    onOpenTidy = { tidyOpen = true },
                )
            }
        }
        MintFab(
            visible = !quickAddOpen && !currentDayEmpty && selectedCourse == null && !tidyOpen && rescheduleTaskId == null,
            onClick = { quickAddOpen = true },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = NavClearance),
        )
        QuickAddSheet(
            snap = snap,
            nowState = nowState,
            listFilter = null,
            defaultBucket = if (currentDate == today) Bucket.TODAY else null,
            focusSignal = 0,
            visible = quickAddOpen,
            onDismiss = { quickAddOpen = false },
            anchorDate = currentDate,
            acceptShare = false,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxSize(),
        )
        val selectedLocalEvent = selectedEventId?.let { id -> snap.events.firstOrNull { it.id == id } }
        val selectedSubscribed =
            if (selectedLocalEvent == null) {
                selectedEventId?.let { id -> subscribedEvents.firstOrNull { it.event.id == id } }
            } else {
                null
            }
        EventDetailSheet(
            event = selectedLocalEvent ?: selectedSubscribed?.event,
            snap = snap,
            onDismiss = { selectedEventId = null },
            readOnly = selectedSubscribed != null,
            subscriptionTitle = selectedSubscribed?.subscriptionTitle,
        )
        val courseSheetSem =
            remember(selectedCourse, snap.semesters, sem) {
                selectedCourse?.let { occ -> snap.semesters.firstOrNull { it.id == occ.course.semesterId } } ?: sem
            }
        if (courseSheetSem != null) {
            val courseSheetCal = remember(courseSheetSem) { SemesterCalendar(courseSheetSem) }
            CourseSheet(
                cell = selectedCourse?.let { TimetableCell(it, CellKind.NORMAL) },
                sem = courseSheetSem,
                snap = snap,
                cal = courseSheetCal,
                nowState = nowState,
                today = today,
                onDismiss = { selectedCourse = null },
            )
        }
        rescheduleTaskId?.let { id ->
            val task = snap.tasks.firstOrNull { it.id == id }
            if (task == null) {
                rescheduleTaskId = null
            } else {
                RescheduleSheet(
                    tasks = listOf(task),
                    snap = snap,
                    onDismiss = { rescheduleTaskId = null },
                )
            }
        }
        if (tidyOpen) {
            MorningSheet(
                tasks = overdue,
                nowState = nowState,
                onDismiss = { tidyOpen = false },
            )
        }
    }
}

@Composable
private fun TodayDayPage(
    date: LocalDate,
    today: LocalDate,
    nowState: State<LocalDateTime>,
    snap: Snapshot,
    items: List<AgendaItem>,
    showTeacher: Boolean,
    listColors: Map<String, Int>,
    overdue: List<Task>,
    overdueIds: Set<String>,
    parcels: List<Task>,
    parcelIds: Set<String>,
    nextUp: NextUp?,
    scrollToTopSignal: Int,
    reduce: Boolean,
    onOpenQuickAdd: () -> Unit,
    onSelectCourse: (CourseOccurrence) -> Unit,
    onSelectEvent: (String) -> Unit,
    onRescheduleTask: (Task) -> Unit,
    onOpenTidy: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val isToday = date == today

    val timeline =
        remember(items, overdueIds, parcelIds) {
            items.filterNot {
                // 逾期区、待取快递区已经列过的那条（有没有排时间块都一样）不再出现在时间线里
                when (it) {
                    is TaskItem -> it.task.id in overdueIds || it.task.id in parcelIds
                    is BlockItem -> it.task.id in parcelIds
                    else -> false
                }
            }
        }

    // 做完的收在后面一栏，默认折叠：时间线只留还没做的
    fun isDone(i: AgendaItem): Boolean = (i is TaskItem && i.task.done) || (i is BlockItem && i.task.done)
    val pendingItems = remember(timeline) { timeline.filterNot { isDone(it) } }
    val doneItems = remember(timeline) { timeline.filter { isDone(it) } }
    var showDone by rememberSaveable(date.toString()) { mutableStateOf(false) }

    val dayTaskIds =
        remember(items) {
            items
                .mapNotNull {
                    when (it) {
                        is TaskItem -> it.task.id
                        is BlockItem -> it.task.id
                        else -> null
                    }
                }.toSet()
        }
    val doneTaskIds =
        remember(items) {
            items
                .mapNotNull {
                    when {
                        it is TaskItem && it.task.done -> it.task.id
                        it is BlockItem && it.task.done -> it.task.id
                        else -> null
                    }
                }.toSet()
        }
    val courseCount = items.count { it is CourseItem }
    val eventCount = items.count { it is EventItem }
    // 今天的 + 已逾期的都算「手上的待办」，按任务 ID 去重，进度环和文案用同一个基数
    val taskTotal = (dayTaskIds + overdueIds).size
    val taskDone = doneTaskIds.size
    val taskProgress = if (taskTotal == 0) 0f else taskDone.toFloat() / taskTotal
    val itemEndBoundaries =
        remember(items, today) {
            items
                .mapNotNull {
                    when (it) {
                        is CourseItem -> it.occ.end
                        is EventItem -> if (!it.allDay) it.end else null
                        is BlockItem -> if (!it.task.done) it.end else null
                        else -> null
                    }?.takeIf { end -> end.toLocalDate() == today }
                }.distinct()
        }
    val itemEndEpoch by rememberTimeBoundaryEpoch(
        nowState = nowState,
        inclusiveBoundaries = itemEndBoundaries,
        strictBoundaries = itemEndBoundaries,
    )
    val doneCount =
        remember(items, today, itemEndEpoch) {
            val n = nowState.peek()
            items.count {
                (it is CourseItem && it.occ.end.isBefore(n)) ||
                    (it is EventItem && !it.allDay && it.end.isBefore(n)) ||
                    (it is TaskItem && it.task.done) ||
                    (it is BlockItem && (it.task.done || it.end.isBefore(n)))
            }
        }
    val nextToday =
        remember(items, today, itemEndEpoch, isToday) {
            if (!isToday) {
                null
            } else {
                val n = nowState.peek()
                items.firstOrNull {
                    (it is CourseItem && it.occ.end.isAfter(n)) ||
                        (it is EventItem && !it.allDay && it.end.isAfter(n)) ||
                        (it is BlockItem && !it.task.done && it.end.isAfter(n))
                }
            }
        }
    // 完成判定含已下课的课；进度环只计待办。没有安排时不画这张卡片。
    val allDone = items.isNotEmpty() && doneCount == items.size && overdue.isEmpty()
    val dayEmpty = timeline.isEmpty() && overdue.isEmpty() && parcels.isEmpty()
    // 摘要条：课程、日程与待办全为 0 就不画（这一天真的没事，交给空状态）
    val dayQuiet = courseCount == 0 && eventCount == 0 && taskTotal == 0

    val listState = rememberLazyListState()
    LaunchedEffect(scrollToTopSignal, reduce) {
        if (scrollToTopSignal > 0 && isToday) {
            if (reduce) listState.scrollToItem(0) else listState.animateScrollToItem(0)
        }
    }
    val slideSpec = MintTheme.spec<IntOffset>()
    val fadeSpec = MintTheme.effects<Float>()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = NavListInset),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!dayQuiet) {
            item(key = "today-summary") {
                // 一行摘要：左边一句话报数 + 下一节，右边只有进度环；不再重复「待办 x/y」
                MintCard(modifier = mintAnimateItem().animateContentSize(MintTheme.spec()).padding(bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val remaining = (taskTotal - taskDone).coerceAtLeast(0)
                            val summaryText =
                                if (allDone) {
                                    stringResource(R.string.today_all_done_title)
                                } else {
                                    val classPart =
                                        if (courseCount == 0) {
                                            stringResource(if (isToday) R.string.today_no_classes else R.string.day_no_classes)
                                        } else {
                                            stringResource(R.string.today_summary, courseCount, taskTotal).substringBefore(" · ")
                                        }
                                    val remainingPart =
                                        if (remaining > 0) {
                                            stringResource(R.string.today_summary_remaining, remaining)
                                        } else {
                                            null
                                        }
                                    listOfNotNull(classPart, remainingPart).joinToString(" · ")
                                }
                            AnimatedContent(
                                summaryText,
                                transitionSpec = {
                                    (
                                        (fadeIn(fadeSpec) + slideInVertically(slideSpec) { it / 3 }) togetherWith
                                            (fadeOut(fadeSpec) + slideOutVertically(slideSpec) { -it / 3 })
                                    ).using(null)
                                },
                                label = "today-summary",
                            ) { t ->
                                Text(t, style = MaterialTheme.typography.titleMedium)
                            }
                            val sep = stringResource(R.string.list_sep)
                            val nextLine =
                                if (!isToday) {
                                    null
                                } else {
                                    when (nextToday) {
                                        is CourseItem -> {
                                            val o = nextToday.occ
                                            val examLabel = stringResource(R.string.kind_exam)
                                            val kindPrefix = if (o.course.isExam && !o.course.name.contains(examLabel)) "$examLabel · " else ""
                                            kindPrefix +
                                                stringResource(
                                                    R.string.today_next_class,
                                                    "${o.start.hm()}–${o.end.hm()}",
                                                    o.course.name,
                                                    ctx.formatRooms(o.room),
                                                ).trim()
                                        }

                                        is EventItem -> {
                                            val e = nextToday.event
                                            val kindPrefix = if (e.kind == EventKind.EXAM) stringResource(R.string.kind_exam) + " · " else ""
                                            val roomPart =
                                                ctx
                                                    .formatRooms(e.location)
                                                    .takeIf { it.isNotBlank() }
                                                    ?.let { " · $it" }
                                                    .orEmpty()
                                            val timeText =
                                                if (!nextToday.allDay && nextToday.end.isAfter(nextToday.start)) {
                                                    "${nextToday.start.hm()}–${nextToday.end.hm()}"
                                                } else if (nextToday.allDay) {
                                                    stringResource(R.string.all_day)
                                                } else {
                                                    nextToday.start.hm()
                                                }
                                            "${stringResource(R.string.widget_next_label)} · $kindPrefix$timeText ${e.title}$roomPart"
                                        }

                                        is BlockItem -> {
                                            val t = nextToday.task
                                            val examLabel = stringResource(R.string.kind_exam)
                                            val kindPrefix =
                                                if (t.extra["kind"] == EventKind.EXAM.name && !t.title.contains(examLabel)) {
                                                    "$examLabel · "
                                                } else {
                                                    ""
                                                }
                                            val locPart =
                                                t.extra["location"]
                                                    ?.let { ctx.formatRooms(it) }
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?.let { " · $it" }
                                                    .orEmpty()
                                            val timeText =
                                                if (nextToday.end.isAfter(nextToday.start)) {
                                                    "${nextToday.start.hm()}–${nextToday.end.hm()}"
                                                } else {
                                                    nextToday.start.hm()
                                                }
                                            "${stringResource(R.string.widget_next_label)} · $kindPrefix$timeText ${t.title}$locPart"
                                        }

                                        else -> {
                                            nextUp?.occurrence?.let { o ->
                                                val examLabel = stringResource(R.string.kind_exam)
                                                val kindPrefix = if (o.course.isExam && !o.course.name.contains(examLabel)) "$examLabel · " else ""
                                                kindPrefix +
                                                    stringResource(
                                                        R.string.today_next_class,
                                                        "${ctx.dueLabel(o.start, true, today)}–${o.end.hm()}",
                                                        o.course.name,
                                                        ctx.formatRooms(o.room),
                                                    ).trim()
                                            }
                                        }
                                    }
                                }
                            val dueBeforeClass =
                                if (!isToday) {
                                    null
                                } else {
                                    nextUp
                                        ?.takeIf { up ->
                                            up.tasks.isNotEmpty() &&
                                                (nextToday == null || (nextToday is CourseItem && nextToday.occ.course.id == up.occurrence.course.id && nextToday.occ.date == up.occurrence.date) || up.occurrence.date == today)
                                        }?.tasks
                                        ?.joinToString(sep) { it.title }
                                        ?.let { stringResource(R.string.remind_course_tasks, it) }
                                }
                            val cachedNextLineState = remember { mutableStateOf(nextLine) }
                            SideEffect { if (nextLine != null) cachedNextLineState.value = nextLine }
                            val shownNextLine = nextLine ?: cachedNextLineState.value
                            AnimatedVisibility(
                                visible = nextLine != null,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                if (shownNextLine != null) {
                                    Text(
                                        shownNextLine,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val cachedDueBeforeClassState = remember { mutableStateOf(dueBeforeClass) }
                            SideEffect { if (dueBeforeClass != null) cachedDueBeforeClassState.value = dueBeforeClass }
                            val shownDueBeforeClass = dueBeforeClass ?: cachedDueBeforeClassState.value
                            AnimatedVisibility(
                                visible = dueBeforeClass != null,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                if (shownDueBeforeClass != null) {
                                    Text(
                                        shownDueBeforeClass,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (taskTotal > 0) {
                            ProgressRing(
                                taskProgress,
                                "$taskDone/$taskTotal",
                                stringResource(R.string.today_task_progress, taskDone, taskTotal),
                                Modifier.size(44.dp),
                            )
                        }
                    }
                }
            }
        }
        if (isToday) {
            item(key = "habits-entry") {
                HabitEntryCard(
                    snap = snap,
                    date = date,
                    onOpenHabits = { nav.push(Route.Habits) },
                    onOpenDetail = { nav.push(Route.HabitDetail(it)) },
                    onQuickCheckIn = { habit ->
                        actions.commit(
                            Edits.quickCheckInHabit(
                                s = snap,
                                habit = habit,
                                date = date,
                                description = resources.getString(R.string.habit_checkin_desc, habit.name),
                                now = System.currentTimeMillis(),
                            ),
                        )
                    },
                    modifier = mintAnimateItem(),
                )
            }
        }
        if (parcels.isNotEmpty()) {
            item(key = "h-parcel") {
                SectionLabel(
                    stringResource(R.string.parcel_pickup_section),
                    trailing = parcels.size.toString(),
                    modifier = mintAnimateItem().padding(top = 6.dp, bottom = 4.dp),
                )
            }
            itemsIndexed(parcels, key = { _, t -> "parcel-" + t.id }, contentType = { _, _ -> "parcel" }) { idx, t ->
                ExpressiveGroupItem(
                    index = idx,
                    count = parcels.size,
                    modifier = mintAnimateItem(),
                ) {
                    TaskRow(
                        task = t,
                        onToggle = { task, done ->
                            toggle(actions, snap, task, done, nowState.value, resources.getString(R.string.done_toast, task.title))
                        },
                        onOpen = { nav.openTask(it) },
                        subtitle = t.due?.let { ctx.dueLabel(it, t.dueHasTime, today) },
                    )
                }
            }
        }
        if (overdue.size == 1) {
            item(key = "h-overdue") {
                SectionLabel(
                    stringResource(R.string.bucket_overdue),
                    trailing = overdue.size.toString(),
                    trailingColor = MintTheme.colors.removed,
                    modifier = mintAnimateItem().padding(top = 6.dp, bottom = 4.dp),
                )
            }
            items(overdue, key = { "od-" + it.id }) { t ->
                ExpressiveGroupItem(
                    index = 0,
                    count = 1,
                    modifier = mintAnimateItem(),
                ) {
                    TaskRow(
                        t,
                        { task, done -> toggle(actions, snap, task, done, nowState.value, resources.getString(R.string.done_toast, task.title)) },
                        { nav.openTask(it) },
                        subtitle = t.due?.let { stringResource(R.string.overdue_since, it.toLocalDate().toString().substring(5)) },
                        subtitleColor = MintTheme.colors.removed,
                        onReschedule = onRescheduleTask,
                        onStartFocus = { nav.push(Route.FocusTimer(it.id)) },
                    )
                }
            }
        } else if (overdue.size >= 2) {
            item(key = "overdue-banner") {
                MintCard(modifier = mintAnimateItem().padding(top = 6.dp, bottom = 2.dp), color = MintTheme.colors.conflictBg) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                stringResource(R.string.overdue_count, overdue.size),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MintTheme.colors.removed,
                            )
                            Text(
                                stringResource(R.string.today_overdue_tidy_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = onOpenTidy,
                            colors = ButtonDefaults.textButtonColors(contentColor = MintTheme.colors.removed),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.today_overdue_tidy_action), maxLines = 1)
                        }
                    }
                }
            }
        }
        if (pendingItems.isNotEmpty()) {
            item(key = "h-timeline") {
                SectionLabel(
                    stringResource(R.string.timeline),
                    trailing = pendingItems.size.toString(),
                    modifier = mintAnimateItem().padding(top = 6.dp, bottom = 4.dp),
                )
            }
        }
        itemsIndexed(pendingItems, key = { _, it -> itemKey(it) }, contentType = { _, it -> agendaType(it) }) { idx, item ->
            AgendaRow(
                item,
                nowState,
                showTeacher,
                onOpenCourse = onSelectCourse,
                onOpenEvent = onSelectEvent,
                onOpenTask = { nav.openTask(it) },
                onToggleTask = { task, done -> toggle(actions, snap, task, done, nowState.value, resources.getString(R.string.done_toast, task.title)) },
                listColors = listColors,
                shape = expressiveItemShape(idx, pendingItems.size),
                onRescheduleTask = onRescheduleTask,
                onStartFocusTask = { nav.push(Route.FocusTimer(it.id)) },
                modifier = mintAnimateItem(),
            )
        }
        if (doneItems.isNotEmpty()) {
            item(key = "h-done") {
                val expansion = stringResource(if (showDone) R.string.state_expanded else R.string.state_collapsed)
                val rot by animateFloatAsState(if (showDone) 0f else -90f, MintTheme.spec(), label = "done-rot")
                Row(
                    mintAnimateItem()
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 2.dp)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .mintClickable(role = Role.Button, pressedScale = 0.98f) { showDone = !showDone }
                        .semantics { stateDescription = expansion }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.ExpandMore,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rot },
                    )
                    Text(
                        stringResource(R.string.bucket_done),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    Text(
                        doneItems.size.toString(),
                        Modifier
                            .padding(start = 8.dp)
                            .clip(CircleShape)
                            .background(mintFrostedSurface(MaterialTheme.colorScheme.surfaceContainerHigh))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showDone) {
                itemsIndexed(doneItems, key = { _, it -> "done-" + itemKey(it) }, contentType = { _, _ -> "done" }) { idx, item ->
                    val task = if (item is TaskItem) item.task else (item as BlockItem).task
                    val doneMessage = stringResource(R.string.done_toast, task.title)
                    ExpressiveGroupItem(
                        index = idx,
                        count = doneItems.size,
                        modifier = mintAnimateItem(),
                    ) {
                        TaskRow(
                            task,
                            { t, done -> toggle(actions, snap, t, done, nowState.value, doneMessage) },
                            { nav.openTask(it) },
                        )
                    }
                }
            }
        }
        if (dayEmpty) {
            item(key = "empty") {
                val needsTimetableImport = snap.currentSemester == null || snap.courses.isEmpty()
                // 空状态放视口中间，而不是顶着标题留一大片空白
                Box(mintAnimateItem().fillParentMaxHeight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = EmptyPoetry.rememberPoem(if (isToday) EmptyPoetry.Kind.TODAY else EmptyPoetry.Kind.DAY, date = date),
                        hint = null,
                        modifier = Modifier.padding(top = 16.dp),
                        icon = Icons.Rounded.WbSunny,
                        actionLabel = stringResource(R.string.shortcut_add_task),
                        onAction = onOpenQuickAdd,
                        secondaryLabel = if (needsTimetableImport) stringResource(R.string.today_import_jxfw) else null,
                        onSecondary = if (needsTimetableImport) ({ nav.push(Route.Jxfw()) }) else null,
                    )
                }
            }
        }
    }
}

private fun itemKey(i: app.goke.core.agenda.AgendaItem): String =
    when (i) {
        is CourseItem -> "c-${i.occ.course.id}-${i.occ.date}-${i.occ.startPeriod}"
        is EventItem -> "e-${i.event.id}-${i.start}"
        is TaskItem -> "t-${i.task.id}-${i.due.toLocalDate()}"
        is BlockItem -> "b-${i.task.id}-${i.start.toLocalDate()}"
    }

/** 异构行的复用类型：滚动时同类型行直接复用组合，不跨类型重建。 */
private fun agendaType(i: app.goke.core.agenda.AgendaItem): String =
    when (i) {
        is CourseItem -> "course"
        is EventItem -> "event"
        is TaskItem -> "task"
        is BlockItem -> "block"
    }

fun toggle(
    actions: app.goke.ui.Actions,
    snap: app.goke.core.model.Snapshot,
    task: app.goke.core.model.Task,
    done: Boolean,
    now: LocalDateTime,
    msg: String,
) {
    val clearedToday = done && isClearingTodayTasks(snap, setOf(task.id), now)
    val desc =
        when {
            clearedToday -> actions.app.getString(R.string.today_all_done_toast)
            done -> msg
            else -> task.title
        }
    val cs = Edits.toggleTask(snap, task, done, System.currentTimeMillis(), now, desc)
    actions.feedback(
        when {
            clearedToday -> FeedbackEvent.CELEBRATE
            done -> FeedbackEvent.TASK_COMPLETE
            else -> FeedbackEvent.SOFT_TICK
        },
    )
    actions.commit(cs, desc)
}

@Composable
fun ProgressRing(
    progress: Float,
    center: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val complete = clamped >= 1f
    val reduce = reduceMotion()
    val p by animateFloatAsState(clamped, MintTheme.spec(), label = "ring")
    val bar by animateColorAsState(
        if (complete) MintTheme.colors.added else MaterialTheme.colorScheme.onSurfaceVariant,
        MintTheme.effects(),
        label = "ring-color",
    )
    val centerColor by animateColorAsState(
        targetValue = if (complete) MintTheme.colors.added else MaterialTheme.colorScheme.onSurface,
        animationSpec = MintTheme.effects(),
        label = "ring-center-color",
    )
    val pulse = remember { Animatable(1f) }
    val pressSpec = MintTheme.press<Float>()
    val settleSpec = MintTheme.spec<Float>()
    var wasComplete by remember { mutableStateOf(complete) }
    LaunchedEffect(complete, reduce) {
        if (complete && !wasComplete && !reduce) {
            pulse.snapTo(1f)
            pulse.animateTo(1.12f, pressSpec)
            pulse.animateTo(1f, settleSpec)
        }
        wasComplete = complete
    }
    val track = mintFrostedSurface(MaterialTheme.colorScheme.surfaceContainerHighest)
    Box(
        modifier
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }.semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val sz = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), sz, style = Stroke(stroke))
            drawArc(bar, -90f, 360f * p.coerceIn(0f, 1f), false, Offset(inset, inset), sz, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(
            center,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = centerColor,
        )
    }
}
