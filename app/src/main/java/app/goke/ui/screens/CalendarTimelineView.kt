package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.AgendaItem
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.TaskItem
import app.goke.core.agenda.TimelineDayLayout
import app.goke.core.agenda.TimelineLayout
import app.goke.core.agenda.TimelinePositionedItem
import app.goke.core.agenda.UnscheduledFilter
import app.goke.core.change.Edits
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.subscription.SubscribedEvent
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.Nav
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.NavClearance
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.ExpandLess
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.Schedule
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

private val HourHeightDp = 64.dp
private val GutterMinWidthDp = 46.dp
private val DurationPresets = listOf(15, 30, 45, 60, 90, 120)

private data class DrawerDragSession(
    val task: Task,
    val durationMinutes: Int,
    val rootPosition: Offset,
    val targetDate: LocalDate?,
    val snappedMinute: Int?,
)

private data class BlockMoveSession(
    val task: Task,
    val sourceDate: LocalDate,
    val originalStartMinute: Int,
    val durationMinutes: Int,
    val targetDate: LocalDate,
    val snappedMinute: Int,
    val dragOffsetPx: Offset,
    val rootPointerY: Float? = null,
)

private data class BlockResizeSession(
    val task: Task,
    val startMinute: Int,
    val originalDurationMinutes: Int,
    val snappedDurationMinutes: Int,
)

/**
 * Scrollable 24-hour Day / 3-Day timeline view with fixed all-day header strip,
 * live current-time line, overlap sub-columns, drag-to-schedule & tap-to-place
 * unscheduled todo drawer, and drag-to-move / bottom-edge resize on existing time blocks.
 */
