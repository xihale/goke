package app.goke.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import app.goke.focus.FocusAmbientConfig
import app.goke.focus.FocusAmbientPlaybackState
import app.goke.focus.FocusAmbientSound
import app.goke.focus.FocusTickCadence
import app.goke.focus.FocusTimerManager
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DurationPickerDlg
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.Tag
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.History
import app.goke.ui.icons.Remove
import app.goke.ui.icons.Tune
import app.goke.ui.icons.VolumeOff
import app.goke.ui.icons.VolumeUp
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

private val WORK_PRESETS = listOf(15, 25, 45, 60)
private val BREAK_PRESETS = listOf(5, 10, 15)
private val LONG_BREAK_PRESETS = listOf(15, 20, 30)
private const val CUSTOM_DURATION_SENTINEL = -1

private enum class CustomDurationTarget {
    WORK,
    BREAK,
    LONG_BREAK,
}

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
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val ambientConfig = settings.focusAmbientConfig
    val ambientPlaybackState by app.focusAmbientAudio.playbackState.collectAsStateWithLifecycle()
    val ambientPreviewActive by app.focusAmbientAudio.isPreviewActive.collectAsStateWithLifecycle()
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
    var soundPickerOpen by remember { mutableStateOf(false) }
    var cycleSettingsOpen by remember { mutableStateOf(false) }
    var customDurationTarget by remember { mutableStateOf<CustomDurationTarget?>(null) }

    val live = remember(snap) { snap.live() }
    val active = timerState.active
    val effectiveTaskId =
        pickedTaskId
            ?: taskId?.takeIf { it.isNotBlank() }
            ?: active?.taskId?.takeIf { it.isNotBlank() }
            ?: timerState.completedBanner?.taskId?.takeIf { it.isNotBlank() }
    val task = remember(live.tasks, effectiveTaskId) { effectiveTaskId?.let { id -> live.tasks.firstOrNull { it.id == id } } }
    val course = remember(live.courses, task?.courseId) { task?.courseId?.let { cid -> live.courses.firstOrNull { it.id == cid } } }
    val focusedMinutesMap = remember(live.focusSessions) { FocusAnalytics.focusedMinutesByTask(live) }
    val taskFocusedMinutes = task?.let { focusedMinutesMap[it.id] ?: 0 } ?: 0
    val quickSessionTitle = stringResource(R.string.focus_quick_session_title)
    val targetTaskId = task?.id ?: ""
    val targetTaskTitle = task?.title ?: quickSessionTitle

    var selectedMode by rememberSaveable { mutableStateOf(FocusMode.POMODORO) }
    val workMinutes = settings.focusWorkMinutes
    val breakMinutes = settings.focusBreakMinutes
    val longBreakMinutes = settings.focusLongBreakMinutes
    val longBreakInterval = settings.focusLongBreakInterval
    val autoStartBreak = settings.focusAutoStartBreak
    val autoStartNextWork = settings.focusAutoStartNextWork
    var pendingSwitchTaskId by remember { mutableStateOf<String?>(null) }
    var confirmCancelOpen by remember { mutableStateOf(false) }

    fun handleStopAndSave() {
        scope.launch {
            val stoppingPhase =
                app.focusTimer.state.value.active
                    ?.phase
            val saved = app.focusTimer.stopAndSave()
            if (stoppingPhase != FocusPhase.WORK) return@launch
            val msg =
                if (saved != null) {
                    res.getString(R.string.focus_saved_toast, saved.focusedMinutes)
                } else {
                    res.getString(R.string.focus_short_discarded)
                }
            actions.toast(msg)
        }
    }

    val isSameTaskActive = active != null && active.taskId == targetTaskId
    val isOtherTaskActive = active != null && active.taskId != targetTaskId

    LaunchedEffect(active?.mode) {
        if (isSameTaskActive) {
            selectedMode = active.mode
        }
    }

    LaunchedEffect(active?.phase) {
        if (active == null || active.phase.isBreak) {
            confirmCancelOpen = false
        }
    }

    val displayMode = if (isSameTaskActive) active.mode else selectedMode

    MintScreen(
        title = stringResource(R.string.focus_title),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { soundPickerOpen = true },
                modifier = Modifier.testTag("focus_sound_picker_btn"),
            ) {
                val (icon, targetTint, cdRes) =
                    when (ambientPlaybackState) {
                        FocusAmbientPlaybackState.PLAYING -> {
                            Triple(
                                Icons.Rounded.VolumeUp,
                                MaterialTheme.colorScheme.primary,
                                R.string.focus_sound_button_cd_playing,
                            )
                        }

                        FocusAmbientPlaybackState.INTERRUPTED -> {
                            Triple(
                                Icons.Rounded.VolumeOff,
                                MaterialTheme.colorScheme.error,
                                R.string.focus_sound_button_cd_interrupted,
                            )
                        }

                        FocusAmbientPlaybackState.TRANSIENT_PAUSED -> {
                            Triple(
                                Icons.Rounded.VolumeOff,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                R.string.focus_sound_button_cd_paused,
                            )
                        }

                        FocusAmbientPlaybackState.MUTED_ON_BREAK -> {
                            Triple(
                                Icons.Rounded.VolumeOff,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                R.string.focus_sound_button_cd_muted_break,
                            )
                        }

                        FocusAmbientPlaybackState.IDLE_DEFERRED -> {
                            Triple(
                                Icons.Rounded.VolumeUp,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                R.string.focus_sound_button_cd_standby,
                            )
                        }

                        FocusAmbientPlaybackState.OFF -> {
                            Triple(
                                Icons.Rounded.VolumeOff,
                                MaterialTheme.colorScheme.onSurfaceVariant,
                                R.string.focus_sound_button_cd,
                            )
                        }
                    }
                val iconTint by animateColorAsState(
                    targetValue = targetTint,
                    animationSpec = MintTheme.fastEffects(),
                    label = "focus-sound-icon-tint",
                )
                val iconFadeSpec = MintTheme.fastEffects<Float>()
                AnimatedContent(
                    targetState = icon,
                    transitionSpec = {
                        (fadeIn(iconFadeSpec) togetherWith fadeOut(iconFadeSpec)).using(null)
                    },
                    label = "focus-sound-icon",
                ) { currentIcon ->
                    Icon(
                        imageVector = currentIcon,
                        contentDescription = stringResource(cdRes),
                        tint = iconTint,
                    )
                }
            }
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
            // Linked task or quick-focus header
            MintCard(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val headerEnterFade = MintTheme.effects<Float>()
                val headerExitFade = MintTheme.fastEffects<Float>()
                val headerSizeSpec = MintTheme.layoutSettle<IntSize>()
                AnimatedContent(
                    targetState = task,
                    contentKey = { it?.id },
                    transitionSpec = {
                        (fadeIn(headerEnterFade) togetherWith fadeOut(headerExitFade)).using(
                            SizeTransform(clip = false) { _, _ -> headerSizeSpec },
                        )
                    },
                    label = "focus-header-card",
                ) { currentTask ->
                    if (currentTask == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text =
                                        if (isSameTaskActive) {
                                            timerState.taskTitle.ifBlank { quickSessionTitle }
                                        } else {
                                            quickSessionTitle
                                        },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.focus_quick_session_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = { taskPickerOpen = true },
                                modifier = Modifier.testTag("focus_timer_pick_task_btn"),
                            ) {
                                Text(
                                    text = stringResource(R.string.focus_pick_task),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        val currentCourse =
                            currentTask.courseId?.let { cid -> live.courses.firstOrNull { it.id == cid } }
                        val currentFocusedMinutes = focusedMinutesMap[currentTask.id] ?: 0
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = currentTask.title,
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
                                if (currentCourse != null) {
                                    Tag(
                                        text = currentCourse.name,
                                        bg = scheme.secondaryContainer,
                                        fg = scheme.onSecondaryContainer,
                                    )
                                }
                                val summaryText =
                                    currentTask.estimateMinutes?.takeIf { it > 0 }?.let { est ->
                                        stringResource(R.string.focus_task_vs_estimate, currentFocusedMinutes, est)
                                    } ?: stringResource(R.string.focus_task_summary, currentFocusedMinutes)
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
                }
            }

            // Completed banner (offers break + mark task done when linked)
            val matchingBanner = timerState.completedBanner?.takeIf { it.taskId == targetTaskId }
            var lastBanner by remember(targetTaskId) { mutableStateOf(matchingBanner) }
            if (matchingBanner != null) lastBanner = matchingBanner
            AnimatedVisibility(
                visible = matchingBanner != null,
                enter = expandVertically(MintTheme.expressivePop()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.effects()),
                label = "focus-completed-banner",
            ) {
                val banner = matchingBanner ?: lastBanner ?: return@AnimatedVisibility
                ExpressiveHeroCard(
                    containerColor = scheme.primaryContainer,
                    contentPadding = PaddingValues(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text =
                                stringResource(
                                    when {
                                        banner.fromBreak && banner.fromLongBreak -> R.string.focus_long_break_completed_title
                                        banner.fromBreak -> R.string.focus_break_completed_title
                                        else -> R.string.focus_completed_title
                                    },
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
                                    Text(
                                        stringResource(
                                            if (banner.nextPhase == FocusPhase.LONG_BREAK) {
                                                R.string.focus_start_long_break
                                            } else {
                                                R.string.focus_start_break
                                            },
                                            banner.nextBreakMinutes,
                                        ),
                                    )
                                }
                                if (task != null && !task.done) {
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
                            } else {
                                FilledTonalButton(
                                    onClick = { app.focusTimer.startNextWorkFromBanner() },
                                    modifier = Modifier.testTag("focus_banner_start_next_work"),
                                ) {
                                    Text(stringResource(R.string.focus_start_next_work, banner.workMinutes))
                                }
                            }
                            TextButton(onClick = { app.focusTimer.dismissBanner() }) {
                                Text(stringResource(R.string.close))
                            }
                        }
                    }
                }
            }

            // Mode switcher (disabled while this session's timer is running)
            SegmentedPill(
                options =
                    listOf(
                        FocusMode.POMODORO to stringResource(R.string.focus_mode_pomodoro),
                        FocusMode.STOPWATCH to stringResource(R.string.focus_mode_stopwatch),
                    ),
                selected = displayMode,
                onSelect = { selectedMode = it },
                enabled = !isSameTaskActive,
            )

            // Circular timer readout
            FocusTimerClockReadout(
                active = active,
                isSameTaskActive = isSameTaskActive,
                displayMode = displayMode,
                workMinutes = workMinutes,
                focusTimer = app.focusTimer,
            )

            // Duration configuration for Pomodoro when idle
            AnimatedVisibility(
                visible = !isSameTaskActive && displayMode == FocusMode.POMODORO,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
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
                    val workCustomLabel =
                        if (workMinutes !in WORK_PRESETS) {
                            stringResource(R.string.focus_minutes_short, workMinutes)
                        } else {
                            stringResource(R.string.focus_custom_duration)
                        }
                    SegmentedPill(
                        options =
                            WORK_PRESETS.map { it to stringResource(R.string.focus_minutes_short, it) } +
                                (CUSTOM_DURATION_SENTINEL to workCustomLabel),
                        selected = if (workMinutes in WORK_PRESETS) workMinutes else CUSTOM_DURATION_SENTINEL,
                        onSelect = { picked ->
                            if (picked == CUSTOM_DURATION_SENTINEL) {
                                customDurationTarget = CustomDurationTarget.WORK
                            } else {
                                app.settings.update { it.copy(focusWorkMinutes = picked) }
                            }
                        },
                        allowReselect = true,
                        optionTestTag = { if (it == CUSTOM_DURATION_SENTINEL) "focus_work_custom_btn" else null },
                    )
                    Text(
                        text = stringResource(R.string.focus_break_minutes),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    val breakCustomLabel =
                        if (breakMinutes !in BREAK_PRESETS) {
                            stringResource(R.string.focus_minutes_short, breakMinutes)
                        } else {
                            stringResource(R.string.focus_custom_duration)
                        }
                    SegmentedPill(
                        options =
                            BREAK_PRESETS.map { it to stringResource(R.string.focus_minutes_short, it) } +
                                (CUSTOM_DURATION_SENTINEL to breakCustomLabel),
                        selected = if (breakMinutes in BREAK_PRESETS) breakMinutes else CUSTOM_DURATION_SENTINEL,
                        onSelect = { picked ->
                            if (picked == CUSTOM_DURATION_SENTINEL) {
                                customDurationTarget = CustomDurationTarget.BREAK
                            } else {
                                app.settings.update { it.copy(focusBreakMinutes = picked) }
                            }
                        },
                        allowReselect = true,
                        optionTestTag = { if (it == CUSTOM_DURATION_SENTINEL) "focus_break_custom_btn" else null },
                    )
                    val autoModeSummary =
                        stringResource(
                            when {
                                autoStartBreak && autoStartNextWork -> R.string.focus_cycle_summary_auto_both
                                autoStartBreak -> R.string.focus_cycle_summary_auto_break
                                autoStartNextWork -> R.string.focus_cycle_summary_auto_work
                                else -> R.string.focus_cycle_summary_manual
                            },
                        )
                    MintCard(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                    cycleSettingsOpen = true
                                }.testTag("focus_cycle_summary_card"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.focus_cycle_summary, longBreakInterval, longBreakMinutes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = autoModeSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.focus_cycle_settings_cd),
                                tint = scheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Action controls
            var lastRunning by remember(targetTaskId) { mutableStateOf(active?.isRunning ?: true) }
            if (isSameTaskActive) lastRunning = active.isRunning
            var lastIsBreak by remember(targetTaskId) { mutableStateOf(active?.phase?.isBreak ?: false) }
            if (isSameTaskActive) lastIsBreak = active.phase.isBreak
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
                                pendingSwitchTaskId = targetTaskId
                            } else {
                                app.focusTimer.start(
                                    taskId = targetTaskId,
                                    taskTitle = targetTaskTitle,
                                    courseId = task?.courseId,
                                    courseName = course?.name,
                                    mode = selectedMode,
                                    workMinutes = workMinutes,
                                    breakMinutes = breakMinutes,
                                    longBreakMinutes = longBreakMinutes,
                                    longBreakInterval = longBreakInterval,
                                    autoStartBreak = autoStartBreak,
                                    autoStartNextWork = autoStartNextWork,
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
                    val isBreak = active?.phase?.isBreak ?: lastIsBreak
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
                                AnimatedContent(
                                    targetState = running,
                                    transitionSpec = {
                                        (fadeIn(controlsFadeSpec) togetherWith fadeOut(controlsFadeSpec)).using(null)
                                    },
                                    contentAlignment = Alignment.Center,
                                    label = "focus-pause-resume-label",
                                ) { isRunning ->
                                    Text(stringResource(if (isRunning) R.string.focus_pause else R.string.focus_resume))
                                }
                            }
                            AnimatedContent(
                                targetState = isBreak,
                                modifier = Modifier.weight(1f),
                                transitionSpec = {
                                    (fadeIn(controlsFadeSpec) togetherWith fadeOut(controlsFadeSpec)).using(null)
                                },
                                label = "focus-primary-action-btn",
                            ) { breakPhase ->
                                if (breakPhase) {
                                    Button(
                                        onClick = { app.focusTimer.skipBreak() },
                                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("focus_skip_break_btn"),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.focus_skip_break))
                                    }
                                } else {
                                    Button(
                                        onClick = { handleStopAndSave() },
                                        modifier = Modifier.fillMaxWidth().height(50.dp),
                                    ) {
                                        Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(stringResource(R.string.focus_stop_save))
                                    }
                                }
                            }
                        }
                        AnimatedContent(
                            targetState = isBreak,
                            modifier = Modifier.fillMaxWidth(),
                            transitionSpec = {
                                (fadeIn(controlsFadeSpec) togetherWith fadeOut(controlsFadeSpec)).using(null)
                            },
                            label = "focus-secondary-action-btn",
                        ) { breakPhase ->
                            if (breakPhase) {
                                TextButton(
                                    onClick = { app.focusTimer.cancelActive() },
                                    modifier = Modifier.fillMaxWidth().testTag("focus_end_break_btn"),
                                ) {
                                    Icon(Icons.Rounded.Close, null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.focus_end_break))
                                }
                            } else {
                                TextButton(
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
    }

    // Single-active-timer confirmation dialog when switching tasks
    if (pendingSwitchTaskId != null && active != null) {
        ConfirmDialog(
            title = stringResource(R.string.focus_switch_task_title),
            text =
                stringResource(
                    R.string.focus_switch_task_body,
                    timerState.taskTitle.ifBlank { stringResource(R.string.focus_title) },
                    targetTaskTitle,
                ),
            confirm = stringResource(R.string.focus_switch_task_confirm),
            onConfirm = {
                scope.launch {
                    app.focusTimer.stopAndSave()
                    app.focusTimer.start(
                        taskId = targetTaskId,
                        taskTitle = targetTaskTitle,
                        courseId = task?.courseId,
                        courseName = course?.name,
                        mode = selectedMode,
                        workMinutes = workMinutes,
                        breakMinutes = breakMinutes,
                        longBreakMinutes = longBreakMinutes,
                        longBreakInterval = longBreakInterval,
                        autoStartBreak = autoStartBreak,
                        autoStartNextWork = autoStartNextWork,
                    )
                }
            },
            onDismiss = { pendingSwitchTaskId = null },
        )
    }

    // Cancel confirmation dialog to protect elapsed work focus time from accidental single taps
    if (confirmCancelOpen && active != null && !active.phase.isBreak) {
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

    if (soundPickerOpen) {
        FocusAmbientSoundSheet(
            config = ambientConfig,
            playbackState = ambientPlaybackState,
            isPreviewActive = ambientPreviewActive,
            onDismiss = { soundPickerOpen = false },
            onSelectSound = { sound ->
                val sameSound = sound == ambientConfig.sound
                app.settings.update { it.copy(focusAmbientSound = sound) }
                if (sameSound && sound != FocusAmbientSound.OFF) {
                    app.focusAmbientAudio.resumeFromInterruption()
                }
            },
            onVolumeChange = { volume ->
                app.focusAmbientAudio.updateConfig(ambientConfig.copy(volume = volume))
            },
            onVolumeChangeFinished = { volume ->
                app.settings.update { it.copy(focusAmbientVolume = volume) }
            },
            onMuteOnBreakChange = { muteOnBreak ->
                app.settings.update { it.copy(focusAmbientMuteOnBreak = muteOnBreak) }
            },
            onResumeFromInterruption = {
                app.focusAmbientAudio.resumeFromInterruption()
            },
            onTogglePreview = { activePreview ->
                if (activePreview) {
                    app.focusAmbientAudio.startPreview()
                } else {
                    app.focusAmbientAudio.stopPreview()
                }
            },
        )
    }

    if (cycleSettingsOpen) {
        FocusCycleSettingsSheet(
            longBreakMinutes = longBreakMinutes,
            longBreakInterval = longBreakInterval,
            autoStartBreak = autoStartBreak,
            autoStartNextWork = autoStartNextWork,
            onDismiss = { cycleSettingsOpen = false },
            onSelectLongBreakMinutes = { minutes ->
                app.settings.update { it.copy(focusLongBreakMinutes = minutes) }
            },
            onOpenCustomLongBreak = {
                customDurationTarget = CustomDurationTarget.LONG_BREAK
            },
            onLongBreakIntervalChange = { interval ->
                app.settings.update { it.copy(focusLongBreakInterval = interval) }
            },
            onAutoStartBreakChange = { enabled ->
                app.settings.update { it.copy(focusAutoStartBreak = enabled) }
            },
            onAutoStartNextWorkChange = { enabled ->
                app.settings.update { it.copy(focusAutoStartNextWork = enabled) }
            },
        )
    }

    customDurationTarget?.let { target ->
        val spec =
            when (target) {
                CustomDurationTarget.WORK -> {
                    DurationPickerSpec(
                        titleRes = R.string.focus_custom_work_title,
                        initialMinutes = workMinutes,
                        minMinutes = FocusTimerState.MIN_WORK_MINUTES,
                        maxMinutes = FocusTimerState.MAX_WORK_MINUTES,
                    )
                }

                CustomDurationTarget.BREAK -> {
                    DurationPickerSpec(
                        titleRes = R.string.focus_custom_break_title,
                        initialMinutes = breakMinutes,
                        minMinutes = FocusTimerState.MIN_BREAK_MINUTES,
                        maxMinutes = FocusTimerState.MAX_BREAK_MINUTES,
                    )
                }

                CustomDurationTarget.LONG_BREAK -> {
                    DurationPickerSpec(
                        titleRes = R.string.focus_custom_long_break_title,
                        initialMinutes = longBreakMinutes,
                        minMinutes = FocusTimerState.MIN_BREAK_MINUTES,
                        maxMinutes = FocusTimerState.MAX_BREAK_MINUTES,
                    )
                }
            }
        DurationPickerDlg(
            title = stringResource(spec.titleRes),
            initialMinutes = spec.initialMinutes,
            range = spec.minMinutes..spec.maxMinutes,
            onDismiss = { customDurationTarget = null },
            onConfirm = { minutes ->
                app.settings.update { st ->
                    when (target) {
                        CustomDurationTarget.WORK -> st.copy(focusWorkMinutes = minutes)
                        CustomDurationTarget.BREAK -> st.copy(focusBreakMinutes = minutes)
                        CustomDurationTarget.LONG_BREAK -> st.copy(focusLongBreakMinutes = minutes)
                    }
                }
                customDurationTarget = null
            },
            inputTestTag = "focus_custom_minutes_input",
            confirmTestTag = "focus_custom_minutes_confirm",
        )
    }
}

@Composable
private fun FocusTimerClockReadout(
    active: FocusTimerState?,
    isSameTaskActive: Boolean,
    displayMode: FocusMode,
    workMinutes: Int,
    focusTimer: FocusTimerManager,
) {
    LocalRecompositionCounter.current?.invoke("FocusTimerClockReadout")
    DisposableEffect(focusTimer) {
        val unregister = focusTimer.registerUiConsumer(FocusTickCadence.SECOND)
        onDispose { unregister() }
    }
    val scheme = MaterialTheme.colorScheme
    val nowMsState = focusTimer.nowMs.collectAsStateWithLifecycle()
    val trackColor = scheme.surfaceContainerHighest
    val ringColor by animateColorAsState(
        targetValue =
            if (isSameTaskActive && active?.phase?.isBreak == true) {
                scheme.tertiary
            } else {
                scheme.primary
            },
        animationSpec = MintTheme.effects(),
        label = "focus-ring-color",
    )
    val phaseLabel =
        when {
            isSameTaskActive && active?.phase == FocusPhase.LONG_BREAK -> stringResource(R.string.focus_phase_long_break)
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
        FocusTimerProgressRing(
            active = active,
            isSameTaskActive = isSameTaskActive,
            trackColor = trackColor,
            ringColor = ringColor,
            nowMsProvider = { nowMsState.value },
        )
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
            val showCycleProgress = isSameTaskActive && active != null && active.mode == FocusMode.POMODORO
            val cycleProgressText =
                if (showCycleProgress) {
                    stringResource(
                        R.string.focus_cycle_progress,
                        active.currentCycleStep,
                        active.normalizedLongBreakInterval,
                    )
                } else {
                    null
                }
            var lastCycleProgressText by remember { mutableStateOf(cycleProgressText.orEmpty()) }
            if (cycleProgressText != null) lastCycleProgressText = cycleProgressText
            AnimatedVisibility(
                visible = showCycleProgress,
                enter = fadeIn(MintTheme.fastEffects()) + expandVertically(MintTheme.spec()),
                exit = fadeOut(MintTheme.fastEffects()) + shrinkVertically(MintTheme.tuckExit()),
                label = "focus-cycle-progress",
            ) {
                Text(
                    text = cycleProgressText ?: lastCycleProgressText,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).testTag("focus_cycle_progress"),
                )
            }
        }
    }
}

