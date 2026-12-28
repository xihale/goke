package app.goke.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusAnalytics
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.todo.Bucket
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.LocalInExpressiveGroup
import app.goke.ui.components.MintCheck
import app.goke.ui.components.ParcelCodeCopyButton
import app.goke.ui.components.ParcelCodeHeadline
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintClickable
import app.goke.ui.components.parcelCode
import app.goke.ui.components.parcelLabel
import app.goke.ui.components.parcelPlaceAnnotatedString
import app.goke.ui.dueLabel
import app.goke.ui.icons.Event
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.Flag
import app.goke.ui.icons.RadioButtonUnchecked
import app.goke.ui.taskTimeLabel
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import kotlinx.coroutines.launch
import java.time.LocalDateTime

private val RowSwipeShape = RoundedCornerShape(16.dp)

/** 行级查询索引：每页待办只建一次，行内不再对全量任务/清单/课程做线性扫描（200 条待办 × 10 可见行 ≈ 2000 次全扫 → 0）。 */
@androidx.compose.runtime.Immutable
data class TodoIndex(
    val progress: Map<String, Pair<Int, Int>>,
    val due: Map<String, LocalDateTime?>,
    val listById: Map<String, app.goke.core.model.TaskList>,
    val courseById: Map<String, app.goke.core.model.Course>,
    val subtasksByParent: Map<String, List<Task>> = emptyMap(),
    val topTasks: List<Task> = emptyList(),
    val focusedMinutesByTask: Map<String, Int> = emptyMap(),
)

fun todoIndexOf(
    snap: Snapshot,
    now: LocalDateTime,
): TodoIndex {
    val sem = snap.currentSemester
    val tasks = snap.tasks
    val subtasks = HashMap<String, MutableList<Task>>()
    val topTasks = ArrayList<Task>(tasks.size)
    val due = HashMap<String, LocalDateTime?>(tasks.size)
    var nextClassByCourse: HashMap<String, LocalDateTime?>? = null
    for (t in tasks) {
        if (t.deletedAt != null) continue
        val pid = t.parentId
        if (pid != null) {
            subtasks.getOrPut(pid) { ArrayList(4) }.add(t)
        } else {
            topTasks.add(t)
            val cid = t.courseId
            due[t.id] =
                if (t.dueBeforeNextClass && cid != null && sem != null) {
                    val cache = nextClassByCourse ?: HashMap<String, LocalDateTime?>().also { nextClassByCourse = it }
                    val cw = t.courseWeek
                    val cacheKey = if (cw != null) "$cid#$cw" else cid
                    val nextStart =
                        if (cache.containsKey(cacheKey)) {
                            cache[cacheKey]
                        } else {
                            TaskLogic.effectiveDue(t.copy(due = null), snap.courseOccurrenceIndex, now).also { cache[cacheKey] = it }
                        }
                    nextStart ?: t.due
                } else {
                    t.due
                }
        }
    }
    val progressMap = HashMap<String, Pair<Int, Int>>(subtasks.size)
    for ((pid, subs) in subtasks) {
        if (subs.size > 1) subs.sortBy { it.sortOrder }
        var doneCount = 0
        for (s in subs) {
            if (s.done) doneCount++
        }
        progressMap[pid] = doneCount to subs.size
    }
    return TodoIndex(
        progress = progressMap,
        due = due,
        listById = snap.lists.associateBy { it.id },
        courseById = snap.courses.associateBy { it.id },
        subtasksByParent = subtasks,
        topTasks = topTasks,
        focusedMinutesByTask = FocusAnalytics.focusedMinutesByTask(snap),
    )
}

