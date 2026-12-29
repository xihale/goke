package app.goke.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.ui.LocalActions
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CreateTimetableFormSnapshot
import app.goke.ui.components.DatePickerDlg
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.FieldText
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintOverflowMenu
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.Tag
import app.goke.ui.components.ValueRow
import app.goke.ui.components.isCreateTimetableDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.fullDate
import app.goke.ui.icons.SwapHoriz
import app.goke.ui.theme.MintTheme
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * 浏览非主课表时常驻的紧凑状态横幅：展示参考/往期徽标、课表名称与一键「返回主课表」。
 */
@Composable
internal fun TimetableViewingBanner(
    semester: Semester,
    hasPrimary: Boolean,
    onOpenSwitcher: () -> Unit,
    onReturnToPrimary: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isRef = semester.isReference
    val containerColor = if (isRef) scheme.tertiaryContainer.copy(alpha = 0.65f) else scheme.secondaryContainer.copy(alpha = 0.65f)
    val badgeBg = if (isRef) scheme.tertiary else scheme.secondary
    val badgeFg = if (isRef) scheme.onTertiary else scheme.onSecondary
    val accentColor = semester.accentColorIndex?.let { MintTheme.colors.fg(it) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .mintClickable(pressedScale = 0.99f, role = Role.Button, onClick = onOpenSwitcher)
            .padding(horizontal = 10.dp, vertical = 7.dp),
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
        if (hasPrimary) {
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onReturnToPrimary),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .heightIn(min = 30.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.surface)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.timetable_return_primary),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 顶部课表切换抽屉：展示主课表、往期与参考课表，点按仅切换本地浏览态，不改全局 `isCurrent`。
 * 支持显式「设为主课表」（仅非参考课表且需二次确认）、参考/个人转换、新建课表与删除。
 */
@Composable
internal fun TimetableSwitcherSheet(
    visible: Boolean,
    snap: Snapshot,
    primarySemester: Semester?,
    viewedSemester: Semester,
    onSelect: (Semester) -> Unit,
    onCreatedAndSelect: (Semester) -> Unit,
    onEditSemester: (Semester) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val scheme = MaterialTheme.colorScheme

    var promoteTarget by remember { mutableStateOf<Semester?>(null) }
    var deleteTarget by remember { mutableStateOf<Semester?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val sortedSemesters =
        remember(snap.semesters, primarySemester?.id) {
            snap.semesters
                .filter { it.deletedAt == null }
                .sortedWith(
                    compareByDescending<Semester> { it.id == primarySemester?.id }
                        .thenBy { it.isReference }
                        .thenByDescending { it.week1Monday },
                )
        }
    val courseCountsBySem =
        remember(snap.courses) {
            snap.courses
                .filter { it.deletedAt == null }
                .groupBy { it.semesterId }
                .mapValues { (_, list) -> list.map { it.name }.distinct().size }
        }

    if (visible) {
        MintBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.timetable_switcher_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(R.string.timetable_switcher_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    FilledTonalButton(
                        onClick = { showCreateDialog = true },
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.timetable_create_new_action), maxLines = 1)
                    }
                }

                Spacer(Modifier.height(12.dp))

                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sortedSemesters.forEach { target ->
                        val isPrimary = target.id == primarySemester?.id
                        val isViewed = target.id == viewedSemester.id
                        val courseCount = courseCountsBySem[target.id] ?: 0
                        val accentColor = target.accentColorIndex?.let { MintTheme.colors.fg(it) }
                        var rowMenuOpen by remember(target.id) { mutableStateOf(false) }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isViewed) {
                                        scheme.primaryContainer.copy(alpha = 0.5f)
                                    } else {
                                        scheme.surfaceContainerLow
                                    },
                                ).mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                    onSelect(target)
                                }.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        accentColor
                                            ?: if (isPrimary) {
                                                scheme.primary
                                            } else if (target.isReference) {
                                                scheme.tertiary
                                            } else {
                                                scheme.outline
                                            },
                                    ),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = target.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isViewed || isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    when {
                                        isPrimary -> {
                                            Tag(
                                                stringResource(R.string.timetable_badge_primary),
                                                scheme.primaryContainer,
                                                scheme.onPrimaryContainer,
                                            )
                                        }

                                        target.isReference -> {
                                            Tag(
                                                stringResource(R.string.timetable_badge_reference),
                                                scheme.tertiaryContainer,
                                                scheme.onTertiaryContainer,
                                            )
                                        }

                                        else -> {
                                            Tag(
                                                stringResource(R.string.timetable_badge_archive),
                                                scheme.secondaryContainer,
                                                scheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text =
                                        stringResource(
                                            R.string.timetable_switcher_meta,
                                            ctx.fullDate(target.week1Monday),
                                            target.totalWeeks,
                                            courseCount,
                                        ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isViewed) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Box {
                                IconButton(onClick = { rowMenuOpen = true }) {
                                    Icon(
                                        Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.more_options),
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                MintOverflowMenu(
                                    expanded = rowMenuOpen,
                                    onDismissRequest = { rowMenuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.edit_timetable)) },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                        onClick = {
                                            rowMenuOpen = false
                                            onEditSemester(target)
                                        },
                                    )
                                    if (!isPrimary && !target.isReference) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_set_primary_action)) },
                                            leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                                            onClick = {
                                                rowMenuOpen = false
                                                promoteTarget = target
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_mark_reference_action)) },
                                            onClick = {
                                                rowMenuOpen = false
                                                val updated = target.copy(isReference = true, isCurrent = false)
                                                val desc = resources.getString(R.string.timetable_mark_reference_toast, target.name)
                                                actions.commit(
                                                    Edits.save(snap, updated, desc, System.currentTimeMillis()),
                                                    desc,
                                                )
                                            },
                                        )
                                    }
                                    if (target.isReference) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_convert_personal_action)) },
                                            onClick = {
                                                rowMenuOpen = false
                                                val updated = target.copy(isReference = false)
                                                val desc = resources.getString(R.string.timetable_convert_personal_toast, target.name)
                                                actions.commit(
                                                    Edits.save(snap, updated, desc, System.currentTimeMillis()),
                                                    desc,
                                                )
                                            },
                                        )
                                    }
                                    if (sortedSemesters.size > 1) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.semester_delete)) },
                                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                            onClick = {
                                                rowMenuOpen = false
                                                deleteTarget = target
                                            },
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

    promoteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.timetable_set_primary_confirm_title),
            text = stringResource(R.string.timetable_set_primary_confirm_body, target.name),
            confirm = stringResource(R.string.timetable_set_primary_action),
            onConfirm = {
                if (!target.isReference) {
                    val nowMs = System.currentTimeMillis()
                    val changes =
                        snap.semesters
                            .filter { it.deletedAt == null }
                            .mapNotNull { s ->
                                val want = s.id == target.id
                                if (s.isCurrent != want) Change.Modify(s, s.copy(isCurrent = want)) else null
                            }
                    if (changes.isNotEmpty()) {
                        val desc = resources.getString(R.string.semester_switched_toast, target.name)
                        actions.commit(ChangeSet(Ids.next(), desc, Source.MANUAL, nowMs, changes), desc)
                    }
                }
                promoteTarget = null
                onSelect(target)
            },
            onDismiss = { promoteTarget = null },
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.semester_delete),
            text = stringResource(R.string.semester_delete_confirm, target.name),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                val nowMs = System.currentTimeMillis()
                val changes = mutableListOf<Change>(Change.Remove(target))
                val targetCourses = snap.courses.filter { it.semesterId == target.id && it.deletedAt == null }
                val targetCourseIds = targetCourses.map { it.id }.toSet()
                targetCourses.forEach { changes += Change.Remove(it) }
                snap.exceptions
                    .filter { it.courseId in targetCourseIds && it.deletedAt == null }
                    .forEach { changes += Change.Remove(it) }
                if (target.isCurrent && !target.isReference) {
                    val nextCurrent =
                        snap.semesters
                            .filter { it.id != target.id && !it.isReference && it.deletedAt == null }
                            .maxByOrNull { it.week1Monday }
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

    if (showCreateDialog) {
        CreateTimetableDialog(
            snap = snap,
            hasExistingPrimary = primarySemester != null,
            onCreated = { created ->
                showCreateDialog = false
                onCreatedAndSelect(created)
            },
            onDismiss = { showCreateDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateTimetableDialog(
    snap: Snapshot,
    hasExistingPrimary: Boolean,
    onCreated: (Semester) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val scheme = MaterialTheme.colorScheme

    val initialSnapshot =
        remember {
            CreateTimetableFormSnapshot(
                name = "",
                week1 = LocalDate.now().with(DayOfWeek.MONDAY),
                totalWeeks = 20,
                isReference = hasExistingPrimary,
                accentColorIndex = null,
                weekendOverride = null,
            )
        }
    var name by remember { mutableStateOf(initialSnapshot.name) }
    var nameTouched by remember { mutableStateOf(false) }
    var week1 by remember { mutableStateOf(initialSnapshot.week1) }
    var totalWeeks by remember { mutableIntStateOf(initialSnapshot.totalWeeks) }
    var isReference by remember { mutableStateOf(initialSnapshot.isReference) }
    var accentColorIndex by remember { mutableStateOf(initialSnapshot.accentColorIndex) }
    var weekendOverride by remember { mutableStateOf(initialSnapshot.weekendOverride) }
    var pickDate by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val isDirty =
        isCreateTimetableDraftDirty(
            current =
                CreateTimetableFormSnapshot(
                    name = name,
                    week1 = week1,
                    totalWeeks = totalWeeks,
                    isReference = isReference,
                    accentColorIndex = accentColorIndex,
                    weekendOverride = weekendOverride,
                ),
            baseline = initialSnapshot,
        )
    val requestDismiss = {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.timetable_create_new_action),
                style = MaterialTheme.typography.titleLarge,
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FieldText(
                    label = stringResource(R.string.label_semester_name),
                    value = name,
                    onChange = {
                        name = it
                        nameTouched = true
                    },
                    isError = nameTouched && name.isBlank(),
                )
                ValueRow(
                    label = stringResource(R.string.label_week1_monday),
                    value = ctx.fullDate(week1),
                    onClick = { pickDate = true },
                )
                Stepper(
                    stringResource(R.string.label_total_weeks),
                    totalWeeks,
                    1,
                    30,
                    { resources.getString(R.string.week_n_total, it) },
                ) { totalWeeks = it }
                if (hasExistingPrimary) {
                    SwitchRow(
                        title = stringResource(R.string.timetable_reference_toggle),
                        subtitle = stringResource(R.string.timetable_reference_toggle_desc),
                        checked = isReference,
                        onChange = { isReference = it },
                    )
                }
                SemesterAccentColorPicker(
                    accentColorIndex = accentColorIndex,
                    onSelect = { accentColorIndex = it },
                )
                SemesterWeekendOverridePicker(
                    weekendOverride = weekendOverride,
                    onSelect = { weekendOverride = it },
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = requestDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
                Button(
                    enabled = name.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        val trimmed = name.trim()
                        val nowMs = System.currentTimeMillis()
                        val created =
                            Semester(
                                id = Ids.next(),
                                name = trimmed,
                                week1Monday = week1.with(DayOfWeek.MONDAY),
                                totalWeeks = totalWeeks,
                                periods = GdutPeriods.default,
                                isCurrent = !hasExistingPrimary && !isReference,
                                isReference = isReference,
                                accentColorIndex = accentColorIndex,
                                showWeekendOverride = weekendOverride,
                            )
                        val desc = resources.getString(R.string.semester_create_title)
                        actions.commit(Edits.save(snap, created, desc, nowMs), desc)
                        onCreated(created)
                    },
                ) {
                    Text(stringResource(R.string.semester_create_action))
                }
            }
        }
    }

    if (pickDate) {
        DatePickerDlg(week1, { pickDate = false }) { week1 = it.with(DayOfWeek.MONDAY) }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SemesterAccentColorPicker(
    accentColorIndex: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.timetable_accent_color_label),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            val defaultSelected = accentColorIndex == null
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .mintClickable(pressedScale = 0.95f, role = Role.Button) { onSelect(null) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .heightIn(min = 28.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (defaultSelected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.timetable_accent_default),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (defaultSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    )
                }
            }
            for (idx in 0 until 8) {
                val selected = accentColorIndex == idx
                val fg = MintTheme.colors.fg(idx)
                Box(
                    Modifier
                        .size(48.dp)
                        .testTag("accent_color_$idx")
                        .clip(CircleShape)
                        .mintClickable(pressedScale = 0.92f, role = Role.Button) { onSelect(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(fg)
                            .then(
                                if (selected) {
                                    Modifier.border(2.dp, scheme.onSurface, CircleShape)
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = scheme.surface,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SemesterWeekendOverridePicker(
    weekendOverride: Boolean?,
    onSelect: (Boolean?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.timetable_weekend_override_label),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        SegmentedPill(
            options =
                listOf(
                    null to stringResource(R.string.timetable_weekend_follow),
                    true to stringResource(R.string.timetable_weekend_show),
                    false to stringResource(R.string.timetable_weekend_hide),
                ),
            selected = weekendOverride,
            onSelect = onSelect,
        )
    }
}