@Composable
private fun FocusTimerProgressRing(
    active: FocusTimerState?,
    isSameTaskActive: Boolean,
    trackColor: Color,
    ringColor: Color,
    nowMsProvider: () -> Long,
) {
    LocalRecompositionCounter.current?.invoke("FocusTimerProgressRing")
    Canvas(Modifier.fillMaxSize().padding(10.dp)) {
        val progress =
            if (isSameTaskActive && active != null) {
                active.progress(nowMsProvider()).coerceIn(0f, 1f)
            } else {
                0f
            }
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
            sweepAngle = 360f * progress,
            useCenter = false,
            style = stroke,
        )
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
    ConfirmDialog(
        title = stringResource(R.string.focus_cancel_confirm_title),
        text = stringResource(R.string.focus_cancel_confirm_body, elapsedLabel),
        confirm = stringResource(R.string.focus_stop_save),
        onConfirm = onSave,
        onDismiss = onDismiss,
        dismiss = stringResource(R.string.focus_keep_focusing),
        neutral = stringResource(R.string.focus_discard_session),
        onNeutral = onDiscard,
        neutralDanger = true,
        confirmTag = "focus_cancel_dialog_save",
        dismissTag = "focus_cancel_dialog_keep",
        neutralTag = "focus_cancel_dialog_discard",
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
                EmptyState(
                    title = stringResource(R.string.focus_picker_no_tasks),
                    icon = Icons.Rounded.Checklist,
                    actionLabel = stringResource(R.string.focus_picker_create_task),
                    onAction = onCreateTask,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(openTasks, key = { _, it -> it.id }) { index, item ->
                        val course = item.courseId?.let { coursesById[it] }
                        ExpressiveGroupItem(
                            index = index,
                            count = openTasks.size,
                            color = scheme.surfaceContainerHigh,
                            modifier =
                                Modifier
                                    .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelectTask(item) }
                                    .testTag("focus_picker_task_${item.id}"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FocusAmbientSoundSheet(
    config: FocusAmbientConfig,
    playbackState: FocusAmbientPlaybackState,
    isPreviewActive: Boolean,
    onDismiss: () -> Unit,
    onSelectSound: (FocusAmbientSound) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeChangeFinished: (Float) -> Unit,
    onMuteOnBreakChange: (Boolean) -> Unit,
    onResumeFromInterruption: () -> Unit,
    onTogglePreview: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val options = FocusAmbientSound.entries
    val volumeState = remember { SliderState(value = config.volume, trackRange = 0f..1f) }
    var pendingVolume by remember { mutableStateOf<Float?>(null) }
    val volumePercent = (volumeState.value * 100f).roundToInt().coerceIn(0, 100)
    LaunchedEffect(config.volume) {
        volumeState.value = config.volume
        pendingVolume = null
    }

    val currentOnVolumeChangeFinished by rememberUpdatedState(onVolumeChangeFinished)
    val currentOnTogglePreview by rememberUpdatedState(onTogglePreview)
    DisposableEffect(Unit) {
        onDispose {
            pendingVolume?.let { uncommitted ->
                pendingVolume = null
                currentOnVolumeChangeFinished(uncommitted)
            }
            currentOnTogglePreview(false)
        }
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_sound_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )

            val bannerKind = resolveAmbientBannerKind(config.sound, playbackState, isPreviewActive)
            val lastBannerKindState = remember { mutableStateOf(bannerKind) }
            SideEffect { if (bannerKind != null) lastBannerKindState.value = bannerKind }
            val shownBannerKind = bannerKind ?: lastBannerKindState.value
            AnimatedVisibility(
                visible = bannerKind != null,
                enter = expandVertically(MintTheme.expressivePop()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                label = "focus-ambient-status-banner",
            ) {
                if (shownBannerKind != null) {
                    FocusAmbientStatusBanner(
                        kind = shownBannerKind,
                        onResumeFromInterruption = onResumeFromInterruption,
                        onTogglePreview = onTogglePreview,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                options.forEachIndexed { index, sound ->
                    val selected = config.sound == sound
                    val rowColor by animateColorAsState(
                        targetValue = if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh,
                        animationSpec = MintTheme.fastEffects(),
                        label = "focus-sound-row-bg-${sound.name}",
                    )
                    val titleColor by animateColorAsState(
                        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                        animationSpec = MintTheme.fastEffects(),
                        label = "focus-sound-row-title-${sound.name}",
                    )
                    val descColor by animateColorAsState(
                        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        animationSpec = MintTheme.fastEffects(),
                        label = "focus-sound-row-desc-${sound.name}",
                    )
                    ExpressiveGroupItem(
                        index = index,
                        count = options.size,
                        color = rowColor,
                        modifier =
                            Modifier
                                .mintClickable(pressedScale = 0.98f, role = Role.RadioButton) {
                                    onSelectSound(sound)
                                }.testTag("focus_sound_option_${sound.name}"),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(soundLabelRes(sound)),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(soundDescRes(sound)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = descColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AnimatedVisibility(
                                visible = selected,
                                enter = fadeIn(MintTheme.fastEffects()) + scaleIn(initialScale = 0.6f, animationSpec = MintTheme.expressivePop()),
                                exit = fadeOut(MintTheme.fastEffects()) + scaleOut(targetScale = 0.6f, animationSpec = MintTheme.tuckExit()),
                                label = "focus-sound-row-check-${sound.name}",
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = scheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.focus_sound_volume),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.focus_sound_volume_percent, volumePercent),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Slider(
                    state = volumeState,
                    onValueChange = {
                        volumeState.value = it
                        pendingVolume = it
                        onVolumeChange(it)
                    },
                    onValueChangeFinished = {
                        val committed = volumeState.value
                        pendingVolume = null
                        onVolumeChangeFinished(committed)
                    },
                    enabled = config.sound != FocusAmbientSound.OFF,
                    modifier = Modifier.fillMaxWidth().testTag("focus_sound_volume_slider"),
                )
            }

            SwitchRow(
                title = stringResource(R.string.focus_sound_mute_on_break),
                subtitle = stringResource(R.string.focus_sound_mute_on_break_desc),
                checked = config.muteOnBreak,
                enabled = config.sound != FocusAmbientSound.OFF,
                onChange = onMuteOnBreakChange,
            )
        }
    }
}

private enum class AmbientBannerKind {
    INTERRUPTED,
    TRANSIENT_PAUSED,
    MUTED_ON_BREAK,
    PREVIEWING,
    IDLE_DEFERRED,
}

private fun resolveAmbientBannerKind(
    sound: FocusAmbientSound,
    playbackState: FocusAmbientPlaybackState,
    isPreviewActive: Boolean,
): AmbientBannerKind? {
    if (sound == FocusAmbientSound.OFF) return null
    return when {
        playbackState == FocusAmbientPlaybackState.INTERRUPTED -> AmbientBannerKind.INTERRUPTED
        playbackState == FocusAmbientPlaybackState.TRANSIENT_PAUSED -> AmbientBannerKind.TRANSIENT_PAUSED
        playbackState == FocusAmbientPlaybackState.MUTED_ON_BREAK -> AmbientBannerKind.MUTED_ON_BREAK
        isPreviewActive -> AmbientBannerKind.PREVIEWING
        playbackState == FocusAmbientPlaybackState.IDLE_DEFERRED -> AmbientBannerKind.IDLE_DEFERRED
        else -> null
    }
}

@Composable
private fun FocusAmbientStatusBanner(
    kind: AmbientBannerKind,
    onResumeFromInterruption: () -> Unit,
    onTogglePreview: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val targetContainerColor =
        when (kind) {
            AmbientBannerKind.INTERRUPTED -> scheme.errorContainer
            AmbientBannerKind.TRANSIENT_PAUSED -> scheme.surfaceContainerHigh
            AmbientBannerKind.MUTED_ON_BREAK -> scheme.tertiaryContainer
            AmbientBannerKind.PREVIEWING -> scheme.primaryContainer
            AmbientBannerKind.IDLE_DEFERRED -> scheme.surfaceContainerHigh
        }
    val targetContentColor =
        when (kind) {
            AmbientBannerKind.INTERRUPTED -> scheme.onErrorContainer
            AmbientBannerKind.TRANSIENT_PAUSED -> scheme.onSurfaceVariant
            AmbientBannerKind.MUTED_ON_BREAK -> scheme.onTertiaryContainer
            AmbientBannerKind.PREVIEWING -> scheme.onPrimaryContainer
            AmbientBannerKind.IDLE_DEFERRED -> scheme.onSurfaceVariant
        }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = MintTheme.effects(),
        label = "focus-ambient-banner-container",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = MintTheme.effects(),
        label = "focus-ambient-banner-content",
    )
    val fadeSpec = MintTheme.fastEffects<Float>()
    val sizeSpec = MintTheme.layoutSettle<IntSize>()

    ExpressiveHeroCard(
        containerColor = containerColor,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.fillMaxWidth().testTag("focus_sound_status_banner"),
    ) {
        AnimatedContent(
            targetState = kind,
            transitionSpec = {
                (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(
                    SizeTransform(clip = false) { _, _ -> sizeSpec },
                )
            },
            label = "focus-ambient-banner-body",
        ) { currentKind ->
            val messageRes =
                when (currentKind) {
                    AmbientBannerKind.INTERRUPTED -> R.string.focus_sound_status_interrupted
                    AmbientBannerKind.TRANSIENT_PAUSED -> R.string.focus_sound_status_transient_paused
                    AmbientBannerKind.MUTED_ON_BREAK -> R.string.focus_sound_status_muted_on_break
                    AmbientBannerKind.PREVIEWING -> R.string.focus_sound_status_previewing
                    AmbientBannerKind.IDLE_DEFERRED -> R.string.focus_sound_status_idle
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(messageRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    modifier = Modifier.weight(1f),
                )
                when (currentKind) {
                    AmbientBannerKind.INTERRUPTED -> {
                        Button(
                            onClick = onResumeFromInterruption,
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = scheme.error,
                                    contentColor = scheme.onError,
                                ),
                            modifier = Modifier.testTag("focus_sound_resume_btn"),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_sound_resume),
                                maxLines = 1,
                            )
                        }
                    }

                    AmbientBannerKind.PREVIEWING -> {
                        Button(
                            onClick = { onTogglePreview(false) },
                            modifier = Modifier.testTag("focus_sound_preview_btn"),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_sound_preview_stop),
                                maxLines = 1,
                            )
                        }
                    }

                    AmbientBannerKind.IDLE_DEFERRED -> {
                        FilledTonalButton(
                            onClick = { onTogglePreview(true) },
                            modifier = Modifier.testTag("focus_sound_preview_btn"),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_sound_preview_start),
                                maxLines = 1,
                            )
                        }
                    }

                    AmbientBannerKind.TRANSIENT_PAUSED,
                    AmbientBannerKind.MUTED_ON_BREAK,
                    -> {}
                }
            }
        }
    }
}

private fun soundLabelRes(sound: FocusAmbientSound): Int =
    when (sound) {
        FocusAmbientSound.OFF -> R.string.focus_sound_off
        FocusAmbientSound.WHITE_NOISE -> R.string.focus_sound_white_noise
        FocusAmbientSound.PINK_NOISE -> R.string.focus_sound_pink_noise
        FocusAmbientSound.BROWN_NOISE -> R.string.focus_sound_brown_noise
        FocusAmbientSound.SOFT_RAIN -> R.string.focus_sound_soft_rain
        FocusAmbientSound.WIND -> R.string.focus_sound_wind
    }

private fun soundDescRes(sound: FocusAmbientSound): Int =
    when (sound) {
        FocusAmbientSound.OFF -> R.string.focus_sound_off_desc
        FocusAmbientSound.WHITE_NOISE -> R.string.focus_sound_white_noise_desc
        FocusAmbientSound.PINK_NOISE -> R.string.focus_sound_pink_noise_desc
        FocusAmbientSound.BROWN_NOISE -> R.string.focus_sound_brown_noise_desc
        FocusAmbientSound.SOFT_RAIN -> R.string.focus_sound_soft_rain_desc
        FocusAmbientSound.WIND -> R.string.focus_sound_wind_desc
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

private data class DurationPickerSpec(
    val titleRes: Int,
    val initialMinutes: Int,
    val minMinutes: Int,
    val maxMinutes: Int,
)

@Composable
internal fun FocusCycleSettingsSheet(
    longBreakMinutes: Int,
    longBreakInterval: Int,
    autoStartBreak: Boolean,
    autoStartNextWork: Boolean,
    onDismiss: () -> Unit,
    onSelectLongBreakMinutes: (Int) -> Unit,
    onOpenCustomLongBreak: () -> Unit,
    onLongBreakIntervalChange: (Int) -> Unit,
    onAutoStartBreakChange: (Boolean) -> Unit,
    onAutoStartNextWorkChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("focus_cycle_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.focus_cycle_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.focus_long_break_minutes),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                val longBreakCustomLabel =
                    if (longBreakMinutes !in LONG_BREAK_PRESETS) {
                        stringResource(R.string.focus_minutes_short, longBreakMinutes)
                    } else {
                        stringResource(R.string.focus_custom_duration)
                    }
                SegmentedPill(
                    options =
                        LONG_BREAK_PRESETS.map { it to stringResource(R.string.focus_minutes_short, it) } +
                            (CUSTOM_DURATION_SENTINEL to longBreakCustomLabel),
                    selected = if (longBreakMinutes in LONG_BREAK_PRESETS) longBreakMinutes else CUSTOM_DURATION_SENTINEL,
                    onSelect = { picked ->
                        if (picked == CUSTOM_DURATION_SENTINEL) {
                            onOpenCustomLongBreak()
                        } else {
                            onSelectLongBreakMinutes(picked)
                        }
                    },
                    allowReselect = true,
                    optionTestTag = { if (it == CUSTOM_DURATION_SENTINEL) "focus_long_break_custom_btn" else null },
                )
            }

            ExpressiveGroup {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_long_break_interval),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = scheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.focus_long_break_interval_desc, longBreakInterval),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    onLongBreakIntervalChange(
                                        (longBreakInterval - 1).coerceAtLeast(FocusTimerState.MIN_LONG_BREAK_INTERVAL),
                                    )
                                },
                                enabled = longBreakInterval > FocusTimerState.MIN_LONG_BREAK_INTERVAL,
                                modifier = Modifier.testTag("focus_interval_dec"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = stringResource(R.string.focus_interval_decrease_cd),
                                )
                            }
                            Text(
                                text = stringResource(R.string.focus_long_break_interval_value, longBreakInterval),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface,
                                modifier = Modifier.testTag("focus_interval_value"),
                            )
                            FilledTonalIconButton(
                                onClick = {
                                    onLongBreakIntervalChange(
                                        (longBreakInterval + 1).coerceAtMost(FocusTimerState.MAX_LONG_BREAK_INTERVAL),
                                    )
                                },
                                enabled = longBreakInterval < FocusTimerState.MAX_LONG_BREAK_INTERVAL,
                                modifier = Modifier.testTag("focus_interval_inc"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.focus_interval_increase_cd),
                                )
                            }
                        }
                    }
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.focus_auto_start_break),
                        subtitle = stringResource(R.string.focus_auto_start_break_desc),
                        checked = autoStartBreak,
                        onChange = onAutoStartBreakChange,
                    )
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.focus_auto_start_next_work),
                        subtitle = stringResource(R.string.focus_auto_start_next_work_desc),
                        checked = autoStartNextWork,
                        onChange = onAutoStartNextWorkChange,
                    )
                }
            }
        }
    }
}
