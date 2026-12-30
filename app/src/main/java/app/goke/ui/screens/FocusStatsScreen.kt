package app.goke.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusAnalytics
import app.goke.core.focus.FocusRange
import app.goke.core.focus.FocusTaskLinkState
import app.goke.core.model.FocusMode
import app.goke.core.model.FocusSession
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.Tag
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Schedule
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TREND_DATE_FMT = DateTimeFormatter.ofPattern("M/d")
private val TIMELINE_FMT = DateTimeFormatter.ofPattern("M/d HH:mm")

private sealed interface FocusEditorTarget {
    data object New : FocusEditorTarget

    data class Edit(
        val session: FocusSession,
    ) : FocusEditorTarget
}

@Composable
fun FocusStatsScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val live = remember(snap) { snap.live() }
    val nowMs = remember(snap) { System.currentTimeMillis() }
    val zone = remember { ZoneId.systemDefault() }
    var selectedRange by remember { mutableStateOf(FocusRange.WEEK) }
    val summary =
        remember(snap, nowMs, zone, selectedRange) {
            FocusAnalytics.summarize(snap, nowMs, zone, trendDays = 7, range = selectedRange)
        }
    var taskPickerOpen by remember { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<FocusEditorTarget?>(null) }

    val rangeLabel = stringResource(focusRangeLabelRes(selectedRange))

    MintScreen(
        title = stringResource(R.string.focus_stats_title),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { editorTarget = FocusEditorTarget.New },
                modifier = Modifier.testTag("focus_stats_add_btn"),
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.focus_add_session_desc),
                )
            }
        },
    ) {
        val scheme = MaterialTheme.colorScheme
        val reduceMotion = LocalReduceMotion.current
        Column(modifier = Modifier.fillMaxSize()) {
            FocusRangeSelectorRow(
                selected = selectedRange,
                onSelect = { selectedRange = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            MintContentSwap(
                targetState = summary.totalSessions == 0,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "focus-stats-body",
            ) { isEmpty ->
                if (isEmpty) {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .navigationBarsPadding()
                                .testTag("focus_stats_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item(key = "metrics", contentType = "metrics") {
                            FocusMetricsRow(
                                todayMinutes = summary.todayMinutes,
                                periodLabel = rangeLabel,
                                periodMinutes = summary.periodMinutes,
                                periodSessions = summary.periodSessions,
                            )
                        }
                        item(key = "empty", contentType = "empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                EmptyState(
                                    title = stringResource(R.string.focus_stats_empty),
                                    icon = Icons.Rounded.Schedule,
                                    actionLabel = stringResource(R.string.focus_pick_task),
                                    onAction = { taskPickerOpen = true },
                                    actionModifier = Modifier.testTag("focus_stats_pick_task_btn"),
                                )
                                FilledTonalButton(
                                    onClick = {
                                        nav.select(Tab.TODO)
                                        nav.clearToRoot()
                                    },
                                    modifier = Modifier.testTag("focus_stats_go_todo_btn"),
                                ) {
                                    Text(stringResource(R.string.go_todo))
                                }
                            }
                        }
                    }
                } else {
                    var chartEntered by remember { mutableStateOf(reduceMotion) }
                    LaunchedEffect(Unit) { chartEntered = true }
                    val barSpec = MintTheme.spec<Float>()
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .navigationBarsPadding()
                                .testTag("focus_stats_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        // Top metric cards
                        item(key = "metrics", contentType = "metrics") {
                            FocusMetricsRow(
                                todayMinutes = summary.todayMinutes,
                                periodLabel = rangeLabel,
                                periodMinutes = summary.periodMinutes,
                                periodSessions = summary.periodSessions,
                            )
                        }

                        if (summary.periodSessions == 0) {
                            item(key = "range_empty", contentType = "range_empty") {
                                MintCard(
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).fillMaxWidth()
                                            .padding(top = 14.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.focus_stats_range_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = scheme.onSurfaceVariant,
                                        )
                                        FilledTonalButton(
                                            onClick = { editorTarget = FocusEditorTarget.New },
                                            modifier = Modifier.testTag("focus_stats_range_empty_add_btn"),
                                        ) {
                                            Text(stringResource(R.string.focus_add_session_title))
                                        }
                                    }
                                }
                            }
                        }

                        // Trend chart
                        item(key = "trend", contentType = "trend") {
                            MintCard(
                                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text =
                                            stringResource(
                                                if (selectedRange == FocusRange.WEEK) {
                                                    R.string.focus_stats_trend_title
                                                } else {
                                                    R.string.focus_stats_trend_title_range
                                                },
                                            ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                    )
                                    val maxBucketMinutes = (summary.trendBuckets.maxOfOrNull { it.focusedMinutes } ?: 1).coerceAtLeast(1)
                                    Row(
                                        modifier = Modifier.fillMaxWidth().height(120.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        summary.trendBuckets.forEachIndexed { index, bucket ->
                                            val targetFraction =
                                                if (bucket.focusedMinutes > 0) {
                                                    (bucket.focusedMinutes.toFloat() / maxBucketMinutes.toFloat()).coerceIn(0.06f, 1f)
                                                } else {
                                                    0.06f
                                                }
                                            val animatedFractionState =
                                                animateFloatAsState(
                                                    targetValue = if (chartEntered || reduceMotion) targetFraction else 0.06f,
                                                    animationSpec = barSpec,
                                                    label = "focus-trend-bar-$index",
                                                )
                                            val barColor =
                                                if (bucket.focusedMinutes > 0) {
                                                    scheme.primary
                                                } else {
                                                    scheme.surfaceContainerHighest
                                                }
                                            val barPath = remember { Path() }
                                            Column(
                                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Bottom,
                                            ) {
                                                Box(
                                                    modifier = Modifier.height(16.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (bucket.focusedMinutes > 0) {
                                                        Text(
                                                            text = bucket.focusedMinutes.toString(),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                            color = scheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .weight(1f)
                                                            .testTag("focus_stats_trend_plot_$index"),
                                                    contentAlignment = Alignment.BottomCenter,
                                                ) {
                                                    Box(
                                                        modifier =
                                                            Modifier
                                                                .fillMaxWidth(0.62f)
                                                                .fillMaxHeight()
                                                                .drawBehind {
                                                                    val fraction = animatedFractionState.value.coerceIn(0.06f, 1f)
                                                                    val barHeight = size.height * fraction
                                                                    val topY = size.height - barHeight
                                                                    val radiusPx = 6.dp.toPx().coerceAtMost(minOf(size.width / 2f, barHeight))
                                                                    barPath.reset()
                                                                    barPath.addRoundRect(
                                                                        RoundRect(
                                                                            left = 0f,
                                                                            top = topY,
                                                                            right = size.width,
                                                                            bottom = size.height,
                                                                            topLeftCornerRadius = CornerRadius(radiusPx, radiusPx),
                                                                            topRightCornerRadius = CornerRadius(radiusPx, radiusPx),
                                                                            bottomRightCornerRadius = CornerRadius.Zero,
                                                                            bottomLeftCornerRadius = CornerRadius.Zero,
                                                                        ),
                                                                    )
                                                                    drawPath(path = barPath, color = barColor)
                                                                },
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = bucket.startDate.format(TREND_DATE_FMT),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Per-course breakdown
                        if (summary.courseSummaries.isNotEmpty()) {
                            item(key = "course_header", contentType = "section_header") {
                                SectionLabel(
                                    text = stringResource(R.string.focus_stats_by_course),
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).padding(top = 14.dp, bottom = 2.dp),
                                )
                            }
                            val totalCourseMin = summary.periodMinutes.coerceAtLeast(1)
                            itemsIndexed(
                                items = summary.courseSummaries,
                                key = { _, item -> "course-${item.courseId ?: "unlinked"}" },
                                contentType = { _, _ -> "course_row" },
                            ) { index, item ->
                                val ratio = (item.focusedMinutes.toFloat() / totalCourseMin.toFloat()).coerceIn(0f, 1f)
                                val animatedRatio by animateFloatAsState(
                                    targetValue = if (chartEntered || reduceMotion) ratio else 0f,
                                    animationSpec = barSpec,
                                    label = "focus-course-progress",
                                )
                                ExpressiveGroupItem(
                                    index = index,
                                    count = summary.courseSummaries.size,
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = item.courseName ?: stringResource(R.string.focus_stats_unlinked_course),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = stringResource(R.string.focus_minutes_short, item.focusedMinutes),
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = scheme.primary,
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { animatedRatio.coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                        )
                                    }
                                }
                            }
                        }

                        // Per-task summary alongside Task.estimateMinutes
                        if (summary.taskSummaries.isNotEmpty()) {
                            item(key = "task_header", contentType = "section_header") {
                                SectionLabel(
                                    text = stringResource(R.string.focus_stats_by_task),
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).padding(top = 14.dp, bottom = 2.dp),
                                )
                            }
                            itemsIndexed(
                                items = summary.taskSummaries,
                                key = { _, item -> "task-${item.taskId}" },
                                contentType = { _, _ -> "task_row" },
                            ) { index, item ->
                                val est = item.estimateMinutes?.takeIf { it > 0 }
                                val taskDisplayTitle =
                                    when (item.taskLinkState) {
                                        FocusTaskLinkState.QUICK_FOCUS -> stringResource(R.string.focus_quick_session_title)
                                        FocusTaskLinkState.DELETED_TASK -> stringResource(R.string.focus_stats_deleted_task)
                                        FocusTaskLinkState.LINKED -> item.taskTitle.ifBlank { stringResource(R.string.focus_stats_deleted_task) }
                                    }
                                ExpressiveGroupItem(
                                    index = index,
                                    count = summary.taskSummaries.size,
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).testTag("focus_task_summary_${item.taskId.ifBlank { "quick" }}"),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = taskDisplayTitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text =
                                                    if (est != null) {
                                                        stringResource(R.string.focus_task_vs_estimate, item.focusedMinutes, est)
                                                    } else {
                                                        stringResource(R.string.focus_minutes_short, item.focusedMinutes)
                                                    },
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = scheme.onSurfaceVariant,
                                            )
                                        }
                                        if (est != null) {
                                            val ratio = (item.focusedMinutes.toFloat() / est.toFloat()).coerceIn(0f, 1f)
                                            val animatedRatio by animateFloatAsState(
                                                targetValue = if (chartEntered || reduceMotion) ratio else 0f,
                                                animationSpec = barSpec,
                                                label = "focus-task-progress",
                                            )
                                            LinearProgressIndicator(
                                                progress = { animatedRatio.coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Chronological session timeline
                        if (summary.timeline.isNotEmpty()) {
                            item(key = "timeline_header", contentType = "section_header") {
                                SectionLabel(
                                    text = stringResource(R.string.focus_stats_timeline),
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).padding(top = 14.dp, bottom = 2.dp),
                                )
                            }
                            itemsIndexed(
                                items = summary.timeline,
                                key = { _, entry -> "session-${entry.session.id}" },
                                contentType = { _, _ -> "timeline_row" },
                            ) { index, entry ->
                                val s = entry.session
                                val startedLabel =
                                    remember(s.startedAt, zone) {
                                        Instant.ofEpochMilli(s.startedAt).atZone(zone).format(TIMELINE_FMT)
                                    }
                                val deleteDesc = stringResource(R.string.focus_delete_session_desc)
                                val noteText = s.note?.takeIf { it.isNotBlank() }
                                ExpressiveGroupItem(
                                    index = index,
                                    count = summary.timeline.size,
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).mintClickable(pressedScale = 0.99f, role = Role.Button) {
                                                editorTarget = FocusEditorTarget.Edit(s)
                                            }.testTag("focus_timeline_row_${s.id}"),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val timelineDisplayTitle =
                                            when (entry.taskLinkState) {
                                                FocusTaskLinkState.QUICK_FOCUS -> {
                                                    stringResource(R.string.focus_quick_session_title)
                                                }

                                                FocusTaskLinkState.DELETED_TASK -> {
                                                    stringResource(R.string.focus_stats_deleted_task)
                                                }

                                                FocusTaskLinkState.LINKED -> {
                                                    entry.taskTitle?.takeIf { it.isNotBlank() }
                                                        ?: stringResource(R.string.focus_stats_deleted_task)
                                                }
                                            }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = timelineDisplayTitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = startedLabel,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                    color = scheme.onSurfaceVariant,
                                                )
                                                Tag(
                                                    text =
                                                        stringResource(
                                                            if (s.mode == FocusMode.POMODORO) R.string.focus_mode_pomodoro else R.string.focus_mode_stopwatch,
                                                        ),
                                                    bg = scheme.secondaryContainer,
                                                    fg = scheme.onSecondaryContainer,
                                                )
                                                entry.courseName?.let { cname ->
                                                    Text(
                                                        text = cname,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = scheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                }
                                            }
                                            if (noteText != null) {
                                                Text(
                                                    text = noteText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(top = 2.dp).testTag("focus_timeline_note_${s.id}"),
                                                )
                                            }
                                        }
                                        Text(
                                            text = stringResource(R.string.focus_minutes_short, s.focusedMinutes),
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            color = scheme.primary,
                                            maxLines = 1,
                                        )
                                        IconButton(
                                            onClick = {
                                                val cs = Edits.delete(snap, s, deleteDesc, System.currentTimeMillis())
                                                actions.commit(cs, deleteDesc)
                                            },
                                            modifier = Modifier.testTag("focus_timeline_delete_${s.id}"),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = deleteDesc,
                                                tint = scheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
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
    }

    if (taskPickerOpen) {
        FocusTaskPickerSheet(
            live = live,
            onDismiss = { taskPickerOpen = false },
            onSelectTask = { selected ->
                taskPickerOpen = false
                nav.push(Route.FocusTimer(selected.id))
            },
            onCreateTask = {
                taskPickerOpen = false
                nav.push(Route.TodoEdit())
            },
        )
    }

    editorTarget?.let { target ->
        val initialSession = (target as? FocusEditorTarget.Edit)?.session
        val updatedMsg = stringResource(R.string.focus_session_updated_msg)
        FocusSessionEditorSheet(
            live = live,
            initialSession = initialSession,
            zone = zone,
            onDismiss = { editorTarget = null },
            onSave = { saved, isEdit ->
                val message =
                    if (isEdit) {
                        updatedMsg
                    } else {
                        app.getString(R.string.focus_session_added_msg, saved.focusedMinutes)
                    }
                val cs = Edits.save(snap, saved, message, System.currentTimeMillis())
                actions.commit(cs, message, undoable = true)
                editorTarget = null
            },
            onCreateTask = {
                editorTarget = null
                nav.push(Route.TodoEdit())
            },
        )
    }
}

private fun focusRangeLabelRes(range: FocusRange): Int =
    when (range) {
        FocusRange.WEEK -> R.string.focus_stats_week
        FocusRange.MONTH -> R.string.focus_stats_range_month
        FocusRange.SEMESTER -> R.string.focus_stats_range_semester
        FocusRange.ALL -> R.string.focus_stats_range_all
    }

@Composable
private fun FocusRangeSelectorRow(
    selected: FocusRange,
    onSelect: (FocusRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = FocusRange.entries.map { range -> range to stringResource(focusRangeLabelRes(range)) }
    SegmentedPill(
        options = options,
        selected = selected,
        onSelect = onSelect,
        modifier = modifier.testTag("focus_range_selector"),
    )
}

@Composable
private fun FocusMetricsRow(
    todayMinutes: Int,
    periodLabel: String,
    periodMinutes: Int,
    periodSessions: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FocusMetricCard(
            label = stringResource(R.string.focus_stats_today),
            value = stringResource(R.string.focus_minutes_short, todayMinutes),
            modifier = Modifier.weight(1f),
        )
        FocusMetricCard(
            label = periodLabel,
            value = stringResource(R.string.focus_minutes_short, periodMinutes),
            modifier = Modifier.weight(1f).testTag("focus_stats_period_card"),
        )
        FocusMetricCard(
            label = stringResource(R.string.focus_stats_sessions),
            value = stringResource(R.string.focus_stats_sessions_count, periodSessions),
            modifier = Modifier.weight(1f).testTag("focus_stats_sessions_card"),
        )
    }
}

@Composable
private fun FocusMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    MintCard(
        modifier = modifier,
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
