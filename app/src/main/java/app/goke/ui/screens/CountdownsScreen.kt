package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.CountdownEntry
import app.goke.core.agenda.CountdownFilter
import app.goke.core.agenda.CountdownSchedule
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.ColorPicker
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DatePickerDlg
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.isCountdownDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.fullDate
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.Flag
import app.goke.ui.theme.LocalMintColors
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/** 倒数日中心：统一管理自定义倒数日（[EventKind.COUNTDOWN]）与考试日程（[EventKind.EXAM]）。 */
@Composable
fun CountdownsScreen(
    onBack: () -> Unit,
    openCreateOnStart: Boolean = false,
) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val today = remember { LocalDate.now() }

    var filter by rememberSaveable { mutableStateOf(CountdownFilter.ALL) }
    var groupByCategory by rememberSaveable { mutableStateOf(false) }
    var completedExpanded by rememberSaveable { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<Event?>(null) }

    LaunchedEffect(openCreateOnStart) {
        if (openCreateOnStart) {
            editingEvent = null
            showEditSheet = true
        }
    }

    val schedule =
        remember(snap, today, filter) {
            CountdownSchedule.build(snap = snap, today = today).filtered(filter)
        }

    fun togglePin(entry: CountdownEntry) {
        scope.launch {
            val updated = entry.event.copy(important = !entry.isPinned)
            val desc =
                resources.getString(
                    if (updated.important) R.string.countdowns_pinned_desc else R.string.countdowns_unpinned_desc,
                    entry.title,
                )
            actions.commit(
                ChangeSet(
                    id = Ids.next(),
                    description = desc,
                    changes = listOf(Change.Modify(entry.event, updated)),
                ),
            )
            actions.feedback(FeedbackEvent.SUCCESS)
        }
    }

    fun saveCountdown(
        existing: Event?,
        saved: Event,
    ) {
        val isCreate = existing == null
        val change = if (isCreate) Change.Add(saved) else Change.Modify(existing, saved)
        val desc =
            resources.getString(
                if (isCreate) R.string.countdowns_created_desc else R.string.countdowns_updated_desc,
                saved.title,
            )
        val toastMessage =
            resources.getString(
                if (isCreate) R.string.countdowns_created_toast else R.string.countdowns_updated_toast,
            )
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.commit(
            cs = ChangeSet(id = Ids.next(), description = desc, changes = listOf(change)),
            message = toastMessage,
            undoable = false,
        )
        if (isCreate && saved.kind == EventKind.COUNTDOWN && filter == CountdownFilter.EXAM) {
            filter = CountdownFilter.ALL
        }
        showEditSheet = false
        editingEvent = null
    }

    fun deleteCountdown(event: Event) {
        actions.feedback(FeedbackEvent.DELETE)
        actions.commit(
            cs =
                ChangeSet(
                    id = Ids.next(),
                    description = resources.getString(R.string.countdowns_deleted_desc, event.title),
                    changes = listOf(Change.Remove(event)),
                ),
            message = resources.getString(R.string.countdowns_deleted_toast),
            undoable = true,
        )
        showEditSheet = false
        editingEvent = null
    }

    val filterOptions =
        listOf(
            CountdownFilter.ALL to stringResource(R.string.countdowns_filter_all),
            CountdownFilter.CUSTOM to stringResource(R.string.countdowns_filter_custom),
            CountdownFilter.EXAM to stringResource(R.string.countdowns_filter_exam),
        )

    MintScreen(
        title = stringResource(R.string.countdowns_title),
        onBack = onBack,
        actions = {
            IconButton(
                onClick = {
                    editingEvent = null
                    showEditSheet = true
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.countdowns_add_action),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            InlineTabStrip(
                options = filterOptions,
                selected = filter,
                onSelect = { filter = it },
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            MintContentSwap(
                targetState = schedule.isEmpty,
                modifier = Modifier.fillMaxWidth().weight(1f),
                label = "countdowns-content",
            ) { isEmpty ->
                if (isEmpty) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    ) {
                        if (filter == CountdownFilter.EXAM) {
                            EmptyState(
                                title = stringResource(R.string.countdowns_exam_empty_title),
                                hint = stringResource(R.string.countdowns_exam_empty_hint),
                                icon = Icons.Rounded.Flag,
                                actionLabel = stringResource(R.string.countdowns_exam_empty_action),
                                onAction = { filter = CountdownFilter.ALL },
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        } else {
                            EmptyState(
                                title = stringResource(R.string.countdowns_empty_title),
                                hint = stringResource(R.string.countdowns_empty_hint),
                                icon = Icons.Rounded.Flag,
                                actionLabel = stringResource(R.string.countdowns_add_action),
                                onAction = {
                                    editingEvent = null
                                    showEditSheet = true
                                },
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item(key = "group_toggle") {
                            ExpressiveGroup(
                                modifier =
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).padding(top = 6.dp),
                            ) {
                                item {
                                    SwitchRow(
                                        title = stringResource(R.string.countdowns_group_by_category),
                                        subtitle = null,
                                        checked = groupByCategory,
                                        onChange = { groupByCategory = it },
                                    )
                                }
                            }
                        }

                        val pinned = schedule.pinnedUpcoming
                        if (pinned.isNotEmpty()) {
                            item(key = "header_pinned") {
                                SectionLabel(
                                    text = stringResource(R.string.countdowns_section_pinned, pinned.size),
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).padding(top = 12.dp),
                                )
                            }
                            itemsIndexed(pinned, key = { _, e -> "entry:${e.id}" }) { index, entry ->
                                CountdownCard(
                                    entry = entry,
                                    index = index,
                                    count = pinned.size,
                                    onClick = {
                                        editingEvent = entry.event
                                        showEditSheet = true
                                    },
                                    onTogglePin = { togglePin(entry) },
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                )
                            }
                        }

                        val remaining = schedule.unpinnedUpcoming
                        if (remaining.isNotEmpty()) {
                            if (groupByCategory) {
                                val uncategorizedLabel = resources.getString(R.string.countdowns_uncategorized)
                                val grouped =
                                    remaining.groupBy { entry ->
                                        entry.category.ifBlank { uncategorizedLabel }
                                    }
                                grouped.forEach { (categoryName, entries) ->
                                    item(key = "cat_header:$categoryName") {
                                        SectionLabel(
                                            text = "$categoryName · ${entries.size}",
                                            modifier =
                                                Modifier
                                                    .animateItem(
                                                        fadeInSpec = MintTheme.effects(),
                                                        placementSpec = MintTheme.spec(),
                                                        fadeOutSpec = MintTheme.fastEffects(),
                                                    ).padding(top = 12.dp),
                                        )
                                    }
                                    itemsIndexed(entries, key = { _, e -> "entry:${e.id}" }) { index, entry ->
                                        CountdownCard(
                                            entry = entry,
                                            index = index,
                                            count = entries.size,
                                            onClick = {
                                                editingEvent = entry.event
                                                showEditSheet = true
                                            },
                                            onTogglePin = { togglePin(entry) },
                                            modifier =
                                                Modifier.animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ),
                                        )
                                    }
                                }
                            } else {
                                item(key = "header_upcoming") {
                                    SectionLabel(
                                        text = stringResource(R.string.countdowns_section_upcoming, remaining.size),
                                        modifier =
                                            Modifier
                                                .animateItem(
                                                    fadeInSpec = MintTheme.effects(),
                                                    placementSpec = MintTheme.spec(),
                                                    fadeOutSpec = MintTheme.fastEffects(),
                                                ).padding(top = 12.dp),
                                    )
                                }
                                itemsIndexed(remaining, key = { _, e -> "entry:${e.id}" }) { index, entry ->
                                    CountdownCard(
                                        entry = entry,
                                        index = index,
                                        count = remaining.size,
                                        onClick = {
                                            editingEvent = entry.event
                                            showEditSheet = true
                                        },
                                        onTogglePin = { togglePin(entry) },
                                        modifier =
                                            Modifier.animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ),
                                    )
                                }
                            }
                        }

                        if (schedule.completed.isNotEmpty()) {
                            item(key = "header_completed") {
                                val chevronRotation by animateFloatAsState(
                                    targetValue = if (completedExpanded) 180f else 0f,
                                    animationSpec = MintTheme.spec(),
                                    label = "countdown-completed-chevron",
                                )
                                Box(
                                    modifier =
                                        Modifier
                                            .animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ).fillMaxWidth()
                                            .padding(top = 12.dp),
                                ) {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .clip(MaterialTheme.shapes.medium)
                                                .mintClickable(role = Role.Button) {
                                                    completedExpanded = !completedExpanded
                                                }.padding(horizontal = 4.dp)
                                                .testTag("countdown_completed_header"),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text =
                                                stringResource(
                                                    R.string.countdowns_section_completed,
                                                    schedule.completed.size,
                                                ),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier =
                                                Modifier
                                                    .size(20.dp)
                                                    .graphicsLayer { rotationZ = chevronRotation },
                                        )
                                    }
                                }
                            }
                            if (completedExpanded) {
                                itemsIndexed(schedule.completed, key = { _, e -> "completed:${e.id}" }) { index, entry ->
                                    CountdownCard(
                                        entry = entry,
                                        index = index,
                                        count = schedule.completed.size,
                                        dimmed = true,
                                        onClick = {
                                            editingEvent = entry.event
                                            showEditSheet = true
                                        },
                                        onTogglePin = null,
                                        modifier =
                                            Modifier.animateItem(
                                                fadeInSpec = MintTheme.effects(),
                                                placementSpec = MintTheme.spec(),
                                                fadeOutSpec = MintTheme.fastEffects(),
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditSheet) {
        CountdownEditSheet(
            event = editingEvent,
            onDismiss = {
                showEditSheet = false
                editingEvent = null
            },
            onSave = { saved -> saveCountdown(editingEvent, saved) },
            onDelete = editingEvent?.let { ev -> { deleteCountdown(ev) } },
        )
    }
}

@Composable
private fun CountdownCard(
    entry: CountdownEntry,
    index: Int,
    count: Int,
    dimmed: Boolean = false,
    onClick: () -> Unit,
    onTogglePin: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val mintColors = LocalMintColors.current
    val accent = mintColors.fg(entry.colorIndex)
    val accentBg = mintColors.bg(entry.colorIndex)
    val displayTone =
        when {
            dimmed -> scheme.onSurfaceVariant
            entry.isToday -> scheme.error
            else -> accent
        }

    val daysLabel =
        when {
            entry.daysRemaining < 0L -> stringResource(R.string.countdowns_days_passed, abs(entry.daysRemaining).toInt())
            entry.daysRemaining == 0L -> stringResource(R.string.countdowns_days_today)
            entry.daysRemaining == 1L -> stringResource(R.string.countdowns_days_tomorrow)
            else -> stringResource(R.string.countdowns_days_left, entry.daysRemaining.toInt())
        }

    val dateLine = "${ctx.fullDate(entry.targetDate)} ${ctx.weekdayShort(entry.targetDate.dayOfWeek.value)}"
    val kindLabel =
        stringResource(
            if (entry.isExam) R.string.countdowns_kind_exam else R.string.countdowns_kind_custom,
        )

    val shape = expressiveItemShape(index, count)

    ExpressiveGroupItem(
        index = index,
        count = count,
        modifier =
            modifier
                .alpha(if (dimmed) 0.72f else 1f)
                .clip(shape)
                .mintClickable(role = Role.Button, onClick = onClick)
                .testTag("countdown_card_${entry.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(displayTone),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    AnimatedVisibility(
                        visible = entry.isPinned && !dimmed,
                        enter = fadeIn(MintTheme.fastEffects()) + expandHorizontally(MintTheme.spec()),
                        exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.spec()),
                    ) {
                        Tag(
                            text = stringResource(R.string.countdowns_pinned_badge),
                            bg = scheme.primaryContainer,
                            fg = scheme.onPrimaryContainer,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = dateLine,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Tag(
                        text = entry.category.ifBlank { kindLabel },
                        bg = if (entry.isExam) scheme.tertiaryContainer else accentBg,
                        fg = if (entry.isExam) scheme.onTertiaryContainer else accent,
                    )
                }
                if (entry.note.isNotBlank()) {
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = daysLabel,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = displayTone,
                    maxLines = 1,
                )
                if (onTogglePin != null) {
                    val starTint by animateColorAsState(
                        targetValue = if (entry.isPinned) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.35f),
                        animationSpec = MintTheme.fastEffects(),
                        label = "countdown-pin-tint",
                    )
                    IconButton(
                        onClick = onTogglePin,
                        modifier = Modifier.size(48.dp).testTag("countdown_pin_${entry.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription =
                                stringResource(
                                    if (entry.isPinned) R.string.countdowns_unpin_action else R.string.countdowns_pin_action,
                                ),
                            tint = starTint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CountdownEditSheet(
    event: Event?,
    onDismiss: () -> Unit,
    onSave: (Event) -> Unit,
    onDelete: (() -> Unit)? = null,
    defaultDate: LocalDate = LocalDate.now().plusDays(7),
) {
    val ctx = LocalContext.current
    val isCreate = event == null
    val initialTitle = remember(event?.id) { event?.title.orEmpty() }
    val initialTargetDate = remember(event?.id) { event?.start?.toLocalDate() ?: defaultDate }
    val initialCategory = remember(event?.id) { event?.category.orEmpty() }
    val initialColorIndex = remember(event?.id) { event?.colorIndex ?: 4 }
    val initialNote = remember(event?.id) { event?.note.orEmpty() }
    val initialPinned = remember(event?.id) { event?.important ?: false }
    var title by remember(event?.id) { mutableStateOf(initialTitle) }
    var targetDate by remember(event?.id) { mutableStateOf(initialTargetDate) }
    var category by remember(event?.id) { mutableStateOf(initialCategory) }
    var colorIndex by remember(event?.id) { mutableIntStateOf(initialColorIndex) }
    var note by remember(event?.id) { mutableStateOf(initialNote) }
    var pinned by remember(event?.id) { mutableStateOf(initialPinned) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember(event?.id) { mutableStateOf(false) }
    var showDiscardConfirm by remember(event?.id) { mutableStateOf(false) }

    val isDirty =
        isCountdownDraftDirty(
            title = title,
            targetDate = targetDate,
            category = category,
            colorIndex = colorIndex,
            note = note,
            pinned = pinned,
            initialTitle = initialTitle,
            initialTargetDate = initialTargetDate,
            initialCategory = initialCategory,
            initialColorIndex = initialColorIndex,
            initialNote = initialNote,
            initialPinned = initialPinned,
        )

    fun requestDismiss() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    val trimmedTitle = title.trim()
    val canSave = trimmedTitle.isNotEmpty()
    val categoryPresets =
        listOf(
            stringResource(R.string.countdowns_category_preset_exam),
            stringResource(R.string.countdowns_category_preset_study),
            stringResource(R.string.countdowns_category_preset_life),
            stringResource(R.string.countdowns_category_preset_goal),
        )
    val categoryPresetOptions = categoryPresets.map { it to it }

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
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(if (isCreate) R.string.countdowns_add_action else R.string.countdowns_edit_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            TonalField(
                label = stringResource(R.string.countdowns_field_title),
                value = title,
                onChange = { title = it },
                placeholder = stringResource(R.string.countdowns_field_title_placeholder),
            )
            ExpressiveGroup {
                item {
                    ValueRow(
                        label = stringResource(R.string.countdowns_field_target_date),
                        value = "${ctx.fullDate(targetDate)} ${ctx.weekdayShort(targetDate.dayOfWeek.value)}",
                        onClick = { pickDate = true },
                    )
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.countdowns_field_pin),
                        subtitle = stringResource(R.string.countdowns_field_pin_desc),
                        checked = pinned,
                        onChange = { pinned = it },
                    )
                }
            }
            TonalField(
                label = stringResource(R.string.countdowns_field_category),
                value = category,
                onChange = { category = it },
                placeholder = stringResource(R.string.countdowns_field_category_placeholder),
            )
            InlineTabStrip(
                options = categoryPresetOptions,
                selected = category.trim(),
                onSelect = { preset -> category = if (category.trim() == preset) "" else preset },
                contentPadding = PaddingValues(0.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.countdowns_field_color),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                ColorPicker(
                    selected = colorIndex,
                    onSelect = { colorIndex = it },
                )
            }
            TonalField(
                label = stringResource(R.string.countdowns_field_note),
                value = note,
                onChange = { note = it },
                placeholder = stringResource(R.string.countdowns_field_note_placeholder),
                singleLine = false,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.delete),
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = ::requestDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel), maxLines = 1)
                }
                Button(
                    onClick = {
                        val isExamEvent = event?.kind == EventKind.EXAM
                        val startLdt =
                            if (isExamEvent && !event.allDay) {
                                targetDate.atTime(event.start.toLocalTime())
                            } else {
                                targetDate.atStartOfDay()
                            }
                        val endLdt =
                            if (isExamEvent && !event.allDay) {
                                targetDate.atTime(event.end.toLocalTime())
                            } else {
                                targetDate.atTime(LocalTime.of(23, 59))
                            }
                        val built =
                            if (event != null) {
                                event.copy(
                                    title = trimmedTitle,
                                    start = startLdt,
                                    end = endLdt,
                                    allDay = if (isExamEvent) event.allDay else true,
                                    category = category.trim(),
                                    colorIndex = colorIndex,
                                    note = note.trim(),
                                    important = pinned,
                                )
                            } else {
                                Event(
                                    id = Ids.next(),
                                    title = trimmedTitle,
                                    start = startLdt,
                                    end = endLdt,
                                    allDay = true,
                                    category = category.trim(),
                                    colorIndex = colorIndex,
                                    note = note.trim(),
                                    kind = EventKind.COUNTDOWN,
                                    source = Source.MANUAL,
                                    important = pinned,
                                )
                            }
                        onSave(built)
                    },
                    enabled = canSave,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.save), maxLines = 1)
                }
            }
        }
    }

    if (pickDate) {
        DatePickerDlg(
            initial = targetDate,
            onDismiss = { pickDate = false },
            onPick = {
                targetDate = it
                pickDate = false
            },
        )
    }

    if (confirmDelete && onDelete != null) {
        val displayTitle = event?.title.orEmpty().ifBlank { trimmedTitle }
        ConfirmDialog(
            title = stringResource(R.string.countdowns_delete_confirm_title),
            text = stringResource(R.string.countdowns_delete_confirm_message, displayTitle),
            confirm = stringResource(R.string.delete),
            onConfirm = onDelete,
            onDismiss = { confirmDelete = false },
            danger = true,
        )
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
