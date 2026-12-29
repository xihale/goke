package app.goke.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.goke.GokeApp
import app.goke.R
import app.goke.core.agenda.AgendaItem
import app.goke.core.agenda.BlockItem
import app.goke.core.agenda.CourseItem
import app.goke.core.agenda.EventItem
import app.goke.core.agenda.TaskItem
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.change.Unify
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.CourseNotes
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.parcel.ParcelPlaceHighlight
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.CourseProgress
import app.goke.core.time.TimePhase
import app.goke.core.util.HtmlEntities
import app.goke.core.util.Ids
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.formatRooms
import app.goke.ui.hm
import app.goke.ui.icons.ContentCopy
import app.goke.ui.icons.Event
import app.goke.ui.monthDayWeekday
import app.goke.ui.postToast
import app.goke.ui.screens.freqLabel
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** 时间线 / 日程列表里的一行；按条目类型渲染成课程块、日程块或纯留白呼吸待办行。 */
@Composable
fun AgendaRow(
    item: AgendaItem,
    nowState: State<LocalDateTime>,
    showTeacher: Boolean,
    onOpenCourse: (CourseOccurrence) -> Unit,
    onOpenEvent: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onToggleTask: (Task, Boolean) -> Unit,
    day: LocalDate? = null,
    listColors: Map<String, Int> = emptyMap(),
    shape: Shape = MaterialTheme.shapes.large,
    onRescheduleTask: ((Task) -> Unit)? = null,
    onStartFocusTask: ((Task) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val colors = MintTheme.colors
    when (item) {
        is CourseItem -> {
            val o = item.occ
            val phaseProgress by remember(o.start, o.end, nowState) {
                derivedStateOf {
                    val now = nowState.value
                    CourseProgress.phase(o.start, o.end, now) to CourseProgress.fraction(o.start, o.end, now)
                }
            }
            val (phase, progress) = phaseProgress
            val rawRoomText = ctx.formatRooms(o.room)
            val roomText =
                if (o.course.isExam) {
                    JxfwSync
                        .formatExamLocation(rawRoomText, o.course.note, stringResource(R.string.widget_exam_seat_suffix))
                        .orEmpty()
                } else {
                    rawRoomText
                }
            val examDisplay =
                if (o.course.isExam) {
                    JxfwSync.splitExamDisplay(o.course.name, stringResource(R.string.kind_exam))
                } else {
                    null
                }
            val tag =
                when {
                    examDisplay != null && o.rescheduled -> "${examDisplay.badgeFull} · ${stringResource(R.string.rescheduled)}"
                    examDisplay != null -> examDisplay.badgeFull
                    o.rescheduled -> stringResource(R.string.rescheduled)
                    else -> null
                }
            RowShell(
                modifier = modifier,
                time = o.start.hm(),
                endTime = o.end.hm(),
                bg = colors.resolveBg(o.course.colorIndex, o.course.customColor),
                fg = colors.resolveFg(o.course.colorIndex, o.course.customColor),
                title = examDisplay?.title ?: o.course.name,
                subtitle = listOf(roomText, if (showTeacher) o.course.teacher else "").filter { it.isNotBlank() }.joinToString(" · "),
                phase = phase,
                progress = progress,
                onClick = { onOpenCourse(o) },
                tag = tag,
                emphasizedBorder = o.course.isExam,
                shape = shape,
            )
        }

        is EventItem -> {
            val e = item.event
            val phaseProgress by remember(item.allDay, item.start, item.end, nowState) {
                derivedStateOf {
                    if (item.allDay) {
                        TimePhase.UPCOMING to 0f
                    } else {
                        val now = nowState.value
                        CourseProgress.phase(item.start, item.end, now) to CourseProgress.fraction(item.start, item.end, now)
                    }
                }
            }
            val (phase, progress) = phaseProgress
            val timeLabel = if (item.allDay) stringResource(R.string.all_day) else item.start.hm()
            val examDisplay =
                if (e.kind == EventKind.EXAM) {
                    JxfwSync.splitExamDisplay(e.title, stringResource(R.string.kind_exam))
                } else {
                    null
                }
            val kindTag =
                when (e.kind) {
                    EventKind.EXAM -> {
                        examDisplay?.badgeFull ?: stringResource(R.string.kind_exam)
                    }

                    EventKind.COUNTDOWN -> {
                        stringResource(R.string.kind_countdown)
                    }

                    EventKind.SHIFT -> {
                        stringResource(R.string.shift_course_name)
                    }

                    EventKind.NORMAL -> {
                        if (item.readOnly) {
                            item.subscriptionTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.cal_sub_readonly_badge)
                        } else {
                            null
                        }
                    }
                }
            RowShell(
                modifier = modifier,
                time = timeLabel,
                endTime = if (!item.allDay && item.end.isAfter(item.start)) item.end.hm() else null,
                bg = colors.bg(e.colorIndex),
                fg = colors.fg(e.colorIndex),
                title = examDisplay?.title ?: e.title,
                subtitle = ctx.formatRooms(e.location),
                phase = phase,
                progress = progress,
                onClick = { onOpenEvent(e.id) },
                tag = kindTag,
                emphasizedBorder = e.kind == EventKind.EXAM,
                shape = shape,
            )
        }

        is TaskItem -> {
            val inGroup = LocalInExpressiveGroup.current
            val projected = item.projected
            val rescheduleAction = if (!item.task.done && !projected) onRescheduleTask else null
            val focusAction = if (!item.task.done && !projected) onStartFocusTask else null
            val toggleAction: (Task, Boolean) -> Unit =
                if (projected) {
                    { task, _ -> onOpenTask(task.id) }
                } else {
                    onToggleTask
                }
            val rowContent: @Composable () -> Unit = {
                TaskRow(
                    item.task,
                    toggleAction,
                    onOpenTask,
                    subtitle = if (item.hasTime) item.due.hm() else null,
                    onReschedule = rescheduleAction,
                    onStartFocus = focusAction,
                )
            }
            if (inGroup) {
                Box(modifier) { rowContent() }
            } else {
                Surface(
                    modifier = modifier.fillMaxWidth(),
                    shape = shape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    CompositionLocalProvider(LocalInExpressiveGroup provides true) {
                        rowContent()
                    }
                }
            }
        }

        is BlockItem -> {
            val t = item.task
            val projected = item.projected
            val rescheduleAction = if (!t.done && !projected) onRescheduleTask else null
            val focusAction = if (!t.done && !projected) onStartFocusTask else null
            if (t.parcelCode() != null) {
                val inGroup = LocalInExpressiveGroup.current
                val toggleAction: (Task, Boolean) -> Unit =
                    if (projected) {
                        { task, _ -> onOpenTask(task.id) }
                    } else {
                        onToggleTask
                    }
                val rowContent: @Composable () -> Unit = {
                    TaskRow(
                        t,
                        toggleAction,
                        onOpenTask,
                        subtitle = stringResource(R.string.block_subtitle_short, item.start.hm(), item.end.hm()),
                        onReschedule = rescheduleAction,
                    )
                }
                if (inGroup) {
                    Box(modifier) { rowContent() }
                } else {
                    Surface(
                        modifier = modifier.fillMaxWidth(),
                        shape = shape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        CompositionLocalProvider(LocalInExpressiveGroup provides true) {
                            rowContent()
                        }
                    }
                }
            } else {
                val colorIndex = listColors[t.listId] ?: 1
                val phaseProgress by remember(t.done, item.start, item.end, nowState) {
                    derivedStateOf {
                        if (t.done) {
                            TimePhase.FINISHED to 1f
                        } else {
                            val now = nowState.value
                            CourseProgress.phase(item.start, item.end, now) to CourseProgress.fraction(item.start, item.end, now)
                        }
                    }
                }
                val (phase, progress) = phaseProgress
                val isExamBlock = t.extra["kind"] == EventKind.EXAM.name
                val examDisplay =
                    if (isExamBlock) {
                        JxfwSync.splitExamDisplay(t.title, stringResource(R.string.kind_exam))
                    } else {
                        null
                    }
                val kindTag =
                    when (t.extra["kind"]) {
                        EventKind.EXAM.name -> examDisplay?.badgeFull ?: stringResource(R.string.kind_exam)
                        EventKind.COUNTDOWN.name -> stringResource(R.string.kind_countdown)
                        else -> null
                    }
                val location =
                    t.extra["location"]
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { ctx.formatRooms(it) }
                        .orEmpty()
                RowShell(
                    modifier = modifier,
                    time = item.start.hm(),
                    endTime = if (item.end.isAfter(item.start)) item.end.hm() else null,
                    bg = colors.bg(colorIndex),
                    fg = colors.fg(colorIndex),
                    title = examDisplay?.title ?: t.title,
                    subtitle = location,
                    phase = phase,
                    progress = progress,
                    onClick = { onOpenTask(t.id) },
                    onLongClick = rescheduleAction?.let { action -> { action(t) } },
                    trailingAction =
                        if (focusAction != null || rescheduleAction != null) {
                            { textFg ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (focusAction != null) {
                                        RowFocusButton(
                                            taskId = t.id,
                                            tint = textFg.copy(alpha = 0.85f),
                                            onClick = { focusAction(t) },
                                        )
                                    }
                                    if (rescheduleAction != null) {
                                        RowRescheduleButton(
                                            tint = textFg.copy(alpha = 0.8f),
                                            onClick = { rescheduleAction(t) },
                                        )
                                    }
                                }
                            }
                        } else {
                            null
                        },
                    tag = kindTag,
                    emphasizedBorder = isExamBlock,
                    shape = shape,
                )
            }
        }
    }
}

