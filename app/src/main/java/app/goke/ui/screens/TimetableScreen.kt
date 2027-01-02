package app.goke.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.advanced.SyncDiffPreview
import app.goke.core.agenda.Agenda
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.PreviewConflict
import app.goke.core.agenda.SyncDiffEntry
import app.goke.core.agenda.TimetableCell
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.change.apply
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Course
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.PeriodTime
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CancelledCourseOccurrence
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.recurrence.TaskExpander
import app.goke.core.time.CourseProgress
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.TimePhase
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.data.Settings
import app.goke.data.TimetableCardStyle
import app.goke.share.Sharing
import app.goke.share.resolveBoxSelectedDays
import app.goke.share.resolveCourseDragTargetDay
import app.goke.share.resolveTimetableVisibleDays
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalRecompositionCounter
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.CourseProgressAxis
import app.goke.ui.components.CourseSheet
import app.goke.ui.components.DayOverrideSheet
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.LiquidGlassStyle
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintOverflowMenu
import app.goke.ui.components.NavClearance
import app.goke.ui.components.NavListInset
import app.goke.ui.components.NavRow
import app.goke.ui.components.ReschedulePrefill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TaskRow
import app.goke.ui.components.TimetableDiffSheet
import app.goke.ui.components.TimetableWallpaperLayer
import app.goke.ui.components.TonalIconBadge
import app.goke.ui.components.WeekScrubberBar
import app.goke.ui.components.courseMutedBg
import app.goke.ui.components.courseProgressBackground
import app.goke.ui.components.effectiveCornerRadius
import app.goke.ui.components.mintClickable
import app.goke.ui.components.mintPressable
import app.goke.ui.components.outerInset
import app.goke.ui.components.parcelCode
import app.goke.ui.components.rememberCourseProgressFg
import app.goke.ui.components.resolveCourseCardPalette
import app.goke.ui.components.resolveTextStyles
import app.goke.ui.components.verticalInset
import app.goke.ui.dueLabel
import app.goke.ui.formatRooms
import app.goke.ui.hm
import app.goke.ui.icons.CalendarMonth
import app.goke.ui.icons.CalendarToday
import app.goke.ui.icons.CalendarViewWeek
import app.goke.ui.icons.Cloud
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.GridView
import app.goke.ui.icons.Image
import app.goke.ui.icons.Inventory2
import app.goke.ui.icons.IosImport
import app.goke.ui.icons.IosShare
import app.goke.ui.icons.Link
import app.goke.ui.icons.Schedule
import app.goke.ui.icons.School
import app.goke.ui.icons.StickyNote2
import app.goke.ui.icons.SwapHoriz
import app.goke.ui.icons.Tune
import app.goke.ui.icons.UploadFile
import app.goke.ui.liveSnapshot
import app.goke.ui.monthDayWeekday
import app.goke.ui.peek
import app.goke.ui.reduceMotion
import app.goke.ui.rememberNowGatedState
import app.goke.ui.rememberTimeBoundaryEpoch
import app.goke.ui.rememberTodayGated
import app.goke.ui.settingsState
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.MintColors
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val BaseTimeColW = 34.dp
private val BaseRowH = 60.dp
private val GroupGap = 14.dp
private val HeaderH = 46.dp

/** 并排分道时每道至少要这么宽（两个 11sp 汉字 + 内边距），再窄就不并排了。 */
private val MinLaneW = 30.dp

/** 叠放时最多在背面露出两层卡片（加正面共 3 层）。 */
private const val MAX_STACK_BACK_LAYERS = 2

/** 叠放正面卡稍微左移，保持完整列宽（零宽度牺牲）同时让背面层自然向右下方错位。 */
private val StackFrontShiftX = 1.dp

/** 计算叠放背面第 [depth] 层相对正面卡左上角的 3D 偏移 `(dx, dy)`。 */
internal fun stackPeekOffset(
    depth: Int,
    maxDepth: Int,
): Pair<Dp, Dp> =
    if (maxDepth <= 1) {
        3.dp to 2.5.dp
    } else {
        when {
            depth <= 1 -> 2.dp to 2.dp
            else -> 3.5.dp to 3.5.dp
        }
    }

private val BlockOuterInset = 1.5.dp
private val NowBarOuterInset = 3.dp
private val HeaderDayShape = RoundedCornerShape(14.dp)
private val StickyTabShape = RoundedCornerShape(6.dp)

private val BoundariesAbove9 = listOf(4, 9)
private val BoundariesAbove4 = listOf(4)

private fun groupBoundaries(periodCount: Int): List<Int> =
    when {
        periodCount > 9 -> BoundariesAbove9
        periodCount > 4 -> BoundariesAbove4
        else -> emptyList()
    }

private fun calcPeriodTop(
    p: Int,
    periodCount: Int,
    rowH: Dp = BaseRowH,
): Dp {
    var gaps = 0
    if (periodCount > 4 && p > 4) gaps++
    if (periodCount > 9 && p > 9) gaps++
    return rowH * (p - 1) + GroupGap * gaps
}

/**
 * 将当日时刻 [time] 映射到课表纵轴位置（单位 Dp）：
 * 节次内线性插值；课间与午/晚休大间隙按间隔线性插值；早于第一节开始或晚于最后一节结束返回 `null`。
 */
internal fun calcTimetableNowY(
    periods: List<PeriodTime>,
    time: LocalTime,
    rowH: Dp = BaseRowH,
): Dp? {
    val n = periods.size
    if (n == 0) return null
    val ordered =
        if (periods.zipWithNext().all { (a, b) -> a.index <= b.index }) {
            periods
        } else {
            periods.sortedBy { it.index }
        }
    val first = ordered.first()
    val last = ordered.last()
    if (time.isBefore(first.start) || time.isAfter(last.end)) return null
    for (i in ordered.indices) {
        val p = ordered[i]
        val rowTop = calcPeriodTop(p.index, n, rowH)
        if (!time.isBefore(p.start) && !time.isAfter(p.end)) {
            val totalSec = ChronoUnit.SECONDS.between(p.start, p.end).coerceAtLeast(1L)
            val elapsedSec = ChronoUnit.SECONDS.between(p.start, time).coerceIn(0L, totalSec)
            return rowTop + rowH * (elapsedSec.toFloat() / totalSec.toFloat())
        }
        if (i + 1 < n) {
            val next = ordered[i + 1]
            if (time.isAfter(p.end) && time.isBefore(next.start)) {
                val gapStart = rowTop + rowH
                val gapEnd = calcPeriodTop(next.index, n, rowH)
                if (gapEnd <= gapStart) return gapStart
                val gapTotal = ChronoUnit.SECONDS.between(p.end, next.start).coerceAtLeast(1L)
                val gapElapsed = ChronoUnit.SECONDS.between(p.end, time).coerceIn(0L, gapTotal)
                return gapStart + (gapEnd - gapStart) * (gapElapsed.toFloat() / gapTotal.toFloat())
            }
        }
    }
    return null
}

internal data class NowBarBlock(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadius: Float,
    val stackedFront: Boolean = false,
)

/**
 * 计算今日当前时间横条在纵坐标 [y] 处的起止横坐标：
 * 空白区域维持列内默认起止 [defaultStartX]..[defaultEndX]；
 * 若横条落入卡片上下圆角带内，则沿内缩 [edgeInset] 的同心圆角收窄端点，避免横条穿出圆角。
 */
internal fun calcTimetableNowBarSpan(
    defaultStartX: Float,
    defaultEndX: Float,
    y: Float,
    edgeInset: Float,
    blocks: List<NowBarBlock>,
): Pair<Float, Float> {
    var leftBound: Float? = null
    var rightBound: Float? = null
    for (b in blocks) {
        if (y < b.top || y > b.bottom) continue
        val w = b.right - b.left
        val h = b.bottom - b.top
        if (w <= 0f || h <= 0f) continue
        val r = minOf(b.cornerRadius, w * 0.5f, h * 0.5f)
        val inset = edgeInset.coerceAtMost(r)
        val rInner = (r - inset).coerceAtLeast(0f)
        val dy =
            when {
                y < b.top + r -> b.top + r - y
                y > b.bottom - r -> y - (b.bottom - r)
                else -> 0f
            }
        val dxInner = if (dy < rInner) sqrt(rInner * rInner - dy * dy) else 0f
        val innerLeft = b.left + r - dxInner
        val innerRight = b.right - r + dxInner
        if (b.left <= defaultStartX) {
            leftBound = if (leftBound == null) innerLeft else minOf(leftBound, innerLeft)
        }
        if (b.right >= defaultEndX || b.stackedFront) {
            rightBound = if (rightBound == null) innerRight else maxOf(rightBound, innerRight)
        }
    }
    val startX = (leftBound?.let { maxOf(defaultStartX, it) } ?: defaultStartX).coerceAtMost(defaultEndX)
    val endX = (rightBound?.let { minOf(defaultEndX, it) } ?: defaultEndX).coerceIn(startX, defaultEndX)
    return startX to endX
}

private data class TimetableTopBarLayout(
    val compact: Boolean,
    val actionSlots: Int,
) {
    val startPadding = if (compact) 12.dp else 16.dp
    val endPadding = if (compact) 4.dp else 8.dp
    val gap = if (compact) 6.dp else 8.dp
    val pillPadding = if (compact) 8.dp else 10.dp
}

