package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Conflict
import app.goke.core.model.Course
import app.goke.core.model.EventKind
import app.goke.core.model.ExceptionType
import app.goke.core.model.PeriodTime
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
import app.goke.core.util.Ids
import app.goke.data.Settings
import app.goke.ui.LocalActions
import app.goke.ui.components.ConflictCard
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.WeekRangeTrack
import app.goke.ui.components.mintClickable
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import java.time.LocalTime

/** 按课程类型和全局提醒设置计算「跟随默认」摘要文案，供提醒选择弹窗与摘要行共用。 */
@Composable
internal fun defaultRemindSummary(
    kind: EventKind,
    settings: Settings,
): String =
    stringResource(
        R.string.remind_follow_default,
        when (kind) {
            EventKind.EXAM -> {
                if (settings.remindExam) remindSummaryLabel(settings.effectiveExamRemindMinutes) else stringResource(R.string.none)
            }

            EventKind.SHIFT -> {
                if (settings.remindExam || settings.remindCourse) {
                    remindSummaryLabel(settings.effectiveCourseRemindMinutes)
                } else {
                    stringResource(R.string.none)
                }
            }

            else -> {
                if (settings.remindCourse) remindSummaryLabel(settings.effectiveCourseRemindMinutes) else stringResource(R.string.none)
            }
        },
    )

/** 格式化提醒摘要行文案（自定义提醒或跟随默认，启用强提醒时附加标记）。 */
@Composable
internal fun formatRemindValue(
    remindList: List<Int>,
    remindPersistent: Boolean,
    defaultSummary: String,
): String {
    val remindBase = if (remindList.isEmpty()) defaultSummary else remindSummaryLabel(remindList)
    return if (remindPersistent) {
        "$remindBase · ${stringResource(R.string.remind_persistent)}"
    } else {
        remindBase
    }
}

