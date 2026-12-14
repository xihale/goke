package app.goke.ui.screens

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.mintClickable
import app.goke.ui.hm
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import java.time.Duration

internal enum class QuickSlotKind {
    TODO,
    SHIFT,
    COURSE,
    EXAM,
}

internal enum class QuickWeekScope {
    THIS_WEEK,
    ALL_WEEKS,
    ODD_WEEKS,
    EVEN_WEEKS,
}

internal data class QuickSlotDraft(
    val week: Int,
    val days: IntRange,
    val startPeriod: Int,
    val endPeriod: Int,
    val fromDrag: Boolean,
)

internal data class QuickShiftBrush(
    val title: String,
    val room: String,
    val weeks: Set<Int>,
    val colorIndex: Int,
)

internal data class CourseDragPending(
    val occurrence: CourseOccurrence,
    val targetWeek: Int,
    val targetDayOfWeek: Int,
    val targetStartPeriod: Int,
    val targetEndPeriod: Int,
)

internal fun resolveQuickWeeks(
    scope: QuickWeekScope,
    week: Int,
    totalWeeks: Int,
): Set<Int> {
    val maxW = totalWeeks.coerceAtLeast(1)
    val clampedWeek = week.coerceIn(1, maxW)
    return when (scope) {
        QuickWeekScope.THIS_WEEK -> setOf(clampedWeek)
        QuickWeekScope.ALL_WEEKS -> (1..maxW).toSet()
        QuickWeekScope.ODD_WEEKS -> (1..maxW).filter { it % 2 == 1 }.toSet().ifEmpty { setOf(clampedWeek) }
        QuickWeekScope.EVEN_WEEKS -> (1..maxW).filter { it % 2 == 0 }.toSet().ifEmpty { setOf(clampedWeek) }
    }
}

internal fun commitQuickShiftBrush(
    ctx: Context,
    actions: Actions,
    snap: Snapshot,
    sem: Semester,
    brush: QuickShiftBrush,
    week: Int,
    days: IntRange,
    startPeriod: Int,
    endPeriod: Int,
) {
    val maxP = sem.periods.size.coerceAtLeast(1)
    val sp = startPeriod.coerceIn(1, maxP)
    val ep = endPeriod.coerceIn(sp, maxP)
    val weeks =
        brush.weeks
            .filter { it in 1..sem.totalWeeks }
            .toSet()
            .ifEmpty { setOf(week.coerceIn(1, sem.totalWeeks)) }
    val title = brush.title.trim().ifEmpty { ctx.getString(R.string.quick_slot_brush_default_name) }
    val room = brush.room.trim()
    val records =
        days.map { dow ->
            Course(
                id = Ids.next(),
                semesterId = sem.id,
                name = title,
                room = room,
                dayOfWeek = dow.coerceIn(1, 7),
                startPeriod = sp,
                endPeriod = ep,
                weeks = weeks,
                colorIndex = brush.colorIndex,
                source = Source.MANUAL,
                kind = EventKind.SHIFT,
                userModified = true,
            )
        }
    val desc = ctx.getString(R.string.quick_slot_add_desc, title)
    val toast =
        if (records.size == 1) {
            ctx.getString(R.string.quick_slot_added_toast, title)
        } else {
            ctx.getString(R.string.quick_slot_added_multi_toast, records.size, title)
        }
    actions.commit(Edits.saveAll(snap, records, desc, System.currentTimeMillis()), toast)
    actions.feedback(FeedbackEvent.SUCCESS)
}

