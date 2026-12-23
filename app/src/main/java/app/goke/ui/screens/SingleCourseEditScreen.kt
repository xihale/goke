package app.goke.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Conflict
import app.goke.core.change.Conflicts
import app.goke.core.change.CourseEditPlanner
import app.goke.core.change.CourseEditScope
import app.goke.core.change.SingleCoursePatch
import app.goke.core.change.apply
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.ConflictCard
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.components.WeekRangeTrack
import app.goke.ui.components.mintClickable
import app.goke.ui.liveSnapshot
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.delay

/**
 * 单节课程直接编辑页：
 * - 从课表点进某节具体课时后直接平铺编辑属性、周次与单周调停课恢复；
 * - 多周课程默认作用域为「全部同类周次」（避免误切分），可随时切换至「仅第 X 周」或「第 X 周及之后」；
 * - 顶栏显式点击「保存」提交为单个原子 [ChangeSet]（支持一键撤销），有未保存改动时返回弹出放弃确认。
 */
@Composable
fun SingleCourseEditScreen(
    courseId: String,
    focusWeek: Int,
    focusWeekPicker: Boolean = false,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val snap = liveSnapshot()
    val settings = settingsState()
    val target = remember(courseId, snap.courses) { snap.courses.firstOrNull { it.id == courseId && it.deletedAt == null } }
    if (target == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val sem = snap.semesters.firstOrNull { it.id == target.semesterId && it.deletedAt == null } ?: snap.currentSemester
    if (sem == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val periods = remember(sem) { sem.periods.sortedBy { it.index } }
    val periodCount = periods.size.coerceAtLeast(1)
    val totalWeeks = sem.totalWeeks.coerceAtLeast(1)

    val weekException =
        remember(courseId, focusWeek) {
            snap.exceptions.firstOrNull {
                it.deletedAt == null &&
                    it.courseId == courseId &&
                    it.week == focusWeek &&
                    it.type == ExceptionType.RESCHEDULE
            }
        }
    val scopes = remember(courseId, focusWeek) { CourseEditPlanner.availableScopes(snap, target, focusWeek) }
    val defaultScope =
        remember(scopes) {
            if (CourseEditScope.ALL_SIMILAR in scopes) CourseEditScope.ALL_SIMILAR else CourseEditScope.THIS_WEEK
        }
    val otherSlotsCount = remember(courseId) { CourseEditPlanner.otherNamedSlots(snap, target).size }
    val initialAllWeeks =
        remember(courseId, focusWeek) {
            CourseEditPlanner.affectedWeeksForScope(snap, target, focusWeek, defaultScope)
        }

    var scope by remember(courseId, focusWeek) { mutableStateOf(defaultScope) }
    val initDow =
        remember(courseId, focusWeek) {
            if (defaultScope == CourseEditScope.THIS_WEEK) weekException?.newDayOfWeek ?: target.dayOfWeek else target.dayOfWeek
        }
    val initStart =
        remember(courseId, focusWeek) {
            val raw = if (defaultScope == CourseEditScope.THIS_WEEK) weekException?.newStartPeriod ?: target.startPeriod else target.startPeriod
            raw.coerceIn(1, periodCount)
        }
    val initEnd =
        remember(courseId, focusWeek) {
            val raw = if (defaultScope == CourseEditScope.THIS_WEEK) weekException?.newEndPeriod ?: target.endPeriod else target.endPeriod
            raw.coerceIn(initStart, periodCount)
        }
    val initRoom =
        remember(courseId, focusWeek) {
            if (defaultScope == CourseEditScope.THIS_WEEK) weekException?.newRoom ?: target.room else target.room
        }
    val initNote =
        remember(courseId, focusWeek) {
            CourseEditPlanner.initialNoteForScope(snap, target, focusWeek, defaultScope, totalWeeks)
        }

    var name by remember(courseId, focusWeek) { mutableStateOf(target.name) }
    var color by remember(courseId, focusWeek) { mutableIntStateOf(target.colorIndex) }
    var kind by remember(courseId, focusWeek) { mutableStateOf(target.kind) }
    var dayOfWeek by remember(courseId, focusWeek) { mutableIntStateOf(initDow) }
    var startPeriod by remember(courseId, focusWeek) { mutableIntStateOf(initStart) }
    var endPeriod by remember(courseId, focusWeek) { mutableIntStateOf(initEnd) }
    var rangeAnchor by remember(courseId, focusWeek) { mutableStateOf<Int?>(null) }
    var startTime by remember(courseId, focusWeek) { mutableStateOf(target.startTime) }
    var endTime by remember(courseId, focusWeek) { mutableStateOf(target.endTime) }
    var selectedWeeks by remember(courseId, focusWeek) { mutableStateOf(initialAllWeeks) }
    var room by remember(courseId, focusWeek) { mutableStateOf(initRoom) }
    var teacher by remember(courseId, focusWeek) { mutableStateOf(target.teacher) }
    var remindList by remember(courseId, focusWeek) { mutableStateOf(target.effectiveRemindMinutes) }
    var remindPersistent by remember(courseId, focusWeek) { mutableStateOf(target.remindPersistent) }
    var note by remember(courseId, focusWeek) { mutableStateOf(initNote) }
    var noteEdited by remember(courseId, focusWeek) { mutableStateOf(false) }
    var syncOtherSlots by remember(courseId, focusWeek) { mutableStateOf(false) }

    var remindDlg by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var committed by remember { mutableStateOf(false) }

    val canEditWeeks = scope == CourseEditScope.ALL_SIMILAR || scopes.size == 1

    fun currentPatch(): SingleCoursePatch =
        SingleCoursePatch(
            name = name,
            teacher = teacher,
            room = room,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            colorIndex = color,
            kind = kind,
            remindMinutesList = remindList,
            remindPersistent = remindPersistent,
            note = note,
            startTime = startTime,
            endTime = endTime,
            syncNameColorToOtherSlots = syncOtherSlots && otherSlotsCount > 0,
            weeks = if (canEditWeeks) selectedWeeks else null,
        )

    val expectedScopeNote =
        remember(scope, target, focusWeek, totalWeeks) {
            CourseEditPlanner.initialNoteForScope(snap, target, focusWeek, scope, totalWeeks)
        }

    val dirty =
        name.trim() != target.name ||
            color != target.colorIndex ||
            kind != target.kind ||
            dayOfWeek != initDow ||
            startPeriod != initStart ||
            endPeriod != initEnd ||
            room.trim() != initRoom.trim() ||
            teacher.trim() != target.teacher.trim() ||
            remindList != target.effectiveRemindMinutes ||
            remindPersistent != target.remindPersistent ||
            note.trim() != expectedScopeNote.trim() ||
            startTime != target.startTime ||
            endTime != target.endTime ||
            (canEditWeeks && selectedWeeks != initialAllWeeks) ||
            (syncOtherSlots && otherSlotsCount > 0)

    val valid = name.isNotBlank() && (!canEditWeeks || selectedWeeks.isNotEmpty())

    // 实时冲突预览
    var preview by remember { mutableStateOf<List<Conflict>?>(null) }
    LaunchedEffect(name, dayOfWeek, startPeriod, endPeriod, scope, startTime, endTime, selectedWeeks) {
        if (!valid) {
            preview = null
            return@LaunchedEffect
        }
        delay(220)
        val previewChanges =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = target.id,
                focusWeek = focusWeek,
                scope = scope,
                patch = currentPatch(),
                maxWeeks = totalWeeks,
            )
        if (previewChanges.isEmpty()) {
            preview = null
        } else {
            val previewSnap = snap.apply(ChangeSet("preview", changes = previewChanges), 0L)
            val changedIds =
                previewChanges
                    .mapNotNull { ch ->
                        when (ch) {
                            is Change.Add -> ch.after.id
                            is Change.Modify -> ch.after.id
                            is Change.Remove -> null
                        }
                    }.toSet()
            preview = Conflicts.detect(previewSnap, changedIds)
        }
    }

    fun persist(after: () -> Unit) {
        if (committed) return
        if (!dirty) {
            after()
            return
        }
        if (!valid) {
            confirmDiscard = true
            return
        }
        val changes =
            CourseEditPlanner.planSave(
                snap = snap,
                targetId = target.id,
                focusWeek = focusWeek,
                scope = scope,
                patch = currentPatch(),
                maxWeeks = totalWeeks,
            )
        committed = true
        if (changes.isNotEmpty()) {
            val desc = ctx.getString(R.string.edit_course_desc, name.trim())
            actions.feedback(FeedbackEvent.SUCCESS)
            actions.commit(
                ChangeSet(Ids.next(), desc, Source.MANUAL, System.currentTimeMillis(), changes),
                desc,
            )
        }
        after()
    }

    fun requestBack() {
        if (committed) return
        if (dirty) {
            confirmDiscard = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = !committed && dirty) { requestBack() }

    val defaultRemindSummary =
        stringResource(
            R.string.remind_follow_default,
            when (kind) {
                EventKind.EXAM -> {
                    if (settings.remindExam) remindSummaryLabel(settings.effectiveExamRemindMinutes) else stringResource(R.string.none)
                }

                EventKind.SHIFT -> {
                    if (settings.remindExam || settings.remindCourse) {
                        remindSummaryLabel(settings.effectiveCourseRemindMinutes)
                    } else {
                        stringResource(R.string.none)
                    }
                }

                else -> {
                    if (settings.remindCourse) remindSummaryLabel(settings.effectiveCourseRemindMinutes) else stringResource(R.string.none)
                }
            },
        )
    val remindBase = if (remindList.isEmpty()) defaultRemindSummary else remindSummaryLabel(remindList)
    val remindValue =
        if (remindPersistent) {
            "$remindBase · ${stringResource(R.string.remind_persistent)}"
        } else {
            remindBase
        }

    val affectedWeeks =
        if (canEditWeeks) {
            selectedWeeks
        } else {
            remember(scope, target, focusWeek) {
                CourseEditPlanner.affectedWeeksForScope(snap, target, focusWeek, scope)
            }
        }
    val scrollState = rememberScrollState()
    var weekPickerOffsetY by remember { mutableIntStateOf(-1) }
    var didScrollToWeekPicker by remember(courseId, focusWeek, focusWeekPicker) { mutableStateOf(false) }
    LaunchedEffect(focusWeekPicker, canEditWeeks, weekPickerOffsetY) {
        if (focusWeekPicker && canEditWeeks && !didScrollToWeekPicker && weekPickerOffsetY >= 0) {
            didScrollToWeekPicker = true
            scrollState.animateScrollTo(weekPickerOffsetY)
        }
    }
    val scheme = MaterialTheme.colorScheme

    MintScreen(
        title = "",
        onBack = { requestBack() },
        actions = {
            TextButton(
                enabled = !committed && valid,
                onClick = { persist(onBack) },
            ) {
                Text(stringResource(R.string.save))
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ── 顶部：作用范围选择（仅在跨多周或有前后同类分片时展示） ──
            if (scopes.size > 1) {
                ExpressiveGroup(title = stringResource(R.string.course_edit_scope_section)) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val scopeOptions =
                                scopes.map { s ->
                                    s to
                                        when (s) {
                                            CourseEditScope.THIS_WEEK -> stringResource(R.string.course_edit_scope_this_week, focusWeek)
                                            CourseEditScope.THIS_AND_FOLLOWING -> stringResource(R.string.course_edit_scope_following, focusWeek)
                                            CourseEditScope.ALL_SIMILAR -> stringResource(R.string.course_edit_scope_all_similar)
                                        }
                                }
                            SegmentedPill(
                                options = scopeOptions,
                                selected = scope,
                                onSelect = { next ->
                                    if (next != scope) {
                                        scope = next
                                        if (!noteEdited) {
                                            note = CourseEditPlanner.initialNoteForScope(snap, target, focusWeek, next, totalWeeks)
                                        }
                                    }
                                },
                            )
                            val scopeHint =
                                if (scope == CourseEditScope.THIS_WEEK) {
                                    stringResource(R.string.course_edit_scope_hint_this_week, focusWeek)
                                } else {
                                    stringResource(R.string.course_edit_scope_hint_multi, WeekSets.format(affectedWeeks))
                                }
                            Text(
                                text = scopeHint,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                }
            }

            // ── 第一段：课程身份、植物色与课程类型 ──
            ExpressiveGroup {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val nameHint = stringResource(R.string.course_name_placeholder)
                        // ui-lint-ok: 单次课程标题无框编辑器
                        BasicTextField(
                            value = name,
                            onValueChange = { name = it },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = nameHint },
                            textStyle =
                                MaterialTheme.typography.headlineMedium.copy(
                                    color = scheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            cursorBrush = SolidColor(scheme.primary),
                            decorationBox = { innerTextField ->
                                Box {
                                    if (name.isEmpty()) {
                                        Text(
                                            nameHint,
                                            modifier = Modifier.clearAndSetSemantics {},
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        ColorPicker(color) { color = it }
                        SegmentedPill(
                            options =
                                listOf(
                                    EventKind.NORMAL to stringResource(R.string.course_kind_normal),
                                    EventKind.SHIFT to stringResource(R.string.course_kind_shift),
                                    EventKind.EXAM to stringResource(R.string.course_kind_exam),
                                ),
                            selected = kind,
                            onSelect = { next ->
                                kind = next
                                if (next == EventKind.EXAM) {
                                    remindPersistent = true
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = kind == EventKind.EXAM,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                        ) {
                            Text(
                                stringResource(R.string.course_exam_remind_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.tertiary,
                                modifier = Modifier.padding(start = 2.dp),
                            )
                        }
                        val nameOrColorChanged = name.trim() != target.name || color != target.colorIndex
                        AnimatedVisibility(
                            visible = otherSlotsCount > 0 && nameOrColorChanged,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .mintClickable(pressedScale = 0.99f) { syncOtherSlots = !syncOtherSlots }
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    stringResource(R.string.course_edit_sync_other_slots, otherSlotsCount),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(checked = syncOtherSlots, onCheckedChange = { syncOtherSlots = it })
                            }
                        }
                    }
                }
            }

            // ── 第二段：时间、地点与提醒（直接平铺编辑） ──
            val clock = clockRange(periods, startPeriod, endPeriod, startTime, endTime)
            val periodSpanText =
                if (startPeriod == endPeriod) {
                    stringResource(R.string.period_n, startPeriod)
                } else {
                    stringResource(R.string.periods_range, startPeriod, endPeriod)
                }
            val periodSummary = listOfNotNull(periodSpanText, clock.takeIf { it.isNotEmpty() }).joinToString(" · ")

            ExpressiveGroup(title = stringResource(R.string.course_edit_time_location_section)) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 星期
                        Text(
                            stringResource(R.string.weekday_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (d in 1..7) {
                                val on = dayOfWeek == d
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .clip(CircleShape)
                                        .background(if (on) scheme.primary else scheme.surfaceContainerHighest)
                                        .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, selected = on) {
                                            dayOfWeek = d
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        ctx.weekdayShort(d),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }

                        // 节次区间：单网格连选
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.field_periods),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(start = 2.dp),
                            )
                            Text(
                                if (rangeAnchor != null) stringResource(R.string.course_period_range_hint) else periodSummary,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = scheme.primary,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                        }
                        val pCols = 6
                        val pRows = (periodCount + pCols - 1) / pCols
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (r in 0 until pRows) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (c in 0 until pCols) {
                                        val p = r * pCols + c + 1
                                        if (p <= periodCount) {
                                            val inRange = p in startPeriod..endPeriod
                                            Box(
                                                Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 44.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (inRange) scheme.primary else scheme.surfaceContainerHighest)
                                                    .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = inRange) {
                                                        val anchor = rangeAnchor
                                                        if (anchor == null) {
                                                            rangeAnchor = p
                                                            startPeriod = p
                                                            endPeriod = p
                                                            startTime = null
                                                            endTime = null
                                                        } else {
                                                            rangeAnchor = null
                                                            startPeriod = minOf(anchor, p)
                                                            endPeriod = maxOf(anchor, p)
                                                            startTime = null
                                                            endTime = null
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    "$p",
                                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                    color = if (inRange) scheme.onPrimary else scheme.onSurfaceVariant,
                                                    fontWeight = if (inRange) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            }
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        // 教室与教师
                        TonalField(
                            label = stringResource(R.string.label_room),
                            value = room,
                            onChange = { room = it },
                        )
                        TonalField(
                            label = stringResource(R.string.label_teacher),
                            value = teacher,
                            onChange = { teacher = it },
                            placeholder = stringResource(R.string.course_teacher_placeholder),
                        )
                    }
                }
                item {
                    ValueRow(
                        label = stringResource(if (kind == EventKind.EXAM) R.string.remind_exams else R.string.remind_courses),
                        value = remindValue,
                        onClick = { remindDlg = true },
                        valueColor = if (remindList.isNotEmpty() || remindPersistent) scheme.primary else scheme.onSurfaceVariant,
                    )
                }
            }

            // ── 内联周次选择（仅在覆盖全部同类周次或单周课程时展示，避免与单周切分冲突） ──
            AnimatedVisibility(
                visible = canEditWeeks,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                modifier =
                    Modifier.onGloballyPositioned { coords ->
                        weekPickerOffsetY = coords.positionInParent().y.toInt()
                    },
            ) {
                val safeTotal = totalWeeks.coerceAtLeast(1)
                val safeAnchor = focusWeek.coerceIn(1, safeTotal)
                val presetAll = remember(safeTotal) { WeekSets.all(safeTotal) }
                val presetOdd = remember(safeTotal) { WeekSets.odd(safeTotal) }
                val presetEven = remember(safeTotal) { WeekSets.even(safeTotal) }
                ExpressiveGroup(title = stringResource(R.string.week_label)) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Spacer(Modifier.weight(1f))
                                val presets =
                                    listOf(
                                        presetAll to stringResource(R.string.quick_slot_week_all),
                                        presetOdd to stringResource(R.string.quick_slot_week_odd),
                                        presetEven to stringResource(R.string.quick_slot_week_even),
                                    )
                                presets.forEach { (wkSet, label) ->
                                    val active = selectedWeeks == wkSet
                                    val presetColor by animateColorAsState(
                                        if (active) scheme.primary else scheme.onSurfaceVariant,
                                        MintTheme.fastEffects(),
                                        label = "single-course-week-preset",
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = presetColor,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier =
                                            Modifier
                                                .clip(CircleShape)
                                                .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = active) {
                                                    selectedWeeks = wkSet
                                                }.padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                                AnimatedVisibility(
                                    visible = selectedWeeks.isNotEmpty(),
                                    enter = fadeIn(MintTheme.fastEffects()) + expandHorizontally(MintTheme.spec()),
                                    exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.tuckExit()),
                                ) {
                                    Text(
                                        text = stringResource(R.string.course_weeks_clear),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = scheme.onSurfaceVariant,
                                        modifier =
                                            Modifier
                                                .clip(CircleShape)
                                                .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                                    selectedWeeks = emptySet()
                                                }.padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            WeekRangeTrack(
                                selectedWeeks = selectedWeeks,
                                totalWeeks = safeTotal,
                                anchorWeek = safeAnchor,
                                onChange = { selectedWeeks = it },
                                expandPastLabel = stringResource(R.string.weeks_all),
                                collapsePastLabel = stringResource(R.string.slot_picker_weeks_collapse),
                                summaryPrefix = "${stringResource(R.string.week_label)} ",
                                emptyLabel = stringResource(R.string.slot_picker_weeks_empty),
                                startBoundLabel = stringResource(R.string.week_n, safeAnchor),
                                endBoundLabel = stringResource(R.string.week_n, safeTotal),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !preview.isNullOrEmpty(),
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
            ) {
                ConflictCard(title = stringResource(R.string.conflict_title)) {
                    preview.orEmpty().take(4).forEach {
                        Text(
                            stringResource(R.string.conflict_line, it.aTitle, it.bTitle, it.start.toLocalDate().toString()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // ── 第三段：课堂内容与备注 ──
            ExpressiveGroup(title = stringResource(R.string.course_info_section)) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        TonalField(
                            label =
                                if (scope == CourseEditScope.THIS_WEEK) {
                                    stringResource(R.string.course_edit_week_note_label, focusWeek)
                                } else {
                                    stringResource(R.string.label_note)
                                },
                            value = note,
                            onChange = {
                                note = it
                                noteEdited = true
                            },
                            singleLine = false,
                            minLines = 3,
                            placeholder = stringResource(R.string.course_note_placeholder),
                        )
                    }
                }
            }

            // ── 第四段：单周调停课（内联一键恢复） ──
            val courseIds =
                remember(snap.courses, sem.id, target) {
                    snap.courses
                        .filter { it.deletedAt == null && it.semesterId == sem.id && it.name == target.name }
                        .map { it.id }
                        .toSet() + target.id
                }
            val courseExceptions =
                remember(snap.exceptions, courseIds) {
                    snap.exceptions
                        .filter { it.deletedAt == null && it.courseId in courseIds }
                        .sortedWith(compareBy({ it.week }, { it.id }))
                }
            if (courseExceptions.isNotEmpty()) {
                val coursesById = remember(snap.courses) { snap.courses.associateBy { it.id } }
                ExpressiveGroup(
                    title = stringResource(R.string.course_exceptions_section),
                    trailing = courseExceptions.size.toString(),
                ) {
                    courseExceptions.forEach { ex ->
                        item {
                            val baseCourse = coursesById[ex.courseId] ?: target
                            val summary =
                                if (ex.type == ExceptionType.CANCEL) {
                                    stringResource(R.string.course_exception_cancel, ex.week)
                                } else {
                                    val targetWeek = ex.newWeek ?: ex.week
                                    val targetDow = ex.newDayOfWeek ?: baseCourse.dayOfWeek
                                    val sp = ex.newStartPeriod ?: baseCourse.startPeriod
                                    val ep = ex.newEndPeriod ?: baseCourse.endPeriod
                                    val dowLabel = ctx.getString(R.string.weekday_prefix, ctx.weekdayShort(targetDow))
                                    val baseText =
                                        if (sp == ep) {
                                            stringResource(R.string.course_exception_move_single, ex.week, targetWeek, dowLabel, sp)
                                        } else {
                                            stringResource(R.string.course_exception_move, ex.week, targetWeek, dowLabel, sp, ep)
                                        }
                                    val roomNote = ex.newRoom?.takeIf { it.isNotBlank() && it != baseCourse.room }
                                    if (roomNote != null) "$baseText · $roomNote" else baseText
                                }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    summary,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    actions.commit(
                                        ChangeSet(
                                            Ids.next(),
                                            ctx.getString(R.string.restore_class_desc, target.name),
                                            Source.MANUAL,
                                            System.currentTimeMillis(),
                                            listOf(Change.Remove(ex)),
                                        ),
                                        ctx.getString(R.string.restore_class_toast),
                                    )
                                }) {
                                    Text(stringResource(R.string.course_exception_restore))
                                }
                            }
                        }
                    }
                }
            }

            // ── 底部操作：多时段管理（多时段课程可见）与删除课程 ──
            ExpressiveGroup {
                if (otherSlotsCount > 0) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f) {
                                    persist {
                                        nav.pop()
                                        nav.push(Route.CourseEdit(id = target.id, focusWeek = null))
                                    }
                                }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.DateRange, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.course_edit_manage_all_slots),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = scheme.primary,
                            )
                        }
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .mintClickable(pressedScale = 0.98f) {
                                confirmDelete = true
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Delete, null, tint = scheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.course_edit_delete_course),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.error,
                        )
                    }
                }
            }

            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }

    if (remindDlg) {
        RemindPickDialog(
            initial = remindList,
            hasTime = true,
            initialPersistent = remindPersistent,
            onDismiss = { remindDlg = false },
            noneLabel = defaultRemindSummary,
            showPersistent = true,
        ) { list, persistent ->
            remindList = list
            remindPersistent = persistent
            remindDlg = false
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            stringResource(R.string.detail_editor_discard_title),
            stringResource(R.string.detail_editor_discard_desc),
            stringResource(R.string.detail_editor_discard),
            onConfirm = {
                if (!committed) {
                    committed = true
                    confirmDiscard = false
                    onBack()
                }
            },
            onDismiss = { confirmDiscard = false },
            danger = true,
        )
    }

    if (confirmDelete) {
        val deleteTitle =
            when (scope) {
                CourseEditScope.THIS_WEEK -> stringResource(R.string.course_edit_delete_this_week_title, focusWeek, target.name)
                CourseEditScope.THIS_AND_FOLLOWING -> stringResource(R.string.course_edit_delete_following_title, focusWeek, target.name)
                CourseEditScope.ALL_SIMILAR -> stringResource(R.string.course_edit_delete_all_similar_title, target.name)
            }
        val deleteDesc =
            if (scopes.size > 1 && scope != CourseEditScope.ALL_SIMILAR) {
                stringResource(R.string.course_edit_delete_scope_desc)
            } else {
                stringResource(R.string.delete_to_trash_hint)
            }
        ConfirmDialog(
            deleteTitle,
            deleteDesc,
            stringResource(R.string.delete),
            onConfirm = {
                if (!committed) {
                    committed = true
                    confirmDelete = false
                    val desc = ctx.getString(R.string.delete_desc, target.name)
                    val changes = CourseEditPlanner.planDelete(snap, target.id, focusWeek, scope, totalWeeks)
                    if (changes.isNotEmpty()) {
                        actions.commit(ChangeSet(Ids.next(), desc, Source.MANUAL, System.currentTimeMillis(), changes), desc)
                    }
                    onBack()
                }
            },
            onDismiss = { confirmDelete = false },
            danger = true,
        )
    }
}
