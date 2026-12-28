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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.focus.FocusAnalytics
import app.goke.core.model.FocusMode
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
import app.goke.ui.components.Tag
import app.goke.ui.icons.Schedule
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TREND_DATE_FMT = DateTimeFormatter.ofPattern("M/d")
private val TIMELINE_FMT = DateTimeFormatter.ofPattern("M/d HH:mm")

@Composable
fun FocusStatsScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val live = remember(snap) { snap.live() }
    val nowMs = remember(snap) { System.currentTimeMillis() }
    val zone = remember { ZoneId.systemDefault() }
    val summary = remember(snap, nowMs, zone) { FocusAnalytics.summarize(snap, nowMs, zone, trendDays = 7) }
    var taskPickerOpen by remember { mutableStateOf(false) }

    MintScreen(
        title = stringResource(R.string.focus_stats_title),
        onBack = onBack,
    ) {
        val scheme = MaterialTheme.colorScheme
        val reduceMotion = LocalReduceMotion.current
        MintContentSwap(
            targetState = summary.totalSessions == 0,
            modifier = Modifier.fillMaxSize(),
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
                            weekMinutes = summary.weekMinutes,
                            totalSessions = summary.totalSessions,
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
                            weekMinutes = summary.weekMinutes,
                            totalSessions = summary.totalSessions,
                        )
                    }

                    // 7-day trend chart
                    item(key = "trend", contentType = "trend") {
                        MintCard(
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        ) {
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.focus_stats_trend_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                )
                                val maxDayMinutes = (summary.dailyTrend.maxOfOrNull { it.focusedMinutes } ?: 1).coerceAtLeast(1)
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(120.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    summary.dailyTrend.forEachIndexed { index, point ->
                                        val targetFraction =
                                            if (point.focusedMinutes > 0) {
                                                (point.focusedMinutes.toFloat() / maxDayMinutes.toFloat()).coerceIn(0.06f, 1f)
                                            } else {
                                                0.06f
                                            }
                                        val animatedFraction by animateFloatAsState(
                                            targetValue = if (chartEntered || reduceMotion) targetFraction else 0.06f,
                                            animationSpec = barSpec,
                                            label = "focus-trend-bar-$index",
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Bottom,
                                        ) {
                                            Box(
                                                modifier = Modifier.height(16.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (point.focusedMinutes > 0) {
                                                    Text(
                                                        text = point.focusedMinutes.toString(),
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
                                                            .fillMaxHeight(animatedFraction.coerceIn(0.06f, 1f))
                                                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                                            .background(
                                                                if (point.focusedMinutes > 0) {
                                                                    scheme.primary
                                                                } else {
                                                                    scheme.surfaceContainerHighest
                                                                },
                                                            ),
                                                )
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = point.date.format(TREND_DATE_FMT),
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
                                modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                            )
                        }
                        val totalCourseMin = summary.totalMinutes.coerceAtLeast(1)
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
                                modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                            )
                        }
                        itemsIndexed(
                            items = summary.taskSummaries,
                            key = { _, item -> "task-${item.taskId}" },
                            contentType = { _, _ -> "task_row" },
                        ) { index, item ->
                            val est = item.estimateMinutes?.takeIf { it > 0 }
                            ExpressiveGroupItem(
                                index = index,
                                count = summary.taskSummaries.size,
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
                                            text = item.taskTitle.ifBlank { stringResource(R.string.focus_stats_deleted_task) },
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
                                modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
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
                            ExpressiveGroupItem(
                                index = index,
                                count = summary.timeline.size,
                                modifier =
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).testTag("focus_timeline_row_${s.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = entry.taskTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.focus_stats_deleted_task),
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
                                    }
                                    Text(
                                        text = stringResource(R.string.focus_minutes_short, s.focusedMinutes),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        color = scheme.primary,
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
}

@Composable
private fun FocusMetricsRow(
    todayMinutes: Int,
    weekMinutes: Int,
    totalSessions: Int,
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
            label = stringResource(R.string.focus_stats_week),
            value = stringResource(R.string.focus_minutes_short, weekMinutes),
            modifier = Modifier.weight(1f),
        )
        FocusMetricCard(
            label = stringResource(R.string.focus_stats_sessions),
            value = stringResource(R.string.focus_stats_sessions_count, totalSessions),
            modifier = Modifier.weight(1f),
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
