package app.goke.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.model.TaskTemplate
import app.goke.core.todo.Bucket
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickAddConfig
import app.goke.core.todo.QuickAddResult
import app.goke.core.todo.QuickBatchItem
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.HoldDragMenu
import app.goke.ui.components.HoldDragOption
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.Tag
import app.goke.ui.components.mintClickable
import app.goke.ui.dueLabel
import app.goke.ui.hm
import app.goke.ui.icons.Event
import app.goke.ui.icons.Flag
import app.goke.ui.icons.Inbox
import app.goke.ui.icons.LocalOffer
import app.goke.ui.icons.NotificationsActive
import app.goke.ui.icons.NotificationsNone
import app.goke.ui.icons.OpenInFull
import app.goke.ui.icons.Repeat
import app.goke.ui.icons.School
import app.goke.ui.icons.Widgets
import app.goke.ui.reduceMotion
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** 工具栏就地展开的选择面板（不弹浮层，键盘不动）。 */
internal enum class QuickPanel { LIST, TAG, COURSE, TEMPLATE }

/** 优先级档位的快捷语法文字：`!高` / `!中` / `!低`，与 [QuickAdd] 的解析口径一致。 */
internal fun priorityToken(v: Int): Int =
    when (v) {
        3 -> R.string.priority_3
        2 -> R.string.priority_2
        else -> R.string.priority_1
    }

/** 去掉某类片段后（可选）追加新片段，并把光标放到末尾；前缀引导（# / @ / /）后不加多余空格。 */
internal fun rewriteQuickField(
    current: String,
    tokens: List<QuickToken>,
    kinds: Set<QuickTokenKind>,
    add: String?,
): TextFieldValue {
    val removeRanges =
        tokenRanges(current, tokens)
            .filter { it.first.kind in kinds }
            .map { it.second }
            .sortedByDescending { it.first }
    var t = current
    for (r in removeRanges) {
        t = t.substring(0, r.first) + " " + t.substring(r.last + 1)
    }
    t = t.replace(Regex("\\s+"), " ").trim()
    val isPrefixPrompt = add == "#" || add == "@" || add == "/"
    val next =
        when {
            add == null -> t
            isPrefixPrompt && (t == add || t.endsWith(" $add")) -> t
            t.isEmpty() -> if (isPrefixPrompt) add else "$add "
            isPrefixPrompt -> "$t $add"
            else -> "$t $add "
        }
    return TextFieldValue(text = next, selection = TextRange(next.length))
}

/**
 * 快速添加：右下角加号打开，输入区贴在键盘上方。
 * 点「确定」（或键盘完成键）才落库；点空白 / 返回收起即丢弃草稿。
 * 日期、优先级、清单与关联课程在工具条上；点右上角可展开详细编辑。
 * [anchorDate] 不写进输入框，只在没写日期时作为这一天的默认落点。
 */