@Composable
private fun RowShell(
    time: String,
    endTime: String? = null,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    title: String,
    subtitle: String,
    phase: TimePhase,
    progress: Float,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailingAction: (@Composable (androidx.compose.ui.graphics.Color) -> Unit)? = null,
    tag: String? = null,
    emphasizedBorder: Boolean = false,
    shape: Shape = MaterialTheme.shapes.large,
    modifier: Modifier = Modifier,
) {
    // 进行中按时间比例从左向右渐进置灰，已结束整行退灰；文字保持可读对比度
    val textFg = rememberCourseProgressFg(fg, phase)
    val stateDesc =
        when (phase) {
            TimePhase.ONGOING -> stringResource(R.string.course_progress_ongoing, (progress * 100f).toInt().coerceIn(0, 100))
            TimePhase.FINISHED -> stringResource(R.string.course_progress_finished)
            TimePhase.UPCOMING -> null
        }
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .courseProgressBackground(
                activeBg = bg,
                phase = phase,
                progress = progress,
                axis = CourseProgressAxis.HORIZONTAL,
            ).then(
                if (emphasizedBorder) {
                    // ui-lint-ok: active course highlight ring
                    Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), shape)
                } else {
                    Modifier
                },
            ).then(
                if (stateDesc != null) {
                    Modifier.semantics { stateDescription = stateDesc }
                } else {
                    Modifier
                },
            ).mintClickable(pressedScale = 0.98f, onLongClick = onLongClick, onClick = onClick)
            .padding(
                start = 16.dp,
                end = if (trailingAction != null) 4.dp else 16.dp,
                top = if (trailingAction != null) 6.dp else 12.dp,
                bottom = if (trailingAction != null) 6.dp else 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 至少 48dp 时间槽 + 8dp 间隔：常规字号下与 TaskRow 的勾选框槽（12+48+8=68）同起点，大字号时随时间文本自然撑宽不裁切
        Column(Modifier.widthIn(min = 48.dp)) {
            Text(
                time,
                color = textFg,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
            if (endTime != null) {
                Text(
                    endTime,
                    color = textFg.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = textFg, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = textFg.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (tag != null) Tag(tag, textFg.copy(alpha = 0.15f), textFg)
        if (trailingAction != null) trailingAction(textFg)
    }
}

@Composable
fun TaskRow(
    task: Task,
    onToggle: (Task, Boolean) -> Unit,
    onOpen: (String) -> Unit,
    subtitle: String? = null,
    subtitleColor: androidx.compose.ui.graphics.Color? = null,
    onReschedule: ((Task) -> Unit)? = null,
    onStartFocus: ((Task) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val code = task.parcelCode()
    val showReschedule = onReschedule != null && !task.done
    val showFocus = onStartFocus != null && !task.done && code == null
    val colors = MintTheme.colors
    val inGroup = LocalInExpressiveGroup.current
    val titleColor by animateColorAsState(
        if (task.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        MintTheme.fastEffects(),
        label = "task-title",
    )
    val rowAlpha by animateFloatAsState(if (task.done) 0.45f else 1f, MintTheme.fastEffects(), label = "task-done-alpha")
    val titleWeight = if (task.done) FontWeight.Normal else FontWeight.Medium
    val ring =
        when (task.priority) {
            3 -> 3.5.dp
            2 -> 2.75.dp
            else -> 2.dp
        }
    val checkTint =
        colors.priorityColor(task.priority)
            ?: if (!task.done && subtitleColor != null) subtitleColor.copy(alpha = 0.78f) else null
    val startPad = if (inGroup) 6.dp else 12.dp
    val endPad =
        when {
            code != null || showReschedule || showFocus -> if (inGroup) 6.dp else 4.dp
            inGroup -> 14.dp
            else -> 12.dp
        }
    val verticalPad = if (inGroup) 10.dp else 4.dp
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .mintClickable(
                pressedScale = 0.98f,
                onLongClick = if (showReschedule) ({ onReschedule(task) }) else null,
            ) { onOpen(task.id) }
            .padding(start = startPad, end = endPad, top = verticalPad, bottom = verticalPad),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MintCheck(task.done, { onToggle(task, it) }, tint = checkTint, strokeWidth = ring)
        Spacer(Modifier.width(if (inGroup) 4.dp else 8.dp))
        Column(Modifier.weight(1f)) {
            if (code != null) {
                ParcelCodeHeadline(code = code, done = task.done, copyEnabled = true, alpha = rowAlpha)
                val station = task.parcelLabel()?.takeIf { it.isNotBlank() }
                val sub = subtitle?.takeIf { it.isNotBlank() }
                if (station != null || sub != null) {
                    val detailText =
                        if (station != null) {
                            parcelPlaceAnnotatedString(
                                place = station,
                                done = task.done,
                                alpha = rowAlpha,
                                suffix = sub?.let { " · $it" },
                            )
                        } else {
                            AnnotatedString(sub.orEmpty())
                        }
                    Text(
                        detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = rowAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            } else {
                val examDisplay =
                    if (task.isExam) {
                        JxfwSync.splitExamDisplay(task.title, stringResource(R.string.kind_exam))
                    } else {
                        null
                    }
                if (examDisplay != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            examDisplay.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = titleWeight,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = titleColor.copy(alpha = rowAlpha),
                            textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Tag(
                            examDisplay.badgeFull,
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = rowAlpha),
                            MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = rowAlpha),
                        )
                    }
                } else {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = titleWeight,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = titleColor.copy(alpha = rowAlpha),
                        textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                    )
                }
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = (subtitleColor ?: MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = rowAlpha),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        if (code != null) {
            ParcelCodeCopyButton(code, alpha = rowAlpha)
        }
        if (showFocus) {
            RowFocusButton(
                taskId = task.id,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = rowAlpha),
                onClick = { onStartFocus(task) },
            )
        }
        if (showReschedule) {
            RowRescheduleButton(
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = rowAlpha),
                onClick = { onReschedule(task) },
            )
        }
    }
}

/** 行尾专注按钮：快速进入对应任务的专注计时器。 */
@Composable
private fun RowFocusButton(
    taskId: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.focus_start)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag("task_focus_btn_$taskId"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = tint,
        )
    }
}

