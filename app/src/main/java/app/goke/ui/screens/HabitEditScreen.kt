package app.goke.ui.screens

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitScheduleType
import app.goke.core.util.Ids
import app.goke.ui.LocalActions
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.HabitEditFormSnapshot
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintEditorScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.isHabitEditDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.liveSnapshot
import app.goke.ui.theme.MintTheme
import java.time.LocalDate
import java.time.LocalTime

/** 新建或编辑习惯页：配置名称、打卡模式、定量目标/步长、计划频率、多时间提醒、归档与删除。 */
@Composable
fun HabitEditScreen(
    id: String?,
    onBack: () -> Unit,
    onDeleted: () -> Unit = onBack,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val existing = remember(snap.habits, id) { id?.let { target -> snap.habits.firstOrNull { it.id == target } } }

    val initialSnapshot =
        remember(existing?.id) {
            HabitEditFormSnapshot(
                name = existing?.name.orEmpty(),
                note = existing?.note.orEmpty(),
                colorIndex = existing?.colorIndex ?: 0,
                mode = existing?.checkInMode ?: HabitCheckInMode.COMPLETE_ALL,
                targetText = (existing?.targetAmount ?: 20).toString(),
                incrementText = (existing?.incrementAmount ?: 5).toString(),
                unit = existing?.unit.orEmpty(),
                scheduleType = existing?.scheduleType ?: HabitScheduleType.DAILY,
                weekdays = existing?.weekdays ?: setOf(1, 2, 3, 4, 5, 6, 7),
                weeklyTargetDays = existing?.weeklyTargetDays ?: 5,
                reminderTimes = existing?.effectiveReminderTimes ?: emptyList(),
                archived = existing?.archived ?: false,
            )
        }

    var name by remember(existing?.id) { mutableStateOf(initialSnapshot.name) }
    var note by remember(existing?.id) { mutableStateOf(initialSnapshot.note) }
    var colorIndex by remember(existing?.id) { mutableIntStateOf(initialSnapshot.colorIndex) }
    var mode by remember(existing?.id) { mutableStateOf(initialSnapshot.mode) }
    var targetText by remember(existing?.id) { mutableStateOf(initialSnapshot.targetText) }
    var incrementText by remember(existing?.id) { mutableStateOf(initialSnapshot.incrementText) }
    var unit by remember(existing?.id) { mutableStateOf(initialSnapshot.unit) }
    var scheduleType by remember(existing?.id) { mutableStateOf(initialSnapshot.scheduleType) }
    var weekdays by remember(existing?.id) { mutableStateOf(initialSnapshot.weekdays) }
    var weeklyTargetDays by remember(existing?.id) { mutableIntStateOf(initialSnapshot.weeklyTargetDays) }
    var reminderTimes by remember(existing?.id) { mutableStateOf(initialSnapshot.reminderTimes) }
    var archived by remember(existing?.id) { mutableStateOf(initialSnapshot.archived) }
    var committed by remember(existing?.id) { mutableStateOf(false) }

    val canSave = name.trim().isNotEmpty()
    val dirty =
        isHabitEditDraftDirty(
            current =
                HabitEditFormSnapshot(
                    name = name,
                    note = note,
                    colorIndex = colorIndex,
                    mode = mode,
                    targetText = targetText,
                    incrementText = incrementText,
                    unit = unit,
                    scheduleType = scheduleType,
                    weekdays = weekdays,
                    weeklyTargetDays = weeklyTargetDays,
                    reminderTimes = reminderTimes,
                    archived = archived,
                ),
            baseline = initialSnapshot,
        )
    val mintColors = MintTheme.colors

    fun saveHabit() {
        if (committed) return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        committed = true
        val now = System.currentTimeMillis()
        val resolvedTarget =
            if (mode == HabitCheckInMode.COMPLETE_ALL) 1 else (targetText.toIntOrNull() ?: 1).coerceAtLeast(1)
        val resolvedIncrement =
            if (mode == HabitCheckInMode.AUTO_INCREMENT) (incrementText.toIntOrNull() ?: 1).coerceAtLeast(1) else 1
        val resolvedWeekdays = weekdays.ifEmpty { setOf(1, 2, 3, 4, 5, 6, 7) }
        val habit =
            (existing ?: Habit(id = Ids.next(), name = trimmedName, startDate = LocalDate.now())).copy(
                name = trimmedName,
                note = note.trim(),
                colorIndex = colorIndex,
                checkInMode = mode,
                targetAmount = resolvedTarget,
                incrementAmount = resolvedIncrement,
                unit = unit.trim(),
                scheduleType = scheduleType,
                weekdays = resolvedWeekdays,
                weeklyTargetDays = weeklyTargetDays.coerceIn(1, 7),
                reminderTimes = reminderTimes.distinct().sorted(),
                archived = archived,
                updatedAt = now,
            )
        val desc =
            if (existing == null) {
                resources.getString(R.string.habit_created_desc, trimmedName)
            } else {
                resources.getString(R.string.habit_updated_desc, trimmedName)
            }
        actions.commit(Edits.save(snap, habit, desc, now))
        onBack()
    }

    MintEditorScreen(
        title = stringResource(if (existing == null) R.string.habit_create_title else R.string.habit_edit_title),
        dirty = dirty,
        committed = committed,
        confirmEnabled = !committed && canSave,
        confirmLabel = stringResource(R.string.save),
        onConfirm = ::saveHabit,
        onBack = onBack,
        onDiscard = {
            if (!committed) {
                committed = true
                onBack()
            }
        },
        deleteTitle = existing?.let { stringResource(R.string.habit_delete_confirm_title) },
        deleteText = existing?.let { stringResource(R.string.habit_delete_confirm_message, it.name) }.orEmpty(),
        deleteConfirmLabel = stringResource(R.string.habit_delete_action),
        onDelete =
            existing?.let { target ->
                {
                    if (!committed) {
                        committed = true
                        actions.commit(
                            Edits.delete(
                                s = snap,
                                r = target,
                                description = resources.getString(R.string.habit_deleted_desc, target.name),
                                now = System.currentTimeMillis(),
                            ),
                        )
                        onDeleted()
                    }
                }
            },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "basic") {
                MintCard(contentPadding = PaddingValues(16.dp)) {
                    TonalField(
                        label = stringResource(R.string.habit_field_name),
                        value = name,
                        onChange = { name = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    TonalField(
                        label = stringResource(R.string.habit_field_note),
                        value = note,
                        onChange = { note = it },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.habit_field_color),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        for (idx in 0 until 8) {
                            val selected = idx == colorIndex
                            val ringColor by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                animationSpec = MintTheme.effects(),
                                label = "habit-color-ring",
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .mintClickable(onClick = { colorIndex = idx }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(mintColors.fg(idx))
                                            .border(2.dp, ringColor, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = selected,
                                        enter = fadeIn(MintTheme.effects()) + scaleIn(MintTheme.expressivePop(), initialScale = 0.7f),
                                        exit = fadeOut(MintTheme.fastEffects()) + scaleOut(MintTheme.tuckExit(), targetScale = 0.7f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "mode") {
                MintCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = stringResource(R.string.habit_field_mode),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    val modeOptions =
                        listOf(
                            HabitCheckInMode.COMPLETE_ALL to stringResource(R.string.habit_mode_complete_all),
                            HabitCheckInMode.AUTO_INCREMENT to stringResource(R.string.habit_mode_auto_increment),
                            HabitCheckInMode.MANUAL to stringResource(R.string.habit_mode_manual),
                        )
                    SegmentedPill(
                        options = modeOptions,
                        selected = mode,
                        onSelect = { mode = it },
                    )
                    AnimatedVisibility(
                        visible = mode != HabitCheckInMode.COMPLETE_ALL,
                        enter = fadeIn(MintTheme.effects()) + expandVertically(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkVertically(MintTheme.tuckExit()),
                    ) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TonalField(
                                    label = stringResource(R.string.habit_field_target),
                                    value = targetText,
                                    onChange = { targetText = it.filter(Char::isDigit) },
                                    number = true,
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                TonalField(
                                    label = stringResource(R.string.habit_field_unit),
                                    value = unit,
                                    onChange = { unit = it },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = mode == HabitCheckInMode.AUTO_INCREMENT,
                        enter = fadeIn(MintTheme.effects()) + expandVertically(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkVertically(MintTheme.tuckExit()),
                    ) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            TonalField(
                                label = stringResource(R.string.habit_field_increment),
                                value = incrementText,
                                onChange = { incrementText = it.filter(Char::isDigit) },
                                number = true,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item(key = "schedule") {
                MintCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = stringResource(R.string.habit_field_schedule),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    val scheduleOptions =
                        listOf(
                            HabitScheduleType.DAILY to stringResource(R.string.habit_schedule_daily),
                            HabitScheduleType.WEEKDAYS to stringResource(R.string.habit_schedule_weekdays),
                            HabitScheduleType.WEEKLY_COUNT to stringResource(R.string.habit_schedule_weekly_count),
                        )
                    SegmentedPill(
                        options = scheduleOptions,
                        selected = scheduleType,
                        onSelect = { scheduleType = it },
                    )
                    MintContentSwap(
                        targetState = scheduleType,
                        animateSize = true,
                        label = "habit-schedule-options",
                    ) { currentSchedule ->
                        when (currentSchedule) {
                            HabitScheduleType.DAILY -> {
                                Unit
                            }

                            HabitScheduleType.WEEKDAYS -> {
                                Column {
                                    Spacer(Modifier.height(8.dp))
                                    val scheme = MaterialTheme.colorScheme
                                    val dayLabels =
                                        listOf(
                                            1 to R.string.dow_short_1,
                                            2 to R.string.dow_short_2,
                                            3 to R.string.dow_short_3,
                                            4 to R.string.dow_short_4,
                                            5 to R.string.dow_short_5,
                                            6 to R.string.dow_short_6,
                                            7 to R.string.dow_short_7,
                                        )
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        dayLabels.forEach { (dow, resId) ->
                                            val selected = dow in weekdays
                                            val bg by animateColorAsState(
                                                targetValue = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
                                                animationSpec = MintTheme.fastEffects(),
                                                label = "habit-weekday-bg",
                                            )
                                            val fg by animateColorAsState(
                                                targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                                animationSpec = MintTheme.fastEffects(),
                                                label = "habit-weekday-fg",
                                            )
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .semantics { toggleableState = ToggleableState(selected) }
                                                        .mintClickable(
                                                            pressedScale = 0.96f,
                                                            role = Role.Checkbox,
                                                            onClick = {
                                                                weekdays =
                                                                    if (selected && weekdays.size > 1) {
                                                                        weekdays - dow
                                                                    } else {
                                                                        weekdays + dow
                                                                    }
                                                            },
                                                        ).padding(horizontal = 2.dp, vertical = 2.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .background(bg)
                                                            .padding(horizontal = 6.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = stringResource(resId),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = fg,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            HabitScheduleType.WEEKLY_COUNT -> {
                                Column {
                                    Spacer(Modifier.height(8.dp))
                                    val weeklyOptions =
                                        (1..7).map { days ->
                                            days to stringResource(R.string.habit_weekly_days_chip, days)
                                        }
                                    InlineTabStrip(
                                        options = weeklyOptions,
                                        selected = weeklyTargetDays,
                                        onSelect = { weeklyTargetDays = it },
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        itemSpacing = 12.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "reminders") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SectionLabel(
                            text = stringResource(R.string.habit_field_reminders),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                val defaultTime = reminderTimes.lastOrNull()?.plusHours(1) ?: LocalTime.of(9, 0)
                                TimePickerDialog(
                                    ctx,
                                    { _, h, m ->
                                        reminderTimes = (reminderTimes + LocalTime.of(h, m)).distinct().sorted()
                                    },
                                    defaultTime.hour,
                                    defaultTime.minute,
                                    true,
                                ).show()
                            },
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.habit_add_reminder_time))
                        }
                    }
                    MintContentSwap(
                        targetState = reminderTimes.isEmpty(),
                        animateSize = true,
                        label = "habit-reminders-content",
                    ) { isEmpty ->
                        if (isEmpty) {
                            ExpressiveGroupItem(index = 0, count = 1) {
                                Text(
                                    text = stringResource(R.string.habit_reminders_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                reminderTimes.forEachIndexed { index, t ->
                                    val label = "%02d:%02d".format(t.hour, t.minute)
                                    ExpressiveGroupItem(index = index, count = reminderTimes.size) {
                                        Row(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = { reminderTimes = reminderTimes.filterNot { it == t } },
                                                modifier = Modifier.size(48.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.delete),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
            }

            if (existing != null) {
                item(key = "archive") {
                    ExpressiveGroup {
                        item {
                            SwitchRow(
                                title = stringResource(R.string.habit_archive_toggle),
                                subtitle = stringResource(R.string.habit_archive_desc),
                                checked = archived,
                                onChange = { archived = it },
                            )
                        }
                    }
                }
            }

            item(key = "save-btn") {
                Button(
                    onClick = ::saveHabit,
                    enabled = !committed && canSave,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
}