@Composable
internal fun CalendarTimelineView(
    pager: PagerState,
    dayCount: Int,
    periodStart: (Int) -> LocalDate,
    selectedDateState: State<LocalDate>,
    today: LocalDate,
    nowState: State<LocalDateTime>,
    snap: Snapshot,
    subscribedEvents: List<SubscribedEvent> = emptyList(),
    defaultBlockMinutes: Int,
    actions: Actions,
    nav: Nav,
    reduce: Boolean,
    drawerExpanded: Boolean,
    onDrawerExpandedChange: (Boolean) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onGotoToday: () -> Unit,
    onOpenCourse: (CourseOccurrence) -> Unit,
    onOpenEvent: (String) -> Unit,
    onTapEmptySlot: (LocalDate, Int, Int) -> Unit = { _, _, _ -> },
    onQuickAdd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val hourHeightPx = with(density) { HourHeightDp.toPx() }
    val minuteHeightPx = hourHeightPx / 60f
    val totalHeightDp = HourHeightDp * 24

    val scrollState = rememberScrollState()
    var filter by remember { mutableStateOf(UnscheduledFilter.TODAY) }
    var tapToPlaceTask by remember { mutableStateOf<Task?>(null) }
    var activeBlockTask by remember { mutableStateOf<Task?>(null) }
    var overflowAllDayDate by remember { mutableStateOf<LocalDate?>(null) }

    var drawerDrag by remember { mutableStateOf<DrawerDragSession?>(null) }
    var blockMove by remember { mutableStateOf<BlockMoveSession?>(null) }
    var blockResize by remember { mutableStateOf<BlockResizeSession?>(null) }

    var timelineColumnsBounds by remember { mutableStateOf<Rect?>(null) }
    var timelineViewportBounds by remember { mutableStateOf<Rect?>(null) }
    var lastSnappedFeedbackKey by remember { mutableStateOf<Pair<LocalDate, Int>?>(null) }

    val isAnyDragging = drawerDrag != null || blockMove != null || blockResize != null

    val currentPageStart = periodStart(pager.currentPage)
    val currentDates =
        remember(currentPageStart, dayCount) {
            (0 until dayCount).map { currentPageStart.plusDays(it.toLong()) }
        }
    val currentAgendaMap =
        remember(snap, subscribedEvents, currentDates, defaultBlockMinutes) {
            Agenda.range(snap, currentDates.first(), currentDates.last(), defaultBlockMinutes, subscribedEvents = subscribedEvents)
        }
    val currentLayouts =
        remember(currentDates, currentAgendaMap) {
            currentDates.map { d -> TimelineLayout.layoutDay(d, currentAgendaMap[d].orEmpty()) }
        }

    val unscheduledTasks =
        remember(snap, filter, today) {
            TimelineLayout.unscheduledTasks(snap.tasks, filter, nowState.value)
        }
    val totalUnscheduledCount =
        remember(snap, today) {
            TimelineLayout.unscheduledTasks(snap.tasks, UnscheduledFilter.ALL, nowState.value).size
        }

    // Clear tap-to-place if the task was scheduled or deleted
    LaunchedEffect(snap, tapToPlaceTask?.id) {
        val t = tapToPlaceTask ?: return@LaunchedEffect
        val latest = snap.tasks.firstOrNull { it.id == t.id && it.deletedAt == null && !it.done && it.blockStart == null }
        if (latest == null) {
            tapToPlaceTask = null
        } else if (latest != t) {
            tapToPlaceTask = latest
        }
    }

    // Auto-scroll to current hour or first class when entering Day / 3-Day mode or switching page
    LaunchedEffect(dayCount, pager.settledPage) {
        val targetMin = TimelineLayout.initialScrollMinute(currentLayouts, today, nowState.value)
        val targetPx = (targetMin * minuteHeightPx).roundToInt().coerceIn(0, scrollState.maxValue.coerceAtLeast(0))
        if (reduce) {
            scrollState.scrollTo(targetPx)
        } else {
            scrollState.animateScrollTo(targetPx)
        }
    }

    fun computeDropSlot(
        rootPos: Offset,
        durationMinutes: Int,
    ): Pair<LocalDate, Int>? {
        val colsRect = timelineColumnsBounds ?: return null
        val vpRect = timelineViewportBounds ?: return null
        if (!vpRect.contains(rootPos) && rootPos.y > vpRect.bottom) return null
        if (rootPos.x < colsRect.left || rootPos.x > colsRect.right) return null
        if (rootPos.y < vpRect.top - 24f || rootPos.y > vpRect.bottom + 24f) return null
        val colWidth = colsRect.width / dayCount.coerceAtLeast(1)
        val colIndex = ((rootPos.x - colsRect.left) / colWidth).toInt().coerceIn(0, dayCount - 1)
        val contentY = (rootPos.y - vpRect.top) + scrollState.value
        val rawMin = (contentY / minuteHeightPx).roundToInt()
        val snapped = TimelineLayout.snapStartForDuration(rawMin, durationMinutes)
        return currentDates[colIndex] to snapped
    }

    // Auto-scroll timeline when dragging near top or bottom edges of the viewport
    LaunchedEffect(drawerDrag != null, blockMove != null) {
        while (isActive && (drawerDrag != null || blockMove != null)) {
            val vp = timelineViewportBounds
            val pointerY = drawerDrag?.rootPosition?.y ?: blockMove?.rootPointerY
            if (vp != null && pointerY != null) {
                val edgeThreshold = with(density) { 56.dp.toPx() }
                val scrollStep = with(density) { 14.dp.toPx() }.roundToInt()
                val prevScroll = scrollState.value
                val targetScroll =
                    when {
                        pointerY < vp.top + edgeThreshold && pointerY >= vp.top - edgeThreshold -> {
                            (prevScroll - scrollStep).coerceAtLeast(0)
                        }

                        pointerY > vp.bottom - edgeThreshold && pointerY <= vp.bottom + edgeThreshold -> {
                            (prevScroll + scrollStep).coerceAtMost(scrollState.maxValue)
                        }

                        else -> {
                            prevScroll
                        }
                    }
                if (targetScroll != prevScroll) {
                    scrollState.scrollTo(targetScroll)
                    val scrollDelta = scrollState.value - prevScroll
                    if (scrollDelta != 0) {
                        drawerDrag?.let { cur ->
                            val slot = computeDropSlot(cur.rootPosition, cur.durationMinutes)
                            if (slot != null && slot != lastSnappedFeedbackKey) {
                                lastSnappedFeedbackKey = slot
                                actions.feedback(FeedbackEvent.SOFT_TICK)
                            }
                            drawerDrag =
                                cur.copy(
                                    targetDate = slot?.first,
                                    snappedMinute = slot?.second,
                                )
                        }
                        blockMove?.let { cur ->
                            val nextOffset = cur.dragOffsetPx + Offset(0f, scrollDelta.toFloat())
                            val deltaMinutes = (nextOffset.y / minuteHeightPx).roundToInt()
                            val nextMin =
                                TimelineLayout.snapStartForDuration(
                                    cur.originalStartMinute + deltaMinutes,
                                    cur.durationMinutes,
                                )
                            val feedbackKey = cur.targetDate to nextMin
                            if (feedbackKey != lastSnappedFeedbackKey) {
                                lastSnappedFeedbackKey = feedbackKey
                                actions.feedback(FeedbackEvent.SOFT_TICK)
                            }
                            blockMove =
                                cur.copy(
                                    snappedMinute = nextMin,
                                    dragOffsetPx = nextOffset,
                                )
                        }
                    }
                }
            }
            delay(32L)
        }
    }

    fun commitScheduleTask(
        task: Task,
        targetDate: LocalDate,
        startMinute: Int,
        durationMinutes: Int,
        isReschedule: Boolean,
    ) {
        val blockStart = TimelineLayout.dateTimeAtMinute(targetDate, startMinute)
        val updated =
            task.copy(
                blockStart = blockStart,
                blockMinutes = durationMinutes,
                updatedAt = System.currentTimeMillis(),
            )
        val timeText = formatHourMinute(startMinute)
        val desc =
            if (isReschedule) {
                resources.getString(R.string.timeline_reschedule_desc, task.title)
            } else {
                resources.getString(R.string.timeline_schedule_desc, task.title)
            }
        val toast =
            if (isReschedule) {
                resources.getString(R.string.timeline_reschedule_toast, timeText)
            } else {
                resources.getString(R.string.timeline_schedule_toast, timeText, durationMinutes)
            }
        actions.commit(Edits.save(snap, updated, desc, updated.updatedAt), toast)
        actions.feedback(FeedbackEvent.SUCCESS)
    }

    fun commitResizeTask(
        task: Task,
        newDurationMinutes: Int,
    ) {
        val updated =
            task.copy(
                blockMinutes = newDurationMinutes,
                updatedAt = System.currentTimeMillis(),
            )
        actions.commit(
            Edits.save(snap, updated, resources.getString(R.string.timeline_resize_desc, task.title), updated.updatedAt),
            resources.getString(R.string.timeline_resize_toast, newDurationMinutes),
        )
        actions.feedback(FeedbackEvent.SOFT_TICK)
    }

    fun commitClearBlock(task: Task) {
        val updated =
            task.copy(
                blockStart = null,
                blockMinutes = null,
                updatedAt = System.currentTimeMillis(),
            )
        actions.commit(
            Edits.save(snap, updated, resources.getString(R.string.timeline_clear_block_desc, task.title), updated.updatedAt),
            resources.getString(R.string.timeline_clear_block_toast),
        )
        actions.feedback(FeedbackEvent.SOFT_TICK)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 1. Day column header strip + Back to Today
            TimelineHeaderBar(
                dates = currentDates,
                today = today,
                selectedDate = selectedDateState.value,
                onSelectDate = onSelectDate,
                onGotoToday = onGotoToday,
            )

            // 2. Tap-to-place active banner (accessible one-handed fallback)
            AnimatedVisibility(
                visible = tapToPlaceTask != null,
                enter = fadeIn(MintTheme.effects()) + expandVertically(MintTheme.spec()),
                exit = fadeOut(MintTheme.effects()) + shrinkVertically(MintTheme.spec()),
            ) {
                tapToPlaceTask?.let { pendingTask ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.timeline_tap_place_banner, pendingTask.title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { tapToPlaceTask = null }) {
                                Text(stringResource(R.string.timeline_tap_place_cancel))
                            }
                        }
                    }
                }
            }

            // 3. Fixed all-day header strip (all-day events & untimed due tasks)
            val hasAnyAllDay = remember(currentLayouts) { currentLayouts.any { it.allDayItems.isNotEmpty() } }
            if (hasAnyAllDay) {
                TimelineAllDayStrip(
                    layouts = currentLayouts,
                    onOpenEvent = onOpenEvent,
                    onOpenTask = { nav.openTask(it) },
                    onOpenOverflow = { overflowAllDayDate = it },
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // 4. Scrollable 24-hour vertical timeline
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            timelineViewportBounds = coords.boundsInRoot()
                        },
            ) {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = !isAnyDragging,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                    key = { it },
                ) { page ->
                    val pageStart = periodStart(page)
                    val pageDates =
                        remember(pageStart, dayCount) {
                            (0 until dayCount).map { pageStart.plusDays(it.toLong()) }
                        }
                    val pageAgenda =
                        remember(snap, subscribedEvents, pageDates, defaultBlockMinutes) {
                            Agenda.range(snap, pageDates.first(), pageDates.last(), defaultBlockMinutes, subscribedEvents = subscribedEvents)
                        }
                    val pageLayouts =
                        remember(pageDates, pageAgenda) {
                            pageDates.map { d -> TimelineLayout.layoutDay(d, pageAgenda[d].orEmpty()) }
                        }
                    val isCurrentPage = page == pager.currentPage

                    Row(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .padding(bottom = 16.dp),
                    ) {
                        // Left time gutter (00:00 .. 23:00)
                        Column(
                            modifier =
                                Modifier
                                    .widthIn(min = GutterMinWidthDp)
                                    .height(totalHeightDp)
                                    .padding(end = 4.dp),
                        ) {
                            for (hour in 0..23) {
                                Box(
                                    modifier = Modifier.height(HourHeightDp).padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.TopEnd,
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%02d:00", hour),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // Day columns area
                        BoxWithConstraints(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .height(totalHeightDp)
                                    .then(
                                        if (isCurrentPage) {
                                            Modifier.onGloballyPositioned { coords ->
                                                timelineColumnsBounds = coords.boundsInRoot()
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ),
                        ) {
                            val totalColsWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                            val colWidthPx = totalColsWidthPx / dayCount.coerceAtLeast(1)
                            val gridLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            val halfHourLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
                            val tapTargetTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                            val nowLineColor = MaterialTheme.colorScheme.error

                            // Background grid lines & tap-to-place highlight
                            Canvas(Modifier.fillMaxSize()) {
                                if (tapToPlaceTask != null) {
                                    drawRect(color = tapTargetTint)
                                }
                                for (h in 0..23) {
                                    val y = h * hourHeightPx
                                    drawLine(
                                        color = gridLineColor,
                                        start = Offset(0f, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                    val halfY = y + hourHeightPx / 2f
                                    drawLine(
                                        color = halfHourLineColor,
                                        start = Offset(0f, halfY),
                                        end = Offset(size.width, halfY),
                                        strokeWidth = 0.75.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                                    )
                                }
                                // Vertical column dividers in 3-Day mode
                                for (c in 1 until dayCount) {
                                    val x = c * colWidthPx
                                    drawLine(
                                        color = gridLineColor,
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                }
                            }

                            // Tap-to-place & empty-slot quick-add gesture overlay across columns
                            Row(Modifier.fillMaxSize()) {
                                pageLayouts.forEachIndexed { colIndex, dayLayout ->
                                    Box(
                                        modifier =
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .testTag("timeline_day_col_${dayLayout.date}")
                                                .pointerInput(tapToPlaceTask, dayLayout.date, defaultBlockMinutes, onTapEmptySlot) {
                                                    detectTapGestures { tapOffset ->
                                                        if (drawerDrag != null || blockMove != null || blockResize != null) {
                                                            return@detectTapGestures
                                                        }
                                                        val pending = tapToPlaceTask
                                                        if (pending != null) {
                                                            val duration = TimelineLayout.defaultBlockDuration(pending, defaultBlockMinutes)
                                                            val rawMin = (tapOffset.y / minuteHeightPx).roundToInt()
                                                            val snapped = TimelineLayout.snapStartForDuration(rawMin, duration)
                                                            commitScheduleTask(
                                                                task = pending,
                                                                targetDate = dayLayout.date,
                                                                startMinute = snapped,
                                                                durationMinutes = duration,
                                                                isReschedule = false,
                                                            )
                                                            tapToPlaceTask = null
                                                        } else {
                                                            val duration = defaultBlockMinutes
                                                            val rawMin = (tapOffset.y / minuteHeightPx).roundToInt()
                                                            val snapped = TimelineLayout.snapStartForDuration(rawMin, duration)
                                                            onTapEmptySlot(dayLayout.date, snapped, duration)
                                                        }
                                                    }
                                                },
                                    ) {
                                        // Render positioned items for this day column
                                        dayLayout.timedItems.forEach { positioned ->
                                            val blockItem = positioned.item as? BlockItem
                                            val editableBlockTask = blockItem?.takeIf { !it.projected }?.task
                                            val isBeingMoved = editableBlockTask != null && blockMove?.task?.id == editableBlockTask.id
                                            val activeResize = if (editableBlockTask != null && blockResize?.task?.id == editableBlockTask.id) blockResize else null

                                            val effectiveStartMin = positioned.startMinute
                                            val effectiveDurationMin = activeResize?.snappedDurationMinutes ?: positioned.durationMinutes

                                            val subColWidthPx = colWidthPx / positioned.columnCount.coerceAtLeast(1)
                                            val xPx = (positioned.columnIndex * subColWidthPx).roundToInt()
                                            val yPx = (effectiveStartMin * minuteHeightPx).roundToInt()
                                            val widthDp = with(density) { (subColWidthPx - 2.dp.toPx()).coerceAtLeast(24f).toDp() }
                                            val heightDp =
                                                with(density) {
                                                    (effectiveDurationMin * minuteHeightPx).coerceAtLeast(22.dp.toPx()).toDp()
                                                }

                                            key(timelineItemKey(dayLayout.date, positioned.item)) {
                                                TimelineItemCard(
                                                    positioned = positioned,
                                                    durationMinutes = effectiveDurationMin,
                                                    isBeingMoved = isBeingMoved,
                                                    isResizing = activeResize != null,
                                                    onOpenCourse = onOpenCourse,
                                                    onOpenEvent = onOpenEvent,
                                                    onOpenTask = { taskId -> nav.openTask(taskId) },
                                                    onTapBlock = { task -> activeBlockTask = task },
                                                    onBlockMoveStart = { task, startRootY ->
                                                        actions.feedback(FeedbackEvent.SOFT_TICK)
                                                        blockMove =
                                                            BlockMoveSession(
                                                                task = task,
                                                                sourceDate = dayLayout.date,
                                                                originalStartMinute = positioned.startMinute,
                                                                durationMinutes = positioned.durationMinutes,
                                                                targetDate = dayLayout.date,
                                                                snappedMinute = positioned.startMinute,
                                                                dragOffsetPx = Offset.Zero,
                                                                rootPointerY = startRootY,
                                                            )
                                                    },
                                                    onBlockMoveDelta = { delta ->
                                                        val cur = blockMove ?: return@TimelineItemCard
                                                        val nextOffset = cur.dragOffsetPx + delta
                                                        val nextRootPointerY = cur.rootPointerY?.plus(delta.y)
                                                        val colShift = (nextOffset.x / colWidthPx).roundToInt()
                                                        val nextColIndex = (colIndex + colShift).coerceIn(0, dayCount - 1)
                                                        val nextDate = pageDates[nextColIndex]
                                                        val deltaMinutes = (nextOffset.y / minuteHeightPx).roundToInt()
                                                        val nextMin =
                                                            TimelineLayout.snapStartForDuration(
                                                                cur.originalStartMinute + deltaMinutes,
                                                                cur.durationMinutes,
                                                            )
                                                        val feedbackKey = nextDate to nextMin
                                                        if (feedbackKey != lastSnappedFeedbackKey) {
                                                            lastSnappedFeedbackKey = feedbackKey
                                                            actions.feedback(FeedbackEvent.SOFT_TICK)
                                                        }
                                                        blockMove =
                                                            cur.copy(
                                                                targetDate = nextDate,
                                                                snappedMinute = nextMin,
                                                                dragOffsetPx = nextOffset,
                                                                rootPointerY = nextRootPointerY,
                                                            )
                                                    },
                                                    onBlockMoveEnd = { commit ->
                                                        val cur = blockMove
                                                        blockMove = null
                                                        lastSnappedFeedbackKey = null
                                                        if (commit && cur != null && (cur.targetDate != cur.sourceDate || cur.snappedMinute != cur.originalStartMinute)) {
                                                            commitScheduleTask(
                                                                task = cur.task,
                                                                targetDate = cur.targetDate,
                                                                startMinute = cur.snappedMinute,
                                                                durationMinutes = cur.durationMinutes,
                                                                isReschedule = true,
                                                            )
                                                        }
                                                    },
                                                    onResizeStart = { task ->
                                                        actions.feedback(FeedbackEvent.SOFT_TICK)
                                                        blockResize =
                                                            BlockResizeSession(
                                                                task = task,
                                                                startMinute = positioned.startMinute,
                                                                originalDurationMinutes = positioned.durationMinutes,
                                                                snappedDurationMinutes = positioned.durationMinutes,
                                                            )
                                                    },
                                                    onResizeDelta = { totalDyPx ->
                                                        val cur = blockResize ?: return@TimelineItemCard
                                                        val deltaMin = (totalDyPx / minuteHeightPx).roundToInt()
                                                        val maxDur = (TimelineLayout.MINUTES_PER_DAY - cur.startMinute).coerceAtLeast(TimelineLayout.MIN_BLOCK_MINUTES)
                                                        val nextDur =
                                                            TimelineLayout.snapDuration(
                                                                cur.originalDurationMinutes + deltaMin,
                                                                maxDuration = maxDur.coerceAtMost(TimelineLayout.MAX_BLOCK_MINUTES),
                                                            )
                                                        if (nextDur != cur.snappedDurationMinutes) {
                                                            actions.feedback(FeedbackEvent.SOFT_TICK)
                                                            blockResize = cur.copy(snappedDurationMinutes = nextDur)
                                                        }
                                                    },
                                                    onResizeEnd = { commit ->
                                                        val cur = blockResize
                                                        blockResize = null
                                                        if (commit && cur != null && cur.snappedDurationMinutes != cur.originalDurationMinutes) {
                                                            commitResizeTask(cur.task, cur.snappedDurationMinutes)
                                                        }
                                                    },
                                                    modifier =
                                                        Modifier
                                                            .offset { IntOffset(xPx, yPx) }
                                                            .size(width = widthDp, height = heightDp),
                                                )
                                            }
                                        }

                                        // Snap preview ghost for drawer drag or block move targeting this column
                                        val previewInfo: Pair<String, Pair<Int, Int>>? =
                                            when {
                                                isCurrentPage && drawerDrag?.targetDate == dayLayout.date && drawerDrag?.snappedMinute != null -> {
                                                    drawerDrag!!.task.title to (drawerDrag!!.snappedMinute!! to drawerDrag!!.durationMinutes)
                                                }

                                                isCurrentPage && blockMove?.targetDate == dayLayout.date -> {
                                                    blockMove!!.task.title to (blockMove!!.snappedMinute to blockMove!!.durationMinutes)
                                                }

                                                else -> {
                                                    null
                                                }
                                            }
                                        if (previewInfo != null) {
                                            val (title, range) = previewInfo
                                            val (snapStart, snapDur) = range
                                            val previewYPx = (snapStart * minuteHeightPx).roundToInt()
                                            val previewHeightDp = with(density) { (snapDur * minuteHeightPx).coerceAtLeast(24.dp.toPx()).toDp() }
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 2.dp)
                                                        .offset { IntOffset(0, previewYPx) }
                                                        .height(previewHeightDp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                                                        .border(
                                                            width = 1.5.dp,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            shape = RoundedCornerShape(8.dp),
                                                        ).padding(horizontal = 6.dp, vertical = 3.dp),
                                            ) {
                                                Text(
                                                    text = "${formatHourMinute(snapStart)} $title",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }

                                        // Live current-time indicator line across today's column
                                        if (dayLayout.date == today) {
                                            val now = nowState.value
                                            val nowMinutes = now.hour * 60 + now.minute
                                            val nowYPx = (nowMinutes * minuteHeightPx).roundToInt()
                                            Canvas(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .offset { IntOffset(0, nowYPx) }
                                                        .height(2.dp),
                                            ) {
                                                drawCircle(
                                                    color = nowLineColor,
                                                    radius = 4.dp.toPx(),
                                                    center = Offset(2.dp.toPx(), size.height / 2f),
                                                )
                                                drawLine(
                                                    color = nowLineColor,
                                                    start = Offset(4.dp.toPx(), size.height / 2f),
                                                    end = Offset(size.width, size.height / 2f),
                                                    strokeWidth = 1.5.dp.toPx(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Collapsible docked Unscheduled Todo Drawer
            UnscheduledTodoDrawer(
                tasks = unscheduledTasks,
                totalCount = totalUnscheduledCount,
                filter = filter,
                expanded = drawerExpanded,
                selectedForTapToPlaceId = tapToPlaceTask?.id,
                defaultBlockMinutes = defaultBlockMinutes,
                onFilterChange = { filter = it },
                onExpandedChange = onDrawerExpandedChange,
                onQuickAdd = onQuickAdd,
                onTapTask = { task ->
                    tapToPlaceTask = if (tapToPlaceTask?.id == task.id) null else task
                    if (tapToPlaceTask != null) {
                        onDrawerExpandedChange(false)
                    }
                },
                onDragStart = { task, rootPos ->
                    val dur = TimelineLayout.defaultBlockDuration(task, defaultBlockMinutes)
                    val slot = computeDropSlot(rootPos, dur)
                    actions.feedback(FeedbackEvent.SOFT_TICK)
                    tapToPlaceTask = null
                    drawerDrag =
                        DrawerDragSession(
                            task = task,
                            durationMinutes = dur,
                            rootPosition = rootPos,
                            targetDate = slot?.first,
                            snappedMinute = slot?.second,
                        )
                },
                onDragMove = { rootPos ->
                    val cur = drawerDrag ?: return@UnscheduledTodoDrawer
                    val slot = computeDropSlot(rootPos, cur.durationMinutes)
                    if (slot != null && slot != lastSnappedFeedbackKey) {
                        lastSnappedFeedbackKey = slot
                        actions.feedback(FeedbackEvent.SOFT_TICK)
                    }
                    drawerDrag =
                        cur.copy(
                            rootPosition = rootPos,
                            targetDate = slot?.first,
                            snappedMinute = slot?.second,
                        )
                },
                onDragEnd = { commit ->
                    val cur = drawerDrag
                    drawerDrag = null
                    lastSnappedFeedbackKey = null
                    if (commit && cur != null && cur.targetDate != null && cur.snappedMinute != null) {
                        commitScheduleTask(
                            task = cur.task,
                            targetDate = cur.targetDate,
                            startMinute = cur.snappedMinute,
                            durationMinutes = cur.durationMinutes,
                            isReschedule = false,
                        )
                    }
                },
            )
        }

        // Floating drag ghost card when dragging from unscheduled drawer
        drawerDrag?.let { session ->
            val ghostOffset =
                IntOffset(
                    x = (session.rootPosition.x - with(density) { 80.dp.toPx() }).roundToInt(),
                    y = (session.rootPosition.y - with(density) { 28.dp.toPx() }).roundToInt(),
                )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 6.dp, // ui-lint-ok: 拖拽浮层幽灵卡保留 6dp 阴影以区分底层时间轴
                modifier = Modifier.offset { ghostOffset }.widthIn(min = 140.dp, max = 220.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = session.task.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    session.snappedMinute?.let { m ->
                        Text(
                            text = formatHourMinute(m),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        // All-day overflow bottom sheet for a busy day (>3 all-day items)
        overflowAllDayDate?.let { date ->
            val items =
                currentLayouts.firstOrNull { it.date == date }?.allDayItems
                    ?: TimelineLayout
                        .layoutDay(
                            date,
                            Agenda.range(snap, date, date, defaultBlockMinutes, subscribedEvents = subscribedEvents)[date].orEmpty(),
                        ).allDayItems
            MintBottomSheet(onDismissRequest = { overflowAllDayDate = null }) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.timeline_all_day_sheet_title, date.monthValue, date.dayOfMonth, items.size),
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items, key = { timelineItemKey(date, it) }) { item ->
                            val label =
                                when (item) {
                                    is EventItem -> item.event.title
                                    is TaskItem -> item.task.title
                                    else -> ""
                                }
                            val bg =
                                when (item) {
                                    is EventItem -> MaterialTheme.colorScheme.secondaryContainer
                                    is TaskItem -> MaterialTheme.colorScheme.tertiaryContainer
                                    else -> MintTheme.card
                                }
                            val fg =
                                when (item) {
                                    is EventItem -> MaterialTheme.colorScheme.onSecondaryContainer
                                    is TaskItem -> MaterialTheme.colorScheme.onTertiaryContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            val isDone = (item as? TaskItem)?.task?.done == true
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .mintClickable(role = Role.Button, pressedScale = 0.98f) {
                                            overflowAllDayDate = null
                                            when (item) {
                                                is EventItem -> onOpenEvent(item.event.id)
                                                is TaskItem -> nav.openTask(item.task.id)
                                                else -> Unit
                                            }
                                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = fg,
                                    textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick action sheet when tapping an existing time block
        activeBlockTask?.let { blockTask ->
            val latest = snap.tasks.firstOrNull { it.id == blockTask.id && it.deletedAt == null } ?: blockTask
            val currentDur = TimelineLayout.defaultBlockDuration(latest, defaultBlockMinutes)
            MintBottomSheet(onDismissRequest = { activeBlockTask = null }) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = latest.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.timeline_block_duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val durationOptions =
                        DurationPresets.map { preset ->
                            preset to stringResource(R.string.timeline_block_minutes, preset)
                        }
                    InlineTabStrip(
                        options = durationOptions,
                        selected = currentDur,
                        onSelect = { preset ->
                            commitResizeTask(latest, preset)
                            activeBlockTask = null
                        },
                        contentPadding = PaddingValues(0.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = {
                            activeBlockTask = null
                            commitClearBlock(latest)
                        }) {
                            Text(
                                text = stringResource(R.string.timeline_block_clear),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                activeBlockTask = null
                                toggle(
                                    actions,
                                    snap,
                                    latest,
                                    !latest.done,
                                    nowState.value,
                                    resources.getString(R.string.done_toast, latest.title),
                                )
                            }) {
                                Text(
                                    text =
                                        stringResource(
                                            if (latest.done) R.string.timeline_block_reopen else R.string.timeline_block_done,
                                        ),
                                )
                            }
                            TextButton(onClick = {
                                activeBlockTask = null
                                nav.openTask(latest.id)
                            }) {
                                Text(stringResource(R.string.timeline_block_edit))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineHeaderBar(
    dates: List<LocalDate>,
    today: LocalDate,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onGotoToday: () -> Unit,
) {
    val ctx = LocalContext.current
    val includesToday = dates.contains(today)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (!includesToday) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .mintClickable(role = Role.Button, pressedScale = 0.96f, onClick = onGotoToday),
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
                            text = stringResource(R.string.back_today),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        // Day columns header aligned with the time gutter
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.widthIn(min = GutterMinWidthDp))
            for (d in dates) {
                val isToday = d == today
                val isSelected = d == selectedDate
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .mintClickable(role = Role.Button, pressedScale = 0.96f) { onSelectDate(d) }
                            .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = ctx.weekdayShort(d.dayOfWeek.value),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        modifier =
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isToday -> MaterialTheme.colorScheme.primary
                                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                    },
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = d.dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                            color =
                                when {
                                    isToday -> MaterialTheme.colorScheme.onPrimary
                                    isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineAllDayStrip(
    layouts: List<TimelineDayLayout>,
    onOpenEvent: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenOverflow: (LocalDate) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.widthIn(min = GutterMinWidthDp).padding(end = 4.dp, top = 4.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Text(
                text = stringResource(R.string.timeline_all_day),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        for (dayLayout in layouts) {
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                dayLayout.allDayItems.take(3).forEach { item ->
                    val label =
                        when (item) {
                            is EventItem -> item.event.title
                            is TaskItem -> item.task.title
                            else -> ""
                        }
                    val bg =
                        when (item) {
                            is EventItem -> MaterialTheme.colorScheme.secondaryContainer
                            is TaskItem -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MintTheme.card
                        }
                    val fg =
                        when (item) {
                            is EventItem -> MaterialTheme.colorScheme.onSecondaryContainer
                            is TaskItem -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    val isDone = (item as? TaskItem)?.task?.done == true
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(bg)
                                .mintClickable(role = Role.Button, pressedScale = 0.97f) {
                                    when (item) {
                                        is EventItem -> onOpenEvent(item.event.id)
                                        is TaskItem -> onOpenTask(item.task.id)
                                        else -> Unit
                                    }
                                }.padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val overflowCount = dayLayout.allDayItems.size - 3
                if (overflowCount > 0) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .mintClickable(role = Role.Button, pressedScale = 0.97f) {
                                    onOpenOverflow(dayLayout.date)
                                }.padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.timeline_all_day_overflow, overflowCount),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun timelineItemKey(
    date: LocalDate,
    item: AgendaItem,
): String =
    when (item) {
        is CourseItem -> "c-${item.occ.course.id}-${item.occ.date}-${item.occ.startPeriod}"
        is EventItem -> "e-${item.event.id}-${item.start}-$date"
        is TaskItem -> "t-${item.task.id}-${item.due.toLocalDate()}"
        is BlockItem -> "b-${item.task.id}-${item.start.toLocalDate()}-${item.start.toLocalTime()}"
    }

@Composable
private fun TimelineItemCard(
    positioned: TimelinePositionedItem,
    durationMinutes: Int,
    isBeingMoved: Boolean,
    isResizing: Boolean,
    onOpenCourse: (CourseOccurrence) -> Unit,
    onOpenEvent: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onTapBlock: (Task) -> Unit,
    onBlockMoveStart: (Task, Float) -> Unit,
    onBlockMoveDelta: (Offset) -> Unit,
    onBlockMoveEnd: (Boolean) -> Unit,
    onResizeStart: (Task) -> Unit,
    onResizeDelta: (Float) -> Unit,
    onResizeEnd: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = positioned.item
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme

    val bgColor =
        when (item) {
            is CourseItem -> {
                colors.courseBg[
                    item.occ.course.colorIndex
                        .mod(colors.courseBg.size),
                ]
            }

            is EventItem -> {
                scheme.secondaryContainer
            }

            is BlockItem -> {
                scheme.primaryContainer.copy(alpha = if (isBeingMoved) 0.4f else 0.85f)
            }

            is TaskItem -> {
                scheme.tertiaryContainer
            }
        }
    val fgColor =
        when (item) {
            is CourseItem -> {
                colors.courseFg[
                    item.occ.course.colorIndex
                        .mod(colors.courseFg.size),
                ]
            }

            is EventItem -> {
                scheme.onSecondaryContainer
            }

            is BlockItem -> {
                scheme.onPrimaryContainer
            }

            is TaskItem -> {
                scheme.onTertiaryContainer
            }
        }
    val borderColor =
        when (item) {
            is BlockItem -> scheme.primary
            else -> fgColor.copy(alpha = 0.25f)
        }

    val title =
        when (item) {
            is CourseItem -> item.occ.course.name
            is EventItem -> item.event.title
            is BlockItem -> item.task.title
            is TaskItem -> item.task.title
        }
    val subtitle =
        when (item) {
            is CourseItem -> item.occ.room
            is EventItem -> item.event.location
            is BlockItem -> "${formatHourMinute(positioned.startMinute)}–${formatHourMinute((positioned.startMinute + durationMinutes).coerceAtMost(TimelineLayout.MINUTES_PER_DAY))}"
            is TaskItem -> ""
        }
    val isDone = (item as? BlockItem)?.task?.done == true
    val isBlock = item is BlockItem
    val isEditableBlock = item is BlockItem && !item.projected
    var cardRootTopY by remember { mutableFloatStateOf(0f) }

    val interactionModifier =
        if (isEditableBlock) {
            Modifier
                .onGloballyPositioned { coords ->
                    cardRootTopY = coords.boundsInRoot().top
                }.pointerInput(item.task.id, positioned.startMinute, durationMinutes) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { localOffset -> onBlockMoveStart(item.task, cardRootTopY + localOffset.y) },
                        onDragEnd = { onBlockMoveEnd(true) },
                        onDragCancel = { onBlockMoveEnd(false) },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onBlockMoveDelta(dragAmount)
                        },
                    )
                }.mintClickable(role = Role.Button, pressedScale = 0.98f) {
                    onTapBlock(item.task)
                }
        } else {
            Modifier.mintClickable(role = Role.Button, pressedScale = 0.98f) {
                when (item) {
                    is CourseItem -> onOpenCourse(item.occ)
                    is EventItem -> onOpenEvent(item.event.id)
                    is BlockItem -> onOpenTask(item.task.id)
                    is TaskItem -> onOpenTask(item.task.id)
                }
            }
        }

    Box(
        modifier =
            modifier
                .padding(horizontal = 1.dp, vertical = 1.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bgColor)
                .drawBehind {
                    if (isBlock) {
                        drawRoundRect(
                            color = borderColor,
                            cornerRadius = CornerRadius(8.dp.toPx()),
                            style =
                                Stroke(
                                    width = if (isResizing) 2.dp.toPx() else 1.2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f),
                                ),
                        )
                    } else {
                        drawRoundRect(
                            color = borderColor,
                            cornerRadius = CornerRadius(8.dp.toPx()),
                            style = Stroke(width = 0.8.dp.toPx()),
                        )
                    }
                }.then(interactionModifier),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
                textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = if (durationMinutes >= 45) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank() && durationMinutes >= 35) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = fgColor.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Bottom resize handle for scheduled task blocks
        if (isEditableBlock) {
            var accumulatedDy by remember(item.task.id) { mutableFloatStateOf(0f) }
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(14.dp)
                        .pointerInput(item.task.id, positioned.startMinute) {
                            detectDragGestures(
                                onDragStart = {
                                    accumulatedDy = 0f
                                    onResizeStart(item.task)
                                },
                                onDragEnd = { onResizeEnd(true) },
                                onDragCancel = { onResizeEnd(false) },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    accumulatedDy += dragAmount.y
                                    onResizeDelta(accumulatedDy)
                                },
                            )
                        },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 24.dp, height = 3.dp)
                            .clip(CircleShape)
                            .background(borderColor.copy(alpha = 0.65f)),
                )
            }
        }
    }
}

@Composable
private fun UnscheduledTodoDrawer(
    tasks: List<Task>,
    totalCount: Int,
    filter: UnscheduledFilter,
    expanded: Boolean,
    selectedForTapToPlaceId: String?,
    defaultBlockMinutes: Int,
    onFilterChange: (UnscheduledFilter) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    onQuickAdd: () -> Unit,
    onTapTask: (Task) -> Unit,
    onDragStart: (Task, Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: (Boolean) -> Unit,
) {
    Surface(
        color = MintTheme.card,
        tonalElevation = 2.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = NavClearance),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Drawer header bar
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .mintClickable(role = Role.Button, pressedScale = 0.99f) { onExpandedChange(!expanded) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.timeline_unscheduled_count, totalCount),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.timeline_drag_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp),
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                    contentDescription = stringResource(R.string.timeline_drawer_toggle),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(MintTheme.effects()) + expandVertically(MintTheme.spec()),
                exit = fadeOut(MintTheme.effects()) + shrinkVertically(MintTheme.spec()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Filter tabs: Today / Inbox / All + quick-create trigger
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val filters =
                            listOf(
                                UnscheduledFilter.TODAY to stringResource(R.string.timeline_filter_today),
                                UnscheduledFilter.INBOX to stringResource(R.string.timeline_filter_inbox),
                                UnscheduledFilter.ALL to stringResource(R.string.timeline_filter_all),
                            )
                        InlineTabStrip(
                            options = filters,
                            selected = filter,
                            onSelect = onFilterChange,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(0.dp),
                        )
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .mintClickable(role = Role.Button, pressedScale = 0.96f, onClick = onQuickAdd),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .heightIn(min = 32.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.new_entry),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    if (tasks.isEmpty()) {
                        if (totalCount > 0 && filter != UnscheduledFilter.ALL) {
                            val emptyMessage =
                                when (filter) {
                                    UnscheduledFilter.TODAY -> stringResource(R.string.timeline_unscheduled_empty_today)
                                    UnscheduledFilter.INBOX -> stringResource(R.string.timeline_unscheduled_empty_inbox)
                                    UnscheduledFilter.ALL -> stringResource(R.string.timeline_unscheduled_empty)
                                }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = emptyMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                TextButton(
                                    onClick = { onFilterChange(UnscheduledFilter.ALL) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.timeline_unscheduled_view_all, totalCount),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.timeline_unscheduled_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            )
                        }
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 4.dp),
                        ) {
                            items(tasks, key = { it.id }) { task ->
                                val isSelected = task.id == selectedForTapToPlaceId
                                val dur = TimelineLayout.defaultBlockDuration(task, defaultBlockMinutes)
                                var cardRootTopLeft by remember { mutableStateOf(Offset.Zero) }
                                var dragRootPos by remember { mutableStateOf(Offset.Zero) }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color =
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    modifier =
                                        Modifier
                                            .widthIn(min = 132.dp, max = 200.dp)
                                            .onGloballyPositioned { coords ->
                                                cardRootTopLeft = coords.boundsInRoot().topLeft
                                            }.pointerInput(task.id) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { localOffset ->
                                                        dragRootPos = cardRootTopLeft + localOffset
                                                        onDragStart(task, dragRootPos)
                                                    },
                                                    onDragEnd = { onDragEnd(true) },
                                                    onDragCancel = { onDragEnd(false) },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragRootPos += dragAmount
                                                        onDragMove(dragRootPos)
                                                    },
                                                )
                                            }.mintClickable(role = Role.Button, pressedScale = 0.97f) {
                                                onTapTask(task)
                                            }.semantics {
                                                contentDescription = task.title
                                            },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(R.string.timeline_block_minutes, dur),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color =
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatHourMinute(minuteOfDay: Int): String {
    val clamped = minuteOfDay.coerceIn(0, TimelineLayout.MINUTES_PER_DAY)
    val h = clamped / 60
    val m = clamped % 60
    return String.format(Locale.US, "%02d:%02d", h, m)
}