/** 行尾改期按钮：安静次级图标 + 48dp 触控热区，不与 HorizontalPager 横滑冲突。 */
@Composable
private fun RowRescheduleButton(
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.todo_reschedule)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .mintClickable(pressedScale = 0.96f, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Event,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = tint,
        )
    }
}

/** 快递待办：取件码非空才算（与桌面小组件同一判定，兼容旧演示字段 pickupCode）。 */
fun Task.parcelCode(): String? = (extra["code"] ?: extra["pickupCode"])?.trim()?.takeIf { it.isNotEmpty() }

/**
 * 取件码升格为主标题时，副标题只留驿站 / 快递名，
 * 不再把「取件 xxx」原样念第二遍；两者都缺时退回原标题（去掉码本身）。
 */
fun Task.parcelLabel(): String? {
    val code = parcelCode() ?: return null
    val place = (extra["place"] ?: extra["pickupPlace"])?.trim().orEmpty()
    val company = extra["company"]?.trim().orEmpty()
    val placeAndCompany =
        listOfNotNull(
            place.takeIf { it.isNotEmpty() },
            company.takeIf { it.isNotEmpty() && !place.contains(it) },
        ).joinToString(" · ")
    if (placeAndCompany.isNotEmpty()) return placeAndCompany
    return title
        .replace(code, "")
        .replace("取件", "")
        .trim(' ', '·', '-', '—', ':', '：')
}