@Composable
internal fun QuickAddSheet(
    snap: Snapshot,
    nowState: State<LocalDateTime>,
    listFilter: String?,
    defaultBucket: Bucket?,
    focusSignal: Int,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    anchorDate: LocalDate? = null,
    initialWhen: WhenPick? = null,
    acceptShare: Boolean = true,
) {
    val nav = LocalNav.current
    val settings = settingsState()
    val pending = nav.pendingAddText
    var batch by remember { mutableStateOf<List<QuickBatchItem>?>(null) }

    LaunchedEffect(pending) {
        if (acceptShare && pending != null) {
            nav.pendingAddText = null
            val items = QuickAdd.parseLines(pending, nowState.value, settings.quickAddConfig)
            if (items.size > 1) {
                batch = items
            }
        }
    }

    batch?.let { items ->
        val actions = LocalActions.current
        val resources = LocalResources.current
        val batchNow = nowState.value
        BatchPreviewDialog(items, snap, batchNow, onDismiss = { batch = null }) {
            val placed = placeOnAnchor(items, anchorDate, defaultBucket)
            val first = placed.first().result
            val desc = if (placed.size == 1) resources.getString(R.string.add_task_desc, first.title) else resources.getString(R.string.todo_batch_desc, placed.size)
            val msg = if (placed.size == 1) resources.getString(R.string.task_added_toast, first.title) else resources.getString(R.string.todo_batch_toast, placed.size)
            actions.feedback(FeedbackEvent.SUCCESS)
            actions.commit(buildQuickTasks(snap, placed, listFilter, defaultBucket, nowState.value, desc), msg, undoable = placed.size > 1)
            batch = null
        }
    }

    var sheetAlive by remember { mutableStateOf(visible) }
    if (visible && !sheetAlive) sheetAlive = true

    // 未展开且已完全退场时真正早退：跳过内部 UI、BackHandler 与焦点逻辑，
    // 避免今日/日历/待办 3 个 Tab 重复空转与常驻监听。
    if (!visible && !sheetAlive) return

    val now = nowState.value

    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var dismissedTokens by rememberSaveable(stateSaver = DismissedTokensSaver) { mutableStateOf(emptySet()) }
    val text = field.text
    val draft = rememberQuickAddDraftState()
    // 清单就地展开：清单创建 / 覆盖默认清单
    var creatingList by remember { mutableStateOf(false) }
    var selectedListIdOverride by remember { mutableStateOf<String?>(null) }
    var clearedDefaultList by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val parsed =
        remember(text, now, settings.quickAddConfig, dismissedTokens) {
            if (text.isBlank()) null else QuickAdd.parse(text, now, settings.quickAddConfig, dismissedTokens)
        }
    val isTabVisible = LocalTabVisible.current.value
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(isTabVisible) {
        if (!isTabVisible) {
            draft.confirmDiscard = false
            currentOnDismiss()
        }
    }

    LaunchedEffect(visible, initialWhen) {
        if (visible) {
            submitted = false
            draft.panelWhen = initialWhen
        }
    }

    LaunchedEffect(visible) {
        nav.composerOpen = visible
    }
    DisposableEffect(Unit) {
        onDispose { nav.composerOpen = false }
    }
    val focus = remember { FocusRequester() }
    val highlight = rememberQuickAddTokenHighlight(parsed)

    LaunchedEffect(focusSignal) { if (visible && focusSignal > 0) focus.requestFocus() }
    // 打开即弹键盘。日期不写进输入框，避免「今天」占掉标题。
    LaunchedEffect(visible) { if (visible) focus.requestFocus() }

    /** 去掉某类片段后（可选）追加一个新片段，用于快捷条点按。 */
    fun rewrite(
        kinds: Set<QuickTokenKind>,
        add: String?,
    ) {
        val next = rewriteQuickField(field.text, parsed?.tokens.orEmpty(), kinds, add)
        dismissedTokens = pruneDismissedTokens(dismissedTokens, next.text)
        field = next
        focus.requestFocus()
    }

    fun commitItems(items: List<QuickBatchItem>) {
        if (items.isEmpty()) return
        val placed = placeOnAnchor(items, anchorDate, defaultBucket)
        val first = placed.first().result
        val desc = if (placed.size == 1) resources.getString(R.string.add_task_desc, first.title) else resources.getString(R.string.todo_batch_desc, placed.size)
        val wp = draft.panelWhen
        val firstDue = first.due
        val where =
            when {
                placed.size != 1 -> {
                    ""
                }

                wp != null -> {
                    val base = ctx.dueLabel(wp.date.atStartOfDay(), false, now.toLocalDate())
                    val startStr = wp.start?.hm()
                    val endStr = wp.end?.hm()
                    val formatted =
                        when {
                            startStr != null && endStr != null -> "$base $startStr–$endStr"
                            startStr != null -> "$base $startStr"
                            else -> base
                        }
                    " · $formatted"
                }

                firstDue != null -> {
                    " · " + ctx.dueLabel(firstDue, first.dueHasTime, now.toLocalDate())
                }

                else -> {
                    ""
                }
            }
        val msg = if (placed.size == 1) resources.getString(R.string.task_added_toast, first.title) + where else resources.getString(R.string.todo_batch_toast, placed.size)
        val ov = draft.toQuickOverride()
        val effectiveDefaultListId = if (clearedDefaultList) null else (selectedListIdOverride ?: listFilter)
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.commit(buildQuickTasks(snap, placed, effectiveDefaultListId, defaultBucket, now, desc, ov), msg, undoable = placed.size > 1)
    }

    fun clearDraft() {
        field = TextFieldValue("")
        dismissedTokens = emptySet()
        draft.clearPanelState()
        selectedListIdOverride = null
        clearedDefaultList = false
    }

    /** 收起即丢弃：没点「确定」的草稿不落库。 */
    fun discard() {
        clearDraft()
        draft.confirmDiscard = false
        onDismiss()
    }

    val hasDraft = text.isNotBlank() || draft.hasPanelOverrides
    val hasBodyText = parsed != null && !(parsed.tokens.isNotEmpty() && parsed.title == text.trim())

    fun requestDiscard() {
        if (hasDraft) draft.confirmDiscard = true else discard()
    }

    val currentRequestDiscard by rememberUpdatedState(::requestDiscard)

    /** 点「确定」（或键盘完成键）：写了内容就落库，没写就是取消。 */
    fun finish() {
        if (submitted || !hasBodyText) return
        submitted = true
        commitItems(listOf(QuickBatchItem(parsed, null)))
        clearDraft()
        onDismiss()
    }

    fun openDetail() {
        val draftText = parsed?.title?.takeIf { it.isNotBlank() } ?: text.trim().ifBlank { null }
        val wp = draft.panelWhen
        val fallbackDate =
            anchorDate ?: defaultBucket?.let { b ->
                when (val d = TaskLogic.dropDate(b, now.toLocalDate())) {
                    null, TaskLogic.NO_DROP -> if (b == Bucket.TODAY) now.toLocalDate() else null
                    else -> d
                }
            }
        val resolvedCourseId = matchCourse(snap, parsed?.courseName)?.id
        val parsedDue = if (wp == null) parsed?.due else null
        val parsedBlockStart = if (wp == null) parsed?.blockStart else null
        val parsedBlockMinutes = if (wp == null) parsed?.blockMinutes?.takeIf { it > 0 } else null
        val dateArg =
            (wp?.date ?: parsedBlockStart?.toLocalDate() ?: parsedDue?.toLocalDate() ?: if (resolvedCourseId == null) fallbackDate else null)
                ?.toString()
        val startArg =
            (
                wp?.start?.let { LocalDateTime.of(wp.date, it) }
                    ?: parsedBlockStart
                    ?: parsedDue?.takeIf { parsed?.dueHasTime == true }
            )?.toString()
        val endArg =
            (
                wp?.let { w -> if (w.start != null && w.minutes != null) LocalDateTime.of(w.date, w.start).plusMinutes(w.minutes.toLong()) else null }
                    ?: parsedBlockStart?.let { bs -> parsedBlockMinutes?.let { bs.plusMinutes(it.toLong()) } }
            )?.toString()
        val parsedListName = parsed?.listName?.trim()?.takeIf { it.isNotEmpty() }
        val matchedList = parsedListName?.let { n -> snap.lists.firstOrNull { it.name == n } }
        val effectiveDefaultListId = if (clearedDefaultList) null else (selectedListIdOverride ?: listFilter)
        val resolvedListId =
            when {
                matchedList != null -> matchedList.id
                parsedListName != null -> null
                else -> effectiveDefaultListId
            }
        val pendingListNameArg = if (matchedList == null) parsedListName else null
        val priorityArg = parsed?.priority ?: 0
        val tagsArg = parsed?.tags.orEmpty()
        val effectiveRemindList = draft.panelRemindList.ifEmpty { parsed?.remindMinutesList.orEmpty() }
        val effectivePersistent =
            (if (draft.panelRemindList.isNotEmpty()) draft.panelPersistent else (parsed?.remindPersistent == true)) &&
                effectiveRemindList.isNotEmpty()
        val remindArg = effectiveRemindList.firstOrNull()
        val remindListArg = effectiveRemindList.takeIf { it.isNotEmpty() }?.joinToString(",")
        val persistentArg = effectivePersistent
        val effectiveRepeat = parsed?.repeat
        val effectiveFreq = draft.panelFreq ?: effectiveRepeat?.freq
        val freqArg = effectiveFreq?.name
        val intervalArg = (if (draft.panelFreq != null) draft.panelInterval else (effectiveRepeat?.interval ?: 1)).coerceAtLeast(1)
        val effectiveUntil = if (draft.panelFreq != null) draft.panelUntil else effectiveRepeat?.until
        val untilArg = if (effectiveFreq == null) null else effectiveUntil?.toString()
        val effectiveByDays = if (draft.panelFreq != null) draft.panelByDays else effectiveRepeat?.byDays.orEmpty()
        val byDaysArg =
            effectiveByDays
                .takeIf { it.isNotEmpty() && (effectiveFreq == Freq.WEEKLY || effectiveFreq == Freq.MONTHLY || effectiveFreq == Freq.YEARLY) }
                ?.sorted()
                ?.joinToString(",")
        val effectiveByMonths = if (draft.panelFreq != null) draft.panelByMonths else effectiveRepeat?.byMonths.orEmpty()
        val byMonthsArg =
            effectiveByMonths
                .takeIf { it.isNotEmpty() && effectiveFreq == Freq.YEARLY }
                ?.sorted()
                ?.joinToString(",")
        val ignoredArg = encodeDismissedTokens(dismissedTokens)
        // 草稿移交编辑页：浮层清空收起，回来不残留旧文字与面板状态
        clearDraft()
        onDismiss()
        nav.push(
            Route.TodoEdit(
                text = draftText,
                date = dateArg,
                start = startArg,
                end = endArg,
                courseId = resolvedCourseId,
                listId = resolvedListId,
                remindMinutes = remindArg,
                remindList = remindListArg,
                remindPersistent = persistentArg,
                repeatFreq = freqArg,
                repeatInterval = intervalArg,
                repeatUntil = untilArg,
                repeatByDays = byDaysArg,
                repeatByMonths = byMonthsArg,
                ignoredTokens = ignoredArg,
                priority = priorityArg,
                tags = tagsArg,
                pendingListName = pendingListNameArg,
            ),
        )
    }
    val defaultDateLabel =
        when {
            anchorDate != null -> ctx.dueLabel(anchorDate.atStartOfDay(), false, now.toLocalDate())
            defaultBucket == Bucket.TODAY -> stringResource(R.string.today)
            else -> null
        }
    val effectiveDefaultListId = if (clearedDefaultList) null else (selectedListIdOverride ?: listFilter)
    val defaultListLabel = remember(snap.lists, effectiveDefaultListId) { effectiveDefaultListId?.let { id -> snap.lists.firstOrNull { it.id == id }?.name } }

    // ui-lint-ok: 快速添加浮层需要自定义 IME 贴底、手势门控与未保存放弃确认，非标准底部抽屉
    app.goke.ui.components.MintSheetOverlay(
        visible = visible,
        onDismissRequest = { discard() },
        modifier = modifier,
        scrimAlpha = 0.22f,
        canDragDismiss = visible && !draft.whenPanel && !draft.confirmDiscard && !creatingList,
        predictiveBackEnabled = visible && isTabVisible && !draft.whenPanel && !draft.confirmDiscard && !creatingList,
        needsConfirmOnDismiss = hasDraft,
        onDismissConfirmRequest = { currentRequestDiscard() },
        onExited = { sheetAlive = false },
        sheetModifier = Modifier.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        ) {
            QuickAddComposer(
                snap = snap,
                now = now,
                field = field,
                onFieldChange = { next ->
                    dismissedTokens = pruneDismissedTokensOnFieldChange(field, next, dismissedTokens)
                    field = next
                },
                parsed = parsed,
                highlight = highlight,
                focusRequester = focus,
                onDismissToken = { tok -> dismissedTokens = dismissedTokens + tok },
                toolPanel = draft.toolPanel,
                onToolPanelChange = { draft.toolPanel = it },
                panelWhen = draft.panelWhen,
                panelRemindList = draft.panelRemindList,
                panelFreq = draft.panelFreq,
                panelInterval = draft.panelInterval,
                panelByDays = draft.panelByDays,
                panelByMonths = draft.panelByMonths,
                panelPersistent = draft.panelPersistent,
                quickAddConfig = settings.quickAddConfig,
                defaultDateLabel = defaultDateLabel,
                defaultListLabel = defaultListLabel,
                expandLabel = stringResource(R.string.detail_editor_full_edit),
                onExpand = { openDetail() },
                submitLabel = stringResource(R.string.confirm),
                canSubmit = hasBodyText && !submitted,
                onSubmit = { finish() },
                onOpenWhenPanel = { draft.whenPanel = true },
                onSetPanelWhen = { draft.panelWhen = it },
                onSetPanelRemind = draft::setPanelRemind,
                onClearPanelRemind = draft::clearPanelRemind,
                onRewriteToken = { kinds, add ->
                    if (QuickTokenKind.LIST in kinds) {
                        selectedListIdOverride = null
                        clearedDefaultList = add == null
                    }
                    rewrite(kinds, add)
                },
                onCreateList = { creatingList = true },
                onInstantiateTemplate = { tpl ->
                    if (!submitted) {
                        submitted = true
                        val ms = System.currentTimeMillis()
                        val desc = resources.getString(R.string.template_instantiated_desc, tpl.name)
                        val ov = draft.toQuickOverride()
                        val parsedListName = if (hasDraft) parsed?.listName?.trim()?.takeIf { it.isNotEmpty() } else null
                        val matchedList = parsedListName?.let { name -> snap.lists.firstOrNull { it.name == name } }
                        val newList =
                            if (parsedListName != null && matchedList == null) {
                                TaskList(
                                    id = Ids.next(),
                                    name = parsedListName,
                                    colorIndex = snap.lists.size % 8,
                                    sort = snap.lists.size,
                                    updatedAt = ms,
                                )
                            } else {
                                null
                            }
                        val targetSnap = if (newList != null) snap.put(newList) else snap
                        val draftOverride =
                            if (hasDraft) {
                                val course = matchCourse(snap, parsed?.courseName)
                                val panelSchedule = if (course == null) ov?.whenPick?.toTaskSchedule() else null
                                val parsedBlockStart = if (course == null && panelSchedule == null) parsed?.blockStart else null
                                val parsedBlockMinutes =
                                    if (course == null && panelSchedule == null && parsedBlockStart != null) {
                                        parsed?.blockMinutes?.takeIf { it > 0 }
                                    } else {
                                        null
                                    }
                                val resolvedDue =
                                    when {
                                        course != null -> null
                                        panelSchedule != null -> panelSchedule.due
                                        else -> parsed?.due
                                    }
                                val resolvedDueHasTime =
                                    when {
                                        course != null -> false
                                        panelSchedule != null -> panelSchedule.dueHasTime
                                        else -> parsed?.dueHasTime == true
                                    }
                                val resolvedBlockStart =
                                    when {
                                        course != null -> null
                                        panelSchedule != null -> panelSchedule.blockStart
                                        parsedBlockMinutes != null -> parsedBlockStart
                                        else -> null
                                    }
                                val resolvedBlockMinutes =
                                    when {
                                        course != null -> null
                                        panelSchedule != null -> panelSchedule.blockMinutes
                                        else -> parsedBlockMinutes
                                    }
                                val effectiveRemindList = ov?.remindList?.takeIf { it.isNotEmpty() } ?: parsed?.remindMinutesList.orEmpty()
                                val effectivePersistent =
                                    if (ov?.remindList?.isNotEmpty() == true) {
                                        ov.persistent
                                    } else {
                                        parsed?.remindPersistent == true
                                    }
                                app.goke.core.change.TemplateDraftOverride(
                                    title = if (hasBodyText) parsed.title.trim().takeIf { it.isNotEmpty() } else null,
                                    due = resolvedDue,
                                    dueHasTime = resolvedDueHasTime,
                                    blockStart = resolvedBlockStart,
                                    blockMinutes = resolvedBlockMinutes,
                                    repeat = ov?.repeat ?: parsed?.repeat,
                                    remindMinutesList = effectiveRemindList,
                                    remindPersistent = if (effectiveRemindList.isNotEmpty()) effectivePersistent else null,
                                    tags = parsed?.tags.orEmpty(),
                                    priority = parsed?.priority?.takeIf { it > 0 },
                                    listId = matchedList?.id ?: newList?.id,
                                    courseId = course?.id,
                                    dueBeforeNextClass = if (course != null) true else null,
                                )
                            } else {
                                null
                            }
                        val baseCs =
                            app.goke.core.change.Edits.instantiateTemplate(
                                s = targetSnap,
                                template = tpl,
                                description = desc,
                                now = ms,
                                listIdOverride = effectiveDefaultListId,
                                draftOverride = draftOverride,
                            )
                        val cs =
                            if (newList != null) {
                                baseCs.copy(changes = listOf(Change.Add(newList)) + baseCs.changes)
                            } else {
                                baseCs
                            }
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.commit(
                            cs,
                            resources.getString(R.string.template_instantiated_toast, tpl.name),
                            undoable = true,
                        )
                        clearDraft()
                        onDismiss()
                    }
                },
            )
        }
    }

    QuickAddWhenPanel(
        draft = draft,
        parsed = parsed,
        now = now,
        defaultMinutes = settings.defaultBlockMinutes,
        snap = snap,
        onStripTokens = { rewrite(it, null) },
    )
    QuickAddDiscardDialog(
        visible = draft.confirmDiscard,
        onConfirm = { discard() },
        onDismiss = { draft.confirmDiscard = false },
    )
    if (creatingList) {
        NameInputDialog(
            title = stringResource(R.string.list_new_title),
            placeholder = stringResource(R.string.list_name_hint),
            confirmLabel = stringResource(R.string.list_create_action),
            onConfirm = { trimmed ->
                val existingList = snap.lists.firstOrNull { it.name == trimmed }
                val targetList =
                    if (existingList != null) {
                        existingList
                    } else {
                        val nowMs = System.currentTimeMillis()
                        val created = createTaskListRecord(snap, trimmed, nowMs) ?: return@NameInputDialog
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.commit(
                            app.goke.core.change.Edits
                                .save(snap, created, resources.getString(R.string.list_created_desc, created.name), nowMs),
                            resources.getString(R.string.list_created_toast, created.name),
                            undoable = true,
                        )
                        created
                    }
                if (targetList.name.any { it.isWhitespace() }) {
                    clearedDefaultList = false
                    selectedListIdOverride = targetList.id
                    rewrite(setOf(QuickTokenKind.LIST), null)
                } else {
                    clearedDefaultList = false
                    selectedListIdOverride = targetList.id
                    rewrite(setOf(QuickTokenKind.LIST), "#${targetList.name}")
                }
            },
            onDismiss = { creatingList = false },
        )
    }
}

