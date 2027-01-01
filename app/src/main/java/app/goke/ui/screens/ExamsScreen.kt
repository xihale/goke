package app.goke.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.ExamEntry
import app.goke.core.agenda.ExamSchedule
import app.goke.core.agenda.ExamScheduleState
import app.goke.core.agenda.ExamSourceKind
import app.goke.core.agenda.ExamStatus
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Edits
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.jxfw.JxfwGradeCheck
import app.goke.core.jxfw.JxfwSync
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.jxfw.JxfwException
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.DatePickerDlg
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.FieldText
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.JxfwErrorBanner
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.Tag
import app.goke.ui.components.TimePickerDlg
import app.goke.ui.components.ValueRow
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.isExamEventDraftDirty
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.fullDate
import app.goke.ui.hm
import app.goke.ui.icons.Event
import app.goke.ui.icons.ExpandMore
import app.goke.ui.icons.NotificationsActive
import app.goke.ui.monthDay
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 「考试安排」：集中查看待考倒计时、缓考状态与已考完场次（默认收起）。 */
@Composable
fun ExamsScreen(onBack: () -> Unit) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val gradesState by app.jxfw.gradesState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.jxfw.hydrateGrades() } }

    var showEventSheet by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<Event?>(null) }
    val captchaUsername = jxfwState.username?.trim().orEmpty()
    var triggerCaptcha: (() -> Unit)? = null

    fun runSync(allowAutoCaptcha: Boolean) {
        scope.launch {
            try {
                val term =
                    snap.currentSemester?.academicTerm?.takeIf { it.isNotBlank() }
                        ?: jxfwState.term?.takeIf { it.isNotBlank() }
                        ?: app.jxfw.currentTerm()
                val plan = app.jxfw.syncExams(termCode = term)
                dispatchJxfwSyncFeedback(
                    plan = plan,
                    fallbackSkipMessage = app.jxfw.state.value.lastResult,
                    onSuccessFeedback = { actions.feedback(FeedbackEvent.SUCCESS) },
                    showToast = actions::toast,
                    successToast = resources.getString(R.string.jxfw_done_toast),
                )
            } catch (e: JxfwException) {
                if (e.kind == JxfwException.Kind.CAPTCHA && allowAutoCaptcha && captchaUsername.isNotEmpty()) {
                    triggerCaptcha?.invoke()
                }
            }
        }
    }

    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = captchaUsername,
            scope = scope,
            onRetry = { runSync(allowAutoCaptcha = false) },
        )
    triggerCaptcha = captchaRecovery::start
    val onStartCaptcha: (() -> Unit)? = if (captchaUsername.isNotEmpty()) captchaRecovery::start else null

    val onAddExam: () -> Unit = {
        editingEvent = null
        showEventSheet = true
    }

    val deleteExam: (ExamEntry) -> Unit = { entry ->
        val target =
            when (entry.sourceKind) {
                ExamSourceKind.EVENT -> snap.events.firstOrNull { it.deletedAt == null && it.id == entry.sourceId }
                ExamSourceKind.COURSE -> snap.courses.firstOrNull { it.deletedAt == null && it.id == entry.sourceId }
                ExamSourceKind.TASK -> snap.tasks.firstOrNull { it.deletedAt == null && it.id == entry.sourceId }
            }
        if (target != null) {
            val desc = resources.getString(R.string.delete_desc, entry.title)
            actions.feedback(FeedbackEvent.DELETE)
            actions.commit(Edits.delete(snap, target, desc, System.currentTimeMillis()), desc)
        }
    }

    OnJxfwAuthReturn(nav = nav) {
        if (!jxfwState.busy) {
            runSync(allowAutoCaptcha = true)
        }
    }

    ExamsContent(
        snap = snap,
        now = remember(snap) { LocalDateTime.now() },
        loggedIn = jxfwState.loggedIn,
        autoGradeCheck = jxfwState.autoGradeCheck,
        busy = jxfwState.busy,
        syncError = jxfwState.lastError,
        syncErrorKind = jxfwState.lastErrorKind,
        grades = gradesState.grades,
        manualDeferredKeys = settings.deferredExamKeys,
        dismissedAutoDeferredKeys = settings.dismissedAutoDeferredExamKeys,
        onBack = onBack,
        onSync = { runSync(allowAutoCaptcha = true) },
        onStartCaptcha = onStartCaptcha,
        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
        onAddExam = onAddExam,
        onToggleDeferred = { entry ->
            app.settings.update { st ->
                if (entry.isDeferred) {
                    st.copy(
                        deferredExamKeys = st.deferredExamKeys - entry.key,
                        dismissedAutoDeferredExamKeys =
                            if (entry.deferredByGrade) {
                                st.dismissedAutoDeferredExamKeys + entry.key
                            } else {
                                st.dismissedAutoDeferredExamKeys
                            },
                    )
                } else {
                    st.copy(
                        deferredExamKeys = st.deferredExamKeys + entry.key,
                        dismissedAutoDeferredExamKeys = st.dismissedAutoDeferredExamKeys - entry.key,
                    )
                }
            }
        },
        onEditExam = { entry ->
            when (entry.sourceKind) {
                ExamSourceKind.COURSE -> {
                    nav.push(Route.CourseEdit(id = entry.sourceId))
                }

                ExamSourceKind.TASK -> {
                    nav.push(Route.TodoEdit(id = entry.sourceId))
                }

                ExamSourceKind.EVENT -> {
                    val target = snap.events.firstOrNull { it.deletedAt == null && it.id == entry.sourceId }
                    if (target != null) {
                        editingEvent = target
                        showEventSheet = true
                    }
                }
            }
        },
        onDeleteExam = deleteExam,
        onOpenReminders = { nav.push(Route.Reminders) },
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
    )

    if (showEventSheet) {
        val original = editingEvent
        ExamEventEditSheet(
            event = original,
            onDismiss = {
                showEventSheet = false
                editingEvent = null
            },
            onSave = { saved ->
                val nowMillis = System.currentTimeMillis()
                val next = saved.copy(updatedAt = nowMillis)
                val (desc, change, toast) =
                    if (original == null) {
                        Triple(
                            resources.getString(R.string.exams_add_event_title),
                            Change.Add(next),
                            resources.getString(R.string.exams_add_saved_toast),
                        )
                    } else {
                        Triple(
                            resources.getString(R.string.exams_edit_event_title),
                            Change.Modify(before = original, after = next),
                            resources.getString(R.string.exams_edit_saved_toast),
                        )
                    }
                val cs =
                    ChangeSet(
                        id = Ids.next(),
                        description = desc,
                        source = Source.MANUAL,
                        createdAt = nowMillis,
                        changes = listOf(change),
                    )
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.commit(cs, toast)
                showEventSheet = false
                editingEvent = null
            },
            onDelete =
                original?.let { target ->
                    {
                        val desc = resources.getString(R.string.delete_desc, target.title)
                        actions.feedback(FeedbackEvent.DELETE)
                        actions.commit(Edits.delete(snap, target, desc, System.currentTimeMillis()), desc)
                        showEventSheet = false
                        editingEvent = null
                    }
                },
        )
    }

    JxfwCaptchaRecoveryHost(captchaRecovery)
}