internal fun commitCourseDragThisWeek(
    ctx: Context,
    actions: Actions,
    snap: Snapshot,
    pending: CourseDragPending,
) {
    val occ = pending.occurrence
    val c = occ.course
    val origW = occ.originalWeek
    val old = snap.exceptions.firstOrNull { it.courseId == c.id && it.week == origW && it.deletedAt == null }
    val sameSlotAsOriginal =
        pending.targetWeek == origW &&
            pending.targetDayOfWeek == c.dayOfWeek &&
            pending.targetStartPeriod == c.startPeriod &&
            pending.targetEndPeriod == c.endPeriod
    if (sameSlotAsOriginal && occ.room == c.room) {
        if (old != null) {
            actions.commit(
                ChangeSet(
                    Ids.next(),
                    ctx.getString(R.string.restore_class_desc, c.name),
                    Source.MANUAL,
                    System.currentTimeMillis(),
                    listOf(Change.Remove(old)),
                ),
                ctx.getString(R.string.restore_class_toast),
            )
        }
        return
    }
    val ex =
        CourseException(
            id = old?.id ?: Ids.next(),
            courseId = c.id,
            week = origW,
            type = ExceptionType.RESCHEDULE,
            newWeek = pending.targetWeek,
            newDayOfWeek = pending.targetDayOfWeek,
            newStartPeriod = pending.targetStartPeriod,
            newEndPeriod = pending.targetEndPeriod,
            newRoom = occ.room.takeIf { it != c.room },
        )
    actions.commit(
        Edits.save(snap, ex, ctx.getString(R.string.reschedule_desc, c.name), System.currentTimeMillis()),
        ctx.getString(R.string.reschedule_toast, c.name),
    )
    actions.feedback(FeedbackEvent.SUCCESS)
}

