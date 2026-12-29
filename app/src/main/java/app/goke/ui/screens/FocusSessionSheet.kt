package app.goke.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.focus.FocusAnalytics
import app.goke.core.focus.FocusSessionBuildResult
import app.goke.core.focus.FocusSessionValidationError
import app.goke.core.model.Course
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.core.model.Snapshot
import app.goke.core.model.Task
import app.goke.ui.components.DatePickerDlg
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.FocusSessionFormSnapshot
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.Tag
import app.goke.ui.components.TimePickerDlg
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.components.isFocusSessionDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Checklist
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val SHEET_DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val SHEET_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val DURATION_PRESETS = listOf(15, 25, 45, 60)
private const val DEFAULT_MANUAL_MINUTES = 25

@Composable
internal fun FocusSessionEditorSheet(
    live: Snapshot,
    initialSession: FocusSession?,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onSave: (FocusSession, Boolean) -> Unit,
    onCreateTask: () -> Unit,
) {
    val isEdit = initialSession != null
    val scheme = MaterialTheme.colorScheme
    val tasksById = remember(live.tasks) { live.tasks.associateBy { it.id } }
    val coursesById = remember(live.courses) { live.courses.associateBy { it.id } }

    val sortedTasks =
        remember(live.tasks) {
            live.tasks.sortedWith(
                compareBy<Task>({ it.done }, { it.parentId != null }, { it.due == null }, { it.due }, { -it.priority }, { -it.updatedAt }),
            )
        }
    val sortedCourses =
        remember(live.courses) {
            live.courses
                .distinctBy { it.id }
                .sortedBy { it.name }
        }

    val defaultStartDateTime =
        remember(initialSession, zone) {
            if (initialSession != null) {
                Instant.ofEpochMilli(initialSession.startedAt).atZone(zone).toLocalDateTime()
            } else {
                LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).minusMinutes(DEFAULT_MANUAL_MINUTES.toLong())
            }
        }

    val initialSnapshot =
        remember(initialSession, defaultStartDateTime) {
            val initTaskId = (initialSession?.taskId ?: sortedTasks.firstOrNull { !it.done }?.id ?: sortedTasks.firstOrNull()?.id)?.trim()
            val initCourseId =
                if (initialSession != null) {
                    initialSession.courseId ?: tasksById[initialSession.taskId]?.courseId
                } else {
                    initTaskId?.let { tasksById[it]?.courseId }
                }
            FocusSessionFormSnapshot(
                taskId = initTaskId,
                courseId = initCourseId,
                mode = initialSession?.mode ?: FocusMode.POMODORO,
                date = defaultStartDateTime.toLocalDate(),
                startTime = defaultStartDateTime.toLocalTime(),
                durationText = (initialSession?.focusedMinutes ?: DEFAULT_MANUAL_MINUTES).toString(),
                note = initialSession?.note.orEmpty(),
            )
        }

    var selectedTaskId by remember(initialSession) { mutableStateOf(initialSnapshot.taskId ?: "") }
    var selectedCourseId by remember(initialSession) { mutableStateOf(initialSnapshot.courseId) }
    var courseManuallyOverridden by remember(initialSession) { mutableStateOf(initialSession != null) }
    var timeManuallyEdited by remember(initialSession) { mutableStateOf(initialSession != null) }
    var mode by remember(initialSession) { mutableStateOf(initialSnapshot.mode) }
    var date by remember(initialSession) { mutableStateOf(initialSnapshot.date) }
    var startTime by remember(initialSession) { mutableStateOf(initialSnapshot.startTime) }
    var durationText by remember(initialSession) { mutableStateOf(initialSnapshot.durationText) }

    fun syncAutoStartTime(minutes: Int?) {
        if (!isEdit && !timeManuallyEdited && minutes != null && minutes in FocusAnalytics.MIN_MANUAL_MINUTES..FocusAnalytics.MAX_MANUAL_MINUTES) {
            val autoStart = LocalDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).minusMinutes(minutes.toLong())
            date = autoStart.toLocalDate()
            startTime = autoStart.toLocalTime()
        }
    }
    var noteText by remember(initialSession) { mutableStateOf(initialSnapshot.note) }
    var errorResId by remember(initialSession) { mutableStateOf<Int?>(null) }

    var taskPickerOpen by remember { mutableStateOf(false) }
    var coursePickerOpen by remember { mutableStateOf(false) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var timePickerOpen by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember(initialSession) { mutableStateOf(false) }

    val isDirty =
        isFocusSessionDraftDirty(
            current =
                FocusSessionFormSnapshot(
                    taskId = selectedTaskId,
                    courseId = selectedCourseId,
                    mode = mode,
                    date = date,
                    startTime = startTime,
                    durationText = durationText,
                    note = noteText,
                ),
            baseline = initialSnapshot,
            compareStartDateTime = isEdit || timeManuallyEdited,
        )
    val requestDismiss = {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    val selectedTask = selectedTaskId.takeIf { it.isNotBlank() }?.let { tasksById[it] }
    val taskLabel =
        when {
            selectedTask != null -> selectedTask.title
            selectedTaskId.isBlank() -> stringResource(R.string.focus_quick_session_title)
            else -> stringResource(R.string.focus_stats_deleted_task)
        }
    val courseLabel =
        selectedCourseId?.let { coursesById[it]?.name } ?: stringResource(R.string.focus_session_course_none)
    val parsedMinutes = durationText.trim().toIntOrNull()
    val endTimePreview =
        remember(date, startTime, parsedMinutes) {
            parsedMinutes?.takeIf { it in FocusAnalytics.MIN_MANUAL_MINUTES..FocusAnalytics.MAX_MANUAL_MINUTES }?.let { mins ->
                val endDt = LocalDateTime.of(date, startTime).plusMinutes(mins.toLong())
                startTime.format(SHEET_TIME_FMT) to endDt.toLocalTime().format(SHEET_TIME_FMT)
            }
        }

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .testTag("focus_session_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(if (isEdit) R.string.focus_edit_session_title else R.string.focus_add_session_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ExpressiveGroupItem(
                    index = 0,
                    count = 4,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.testTag("focus_sheet_task_row"),
                ) {
                    ValueRow(
                        label = stringResource(R.string.focus_session_field_task),
                        value = taskLabel,
                        onClick = { taskPickerOpen = true },
                    )
                }
                ExpressiveGroupItem(
                    index = 1,
                    count = 4,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.testTag("focus_sheet_course_row"),
                ) {
                    ValueRow(
                        label = stringResource(R.string.focus_session_field_course),
                        value = courseLabel,
                        onClick = { coursePickerOpen = true },
                        valueColor = if (selectedCourseId == null) scheme.onSurfaceVariant else scheme.onSurface,
                    )
                }
                ExpressiveGroupItem(
                    index = 2,
                    count = 4,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.testTag("focus_sheet_date_row"),
                ) {
                    ValueRow(
                        label = stringResource(R.string.focus_session_field_date),
                        value = date.format(SHEET_DATE_FMT),
                        onClick = { datePickerOpen = true },
                    )
                }
                ExpressiveGroupItem(
                    index = 3,
                    count = 4,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.testTag("focus_sheet_time_row"),
                ) {
                    ValueRow(
                        label = stringResource(R.string.focus_session_field_start_time),
                        value = startTime.format(SHEET_TIME_FMT),
                        onClick = { timePickerOpen = true },
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.focus_session_field_mode),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp),
                )
                SegmentedPill(
                    options =
                        listOf(
                            FocusMode.POMODORO to stringResource(R.string.focus_mode_pomodoro),
                            FocusMode.STOPWATCH to stringResource(R.string.focus_mode_stopwatch),
                        ),
                    selected = mode,
                    onSelect = { mode = it },
                    modifier = Modifier.fillMaxWidth().testTag("focus_sheet_mode_pill"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TonalField(
                    label = stringResource(R.string.focus_session_field_duration),
                    value = durationText,
                    onChange = { input ->
                        val filtered = input.filter { it.isDigit() }.take(3)
                        durationText = filtered
                        syncAutoStartTime(filtered.toIntOrNull())
                        errorResId = null
                    },
                    number = true,
                    placeholder = stringResource(R.string.focus_session_duration_placeholder),
                    isError = errorResId == R.string.focus_session_err_duration,
                    supporting =
                        endTimePreview?.let { (startStr, endStr) ->
                            stringResource(R.string.focus_session_time_span, startStr, endStr)
                        },
                    modifier = Modifier.testTag("focus_sheet_duration_input"),
                )
                SegmentedPill(
                    options = DURATION_PRESETS.map { preset -> preset to stringResource(R.string.focus_minutes_short, preset) },
                    selected = parsedMinutes ?: -1,
                    onSelect = { preset ->
                        durationText = preset.toString()
                        syncAutoStartTime(preset)
                        errorResId = null
                    },
                    modifier = Modifier.fillMaxWidth().testTag("focus_sheet_duration_presets"),
                )
            }

            TonalField(
                label = stringResource(R.string.focus_session_field_note),
                value = noteText,
                onChange = {
                    noteText = it
                    errorResId = null
                },
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                placeholder = stringResource(R.string.focus_session_note_placeholder),
                modifier = Modifier.testTag("focus_sheet_note_input"),
            )

            errorResId?.let { resId ->
                Text(
                    text = stringResource(resId),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error,
                    modifier = Modifier.padding(horizontal = 2.dp).testTag("focus_sheet_error"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = requestDismiss,
                    modifier = Modifier.testTag("focus_sheet_cancel_btn"),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    onClick = {
                        val minutes = durationText.trim().toIntOrNull() ?: -1
                        val nowMs = System.currentTimeMillis()
                        when (
                            val result =
                                FocusAnalytics.buildManualSession(
                                    taskId = selectedTaskId,
                                    courseId = selectedCourseId,
                                    mode = mode,
                                    date = date,
                                    startTime = startTime,
                                    focusedMinutes = minutes,
                                    note = noteText,
                                    nowMs = nowMs,
                                    zone = zone,
                                    existing = initialSession,
                                )
                        ) {
                            is FocusSessionBuildResult.Valid -> {
                                onSave(result.session, isEdit)
                            }

                            is FocusSessionBuildResult.Invalid -> {
                                errorResId =
                                    when (result.error) {
                                        FocusSessionValidationError.MISSING_TASK -> R.string.focus_session_err_task
                                        FocusSessionValidationError.INVALID_DURATION -> R.string.focus_session_err_duration
                                        FocusSessionValidationError.FUTURE_TIMESTAMP -> R.string.focus_session_err_future
                                    }
                            }
                        }
                    },
                    modifier = Modifier.testTag("focus_sheet_save_btn"),
                ) {
                    Text(stringResource(R.string.focus_session_save))
                }
            }
        }
    }

    if (taskPickerOpen) {
        FocusSessionTaskPickerDialog(
            tasks = sortedTasks,
            coursesById = coursesById,
            selectedTaskId = selectedTaskId,
            onDismiss = { taskPickerOpen = false },
            onSelect = { picked ->
                selectedTaskId = picked?.id.orEmpty()
                if (!courseManuallyOverridden) {
                    selectedCourseId = picked?.courseId
                }
                errorResId = null
                taskPickerOpen = false
            },
            onCreateTask = {
                taskPickerOpen = false
                onCreateTask()
            },
        )
    }

    if (coursePickerOpen) {
        FocusSessionCoursePickerDialog(
            courses = sortedCourses,
            selectedCourseId = selectedCourseId,
            onDismiss = { coursePickerOpen = false },
            onSelect = { pickedId ->
                selectedCourseId = pickedId
                courseManuallyOverridden = true
                coursePickerOpen = false
            },
        )
    }

    if (datePickerOpen) {
        DatePickerDlg(
            initial = date,
            onDismiss = { datePickerOpen = false },
            onPick = { picked: LocalDate ->
                date = picked
                timeManuallyEdited = true
                errorResId = null
            },
        )
    }

    if (timePickerOpen) {
        TimePickerDlg(
            initial = startTime,
            onDismiss = { timePickerOpen = false },
            onPick = { picked: LocalTime ->
                startTime = picked
                timeManuallyEdited = true
                errorResId = null
            },
        )
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = {
                showDiscardConfirm = false
                onDismiss()
            },
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

@Composable
private fun FocusSessionTaskPickerDialog(
    tasks: List<Task>,
    coursesById: Map<String, Course>,
    selectedTaskId: String,
    onDismiss: () -> Unit,
    onSelect: (Task?) -> Unit,
    onCreateTask: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val totalCount = tasks.size + 1
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.focus_session_pick_task_dialog),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "quick_focus") {
                        val isQuickSelected = selectedTaskId.isBlank()
                        ExpressiveGroupItem(
                            index = 0,
                            count = totalCount,
                            color = scheme.surfaceContainerLowest,
                            modifier =
                                Modifier
                                    .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelect(null) }
                                    .testTag("focus_sheet_task_option_quick"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.focus_quick_session_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isQuickSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(tasks, key = { _, it -> it.id }) { index, task ->
                        val course = task.courseId?.let { coursesById[it] }
                        val isSelected = task.id == selectedTaskId
                        ExpressiveGroupItem(
                            index = index + 1,
                            count = totalCount,
                            color = scheme.surfaceContainerLowest,
                            modifier =
                                Modifier
                                    .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelect(task) }
                                    .testTag("focus_sheet_task_option_${task.id}"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (course != null) {
                                            Tag(
                                                text = course.name,
                                                bg = scheme.secondaryContainer,
                                                fg = scheme.onSecondaryContainer,
                                            )
                                        }
                                        if (task.done) {
                                            Tag(
                                                text = stringResource(R.string.focus_session_task_done_tag),
                                                bg = scheme.surfaceContainerHighest,
                                                fg = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                if (tasks.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.focus_picker_no_tasks),
                        icon = Icons.Rounded.Checklist,
                        actionLabel = stringResource(R.string.focus_picker_create_task),
                        onAction = onCreateTask,
                        actionModifier = Modifier.testTag("focus_sheet_task_create_btn"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun FocusSessionCoursePickerDialog(
    courses: List<Course>,
    selectedCourseId: String?,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val totalCount = courses.size + 1
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.focus_session_pick_course_dialog),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "none") {
                    ExpressiveGroupItem(
                        index = 0,
                        count = totalCount,
                        color = scheme.surfaceContainerLowest,
                        modifier =
                            Modifier
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelect(null) }
                                .testTag("focus_sheet_course_option_none"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_session_course_none),
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (selectedCourseId == null) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.primary)
                            }
                        }
                    }
                }
                itemsIndexed(courses, key = { _, it -> it.id }) { idx, course ->
                    val isSelected = course.id == selectedCourseId
                    ExpressiveGroupItem(
                        index = idx + 1,
                        count = totalCount,
                        color = scheme.surfaceContainerLowest,
                        modifier =
                            Modifier
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) { onSelect(course.id) }
                                .testTag("focus_sheet_course_option_${course.id}"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = course.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
