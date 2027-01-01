package app.goke.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.DayOverrideValidationError
import app.goke.core.recurrence.DayScheduleOverrides
import app.goke.ui.fullDate
import app.goke.ui.theme.MintTheme
import java.time.LocalDate
import java.util.UUID

/**
 * 学期级节假日整天调课 / 停课预览抽屉：
 * 支持选择原日期与目标日期（或整天停课）、预览受影响课程与目标日冲突、
 * 单次提交为可撤销 `ChangeSet`，并列出当前生效规则以便一键恢复。
 */
@Composable
fun DayOverrideSheet(
    visible: Boolean,
    semester: Semester,
    snapshot: Snapshot,
    initialDate: LocalDate,
    onApply: (DayScheduleOverride) -> Unit,
    onRevert: (DayScheduleOverride) -> Unit,
    onDismiss: () -> Unit,
    weekendsHidden: Boolean = false,
) {
    if (!visible) return

    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    var mode by remember(semester.id) { mutableStateOf(DayScheduleOverrideMode.MOVE) }
    var sourceDate by remember(semester.id, initialDate) { mutableStateOf(initialDate) }
    var targetDate by remember(semester.id, initialDate) { mutableStateOf(initialDate.plusDays(3)) }
    var label by remember(semester.id) { mutableStateOf("") }
    var includeExamsAndShifts by remember(semester.id) { mutableStateOf(false) }
    var pickSource by remember { mutableStateOf(false) }
    var pickTarget by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var baseline by remember(semester.id, initialDate) {
        mutableStateOf(
            DayOverrideFormSnapshot(
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = initialDate,
                targetDate = initialDate.plusDays(3),
                label = "",
                includeExamsAndShifts = false,
            ),
        )
    }
    val isDirty =
        isDayOverrideDraftDirty(
            current =
                DayOverrideFormSnapshot(
                    mode = mode,
                    sourceDate = sourceDate,
                    targetDate = targetDate,
                    label = label,
                    includeExamsAndShifts = includeExamsAndShifts,
                ),
            baseline = baseline,
        )

    val candidate =
        remember(mode, sourceDate, targetDate, label, includeExamsAndShifts) {
            DayScheduleOverride(
                id = UUID.randomUUID().toString(),
                mode = mode,
                sourceDate = sourceDate,
                targetDate = if (mode == DayScheduleOverrideMode.MOVE) targetDate else null,
                label = label.trim().ifEmpty { null },
                includeExamsAndShifts = includeExamsAndShifts,
            )
        }

    val preview =
        remember(semester, snapshot.courses, snapshot.exceptions, candidate) {
            DayScheduleOverrides.preview(
                semester = semester,
                courses = snapshot.courses,
                exceptions = snapshot.exceptions,
                candidate = candidate,
            )
        }

    val sortedActiveOverrides =
        remember(semester.dayOverrides) {
            semester.dayOverrides.sortedBy { it.sourceDate }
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
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.day_override_sheet_title),
                    style = typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.day_override_sheet_subtitle),
                    style = typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            InlineTabStrip(
                options =
                    listOf(
                        DayScheduleOverrideMode.MOVE to stringResource(R.string.day_override_mode_move),
                        DayScheduleOverrideMode.CANCEL to stringResource(R.string.day_override_mode_cancel),
                    ),
                selected = mode,
                onSelect = { mode = it },
                contentPadding = PaddingValues(0.dp),
            )

            Column(Modifier.fillMaxWidth()) {
                val isMove = mode == DayScheduleOverrideMode.MOVE
                ExpressiveGroupItem(index = 0, count = if (isMove) 2 else 1) {
                    ValueRow(
                        label = stringResource(R.string.day_override_source_date),
                        value = ctx.fullDate(sourceDate),
                        onClick = { pickSource = true },
                    )
                }
                AnimatedVisibility(
                    visible = isMove,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                ) {
                    ExpressiveGroupItem(
                        index = 1,
                        count = 2,
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        ValueRow(
                            label = stringResource(R.string.day_override_target_date),
                            value = ctx.fullDate(targetDate),
                            onClick = { pickTarget = true },
                        )
                    }
                }
            }

            TonalField(
                label = stringResource(R.string.day_override_label),
                value = label,
                onChange = { label = it },
                placeholder = stringResource(R.string.day_override_label_placeholder),
                singleLine = true,
            )

            ExpressiveGroup {
                item {
                    SwitchRow(
                        title = stringResource(R.string.day_override_include_exams_title),
                        subtitle = stringResource(R.string.day_override_include_exams_sub),
                        checked = includeExamsAndShifts,
                        onChange = { includeExamsAndShifts = it },
                    )
                }
            }

            val err = preview.validationError
            var lastError by remember { mutableStateOf<DayOverrideValidationError?>(null) }
            if (err != null) {
                lastError = err
            }
            AnimatedVisibility(
                visible = err != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                val shownErr = err ?: lastError
                if (shownErr != null) {
                    MintErrorBanner(
                        message =
                            stringResource(
                                when (shownErr) {
                                    DayOverrideValidationError.MISSING_TARGET_DATE -> R.string.day_override_err_missing_target
                                    DayOverrideValidationError.SAME_SOURCE_AND_TARGET -> R.string.day_override_err_same_date
                                    DayOverrideValidationError.DUPLICATE_SOURCE_DATE -> R.string.day_override_err_duplicate_source
                                    DayOverrideValidationError.CIRCULAR_OVERRIDE -> R.string.day_override_err_circular
                                },
                            ),
                    )
                }
            }

            MintCard(
                modifier = Modifier.fillMaxWidth().testTag("day_override_preview_card"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.day_override_preview_title),
                        style = typography.labelLarge,
                        color = scheme.primary,
                    )
                    if (preview.affectedOccurrences.isEmpty()) {
                        Text(
                            text = stringResource(R.string.day_override_preview_empty),
                            style = typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text =
                                if (mode == DayScheduleOverrideMode.MOVE) {
                                    stringResource(R.string.day_override_preview_move_count, preview.affectedOccurrences.size)
                                } else {
                                    stringResource(R.string.day_override_preview_cancel_count, preview.affectedOccurrences.size)
                                },
                            style = typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        preview.affectedOccurrences.forEach { occ ->
                            val periodText = stringResource(R.string.day_override_period_range, occ.startPeriod, occ.endPeriod)
                            val detail =
                                if (occ.room.isNotBlank()) {
                                    "$periodText · ${occ.room}"
                                } else {
                                    periodText
                                }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = occ.course.name,
                                    style = typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Text(
                                    text = detail,
                                    style = typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (preview.skippedByExceptionCount > 0) {
                        Text(
                            text = stringResource(R.string.day_override_skipped_exception, preview.skippedByExceptionCount),
                            style = typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (preview.excludedExamOrShiftCount > 0) {
                        Text(
                            text = stringResource(R.string.day_override_excluded_exams, preview.excludedExamOrShiftCount),
                            style = typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            var lastConflicts by remember { mutableStateOf(preview.conflicts) }
            if (preview.conflicts.isNotEmpty()) {
                lastConflicts = preview.conflicts
            }
            AnimatedVisibility(
                visible = preview.conflicts.isNotEmpty(),
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                val shownConflicts = preview.conflicts.ifEmpty { lastConflicts }
                ConflictCard(
                    title = stringResource(R.string.day_override_conflict_title, shownConflicts.size),
                    modifier = Modifier.testTag("day_override_conflict_card"),
                ) {
                    shownConflicts.forEach { conflict ->
                        Text(
                            text =
                                stringResource(
                                    R.string.day_override_conflict_item,
                                    conflict.moved.course.name,
                                    conflict.existing.course.name,
                                ),
                            style = typography.bodySmall,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            val showWeekendAutoExpandNotice =
                weekendsHidden && mode == DayScheduleOverrideMode.MOVE && targetDate.dayOfWeek.value >= 6
            AnimatedVisibility(
                visible = showWeekendAutoExpandNotice,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                MintCard(
                    modifier = Modifier.fillMaxWidth().testTag("day_override_weekend_notice"),
                    color = scheme.secondaryContainer,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.day_override_weekend_auto_expand_notice),
                            style = typography.bodySmall,
                            color = scheme.onSecondaryContainer,
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onApply(candidate)
                    label = ""
                    baseline =
                        DayOverrideFormSnapshot(
                            mode = mode,
                            sourceDate = sourceDate,
                            targetDate = targetDate,
                            label = "",
                            includeExamsAndShifts = includeExamsAndShifts,
                        )
                },
                enabled = preview.isValid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            if (mode == DayScheduleOverrideMode.MOVE) {
                                R.string.day_override_apply_move
                            } else {
                                R.string.day_override_apply_cancel
                            },
                        ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(4.dp))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel(
                    text = stringResource(R.string.day_override_active_title, sortedActiveOverrides.size),
                )
                if (sortedActiveOverrides.isEmpty()) {
                    Text(
                        text = stringResource(R.string.day_override_active_empty),
                        style = typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                } else {
                    ExpressiveGroup {
                        sortedActiveOverrides.forEach { ov ->
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        val ovTarget = ov.targetDate
                                        val summary =
                                            if (ov.mode == DayScheduleOverrideMode.MOVE && ovTarget != null) {
                                                stringResource(
                                                    R.string.day_override_active_move_arrow,
                                                    ctx.fullDate(ov.sourceDate),
                                                    ctx.fullDate(ovTarget),
                                                )
                                            } else {
                                                stringResource(
                                                    R.string.day_override_active_cancel_summary,
                                                    ctx.fullDate(ov.sourceDate),
                                                )
                                            }
                                        Text(
                                            text = summary,
                                            style = typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val metaParts =
                                            buildList {
                                                ov.label?.takeIf { it.isNotBlank() }?.let { add(it) }
                                                if (ov.includeExamsAndShifts) {
                                                    add(stringResource(R.string.day_override_active_include_exams_tag))
                                                }
                                            }
                                        if (metaParts.isNotEmpty()) {
                                            Text(
                                                text = metaParts.joinToString(" · "),
                                                style = typography.bodySmall,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = { onRevert(ov) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.day_override_revert_action),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    if (pickSource) {
        DatePickerDlg(initial = sourceDate, onDismiss = { pickSource = false }) { picked ->
            sourceDate = picked
            if (mode == DayScheduleOverrideMode.MOVE && targetDate == picked) {
                targetDate = picked.plusDays(1)
            }
        }
    }
    if (pickTarget) {
        DatePickerDlg(initial = targetDate, onDismiss = { pickTarget = false }) { picked ->
            targetDate = picked
        }
    }
    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
