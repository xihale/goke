package app.goke.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.habit.HabitLogic
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.Snapshot
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.adjustedAmountForStatusChange
import app.goke.ui.components.isHabitCheckInDraftDirty
import app.goke.ui.components.isHabitCheckInPartialAmountValid
import app.goke.ui.components.mintClickable
import app.goke.ui.components.supportsPartialCheckIn
import app.goke.ui.liveSnapshot
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTodayGated
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import java.time.LocalDate

/**
 * 习惯打卡主列表页：展示今日活跃习惯、一键打卡/累加/手动定量弹窗，以及已归档习惯折叠区。
 */
@Composable
fun HabitsScreen(onBack: () -> Unit) {
    val resources = LocalResources.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val nowState = rememberNowGatedState()
    val today by rememberTodayGated(nowState)

    val active = remember(snap.habits) { HabitLogic.activeHabits(snap.habits) }
    val archived = remember(snap.habits) { HabitLogic.archivedHabits(snap.habits) }
    val checkInMaps = remember(snap.habitCheckIns) { HabitLogic.checkInMapsByHabit(snap.habitCheckIns) }
    var showArchived by remember { mutableStateOf(false) }
    var manualTarget by remember { mutableStateOf<Habit?>(null) }

    val completedTodayCount =
        remember(active, checkInMaps, today) {
            active.count { h ->
                val ci = checkInMaps[h.id]?.get(today)
                HabitLogic.isAchieved(h, ci)
            }
        }

    MintScreen(
        title = stringResource(R.string.habit_title),
        onBack = onBack,
        actions = {
            IconButton(onClick = { nav.push(Route.HabitEdit()) }) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.habit_add_action))
            }
        },
    ) {
        MintContentSwap(
            targetState = active.isEmpty() && archived.isEmpty(),
            modifier = Modifier.fillMaxSize(),
            label = "habits-content",
        ) { isEmpty ->
            if (isEmpty) {
                EmptyState(
                    title = stringResource(R.string.habit_empty_title),
                    hint = stringResource(R.string.habit_empty_hint),
                    actionLabel = stringResource(R.string.habit_add_action),
                    onAction = { nav.push(Route.HabitEdit()) },
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "summary") {
                        MintCard(
                            modifier =
                                Modifier
                                    .animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ).padding(bottom = 10.dp),
                            contentPadding = PaddingValues(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.habit_today_progress, completedTodayCount, active.size),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = stringResource(R.string.habit_today_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { nav.push(Route.HabitEdit()) }) {
                                    Text(stringResource(R.string.habit_add_action))
                                }
                            }
                        }
                    }

                    itemsIndexed(active, key = { _, it -> it.id }) { index, habit ->
                        val habitCheckIns = checkInMaps[habit.id].orEmpty()
                        val checkIn = habitCheckIns[today]
                        val streak =
                            remember(habit, habitCheckIns, today) {
                                HabitLogic.currentStreak(habit, habitCheckIns, today)
                            }
                        HabitRowCard(
                            habit = habit,
                            checkIn = checkIn,
                            streak = streak,
                            index = index,
                            count = active.size,
                            onOpenDetail = { nav.push(Route.HabitDetail(habit.id)) },
                            onQuickCheckIn = {
                                if (habit.checkInMode == HabitCheckInMode.MANUAL) {
                                    manualTarget = habit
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
                            modifier =
                                Modifier.animateItem(
                                    fadeInSpec = MintTheme.effects(),
                                    placementSpec = MintTheme.spec(),
                                    fadeOutSpec = MintTheme.fastEffects(),
                                ),
                        )
                    }

                    if (archived.isNotEmpty()) {
                        item(key = "archived-header") {
                            Row(
                                modifier =
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).fillMaxWidth()
                                        .padding(top = 12.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                SectionLabel(
                                    text = stringResource(R.string.habit_archived_section, archived.size),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { showArchived = !showArchived }) {
                                    Text(
                                        stringResource(
                                            if (showArchived) R.string.habit_hide_archived else R.string.habit_show_archived,
                                        ),
                                    )
                                }
                            }
                        }
                        if (showArchived) {
                            itemsIndexed(archived, key = { _, it -> "arch-${it.id}" }) { index, habit ->
                                ExpressiveGroupItem(
                                    index = index,
                                    count = archived.size,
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
                                                .mintClickable(
                                                    pressedScale = 0.98f,
                                                    onClick = { nav.push(Route.HabitDetail(habit.id)) },
                                                ).padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = habit.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = stringResource(R.string.habit_archived_badge),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                actions.commit(
                                                    Edits.save(
                                                        s = snap,
                                                        r = habit.copy(archived = false, updatedAt = System.currentTimeMillis()),
                                                        description = resources.getString(R.string.habit_unarchive_desc, habit.name),
                                                        now = System.currentTimeMillis(),
                                                    ),
                                                )
                                            },
                                        ) {
                                            Text(stringResource(R.string.habit_unarchive_action))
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

    val target = manualTarget
    if (target != null) {
        val existing = checkInMaps[target.id]?.get(today)
        HabitCheckInSheet(
            habit = target,
            date = today,
            existing = existing,
            onDismiss = { manualTarget = null },
            onSave = { status, amount, note ->
                actions.commit(
                    Edits.saveHabitCheckIn(
                        s = snap,
                        habit = target,
                        date = today,
                        status = status,
                        amount = amount,
                        note = note,
                        description = resources.getString(R.string.habit_checkin_desc, target.name),
                        now = System.currentTimeMillis(),
                    ),
                )
                manualTarget = null
            },
            onClear = {
                actions.commit(
                    Edits.clearHabitCheckIn(
                        s = snap,
                        habit = target,
                        date = today,
                        description = resources.getString(R.string.habit_checkin_clear_desc, target.name),
                        now = System.currentTimeMillis(),
                    ),
                )
                manualTarget = null
            },
        )
    }
}

@Composable
private fun HabitRowCard(
    habit: Habit,
    checkIn: HabitCheckIn?,
    streak: Int,
    index: Int,
    count: Int,
    onOpenDetail: () -> Unit,
    onQuickCheckIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mintColors = MintTheme.colors
    val accent = mintColors.fg(habit.colorIndex)
    val accentBg = mintColors.bg(habit.colorIndex)
    val status = HabitLogic.effectiveStatus(habit, checkIn)
    val achieved = status == HabitCheckInStatus.COMPLETED
    val skipped = status == HabitCheckInStatus.SKIPPED
    val currentAmt = HabitLogic.effectiveAmount(habit, checkIn)
    val target = habit.effectiveTarget
    val progress = HabitLogic.progressRatio(habit, checkIn)
    val reduce = LocalReduceMotion.current
    val checkBg by animateColorAsState(
        targetValue = if (achieved) accent else accentBg,
        animationSpec = MintTheme.effects(),
        label = "habit-check-bg",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = MintTheme.spec(),
        label = "habit-progress",
    )
    val enterFade = MintTheme.effects<Float>()
    val exitFade = MintTheme.fastEffects<Float>()
    val popSpec = MintTheme.expressivePop<Float>()
    var lastPositiveStreak by remember { mutableIntStateOf(streak.coerceAtLeast(1)) }
    if (streak > 0) lastPositiveStreak = streak

    ExpressiveGroupItem(
        index = index,
        count = count,
        modifier = modifier,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .mintClickable(pressedScale = 0.98f, onClick = onOpenDetail)
                    .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconButton(
                onClick = onQuickCheckIn,
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(checkBg),
            ) {
                AnimatedContent(
                    targetState = achieved,
                    transitionSpec = {
                        val transition =
                            if (reduce) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (fadeIn(enterFade) + scaleIn(popSpec, initialScale = 0.8f)) togetherWith fadeOut(exitFade)
                            }
                        transition.using(null)
                    },
                    contentAlignment = Alignment.Center,
                    label = "habit-check-icon",
                ) { isAchieved ->
                    if (isAchieved) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.habit_checkin_action),
                            tint = MaterialTheme.colorScheme.surface,
                        )
                    } else {
                        Text(
                            text =
                                if (habit.checkInMode == HabitCheckInMode.AUTO_INCREMENT) {
                                    "+${habit.effectiveIncrement}"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = habit.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    AnimatedVisibility(
                        visible = streak > 0,
                        enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.tuckExit()),
                    ) {
                        Tag(
                            text = stringResource(R.string.habit_streak_short, lastPositiveStreak),
                            fg = accent,
                            bg = accentBg,
                        )
                    }
                    AnimatedVisibility(
                        visible = skipped,
                        enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.tuckExit()),
                    ) {
                        Tag(
                            text = stringResource(R.string.habit_status_skipped),
                            fg = MaterialTheme.colorScheme.onSurfaceVariant,
                            bg = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
                val subtitle =
                    when {
                        habit.effectiveTarget > 1 -> {
                            val unitText = habit.unit.trim()
                            stringResource(R.string.habit_progress_label, currentAmt, target, unitText)
                        }

                        achieved -> {
                            stringResource(R.string.habit_status_completed)
                        }

                        skipped -> {
                            stringResource(R.string.habit_status_skipped)
                        }

                        else -> {
                            stringResource(R.string.habit_status_pending)
                        }
                    }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (habit.effectiveTarget > 1) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = accent,
                        trackColor = accentBg,
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 紧凑习惯入口卡片：供今日页与待办页共用，支持 3 步内直接打卡并进入完整习惯页。 */
@Composable
fun HabitEntryCard(
    snap: Snapshot,
    date: LocalDate,
    onOpenHabits: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onQuickCheckIn: (Habit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = remember(snap.habits) { HabitLogic.activeHabits(snap.habits) }
    val checkInMaps = remember(snap.habitCheckIns) { HabitLogic.checkInMapsByHabit(snap.habitCheckIns) }
    val scheduled = remember(active, date) { active.filter { HabitLogic.isScheduledOn(it, date) } }
    val displayList = if (scheduled.isNotEmpty()) scheduled else active
    val doneCount =
        remember(displayList, checkInMaps, date) {
            displayList.count { h ->
                val ci = checkInMaps[h.id]?.get(date)
                HabitLogic.isAchieved(h, ci)
            }
        }

    MintCard(
        onClick = onOpenHabits,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.habit_entry_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text =
                        if (displayList.isEmpty()) {
                            stringResource(R.string.habit_entry_empty)
                        } else {
                            stringResource(R.string.habit_today_progress, doneCount, displayList.size)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = stringResource(R.string.habit_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (displayList.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val previewHabits = displayList.take(3)
            val scheme = MaterialTheme.colorScheme
            val reduce = LocalReduceMotion.current
            val enterFade = MintTheme.effects<Float>()
            val exitFade = MintTheme.fastEffects<Float>()
            val popSpec = MintTheme.expressivePop<Float>()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                previewHabits.forEachIndexed { index, habit ->
                    val ci = checkInMaps[habit.id]?.get(date)
                    val achieved = HabitLogic.isAchieved(habit, ci)
                    val labelColor by animateColorAsState(
                        targetValue = if (achieved) scheme.primary else scheme.onSurface,
                        animationSpec = MintTheme.fastEffects(),
                        label = "habit-entry-label",
                    )
                    ExpressiveGroupItem(
                        index = index,
                        count = previewHabits.size,
                        color = scheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .semantics { toggleableState = ToggleableState(achieved) }
                                    .mintClickable(
                                        pressedScale = 0.98f,
                                        role = Role.Checkbox,
                                        onClick = {
                                            if (habit.checkInMode == HabitCheckInMode.MANUAL) {
                                                onOpenDetail(habit.id)
                                            } else {
                                                onQuickCheckIn(habit)
                                            }
                                        },
                                    ).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = habit.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (achieved) FontWeight.SemiBold else FontWeight.Normal,
                                color = labelColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            AnimatedContent(
                                targetState = achieved,
                                modifier = Modifier.size(18.dp),
                                transitionSpec = {
                                    val transition =
                                        if (reduce) {
                                            EnterTransition.None togetherWith ExitTransition.None
                                        } else {
                                            (fadeIn(enterFade) + scaleIn(popSpec, initialScale = 0.8f)) togetherWith fadeOut(exitFade)
                                        }
                                    transition.using(null)
                                },
                                contentAlignment = Alignment.Center,
                                label = "habit-entry-check-icon",
                            ) { isAchieved ->
                                if (isAchieved) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.primary,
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

/** 单日打卡/补签底部抽屉（供手动定量打卡与历史日期补签/跳过共用）。 */
@Composable
fun HabitCheckInSheet(
    habit: Habit,
    date: LocalDate,
    existing: HabitCheckIn?,
    onDismiss: () -> Unit,
    onSave: (status: HabitCheckInStatus, amount: Int, note: String) -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val allowPartial = supportsPartialCheckIn(habit)
    val initialStatus =
        remember(habit.id, date, existing?.id, allowPartial) {
            HabitLogic
                .effectiveStatus(habit, existing)
                ?.takeUnless { it == HabitCheckInStatus.PARTIAL && !allowPartial }
                ?: HabitCheckInStatus.COMPLETED
        }
    val initialAmountText =
        remember(habit.id, date, existing?.id) {
            (existing?.amount?.takeIf { it > 0 } ?: habit.effectiveTarget).toString()
        }
    val initialNote = remember(habit.id, date, existing?.id) { existing?.note.orEmpty() }
    var status by remember(habit.id, date, existing?.id, allowPartial) { mutableStateOf(initialStatus) }
    var amountText by remember(habit.id, date, existing?.id) { mutableStateOf(initialAmountText) }
    var note by remember(habit.id, date, existing?.id) { mutableStateOf(initialNote) }
    var showDiscardConfirm by remember(habit.id, date, existing?.id) { mutableStateOf(false) }

    val showAmountField =
        habit.checkInMode != HabitCheckInMode.COMPLETE_ALL &&
            (status == HabitCheckInStatus.COMPLETED || status == HabitCheckInStatus.PARTIAL)
    val partialAmountValid = isHabitCheckInPartialAmountValid(habit, status, amountText)
    val partialAmountError = status == HabitCheckInStatus.PARTIAL && !partialAmountValid
    val hasExistingRecord = existing != null && existing.deletedAt == null
    val isDirty =
        isHabitCheckInDraftDirty(
            status = status,
            amountText = amountText,
            note = note,
            showAmountField = showAmountField,
            initialStatus = initialStatus,
            initialAmountText = initialAmountText,
            initialNote = initialNote,
        )

    fun requestDismiss() {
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
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "${habit.name} · $date",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            val statusOptions =
                buildList {
                    add(HabitCheckInStatus.COMPLETED to stringResource(R.string.habit_status_completed))
                    if (allowPartial) {
                        add(HabitCheckInStatus.PARTIAL to stringResource(R.string.habit_status_partial))
                    }
                    add(HabitCheckInStatus.SKIPPED to stringResource(R.string.habit_status_skipped))
                    add(HabitCheckInStatus.UNACHIEVED to stringResource(R.string.habit_status_unachieved))
                }
            FlatOptionGroup(
                options = statusOptions,
                selected = status,
                onSelect = { st ->
                    status = st
                    amountText =
                        adjustedAmountForStatusChange(
                            habit = habit,
                            targetStatus = st,
                            currentAmountText = amountText,
                            initialAmountText = initialAmountText,
                        )
                },
            )

            AnimatedVisibility(
                visible = showAmountField,
                enter = fadeIn(MintTheme.effects()) + expandVertically(MintTheme.spec()),
                exit = fadeOut(MintTheme.fastEffects()) + shrinkVertically(MintTheme.tuckExit()),
            ) {
                TonalField(
                    label =
                        stringResource(
                            R.string.habit_checkin_amount_label,
                            habit.effectiveTarget,
                            habit.unit.trim(),
                        ),
                    value = amountText,
                    onChange = { input -> amountText = input.filter { it.isDigit() } },
                    number = true,
                    singleLine = true,
                    isError = partialAmountError,
                    supporting =
                        if (status == HabitCheckInStatus.PARTIAL) {
                            stringResource(R.string.habit_checkin_partial_amount_hint, habit.effectiveTarget)
                        } else {
                            null
                        },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            TonalField(
                label = stringResource(R.string.habit_checkin_note_label),
                value = note,
                onChange = { note = it },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasExistingRecord && onClear != null) {
                    TextButton(
                        onClick = onClear,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.habit_checkin_clear_action))
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = ::requestDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = {
                            val parsed =
                                when (status) {
                                    HabitCheckInStatus.PARTIAL -> amountText.trim().toIntOrNull() ?: return@Button
                                    HabitCheckInStatus.COMPLETED -> amountText.trim().toIntOrNull() ?: habit.effectiveTarget
                                    HabitCheckInStatus.SKIPPED, HabitCheckInStatus.UNACHIEVED -> 0
                                }
                            onSave(status, parsed, note)
                        },
                        enabled = partialAmountValid,
                    ) {
                        Text(stringResource(R.string.save))
                    }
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
