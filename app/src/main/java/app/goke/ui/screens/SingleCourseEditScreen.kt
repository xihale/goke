package app.goke.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Conflict
import app.goke.core.change.Conflicts
import app.goke.core.change.CourseEditPlanner
import app.goke.core.change.CourseEditScope
import app.goke.core.change.ScopeInitialSlot
import app.goke.core.change.SingleCoursePatch
import app.goke.core.change.apply
import app.goke.core.model.EventKind
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.components.mintClickable
import app.goke.ui.liveSnapshot
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
    val initSlot =
        remember(courseId, focusWeek) {
            CourseEditPlanner.initialSlotForScope(snap, target, focusWeek, defaultScope, periodCount)
        }
    val initNote =
        remember(courseId, focusWeek) {
            CourseEditPlanner.initialNoteForScope(snap, target, focusWeek, defaultScope, totalWeeks)
        }

    var name by remember(courseId, focusWeek) { mutableStateOf(target.name) }
    var color by remember(courseId, focusWeek) { mutableIntStateOf(target.colorIndex) }
    var kind by remember(courseId, focusWeek) { mutableStateOf(target.kind) }
    var dayOfWeek by remember(courseId, focusWeek) { mutableIntStateOf(initSlot.dayOfWeek) }
    var startPeriod by remember(courseId, focusWeek) { mutableIntStateOf(initSlot.startPeriod) }
    var endPeriod by remember(courseId, focusWeek) { mutableIntStateOf(initSlot.endPeriod) }
    var startTime by remember(courseId, focusWeek) { mutableStateOf(target.startTime) }
    var endTime by remember(courseId, focusWeek) { mutableStateOf(target.endTime) }
    var selectedWeeks by remember(courseId, focusWeek) { mutableStateOf(initialAllWeeks) }
    var room by remember(courseId, focusWeek) { mutableStateOf(initSlot.room) }
    var teacher by remember(courseId, focusWeek) { mutableStateOf(target.teacher) }
    var remindList by remember(courseId, focusWeek) { mutableStateOf(target.effectiveRemindMinutes) }
    var remindPersistent by remember(courseId, focusWeek) { mutableStateOf(target.remindPersistent) }
    var note by remember(courseId, focusWeek) { mutableStateOf(initNote) }
    var dayOfWeekEdited by remember(courseId, focusWeek) { mutableStateOf(false) }
    var startPeriodEdited by remember(courseId, focusWeek) { mutableStateOf(false) }
    var endPeriodEdited by remember(courseId, focusWeek) { mutableStateOf(false) }
    var roomEdited by remember(courseId, focusWeek) { mutableStateOf(false) }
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

    val expectedScopeSlot =
        remember(scope, snap.exceptions, target, focusWeek, periodCount) {
            CourseEditPlanner.initialSlotForScope(snap, target, focusWeek, scope, periodCount)
        }
    val expectedScopeNote =
        remember(scope, target, focusWeek, totalWeeks) {
            CourseEditPlanner.initialNoteForScope(snap, target, focusWeek, scope, totalWeeks)
        }

    val dirty =
        name.trim() != target.name ||
            color != target.colorIndex ||
            kind != target.kind ||
            dayOfWeek != expectedScopeSlot.dayOfWeek ||
            startPeriod != expectedScopeSlot.startPeriod ||
            endPeriod != expectedScopeSlot.endPeriod ||
            room.trim() != expectedScopeSlot.room.trim() ||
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
    LaunchedEffect(snap, name, kind, dayOfWeek, startPeriod, endPeriod, scope, startTime, endTime, selectedWeeks) {
        if (!valid) {
            preview = null
            return@LaunchedEffect
        }
        delay(220)
        val patch = currentPatch()
        val targetId = target.id
        preview =
            withContext(Dispatchers.Default) {
                val previewChanges =
                    CourseEditPlanner.planSave(
                        snap = snap,
                        targetId = targetId,
                        focusWeek = focusWeek,
                        scope = scope,
                        patch = patch,
                        maxWeeks = totalWeeks,
                    )
                if (previewChanges.isEmpty()) {
                    null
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
                    Conflicts.detect(previewSnap, changedIds)
                }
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

    val defaultRemindSummary = defaultRemindSummary(kind, settings)
    val remindValue = formatRemindValue(remindList, remindPersistent, defaultRemindSummary)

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
                                        val nextSlot =
                                            CourseEditPlanner.initialSlotForScope(
                                                snap = snap,
                                                target = target,
                                                focusWeek = focusWeek,
                                                scope = next,
                                                periodCount = periodCount,
                                            )
                                        val resolved =
                                            CourseEditPlanner.resolveSlotOnScopeSwitch(
                                                current = ScopeInitialSlot(dayOfWeek, startPeriod, endPeriod, room),
                                                nextScopeInitial = nextSlot,
                                                dayOfWeekEdited = dayOfWeekEdited,
                                                startPeriodEdited = startPeriodEdited,
                                                endPeriodEdited = endPeriodEdited,
                                                roomEdited = roomEdited,
                                            )
                                        dayOfWeek = resolved.dayOfWeek
                                        startPeriod = resolved.startPeriod
                                        endPeriod = resolved.endPeriod
                                        room = resolved.room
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
            CourseIdentitySection(
                name = name,
                onNameChange = { name = it },
                color = color,
                onColorChange = { color = it },
                kind = kind,
                onKindChange = { next ->
                    kind = next
                    if (next == EventKind.EXAM) {
                        remindPersistent = true
                    }
                },
                extraContent = {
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
                },
            )

            // ── 第二段：时间、地点与提醒（直接平铺编辑） ──
            ExpressiveGroup(title = stringResource(R.string.course_edit_time_location_section)) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WeekdaySelector(
                            selectedDay = dayOfWeek,
                            onSelect = {
                                dayOfWeek = it
                                dayOfWeekEdited = true
                            },
                        )

                        PeriodRangeGrid(
                            periods = periods,
                            startPeriod = startPeriod,
                            endPeriod = endPeriod,
                            resetKey = Triple(courseId, focusWeek, scope),
                            onRangeChange = { sp, ep ->
                                startPeriod = sp
                                endPeriod = ep
                                startPeriodEdited = true
                                endPeriodEdited = true
                                startTime = null
                                endTime = null
                            },
                            startTime = startTime,
                            endTime = endTime,
                        )

                        // 教室与教师
                        TonalField(
                            label = stringResource(R.string.label_room),
                            value = room,
                            onChange = {
                                room = it
                                roomEdited = true
                            },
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
                ExpressiveGroup(title = stringResource(R.string.week_label)) {
                    item {
                        CourseWeekPicker(
                            selectedWeeks = selectedWeeks,
                            totalWeeks = totalWeeks,
                            anchorWeek = focusWeek,
                            onChange = { selectedWeeks = it },
                            showInlineLabel = false,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }

            CourseConflictPreview(preview)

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
            CourseExceptionsSection(
                snap = snap,
                semesterId = sem.id,
                course = target,
            )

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
