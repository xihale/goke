package app.goke.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Conflict
import app.goke.core.change.Conflicts
import app.goke.core.change.apply
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Attachment
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.PeriodTime
import app.goke.core.model.Reminders
import app.goke.core.model.Source
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.AttachmentEditor
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintEditorScreen
import app.goke.ui.components.SlotEditorFormSnapshot
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.components.isSlotEditorDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberFileAttachmentPicker
import app.goke.ui.components.rememberImageAttachmentPicker
import app.goke.ui.formatRooms
import app.goke.ui.hm
import app.goke.ui.icons.Image
import app.goke.ui.icons.Palette
import app.goke.ui.icons.UploadFile
import app.goke.ui.liveSnapshot
import app.goke.ui.reduceMotion
import app.goke.ui.settingsState
import app.goke.ui.theme.ExtendedCourseColorPresets
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 一条上课时段（对应一条 Course 记录）：同一门课可以有多个时段，各自带教室与提醒。 */
internal data class SlotDraft(
    val id: String,
    val base: Course?,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: Set<Int>,
    val room: String,
    val remindMinutes: Int? = null,
    val teacher: String? = null,
    val remindMinutesList: List<Int> = emptyList(),
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
) {
    val effectiveRemindMinutes: List<Int>
        get() = Reminders.normalize(remindMinutes, remindMinutesList)
}

/** 时段在课表上的真实钟点，如 `08:30–10:05`；若课程自带精确时刻（如考试）则优先使用。 */
internal fun clockRange(
    periods: List<PeriodTime>,
    sp: Int,
    ep: Int,
    startTime: LocalTime? = null,
    endTime: LocalTime? = null,
): String {
    if (startTime != null && endTime != null) return "${startTime.hm()}–${endTime.hm()}"
    val start = periods.firstOrNull { it.index == sp }?.start?.hm() ?: return ""
    val end = periods.firstOrNull { it.index == ep }?.end?.hm() ?: return ""
    return "$start–$end"
}

/**
 * 课程编辑：三段式结构化表单（课程身份 → 上课时段与提醒 → 课程信息与关联待办）。
 * 顶栏隐去重复标题，让正文首行大字课程名成为唯一视觉焦点；点击顶栏确定统一保存为一个变更集，未保存改动返回时确认放弃。
 */