/**
 * 将快递取件地点字符串中可识别的重点位置（如「左侧3号丰巢」「11号丰巢柜前代收点」「南门岗亭旁丰巢柜」）
 * 以主题主色容器底 + 半粗字体高亮，便于一眼扫视定位；已完成态自动退灰不抢焦点。
 * [suffix] 可选拼接后续次要信息（如截止时间、列表名），保持普通样式不被误高亮。
 */
@Composable
fun parcelPlaceAnnotatedString(
    place: String,
    done: Boolean = false,
    alpha: Float = if (done) 0.45f else 1f,
    suffix: String? = null,
): AnnotatedString {
    val scheme = MaterialTheme.colorScheme
    val globalWallpaper = LocalGlobalWallpaperActive.current
    val highlightStyle =
        if (done) {
            SpanStyle(
                color = scheme.onSurfaceVariant.copy(alpha = alpha),
                fontWeight = FontWeight.Medium,
            )
        } else if (globalWallpaper) {
            SpanStyle(
                color = scheme.primary.copy(alpha = alpha),
                background = scheme.primary.copy(alpha = 0.16f * alpha),
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            SpanStyle(
                color = scheme.onPrimaryContainer.copy(alpha = alpha),
                background = scheme.primaryContainer.copy(alpha = 0.65f * alpha),
                fontWeight = FontWeight.SemiBold,
            )
        }
    return remember(place, suffix, highlightStyle) {
        val spans = ParcelPlaceHighlight.findHighlights(place)
        buildAnnotatedString {
            var cursor = 0
            for (s in spans) {
                if (s.start > cursor) append(place.substring(cursor, s.start))
                withStyle(highlightStyle) {
                    append(place.substring(s.start, s.endExclusive))
                }
                cursor = s.endExclusive
            }
            if (cursor < place.length) append(place.substring(cursor))
            if (!suffix.isNullOrEmpty()) {
                append(suffix)
            }
        }
    }
}

fun copyParcelCode(
    ctx: Context,
    actions: Actions,
    code: String,
) {
    actions.copyToClipboard(code, code, ctx.getString(R.string.parcel_code_copied, code))
}

/** 取件码主标题：森林薄荷色半粗等宽数字，与普通待办严格同左轴；轻触码本身即可复制。 */
@Composable
fun ParcelCodeHeadline(
    code: String,
    done: Boolean,
    copyEnabled: Boolean,
    modifier: Modifier = Modifier,
    alpha: Float = if (done) 0.45f else 1f,
) {
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val color by animateColorAsState(
        if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        MintTheme.fastEffects(),
        label = "parcel-code-color",
    )
    val clickMod =
        if (copyEnabled) {
            Modifier
                .clip(MaterialTheme.shapes.extraSmall)
                .mintClickable(pressedScale = 0.96f, role = Role.Button) { copyParcelCode(ctx, actions, code) }
        } else {
            Modifier
        }
    Text(
        code,
        modifier = modifier.then(clickMod),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        color = color.copy(alpha = alpha),
        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 行尾复制取件码按钮：安静次级图标 + 48dp 触控热区，一键复制不抢主标题焦点。 */
@Composable
fun ParcelCodeCopyButton(
    code: String,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
) {
    val ctx = LocalContext.current
    val actions = LocalActions.current
    val description = stringResource(R.string.parcel_copy_code, code)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .mintClickable(pressedScale = 0.96f, role = Role.Button) { copyParcelCode(ctx, actions, code) }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
        )
    }
}

/**
 * 日程详情底部抽屉：展示标题、考试/倒数日徽标、时间（或全天）、地点、重复规则与备注；
 * 本地日程支持「转为待办编辑」与「删除」；只读订阅日程仅展示来源与只读说明，不提供编辑或删除操作。
 */
@Composable
fun EventDetailSheet(
    event: Event?,
    snap: Snapshot,
    onDismiss: () -> Unit,
    readOnly: Boolean = false,
    subscriptionTitle: String? = null,
    onManageSubscriptions: (() -> Unit)? = null,
) {
    val e = event ?: return
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var converting by remember(e.id) { mutableStateOf(false) }

    val colors = MintTheme.colors
    val startDay = e.start.toLocalDate()
    val endDay = e.end.toLocalDate()
    val timeText =
        if (e.allDay) {
            val dateRange =
                if (startDay == endDay) {
                    ctx.monthDayWeekday(startDay)
                } else {
                    "${ctx.monthDayWeekday(startDay)} – ${ctx.monthDayWeekday(endDay)}"
                }
            "$dateRange · ${stringResource(R.string.event_detail_all_day)}"
        } else if (startDay == endDay) {
            "${ctx.monthDayWeekday(startDay)} ${e.start.hm()}–${e.end.hm()}"
        } else {
            "${ctx.monthDayWeekday(startDay)} ${e.start.hm()} – ${ctx.monthDayWeekday(endDay)} ${e.end.hm()}"
        }
    val kindLabel =
        when (e.kind) {
            EventKind.EXAM -> stringResource(R.string.kind_exam)
            EventKind.COUNTDOWN -> stringResource(R.string.kind_countdown)
            EventKind.SHIFT -> stringResource(R.string.shift_course_name)
            EventKind.NORMAL -> null
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .width(4.dp)
                        .height(22.dp)
                        .clip(CircleShape)
                        .background(colors.fg(e.colorIndex)),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    e.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (kindLabel != null) {
                    Spacer(Modifier.width(8.dp))
                    Tag(kindLabel, colors.bg(e.colorIndex), colors.fg(e.colorIndex))
                } else if (readOnly) {
                    Spacer(Modifier.width(8.dp))
                    Tag(stringResource(R.string.cal_sub_readonly_badge), colors.bg(e.colorIndex), colors.fg(e.colorIndex))
                }
            }
            Text(
                timeText,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 14.dp),
            )
            if (readOnly) {
                EventInfoRow(
                    stringResource(R.string.cal_sub_readonly_source),
                    subscriptionTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.cal_sub_section),
                )
            }
            if (e.location.isNotBlank()) {
                EventInfoRow(stringResource(R.string.field_location), e.location.trim())
            }
            e.recurrence?.let { r ->
                EventInfoRow(
                    stringResource(R.string.event_detail_repeat),
                    freqLabel(r.freq, r.until, r.interval, r.byDays, startDay, byMonths = r.byMonths),
                )
            }
            if (e.note.isNotBlank()) {
                Text(
                    e.note.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (readOnly) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(R.string.cal_sub_readonly_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    FilledTonalButton(
                        onClick = {
                            if (onManageSubscriptions != null) {
                                onManageSubscriptions()
                            } else {
                                onDismiss()
                                nav.push(Route.CalendarSync)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.cal_sub_manage_action))
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        enabled = !converting,
                        onClick = {
                            if (converting) return@TextButton
                            converting = true
                            val desc = resources.getString(R.string.delete_desc, e.title)
                            actions.feedback(FeedbackEvent.DELETE)
                            actions.commit(Edits.delete(snap, e, desc, System.currentTimeMillis()), desc)
                            onDismiss()
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        enabled = !converting,
                        onClick = {
                            if (converting) return@Button
                            converting = true
                            val newId = Ids.next()
                            val sortOrder = (snap.tasks.maxOfOrNull { it.sortOrder } ?: 0) + 1
                            val task = Unify.eventToTask(e, newId, sortOrder)
                            val desc = resources.getString(R.string.event_detail_convert)
                            val cs =
                                ChangeSet(
                                    Ids.next(),
                                    desc,
                                    Source.MANUAL,
                                    System.currentTimeMillis(),
                                    listOf(Change.Add(task), Change.Remove(e)),
                                )
                            actions.commit(cs, resources.getString(R.string.event_detail_converted_toast), undoable = false)
                            scope.launch {
                                app.repo.snapshot.first { s -> s.tasks.any { it.id == newId } }
                                onDismiss()
                                nav.openTask(newId)
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.event_detail_convert))
                    }
                }
            }
        }
    }
}

