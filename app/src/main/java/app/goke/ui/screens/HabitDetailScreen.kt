package app.goke.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.habit.HabitLogic
import app.goke.core.habit.MonthlyHabitDayCell
import app.goke.core.habit.MonthlyHabitTable
import app.goke.core.habit.YearlyHabitHeatmap
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.mintClickable
import app.goke.ui.liveSnapshot
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTodayGated
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/**
 * 习惯详情与复盘页：展示连胜统计、交互式月度打卡表（点击历史日期补签/跳过）、
 * 原生 Compose Canvas 365 天年度热力图以及最近打卡日志。
 */
@Composable
fun HabitDetailScreen(
    id: String,
    onBack: () -> Unit,
) {
    val resources = LocalResources.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val nowState = rememberNowGatedState()
    val today by rememberTodayGated(nowState)

    val habit = remember(snap.habits, id) { snap.habits.firstOrNull { it.id == id } }
    var currentMonth by remember(today) { mutableStateOf(YearMonth.from(today)) }
    var editingDate by remember { mutableStateOf<LocalDate?>(null) }
    var lastEditedDate by remember(today) { mutableStateOf<LocalDate?>(null) }

    if (habit == null) {
        MintScreen(title = stringResource(R.string.habit_detail_title), onBack = onBack) {
            EmptyState(
                title = stringResource(R.string.habit_not_found),
                hint = null,
            )
        }
        return
    }

    val mintColors = MintTheme.colors
    val accent = mintColors.fg(habit.colorIndex)
    val accentBg = mintColors.bg(habit.colorIndex)
    val checkInMap = remember(habit.id, snap.habitCheckIns) { HabitLogic.checkInMapFor(habit.id, snap.habitCheckIns) }
    val stats = remember(habit, checkInMap, today) { HabitLogic.stats(habit, checkInMap, today) }
    val heatmap = remember(habit, checkInMap, today) { HabitLogic.yearlyHeatmap(habit, checkInMap, today) }
    val recentLogs =
        remember(checkInMap) {
            checkInMap.values
                .sortedByDescending { it.date }
                .take(15)
        }

    MintScreen(
        title = habit.name,
        onBack = onBack,
        actions = {
            IconButton(onClick = { nav.push(Route.HabitEdit(habit.id)) }) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.habit_edit_title))
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "quick-actions") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            if (habit.checkInMode == HabitCheckInMode.MANUAL) {
                                editingDate = today
                            } else {
                                actions.commit(
                                    Edits.quickCheckInHabit(
                                        s = snap,
                                        habit = habit,
                                        date = today,
                                        description = resources.getString(R.string.habit_checkin_desc, habit.name),
                                        now = System.currentTimeMillis(),
                                    ),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.habit_checkin_today_action))
                    }
                    FilledTonalButton(
                        onClick = { editingDate = today },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.habit_log_detail_action))
                    }
                }
            }

            item(key = "stats") {
                MintCard(modifier = Modifier.padding(bottom = 10.dp), contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        StatMetric(
                            label = stringResource(R.string.habit_stat_current_streak),
                            value = stringResource(R.string.habit_days_value, stats.currentStreak),
                            accent = accent,
                            modifier = Modifier.weight(1f),
                        )
                        StatMetric(
                            label = stringResource(R.string.habit_stat_longest_streak),
                            value = stringResource(R.string.habit_days_value, stats.longestStreak),
                            accent = accent,
                            modifier = Modifier.weight(1f),
                        )
                        StatMetric(
                            label = stringResource(R.string.habit_stat_rate_30d),
                            value = "${(stats.completionRate30d * 100f).roundToInt()}%",
                            accent = accent,
                            modifier = Modifier.weight(1f),
                        )
                        StatMetric(
                            label = stringResource(R.string.habit_stat_total_days),
                            value = stats.totalCompletedDays.toString(),
                            accent = accent,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item(key = "monthly") {
                val reduce = LocalReduceMotion.current
                val monthSlideSpec = MintTheme.spec<IntOffset>()
                val monthSizeSpec = MintTheme.spec<IntSize>()
                val monthEnterFade = MintTheme.effects<Float>()
                val monthExitFade = MintTheme.fastEffects<Float>()
                val monthlyTables = remember(habit, checkInMap, today) { HashMap<YearMonth, MonthlyHabitTable>() }
                MintCard(modifier = Modifier.padding(bottom = 10.dp), contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(
                            onClick = {
                                lastEditedDate = null
                                currentMonth = currentMonth.minusMonths(1)
                            },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.habit_prev_month),
                            )
                        }
                        AnimatedContent(
                            targetState = currentMonth,
                            modifier = Modifier.weight(1f),
                            transitionSpec = {
                                val forward = targetState > initialState
                                val transition =
                                    if (reduce) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else if (forward) {
                                        (slideInHorizontally(monthSlideSpec) { it / 4 } + fadeIn(monthEnterFade)) togetherWith
                                            (slideOutHorizontally(monthSlideSpec) { -it / 4 } + fadeOut(monthExitFade))
                                    } else {
                                        (slideInHorizontally(monthSlideSpec) { -it / 4 } + fadeIn(monthEnterFade)) togetherWith
                                            (slideOutHorizontally(monthSlideSpec) { it / 4 } + fadeOut(monthExitFade))
                                    }
                                transition.using(null)
                            },
                            contentAlignment = Alignment.Center,
                            label = "habit-month-header",
                        ) { month ->
                            val monthTable =
                                remember(monthlyTables, month) {
                                    monthlyTables.getOrPut(month) {
                                        HabitLogic.monthlyTable(habit, checkInMap, month, today)
                                    }
                                }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stringResource(R.string.habit_month_label, month.year, month.monthValue),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text =
                                        stringResource(
                                            R.string.habit_month_summary,
                                            monthTable.completedDays,
                                            monthTable.skippedDays,
                                            (monthTable.completionRate * 100f).roundToInt(),
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                lastEditedDate = null
                                currentMonth = currentMonth.plusMonths(1)
                            },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.habit_next_month),
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    val headers =
                        listOf(
                            R.string.dow_short_1,
                            R.string.dow_short_2,
                            R.string.dow_short_3,
                            R.string.dow_short_4,
                            R.string.dow_short_5,
                            R.string.dow_short_6,
                            R.string.dow_short_7,
                        )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        headers.forEach { resId ->
                            Text(
                                text = stringResource(resId),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))

                    AnimatedContent(
                        targetState = currentMonth,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val transition =
                                if (reduce) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else if (forward) {
                                    (slideInHorizontally(monthSlideSpec) { it / 4 } + fadeIn(monthEnterFade)) togetherWith
                                        (slideOutHorizontally(monthSlideSpec) { -it / 4 } + fadeOut(monthExitFade))
                                } else {
                                    (slideInHorizontally(monthSlideSpec) { -it / 4 } + fadeIn(monthEnterFade)) togetherWith
                                        (slideOutHorizontally(monthSlideSpec) { it / 4 } + fadeOut(monthExitFade))
                                }
                            transition.using(if (reduce) null else SizeTransform(clip = true) { _, _ -> monthSizeSpec })
                        },
                        label = "habit-month-grid",
                    ) { month ->
                        val monthTable =
                            remember(monthlyTables, month) {
                                monthlyTables.getOrPut(month) {
                                    HabitLogic.monthlyTable(habit, checkInMap, month, today)
                                }
                            }
                        val leadingBlanks = (month.atDay(1).dayOfWeek.value - 1).coerceIn(0, 6)
                        val paddedCells: List<MonthlyHabitDayCell?> = List(leadingBlanks) { null } + monthTable.days
                        val rows = paddedCells.chunked(7)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            rows.forEach { week ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    for (col in 0 until 7) {
                                        val cell = week.getOrNull(col)
                                        if (cell == null) {
                                            Spacer(Modifier.weight(1f).height(48.dp))
                                        } else {
                                            MonthlyDayTile(
                                                cell = cell,
                                                isToday = cell.date == today,
                                                animateChanges = cell.date == editingDate || cell.date == lastEditedDate,
                                                accent = accent,
                                                accentBg = accentBg,
                                                onClick = {
                                                    if (!cell.isFuture) editingDate = cell.date
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "heatmap") {
                MintCard(modifier = Modifier.padding(bottom = 10.dp), contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.habit_yearly_heatmap_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.habit_heatmap_summary, heatmap.totalCompleted),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    HabitHeatmapCanvas(
                        heatmap = heatmap,
                        accent = accent,
                        emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }

            if (recentLogs.isNotEmpty()) {
                item(key = "logs-header") {
                    SectionLabel(
                        text = stringResource(R.string.habit_logs_title),
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = MintTheme.effects(),
                                placementSpec = MintTheme.spec(),
                                fadeOutSpec = MintTheme.fastEffects(),
                            ),
                    )
                }
                itemsIndexed(recentLogs, key = { _, it -> it.id }) { index, ci ->
                    ExpressiveGroupItem(
                        index = index,
                        count = recentLogs.size,
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = MintTheme.effects(),
                                placementSpec = MintTheme.spec(),
                                fadeOutSpec = MintTheme.fastEffects(),
                            ),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .mintClickable(pressedScale = 0.98f, onClick = { editingDate = ci.date })
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ci.date.toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (ci.note.isNotBlank()) {
                                    Text(
                                        text = ci.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            val statusLabelRes =
                                when (HabitLogic.effectiveStatus(habit, ci)) {
                                    HabitCheckInStatus.COMPLETED -> R.string.habit_status_completed
                                    HabitCheckInStatus.PARTIAL -> R.string.habit_status_partial
                                    HabitCheckInStatus.SKIPPED -> R.string.habit_status_skipped
                                    HabitCheckInStatus.UNACHIEVED, null -> R.string.habit_status_unachieved
                                }
                            val suffix = if (ci.amount > 0 && habit.effectiveTarget > 1) " · ${ci.amount}${habit.unit.trim()}" else ""
                            Text(
                                text = stringResource(statusLabelRes) + suffix,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                            )
                        }
                    }
                }
            }
        }
    }

    val targetDate = editingDate
    if (targetDate != null) {
        HabitCheckInSheet(
            habit = habit,
            date = targetDate,
            existing = checkInMap[targetDate],
            onDismiss = { editingDate = null },
            onSave = { status, amount, note ->
                lastEditedDate = targetDate
                actions.commit(
                    Edits.saveHabitCheckIn(
                        s = snap,
                        habit = habit,
                        date = targetDate,
                        status = status,
                        amount = amount,
                        note = note,
                        description = resources.getString(R.string.habit_checkin_desc, habit.name),
                        now = System.currentTimeMillis(),
                    ),
                )
                editingDate = null
            },
            onClear = {
                lastEditedDate = targetDate
                actions.commit(
                    Edits.clearHabitCheckIn(
                        s = snap,
                        habit = habit,
                        date = targetDate,
                        description = resources.getString(R.string.habit_checkin_clear_desc, habit.name),
                        now = System.currentTimeMillis(),
                    ),
                )
                editingDate = null
            },
        )
    }
}

@Composable
private fun StatMetric(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accent,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MonthlyDayTile(
    cell: MonthlyHabitDayCell,
    isToday: Boolean,
    animateChanges: Boolean,
    accent: Color,
    accentBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetBg =
        when (cell.status) {
            HabitCheckInStatus.COMPLETED -> accent
            HabitCheckInStatus.PARTIAL -> accentBg
            HabitCheckInStatus.SKIPPED -> MaterialTheme.colorScheme.surfaceContainerHighest
            HabitCheckInStatus.UNACHIEVED, null -> MaterialTheme.colorScheme.surfaceContainerLow
        }
    val targetFg =
        when {
            cell.status == HabitCheckInStatus.COMPLETED -> MaterialTheme.colorScheme.surface
            cell.isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.onSurface
        }
    val isSkipped = cell.status == HabitCheckInStatus.SKIPPED
    val bgState =
        if (animateChanges) {
            animateColorAsState(
                targetValue = targetBg,
                animationSpec = MintTheme.effects(),
                label = "habit-day-bg",
            )
        } else {
            null
        }
    val fgState =
        if (animateChanges) {
            animateColorAsState(
                targetValue = targetFg,
                animationSpec = MintTheme.effects(),
                label = "habit-day-fg",
            )
        } else {
            null
        }
    val skippedProgressState =
        if (animateChanges) {
            animateFloatAsState(
                targetValue = if (isSkipped) 1f else 0f,
                animationSpec = if (isSkipped) MintTheme.expressivePop() else MintTheme.tuckExit(),
                label = "habit-day-skipped",
            )
        } else {
            null
        }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(shape)
                .drawBehind {
                    drawRect(bgState?.value ?: targetBg)
                }.then(
                    if (isToday) {
                        // ui-lint-ok: today indicator ring
                        Modifier.border(1.5.dp, accent, shape)
                    } else {
                        Modifier
                    },
                ).mintClickable(enabled = !cell.isFuture, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = cell.date.dayOfMonth.toString(),
            style =
                MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                ),
            color = { fgState?.value ?: targetFg },
        )
        if (skippedProgressState != null) {
            Text(
                text = "-",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .then(if (isSkipped) Modifier else Modifier.clearAndSetSemantics {})
                        .graphicsLayer {
                            val p = skippedProgressState.value
                            alpha = p.coerceIn(0f, 1f)
                            scaleX = 0.6f + 0.4f * p
                            scaleY = 0.6f + 0.4f * p
                        },
            )
        } else if (isSkipped) {
            Text(
                text = "-",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
            )
        }
    }
}

/** 标准 Compose Canvas 绘制的 365 天年度习惯热力图（7 行 × 53 列）。 */
@Composable
fun HabitHeatmapCanvas(
    heatmap: YearlyHabitHeatmap,
    accent: Color,
    emptyColor: Color,
    modifier: Modifier = Modifier,
) {
    val days = heatmap.days
    val startOffset = (heatmap.startDate.dayOfWeek.value - 1).coerceIn(0, 6)
    val totalSlots = startOffset + days.size
    val columns = ((totalSlots + 6) / 7).coerceAtLeast(1)
    val cellDp = 11.dp
    val gapDp = 3.dp
    val totalWidth = (cellDp + gapDp) * columns
    val totalHeight = (cellDp + gapDp) * 7
    val scrollState = rememberScrollState()

    val levelColors =
        listOf(
            emptyColor,
            accent.copy(alpha = 0.25f),
            accent.copy(alpha = 0.50f),
            accent.copy(alpha = 0.78f),
            accent,
        )

    Row(modifier = modifier.fillMaxWidth().horizontalScroll(scrollState)) {
        Canvas(modifier = Modifier.width(totalWidth).height(totalHeight)) {
            val cellPx = cellDp.toPx()
            val gapPx = gapDp.toPx()
            val stride = cellPx + gapPx
            val radius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
            days.forEachIndexed { idx, day ->
                val slot = startOffset + idx
                val col = slot / 7
                val row = slot % 7
                val color = levelColors[day.intensityLevel.coerceIn(0, 4)]
                drawRoundRect(
                    color = color,
                    topLeft = Offset(col * stride, row * stride),
                    size = Size(cellPx, cellPx),
                    cornerRadius = radius,
                )
            }
        }
    }
}
