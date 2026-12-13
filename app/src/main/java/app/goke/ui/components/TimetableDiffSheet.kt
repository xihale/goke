package app.goke.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.agenda.DiffKind
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.SyncDiffReport
import app.goke.ui.theme.MintTheme

/**
 * 教务同步「变更明细」抽屉：
 * 采用 MD3 Expressive 分段圆角列表，点击任意条目直接跳回外层课表对应周/节次并高亮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableDiffSheet(
    report: SyncDiffReport,
    onSelectEntry: (SyncDiffEntry) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val addedColor = colors.added
    val modifiedColor = colors.onModified
    val removedColor = colors.removed

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.sync_diff_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.sync_diff_sheet_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (report.addedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_added_pill, report.addedCount),
                        accent = addedColor,
                    )
                }
                if (report.modifiedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_modified_pill, report.modifiedCount),
                        accent = modifiedColor,
                    )
                }
                if (report.removedCount > 0) {
                    DiffCountPill(
                        text = stringResource(R.string.sync_diff_removed_pill, report.removedCount),
                        accent = removedColor,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val count = report.entries.size
                report.entries.forEachIndexed { index, entry ->
                    ExpressiveGroupItem(
                        index = index,
                        count = count,
                        color = scheme.surfaceContainer,
                    ) {
                        DiffEntryRow(
                            entry = entry,
                            addedColor = addedColor,
                            modifiedColor = modifiedColor,
                            removedColor = removedColor,
                            onClick = { onSelectEntry(entry) },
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
    accent: Color,
) {
    Row(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = accent,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DiffEntryRow(
    entry: SyncDiffEntry,
    addedColor: Color,
    modifiedColor: Color,
    removedColor: Color,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (accent, icon) =
        when (entry.kind) {
            DiffKind.ADDED -> addedColor to Icons.Rounded.Add
            DiffKind.MODIFIED -> modifiedColor to Icons.Rounded.Edit
            DiffKind.REMOVED -> removedColor to Icons.Rounded.Close
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .mintClickable(pressedScale = 0.98f, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = entry.courseName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.kind == DiffKind.REMOVED) scheme.onSurface.copy(alpha = 0.72f) else scheme.onSurface,
                    textDecoration = if (entry.kind == DiffKind.REMOVED) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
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
            }
            if (entry.summary.isNotBlank()) {
                Text(
                    text = entry.summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            for (fd in entry.fieldDiffs) {
                Row(
                    modifier =
                        Modifier
                            .padding(top = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = fd.field,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${fd.before} → ${fd.after}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
    }
}