@Composable
internal fun ExamsContent(
    snap: Snapshot,
    now: LocalDateTime,
    loggedIn: Boolean,
    busy: Boolean,
    grades: List<JxfwGrade>,
    manualDeferredKeys: Set<String>,
    dismissedAutoDeferredKeys: Set<String>,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onOpenJxfw: () -> Unit,
    onToggleDeferred: (ExamEntry) -> Unit,
    onEditExam: (ExamEntry) -> Unit,
    onAddExam: () -> Unit = {},
    onDeleteExam: (ExamEntry) -> Unit = {},
    onOpenReminders: () -> Unit = {},
    autoGradeCheck: Boolean = true,
    syncError: String? = null,
    syncErrorKind: JxfwException.Kind? = null,
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    val fallbackBadge = stringResource(R.string.kind_exam)
    val examSemesters = remember(snap) { ExamSchedule.semestersWithExams(snap) }
    val defaultSemId =
        remember(snap, examSemesters) {
            snap.currentSemester?.id?.takeIf { id -> examSemesters.any { it.id == id } }
        }
    var selectedSemId by rememberSaveable { mutableStateOf<String?>(defaultSemId) }
    var initializedSem by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(defaultSemId) {
        if (!initializedSem && defaultSemId != null) {
            selectedSemId = defaultSemId
            initializedSem = true
        }
    }
    val activeSemId = selectedSemId?.takeIf { id -> examSemesters.any { it.id == id } }

    val schedule =
        remember(snap, now, grades, manualDeferredKeys, dismissedAutoDeferredKeys, activeSemId, fallbackBadge) {
            ExamSchedule.build(
                snap = snap,
                now = now,
                grades = grades,
                manualDeferredKeys = manualDeferredKeys,
                dismissedAutoDeferredKeys = dismissedAutoDeferredKeys,
                semesterId = activeSemId,
                fallbackBadge = fallbackBadge,
            )
        }
    val pendingGradeExamKeys =
        remember(snap, now, grades, manualDeferredKeys, dismissedAutoDeferredKeys, loggedIn, autoGradeCheck) {
            if (!loggedIn || !autoGradeCheck) {
                emptySet()
            } else {
                JxfwGradeCheck
                    .pendingExamsForGradeCheck(
                        snap = snap,
                        now = now,
                        grades = grades,
                        manualDeferredKeys = manualDeferredKeys,
                        dismissedAutoDeferredKeys = dismissedAutoDeferredKeys,
                    ).mapTo(HashSet()) { it.key }
            }
        }

    var finishedExpanded by rememberSaveable { mutableStateOf(false) }
    var inspecting by remember { mutableStateOf<ExamEntry?>(null) }

    MintScreen(
        title = stringResource(R.string.exams_title),
        onBack = onBack,
        actions = {
            IconButton(onClick = onAddExam) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.exams_add_manual),
                )
            }
        },
        onRefresh = if (loggedIn) onSync else null,
        isRefreshing = busy,
        refreshContentDescription = stringResource(R.string.exams_sync),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "summary") {
                ExamsSummaryCard(
                    schedule = schedule,
                    now = now,
                    loggedIn = loggedIn,
                    busy = busy,
                    onSync = onSync,
                    onOpenJxfw = onOpenJxfw,
                )
            }

            val activeError =
                if (!syncError.isNullOrBlank() || syncErrorKind != null) {
                    syncErrorKind to syncError
                } else {
                    null
                }
            item(key = "error") {
                AnimatedErrorBanner(
                    error = activeError,
                    label = "exams-sync-error",
                ) { (kind, raw) ->
                    JxfwErrorBanner(
                        kind = kind,
                        raw = raw,
                        source = "Exams",
                        modifier = Modifier.padding(top = 6.dp),
                        onRetry = onSync,
                        retryEnabled = !busy,
                        onOpenJxfw = onOpenJxfw,
                        onStartCaptcha = onStartCaptcha,
                        onPortalSelfCheck = onPortalSelfCheck,
                    )
                }
            }

            if (examSemesters.size >= 2) {
                item(key = "semesters") {
                    val semesterOptions =
                        listOf<Pair<String?, String>>(null to stringResource(R.string.exams_all_semesters)) +
                            examSemesters.map { it.id to it.name }
                    InlineTabStrip(
                        options = semesterOptions,
                        selected = activeSemId,
                        onSelect = { selectedSemId = it },
                        modifier = Modifier.padding(top = 4.dp),
                        contentPadding = PaddingValues(0.dp),
                    )
                }
            }

            if (schedule.isEmpty) {
                item(key = "empty") {
                    EmptyState(
                        title = stringResource(R.string.exams_empty_title),
                        hint = stringResource(R.string.exams_empty_hint),
                        icon = Icons.Rounded.Event,
                        actionLabel =
                            when {
                                busy -> null
                                loggedIn -> stringResource(R.string.exams_sync)
                                else -> stringResource(R.string.exams_bind_jxfw)
                            },
                        onAction =
                            when {
                                busy -> null
                                loggedIn -> onSync
                                else -> onOpenJxfw
                            },
                        secondaryLabel = stringResource(R.string.exams_add_manual),
                        onSecondary = onAddExam,
                        modifier = mintAnimateItem().padding(top = 20.dp, start = 8.dp, end = 8.dp),
                    )
                }
            } else {
                if (schedule.upcoming.isNotEmpty()) {
                    item(key = "upcoming-header") {
                        SectionLabel(
                            stringResource(R.string.exams_section_upcoming, schedule.upcoming.size),
                            modifier = mintAnimateItem().padding(top = 10.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(schedule.upcoming, key = { _, it -> it.key }) { idx, entry ->
                        ExamRow(
                            entry = entry,
                            now = now,
                            shape = expressiveItemShape(idx, schedule.upcoming.size),
                            modifier = mintAnimateItem(),
                            onClick = { inspecting = entry },
                        )
                    }
                }

                if (schedule.deferred.isNotEmpty()) {
                    item(key = "deferred-header") {
                        SectionLabel(
                            stringResource(R.string.exams_section_deferred, schedule.deferred.size),
                            modifier = mintAnimateItem().padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    itemsIndexed(schedule.deferred, key = { _, it -> it.key }) { idx, entry ->
                        ExamRow(
                            entry = entry,
                            now = now,
                            shape = expressiveItemShape(idx, schedule.deferred.size),
                            modifier = mintAnimateItem(),
                            onClick = { inspecting = entry },
                        )
                    }
                }

                if (schedule.finished.isNotEmpty()) {
                    item(key = "finished-header") {
                        FinishedSectionHeader(
                            count = schedule.finished.size,
                            expanded = finishedExpanded,
                            onToggle = { finishedExpanded = !finishedExpanded },
                            modifier = mintAnimateItem().padding(top = 12.dp, bottom = 2.dp),
                        )
                    }
                    if (finishedExpanded) {
                        itemsIndexed(schedule.finished, key = { _, it -> it.key }) { idx, entry ->
                            ExamRow(
                                entry = entry,
                                now = now,
                                shape = expressiveItemShape(idx, schedule.finished.size),
                                checkingGrade = entry.key in pendingGradeExamKeys,
                                modifier = mintAnimateItem(),
                                onClick = { inspecting = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    val currentInspecting =
        inspecting?.let { target ->
            schedule.upcoming.firstOrNull { it.key == target.key }
                ?: schedule.deferred.firstOrNull { it.key == target.key }
                ?: schedule.finished.firstOrNull { it.key == target.key }
        }
    if (currentInspecting != null) {
        ExamDetailSheet(
            entry = currentInspecting,
            onDismiss = { inspecting = null },
            onToggleDeferred = {
                onToggleDeferred(currentInspecting)
                inspecting = null
            },
            onEdit = {
                inspecting = null
                onEditExam(currentInspecting)
            },
            onDelete = {
                inspecting = null
                onDeleteExam(currentInspecting)
            },
            onOpenReminders = {
                inspecting = null
                onOpenReminders()
            },
        )
    }
}

@Composable
private fun ExamsSummaryCard(
    schedule: ExamScheduleState,
    now: LocalDateTime,
    loggedIn: Boolean,
    busy: Boolean,
    onSync: () -> Unit,
    onOpenJxfw: () -> Unit,
) {
    val next = schedule.nextExam
    val labelText =
        when {
            next?.status == ExamStatus.IN_PROGRESS -> stringResource(R.string.exams_summary_in_progress)
            next != null -> stringResource(R.string.exams_summary_next)
            else -> stringResource(R.string.exams_title)
        }
    val heroText =
        when {
            next?.status == ExamStatus.IN_PROGRESS -> {
                stringResource(R.string.exams_status_in_progress)
            }

            next != null -> {
                val days = ExamSchedule.daysUntil(now, next.start)
                when {
                    days <= 0L -> stringResource(R.string.exams_countdown_today)
                    days == 1L -> stringResource(R.string.exams_countdown_tomorrow)
                    else -> stringResource(R.string.exams_countdown_days, days.toInt())
                }
            }

            schedule.deferred.isNotEmpty() -> {
                stringResource(R.string.exams_summary_deferred_only, schedule.deferred.size)
            }

            schedule.finished.isNotEmpty() -> {
                stringResource(R.string.exams_summary_all_done)
            }

            else -> {
                stringResource(R.string.grades_dash)
            }
        }
    val statsLine =
        buildList {
            add(stringResource(R.string.exams_stat_upcoming, schedule.upcoming.size))
            add(stringResource(R.string.exams_stat_finished, schedule.finished.size))
            if (schedule.deferred.isNotEmpty()) {
                add(stringResource(R.string.exams_stat_deferred, schedule.deferred.size))
            }
        }.joinToString(" · ")

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    ExpressiveHeroCard(containerColor = heroBg) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    labelText,
                    style = MaterialTheme.typography.labelLarge,
                    color = heroSubFg,
                )
                MintContentSwap(
                    targetState = heroText,
                    label = "exams-hero-count",
                ) { display ->
                    Text(
                        display,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = heroFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FilledTonalButton(
                enabled = !busy,
                onClick = if (loggedIn) onSync else onOpenJxfw,
                modifier = Modifier.heightIn(min = 48.dp),
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurface,
                    ),
            ) {
                MintContentSwap(
                    targetState = busy,
                    contentAlignment = Alignment.Center,
                    label = "exams-sync-action",
                ) { isBusy ->
                    if (isBusy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MintProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.exams_syncing), maxLines = 1)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (loggedIn) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                            }
                            Text(
                                stringResource(if (loggedIn) R.string.exams_sync else R.string.exams_bind_jxfw),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            statsLine,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = heroSubFg,
        )
    }
}

@Composable
private fun FinishedSectionHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val onSurfaceVariant = scheme.onSurfaceVariant
    val smallShape = MaterialTheme.shapes.small
    val stateDesc = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val chevronRotationState =
        animateFloatAsState(
            targetValue = if (expanded) 0f else -90f,
            animationSpec = MintTheme.spec(),
            label = "exams-finished-chevron",
        )

    Row(
        modifier
            .fillMaxWidth()
            .clip(smallShape)
            .semantics { stateDescription = stateDesc }
            .mintClickable(role = Role.Button, pressedScale = 0.98f, onClick = onToggle)
            .heightIn(min = 48.dp)
            .padding(start = 2.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier =
                Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevronRotationState.value },
            tint = onSurfaceVariant,
        )
        Text(
            stringResource(R.string.exams_section_finished),
            Modifier.weight(1f).padding(start = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            color = onSurfaceVariant,
        )
        Text(
            count.toString(),
            Modifier
                .clip(smallShape)
                .background(onSurfaceVariant.copy(alpha = 0.1f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = onSurfaceVariant,
        )
    }
}

@Composable
private fun ExamRow(
    entry: ExamEntry,
    now: LocalDateTime,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: () -> Unit,
    checkingGrade: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val defaultBadge = stringResource(R.string.kind_exam)
    val seatSuffix = stringResource(R.string.widget_exam_seat_suffix)
    val dimmed = entry.isDeferred || entry.isFinished
    val timeText =
        remember(entry, ctx) {
            val d = entry.start.toLocalDate()
            val wd = ctx.weekdayShort(d.dayOfWeek.value)
            "${ctx.monthDay(d)} $wd ${entry.start.hm()}-${entry.end.hm()}"
        }
    val locationText =
        remember(entry, seatSuffix) {
            JxfwSync.formatExamLocation(entry.room, entry.note, seatSuffix).orEmpty()
        }
    val days = remember(entry, now) { ExamSchedule.daysUntil(now, entry.start) }
    val rightPrimary =
        when (entry.status) {
            ExamStatus.IN_PROGRESS -> {
                stringResource(R.string.exams_status_in_progress)
            }

            ExamStatus.DEFERRED -> {
                stringResource(R.string.exams_status_deferred)
            }

            ExamStatus.FINISHED -> {
                stringResource(R.string.exams_status_finished)
            }

            ExamStatus.UPCOMING -> {
                when {
                    days <= 0L -> stringResource(R.string.exams_countdown_today)
                    days == 1L -> stringResource(R.string.exams_countdown_tomorrow)
                    else -> stringResource(R.string.exams_countdown_days_later, days.toInt())
                }
            }
        }
    val rightColor =
        when (entry.status) {
            ExamStatus.IN_PROGRESS -> MintTheme.colors.removed
            ExamStatus.UPCOMING -> if (days <= 0L) MintTheme.colors.removed else MaterialTheme.colorScheme.primary
            ExamStatus.DEFERRED, ExamStatus.FINISHED -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val showBadge = entry.badge.isNotBlank() && entry.badge != defaultBadge
    val examWeek = entry.week
    val rightSecondary =
        when {
            entry.isDeferred && entry.deferredByGrade -> stringResource(R.string.exams_deferred_by_grade_tag)
            examWeek != null -> stringResource(R.string.exams_week_label, examWeek)
            else -> null
        }

    val containerColor by
        animateColorAsState(
            targetValue = if (dimmed) MaterialTheme.colorScheme.surfaceContainerLow else MintTheme.card,
            animationSpec = MintTheme.effects(),
            label = "exam-row-container-color",
        )
    val rowAlpha =
        animateFloatAsState(
            targetValue = if (dimmed) 0.58f else 1f,
            animationSpec = MintTheme.effects(),
            label = "exam-row-alpha",
        )

    Surface(
        shape = shape,
        color = containerColor,
        modifier =
            modifier
                .fillMaxWidth()
                .mintClickable(pressedScale = 0.98f, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .graphicsLayer { alpha = rowAlpha.value },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (showBadge) {
                        Tag(
                            text = entry.badge,
                            fg = MaterialTheme.colorScheme.primary,
                            bg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        )
                    }
                }
                Text(
                    timeText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (locationText.isNotBlank()) {
                    Text(
                        locationText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (checkingGrade) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = stringResource(R.string.exams_grade_checking_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        rightPrimary,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = rightColor,
                        maxLines = 1,
                    )
                }
                if (rightSecondary != null) {
                    Text(
                        rightSecondary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExamDetailSheet(
    entry: ExamEntry,
    onDismiss: () -> Unit,
    onToggleDeferred: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)? = null,
    onOpenReminders: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val seatSuffix = stringResource(R.string.widget_exam_seat_suffix)
    val d = entry.start.toLocalDate()
    val timeText = "${ctx.monthDay(d)} ${ctx.weekdayShort(d.dayOfWeek.value)} ${entry.start.hm()}-${entry.end.hm()}"
    val locationText = JxfwSync.formatExamLocation(entry.room, entry.note, seatSuffix).orEmpty()

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (entry.isDeferred) {
                    Tag(
                        text = stringResource(R.string.exams_status_deferred),
                        fg = MaterialTheme.colorScheme.onSurfaceVariant,
                        bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
            ExpressiveGroup {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            timeText,
                            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (locationText.isNotBlank()) {
                            Text(
                                locationText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (entry.note.isNotBlank() && entry.note != locationText) {
                    item {
                        Text(
                            entry.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                if (entry.deferredByGrade) {
                    item {
                        Text(
                            stringResource(R.string.exams_deferred_by_grade_tag),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onToggleDeferred,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(
                        stringResource(
                            if (entry.isDeferred) {
                                R.string.exams_action_unmark_deferred
                            } else {
                                R.string.exams_action_mark_deferred
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onEdit != null) {
                    FilledTonalButton(
                        onClick = onEdit,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.exams_action_edit), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (onDelete != null || onOpenReminders != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(R.string.delete),
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                            )
                        }
                    }
                    if (onOpenReminders != null) {
                        FilledTonalButton(
                            onClick = onOpenReminders,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.exams_action_reminders), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExamEventEditSheet(
    event: Event?,
    onDismiss: () -> Unit,
    onSave: (Event) -> Unit,
    onDelete: (() -> Unit)? = null,
    defaultDate: LocalDate = LocalDate.now(),
) {
    val ctx = LocalContext.current
    val isCreate = event == null
    val initialTitle = remember(event?.id) { event?.title.orEmpty() }
    val initialDate = remember(event?.id) { event?.start?.toLocalDate() ?: defaultDate }
    val initialStartTime = remember(event?.id) { event?.start?.toLocalTime() ?: LocalTime.of(9, 0) }
    val initialEndTime = remember(event?.id) { event?.end?.toLocalTime() ?: LocalTime.of(11, 0) }
    val initialLocation = remember(event?.id) { event?.location.orEmpty() }
    val initialNote = remember(event?.id) { event?.note.orEmpty() }
    var title by remember(event?.id) { mutableStateOf(initialTitle) }
    var date by remember(event?.id) { mutableStateOf(initialDate) }
    var startTime by remember(event?.id) { mutableStateOf(initialStartTime) }
    var endTime by remember(event?.id) { mutableStateOf(initialEndTime) }
    var location by remember(event?.id) { mutableStateOf(initialLocation) }
    var note by remember(event?.id) { mutableStateOf(initialNote) }
    var pickDate by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember(event?.id) { mutableStateOf(false) }

    val isDirty =
        isExamEventDraftDirty(
            title = title,
            date = date,
            startTime = startTime,
            endTime = endTime,
            location = location,
            note = note,
            initialTitle = initialTitle,
            initialDate = initialDate,
            initialStartTime = initialStartTime,
            initialEndTime = initialEndTime,
            initialLocation = initialLocation,
            initialNote = initialNote,
        )

    fun requestDismiss() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    val trimmedTitle = title.trim()
    val timeInvalid = !endTime.isAfter(startTime)
    val canSave = trimmedTitle.isNotEmpty() && !timeInvalid

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (isCreate) R.string.exams_add_event_title else R.string.exams_edit_event_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            FieldText(
                label = stringResource(R.string.exams_edit_field_title),
                value = title,
                onChange = { title = it },
                isError = trimmedTitle.isEmpty(),
            )
            ExpressiveGroup {
                item {
                    ValueRow(
                        label = stringResource(R.string.exams_edit_field_date),
                        value = "${ctx.fullDate(date)} ${ctx.weekdayShort(date.dayOfWeek.value)}",
                        onClick = { pickDate = true },
                    )
                }
                item {
                    ValueRow(
                        label = stringResource(R.string.exams_edit_field_start),
                        value = startTime.hm(),
                        onClick = { pickStart = true },
                    )
                }
                item {
                    ValueRow(
                        label = stringResource(R.string.exams_edit_field_end),
                        value = endTime.hm(),
                        onClick = { pickEnd = true },
                        valueColor = if (timeInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (timeInvalid) {
                Text(
                    stringResource(R.string.exams_edit_time_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            FieldText(
                label = stringResource(R.string.exams_edit_field_location),
                value = location,
                onChange = { location = it },
            )
            FieldText(
                label = stringResource(R.string.exams_edit_field_note),
                value = note,
                onChange = { note = it },
                singleLine = false,
                minLines = 2,
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isCreate && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            stringResource(R.string.delete),
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                        )
                    }
                }
                TextButton(
                    onClick = ::requestDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    enabled = canSave,
                    onClick = {
                        val savedEvent =
                            if (event != null) {
                                event.copy(
                                    title = trimmedTitle,
                                    start = LocalDateTime.of(date, startTime),
                                    end = LocalDateTime.of(date, endTime),
                                    location = location.trim(),
                                    note = note.trim(),
                                )
                            } else {
                                Event(
                                    id = Ids.next(),
                                    title = trimmedTitle,
                                    start = LocalDateTime.of(date, startTime),
                                    end = LocalDateTime.of(date, endTime),
                                    location = location.trim(),
                                    note = note.trim(),
                                    kind = EventKind.EXAM,
                                    source = Source.MANUAL,
                                )
                            }
                        onSave(savedEvent)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.save), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    if (pickDate) {
        DatePickerDlg(
            initial = date,
            onDismiss = { pickDate = false },
            onPick = { date = it },
        )
    }
    if (pickStart) {
        TimePickerDlg(
            initial = startTime,
            onDismiss = { pickStart = false },
            onPick = { picked ->
                startTime = picked
                if (!endTime.isAfter(picked)) {
                    val candidate2h = picked.plusHours(2)
                    val candidate30m = picked.plusMinutes(30)
                    endTime =
                        when {
                            candidate2h.isAfter(picked) -> candidate2h
                            candidate30m.isAfter(picked) -> candidate30m
                            else -> java.time.LocalTime.of(23, 59)
                        }
                }
            },
        )
    }
    if (pickEnd) {
        TimePickerDlg(
            initial = endTime,
            onDismiss = { pickEnd = false },
            onPick = { endTime = it },
        )
    }
    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
