package app.goke.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.CourseException
import app.goke.core.model.CourseNotes
import app.goke.core.model.ExceptionType
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.recurrence.CourseOccurrenceIndex
import app.goke.core.time.SemesterCalendar
import app.goke.core.time.WeekSets
import app.goke.core.todo.TaskLogic
import app.goke.core.util.Ids
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalNav
import app.goke.ui.LocalTabVisible
import app.goke.ui.Route
import app.goke.ui.dueLabel
import app.goke.ui.fullDate
import app.goke.ui.hm
import app.goke.ui.icons.GridView
import app.goke.ui.icons.Link
import app.goke.ui.icons.Visibility
import app.goke.ui.icons.VisibilityOff
import app.goke.ui.monthDay
import app.goke.ui.screens.Stepper
import app.goke.ui.screens.TodoLine
import app.goke.ui.screens.todoIndexOf
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayFull
import app.goke.ui.weekdayShort
import java.time.LocalDate
import java.time.LocalDateTime

private val CourseSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val RoomSplitRegex = Regex("[,，/、;；\\s]+")

/** 调课面板预填状态：课表选位或站外直接调课共用。 */
data class ReschedulePrefill(
    val occ: CourseOccurrence,
    val week: Int,
    val dow: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val room: String,
)

/**
 * 共享课程详情与单周调课抽屉：在课表、今日、日历三个入口复用同一套单周编辑、停课、调课、恢复与课时待办能力。
 * 当 [onPickOnGrid] 为空（如在今日或日历页打开）时，点按「调课」直接切入内置 [ReschedulePanel] 调整周次、星期、节次与教室。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CourseSheet(
    cell: TimetableCell?,
    prefill: ReschedulePrefill? = null,
    sem: Semester,
    snap: Snapshot,
    cal: SemesterCalendar,
    nowState: State<LocalDateTime>,
    today: LocalDate,
    onPickOnGrid: ((CourseOccurrence) -> Unit)? = null,
    onJumpToWeek: ((Int) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var lastCell by remember { mutableStateOf(cell) }
    var lastPrefill by remember { mutableStateOf(prefill) }
    var localPrefill by remember { mutableStateOf<ReschedulePrefill?>(null) }
    var bindingTodos by remember { mutableStateOf(false) }
    var showTodos by remember { mutableStateOf(true) }
    var bindQuery by remember { mutableStateOf("") }
    LaunchedEffect(cell, prefill) {
        if (cell != null) {
            lastCell = cell
            lastPrefill = null
            localPrefill = null
            bindingTodos = false
            showTodos = true
            bindQuery = ""
        } else if (prefill != null) {
            lastPrefill = prefill
            lastCell = null
            localPrefill = null
            bindingTodos = false
            showTodos = true
            bindQuery = ""
        } else {
            localPrefill = null
        }
    }
    val visible = cell != null || prefill != null
    val effectivePrefill = prefill ?: localPrefill
    val activePrefill = effectivePrefill ?: if (cell == null) lastPrefill else null
    val activeCell = cell ?: if (activePrefill == null) lastCell else null
    val activeOcc = activePrefill?.occ ?: activeCell?.occ

    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(cell, prefill, localPrefill) {
        if (cell != null || prefill != null || localPrefill != null) {
            submitted = false
        }
    }
    val canAct = visible && !submitted

    MintSheetOverlay(
        visible = visible,
        onDismissRequest = onDismiss,
        scrimAlpha = 0.35f,
        canDragDismiss = true,
        predictiveBackEnabled = visible && LocalTabVisible.current.value,
        sheetModifier =
            Modifier
                .statusBarsPadding()
                .padding(top = 16.dp),
        shape = CourseSheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        dragHandle = true,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            if (activeOcc == null) return@Column
            BackHandler(enabled = visible && activePrefill == null && bindingTodos) {
                bindingTodos = false
            }
            BackHandler(enabled = visible && prefill == null && localPrefill != null) {
                localPrefill = null
            }
            val ctx = LocalContext.current
            val resources = LocalResources.current
            val nav = LocalNav.current
            val actions = LocalActions.current
            val o = activeOcc
            val c = o.course
            val liveCourse = snap.courses.firstOrNull { it.id == c.id && it.deletedAt == null } ?: c
            val fadeSpec = MintTheme.effects<Float>()

            fun openEdit(focusWeekPicker: Boolean = false) {
                if (!visible || submitted) return
                submitted = true
                onDismiss()
                nav.push(
                    Route.CourseEdit(
                        id = liveCourse.id,
                        focusWeek = o.originalWeek,
                        focusWeekPicker = focusWeekPicker,
                    ),
                )
            }

            fun openNewTodo() {
                if (!visible || submitted) return
                submitted = true
                onDismiss()
                nav.push(Route.TodoEdit(courseId = liveCourse.id, courseWeek = o.originalWeek))
            }

            AnimatedContent(
                targetState = activePrefill != null,
                transitionSpec = { (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(null) },
                label = "course-sheet-mode",
            ) { editing ->
                if (!editing && activeCell != null) {
                    val now = nowState.value
                    val courseById = remember(snap.courses) { snap.courses.filter { it.deletedAt == null }.associateBy { it.id } }
                    val courseIndex =
                        remember(snap, sem) {
                            if (sem == snap.currentSemester) {
                                snap.courseOccurrenceIndex
                            } else {
                                CourseOccurrenceIndex(sem, snap.courses, snap.exceptions)
                            }
                        }
                    val relatedTodos =
                        remember(snap.tasks, courseIndex, o, now) {
                            TaskLogic.forOccurrence(snap.tasks, courseIndex, o, now)
                        }
                    val todoIndex = remember(snap, now) { todoIndexOf(snap, now) }

                    fun toggleBind(
                        task: Task,
                        bind: Boolean,
                    ) {
                        if (!visible) return
                        val ms = System.currentTimeMillis()
                        val updated =
                            if (bind) {
                                task.withCourseLink(
                                    courseId = liveCourse.id,
                                    courseWeek = o.originalWeek,
                                    dueBeforeNextClass = task.due == null && task.blockStart == null,
                                )
                            } else {
                                task.withCourseLink(
                                    courseId = null,
                                    courseWeek = null,
                                    dueBeforeNextClass = false,
                                )
                            }
                        val msg =
                            if (bind) {
                                resources.getString(R.string.course_todos_bound_toast, liveCourse.name)
                            } else {
                                resources.getString(R.string.course_todos_unbound_toast, task.title)
                            }
                        actions.commit(Edits.save(snap, updated, msg, ms), msg, undoable = true)
                    }

                    AnimatedContent(
                        targetState = bindingTodos,
                        transitionSpec = { (fadeIn(fadeSpec) togetherWith fadeOut(fadeSpec)).using(null) },
                        label = "course-sheet-todos",
                    ) { isBinding ->
                        if (isBinding) {
                            val initialOrder =
                                remember(liveCourse.id, o.originalWeek, isBinding) {
                                    if (!isBinding) {
                                        emptyMap()
                                    } else {
                                        snap.tasks
                                            .asSequence()
                                            .filter { it.deletedAt == null && it.parentId == null && !it.done && it.parcelCode() == null }
                                            .sortedWith(
                                                compareBy<Task>(
                                                    {
                                                        when {
                                                            TaskLogic.matchesOccurrence(it, o, courseIndex, now) -> 0
                                                            it.courseId == null -> 1
                                                            else -> 2
                                                        }
                                                    },
                                                    { it.due ?: it.blockStart ?: LocalDateTime.MAX },
                                                    { -it.updatedAt },
                                                ),
                                            ).mapIndexed { idx, t -> t.id to idx }
                                            .toMap()
                                    }
                                }
                            val allCandidates =
                                remember(snap.tasks, initialOrder) {
                                    snap.tasks
                                        .asSequence()
                                        .filter { it.deletedAt == null && it.parentId == null && !it.done && it.parcelCode() == null }
                                        .sortedWith(compareBy({ initialOrder[it.id] ?: Int.MAX_VALUE }, { -it.updatedAt }))
                                        .toList()
                                }
                            val q = bindQuery.trim()
                            val filtered =
                                if (q.isEmpty()) {
                                    allCandidates
                                } else {
                                    allCandidates.filter { t ->
                                        t.title.contains(q, ignoreCase = true) || t.note.contains(q, ignoreCase = true)
                                    }
                                }

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .padding(bottom = 24.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(onClick = { bindingTodos = false }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                                    }
                                    Text(
                                        stringResource(R.string.course_todos_bind_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(enabled = canAct, onClick = ::openNewTodo) {
                                        Icon(Icons.Rounded.Add, stringResource(R.string.course_todos_add))
                                    }
                                }
                                if (allCandidates.size > 5) {
                                    val searchLabel = stringResource(R.string.course_todos_bind_search)
                                    MintSearchBar(
                                        value = bindQuery,
                                        onValueChange = { bindQuery = it },
                                        placeholder = searchLabel,
                                        contentDescription = searchLabel,
                                        clearContentDescription = stringResource(R.string.settings_search_clear_cd),
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                }
                                if (filtered.isEmpty()) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.course_todos_bind_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FilledTonalButton(enabled = canAct, onClick = ::openNewTodo) {
                                            Text(stringResource(R.string.course_todos_add))
                                        }
                                    }
                                } else {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 320.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        filtered.forEach { t ->
                                            val isBound = TaskLogic.matchesOccurrence(t, o, courseIndex, now)
                                            val otherCourse = if (!isBound) courseById[t.courseId] else null
                                            val otherOcc =
                                                if (!isBound && otherCourse != null && t.courseWeek != null) {
                                                    TaskLogic.targetOccurrence(t, courseIndex, now)
                                                } else {
                                                    null
                                                }
                                            val timeMeta =
                                                when {
                                                    t.dueBeforeNextClass -> stringResource(R.string.course_link_before_class)
                                                    t.due != null -> ctx.dueLabel(t.due!!, t.dueHasTime, today)
                                                    t.blockStart != null -> ctx.dueLabel(t.blockStart!!, true, today)
                                                    else -> null
                                                }
                                            val boundOtherLabel =
                                                otherCourse?.let { oc ->
                                                    if (otherOcc != null) {
                                                        stringResource(R.string.course_todos_bound_other_session, oc.name, ctx.monthDay(otherOcc.date))
                                                    } else {
                                                        stringResource(R.string.course_todos_bound_other, oc.name)
                                                    }
                                                }
                                            val sub =
                                                listOfNotNull(
                                                    timeMeta,
                                                    boundOtherLabel,
                                                ).joinToString(" · ")
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .mintClickable(pressedScale = 0.98f) { toggleBind(t, !isBound) }
                                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                MintCheck(
                                                    checked = isBound,
                                                    onChange = { toggleBind(t, !isBound) },
                                                    size = 18.dp,
                                                )
                                                Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                                                    Text(
                                                        t.title,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (sub.isNotEmpty()) {
                                                        Text(
                                                            sub,
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            val noteState =
                                remember(liveCourse.note, o.originalWeek, o.week) {
                                    val byOrig = CourseNotes.parse(liveCourse.note, o.originalWeek)
                                    if (byOrig.currentWeekNotes.isNotEmpty() || o.week == o.originalWeek) {
                                        o.originalWeek to byOrig
                                    } else {
                                        o.week to CourseNotes.parse(liveCourse.note, o.week)
                                    }
                                }
                            val noteWeek = noteState.first
                            val parsedNote = noteState.second

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp)
                                    .padding(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val sheetExam =
                                    if (liveCourse.isExam) {
                                        JxfwSync.splitExamDisplay(liveCourse.name, stringResource(R.string.kind_exam))
                                    } else {
                                        null
                                    }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .width(4.dp)
                                            .height(22.dp)
                                            .clip(CircleShape)
                                            .background(MintTheme.colors.resolveFg(liveCourse.colorIndex, liveCourse.customColor)),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        sheetExam?.title ?: liveCourse.name,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (sheetExam != null) {
                                        Spacer(Modifier.width(8.dp))
                                        Tag(
                                            sheetExam.badgeFull,
                                            MaterialTheme.colorScheme.tertiaryContainer,
                                            MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                    }
                                }
                                Text(
                                    "${ctx.weekdayShort(o.date.dayOfWeek.value).let { stringResource(R.string.weekday_prefix, it) }} ${o.start.hm()}–${o.end.hm()} · ${stringResource(R.string.periods_range, o.startPeriod, o.endPeriod)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 14.dp, bottom = if (o.rescheduled) 2.dp else 8.dp),
                                )
                                val dayOverride =
                                    remember(o.dayOverrideId, sem.dayOverrides) {
                                        o.dayOverrideId?.let { id -> sem.dayOverrides.firstOrNull { it.id == id } }
                                    }
                                if (o.rescheduled) {
                                    val origHint =
                                        if (o.dayOverrideId != null) {
                                            if (dayOverride != null) {
                                                val sourceText = ctx.fullDate(dayOverride.sourceDate)
                                                val label = dayOverride.label?.trim().orEmpty()
                                                if (label.isNotEmpty()) {
                                                    stringResource(R.string.course_day_override_from_hint_labeled, sourceText, label)
                                                } else {
                                                    stringResource(R.string.course_day_override_from_hint, sourceText)
                                                }
                                            } else {
                                                stringResource(R.string.course_day_override_from_hint_fallback)
                                            }
                                        } else {
                                            val origDow = stringResource(R.string.weekday_prefix, ctx.weekdayShort(liveCourse.dayOfWeek))
                                            if (liveCourse.startPeriod == liveCourse.endPeriod) {
                                                stringResource(R.string.reschedule_from_hint_single, o.originalWeek, origDow, liveCourse.startPeriod)
                                            } else {
                                                stringResource(R.string.reschedule_from_hint, o.originalWeek, origDow, liveCourse.startPeriod, liveCourse.endPeriod)
                                            }
                                        }
                                    Text(
                                        origHint,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 14.dp, bottom = 8.dp),
                                    )
                                }
                                if (o.room.isNotBlank()) {
                                    val fullRoom =
                                        remember(o.room) {
                                            o.room
                                                .split(RoomSplitRegex)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" / ")
                                                .ifBlank { o.room }
                                        }
                                    ValueRow(stringResource(R.string.label_room), fullRoom, onClick = { openEdit() })
                                }
                                if (liveCourse.teacher.isNotBlank()) {
                                    ValueRow(stringResource(R.string.label_teacher), liveCourse.teacher, onClick = { openEdit() })
                                }
                                ValueRow(stringResource(R.string.week_label), WeekSets.format(liveCourse.weeks), onClick = { openEdit(focusWeekPicker = true) })
                                if (activeCell.kind == CellKind.NORMAL) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .mintClickable(enabled = relatedTodos.isNotEmpty(), pressedScale = 0.98f) {
                                                    showTodos = !showTodos
                                                }.padding(end = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.tab_todo),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (relatedTodos.isNotEmpty()) {
                                                Box(
                                                    Modifier
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                                        .padding(horizontal = 7.dp, vertical = 1.dp),
                                                ) {
                                                    Text(
                                                        "${relatedTodos.size}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(
                                            enabled = canAct,
                                            onClick = {
                                                bindQuery = ""
                                                bindingTodos = true
                                            },
                                        ) {
                                            Icon(
                                                Icons.Rounded.Link,
                                                stringResource(R.string.course_todos_bind),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            enabled = canAct,
                                            onClick = ::openNewTodo,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Add,
                                                stringResource(R.string.course_todos_add),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(
                                            enabled = relatedTodos.isNotEmpty(),
                                            onClick = { showTodos = !showTodos },
                                        ) {
                                            Icon(
                                                if (showTodos && relatedTodos.isNotEmpty()) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                stringResource(if (showTodos && relatedTodos.isNotEmpty()) R.string.course_todos_hide else R.string.course_todos_show),
                                                tint =
                                                    when {
                                                        relatedTodos.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                                        showTodos -> MaterialTheme.colorScheme.primary
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = showTodos && relatedTodos.isNotEmpty(),
                                        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
                                    ) {
                                        Column(Modifier.fillMaxWidth()) {
                                            relatedTodos.forEach { t ->
                                                TodoLine(
                                                    task = t,
                                                    snap = snap,
                                                    now = now,
                                                    index = todoIndex,
                                                    modifier = Modifier.padding(vertical = 1.dp),
                                                    onClick = {
                                                        if (!visible || submitted) return@TodoLine
                                                        submitted = true
                                                        onDismiss()
                                                        nav.openTask(t.id)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                if (liveCourse.note.isNotBlank()) {
                                    CourseNoteBox(
                                        note = liveCourse.note,
                                        week = noteWeek,
                                        parsedNote = parsedNote,
                                        textStyle = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(top = 6.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                        onCopied = actions::toast,
                                    )
                                }
                                if (liveCourse.attachments.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    AttachmentEditor(
                                        items = liveCourse.attachments,
                                        onChange = {},
                                        editable = false,
                                    )
                                }
                                if (activeCell.kind == CellKind.NORMAL) {
                                    Spacer(Modifier.height(10.dp))
                                    // 小屏放不下多个按钮就换行，主次不变：编辑 > 停课 > 调课
                                    val secondaryColors =
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            enabled = canAct,
                                            onClick = { openEdit() },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) { Text(stringResource(R.string.edit)) }
                                        FilledTonalButton(
                                            enabled = canAct,
                                            onClick = {
                                                if (!visible || submitted) return@FilledTonalButton
                                                submitted = true
                                                val origW = o.originalWeek
                                                val ex = CourseException(Ids.next(), liveCourse.id, origW, ExceptionType.CANCEL)
                                                val old = snap.exceptions.firstOrNull { it.deletedAt == null && it.courseId == liveCourse.id && it.week == origW }
                                                val cs = Edits.save(snap, if (old != null) ex.copy(id = old.id) else ex, resources.getString(R.string.cancel_class_desc, liveCourse.name), System.currentTimeMillis())
                                                actions.commit(cs, resources.getString(R.string.cancel_class_toast, liveCourse.name))
                                                onDismiss()
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            colors = secondaryColors,
                                        ) { Text(stringResource(R.string.cancel_class_this_week)) }
                                        FilledTonalButton(
                                            enabled = canAct,
                                            onClick = {
                                                if (!visible || submitted) return@FilledTonalButton
                                                if (onPickOnGrid != null) {
                                                    submitted = true
                                                    onPickOnGrid(o)
                                                } else {
                                                    localPrefill =
                                                        ReschedulePrefill(
                                                            occ = o,
                                                            week = o.week,
                                                            dow = o.date.dayOfWeek.value,
                                                            startPeriod = o.startPeriod,
                                                            endPeriod = o.endPeriod,
                                                            room = o.room,
                                                        )
                                                }
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            colors = secondaryColors,
                                        ) { Text(stringResource(R.string.reschedule)) }
                                    }
                                    if (o.rescheduled) {
                                        if (o.dayOverrideId != null) {
                                            TextButton(
                                                enabled = canAct && dayOverride != null,
                                                onClick = {
                                                    if (!visible || submitted) return@TextButton
                                                    val ov = dayOverride ?: return@TextButton
                                                    submitted = true
                                                    val updated = sem.copy(dayOverrides = sem.dayOverrides.filterNot { it.id == ov.id })
                                                    val desc =
                                                        resources.getString(
                                                            R.string.day_override_commit_revert_desc,
                                                            ov.sourceDate.toString(),
                                                        )
                                                    actions.commit(
                                                        Edits.save(snap, updated, desc, System.currentTimeMillis()),
                                                        resources.getString(R.string.day_override_reverted_toast),
                                                    )
                                                    onJumpToWeek?.invoke(o.originalWeek)
                                                    onDismiss()
                                                },
                                            ) { Text(stringResource(R.string.course_day_override_revert)) }
                                        } else {
                                            TextButton(
                                                enabled = canAct,
                                                onClick = {
                                                    if (!visible || submitted) return@TextButton
                                                    submitted = true
                                                    val origW = o.originalWeek
                                                    val changes =
                                                        snap.exceptions
                                                            .filter { it.deletedAt == null && it.courseId == liveCourse.id && it.week == origW }
                                                            .map { Change.Remove(it) }
                                                    if (changes.isNotEmpty()) {
                                                        actions.commit(
                                                            ChangeSet(
                                                                Ids.next(),
                                                                resources.getString(R.string.restore_class_desc, liveCourse.name),
                                                                Source.MANUAL,
                                                                System.currentTimeMillis(),
                                                                changes,
                                                            ),
                                                            resources.getString(R.string.restore_class_toast),
                                                        )
                                                        onJumpToWeek?.invoke(origW)
                                                    }
                                                    onDismiss()
                                                },
                                            ) { Text(stringResource(R.string.restore_class)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (activePrefill != null) {
                    ReschedulePanel(
                        prefill = activePrefill,
                        sem = sem,
                        snap = snap,
                        cal = cal,
                        canAct = canAct,
                        trySubmit = {
                            if (!visible || submitted) {
                                false
                            } else {
                                submitted = true
                                true
                            }
                        },
                        onPickOnGrid =
                            onPickOnGrid?.let { pick ->
                                {
                                    if (visible && !submitted) {
                                        submitted = true
                                        pick(o)
                                    }
                                }
                            },
                        onBack =
                            if (prefill == null && localPrefill != null) {
                                { localPrefill = null }
                            } else {
                                null
                            },
                        onCommitted = { targetWeek ->
                            onDismiss()
                            onJumpToWeek?.invoke(targetWeek)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReschedulePanel(
    prefill: ReschedulePrefill,
    sem: Semester,
    snap: Snapshot,
    cal: SemesterCalendar,
    canAct: Boolean,
    trySubmit: () -> Boolean,
    onPickOnGrid: (() -> Unit)?,
    onBack: (() -> Unit)?,
    onCommitted: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val actions = LocalActions.current
    val scheme = MaterialTheme.colorScheme
    val occ = prefill.occ
    val c = occ.course
    val origW = occ.originalWeek
    val periodCount = cal.periods.size.coerceAtLeast(1)

    var newWeek by remember(prefill) { mutableIntStateOf(prefill.week.coerceIn(1, cal.totalWeeks)) }
    var dow by remember(prefill) { mutableIntStateOf(prefill.dow.coerceIn(1, 7)) }
    var start by remember(prefill) { mutableIntStateOf(prefill.startPeriod.coerceIn(1, periodCount)) }
    var end by remember(prefill) { mutableIntStateOf(prefill.endPeriod.coerceIn(start, periodCount)) }
    var room by remember(prefill) { mutableStateOf(prefill.room) }

    val targetDate = remember(cal, newWeek, dow) { cal.dateOf(newWeek, dow) }
    val clockText =
        remember(cal, start, end) {
            val s = cal.startTime(start)?.hm()
            val e = cal.endTime(end)?.hm()
            if (s != null && e != null) "$s–$e" else ""
        }
    val periodSpanText =
        if (start == end) {
            stringResource(R.string.period_n, start)
        } else {
            stringResource(R.string.periods_range, start, end)
        }
    val periodSummary = listOfNotNull(periodSpanText, clockText.takeIf { it.isNotEmpty() }).joinToString(" · ")
    val sameSlotAsOriginal = newWeek == origW && dow == c.dayOfWeek && start == c.startPeriod && end == c.endPeriod
    val clashes =
        remember(snap, sem, newWeek, dow, start, end, c.id, origW) {
            CourseExpander
                .occurrencesInWeek(sem, snap.courses, snap.exceptions, newWeek)
                .filter { other ->
                    other.date.dayOfWeek.value == dow &&
                        other.startPeriod <= end &&
                        other.endPeriod >= start &&
                        !(other.course.id == c.id && other.originalWeek == origW) &&
                        !(c.isExam && !other.course.isExam && JxfwSync.isSameCourseForExam(c.name, other.course.name))
                }
        }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
            }
            Text(
                stringResource(R.string.reschedule_title, c.name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onPickOnGrid != null) {
                TextButton(onClick = onPickOnGrid) {
                    Icon(Icons.Rounded.GridView, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.reschedule_pick_on_grid))
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerLow)
                .then(
                    if (onPickOnGrid != null) {
                        Modifier.mintClickable(pressedScale = 0.99f, role = Role.Button, onClick = onPickOnGrid)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(R.string.reschedule_summary_line, newWeek, ctx.weekdayFull(dow), ctx.monthDay(targetDate)),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                periodSummary,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurface,
            )
            if (!sameSlotAsOriginal) {
                val origDow = stringResource(R.string.weekday_prefix, ctx.weekdayShort(c.dayOfWeek))
                val origHint =
                    if (c.startPeriod == c.endPeriod) {
                        stringResource(R.string.reschedule_from_hint_single, origW, origDow, c.startPeriod)
                    } else {
                        stringResource(R.string.reschedule_from_hint, origW, origDow, c.startPeriod, c.endPeriod)
                    }
                Text(
                    origHint,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        if (onPickOnGrid == null) {
            Spacer(Modifier.height(8.dp))
            Stepper(
                label = stringResource(R.string.week_label),
                value = newWeek,
                min = 1,
                max = cal.totalWeeks,
                display = { resources.getString(R.string.week_n, it) },
                onChange = { newWeek = it },
            )
            Stepper(
                label = stringResource(R.string.weekday_label),
                value = dow,
                min = 1,
                max = 7,
                display = { ctx.weekdayFull(it) },
                onChange = { dow = it },
            )
            Stepper(
                label = stringResource(R.string.start_period),
                value = start,
                min = 1,
                max = periodCount,
                display = { resources.getString(R.string.period_n, it) },
                onChange = { next ->
                    start = next
                    if (end < next) end = next
                },
            )
            Stepper(
                label = stringResource(R.string.course_end_period),
                value = end,
                min = start,
                max = periodCount,
                display = { resources.getString(R.string.period_n, it) },
                onChange = { end = it },
            )
        }

        Spacer(Modifier.height(12.dp))
        TonalField(
            label = stringResource(R.string.label_room),
            value = room,
            onChange = { room = it },
        )

        AnimatedVisibility(
            visible = clashes.isNotEmpty(),
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
        ) {
            ConflictCard(
                title = stringResource(R.string.conflict_title),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                clashes.take(4).forEach { other ->
                    val clashText =
                        if (other.startPeriod == other.endPeriod) {
                            stringResource(R.string.reschedule_clash_item_single, other.course.name, other.startPeriod)
                        } else {
                            stringResource(R.string.reschedule_clash_item, other.course.name, other.startPeriod, other.endPeriod)
                        }
                    Text(clashText, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Button(
            enabled = canAct,
            onClick = {
                if (!trySubmit()) return@Button
                val trimmedRoom = room.trim()
                val old = snap.exceptions.firstOrNull { it.deletedAt == null && it.courseId == c.id && it.week == origW }
                val sameAsOriginal = sameSlotAsOriginal && trimmedRoom == c.room
                if (sameAsOriginal) {
                    if (old != null) {
                        actions.commit(
                            ChangeSet(
                                Ids.next(),
                                resources.getString(R.string.restore_class_desc, c.name),
                                Source.MANUAL,
                                System.currentTimeMillis(),
                                listOf(Change.Remove(old)),
                            ),
                            resources.getString(R.string.restore_class_toast),
                        )
                        onCommitted(origW)
                    } else {
                        actions.toast(resources.getString(R.string.reschedule_unchanged_toast))
                        onCommitted(origW)
                    }
                } else {
                    val ex =
                        CourseException(
                            old?.id ?: Ids.next(),
                            c.id,
                            origW,
                            ExceptionType.RESCHEDULE,
                            newWeek,
                            dow,
                            start,
                            end,
                            trimmedRoom.takeIf { it != c.room },
                        )
                    actions.commit(
                        Edits.save(snap, ex, resources.getString(R.string.reschedule_desc, c.name), System.currentTimeMillis()),
                        resources.getString(R.string.reschedule_toast, c.name),
                    )
                    actions.feedback(FeedbackEvent.SUCCESS)
                    onCommitted(newWeek)
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.reschedule_confirm))
        }
    }
}