/**
 * 快速添加的统一输入体 + 工具栏（应用内浮层与桌面小组件悬浮层共用）：
 * 右上角展开全屏编辑，中部留白输入区带行内语法着色，底栏左侧可横向滑动容纳日期/优先级/标签/清单/课程，右侧固定发送，
 * 选中属性直接体现在底栏图标或文案上，不再在下方堆砌胶囊。
 */
@Composable
internal fun QuickAddComposer(
    snap: Snapshot,
    now: LocalDateTime,
    field: TextFieldValue,
    onFieldChange: (TextFieldValue) -> Unit,
    parsed: QuickAddResult?,
    highlight: VisualTransformation,
    focusRequester: FocusRequester,
    toolPanel: QuickPanel?,
    onToolPanelChange: (QuickPanel?) -> Unit,
    panelWhen: WhenPick?,
    panelRemindList: List<Int>,
    panelFreq: Freq?,
    panelInterval: Int,
    panelByDays: Set<Int>,
    panelByMonths: Set<Int>,
    expandLabel: String,
    onExpand: () -> Unit,
    submitLabel: String,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    onOpenWhenPanel: () -> Unit,
    onRewriteToken: (Set<QuickTokenKind>, String?) -> Unit,
    defaultDateLabel: String? = null,
    defaultListLabel: String? = null,
    linkedCourse: Course? = null,
    panelPersistent: Boolean = false,
    quickAddConfig: QuickAddConfig = QuickAddConfig.DEFAULT,
    onSetPanelWhen: ((WhenPick?) -> Unit)? = null,
    onSetPanelRemind: ((List<Int>, Boolean) -> Unit)? = null,
    onClearPanelRemind: (() -> Unit)? = null,
    onDismissToken: ((QuickToken) -> Unit)? = null,
    onCreateList: (() -> Unit)? = null,
    onInstantiateTemplate: ((TaskTemplate) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    val today = now.toLocalDate()
    val text = field.text
    val effectiveRemindList = panelRemindList.ifEmpty { parsed?.remindMinutesList.orEmpty() }
    val effectivePersistent =
        if (panelRemindList.isNotEmpty()) {
            panelPersistent
        } else {
            parsed?.remindPersistent == true && effectiveRemindList.isNotEmpty()
        }

    val existingTags =
        remember(snap.tasks) {
            snap.tasks
                .asSequence()
                .filter { it.deletedAt == null }
                .flatMap { it.tags.asSequence() }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(12)
                .toList()
        }
    val activeCourses =
        remember(snap.courses, snap.currentSemester) {
            val semId = snap.currentSemester?.id
            val base = snap.courses.filter { it.deletedAt == null && !it.isExam }
            val scoped = if (semId != null) base.filter { it.semesterId == semId }.ifEmpty { base } else base
            scoped
                .sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.name }))
                .distinctBy { it.name.trim() }
        }

    val parsedDue = parsed?.due
    val parsedRepeat = parsed?.repeat
    val parsedRepeatToken = parsed?.tokens?.firstOrNull { it.kind == QuickTokenKind.REPEAT }
    val effectiveRepeat =
        panelFreq?.let { f ->
            Recurrence(
                freq = f,
                interval = panelInterval.coerceAtLeast(1),
                byDays = if (f == Freq.DAILY) emptySet() else panelByDays,
                byMonths = if (f == Freq.YEARLY) panelByMonths else emptySet(),
            )
        } ?: parsedRepeat
    val whenLabel =
        when {
            panelWhen != null -> {
                val base = ctx.dueLabel(panelWhen.date.atStartOfDay(), false, today)
                val time = panelWhen.start?.hm()
                val end = panelWhen.end?.hm()
                when {
                    time != null && end != null -> "$base $time–$end"
                    time != null -> "$base $time"
                    else -> base
                }
            }

            parsedDue != null -> {
                val bs = parsed.blockStart
                val bm = parsed.blockMinutes
                if (bs != null && bm != null && bm > 0) {
                    val base = ctx.dueLabel(bs.toLocalDate().atStartOfDay(), false, today)
                    "$base ${bs.toLocalTime().hm()}–${bs.plusMinutes(bm.toLong()).toLocalTime().hm()}"
                } else {
                    ctx.dueLabel(parsedDue, parsed.dueHasTime, today)
                }
            }

            effectiveRepeat != null -> {
                freqLabel(
                    effectiveRepeat.freq,
                    null,
                    effectiveRepeat.interval,
                    effectiveRepeat.byDays,
                    null,
                    withUntil = false,
                    byMonths = effectiveRepeat.byMonths,
                )
            }

            panelRemindList.isNotEmpty() -> {
                remindSummaryLabel(panelRemindList)
            }

            else -> {
                defaultDateLabel
            }
        }
    val whenActive =
        panelWhen != null ||
            parsed?.due != null ||
            effectiveRepeat != null ||
            panelRemindList.isNotEmpty() ||
            defaultDateLabel != null

    val listLabel = parsed?.listName ?: defaultListLabel ?: stringResource(R.string.bucket_inbox)
    val listActive = parsed?.listName != null || defaultListLabel != null

    val tagActive = parsed?.tags?.isNotEmpty() == true
    val courseActive = toolPanel == QuickPanel.COURSE || parsed?.courseName != null

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            if (linkedCourse != null) {
                Tag(
                    linkedCourse.name,
                    colors.resolveBg(linkedCourse.colorIndex, linkedCourse.customColor),
                    colors.resolveFg(linkedCourse.colorIndex, linkedCourse.customColor),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp),
            ) {
                var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                val currentText by rememberUpdatedState(text)
                val currentTokens by rememberUpdatedState(parsed?.tokens.orEmpty())
                val currentOnDismissToken by rememberUpdatedState(onDismissToken)
                val hasDismissable =
                    onDismissToken != null && parsed?.tokens.orEmpty().any { it.kind in DISMISSABLE_TOKEN_KINDS }
                // ui-lint-ok: 快添自然语言令牌高亮编辑器
                BasicTextField(
                    value = field,
                    onValueChange = onFieldChange,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .padding(top = 6.dp, bottom = 10.dp),
                    textStyle =
                        MaterialTheme.typography.titleLarge.copy(
                            color = scheme.onSurface,
                            fontWeight = FontWeight.Normal,
                        ),
                    cursorBrush = SolidColor(scheme.primary),
                    maxLines = 4,
                    visualTransformation = highlight,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canSubmit) onSubmit() }),
                    onTextLayout = { textLayout = it },
                    decorationBox = { innerTextField ->
                        Box(
                            Modifier.observeSingleTap(enabled = hasDismissable) { pos ->
                                val layout = textLayout ?: return@observeSingleTap
                                val hit = findTappedToken(layout, currentText, currentTokens, pos) ?: return@observeSingleTap
                                currentOnDismissToken?.invoke(hit)
                            },
                        ) {
                            if (text.isEmpty()) {
                                Text(
                                    stringResource(R.string.quick_add_prompt),
                                    Modifier
                                        .padding(start = 2.dp)
                                        .clearAndSetSemantics {},
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }
        }
        Box(
            modifier =
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .mintClickable(pressedScale = 0.96f, role = Role.Button) { onExpand() }
                    .semantics { contentDescription = expandLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.OpenInFull,
                null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }

    val visiblePanel: QuickPanel? =
        when (toolPanel) {
            QuickPanel.LIST -> QuickPanel.LIST
            QuickPanel.TAG -> QuickPanel.TAG
            QuickPanel.COURSE -> if (linkedCourse == null && activeCourses.isNotEmpty()) QuickPanel.COURSE else null
            QuickPanel.TEMPLATE -> if (onInstantiateTemplate != null) QuickPanel.TEMPLATE else null
            null -> null
        }
    val reduce = reduceMotion()
    AnimatedBottomToolPanel(
        visiblePanel = visiblePanel,
        label = "quick-add-panel",
        reduce = reduce,
    ) { panel ->
        when (panel) {
            QuickPanel.LIST -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                ) {
                    FlatOptionRow(
                        label = stringResource(R.string.bucket_inbox),
                        selected = parsed?.listName == null && defaultListLabel == null,
                        onClick = {
                            onRewriteToken(setOf(QuickTokenKind.LIST), null)
                            onToolPanelChange(null)
                        },
                    )
                    snap.lists.sortedBy { it.sort }.forEach { l ->
                        FlatOptionRow(
                            label = "#${l.name}",
                            selected = parsed?.listName == l.name,
                            onClick = {
                                onRewriteToken(setOf(QuickTokenKind.LIST), "#${l.name}")
                                onToolPanelChange(null)
                            },
                        )
                    }
                    FlatOptionRow(
                        label = stringResource(R.string.quick_add_new_list),
                        selected = false,
                        onClick = {
                            if (onCreateList != null) {
                                onToolPanelChange(null)
                                onCreateList()
                            } else {
                                onRewriteToken(setOf(QuickTokenKind.LIST), "#")
                                onToolPanelChange(null)
                            }
                        },
                    )
                }
            }

            QuickPanel.TAG -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                ) {
                    existingTags.forEach { tag ->
                        val selected = tag in parsed?.tags.orEmpty()
                        FlatOptionRow(
                            label = "@$tag",
                            selected = selected,
                            onClick = {
                                if (selected) {
                                    val cleaned = text.replace(Regex("@${Regex.escape(tag)}\\s*"), "").replace(Regex("\\s+"), " ").trimStart()
                                    onFieldChange(TextFieldValue(cleaned, TextRange(cleaned.length)))
                                } else {
                                    onRewriteToken(emptySet(), "@$tag")
                                }
                                onToolPanelChange(null)
                            },
                        )
                    }
                    FlatOptionRow(
                        label = stringResource(R.string.quick_add_new_tag),
                        selected = false,
                        onClick = {
                            onRewriteToken(emptySet(), "@")
                            onToolPanelChange(null)
                        },
                    )
                }
            }

            QuickPanel.COURSE -> {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.quick_add_course_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (parsed?.courseName != null) {
                            Box(
                                Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                        onRewriteToken(setOf(QuickTokenKind.COURSE), null)
                                        onToolPanelChange(null)
                                    }.padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(R.string.quick_add_unlink_course),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.primary,
                                )
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 176.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        activeCourses.forEach { c ->
                            val shortName = c.name.replace(" ", "")
                            val selected = parsed?.courseName?.equals(shortName, ignoreCase = true) == true
                            val rowBg by animateColorAsState(
                                if (selected) scheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent,
                                MintTheme.fastEffects(),
                                label = "quick-course-bg",
                            )
                            val rowFg by animateColorAsState(
                                if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                                MintTheme.fastEffects(),
                                label = "quick-course-fg",
                            )
                            val checkProgress by animateFloatAsState(
                                if (selected) 1f else 0f,
                                if (selected) MintTheme.expressivePop() else MintTheme.tuckExit(),
                                label = "quick-course-check",
                            )
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(rowBg)
                                    .semantics { this.selected = selected }
                                    .mintClickable(pressedScale = 0.98f, role = Role.RadioButton) {
                                        onRewriteToken(setOf(QuickTokenKind.COURSE), if (selected) null else "/$shortName")
                                        onToolPanelChange(null)
                                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height(16.dp)
                                        .clip(CircleShape)
                                        .background(colors.resolveFg(c.colorIndex, c.customColor)),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = rowFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                                    if (selected || checkProgress > 0.01f) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            null,
                                            tint = scheme.primary,
                                            modifier =
                                                Modifier
                                                    .size(18.dp)
                                                    .graphicsLayer {
                                                        val p = checkProgress
                                                        scaleX = 0.55f + 0.45f * p
                                                        scaleY = 0.55f + 0.45f * p
                                                        alpha = p.coerceIn(0f, 1f)
                                                    },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            QuickPanel.TEMPLATE -> {
                val savedTemplates = remember(snap.taskTemplates) { snap.taskTemplates.sortedByDescending { it.updatedAt } }
                val starterTemplates = remember(resources) { starterTaskTemplates(resources) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 216.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (savedTemplates.isNotEmpty()) {
                        Text(
                            stringResource(R.string.template_section_saved),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        savedTemplates.forEach { tpl ->
                            QuickTemplateOptionRow(
                                template = tpl,
                                onClick = {
                                    onToolPanelChange(null)
                                    onInstantiateTemplate?.invoke(tpl)
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.template_section_starter),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                    starterTemplates.forEach { tpl ->
                        QuickTemplateOptionRow(
                            template = tpl,
                            onClick = {
                                onToolPanelChange(null)
                                onInstantiateTemplate?.invoke(tpl)
                            },
                        )
                    }
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val pickDateDesc = stringResource(R.string.detail_editor_pick_date)
            val quickDueClearLabel = stringResource(R.string.quick_add_due_clear)
            val quickDueOptions =
                buildList {
                    add(HoldDragOption("15m", stringResource(R.string.quick_add_due_15m)))
                    add(HoldDragOption("1h", stringResource(R.string.quick_add_due_1h)))
                    add(HoldDragOption("3h", stringResource(R.string.quick_add_due_3h)))
                    add(HoldDragOption("1d", stringResource(R.string.quick_add_due_1d)))
                    add(HoldDragOption("3d", stringResource(R.string.quick_add_due_3d)))
                    add(HoldDragOption("next_mon", stringResource(R.string.date_next_monday)))
                    if (panelWhen != null || parsed?.due != null) {
                        add(HoldDragOption("clear", quickDueClearLabel, dotColor = scheme.error))
                    }
                }
            HoldDragMenu(
                options = quickDueOptions,
                selected = null,
                onSelect = { key ->
                    val nextPick: WhenPick? =
                        when (key) {
                            "15m" -> {
                                val dt = now.plusMinutes(15).withSecond(0).withNano(0)
                                WhenPick(dt.toLocalDate(), dt.toLocalTime())
                            }

                            "1h" -> {
                                val dt = now.plusHours(1).withSecond(0).withNano(0)
                                WhenPick(dt.toLocalDate(), dt.toLocalTime())
                            }

                            "3h" -> {
                                val dt = now.plusHours(3).withSecond(0).withNano(0)
                                WhenPick(dt.toLocalDate(), dt.toLocalTime())
                            }

                            "1d" -> {
                                val dt = now.plusDays(1).withSecond(0).withNano(0)
                                WhenPick(dt.toLocalDate(), dt.toLocalTime())
                            }

                            "3d" -> {
                                val dt = now.plusDays(3).withSecond(0).withNano(0)
                                WhenPick(dt.toLocalDate(), dt.toLocalTime())
                            }

                            "next_mon" -> {
                                WhenPick(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), null)
                            }

                            else -> {
                                null
                            }
                        }
                    onRewriteToken(setOf(QuickTokenKind.DATE, QuickTokenKind.TIME), null)
                    onSetPanelWhen?.invoke(nextPick)
                },
                onOpenChange = { if (it) onToolPanelChange(null) },
                onTap = { onOpenWhenPanel() },
            ) { expanded ->
                val whenTint by animateColorAsState(
                    if (expanded || whenActive) scheme.primary else scheme.onSurfaceVariant,
                    MintTheme.fastEffects(),
                    label = "quick-when-tint",
                )
                Row(
                    modifier =
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .semantics { if (whenLabel == null) contentDescription = pickDateDesc }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        Icons.Rounded.Event,
                        null,
                        tint = whenTint,
                        modifier = Modifier.size(19.dp),
                    )
                    if (whenLabel != null) {
                        Text(
                            whenLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = whenTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = if (panelWhen?.end != null) 156.dp else 96.dp),
                        )
                    }
                    if (panelFreq != null && panelWhen != null) {
                        Icon(Icons.Rounded.Repeat, null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                    }
                    if (panelRemindList.isNotEmpty() && (panelWhen != null || panelFreq != null)) {
                        Icon(Icons.Rounded.NotificationsNone, null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                    }
                }
            }

            if (panelFreq == null && parsedRepeat != null) {
                val repeatText =
                    freqLabel(
                        parsedRepeat.freq,
                        parsedRepeat.until,
                        parsedRepeat.interval,
                        parsedRepeat.byDays,
                        parsedDue?.toLocalDate(),
                        withUntil = false,
                        byMonths = parsedRepeat.byMonths,
                    )
                val dismissRepeatDesc = stringResource(R.string.quick_add_dismiss_repeat, repeatText)
                val canDismissRepeat = onDismissToken != null && parsedRepeatToken != null
                Box(
                    modifier =
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (canDismissRepeat) {
                                    Modifier
                                        .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                            onDismissToken.invoke(parsedRepeatToken)
                                        }.semantics { contentDescription = dismissRepeatDesc }
                                } else {
                                    Modifier
                                },
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(scheme.primaryContainer.copy(alpha = 0.55f))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Repeat,
                            null,
                            tint = scheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            repeatText,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 96.dp),
                        )
                        if (canDismissRepeat) {
                            Icon(
                                Icons.Rounded.Close,
                                null,
                                tint = scheme.primary.copy(alpha = 0.72f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            val quickRemindOptions =
                listOf(
                    HoldDragOption(1, stringResource(R.string.quick_add_remind), dotColor = scheme.primary),
                    HoldDragOption(2, stringResource(R.string.remind_persistent), dotColor = scheme.error),
                )
            val remindDesc = stringResource(R.string.quick_add_remind)
            val currentRemindMode =
                when {
                    effectiveRemindList.isEmpty() -> 0
                    effectivePersistent -> 2
                    else -> 1
                }
            val remindScale = remember { Animatable(1f) }
            var remindPopReady by remember { mutableStateOf(false) }
            val remindPopSpec = MintTheme.expressivePop<Float>()
            LaunchedEffect(currentRemindMode) {
                if (!remindPopReady) {
                    remindPopReady = true
                    return@LaunchedEffect
                }
                if (reduce) {
                    remindScale.snapTo(1f)
                } else {
                    remindScale.snapTo(0.86f)
                    remindScale.animateTo(1f, remindPopSpec, initialVelocity = 3.0f)
                }
            }
            HoldDragMenu(
                options = quickRemindOptions,
                selected = currentRemindMode,
                onSelect = { mode ->
                    val kw = quickAddConfig.normalizedKeyword
                    if (mode == currentRemindMode) {
                        onClearPanelRemind?.invoke()
                        onRewriteToken(setOf(QuickTokenKind.REMIND), null)
                    } else if (kw.isNotEmpty()) {
                        onClearPanelRemind?.invoke()
                        onRewriteToken(setOf(QuickTokenKind.REMIND), if (mode == 2) "$kw!" else kw)
                    } else {
                        onRewriteToken(setOf(QuickTokenKind.REMIND), null)
                        val mins =
                            if (mode == 2) {
                                quickAddConfig.effectivePersistentRemindMinutes
                            } else {
                                quickAddConfig.effectiveRemindMinutes
                            }
                        onSetPanelRemind?.invoke(mins, mode == 2)
                    }
                },
                onOpenChange = { if (it) onToolPanelChange(null) },
            ) { expanded ->
                val remindTint by animateColorAsState(
                    when {
                        expanded -> scheme.primary
                        currentRemindMode == 2 -> scheme.error
                        currentRemindMode == 1 -> scheme.primary
                        else -> scheme.onSurfaceVariant
                    },
                    MintTheme.fastEffects(),
                    label = "quick-remind-tint",
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .semantics { contentDescription = remindDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (currentRemindMode == 2) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        null,
                        tint = remindTint,
                        modifier =
                            Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    val s = remindScale.value
                                    scaleX = s
                                    scaleY = s
                                },
                    )
                }
            }

            val quickPriorityOptions =
                listOf(
                    HoldDragOption(3, stringResource(R.string.priority_3), dotColor = colors.priorityColor(3)),
                    HoldDragOption(2, stringResource(R.string.priority_2), dotColor = colors.priorityColor(2)),
                    HoldDragOption(1, stringResource(R.string.priority_1), dotColor = colors.priorityColor(1)),
                    HoldDragOption(0, stringResource(R.string.priority_0), dotColor = scheme.outline),
                )
            val priorityDesc = stringResource(R.string.label_priority)
            val currentPriority = parsed?.priority ?: 0
            val flagScale = remember { Animatable(1f) }
            var priorityPopReady by remember { mutableStateOf(false) }
            val flagPopSpec = MintTheme.expressivePop<Float>()
            LaunchedEffect(currentPriority) {
                if (!priorityPopReady) {
                    priorityPopReady = true
                    return@LaunchedEffect
                }
                if (reduce) {
                    flagScale.snapTo(1f)
                } else {
                    flagScale.snapTo(0.86f)
                    flagScale.animateTo(1f, flagPopSpec, initialVelocity = 3.0f)
                }
            }
            HoldDragMenu(
                options = quickPriorityOptions,
                selected = currentPriority,
                onSelect = { v ->
                    onRewriteToken(setOf(QuickTokenKind.PRIORITY), if (v == 0) null else "!" + resources.getString(priorityToken(v)))
                },
                onOpenChange = { if (it) onToolPanelChange(null) },
            ) { expanded ->
                val flagTint by animateColorAsState(
                    if (expanded) scheme.primary else (colors.priorityColor(currentPriority) ?: scheme.onSurfaceVariant),
                    MintTheme.fastEffects(),
                    label = "quick-flag-tint",
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .semantics { contentDescription = priorityDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Flag,
                        null,
                        tint = flagTint,
                        modifier =
                            Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    val s = flagScale.value
                                    scaleX = s
                                    scaleY = s
                                },
                    )
                }
            }

            val tagDesc = stringResource(R.string.field_tags)
            val newTagLabel = stringResource(R.string.quick_add_new_tag)
            val quickTagOptions =
                buildList {
                    existingTags.take(6).forEach { tag ->
                        add(HoldDragOption("tag:$tag", "@$tag"))
                    }
                    add(HoldDragOption("new", newTagLabel))
                }
            val selectedTagKey = parsed?.tags?.singleOrNull()?.let { "tag:$it" }
            HoldDragMenu(
                options = quickTagOptions,
                selected = selectedTagKey,
                onSelect = { key ->
                    if (key == "new") {
                        onRewriteToken(emptySet(), "@")
                    } else {
                        val tag = key.removePrefix("tag:")
                        if (tag in parsed?.tags.orEmpty()) {
                            val cleaned = text.replace(Regex("@${Regex.escape(tag)}\\s*"), "").replace(Regex("\\s+"), " ").trimStart()
                            onFieldChange(TextFieldValue(cleaned, TextRange(cleaned.length)))
                        } else {
                            onRewriteToken(emptySet(), "@$tag")
                        }
                    }
                    onToolPanelChange(null)
                },
                onOpenChange = { if (it) onToolPanelChange(null) },
                onTap = {
                    if (existingTags.isEmpty()) {
                        onRewriteToken(emptySet(), "@")
                        onToolPanelChange(null)
                    } else {
                        onToolPanelChange(if (toolPanel == QuickPanel.TAG) null else QuickPanel.TAG)
                    }
                },
            ) { expanded ->
                val tagTint by animateColorAsState(
                    if (expanded || tagActive) scheme.secondary else scheme.onSurfaceVariant,
                    MintTheme.fastEffects(),
                    label = "quick-tag-tint",
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .semantics { contentDescription = tagDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.LocalOffer, null, tint = tagTint, modifier = Modifier.size(19.dp))
                }
            }

            val listDesc = stringResource(R.string.label_list)
            val inboxLabel = stringResource(R.string.bucket_inbox)
            val newListLabel = stringResource(R.string.quick_add_new_list)
            val sortedLists = remember(snap.lists) { snap.lists.sortedBy { it.sort } }
            val quickListOptions =
                buildList {
                    add(HoldDragOption("inbox", inboxLabel))
                    sortedLists.take(6).forEach { l ->
                        add(HoldDragOption("list:${l.id}", "#${l.name}", dotColor = colors.resolveFg(l.colorIndex, null)))
                    }
                    add(HoldDragOption("new", newListLabel))
                }
            val selectedListKey =
                when {
                    parsed?.listName != null -> sortedLists.firstOrNull { it.name == parsed.listName }?.let { "list:${it.id}" }
                    defaultListLabel == null -> "inbox"
                    else -> null
                }
            HoldDragMenu(
                options = quickListOptions,
                selected = selectedListKey,
                onSelect = { key ->
                    when {
                        key == "inbox" -> {
                            onRewriteToken(setOf(QuickTokenKind.LIST), null)
                            onToolPanelChange(null)
                        }

                        key == "new" -> {
                            if (onCreateList != null) {
                                onToolPanelChange(null)
                                onCreateList()
                            } else {
                                onRewriteToken(setOf(QuickTokenKind.LIST), "#")
                                onToolPanelChange(null)
                            }
                        }

                        else -> {
                            val list = sortedLists.firstOrNull { "list:${it.id}" == key }
                            if (list != null) {
                                onRewriteToken(setOf(QuickTokenKind.LIST), "#${list.name}")
                                onToolPanelChange(null)
                            }
                        }
                    }
                },
                onOpenChange = { if (it) onToolPanelChange(null) },
                onTap = {
                    if (snap.lists.isEmpty() && onCreateList == null) {
                        onRewriteToken(setOf(QuickTokenKind.LIST), "#")
                        onToolPanelChange(null)
                    } else {
                        onToolPanelChange(if (toolPanel == QuickPanel.LIST) null else QuickPanel.LIST)
                    }
                },
            ) { expanded ->
                val listTint by animateColorAsState(
                    if (expanded || listActive) scheme.primary else scheme.onSurfaceVariant,
                    MintTheme.fastEffects(),
                    label = "quick-list-tint",
                )
                Row(
                    modifier =
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .semantics { contentDescription = listDesc }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        Icons.Rounded.Inbox,
                        null,
                        tint = listTint,
                        modifier = Modifier.size(19.dp),
                    )
                    Text(
                        listLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = listTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 76.dp),
                    )
                }
            }

            if (linkedCourse == null && activeCourses.isNotEmpty()) {
                val courseDesc = stringResource(R.string.quick_add_link_course)
                val unlinkCourseLabel = stringResource(R.string.quick_add_unlink_course)
                val quickCourseOptions =
                    buildList {
                        activeCourses.take(7).forEach { c ->
                            val shortName = c.name.replace(" ", "")
                            add(
                                HoldDragOption(
                                    value = "course:$shortName",
                                    label = c.name,
                                    dotColor = colors.resolveFg(c.colorIndex, c.customColor),
                                ),
                            )
                        }
                        if (parsed?.courseName != null) {
                            add(HoldDragOption("unlink", unlinkCourseLabel, dotColor = scheme.error))
                        }
                    }
                val selectedCourseKey =
                    parsed?.courseName?.let { name ->
                        activeCourses
                            .firstOrNull { it.name.replace(" ", "").equals(name, ignoreCase = true) }
                            ?.let { "course:${it.name.replace(" ", "")}" }
                    }
                HoldDragMenu(
                    options = quickCourseOptions,
                    selected = selectedCourseKey,
                    onSelect = { key ->
                        if (key == "unlink") {
                            onRewriteToken(setOf(QuickTokenKind.COURSE), null)
                        } else {
                            val shortName = key.removePrefix("course:")
                            val isSame = parsed?.courseName?.equals(shortName, ignoreCase = true) == true
                            onRewriteToken(setOf(QuickTokenKind.COURSE), if (isSame) null else "/$shortName")
                        }
                        onToolPanelChange(null)
                    },
                    onOpenChange = { if (it) onToolPanelChange(null) },
                    onTap = { onToolPanelChange(if (toolPanel == QuickPanel.COURSE) null else QuickPanel.COURSE) },
                ) { expanded ->
                    val courseTint by animateColorAsState(
                        if (expanded || courseActive) scheme.primary else scheme.onSurfaceVariant,
                        MintTheme.fastEffects(),
                        label = "quick-course-tint",
                    )
                    Box(
                        Modifier
                            .size(44.dp)
                            .semantics { contentDescription = courseDesc },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.School, null, tint = courseTint, modifier = Modifier.size(19.dp))
                    }
                }
            }

            if (onInstantiateTemplate != null) {
                val templateActive = toolPanel == QuickPanel.TEMPLATE
                val templateDesc = stringResource(R.string.template_pick_action)
                val quickTemplates =
                    remember(snap.taskTemplates, resources) {
                        val saved = snap.taskTemplates.sortedByDescending { it.updatedAt }
                        val starters = starterTaskTemplates(resources)
                        (saved + starters).take(6)
                    }
                val quickTemplateOptions =
                    quickTemplates.map { tpl ->
                        HoldDragOption(
                            value = tpl,
                            label = tpl.name,
                            subtitle =
                                tpl.subtaskTitles
                                    .takeIf { it.isNotEmpty() }
                                    ?.let { stringResource(R.string.template_subtask_count, it.size) },
                        )
                    }
                HoldDragMenu(
                    options = quickTemplateOptions,
                    selected = null,
                    onSelect = { tpl ->
                        onToolPanelChange(null)
                        onInstantiateTemplate(tpl)
                    },
                    onOpenChange = { if (it) onToolPanelChange(null) },
                    onTap = { onToolPanelChange(if (toolPanel == QuickPanel.TEMPLATE) null else QuickPanel.TEMPLATE) },
                ) { expanded ->
                    val templateTint by animateColorAsState(
                        if (expanded || templateActive) scheme.primary else scheme.onSurfaceVariant,
                        MintTheme.fastEffects(),
                        label = "quick-template-tint",
                    )
                    Box(
                        Modifier
                            .size(44.dp)
                            .semantics { contentDescription = templateDesc },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Widgets, null, tint = templateTint, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }

        val sendTint by animateColorAsState(
            if (canSubmit) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.38f),
            MintTheme.fastEffects(),
            label = "quick-send-tint",
        )
        Box(
            modifier =
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .mintClickable(enabled = canSubmit, pressedScale = 0.96f, role = Role.Button) { onSubmit() }
                    .semantics { contentDescription = submitLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.Send,
                null,
                tint = sendTint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun QuickTemplateOptionRow(
    template: TaskTemplate,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val subtitle =
        template.subtaskTitles
            .takeIf { it.isNotEmpty() }
            ?.let { stringResource(R.string.template_subtask_count, it.size) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Rounded.Widgets,
            null,
            tint = scheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = template.name,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val REMIND_LEFT_DELIMS = ",，。.;；:：、([【（"
private const val REMIND_RIGHT_DELIMS = ",，。.;；:：、)]】）#@/!！"

private fun isRemindBoundaryMatch(
    text: String,
    start: Int,
    end: Int,
): Boolean {
    val leftOk = start == 0 || text[start - 1].isWhitespace() || text[start - 1] in REMIND_LEFT_DELIMS
    val rightOk = end == text.length || text[end].isWhitespace() || text[end] in REMIND_RIGHT_DELIMS
    return leftOk && rightOk
}

private fun isAsciiWordChar(c: Char): Boolean = c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z' || c == '_'

private fun isRepeatBoundaryMatch(
    text: String,
    start: Int,
    end: Int,
    tokenText: String,
): Boolean {
    if (tokenText.endsWith("工作日")) {
        return isRemindBoundaryMatch(text, start, end)
    }
    if (tokenText.isNotEmpty() && isAsciiWordChar(tokenText[0])) {
        val leftOk = start == 0 || !isAsciiWordChar(text[start - 1])
        val rightOk = end == text.length || !isAsciiWordChar(text[end])
        return leftOk && rightOk
    }
    return true
}

internal val DISMISSABLE_TOKEN_KINDS: Set<QuickTokenKind> = setOf(QuickTokenKind.DATE, QuickTokenKind.TIME, QuickTokenKind.REPEAT)

internal val DismissedTokensSaver =
    listSaver<Set<QuickToken>, String>(
        save = { encodeDismissedTokens(it) },
        restore = { decodeDismissedTokens(it) },
    )

internal fun encodeDismissedTokens(tokens: Set<QuickToken>): List<String> = tokens.map { "${it.kind.name}:${it.text}" }.sorted()

internal fun decodeDismissedTokens(encoded: List<String>): Set<QuickToken> =
    encoded
        .mapNotNull { entry ->
            val parts = entry.split(':', limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val kind = runCatching { QuickTokenKind.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
            val text = parts[1].takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            QuickToken(text, kind)
        }.toSet()

internal fun pruneDismissedTokens(
    dismissed: Set<QuickToken>,
    text: String,
): Set<QuickToken> = if (dismissed.isEmpty()) dismissed else dismissed.filter { it.text in text }.toSet()

/** 检查点击坐标是否真正落在某个可取消的识别片段上（避免点行尾空白误取消）。 */
internal fun findTappedToken(
    layout: TextLayoutResult,
    text: String,
    tokens: List<QuickToken>,
    position: Offset,
    dismissableKinds: Set<QuickTokenKind> = DISMISSABLE_TOKEN_KINDS,
): QuickToken? {
    if (text.isEmpty() || tokens.isEmpty() || layout.layoutInput.text.text != text) return null
    val lineCount = layout.lineCount
    if (lineCount == 0) return null
    val candidates = tokenRanges(text, tokens).filter { it.first.kind in dismissableKinds }
    if (candidates.isEmpty()) return null
    val line = layout.getLineForVerticalPosition(position.y)
    if (line !in 0 until lineCount) return null
    val lineTop = layout.getLineTop(line)
    val lineBottom = layout.getLineBottom(line)
    if (position.y < lineTop || position.y > lineBottom) return null
    for ((token, range) in candidates) {
        if (range.first < 0 || range.last >= text.length) continue
        val startLine = layout.getLineForOffset(range.first)
        val endLine = layout.getLineForOffset(range.last)
        if (line < startLine || line > endLine) continue
        val segStart = if (line == startLine) range.first else layout.getLineStart(line)
        val segEnd = if (line == endLine) range.last else (layout.getLineEnd(line, visibleEnd = true) - 1).coerceAtLeast(segStart)
        var minLeft = Float.POSITIVE_INFINITY
        var maxRight = Float.NEGATIVE_INFINITY
        for (i in segStart..segEnd) {
            val box = layout.getBoundingBox(i)
            if (box.left < minLeft) minLeft = box.left
            if (box.right > maxRight) maxRight = box.right
        }
        if (position.x in minLeft..maxRight) return token
    }
    return null
}

/** 在 Initial pass 观察单击且不消费事件，保留 BasicTextField 光标定位、拖动选区、长按与滚动。 */
internal fun Modifier.observeSingleTap(
    enabled: Boolean,
    onTap: (Offset) -> Unit,
): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(Unit) {
            val touchSlop = viewConfiguration.touchSlop
            val longPressTimeout = viewConfiguration.longPressTimeoutMillis
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val downPos = down.position
                val downTime = down.uptimeMillis
                val pointerId = down.id
                var valid = true
                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    if (event.changes.size > 1) {
                        valid = false
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null) {
                        valid = false
                        break
                    }
                    if ((change.position - downPos).getDistance() > touchSlop) {
                        valid = false
                        break
                    }
                    if (!change.pressed) {
                        if (valid && change.uptimeMillis - downTime < longPressTimeout) {
                            onTap(change.position)
                        }
                        break
                    }
                }
            }
        }
    }

/** 按文本中非重叠位置匹配解析出的 token 区间，避免替换/高亮误伤同名子串。 */
internal fun tokenRanges(
    text: String,
    tokens: List<QuickToken>,
): List<Pair<QuickToken, IntRange>> {
    if (text.isEmpty() || tokens.isEmpty()) return emptyList()
    val used = BooleanArray(text.length)
    return tokens.mapNotNull { token ->
        if (token.text.isEmpty()) return@mapNotNull null
        var from = 0
        var found: IntRange? = null
        while (from <= text.length - token.text.length) {
            val idx = text.indexOf(token.text, startIndex = from)
            if (idx < 0) break
            val end = idx + token.text.length
            val overlaps = (idx until end).any { used[it] }
            val boundaryOk =
                when (token.kind) {
                    QuickTokenKind.REMIND -> isRemindBoundaryMatch(text, idx, end)
                    QuickTokenKind.REPEAT -> isRepeatBoundaryMatch(text, idx, end, token.text)
                    else -> true
                }
            if (!overlaps && boundaryOk) {
                for (k in idx until end) used[k] = true
                found = idx until end
                break
            }
            from = idx + 1
        }
        found?.let { token to it }
    }
}

/** 没写日期、也没有分区落点时，把任务放到 [anchor] 当天（只有日期，没有钟点）。 */
private fun placeOnAnchor(
    items: List<QuickBatchItem>,
    anchor: LocalDate?,
    bucket: Bucket?,
): List<QuickBatchItem> {
    val day = anchor ?: return items
    if (bucket != null) return items
    return items.map { item ->
        val p = item.result
        if (p.due != null || p.courseName != null || item.parentIndex != null) {
            item
        } else {
            item.copy(result = p.copy(due = LocalDateTime.of(day, LocalTime.of(23, 59)), dueHasTime = false))
        }
    }
}

/** 多行文字的批量添加预览：缩进显示父子关系，确认后一次性添加（一次撤销）。 */
@Composable
private fun BatchPreviewDialog(
    items: List<QuickBatchItem>,
    snap: Snapshot,
    now: LocalDateTime,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    var submitted by remember(items) { mutableStateOf(false) }
    MintAlertDialog(
        onDismissRequest = { if (!submitted) onDismiss() },
        dismissOnClickOutside = !submitted,
        dismissOnBackPress = !submitted,
        title = { Text(stringResource(R.string.todo_batch_title, items.size)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(items.size) { i ->
                    val item = items[i]
                    val p = item.result
                    val meta =
                        buildList {
                            p.due?.let { d -> add(ctx.dueLabel(d, p.dueHasTime, now.toLocalDate())) }
                            p.repeat?.let { r ->
                                add(
                                    freqLabel(
                                        r.freq,
                                        r.until,
                                        r.interval,
                                        r.byDays,
                                        p.due?.toLocalDate(),
                                        withUntil = false,
                                        byMonths = r.byMonths,
                                    ),
                                )
                            }
                            p.courseName?.let { c -> add(matchCourse(snap, c)?.name ?: c) }
                            p.listName?.let { l -> add("#$l") }
                            p.tags.forEach { t -> add("@$t") }
                            if (p.priority > 0) add("!" + resources.getString(listOf(R.string.priority_1, R.string.priority_2, R.string.priority_3)[p.priority - 1]))
                            if (p.remindMinutesList.isNotEmpty()) {
                                val rLabel = remindSummaryLabel(p.remindMinutesList)
                                add(if (p.remindPersistent) "$rLabel · ${resources.getString(R.string.remind_persistent)}" else rLabel)
                            }
                        }
                    Column(Modifier.padding(start = if (item.parentIndex != null) 20.dp else 0.dp, top = 4.dp, bottom = 4.dp)) {
                        Text((if (item.parentIndex != null) "↳ " else "") + p.title, style = MaterialTheme.typography.bodyLarge)
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitted,
                onClick = {
                    if (submitted) return@TextButton
                    submitted = true
                    onConfirm()
                },
            ) { Text(stringResource(R.string.todo_batch_add_all)) }
        },
        dismissButton = { TextButton(enabled = !submitted, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 把解析出的日期 / 课程 / 清单 / 优先级 / 标签片段在输入框里着色（不改文字与光标位置）。 */
internal class TokenHighlight(
    val tokens: List<QuickToken>,
    val primary: Color,
    val priorityColor: Color,
    val tertiary: Color,
    val secondary: Color,
    val remindColor: Color = primary,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (tokens.isEmpty() || raw.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val b = AnnotatedString.Builder(raw)
        for ((t, r) in tokenRanges(raw, tokens)) {
            val c =
                when (t.kind) {
                    QuickTokenKind.DATE, QuickTokenKind.TIME, QuickTokenKind.COURSE, QuickTokenKind.REPEAT -> primary
                    QuickTokenKind.PRIORITY -> priorityColor
                    QuickTokenKind.LIST -> tertiary
                    QuickTokenKind.TAG -> secondary
                    QuickTokenKind.REMIND -> remindColor
                }
            b.addStyle(SpanStyle(color = c, fontWeight = FontWeight.Medium, background = c.copy(alpha = 0.12f)), r.first, r.last + 1)
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TokenHighlight) return false
        return tokens == other.tokens &&
            primary == other.primary &&
            priorityColor == other.priorityColor &&
            tertiary == other.tertiary &&
            secondary == other.secondary &&
            remindColor == other.remindColor
    }

    override fun hashCode(): Int {
        var result = tokens.hashCode()
        result = 31 * result + primary.hashCode()
        result = 31 * result + priorityColor.hashCode()
        result = 31 * result + tertiary.hashCode()
        result = 31 * result + secondary.hashCode()
        result = 31 * result + remindColor.hashCode()
        return result
    }
}

/** 「/课名」匹配已有课程：优先当前学期非考试课，先全名再包含。 */
internal fun matchCourse(
    snap: Snapshot,
    name: String?,
): Course? =
    name?.takeIf { it.isNotBlank() }?.let { n ->
        val semId = snap.currentSemester?.id
        val base = snap.courses.filter { it.deletedAt == null && !it.isExam }
        val scoped = if (semId != null) base.filter { it.semesterId == semId }.ifEmpty { base } else base
        scoped.firstOrNull { it.name.replace(" ", "") == n }
            ?: scoped.firstOrNull { it.name.contains(n, ignoreCase = true) }
            ?: snap.courses.firstOrNull { it.deletedAt == null && it.name.replace(" ", "") == n }
            ?: snap.courses.firstOrNull { it.deletedAt == null && it.name.contains(n, ignoreCase = true) }
    }

/** 面板给出的覆盖值：时间/时间段 + 提醒 + 重复，只落在第一条顶层任务上。 */
internal data class QuickOverride(
    val whenPick: WhenPick?,
    val remindList: List<Int> = emptyList(),
    val persistent: Boolean = false,
    val repeat: Recurrence?,
)

/**
 * 一批解析结果 → 一个变更集。新清单只建一次；缩进的行挂到父任务（继承其清单）；
 * 没写日期的顶层任务按 [defaultBucket] 落点：今天 → startDate=今天（不会次日变红），其它分区 → 当天截止；收集箱不设日期。
 */
internal fun buildQuickTasks(
    snap: Snapshot,
    items: List<QuickBatchItem>,
    defaultListId: String?,
    defaultBucket: Bucket?,
    now: LocalDateTime,
    desc: String,
    override: QuickOverride? = null,
    note: String = "",
): ChangeSet {
    val changes = mutableListOf<Change>()
    val newLists = mutableMapOf<String, TaskList>()
    var order = snap.tasks.maxOfOrNull { it.sortOrder } ?: 0
    val ids = mutableListOf<String>()
    val listIds = mutableListOf<String?>()
    val today = now.toLocalDate()
    items.forEachIndexed { i, item ->
        val p = item.result
        val parentIdx = item.parentIndex?.takeIf { it in 0 until i }
        var listId = if (parentIdx != null) listIds[parentIdx] else defaultListId
        if (p.listName != null) {
            val existing = snap.lists.firstOrNull { it.name == p.listName } ?: newLists[p.listName]
            if (existing != null) {
                listId = existing.id
            } else {
                val l = TaskList(Ids.next(), p.listName.orEmpty(), colorIndex = (snap.lists.size + newLists.size) % 8, sort = snap.lists.size + newLists.size)
                newLists[l.name] = l
                changes += Change.Add(l)
                listId = l.id
            }
        }
        val course = matchCourse(snap, p.courseName)
        var due = p.due
        var dueHasTime = p.dueHasTime
        var start: java.time.LocalDate? = null
        if (course == null && due == null && parentIdx == null && defaultBucket != null) {
            val d = TaskLogic.dropDate(defaultBucket, today)
            when {
                defaultBucket == Bucket.TODAY -> {
                    start = today
                }

                d != null && d != TaskLogic.NO_DROP -> {
                    due = LocalDateTime.of(d, LocalTime.of(23, 59))
                    dueHasTime = false
                }
            }
        }
        order += 1
        val id = Ids.next()
        ids += id
        listIds += listId
        // 面板覆盖只给第一条顶层任务：日期/时间段、提醒、重复一次带上
        val ov = override?.takeIf { i == 0 && parentIdx == null && course == null }
        val wp = ov?.whenPick
        val parsedBlockStart = if (course == null) p.blockStart else null
        val parsedBlockMinutes = if (course == null && parsedBlockStart != null) p.blockMinutes?.takeIf { it > 0 } else null
        var blockStart: LocalDateTime? = if (parsedBlockMinutes != null) parsedBlockStart else null
        var blockMinutes: Int? = parsedBlockMinutes
        if (wp != null) {
            val schedule = wp.toTaskSchedule()
            blockStart = schedule.blockStart
            blockMinutes = schedule.blockMinutes
            due = schedule.due
            dueHasTime = schedule.dueHasTime
        }
        val remindList = ov?.remindList?.takeIf { it.isNotEmpty() } ?: p.remindMinutesList
        val remindPersistent =
            (if (ov?.remindList?.isNotEmpty() == true) ov.persistent else p.remindPersistent) &&
                remindList.isNotEmpty()
        changes +=
            Change.Add(
                Task(
                    id,
                    p.title,
                    note = if (i == 0 && parentIdx == null) note else "",
                    listId = listId,
                    tags = p.tags,
                    priority = p.priority,
                    due = if (course != null) null else due,
                    dueHasTime = if (course != null) false else dueHasTime,
                    startDate = start,
                    courseId = course?.id,
                    dueBeforeNextClass = course != null,
                    parentId = parentIdx?.let { ids[it] },
                    sortOrder = order,
                    source = Source.MANUAL,
                    blockStart = blockStart,
                    blockMinutes = blockMinutes,
                    remindMinutes = remindList.firstOrNull(),
                    remindMinutesList = remindList,
                    remindPersistent = remindPersistent,
                    repeat = ov?.repeat ?: p.repeat,
                ),
            )
    }
    return ChangeSet(Ids.next(), desc, Source.MANUAL, System.currentTimeMillis(), changes)
}
