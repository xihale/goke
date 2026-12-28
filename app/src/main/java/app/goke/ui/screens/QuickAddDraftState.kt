package app.goke.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntSize
import app.goke.R
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Snapshot
import app.goke.core.time.SemesterCalendar
import app.goke.core.todo.QuickAddResult
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.reduceMotion
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 快速添加浮层与桌面小组件悬浮层共用的面板草稿状态持有者：
 * 托管工具栏就地展开面板、日期/提醒/重复覆盖值与放弃确认弹窗状态。
 */
@Stable
internal class QuickAddDraftState {
    var toolPanel by mutableStateOf<QuickPanel?>(null)
    var whenPanel by mutableStateOf(false)
    var panelWhen by mutableStateOf<WhenPick?>(null)
    var panelRemindList by mutableStateOf<List<Int>>(emptyList())
    var panelPersistent by mutableStateOf(false)
    var panelFreq by mutableStateOf<Freq?>(null)
    var panelInterval by mutableIntStateOf(1)
    var panelUntil by mutableStateOf<LocalDate?>(null)
    var panelByDays by mutableStateOf<Set<Int>>(emptySet())
    var panelByMonths by mutableStateOf<Set<Int>>(emptySet())
    var confirmDiscard by mutableStateOf(false)

    val hasPanelOverrides: Boolean
        get() = panelWhen != null || panelRemindList.isNotEmpty() || panelFreq != null

    fun clearPanelState() {
        panelWhen = null
        panelRemindList = emptyList()
        panelPersistent = false
        panelFreq = null
        panelInterval = 1
        panelUntil = null
        panelByDays = emptySet()
        panelByMonths = emptySet()
    }

    fun setPanelRemind(
        mins: List<Int>,
        persistent: Boolean,
    ) {
        panelRemindList = mins
        panelPersistent = persistent
    }

    fun clearPanelRemind() {
        panelRemindList = emptyList()
        panelPersistent = false
    }

    fun toQuickOverride(): QuickOverride? {
        if (!hasPanelOverrides) return null
        return QuickOverride(
            whenPick = panelWhen,
            remindList = panelRemindList,
            persistent = panelPersistent,
            repeat =
                panelFreq?.let { f ->
                    Recurrence(
                        freq = f,
                        interval = panelInterval.coerceAtLeast(1),
                        byDays = if (f == Freq.DAILY) emptySet() else panelByDays,
                        until = panelUntil,
                        byMonths = if (f == Freq.YEARLY) panelByMonths else emptySet(),
                    )
                },
        )
    }

    fun applyWhenResult(
        result: WhenPanelResult,
        parsed: QuickAddResult?,
    ): Set<QuickTokenKind> {
        panelWhen = result.whenPick
        panelRemindList = result.remindMinutesList
        panelPersistent = result.remindPersistent
        panelFreq = result.freq
        panelInterval = result.interval
        panelUntil = result.until
        panelByDays = result.byDays
        panelByMonths = result.byMonths
        return buildSet {
            if (result.whenPick == null && result.remindMinutesList.isEmpty() && result.freq == null) {
                add(QuickTokenKind.DATE)
                add(QuickTokenKind.TIME)
                add(QuickTokenKind.REPEAT)
            }
            if (result.remindMinutesList.isEmpty() && parsed?.remindMinutesList?.isNotEmpty() == true) {
                add(QuickTokenKind.REMIND)
            }
            if (result.freq == null && parsed?.repeat != null) {
                add(QuickTokenKind.REPEAT)
            }
        }
    }
}

@Composable
internal fun rememberQuickAddDraftState(): QuickAddDraftState = remember { QuickAddDraftState() }

/** 输入框文字变化时裁剪已不再出现的忽略片段；仅光标移动时原样返回。 */
internal fun pruneDismissedTokensOnFieldChange(
    currentField: TextFieldValue,
    nextField: TextFieldValue,
    dismissedTokens: Set<QuickToken>,
): Set<QuickToken> =
    if (nextField.text != currentField.text) {
        pruneDismissedTokens(dismissedTokens, nextField.text)
    } else {
        dismissedTokens
    }