/** 课程身份卡片：无框大字课程名、8 色植物色盘、课程类型切换与考试提醒提示。 */
@Composable
internal fun CourseIdentitySection(
    name: String,
    onNameChange: (String) -> Unit,
    color: Int,
    onColorChange: (Int) -> Unit,
    kind: EventKind,
    onKindChange: (EventKind) -> Unit,
    customColor: Int? = null,
    onCustomColorChange: ((Int?) -> Unit)? = null,
    nameFocusRequester: FocusRequester? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    ExpressiveGroup {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val nameHint = stringResource(R.string.course_name_placeholder)
                // ui-lint-ok: 课程名称大标题无框编辑器
                BasicTextField(
                    value = name,
                    onValueChange = onNameChange,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .let { if (nameFocusRequester != null) it.focusRequester(nameFocusRequester) else it }
                            .semantics { contentDescription = nameHint },
                    textStyle =
                        MaterialTheme.typography.headlineMedium.copy(
                            color = scheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    cursorBrush = SolidColor(scheme.primary),
                    decorationBox = { innerTextField ->
                        Box {
                            if (name.isEmpty()) {
                                Text(
                                    nameHint,
                                    modifier = Modifier.clearAndSetSemantics {},
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                ColorPicker(
                    selected = color,
                    onSelect = onColorChange,
                    customColor = customColor,
                    onCustomColorChange = onCustomColorChange,
                )
                SegmentedPill(
                    options =
                        listOf(
                            EventKind.NORMAL to stringResource(R.string.course_kind_normal),
                            EventKind.SHIFT to stringResource(R.string.course_kind_shift),
                            EventKind.EXAM to stringResource(R.string.course_kind_exam),
                        ),
                    selected = kind,
                    onSelect = onKindChange,
                )
                AnimatedVisibility(
                    visible = kind == EventKind.EXAM,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                ) {
                    Text(
                        stringResource(R.string.course_exam_remind_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.tertiary,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
                extraContent?.invoke(this)
            }
        }
    }
}

/** 星期单选胶囊行（周一至周日）。 */
@Composable
internal fun WeekdaySelector(
    selectedDay: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.weekday_label),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in 1..7) {
                val on = selectedDay == d
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (on) scheme.primary else scheme.surfaceContainerHighest)
                        .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, selected = on) {
                            onSelect(d)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        ctx.weekdayShort(d),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** 6 列节次区间网格（一点定单节/起点，二点拉成区间）；[resetKey] 变化时重置连选锚点。 */
@Composable
internal fun PeriodRangeGrid(
    periods: List<PeriodTime>,
    startPeriod: Int,
    endPeriod: Int,
    resetKey: Any?,
    onRangeChange: (startPeriod: Int, endPeriod: Int) -> Unit,
    startTime: LocalTime? = null,
    endTime: LocalTime? = null,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val n = periods.size.coerceAtLeast(1)
    val clock = clockRange(periods, startPeriod, endPeriod, startTime, endTime)
    var rangeAnchor by remember(resetKey) { mutableStateOf<Int?>(null) }

    val periodSpanText =
        if (startPeriod == endPeriod) {
            stringResource(R.string.period_n, startPeriod)
        } else {
            stringResource(R.string.periods_range, startPeriod, endPeriod)
        }
    val periodSummary = listOfNotNull(periodSpanText, clock.takeIf { it.isNotEmpty() }).joinToString(" · ")

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.field_periods),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(start = 2.dp),
            )
            Text(
                if (rangeAnchor != null) stringResource(R.string.course_period_range_hint) else periodSummary,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = scheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(end = 2.dp),
            )
        }
        val pCols = 6
        val pRows = (n + pCols - 1) / pCols
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in 0 until pRows) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in 0 until pCols) {
                        val p = r * pCols + c + 1
                        if (p <= n) {
                            val inRange = p in startPeriod..endPeriod
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (inRange) scheme.primary else scheme.surfaceContainerHighest)
                                    .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = inRange) {
                                        val anchor = rangeAnchor
                                        if (anchor == null) {
                                            rangeAnchor = p
                                            onRangeChange(p, p)
                                        } else {
                                            rangeAnchor = null
                                            onRangeChange(minOf(anchor, p), maxOf(anchor, p))
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$p",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = if (inRange) scheme.onPrimary else scheme.onSurfaceVariant,
                                    fontWeight = if (inRange) FontWeight.SemiBold else FontWeight.Normal,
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

/** 周次选择器：全/单/双周轻文字预设、清空操作与 [WeekRangeTrack] 轨道。 */
@Composable
internal fun CourseWeekPicker(
    selectedWeeks: Set<Int>,
    totalWeeks: Int,
    anchorWeek: Int,
    onChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    showInlineLabel: Boolean = true,
    verticalSpacing: Dp = if (showInlineLabel) 2.dp else 6.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val safeTotal = totalWeeks.coerceAtLeast(1)
    val safeAnchor = anchorWeek.coerceIn(1, safeTotal)
    val presetAll = remember(safeTotal) { WeekSets.all(safeTotal) }
    val presetOdd = remember(safeTotal) { WeekSets.odd(safeTotal) }
    val presetEven = remember(safeTotal) { WeekSets.even(safeTotal) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(verticalSpacing)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showInlineLabel) {
                Text(
                    stringResource(R.string.week_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            val presets =
                listOf(
                    presetAll to stringResource(R.string.quick_slot_week_all),
                    presetOdd to stringResource(R.string.quick_slot_week_odd),
                    presetEven to stringResource(R.string.quick_slot_week_even),
                )
            presets.forEach { (wkSet, label) ->
                val active = selectedWeeks == wkSet
                val presetColor by animateColorAsState(
                    if (active) scheme.primary else scheme.onSurfaceVariant,
                    MintTheme.fastEffects(),
                    label = "course-edit-week-preset",
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = presetColor,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    modifier =
                        Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = active) {
                                onChange(wkSet)
                            }.padding(horizontal = 8.dp)
                            .wrapContentSize(Alignment.Center),
                )
            }
            AnimatedVisibility(
                visible = selectedWeeks.isNotEmpty(),
                enter = fadeIn(MintTheme.fastEffects()) + expandHorizontally(MintTheme.spec()),
                exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.tuckExit()),
            ) {
                Text(
                    text = stringResource(R.string.course_weeks_clear),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .mintClickable(pressedScale = 0.96f, role = Role.Button) {
                                onChange(emptySet())
                            }.padding(horizontal = 8.dp)
                            .wrapContentSize(Alignment.Center),
                )
            }
        }
        WeekRangeTrack(
            selectedWeeks = selectedWeeks,
            totalWeeks = safeTotal,
            anchorWeek = safeAnchor,
            onChange = onChange,
            expandPastLabel = stringResource(R.string.weeks_all),
            collapsePastLabel = stringResource(R.string.slot_picker_weeks_collapse),
            summaryPrefix = "${stringResource(R.string.week_label)} ",
            emptyLabel = stringResource(R.string.slot_picker_weeks_empty),
            startBoundLabel = stringResource(R.string.week_n, safeAnchor),
            endBoundLabel = stringResource(R.string.week_n, safeTotal),
        )
    }
}

/** 实时课表冲突预览卡片（最多展示 4 条）。 */
@Composable
internal fun CourseConflictPreview(
    conflicts: List<Conflict>?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !conflicts.isNullOrEmpty(),
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
        modifier = modifier,
    ) {
        ConflictCard(title = stringResource(R.string.conflict_title)) {
            conflicts.orEmpty().take(4).forEach {
                Text(
                    stringResource(R.string.conflict_line, it.aTitle, it.bTitle, it.start.toLocalDate().toString()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** 单周调停课列表与一键恢复操作。 */
@Composable
internal fun CourseExceptionsSection(
    snap: Snapshot,
    semesterId: String,
    course: Course,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val scheme = MaterialTheme.colorScheme

    val courseIds =
        remember(snap.courses, semesterId, course) {
            snap.courses
                .filter { it.deletedAt == null && it.semesterId == semesterId && it.name == course.name }
                .map { it.id }
                .toSet() + course.id
        }
    val courseExceptions =
        remember(snap.exceptions, courseIds) {
            snap.exceptions
                .filter { it.deletedAt == null && it.courseId in courseIds }
                .sortedWith(compareBy({ it.week }, { it.id }))
        }
    if (courseExceptions.isNotEmpty()) {
        val coursesById = remember(snap.courses) { snap.courses.associateBy { it.id } }
        ExpressiveGroup(
            title = stringResource(R.string.course_exceptions_section),
            trailing = courseExceptions.size.toString(),
        ) {
            courseExceptions.forEach { ex ->
                item {
                    val baseCourse = coursesById[ex.courseId] ?: course
                    val summary =
                        if (ex.type == ExceptionType.CANCEL) {
                            stringResource(R.string.course_exception_cancel, ex.week)
                        } else {
                            val targetWeek = ex.newWeek ?: ex.week
                            val targetDow = ex.newDayOfWeek ?: baseCourse.dayOfWeek
                            val sp = ex.newStartPeriod ?: baseCourse.startPeriod
                            val ep = ex.newEndPeriod ?: baseCourse.endPeriod
                            val dowLabel = resources.getString(R.string.weekday_prefix, ctx.weekdayShort(targetDow))
                            val baseText =
                                if (sp == ep) {
                                    stringResource(R.string.course_exception_move_single, ex.week, targetWeek, dowLabel, sp)
                                } else {
                                    stringResource(R.string.course_exception_move, ex.week, targetWeek, dowLabel, sp, ep)
                                }
                            val roomNote = ex.newRoom?.takeIf { it.isNotBlank() && it != baseCourse.room }
                            if (roomNote != null) "$baseText · $roomNote" else baseText
                        }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            summary,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            actions.commit(
                                ChangeSet(
                                    Ids.next(),
                                    resources.getString(R.string.restore_class_desc, course.name),
                                    Source.MANUAL,
                                    System.currentTimeMillis(),
                                    listOf(Change.Remove(ex)),
                                ),
                                resources.getString(R.string.restore_class_toast),
                            )
                        }) {
                            Text(stringResource(R.string.course_exception_restore))
                        }
                    }
                }
            }
        }
    }
}