/** 稳定/不可变的行展示模型，隔离单条勾选对全列表的重组波及。 */
@androidx.compose.runtime.Immutable
data class TodoRowModel(
    val task: Task,
    val listName: String? = null,
    val listColorIndex: Int? = null,
    val courseName: String? = null,
    val dueText: String? = null,
    val isOverdue: Boolean = false,
    val subtasksDone: Int = 0,
    val subtasksTotal: Int = 0,
    val metaText: String = "",
    val hasSubtasks: Boolean = false,
    val expanded: Boolean = false,
    val selected: Boolean = false,
    val parcelCode: String? = null,
    val parcelStation: String? = null,
    val subtitleText: String =
        listOfNotNull(
            parcelStation,
            dueText,
            metaText.takeIf { it.isNotEmpty() },
        ).joinToString(" · "),
)

fun buildTodoRowModel(
    task: Task,
    snap: Snapshot,
    now: LocalDateTime,
    index: TodoIndex,
    expanded: Boolean = false,
    selected: Boolean = false,
    context: android.content.Context,
): TodoRowModel {
    val due =
        if (task.id in index.due) {
            index.due[task.id]
        } else {
            val courseIndex = if (task.dueBeforeNextClass && task.courseId != null) snap.courseOccurrenceIndex else null
            TaskLogic.effectiveDue(task, courseIndex, now)
        }
    val overdue =
        if (task.dueBeforeNextClass && task.courseWeek != null) {
            due != null && !task.done && task.blockStart == null && due.isBefore(now)
        } else {
            TaskLogic.isOverdue(task, now)
        }
    val (done, total) = index.progress[task.id] ?: (0 to 0)
    val list = index.listById[task.listId]
    val course = index.courseById[task.courseId]
    val code = task.parcelCode()
    val station = if (code != null) task.parcelLabel()?.takeIf { it.isNotBlank() } else null
    val examTag = if (task.isExam) context.getString(R.string.kind_exam) else null
    val focusedMin = index.focusedMinutesByTask[task.id] ?: 0
    val meta =
        buildList {
            if (task.dropped) add(context.getString(R.string.todo_dropped_mark))
            if (course != null && !(task.dueBeforeNextClass && due != null)) add(course.name)
            list?.let { add(it.name) }
            if (focusedMin > 0) {
                val est = task.estimateMinutes?.takeIf { it > 0 }
                if (est != null) {
                    add(context.getString(R.string.focus_task_vs_estimate, focusedMin, est))
                } else {
                    add(context.getString(R.string.focus_task_summary, focusedMin))
                }
            }
            if (total > 0) add(context.getString(R.string.subtasks_progress, done, total))
            task.tags
                .filter { it != examTag }
                .take(2)
                .forEach { add("#$it") }
        }.joinToString(" · ")
    val dueText =
        when {
            task.dueBeforeNextClass && course != null && due != null -> {
                val base = context.getString(R.string.before_next_class_short, course.name)
                if (task.courseWeek != null) "$base · ${context.dueLabel(due, true, now.toLocalDate())}" else base
            }

            else -> {
                context.taskTimeLabel(task.blockStart, task.blockMinutes, due, task.dueHasTime, now.toLocalDate())
            }
        }
    val subtitleText =
        listOfNotNull(
            station,
            dueText,
            meta.takeIf { it.isNotEmpty() },
        ).joinToString(" · ")
    return TodoRowModel(
        task = task,
        listName = list?.name,
        listColorIndex = list?.colorIndex,
        courseName = course?.name,
        dueText = dueText,
        isOverdue = overdue,
        subtasksDone = done,
        subtasksTotal = total,
        metaText = meta,
        hasSubtasks = total > 0,
        expanded = expanded && total > 0,
        selected = selected,
        parcelCode = code,
        parcelStation = station,
        subtitleText = subtitleText,
    )
}

/** 兼容旧版 Set<String> 签名的重载。 */
fun buildTodoRowModel(
    task: Task,
    snap: Snapshot,
    now: LocalDateTime,
    index: TodoIndex,
    expanded: Set<String>,
    selected: Set<String>,
    context: android.content.Context,
): TodoRowModel =
    buildTodoRowModel(
        task = task,
        snap = snap,
        now = now,
        index = index,
        expanded = task.id in expanded,
        selected = task.id in selected,
        context = context,
    )