@Composable
fun TimetableScreen(renderWallpaper: Boolean = true) {
    LocalRecompositionCounter.current?.invoke("TimetableScreen")
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val snap = liveSnapshot()
    val settings = settingsState()
    // now 走门控延迟状态：隐藏 Tab 不养 30 秒后台协程；仅本周叶节点消费 now，根作用域与非本周网格不随 30 秒心跳重组
    val nowState = rememberNowGatedState()
    val today by rememberTodayGated(nowState)
    val adv by app.advanced.state.collectAsStateWithLifecycle()
    val jxfwAdapter by app.jxfwStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(jxfwAdapter) {
        if (jxfwAdapter != null || withContext(Dispatchers.IO) { app.hasPersistedJxfwUser() }) {
            withContext(Dispatchers.IO) { app.jxfw.hydrate() }
        }
    }
    val jxfwLoggedIn =
        jxfwAdapter
            ?.state
            ?.collectAsStateWithLifecycle()
            ?.value
            ?.loggedIn == true
    val primarySem = snap.currentSemester
    var viewedSemesterId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(viewedSemesterId, snap.semesters) {
        val currentViewed = viewedSemesterId ?: return@LaunchedEffect
        if (snap.semesters.none { it.id == currentViewed && it.deletedAt == null }) {
            viewedSemesterId = null
        }
    }
    LaunchedEffect(nav.pendingSemesterId, snap.semesters, primarySem?.id) {
        val targetId = nav.pendingSemesterId ?: return@LaunchedEffect
        if (snap.semesters.any { it.id == targetId && it.deletedAt == null }) {
            viewedSemesterId = if (primarySem != null && targetId == primarySem.id) null else targetId
            nav.pendingSemesterId = null
        }
    }
    // 「在课表上预览」：把 Dry Run 变更集应用到快照副本上，或叠加教务同步后的只读变更对比；
    // 无主学期时预览快照可能自动创建学期，先计算用于兜底
    val fallbackPreviewCs = if (adv.previewOnTimetable) adv.changeSet else null
    val fallbackAfterSnap = remember(fallbackPreviewCs, snap) { fallbackPreviewCs?.let { snap.apply(it, 0).live() } }
    val sem =
        viewedSemesterId?.let { id -> snap.semesters.firstOrNull { it.id == id && it.deletedAt == null } }
            ?: primarySem
            ?: fallbackAfterSnap?.currentSemester
            ?: snap.semesters.firstOrNull { it.deletedAt == null }
    // 还没建学期：保留 64dp 头部骨架，给一个入口引导去课表设置
    if (sem == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.tab_timetable), style = MaterialTheme.typography.titleLarge)
                }
            }
            TimetableEmptyImportHub(
                loggedIn = jxfwLoggedIn,
                onImportJxfw = { nav.push(Route.Jxfw()) },
                onImportShare = { nav.push(Route.ShareImport()) },
                onImportFile = { nav.push(Route.Import(null)) },
                onCreateSemester = { nav.push(Route.EditTimetable()) },
            )
        }
        return
    }
    val isViewingPrimary = primarySem != null && sem.id == primarySem.id
    val isViewingReference = sem.isReference
    val cal = remember(sem) { SemesterCalendar(sem) }
    val periods = remember(sem) { sem.periods.sortedBy { it.index } }
    val currentWeek = cal.weekOf(today)
    val startPage = (currentWeek.coerceIn(1, sem.totalWeeks)) - 1
    val pager = rememberPagerState(initialPage = startPage, pageCount = { sem.totalWeeks })
    val pagerSpec = MintTheme.spec<Float>()
    var lastSemId by remember { mutableStateOf(sem.id) }
    LaunchedEffect(sem.id) {
        if (sem.id != lastSemId) {
            lastSemId = sem.id
            if (nav.pendingCourseId == null) {
                pager.scrollToPage(startPage)
            }
        }
    }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var selected by remember { mutableStateOf<TimetableCell?>(null) }
    // 调课「课表选位」模式：选定课程后翻周点击目标格，自动带入周/星期/节次进入调课确认面板
    var pickingRescheduleFor by remember { mutableStateOf<CourseOccurrence?>(null) }
    var reschedulePrefill by remember { mutableStateOf<ReschedulePrefill?>(null) }
    // 多周卡片拖拽确认
    var pendingCourseDrag by remember { mutableStateOf<CourseDragPending?>(null) }
    BackHandler(enabled = LocalTabVisible.current.value && pickingRescheduleFor != null) { pickingRescheduleFor = null }
    // 同一时段多条安排：先列出让人挑，再进各自的详情
    var slotPick by remember { mutableStateOf<SlotPick?>(null) }
    var parcelSheet by remember { mutableStateOf<Pair<LocalDate, List<Task>>?>(null) }
    var selectedCancelled by remember { mutableStateOf<CancelledCourseOccurrence?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showShiftImport by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var showQuickSettingsSheet by remember { mutableStateOf(false) }
    var showDayOverrideSheet by remember { mutableStateOf(false) }
    var dayOverrideInitialDate by remember { mutableStateOf<LocalDate?>(null) }
    var showWeekPicker by remember { mutableStateOf(false) }
    var showSwitcherSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var emptyBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val hasSemesterCourses = remember(snap.courses, sem.id) { snap.courses.any { it.semesterId == sem.id && it.deletedAt == null } }

    // 启动后延迟开放预加载：初始为 0 避免冷/温启同步测量相邻周导致 TTID 回退；仅在可见且非省电模式下切为 1
    val tabVisible = LocalTabVisible.current.value
    val powerSaveMode = LocalPowerSaveMode.current
    var beyondViewport by remember { mutableIntStateOf(0) }
    LaunchedEffect(tabVisible, powerSaveMode) {
        if (!tabVisible || powerSaveMode) {
            beyondViewport = 0
        } else {
            delay(600L)
            beyondViewport = 1
        }
    }
    LocalRecompositionCounter.current?.invoke("TimetableBeyondViewport:$beyondViewport")

    // 「在课表上预览」：把 Dry Run 变更集应用到快照副本上，或叠加教务同步后的只读变更对比（参考课表屏蔽主课表专属覆盖层）
    val previewCs = if (!isViewingReference && adv.previewOnTimetable) adv.changeSet else null
    val syncDiff =
        if (previewCs == null) {
            adv.syncDiffPreview?.takeIf { preview ->
                (preview.semesterId == null && isViewingPrimary) || preview.semesterId == sem.id
            }
        } else {
            null
        }
    val afterSnap = remember(previewCs, snap) { previewCs?.let { snap.apply(it, 0).live() } }
    var showSyncDiffList by remember { mutableStateOf(false) }
    var highlightDiffTarget by remember { mutableStateOf<Pair<SyncDiffEntry, Long>?>(null) }
    LaunchedEffect(highlightDiffTarget) {
        if (highlightDiffTarget != null) {
            delay(500L)
            highlightDiffTarget = null
        }
    }
    BackHandler(enabled = LocalTabVisible.current.value && syncDiff != null && !showSyncDiffList) {
        highlightDiffTarget = null
        app.advanced.clearSyncDiffPreview()
    }
    val diffBefore = syncDiff?.before ?: snap
    val diffAfter = syncDiff?.after ?: afterSnap
    val previewConflicts =
        remember(snap, afterSnap) {
            if (afterSnap != null) TimetableDiff.previewConflicts(snap, afterSnap) else emptyList()
        }

    val viewedWeek = pager.currentPage + 1
    val restoreCancelled: (CancelledCourseOccurrence) -> Unit = { item ->
        val cs =
            ChangeSet(
                Ids.next(),
                resources.getString(R.string.restore_class_desc, item.course.name),
                Source.MANUAL,
                System.currentTimeMillis(),
                listOf(Change.Remove(item.exception)),
            )
        actions.commit(cs, resources.getString(R.string.restore_class_toast))
    }

    // 抽屉展开时隐藏底栏与撤销条，避免与应用内轻量抽屉重叠
    val sheetOpen =
        selected != null ||
            slotPick != null ||
            parcelSheet != null ||
            reschedulePrefill != null ||
            showImportSheet ||
            showExportSheet ||
            showQuickSettingsSheet ||
            showDayOverrideSheet ||
            showWeekPicker ||
            showSwitcherSheet ||
            showSyncDiffList ||
            selectedCancelled != null
    DisposableEffect(sheetOpen) {
        if (sheetOpen) nav.composerOpen = true
        onDispose { if (sheetOpen) nav.composerOpen = false }
    }

    // 缓存每周的课表差异与待办块，避免翻周与预加载时重复全学期计算
    val weekDiffCache = remember(diffBefore, diffAfter, sem.id) { mutableMapOf<Int, List<TimetableCell>>() }
    val listColor = remember(snap) { snap.lists.associate { it.id to it.colorIndex } }
    val weekBlocksCache = remember(snap, listColor, sem) { mutableMapOf<Int, List<BlockRow>>() }
    val occurrenceBoundaries =
        remember(snap.tasks, snap.courses, snap.exceptions, sem, today) {
            val hasNextClassTask =
                snap.tasks.any { t ->
                    t.deletedAt == null &&
                        t.parentId == null &&
                        !t.done &&
                        t.courseId != null &&
                        t.courseWeek == null &&
                        (t.dueBeforeNextClass || (t.due == null && t.blockStart == null))
                }
            if (hasNextClassTask) {
                CourseExpander
                    .occurrences(sem, snap.courses, snap.exceptions, today, today)
                    .map { it.start }
                    .distinct()
            } else {
                emptyList()
            }
        }
    val occurrenceEpoch by rememberTimeBoundaryEpoch(nowState = nowState, inclusiveBoundaries = occurrenceBoundaries)
    val courseTodoCounts =
        remember(snap, sem, today, occurrenceEpoch, isViewingReference) {
            if (isViewingReference) {
                emptyMap()
            } else {
                val courseIndex =
                    if (sem == snap.currentSemester) {
                        snap.courseOccurrenceIndex
                    } else {
                        CourseOccurrenceIndex(sem, snap.courses, snap.exceptions)
                    }
                TaskLogic.occurrenceCounts(snap.tasks, courseIndex, nowState.peek())
            }
        }

    // 预览开启时跳到第一个有变化的周
    val reduce = reduceMotion()
    LaunchedEffect(previewCs?.id, syncDiff, reduce) {
        val targetWeek =
            when {
                afterSnap != null -> {
                    (1..sem.totalWeeks).firstOrNull { w -> TimetableDiff.week(snap, afterSnap, w, semesterId = sem.id).any { it.kind != CellKind.NORMAL } }
                }

                syncDiff != null -> {
                    val validWeeks = syncDiff.report.affectedWeeks.filter { it in 1..sem.totalWeeks }
                    when {
                        currentWeek in validWeeks -> {
                            currentWeek
                        }

                        else -> {
                            validWeeks.firstOrNull { it >= currentWeek }
                                ?: validWeeks.firstOrNull()
                                ?: (1..sem.totalWeeks).firstOrNull { w ->
                                    TimetableDiff.week(syncDiff.before, syncDiff.after, w, semesterId = sem.id).any { it.kind != CellKind.NORMAL }
                                }
                        }
                    }
                }

                else -> {
                    null
                }
            }
        if (targetWeek != null) {
            if (reduce) pager.scrollToPage(targetWeek - 1) else pager.animateScrollToPage(targetWeek - 1, animationSpec = pagerSpec)
        }
    }
    // 再次点按「课表」Tab：跳回本周（仅在当前就是课表 Tab 时响应）
    LaunchedEffect(nav.reselect) {
        if (nav.reselect > 0 && nav.tab == Tab.TIMETABLE) {
            if (reduce) pager.scrollToPage(startPage) else pager.animateScrollToPage(startPage, animationSpec = pagerSpec)
        }
    }
    // 冲突面板「去查看」：跳到那一天所在的周并选中它
    LaunchedEffect(nav.focusDate) {
        val d = nav.focusDate ?: return@LaunchedEffect
        val w = cal.weekOf(d)
        if (w in 1..sem.totalWeeks) {
            if (reduce) pager.scrollToPage(w - 1) else pager.animateScrollToPage(w - 1, animationSpec = pagerSpec)
        }
        nav.focusDate = null
    }
    // 深链/实时课程通知点进课程：优先在当前周（其次最近周）打开只读课程详情抽屉，找不到则回退到课程编辑页
    LaunchedEffect(nav.pendingCourseId, nav.pendingSemesterId, sem, snap, primarySem?.id, diffBefore, diffAfter) {
        val courseId = nav.pendingCourseId ?: return@LaunchedEffect
        if (nav.pendingSemesterId != null) return@LaunchedEffect
        val targetCourse = snap.courses.firstOrNull { it.id == courseId && it.deletedAt == null }
        val targetSemId = targetCourse?.semesterId
        if (targetSemId != null && targetSemId != sem.id) {
            val hasLiveTargetSem = snap.semesters.any { it.id == targetSemId && it.deletedAt == null }
            if (hasLiveTargetSem) {
                viewedSemesterId = if (primarySem != null && targetSemId == primarySem.id) null else targetSemId
                return@LaunchedEffect
            }
        }
        val now = nowState.value
        nav.pendingCourseId = null
        val candidateWeeks = (1..sem.totalWeeks).sortedBy { w -> kotlin.math.abs(w - currentWeek) }
        var targetWeek = -1
        var targetCell: TimetableCell? = null
        for (w in candidateWeeks) {
            val weekCells = weekDiffCache.getOrPut(w) { TimetableDiff.week(diffBefore, diffAfter, w, semesterId = sem.id) }
            val matches = weekCells.filter { it.occ.course.id == courseId && it.kind != CellKind.REMOVED }
            if (matches.isNotEmpty()) {
                targetWeek = w
                targetCell =
                    matches.firstOrNull { it.occ.date == today && !now.isAfter(it.occ.end) }
                        ?: matches.firstOrNull { it.occ.date == today }
                        ?: matches.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(today, it.occ.date)) }
                break
            }
        }
        if (targetCell != null && targetWeek in 1..sem.totalWeeks) {
            if (pager.currentPage != targetWeek - 1) {
                pager.scrollToPage(targetWeek - 1)
            }
            selected = targetCell
        } else {
            nav.push(Route.CourseEdit(id = courseId))
        }
    }

    val slideSpec = MintTheme.spec<IntOffset>()
    val fadeSpec = MintTheme.effects<Float>()
    // 宽度测量提到最外层：首帧直接取窗口容器像素宽度（兜底 displayMetrics.widthPixels），
    // 容器实测后同步更新，供顶栏窄屏自适应与每页 WeekGrid 共用，彻底摆脱 BoxWithConstraints 子组合
    val density = LocalDensity.current
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val fallbackWidth =
        with(density) {
            val widthPx = if (windowWidthPx > 0) windowWidthPx else resources.displayMetrics.widthPixels
            widthPx.coerceAtLeast(0).toDp()
        }
    var measuredWidthPx by remember { mutableIntStateOf(0) }
    val containerWidth = if (measuredWidthPx > 0) with(density) { measuredWidthPx.toDp() } else fallbackWidth
    val hasWallpaper = settings.timetableCardStyle.hasWallpaper
    val backToThisWeekDesc = stringResource(R.string.back_to_this_week)
    val shortBackLabel = stringResource(R.string.back_to_this_week_short)
    val weekStyle = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
    val dateStyle = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    val backStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
    // 按等宽数字的最长周次、日期范围和返回按钮预留空间，翻周时右侧操作保持原位。
    val weekSample = stringResource(R.string.week_n, sem.totalWeeks)
    val dateSample = stringResource(R.string.fmt_range_md, 12, 24, 12, 30)
    val measurer = rememberTextMeasurer()
    val topBarLayout =
        remember(containerWidth, measurer, weekSample, dateSample, weekStyle, dateStyle, backStyle, backToThisWeekDesc, shortBackLabel) {
            with(density) {
                val weekWidth = measurer.measure(weekSample, weekStyle).size.width + 2.dp.roundToPx() + 18.dp.roundToPx() + 4.dp.roundToPx()
                val titleWidth = maxOf(weekWidth, measurer.measure(dateSample, dateStyle).size.width)

                fun layout(compact: Boolean): TimetableTopBarLayout {
                    val bar = TimetableTopBarLayout(compact, 0)
                    val label = if (compact) shortBackLabel else backToThisWeekDesc
                    val pillWidth = measurer.measure(label, backStyle).size.width + 2 * bar.pillPadding.roundToPx()
                    val available = containerWidth.roundToPx() - bar.startPadding.roundToPx() - bar.endPadding.roundToPx() - bar.gap.roundToPx()
                    return bar.copy(actionSlots = (available - titleWidth - pillWidth) / 48.dp.roundToPx())
                }
                layout(compact = false).takeIf { it.actionSlots >= 4 } ?: layout(compact = true)
            }
        }
    val actionSlots = topBarLayout.actionSlots
    val canReturn = syncDiff == null && viewedWeek != currentWeek && currentWeek in 1..sem.totalWeeks
    val returnToWeek: () -> Unit = {
        scope.launch {
            if (reduce) {
                pager.scrollToPage(currentWeek - 1)
            } else {
                pager.animateScrollToPage(currentWeek - 1, animationSpec = pagerSpec)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (renderWallpaper && hasWallpaper) {
            TimetableWallpaperLayer(
                style = settings.timetableCardStyle,
                blurDp = settings.timetableWallpaperBlurDp.coerceIn(0f, 36f).dp,
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .onSizeChanged { measuredWidthPx = it.width },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(start = topBarLayout.startPadding, end = topBarLayout.endPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(topBarLayout.gap),
                ) {
                    val weekChevronRotation by animateFloatAsState(
                        targetValue = if (showWeekPicker) 180f else 0f,
                        animationSpec = MintTheme.spec(),
                        label = "week-picker-chevron",
                    )
                    AnimatedContent(
                        targetState = pager.currentPage,
                        modifier = Modifier.weight(1f, fill = false),
                        transitionSpec = {
                            val sign = if (targetState > initialState) 1 else -1
                            (
                                (slideInVertically(slideSpec) { sign * it / 2 } + fadeIn(fadeSpec)) togetherWith
                                    (slideOutVertically(slideSpec) { -sign * it / 2 } + fadeOut(fadeSpec))
                            ).using(null)
                        },
                        label = "week-title",
                    ) { p ->
                        Column {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .mintClickable(pressedScale = 0.97f, role = Role.Button) { showWeekPicker = true }
                                    .padding(end = 4.dp, top = 1.dp, bottom = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    stringResource(R.string.week_n, p + 1),
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = weekStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    Icons.Rounded.ExpandMore,
                                    contentDescription = stringResource(R.string.timetable_pick_week),
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f),
                                    modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = weekChevronRotation },
                                )
                            }
                            Text(
                                stringResource(R.string.fmt_range_md, cal.weekStart(p + 1).monthValue, cal.weekStart(p + 1).dayOfMonth, cal.weekEnd(p + 1).monthValue, cal.weekEnd(p + 1).dayOfMonth),
                                style = dateStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = canReturn && actionSlots >= 1,
                        enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                        exit = fadeOut(MintTheme.effects()) + shrinkHorizontally(MintTheme.spec()),
                    ) {
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .semantics {
                                    if (topBarLayout.compact) contentDescription = backToThisWeekDesc
                                }.mintClickable(pressedScale = 0.96f, role = Role.Button) { returnToWeek() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .heightIn(min = 32.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (hasWallpaper && LocalLiquidGlassEnabled.current) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f)
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                    ).padding(horizontal = topBarLayout.pillPadding, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (topBarLayout.compact) shortBackLabel else backToThisWeekDesc,
                                    style = backStyle,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                MintContentSwap(
                    targetState = syncDiff != null,
                    animateSize = true,
                    contentAlignment = Alignment.CenterEnd,
                    label = "timetable-topbar-actions",
                ) { inSyncDiff ->
                    if (inSyncDiff) {
                        FilledTonalButton(
                            onClick = {
                                highlightDiffTarget = null
                                app.advanced.clearSyncDiffPreview()
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Text(stringResource(R.string.sync_diff_done_action), maxLines = 1)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (actionSlots >= 7) {
                                IconButton(onClick = { nav.openGlobalSearch() }) { Icon(Icons.Rounded.Search, stringResource(R.string.global_search_open)) }
                                IconButton(onClick = { showSwitcherSheet = true }) { Icon(Icons.Rounded.SwapHoriz, stringResource(R.string.timetable_switcher_title)) }
                                IconButton(onClick = { nav.push(Route.CourseEdit(null, semesterId = sem.id)) }) { Icon(Icons.Rounded.Add, stringResource(R.string.new_course)) }
                                IconButton(onClick = { showImportSheet = true }) { Icon(Icons.Rounded.IosImport, stringResource(R.string.timetable_import_sheet_title)) }
                                IconButton(onClick = { showExportSheet = true }) { Icon(Icons.Rounded.IosShare, stringResource(R.string.timetable_export_sheet_title)) }
                                IconButton(
                                    onClick = {
                                        dayOverrideInitialDate = null
                                        showDayOverrideSheet = true
                                    },
                                ) { Icon(Icons.Rounded.DateRange, stringResource(R.string.day_override_menu_title)) }
                                IconButton(onClick = { showQuickSettingsSheet = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.timetable_quick_settings)) }
                            } else {
                                if (actionSlots >= 2) {
                                    IconButton(onClick = { nav.openGlobalSearch() }) { Icon(Icons.Rounded.Search, stringResource(R.string.global_search_open)) }
                                }
                                if (actionSlots >= 3) {
                                    IconButton(onClick = { nav.push(Route.CourseEdit(null, semesterId = sem.id)) }) { Icon(Icons.Rounded.Add, stringResource(R.string.new_course)) }
                                }
                                if (actionSlots >= 4) {
                                    IconButton(onClick = { showQuickSettingsSheet = true }) { Icon(Icons.Rounded.Tune, stringResource(R.string.timetable_quick_settings)) }
                                }
                                Box {
                                    IconButton(onClick = { showMoreMenu = true }) {
                                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options))
                                    }
                                    MintOverflowMenu(
                                        expanded = showMoreMenu,
                                        onDismissRequest = { showMoreMenu = false },
                                    ) {
                                        if (canReturn && actionSlots < 1) {
                                            DropdownMenuItem(
                                                text = { Text(backToThisWeekDesc) },
                                                leadingIcon = { Icon(Icons.Rounded.CalendarToday, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    returnToWeek()
                                                },
                                            )
                                        }
                                        if (actionSlots < 2) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.global_search_open)) },
                                                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    nav.openGlobalSearch()
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_switcher_title)) },
                                            leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                showSwitcherSheet = true
                                            },
                                        )
                                        if (actionSlots < 3) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.new_course)) },
                                                leadingIcon = { Icon(Icons.Rounded.Add, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    nav.push(Route.CourseEdit(null, semesterId = sem.id))
                                                },
                                            )
                                        }
                                        if (actionSlots < 4) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.timetable_quick_settings)) },
                                                leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    showQuickSettingsSheet = true
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.day_override_menu_title)) },
                                            leadingIcon = { Icon(Icons.Rounded.DateRange, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                dayOverrideInitialDate = null
                                                showDayOverrideSheet = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_import_sheet_title)) },
                                            leadingIcon = { Icon(Icons.Rounded.IosImport, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                showImportSheet = true
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.timetable_export_sheet_title)) },
                                            leadingIcon = { Icon(Icons.Rounded.IosShare, null) },
                                            onClick = {
                                                showMoreMenu = false
                                                showExportSheet = true
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !isViewingPrimary,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                TimetableViewingBanner(
                    semester = sem,
                    hasPrimary = primarySem != null,
                    onOpenSwitcher = { showSwitcherSheet = true },
                    onReturnToPrimary = {
                        nav.pendingSemesterId = null
                        viewedSemesterId = null
                    },
                )
            }

            val cachedPreviewCsState = remember { mutableStateOf(previewCs) }
            SideEffect { if (previewCs != null) cachedPreviewCsState.value = previewCs }
            val cachedPreviewCs = previewCs ?: cachedPreviewCsState.value

            AnimatedVisibility(
                visible = previewCs != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
            ) {
                cachedPreviewCs?.let {
                    PreviewBanner(
                        cs = it,
                        conflicts = previewConflicts,
                        personSwitcher = adv.personSwitcher,
                        onJumpToWeek = { targetWeek ->
                            if (previewCs != null && targetWeek in 1..sem.totalWeeks) {
                                scope.launch {
                                    if (reduce) {
                                        pager.scrollToPage(targetWeek - 1)
                                    } else {
                                        pager.animateScrollToPage(targetWeek - 1, animationSpec = pagerSpec)
                                    }
                                }
                            }
                        },
                        onApply = {
                            if (previewCs != null) {
                                app.advanced.apply {
                                    actions.feedback(FeedbackEvent.SUCCESS)
                                    actions.toast(resources.getString(R.string.applied_toast, it.changes.size))
                                }
                            }
                        },
                        onDiscard = {
                            if (previewCs != null) {
                                nav.pendingSemesterId = null
                                app.advanced.discard()
                            }
                        },
                    )
                }
            }

            val cachedSyncDiffState = remember { mutableStateOf(syncDiff) }
            SideEffect { if (syncDiff != null) cachedSyncDiffState.value = syncDiff }
            val cachedSyncDiff = syncDiff ?: cachedSyncDiffState.value

            AnimatedVisibility(
                visible = syncDiff != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
            ) {
                cachedSyncDiff?.let { diff ->
                    SyncDiffStatusStrip(
                        preview = diff,
                        onOpenDetail = {
                            if (syncDiff != null) {
                                showSyncDiffList = true
                            }
                        },
                    )
                }
            }

            val cachedRescheduleForState = remember { mutableStateOf(pickingRescheduleFor) }
            SideEffect { if (pickingRescheduleFor != null) cachedRescheduleForState.value = pickingRescheduleFor }
            val cachedRescheduleFor = pickingRescheduleFor ?: cachedRescheduleForState.value

            AnimatedVisibility(
                visible = pickingRescheduleFor != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
            ) {
                cachedRescheduleFor?.let { occ ->
                    ReschedulePickBanner(
                        courseName = occ.course.name,
                        onCancel = {
                            if (pickingRescheduleFor != null) {
                                pickingRescheduleFor = null
                            }
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = !hasSemesterCourses && previewCs == null && !emptyBannerDismissed && !isViewingReference,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                EmptyTimetableBanner(
                    loggedIn = jxfwLoggedIn,
                    onImportJxfw = { nav.push(Route.Jxfw()) },
                    onOpenImportHub = { showImportSheet = true },
                    onDismiss = { emptyBannerDismissed = true },
                )
            }
            AnimatedVisibility(
                visible = !hasSemesterCourses && previewCs == null && (emptyBannerDismissed || isViewingReference),
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
            ) {
                Text(
                    stringResource(R.string.timetable_empty_gesture_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            val gridWidth = containerWidth

            // beyondViewportPageCount：启动后延迟开放预加载，消除切周滑入瞬间一次性组装数十个文本节点导致的卡顿
            HorizontalPager(
                pager,
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                beyondViewportPageCount = beyondViewport,
                key = { it },
            ) { page ->
                val week = page + 1
                val cells =
                    remember(diffBefore, diffAfter, week, sem.id) {
                        weekDiffCache.getOrPut(week) { TimetableDiff.week(diffBefore, diffAfter, week, semesterId = sem.id) }
                    }
                val weekStart = remember(cal, week) { cal.weekStart(week) }
                val weekEnd = remember(cal, week) { cal.weekEnd(week) }
                // 重复的待办按周展开：同一时间块每周都画（结束日到了就停）；参考课表不叠加个人待办与快递
                val blocks =
                    if (isViewingReference) {
                        emptyList()
                    } else {
                        remember(snap, week, listColor, weekStart, weekEnd) {
                            weekBlocksCache.getOrPut(week) {
                                snap.tasks
                                    .filter { t -> t.parentId == null && (t.blockStart ?: t.due) != null }
                                    .flatMap { t ->
                                        val colorIdx = if (t.listId == null && t.isExam) 2 else listColor[t.listId] ?: 1
                                        TaskExpander
                                            .occurrences(t, weekStart, weekEnd)
                                            .mapNotNull { occ ->
                                                val at = occ.blockStart ?: occ.due ?: return@mapNotNull null
                                                val d = at.toLocalDate()
                                                if (d.isBefore(weekStart) || d.isAfter(weekEnd)) return@mapNotNull null
                                                BlockRow(t, colorIdx, at, occ.blockStart != null)
                                            }
                                    }
                            }
                        }
                    }
                // clipToBounds:视差 translationX 会把相邻页的内容拖进本页边缘(右侧露出邻页节次列),按页裁掉
                val pickRescheduleTarget: (CourseOccurrence, Int, Int, Int?) -> Unit = { picking, dow, startPeriod, endPeriod ->
                    val maxP = periods.size.coerceAtLeast(1)
                    val sp = startPeriod.coerceIn(1, maxP)
                    val ep =
                        if (endPeriod != null) {
                            endPeriod.coerceIn(sp, maxP)
                        } else {
                            val span = (picking.endPeriod - picking.startPeriod).coerceAtLeast(0)
                            (sp + span).coerceAtMost(maxP)
                        }
                    reschedulePrefill = ReschedulePrefill(picking, week, dow.coerceIn(1, 7), sp, ep, picking.room)
                    pickingRescheduleFor = null
                }
                val cancelledInPageWeek =
                    remember(sem, snap.courses, snap.exceptions, week) {
                        CourseExpander.cancelledInWeek(sem, snap.courses, snap.exceptions, week)
                    }
                val cancelledGhostItems =
                    remember(cancelledInPageWeek, cells) {
                        cancelledInPageWeek.filter { item ->
                            cells.none { cell ->
                                cell.occ.date.dayOfWeek.value == item.course.dayOfWeek &&
                                    cell.occ.startPeriod <= item.endPeriod &&
                                    cell.occ.endPeriod >= item.startPeriod
                            }
                        }
                    }
                val otherWeekCourses =
                    remember(snap.courses, sem.id, week, cells, cancelledGhostItems, settings.timetableCardStyle.showOtherWeekCourses) {
                        if (!settings.timetableCardStyle.showOtherWeekCourses) {
                            emptyList()
                        } else {
                            snap.courses.filter { c ->
                                c.semesterId == sem.id &&
                                    c.deletedAt == null &&
                                    week !in c.weeks &&
                                    cells.none { cell ->
                                        cell.occ.date.dayOfWeek.value == c.dayOfWeek &&
                                            cell.occ.startPeriod <= c.endPeriod &&
                                            cell.occ.endPeriod >= c.startPeriod
                                    } &&
                                    cancelledGhostItems.none { cancelled ->
                                        cancelled.course.dayOfWeek == c.dayOfWeek &&
                                            cancelled.startPeriod <= c.endPeriod &&
                                            cancelled.endPeriod >= c.startPeriod
                                    }
                            }
                        }
                    }
                val baseShowWeekend = sem.showWeekendOverride ?: settings.showWeekend
                val effectiveShowWeekend =
                    remember(baseShowWeekend, cells) {
                        resolveEffectiveShowWeekend(baseShowWeekend, cells)
                    }
                Box(Modifier.clipToBounds()) {
                    WeekGrid(
                        sem,
                        cal,
                        week,
                        currentWeek,
                        today,
                        if (week == currentWeek) nowState else null,
                        cells,
                        blocks,
                        settings.defaultBlockMinutes,
                        settings.showTeacher,
                        gridWidth,
                        scroll,
                        modifier =
                            Modifier.graphicsLayer {
                                // 滑动视差：偏移符号与旧 calculateCurrentOffsetForPage 相反（相邻页反向平移）
                                val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
                                translationX = off * 12.dp.toPx()
                            },
                        showWeekend = effectiveShowWeekend,
                        weekStartsMonday = settings.weekStartsMonday,
                        periods = periods,
                        cardStyle = settings.timetableCardStyle,
                        otherWeekCourses = otherWeekCourses,
                        cancelledItems = cancelledGhostItems,
                        onCancelledClick = { item ->
                            val picking = pickingRescheduleFor
                            if (picking != null) {
                                pickRescheduleTarget(picking, item.course.dayOfWeek, item.startPeriod, null)
                            } else {
                                selectedCancelled = item
                            }
                        },
                        reschedulePicking = pickingRescheduleFor != null,
                        inPreview = previewCs != null || syncDiff != null,
                        highlightedDiffEntry = highlightDiffTarget?.first,
                        courseTodoCounts = courseTodoCounts,
                        onClick = { cell ->
                            val picking = pickingRescheduleFor
                            if (picking != null) {
                                pickRescheduleTarget(picking, cell.occ.date.dayOfWeek.value, cell.occ.startPeriod, null)
                            } else {
                                selected = cell
                            }
                        },
                        onOpenTask = {
                            nav.openTask(it)
                        },
                        onSlotClick = { entries ->
                            val picking = pickingRescheduleFor
                            val firstCell = entries.firstOrNull()?.cell
                            if (picking != null && firstCell != null) {
                                pickRescheduleTarget(picking, firstCell.occ.date.dayOfWeek.value, firstCell.occ.startPeriod, null)
                            } else {
                                slotPick = SlotPick(entries)
                            }
                        },
                        onAfterHoursClick = { entries ->
                            slotPick = SlotPick(entries, isAfterHours = true)
                        },
                        onParcelClick = { d, list ->
                            parcelSheet = d to list
                        },
                        onDayOverrideClick = { date ->
                            dayOverrideInitialDate = date
                            showDayOverrideSheet = true
                        },
                        onMoveTask = { task, s, m ->
                            val end = s.plusMinutes(m.toLong())
                            actions.commit(
                                Edits.save(
                                    snap,
                                    task.copy(blockStart = s, blockMinutes = m, due = end, dueHasTime = true),
                                    resources.getString(R.string.edit_task_desc, task.title),
                                    System.currentTimeMillis(),
                                ),
                                resources.getString(R.string.edit_task_desc, task.title),
                            )
                        },
                        onMoveCourse = { occ, targetDow, targetStart, targetEnd ->
                            val pending = CourseDragPending(occ, week, targetDow, targetStart, targetEnd)
                            if (occ.course.weeks.size <= 1) {
                                commitCourseDragAllWeeks(ctx, actions, snap, pending)
                            } else {
                                pendingCourseDrag = pending
                            }
                        },
                        onBoxSelect = { days, s, e ->
                            val picking = pickingRescheduleFor
                            if (picking != null) {
                                pickRescheduleTarget(picking, days.last(), s, e)
                            } else {
                                val startP = periods.firstOrNull { it.index == s } ?: return@WeekGrid
                                val endP = periods.firstOrNull { it.index == e } ?: return@WeekGrid
                                val dates = days.map { cal.dateOf(week, it) }
                                val first = dates.firstOrNull() ?: return@WeekGrid
                                nav.push(
                                    Route.TodoEdit(
                                        id = null,
                                        date = first.toString(),
                                        start = first.atTime(startP.start).toString(),
                                        end = first.atTime(endP.end).toString(),
                                        extraDates = dates.drop(1).joinToString(",") { it.toString() }.takeIf { it.isNotEmpty() },
                                    ),
                                )
                            }
                        },
                        onEmptySlotClick = { dow, period ->
                            pickingRescheduleFor?.let { picking ->
                                pickRescheduleTarget(picking, dow, period, null)
                            }
                        },
                    )
                }
            }
        }

        CourseSheet(
            cell = selected,
            prefill = reschedulePrefill,
            sem = sem,
            snap = snap,
            cal = cal,
            nowState = nowState,
            today = today,
            onPickOnGrid = { occ ->
                selected = null
                reschedulePrefill = null
                pickingRescheduleFor = occ
            },
            onJumpToWeek = { targetWeek ->
                if (targetWeek in 1..sem.totalWeeks && targetWeek != pager.currentPage + 1) {
                    scope.launch {
                        if (reduce) {
                            pager.scrollToPage(targetWeek - 1)
                        } else {
                            pager.animateScrollToPage(targetWeek - 1, animationSpec = pagerSpec)
                        }
                    }
                }
            },
            onDismiss = {
                selected = null
                reschedulePrefill = null
            },
        )
        CourseDragConfirmSheet(
            pending = pendingCourseDrag,
            onOnlyThisWeek = { pending ->
                pendingCourseDrag = null
                commitCourseDragThisWeek(ctx, actions, snap, pending)
            },
            onAllWeeks = { pending ->
                pendingCourseDrag = null
                commitCourseDragAllWeeks(ctx, actions, snap, pending)
            },
            onDismiss = { pendingCourseDrag = null },
        )
        TimetableImportSheet(
            visible = showImportSheet,
            loggedIn = jxfwLoggedIn,
            onDismiss = { showImportSheet = false },
            onImportJxfw = {
                showImportSheet = false
                nav.push(Route.Jxfw())
            },
            onImportFile = {
                showImportSheet = false
                nav.push(Route.Import(null, targetSemesterId = sem.id))
            },
            onImportShare = {
                showImportSheet = false
                nav.push(Route.ShareImport(targetSemesterId = sem.id))
            },
            onImportShift = {
                showImportSheet = false
                showShiftImport = true
            },
        )
        if (showShiftImport) ShiftImportSheet(onDismiss = { showShiftImport = false }, targetSemesterId = sem.id)
        TimetableExportSheet(
            visible = showExportSheet,
            onDismiss = { showExportSheet = false },
            snap = snap,
            st = settings,
            week = pager.currentPage + 1,
            semesterId = sem.id,
            onQuickShare = {
                showExportSheet = false
                nav.push(Route.TimetableShare(semesterId = sem.id))
            },
        )
        TimetableQuickSettingsSheet(
            visible = showQuickSettingsSheet,
            settings = settings,
            weekendOverride = sem.showWeekendOverride,
            onToggleWeekend = { v ->
                if (sem.showWeekendOverride != null) {
                    val upd = sem.copy(showWeekendOverride = v)
                    val desc = resources.getString(R.string.edit_semester_desc)
                    actions.commit(Edits.save(snap, upd, desc, System.currentTimeMillis()), desc)
                } else {
                    app.settings.update { it.copy(showWeekend = v) }
                }
            },
            onResetWeekendOverride = {
                if (sem.showWeekendOverride != null) {
                    val upd = sem.copy(showWeekendOverride = null)
                    val desc = resources.getString(R.string.timetable_weekend_reset_toast)
                    actions.commit(Edits.save(snap, upd, desc, System.currentTimeMillis()), desc)
                }
            },
            onToggleTeacher = { v -> app.settings.update { it.copy(showTeacher = v) } },
            onToggleWeekStartsMonday = { v -> app.settings.update { it.copy(weekStartsMonday = v) } },
            onOpenStyle = {
                showQuickSettingsSheet = false
                nav.push(Route.TimetableStyle)
            },
            onOpenPeriods = {
                showQuickSettingsSheet = false
                nav.push(Route.Periods(semesterId = sem.id))
            },
            onOpenEditTimetable = {
                showQuickSettingsSheet = false
                nav.push(Route.EditTimetable(semesterId = sem.id))
            },
            onDismiss = { showQuickSettingsSheet = false },
        )
        val baseShowWeekendSetting = sem.showWeekendOverride ?: settings.showWeekend
        DayOverrideSheet(
            visible = showDayOverrideSheet,
            semester = sem,
            snapshot = snap,
            initialDate =
                dayOverrideInitialDate
                    ?: cal.dateOf((pager.currentPage + 1).coerceIn(1, sem.totalWeeks), today.dayOfWeek.value),
            weekendsHidden = !baseShowWeekendSetting,
            onApply = { override ->
                val updated = sem.copy(dayOverrides = sem.dayOverrides + override)
                val targetDate = override.targetDate
                val desc =
                    if (override.mode == DayScheduleOverrideMode.MOVE && targetDate != null) {
                        resources.getString(
                            R.string.day_override_commit_move_desc,
                            override.sourceDate.toString(),
                            targetDate.toString(),
                        )
                    } else {
                        resources.getString(
                            R.string.day_override_commit_cancel_desc,
                            override.sourceDate.toString(),
                        )
                    }
                actions.commit(
                    Edits.save(snap, updated, desc, System.currentTimeMillis()),
                    resources.getString(R.string.day_override_applied_toast),
                )
            },
            onRevert = { override ->
                val updated = sem.copy(dayOverrides = sem.dayOverrides.filterNot { it.id == override.id })
                val desc =
                    resources.getString(
                        R.string.day_override_commit_revert_desc,
                        override.sourceDate.toString(),
                    )
                actions.commit(
                    Edits.save(snap, updated, desc, System.currentTimeMillis()),
                    resources.getString(R.string.day_override_reverted_toast),
                )
            },
            onDismiss = {
                showDayOverrideSheet = false
                dayOverrideInitialDate = null
            },
        )
        WeekPickerSheet(
            visible = showWeekPicker,
            sem = sem,
            cal = cal,
            selectedWeek = pager.currentPage + 1,
            currentWeek = currentWeek,
            onPreviewWeek = { w ->
                if (w in 1..sem.totalWeeks && w != pager.currentPage + 1) {
                    scope.launch { pager.scrollToPage(w - 1) }
                }
            },
            onSelectWeek = { w ->
                showWeekPicker = false
                if (w in 1..sem.totalWeeks && w != pager.currentPage + 1) {
                    scope.launch {
                        if (reduce) {
                            pager.scrollToPage(w - 1)
                        } else {
                            pager.animateScrollToPage(w - 1, animationSpec = pagerSpec)
                        }
                    }
                }
            },
            onDismiss = { showWeekPicker = false },
        )
        TimetableSwitcherSheet(
            visible = showSwitcherSheet,
            snap = snap,
            primarySemester = primarySem,
            viewedSemester = sem,
            onSelect = { target ->
                nav.pendingSemesterId = null
                viewedSemesterId = if (primarySem != null && target.id == primarySem.id) null else target.id
                showSwitcherSheet = false
            },
            onCreatedAndSelect = { created ->
                nav.pendingSemesterId = null
                viewedSemesterId = if (primarySem != null && created.id == primarySem.id) null else created.id
                showSwitcherSheet = false
            },
            onEditSemester = { target ->
                showSwitcherSheet = false
                nav.push(Route.EditTimetable(semesterId = target.id))
            },
            onDismiss = { showSwitcherSheet = false },
        )
        CancelledGhostSheet(
            item = selectedCancelled,
            onRestore = { item ->
                selectedCancelled = null
                restoreCancelled(item)
            },
            onOpenCourseDetail = { item ->
                selectedCancelled = null
                nav.push(Route.CourseEdit(item.course.id, focusWeek = item.week))
            },
            onAddNewAtSlot = { item ->
                selectedCancelled = null
                nav.push(
                    Route.CourseEdit(
                        id = null,
                        initialDow = item.course.dayOfWeek,
                        initialPeriod = item.startPeriod,
                        initialWeek = item.week,
                        semesterId = sem.id,
                    ),
                )
            },
            onDismiss = { selectedCancelled = null },
        )
        if (showSyncDiffList) {
            val sheetDensity = LocalDensity.current
            syncDiff?.let { diff ->
                TimetableDiffSheet(
                    report = diff.report,
                    onSelectEntry = { entry ->
                        showSyncDiffList = false
                        val validWeeks = entry.weeks.filter { it in 1..sem.totalWeeks }.sorted()
                        val targetWeek =
                            when {
                                currentWeek in validWeeks -> currentWeek
                                else -> validWeeks.firstOrNull { it >= currentWeek } ?: validWeeks.firstOrNull()
                            }
                        val targetCells =
                            targetWeek
                                ?.let { w ->
                                    weekDiffCache.getOrPut(w) { TimetableDiff.week(diff.before, diff.after, w, semesterId = sem.id) }
                                }.orEmpty()
                        val targetCell =
                            targetCells.firstOrNull {
                                it.kind != CellKind.NORMAL &&
                                    (it.occ.course.id == entry.id || it.occ.course.name == entry.courseName)
                            }
                        highlightDiffTarget = entry to System.currentTimeMillis()
                        scope.launch {
                            if (targetWeek != null && targetWeek != pager.currentPage + 1) {
                                if (reduce) {
                                    pager.scrollToPage(targetWeek - 1)
                                } else {
                                    pager.animateScrollToPage(targetWeek - 1, animationSpec = pagerSpec)
                                }
                            }
                            if (targetCell != null) {
                                val fontScale = sheetDensity.fontScale.coerceIn(1f, 1.35f)
                                val rowH = settings.timetableCardStyle.rowHeightDp.dp * fontScale
                                val yDp = calcPeriodTop(targetCell.occ.startPeriod, periods.size, rowH) - rowH
                                val yPx = with(sheetDensity) { yDp.coerceAtLeast(0.dp).toPx().toInt() }
                                if (reduce) scroll.scrollTo(yPx) else scroll.animateScrollTo(yPx)
                            }
                        }
                    },
                    onDismiss = { showSyncDiffList = false },
                )
            }
        }
        SlotSheet(
            slotPick,
            onDismiss = { slotPick = null },
            onOpen = { e ->
                slotPick = null
                e.cell?.let { selected = it }
                e.task?.let { nav.openTask(it.id) }
            },
        )
        ParcelDaySheet(
            dayParcels = parcelSheet,
            snap = snap,
            onDismiss = { parcelSheet = null },
            onOpenTodoTab = {
                parcelSheet = null
                nav.tab = Tab.TODO
            },
            onOpenTask = {
                parcelSheet = null
                nav.openTask(it)
            },
        )
    }
}

@Composable
private fun TimetableEmptyImportHub(
    loggedIn: Boolean,
    onImportJxfw: () -> Unit,
    onImportShare: () -> Unit,
    onImportFile: () -> Unit,
    onCreateSemester: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = NavClearance + 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TonalIconBadge(
            icon = Icons.Rounded.CalendarMonth,
            containerColor = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            size = 48.dp,
            iconSize = 24.dp,
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.timetable_import_hub_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.timetable_import_hub_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        TimetableImportHubChannels(
            loggedIn = loggedIn,
            onImportJxfw = onImportJxfw,
            onImportShare = onImportShare,
            onImportFile = onImportFile,
            onCreateSemester = onCreateSemester,
            onImportShift = null,
        )
    }
}

@Composable
private fun TimetableImportHubChannels(
    loggedIn: Boolean,
    onImportJxfw: () -> Unit,
    onImportShare: () -> Unit,
    onImportFile: () -> Unit,
    onCreateSemester: (() -> Unit)?,
    onImportShift: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExpressiveHeroCard(
            containerColor = scheme.primary,
            onClick = onImportJxfw,
            contentPadding = PaddingValues(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                TonalIconBadge(
                    icon = Icons.Rounded.School,
                    containerColor = scheme.onPrimary.copy(alpha = 0.16f),
                    contentColor = scheme.onPrimary,
                    size = 40.dp,
                    iconSize = 22.dp,
                    shape = RoundedCornerShape(12.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(if (loggedIn) R.string.timetable_sync_jxfw_hub else R.string.import_jw),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onPrimary,
                    )
                    Text(
                        stringResource(R.string.timetable_import_hub_jxfw_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onPrimary.copy(alpha = 0.88f),
                    )
                }
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = scheme.onPrimary.copy(alpha = 0.9f),
                )
            }
        }

        ExpressiveGroup {
            item {
                NavRow(
                    title = stringResource(R.string.timetable_import_share),
                    subtitle = stringResource(R.string.timetable_import_hub_share_desc),
                    icon = Icons.Rounded.Link,
                    iconContainerColor = scheme.primaryContainer,
                    iconTint = scheme.onPrimaryContainer,
                    onClick = onImportShare,
                )
            }
            item {
                NavRow(
                    title = stringResource(R.string.timetable_import_file),
                    subtitle = stringResource(R.string.timetable_import_hub_file_desc),
                    icon = Icons.Rounded.UploadFile,
                    iconContainerColor = scheme.primaryContainer,
                    iconTint = scheme.onPrimaryContainer,
                    onClick = onImportFile,
                )
            }
            if (onCreateSemester != null) {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_import_hub_manual_title),
                        subtitle = stringResource(R.string.timetable_import_hub_manual_desc),
                        icon = Icons.Rounded.CalendarToday,
                        iconContainerColor = scheme.primaryContainer,
                        iconTint = scheme.onPrimaryContainer,
                        onClick = onCreateSemester,
                    )
                }
            }
            if (onImportShift != null) {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_import_shift),
                        subtitle = stringResource(R.string.timetable_import_hub_shift_desc),
                        icon = Icons.Rounded.Schedule,
                        iconContainerColor = scheme.primaryContainer,
                        iconTint = scheme.onPrimaryContainer,
                        onClick = onImportShift,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyTimetableBanner(
    loggedIn: Boolean,
    onImportJxfw: () -> Unit,
    onOpenImportHub: () -> Unit,
    onDismiss: () -> Unit,
) {
    MintCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        glass = true,
        glassStyle = LiquidGlassStyle.Clear,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.timetable_empty_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.timetable_empty_gesture_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImportJxfw, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (loggedIn) R.string.timetable_sync_jxfw else R.string.timetable_import_jxfw))
            }
            FilledTonalButton(onClick = onOpenImportHub, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.timetable_import_more_channels))
            }
        }
    }
}

