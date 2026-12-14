package app.goke.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.R
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.Semester
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.ui.components.MintScreen
import app.goke.ui.components.mintClickable
import app.goke.ui.hm
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort

private val PickerTimeColW = 34.dp
private val PickerHeaderH = 26.dp
private val PickerGroupGap = 6.dp

private data class GridDragRect(
    val anchorDay: Int,
    val curDay: Int,
    val anchorPeriod: Int,
    val curPeriod: Int,
) {
    val days: IntRange get() = minOf(anchorDay, curDay)..maxOf(anchorDay, curDay)
    val startPeriod: Int get() = minOf(anchorPeriod, curPeriod)
    val endPeriod: Int get() = maxOf(anchorPeriod, curPeriod)
}

/**
 * 合并向 [slots] 中添加单个 (dayOfWeek, startPeriod..endPeriod, activeWeeks) 时段的逻辑：
 * - 若同一天、完全同节次已有草稿，则直接合并周次；
 * - 若同一天有节次重叠且周次重叠的草稿，从旧草稿中扣除 [activeWeeks]（扣空则移除），再追加新时段；
 * - 结果按星期、开始节次、最小周次排序，保证展示稳定。
 */
internal fun applyGridSlotSelection(
    slots: List<SlotDraft>,
    days: IntRange,
    startPeriod: Int,
    endPeriod: Int,
    activeWeeks: Set<Int>,
    defaultRoom: String,
    defaultTeacher: String,
    defaultRemindMinutes: Int?,
    defaultRemindList: List<Int>,
): List<SlotDraft> {
    if (activeWeeks.isEmpty()) return slots
    var result = slots.toMutableList()
    for (dow in days) {
        val exactIdx =
            result.indexOfFirst {
                it.dayOfWeek == dow && it.startPeriod == startPeriod && it.endPeriod == endPeriod
            }
        if (exactIdx >= 0) {
            val old = result[exactIdx]
            result[exactIdx] = old.copy(weeks = (old.weeks + activeWeeks).toSortedSet())
            continue
        }
        val nextList = mutableListOf<SlotDraft>()
        for (s in result) {
            val periodOverlap = s.dayOfWeek == dow && s.startPeriod <= endPeriod && s.endPeriod >= startPeriod
            val weekOverlap = s.weeks.any { it in activeWeeks }
            if (periodOverlap && weekOverlap) {
                val remain = s.weeks - activeWeeks
                if (remain.isNotEmpty()) {
                    nextList += s.copy(weeks = remain)
                }
            } else {
                nextList += s
            }
        }
        nextList +=
            SlotDraft(
                id = Ids.next(),
                base = null,
                dayOfWeek = dow,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                weeks = activeWeeks.toSortedSet(),
                room = defaultRoom,
                remindMinutes = defaultRemindMinutes,
                teacher = defaultTeacher,
                remindMinutesList = defaultRemindList,
            )
        result = nextList
    }
    return result.sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }, { it.weeks.minOrNull() ?: 99 }))
}

/**
 * 轻点课表某格：
 * - 若该格在 [activeWeeks] 内已被当前课程/排班选中，则从命中时段中移除 [activeWeeks]（扣空则删除该时段）；
 * - 否则在 [activeWeeks] 内新增该单节时段。
 */
internal fun toggleGridCellSelection(
    slots: List<SlotDraft>,
    dayOfWeek: Int,
    period: Int,
    activeWeeks: Set<Int>,
    defaultRoom: String,
    defaultTeacher: String,
    defaultRemindMinutes: Int?,
    defaultRemindList: List<Int>,
): List<SlotDraft> {
    if (activeWeeks.isEmpty()) return slots
    val hit =
        slots.firstOrNull { s ->
            s.dayOfWeek == dayOfWeek &&
                period in s.startPeriod..s.endPeriod &&
                s.weeks.any { it in activeWeeks }
        }
    if (hit != null) {
        val remain = hit.weeks - activeWeeks
        return if (remain.isEmpty()) {
            slots.filterNot { it.id == hit.id }
        } else {
            slots.map { if (it.id == hit.id) it.copy(weeks = remain) else it }
        }
    }
    return applyGridSlotSelection(
        slots = slots,
        days = dayOfWeek..dayOfWeek,
        startPeriod = period,
        endPeriod = period,
        activeWeeks = activeWeeks,
        defaultRoom = defaultRoom,
        defaultTeacher = defaultTeacher,
        defaultRemindMinutes = defaultRemindMinutes,
        defaultRemindList = defaultRemindList,
    )
}