internal fun commitCourseDragAllWeeks(
    ctx: Context,
    actions: Actions,
    snap: Snapshot,
    pending: CourseDragPending,
) {
    val occ = pending.occurrence
    val c = occ.course
    val updatedWeeks =
        if (c.weeks.size == 1 && pending.targetWeek != occ.originalWeek) {
            setOf(pending.targetWeek)
        } else {
            c.weeks
        }
    val updated =
        c.copy(
            dayOfWeek = pending.targetDayOfWeek,
            startPeriod = pending.targetStartPeriod,
            endPeriod = pending.targetEndPeriod,
            weeks = updatedWeeks,
            startTime = null,
            endTime = null,
            userModified = true,
        )
    val oldEx = snap.exceptions.firstOrNull { it.courseId == c.id && it.week == occ.originalWeek && it.deletedAt == null }
    val changes = mutableListOf<Change>(Change.Modify(c, updated))
    if (oldEx != null) {
        changes += Change.Remove(oldEx)
    }
    actions.commit(
        ChangeSet(
            id = Ids.next(),
            description = ctx.getString(R.string.course_drag_moved_all_desc, c.name),
            source = Source.MANUAL,
            createdAt = System.currentTimeMillis(),
            changes = changes,
        ),
        ctx.getString(R.string.course_drag_moved_all_toast, c.name),
    )
    actions.feedback(FeedbackEvent.SUCCESS)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimetableQuickSlotSheet(
    draft: QuickSlotDraft?,
    initialKind: QuickSlotKind,
    sem: Semester,
    cal: SemesterCalendar,
    snap: Snapshot,
    periods: List<PeriodTime>,
    defaultShiftTitle: String,
    onKindChanged: (QuickSlotKind) -> Unit,
    onStartBrush: (QuickShiftBrush) -> Unit,
    onDismiss: () -> Unit,
) {
    if (draft == null) return
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val scheme = MaterialTheme.colorScheme
    val maxP = periods.size.coerceAtLeast(1)

    val recentShifts =
        remember(snap.courses, sem.id) {
            snap.courses
                .filter { it.deletedAt == null && it.semesterId == sem.id && it.isShift && it.name.isNotBlank() }
                .sortedByDescending { it.updatedAt }
                .distinctBy { it.name }
                .take(4)
        }
    val lastShift = recentShifts.firstOrNull()
    val fallbackShiftName =
        remember(lastShift, defaultShiftTitle) {
            lastShift?.name ?: defaultShiftTitle.trim()
        }

    var kind by remember(draft, initialKind) { mutableStateOf(initialKind) }
    var startPeriod by remember(draft) { mutableIntStateOf(draft.startPeriod.coerceIn(1, maxP)) }
    var endPeriod by remember(draft) { mutableIntStateOf(draft.endPeriod.coerceIn(startPeriod, maxP)) }
    var title by remember(draft) {
        mutableStateOf(if (initialKind == QuickSlotKind.SHIFT) fallbackShiftName else "")
    }
    var roomOrNote by remember(draft) {
        mutableStateOf(if (initialKind == QuickSlotKind.SHIFT) lastShift?.room.orEmpty() else "")
    }
    val totalWeeks = sem.totalWeeks.coerceAtLeast(1)
    var selectedWeeks by remember(draft, initialKind, totalWeeks) {
        mutableStateOf(
            when (initialKind) {
                QuickSlotKind.COURSE -> WeekSets.all(totalWeeks)
                else -> setOf(draft.week.coerceIn(1, totalWeeks))
            },
        )
    }
    var weeksMatrixExpanded by remember(draft) { mutableStateOf(false) }
    var shiftColor by remember(draft) {
        mutableIntStateOf(lastShift?.colorIndex ?: ((snap.courses.size) % 8))
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(draft) {
        runCatching { focusRequester.requestFocus() }
    }

    val startP = periods.firstOrNull { it.index == startPeriod }
    val endP = periods.firstOrNull { it.index == endPeriod }
    val daySummary =
        if (draft.days.first == draft.days.last) {
            ctx.weekdayShort(draft.days.first)
        } else {
            "${ctx.weekdayShort(draft.days.first)}–${ctx.weekdayShort(draft.days.last)}"
        }
    val periodSummary =
        if (startPeriod == endPeriod) {
            stringResource(R.string.quick_slot_period_single, startPeriod)
        } else {
            stringResource(R.string.quick_slot_period_range, startPeriod, endPeriod)
        }
    val clockSummary =
        if (startP != null && endP != null) {
            " · ${startP.start.hm()}–${endP.end.hm()}"
        } else {
            ""
        }

    fun switchKind(next: QuickSlotKind) {
        val prev = kind
        kind = next
        onKindChanged(next)
        if (next == QuickSlotKind.SHIFT && title.isBlank() && fallbackShiftName.isNotBlank()) {
            title = fallbackShiftName
            if (roomOrNote.isBlank()) roomOrNote = lastShift?.room.orEmpty()
        } else if (prev == QuickSlotKind.SHIFT && title == fallbackShiftName) {
            title = ""
            if (roomOrNote == lastShift?.room.orEmpty()) roomOrNote = ""
        }
        selectedWeeks =
            when (next) {
                QuickSlotKind.COURSE -> WeekSets.all(totalWeeks)
                else -> setOf(draft.week.coerceIn(1, totalWeeks))
            }
    }

    fun openFullEditor(openSlotPicker: Boolean = false) {
        val dates = draft.days.map { cal.dateOf(draft.week, it) }
        val firstDate = dates.first()
        val trimmedTitle = title.trim().takeIf { it.isNotEmpty() }
        val trimmedExtra = roomOrNote.trim().takeIf { it.isNotEmpty() }
        onDismiss()
        when (kind) {
            QuickSlotKind.TODO -> {
                val startStr = startP?.let { firstDate.atTime(it.start).toString() }
                val endStr = endP?.let { firstDate.atTime(it.end).toString() }
                nav.push(
                    Route.TodoEdit(
                        id = null,
                        date = firstDate.toString(),
                        start = startStr,
                        end = endStr,
                        text = trimmedTitle,
                        note = trimmedExtra,
                        extraDates = dates.drop(1).joinToString(",") { it.toString() }.takeIf { it.isNotEmpty() },
                    ),
                )
            }

            QuickSlotKind.SHIFT, QuickSlotKind.COURSE, QuickSlotKind.EXAM -> {
                val eventKind =
                    when (kind) {
                        QuickSlotKind.SHIFT -> EventKind.SHIFT
                        QuickSlotKind.EXAM -> EventKind.EXAM
                        else -> EventKind.NORMAL
                    }
                nav.push(
                    Route.CourseEdit(
                        id = null,
                        initialDow = draft.days.first,
                        initialPeriod = startPeriod,
                        initialEndPeriod = endPeriod,
                        initialWeek = draft.week,
                        initialKind = eventKind.name,
                        initialName = trimmedTitle,
                        initialRoom = trimmedExtra,
                        openSlotPicker = openSlotPicker,
                    ),
                )
            }
        }
    }

    fun save() {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) return
        val trimmedExtra = roomOrNote.trim()
        val nowMs = System.currentTimeMillis()
        when (kind) {
            QuickSlotKind.TODO -> {
                val dates = draft.days.map { cal.dateOf(draft.week, it) }
                val startTime = startP?.start ?: java.time.LocalTime.of(9, 0)
                val endTime = endP?.end ?: startTime.plusMinutes(45)
                val minutes =
                    Duration
                        .between(startTime, endTime)
                        .toMinutes()
                        .toInt()
                        .coerceAtLeast(15)
                val tasks =
                    dates.map { d ->
                        val startDt = d.atTime(startTime)
                        val endDt = d.atTime(endTime)
                        Task(
                            id = Ids.next(),
                            title = trimmedTitle,
                            note = trimmedExtra,
                            due = endDt,
                            dueHasTime = true,
                            blockStart = startDt,
                            blockMinutes = minutes,
                            source = Source.MANUAL,
                        )
                    }
                val desc = ctx.getString(R.string.quick_slot_add_desc, trimmedTitle)
                val toast =
                    if (tasks.size == 1) {
                        ctx.getString(R.string.quick_slot_added_toast, trimmedTitle)
                    } else {
                        ctx.getString(R.string.quick_slot_added_multi_toast, tasks.size, trimmedTitle)
                    }
                actions.commit(Edits.saveAll(snap, tasks, desc, nowMs), toast)
            }

            QuickSlotKind.SHIFT, QuickSlotKind.COURSE, QuickSlotKind.EXAM -> {
                val eventKind =
                    when (kind) {
                        QuickSlotKind.SHIFT -> EventKind.SHIFT
                        QuickSlotKind.EXAM -> EventKind.EXAM
                        else -> EventKind.NORMAL
                    }
                val weeks =
                    if (kind == QuickSlotKind.EXAM) {
                        setOf(draft.week.coerceIn(1, totalWeeks))
                    } else {
                        selectedWeeks.filter { it in 1..totalWeeks }.toSet().ifEmpty { setOf(draft.week.coerceIn(1, totalWeeks)) }
                    }
                val colorIdx =
                    if (kind == QuickSlotKind.SHIFT) {
                        shiftColor
                    } else {
                        (snap.courses.size + 1) % 8
                    }
                val courses =
                    draft.days.map { dow ->
                        Course(
                            id = Ids.next(),
                            semesterId = sem.id,
                            name = trimmedTitle,
                            room = trimmedExtra,
                            dayOfWeek = dow.coerceIn(1, 7),
                            startPeriod = startPeriod,
                            endPeriod = endPeriod,
                            weeks = weeks,
                            colorIndex = colorIdx,
                            source = Source.MANUAL,
                            kind = eventKind,
                            remindPersistent = eventKind == EventKind.EXAM,
                            userModified = true,
                        )
                    }
                val desc = ctx.getString(R.string.quick_slot_add_desc, trimmedTitle)
                val toast =
                    if (courses.size == 1) {
                        ctx.getString(R.string.quick_slot_added_toast, trimmedTitle)
                    } else {
                        ctx.getString(R.string.quick_slot_added_multi_toast, courses.size, trimmedTitle)
                    }
                actions.commit(Edits.saveAll(snap, courses, desc, nowMs), toast)
            }
        }
        actions.feedback(FeedbackEvent.SUCCESS)
        onDismiss()
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.DateRange,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.quick_slot_time_summary, draft.week, daySummary, periodSummary, clockSummary),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (kind == QuickSlotKind.SHIFT || kind == QuickSlotKind.COURSE) {
                    TextButton(onClick = { openFullEditor(openSlotPicker = true) }) {
                        Text(stringResource(R.string.quick_slot_grid_pick))
                    }
                }
                TextButton(onClick = { openFullEditor(openSlotPicker = false) }) {
                    Text(stringResource(R.string.quick_slot_more_settings))
                }
            }

            // 4 选 1 统一分段类型选择
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surfaceContainerHigh)
                        .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val items =
                    listOf(
                        QuickSlotKind.TODO to R.string.quick_slot_kind_todo,
                        QuickSlotKind.SHIFT to R.string.quick_slot_kind_shift,
                        QuickSlotKind.COURSE to R.string.quick_slot_kind_course,
                        QuickSlotKind.EXAM to R.string.quick_slot_kind_exam,
                    )
                items.forEach { (itemKind, labelRes) ->
                    val selected = kind == itemKind
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                .mintClickable(role = Role.Tab) { switchKind(itemKind) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 主标题输入
            val titleHint =
                when (kind) {
                    QuickSlotKind.TODO -> stringResource(R.string.quick_slot_title_todo_hint)
                    QuickSlotKind.SHIFT -> stringResource(R.string.quick_slot_title_shift_hint)
                    QuickSlotKind.COURSE -> stringResource(R.string.quick_slot_title_course_hint)
                    QuickSlotKind.EXAM -> stringResource(R.string.quick_slot_title_exam_hint)
                }
            QuickSheetTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = titleHint,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                prominent = true,
            )

            // 排班常用岗位一键填入
            if (kind == QuickSlotKind.SHIFT && recentShifts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.quick_slot_recent_shifts),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    recentShifts.forEach { preset ->
                        val active = title.trim() == preset.name
                        Box(
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) scheme.secondaryContainer else scheme.surfaceContainerHigh)
                                    .mintClickable {
                                        title = preset.name
                                        if (preset.room.isNotBlank()) roomOrNote = preset.room
                                        shiftColor = preset.colorIndex
                                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) scheme.onSecondaryContainer else scheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 地点 / 备注输入
            val secondaryHint =
                when (kind) {
                    QuickSlotKind.TODO -> stringResource(R.string.quick_slot_note_todo_hint)
                    QuickSlotKind.SHIFT -> stringResource(R.string.quick_slot_room_shift_hint)
                    QuickSlotKind.COURSE -> stringResource(R.string.quick_slot_room_course_hint)
                    QuickSlotKind.EXAM -> stringResource(R.string.quick_slot_room_exam_hint)
                }
            QuickSheetTextField(
                value = roomOrNote,
                onValueChange = { roomOrNote = it },
                placeholder = secondaryHint,
                modifier = Modifier.fillMaxWidth(),
            )

            // 节次快速微调
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    Stepper(
                        label = stringResource(R.string.quick_slot_period_start_label),
                        value = startPeriod,
                        min = 1,
                        max = maxP,
                        onChange = { next ->
                            startPeriod = next
                            if (endPeriod < next) endPeriod = next
                        },
                    )
                }
                Box(Modifier.weight(1f)) {
                    Stepper(
                        label = stringResource(R.string.quick_slot_period_end_label),
                        value = endPeriod,
                        min = startPeriod,
                        max = maxP,
                        onChange = { endPeriod = it },
                    )
                }
            }

            // 周次明确选择（排班 / 课程）：显示精确周次 + 4 快捷预设 + 可展开 1..N 周矩阵
            if (kind == QuickSlotKind.SHIFT || kind == QuickSlotKind.COURSE) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .mintClickable { weeksMatrixExpanded = !weeksMatrixExpanded }
                                .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.week_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text =
                                if (selectedWeeks.isEmpty()) {
                                    stringResource(R.string.slot_picker_weeks_empty)
                                } else {
                                    stringResource(
                                        R.string.slot_picker_weeks_summary,
                                        WeekSets.format(selectedWeeks),
                                        selectedWeeks.size,
                                    )
                                },
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedWeeks.isEmpty()) scheme.error else scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text =
                                    stringResource(
                                        if (weeksMatrixExpanded) R.string.slot_picker_weeks_collapse else R.string.slot_picker_weeks_expand,
                                    ),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.primary,
                            )
                            Icon(
                                imageVector = if (weeksMatrixExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    val presetThis = remember(draft.week, totalWeeks) { setOf(draft.week.coerceIn(1, totalWeeks)) }
                    val presetAll = remember(totalWeeks) { WeekSets.all(totalWeeks) }
                    val presetOdd = remember(totalWeeks) { WeekSets.odd(totalWeeks) }
                    val presetEven = remember(totalWeeks) { WeekSets.even(totalWeeks) }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val scopes =
                            listOf(
                                presetThis to stringResource(R.string.quick_slot_week_this, draft.week),
                                presetAll to stringResource(R.string.quick_slot_week_all),
                                presetOdd to stringResource(R.string.quick_slot_week_odd),
                                presetEven to stringResource(R.string.quick_slot_week_even),
                            )
                        scopes.forEach { (wkSet, label) ->
                            val selected = selectedWeeks == wkSet
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                        .mintClickable { selectedWeeks = wkSet }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = weeksMatrixExpanded,
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                    ) {
                        val cols = 5
                        val rows = (totalWeeks + cols - 1) / cols
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (r in 0 until rows) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (c in 0 until cols) {
                                        val w = r * cols + c + 1
                                        if (w <= totalWeeks) {
                                            val on = w in selectedWeeks
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 36.dp)
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(if (on) scheme.primary else scheme.surfaceContainerHigh)
                                                        .mintClickable(pressedScale = 0.95f, role = Role.Checkbox, selected = on) {
                                                            selectedWeeks = if (on) selectedWeeks - w else selectedWeeks + w
                                                        },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "$w",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            }
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            // 底部动作区：排班提供「连续排班」画笔模式 + 主保存按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (kind == QuickSlotKind.SHIFT) {
                    OutlinedButton(
                        onClick = {
                            val brushTitle =
                                title.trim().ifEmpty {
                                    fallbackShiftName.ifEmpty { ctx.getString(R.string.quick_slot_brush_default_name) }
                                }
                            onStartBrush(
                                QuickShiftBrush(
                                    title = brushTitle,
                                    room = roomOrNote.trim(),
                                    weeks = selectedWeeks.ifEmpty { setOf(draft.week.coerceIn(1, totalWeeks)) },
                                    colorIndex = shiftColor,
                                ),
                            )
                            onDismiss()
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.quick_slot_brush_enter))
                    }
                }
                val count = draft.days.last - draft.days.first + 1
                Button(
                    onClick = { save() },
                    enabled = title.trim().isNotEmpty() && (kind == QuickSlotKind.TODO || kind == QuickSlotKind.EXAM || selectedWeeks.isNotEmpty()),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        if (count > 1) {
                            stringResource(R.string.quick_slot_save_count, count)
                        } else {
                            stringResource(R.string.quick_slot_save)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickSheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val textStyle =
        if (prominent) {
            MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface)
        } else {
            MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface)
        }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceContainerHigh)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = if (prominent) 13.dp else 11.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(scheme.primary),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            },
        )
    }
}