@Composable
private fun EventInfoRow(
    label: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 16.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 课程备注块：默认仅展示当周与通用备注；存在其他周备注时单击切换展开全部/部分，
 * 展开全部时高亮当前周目对应行；长按可复制当前展示的备注文本。
 */
@Composable
fun CourseNoteBox(
    note: String,
    week: Int?,
    parsedNote: CourseNotes.Parsed,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    onCopied: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scheme = MaterialTheme.colorScheme
    var showAllNotes by remember(note, week) { mutableStateOf(false) }
    val canToggle = parsedNote.hasOtherWeeks && parsedNote.focusedNotes.isNotEmpty()
    val trimmed = remember(note) { HtmlEntities.decode(note).trim() }
    val focusedText = remember(trimmed, parsedNote) { parsedNote.focusedNotes.joinToString("\n").ifBlank { trimmed } }
    val highlightStyle =
        SpanStyle(
            color = scheme.primary,
            fontWeight = FontWeight.SemiBold,
            background = scheme.primary.copy(alpha = 0.14f),
        )
    val mutedStyle = SpanStyle(color = scheme.onSurfaceVariant)
    val displayText =
        if (showAllNotes) {
            remember(trimmed, week, highlightStyle, mutedStyle) {
                buildAnnotatedString {
                    trimmed.lines().forEachIndexed { index, line ->
                        if (index > 0) append('\n')
                        when {
                            CourseNotes.isCurrentWeekLine(line, week) -> withStyle(highlightStyle) { append(line) }
                            CourseNotes.isWeekLine(line) -> withStyle(mutedStyle) { append(line) }
                            else -> append(line)
                        }
                    }
                }
            }
        } else {
            AnnotatedString(focusedText)
        }
    val copiedMsg = stringResource(R.string.course_note_copied)
    val scrollState = rememberScrollState()
    LaunchedEffect(showAllNotes) {
        if (!showAllNotes) scrollState.scrollTo(0)
    }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHighest.copy(alpha = 0.6f))
                .animateContentSize(MintTheme.spec())
                .heightIn(max = 220.dp)
                .verticalScroll(scrollState),
    ) {
        Text(
            text = displayText,
            style = textStyle,
            color = scheme.onSurface,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .mintClickable(
                        pressedScale = if (canToggle) 0.985f else 0.99f,
                        role = if (canToggle) Role.Button else null,
                        onLongClick = {
                            ctx
                                .getSystemService(ClipboardManager::class.java)
                                ?.setPrimaryClip(ClipData.newPlainText("course_note", displayText.text))
                            (ctx.applicationContext as? GokeApp)?.feedback?.play(FeedbackEvent.SOFT_TICK, view)
                            if (onCopied != null) {
                                onCopied(copiedMsg)
                            } else {
                                postToast(ctx, copiedMsg)
                            }
                        },
                        onClick = {
                            if (canToggle) showAllNotes = !showAllNotes
                        },
                    ).padding(contentPadding),
        )
    }
}