/** 拆分后的高性能单行视图：精简冗余动画状态，直接通过 static 颜色与 mintClickable 呈现。 */
@Composable
fun TodoLine(
    model: TodoRowModel,
    modifier: Modifier = Modifier,
    selectMode: Boolean = false,
    selected: Boolean = model.selected,
    expanded: Boolean = model.expanded,
    onToggle: (Task, Boolean) -> Unit = { _, _ -> },
    onClick: (Task) -> Unit = {},
    onLongClick: ((Task) -> Unit)? = null,
    onToggleExpand: ((String) -> Unit)? = null,
    onAddSubtask: ((Task) -> Unit)? = null,
    onStartFocus: ((Task) -> Unit)? = null,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val onSurfaceVariant = scheme.onSurfaceVariant
    val bodySmall = typography.bodySmall
    val isDone = model.task.done
    val doneAlpha = 0.45f
    val subColor = if (isDone) onSurfaceVariant.copy(alpha = doneAlpha) else onSurfaceVariant
    val titleColor = if (isDone) subColor else scheme.onSurface
    val ring =
        when (model.task.priority) {
            3 -> 3.5.dp
            2 -> 2.75.dp
            else -> 2.dp
        }
    val code = model.parcelCode
    val station = model.parcelStation
    val inGroup = LocalInExpressiveGroup.current
    val isRowSelected = if (selectMode) selected else false
    val rowBgModifier =
        if (isRowSelected) {
            if (inGroup) {
                Modifier.background(scheme.primaryContainer.copy(alpha = 0.45f))
            } else {
                Modifier.background(scheme.primaryContainer.copy(alpha = 0.45f), shape = MaterialTheme.shapes.medium)
            }
        } else {
            Modifier
        }
    val startPad = if (inGroup) 6.dp else 4.dp
    val endPad =
        when {
            code != null && !selectMode && !model.hasSubtasks -> if (inGroup) 6.dp else 4.dp
            inGroup -> 14.dp
            else -> 10.dp
        }
    val verticalPad = if (inGroup) 10.dp else 7.dp
    val titleWeight = if (isDone) FontWeight.Normal else FontWeight.Medium
    val checkTint =
        colors.priorityColor(model.task.priority)
            ?: model.listColorIndex?.let { colors.fg(it) }
            ?: if (model.isOverdue && !isDone) colors.removed.copy(alpha = 0.78f) else null
    val addSubtaskLabel = stringResource(R.string.add_subtask)
    val rowSemanticsMod =
        if (onAddSubtask != null && !selectMode && !isDone) {
            Modifier.semantics {
                customActions =
                    listOf(
                        CustomAccessibilityAction(addSubtaskLabel) {
                            onAddSubtask(model.task)
                            true
                        },
                    )
            }
        } else {
            Modifier
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .then(rowBgModifier)
                .then(rowSemanticsMod)
                .mintClickable(
                    enabled = !(selectMode && isDone),
                    pressedScale = 0.98f,
                    onLongClick =
                        if (onLongClick != null && !isDone) {
                            { onLongClick(model.task) }
                        } else {
                            null
                        },
                ) {
                    onClick(model.task)
                }.heightIn(min = 48.dp)
                .padding(start = startPad, end = endPad, top = verticalPad, bottom = verticalPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectMode) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (isDone) {
                    Icon(
                        Icons.Rounded.Check,
                        null,
                        tint = scheme.outline.copy(alpha = 0.38f),
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        null,
                        tint = if (selected) scheme.primary else scheme.outline,
                    )
                }
            }
        } else {
            MintCheck(
                isDone,
                { d -> onToggle(model.task, d) },
                tint = checkTint,
                strokeWidth = ring,
            )
        }
        Column(Modifier.weight(1f)) {
            if (code != null) {
                ParcelCodeHeadline(code = code, done = isDone, copyEnabled = !selectMode)
            } else {
                val examDisplay =
                    if (model.task.isExam) {
                        JxfwSync.splitExamDisplay(model.task.title, stringResource(R.string.kind_exam))
                    } else {
                        null
                    }
                if (examDisplay != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            examDisplay.title,
                            style = typography.bodyLarge,
                            fontWeight = titleWeight,
                            color = titleColor,
                            textDecoration = if (isDone) TextDecoration.LineThrough else null,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Tag(
                            examDisplay.badgeFull,
                            scheme.tertiaryContainer.copy(alpha = if (isDone) doneAlpha else 1f),
                            scheme.onTertiaryContainer.copy(alpha = if (isDone) doneAlpha else 1f),
                        )
                    }
                } else {
                    Text(
                        model.task.title,
                        style = typography.bodyLarge,
                        fontWeight = titleWeight,
                        color = titleColor,
                        textDecoration = if (isDone) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val dueText = model.dueText
            val meta = model.metaText
            val hasSubtitle = model.subtitleText.isNotEmpty()
            if (hasSubtitle) {
                if (model.isOverdue && !isDone && dueText != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        if (station != null) {
                            Text(
                                parcelPlaceAnnotatedString(place = station, done = isDone, suffix = " · "),
                                style = bodySmall,
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        Text(
                            dueText,
                            style = bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.removed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (meta.isNotEmpty()) {
                            Text(
                                " · $meta",
                                style = bodySmall,
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else if (station != null) {
                    val rest = listOfNotNull(dueText, meta.takeIf { it.isNotEmpty() }).joinToString(" · ")
                    Text(
                        parcelPlaceAnnotatedString(
                            place = station,
                            done = isDone,
                            alpha = if (isDone) doneAlpha else 1f,
                            suffix = rest.takeIf { it.isNotEmpty() }?.let { " · $it" },
                        ),
                        style = bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                } else {
                    Text(
                        model.subtitleText,
                        style = bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        val showFlag = code == null || (model.task.source != Source.PARCEL && model.task.priority > 0) || model.task.priority >= 3
        if (showFlag) {
            colors.priorityColor(model.task.priority)?.let { prio ->
                val flagTint = if (isDone) prio.copy(alpha = 0.45f) else prio
                Icon(Icons.Rounded.Flag, null, Modifier.padding(end = if (code != null && !selectMode) 2.dp else 8.dp).size(14.dp), tint = flagTint)
            }
        }
        if (code != null && !selectMode) {
            ParcelCodeCopyButton(code)
        }
        if (code == null && !selectMode && !isDone && onStartFocus != null) {
            IconButton(
                onClick = { onStartFocus(model.task) },
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.focus_start),
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if ((model.hasSubtasks || expanded) && onToggleExpand != null) {
            val chevronRotation by animateFloatAsState(
                targetValue = if (expanded) 0f else -90f,
                animationSpec = MintTheme.spec(),
                label = "subtask-chevron-rot",
            )
            IconButton(onClick = { onToggleExpand(model.task.id) }, Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.ExpandMore,
                    stringResource(R.string.todo_toggle_subtasks),
                    Modifier.graphicsLayer { rotationZ = chevronRotation },
                    tint = subColor,
                )
            }
        }
    }
}

/** 兼容调用方（如 CourseEditScreen）的原签名重载。 */
@Composable
fun TodoLine(
    task: Task,
    snap: Snapshot,
    now: LocalDateTime,
    modifier: Modifier = Modifier,
    index: TodoIndex? = null,
    selectMode: Boolean = false,
    selected: Boolean = false,
    expanded: Boolean? = null,
    onToggleExpand: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val actualIndex = index ?: remember(snap, now) { todoIndexOf(snap, now) }
    val isExpanded = expanded == true
    val model =
        remember(task, actualIndex.due[task.id], actualIndex.progress[task.id], actualIndex.listById[task.listId]) {
            buildTodoRowModel(
                task = task,
                snap = snap,
                now = now,
                index = actualIndex,
                expanded = false,
                selected = false,
                context = ctx,
            )
        }
    TodoLine(
        model = model,
        modifier = modifier,
        selectMode = selectMode,
        selected = selected,
        expanded = isExpanded,
        onToggle = { t, d -> toggle(actions, snap, t, d, now, resources.getString(R.string.done_toast, t.title)) },
        onClick = { if (onClick != null) onClick() else nav.openTask(task.id) },
        onLongClick = onLongClick?.let { l -> { l() } },
        onToggleExpand = onToggleExpand?.let { e -> { e() } },
        onStartFocus = { nav.push(Route.FocusTimer(it.id)) },
    )
}

/** 优化的待办行组件：接收稳定行模型，手势与勾选回调解耦。 */
@Composable
internal fun TodoRow(
    model: TodoRowModel,
    swipeEnabled: Boolean,
    selectMode: Boolean,
    swapSwipe: Boolean = false,
    expanded: Boolean = model.expanded,
    selected: Boolean = model.selected,
    onToggle: (Task, Boolean) -> Unit,
    onClick: (Task) -> Unit,
    onLongClick: ((Task) -> Unit)? = null,
    onSwipeLeft: (Task) -> Unit,
    onToggleExpand: ((String) -> Unit)? = null,
    onAddSubtask: ((Task) -> Unit)? = null,
    onStartFocus: ((Task) -> Unit)? = null,
    modifier: Modifier = Modifier,
    shape: Shape = RowSwipeShape,
    containerColor: Color = Color.Unspecified,
) {
    val colors = MintTheme.colors
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val modelNow by rememberUpdatedState(model)
    val onToggleNow by rememberUpdatedState(onToggle)
    val onSwipeLeftNow by rememberUpdatedState(onSwipeLeft)
    val state = rememberSwipeToDismissBoxState()
    val direction = state.dismissDirection
    val swiping = direction != SwipeToDismissBoxValue.Settled
    val swipeSurface = if (containerColor != Color.Unspecified) containerColor else MaterialTheme.colorScheme.background
    SwipeToDismissBox(
        state = state,
        modifier = if (swiping) modifier.clip(shape) else modifier,
        enableDismissFromStartToEnd = swipeEnabled,
        enableDismissFromEndToStart = swipeEnabled,
        onDismiss = { v ->
            val currentTask = modelNow.task
            when (v) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (swapSwipe) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onSwipeLeftNow(currentTask)
                    } else {
                        onToggleNow(currentTask, !currentTask.done)
                    }
                }

                SwipeToDismissBoxValue.EndToStart -> {
                    if (swapSwipe) {
                        onToggleNow(currentTask, !currentTask.done)
                    } else {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onSwipeLeftNow(currentTask)
                    }
                }

                SwipeToDismissBoxValue.Settled -> {}
            }
            scope.launch { state.reset() }
        },
        backgroundContent = {
            if (swiping) {
                val right = direction == SwipeToDismissBoxValue.StartToEnd
                val doneSide = right != swapSwipe
                val bg = if (doneSide) colors.added else MaterialTheme.colorScheme.tertiary
                val icon = if (doneSide) Icons.Rounded.Check else Icons.Rounded.Event
                val label =
                    stringResource(
                        when {
                            doneSide && model.task.done -> R.string.a11y_mark_undone
                            doneSide -> R.string.todo_complete
                            else -> R.string.todo_reschedule
                        },
                    )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(bg.copy(alpha = 0.18f))
                        .padding(horizontal = 20.dp),
                    contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (right) {
                            Icon(icon, null, tint = bg, modifier = Modifier.size(20.dp))
                            Text(label, style = MaterialTheme.typography.labelLarge, color = bg)
                        } else {
                            Text(label, style = MaterialTheme.typography.labelLarge, color = bg)
                            Icon(icon, null, tint = bg, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        },
    ) {
        TodoLine(
            model = model,
            modifier = if (swiping) Modifier.background(swipeSurface, shape) else Modifier,
            selectMode = selectMode,
            selected = selected,
            expanded = expanded,
            onToggle = onToggle,
            onClick = onClick,
            onLongClick = onLongClick,
            onToggleExpand = onToggleExpand,
            onAddSubtask = onAddSubtask,
            onStartFocus = onStartFocus,
        )
    }
}

/** 兼容旧版 TodoRow 签名的重载。 */
@Composable
internal fun TodoRow(
    task: Task,
    snap: Snapshot,
    now: LocalDateTime,
    swipeEnabled: Boolean,
    selectMode: Boolean,
    selected: Boolean,
    swapSwipe: Boolean = false,
    expanded: Boolean?,
    onToggleExpand: (() -> Unit)?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onSwipeLeft: () -> Unit,
    index: TodoIndex? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val actualIndex = index ?: remember(snap, now) { todoIndexOf(snap, now) }
    val isExpanded = expanded == true
    val model =
        remember(task, actualIndex.due[task.id], actualIndex.progress[task.id], actualIndex.listById[task.listId]) {
            buildTodoRowModel(
                task = task,
                snap = snap,
                now = now,
                index = actualIndex,
                expanded = false,
                selected = false,
                context = ctx,
            )
        }
    TodoRow(
        model = model,
        swipeEnabled = swipeEnabled,
        selectMode = selectMode,
        selected = selected,
        expanded = isExpanded,
        swapSwipe = swapSwipe,
        onToggle = { t, d -> toggle(actions, snap, t, d, now, resources.getString(R.string.done_toast, t.title)) },
        onClick = { onClick() },
        onLongClick = onLongClick?.let { l -> { l() } },
        onSwipeLeft = { onSwipeLeft() },
        onToggleExpand = onToggleExpand?.let { e -> { e() } },
        modifier = modifier,
    )
}

/** 展开后缩进显示的子任务行：移除冗余 animateFloatAsState 与行级图层。 */
@Composable
internal fun SubRow(
    sub: Task,
    snap: Snapshot,
    nowState: State<LocalDateTime>,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scheme = MaterialTheme.colorScheme
    val doneAlpha = 0.45f
    val titleColor =
        if (sub.done) {
            scheme.onSurfaceVariant.copy(alpha = doneAlpha)
        } else {
            scheme.onSurface
        }
    val inGroup = LocalInExpressiveGroup.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = if (inGroup) 34.dp else 40.dp, end = if (inGroup) 6.dp else 0.dp)
            .clip(MaterialTheme.shapes.medium)
            .mintClickable(pressedScale = 0.98f) { nav.openTask(sub.id) }
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MintCheck(sub.done, { d -> toggle(actions, snap, sub, d, nowState.value, resources.getString(R.string.done_toast, sub.title)) })
        Text(
            sub.title,
            Modifier.weight(1f).padding(start = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = titleColor,
            textDecoration = if (sub.done) TextDecoration.LineThrough else null,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 行内「＋子任务」输入。 */
@Composable
internal fun InlineSubAdd(
    parent: Task,
    snap: Snapshot,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    onAutoFocusHandled: () -> Unit = {},
) {
    val resources = LocalResources.current
    val actions = LocalActions.current
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focusRequester.requestFocus()
            onAutoFocusHandled()
        }
    }

    fun add() {
        val title = text.trim()
        if (title.isEmpty()) return
        val order = (TaskLogic.subtasks(snap.tasks, parent.id).maxOfOrNull { it.sortOrder } ?: 0) + 1
        val sub = Task(Ids.next(), title, listId = parent.listId, parentId = parent.id, sortOrder = order)
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.commit(Edits.save(snap, sub, resources.getString(R.string.add_task_desc, title), System.currentTimeMillis()))
        text = ""
    }
    val inGroup = LocalInExpressiveGroup.current
    // 和子任务行同一列：卡片缩进 40 + 内边距 8 + 勾选框 48 = 96dp 的文字列
    TonalField(
        label = "",
        value = text,
        onChange = { text = it },
        modifier = modifier.fillMaxWidth().padding(start = if (inGroup) 88.dp else 96.dp, end = if (inGroup) 6.dp else 0.dp),
        placeholder = stringResource(R.string.add_subtask),
        singleLine = true,
        imeAction = ImeAction.Done,
        onImeAction = { add() },
        containerColor = Color.Transparent,
        textStyle = MaterialTheme.typography.bodyMedium,
        focusRequester = focusRequester,
        trailingContent = {
            IconButton(
                onClick = { add() },
                enabled = text.isNotBlank(),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Add, stringResource(R.string.add))
            }
        },
    )
}

/** 分区标题：点击折叠；右侧「＋」把新增默认落到该分区；[action] 是分区级动作（如逾期整理）。 */
@Composable
internal fun SectionHeader(
    bucket: Bucket,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val smallShape = MaterialTheme.shapes.small
    val globalWallpaper = LocalGlobalWallpaperActive.current
    val dark = colors.dark
    val onSurfaceVariant = scheme.onSurfaceVariant
    val isOverdue = bucket == Bucket.OVERDUE
    val textShadow =
        if (globalWallpaper) {
            Shadow(
                color = (if (dark) scheme.scrim else scheme.surface).copy(alpha = if (dark) 0.72f else 0.80f),
                offset = Offset(0f, 1f),
                blurRadius = 8f,
            )
        } else {
            null
        }
    // 逾期桶整组用警示色；已完成弱化；其余正常标题色
    val titleColor =
        when (bucket) {
            Bucket.OVERDUE -> colors.removed
            Bucket.DONE -> if (globalWallpaper && dark) scheme.onSurface.copy(alpha = 0.88f) else onSurfaceVariant
            else -> scheme.onSurface
        }
    val pillFg =
        if (isOverdue) {
            colors.removed
        } else if (globalWallpaper) {
            scheme.onSurface
        } else {
            onSurfaceVariant
        }
    val pillBg =
        if (isOverdue) {
            colors.removed.copy(alpha = if (globalWallpaper) 0.24f else 0.14f)
        } else if (globalWallpaper) {
            scheme.surfaceContainerHigh.copy(alpha = 0.78f)
        } else {
            scheme.surfaceContainerHigh
        }
    val expansion = stringResource(if (collapsed) R.string.state_collapsed else R.string.state_expanded)
    val chevronRotation by animateFloatAsState(
        targetValue = if (collapsed) -90f else 0f,
        animationSpec = MintTheme.spec(),
        label = "section-chevron-rot",
    )
    Row(
        modifier
            .fillMaxWidth()
            .clip(smallShape)
            .semantics { stateDescription = expansion }
            .mintClickable(role = Role.Button, pressedScale = 0.98f, onClick = onToggle)
            .heightIn(min = 48.dp)
            .padding(start = 4.dp, end = if (onAdd != null || action != null) 0.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.ExpandMore,
            null,
            Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
            tint = titleColor,
        )
        Text(
            stringResource(bucketRes(bucket)),
            Modifier.padding(start = 6.dp),
            style = typography.titleSmall.copy(shadow = textShadow),
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            count.toString(),
            Modifier
                .padding(start = 8.dp)
                .clip(CircleShape)
                .background(pillBg)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            style = typography.labelSmall.copy(fontFeatureSettings = "tnum", shadow = textShadow),
            fontWeight = FontWeight.Medium,
            color = pillFg,
        )
        Spacer(Modifier.weight(1f))
        if (action != null) {
            action()
        }
        if (onAdd != null) {
            IconButton(onClick = onAdd, Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Add, stringResource(R.string.todo_add_here), tint = onSurfaceVariant)
            }
        }
    }
}