@Composable
internal fun QuickShiftBrushBanner(
    brush: QuickShiftBrush,
    onDone: () -> Unit,
) {
    MintCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.quick_slot_brush_banner, brush.title, WeekSets.format(brush.weeks)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.quick_slot_brush_done))
            }
        }
    }
}

@Composable
internal fun CourseDragConfirmSheet(
    pending: CourseDragPending?,
    onOnlyThisWeek: (CourseDragPending) -> Unit,
    onAllWeeks: (CourseDragPending) -> Unit,
    onDismiss: () -> Unit,
) {
    if (pending == null) return
    val ctx = LocalContext.current
    val periodText =
        if (pending.targetStartPeriod == pending.targetEndPeriod) {
            stringResource(R.string.quick_slot_period_single, pending.targetStartPeriod)
        } else {
            stringResource(R.string.quick_slot_period_range, pending.targetStartPeriod, pending.targetEndPeriod)
        }
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.course_drag_confirm_title, pending.occurrence.course.name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text =
                    stringResource(
                        R.string.course_drag_confirm_summary,
                        pending.targetWeek,
                        ctx.weekdayShort(pending.targetDayOfWeek),
                        periodText,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { onOnlyThisWeek(pending) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.course_drag_only_this_week, pending.targetWeek))
            }
            OutlinedButton(
                onClick = { onAllWeeks(pending) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.course_drag_all_weeks))
            }
        }
    }
}
