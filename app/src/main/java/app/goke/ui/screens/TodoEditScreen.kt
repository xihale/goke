package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.change.SlotClash
import app.goke.core.change.clashesOf
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Freq
import app.goke.core.model.PeriodTime
import app.goke.core.model.Recurrence
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.model.TaskList
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.RecurrenceEngine
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.AttachmentEditor
import app.goke.ui.components.ConflictCard
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.HoldDragMenu
import app.goke.ui.components.HoldDragOption
import app.goke.ui.components.MintCheck
import app.goke.ui.components.MintEditorScreen
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.WeekRangeTrack
import app.goke.ui.components.WeekTrackMath
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberFileAttachmentPicker
import app.goke.ui.components.rememberImageAttachmentPicker
import app.goke.ui.components.rememberNoFocusPopup
import app.goke.ui.dueLabel
import app.goke.ui.hm
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.ContentCopy
import app.goke.ui.icons.Flag
import app.goke.ui.icons.Image
import app.goke.ui.icons.LocalOffer
import app.goke.ui.icons.Schedule
import app.goke.ui.icons.School
import app.goke.ui.icons.UploadFile
import app.goke.ui.icons.Widgets
import app.goke.ui.icons.Work
import app.goke.ui.liveSnapshot
import app.goke.ui.monthDayWeekday
import app.goke.ui.reduceMotion
import app.goke.ui.rememberTodayGated
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 底栏上方就地展开的选择面板（不弹浮层，键盘不动）。 */
private enum class BarPanel { LIST, TAG, COURSE, SHIFT }

/** 勤工俭学排班周次范围模式。 */
private enum class ShiftWeekMode { THIS_WEEK, UNTIL_MONTH_END, CUSTOM }

/**
 * 唯一的编辑页：新建和修改都是它。版式对齐 TickTick 详情：
 * 勾选在顶栏右侧，标题从左缘起，日期、备注、附件依次全宽铺在页面里。
 * 底部左侧是清单名，右侧是子任务、优先级、图片和附件；子任务点清单图标在栏上方展开。
 * 修改返回即保存（空标题等于放弃）；新建要点顶栏「确定」才落库，返回先确认放弃（空白草稿直接走）。
 * 标题里识别到的日期时间就地高亮。
 */