@Composable
fun CourseEditScreen(
    id: String?,
    initialDow: Int? = null,
    initialPeriod: Int? = null,
    initialEndPeriod: Int? = null,
    initialWeek: Int? = null,
    initialKind: String? = null,
    initialName: String? = null,
    initialRoom: String? = null,
    openSlotPicker: Boolean = false,
    semesterId: String? = null,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val snap = liveSnapshot()
    val settings = settingsState()
    val existing = remember(id) { id?.let { i -> snap.courses.firstOrNull { it.id == i } } }
    if (id != null && existing == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val sem =
        existing?.let { c -> snap.semesters.firstOrNull { it.id == c.semesterId && it.deletedAt == null } }
            ?: semesterId?.let { sid -> snap.semesters.firstOrNull { it.id == sid && it.deletedAt == null } }
            ?: snap.currentSemester
    if (sem == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val periodCount = sem.periods.size
    val totalWeeks = sem.totalWeeks
    val periods = remember(sem) { sem.periods.sortedBy { it.index } }
    val currentWeek = remember(sem, totalWeeks) { SemesterCalendar(sem).weekOf(LocalDate.now()).coerceIn(1, totalWeeks) }
    val anchorWeek = (initialWeek ?: currentWeek).coerceIn(1, totalWeeks)

    val parsedInitialKind =
        remember(initialKind) {
            initialKind?.let { runCatching { EventKind.valueOf(it) }.getOrNull() }
        }
    // ── 课程级字段：一门课只有一套，保存时统一落到全部时段上 ──
    var name by remember { mutableStateOf(existing?.name ?: initialName.orEmpty()) }
    var color by remember { mutableIntStateOf(existing?.colorIndex ?: (snap.courses.size % 8)) }
    var customColor by remember { mutableStateOf(existing?.customColor) }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }
    var kind by remember(id) { mutableStateOf(existing?.kind ?: parsedInitialKind ?: EventKind.NORMAL) }
    var remindPersistent by remember(id) {
        mutableStateOf(existing?.remindPersistent ?: (parsedInitialKind == EventKind.EXAM))
    }

    // ── 时段：同名记录即同一门课（与「另一天」的历史约定一致） ──
    val initialSlots =
        remember(id) {
            if (existing != null) {
                snap.courses
                    .filter { it.deletedAt == null && it.semesterId == sem.id && it.name == existing.name }
                    .sortedWith(compareBy({ it.weeks.minOrNull() ?: 99 }, { it.dayOfWeek }, { it.startPeriod }))
                    .map {
                        SlotDraft(
                            it.id,
                            it,
                            it.dayOfWeek,
                            it.startPeriod,
                            it.endPeriod,
                            it.weeks,
                            it.room,
                            it.remindMinutes,
                            it.teacher,
                            it.effectiveRemindMinutes,
                            it.startTime,
                            it.endTime,
                        )
                    }
            } else {
                val sp = (initialPeriod ?: 1).coerceIn(1, periodCount)
                val ep = (initialEndPeriod ?: (sp + 1)).coerceIn(sp, periodCount)
                val defaultWeeks =
                    when {
                        initialWeek != null && (parsedInitialKind == EventKind.SHIFT || parsedInitialKind == EventKind.EXAM) -> {
                            setOf(initialWeek.coerceIn(1, totalWeeks))
                        }

                        else -> {
                            WeekSets.all(totalWeeks)
                        }
                    }
                listOf(
                    SlotDraft(
                        id = Ids.next(),
                        base = null,
                        dayOfWeek = (initialDow ?: 1).coerceIn(1, 7),
                        startPeriod = sp,
                        endPeriod = ep,
                        weeks = defaultWeeks,
                        room = initialRoom.orEmpty(),
                        remindMinutes = null,
                        teacher = "",
                        remindMinutesList = emptyList(),
                    ),
                )
            }
        }
    val initialTeacher =
        remember(id) {
            if (existing != null) {
                initialSlots
                    .mapNotNull { it.teacher?.trim()?.takeIf { t -> t.isNotEmpty() } }
                    .distinct()
                    .joinToString("、")
            } else {
                ""
            }
        }
    val initialAttachments =
        remember(id) {
            if (existing != null) {
                buildList {
                    val seen = HashSet<String>()
                    for (slot in initialSlots) {
                        for (att in slot.base?.attachments.orEmpty()) {
                            if (seen.add(att.file)) add(att)
                        }
                    }
                }
            } else {
                emptyList()
            }
        }
    var attachments by remember(id) { mutableStateOf(initialAttachments) }
    var importedDraftAttachment by remember(id) { mutableStateOf(false) }
    val pickImage =
        rememberImageAttachmentPicker { a ->
            importedDraftAttachment = true
            attachments = attachments + a
        }
    val pickFile =
        rememberFileAttachmentPicker { a ->
            importedDraftAttachment = true
            attachments = attachments + a
        }
    var teacher by remember(id) { mutableStateOf(initialTeacher) }
    var slots by remember(id) { mutableStateOf(initialSlots) }
    var openSlot by remember { mutableStateOf<String?>(null) }
    var pendingNewSlot by remember { mutableStateOf<SlotDraft?>(null) }
    var showSlotGridPicker by remember(id, openSlotPicker) { mutableStateOf(openSlotPicker) }
    var committed by remember { mutableStateOf(false) }
    var remindDlg by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val reduce = reduceMotion()
    LaunchedEffect(existing == null, openSlotPicker) {
        if (existing == null && !openSlotPicker) {
            // 延迟到路由进入动画完成后再拉起软键盘，避免首帧触发同步 IMM/WMS Binder 交易与窗口重排
            delay(if (reduce) 16L else 280L)
            nameFocus.requestFocus()
        }
    }

    val origin = existing

    fun addSlot() {
        val last = slots.lastOrNull()
        val sp = (last?.startPeriod ?: 1).coerceIn(1, periodCount)
        val ep = (last?.endPeriod ?: (sp + 1).coerceAtMost(periodCount)).coerceIn(sp, periodCount)
        pendingNewSlot =
            SlotDraft(
                id = Ids.next(),
                base = null,
                dayOfWeek = last?.dayOfWeek ?: (initialDow ?: 1).coerceIn(1, 7),
                startPeriod = sp,
                endPeriod = ep,
                weeks = last?.weeks ?: WeekSets.all(totalWeeks),
                room = last?.room.orEmpty(),
                remindMinutes = last?.effectiveRemindMinutes?.firstOrNull(),
                teacher = last?.teacher ?: teacher,
                remindMinutesList = last?.effectiveRemindMinutes.orEmpty(),
            )
    }

    val valid =
        name.isNotBlank() && slots.isNotEmpty() &&
            slots.all { it.weeks.isNotEmpty() && it.endPeriod >= it.startPeriod }
    val fieldDirty =
        if (origin == null) {
            name.isNotBlank() || teacher.isNotBlank() || note.isNotBlank() || attachments.isNotEmpty() ||
                kind != EventKind.NORMAL || remindPersistent || customColor != null
        } else {
            name.trim() != origin.name || teacher.trim() != initialTeacher ||
                color != origin.colorIndex || customColor != origin.customColor ||
                note.trim() != origin.note ||
                attachments != initialAttachments ||
                kind != origin.kind || remindPersistent != origin.remindPersistent
        }
    val dirty = fieldDirty || slots != initialSlots

    // 冲突检测只与已排课表、学期及当前时段配置（星期/节次/周次）相关，
    // 普通课程名称/教室/教师/颜色/备注变动不改变冲突关系，避免表单打字时每帧触发全学期排课展开；
    // 考试类型课程需携带名称以识别同课程随堂考升层，避免误报冲突。
    val scheduleKey =
        remember(slots) {
            slots.map { s ->
                listOf(s.id, s.base?.id, s.dayOfWeek, s.startPeriod, s.endPeriod, s.weeks, s.startTime, s.endTime)
            }
        }
    val examTitleKey = if (kind == EventKind.EXAM) name.trim() else ""
    var conflictMatches by remember { mutableStateOf<List<Conflict>>(emptyList()) }
    LaunchedEffect(snap, scheduleKey, committed, kind, examTitleKey) {
        if (committed) {
            conflictMatches = emptyList()
            return@LaunchedEffect
        }
        val currentSlots = slots
        val activeIds = currentSlots.filter { it.weeks.isNotEmpty() }.map { it.id }.toSet()
        if (activeIds.isEmpty()) {
            conflictMatches = emptyList()
            return@LaunchedEffect
        }
        delay(220)
        conflictMatches =
            withContext(Dispatchers.Default) {
                val changes =
                    buildSlotChanges(
                        semesterId = sem.id,
                        name = examTitleKey,
                        teacher = "",
                        colorIndex = 0,
                        note = "",
                        initialSlots = initialSlots,
                        slots = currentSlots,
                        liveExceptions = snap.exceptions,
                        kind = kind,
                    )
                val synthetic =
                    if (changes.isEmpty()) {
                        snap
                    } else {
                        snap.apply(ChangeSet("", "", Source.MANUAL, 0L, changes), 0L)
                    }
                Conflicts.detect(synthetic, activeIds)
            }
    }

    val preview =
        remember(conflictMatches, valid, dirty, name) {
            if (!valid || !dirty || conflictMatches.isEmpty()) {
                null
            } else {
                val displayName = name.trim()
                conflictMatches.map { c ->
                    if (displayName.isNotBlank()) c.copy(aTitle = displayName) else c
                }
            }
        }

    fun persist(leave: Boolean) {
        if (committed) return
        if (leave) committed = true
        val ms = System.currentTimeMillis()
        val changes =
            buildSlotChanges(
                semesterId = sem.id,
                name = name,
                teacher = teacher,
                colorIndex = color,
                customColor = customColor,
                note = note,
                initialSlots = initialSlots,
                slots = slots,
                liveExceptions = snap.exceptions,
                kind = kind,
                remindPersistent = remindPersistent,
                attachments = attachments,
            )
        if (changes.isEmpty()) {
            if (leave) onBack()
            return
        }
        val desc = resources.getString(if (origin == null) R.string.add_course_desc else R.string.edit_course_desc, name.trim())
        val changeSet = ChangeSet(Ids.next(), desc, Source.MANUAL, ms, changes)
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.commit(changeSet, desc)
        if (leave) onBack()
    }

    val defaultRemindSummary = defaultRemindSummary(kind, settings)

    MintEditorScreen(
        title = "",
        dirty = dirty,
        confirmEnabled = !committed && valid && (origin == null || dirty),
        committed = committed,
        guardBack = !showSlotGridPicker,
        onConfirm = { persist(leave = true) },
        onBack = {
            if (!committed && importedDraftAttachment) {
                actions.pruneOrphanAttachments()
            }
            onBack()
        },
        onDiscard = {
            if (!committed) {
                committed = true
                actions.pruneOrphanAttachments()
                onBack()
            }
        },
        deleteTitle = origin?.let { stringResource(R.string.delete_course_title, it.name) },
        onDelete =
            if (origin != null) {
                {
                    if (!committed) {
                        committed = true
                        val desc = resources.getString(R.string.delete_desc, origin.name)
                        val changes =
                            buildList {
                                initialSlots.mapNotNull { it.base }.forEach { b ->
                                    add(Change.Remove(b))
                                    snap.exceptions
                                        .filter { it.deletedAt == null && it.courseId == b.id }
                                        .forEach { add(Change.Remove(it)) }
                                }
                            }
                        val ms = System.currentTimeMillis()
                        val changeSet = ChangeSet(Ids.next(), desc, Source.MANUAL, ms, changes)
                        actions.commit(changeSet, desc)
                        onBack()
                    }
                }
            } else {
                null
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                customColor = customColor,
                onCustomColorChange = { customColor = it },
                nameFocusRequester = nameFocus,
            )

            // ── 第二段：上课时段与提醒 ──
            val showSlotTeacher =
                remember(slots) {
                    slots.mapNotNull { it.teacher?.trim()?.takeIf { t -> t.isNotEmpty() } }.distinct().size > 1
                }
            val remindList = slots.firstOrNull()?.effectiveRemindMinutes.orEmpty()
            val remindValue = formatRemindValue(remindList, remindPersistent, defaultRemindSummary)
            ExpressiveGroup(
                title = stringResource(R.string.course_slots_section),
                trailing = if (slots.size > 1) stringResource(R.string.courses_slots_count, slots.size) else null,
            ) {
                if (slots.size == 1) {
                    val singleSlot = slots.first()
                    item {
                        SlotEditorFields(
                            periods = periods,
                            totalWeeks = totalWeeks,
                            anchorWeek = anchorWeek,
                            slot = singleSlot,
                            showTeacher = false,
                            onChange = { updated -> slots = listOf(updated) },
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                } else {
                    slots.forEach { s ->
                        item {
                            SlotRow(
                                slot = s,
                                color = color,
                                customColor = customColor,
                                clock = clockRange(periods, s.startPeriod, s.endPeriod, s.startTime, s.endTime),
                                showTeacher = showSlotTeacher,
                                onOpen = { openSlot = s.id },
                            )
                        }
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .mintClickable(pressedScale = 0.98f) { showSlotGridPicker = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.DateRange, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.course_pick_slots_on_grid),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .mintClickable(pressedScale = 0.98f) { addSlot() }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.course_add_slot),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item {
                    ValueRow(
                        label = stringResource(if (kind == EventKind.EXAM) R.string.remind_exams else R.string.remind_courses),
                        value = remindValue,
                        onClick = { remindDlg = true },
                        valueColor = if (remindList.isNotEmpty() || remindPersistent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            CourseConflictPreview(preview)

            // ── 第三段：教师与备注 ──
            ExpressiveGroup(title = stringResource(R.string.course_info_section)) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TonalField(
                            label = stringResource(R.string.label_teacher),
                            value = teacher,
                            onChange = { next ->
                                teacher = next
                                slots = slots.map { s -> s.copy(teacher = next) }
                            },
                            placeholder = stringResource(R.string.course_teacher_placeholder),
                        )
                        TonalField(
                            label = stringResource(R.string.label_note),
                            value = note,
                            onChange = { note = it },
                            singleLine = false,
                            minLines = 2,
                            placeholder = stringResource(R.string.course_note_placeholder),
                        )
                        Text(
                            text = stringResource(R.string.course_attachments),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = pickImage,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.course_attachment_add_image))
                            }
                            FilledTonalButton(
                                onClick = pickFile,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.course_attachment_add_file))
                            }
                        }
                        if (attachments.isNotEmpty()) {
                            AttachmentEditor(
                                items = attachments,
                                onChange = { attachments = it },
                                deleteFileOnRemove = false,
                            )
                        }
                    }
                }
            }

            if (origin != null) {
                CourseExceptionsSection(
                    snap = snap,
                    semesterId = sem.id,
                    course = origin,
                )
                val related =
                    remember(snap.tasks, snap.courses, origin) {
                        TaskLogic.forCourse(snap.tasks, snap.courses, origin)
                    }
                ExpressiveGroup(
                    title = stringResource(R.string.course_todos),
                    trailing = related.size.takeIf { it > 0 }?.toString(),
                ) {
                    related.forEach { t ->
                        item {
                            TodoLine(t, snap, LocalDateTime.now(), Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        }
                    }
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f) { nav.push(Route.TodoEdit(courseId = origin.id)) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.course_todos_add),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }

    val editingPending = pendingNewSlot
    val editingSlot = editingPending ?: openSlot?.let { key -> slots.firstOrNull { it.id == key } }
    if (openSlot != null && editingSlot == null) {
        openSlot = null
    }
    if (editingSlot != null) {
        SlotEditorSheet(
            periods = periods,
            totalWeeks = totalWeeks,
            anchorWeek = anchorWeek,
            slot = editingSlot,
            showTeacher = slots.size > 1,
            onChange = { updated ->
                val nextSlots =
                    if (editingPending != null) {
                        pendingNewSlot = null
                        slots + updated
                    } else {
                        slots.map { if (it.id == editingSlot.id) updated else it }
                    }
                slots = nextSlots
                teacher =
                    nextSlots
                        .mapNotNull { it.teacher?.trim()?.takeIf { t -> t.isNotEmpty() } }
                        .distinct()
                        .joinToString("、")
            },
            onDismiss = {
                if (editingPending != null) {
                    pendingNewSlot = null
                } else {
                    openSlot = null
                }
            },
            onDelete =
                if (editingPending == null && slots.size > 1) {
                    {
                        val nextSlots = slots.filterNot { it.id == editingSlot.id }
                        slots = nextSlots
                        teacher =
                            nextSlots
                                .mapNotNull { it.teacher?.trim()?.takeIf { t -> t.isNotEmpty() } }
                                .distinct()
                                .joinToString("、")
                        openSlot = null
                    }
                } else {
                    null
                },
        )
    }

    if (remindDlg) {
        RemindPickDialog(
            initial = slots.firstOrNull()?.effectiveRemindMinutes.orEmpty(),
            hasTime = true,
            initialPersistent = remindPersistent,
            onDismiss = { remindDlg = false },
            noneLabel = defaultRemindSummary,
            showPersistent = true,
        ) { list, persistent ->
            slots = slots.map { it.copy(remindMinutes = list.firstOrNull(), remindMinutesList = list) }
            remindPersistent = persistent
            remindDlg = false
        }
    }

    if (showSlotGridPicker) {
        val ownCourseIds =
            remember(initialSlots) {
                initialSlots.mapNotNull { it.base?.id }.toSet()
            }
        val otherCourses =
            remember(snap.courses, sem.id, ownCourseIds) {
                snap.courses.filter { it.deletedAt == null && it.semesterId == sem.id && it.id !in ownCourseIds }
            }
        val lastSlot = slots.lastOrNull()
        CourseSlotGridPicker(
            courseName = name,
            kind = kind,
            colorIndex = color,
            customColor = customColor,
            sem = sem,
            currentWeek = currentWeek,
            initialFocusWeek = initialWeek ?: currentWeek,
            existingOtherCourses = otherCourses,
            initialSlots = slots,
            defaultRoom = lastSlot?.room ?: initialRoom.orEmpty(),
            defaultTeacher = lastSlot?.teacher ?: teacher,
            defaultRemindMinutes = lastSlot?.effectiveRemindMinutes?.firstOrNull(),
            defaultRemindList = lastSlot?.effectiveRemindMinutes.orEmpty(),
            onConfirm = { picked ->
                slots = picked
                showSlotGridPicker = false
            },
            onDismiss = { showSlotGridPicker = false },
        )
    }
}

/** 一条时段：植物色竖条 + 「周X 第A–B节 · 第N周」+ 等宽钟点 / 教室 + 右箭头。 */
@Composable
private fun SlotRow(
    slot: SlotDraft,
    color: Int,
    customColor: Int? = null,
    clock: String,
    showTeacher: Boolean = false,
    onOpen: () -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .mintClickable(pressedScale = 0.98f, onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(colors.resolveFg(color, customColor)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    R.string.course_line,
                    ctx.weekdayShort(slot.dayOfWeek),
                    slot.startPeriod,
                    slot.endPeriod,
                    WeekSets.format(slot.weeks),
                ),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val parts =
                listOfNotNull(
                    clock.takeIf { it.isNotEmpty() },
                    ctx.formatRooms(slot.room).takeIf { it.isNotEmpty() },
                    slot.teacher?.trim()?.takeIf { showTeacher && it.isNotEmpty() },
                )
            val sub = parts.joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * 单个时段的平铺编辑控件：星期胶囊 → 单一 6×2 节次区间网格（一点起点、二点终点）→ 教室（可选教师）→ 极简周次轨道。
 * 单时段课程直接内嵌于页面，多时段课程复用于 [SlotEditorSheet]。
 */
@Composable
private fun SlotEditorFields(
    periods: List<PeriodTime>,
    totalWeeks: Int,
    anchorWeek: Int,
    slot: SlotDraft,
    showTeacher: Boolean,
    onChange: (SlotDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WeekdaySelector(
            selectedDay = slot.dayOfWeek,
            onSelect = { d -> onChange(slot.copy(dayOfWeek = d)) },
        )

        PeriodRangeGrid(
            periods = periods,
            startPeriod = slot.startPeriod,
            endPeriod = slot.endPeriod,
            resetKey = slot.id,
            onRangeChange = { sp, ep ->
                onChange(slot.copy(startPeriod = sp, endPeriod = ep, startTime = null, endTime = null))
            },
            startTime = slot.startTime,
            endTime = slot.endTime,
        )

        // 教室（以及多时段模式下的分时段教师）
        TonalField(
            label = stringResource(R.string.label_room),
            value = slot.room,
            onChange = { onChange(slot.copy(room = it)) },
        )
        if (showTeacher) {
            TonalField(
                label = stringResource(R.string.label_teacher),
                value = slot.teacher.orEmpty(),
                onChange = { onChange(slot.copy(teacher = it)) },
                placeholder = stringResource(R.string.course_teacher_placeholder),
            )
        }

        CourseWeekPicker(
            selectedWeeks = slot.weeks,
            totalWeeks = totalWeeks,
            anchorWeek = anchorWeek,
            onChange = { onChange(slot.copy(weeks = it)) },
        )
    }
}

/**
 * 时段编辑抽屉：星期胶囊 → 单一 6×2 节次区间网格（一点起点、二点终点）→ 教室 → 极简周次轨道。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlotEditorSheet(
    periods: List<PeriodTime>,
    totalWeeks: Int,
    slot: SlotDraft,
    onChange: (SlotDraft) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    anchorWeek: Int = 1,
    showTeacher: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    var draft by remember(slot) { mutableStateOf(slot) }
    var showDiscardConfirm by remember(slot) { mutableStateOf(false) }
    val isDirty =
        isSlotEditorDraftDirty(
            current =
                SlotEditorFormSnapshot(
                    dayOfWeek = draft.dayOfWeek,
                    startPeriod = draft.startPeriod,
                    endPeriod = draft.endPeriod,
                    weeks = draft.weeks,
                    room = draft.room,
                    teacher = draft.teacher,
                    startTime = draft.startTime,
                    endTime = draft.endTime,
                ),
            baseline =
                SlotEditorFormSnapshot(
                    dayOfWeek = slot.dayOfWeek,
                    startPeriod = slot.startPeriod,
                    endPeriod = slot.endPeriod,
                    weeks = slot.weeks,
                    room = slot.room,
                    teacher = slot.teacher,
                    startTime = slot.startTime,
                    endTime = slot.endTime,
                ),
        )

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.course_slot_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
            )

            Spacer(Modifier.height(12.dp))
            SlotEditorFields(
                periods = periods,
                totalWeeks = totalWeeks,
                anchorWeek = anchorWeek,
                slot = draft,
                showTeacher = showTeacher,
                onChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(16.dp))
            Button(
                enabled = draft.weeks.isNotEmpty(),
                onClick = {
                    onChange(draft)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.ok))
            }
            if (onDelete != null) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
                ) {
                    Text(stringResource(R.string.course_slot_delete))
                }
            }
        }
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

/** 8 组植物课表色 + 可选自定义取色器：选中时描同色系深色边并落一个勾。 */
@Composable
fun ColorPicker(
    selected: Int,
    onSelect: (Int) -> Unit,
    customColor: Int? = null,
    onCustomColorChange: ((Int?) -> Unit)? = null,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val showCustom = onCustomColorChange != null
    val swatchSize = if (showCustom) 30.dp else 36.dp
    var showCustomDialog by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (showCustom) 2.dp else 4.dp),
    ) {
        for (i in 0 until 8) {
            val sel = customColor == null && i == selected
            val ring by animateColorAsState(
                if (sel) colors.fg(i) else Color.Transparent,
                MintTheme.effects(),
                label = "color-ring",
            )
            val name = stringResource(R.string.color_n, i + 1)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, selected = sel) {
                        onSelect(i)
                        onCustomColorChange?.invoke(null)
                    }.semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(swatchSize)
                        .clip(CircleShape)
                        .background(colors.bg(i))
                        .border(2.dp, ring, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (sel) Icon(Icons.Rounded.Check, null, tint = colors.fg(i), modifier = Modifier.size(16.dp))
                }
            }
        }
        if (showCustom) {
            val customSel = customColor != null
            val customBg = if (customSel) colors.resolveBg(selected, customColor) else scheme.surfaceContainerHigh
            val customFg = if (customSel) colors.resolveFg(selected, customColor) else scheme.onSurfaceVariant
            val customRing by animateColorAsState(
                if (customSel) customFg else scheme.outlineVariant,
                MintTheme.effects(),
                label = "custom-color-ring",
            )
            val customDesc = stringResource(R.string.course_custom_color)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = customSel) {
                        showCustomDialog = true
                    }.semantics { contentDescription = customDesc },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(swatchSize)
                        .clip(CircleShape)
                        .background(customBg)
                        .border(if (customSel) 2.dp else 1.dp, customRing, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (customSel) Icons.Rounded.Check else Icons.Rounded.Palette,
                        null,
                        tint = customFg,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
    if (showCustomDialog && onCustomColorChange != null) {
        val initialArgb =
            Course.normalizeCustomColor(customColor)
                ?: colors.fg(selected).toArgb()
        CourseCustomColorDialog(
            initialArgb = initialArgb,
            fallbackColorIndex = selected,
            onDismiss = { showCustomDialog = false },
            onConfirm = { picked ->
                onCustomColorChange(Course.normalizeCustomColor(picked))
                showCustomDialog = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseCustomColorDialog(
    initialArgb: Int,
    fallbackColorIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val initOpaque = initialArgb or 0xFF000000.toInt()
    val hsvInit = remember(initOpaque) { FloatArray(3).also { android.graphics.Color.colorToHSV(initOpaque, it) } }
    val hueState = remember(initOpaque) { SliderState(value = hsvInit[0], trackRange = 0f..360f) }
    val satState = remember(initOpaque) { SliderState(value = hsvInit[1], trackRange = 0f..1f) }
    val valueState = remember(initOpaque) { SliderState(value = hsvInit[2], trackRange = 0f..1f) }
    var hexText by remember(initOpaque) { mutableStateOf(String.format("#%06X", 0xFFFFFF and initOpaque)) }

    fun syncFromArgb(argb: Int) {
        val opaque = argb or 0xFF000000.toInt()
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(opaque, it) }
        hueState.value = hsv[0]
        satState.value = hsv[1]
        valueState.value = hsv[2]
        hexText = String.format("#%06X", 0xFFFFFF and opaque)
    }

    fun syncHexFromSliders() {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hueState.value, satState.value, valueState.value))
        hexText = String.format("#%06X", 0xFFFFFF and argb)
    }

    val parsedHex =
        Regex("^#?([0-9A-Fa-f]{6})$")
            .find(hexText.trim())
            ?.groupValues
            ?.get(1)
            ?.toInt(16)
            ?.or(0xFF000000.toInt())
    val activeArgb =
        parsedHex ?: (android.graphics.Color.HSVToColor(floatArrayOf(hueState.value, satState.value, valueState.value)) or 0xFF000000.toInt())
    val previewBg = colors.resolveBg(fallbackColorIndex, activeArgb)
    val previewFg = colors.resolveFg(fallbackColorIndex, activeArgb)

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.course_custom_color)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 课表卡片即时预览（展示深浅色自适应后的真实底色与字色）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(previewBg)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.course_custom_color_preview_title),
                            style = typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewFg,
                        )
                        Text(
                            stringResource(R.string.course_custom_color_preview_meta),
                            style = typography.bodySmall,
                            color = previewFg.copy(alpha = 0.8f),
                        )
                    }
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(activeArgb))
                            .border(1.dp, previewFg.copy(alpha = 0.4f), CircleShape),
                    )
                }

                // 扩展预设色板（2 行 × 6 色）
                Text(
                    stringResource(R.string.course_custom_color_presets),
                    style = typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExtendedCourseColorPresets.chunked(6).forEach { rowPresets ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowPresets.forEach { presetArgb ->
                                val presetSel = (activeArgb and 0xFFFFFF) == (presetArgb and 0xFFFFFF)
                                val presetBg = colors.resolveBg(fallbackColorIndex, presetArgb)
                                val presetFg = colors.resolveFg(fallbackColorIndex, presetArgb)
                                val hexLabel = String.format("#%06X", 0xFFFFFF and presetArgb)
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .mintClickable(pressedScale = 0.94f, role = Role.RadioButton, selected = presetSel) {
                                            syncFromArgb(presetArgb)
                                        }.semantics { contentDescription = hexLabel },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(presetBg)
                                            .border(
                                                if (presetSel) 2.dp else 1.dp,
                                                if (presetSel) presetFg else scheme.outlineVariant,
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (presetSel) {
                                            Icon(Icons.Rounded.Check, null, tint = presetFg, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // HSV 滑块微调
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.theme_hue), style = typography.bodySmall, color = scheme.onSurfaceVariant)
                    Slider(
                        state = hueState,
                        onValueChange = {
                            hueState.value = it
                            syncHexFromSliders()
                        },
                    )
                    Text(stringResource(R.string.theme_saturation), style = typography.bodySmall, color = scheme.onSurfaceVariant)
                    Slider(
                        state = satState,
                        onValueChange = {
                            satState.value = it
                            syncHexFromSliders()
                        },
                    )
                    Text(stringResource(R.string.theme_lightness), style = typography.bodySmall, color = scheme.onSurfaceVariant)
                    Slider(
                        state = valueState,
                        onValueChange = {
                            valueState.value = it
                            syncHexFromSliders()
                        },
                    )
                }

                // HEX 精确输入
                TonalField(
                    label = stringResource(R.string.theme_hex),
                    value = hexText,
                    onChange = { raw ->
                        val cleaned = raw.filter { it == '#' || it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }.take(7)
                        hexText = cleaned
                        val maybe =
                            Regex("^#?([0-9A-Fa-f]{6})$")
                                .find(cleaned)
                                ?.groupValues
                                ?.get(1)
                                ?.toInt(16)
                                ?.or(0xFF000000.toInt())
                        if (maybe != null) {
                            val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(maybe, it) }
                            hueState.value = hsv[0]
                            satState.value = hsv[1]
                            valueState.value = hsv[2]
                        }
                    },
                    isError = parsedHex == null,
                    supporting = if (parsedHex == null) stringResource(R.string.theme_hex_invalid) else null,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsedHex != null,
                onClick = { onConfirm(parsedHex!!) },
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/**
 * 将结构化时段列表 [slots] 与原始时段 [initialSlots] 比对生成最小变更列表：
 * 保留分时段独立教室与提醒，并自动清理被移除周次或整条被删时段上的悬空 [app.goke.core.model.CourseException]。
 */
internal fun buildSlotChanges(
    semesterId: String,
    name: String,
    teacher: String,
    colorIndex: Int,
    note: String,
    initialSlots: List<SlotDraft>,
    slots: List<SlotDraft>,
    liveExceptions: List<app.goke.core.model.CourseException>,
    kind: EventKind = EventKind.NORMAL,
    remindPersistent: Boolean = false,
    attachments: List<Attachment> = emptyList(),
    customColor: Int? = null,
): List<Change> {
    val n = name.trim()
    val t = teacher.trim()
    val nt = note.trim()
    val normalizedCustomColor = Course.normalizeCustomColor(customColor)
    val changes = mutableListOf<Change>()
    val kept = mutableSetOf<String>()

    fun materializeSlot(s: SlotDraft): Course? {
        if (s.weeks.isEmpty()) return null
        val r = s.room.trim()
        val slotTeacher = s.teacher?.trim() ?: t
        val b = s.base
        return if (b != null) {
            val candidate =
                b.copy(
                    name = n,
                    teacher = slotTeacher,
                    room = r,
                    dayOfWeek = s.dayOfWeek,
                    startPeriod = s.startPeriod,
                    endPeriod = s.endPeriod,
                    weeks = s.weeks,
                    colorIndex = colorIndex,
                    customColor = normalizedCustomColor,
                    remindMinutes = s.effectiveRemindMinutes.firstOrNull(),
                    remindMinutesList = s.effectiveRemindMinutes,
                    note = nt,
                    attachments = attachments,
                    kind = kind,
                    remindPersistent = remindPersistent,
                    startTime = s.startTime,
                    endTime = s.endTime,
                )
            val markUserModified =
                b.userModified || (b.source == Source.IMPORT && JxfwSync.hasAcademicFieldDiff(b, candidate))
            if (markUserModified != candidate.userModified) candidate.copy(userModified = markUserModified) else candidate
        } else {
            Course(
                id = s.id,
                semesterId = semesterId,
                name = n,
                teacher = slotTeacher,
                room = r,
                dayOfWeek = s.dayOfWeek,
                startPeriod = s.startPeriod,
                endPeriod = s.endPeriod,
                weeks = s.weeks,
                colorIndex = colorIndex,
                customColor = normalizedCustomColor,
                remindMinutes = s.effectiveRemindMinutes.firstOrNull(),
                remindMinutesList = s.effectiveRemindMinutes,
                note = nt,
                attachments = attachments,
                source = Source.MANUAL,
                kind = kind,
                remindPersistent = remindPersistent,
                startTime = s.startTime,
                endTime = s.endTime,
            )
        }
    }

    slots.forEach { s ->
        val b = s.base
        val c = materializeSlot(s)
        if (b != null) kept += b.id
        when {
            c == null && b != null -> {
                changes += Change.Remove(b)
                liveExceptions.filter { it.deletedAt == null && it.courseId == b.id }.forEach { changes += Change.Remove(it) }
            }

            c != null && b == null -> {
                changes += Change.Add(c)
            }

            c != null && b != null && c.copy(updatedAt = b.updatedAt, deletedAt = b.deletedAt, userId = b.userId) != b -> {
                changes += Change.Modify(b, c)
            }
        }
        if (b != null && c != null) {
            val droppedWeeks = b.weeks - s.weeks
            if (droppedWeeks.isNotEmpty()) {
                liveExceptions
                    .filter { it.deletedAt == null && it.courseId == b.id && it.week in droppedWeeks }
                    .forEach { changes += Change.Remove(it) }
            }
        }
    }

    initialSlots.mapNotNull { it.base }.filterNot { it.id in kept }.forEach { b ->
        changes += Change.Remove(b)
        liveExceptions.filter { it.deletedAt == null && it.courseId == b.id }.forEach { changes += Change.Remove(it) }
    }
    return changes
}
