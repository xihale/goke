package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.jxfw.JxfwException
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DatePickerDlg
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.FieldText
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintEditorScreen
import app.goke.ui.components.MintOverflowMenu
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.Tag
import app.goke.ui.components.TimePickerDlg
import app.goke.ui.components.ValueRow
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.formatRooms
import app.goke.ui.fullDate
import app.goke.ui.hm
import app.goke.ui.icons.ContentCopy
import app.goke.ui.icons.Remove
import app.goke.ui.icons.SwapHoriz
import app.goke.ui.icons.Sync
import app.goke.ui.icons.UploadFile
import app.goke.ui.liveSnapshot
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private data class SemesterEditDraft(
    val name: String,
    val week1Monday: LocalDate,
    val totalWeeks: Int,
    val accentColorIndex: Int?,
    val showWeekendOverride: Boolean?,
)

@Composable
fun EditTimetableScreen(
    onBack: () -> Unit,
    semesterId: String? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    var activeSemesterId by remember(semesterId) { mutableStateOf(semesterId) }
    val sem =
        if (activeSemesterId != null) {
            snap.semesters.firstOrNull { it.id == activeSemesterId && it.deletedAt == null }
        } else {
            snap.currentSemester
        }
    if (sem == null) {
        if (activeSemesterId != null) {
            LaunchedEffect(activeSemesterId) { onBack() }
            return
        }
        CreateSemesterScreen(snap = snap, onBack = onBack)
        return
    }
    val isPrimary = !sem.isReference && snap.currentSemester?.id == sem.id

    var name by remember(sem.id) { mutableStateOf(sem.name) }
    var week1 by remember(sem.id) { mutableStateOf(sem.week1Monday) }
    var total by remember(sem.id) { mutableIntStateOf(sem.totalWeeks) }
    var accentColorIndex by remember(sem.id) { mutableStateOf(sem.accentColorIndex) }
    var weekendOverride by remember(sem.id) { mutableStateOf(sem.showWeekendOverride) }
    var skipDisposeFlush by remember(sem.id) { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var copyDlg by remember { mutableStateOf(false) }
    var switchDlg by remember { mutableStateOf(false) }
    var switchConfirmTarget by remember { mutableStateOf<Semester?>(null) }
    var deleteTarget by remember { mutableStateOf<Semester?>(null) }

    // 离开页面时自动保存学期信息（有改动才写）
    val latest by rememberUpdatedState(
        SemesterEditDraft(
            name = name,
            week1Monday = week1,
            totalWeeks = total,
            accentColorIndex = accentColorIndex,
            showWeekendOverride = weekendOverride,
        ),
    )
    val semNow by rememberUpdatedState(sem)

    fun flushPendingSemesterEdit(): Pair<Snapshot, Semester> {
        val trimmed = name.trim()
        val monday = week1.with(java.time.DayOfWeek.MONDAY)
        val changed =
            trimmed != sem.name ||
                monday != sem.week1Monday ||
                total != sem.totalWeeks ||
                accentColorIndex != sem.accentColorIndex ||
                weekendOverride != sem.showWeekendOverride
        if (trimmed.isNotBlank() && changed) {
            val upd =
                sem.copy(
                    name = trimmed,
                    week1Monday = monday,
                    totalWeeks = total,
                    accentColorIndex = accentColorIndex,
                    showWeekendOverride = weekendOverride,
                )
            val desc = resources.getString(R.string.edit_semester_desc)
            val nowMs = System.currentTimeMillis()
            val cs = Edits.save(snap, upd, desc, nowMs)
            actions.commit(cs, desc)
            skipDisposeFlush = true
            return snap.apply(cs, nowMs) to upd
        }
        return snap to sem
    }

    DisposableEffect(sem.id) {
        onDispose {
            if (skipDisposeFlush) return@onDispose
            val liveSnap =
                app.repo.snapshot.value
                    .live()
            val s = liveSnap.semesters.firstOrNull { it.id == semNow.id && it.deletedAt == null } ?: return@onDispose
            val draft = latest
            val trimmed = draft.name.trim()
            val monday = draft.week1Monday.with(java.time.DayOfWeek.MONDAY)
            val changed =
                trimmed != s.name ||
                    monday != s.week1Monday ||
                    draft.totalWeeks != s.totalWeeks ||
                    draft.accentColorIndex != s.accentColorIndex ||
                    draft.showWeekendOverride != s.showWeekendOverride
            if (trimmed.isNotBlank() && changed) {
                val upd =
                    s.copy(
                        name = trimmed,
                        week1Monday = monday,
                        totalWeeks = draft.totalWeeks,
                        accentColorIndex = draft.accentColorIndex,
                        showWeekendOverride = draft.showWeekendOverride,
                    )
                val desc = resources.getString(R.string.edit_semester_desc)
                actions.commit(Edits.save(liveSnap, upd, desc, System.currentTimeMillis()), desc)
            }
        }
    }

    // 同名课程 = 同一门课的多个时段：按名称聚合成一行，别让 26 条重复排课刷屏
    val groupedCourses =
        remember(snap, sem) {
            snap.courses
                .filter { it.semesterId == sem.id }
                .sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.name }))
                .groupBy { it.name }
                .values
                .toList()
        }

    val weeksNow = ChronoUnit.WEEKS.between(week1.with(java.time.DayOfWeek.MONDAY), LocalDate.now()) + 1
    val weekTrailing =
        when {
            weeksNow < 1 -> stringResource(R.string.semester_not_started)
            weeksNow > total -> stringResource(R.string.semester_ended)
            else -> stringResource(R.string.week_n, weeksNow.toInt())
        }
    val isDefaultPeriods = remember(sem.periods) { sem.periods == GdutPeriods.default }
    val scheduleSummary =
        stringResource(
            R.string.semester_schedule_value,
            stringResource(if (isDefaultPeriods) R.string.semester_schedule_default else R.string.semester_schedule_custom),
            sem.periods.size,
        )

    MintScreen(title = stringResource(R.string.edit_timetable), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!isPrimary) {
                TargetSemesterHeaderBanner(semester = sem.copy(accentColorIndex = accentColorIndex))
            }
            if (!sem.isReference) {
                JxfwSyncCard(sem)
            }

            ExpressiveGroup(
                title = stringResource(R.string.section_semester),
                trailing = weekTrailing,
                trailingColor = MaterialTheme.colorScheme.primary,
            ) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        FieldText(
                            stringResource(R.string.label_semester_name),
                            name,
                            { name = it },
                            isError = name.isBlank(),
                            supporting = if (name.isBlank()) stringResource(R.string.semester_name_required) else null,
                        )
                    }
                }
                item {
                    ValueRow(stringResource(R.string.label_week1_monday), ctx.fullDate(week1), { pickDate = true })
                }
                item {
                    Stepper(stringResource(R.string.label_total_weeks), total, 1, 30, { resources.getString(R.string.week_n_total, it) }) { total = it }
                }
                item {
                    ValueRow(
                        label = stringResource(R.string.semester_schedule_label),
                        value = scheduleSummary,
                        onClick = { nav.push(Route.Periods(semesterId = sem.id)) },
                        valueColor = MaterialTheme.colorScheme.primary,
                    )
                }
                item {
                    SemesterAccentColorPicker(
                        accentColorIndex = accentColorIndex,
                        onSelect = { accentColorIndex = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                item {
                    SemesterWeekendOverridePicker(
                        weekendOverride = weekendOverride,
                        onSelect = { weekendOverride = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            Column(Modifier.padding(top = 4.dp)) {
                SectionLabel(
                    stringResource(R.string.section_courses),
                    trailing = stringResource(R.string.courses_count, groupedCourses.size),
                )
                val courseRowCount = groupedCourses.size + 1
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groupedCourses.forEachIndexed { idx, group ->
                        ExpressiveGroupItem(index = idx, count = courseRowCount) {
                            CourseGroupRow(group) { nav.push(Route.CourseEdit(group.first().id)) }
                        }
                    }
                    ExpressiveGroupItem(index = groupedCourses.size, count = courseRowCount) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f) { nav.push(Route.CourseEdit(null, semesterId = sem.id)) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.new_course),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            ExpressiveGroup(title = stringResource(R.string.section_more)) {
                if (isPrimary && snap.semesters.size > 1) {
                    item {
                        NavRow(
                            stringResource(R.string.semester_switch_title),
                            sem.name,
                            Icons.Rounded.SwapHoriz,
                        ) { switchDlg = true }
                    }
                }
                item {
                    NavRow(
                        stringResource(R.string.import_timetable_file),
                        stringResource(R.string.import_timetable_file_desc),
                        Icons.Rounded.UploadFile,
                    ) { nav.push(Route.Import(null, targetSemesterId = sem.id)) }
                }
                item {
                    NavRow(
                        stringResource(R.string.copy_next_semester),
                        stringResource(R.string.copy_next_semester_desc),
                        Icons.Rounded.ContentCopy,
                    ) { copyDlg = true }
                }
            }
        }
    }

    if (pickDate) DatePickerDlg(week1, { pickDate = false }) { week1 = it.with(java.time.DayOfWeek.MONDAY) }
    if (copyDlg) {
        var newName by remember { mutableStateOf("") }
        var newStart by remember { mutableStateOf(week1.plusWeeks(total.toLong() + 8)) }
        var pick by remember { mutableStateOf(false) }
        MintAlertDialog(
            onDismissRequest = { copyDlg = false },
            title = { Text(stringResource(R.string.copy_next_semester)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FieldText(stringResource(R.string.label_semester_name), newName, { newName = it })
                    ValueRow(stringResource(R.string.label_week1_monday), ctx.fullDate(newStart), { pick = true })
                }
            },
            confirmButton = {
                TextButton(enabled = newName.isNotBlank(), onClick = {
                    val (updatedSnap, baseSem) = flushPendingSemesterEdit()
                    skipDisposeFlush = true
                    actions.commit(
                        Edits.copyToNextSemester(updatedSnap, baseSem, newName.trim(), newStart.with(java.time.DayOfWeek.MONDAY), System.currentTimeMillis(), resources.getString(R.string.copy_semester_desc, newName.trim())),
                        resources.getString(R.string.copied_toast),
                    )
                    copyDlg = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { copyDlg = false }) { Text(stringResource(R.string.cancel)) } },
            shape = RoundedCornerShape(28.dp),
        )
        if (pick) DatePickerDlg(newStart, { pick = false }) { newStart = it }
    }
    if (switchDlg) {
        val allSemesters = remember(snap.semesters) { snap.semesters.sortedByDescending { it.week1Monday } }
        MintBottomSheet(onDismissRequest = { switchDlg = false }) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.semester_switch_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    allSemesters.forEachIndexed { index, target ->
                        val isCur = target.id == snap.currentSemester?.id
                        ExpressiveGroupItem(index = index, count = allSemesters.size) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FlatOptionRow(
                                    label = target.name,
                                    detail = ctx.fullDate(target.week1Monday),
                                    selected = isCur,
                                    onClick = {
                                        if (target.isReference) {
                                            actions.toast(resources.getString(R.string.timetable_reference_primary_blocked))
                                        } else if (!isCur) {
                                            switchDlg = false
                                            switchConfirmTarget = target
                                        } else {
                                            switchDlg = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCur) {
                                    Tag(
                                        stringResource(R.string.semester_current_tag),
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                } else if (target.isReference) {
                                    Tag(
                                        stringResource(R.string.timetable_badge_reference),
                                        MaterialTheme.colorScheme.tertiaryContainer,
                                        MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                                if (allSemesters.size > 1) {
                                    IconButton(onClick = {
                                        switchDlg = false
                                        deleteTarget = target
                                    }) {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            stringResource(R.string.semester_delete),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.width(12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    switchConfirmTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.semester_switch_confirm_title),
            text = stringResource(R.string.semester_switch_confirm_msg, target.name),
            confirm = stringResource(R.string.semester_switch_confirm_action),
            onConfirm = {
                if (!target.isReference) {
                    val (updatedSnap, _) = flushPendingSemesterEdit()
                    skipDisposeFlush = true
                    val nowMs = System.currentTimeMillis()
                    val changes =
                        updatedSnap.semesters.mapNotNull { s ->
                            val want = s.id == target.id
                            if (s.isCurrent != want) Change.Modify(s, s.copy(isCurrent = want)) else null
                        }
                    if (changes.isNotEmpty()) {
                        val desc = resources.getString(R.string.semester_switched_toast, target.name)
                        actions.commit(ChangeSet(Ids.next(), desc, Source.MANUAL, nowMs, changes), desc)
                    }
                    if (activeSemesterId != null) {
                        activeSemesterId = target.id
                    }
                }
                switchConfirmTarget = null
            },
            onDismiss = { switchConfirmTarget = null },
        )
    }
    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.semester_delete),
            text = stringResource(R.string.semester_delete_confirm, target.name),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                if (target.id == sem.id) skipDisposeFlush = true
                val nowMs = System.currentTimeMillis()
                val changes = mutableListOf<Change>(Change.Remove(target))
                val targetCourses = snap.courses.filter { it.semesterId == target.id }
                val targetCourseIds = targetCourses.map { it.id }.toSet()
                targetCourses.forEach { changes += Change.Remove(it) }
                snap.exceptions.filter { it.courseId in targetCourseIds }.forEach { changes += Change.Remove(it) }
                if (target.isCurrent && !target.isReference) {
                    val nextCurrent = snap.semesters.filter { it.id != target.id && !it.isReference }.maxByOrNull { it.week1Monday }
                    if (nextCurrent != null && !nextCurrent.isCurrent) {
                        changes += Change.Modify(nextCurrent, nextCurrent.copy(isCurrent = true))
                    }
                }
                val desc = resources.getString(R.string.semester_deleted_toast, target.name)
                actions.commit(ChangeSet(Ids.next(), desc, Source.MANUAL, nowMs, changes), desc)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
            danger = true,
        )
    }
}

@Composable
private fun CreateSemesterScreen(
    snap: Snapshot,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val defaultName = stringResource(R.string.semester_create_default_name)
    val initialWeek1 = remember { LocalDate.now().with(java.time.DayOfWeek.MONDAY) }
    var name by remember { mutableStateOf(defaultName) }
    var week1 by remember { mutableStateOf(initialWeek1) }
    var total by remember { mutableIntStateOf(18) }
    var pickDate by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val dirty = name != defaultName || week1 != initialWeek1 || total != 18

    MintEditorScreen(
        title = stringResource(R.string.semester_create_title),
        dirty = dirty,
        confirmEnabled = !submitted && name.isNotBlank(),
        confirmLabel = stringResource(R.string.semester_create_action),
        committed = submitted,
        onConfirm = {
            if (submitted) return@MintEditorScreen
            submitted = true
            val created =
                Semester(
                    id = Ids.next(),
                    name = name.trim(),
                    week1Monday = week1.with(java.time.DayOfWeek.MONDAY),
                    totalWeeks = total,
                    periods = GdutPeriods.default,
                    isCurrent = true,
                )
            val desc = resources.getString(R.string.semester_create_title)
            actions.commit(Edits.save(snap, created, desc, System.currentTimeMillis()), desc)
        },
        onBack = onBack,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveGroup(title = stringResource(R.string.section_semester)) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        FieldText(
                            stringResource(R.string.label_semester_name),
                            name,
                            { name = it },
                            isError = name.isBlank(),
                            supporting = if (name.isBlank()) stringResource(R.string.semester_name_required) else null,
                        )
                    }
                }
                item {
                    ValueRow(stringResource(R.string.label_week1_monday), ctx.fullDate(week1), { pickDate = true })
                }
                item {
                    Stepper(stringResource(R.string.label_total_weeks), total, 1, 30, { resources.getString(R.string.week_n_total, it) }) { total = it }
                }
            }
        }
    }
    if (pickDate) DatePickerDlg(week1, { pickDate = false }) { week1 = it.with(java.time.DayOfWeek.MONDAY) }
}

/**
 * 教务同步入口卡：未登录时一句说明 + 登录键；已登录时学号 / 学期 + 立即同步。
 * 教务是广工的第一公民，所以它排在学期设置之上。
 */
@Composable
private fun JxfwSyncCard(sem: Semester) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val state by app.jxfw.state.collectAsStateWithLifecycle()
    val captchaUsername = state.username?.trim().orEmpty()
    var triggerCaptcha: (() -> Unit)? = null

    fun runFullSync(allowAutoCaptcha: Boolean) {
        scope.launch {
            try {
                app.jxfw.fullSync(termCode = sem.academicTerm)
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(resources.getString(R.string.jxfw_done_toast))
            } catch (e: JxfwException) {
                if (e.kind == JxfwException.Kind.CAPTCHA && allowAutoCaptcha && captchaUsername.isNotEmpty()) {
                    triggerCaptcha?.invoke()
                }
            }
        }
    }

    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = captchaUsername,
            scope = scope,
            onRetry = { runFullSync(allowAutoCaptcha = false) },
        )
    triggerCaptcha = captchaRecovery::start
    val onStartCaptcha: (() -> Unit)? = if (captchaUsername.isNotEmpty()) captchaRecovery::start else null

    MintCard(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Sync, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.jxfw_card_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        if (!state.loggedIn) {
            Text(
                stringResource(R.string.jxfw_card_unbound_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = { nav.push(Route.Jxfw()) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.jxfw_card_bind_action))
            }
        } else {
            val termText = (sem.academicTerm ?: state.term)?.let { jxfwTermLabel(ctx, it) } ?: sem.name
            Text(
                stringResource(R.string.jxfw_card_bound_meta, state.username.orEmpty(), termText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            var lastProgress by remember { mutableStateOf("") }
            state.progress?.let { lastProgress = it }
            AnimatedVisibility(
                visible = state.busy && state.progress != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
            ) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        state.progress ?: lastProgress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val hasError = !state.lastError.isNullOrBlank() || state.lastErrorKind != null
            var lastErrorSnapshot by remember { mutableStateOf<Pair<JxfwException.Kind?, String?>?>(null) }
            if (hasError) {
                lastErrorSnapshot = state.lastErrorKind to state.lastError
            }
            AnimatedVisibility(
                visible = hasError,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
            ) {
                val (errorKind, errorRaw) =
                    if (hasError) {
                        state.lastErrorKind to state.lastError
                    } else {
                        lastErrorSnapshot ?: (null to null)
                    }
                Column(Modifier.padding(top = 6.dp)) {
                    JxfwErrorGuidance(
                        kind = errorKind,
                        raw = errorRaw,
                        onRetry =
                            if (!state.busy) {
                                { runFullSync(allowAutoCaptcha = true) }
                            } else {
                                null
                            },
                        retryEnabled = !state.busy,
                        onStartCaptcha = onStartCaptcha,
                        onPortalSelfCheck = {
                            app.portalChecker.requestAutoCheckOnNextOpen()
                            nav.push(Route.Reliability)
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    enabled = !state.busy,
                    onClick = { runFullSync(allowAutoCaptcha = true) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.jxfw_card_sync_now))
                }
                TextButton(onClick = { nav.push(Route.Jxfw()) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.jxfw_title))
                }
            }
        }
    }

    JxfwCaptchaRecoveryHost(captchaRecovery)
}

/** 一门课一行：植物色竖条 + 课名 + 时段摘要（多时段折叠成「前两个 · N 个时段」）+ 教室 + 右箭头。 */
@Composable
private fun CourseGroupRow(
    group: List<Course>,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val first = group.first()
    val rooms = group.map { it.room }.filter { it.isNotBlank() }.distinct()

    fun line(c: Course): String {
        val base = resources.getString(R.string.course_line, ctx.weekdayShort(c.dayOfWeek), c.startPeriod, c.endPeriod, WeekSets.format(c.weeks))
        val st = c.startTime
        val et = c.endTime
        return if (st != null && et != null) "$base ${st.hm()}–${et.hm()}" else base
    }

    val summary =
        buildString {
            append(group.take(2).joinToString(" · ") { line(it) })
            if (group.size > 2) append(" · ").append(resources.getString(R.string.courses_slots_count, group.size))
            if (rooms.isNotEmpty()) {
                val folded = ctx.formatRooms(rooms.joinToString(" / "))
                if (folded.isNotEmpty()) append(" · ").append(folded)
            }
        }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(MintTheme.colors.resolveFg(first.colorIndex, first.customColor)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(first.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun PeriodsScreen(
    onBack: () -> Unit,
    semesterId: String? = null,
) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val sem =
        if (semesterId != null) {
            snap.semesters.firstOrNull { it.id == semesterId && it.deletedAt == null }
        } else {
            snap.currentSemester
        }
    if (sem == null) {
        LaunchedEffect(semesterId) { onBack() }
        return
    }
    val isPrimary = snap.currentSemester?.id == sem.id
    var periods by remember(sem.id) { mutableStateOf(sem.periods.sortedBy { it.index }) }
    var editing by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var menu by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(periods)
    val semNow by rememberUpdatedState(sem)
    DisposableEffect(sem.id) {
        onDispose {
            val liveSnap =
                app.repo.snapshot.value
                    .live()
            val s = liveSnap.semesters.firstOrNull { it.id == semNow.id && it.deletedAt == null } ?: return@onDispose
            val next = latest
            if (next != s.periods) {
                val desc = resources.getString(R.string.edit_periods_op)
                actions.commit(Edits.save(liveSnap, s.copy(periods = next), desc, System.currentTimeMillis()), desc)
            }
        }
    }

    MintScreen(
        title = stringResource(R.string.edit_periods),
        onBack = onBack,
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options)) }
                MintOverflowMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reset_default)) },
                        onClick = {
                            menu = false
                            periods = GdutPeriods.default
                        },
                    )
                }
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            if (!isPrimary) {
                TargetSemesterHeaderBanner(
                    semester = sem,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            val indexedPeriods = periods.mapIndexed { i, p -> i to p }
            val periodGroups =
                listOf(
                    stringResource(R.string.periods_morning) to indexedPeriods.filter { it.second.index <= 4 },
                    stringResource(R.string.periods_afternoon) to indexedPeriods.filter { it.second.index in 5..9 },
                    stringResource(R.string.periods_evening) to indexedPeriods.filter { it.second.index >= 10 },
                ).filter { it.second.isNotEmpty() }
            periodGroups.forEach { (title, group) ->
                ExpressiveGroup(
                    title = title,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    group.forEach { (i, p) ->
                        item {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.period_n, p.index),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                                )
                                TimeTap(p.start.hm()) { editing = i to true }
                                Text(
                                    "–",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp),
                                )
                                TimeTap(p.end.hm()) { editing = i to false }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (periods.size < 16) {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                val last = periods.last()
                                periods = periods + PeriodTime(last.index + 1, last.end.plusMinutes(5), last.end.plusMinutes(50))
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.add_period),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (periods.size > 1) {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                periods = periods.dropLast(1)
                            }.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Remove, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.remove_last_period),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
    editing?.let { (i, isStart) ->
        val p = periods[i]
        TimePickerDlg(if (isStart) p.start else p.end, { editing = null }) { t ->
            val updated = if (isStart) p.copy(start = t) else p.copy(end = t)
            if (!updated.start.isBefore(updated.end)) {
                actions.toast(resources.getString(R.string.period_time_invalid))
            } else {
                periods = periods.toMutableList().also { it[i] = updated }
            }
        }
    }
}

@Composable
private fun TimeTap(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
            .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun TargetSemesterHeaderBanner(
    semester: Semester,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val isRef = semester.isReference
    val containerColor = if (isRef) scheme.tertiaryContainer.copy(alpha = 0.65f) else scheme.secondaryContainer.copy(alpha = 0.65f)
    val badgeBg = if (isRef) scheme.tertiary else scheme.secondary
    val badgeFg = if (isRef) scheme.onTertiary else scheme.onSecondary
    val accentColor = semester.accentColorIndex?.let { MintTheme.colors.fg(it) }

    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (accentColor != null) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
        }
        Tag(
            text = stringResource(if (isRef) R.string.timetable_badge_reference else R.string.timetable_badge_archive),
            bg = badgeBg,
            fg = badgeFg,
        )
        Text(
            text = semester.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