@Composable
private fun ParcelDaySheet(
    dayParcels: Pair<LocalDate, List<Task>>?,
    snap: Snapshot,
    onDismiss: () -> Unit,
    onOpenTodoTab: () -> Unit,
    onOpenTask: (String) -> Unit,
) {
    val active = dayParcels ?: return
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val now = remember { LocalDateTime.now() }
    val liveTasks =
        remember(active, snap) {
            val (d, list) = active
            val ids = list.map { it.id }.toSet()
            d to snap.tasks.filter { it.id in ids && !it.done && it.deletedAt == null }
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        val (date, parcels) = liveTasks
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.parcel_pickup_section), style = MaterialTheme.typography.titleMedium)
                    Text(
                        ctx.monthDayWeekday(date),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenTodoTab, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.go_todo))
                }
            }
            if (parcels.isEmpty()) {
                Text(
                    stringResource(R.string.today_all_done_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    parcels.forEachIndexed { idx, t ->
                        ExpressiveGroupItem(index = idx, count = parcels.size) {
                            TaskRow(
                                task = t,
                                onToggle = { task, done ->
                                    toggle(actions, snap, task, done, now, resources.getString(R.string.done_toast, task.title))
                                },
                                onOpen = onOpenTask,
                                subtitle = t.due?.let { ctx.dueLabel(it, t.dueHasTime, now.toLocalDate()) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncDiffStatusStrip(
    preview: SyncDiffPreview,
    onOpenDetail: () -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val report = preview.report
    val itemStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (report.addedCount > 0) {
                SyncDiffDotStat(
                    dotColor = colors.added,
                    text = stringResource(R.string.sync_diff_added_pill, report.addedCount),
                    textStyle = itemStyle,
                )
            }
            if (report.modifiedCount > 0) {
                SyncDiffDotStat(
                    dotColor = colors.modified,
                    text = stringResource(R.string.sync_diff_modified_pill, report.modifiedCount),
                    textStyle = itemStyle,
                )
            }
            if (report.removedCount > 0) {
                SyncDiffDotStat(
                    dotColor = colors.removed,
                    text = stringResource(R.string.sync_diff_removed_pill, report.removedCount),
                    textStyle = itemStyle,
                )
            }
        }
        TextButton(
            onClick = onOpenDetail,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(stringResource(R.string.sync_diff_view_detail), maxLines = 1)
        }
    }
}

@Composable
private fun SyncDiffDotStat(
    dotColor: Color,
    text: String,
    textStyle: TextStyle,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = text,
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun PreviewBanner(
    cs: ChangeSet,
    conflicts: List<PreviewConflict> = emptyList(),
    personSwitcher: app.goke.advanced.PreviewPersonSwitcher? = null,
    onJumpToWeek: (Int) -> Unit = {},
    onApply: () -> Unit,
    onDiscard: () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = MintTheme.colors
    val labelStyle = MaterialTheme.typography.labelMedium
    var conflictsExpanded by remember(cs.id, conflicts.size) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    cs.description.ifBlank { stringResource(R.string.preview_mode) },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("+${cs.addCount}", color = colors.added, fontWeight = FontWeight.Bold, style = labelStyle)
                    if (cs.modifyCount > 0) Text("~${cs.modifyCount}", color = colors.modified, fontWeight = FontWeight.Bold, style = labelStyle)
                    if (cs.removeCount > 0) Text("−${cs.removeCount}", color = colors.removed, fontWeight = FontWeight.Bold, style = labelStyle)
                }
            }
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
            Button(onClick = onApply, enabled = !cs.isEmpty) { Text(stringResource(R.string.apply_changes)) }
        }
        val cachedConflictsState = remember { mutableStateOf(conflicts) }
        SideEffect {
            if (conflicts.isNotEmpty()) {
                cachedConflictsState.value = conflicts
            }
        }
        val shownConflicts = conflicts.ifEmpty { cachedConflictsState.value }
        AnimatedVisibility(
            visible = conflicts.isNotEmpty(),
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
        ) {
            if (shownConflicts.isEmpty()) return@AnimatedVisibility
            val shown = if (conflictsExpanded) shownConflicts else shownConflicts.take(3)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.conflictBg)
                    .animateContentSize(MintTheme.spec())
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "⚠ " + stringResource(R.string.preview_conflicts_header, shownConflicts.size),
                        color = colors.removed,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (shownConflicts.size > 3) {
                        Text(
                            text =
                                if (conflictsExpanded) {
                                    stringResource(R.string.preview_conflicts_collapse)
                                } else {
                                    stringResource(R.string.preview_conflicts_expand, shownConflicts.size)
                                },
                            color = colors.removed,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier =
                                Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .mintClickable(role = Role.Button) { conflictsExpanded = !conflictsExpanded }
                                    .padding(horizontal = 4.dp)
                                    .wrapContentSize(Alignment.Center),
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 128.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    shown.forEach { conflict ->
                        val periodStr =
                            if (conflict.startPeriod == conflict.endPeriod) {
                                "${conflict.startPeriod}"
                            } else {
                                "${conflict.startPeriod}-${conflict.endPeriod}"
                            }
                        Text(
                            text =
                                stringResource(
                                    R.string.preview_conflict_item,
                                    conflict.week,
                                    ctx.weekdayShort(conflict.dayOfWeek),
                                    periodStr,
                                    conflict.existingName,
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .mintClickable(role = Role.Button) { onJumpToWeek(conflict.week) }
                                    .padding(vertical = 4.dp)
                                    .wrapContentHeight(Alignment.CenterVertically),
                        )
                    }
                }
            }
        }
        val cachedPersonSwitcherState = remember { mutableStateOf(personSwitcher?.takeIf { it.people.size > 1 }) }
        SideEffect {
            if (personSwitcher != null && personSwitcher.people.size > 1) {
                cachedPersonSwitcherState.value = personSwitcher
            }
        }
        val shownPersonSwitcher = personSwitcher?.takeIf { it.people.size > 1 } ?: cachedPersonSwitcherState.value
        AnimatedVisibility(
            visible = personSwitcher != null && personSwitcher.people.size > 1,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.tuckExit()) + fadeOut(MintTheme.fastEffects()),
        ) {
            val switcher = shownPersonSwitcher ?: return@AnimatedVisibility
            InlineTabStrip(
                options = remember(switcher.people) { switcher.people.map { it to it } },
                selected = switcher.selected,
                onSelect = switcher.onSelect,
                contentPadding = PaddingValues(end = 8.dp),
            )
        }
    }
}

internal fun resolveEffectiveShowWeekend(
    baseShowWeekend: Boolean,
    cells: List<TimetableCell>,
): Boolean =
    baseShowWeekend ||
        cells.any { cell ->
            cell.occ.dayOverrideId != null && cell.occ.date.dayOfWeek.value >= 6
        }

internal fun shouldAnimateDiffHighlight(cellKind: CellKind): Boolean = cellKind != CellKind.NORMAL

internal fun isDiffHighlightedCell(
    cell: TimetableCell,
    highlightedDiffEntry: SyncDiffEntry?,
): Boolean =
    highlightedDiffEntry != null &&
        shouldAnimateDiffHighlight(cell.kind) &&
        (cell.occ.course.id == highlightedDiffEntry.id || cell.occ.course.name == highlightedDiffEntry.courseName)

@Composable
internal fun WeekGrid(
    sem: Semester,
    cal: SemesterCalendar,
    week: Int,
    currentWeek: Int,
    today: LocalDate,
    nowState: State<LocalDateTime>?,
    cells: List<TimetableCell>,
    blocks: List<BlockRow>,
    defaultBlockMinutes: Int,
    showTeacher: Boolean,
    gridWidth: Dp,
    scroll: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier,
    showWeekend: Boolean = true,
    weekStartsMonday: Boolean = true,
    periods: List<PeriodTime> = remember(sem) { sem.periods.sortedBy { it.index } },
    cardStyle: TimetableCardStyle = TimetableCardStyle.Default,
    showRoom: Boolean = cardStyle.showRoom,
    interactive: Boolean = true,
    bottomInset: Dp = NavListInset,
    otherWeekCourses: List<Course> = emptyList(),
    cancelledItems: List<CancelledCourseOccurrence> = emptyList(),
    onCancelledClick: (CancelledCourseOccurrence) -> Unit = {},
    reschedulePicking: Boolean = false,
    inPreview: Boolean = false,
    highlightedDiffEntry: SyncDiffEntry? = null,
    courseTodoCounts: Map<Pair<String, Int>, Int> = emptyMap(),
    onClick: (TimetableCell) -> Unit = {},
    onOpenTask: (String) -> Unit = {},
    /** 叠放的正面卡被点开：同一时段的全部安排，由调用方列出让用户挑。 */
    onSlotClick: (List<SlotEntry>) -> Unit = {},
    onAfterHoursClick: (List<SlotEntry>) -> Unit = onSlotClick,
    onParcelClick: (LocalDate, List<Task>) -> Unit = { _, _ -> },
    onDayOverrideClick: (LocalDate) -> Unit = {},
    onMoveTask: (Task, LocalDateTime, Int) -> Unit = { _, _, _ -> },
    onMoveCourse: (CourseOccurrence, Int, Int, Int) -> Unit = { _, _, _, _ -> },
    onBoxSelect: (days: List<Int>, startPeriod: Int, endPeriod: Int) -> Unit = { _, _, _ -> },
    onEmptySlotClick: (dow: Int, period: Int) -> Unit = { _, _ -> },
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    LocalRecompositionCounter.current?.invoke("WeekGrid:$week")
    val gridDensity = LocalDensity.current
    val fontScale = gridDensity.fontScale.coerceIn(1f, 1.35f)
    val visibleDays =
        remember(showWeekend, weekStartsMonday) {
            resolveTimetableVisibleDays(showWeekend = showWeekend, weekStartsMonday = weekStartsMonday)
        }
    val dayToCol =
        remember(visibleDays) {
            visibleDays.withIndex().associate { (col, dow) -> dow to col }
        }
    val dayCount = visibleDays.size
    val rowH = cardStyle.rowHeightDp.dp * fontScale
    val timeColW = BaseTimeColW * fontScale
    val colW = (gridWidth - timeColW) / dayCount

    fun periodTop(
        p: Int,
        periodCount: Int,
    ): Dp = calcPeriodTop(p, periodCount, rowH)
    val n = periods.size
    val boundaries = remember(n) { groupBoundaries(n) }
    val totalH = periodTop(n, n) + rowH
    val mintColors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val outline = scheme.outlineVariant
    val primaryContainer = scheme.primaryContainer
    val onPrimaryContainer = scheme.onPrimaryContainer
    val color = scheme.onSurface
    val variantColor = scheme.onSurfaceVariant
    val typography = MaterialTheme.typography
    val gridHaptics = LocalHapticFeedback.current
    val currentReschedulePicking by rememberUpdatedState(reschedulePicking)
    val labelStyle = typography.labelMedium
    val bodySmall = typography.bodySmall
    val labelSmall = typography.labelSmall
    val headerDateStyle =
        remember(bodySmall) {
            bodySmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum")
        }
    val weekdayShorts =
        remember(ctx) {
            (1..7).map { ctx.weekdayShort(it) }
        }
    val outerInset = cardStyle.outerInset()
    val vInset = cardStyle.verticalInset()
    val cardTextStyles = remember(labelSmall, cardStyle.fontScale) { cardStyle.resolveTextStyles(labelSmall) }
    val timeStyle =
        remember(labelSmall) {
            labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontFeatureSettings = "tnum")
        }
    val courseTitleStyle = cardTextStyles.title
    val courseRoomStyleWide = cardTextStyles.roomWide
    val courseRoomStyleNarrow = cardTextStyles.roomNarrow
    val taskTimeStyle = cardTextStyles.taskTime
    val titleMeasurer = rememberTextMeasurer()
    val visibleCells =
        remember(cells, dayToCol) {
            if (dayToCol.size == 7) cells else cells.filter { it.occ.date.dayOfWeek.value in dayToCol }
        }
    // 主网格只画真正占住专注时间的块：无具体时刻、取件待办、跨度 >3 小时的柔性时间窗一律不拉色柱；
    // 开始时刻不早于最后一节结束的「课后」安排单独画在网格底部，避免全被挤进最后一节造成假冲突。
    val allTimedBlocks =
        remember(blocks, defaultBlockMinutes, dayToCol) {
            blocks.filter { b ->
                b.start.dayOfWeek.value in dayToCol &&
                    b.timed && b.task.parcelCode() == null && (b.task.blockMinutes ?: defaultBlockMinutes) <= 180
            }
        }
    val (afterHoursBlocks, gridBlocks) =
        remember(allTimedBlocks, periods) {
            allTimedBlocks.partition { isAfterLastPeriod(periods, it.start.toLocalTime()) }
        }
    val afterHoursByDay =
        remember(afterHoursBlocks) {
            afterHoursBlocks
                .sortedBy { it.start }
                .groupBy { it.start.dayOfWeek.value }
        }
    val parcelsByDay =
        remember(blocks) {
            blocks
                .asSequence()
                .filter { !it.task.done && (it.task.parcelCode() != null || it.task.source == Source.PARCEL) }
                .distinctBy { it.task.id to it.start.toLocalDate() }
                .groupBy({ it.start.toLocalDate() }, { it.task })
        }
    val sourceOverridesByDate =
        remember(sem.dayOverrides) {
            buildMap<LocalDate, DayScheduleOverride> {
                sem.dayOverrides.forEach { ov -> put(ov.sourceDate, ov) }
            }
        }
    val targetOverridesByDate =
        remember(sem.dayOverrides) {
            buildMap<LocalDate, DayScheduleOverride> {
                sem.dayOverrides.forEach { ov ->
                    if (ov.mode == DayScheduleOverrideMode.MOVE) {
                        ov.targetDate?.let { put(it, ov) }
                    }
                }
            }
        }
    val hasWeekHeaderBadge =
        remember(parcelsByDay, sourceOverridesByDate, targetOverridesByDate, week, visibleDays, cal) {
            parcelsByDay.isNotEmpty() ||
                visibleDays.any { dow ->
                    val date = cal.dateOf(week, dow)
                    date in sourceOverridesByDate || date in targetOverridesByDate
                }
        }
    // 冲突摆放：同一列里重叠的课程 / 待办按簇处理。
    // 并排分道是日历的主流做法，但 7 天网格一列只有 40 来 dp——分两道后每道连一个字都放不下，
    // 标题被挤成竖排碎片（旧版就是这样）。所以只有每道 ≥ MinLaneW 才并排（平板 / 横屏），
    // 再窄就叠放：课程优先当正面卡，其余只在右侧露一道边，底栏写「N 项」，
    // 点开列出这段时间的全部安排自己挑——Google 日历 / Outlook 在窄列里也是这么收敛的。
    val geoms =
        remember(visibleCells, gridBlocks, n, rowH, vInset) {
            val courseBoxes =
                visibleCells.map { c ->
                    val o = c.occ
                    LaneBox(
                        o.date.dayOfWeek.value,
                        periodTop(o.startPeriod.coerceAtMost(n), n) + vInset,
                        periodTop(o.endPeriod.coerceIn(o.startPeriod, n), n) + rowH - vInset,
                        o.course.colorIndex,
                        course = true,
                        sortKey =
                            o.start
                                .toLocalTime()
                                .toSecondOfDay()
                                .toLong(),
                        customColor = o.course.customColor,
                    )
                }
            val drawable =
                gridBlocks.mapNotNull { b ->
                    val s = b.start
                    val e = if (b.timed) s.plusMinutes(b.minutes.toLong()) else s.plusMinutes(1)
                    Agenda.blockRows(periods, s.toLocalTime(), e.toLocalTime())?.let { rows ->
                        b to
                            LaneBox(
                                s.dayOfWeek.value,
                                periodTop(rows.first, n) + vInset,
                                periodTop(rows.last, n) + rowH - vInset,
                                b.color,
                                sortKey = s.toLocalTime().toSecondOfDay().toLong(),
                            )
                    }
                }
            courseBoxes to drawable
        }
    val slotLayout = remember(geoms, colW, outerInset) { layoutSlots(geoms.first + geoms.second.map { it.second }, colW, outerInset) }
    // 冲突簇的成员清单：点正面卡时列出来，用户自己挑要看哪条
    val slotEntries =
        remember(visibleCells, geoms, slotLayout) {
            val courseCount = visibleCells.size
            buildMap {
                slotLayout.groups.forEach { g ->
                    val items =
                        g.map { i ->
                            if (i < courseCount) {
                                val o = visibleCells[i].occ
                                val kindName = resources.getString(if (o.course.isExam) R.string.kind_exam else R.string.entity_course)
                                SlotEntry(
                                    o.course.name,
                                    "${o.start.hm()}–${o.end.hm()} · $kindName",
                                    o.course.colorIndex,
                                    o.start,
                                    visibleCells[i],
                                    null,
                                )
                            } else {
                                val b = geoms.second[i - courseCount].first
                                val kindName = resources.getString(if (b.task.isExam) R.string.kind_exam else R.string.entity_task)
                                SlotEntry(
                                    b.task.title,
                                    "${b.start.hm()}–${b.start.plusMinutes(b.minutes.toLong()).hm()} · $kindName",
                                    b.color,
                                    b.start,
                                    null,
                                    b.task,
                                )
                            }
                        }
                    g.forEach { put(it, items) }
                }
            }
        }
    Column(modifier.fillMaxSize()) {
        // 星期头：今天垫一块 primaryContainer 并换强调色文字；有待取快递或节假日调课的日期在列顶渲染紧凑胶囊。
        Row(Modifier.fillMaxWidth().heightIn(min = HeaderH).padding(start = timeColW)) {
            for (dow in visibleDays) {
                val date = cal.dateOf(week, dow)
                val isToday = date == today
                val dayTextColor = if (isToday) onPrimaryContainer else variantColor
                val dayParcels = parcelsByDay[date].orEmpty()
                val sourceOv = sourceOverridesByDate[date]
                val targetOv = targetOverridesByDate[date]
                val hasDayOverride = sourceOv != null || targetOv != null
                val overrideBadgeText =
                    when {
                        sourceOv != null && targetOv != null -> {
                            stringResource(R.string.day_override_header_moved_out_badge)
                        }

                        sourceOv != null -> {
                            stringResource(
                                if (sourceOv.mode == DayScheduleOverrideMode.CANCEL) {
                                    R.string.day_override_header_cancel_badge
                                } else {
                                    R.string.day_override_header_moved_out_badge
                                },
                            )
                        }

                        targetOv != null -> {
                            stringResource(R.string.day_override_header_makeup_badge)
                        }

                        else -> {
                            null
                        }
                    }
                val parcelDesc =
                    if (dayParcels.isNotEmpty()) {
                        "${stringResource(R.string.parcel_pickup_section)} ${dayParcels.size}"
                    } else {
                        null
                    }
                val overrideDesc =
                    overrideBadgeText?.let { badge ->
                        stringResource(R.string.day_override_header_cd, badge)
                    }
                val headerClickMod =
                    when {
                        !interactive -> {
                            Modifier
                        }

                        hasDayOverride && dayParcels.isEmpty() -> {
                            Modifier
                                .testTag("week_header_override_$date")
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) { onDayOverrideClick(date) }
                                .semantics { overrideDesc?.let { contentDescription = it } }
                        }

                        !hasDayOverride && dayParcels.isNotEmpty() -> {
                            Modifier
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) { onParcelClick(date, dayParcels) }
                                .semantics { parcelDesc?.let { contentDescription = it } }
                        }

                        else -> {
                            Modifier
                        }
                    }
                val splitClick = interactive && hasDayOverride && dayParcels.isNotEmpty()
                Column(
                    Modifier
                        .weight(1f)
                        .heightIn(min = HeaderH)
                        .padding(2.dp)
                        .clip(HeaderDayShape)
                        .background(if (isToday) primaryContainer else Color.Transparent)
                        .then(headerClickMod)
                        .padding(vertical = if (hasWeekHeaderBadge) 3.dp else 0.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val dateClickMod =
                        if (splitClick) {
                            Modifier
                                .testTag("week_header_override_$date")
                                .mintClickable(pressedScale = 0.96f, role = Role.Button) { onDayOverrideClick(date) }
                                .semantics { overrideDesc?.let { contentDescription = it } }
                        } else {
                            Modifier
                        }
                    Column(
                        modifier = dateClickMod,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(weekdayShorts[dow - 1], style = labelStyle, color = dayTextColor)
                        Text("${date.monthValue}/${date.dayOfMonth}", style = headerDateStyle, color = dayTextColor)
                    }
                    if (overrideBadgeText != null || dayParcels.isNotEmpty()) {
                        Row(
                            Modifier.padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (overrideBadgeText != null) {
                                val badgeBg =
                                    when {
                                        isToday -> scheme.surface.copy(alpha = 0.9f)
                                        sourceOv?.mode == DayScheduleOverrideMode.CANCEL && targetOv == null -> scheme.surfaceContainerHighest
                                        else -> scheme.tertiaryContainer
                                    }
                                val badgeFg =
                                    when {
                                        isToday -> scheme.primary
                                        sourceOv?.mode == DayScheduleOverrideMode.CANCEL && targetOv == null -> scheme.onSurfaceVariant
                                        else -> scheme.onTertiaryContainer
                                    }
                                val overridePillClickMod =
                                    if (splitClick) {
                                        Modifier
                                            .mintClickable(pressedScale = 0.96f, role = Role.Button) { onDayOverrideClick(date) }
                                            .semantics { overrideDesc?.let { contentDescription = it } }
                                    } else {
                                        Modifier
                                    }
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(badgeBg)
                                        .then(overridePillClickMod)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        overrideBadgeText,
                                        style = labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold),
                                        color = badgeFg,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (dayParcels.isNotEmpty()) {
                                val pillBg = if (isToday) scheme.surface.copy(alpha = 0.9f) else primaryContainer
                                val pillFg = if (isToday) scheme.primary else onPrimaryContainer
                                val parcelPillClickMod =
                                    if (splitClick) {
                                        Modifier
                                            .testTag("week_header_parcel_$date")
                                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                                onParcelClick(date, dayParcels)
                                            }.semantics { parcelDesc?.let { contentDescription = it } }
                                    } else {
                                        Modifier
                                    }
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(pillBg)
                                        .then(parcelPillClickMod)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Icon(Icons.Rounded.Inventory2, null, tint = pillFg, modifier = Modifier.size(10.dp))
                                    Text(
                                        "${dayParcels.size}",
                                        style = labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold),
                                        color = pillFg,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // 和「今日」一样：网格铺满，底栏浮在上面，末尾留一段空白让最后一节也能滚到岛上方。
        val peekPath = remember { Path() }
        val peeksByDepth = remember(slotLayout) { slotLayout.peeks.sortedByDescending { it.depth } }
        val currentSlotLayout by rememberUpdatedState(slotLayout)
        val currentSlotEntries by rememberUpdatedState(slotEntries)
        val currentWeekRef by rememberUpdatedState(week)
        val currentCurrentWeek by rememberUpdatedState(currentWeek)
        val currentCardStyle by rememberUpdatedState(cardStyle)
        Box(
            Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(bottom = bottomInset),
        ) {
            Column(Modifier.fillMaxWidth()) {
                // 长按空白处拖动框选：横跨几天、纵跨几节 → 一次建多条（重复/冲突在编辑页里定）
                var box by remember { mutableStateOf<BoxSel?>(null) }
                val tapModifier =
                    if (interactive) {
                        Modifier.pointerInput(n, visibleDays, dayToCol, timeColW, rowH, visibleCells, gridBlocks, outerInset) {
                            val timeColPx = timeColW.toPx()
                            val colPx = (size.width - timeColPx) / dayCount.toFloat()
                            val rowPx = rowH.toPx()
                            val blockInsetPx = outerInset.toPx()
                            val shiftXPx = minOf(StackFrontShiftX, outerInset).toPx()
                            val cardWPx = (colPx - blockInsetPx * 2f).coerceAtLeast(16.dp.toPx())

                            fun colIndexOf(x: Float): Int = ((x - timeColPx) / colPx).toInt().coerceIn(0, dayCount - 1)

                            fun slotOf(y: Float): Int {
                                for (p in 1..n) {
                                    val top = (rowH.value * (p - 1) + GroupGap.value * boundaries.count { p > it }) * density
                                    if (y < top + rowPx) return p
                                }
                                return n
                            }

                            detectTapGestures(
                                onTap = { off ->
                                    if (box == null && off.x >= timeColPx) {
                                        val d = visibleDays[colIndexOf(off.x)]
                                        val p = slotOf(off.y)
                                        val hitPeek =
                                            currentSlotLayout.peeks
                                                .filter { pk ->
                                                    val peekCol = dayToCol[pk.day] ?: return@filter false
                                                    val frontLeft = timeColPx + colPx * peekCol + blockInsetPx - shiftXPx
                                                    val (dxDp, dyDp) = stackPeekOffset(pk.depth, pk.clusterMaxDepth)
                                                    val peekLeft = frontLeft + dxDp.toPx()
                                                    val peekTop = pk.top.toPx() + dyDp.toPx()
                                                    val peekBottom = (pk.bottom.toPx() + dyDp.toPx()).coerceAtMost(size.height.toFloat())
                                                    off.x in peekLeft..(peekLeft + cardWPx) && off.y in peekTop..peekBottom
                                                }.minByOrNull { it.depth }
                                        if (hitPeek != null) {
                                            if (currentReschedulePicking) {
                                                onEmptySlotClick(d, p)
                                            } else {
                                                onSlotClick(currentSlotEntries[hitPeek.frontIndex].orEmpty())
                                            }
                                            return@detectTapGestures
                                        }
                                        val hasCourse = visibleCells.any { it.occ.date.dayOfWeek.value == d && p in it.occ.startPeriod..it.occ.endPeriod }
                                        val hasTask =
                                            gridBlocks.any { b ->
                                                val s = b.start
                                                val e = if (b.timed) s.plusMinutes(b.minutes.toLong()) else s.plusMinutes(1)
                                                s.dayOfWeek.value == d && Agenda.blockRows(periods, s.toLocalTime(), e.toLocalTime())?.let { p in it } == true
                                            }
                                        if (!hasCourse && !hasTask) {
                                            onEmptySlotClick(d, p)
                                        }
                                    }
                                },
                            )
                        }
                    } else {
                        Modifier
                    }
                val dragModifier =
                    if (interactive) {
                        Modifier.pointerInput(n, visibleDays, timeColW, rowH) {
                            val timeColPx = timeColW.toPx()
                            val colPx = (size.width - timeColPx) / dayCount.toFloat()
                            val rowPx = rowH.toPx()

                            fun colIndexOf(x: Float): Int = ((x - timeColPx) / colPx).toInt().coerceIn(0, dayCount - 1)

                            fun slotOf(y: Float): Int {
                                for (p in 1..n) {
                                    val top = (rowH.value * (p - 1) + GroupGap.value * boundaries.count { p > it }) * density
                                    if (y < top + rowPx) return p
                                }
                                return n
                            }
                            var anchorCol = 0
                            var anchorSlot = 1
                            detectDragGesturesAfterLongPress(
                                onDragStart = { off ->
                                    if (off.x >= timeColPx) {
                                        anchorCol = colIndexOf(off.x)
                                        anchorSlot = slotOf(off.y)
                                        gridHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        box = BoxSel(anchorCol, anchorCol, anchorSlot, anchorSlot)
                                    }
                                },
                                onDrag = { change, _ ->
                                    val b = box ?: return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    val c = colIndexOf(change.position.x)
                                    val e = slotOf(change.position.y).coerceIn(1, n)
                                    val first = minOf(anchorSlot, e)
                                    val last = maxOf(anchorSlot, e)
                                    box =
                                        if (currentReschedulePicking) {
                                            b.copy(col1 = c, col2 = c, first = first, last = last)
                                        } else {
                                            b.copy(col2 = c, first = first, last = last)
                                        }
                                },
                                onDragEnd = {
                                    box?.let { b ->
                                        val selectedDays = resolveBoxSelectedDays(visibleDays, b.col1, b.col2)
                                        if (selectedDays.isNotEmpty()) {
                                            onBoxSelect(selectedDays, b.first, b.last)
                                        }
                                    }
                                    box = null
                                },
                                onDragCancel = { box = null },
                            )
                        }
                    } else {
                        Modifier
                    }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(totalH)
                        .drawBehind {
                            // 组间分隔线 + 可选节次/星期网格线 + 冲突叠放簇 3D 背面层及投影一次画在网格底板上，省掉额外 Box 布局节点
                            val startX = timeColW.toPx()
                            val lineW = (size.width - startX).coerceAtLeast(0f)
                            val lineH = 1.dp.toPx()
                            if (currentCardStyle.showGridLines) {
                                val gridStroke = 0.5.dp.toPx()
                                val hGridColor = outline.copy(alpha = 0.48f)
                                val vGridColor = outline.copy(alpha = 0.40f)
                                val totalHPx = totalH.toPx()
                                for (p in 1..n) {
                                    val y = periodTop(p, n).toPx()
                                    drawLine(
                                        color = hGridColor,
                                        start = Offset(startX, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = gridStroke,
                                    )
                                }
                                drawLine(
                                    color = hGridColor,
                                    start = Offset(startX, totalHPx),
                                    end = Offset(size.width, totalHPx),
                                    strokeWidth = gridStroke,
                                )
                                val colWPx = colW.toPx()
                                for (d in 0 until dayCount) {
                                    val x = startX + colWPx * d
                                    drawLine(
                                        color = vGridColor,
                                        start = Offset(x, 0f),
                                        end = Offset(x, totalHPx),
                                        strokeWidth = gridStroke,
                                    )
                                }
                            }
                            boundaries.forEach { b ->
                                val y = (periodTop(b, n) + rowH + GroupGap / 2).toPx()
                                drawRect(
                                    color = outline,
                                    topLeft = Offset(startX, y),
                                    size = Size(lineW, lineH),
                                )
                            }
                            if (peeksByDepth.isNotEmpty()) {
                                val activeStyle = currentCardStyle
                                val activeOuterInset = activeStyle.outerInset()
                                val blockInsetPx = activeOuterInset.toPx()
                                val shiftXPx = minOf(StackFrontShiftX, activeOuterInset).toPx()
                                val cardWDp = (colW - activeOuterInset * 2).coerceAtLeast(16.dp)
                                val cardW = cardWDp.toPx()
                                val scrimColor = scheme.scrim
                                val courseCount = visibleCells.size
                                val wk = currentWeekRef
                                val curWk = currentCurrentWeek
                                val nowDt = nowState?.value

                                fun isPeekFinished(itemIdx: Int): Boolean =
                                    if (itemIdx < courseCount) {
                                        val o = visibleCells[itemIdx].occ
                                        wk < curWk || (wk == curWk && nowDt != null && CourseProgress.phase(o.start, o.end, nowDt) == TimePhase.FINISHED)
                                    } else {
                                        val b = geoms.second[itemIdx - courseCount].first
                                        val s = b.start
                                        val e = s.plusMinutes(b.minutes.toLong())
                                        b.task.done || wk < curWk || (wk == curWk && nowDt != null && CourseProgress.phase(s, e, nowDt) == TimePhase.FINISHED)
                                    }

                                peeksByDepth.forEach { p ->
                                    val peekCol = dayToCol[p.day] ?: return@forEach
                                    val colLeftPx = (timeColW + colW * peekCol).toPx()
                                    val frontLeft = colLeftPx + blockInsetPx - shiftXPx
                                    val frontTop = p.frontTop.toPx()
                                    val frontH = (p.frontBottom - p.frontTop).toPx().coerceAtLeast(0f)
                                    val (dxDp, dyDp) = stackPeekOffset(p.depth, p.clusterMaxDepth)
                                    val peekLeft = frontLeft + dxDp.toPx()
                                    val peekTop = p.top.toPx() + dyDp.toPx()
                                    val peekBottom = (p.bottom.toPx() + dyDp.toPx()).coerceAtMost(size.height)
                                    val peekH = (peekBottom - peekTop).coerceAtLeast(0f)
                                    if (peekH <= 0f) return@forEach
                                    val peekCorner = CornerRadius(activeStyle.effectiveCornerRadius(peekH.toDp(), cardWDp).toPx())

                                    val peekPalette = resolveCourseCardPalette(activeStyle, p.colorIndex, mintColors, scheme, p.customColor)
                                    val finished = isPeekFinished(p.itemIndex)
                                    val baseBg = if (finished) courseMutedBg(peekPalette.activeBg, scheme) else peekPalette.activeBg
                                    val depthBg =
                                        (
                                            if (mintColors.dark) {
                                                lerp(baseBg, scheme.onSurface, (0.12f * p.depth).coerceAtMost(0.24f))
                                            } else {
                                                lerp(
                                                    baseBg,
                                                    if (finished) scheme.onSurfaceVariant else peekPalette.activeFg,
                                                    (0.09f * p.depth).coerceAtMost(0.20f),
                                                )
                                            }
                                        ).copy(alpha = peekPalette.bgAlpha)
                                    drawRoundRect(
                                        color = depthBg,
                                        topLeft = Offset(peekLeft, peekTop),
                                        size = Size(cardW, peekH),
                                        cornerRadius = peekCorner,
                                    )

                                    // 投影裁剪在背面卡轮廓内，绝不外溢到空白网格
                                    peekPath.reset()
                                    peekPath.addRoundRect(
                                        RoundRect(
                                            left = peekLeft,
                                            top = peekTop,
                                            right = peekLeft + cardW,
                                            bottom = peekBottom,
                                            cornerRadius = peekCorner,
                                        ),
                                    )
                                    clipPath(peekPath) {
                                        if (p.depth >= 2) {
                                            val midAlpha = if (mintColors.dark) 0.20f else 0.11f
                                            val (midDxDp, midDyDp) = stackPeekOffset(1, p.clusterMaxDepth)
                                            val midShift = 0.75.dp.toPx()
                                            val midLeft = frontLeft + midDxDp.toPx()
                                            val midDyPx = midDyDp.toPx()
                                            currentSlotLayout.peeks.forEach { mid ->
                                                if (mid.frontIndex == p.frontIndex && mid.depth == 1) {
                                                    val midTop = mid.top.toPx() + midDyPx
                                                    val midBottom = (mid.bottom.toPx() + midDyPx).coerceAtMost(size.height)
                                                    val midH = (midBottom - midTop).coerceAtLeast(0f)
                                                    if (midH > 0f) {
                                                        drawRoundRect(
                                                            color = scrimColor.copy(alpha = midAlpha),
                                                            topLeft = Offset(midLeft + midShift, midTop + midShift),
                                                            size = Size(cardW, midH),
                                                            cornerRadius = peekCorner,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (frontH > 0f) {
                                            drawRoundRect(
                                                color = scrimColor.copy(alpha = if (mintColors.dark) 0.14f else 0.07f),
                                                topLeft = Offset(frontLeft + 1.5.dp.toPx(), frontTop + 1.75.dp.toPx()),
                                                size = Size(cardW, frontH),
                                                cornerRadius = peekCorner,
                                            )
                                            drawRoundRect(
                                                color = scrimColor.copy(alpha = if (mintColors.dark) 0.28f else 0.14f),
                                                topLeft = Offset(frontLeft + 0.6.dp.toPx(), frontTop + 0.8.dp.toPx()),
                                                size = Size(cardW, frontH),
                                                cornerRadius = peekCorner,
                                            )
                                        }
                                    }
                                }
                            }
                        }.then(tapModifier)
                        .then(dragModifier),
                ) {
                    // 左侧节次：开始 / 结束时间都给，两行 tnum 数字
                    val periodShadow =
                        remember(cardStyle.hasWallpaper, mintColors.dark, scheme.scrim, scheme.surface) {
                            if (cardStyle.hasWallpaper) {
                                Shadow(
                                    color = (if (mintColors.dark) scheme.scrim else scheme.surface).copy(alpha = if (mintColors.dark) 0.72f else 0.78f),
                                    offset = Offset(0f, 1f),
                                    blurRadius = 6f,
                                )
                            } else {
                                null
                            }
                        }
                    val periodLabels =
                        remember(periods, timeStyle, labelStyle, color, variantColor, periodShadow) {
                            periods.map { p ->
                                buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            fontSize = labelStyle.fontSize,
                                            fontWeight = FontWeight.Bold,
                                            color = color,
                                            shadow = periodShadow,
                                        ),
                                    ) {
                                        append("${p.index}\n")
                                    }
                                    withStyle(
                                        SpanStyle(
                                            fontSize = timeStyle.fontSize,
                                            color = if (periodShadow != null) color.copy(alpha = 0.90f) else variantColor,
                                            fontFeatureSettings = "tnum",
                                            shadow = periodShadow,
                                        ),
                                    ) {
                                        append("${p.start.hm()}\n${p.end.hm()}")
                                    }
                                }
                            }
                        }
                    periods.forEachIndexed { i, p ->
                        Text(
                            text = periodLabels[i],
                            modifier =
                                Modifier
                                    .absoluteOffset(0.dp, periodTop(p.index, n) + 5.dp)
                                    .width(timeColW),
                            style = timeStyle,
                            textAlign = TextAlign.Center,
                        )
                    }
                    val todayDow =
                        remember(week, currentWeek, today, cal, visibleDays) {
                            if (week == currentWeek) visibleDays.firstOrNull { cal.dateOf(week, it) == today } else null
                        }
                    val todayColIndex = todayDow?.let { dayToCol[it] }
                    val todayNowBlocks =
                        remember(geoms, slotLayout, todayDow, todayColIndex, timeColW, colW, gridDensity, totalH, cardStyle) {
                            if (todayDow == null || todayColIndex == null) {
                                emptyList()
                            } else {
                                with(gridDensity) {
                                    val colLeftDp = timeColW + colW * todayColIndex
                                    val cardW = (colW - outerInset * 2).coerceAtLeast(16.dp)
                                    val shiftX = minOf(StackFrontShiftX, outerInset)
                                    buildList {
                                        val allBoxes = geoms.first + geoms.second.map { it.second }
                                        allBoxes.forEachIndexed { idx, box ->
                                            val slot = slotLayout.slots[idx]
                                            if (box.day == todayDow && !slot.hidden) {
                                                val (offsetX, blockW) = slotBlockSpan(colW, slot, outerInset)
                                                val left = colLeftDp + offsetX
                                                val cornerPx = cardStyle.effectiveCornerRadius(box.bottom - box.top, blockW).toPx()
                                                add(
                                                    NowBarBlock(
                                                        left = left.toPx(),
                                                        top = box.top.toPx(),
                                                        right = (left + blockW).toPx(),
                                                        bottom = box.bottom.toPx(),
                                                        cornerRadius = cornerPx,
                                                        stackedFront = slot.stacked,
                                                    ),
                                                )
                                            }
                                        }
                                        slotLayout.peeks.forEach { p ->
                                            if (p.day == todayDow) {
                                                val (dx, dy) = stackPeekOffset(p.depth, p.clusterMaxDepth)
                                                val left = colLeftDp + outerInset - shiftX + dx
                                                val top = p.top + dy
                                                val bottom = (p.bottom + dy).coerceAtMost(totalH)
                                                if (bottom > top) {
                                                    val cornerPx = cardStyle.effectiveCornerRadius(bottom - top, cardW).toPx()
                                                    add(
                                                        NowBarBlock(
                                                            left = left.toPx(),
                                                            top = top.toPx(),
                                                            right = (left + cardW).toPx(),
                                                            bottom = bottom.toPx(),
                                                            cornerRadius = cornerPx,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    // 非本周课程（灰阶描边幽灵卡，置于本周课程底层）
                    if (cardStyle.showOtherWeekCourses && otherWeekCourses.isNotEmpty()) {
                        val otherPrefix = stringResource(R.string.timetable_other_week_prefix)
                        val ghostBg =
                            scheme.surfaceContainerHighest.copy(
                                alpha = (cardStyle.cardOpacity * 0.65f).coerceIn(0.18f, 0.72f),
                            )
                        val ghostBorder = scheme.outlineVariant.copy(alpha = 0.65f)
                        val ghostFg = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                        otherWeekCourses.forEach { course ->
                            val colIdx = dayToCol[course.dayOfWeek] ?: return@forEach
                            val sp = course.startPeriod.coerceIn(1, n)
                            val ep = course.endPeriod.coerceIn(sp, n)
                            val top = periodTop(sp, n) + vInset
                            val bottom = periodTop(ep, n) + rowH - vInset
                            val blockH = (bottom - top).coerceAtLeast(16.dp)
                            val blockW = (colW - outerInset * 2).coerceAtLeast(16.dp)
                            val isWide = blockW >= 64.dp
                            val ghostShape = RoundedCornerShape(cardStyle.effectiveCornerRadius(blockH, blockW))
                            val ghostRoom = if (showRoom && course.room.isNotBlank()) ctx.formatRooms(course.room) else ""
                            Box(
                                Modifier
                                    .absoluteOffset(timeColW + colW * colIdx + outerInset, top)
                                    .width(blockW)
                                    .height(blockH)
                                    .clip(ghostShape)
                                    .background(ghostBg)
                                    // ui-lint-ok: timetable ghost block style
                                    .border(0.75.dp, ghostBorder, ghostShape)
                                    .padding(horizontal = if (isWide) 6.dp else 4.5.dp, vertical = 5.dp),
                            ) {
                                Column(Modifier.fillMaxSize()) {
                                    Text(
                                        text = "$otherPrefix${course.name}",
                                        color = ghostFg,
                                        style = courseTitleStyle,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = if (ep > sp) 3 else 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (ghostRoom.isNotEmpty()) {
                                        Text(
                                            text = if (isWide) "@$ghostRoom" else ghostRoom,
                                            color = ghostFg.copy(alpha = 0.85f),
                                            style = if (isWide) courseRoomStyleWide else courseRoomStyleNarrow,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 本周已停课幽灵卡（轻柔虚线描边 + 淡化文字，仅渲染在无活跃课程占用的格位，调课选位模式不拦截点击）
                    if (cancelledItems.isNotEmpty()) {
                        val cancelledLabel = stringResource(R.string.cancelled_badge)
                        val ghostBg =
                            scheme.surfaceContainerHighest.copy(
                                alpha = (cardStyle.cardOpacity * 0.42f).coerceIn(0.10f, 0.48f),
                            )
                        val ghostDashColor = scheme.outlineVariant.copy(alpha = 0.55f)
                        val ghostFg = scheme.onSurfaceVariant.copy(alpha = 0.62f)
                        val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
                        cancelledItems.forEach { item ->
                            val course = item.course
                            val colIdx = dayToCol[course.dayOfWeek] ?: return@forEach
                            val sp = item.startPeriod.coerceIn(1, n)
                            val ep = item.endPeriod.coerceIn(sp, n)
                            val top = periodTop(sp, n) + vInset
                            val bottom = periodTop(ep, n) + rowH - vInset
                            val blockH = (bottom - top).coerceAtLeast(16.dp)
                            val blockW = (colW - outerInset * 2).coerceAtLeast(16.dp)
                            val isWide = blockW >= 64.dp
                            val radiusDp = cardStyle.effectiveCornerRadius(blockH, blockW)
                            val ghostShape = RoundedCornerShape(radiusDp)
                            val ghostRoom = if (showRoom && item.room.isNotBlank()) ctx.formatRooms(item.room) else ""
                            val clickMod =
                                if (interactive && !reschedulePicking) {
                                    Modifier.mintClickable(role = Role.Button) { onCancelledClick(item) }
                                } else {
                                    Modifier
                                }
                            Box(
                                Modifier
                                    .absoluteOffset(timeColW + colW * colIdx + outerInset, top)
                                    .width(blockW)
                                    .height(blockH)
                                    .clip(ghostShape)
                                    .background(ghostBg)
                                    .drawBehind {
                                        val strokePx = 0.75.dp.toPx()
                                        val half = strokePx / 2f
                                        val cornerPx = radiusDp.toPx()
                                        drawRoundRect(
                                            color = ghostDashColor,
                                            topLeft = Offset(half, half),
                                            size = Size((size.width - strokePx).coerceAtLeast(0f), (size.height - strokePx).coerceAtLeast(0f)),
                                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                                            style = Stroke(width = strokePx, pathEffect = dashEffect),
                                        )
                                    }.then(clickMod)
                                    .padding(horizontal = if (isWide) 6.dp else 4.5.dp, vertical = 4.dp),
                            ) {
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = cancelledLabel,
                                        color = ghostFg.copy(alpha = 0.8f),
                                        style = typography.labelSmall,
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = course.name,
                                        color = ghostFg,
                                        style = courseTitleStyle,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = if (ep > sp) 2 else 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textDecoration = TextDecoration.LineThrough,
                                    )
                                    if (ghostRoom.isNotEmpty() && ep > sp) {
                                        Text(
                                            text = if (isWide) "@$ghostRoom" else ghostRoom,
                                            color = ghostFg.copy(alpha = 0.75f),
                                            style = if (isWide) courseRoomStyleWide else courseRoomStyleNarrow,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 课程块
                    visibleCells.forEachIndexed { ci, cell ->
                        val slot = slotLayout.slots[ci]
                        if (slot.hidden) return@forEachIndexed
                        val o = cell.occ
                        val colIdx = dayToCol[o.date.dayOfWeek.value] ?: return@forEachIndexed
                        val top = periodTop(o.startPeriod.coerceAtMost(n), n) + vInset
                        val bottom = periodTop(o.endPeriod.coerceIn(o.startPeriod, n), n) + rowH - vInset
                        val blockH = (bottom - top).coerceAtLeast(16.dp)
                        val (offsetX, blockW) = slotBlockSpan(colW, slot, outerInset)
                        val isWide = blockW >= 64.dp
                        val todoCount =
                            if (cell.kind == CellKind.REMOVED) {
                                0
                            } else {
                                courseTodoCounts[o.course.id to o.originalWeek] ?: 0
                            }
                        val hPad = if (isWide) 6.dp else 4.5.dp
                        val contentWidthPx = with(gridDensity) { (blockW - hPad * 2).toPx().toInt().coerceAtLeast(1) }
                        val isPreviewConflict =
                            inPreview &&
                                (cell.kind == CellKind.ADDED || cell.kind == CellKind.MODIFIED) &&
                                cells.any { other ->
                                    other.kind == CellKind.NORMAL &&
                                        other.occ.course.id != o.course.id &&
                                        other.occ.date == o.date &&
                                        other.occ.startPeriod <= o.endPeriod &&
                                        o.startPeriod <= other.occ.endPeriod
                                }
                        val isDiffHighlighted =
                            shouldAnimateDiffHighlight(cell.kind) && isDiffHighlightedCell(cell, highlightedDiffEntry)
                        val highlightScaleState: State<Float>?
                        val highlightRingAlphaState: State<Float>?
                        if (shouldAnimateDiffHighlight(cell.kind)) {
                            highlightScaleState =
                                animateFloatAsState(
                                    targetValue = if (isDiffHighlighted) 1.03f else 1f,
                                    animationSpec = MintTheme.press(),
                                    label = "diff-highlight-scale",
                                )
                            highlightRingAlphaState =
                                animateFloatAsState(
                                    targetValue = if (isDiffHighlighted) 1f else 0f,
                                    animationSpec = MintTheme.fastEffects(),
                                    label = "diff-highlight-ring",
                                )
                        } else {
                            highlightScaleState = null
                            highlightRingAlphaState = null
                        }
                        val colWPx = with(gridDensity) { colW.toPx() }
                        val rowHPx = with(gridDensity) { rowH.toPx() }
                        TimedProgressScope(
                            week = week,
                            currentWeek = currentWeek,
                            today = today,
                            nowState = nowState,
                            start = o.start,
                            end = o.end,
                            top = top,
                            bottom = bottom,
                            periods = periods,
                            rowH = rowH,
                        ) { phase, progress ->
                            CourseBlock(
                                cell = cell,
                                showTeacher = showTeacher,
                                showRoom = showRoom,
                                interactive = interactive,
                                allowDrag = interactive && !reschedulePicking && !inPreview && cell.kind == CellKind.NORMAL,
                                periodCount = n,
                                visibleDays = visibleDays,
                                colWidthPx = colWPx,
                                rowHeightPx = rowHPx,
                                onDragCommit = { targetDow, targetStart, targetEnd ->
                                    onMoveCourse(o, targetDow, targetStart, targetEnd)
                                },
                                overlap = slot.overlap,
                                stacked = slot.stacked,
                                isPreviewConflict = isPreviewConflict,
                                todoCount = todoCount,
                                wide = isWide,
                                phase = phase,
                                progress = progress,
                                colors = mintColors,
                                titleStyle = courseTitleStyle,
                                roomStyle = if (isWide) courseRoomStyleWide else courseRoomStyleNarrow,
                                cardStyle = cardStyle,
                                blockWidth = blockW,
                                blockHeight = blockH,
                                contentWidthPx = contentWidthPx,
                                textMeasurer = titleMeasurer,
                                modifier =
                                    Modifier
                                        .absoluteOffset(timeColW + colW * colIdx + offsetX, top)
                                        .width(blockW)
                                        .height(blockH)
                                        .then(
                                            when {
                                                isDiffHighlighted -> Modifier.zIndex(3f)
                                                inPreview && cell.kind != CellKind.NORMAL && cell.kind != CellKind.REMOVED -> Modifier.zIndex(1f)
                                                else -> Modifier
                                            },
                                        ).then(
                                            if (highlightScaleState != null && highlightRingAlphaState != null) {
                                                val ringColor = scheme.primary
                                                val cornerRadiusDp = cardStyle.cornerRadiusDp.dp
                                                Modifier
                                                    .graphicsLayer {
                                                        val scale = highlightScaleState.value
                                                        scaleX = scale
                                                        scaleY = scale
                                                    }.drawWithContent {
                                                        drawContent()
                                                        val ringAlpha = highlightRingAlphaState.value
                                                        if (ringAlpha > 0.01f) {
                                                            val strokePx = 2.dp.toPx()
                                                            val halfStroke = strokePx / 2f
                                                            val radiusPx = (cornerRadiusDp.toPx() - halfStroke).coerceAtLeast(0f)
                                                            drawRoundRect(
                                                                color = ringColor.copy(alpha = ringAlpha),
                                                                topLeft = Offset(halfStroke, halfStroke),
                                                                size = Size(size.width - strokePx, size.height - strokePx),
                                                                cornerRadius = CornerRadius(radiusPx, radiusPx),
                                                                style = Stroke(width = strokePx),
                                                            )
                                                        }
                                                    }
                                            } else if (inPreview && cell.kind == CellKind.NORMAL) {
                                                Modifier.graphicsLayer { alpha = 0.32f }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                onClick = { if (reschedulePicking || slot.overlap <= 1) onClick(cell) else onSlotClick(slotEntries[ci].orEmpty()) },
                            )
                        }
                    }
                    // 待办时间块:排入日历的按时长,普通待办画在截止时刻所在的节次;与课程或其它待办重叠时按上面的规则并排或叠放
                    geoms.second.forEachIndexed { di, entry ->
                        val (b, tbox) = entry
                        val slot = slotLayout.slots[visibleCells.size + di]
                        if (slot.hidden) return@forEachIndexed
                        val t = b.task
                        val s = b.start
                        val colIdx = dayToCol[s.dayOfWeek.value] ?: return@forEachIndexed
                        val (offsetX, blockW) = slotBlockSpan(colW, slot, outerInset)
                        val blockH = (tbox.bottom - tbox.top).coerceAtLeast(16.dp)
                        val minutes = b.minutes
                        val blockEnd = s.plusMinutes(minutes.toLong())
                        val taskWide = blockW >= 64.dp
                        val taskHPad = if (taskWide) 6.dp else 4.5.dp
                        val taskContentWidthPx = with(gridDensity) { (blockW - taskHPad * 2).toPx().toInt().coerceAtLeast(1) }
                        TimedProgressScope(
                            week = week,
                            currentWeek = currentWeek,
                            today = today,
                            nowState = nowState,
                            start = s,
                            end = blockEnd,
                            top = tbox.top,
                            bottom = tbox.bottom,
                            periods = periods,
                            rowH = rowH,
                            forceFinished = t.done,
                        ) { blockPhase, blockProgress ->
                            TaskBlock(
                                task = t,
                                colorIndex = b.color,
                                start = s,
                                minutes = minutes,
                                overlap = slot.overlap,
                                phase = blockPhase,
                                progress = blockProgress,
                                colors = mintColors,
                                titleStyle = courseTitleStyle,
                                timeStyle = taskTimeStyle,
                                onCommit = { ns, nm -> onMoveTask(t, ns, nm) },
                                allowDrag = interactive && !reschedulePicking,
                                interactive = interactive,
                                stacked = slot.stacked,
                                wide = taskWide,
                                cardStyle = cardStyle,
                                blockWidth = blockW,
                                blockHeight = blockH,
                                contentWidthPx = taskContentWidthPx,
                                textMeasurer = titleMeasurer,
                                modifier =
                                    Modifier
                                        .absoluteOffset(timeColW + colW * colIdx + offsetX, tbox.top)
                                        .then(if (inPreview) Modifier.graphicsLayer { alpha = 0.32f } else Modifier)
                                        .width(blockW)
                                        .height(blockH),
                                onClick = {
                                    if (reschedulePicking) {
                                        val firstPeriod = Agenda.blockRows(periods, s.toLocalTime(), blockEnd.toLocalTime())?.first ?: 1
                                        onEmptySlotClick(s.dayOfWeek.value, firstPeriod)
                                    } else if (slot.overlap > 1) {
                                        onSlotClick(slotEntries[visibleCells.size + di].orEmpty())
                                    } else {
                                        onOpenTask(t.id)
                                    }
                                },
                            )
                        }
                    }
                    // 今日列当前时间横条：仅限定在「今天」列内，且与正在上课的块置灰前沿严丝合缝；
                    // 将 nowState.value 读取下沉至 drawBehind 绘制阶段，避免 30 秒心跳触发整页 WeekGrid 重组。
                    if (todayColIndex != null && nowState != null) {
                        val barColor = scheme.primary.copy(alpha = 0.52f)
                        Spacer(
                            Modifier
                                .fillMaxSize()
                                .drawBehind {
                                    val nowTimeY = calcTimetableNowY(periods, nowState.value.toLocalTime(), rowH) ?: return@drawBehind
                                    val colLeft = (timeColW + colW * todayColIndex).toPx()
                                    val colRight = (colLeft + colW.toPx()).coerceAtMost(size.width)
                                    val y = nowTimeY.toPx().coerceIn(0f, size.height)
                                    val outerInsetPx = NowBarOuterInset.toPx()
                                    val defaultStartX = (colLeft + outerInsetPx).coerceAtMost(colRight)
                                    val defaultEndX = (colRight - outerInsetPx).coerceAtLeast(defaultStartX)
                                    val edgeInsetPx = (NowBarOuterInset - outerInset).coerceAtLeast(0.dp).toPx()
                                    val (barStartX, barEndX) =
                                        calcTimetableNowBarSpan(
                                            defaultStartX = defaultStartX,
                                            defaultEndX = defaultEndX,
                                            y = y,
                                            edgeInset = edgeInsetPx,
                                            blocks = todayNowBlocks,
                                        )
                                    drawLine(
                                        color = barColor,
                                        start = Offset(barStartX, y),
                                        end = Offset(barEndX, y),
                                        strokeWidth = 1.25.dp.toPx(),
                                        cap = StrokeCap.Round,
                                    )
                                },
                        )
                    }
                    // 框选高亮：缓存最后一次非空框选以支持出现淡入与松手淡出，结束后卸载
                    val cachedBoxState = remember { mutableStateOf<BoxSel?>(null) }
                    val boxAlpha by
                        animateFloatAsState(
                            targetValue = if (box != null) 1f else 0f,
                            animationSpec = if (box != null) MintTheme.effects() else MintTheme.fastEffects(),
                            label = "box-sel-alpha",
                        )
                    SideEffect {
                        if (box != null) {
                            cachedBoxState.value = box
                        } else if (boxAlpha == 0f && cachedBoxState.value != null) {
                            cachedBoxState.value = null
                        }
                    }
                    val shownBox = box ?: if (boxAlpha > 0f) cachedBoxState.value else null
                    if (shownBox != null) {
                        val top = periodTop(shownBox.first, n) + 2.dp
                        val bottom = periodTop(shownBox.last, n) + rowH - 2.dp
                        val c1 = minOf(shownBox.col1, shownBox.col2)
                        val c2 = maxOf(shownBox.col1, shownBox.col2)
                        Box(
                            Modifier
                                .graphicsLayer { alpha = boxAlpha }
                                .absoluteOffset(timeColW + colW * c1 + 1.5.dp, top)
                                .width(colW * (c2 - c1 + 1) - 3.dp)
                                .height(bottom - top)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                                // ui-lint-ok: drag selection outline
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)),
                        )
                    }
                }
                if (afterHoursByDay.isNotEmpty()) {
                    AfterHoursRow(
                        visibleDays = visibleDays,
                        timeColW = timeColW,
                        outerInset = outerInset,
                        afterHoursByDay = afterHoursByDay,
                        week = week,
                        currentWeek = currentWeek,
                        nowState = nowState,
                        colors = mintColors,
                        titleStyle = courseTitleStyle,
                        timeStyle = taskTimeStyle,
                        labelStyle = timeStyle,
                        cardStyle = cardStyle,
                        outline = outline,
                        variantColor = variantColor,
                        interactive = interactive && !reschedulePicking,
                        onOpenTask = onOpenTask,
                        onAfterHoursClick = onAfterHoursClick,
                    )
                }
            }
        }
    }
}

/**
 * 隔离单个课表块的实时进度读取：仅本周 (`week == currentWeek && nowState != null`) 经 `derivedStateOf` 计算，
 * 且非进行中的块返回值恒定不触发重组；非本周直接静态返回，零订阅。
 */
@Composable
private fun TimedProgressScope(
    week: Int,
    currentWeek: Int,
    today: LocalDate,
    nowState: State<LocalDateTime>?,
    start: LocalDateTime,
    end: LocalDateTime,
    top: Dp,
    bottom: Dp,
    periods: List<PeriodTime>,
    rowH: Dp,
    forceFinished: Boolean = false,
    content: @Composable (phase: TimePhase, progress: Float) -> Unit,
) {
    if (forceFinished || week < currentWeek) {
        content(TimePhase.FINISHED, 1f)
        return
    }
    if (week > currentWeek || nowState == null) {
        content(TimePhase.UPCOMING, 0f)
        return
    }
    val phaseProgress by remember(start, end, today, top, bottom, periods, rowH, nowState) {
        derivedStateOf {
            val now = nowState.value
            val phase = CourseProgress.phase(start, end, now)
            val progress =
                when (phase) {
                    TimePhase.UPCOMING -> {
                        0f
                    }

                    TimePhase.FINISHED -> {
                        1f
                    }

                    TimePhase.ONGOING -> {
                        val nowTimeY = if (start.toLocalDate() == today) calcTimetableNowY(periods, now.toLocalTime(), rowH) else null
                        val span = (bottom.value - top.value).takeIf { it > 0f }
                        if (nowTimeY != null && span != null) {
                            ((nowTimeY.value - top.value) / span).coerceIn(0f, 1f)
                        } else {
                            CourseProgress.fraction(start, end, now)
                        }
                    }
                }
            phase to progress
        }
    }
    content(phaseProgress.first, phaseProgress.second)
}

/** 课表格子里的一条待办：同一条重复待办每周各算一条。 */
internal data class BlockRow(
    val task: Task,
    val color: Int,
    val start: LocalDateTime,
    val timed: Boolean,
) {
    val minutes: Int get() = task.blockMinutes ?: 60
}

/** 课表框选：col1/col2 为可视列下标（0 until visibleDays.size），first/last 为节次序号（升序）。 */
private data class BoxSel(
    val col1: Int,
    val col2: Int,
    val first: Int,
    val last: Int,
)

/** 判断任务开始时刻是否严格位于当日最后一节下课之后（归入课表底部「课后」带，不挤进最后一节）。 */
internal fun isAfterLastPeriod(
    periods: List<PeriodTime>,
    start: LocalTime,
): Boolean {
    val lastEnd = periods.maxOfOrNull { it.end } ?: return false
    return !start.isBefore(lastEnd)
}

/** 一周网格里的占位矩形：并排 / 叠放计算用（day 1-7，top/bottom 为格内纵坐标，colorIndex 是这条的底色）。 */
internal data class LaneBox(
    val day: Int,
    val top: Dp,
    val bottom: Dp,
    val colorIndex: Int,
    /** 课程优先当叠放的正面卡：课是固定的锚，待办是可以挪的那一方。 */
    val course: Boolean = false,
    /** 同一网格行重叠时的次级排序键（当日秒数），保证正面卡始终是最早开始的项。 */
    val sortKey: Long = 0L,
    val customColor: Int? = null,
)

/** 同时段里一条块怎么摆。 */
internal data class Slot(
    /** 并排时第几道。 */
    val lane: Int = 0,
    /** 一共几道；1 = 整宽。 */
    val lanes: Int = 1,
    /** 列太窄、放不下两道：整簇改叠放，正面卡保持完整列宽并向右下错位露出背面卡。 */
    val stacked: Boolean = false,
    /** 叠放时被压住的成员不单独画。 */
    val hidden: Boolean = false,
    /** 同时段的块数；>1 就是冲突，底栏显示叠放计数。 */
    val overlap: Int = 1,
)

/** 叠放簇里背面露出的成员几何：保留自身实际起止时间 [top]..[bottom]，[depth] 为 1..[MAX_STACK_BACK_LAYERS]。 */
internal data class StackPeek(
    val day: Int,
    val top: Dp,
    val bottom: Dp,
    val colorIndex: Int,
    val depth: Int,
    val clusterMaxDepth: Int,
    val itemIndex: Int,
    val frontIndex: Int,
    val frontTop: Dp,
    val frontBottom: Dp,
    val customColor: Int? = null,
)

internal class SlotLayout(
    val slots: List<Slot>,
    /** 叠放簇背面按各自真实时间段错位露出的层次列表。 */
    val peeks: List<StackPeek>,
    /** 冲突簇的成员下标（只有 ≥2 条重叠的才收进来）。 */
    val groups: List<List<Int>>,
)

internal fun slotBlockSpan(
    colW: Dp,
    slot: Slot,
    outerInset: Dp = BlockOuterInset,
): Pair<Dp, Dp> {
    val laneW = (colW - outerInset * 2).coerceAtLeast(16.dp) / slot.lanes
    val shiftX = minOf(StackFrontShiftX, outerInset)
    return when {
        slot.lanes > 1 -> (outerInset + laneW * slot.lane) to (laneW - 2.dp).coerceAtLeast(8.dp)
        slot.stacked -> (outerInset - shiftX) to laneW
        else -> outerInset to laneW
    }
}

/**
 * 冲突摆放：按天把重叠的块聚成一簇。每道宽度够（≥ [MinLaneW]）就并排各占一道；
 * 不够就叠放——正面卡保持完整列宽，其余成员按各自实际时间段排入最多两层背面卡片向右下错位露出。
 */
internal fun layoutSlots(
    boxes: List<LaneBox>,
    colW: Dp,
    outerInset: Dp = BlockOuterInset,
): SlotLayout {
    val slots = Array(boxes.size) { Slot() }
    val peeks = ArrayList<StackPeek>()
    val groups = ArrayList<List<Int>>()
    for (day in 1..7) {
        val dayBoxes =
            boxes
                .withIndex()
                .filter { it.value.day == day }
                .sortedWith(compareBy({ it.value.top }, { it.value.bottom }))
        var cluster = ArrayList<Int>(2)
        var end = 0.dp

        fun flush() {
            if (cluster.size > 1) {
                // 课程在前、再按开始时间、再按长短：正面卡露出来的应该是那条最像「锚」的
                val ordered =
                    cluster.sortedWith(
                        Comparator { a, b ->
                            val ca = boxes[a]
                            val cb = boxes[b]
                            when {
                                ca.course != cb.course -> if (ca.course) -1 else 1
                                ca.top != cb.top -> ca.top.compareTo(cb.top)
                                ca.sortKey != cb.sortKey -> ca.sortKey.compareTo(cb.sortKey)
                                else -> cb.bottom.compareTo(ca.bottom)
                            }
                        },
                    )
                groups += ordered
                if ((colW - outerInset * 2) / cluster.size >= MinLaneW) {
                    ordered.forEachIndexed { lane, i -> slots[i] = Slot(lane = lane, lanes = cluster.size, overlap = cluster.size) }
                } else {
                    ordered.forEachIndexed { idx, i -> slots[i] = Slot(stacked = true, hidden = idx > 0, overlap = cluster.size) }
                    val frontIdx = ordered.first()
                    val front = boxes[frontIdx]
                    val backOrdered =
                        ordered
                            .drop(1)
                            .sortedWith(compareBy({ boxes[it].top }, { boxes[it].bottom }))
                    val layerEnds = Array(MAX_STACK_BACK_LAYERS) { (-1).dp }
                    val pending = ArrayList<StackPeek>(backOrdered.size)
                    for (itemIdx in backOrdered) {
                        val b = boxes[itemIdx]
                        val layer = layerEnds.indexOfFirst { it <= b.top }
                        if (layer >= 0) {
                            layerEnds[layer] = maxOf(layerEnds[layer], b.bottom)
                            pending +=
                                StackPeek(
                                    day = b.day,
                                    top = b.top,
                                    bottom = b.bottom,
                                    colorIndex = b.colorIndex,
                                    depth = layer + 1,
                                    clusterMaxDepth = 1,
                                    itemIndex = itemIdx,
                                    frontIndex = frontIdx,
                                    frontTop = front.top,
                                    frontBottom = front.bottom,
                                    customColor = b.customColor,
                                )
                        }
                    }
                    val maxDepth = pending.maxOfOrNull { it.depth } ?: 1
                    pending.forEach { peeks += it.copy(clusterMaxDepth = maxDepth) }
                }
            }
            cluster = ArrayList(2)
        }
        for ((i, b) in dayBoxes) {
            if (cluster.isNotEmpty() && b.top >= end) flush()
            end = if (cluster.isEmpty()) b.bottom else maxOf(end, b.bottom)
            cluster += i
        }
        if (cluster.isNotEmpty()) flush()
    }
    return SlotLayout(slots.toList(), peeks, groups)
}

/** 冲突簇里的一条：叠放的正面卡点开后列出来，用户自己挑要看哪条。 */
internal data class SlotEntry(
    val title: String,
    val detail: String,
    val colorIndex: Int,
    /** 排序用：同一簇里按实际开始时间排，和网格里的先后一致。 */
    val start: LocalDateTime,
    val cell: TimetableCell?,
    val task: Task?,
)

/** 冲突簇弹层请求，区分「同一时段重叠」与「课后多项安排」。 */
private data class SlotPick(
    val entries: List<SlotEntry>,
    val isAfterHours: Boolean = false,
)

/** 同一时段有多条安排：列出来让用户挑，而不是把彼此挤成看不动的碎片。 */
@Composable
private fun SlotSheet(
    pick: SlotPick?,
    onDismiss: () -> Unit,
    onOpen: (SlotEntry) -> Unit,
) {
    if (pick == null) return
    val active = pick.entries
    val titleRes = if (pick.isAfterHours) R.string.conflict_after_hours_title else R.string.conflict_slot_title
    var submitted by remember(pick) { mutableStateOf(false) }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text(
                stringResource(titleRes, active.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            // 扁平行（52dp 起步，与其它抽屉的操作行一致），不套卡片：四条卡叠起来太吵
            active.sortedBy { it.start }.forEach { e ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .mintClickable(enabled = !submitted, pressedScale = 0.98f) {
                            if (submitted) return@mintClickable
                            submitted = true
                            onOpen(e)
                        }.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(width = 4.dp, height = 32.dp)
                            .clip(CircleShape)
                            .background(MintTheme.colors.bg(e.colorIndex)),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(e.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun TaskBlock(
    task: Task,
    colorIndex: Int,
    start: LocalDateTime,
    minutes: Int,
    /** 同时段块数；>1 时底栏写「N 项」，点开由正面卡列出全部。 */
    overlap: Int,
    phase: TimePhase,
    progress: Float,
    colors: MintColors,
    titleStyle: TextStyle,
    timeStyle: TextStyle,
    onCommit: (LocalDateTime, Int) -> Unit,
    allowDrag: Boolean = true,
    interactive: Boolean = true,
    stacked: Boolean = false,
    wide: Boolean = false,
    cardStyle: TimetableCardStyle = TimetableCardStyle.Default,
    blockWidth: Dp = Dp.Unspecified,
    blockHeight: Dp = BaseRowH,
    contentWidthPx: Int = 0,
    textMeasurer: TextMeasurer? = null,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    // 与 CourseBlock 同款:圆角填色块、渐进/已结束退灰、同字号,无勾选圈;点击进编辑
    val scheme = MaterialTheme.colorScheme
    val palette = resolveCourseCardPalette(cardStyle, colorIndex, colors, scheme)
    val blockShape = RoundedCornerShape(cardStyle.effectiveCornerRadius(blockHeight, blockWidth))
    val haptics = LocalHapticFeedback.current
    var hPx by remember { mutableFloatStateOf(0f) }
    // 0 不动 / 1 整体移动 / 2 拖上边 / 3 拖下边
    var mode by remember { mutableIntStateOf(0) }
    // 拖动中的目标偏移，已经按 15 分钟吸附：视觉跟数值一致，不是松手才算
    var step by remember { mutableIntStateOf(0) }
    val active = mode != 0
    val dur = minutes.coerceAtLeast(15)
    val pxPerMin = if (hPx > 0f) hPx / dur.toFloat() else 0f
    val dy = step * pxPerMin

    // 拖动中的预览：起点、时长、终点
    val previewStart = if (mode == 2) start.plusMinutes(step.toLong()) else start
    val previewMin =
        when (mode) {
            2 -> dur - step
            3 -> dur + step
            else -> dur
        }
    val previewEnd = previewStart.plusMinutes(previewMin.toLong())

    // 拖动描边无须常驻动画协程，仅拖动态激活
    val dragBorder = if (active) MaterialTheme.colorScheme.primary else Color.Transparent

    val layer =
        if (mode == 2) {
            Modifier.graphicsLayer {
                translationY = dy
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = ((hPx - dy) / hPx.coerceAtLeast(1f)).coerceIn(0.1f, 6f)
            }
        } else if (mode == 3) {
            Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0f)
                scaleY = ((hPx + dy) / hPx.coerceAtLeast(1f)).coerceIn(0.1f, 6f)
            }
        } else if (mode == 1) {
            Modifier.graphicsLayer { translationY = dy }
        } else {
            Modifier
        }

    val effectivePhase = if (active) TimePhase.UPCOMING else phase
    val effectiveProgress = if (active) 0f else progress
    val textFg = rememberCourseProgressFg(palette.activeFg, effectivePhase)
    val stateDesc =
        when (effectivePhase) {
            TimePhase.ONGOING -> stringResource(R.string.course_progress_ongoing, (effectiveProgress * 100f).toInt().coerceIn(0, 100))
            TimePhase.FINISHED -> stringResource(R.string.course_progress_finished)
            TimePhase.UPCOMING -> null
        }

    val blockBorder =
        when {
            active -> 2.dp to dragBorder
            palette.borderWidth != null && palette.borderColor != null -> palette.borderWidth to palette.borderColor
            stacked -> 0.5.dp to textFg.copy(alpha = 0.08f)
            else -> null
        }
    Box(
        modifier
            .zIndex(if (active) 3f else 0f)
            .onSizeChanged { hPx = it.height.toFloat() }
            .then(layer)
            .then(if (interactive) Modifier.mintPressable(pressedScale = if (active) 1f else 0.97f) { onClick() } else Modifier)
            .then(if (stateDesc != null) Modifier.semantics { stateDescription = stateDesc } else Modifier)
            .pointerInput(dur, hPx, allowDrag) {
                if (!allowDrag || hPx <= 0f) return@pointerInput
                val pxPerMinute = hPx / dur.toFloat()
                val minResizePx = 48.dp.toPx()
                val edgePx = minOf(16.dp.toPx(), hPx * 0.25f)
                var dragDeltaPx = 0f

                /** 把手指位移换算成吸附后的分钟数，并按模式夹住上下限 */
                fun snapTo(rawMin: Float): Int {
                    val s = (rawMin / 15f).roundToInt() * 15
                    return when (mode) {
                        1 -> {
                            // 整天内随便挪：00:00 ~ 24:00 之间放得下就行
                            val maxUp = -start.toLocalTime().toSecondOfDay() / 60
                            val maxDown = 24 * 60 - dur - start.toLocalTime().toSecondOfDay() / 60
                            s.coerceIn(maxUp, maxDown)
                        }

                        2 -> {
                            s.coerceIn(15 - dur, dur - 15)
                        }

                        else -> {
                            s.coerceAtLeast(15 - dur)
                        }
                    }
                }

                detectDragGesturesAfterLongPress(
                    onDragStart = { off ->
                        val canResize = hPx >= minResizePx
                        mode =
                            when {
                                canResize && off.y < edgePx -> 2
                                canResize && off.y > hPx - edgePx -> 3
                                else -> 1
                            }
                        dragDeltaPx = 0f
                        step = 0
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragDeltaPx += amount.y
                        val next = snapTo(dragDeltaPx / pxPerMinute)
                        if (next != step) {
                            step = next
                            // 拖到新的 15 分钟档才给一声刻度音，而不是逐像素连续振
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    },
                    onDragEnd = {
                        if (step != 0) {
                            when (mode) {
                                1 -> onCommit(start.plusMinutes(step.toLong()), dur)
                                2 -> onCommit(start.plusMinutes(step.toLong()), dur - step)
                                3 -> onCommit(start, dur + step)
                            }
                        }
                        dragDeltaPx = 0f
                        step = 0
                        mode = 0
                    },
                    onDragCancel = {
                        dragDeltaPx = 0f
                        step = 0
                        mode = 0
                    },
                )
            },
    ) {
        val examDisplay =
            if (task.isExam) {
                JxfwSync.splitExamDisplay(task.title, stringResource(R.string.kind_exam))
            } else {
                null
            }
        val taskLoc =
            task.extra["location"]
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { LocalContext.current.formatRooms(it) }
                .orEmpty()
        val timeLabel =
            when {
                !active -> start.hm()
                mode == 3 -> previewEnd.hm()
                else -> previewStart.hm()
            }
        val displayTitle = examDisplay?.title ?: task.title
        val fittedTitle = rememberFittedTimetableTitle(displayTitle, titleStyle, maxLines = 4, contentWidthPx, textMeasurer)
        val titleSemantics =
            if (examDisplay != null || fittedTitle.text != displayTitle) {
                Modifier.clearAndSetSemantics {
                    text = AnnotatedString(displayTitle)
                    if (examDisplay != null) contentDescription = "${examDisplay.badgeFull} ${examDisplay.title}"
                }
            } else {
                Modifier
            }
        Column(
            Modifier
                .fillMaxSize()
                .clip(blockShape)
                .courseProgressBackground(
                    activeBg = palette.activeBg,
                    phase = effectivePhase,
                    progress = effectiveProgress,
                    axis = CourseProgressAxis.VERTICAL,
                    backgroundAlpha = palette.bgAlpha,
                ).then(if (blockBorder != null) Modifier.border(blockBorder.first, blockBorder.second, blockShape) else Modifier) // ui-lint-ok: timetable block style
                .padding(horizontal = if (wide) 6.dp else 4.5.dp, vertical = 6.dp),
        ) {
            if (overlap > 1 && !active) {
                if (wide) {
                    if (examDisplay != null) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(textFg.copy(alpha = 0.18f))
                                .padding(horizontal = 4.5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                examDisplay.badgeFull,
                                color = textFg,
                                style = timeStyle.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                    }
                    Text(
                        fittedTitle.text,
                        modifier = Modifier.weight(1f, fill = false).then(titleSemantics),
                        color = textFg,
                        style = fittedTitle.style,
                        fontWeight = FontWeight.Bold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            timeLabel,
                            modifier = Modifier.weight(1f, fill = false),
                            color = textFg.copy(alpha = 0.85f),
                            style = timeStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                        OverlapBadge(overlap = overlap, fg = textFg)
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (examDisplay != null) Arrangement.SpaceBetween else Arrangement.End,
                    ) {
                        if (examDisplay != null) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(textFg.copy(alpha = 0.18f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    examDisplay.badgeShort,
                                    color = textFg,
                                    style = timeStyle.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                )
                            }
                        }
                        OverlapBadge(overlap = overlap, fg = textFg)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        fittedTitle.text,
                        modifier = Modifier.weight(1f, fill = false).then(titleSemantics),
                        color = textFg,
                        style = fittedTitle.style,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        timeLabel,
                        color = textFg.copy(alpha = 0.85f),
                        style = timeStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                    )
                }
            } else {
                if (examDisplay != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(textFg.copy(alpha = 0.18f))
                            .padding(horizontal = 4.5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            if (wide) examDisplay.badgeFull else examDisplay.badgeShort,
                            color = textFg,
                            style = timeStyle.copy(fontSize = 9.sp, lineHeight = 10.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                }
                Text(
                    fittedTitle.text,
                    // 时间那行必须留得下：标题吃掉剩余空间，短块里自动收成省略号
                    modifier = Modifier.weight(1f, fill = false).then(titleSemantics),
                    color = textFg,
                    style = fittedTitle.style,
                    fontWeight = FontWeight.Bold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (taskLoc.isNotEmpty() && minutes >= 75) {
                    val fittedLoc = rememberFittedRoomStyle(taskLoc, timeStyle, contentWidthPx, textMeasurer)
                    Text(
                        taskLoc,
                        color = textFg.copy(alpha = 0.85f),
                        style = fittedLoc.style,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    timeLabel,
                    color = if (active) MaterialTheme.colorScheme.primary else textFg.copy(alpha = 0.85f),
                    style = timeStyle,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
        // 拖起来才出现的抓手：上边 = 改开始时间，下边 = 改结束时间；缩放淡入出现
        AnimatedVisibility(
            visible = active,
            enter = scaleIn(initialScale = 0.5f, animationSpec = MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = scaleOut(targetScale = 0.5f, animationSpec = MintTheme.spec()) + fadeOut(MintTheme.effects()),
            modifier = Modifier.align(Alignment.Center).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                Handle(Modifier.padding(top = 2.dp), palette.activeFg)
                Handle(Modifier.padding(bottom = 2.dp), palette.activeFg)
            }
        }
    }
}

@Composable
private fun Handle(
    modifier: Modifier,
    fg: Color,
) {
    Box(
        modifier
            .size(width = 22.dp, height = 4.dp)
            .clip(CircleShape)
            .background(fg.copy(alpha = 0.9f)),
    )
}

@Composable
private fun OverlapBadge(
    overlap: Int,
    fg: Color,
    modifier: Modifier = Modifier,
) {
    val desc = stringResource(R.string.conflict_count, overlap)
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(fg.copy(alpha = 0.16f))
            .semantics { contentDescription = desc }
            .padding(horizontal = 4.5.dp, vertical = 1.dp),
    ) {
        Text(
            "+${overlap - 1}",
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

/** 课表底部「课后」带：收容晚于最后一节下课的待办，避免被硬夹进最后一节制造假冲突。 */
@Composable
private fun AfterHoursRow(
    visibleDays: List<Int>,
    timeColW: Dp,
    outerInset: Dp,
    afterHoursByDay: Map<Int, List<BlockRow>>,
    week: Int,
    currentWeek: Int,
    nowState: State<LocalDateTime>?,
    colors: MintColors,
    titleStyle: TextStyle,
    timeStyle: TextStyle,
    labelStyle: TextStyle,
    cardStyle: TimetableCardStyle,
    outline: Color,
    variantColor: Color,
    interactive: Boolean,
    onOpenTask: (String) -> Unit,
    onAfterHoursClick: (List<SlotEntry>) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val resources = LocalResources.current
    val nowDt = nowState?.value
    Column(Modifier.fillMaxWidth().padding(top = GroupGap / 2)) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .drawBehind {
                    val startX = timeColW.toPx()
                    drawRect(
                        color = outline.copy(alpha = 0.7f),
                        topLeft = Offset(startX, 0f),
                        size = Size((size.width - startX).coerceAtLeast(0f), size.height),
                    )
                },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = stringResource(R.string.timetable_after_hours),
                modifier = Modifier.width(timeColW).padding(top = 6.dp),
                style = labelStyle,
                color = variantColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            for (dow in visibleDays) {
                val items = afterHoursByDay[dow].orEmpty()
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = outerInset),
                ) {
                    if (items.isNotEmpty()) {
                        val first = items.first()
                        val firstEnd = first.start.plusMinutes(first.minutes.toLong())
                        val phase =
                            when {
                                first.task.done || week < currentWeek -> TimePhase.FINISHED
                                week > currentWeek || nowDt == null -> TimePhase.UPCOMING
                                else -> CourseProgress.phase(first.start, firstEnd, nowDt)
                            }
                        val palette = resolveCourseCardPalette(cardStyle, first.color, colors, scheme)
                        val textFg = rememberCourseProgressFg(palette.activeFg, phase)
                        val pillShape = RoundedCornerShape(cardStyle.effectiveCornerRadius(44.dp, 46.dp))
                        val borderMod =
                            if (palette.borderWidth != null && palette.borderColor != null) {
                                // ui-lint-ok: timetable block style
                                Modifier.border(palette.borderWidth, palette.borderColor, pillShape)
                            } else {
                                Modifier
                            }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(pillShape)
                                .courseProgressBackground(
                                    activeBg = palette.activeBg,
                                    phase = phase,
                                    progress = if (phase == TimePhase.FINISHED) 1f else 0f,
                                    axis = CourseProgressAxis.VERTICAL,
                                    backgroundAlpha = palette.bgAlpha,
                                ).then(borderMod)
                                .then(
                                    if (interactive) {
                                        Modifier.mintPressable(pressedScale = 0.97f) {
                                            if (items.size > 1) {
                                                val entries =
                                                    items.map { b ->
                                                        val kindName =
                                                            resources.getString(
                                                                if (b.task.isExam) R.string.kind_exam else R.string.entity_task,
                                                            )
                                                        SlotEntry(
                                                            b.task.title,
                                                            "${b.start.hm()}–${b.start.plusMinutes(b.minutes.toLong()).hm()} · $kindName",
                                                            b.color,
                                                            b.start,
                                                            null,
                                                            b.task,
                                                        )
                                                    }
                                                onAfterHoursClick(entries)
                                            } else {
                                                onOpenTask(first.task.id)
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                ).padding(horizontal = 4.5.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (items.size > 1) {
                                OverlapBadge(
                                    overlap = items.size,
                                    fg = textFg,
                                    modifier = Modifier.align(Alignment.End),
                                )
                            }
                            Text(
                                first.task.title,
                                color = textFg,
                                style = titleStyle,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                first.start.hm(),
                                color = textFg.copy(alpha = 0.85f),
                                style = timeStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseStickyNoteTab(
    count: Int,
    colors: MintColors,
    finished: Boolean,
    modifier: Modifier = Modifier,
) {
    val desc = stringResource(R.string.course_card_todos_desc, count)
    Row(
        modifier
            .graphicsLayer {
                rotationZ = -4f
                alpha = if (finished) 0.78f else 1f
                shadowElevation = 2.5.dp.toPx()
                shape = StickyTabShape
                clip = false
            }.background(colors.stickyBg, StickyTabShape)
            // ui-lint-ok: sticky note tab style
            .border(0.75.dp, colors.stickyBorder, StickyTabShape)
            .semantics { contentDescription = desc }
            .padding(horizontal = 4.dp, vertical = 1.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
    ) {
        Icon(
            Icons.Rounded.StickyNote2,
            null,
            tint = colors.stickyFg,
            modifier = Modifier.size(10.dp),
        )
        Text(
            "$count",
            color = colors.stickyFg,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 10.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun CourseBlock(
    cell: TimetableCell,
    showTeacher: Boolean,
    showRoom: Boolean = true,
    interactive: Boolean = true,
    allowDrag: Boolean = false,
    periodCount: Int = 12,
    visibleDays: List<Int> = resolveTimetableVisibleDays(showWeekend = true, weekStartsMonday = true),
    colWidthPx: Float = 0f,
    rowHeightPx: Float = 0f,
    onDragStart: () -> Unit = {},
    onDragCommit: (targetDow: Int, targetStartPeriod: Int, targetEndPeriod: Int) -> Unit = { _, _, _ -> },
    /** 同时段块数；>1 时卡片底角显示叠放计数，点开由这张正面卡列出全部。 */
    overlap: Int,
    stacked: Boolean = false,
    isPreviewConflict: Boolean = false,
    todoCount: Int = 0,
    /** 块宽是否 ≥64dp（宽列加「@」前缀区分教室）。由调用方按已知的块宽传入，
     *  不再每个块起一个 BoxWithConstraints 子组合（一页 30 块 = 30 次 subcompose）。 */
    wide: Boolean,
    phase: TimePhase,
    progress: Float,
    colors: MintColors,
    titleStyle: TextStyle,
    roomStyle: TextStyle,
    cardStyle: TimetableCardStyle = TimetableCardStyle.Default,
    blockWidth: Dp = Dp.Unspecified,
    blockHeight: Dp = BaseRowH,
    contentWidthPx: Int = 0,
    textMeasurer: TextMeasurer? = null,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val o = cell.occ
    val scheme = MaterialTheme.colorScheme
    val palette = resolveCourseCardPalette(cardStyle, o.course.colorIndex, colors, scheme, o.course.customColor)
    val blockShape = RoundedCornerShape(cardStyle.effectiveCornerRadius(blockHeight, blockWidth))
    val rows = (o.endPeriod - o.startPeriod + 1).coerceAtLeast(1)
    val isRemoved = cell.kind == CellKind.REMOVED
    val diffAccent =
        when (cell.kind) {
            CellKind.ADDED -> colors.added
            CellKind.MODIFIED -> colors.modified
            CellKind.REMOVED -> colors.removed
            CellKind.NORMAL -> Color.Transparent
        }
    val textFg =
        when (cell.kind) {
            CellKind.REMOVED -> colors.removed
            CellKind.ADDED, CellKind.MODIFIED -> scheme.onSurface
            CellKind.NORMAL -> rememberCourseProgressFg(palette.activeFg, phase)
        }
    val stateDesc =
        if (isRemoved) {
            null
        } else {
            when (phase) {
                TimePhase.ONGOING -> stringResource(R.string.course_progress_ongoing, (progress * 100f).toInt().coerceIn(0, 100))
                TimePhase.FINISHED -> stringResource(R.string.course_progress_finished)
                TimePhase.UPCOMING -> null
            }
        }
    val bgMod =
        when (cell.kind) {
            CellKind.REMOVED -> {
                Modifier.background(lerp(scheme.surfaceContainerHigh, colors.removed, 0.14f))
            }

            CellKind.ADDED, CellKind.MODIFIED -> {
                Modifier.background(lerp(scheme.surfaceContainerHigh, diffAccent, 0.16f))
            }

            CellKind.NORMAL -> {
                Modifier.courseProgressBackground(
                    activeBg = palette.activeBg,
                    phase = phase,
                    progress = progress,
                    axis = CourseProgressAxis.VERTICAL,
                    backgroundAlpha = palette.bgAlpha,
                )
            }
        }
    val resolvedBorder =
        when {
            isPreviewConflict -> 1.5.dp to colors.removed
            cell.kind == CellKind.ADDED -> 1.25.dp to colors.added
            cell.kind == CellKind.MODIFIED -> 1.25.dp to colors.modified
            cell.kind == CellKind.REMOVED -> null
            palette.borderWidth != null && palette.borderColor != null -> palette.borderWidth to palette.borderColor
            stacked -> 0.5.dp to textFg.copy(alpha = 0.08f)
            else -> null
        }
    val cornerRadiusDp = cardStyle.effectiveCornerRadius(blockHeight, blockWidth)
    val haptics = LocalHapticFeedback.current
    var hPx by remember { mutableFloatStateOf(0f) }
    // 0 不动 / 1 整体移动（跨星期+跨节次） / 2 拖上边调开始节次 / 3 拖下边调结束节次
    var dragMode by remember { mutableIntStateOf(0) }
    var dragDayDelta by remember { mutableIntStateOf(0) }
    var dragPeriodDelta by remember { mutableIntStateOf(0) }
    val dragActive = dragMode != 0
    val origDow = o.date.dayOfWeek.value
    val origCol = visibleDays.indexOf(origDow)
    val origStart = o.startPeriod
    val origEnd = o.endPeriod
    val stepRowPx = rowHeightPx.takeIf { it > 0f } ?: (hPx / rows.toFloat().coerceAtLeast(1f))
    val dragLayer =
        when (dragMode) {
            1 -> {
                Modifier.graphicsLayer {
                    translationX = dragDayDelta * colWidthPx
                    translationY = dragPeriodDelta * stepRowPx
                }
            }

            2 -> {
                val dy = dragPeriodDelta * stepRowPx
                Modifier.graphicsLayer {
                    translationY = dy
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleY = ((hPx - dy) / hPx.coerceAtLeast(1f)).coerceIn(0.2f, 6f)
                }
            }

            3 -> {
                val dy = dragPeriodDelta * stepRowPx
                Modifier.graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleY = ((hPx + dy) / hPx.coerceAtLeast(1f)).coerceIn(0.2f, 6f)
                }
            }

            else -> {
                Modifier
            }
        }
    val dragGestureMod =
        if (allowDrag && colWidthPx > 0f && stepRowPx > 0f) {
            Modifier.pointerInput(origDow, origCol, origStart, origEnd, periodCount, visibleDays, colWidthPx, stepRowPx, allowDrag) {
                val minResizePx = 48.dp.toPx()
                val edgePx = minOf(16.dp.toPx(), hPx * 0.25f)
                var accX = 0f
                var accY = 0f
                val maxP = periodCount.coerceAtLeast(1)
                val span = (origEnd - origStart).coerceAtLeast(0)
                detectDragGesturesAfterLongPress(
                    onDragStart = { off ->
                        onDragStart()
                        val canResize = hPx >= minResizePx
                        dragMode =
                            when {
                                canResize && off.y < edgePx -> 2
                                canResize && off.y > hPx - edgePx -> 3
                                else -> 1
                            }
                        accX = 0f
                        accY = 0f
                        dragDayDelta = 0
                        dragPeriodDelta = 0
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        accX += amount.x
                        accY += amount.y
                        val nextDay =
                            if (dragMode == 1 && origCol >= 0) {
                                (accX / colWidthPx).roundToInt().coerceIn(-origCol, visibleDays.lastIndex - origCol)
                            } else {
                                0
                            }
                        val rawPeriodDelta = (accY / stepRowPx).roundToInt()
                        val nextPeriod =
                            when (dragMode) {
                                1 -> rawPeriodDelta.coerceIn(1 - origStart, maxP - origEnd)
                                2 -> rawPeriodDelta.coerceIn(1 - origStart, span)
                                3 -> rawPeriodDelta.coerceIn(-span, maxP - origEnd)
                                else -> 0
                            }
                        if (nextDay != dragDayDelta || nextPeriod != dragPeriodDelta) {
                            dragDayDelta = nextDay
                            dragPeriodDelta = nextPeriod
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    },
                    onDragEnd = {
                        val m = dragMode
                        val dDelta = dragDayDelta
                        val pDelta = dragPeriodDelta
                        dragMode = 0
                        dragDayDelta = 0
                        dragPeriodDelta = 0
                        if (dDelta != 0 || pDelta != 0) {
                            when (m) {
                                1 -> {
                                    onDragCommit(
                                        resolveCourseDragTargetDay(visibleDays, origDow, dDelta),
                                        origStart + pDelta,
                                        origEnd + pDelta,
                                    )
                                }

                                2 -> {
                                    onDragCommit(origDow, origStart + pDelta, origEnd)
                                }

                                3 -> {
                                    onDragCommit(origDow, origStart, origEnd + pDelta)
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        dragMode = 0
                        dragDayDelta = 0
                        dragPeriodDelta = 0
                    },
                )
            }
        } else {
            Modifier
        }
    Box(
        modifier
            .zIndex(if (dragActive) 4f else 0f)
            .onSizeChanged { hPx = it.height.toFloat() }
            .then(dragLayer)
            .then(if (interactive) Modifier.mintPressable(pressedScale = if (dragActive) 1f else 0.97f) { onClick() } else Modifier)
            .then(dragGestureMod),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (isRemoved) Modifier.graphicsLayer { alpha = 0.72f } else Modifier)
                .clip(blockShape)
                .then(bgMod)
                // ui-lint-ok: drag highlight ring
                .then(if (dragActive) Modifier.border(2.dp, scheme.primary, blockShape) else Modifier)
                .then(
                    if (isRemoved) {
                        Modifier.drawBehind {
                            val strokePx = 1.25.dp.toPx()
                            val inset = strokePx / 2f
                            val radiusPx = cornerRadiusDp.toPx()
                            drawRoundRect(
                                color = colors.removed.copy(alpha = 0.75f),
                                topLeft = Offset(inset, inset),
                                size = Size(size.width - strokePx, size.height - strokePx),
                                cornerRadius = CornerRadius(radiusPx, radiusPx),
                                style =
                                    Stroke(
                                        width = strokePx,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f),
                                    ),
                            )
                        }
                    } else {
                        Modifier
                    },
                ).then(if (stateDesc != null) Modifier.semantics { stateDescription = stateDesc } else Modifier)
                // ui-lint-ok: timetable block style
                .then(if (resolvedBorder != null) Modifier.border(resolvedBorder.first, resolvedBorder.second, blockShape) else Modifier),
        ) {
            val strike = if (isRemoved) TextDecoration.LineThrough else null
            val ctx = LocalContext.current
            val roomText = remember(o.room, ctx) { if (o.room.isNotBlank()) ctx.formatRooms(o.room) else "" }
            val examFallback = stringResource(R.string.kind_exam)
            val shiftBadge = stringResource(R.string.shift_course_name)
            val seatSuffix = stringResource(R.string.widget_exam_seat_suffix)
            val examDisplay =
                if (o.course.isExam) {
                    remember(o.course.name, examFallback) { JxfwSync.splitExamDisplay(o.course.name, examFallback) }
                } else {
                    null
                }
            val isShift = o.course.isShift && examDisplay == null
            val seatText =
                if (o.course.isExam) {
                    remember(o.course.note, seatSuffix) { JxfwSync.extractExamSeat(o.course.note)?.let { "$it$seatSuffix" } }
                } else {
                    null
                }
            val displayTitle = examDisplay?.title ?: o.course.name
            val hasBadge = examDisplay != null || isShift
            val titleMaxLines =
                if (hasBadge) {
                    when {
                        rows >= 3 -> 4
                        rows == 2 -> 3
                        else -> 1
                    }
                } else {
                    when {
                        rows >= 3 -> 4
                        rows == 2 -> if (overlap > 1) 3 else 4
                        else -> if (overlap > 1) 1 else 2
                    }
                }
            val fittedTitle = rememberFittedTimetableTitle(displayTitle, titleStyle, titleMaxLines, contentWidthPx, textMeasurer)
            val titleSemantics =
                if (hasBadge || fittedTitle.text != displayTitle) {
                    Modifier.clearAndSetSemantics {
                        text = AnnotatedString(displayTitle)
                        if (examDisplay != null) {
                            contentDescription = "${examDisplay.badgeFull} ${examDisplay.title}"
                        } else if (isShift) {
                            contentDescription = "$shiftBadge $displayTitle"
                        }
                    }
                } else {
                    Modifier
                }
            val vPad = if (rows == 1 && hasBadge) 4.dp else 6.dp
            val hPad = if (wide) 6.dp else 4.5.dp
            Column(Modifier.fillMaxSize().padding(horizontal = hPad, vertical = vPad)) {
                Column(Modifier.weight(1f)) {
                    if (examDisplay != null || isShift) {
                        val badgeLabel =
                            if (examDisplay != null) {
                                if (wide) examDisplay.badgeFull else examDisplay.badgeShort
                            } else {
                                shiftBadge
                            }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(textFg.copy(alpha = 0.18f))
                                .padding(horizontal = 4.5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                badgeLabel,
                                color = textFg,
                                style = roomStyle.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                        }
                        Spacer(Modifier.height(if (rows == 1) 1.5.dp else 3.dp))
                    }
                    Text(
                        fittedTitle.text,
                        modifier = titleSemantics,
                        color = textFg,
                        style = fittedTitle.style,
                        fontWeight = FontWeight.Bold,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = strike,
                    )
                    if (examDisplay != null) {
                        val locLine =
                            if (wide) {
                                JxfwSync.formatExamLocation(roomText, o.course.note, seatSuffix).orEmpty()
                            } else {
                                roomText
                            }
                        if (locLine.isNotEmpty()) {
                            val displayLoc = if (wide) "@$locLine" else locLine
                            val fittedLoc = rememberFittedRoomStyle(displayLoc, roomStyle, contentWidthPx, textMeasurer)
                            Text(
                                fittedLoc.text,
                                color = textFg.copy(alpha = 0.85f),
                                style = fittedLoc.style,
                                maxLines = if (rows == 1 || fittedLoc.singleLine) 1 else 2,
                                softWrap = !fittedLoc.singleLine,
                                overflow = TextOverflow.Ellipsis,
                                textDecoration = strike,
                            )
                        }
                        if (!wide && seatText != null && rows >= 2) {
                            Text(
                                seatText,
                                color = textFg.copy(alpha = 0.72f),
                                style = roomStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textDecoration = strike,
                            )
                        }
                    } else if (showRoom && roomText.isNotEmpty()) {
                        val teacherLine = if (showTeacher && rows >= 2 && o.course.teacher.isNotBlank()) 1 else 0
                        val roomMaxLines =
                            (blockHeight - 16.dp - 26.dp - 12.dp * teacherLine).div(12.dp).toInt().coerceAtLeast(2)
                        val displayRoom = if (wide) "@" + roomText else roomText
                        val fittedRoom = rememberFittedRoomStyle(displayRoom, roomStyle, contentWidthPx, textMeasurer)
                        Text(
                            fittedRoom.text,
                            modifier = Modifier.weight(1f, fill = false),
                            color = textFg.copy(alpha = 0.85f),
                            style = fittedRoom.style,
                            maxLines = if (fittedRoom.singleLine) 1 else roomMaxLines,
                            softWrap = !fittedRoom.singleLine,
                            overflow = TextOverflow.Ellipsis,
                            textDecoration = strike,
                        )
                    }
                    if (showTeacher && rows >= 2 && o.course.teacher.isNotBlank()) {
                        Text(
                            o.course.teacher,
                            color = textFg.copy(alpha = 0.75f),
                            style = roomStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (o.rescheduled) {
                        Text(
                            stringResource(R.string.rescheduled),
                            color = textFg,
                            style = roomStyle,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (overlap > 1) {
                    OverlapBadge(
                        overlap = overlap,
                        fg = textFg,
                        modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
                    )
                }
            }
        }
        if (todoCount > 0) {
            CourseStickyNoteTab(
                count = todoCount,
                colors = colors,
                finished = phase == TimePhase.FINISHED,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp),
            )
        }
    }
}

private data class FittedTimetableTitle(
    val text: String,
    val style: TextStyle,
)

private data class FittedRoomStyle(
    val text: String,
    val style: TextStyle,
    val singleLine: Boolean,
)

private val LeadingSingleCharSpaceRegex = Regex("""^([\u4E00-\u9FFFA-Za-z0-9])\s+""")

/**
 * 教室/地点编号（如「教 3-204」「实4-407A」）尽量保持单行不因空格或连字符拆行：
 * 先将首字后的空格收敛为窄不换行空格（避免「教 / 3-204」首行单字），再在 8sp~baseSize 之间微调字号与字距使其单行完整显示；
 * 过长的多地点文案则回退正常换行，并同样防止首行单字成行。
 */
@Composable
private fun rememberFittedRoomStyle(
    text: String,
    baseStyle: TextStyle,
    maxWidthPx: Int,
    textMeasurer: TextMeasurer?,
): FittedRoomStyle {
    val compactText = remember(text) { LeadingSingleCharSpaceRegex.replace(text, "$1\u202F") }
    if (textMeasurer == null || maxWidthPx <= 0 || compactText.isEmpty() || compactText.length > 12 || compactText.contains('\n')) {
        return FittedRoomStyle(compactText, baseStyle, singleLine = false)
    }
    return remember(compactText, baseStyle, maxWidthPx) {
        val baseSize = baseStyle.fontSize.value
        val baseLh = baseStyle.lineHeight.value
        val constraints = Constraints(maxWidth = maxWidthPx)
        val deltas = floatArrayOf(0f, 0.5f, 1.0f, 1.5f, 2.0f)
        for (d in deltas) {
            val sz = (baseSize - d).coerceAtLeast(8f)
            val lh = baseLh * (sz / baseSize)
            val candidate =
                baseStyle.copy(
                    fontSize = sz.sp,
                    lineHeight = lh.sp,
                    letterSpacing = if (d > 0f) (-0.25).sp else baseStyle.letterSpacing,
                )
            val layout =
                textMeasurer.measure(
                    text = compactText,
                    style = candidate,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = constraints,
                )
            if (!layout.hasVisualOverflow) {
                return@remember FittedRoomStyle(compactText, candidate, singleLine = true)
            }
            if (sz <= 8f) break
        }
        FittedRoomStyle(compactText, baseStyle, singleLine = false)
    }
}

private val ShortSuffixLineRegex = Regex("""^[\(（][0-9A-Za-z]{1,2}[\)）]$""")

/**
 * 窄列课表标题自适应排版：
 * 1) 优先在可读范围内微调字号与字距（最多缩 2sp，不低于 9sp），消除任意行（含首行、末行）单字成行及孤立括号序号；
 * 2) 若因「单字 + 英文/数字长词」（如「微 Python」「C 语言」）导致首行单字，先收紧空格并在长词内部开放断行点；
 * 3) 若缩到下限仍有末行单字（如极窄屏 4 字课名「劳动教育」），保持舒适字号并从上一行匀 1 字均衡折行（2+2）。
 */
@Composable
private fun rememberFittedTimetableTitle(
    title: String,
    baseStyle: TextStyle,
    maxLines: Int,
    maxWidthPx: Int,
    textMeasurer: TextMeasurer?,
): FittedTimetableTitle {
    if (textMeasurer == null || maxWidthPx <= 0 || title.length <= 2 || title.contains('\n')) {
        return FittedTimetableTitle(title, baseStyle)
    }
    return remember(title, baseStyle, maxLines, maxWidthPx) {
        val baseSize = baseStyle.fontSize.value
        val baseLh = baseStyle.lineHeight.value
        val constraints = Constraints(maxWidth = maxWidthPx)
        val normalized = LeadingSingleCharSpaceRegex.replace(title, "$1\u202F")

        fun hasAwkwardLine(
            raw: String,
            layout: androidx.compose.ui.text.TextLayoutResult,
        ): Boolean {
            if (layout.lineCount <= 1) return false
            for (i in 0 until layout.lineCount) {
                val start = layout.getLineStart(i).coerceIn(0, raw.length)
                val end = layout.getLineEnd(i, visibleEnd = true).coerceIn(start, raw.length)
                val seg = raw.substring(start, end).trim()
                if (seg.isEmpty()) continue
                if (seg.length == 1 && seg[0] != '…') return true
                if (i == layout.lineCount - 1 && ShortSuffixLineRegex.matches(seg)) return true
            }
            return false
        }

        val deltas = floatArrayOf(0f, 0.5f, 1.0f, 1.5f, 2.0f)
        var baseLayout: androidx.compose.ui.text.TextLayoutResult? = null
        for (d in deltas) {
            val sz = (baseSize - d).coerceAtLeast(9f)
            val lh = baseLh * (sz / baseSize)
            val candidate =
                baseStyle.copy(
                    fontSize = sz.sp,
                    lineHeight = lh.sp,
                    letterSpacing = if (d >= 1.0f) (-0.2).sp else baseStyle.letterSpacing,
                )
            val measureStyle = candidate.copy(fontWeight = FontWeight.Bold)
            val layout =
                textMeasurer.measure(
                    text = normalized,
                    style = measureStyle,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    constraints = constraints,
                )
            if (d == 0f) baseLayout = layout
            if (!hasAwkwardLine(normalized, layout) && (!layout.hasVisualOverflow || d == 0f)) {
                return@remember FittedTimetableTitle(normalized, candidate)
            }
            if (sz <= 9f) break
        }

        val layout = baseLayout
        if (layout != null && layout.lineCount >= 2) {
            // 首行单字（如「微Python」「教3-204」因后续长串不可断开）：在长 ASCII 串内注入零宽断行点，让首行吃满空间
            val firstStart = layout.getLineStart(0).coerceIn(0, normalized.length)
            val firstEnd = layout.getLineEnd(0, visibleEnd = true).coerceIn(firstStart, normalized.length)
            if (normalized.substring(firstStart, firstEnd).trim().length == 1) {
                val breakable =
                    buildString(normalized.length * 2) {
                        normalized.forEachIndexed { idx, ch ->
                            append(ch)
                            if (idx > 0 && idx < normalized.lastIndex && ch.code < 128 && normalized[idx + 1].code < 128) {
                                append('\u200B')
                            }
                        }
                    }
                val retry =
                    textMeasurer.measure(
                        text = breakable,
                        style = baseStyle.copy(fontWeight = FontWeight.Bold),
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        constraints = constraints,
                    )
                if (!hasAwkwardLine(breakable, retry)) {
                    return@remember FittedTimetableTitle(breakable, baseStyle)
                }
            }

            // 末行单字：保持原字号，从倒数第二行匀 1 字到末行（如「劳动教/育」→「劳动/教育」）
            if (!layout.hasVisualOverflow) {
                val lastIdx = layout.lineCount - 1
                val prevStart = layout.getLineStart(lastIdx - 1)
                val lastStart = layout.getLineStart(lastIdx)
                val lastEnd = layout.getLineEnd(lastIdx, visibleEnd = true)
                val lastLen = normalized.substring(lastStart, lastEnd).trim().length
                if (lastLen == 1 && lastStart - prevStart >= 3) {
                    val split = lastStart - 1
                    val balanced = normalized.substring(0, split) + "\n" + normalized.substring(split)
                    return@remember FittedTimetableTitle(balanced, baseStyle)
                }
            }
        }
        FittedTimetableTitle(normalized, baseStyle)
    }
}

@Composable
private fun ReschedulePickBanner(
    courseName: String,
    onCancel: () -> Unit,
) {
    MintCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.GridView,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.reschedule_pick_banner, courseName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
fun Stepper(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    display: (Int) -> String = { it.toString() },
    onChange: (Int) -> Unit,
) {
    val inGroup = app.goke.ui.components.LocalInExpressiveGroup.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = if (inGroup) 16.dp else 4.dp, vertical = if (inGroup) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        app.goke.ui.components.CompactStepper(
            value = value,
            min = min,
            max = max,
            display = display,
            onChange = onChange,
            valueMinWidth = 44.dp,
        )
    }
}

@Composable
internal fun TimetableQuickSettingsSheet(
    visible: Boolean,
    settings: Settings,
    weekendOverride: Boolean? = null,
    onToggleWeekend: (Boolean) -> Unit,
    onResetWeekendOverride: () -> Unit = {},
    onToggleTeacher: (Boolean) -> Unit,
    onToggleWeekStartsMonday: (Boolean) -> Unit,
    onOpenStyle: () -> Unit,
    onOpenPeriods: () -> Unit,
    onOpenEditTimetable: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val hasWeekendOverride = weekendOverride != null
    val effectiveShowWeekend = weekendOverride ?: settings.showWeekend
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.timetable_quick_settings),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            ExpressiveGroup(title = stringResource(R.string.timetable_quick_display_section)) {
                item {
                    SwitchRow(
                        title = stringResource(R.string.timetable_show_weekend),
                        subtitle =
                            if (hasWeekendOverride) {
                                stringResource(R.string.timetable_weekend_override_active_hint)
                            } else {
                                null
                            },
                        checked = effectiveShowWeekend,
                        onChange = onToggleWeekend,
                    )
                }
                if (hasWeekendOverride) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onResetWeekendOverride)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.timetable_weekend_reset_to_global),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text =
                                    stringResource(
                                        if (settings.showWeekend) {
                                            R.string.timetable_weekend_global_on
                                        } else {
                                            R.string.timetable_weekend_global_off
                                        },
                                    ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.timetable_show_teacher),
                        checked = settings.showTeacher,
                        onChange = onToggleTeacher,
                    )
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.timetable_week_starts_monday),
                        subtitle =
                            if (!effectiveShowWeekend) {
                                stringResource(R.string.timetable_week_starts_monday_weekend_hidden_hint)
                            } else {
                                null
                            },
                        checked = settings.weekStartsMonday,
                        enabled = effectiveShowWeekend,
                        onChange = onToggleWeekStartsMonday,
                    )
                }
            }
            ExpressiveGroup(title = stringResource(R.string.timetable_quick_links_section)) {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_card_style),
                        icon = Icons.Rounded.CalendarViewWeek,
                        onClick = onOpenStyle,
                    )
                }
                item {
                    NavRow(
                        title = stringResource(R.string.edit_periods),
                        icon = Icons.Rounded.Schedule,
                        onClick = onOpenPeriods,
                    )
                }
                item {
                    NavRow(
                        title = stringResource(R.string.edit_timetable),
                        icon = Icons.Rounded.Edit,
                        onClick = onOpenEditTimetable,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimetableImportSheet(
    visible: Boolean,
    loggedIn: Boolean,
    onDismiss: () -> Unit,
    onImportJxfw: () -> Unit,
    onImportFile: () -> Unit,
    onImportShare: () -> Unit,
    onImportShift: () -> Unit,
) {
    if (!visible) return
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.timetable_import_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            TimetableImportHubChannels(
                loggedIn = loggedIn,
                onImportJxfw = onImportJxfw,
                onImportShare = onImportShare,
                onImportFile = onImportFile,
                onCreateSemester = null,
                onImportShift = onImportShift,
            )
        }
    }
}

@Composable
private fun TimetableExportSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    snap: Snapshot,
    st: Settings,
    week: Int,
    semesterId: String? = null,
    onQuickShare: () -> Unit,
) {
    if (!visible) return
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    val targetSem = remember(snap, semesterId) { snap.live().resolveSemester(semesterId) }
    var busy by remember { mutableStateOf(false) }

    fun exportAndShare(
        mime: String,
        buildFile: suspend () -> java.io.File?,
    ) {
        if (busy) return
        if (targetSem == null) {
            actions.toast(resources.getString(R.string.timetable_export_no_semester))
            return
        }
        scope.launch {
            busy = true
            try {
                val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { buildFile() }
                if (f != null) {
                    onDismiss()
                    Sharing.share(ctx, f, mime)
                } else {
                    actions.toast(resources.getString(R.string.export_failed))
                }
            } catch (_: Throwable) {
                actions.toast(resources.getString(R.string.export_failed))
            } finally {
                busy = false
            }
        }
    }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.timetable_export_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = if (targetSem != null) 2.dp else 8.dp),
            )
            targetSem?.let { sem ->
                Text(
                    stringResource(R.string.timetable_export_target_semester, sem.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            ExpressiveGroup(modifier = Modifier.padding(bottom = 10.dp)) {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_export_quick_share),
                        icon = Icons.Rounded.Cloud,
                        trailing = stringResource(R.string.share_experimental_tag),
                        enabled = !busy,
                        onClick = onQuickShare,
                    )
                }
            }
            ExpressiveGroup {
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_export_xlsx),
                        icon = Icons.Rounded.GridView,
                        enabled = !busy,
                    ) {
                        exportAndShare(Sharing.MIME_XLSX) {
                            Sharing.exportTimetableXlsx(
                                ctx,
                                snap,
                                showTeacher = st.showTeacher,
                                displayName = shareState.displayName.takeIf { it.isNotBlank() },
                                semesterId = targetSem?.id ?: semesterId,
                            )
                        }
                    }
                }
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_export_ics),
                        icon = Icons.Rounded.DateRange,
                        enabled = !busy,
                    ) {
                        exportAndShare(Sharing.MIME_ICS) {
                            Sharing.exportTimetableIcs(
                                ctx,
                                snap,
                                displayName = shareState.displayName.takeIf { it.isNotBlank() },
                                semesterId = targetSem?.id ?: semesterId,
                            )
                        }
                    }
                }
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_export_json),
                        icon = Icons.Rounded.IosShare,
                        enabled = !busy,
                    ) {
                        exportAndShare(Sharing.MIME_JSON) {
                            Sharing.exportTimetableJson(
                                ctx,
                                snap,
                                displayName = shareState.displayName,
                                semesterId = targetSem?.id ?: semesterId,
                            )
                        }
                    }
                }
                item {
                    NavRow(
                        title = stringResource(R.string.timetable_export_png),
                        icon = Icons.Rounded.Image,
                        enabled = !busy,
                    ) {
                        exportAndShare(Sharing.MIME_PNG) {
                            Sharing.exportTimetableImage(
                                ctx,
                                snap,
                                st,
                                week,
                                semesterId = targetSem?.id ?: semesterId,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekPickerSheet(
    visible: Boolean,
    sem: Semester,
    cal: SemesterCalendar,
    selectedWeek: Int,
    currentWeek: Int,
    onSelectWeek: (Int) -> Unit,
    onPreviewWeek: ((Int) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val scheme = MaterialTheme.colorScheme
    val totalWeeks = sem.totalWeeks.coerceAtLeast(1)
    val clampedSelectedWeek = selectedWeek.coerceIn(1, totalWeeks)
    val start = remember(cal, clampedSelectedWeek) { cal.weekStart(clampedSelectedWeek) }
    val end = remember(cal, clampedSelectedWeek) { cal.weekEnd(clampedSelectedWeek) }
    val dateRange =
        if (start.monthValue == end.monthValue) {
            stringResource(R.string.week_range_same_month, start.monthValue, start.dayOfMonth, end.dayOfMonth)
        } else {
            stringResource(R.string.week_range, start.monthValue, start.dayOfMonth, end.monthValue, end.dayOfMonth)
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (sem.name.isNotBlank()) {
                Text(
                    text = stringResource(R.string.timetable_pick_week_subtitle, sem.name, totalWeeks),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            WeekScrubberBar(
                selectedWeek = clampedSelectedWeek,
                currentWeek = currentWeek,
                totalWeeks = totalWeeks,
                subtitle = dateRange,
                weekTitle = { w -> resources.getString(R.string.week_n, w) },
                currentWeekBadge = stringResource(R.string.bucket_this_week),
                jumpToCurrentLabel =
                    if (currentWeek in 1..totalWeeks) {
                        stringResource(R.string.back_to_this_week)
                    } else {
                        ""
                    },
                onSelect = onSelectWeek,
                onScrubWeek = onPreviewWeek,
                onJumpCurrent = { onSelectWeek(currentWeek) },
            )
        }
    }
}

@Composable
private fun formatCancelledSlotMeta(item: CancelledCourseOccurrence): String {
    val ctx = LocalContext.current
    val dayText = ctx.weekdayShort(item.course.dayOfWeek)
    val base =
        if (item.startPeriod == item.endPeriod) {
            stringResource(R.string.cancelled_slot_meta_single, dayText, item.startPeriod)
        } else {
            stringResource(R.string.cancelled_slot_meta, dayText, item.startPeriod, item.endPeriod)
        }
    return if (item.room.isNotBlank()) "$base · ${ctx.formatRooms(item.room)}" else base
}

@Composable
private fun CancelledGhostSheet(
    item: CancelledCourseOccurrence?,
    onRestore: (CancelledCourseOccurrence) -> Unit,
    onOpenCourseDetail: (CancelledCourseOccurrence) -> Unit,
    onAddNewAtSlot: (CancelledCourseOccurrence) -> Unit,
    onDismiss: () -> Unit,
) {
    if (item == null) return
    val scheme = MaterialTheme.colorScheme
    val meta = formatCancelledSlotMeta(item)
    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.course.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.cancelled_ghost_sheet_subtitle, item.week, meta),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = { onRestore(item) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.restore_class))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = { onOpenCourseDetail(item) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.cancelled_course_detail), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = { onAddNewAtSlot(item) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.cancelled_add_new_at_slot), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