/** 快速添加输入框行内语法着色（与 [TokenHighlight] 配合，无片段时返回 [VisualTransformation.None]）。 */
@Composable
internal fun rememberQuickAddTokenHighlight(parsed: QuickAddResult?): VisualTransformation {
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    val tokens = parsed?.tokens.orEmpty()
    val remindHighlightColor = if (parsed?.remindPersistent == true) scheme.error else scheme.primary
    val priority = parsed?.priority ?: 3
    return remember(tokens, priority, scheme.primary, scheme.error, scheme.tertiary, scheme.secondary, remindHighlightColor, colors) {
        if (tokens.isEmpty()) {
            VisualTransformation.None
        } else {
            val prioColor = colors.priorityColor(priority) ?: scheme.error
            TokenHighlight(tokens, scheme.primary, prioColor, scheme.tertiary, scheme.secondary, remindHighlightColor)
        }
    }
}

/** 快速添加共用的「日期/提醒/重复」选择面板；确认后回写草稿状态并通知调用方剥离冲突文本片段。 */
@Composable
internal fun QuickAddWhenPanel(
    draft: QuickAddDraftState,
    parsed: QuickAddResult?,
    now: LocalDateTime,
    defaultMinutes: Int,
    snap: Snapshot,
    onStripTokens: (Set<QuickTokenKind>) -> Unit,
) {
    if (!draft.whenPanel) return
    val initialRemind = draft.panelRemindList.ifEmpty { parsed?.remindMinutesList.orEmpty() }
    val initialPers = if (draft.panelRemindList.isNotEmpty()) draft.panelPersistent else (parsed?.remindPersistent == true)
    val initialRepeat = parsed?.repeat
    WhenPanel(
        initial =
            draft.panelWhen ?: parsed?.due?.let { d ->
                WhenPick(d.toLocalDate(), if (parsed.dueHasTime) d.toLocalTime() else null)
            },
        defaultDate = now.toLocalDate(),
        defaultMinutes = defaultMinutes,
        initialRemindList = initialRemind,
        initialPersistent = initialPers,
        initialFreq = draft.panelFreq ?: initialRepeat?.freq,
        initialInterval = if (draft.panelFreq != null) draft.panelInterval else (initialRepeat?.interval ?: 1),
        initialUntil = if (draft.panelFreq != null) draft.panelUntil else initialRepeat?.until,
        initialByDays = if (draft.panelFreq != null) draft.panelByDays else initialRepeat?.byDays.orEmpty(),
        initialByMonths = if (draft.panelFreq != null) draft.panelByMonths else initialRepeat?.byMonths.orEmpty(),
        semesterEnd = snap.currentSemester?.let { SemesterCalendar(it).weekEnd(it.totalWeeks) },
        onDismiss = { draft.whenPanel = false },
        onPick = { r ->
            val toStrip = draft.applyWhenResult(r, parsed)
            if (toStrip.isNotEmpty()) {
                onStripTokens(toStrip)
            }
            draft.whenPanel = false
        },
    )
}

/** 快速添加共用的「放弃草稿」确认弹窗。 */
@Composable
internal fun QuickAddDiscardDialog(
    visible: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    ConfirmDialog(
        title = stringResource(R.string.detail_editor_discard_title),
        text = stringResource(R.string.detail_editor_discard_desc),
        confirm = stringResource(R.string.detail_editor_discard),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        danger = true,
    )
}

/** 底部工具栏上方就地展开面板的统一动效容器（快速添加与任务编辑页共用）。 */
@Composable
internal fun <T : Any> AnimatedBottomToolPanel(
    visiblePanel: T?,
    label: String,
    reduce: Boolean = reduceMotion(),
    content: @Composable (T) -> Unit,
) {
    var lastVisiblePanel by remember { mutableStateOf<T?>(null) }
    if (visiblePanel != null) lastVisiblePanel = visiblePanel
    AnimatedVisibility(
        visible = visiblePanel != null,
        enter = expandVertically(MintTheme.spec(), expandFrom = Alignment.Bottom) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.tuckExit(), shrinkTowards = Alignment.Bottom) + fadeOut(MintTheme.fastEffects()),
    ) {
        val activePanel = visiblePanel ?: lastVisiblePanel ?: return@AnimatedVisibility
        val panelFadeIn = fadeIn(MintTheme.effects())
        val panelFadeOut = fadeOut(MintTheme.fastEffects())
        val panelSizeSpec = MintTheme.spec<IntSize>()
        AnimatedContent(
            targetState = activePanel,
            transitionSpec = {
                if (reduce) {
                    (EnterTransition.None togetherWith ExitTransition.None).using(null)
                } else {
                    (panelFadeIn togetherWith panelFadeOut).using(
                        SizeTransform(clip = true) { _, _ -> panelSizeSpec },
                    )
                }
            },
            label = label,
        ) { panel ->
            content(panel)
        }
    }
}
