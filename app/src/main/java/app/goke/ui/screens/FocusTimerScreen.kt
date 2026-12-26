package app.goke.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusAnalytics
import app.goke.core.focus.FocusPhase
import app.goke.core.focus.FocusTimerState
import app.goke.core.model.FocusMode
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Route
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintScreen
import app.goke.ui.components.Tag
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.History
import app.goke.ui.icons.Schedule
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.Locale

private val WORK_PRESETS = listOf(15, 25, 45, 60)
private val BREAK_PRESETS = listOf(5, 10, 15)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusTimerScreen(
    taskId: String?,
    onBack: () -> Unit,
) {
    LocalRecompositionCounter.current?.invoke("FocusTimerScreen")
    val ctx = LocalContext.current
    val res = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val timerState by app.focusTimer.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Recompute wall-clock time immediately on resume from background or screen lock.
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    app.focusTimer.refreshNow()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pickedTaskId by rememberSaveable(taskId) { mutableStateOf<String?>(null) }
    var taskPickerOpen by remember { mutableStateOf(false) }

    val live = remember(snap) { snap.live() }
    val active = timerState.active
    val effectiveTaskId = pickedTaskId ?: taskId ?: active?.taskId ?: timerState.completedBanner?.taskId
    val task = remember(live.tasks, effectiveTaskId) { effectiveTaskId?.let { id -> live.tasks.firstOrNull { it.id == id } } }
    val course = remember(live.courses, task?.courseId) { task?.courseId?.let { cid -> live.courses.firstOrNull { it.id == cid } } }
    val focusedMinutesMap = remember(live.focusSessions) { FocusAnalytics.focusedMinutesByTask(live) }
    val taskFocusedMinutes = task?.let { focusedMinutesMap[it.id] ?: 0 } ?: 0

    var selectedMode by rememberSaveable { mutableStateOf(FocusMode.POMODORO) }
    var workMinutes by rememberSaveable { mutableIntStateOf(FocusTimerState.DEFAULT_WORK_MINUTES) }
    var breakMinutes by rememberSaveable { mutableIntStateOf(FocusTimerState.DEFAULT_BREAK_MINUTES) }
    var pendingSwitchTaskId by remember { mutableStateOf<String?>(null) }
    var confirmCancelOpen by remember { mutableStateOf(false) }

    fun handleStopAndSave() {
        scope.launch {
            val saved = app.focusTimer.stopAndSave()
            val msg =
                if (saved != null) {
                    res.getString(R.string.focus_saved_toast, saved.focusedMinutes)
                } else {
                    res.getString(R.string.focus_short_discarded)
                }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val isSameTaskActive = active != null && task != null && active.taskId == task.id
    val isOtherTaskActive = active != null && task != null && active.taskId != task.id

    LaunchedEffect(active?.mode) {
        if (isSameTaskActive && active != null) {
            selectedMode = active.mode
            workMinutes = active.workMinutes
            breakMinutes = active.breakMinutes
        }
    }

    val displayMode = if (isSameTaskActive && active != null) active.mode else selectedMode

    MintScreen(
        title = stringResource(R.string.focus_title),
        onBack = onBack,
        actions = {
            IconButton(onClick = { nav.push(Route.FocusStats) }) {
                Icon(Icons.Rounded.History, stringResource(R.string.focus_stats_title))
            }
        },
    ) {
        val scheme = MaterialTheme.colorScheme
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (task == null) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.Schedule, null, tint = scheme.primary, modifier = Modifier.size(36.dp))
                        Text(
                            text = stringResource(R.string.focus_no_task_selected),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { taskPickerOpen = true },
                            modifier = Modifier.testTag("focus_timer_pick_task_btn"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.focus_pick_task))
                        }
                    }
                }
            } else {
                // Linked task & course header
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (course != null) {
                                Tag(
                                    text = course.name,
                                    bg = scheme.secondaryContainer,
                                    fg = scheme.onSecondaryContainer,
                                )
                            }
                            val summaryText =
                                task.estimateMinutes?.takeIf { it > 0 }?.let { est ->
                                    stringResource(R.string.focus_task_vs_estimate, taskFocusedMinutes, est)
                                } ?: stringResource(R.string.focus_task_summary, taskFocusedMinutes)
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }

                // Completed banner (offers break + mark task done)
                val matchingBanner = timerState.completedBanner?.takeIf { it.taskId == task.id }
                var lastBanner by remember(task.id) { mutableStateOf(matchingBanner) }
                if (matchingBanner != null) lastBanner = matchingBanner
                AnimatedVisibility(
                    visible = matchingBanner != null,
                    enter = expandVertically(MintTheme.expressivePop()) + fadeIn(MintTheme.expressivePop()),
                    exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.tuckExit()),
                    label = "focus-completed-banner",
                ) {
                    val banner = matchingBanner ?: lastBanner ?: return@AnimatedVisibility
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = scheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text =
                                    stringResource(
                                        if (banner.fromBreak) R.string.focus_break_completed_title else R.string.focus_completed_title,
                                    ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer,
                            )
                            Text(
                                text =
                                    if (banner.fromBreak) {
                                        stringResource(R.string.focus_break_completed_body)
                                    } else {
                                        stringResource(R.string.focus_completed_body, banner.taskTitle, banner.focusedMinutes)
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onPrimaryContainer,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (!banner.fromBreak) {
                                    FilledTonalButton(
                                        onClick = { app.focusTimer.startBreakFromBanner() },
                                    ) {
                                        Text(stringResource(R.string.focus_start_break, banner.breakMinutes))
                                    }
                                    if (!task.done) {
                                        Button(
                                            onClick = {
                                                val doneMsg = res.getString(R.string.done_toast, task.title)
                                                val doneCs =
                                                    Edits.toggleTask(
                                                        snap,
                                                        task,
                                                        true,
                                                        System.currentTimeMillis(),
                                                        LocalDateTime.now(),
                                                        doneMsg,
                                                    )
                                                actions.feedback(FeedbackEvent.TASK_COMPLETE)
                                                actions.commit(doneCs, doneMsg)
                                                app.focusTimer.dismissBanner()
                                            },
                                        ) {
                                            Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                            Spacer(Modifier.size(6.dp))
                                            Text(stringResource(R.string.focus_mark_task_done))
                                        }
                                    }
                                }
                                TextButton(onClick = { app.focusTimer.dismissBanner() }) {
                                    Text(stringResource(R.string.close))
                                }
                            }
                        }
                    }
                }

                // Mode switcher (disabled while this task's timer is running)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = displayMode == FocusMode.POMODORO,
                        enabled = !isSameTaskActive,
                        onClick = { selectedMode = FocusMode.POMODORO },
                        label = { Text(stringResource(R.string.focus_mode_pomodoro)) },
                    )
                    FilterChip(
                        selected = displayMode == FocusMode.STOPWATCH,
                        enabled = !isSameTaskActive,
                        onClick = { selectedMode = FocusMode.STOPWATCH },
                        label = { Text(stringResource(R.string.focus_mode_stopwatch)) },
                    )
                }

                // Circular timer readout
                FocusTimerClockReadout(
                    active = active,
                    isSameTaskActive = isSameTaskActive,
                    displayMode = displayMode,
                    workMinutes = workMinutes,
                    nowMsFlow = app.focusTimer.nowMs,
                )

                // Duration configuration for Pomodoro when idle
                AnimatedVisibility(
                    visible = !isSameTaskActive && displayMode == FocusMode.POMODORO,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                    label = "focus-pomodoro-presets",
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.focus_work_minutes),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (preset in WORK_PRESETS) {
                                FilterChip(
                                    selected = workMinutes == preset,
                                    onClick = { workMinutes = preset },
                                    label = { Text(stringResource(R.string.focus_minutes_short, preset)) },
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.focus_break_minutes),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (preset in BREAK_PRESETS) {
                                FilterChip(
                                    selected = breakMinutes == preset,
                                    onClick = { breakMinutes = preset },
                                    label = { Text(stringResource(R.string.focus_minutes_short, preset)) },
                                )
                            }
                        }
                    }
                }

                // Action controls
                var lastRunning by remember(task.id) { mutableStateOf(active?.isRunning ?: true) }
                if (isSameTaskActive && active != null) lastRunning = active.isRunning
                val controlsFadeSpec = MintTheme.fastEffects<Float>()
                val controlsSizeSpec = MintTheme.spec<IntSize>()
                AnimatedContent(
                    targetState = isSameTaskActive,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        (fadeIn(controlsFadeSpec) togetherWith fadeOut(controlsFadeSpec)).using(
                            SizeTransform(clip = false) { _, _ -> controlsSizeSpec },
                        )
                    },
                    label = "focus-action-controls",
                ) { activeControls ->
                    if (!activeControls) {
                        Button(
                            onClick = {
                                if (isOtherTaskActive) {
                                    pendingSwitchTaskId = task.id
                                } else {
                                    app.focusTimer.start(
                                        taskId = task.id,
                                        taskTitle = task.title,
                                        courseId = task.courseId,
                                        courseName = course?.name,
                                        mode = selectedMode,
                                        workMinutes = workMinutes,
                                        breakMinutes = breakMinutes,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.focus_start))
                        }
                    } else {
                        val running = active?.isRunning ?: lastRunning
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { app.focusTimer.togglePauseResume() },
                                    modifier = Modifier.weight(1f).height(50.dp),
                                ) {
                                    Text(stringResource(if (running) R.string.focus_pause else R.string.focus_resume))
                                }
                                Button(
                                    onClick = { handleStopAndSave() },
                                    modifier = Modifier.weight(1f).height(50.dp),
                                ) {
                                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.focus_stop_save))
                                }
                            }
                            OutlinedButton(
                                onClick = { confirmCancelOpen = true },
                                modifier = Modifier.fillMaxWidth().testTag("focus_cancel_btn"),
                            ) {
                                Icon(Icons.Rounded.Close, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.focus_cancel))
                            }
                        }
                    }
                }
            }
        }
    }

    // Single-active-timer confirmation dialog when switching tasks
    if (pendingSwitchTaskId != null && task != null && active != null) {
        AlertDialog(
            onDismissRequest = { pendingSwitchTaskId = null },
            title = { Text(stringResource(R.string.focus_switch_task_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.focus_switch_task_body,
                        timerState.taskTitle.ifBlank { stringResource(R.string.focus_title) },
                        task.title,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSwitchTaskId = null
                        scope.launch {
                            app.focusTimer.stopAndSave()
                            app.focusTimer.start(
                                taskId = task.id,
                                taskTitle = task.title,
                                courseId = task.courseId,
                                courseName = course?.name,
                                mode = selectedMode,
                                workMinutes = workMinutes,
                                breakMinutes = breakMinutes,
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.focus_switch_task_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSwitchTaskId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Cancel confirmation dialog to protect elapsed focus time from accidental single taps
    if (confirmCancelOpen && active != null) {
        FocusCancelConfirmDialog(
            active = active,
            nowMsFlow = app.focusTimer.nowMs,
            onDismiss = { confirmCancelOpen = false },
            onSave = {
                confirmCancelOpen = false
                handleStopAndSave()
            },
            onDiscard = {
                confirmCancelOpen = false
                app.focusTimer.cancelActive()
            },
        )
    }

    if (taskPickerOpen) {
        FocusTaskPickerSheet(
            live = live,
            onDismiss = { taskPickerOpen = false },
            onSelectTask = { selected ->
                taskPickerOpen = false
                pickedTaskId = selected.id
            },
            onCreateTask = {
                taskPickerOpen = false
                nav.push(Route.TodoEdit())
            },
        )
    }
}

@Composable
private fun FocusTimerClockReadout(
    active: FocusTimerState?,
    isSameTaskActive: Boolean,
    displayMode: FocusMode,
    workMinutes: Int,
    nowMsFlow: StateFlow<Long>,
) {
    LocalRecompositionCounter.current?.invoke("FocusTimerClockReadout")
    val scheme = MaterialTheme.colorScheme
    val nowMsState = nowMsFlow.collectAsStateWithLifecycle()
    val trackColor = scheme.surfaceContainerHighest
    val progress =
        if (isSameTaskActive && active != null) {
            active.progress(nowMsState.value)
        } else {
            0f
        }
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = MintTheme.spec(),
        label = "focus-progress",
    )
    val ringColor by animateColorAsState(
        targetValue =
            if (isSameTaskActive && active?.phase == FocusPhase.BREAK) {
                scheme.tertiary
            } else {
                scheme.primary
            },
        animationSpec = MintTheme.effects(),
        label = "focus-ring-color",
    )
    val phaseLabel =
        when {
            isSameTaskActive && active?.phase == FocusPhase.BREAK -> stringResource(R.string.focus_phase_break)
            isSameTaskActive && active != null && !active.isRunning -> stringResource(R.string.focus_pause)
            isSameTaskActive -> stringResource(R.string.focus_phase_work)
            displayMode == FocusMode.POMODORO -> stringResource(R.string.focus_mode_pomodoro)
            else -> stringResource(R.string.focus_mode_stopwatch)
        }
    Box(
        modifier = Modifier.size(236.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val stroke = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = stroke,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FocusTimerClockText(
                active = active,
                isSameTaskActive = isSameTaskActive,
                displayMode = displayMode,
                workMinutes = workMinutes,
                nowMsProvider = { nowMsState.value },
            )
            Spacer(Modifier.height(4.dp))
            val phaseLabelFadeSpec = MintTheme.fastEffects<Float>()
            val phaseLabelSizeSpec = MintTheme.spec<IntSize>()
            AnimatedContent(
                targetState = phaseLabel,
                transitionSpec = {
                    (fadeIn(phaseLabelFadeSpec) togetherWith fadeOut(phaseLabelFadeSpec)).using(
                        SizeTransform(clip = false) { _, _ -> phaseLabelSizeSpec },
                    )
                },
                contentAlignment = Alignment.Center,
                label = "focus-phase-label",
            ) { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FocusTimerClockText(
    active: FocusTimerState?,
    isSameTaskActive: Boolean,
    displayMode: FocusMode,
    workMinutes: Int,
    nowMsProvider: () -> Long,
) {
    LocalRecompositionCounter.current?.invoke("FocusTimerClockText")
    val displayMs =
        when {
            isSameTaskActive && active != null -> {
                val nowMs = nowMsProvider()
                if (active.mode == FocusMode.POMODORO) active.remainingMs(nowMs) else active.elapsedMs(nowMs)
            }

            displayMode == FocusMode.POMODORO -> {
                workMinutes * 60_000L
            }

            else -> {
                0L
            }
        }
    Text(
        text = formatTimerClock(displayMs),
        style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun FocusCancelConfirmDialog(
    active: FocusTimerState,
    nowMsFlow: StateFlow<Long>,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    LocalRecompositionCounter.current?.invoke("FocusCancelConfirmDialog")
    val nowMs by nowMsFlow.collectAsStateWithLifecycle()
    val elapsedLabel = formatTimerClock(active.elapsedMs(nowMs))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.focus_cancel_confirm_title)) },
        text = { Text(stringResource(R.string.focus_cancel_confirm_body, elapsedLabel)) },
        confirmButton = {
            Button(
                onClick = onSave,
                modifier = Modifier.testTag("focus_cancel_dialog_save"),
            ) {
                Text(stringResource(R.string.focus_stop_save))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("focus_cancel_dialog_keep"),
                ) {
                    Text(stringResource(R.string.focus_keep_focusing))
                }
                TextButton(
                    onClick = onDiscard,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("focus_cancel_dialog_discard"),
                ) {
                    Text(stringResource(R.string.focus_discard_session))
                }
            }
        },
    )
}

@Composable
internal fun FocusTaskPickerSheet(
    live: Snapshot,
    onDismiss: () -> Unit,
    onSelectTask: (Task) -> Unit,
    onCreateTask: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val openTasks =
        remember(live.tasks) {
            live.tasks
                .filter { !it.done }
                .sortedWith(
                    compareBy<Task>({ it.parentId != null }, { it.due == null }, { it.due }, { -it.priority }, { it.updatedAt }),
                )
        }
    val coursesById = remember(live.courses) { live.courses.associateBy { it.id } }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_pick_task_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            if (openTasks.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.focus_picker_no_tasks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onCreateTask) {
                        Text(stringResource(R.string.focus_picker_create_task))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(openTasks, key = { it.id }) { item ->
                        val course = item.courseId?.let { coursesById[it] }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = scheme.surfaceContainerHigh,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.medium)
                                    .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelectTask(item) }
                                    .testTag("focus_picker_task_${item.id}"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (course != null) {
                                        Tag(
                                            text = course.name,
                                            bg = scheme.secondaryContainer,
                                            fg = scheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.focus_start),
                                    tint = scheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun formatTimerClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) + 999L) / 1_000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
