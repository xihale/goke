package app.goke.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.SyncDiffReport
import app.goke.core.agenda.TimetableCell
import app.goke.core.agenda.TimetableDiff
import app.goke.core.model.Snapshot
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort

/**
 * 教务同步课表变更预览抽屉：
 * 绿色表示新增、红色表示删除、蓝色表示修改（附字段前后对比），并支持切换「变更列表 / 课表视图」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableDiffSheet(
    before: Snapshot,
    after: Snapshot,
    report: SyncDiffReport,
    onDismiss: () -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val addedColor = colors.added
    val removedColor = colors.removed
    val modifiedFg = colors.fg(0)
    val modifiedBg = colors.bg(0)

    var tabIndex by remember { mutableIntStateOf(0) }
    val sem = after.live().currentSemester ?: before.live().currentSemester
    val totalWeeks = (sem?.totalWeeks ?: 20).coerceAtLeast(1)
    val initialWeek = remember(report, totalWeeks) { (report.affectedWeeks.firstOrNull() ?: 1).coerceIn(1, totalWeeks) }
    var selectedWeek by remember(initialWeek) { mutableIntStateOf(initialWeek) }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.sync_diff_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (report.addedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_added_pill, report.addedCount),
                        fg = addedColor,
                        bg = addedColor.copy(alpha = 0.14f),
                    )
                }
                if (report.modifiedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_modified_pill, report.modifiedCount),
                        fg = modifiedFg,
                        bg = modifiedBg,
                    )
                }
                if (report.removedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_removed_pill, report.removedCount),
                        fg = removedColor,
                        bg = removedColor.copy(alpha = 0.14f),
                    )
                }
            }

            SegmentedPill(
                options =
                    listOf(
                        0 to stringResource(R.string.sync_diff_tab_list),
                        1 to stringResource(R.string.sync_diff_tab_grid),
                    ),
                selected = tabIndex,
                onSelect = { tabIndex = it },
                modifier = Modifier.fillMaxWidth(),
            )

            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (tabIndex == 0) {
                    for (entry in report.entries) {
                        DiffEntryCard(
                            entry = entry,
                            addedColor = addedColor,
                            removedColor = removedColor,
                            modifiedFg = modifiedFg,
                            modifiedBg = modifiedBg,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(
                            onClick = { if (selectedWeek > 1) selectedWeek -= 1 },
                            enabled = selectedWeek > 1,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.sync_diff_prev_week))
                        }
                        Text(
                            text = stringResource(R.string.sync_diff_week_label, selectedWeek),
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(
                            onClick = { if (selectedWeek < totalWeeks) selectedWeek += 1 },
                            enabled = selectedWeek < totalWeeks,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.sync_diff_next_week))
                        }
                    }

                    if (report.affectedWeeks.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (w in report.affectedWeeks.take(10)) {
                                val sel = w == selectedWeek
                                Box(
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                            .mintClickable { selectedWeek = w }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.sync_diff_week_label, w),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = if (sel) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }

                    val cells = remember(before, after, selectedWeek) { TimetableDiff.week(before, after, selectedWeek) }
                    if (cells.isEmpty()) {
                        Text(
                            text = stringResource(R.string.sync_diff_week_empty, selectedWeek),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    } else {
                        DiffWeekGrid(
                            cells = cells,
                            addedColor = addedColor,
                            removedColor = removedColor,
                            modifiedFg = modifiedFg,
                            modifiedBg = modifiedBg,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffCountPill(
    text: String,
    fg: Color,
    bg: Color,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = fg,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DiffEntryCard(
    entry: SyncDiffEntry,
    addedColor: Color,
    removedColor: Color,
    modifiedFg: Color,
    modifiedBg: Color,
) {
    val scheme = MaterialTheme.colorScheme
    val (accent, container, badgeText) =
        when (entry.kind) {
            DiffKind.ADDED -> Triple(addedColor, addedColor.copy(alpha = 0.10f), stringResource(R.string.sync_diff_badge_added))
            DiffKind.MODIFIED -> Triple(modifiedFg, modifiedBg.copy(alpha = 0.55f), stringResource(R.string.sync_diff_badge_modified))
            DiffKind.REMOVED -> Triple(removedColor, removedColor.copy(alpha = 0.10f), stringResource(R.string.sync_diff_badge_removed))
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(container)
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (entry.isExam) {
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.sync_diff_exam_tag),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onTertiaryContainer,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Text(
                text = entry.courseName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                textDecoration = if (entry.kind == DiffKind.REMOVED) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (entry.summary.isNotBlank()) {
            Text(
                text = entry.summary,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        for (fd in entry.fieldDiffs) {
            Text(
                text = "${fd.field}: ${fd.before} → ${fd.after}",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
            )
        }
    }
}

@Composable
private fun DiffWeekGrid(
    cells: List<TimetableCell>,
    addedColor: Color,
    removedColor: Color,
    modifiedFg: Color,
    modifiedBg: Color,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val byDay = remember(cells) { cells.groupBy { it.occ.date.dayOfWeek.value } }
    val activeDays = remember(byDay) { (1..7).filter { byDay[it]?.isNotEmpty() == true } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (day in activeDays) {
            val dayCells = byDay[day].orEmpty().sortedWith(compareBy({ it.occ.startPeriod }, { it.kind.ordinal }))
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerLow)
                        .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = ctx.weekdayShort(day),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                )
                for (cell in dayCells) {
                    val (fg, bg, border) =
                        when (cell.kind) {
                            CellKind.ADDED -> Triple(addedColor, addedColor.copy(alpha = 0.12f), addedColor.copy(alpha = 0.5f))
                            CellKind.MODIFIED -> Triple(modifiedFg, modifiedBg.copy(alpha = 0.6f), modifiedFg.copy(alpha = 0.5f))
                            CellKind.REMOVED -> Triple(removedColor, removedColor.copy(alpha = 0.12f), removedColor.copy(alpha = 0.5f))
                            CellKind.NORMAL -> Triple(scheme.onSurface, scheme.surfaceContainer, scheme.outlineVariant)
                        }
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(bg)
                                .border(1.dp, border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${cell.occ.startPeriod}–${cell.occ.endPeriod}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = fg,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = cell.occ.course.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = fg,
                            fontWeight = FontWeight.Medium,
                            textDecoration = if (cell.kind == CellKind.REMOVED) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (cell.occ.room.isNotBlank()) {
                            Text(
                                text = cell.occ.room,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