@Composable
fun TodoEditScreen(
    id: String?,
    dateArg: String? = null,
    startArg: String? = null,
    endArg: String? = null,
    textDraft: String? = null,
    courseArg: String? = null,
    courseWeekArg: Int? = null,
    extraDatesArg: String? = null,
    noteDraft: String? = null,
    locationArg: String? = null,
    listArg: String? = null,
    remindArg: Int? = null,
    remindListArg: String? = null,
    remindPersistentArg: Boolean = false,
    repeatFreqArg: String? = null,
    repeatIntervalArg: Int = 1,
    repeatUntilArg: String? = null,
    repeatByDaysArg: String? = null,
    repeatByMonthsArg: String? = null,
    ignoredTokensArg: List<String> = emptyList(),
    priorityArg: Int = 0,
    tagsArg: List<String> = emptyList(),
    pendingListNameArg: String? = null,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val settings = settingsState()
    val baseNow = remember { LocalDateTime.now() }
    val today by rememberTodayGated()
    val existing = remember(id, snap.tasks) { id?.let { i -> snap.tasks.firstOrNull { it.id == i } } }
    if (id != null && existing == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val argDate = remember { dateArg?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    val initStart = remember { startArg?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } }
    val initEnd = remember { endArg?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } }
    val initFreq = remember { repeatFreqArg?.let { runCatching { Freq.valueOf(it) }.getOrNull() } }
    val initUntil = remember { repeatUntilArg?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
    val initByDays =
        remember {
            repeatByDaysArg
                .orEmpty()
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
        }
    val initByMonths =
        remember {
            repeatByMonthsArg
                .orEmpty()
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
        }
    val initWhen =
        remember(existing) {
            existing?.let { t ->
                val b = t.blockStart
                when {
                    // 排入日历的时间块：开始 + 时长原样读回（精确到分）
                    b != null -> WhenPick(b.toLocalDate(), b.toLocalTime(), t.blockMinutes ?: settings.defaultBlockMinutes)

                    // 旧待办的具体截止时刻：不丢时分，持续留空保持待办
                    t.due != null -> WhenPick(t.due!!.toLocalDate(), t.due!!.toLocalTime().takeIf { t.dueHasTime })

                    else -> null
                }
            } ?: initStart?.let { s ->
                WhenPick(
                    s.toLocalDate(),
                    s.toLocalTime(),
                    initEnd?.let {
                        Duration
                            .between(s, it)
                            .toMinutes()
                            .toInt()
                            .coerceIn(1, 24 * 60)
                    },
                )
            }
        }

    var field by remember { mutableStateOf(TextFieldValue(existing?.title ?: textDraft.orEmpty())) }
    var dismissedTokens by remember { mutableStateOf(decodeDismissedTokens(ignoredTokensArg)) }
    var note by remember { mutableStateOf(existing?.note ?: noteDraft.orEmpty()) }
    var location by remember { mutableStateOf(existing?.extra?.get("location") ?: locationArg.orEmpty()) }
    var attachments by remember { mutableStateOf(existing?.attachments.orEmpty()) }
    var imageCols by remember {
        mutableStateOf(
            existing
                ?.extra
                ?.get("imageCols")
                ?.toIntOrNull()
                ?.coerceIn(1, 3),
        )
    }
    var picked by remember { mutableStateOf(initWhen) }
    var cleared by remember { mutableStateOf(false) }
    val currentSem = snap.currentSemester
    val currentCal = remember(currentSem) { currentSem?.let { SemesterCalendar(it) } }
    val recentShifts =
        remember(snap.courses, currentSem?.id) {
            if (currentSem == null) {
                emptyList()
            } else {
                snap.courses
                    .filter { it.deletedAt == null && it.semesterId == currentSem.id && it.isShift && it.name.isNotBlank() }
                    .sortedByDescending { it.updatedAt }
                    .distinctBy { it.name }
                    .take(4)
            }
        }
    val fallbackShiftName =
        remember(recentShifts, settings.shiftPersonName) {
            recentShifts.firstOrNull()?.name ?: settings.shiftPersonName.trim()
        }
    var asShift by remember { mutableStateOf(false) }
    var shiftWeekMode by remember { mutableStateOf(ShiftWeekMode.THIS_WEEK) }
    var customShiftWeeks by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var shiftColor by remember(recentShifts, snap.courses.size) {
        mutableIntStateOf(recentShifts.firstOrNull()?.colorIndex ?: (snap.courses.size % 8))
    }
    val initRemindList =
        remember(existing, remindArg, remindListArg) {
            if (existing != null) {
                existing.effectiveRemindMinutes
            } else {
                val parsedList =
                    remindListArg
                        .orEmpty()
                        .split(',')
                        .mapNotNull { it.trim().toIntOrNull() }
                app.goke.core.model.Reminders
                    .normalize(remindArg, parsedList)
            }
        }
    var remindList by remember { mutableStateOf(initRemindList) }
    var persistent by remember { mutableStateOf(if (existing != null) existing.remindPersistent else (remindPersistentArg && initRemindList.isNotEmpty())) }
    var remindEdited by remember { mutableStateOf(existing != null || initRemindList.isNotEmpty()) }
    var freq by remember { mutableStateOf(if (existing != null) existing.repeat?.freq else initFreq) }
    var interval by remember { mutableIntStateOf(if (existing != null) (existing.repeat?.interval ?: 1) else repeatIntervalArg.coerceAtLeast(1)) }
    var until by remember { mutableStateOf(if (existing != null) existing.repeat?.until else initUntil) }
    var byDays by remember { mutableStateOf(if (existing != null) (existing.repeat?.byDays ?: emptySet()) else initByDays) }
    var byMonths by remember { mutableStateOf(if (existing != null) (existing.repeat?.byMonths ?: emptySet()) else initByMonths) }
    val initialExistingTags = remember(existing) { existing?.let { normalizeTagList(it.tags) } ?: emptyList() }
    val initialTags = remember(existing, tagsArg) { normalizeTagList(existing?.tags ?: tagsArg) }
    val initialPendingListName =
        remember(existing, listArg, pendingListNameArg) {
            if (existing != null || listArg != null) {
                null
            } else {
                pendingListNameArg?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    var listId by remember { mutableStateOf(if (existing != null) existing.listId else listArg) }
    var pendingListName by remember { mutableStateOf(initialPendingListName) }
    var priority by remember { mutableIntStateOf(existing?.priority ?: priorityArg.coerceIn(0, 3)) }
    var tags by remember { mutableStateOf(initialTags) }
    var newTag by remember { mutableStateOf("") }
    var tagReset by remember { mutableIntStateOf(0) }
    val existingWorkspaceTags =
        remember(snap.tasks) {
            snap.tasks
                .asSequence()
                .filter { it.deletedAt == null }
                .flatMap { it.tags.asSequence() }
                .mapNotNull { normalizeTag(it) }
                .distinctBy { it.lowercase() }
                .take(24)
                .toList()
        }
    val initialCourseId = remember(existing, courseArg) { existing?.courseId ?: courseArg }
    val initialCourseWeek =
        remember(existing, courseArg, courseWeekArg) {
            if (existing != null) {
                existing.courseWeek
            } else if (courseArg != null) {
                courseWeekArg
            } else {
                null
            }
        }
    val initialBeforeClass = remember(existing, courseArg, initWhen) { existing?.dueBeforeNextClass ?: (courseArg != null && initWhen == null) }
    var linkedCourseId by remember { mutableStateOf(initialCourseId) }
    var linkedCourseWeek by remember { mutableStateOf(initialCourseWeek) }
    var dueBeforeNextClass by remember { mutableStateOf(initialBeforeClass) }
    val semesterCourses =
        remember(snap.courses, snap.currentSemester) {
            val semId = snap.currentSemester?.id
            val base = snap.courses.filter { it.deletedAt == null && !it.isExam }
            val scoped = if (semId != null) base.filter { it.semesterId == semId }.ifEmpty { base } else base
            scoped
                .sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.name }))
                .distinctBy { it.name.trim() }
        }
    val linkedCourse =
        remember(linkedCourseId, snap.courses) {
            linkedCourseId?.let { cid ->
                snap.courses.firstOrNull { it.id == cid && it.deletedAt == null } ?: snap.courses.firstOrNull { it.id == cid }
            }
        }
    val targetCourseOcc =
        remember(linkedCourse, linkedCourseWeek, snap.currentSemester, snap.courses, snap.exceptions, baseNow) {
            val sem = snap.currentSemester
            val cid = linkedCourse?.id
            if (sem != null && cid != null) {
                if (linkedCourseWeek != null) {
                    CourseExpander.occurrence(sem, snap.courses, snap.exceptions, cid, linkedCourseWeek!!)
                } else {
                    CourseExpander.nextOccurrence(sem, snap.courses, snap.exceptions, cid, baseNow)
                }
            } else {
                null
            }
        }
    var timeSheet by remember { mutableStateOf(false) }
    var creatingList by remember { mutableStateOf(false) }
    var savingTemplate by remember { mutableStateOf(false) }
    var newSub by remember { mutableStateOf("") }
    var subReset by remember { mutableIntStateOf(0) }
    val existingSubs =
        remember(existing?.id, snap.tasks) {
            if (existing != null) TaskLogic.subtasks(snap.tasks, existing.id) else emptyList()
        }
    var subsOpen by remember(existing?.id) { mutableStateOf(existingSubs.isNotEmpty()) }
    var draftSubs by remember { mutableStateOf(emptyList<SubtaskDraft>()) }
    var pendingSubEdits by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var committed by remember { mutableStateOf(false) }
    // 底栏的清单 / 优先级就地展开，不弹浮层：键盘不动，也不会浮层飘在正文上留一块空
    var barPanel by remember { mutableStateOf<BarPanel?>(null) }
    // 顶栏「更多」仍在原位弹菜单，但它不抢焦点
    val noFocusPopup = rememberNoFocusPopup()
    val titleFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    val subFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val reduce = reduceMotion()
    LaunchedEffect(existing == null) {
        if (existing == null) {
            // 延迟到路由进入动画完成后再拉起软键盘，避免首帧触发同步 IMM/WMS Binder 交易与窗口重排
            delay(if (reduce) 16L else 280L)
            titleFocus.requestFocus()
        }
    }
    var importedDraftAttachment by remember { mutableStateOf(false) }
    // 附件：图片和文件都在工具栏上，点了直接选
    val pickImage =
        rememberImageAttachmentPicker { a ->
            importedDraftAttachment = true
            attachments = attachments + a
        }
    val pickFile =
        rememberFileAttachmentPicker { a ->
            importedDraftAttachment = true
            attachments = attachments + a
        }

    val text = field.text
    val parsed =
        remember(text, settings.quickAddConfig, dismissedTokens) {
            if (text.isBlank()) null else QuickAdd.parse(text, baseNow, settings.quickAddConfig, dismissedTokens)
        }
    val tokens =
        remember(parsed) {
            parsed
                ?.tokens
                ?.filter {
                    it.kind == QuickTokenKind.DATE ||
                        it.kind == QuickTokenKind.TIME ||
                        it.kind == QuickTokenKind.REMIND
                }.orEmpty()
        }
    val effectiveRemindList =
        if (existing == null && !remindEdited) {
            parsed?.remindMinutesList.orEmpty()
        } else {
            remindList
        }
    val effectivePersistent =
        if (existing == null && !remindEdited) {
            parsed?.remindPersistent == true && effectiveRemindList.isNotEmpty()
        } else {
            persistent
        }
    var remindExplicitlyCleared by remember(existing) { mutableStateOf(existing?.remindDisabled == true) }
    val courseDefaultWhen =
        remember(linkedCourse, dueBeforeNextClass, targetCourseOcc) {
            if (linkedCourse != null && dueBeforeNextClass && targetCourseOcc != null) {
                WhenPick(targetCourseOcc.start.toLocalDate(), targetCourseOcc.start.toLocalTime())
            } else {
                null
            }
        }
    val displayRemindList =
        effectiveRemindList.ifEmpty {
            if (linkedCourse != null && dueBeforeNextClass && !remindExplicitlyCleared) {
                settings.effectiveCourseRemindMinutes
            } else {
                emptyList()
            }
        }
    val textWhen =
        remember(parsed, existing, text) {
            // 已有无日期任务刚打开时，不因标题自带日期词而擅自套上日期；仅用户修改标题后才识别
            if (existing != null && existing.due == null && existing.blockStart == null && text == existing.title) {
                null
            } else {
                val bs = parsed?.blockStart
                val bm = parsed?.blockMinutes?.takeIf { it > 0 }
                if (bs != null && bm != null) {
                    WhenPick(bs.toLocalDate(), bs.toLocalTime(), bm)
                } else {
                    parsed?.due?.let { WhenPick(it.toLocalDate(), if (parsed.dueHasTime) it.toLocalTime() else null) }
                }
            }
        }
    val whenPick =
        when {
            cleared -> null
            picked != null -> picked
            textWhen != null -> textWhen
            argDate != null -> WhenPick(argDate, null)
            else -> null
        }
    // 周历框选带来的其它日期：时间面板切走时间段后不再生效，与 commit 的口径一致
    val extraDays =
        remember(extraDatesArg, whenPick) {
            if (whenPick?.start == null) {
                emptyList()
            } else {
                extraDatesArg
                    .orEmpty()
                    .split(',')
                    .mapNotNull { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
                    .filter { it != whenPick.date }
            }
        }
    val initialWhen = remember { whenPick }
    val whenChanged =
        whenPick?.date != initialWhen?.date || whenPick?.start != initialWhen?.start || whenPick?.minutes != initialWhen?.minutes
    val hasChanges =
        text != existing?.title.orEmpty() || note != existing?.note.orEmpty() ||
            location.trim() != existing?.extra?.get("location").orEmpty() ||
            attachments != existing?.attachments.orEmpty() ||
            imageCols !=
            existing
                ?.extra
                ?.get("imageCols")
                ?.toIntOrNull()
                ?.coerceIn(1, 3) ||
            listId != existing?.listId || priority != (existing?.priority ?: 0) ||
            tags != initialExistingTags || normalizeTag(newTag) != null || !pendingListName.isNullOrBlank() ||
            effectiveRemindList != existing?.effectiveRemindMinutes.orEmpty() ||
            remindExplicitlyCleared != (existing?.remindDisabled == true) ||
            effectivePersistent != (existing?.remindPersistent == true) ||
            freq != existing?.repeat?.freq ||
            linkedCourseId != initialCourseId || linkedCourseWeek != initialCourseWeek || dueBeforeNextClass != initialBeforeClass ||
            (
                freq != null &&
                    (
                        interval != (existing?.repeat?.interval ?: 1) || until != existing?.repeat?.until ||
                            byDays != (existing?.repeat?.byDays ?: emptySet<Int>()) || byMonths != (existing?.repeat?.byMonths ?: emptySet<Int>())
                    )
            ) ||
            whenChanged || newSub.isNotBlank() || draftSubs.isNotEmpty() || pendingSubEdits.isNotEmpty() || asShift

    // 退出即保存：有内容且有改动就静默落盘；空标题等于放弃这条
    val ranges =
        remember(text, tokens) {
            if (text.isEmpty() || tokens.isEmpty()) {
                emptyList()
            } else {
                tokenRanges(text, tokens).map { it.second }.sortedBy { it.first }
            }
        }
    val nav = LocalNav.current
    // 时间块与课程 / 其它已排待办的重叠：重复规则（含精确间隔）一并展开，只报前几条
    var clashes by remember { mutableStateOf<List<SlotClash>>(emptyList()) }
    LaunchedEffect(
        snap,
        existing?.id,
        committed,
        whenPick?.date,
        whenPick?.start,
        whenPick?.minutes,
        whenPick?.block,
        freq,
        interval,
        until,
        byDays,
        byMonths,
    ) {
        val w = whenPick
        val ws = w?.start
        val wm = w?.minutes
        if (committed || w == null || ws == null || wm == null || !w.block) {
            clashes = emptyList()
            return@LaunchedEffect
        }
        val f = freq
        val iv = interval.coerceAtLeast(1)
        val u = until
        val days = byDays
        val months = byMonths
        val excludeId = existing?.id
        delay(220)
        clashes =
            withContext(Dispatchers.Default) {
                val rule =
                    f?.let {
                        Recurrence(
                            freq = it,
                            interval = iv,
                            byDays = if (it == Freq.DAILY) emptySet() else days,
                            until = u,
                            byMonths = if (it == Freq.YEARLY) months else emptySet(),
                        )
                    }
                val instances =
                    if (rule == null) {
                        listOf(w.date)
                    } else {
                        RecurrenceEngine.dates(rule, w.date, w.date, u ?: w.date.plusMonths(6))
                    }
                if (instances.isEmpty()) {
                    emptyList()
                } else {
                    clashesOf(snap, excludeId, instances, ws, wm)
                }
            }
    }
    val title = text.trim()
    val usedSmartWhen = !cleared && picked == null && textWhen != null
    val usedSmartRemind = existing == null && !remindEdited && parsed?.remindMinutesList?.isNotEmpty() == true
    val committedTitle = resolveCommittedTitle(text, tokens, stripWhen = usedSmartWhen, stripRemind = usedSmartRemind)
    val desc = stringResource(if (existing == null) R.string.add_task_desc else R.string.edit_task_desc, committedTitle)

    fun buildEditorTask(
        resolvedListId: String?,
        taskTitle: String,
        taskNote: String,
    ): Task {
        val finalTags = appendTagIfAbsent(tags, newTag)
        val base =
            existing ?: Task(
                Ids.next(),
                "",
                courseId = linkedCourseId,
                dueBeforeNextClass = linkedCourseId != null && dueBeforeNextClass,
                sortOrder = (snap.tasks.maxOfOrNull { it.sortOrder } ?: 0) + 1,
            )
        val schedule = whenPick.toTaskSchedule()
        val nextExtra =
            base.extra.toMutableMap().apply {
                val loc = location.trim()
                if (loc.isNotEmpty()) put("location", loc) else remove("location")
                val cols = imageCols?.takeIf { attachments.any { a -> a.mime.startsWith("image/") } }
                if (cols != null) put("imageCols", cols.toString()) else remove("imageCols")
                if (linkedCourseId != null && linkedCourseWeek != null) {
                    put(Task.EXTRA_COURSE_WEEK, linkedCourseWeek.toString())
                } else {
                    remove(Task.EXTRA_COURSE_WEEK)
                }
                if (linkedCourseId != null && dueBeforeNextClass && effectiveRemindList.isEmpty() && remindExplicitlyCleared) {
                    put(Task.EXTRA_REMIND_DISABLED, "true")
                } else {
                    remove(Task.EXTRA_REMIND_DISABLED)
                }
            }
        return base.copy(
            title = taskTitle,
            note = taskNote,
            extra = nextExtra,
            attachments = attachments,
            listId = resolvedListId,
            priority = priority,
            tags = finalTags,
            courseId = linkedCourseId,
            dueBeforeNextClass = linkedCourseId != null && dueBeforeNextClass,
            blockStart = schedule.blockStart,
            blockMinutes = schedule.blockMinutes,
            due = schedule.due,
            dueHasTime = schedule.dueHasTime,
            remindMinutes = effectiveRemindList.firstOrNull(),
            remindMinutesList = effectiveRemindList,
            remindPersistent = effectiveRemindList.isNotEmpty() && effectivePersistent,
            repeat =
                freq?.let { f ->
                    (base.repeat?.takeIf { it.freq == f } ?: Recurrence(f)).copy(
                        freq = f,
                        interval = interval.coerceAtLeast(1),
                        byDays = if (f == Freq.DAILY) emptySet() else byDays,
                        byMonths = if (f == Freq.YEARLY) byMonths else emptySet(),
                        until = until,
                    )
                },
        )
    }

    fun commit() {
        if (committed) {
            onBack()
            return
        }
        if (committedTitle.isEmpty()) return
        val ms = System.currentTimeMillis()
        val w = whenPick
        if (asShift && currentSem != null && currentCal != null) {
            val semPeriods = currentSem.periods.sortedBy { it.index }
            val totalWeeks = currentSem.totalWeeks.coerceAtLeast(1)
            val baseDate = w?.date ?: argDate ?: today
            val extras =
                extraDatesArg
                    .orEmpty()
                    .split(',')
                    .mapNotNull { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
                    .filter { it != baseDate }
            val allDates = (listOf(baseDate) + extras).distinct()
            val (sp, ep, customStart, customEnd) = resolveShiftPeriods(semPeriods, w?.start, w?.minutes, settings.defaultBlockMinutes)
            val targetEntries =
                when (shiftWeekMode) {
                    ShiftWeekMode.THIS_WEEK -> {
                        allDates.map { d -> d.dayOfWeek.value to setOf(currentCal.weekOf(d).coerceIn(1, totalWeeks)) }
                    }

                    ShiftWeekMode.UNTIL_MONTH_END -> {
                        val wkSet = WeekTrackMath.weeksUntilMonthEnd(currentCal, baseDate, totalWeeks)
                        allDates.map { it.dayOfWeek.value }.distinct().map { dow -> dow to wkSet }
                    }

                    ShiftWeekMode.CUSTOM -> {
                        val anchorW = currentCal.weekOf(baseDate).coerceIn(1, totalWeeks)
                        val wkSet = customShiftWeeks.ifEmpty { setOf(anchorW) }
                        allDates.map { it.dayOfWeek.value }.distinct().map { dow -> dow to wkSet }
                    }
                }
            val shiftCourses =
                targetEntries.map { (dow, wkSet) ->
                    Course(
                        id = Ids.next(),
                        semesterId = currentSem.id,
                        name = committedTitle,
                        room = location.trim(),
                        dayOfWeek = dow.coerceIn(1, 7),
                        startPeriod = sp,
                        endPeriod = ep,
                        weeks = wkSet,
                        colorIndex = shiftColor,
                        remindMinutes = effectiveRemindList.firstOrNull(),
                        note = note.trim(),
                        source = Source.MANUAL,
                        remindMinutesList = effectiveRemindList,
                        kind = EventKind.SHIFT,
                        remindPersistent = effectiveRemindList.isNotEmpty() && effectivePersistent,
                        startTime = customStart,
                        endTime = customEnd,
                        userModified = true,
                    )
                }
            val shiftDesc = resources.getString(R.string.quick_slot_add_desc, committedTitle)
            val saveSet = Edits.saveAll(snap, shiftCourses, shiftDesc, ms)
            val allChanges =
                if (existing != null) {
                    saveSet.changes + Edits.delete(snap, existing, shiftDesc, ms).changes
                } else {
                    saveSet.changes
                }
            val toast =
                if (shiftCourses.size == 1) {
                    resources.getString(R.string.quick_slot_added_toast, committedTitle)
                } else {
                    resources.getString(R.string.quick_slot_added_multi_toast, shiftCourses.size, committedTitle)
                }
            committed = true
            actions.feedback(FeedbackEvent.SUCCESS)
            actions.commit(ChangeSet(Ids.next(), shiftDesc, Source.MANUAL, ms, allChanges), toast, undoable = true)
            onBack()
            return
        }
        val trimmedPendingList = if (listId == null) pendingListName?.trim()?.takeIf { it.isNotEmpty() } else null
        val matchedPendingList = trimmedPendingList?.let { name -> snap.lists.firstOrNull { it.name == name } }
        val newTaskList =
            if (trimmedPendingList != null && matchedPendingList == null) {
                TaskList(
                    id = Ids.next(),
                    name = trimmedPendingList,
                    colorIndex = snap.lists.size % 8,
                    sort = snap.lists.size,
                    updatedAt = ms,
                )
            } else {
                null
            }
        val resolvedListId = listId ?: matchedPendingList?.id ?: newTaskList?.id
        val listChanges = if (newTaskList != null) listOf(Change.Add(newTaskList)) else emptyList()
        val next = buildEditorTask(resolvedListId = resolvedListId, taskTitle = committedTitle, taskNote = note)
        // 周历上框选的其它日期：同一时间段各建一条（重复规则一致）
        val extras =
            extraDatesArg
                .orEmpty()
                .split(',')
                .mapNotNull { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }
                .filter { it != w?.date }
        val mainChanged = existing == null || next != existing
        val mainChanges =
            if (mainChanged) {
                listOf(Edits.save(snap, next, desc, ms)) +
                    extras.mapNotNull { d ->
                        val ww = w
                        if (ww == null || !ww.block || ww.start == null) return@mapNotNull null
                        val dur = ww.minutes ?: return@mapNotNull null
                        val s = LocalDateTime.of(d, ww.start)
                        val t2 =
                            next.copy(
                                id = Ids.next(),
                                blockStart = s,
                                due = s.plusMinutes(dur.toLong()),
                                sortOrder = next.sortOrder + 1,
                            )
                        Edits.save(snap, t2, resources.getString(R.string.add_task_desc, t2.title), ms)
                    }
            } else {
                emptyList()
            }
        val subTrimmed = newSub.trim()
        val subChanges =
            if (existing != null) {
                val existingSubs = TaskLogic.subtasks(snap.tasks, existing.id)
                val editChanges =
                    existingSubs.mapNotNull { sub ->
                        val edited = pendingSubEdits[sub.id]?.trim()
                        if (edited != null && edited.isNotEmpty() && edited != sub.title) {
                            Edits.save(snap, sub.copy(title = edited), resources.getString(R.string.edit_task_desc, edited), ms)
                        } else {
                            null
                        }
                    }
                val addChanges =
                    if (subTrimmed.isNotEmpty()) {
                        val sub =
                            Task(
                                id = Ids.next(),
                                title = subTrimmed,
                                listId = resolvedListId,
                                parentId = existing.id,
                                sortOrder = (existingSubs.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                            )
                        listOf(Edits.save(snap, sub, resources.getString(R.string.add_task_desc, sub.title), ms))
                    } else {
                        emptyList()
                    }
                editChanges + addChanges
            } else {
                val allDrafts =
                    buildList {
                        draftSubs.forEach { d ->
                            val t = d.title.trim()
                            if (t.isNotEmpty()) add(d.copy(title = t))
                        }
                        if (subTrimmed.isNotEmpty()) {
                            add(SubtaskDraft(id = Ids.next(), title = subTrimmed))
                        }
                    }
                allDrafts.mapIndexed { idx, d ->
                    val sub =
                        Task(
                            id = d.id,
                            title = d.title,
                            done = d.done,
                            doneAt = if (d.done) ms else null,
                            listId = resolvedListId,
                            parentId = next.id,
                            sortOrder = idx + 1,
                        )
                    Edits.save(snap, sub, resources.getString(R.string.add_task_desc, sub.title), ms)
                }
            }
        val changes = mainChanges + subChanges
        val allChanges = listChanges + changes.flatMap { it.changes }
        committed = true
        if (allChanges.isEmpty()) {
            onBack()
            return
        }
        val feedback =
            when {
                existing != null && mainChanged -> desc
                existing != null && subTrimmed.isNotEmpty() -> resources.getString(R.string.add_task_desc, subTrimmed)
                existing != null -> desc
                mainChanges.size > 1 -> resources.getString(R.string.todo_batch_toast, mainChanges.size)
                w != null -> resources.getString(R.string.detail_editor_added_date, ctx.dueLabel(w.date.atStartOfDay(), false, today))
                linkedCourse != null && dueBeforeNextClass -> resources.getString(R.string.detail_editor_added_course_before, linkedCourse.name)
                linkedCourse != null -> resources.getString(R.string.detail_editor_added_course, linkedCourse.name)
                else -> resources.getString(R.string.detail_editor_added_inbox)
            }
        actions.feedback(FeedbackEvent.SUCCESS)
        actions.commit(ChangeSet(Ids.next(), desc, Source.MANUAL, ms, allChanges), feedback, undoable = true)
        onBack()
    }

    val hasDraftContent =
        title.isNotBlank() || note.isNotBlank() || location.isNotBlank() ||
            draftSubs.isNotEmpty() || newSub.isNotBlank() ||
            tags.isNotEmpty() || newTag.isNotBlank() || !pendingListName.isNullOrBlank() ||
            attachments.isNotEmpty()
    val dirty = if (existing != null) hasChanges else hasDraftContent

    fun currentSubtaskTitles(): List<String> =
        if (existing != null) {
            buildList {
                existingSubs.forEach { sub ->
                    val edited = (pendingSubEdits[sub.id] ?: sub.title).trim()
                    if (edited.isNotEmpty()) add(edited)
                }
                val subTrimmed = newSub.trim()
                if (subTrimmed.isNotEmpty()) add(subTrimmed)
            }
        } else {
            buildList {
                draftSubs.forEach { d ->
                    val t = d.title.trim()
                    if (t.isNotEmpty()) add(t)
                }
                val subTrimmed = newSub.trim()
                if (subTrimmed.isNotEmpty()) add(subTrimmed)
            }
        }

    fun currentEditorTask(): Task {
        val matchedPendingListId =
            if (listId == null) {
                pendingListName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { name -> snap.lists.firstOrNull { it.name == name }?.id }
            } else {
                null
            }
        return buildEditorTask(
            resolvedListId = listId ?: matchedPendingListId,
            taskTitle = committedTitle.ifEmpty { title },
            taskNote = note.trim(),
        )
    }

    MintEditorScreen(
        title = "",
        dirty = dirty,
        confirmEnabled = !committed && title.isNotEmpty() && (existing == null || hasChanges),
        committed = committed,
        onConfirm = { commit() },
        onBack = {
            if (!committed && importedDraftAttachment) {
                actions.pruneOrphanAttachments()
            }
            onBack()
        },
        onDiscard = {
            if (!committed) {
                committed = true
                actions.pruneOrphanAttachments()
                onBack()
            }
        },
        externalDiscardPrompt = confirmDiscard,
        onDismissExternalDiscardPrompt = { confirmDiscard = false },
        extraActions = {
            if (existing != null) {
                IconButton(onClick = { nav.push(Route.FocusTimer(existing.id)) }) {
                    Icon(Icons.Rounded.Schedule, stringResource(R.string.focus_start))
                }
                MintCheck(
                    checked = existing.done,
                    onChange = { d -> toggle(actions, snap, existing, d, LocalDateTime.now(), resources.getString(R.string.done_toast, existing.title)) },
                    modifier =
                        Modifier.semantics {
                            contentDescription = resources.getString(if (existing.done) R.string.a11y_mark_undone else R.string.a11y_mark_done)
                        },
                    size = 18.dp,
                )
            }
        },
        menuItems =
            if (existing != null || title.isNotBlank()) {
                { dismiss ->
                    if (title.isNotBlank()) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.template_save_action)) },
                            leadingIcon = { Icon(Icons.Rounded.Widgets, null) },
                            onClick = {
                                dismiss()
                                savingTemplate = true
                            },
                        )
                    }
                    if (existing != null) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(R.string.template_duplicate_action)) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                            onClick = {
                                dismiss()
                                if (!committed) {
                                    committed = true
                                    val ms = System.currentTimeMillis()
                                    val sourceTask = currentEditorTask()
                                    val desc = resources.getString(R.string.template_duplicated_desc, sourceTask.title)
                                    val cs =
                                        Edits.duplicateTask(
                                            s = snap,
                                            task = sourceTask,
                                            description = desc,
                                            now = ms,
                                            subtaskTitlesOverride = currentSubtaskTitles(),
                                        )
                                    actions.feedback(FeedbackEvent.SUCCESS)
                                    actions.commit(
                                        cs,
                                        resources.getString(R.string.template_duplicated_toast, sourceTask.title),
                                        undoable = true,
                                    )
                                    onBack()
                                }
                            },
                        )
                    }
                }
            } else {
                null
            },
        deleteTitle = existing?.let { stringResource(R.string.delete_task_title, it.title) },
        onDelete =
            if (existing != null) {
                {
                    if (!committed) {
                        committed = true
                        actions.feedback(FeedbackEvent.DELETE)
                        actions.commit(
                            Edits.delete(snap, existing, resources.getString(R.string.delete_desc, existing.title), System.currentTimeMillis()),
                            resources.getString(R.string.delete_desc, existing.title),
                        )
                        onBack()
                    }
                }
            } else {
                null
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val viewportHeight = maxHeight
                var noteTopY by remember { mutableFloatStateOf(0f) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = viewportHeight)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                if (offset.y >= noteTopY) {
                                    noteFocus.requestFocus()
                                    keyboard?.show()
                                }
                            }
                        }.padding(horizontal = 16.dp),
                ) {
                    SmartTitle(
                        field,
                        { next ->
                            if (next.text != field.text) {
                                dismissedTokens = pruneDismissedTokens(dismissedTokens, next.text)
                            }
                            field = next
                        },
                        ranges,
                        titleFocus,
                        done = existing?.done == true,
                        tokens = tokens,
                        onDismissToken = { tok -> dismissedTokens = dismissedTokens + tok },
                    )
                    WhenRow(
                        whenPick = whenPick,
                        today = today,
                        remindList = displayRemindList,
                        freq = freq,
                        interval = interval,
                        until = until,
                        byDays = byDays,
                        byMonths = byMonths,
                        linkedCourse = linkedCourse,
                        dueBeforeNextClass = dueBeforeNextClass,
                        nextClassStart = targetCourseOcc?.start,
                        onClear = {
                            picked = null
                            cleared = true
                            dueBeforeNextClass = false
                            remindEdited = true
                            remindList = emptyList()
                            persistent = false
                            remindExplicitlyCleared = true
                            freq = null
                            interval = 1
                            until = null
                            byDays = emptySet()
                            byMonths = emptySet()
                        },
                    ) { timeSheet = true }
                    if (extraDays.isNotEmpty()) {
                        // 周历框选带进来的其它日期：明说会建几条，不再静默生成
                        Text(
                            stringResource(R.string.detail_editor_extra_dates, extraDays.size + 1),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    val cachedClashesState = remember { mutableStateOf(clashes) }
                    SideEffect { if (clashes.isNotEmpty()) cachedClashesState.value = clashes }
                    val shownClashes = clashes.ifEmpty { cachedClashesState.value }
                    AnimatedVisibility(
                        visible = clashes.isNotEmpty(),
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                    ) {
                        ConflictCard(title = stringResource(R.string.conflict_title), modifier = Modifier.padding(top = 4.dp)) {
                            shownClashes.forEach { c ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .mintClickable(pressedScale = 0.98f) {
                                            if (dirty) {
                                                // 未保存修改尚未落库：走确认提示，不静默丢弃
                                                confirmDiscard = true
                                            } else {
                                                nav.focusDate = c.at.toLocalDate()
                                                nav.tab = Tab.TIMETABLE
                                                nav.clearToRoot()
                                            }
                                        }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(
                                            if (c.course) R.string.clash_row_course else R.string.clash_row_task,
                                            c.title,
                                            c.at.hm(),
                                        ),
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    )
                                    Text(
                                        ctx.monthDayWeekday(c.at.toLocalDate()),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val cachedTagsState = remember { mutableStateOf(tags) }
                    SideEffect { if (tags.isNotEmpty()) cachedTagsState.value = tags }
                    val shownTags = tags.ifEmpty { cachedTagsState.value }
                    AnimatedVisibility(
                        visible = !asShift && tags.isNotEmpty(),
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    ) {
                        ActiveTagChips(
                            tags = shownTags,
                            onRemove = { tag -> tags = tags.filterNot { it.equals(tag, ignoreCase = true) } },
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    FlatField(location, stringResource(R.string.field_location), onChange = { location = it }, singleLine = true)
                    FlatField(
                        note,
                        stringResource(R.string.label_note),
                        onChange = { note = it },
                        singleLine = false,
                        focusRequester = noteFocus,
                        modifier = Modifier.onGloballyPositioned { noteTopY = it.positionInParent().y },
                    )
                    val cachedAttachmentsState = remember { mutableStateOf(attachments) }
                    SideEffect { if (attachments.isNotEmpty()) cachedAttachmentsState.value = attachments }
                    val shownAttachments = attachments.ifEmpty { cachedAttachmentsState.value }
                    AnimatedVisibility(
                        visible = attachments.isNotEmpty(),
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    ) {
                        Column {
                            Spacer(Modifier.height(8.dp))
                            AttachmentEditor(
                                items = shownAttachments,
                                onChange = { attachments = it },
                                imageColumns = imageCols,
                                onImageColumnsChange = { imageCols = it },
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            if (!asShift) {
                fun appendSubtask() {
                    val trimmed = newSub.trim()
                    if (trimmed.isEmpty()) return
                    if (existing != null) {
                        val sub =
                            Task(
                                Ids.next(),
                                trimmed,
                                parentId = existing.id,
                                sortOrder = (existingSubs.maxOfOrNull { it.sortOrder } ?: 0) + 1,
                                listId = listId,
                            )
                        val subDesc = resources.getString(R.string.add_task_desc, sub.title)
                        actions.commit(Edits.save(snap, sub, subDesc, System.currentTimeMillis()), subDesc, undoable = true)
                    } else {
                        draftSubs = draftSubs + SubtaskDraft(id = Ids.next(), title = trimmed)
                    }
                    newSub = ""
                    subReset++
                    subFocus.requestFocus()
                }

                AnimatedVisibility(
                    visible = subsOpen,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                    ) {
                        if (existing != null) {
                            existingSubs.forEach { s ->
                                key(s.id) {
                                    val displayTitle = pendingSubEdits[s.id] ?: s.title

                                    fun commitSubEdit() {
                                        val pending = pendingSubEdits[s.id] ?: return
                                        pendingSubEdits = pendingSubEdits - s.id
                                        val trimmed = pending.trim()
                                        if (trimmed.isNotEmpty() && trimmed != s.title) {
                                            val editDesc = resources.getString(R.string.edit_task_desc, trimmed)
                                            actions.commit(
                                                Edits.save(snap, s.copy(title = trimmed), editDesc, System.currentTimeMillis()),
                                                editDesc,
                                                undoable = true,
                                            )
                                        }
                                    }

                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                        MintCheck(
                                            s.done,
                                            { d ->
                                                toggle(actions, snap, s, d, LocalDateTime.now(), resources.getString(R.string.done_toast, s.title))
                                            },
                                        )
                                        SubtaskTitleField(
                                            value = displayTitle,
                                            done = s.done,
                                            onChange = { nextTitle ->
                                                pendingSubEdits =
                                                    if (nextTitle == s.title) {
                                                        pendingSubEdits - s.id
                                                    } else {
                                                        pendingSubEdits + (s.id to nextTitle)
                                                    }
                                            },
                                            onCommit = ::commitSubEdit,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = {
                                            pendingSubEdits = pendingSubEdits - s.id
                                            actions.feedback(FeedbackEvent.DELETE)
                                            actions.commit(
                                                Edits.delete(snap, s, resources.getString(R.string.delete_desc, s.title), System.currentTimeMillis()),
                                                resources.getString(R.string.delete_desc, s.title),
                                            )
                                        }) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                stringResource(R.string.delete),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            draftSubs.forEach { d ->
                                key(d.id) {
                                    var lastValidTitle by remember { mutableStateOf(d.title) }
                                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                        MintCheck(
                                            d.done,
                                            { checked ->
                                                draftSubs = draftSubs.map { if (it.id == d.id) it.copy(done = checked) else it }
                                            },
                                        )
                                        SubtaskTitleField(
                                            value = d.title,
                                            done = d.done,
                                            onChange = { nextTitle ->
                                                if (nextTitle.isNotBlank()) lastValidTitle = nextTitle
                                                draftSubs = draftSubs.map { if (it.id == d.id) it.copy(title = nextTitle) else it }
                                            },
                                            onCommit = {
                                                val trimmed = d.title.trim()
                                                val resolved = trimmed.ifEmpty { lastValidTitle }
                                                if (resolved != d.title) {
                                                    draftSubs = draftSubs.map { if (it.id == d.id) it.copy(title = resolved) else it }
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = {
                                            actions.feedback(FeedbackEvent.DELETE)
                                            draftSubs = draftSubs.filterNot { it.id == d.id }
                                        }) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                stringResource(R.string.delete),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }
                            FlatField(
                                value = newSub,
                                placeholder = stringResource(R.string.add_subtask),
                                onChange = { newSub = it },
                                reset = subReset,
                                focusRequester = subFocus,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { appendSubtask() }),
                                modifier = Modifier.weight(1f),
                            )
                            if (newSub.isNotBlank()) {
                                TextButton(onClick = { appendSubtask() }) { Text(stringResource(R.string.add)) }
                            }
                        }
                    }
                }
            }
            // 底部快捷操作条直接落在纸面底色上，不再抬高一层白
            // 清单 / 标签 / 课程 / 排班在栏上方就地展开，优先级走按住滑选浮层
            val visiblePanel: BarPanel? =
                when (barPanel) {
                    BarPanel.LIST -> BarPanel.LIST
                    BarPanel.TAG -> if (!asShift) BarPanel.TAG else null
                    BarPanel.COURSE -> if (semesterCourses.isNotEmpty() || linkedCourse != null) BarPanel.COURSE else null
                    BarPanel.SHIFT -> if (currentSem != null && currentCal != null) BarPanel.SHIFT else null
                    null -> null
                }
            AnimatedBottomToolPanel(
                visiblePanel = visiblePanel,
                label = "todo-edit-bar-panel",
                reduce = reduce,
            ) { panel ->
                when (panel) {
                    BarPanel.LIST -> {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            val activePending = if (listId == null) pendingListName?.trim()?.takeIf { it.isNotEmpty() } else null
                            if (activePending != null) {
                                FlatOptionRow(
                                    label = "#$activePending",
                                    detail = stringResource(R.string.todo_edit_pending_list_new),
                                    selected = true,
                                    onClick = { barPanel = null },
                                )
                            }
                            FlatOptionRow(
                                label = stringResource(R.string.bucket_inbox),
                                selected = listId == null && activePending == null,
                                onClick = {
                                    listId = null
                                    pendingListName = null
                                    barPanel = null
                                },
                            )
                            snap.lists.sortedBy { it.sort }.forEach { l ->
                                FlatOptionRow(
                                    label = l.name,
                                    selected = listId == l.id,
                                    onClick = {
                                        listId = l.id
                                        pendingListName = null
                                        barPanel = null
                                    },
                                )
                            }
                            FlatOptionRow(
                                label = stringResource(R.string.quick_add_new_list),
                                selected = false,
                                onClick = {
                                    barPanel = null
                                    creatingList = true
                                },
                            )
                        }
                    }

                    BarPanel.TAG -> {
                        val scheme = MaterialTheme.colorScheme
                        val allPanelTags =
                            remember(tags, existingWorkspaceTags) {
                                (tags + existingWorkspaceTags).distinctBy { it.lowercase() }
                            }
                        val canAddTag = normalizeTag(newTag) != null

                        fun appendTag() {
                            val updated = appendTagIfAbsent(tags, newTag)
                            if (updated != tags) {
                                tags = updated
                            }
                            if (newTag.isNotEmpty()) {
                                newTag = ""
                                tagReset++
                            }
                        }

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(R.string.field_tags),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.LocalOffer,
                                    null,
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                FlatField(
                                    value = newTag,
                                    placeholder = stringResource(R.string.todo_edit_add_tag_hint),
                                    onChange = { newTag = it },
                                    reset = tagReset,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { appendTag() }),
                                    modifier = Modifier.weight(1f),
                                )
                                if (canAddTag) {
                                    TextButton(onClick = { appendTag() }) {
                                        Text(stringResource(R.string.add))
                                    }
                                }
                            }
                            if (allPanelTags.isNotEmpty()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 176.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    allPanelTags.forEach { tag ->
                                        val selected = tags.any { it.equals(tag, ignoreCase = true) }
                                        FlatOptionRow(
                                            label = "@$tag",
                                            selected = selected,
                                            onClick = { tags = toggleTag(tags, tag) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    BarPanel.COURSE -> {
                        val scheme = MaterialTheme.colorScheme
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.quick_add_link_course),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (linkedCourse != null) {
                                    TextButton(
                                        onClick = {
                                            linkedCourseId = null
                                            linkedCourseWeek = null
                                            dueBeforeNextClass = false
                                            barPanel = null
                                        },
                                    ) {
                                        Text(stringResource(R.string.quick_add_unlink_course))
                                    }
                                }
                            }
                            if (linkedCourse != null) {
                                val isPinnedSession = linkedCourseWeek != null && targetCourseOcc != null
                                val sub =
                                    when {
                                        isPinnedSession -> {
                                            stringResource(
                                                R.string.course_link_before_session_desc_time,
                                                ctx.dueLabel(targetCourseOcc.start, true, today),
                                            )
                                        }

                                        targetCourseOcc != null -> {
                                            stringResource(
                                                R.string.course_link_before_class_desc_time,
                                                ctx.dueLabel(targetCourseOcc.start, true, today),
                                            )
                                        }

                                        else -> {
                                            stringResource(R.string.course_link_before_class_desc)
                                        }
                                    }
                                SwitchRow(
                                    title = stringResource(if (isPinnedSession) R.string.course_link_before_session else R.string.course_link_before_class),
                                    subtitle = sub,
                                    checked = dueBeforeNextClass,
                                    onChange = { on ->
                                        dueBeforeNextClass = on
                                        if (on) {
                                            picked = null
                                            cleared = true
                                            remindExplicitlyCleared = false
                                            freq = null
                                            until = null
                                            byDays = emptySet()
                                            byMonths = emptySet()
                                        }
                                    },
                                )
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 176.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                semesterCourses.forEach { c ->
                                    val selected =
                                        linkedCourse != null &&
                                            (c.id == linkedCourse.id || (c.semesterId == linkedCourse.semesterId && c.name.trim() == linkedCourse.name.trim()))
                                    val rowBg by animateColorAsState(
                                        if (selected) scheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent,
                                        MintTheme.fastEffects(),
                                        label = "todo-edit-course-bg",
                                    )
                                    val checkProgress by animateFloatAsState(
                                        if (selected) 1f else 0f,
                                        if (selected) MintTheme.expressivePop() else MintTheme.tuckExit(),
                                        label = "todo-edit-course-check",
                                    )
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(rowBg)
                                            .semantics { this.selected = selected }
                                            .mintClickable(pressedScale = 0.98f, role = Role.RadioButton) {
                                                if (!selected) {
                                                    linkedCourseId = c.id
                                                    linkedCourseWeek = null
                                                    if (whenPick == null) {
                                                        dueBeforeNextClass = true
                                                        remindExplicitlyCleared = false
                                                    }
                                                }
                                                barPanel = null
                                            }.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier
                                                .width(4.dp)
                                                .height(16.dp)
                                                .clip(CircleShape)
                                                .background(MintTheme.colors.resolveFg(c.colorIndex, c.customColor)),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                c.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (c.teacher.isNotBlank()) {
                                                Text(
                                                    c.teacher,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                            if (selected || checkProgress > 0.01f) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    null,
                                                    tint = scheme.primary,
                                                    modifier =
                                                        Modifier
                                                            .size(16.dp)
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

                    BarPanel.SHIFT -> {
                        val sem = currentSem ?: return@AnimatedBottomToolPanel
                        val cal = currentCal ?: return@AnimatedBottomToolPanel
                        val totalWeeks = sem.totalWeeks.coerceAtLeast(1)
                        val anchorDate = whenPick?.date ?: argDate ?: today
                        val anchorWeek = cal.weekOf(anchorDate).coerceIn(1, totalWeeks)
                        val monthEndWeeks =
                            remember(cal, anchorDate, totalWeeks) {
                                WeekTrackMath.weeksUntilMonthEnd(cal, anchorDate, totalWeeks)
                            }
                        val thisWeekDetail = stringResource(R.string.week_n, anchorWeek)
                        val monthEndDetail =
                            if (monthEndWeeks.size <= 1) {
                                stringResource(R.string.week_n, monthEndWeeks.firstOrNull() ?: anchorWeek)
                            } else {
                                stringResource(R.string.todo_edit_shift_week_range, monthEndWeeks.min(), monthEndWeeks.max())
                            }
                        val effectiveCustomWeeks = customShiftWeeks.ifEmpty { setOf(anchorWeek) }
                        val customDetail =
                            if (shiftWeekMode == ShiftWeekMode.CUSTOM) {
                                stringResource(R.string.weeks_value, WeekSets.format(effectiveCustomWeeks))
                            } else {
                                null
                            }
                        val showPresets =
                            recentShifts.size > 1 ||
                                (recentShifts.isNotEmpty() && field.text.trim() != recentShifts.first().name)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.todo_edit_shift_badge),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        asShift = false
                                        barPanel = null
                                    },
                                ) {
                                    Text(stringResource(R.string.todo_edit_convert_to_todo))
                                }
                            }
                            if (showPresets) {
                                recentShifts.take(3).forEach { preset ->
                                    FlatOptionRow(
                                        label = preset.name,
                                        detail = preset.room.takeIf { it.isNotBlank() },
                                        selected = field.text.trim() == preset.name,
                                        onClick = {
                                            field = TextFieldValue(preset.name, TextRange(preset.name.length))
                                            if (preset.room.isNotBlank()) location = preset.room
                                            shiftColor = preset.colorIndex
                                        },
                                    )
                                }
                            }
                            FlatOptionRow(
                                label = stringResource(R.string.todo_edit_shift_week_this),
                                detail = thisWeekDetail,
                                selected = shiftWeekMode == ShiftWeekMode.THIS_WEEK,
                                onClick = { shiftWeekMode = ShiftWeekMode.THIS_WEEK },
                            )
                            FlatOptionRow(
                                label = stringResource(R.string.todo_edit_shift_week_month_end),
                                detail = monthEndDetail,
                                selected = shiftWeekMode == ShiftWeekMode.UNTIL_MONTH_END,
                                onClick = { shiftWeekMode = ShiftWeekMode.UNTIL_MONTH_END },
                            )
                            FlatOptionRow(
                                label = stringResource(R.string.todo_edit_shift_week_custom),
                                detail = customDetail,
                                selected = shiftWeekMode == ShiftWeekMode.CUSTOM,
                                onClick = {
                                    if (customShiftWeeks.isEmpty()) customShiftWeeks = setOf(anchorWeek)
                                    shiftWeekMode = ShiftWeekMode.CUSTOM
                                },
                            )
                            AnimatedVisibility(
                                visible = shiftWeekMode == ShiftWeekMode.CUSTOM,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                WeekRangeTrack(
                                    selectedWeeks = effectiveCustomWeeks,
                                    totalWeeks = totalWeeks,
                                    anchorWeek = anchorWeek,
                                    onChange = { customShiftWeeks = it },
                                    modifier = Modifier.padding(top = 4.dp),
                                    expandPastLabel = stringResource(R.string.week_track_expand_past),
                                    collapsePastLabel = stringResource(R.string.week_track_collapse_past),
                                    summaryPrefix = stringResource(R.string.week_track_summary_prefix),
                                    emptyLabel = stringResource(R.string.slot_picker_weeks_empty),
                                    startBoundLabel = stringResource(R.string.week_n, anchorWeek),
                                    endBoundLabel = stringResource(R.string.week_n, totalWeeks),
                                )
                            }
                        }
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val currentList = snap.lists.firstOrNull { it.id == listId }
                    val activePendingListName = if (listId == null) pendingListName?.trim()?.takeIf { it.isNotEmpty() } else null
                    val badgeTint by animateColorAsState(
                        when {
                            asShift -> MintTheme.colors.fg(shiftColor)
                            currentList != null -> MintTheme.colors.fg(currentList.colorIndex)
                            activePendingListName != null -> MintTheme.colors.fg(snap.lists.size % 8)
                            else -> MaterialTheme.colorScheme.outline
                        },
                        MintTheme.fastEffects(),
                        label = "todo-edit-badge-tint",
                    )
                    Row(
                        Modifier
                            .widthIn(max = 156.dp)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .mintClickable(pressedScale = 0.95f, role = Role.Button) {
                                val target = if (asShift) BarPanel.SHIFT else BarPanel.LIST
                                barPanel = if (barPanel == target) null else target
                            }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(badgeTint))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                asShift -> stringResource(R.string.todo_edit_shift_badge)
                                currentList != null -> currentList.name
                                activePendingListName != null -> "#$activePendingListName"
                                else -> stringResource(R.string.bucket_inbox)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!asShift) {
                            val subCount = if (existing != null) existingSubs.size else draftSubs.size
                            val subsTint by animateColorAsState(
                                if (subsOpen || subCount > 0) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                MintTheme.fastEffects(),
                                label = "todo-edit-subs-tint",
                            )
                            IconButton(onClick = { subsOpen = !subsOpen }) {
                                Box {
                                    Icon(
                                        Icons.Rounded.Checklist,
                                        stringResource(R.string.add_subtask),
                                        tint = subsTint,
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = subCount > 0,
                                        modifier = Modifier.align(Alignment.TopEnd),
                                        enter = scaleIn(MintTheme.expressivePop()) + fadeIn(MintTheme.fastEffects()),
                                        exit = scaleOut(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                    ) {
                                        Box(
                                            Modifier
                                                .heightIn(min = 14.dp)
                                                .widthIn(min = 14.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                                .padding(horizontal = 3.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (subCount > 99) "99+" else subCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Clip,
                                            )
                                        }
                                    }
                                }
                            }
                            val tagActive = tags.isNotEmpty() || barPanel == BarPanel.TAG
                            val tagTint by animateColorAsState(
                                if (tagActive) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                MintTheme.fastEffects(),
                                label = "todo-edit-tag-tint",
                            )
                            IconButton(onClick = { barPanel = if (barPanel == BarPanel.TAG) null else BarPanel.TAG }) {
                                Box {
                                    Icon(
                                        Icons.Outlined.LocalOffer,
                                        stringResource(R.string.field_tags),
                                        tint = tagTint,
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = tags.isNotEmpty(),
                                        modifier = Modifier.align(Alignment.TopEnd),
                                        enter = scaleIn(MintTheme.expressivePop()) + fadeIn(MintTheme.fastEffects()),
                                        exit = scaleOut(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                        if (currentSem != null) {
                            val shiftActive = asShift || barPanel == BarPanel.SHIFT
                            val shiftTint by animateColorAsState(
                                if (shiftActive) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                MintTheme.fastEffects(),
                                label = "todo-edit-shift-tint",
                            )
                            IconButton(
                                onClick = {
                                    if (!asShift) {
                                        asShift = true
                                        subsOpen = false
                                        barPanel = BarPanel.SHIFT
                                        linkedCourseId = null
                                        linkedCourseWeek = null
                                        dueBeforeNextClass = false
                                        if (field.text.isBlank() && fallbackShiftName.isNotBlank()) {
                                            field = TextFieldValue(fallbackShiftName, TextRange(fallbackShiftName.length))
                                            val lastRoom = recentShifts.firstOrNull()?.room.orEmpty()
                                            if (location.isBlank() && lastRoom.isNotBlank()) location = lastRoom
                                        }
                                    } else {
                                        barPanel = if (barPanel == BarPanel.SHIFT) null else BarPanel.SHIFT
                                    }
                                },
                            ) {
                                Box {
                                    Icon(
                                        Icons.Rounded.Work,
                                        stringResource(R.string.todo_edit_convert_to_shift),
                                        tint = shiftTint,
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = asShift,
                                        modifier = Modifier.align(Alignment.TopEnd),
                                        enter = scaleIn(MintTheme.expressivePop()) + fadeIn(MintTheme.fastEffects()),
                                        exit = scaleOut(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                        if (!asShift && (semesterCourses.isNotEmpty() || linkedCourse != null)) {
                            val courseActive = linkedCourse != null || barPanel == BarPanel.COURSE
                            val courseTint by animateColorAsState(
                                if (courseActive) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                MintTheme.fastEffects(),
                                label = "todo-edit-course-tint",
                            )
                            IconButton(onClick = { barPanel = if (barPanel == BarPanel.COURSE) null else BarPanel.COURSE }) {
                                Box {
                                    Icon(
                                        Icons.Rounded.School,
                                        stringResource(R.string.quick_add_link_course),
                                        tint = courseTint,
                                    )
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = linkedCourse != null,
                                        modifier = Modifier.align(Alignment.TopEnd),
                                        enter = scaleIn(MintTheme.expressivePop()) + fadeIn(MintTheme.fastEffects()),
                                        exit = scaleOut(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                        val priorityOptions =
                            listOf(
                                HoldDragOption(3, stringResource(R.string.priority_3), dotColor = priorityColor(3)),
                                HoldDragOption(2, stringResource(R.string.priority_2), dotColor = priorityColor(2)),
                                HoldDragOption(1, stringResource(R.string.priority_1), dotColor = priorityColor(1)),
                                HoldDragOption(0, stringResource(R.string.priority_0), dotColor = priorityColor(0)),
                            )
                        val flagScale = remember { Animatable(1f) }
                        var priorityPopReady by remember { mutableStateOf(false) }
                        val flagPopSpec = MintTheme.expressivePop<Float>()
                        LaunchedEffect(priority) {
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
                            options = priorityOptions,
                            selected = priority,
                            onSelect = { priority = it },
                            onOpenChange = { if (it) barPanel = null },
                        ) { expanded ->
                            val flagTint by animateColorAsState(
                                if (expanded) MaterialTheme.colorScheme.primary else priorityColor(priority),
                                MintTheme.fastEffects(),
                                label = "todo-edit-flag-tint",
                            )
                            Box(
                                Modifier.size(48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Flag,
                                    stringResource(R.string.label_priority),
                                    tint = flagTint,
                                    modifier =
                                        Modifier.graphicsLayer {
                                            val s = flagScale.value
                                            scaleX = s
                                            scaleY = s
                                        },
                                )
                            }
                        }
                        IconButton(onClick = pickImage) { Icon(Icons.Rounded.Image, stringResource(R.string.attach_image)) }
                        IconButton(onClick = pickFile) { Icon(Icons.Rounded.UploadFile, stringResource(R.string.attach_file)) }
                    }
                }
            }
        }
    }

    if (savingTemplate) {
        NameInputDialog(
            title = stringResource(R.string.template_save_title),
            placeholder = stringResource(R.string.template_name_hint),
            confirmLabel = stringResource(R.string.template_save_confirm),
            initialName = title,
            onConfirm = { tplName ->
                val ms = System.currentTimeMillis()
                val sourceTask = currentEditorTask()
                val desc = resources.getString(R.string.template_saved_desc, tplName)
                val cs =
                    Edits.saveAsTemplate(
                        s = snap,
                        task = sourceTask,
                        templateName = tplName,
                        description = desc,
                        now = ms,
                        subtaskTitlesOverride = currentSubtaskTitles(),
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(
                    cs,
                    resources.getString(R.string.template_saved_toast, tplName),
                    undoable = true,
                )
            },
            onDismiss = { savingTemplate = false },
        )
    }

    if (timeSheet) {
        val panelInitial = whenPick ?: courseDefaultWhen
        WhenPanel(
            initial = panelInitial,
            defaultDate = panelInitial?.date ?: argDate ?: today,
            defaultMinutes = settings.defaultBlockMinutes,
            initialRemindList = displayRemindList,
            initialPersistent = effectivePersistent,
            initialFreq = freq,
            initialInterval = interval,
            initialUntil = until,
            initialByDays = byDays,
            initialByMonths = byMonths,
            semesterEnd = snap.currentSemester?.let { SemesterCalendar(it).weekEnd(it.totalWeeks) },
            onDismiss = { timeSheet = false },
            onPick = { r ->
                val wp = r.whenPick
                remindEdited = true
                if (wp == null) {
                    picked = null
                    cleared = true
                    dueBeforeNextClass = false
                    remindList = emptyList()
                    persistent = false
                    remindExplicitlyCleared = true
                    freq = null
                    until = null
                    byDays = emptySet()
                    byMonths = emptySet()
                } else {
                    val keptCourseBeforeClass =
                        linkedCourse != null &&
                            dueBeforeNextClass &&
                            courseDefaultWhen != null &&
                            wp.date == courseDefaultWhen.date &&
                            wp.start == courseDefaultWhen.start &&
                            wp.minutes == null &&
                            r.freq == null
                    if (keptCourseBeforeClass) {
                        val isDefaultCourseRemind =
                            effectiveRemindList.isEmpty() &&
                                r.remindMinutesList == settings.effectiveCourseRemindMinutes &&
                                !r.remindPersistent
                        if (!isDefaultCourseRemind) {
                            remindList = r.remindMinutesList
                            persistent = r.remindPersistent
                        }
                        remindExplicitlyCleared = r.remindMinutesList.isEmpty()
                    } else {
                        picked = wp
                        cleared = false
                        if (linkedCourse != null) dueBeforeNextClass = false
                        remindList = r.remindMinutesList
                        persistent = r.remindPersistent
                        remindExplicitlyCleared = r.remindMinutesList.isEmpty()
                    }
                    freq = r.freq
                    interval = r.interval
                    until = r.until
                    byDays = r.byDays
                    byMonths = r.byMonths
                }
                timeSheet = false
            },
        )
    }
    if (creatingList) {
        NameInputDialog(
            title = stringResource(R.string.list_new_title),
            placeholder = stringResource(R.string.list_name_hint),
            confirmLabel = stringResource(R.string.list_create_action),
            onConfirm = { trimmed ->
                val existingList = snap.lists.firstOrNull { it.name == trimmed }
                if (existingList != null) {
                    listId = existingList.id
                } else {
                    val nowMs = System.currentTimeMillis()
                    val created = createTaskListRecord(snap, trimmed, nowMs) ?: return@NameInputDialog
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.commit(
                        Edits.save(snap, created, resources.getString(R.string.list_created_desc, created.name), nowMs),
                        resources.getString(R.string.list_created_toast, created.name),
                        undoable = true,
                    )
                    listId = created.id
                }
            },
            onDismiss = { creatingList = false },
        )
    }
}

/** 标题输入：识别到的日期时间就地染色；单击日期/时间片段可取消识别。 */
@Composable
private fun SmartTitle(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    ranges: List<IntRange>,
    focus: FocusRequester,
    done: Boolean = false,
    tokens: List<QuickToken> = emptyList(),
    onDismissToken: ((QuickToken) -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val hint = stringResource(R.string.entry_hint)
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val currentText by rememberUpdatedState(value.text)
    val currentTokens by rememberUpdatedState(tokens)
    val currentOnDismissToken by rememberUpdatedState(onDismissToken)
    val hasDismissable = onDismissToken != null && tokens.any { it.kind in DISMISSABLE_TOKEN_KINDS }
    // ui-lint-ok: 待办详情标题令牌高亮编辑器
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .focusRequester(focus)
                .semantics { contentDescription = hint }
                .padding(vertical = 12.dp),
        textStyle =
            MaterialTheme.typography.titleLarge.copy(
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Normal,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            ),
        cursorBrush = SolidColor(accent),
        visualTransformation = TokenPaint(ranges, accent),
        onTextLayout = { textLayout = it },
        decorationBox = { innerTextField ->
            Box(
                Modifier.observeSingleTap(enabled = hasDismissable) { pos ->
                    val layout = textLayout ?: return@observeSingleTap
                    val hit = findTappedToken(layout, currentText, currentTokens, pos) ?: return@observeSingleTap
                    currentOnDismissToken?.invoke(hit)
                },
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        hint,
                        style =
                            MaterialTheme.typography.titleLarge.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Normal,
                            ),
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                innerTextField()
            }
        },
    )
}

private class TokenPaint(
    private val ranges: List<IntRange>,
    private val color: androidx.compose.ui.graphics.Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (ranges.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val styled =
            buildAnnotatedString {
                append(text)
                ranges.forEach { r ->
                    if (r.first >= 0 && r.last < text.length) {
                        addStyle(
                            SpanStyle(color = color, fontWeight = FontWeight.SemiBold, background = color.copy(alpha = 0.12f)),
                            r.first,
                            r.last + 1,
                        )
                    }
                }
            }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean = other is TokenPaint && other.ranges == ranges && other.color == color

    override fun hashCode(): Int = ranges.hashCode() * 31 + color.hashCode()
}

/** 一行「日期&重复」：时间 + 重复 + 提醒合成一句，点开同一个面板。 */
@Composable
private fun WhenRow(
    whenPick: WhenPick?,
    today: LocalDate,
    remindList: List<Int>,
    freq: Freq?,
    interval: Int,
    until: LocalDate?,
    byDays: Set<Int>,
    byMonths: Set<Int>,
    linkedCourse: Course? = null,
    dueBeforeNextClass: Boolean = false,
    nextClassStart: LocalDateTime? = null,
    onClear: () -> Unit,
    onClick: () -> Unit,
) {
    val ctx = LocalContext.current
    val start = whenPick?.start
    val dateLabel =
        when {
            whenPick == null -> {
                null
            }

            start == null -> {
                ctx.dueLabel(whenPick.date.atStartOfDay(), false, today)
            }

            whenPick.minutes == null -> {
                "${ctx.dueLabel(whenPick.date.atTime(start), true, today)} · ${stringResource(R.string.detail_editor_deadline)}"
            }

            else -> {
                val dur = whenPick.minutes
                val end = whenPick.end?.hm().orEmpty()
                val endLabel = if (start.hour * 60 + start.minute + dur >= 24 * 60) stringResource(R.string.time_next_day, end) else end
                "${ctx.dueLabel(whenPick.date.atTime(start), true, today)} – $endLabel"
            }
        }
    val courseBeforeLine =
        if (dateLabel == null && linkedCourse != null && dueBeforeNextClass) {
            stringResource(R.string.course_link_before_class_row, linkedCourse.name)
        } else {
            null
        }
    val extras =
        buildList {
            if (courseBeforeLine != null && nextClassStart != null) add(ctx.dueLabel(nextClassStart, true, today))
            if (freq != null) add(freqLabel(freq, until, interval, byDays, whenPick?.date, byMonths = byMonths))
            if (remindList.isNotEmpty()) add(remindSummaryLabel(remindList))
        }
    val empty = dateLabel == null && courseBeforeLine == null && extras.isEmpty()
    val primaryLine =
        when {
            empty -> stringResource(R.string.date_and_repeat)
            dateLabel != null -> dateLabel
            courseBeforeLine != null -> courseBeforeLine
            else -> extras.joinToString(" · ")
        }
    val secondary = if ((dateLabel != null || courseBeforeLine != null) && extras.isNotEmpty()) extras.joinToString(" · ") else null
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).mintClickable(pressedScale = 0.98f, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Schedule, null, tint = if (empty) muted else accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    primaryLine,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    color = if (empty) muted else accent,
                    fontWeight = if (empty) FontWeight.Normal else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (secondary != null) {
                    Text(
                        secondary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!empty) {
            Box(
                Modifier.size(48.dp).mintClickable(pressedScale = 0.95f, role = Role.Button, onClick = onClear),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.Close, stringResource(R.string.detail_editor_clear_plan), tint = muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private data class SubtaskDraft(
    val id: String,
    val title: String,
    val done: Boolean = false,
)

@Composable
private fun SubtaskTitleField(
    value: String,
    done: Boolean,
    onChange: (String) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value) {
        if (value != tfv.text) {
            tfv = TextFieldValue(value, TextRange(value.length))
        }
    }
    // ui-lint-ok: 待办详情备注无框正文编辑器
    BasicTextField(
        value = tfv,
        onValueChange = { next ->
            tfv = next
            onChange(next.text)
        },
        modifier =
            modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    val wasFocused = focused
                    focused = state.isFocused
                    if (wasFocused && !state.isFocused) {
                        onCommit()
                    }
                }.padding(vertical = 8.dp),
        textStyle =
            MaterialTheme.typography.bodyLarge.copy(
                color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions =
            KeyboardActions(
                onDone = {
                    onCommit()
                    focusManager.clearFocus()
                },
            ),
    )
}

@Composable
private fun FlatField(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    singleLine: Boolean = true,
    /** 变化时清空输入（如添加子任务后）。 */
    reset: Any? = null,
    focusRequester: FocusRequester? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    modifier: Modifier = Modifier,
) {
    var v by remember(reset) { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // ui-lint-ok: 待办详情无框单行草稿编辑器
    BasicTextField(
        value = v,
        onValueChange = {
            v = it
            onChange(it.text)
        },
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                .semantics { contentDescription = placeholder }
                .padding(vertical = 8.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { innerTextField ->
            Box {
                if (v.text.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
                innerTextField()
            }
        },
    )
}

/**
 * 优先级旗子颜色：走 MintTheme.colors 语义色（低灰绿 / 中金 / 高红，深浅主题各有一档），
 * 与待办行、批量菜单同源；0 档回退中性灰。
 */
private data class ShiftPeriodMatch(
    val startPeriod: Int,
    val endPeriod: Int,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
)

private fun resolveShiftPeriods(
    periods: List<PeriodTime>,
    start: LocalTime?,
    minutes: Int?,
    defaultMinutes: Int,
): ShiftPeriodMatch {
    if (periods.isEmpty()) return ShiftPeriodMatch(1, 1, start, start?.plusMinutes((minutes ?: defaultMinutes).toLong()))
    if (start == null) {
        val sp = periods.first().index
        val ep = periods.getOrNull(1)?.index ?: sp
        return ShiftPeriodMatch(sp, ep, null, null)
    }
    val dur = (minutes ?: defaultMinutes).coerceAtLeast(15)
    val end = start.plusMinutes(dur.toLong())
    val overlapping = periods.filter { it.end > start && it.start < end }
    val sp =
        overlapping.firstOrNull()?.index
            ?: periods.minByOrNull { kotlin.math.abs(Duration.between(it.start, start).toMinutes()) }?.index
            ?: periods.first().index
    val ep =
        overlapping.lastOrNull()?.index?.coerceAtLeast(sp)
            ?: periods.minByOrNull { kotlin.math.abs(Duration.between(it.end, end).toMinutes()) }?.index?.coerceAtLeast(sp)
            ?: sp
    val startP = periods.firstOrNull { it.index == sp }
    val endP = periods.firstOrNull { it.index == ep }
    val exactMatch = startP?.start == start && endP?.end == end
    return ShiftPeriodMatch(
        startPeriod = sp,
        endPeriod = ep,
        startTime = if (exactMatch) null else start,
        endTime = if (exactMatch) null else end,
    )
}

@Composable
private fun priorityColor(p: Int): Color = MintTheme.colors.priorityColor(p) ?: MaterialTheme.colorScheme.outline

private val TAG_FORBIDDEN_CHARS = Regex("[\\s#@!！，,。.？?]+")

/** 规范化单个标签：去空白与前导 `@`，剔除 QuickAdd 语法分隔符，空则忽略。 */
internal fun normalizeTag(raw: String): String? {
    val stripped =
        raw
            .trim()
            .trimStart('@')
            .trimEnd('，', ',', '。', '.', '？', '?')
            .trim()
    if (stripped.isEmpty()) return null
    val cleaned = stripped.replace(TAG_FORBIDDEN_CHARS, "")
    return cleaned.ifEmpty { null }
}

/** 追加规范化标签并按大小写不敏感去重。 */
internal fun appendTagIfAbsent(
    current: List<String>,
    raw: String,
): List<String> {
    val normalized = normalizeTag(raw) ?: return current
    if (current.any { it.equals(normalized, ignoreCase = true) }) return current
    return current + normalized
}

/** 切换标签选中态（大小写不敏感匹配）。 */
internal fun toggleTag(
    current: List<String>,
    tag: String,
): List<String> {
    val normalized = normalizeTag(tag) ?: return current
    return if (current.any { it.equals(normalized, ignoreCase = true) }) {
        current.filterNot { it.equals(normalized, ignoreCase = true) }
    } else {
        current + normalized
    }
}

internal fun normalizeTagList(raw: List<String>): List<String> = raw.fold(emptyList()) { acc, item -> appendTagIfAbsent(acc, item) }

/** 保存时剥离自动生效的日期 / 时间 / 提醒令牌；若剥离后正文为空则保留原文，保证仍可保存。 */
internal fun resolveCommittedTitle(
    rawText: String,
    tokens: List<QuickToken>,
    stripWhen: Boolean,
    stripRemind: Boolean,
): String {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty() || tokens.isEmpty() || (!stripWhen && !stripRemind)) return trimmed
    val stripKinds =
        buildSet {
            if (stripWhen) {
                add(QuickTokenKind.DATE)
                add(QuickTokenKind.TIME)
            }
            if (stripRemind) {
                add(QuickTokenKind.REMIND)
            }
        }
    val stripped = rewriteQuickField(rawText, tokens, stripKinds, null).text.trim()
    return stripped.ifEmpty { trimmed }
}

@Composable
private fun ActiveTagChips(
    tags: List<String>,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        tags.forEach { tag ->
            val removeDesc = stringResource(R.string.todo_edit_remove_tag_desc, tag)
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(CircleShape)
                    .mintClickable(pressedScale = 0.96f, role = Role.Button) { onRemove(tag) }
                    .semantics { contentDescription = removeDesc },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = scheme.secondaryContainer.copy(alpha = 0.72f),
                    contentColor = scheme.onSecondaryContainer,
                ) {
                    Row(
                        Modifier
                            .heightIn(min = 32.dp)
                            .padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "@$tag",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Rounded.Close,
                            null,
                            tint = scheme.onSecondaryContainer.copy(alpha = 0.72f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}