/**
 * 独立可视化课表选时段页：
 * 顶部明确选择周次（全学期 / 单周 / 双周 / 本周 + 可展开 1..N 周精确矩阵），
 * 中间真实周课表直接轻点单选或按住拖动框选多个节次与跨天时段，已有课程半透明展示以便避开冲突，
 * 底部汇总已选时段胶囊并支持一键移除。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CourseSlotGridPicker(
    courseName: String,
    kind: EventKind,
    colorIndex: Int,
    sem: Semester,
    currentWeek: Int,
    initialFocusWeek: Int,
    existingOtherCourses: List<Course>,
    initialSlots: List<SlotDraft>,
    defaultRoom: String,
    defaultTeacher: String,
    defaultRemindMinutes: Int?,
    defaultRemindList: List<Int>,
    onConfirm: (List<SlotDraft>) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val mintColors = MintTheme.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    val totalWeeks = sem.totalWeeks.coerceAtLeast(1)
    val periods = remember(sem) { sem.periods.sortedBy { it.index } }
    val periodCount = periods.size.coerceAtLeast(1)
    val focusWeek = initialFocusWeek.coerceIn(1, totalWeeks)
    val safeCurrentWeek = currentWeek.coerceIn(1, totalWeeks)

    var workingSlots by remember(initialSlots) { mutableStateOf(initialSlots) }
    var activeWeeks by remember(initialSlots, focusWeek, kind, totalWeeks) {
        val seed =
            initialSlots
                .lastOrNull()
                ?.weeks
                ?.filter { it in 1..totalWeeks }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
                ?: when (kind) {
                    EventKind.SHIFT, EventKind.EXAM -> setOf(focusWeek)
                    else -> WeekSets.all(totalWeeks)
                }
        mutableStateOf(seed)
    }
    var weeksExpanded by remember { mutableStateOf(false) }
    var dragRect by remember { mutableStateOf<GridDragRect?>(null) }

    BackHandler(enabled = true) { onDismiss() }

    val screenTitle =
        when (kind) {
            EventKind.SHIFT -> stringResource(R.string.slot_picker_title_shift)
            EventKind.EXAM -> stringResource(R.string.slot_picker_title_exam)
            else -> stringResource(R.string.slot_picker_title_course)
        }

    // 已有课程/排班中与当前操作周次有交集的背景参考块
    val backgroundCourses =
        remember(existingOtherCourses, activeWeeks) {
            if (activeWeeks.isEmpty()) {
                emptyList()
            } else {
                existingOtherCourses.filter { c -> c.weeks.any { it in activeWeeks } }
            }
        }

    // 当前课程/排班中与当前操作周次有交集的选中块
    val activeSelectedSlots =
        remember(workingSlots, activeWeeks) {
            if (activeWeeks.isEmpty()) {
                emptyList()
            } else {
                workingSlots.filter { s -> s.weeks.any { it in activeWeeks } }
            }
        }

    val activeBgColor = mintColors.courseBg[Math.floorMod(colorIndex, mintColors.courseBg.size)]
    val activeFgColor = mintColors.courseFg[Math.floorMod(colorIndex, mintColors.courseFg.size)]
    val weekdayShorts = remember(ctx) { (1..7).map { ctx.weekdayShort(it) } }
    val boundaries = remember(periodCount) { listOf(4, 8).filter { it < periodCount } }

    MintScreen(
        title = screenTitle,
        onBack = onDismiss,
        actions = {
            FilledTonalButton(
                onClick = { onConfirm(workingSlots) },
                enabled = workingSlots.isNotEmpty(),
                modifier = Modifier.padding(end = 8.dp),
            ) {
                Text(
                    if (workingSlots.isEmpty()) {
                        stringResource(R.string.quick_slot_brush_done)
                    } else {
                        stringResource(R.string.slot_picker_confirm_count, workingSlots.size)
                    },
                )
            }
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
        ) {
            // ── 顶部明确周次选择器 ──
            Surface(
                color = scheme.surfaceContainerLow,
                shape = RoundedCornerShape(16.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .mintClickable { weeksExpanded = !weeksExpanded }
                                .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.slot_picker_active_weeks_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        val weekSummaryText =
                            if (activeWeeks.isEmpty()) {
                                stringResource(R.string.slot_picker_weeks_empty)
                            } else {
                                stringResource(
                                    R.string.slot_picker_weeks_summary,
                                    WeekSets.format(activeWeeks),
                                    activeWeeks.size,
                                )
                            }
                        Text(
                            text = weekSummaryText,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = if (activeWeeks.isEmpty()) scheme.error else scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text =
                                    stringResource(
                                        if (weeksExpanded) R.string.slot_picker_weeks_collapse else R.string.slot_picker_weeks_expand,
                                    ),
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.primary,
                            )
                            Icon(
                                imageVector = if (weeksExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // 4 个明确快捷周次预设 + 清空
                    val presetAll = remember(totalWeeks) { WeekSets.all(totalWeeks) }
                    val presetOdd = remember(totalWeeks) { WeekSets.odd(totalWeeks) }
                    val presetEven = remember(totalWeeks) { WeekSets.even(totalWeeks) }
                    val presetThis = remember(focusWeek) { setOf(focusWeek) }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val presets =
                            listOf(
                                presetThis to stringResource(R.string.quick_slot_week_this, focusWeek),
                                presetAll to stringResource(R.string.quick_slot_week_all),
                                presetOdd to stringResource(R.string.quick_slot_week_odd),
                                presetEven to stringResource(R.string.quick_slot_week_even),
                            )
                        presets.forEach { (wkSet, label) ->
                            val selected = activeWeeks == wkSet
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
                                        .mintClickable(role = Role.RadioButton, selected = selected) {
                                            activeWeeks = wkSet
                                        }.padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                        if (weeksExpanded && activeWeeks.isNotEmpty()) {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(scheme.surfaceContainerHigh)
                                        .mintClickable { activeWeeks = emptySet() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.course_weeks_clear),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 可展开 1..totalWeeks 精确周次矩阵
                    AnimatedVisibility(
                        visible = weeksExpanded,
                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                    ) {
                        val cols = 5
                        val rows = (totalWeeks + cols - 1) / cols
                        Column(
                            modifier = Modifier.padding(top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (r in 0 until rows) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (c in 0 until cols) {
                                        val w = r * cols + c + 1
                                        if (w <= totalWeeks) {
                                            val on = w in activeWeeks
                                            val isCur = w == safeCurrentWeek
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 36.dp)
                                                        .clip(RoundedCornerShape(9.dp))
                                                        .background(if (on) scheme.primary else scheme.surfaceContainerHighest)
                                                        .then(
                                                            if (isCur && !on) {
                                                                Modifier.border(
                                                                    1.dp,
                                                                    scheme.primary.copy(alpha = 0.65f),
                                                                    RoundedCornerShape(9.dp),
                                                                )
                                                            } else {
                                                                Modifier
                                                            },
                                                        ).mintClickable(pressedScale = 0.95f, role = Role.Checkbox, selected = on) {
                                                            activeWeeks = if (on) activeWeeks - w else activeWeeks + w
                                                        },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "$w",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                                                    fontWeight = if (on || isCur) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            }
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── 操作提示行 ──
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text =
                        dragRect?.let { r ->
                            val dayText =
                                if (r.days.first == r.days.last) {
                                    ctx.weekdayShort(r.days.first)
                                } else {
                                    "${ctx.weekdayShort(r.days.first)}–${ctx.weekdayShort(r.days.last)}"
                                }
                            val periodText =
                                if (r.startPeriod == r.endPeriod) {
                                    stringResource(R.string.quick_slot_period_single, r.startPeriod)
                                } else {
                                    stringResource(R.string.quick_slot_period_range, r.startPeriod, r.endPeriod)
                                }
                            stringResource(R.string.slot_picker_dragging_hint, dayText, periodText)
                        } ?: stringResource(R.string.slot_picker_gesture_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (dragRect != null) scheme.primary else scheme.onSurfaceVariant,
                    fontWeight = if (dragRect != null) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (workingSlots.isNotEmpty()) {
                    TextButton(
                        onClick = { workingSlots = emptyList() },
                        modifier = Modifier.height(28.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.slot_picker_clear_all),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            // ── 中间可视化周课表框选区 ──
            BoxWithConstraints(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
            ) {
                val gridWidth = maxWidth
                val colW = (gridWidth - PickerTimeColW) / 7
                val totalGroupGaps = PickerGroupGap * boundaries.size
                val fitRowH =
                    ((maxHeight - PickerHeaderH - totalGroupGaps) / periodCount)
                        .coerceIn(34.dp, 52.dp)

                fun periodTopDp(p: Int): Dp = fitRowH * (p - 1) + PickerGroupGap * boundaries.count { it < p }

                val totalGridH = periodTopDp(periodCount) + fitRowH
                val gridScroll = rememberScrollState()

                val latestActiveWeeks by rememberUpdatedState(activeWeeks)
                val latestWorkingSlots by rememberUpdatedState(workingSlots)
                val latestDefaultRoom by rememberUpdatedState(defaultRoom)
                val latestDefaultTeacher by rememberUpdatedState(defaultTeacher)

                val timeColPx = with(density) { PickerTimeColW.toPx() }
                val colWPx = with(density) { colW.toPx() }
                val periodTopsPx =
                    remember(periodCount, fitRowH, boundaries, density) {
                        (1..periodCount).map { p -> with(density) { periodTopDp(p).toPx() } }
                    }

                fun colOf(x: Float): Int = (((x - timeColPx) / colWPx).toInt() + 1).coerceIn(1, 7)

                fun periodOf(y: Float): Int {
                    var best = 1
                    for (i in periodTopsPx.indices) {
                        if (y >= periodTopsPx[i]) best = i + 1 else break
                    }
                    return best.coerceIn(1, periodCount)
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // 星期栏
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(PickerHeaderH)
                                .padding(start = PickerTimeColW),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (d in 1..7) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = weekdayShorts[d - 1],
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 课表网格体
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(gridScroll),
                    ) {
                        val outline = scheme.outlineVariant
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(totalGridH)
                                    .drawBehind {
                                        val startX = PickerTimeColW.toPx()
                                        val totalHPx = size.height
                                        val gridStroke = 0.5.dp.toPx()
                                        val hColor = outline.copy(alpha = 0.45f)
                                        val vColor = outline.copy(alpha = 0.36f)
                                        for (p in 1..periodCount) {
                                            val y = periodTopDp(p).toPx()
                                            drawLine(hColor, Offset(startX, y), Offset(size.width, y), gridStroke)
                                        }
                                        drawLine(hColor, Offset(startX, totalHPx), Offset(size.width, totalHPx), gridStroke)
                                        for (d in 0..7) {
                                            val x = startX + colW.toPx() * d
                                            drawLine(vColor, Offset(x, 0f), Offset(x, totalHPx), gridStroke)
                                        }
                                        boundaries.forEach { b ->
                                            val y = (periodTopDp(b) + fitRowH + PickerGroupGap / 2).toPx()
                                            drawRect(
                                                color = outline,
                                                topLeft = Offset(startX, y),
                                                size = Size((size.width - startX).coerceAtLeast(0f), 1.dp.toPx()),
                                            )
                                        }
                                    }.pointerInput(periodCount, fitRowH, colW) {
                                        detectTapGestures { offset ->
                                            if (offset.x < timeColPx) return@detectTapGestures
                                            val wks = latestActiveWeeks
                                            if (wks.isEmpty()) {
                                                weeksExpanded = true
                                                return@detectTapGestures
                                            }
                                            val dow = colOf(offset.x)
                                            val period = periodOf(offset.y)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            workingSlots =
                                                toggleGridCellSelection(
                                                    slots = latestWorkingSlots,
                                                    dayOfWeek = dow,
                                                    period = period,
                                                    activeWeeks = wks,
                                                    defaultRoom = latestDefaultRoom,
                                                    defaultTeacher = latestDefaultTeacher,
                                                    defaultRemindMinutes = defaultRemindMinutes,
                                                    defaultRemindList = defaultRemindList,
                                                )
                                        }
                                    }.pointerInput(periodCount, fitRowH, colW) {
                                        var lastCell: Pair<Int, Int>? = null
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                if (offset.x < timeColPx) return@detectDragGestures
                                                if (latestActiveWeeks.isEmpty()) {
                                                    weeksExpanded = true
                                                    return@detectDragGestures
                                                }
                                                val d = colOf(offset.x)
                                                val p = periodOf(offset.y)
                                                lastCell = d to p
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragRect = GridDragRect(d, d, p, p)
                                            },
                                            onDrag = { change, _ ->
                                                val cur = dragRect ?: return@detectDragGestures
                                                change.consume()
                                                val d = colOf(change.position.x)
                                                val p = periodOf(change.position.y)
                                                if (lastCell != (d to p)) {
                                                    lastCell = d to p
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                dragRect = cur.copy(curDay = d, curPeriod = p)
                                            },
                                            onDragEnd = {
                                                val finished = dragRect
                                                dragRect = null
                                                lastCell = null
                                                val wks = latestActiveWeeks
                                                if (finished != null && wks.isNotEmpty()) {
                                                    workingSlots =
                                                        applyGridSlotSelection(
                                                            slots = latestWorkingSlots,
                                                            days = finished.days,
                                                            startPeriod = finished.startPeriod,
                                                            endPeriod = finished.endPeriod,
                                                            activeWeeks = wks,
                                                            defaultRoom = latestDefaultRoom,
                                                            defaultTeacher = latestDefaultTeacher,
                                                            defaultRemindMinutes = defaultRemindMinutes,
                                                            defaultRemindList = defaultRemindList,
                                                        )
                                                }
                                            },
                                            onDragCancel = {
                                                dragRect = null
                                                lastCell = null
                                            },
                                        )
                                    },
                        ) {
                            // 左侧节次与开始时间列
                            periods.forEach { p ->
                                val y = periodTopDp(p.index)
                                Column(
                                    modifier =
                                        Modifier
                                            .offset(x = 0.dp, y = y)
                                            .width(PickerTimeColW)
                                            .height(fitRowH),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = "${p.index}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurfaceVariant,
                                    )
                                    if (fitRowH >= 38.dp) {
                                        Text(
                                            text = p.start.hm(),
                                            style =
                                                MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    lineHeight = 10.sp,
                                                    fontFeatureSettings = "tnum",
                                                ),
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            // 已有其他课程/排班（半透明防冲突背景）
                            backgroundCourses.forEach { c ->
                                val sp = c.startPeriod.coerceIn(1, periodCount)
                                val ep = c.endPeriod.coerceIn(sp, periodCount)
                                val top = periodTopDp(sp) + 1.dp
                                val bottom = periodTopDp(ep) + fitRowH - 1.dp
                                val h = (bottom - top).coerceAtLeast(16.dp)
                                val x = PickerTimeColW + colW * (c.dayOfWeek.coerceIn(1, 7) - 1) + 1.5.dp
                                val w = (colW - 3.dp).coerceAtLeast(12.dp)
                                val bg = mintColors.courseBg[Math.floorMod(c.colorIndex, mintColors.courseBg.size)].copy(alpha = 0.30f)
                                val fg = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                                Box(
                                    modifier =
                                        Modifier
                                            .offset(x = x, y = top)
                                            .width(w)
                                            .height(h)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(bg)
                                            .padding(horizontal = 3.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = c.name,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                        color = fg,
                                        maxLines = if (ep > sp) 3 else 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // 当前课程/排班已选时段块（高亮显示）
                            activeSelectedSlots.forEach { s ->
                                val sp = s.startPeriod.coerceIn(1, periodCount)
                                val ep = s.endPeriod.coerceIn(sp, periodCount)
                                val top = periodTopDp(sp) + 1.5.dp
                                val bottom = periodTopDp(ep) + fitRowH - 1.5.dp
                                val h = (bottom - top).coerceAtLeast(18.dp)
                                val x = PickerTimeColW + colW * (s.dayOfWeek.coerceIn(1, 7) - 1) + 1.5.dp
                                val w = (colW - 3.dp).coerceAtLeast(12.dp)
                                val hasConflict =
                                    backgroundCourses.any { c ->
                                        c.dayOfWeek == s.dayOfWeek &&
                                            c.startPeriod <= ep &&
                                            c.endPeriod >= sp &&
                                            c.weeks.any { it in s.weeks }
                                    }
                                val borderColor = if (hasConflict) scheme.error else scheme.primary
                                Box(
                                    modifier =
                                        Modifier
                                            .offset(x = x, y = top)
                                            .width(w)
                                            .height(h)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(activeBgColor)
                                            .border(1.5.dp, borderColor, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 3.dp, vertical = 2.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = courseName.trim().ifEmpty { stringResource(R.string.slot_picker_selected_badge) },
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                            fontWeight = FontWeight.SemiBold,
                                            color = activeFgColor,
                                            maxLines = if (ep > sp) 2 else 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (ep > sp || h >= 34.dp) {
                                            Text(
                                                text =
                                                    if (hasConflict) {
                                                        stringResource(R.string.slot_picker_conflict_badge)
                                                    } else {
                                                        WeekSets.format(s.weeks)
                                                    },
                                                style =
                                                    MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 9.sp,
                                                        lineHeight = 10.sp,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                color = if (hasConflict) scheme.error else activeFgColor.copy(alpha = 0.85f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }

                            // 拖动中的实时框选高亮框
                            dragRect?.let { r ->
                                val top = periodTopDp(r.startPeriod) + 1.dp
                                val bottom = periodTopDp(r.endPeriod) + fitRowH - 1.dp
                                val h = (bottom - top).coerceAtLeast(18.dp)
                                val x = PickerTimeColW + colW * (r.days.first - 1) + 1.dp
                                val w = (colW * (r.days.last - r.days.first + 1) - 2.dp).coerceAtLeast(16.dp)
                                Box(
                                    modifier =
                                        Modifier
                                            .offset(x = x, y = top)
                                            .width(w)
                                            .height(h)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(scheme.primaryContainer.copy(alpha = 0.58f))
                                            .border(2.dp, scheme.primary, RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text =
                                            if (r.startPeriod == r.endPeriod) {
                                                "${r.startPeriod}"
                                            } else {
                                                "${r.startPeriod}–${r.endPeriod}"
                                            },
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onPrimaryContainer,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── 底部已选时段汇总条 ──
            Surface(
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (workingSlots.isEmpty()) {
                    Text(
                        text = stringResource(R.string.slot_picker_empty_bar),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        workingSlots.forEach { s ->
                            val dayLabel = ctx.weekdayShort(s.dayOfWeek)
                            val periodLabel =
                                if (s.startPeriod == s.endPeriod) {
                                    stringResource(R.string.period_n, s.startPeriod)
                                } else {
                                    stringResource(R.string.periods_range, s.startPeriod, s.endPeriod)
                                }
                            val weekLabel = stringResource(R.string.weeks_value, WeekSets.format(s.weeks))
                            Row(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(activeBgColor)
                                        .mintClickable {
                                            workingSlots = workingSlots.filterNot { it.id == s.id }
                                        }.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "$dayLabel $periodLabel · $weekLabel",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = activeFgColor,
                                    fontWeight = FontWeight.Medium,
                                )
                                Box(
                                    modifier =
                                        Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(activeFgColor.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = activeFgColor,
                                        modifier = Modifier.size(12.dp),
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
