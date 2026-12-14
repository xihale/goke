package app.goke.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.util.Ids
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.weekdayShort

internal enum class QuickWeekScope {
    THIS_WEEK,
    ALL_WEEKS,
    ODD_WEEKS,
    EVEN_WEEKS,
}

internal data class CourseDragPending(
    val occurrence: CourseOccurrence,
    val targetWeek: Int,
    val targetDayOfWeek: Int,
    val targetStartPeriod: Int,
    val targetEndPeriod: Int,
)

internal fun resolveQuickWeeks(
    scope: QuickWeekScope,
    currentWeek: Int,
    totalWeeks: Int,
): Set<Int> {
    val maxW = totalWeeks.coerceAtLeast(1)
    val clampedWeek = currentWeek.coerceIn(1, maxW)
    return when (scope) {
        QuickWeekScope.THIS_WEEK -> setOf(clampedWeek)
        QuickWeekScope.ALL_WEEKS -> (1..maxW).toSet()
        QuickWeekScope.ODD_WEEKS -> (1..maxW).filter { it % 2 == 1 }.toSet().ifEmpty { setOf(clampedWeek) }
        QuickWeekScope.EVEN_WEEKS -> (1..maxW).filter { it % 2 == 0 }.toSet().ifEmpty { setOf(clampedWeek) }
    }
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
            FilledTonalButton(
                onClick = { onAllWeeks(pending) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.course_drag_all_weeks))
            }
        }
    }
}
