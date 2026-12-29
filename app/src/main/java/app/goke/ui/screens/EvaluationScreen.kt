package app.goke.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.EvalBatchResult
import app.goke.core.jxfw.EvalForm
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.EvalLogic
import app.goke.core.jxfw.EvalPreset
import app.goke.core.jxfw.EvalSubmission
import app.goke.core.jxfw.JxfwParse
import app.goke.jxfw.JxfwEvalBatchFailure
import app.goke.jxfw.JxfwEvalBatchPhase
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwException
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.JxfwErrorBanner
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.isEvaluationDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.School
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** 「教评」：教师评价列表、一键提交与单门逐项微调。 */
@Composable
fun EvaluationScreen(
    onBack: () -> Unit,
    /** 从成绩页「去评教」带过来的课程名；命中唯一同名课程时直接打开问卷。 */
    targetCourseName: String? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val evalState by app.jxfw.evalState.collectAsStateWithLifecycle()

    var activeItem by remember { mutableStateOf<EvalItem?>(null) }
    var activeForm by remember { mutableStateOf<EvalForm?>(null) }
    var formLoading by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var formErrorKind by remember { mutableStateOf<JxfwException.Kind?>(null) }
    var pendingResubmit by remember { mutableStateOf<Pair<EvalForm, EvalSubmission>?>(null) }
    var selectedPreset by rememberSaveable { mutableStateOf(EvalPreset.EXCELLENT) }
    var showBatchConfirm by remember { mutableStateOf(false) }
    var batchComment by rememberSaveable { mutableStateOf("") }

    val onRefresh: () -> Unit = {
        scope.launch {
            app.jxfw.loadEvaluations()
        }
    }

    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = jxfwState.username.orEmpty(),
            onRetry = onRefresh,
        )

    LaunchedEffect(jxfwState.loggedIn) {
        if (jxfwState.loggedIn && evalState.fetchedAt == null && !evalState.loading) {
            app.jxfw.loadEvaluations()
        }
    }

    val onOpenItem: (EvalItem) -> Unit = { item ->
        if (!evalState.batchRunning && evalState.submittingPdm == null) {
            val blockedReason = evalState.blockedReasons[item.pdm]
            if (!item.evaluated && !blockedReason.isNullOrBlank()) {
                activeItem = item
                activeForm = null
                formError = ErrorMessageMapper.mapJxfwMessage(ctx, JxfwException.Kind.REJECTED, blockedReason)
                formErrorKind = JxfwException.Kind.REJECTED
                formLoading = false
            } else {
                activeItem = item
                activeForm = null
                formError = null
                formErrorKind = null
                formLoading = true
                scope.launch {
                    app.jxfw
                        .loadEvaluationForm(item)
                        .onSuccess { form ->
                            activeForm = form
                            formLoading = false
                        }.onFailure { err ->
                            formErrorKind = (err as? JxfwException)?.kind
                            formError = ErrorMessageMapper.mapJxfwMessage(ctx, err)
                            formLoading = false
                        }
                }
            }
        }
    }

    // 从成绩页「去评教」跳进来：命中唯一同名课程就直接打开问卷，其余情况只提示并停在列表。
    var autoOpened by remember { mutableStateOf(false) }
    var autoLoadTried by remember { mutableStateOf(false) }
    LaunchedEffect(targetCourseName, evalState.items, evalState.loading) {
        val target = targetCourseName ?: return@LaunchedEffect
        if (autoOpened || evalState.loading) return@LaunchedEffect
        if (evalState.items.isEmpty()) {
            if (!autoLoadTried && jxfwState.loggedIn && evalState.lastError == null) {
                autoLoadTried = true
                app.jxfw.loadEvaluations()
            }
            return@LaunchedEffect
        }
        autoOpened = true
        val matches = evalState.items.filter { it.courseName == target }
        when {
            matches.size == 1 -> onOpenItem(matches.first())
            matches.isEmpty() -> actions.toast(resources.getString(R.string.eval_course_not_found_toast, target))
            else -> actions.toast(resources.getString(R.string.eval_course_ambiguous_toast, matches.size, target))
        }
    }

    OnJxfwAuthReturn(nav = nav) {
        if (!evalState.loading) {
            onRefresh()
        }
    }

    EvaluationContent(
        loggedIn = jxfwState.loggedIn,
        evalState = evalState,
        preset = selectedPreset,
        onPresetChange = { selectedPreset = it },
        onBack = onBack,
        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
        onRefresh = onRefresh,
        onRequestBatch = { showBatchConfirm = true },
        onOpenItem = onOpenItem,
        onStartCaptcha = captchaRecovery::start,
        onPortalSelfCheck = {
            app.portalChecker.requestAutoCheckOnNextOpen()
            nav.push(Route.Reliability)
        },
        onDismissBatchFailures = { app.jxfw.clearEvalBatchFailures() },
    )

    if (showBatchConfirm) {
        BatchConfirmDialog(
            pendingCount = evalState.pendingCount,
            preset = selectedPreset,
            comment = batchComment,
            onCommentChange = { batchComment = it },
            onDismiss = { showBatchConfirm = false },
            onConfirm = {
                showBatchConfirm = false
                scope.launch {
                    app.jxfw
                        .submitAllEvaluations(selectedPreset, batchComment)
                        .onSuccess { res ->
                            if (shouldTriggerBatchSuccessFeedback(res)) {
                                actions.feedback(FeedbackEvent.SUCCESS)
                            }
                            val msg =
                                if (res.failed == 0) {
                                    resources.getString(R.string.eval_batch_done_toast, res.submitted)
                                } else {
                                    resources.getString(R.string.eval_batch_partial_toast, res.submitted, res.failed)
                                }
                            actions.toast(msg)
                        }
                }
            },
        )
    }

    JxfwCaptchaRecoveryHost(captchaRecovery)

    val submitNow: (EvalForm, EvalSubmission) -> Unit = { form, submission ->
        scope.launch {
            app.jxfw
                .submitEvaluation(form, submission)
                .onSuccess {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(
                        resources.getString(
                            if (form.item.evaluated) R.string.eval_resubmit_done_toast else R.string.eval_single_done_toast,
                        ),
                    )
                    activeItem = null
                    activeForm = null
                    formError = null
                    formErrorKind = null
                }.onFailure { err ->
                    formErrorKind = (err as? JxfwException)?.kind
                    formError = ErrorMessageMapper.mapJxfwMessage(ctx, err)
                }
        }
    }

    activeItem?.let { item ->
        EvaluationDetailSheet(
            item = item,
            form = activeForm,
            loading = formLoading,
            error = formError,
            errorKind = formErrorKind,
            defaultPreset = selectedPreset,
            submitting = evalState.submittingPdm == item.pdm,
            onRetry = { onOpenItem(item) },
            onDismiss = {
                if (evalState.submittingPdm != item.pdm) {
                    activeItem = null
                    activeForm = null
                    formError = null
                    formErrorKind = null
                }
            },
            onSubmit = { form, submission ->
                if (form.item.evaluated) {
                    // 覆盖已有评价前先确认，避免误触把原评价冲掉
                    pendingResubmit = form to submission
                } else {
                    submitNow(form, submission)
                }
            },
        )
    }

    pendingResubmit?.let { (form, submission) ->
        ResubmitConfirmDialog(
            courseName = submission.item.courseName,
            onDismiss = { pendingResubmit = null },
            onConfirm = {
                pendingResubmit = null
                submitNow(form, submission)
            },
        )
    }
}

@Composable
internal fun EvaluationContent(
    loggedIn: Boolean,
    evalState: JxfwEvaluationState,
    preset: EvalPreset,
    onPresetChange: (EvalPreset) -> Unit,
    onBack: () -> Unit,
    onOpenJxfw: () -> Unit,
    onRefresh: () -> Unit,
    onRequestBatch: () -> Unit,
    onOpenItem: (EvalItem) -> Unit,
    onStartCaptcha: () -> Unit,
    onPortalSelfCheck: (() -> Unit)? = null,
    onDismissBatchFailures: () -> Unit = {},
) {
    val pendingItems = remember(evalState.items) { evalState.items.filter { !it.evaluated } }
    val doneItems = remember(evalState.items) { evalState.items.filter { it.evaluated } }
    val itemsByPdm = remember(evalState.items) { evalState.items.associateBy { it.pdm } }
    val screenBodyState =
        when {
            !loggedIn -> EvalScreenBodyState.NOT_LOGGED_IN
            evalState.loading && evalState.items.isEmpty() -> EvalScreenBodyState.LOADING
            else -> EvalScreenBodyState.CONTENT
        }

    MintScreen(
        title = stringResource(R.string.eval_title),
        onBack = onBack,
        onRefresh = if (loggedIn) onRefresh else null,
        isRefreshing = evalState.loading,
        refreshEnabled = !evalState.batchRunning,
        refreshContentDescription = stringResource(R.string.eval_refresh_cd),
    ) {
        MintContentSwap(
            targetState = screenBodyState,
            modifier = Modifier.fillMaxSize(),
            label = "eval-screen-body",
        ) { targetBody ->
            when (targetBody) {
                EvalScreenBodyState.NOT_LOGGED_IN -> {
                    EmptyState(
                        title = stringResource(R.string.eval_not_logged_in_title),
                        hint = null,
                        icon = Icons.Rounded.School,
                        actionLabel = stringResource(R.string.jxfw_card_bind_action),
                        onAction = onOpenJxfw,
                        modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
                    )
                }

                EvalScreenBodyState.LOADING -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text(
                                stringResource(R.string.eval_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                EvalScreenBodyState.CONTENT -> {
                    val hasError = evalState.lastError != null

                    LazyColumn(
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (evalState.items.isNotEmpty()) {
                            item(key = "summary") {
                                EvalSummaryCard(
                                    evalState = evalState,
                                    preset = preset,
                                    onPresetChange = onPresetChange,
                                    onRequestBatch = onRequestBatch,
                                )
                            }
                        }

                        if (evalState.batchFailures.isNotEmpty()) {
                            item(key = "batch-failures") {
                                Box(
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).padding(top = 8.dp),
                                ) {
                                    EvalBatchFailuresCard(
                                        failures = evalState.batchFailures,
                                        itemsByPdm = itemsByPdm,
                                        enabled = !evalState.batchRunning && evalState.submittingPdm == null,
                                        onOpenItem = onOpenItem,
                                        onDismiss = onDismissBatchFailures,
                                    )
                                }
                            }
                        }

                        if (hasError) {
                            item(key = "error") {
                                Box(
                                    Modifier
                                        .animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ).padding(top = 8.dp),
                                ) {
                                    EvalErrorBanner(
                                        evalState = evalState,
                                        showTitle = evalState.items.isEmpty(),
                                        onOpenJxfw = onOpenJxfw,
                                        onRefresh = onRefresh,
                                        onStartCaptcha = onStartCaptcha,
                                        onPortalSelfCheck = onPortalSelfCheck,
                                    )
                                }
                            }
                        }

                        if (evalState.items.isEmpty() && !evalState.loading && !hasError) {
                            item(key = "empty") {
                                EmptyState(
                                    title = stringResource(R.string.eval_empty_title),
                                    hint = null,
                                    icon = Icons.Rounded.CheckCircle,
                                    actionLabel = stringResource(R.string.eval_refresh_cd),
                                    onAction = onRefresh,
                                    modifier = Modifier.padding(top = 40.dp, start = 24.dp, end = 24.dp),
                                )
                            }
                        }

                        if (pendingItems.isNotEmpty() && doneItems.isNotEmpty()) {
                            item(key = "pending-header") {
                                SectionLabel(
                                    stringResource(R.string.eval_section_pending),
                                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                )
                            }
                        } else if (pendingItems.isNotEmpty() || doneItems.isNotEmpty()) {
                            item(key = "list-spacer") {
                                Spacer(Modifier.height(8.dp))
                            }
                        }

                        itemsIndexed(pendingItems, key = { _, it -> it.pdm }) { idx, item ->
                            EvalItemRow(
                                item = item,
                                blockedReason = evalState.blockedReasons[item.pdm],
                                submitting = evalState.submittingPdm == item.pdm,
                                enabled = !evalState.batchRunning && evalState.submittingPdm == null,
                                shape = expressiveItemShape(idx, pendingItems.size),
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = MintTheme.effects(),
                                        placementSpec = MintTheme.spec(),
                                        fadeOutSpec = MintTheme.fastEffects(),
                                    ),
                                onClick = { onOpenItem(item) },
                            )
                        }

                        if (doneItems.isNotEmpty()) {
                            if (pendingItems.isNotEmpty()) {
                                item(key = "done-header") {
                                    SectionLabel(
                                        stringResource(R.string.eval_section_done),
                                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                    )
                                }
                            }
                            itemsIndexed(doneItems, key = { _, it -> it.pdm }) { idx, item ->
                                EvalItemRow(
                                    item = item,
                                    submitting = false,
                                    enabled = !evalState.batchRunning && evalState.submittingPdm == null,
                                    shape = expressiveItemShape(idx, doneItems.size),
                                    modifier =
                                        Modifier.animateItem(
                                            fadeInSpec = MintTheme.effects(),
                                            placementSpec = MintTheme.spec(),
                                            fadeOutSpec = MintTheme.fastEffects(),
                                        ),
                                    onClick = { onOpenItem(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EvalSummaryCard(
    evalState: JxfwEvaluationState,
    preset: EvalPreset,
    onPresetChange: (EvalPreset) -> Unit,
    onRequestBatch: () -> Unit,
) {
    val pending = evalState.pendingCount
    val blocked = evalState.blockedCount
    val done = evalState.doneCount
    val total = evalState.items.size
    val headline =
        when {
            pending > 0 -> stringResource(R.string.eval_pending_count, pending)
            blocked > 0 -> stringResource(R.string.eval_blocked_count, blocked)
            else -> stringResource(R.string.eval_all_done)
        }
    val metaParts =
        buildList {
            add(stringResource(R.string.eval_progress_meta, done, total))
            if (evalState.term.isNotBlank()) {
                add(JxfwParse.termLabel(evalState.term))
            }
        }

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
                    headline,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = heroFg,
                )
                Text(
                    metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = heroSubFg,
                )
            }
            AnimatedVisibility(
                visible = pending > 0,
                enter = fadeIn(MintTheme.effects()) + expandHorizontally(MintTheme.spec()),
                exit = fadeOut(MintTheme.fastEffects()) + shrinkHorizontally(MintTheme.spec()),
            ) {
                Button(
                    onClick = onRequestBatch,
                    enabled = !evalState.batchRunning && !evalState.loading && evalState.submittingPdm == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    MintContentSwap(
                        targetState = evalState.batchRunning,
                        contentAlignment = Alignment.Center,
                        label = "eval-batch-btn",
                    ) { running ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (running) {
                                val progressRes =
                                    when (evalState.batchPhase) {
                                        JxfwEvalBatchPhase.PREFETCHING -> R.string.eval_batch_prefetch_progress

                                        JxfwEvalBatchPhase.SUBMITTING,
                                        JxfwEvalBatchPhase.IDLE,
                                        -> R.string.eval_batch_progress
                                    }
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    stringResource(progressRes, evalState.batchDone, evalState.batchTotal),
                                    maxLines = 1,
                                )
                            } else {
                                Text(stringResource(R.string.eval_batch_action), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = pending > 0,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                val presetOptions = EvalPreset.entries.map { it to presetLabel(it) }
                InlineTabStrip(
                    options = presetOptions,
                    selected = preset,
                    onSelect = { if (!evalState.batchRunning) onPresetChange(it) },
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
    }
}

@Composable
private fun EvalBatchFailuresCard(
    failures: List<JxfwEvalBatchFailure>,
    itemsByPdm: Map<String, EvalItem>,
    enabled: Boolean,
    onOpenItem: (EvalItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val totalCount = 1 + failures.size
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ExpressiveGroupItem(
            index = 0,
            count = totalCount,
            color = scheme.errorContainer,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.eval_batch_failures_title, failures.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onDismiss,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer),
                ) {
                    Text(stringResource(R.string.eval_batch_failures_dismiss))
                }
            }
        }
        failures.forEachIndexed { idx, batchFailure ->
            val targetItem = itemsByPdm[batchFailure.pdm]
            val canOpen = enabled && batchFailure.retryable && targetItem != null
            ExpressiveGroupItem(
                index = idx + 1,
                count = totalCount,
                color = scheme.surfaceContainerLow,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (canOpen) {
                                Modifier.mintClickable(pressedScale = 0.98f) { onOpenItem(targetItem) }
                            } else {
                                Modifier
                            },
                        ).heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            batchFailure.courseName,
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            ErrorMessageMapper.mapMessage(
                                batchFailure.message,
                                fallbackRes = R.string.error_banner_generic,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (batchFailure.retryable) scheme.error else scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (batchFailure.retryable && targetItem != null) {
                        Text(
                            stringResource(R.string.eval_batch_failure_open),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EvalErrorBanner(
    evalState: JxfwEvaluationState,
    showTitle: Boolean,
    onOpenJxfw: () -> Unit,
    onRefresh: () -> Unit,
    onStartCaptcha: () -> Unit,
    onPortalSelfCheck: (() -> Unit)? = null,
) {
    JxfwErrorBanner(
        kind = evalState.lastErrorKind,
        raw = evalState.lastError,
        source = "Evaluation",
        title = if (showTitle) stringResource(R.string.eval_error_title) else null,
        onRetry = onRefresh,
        retryEnabled = !evalState.loading,
        onOpenJxfw = onOpenJxfw,
        reloginLabel = stringResource(R.string.eval_relogin_jxfw),
        onStartCaptcha = onStartCaptcha,
        onPortalSelfCheck = onPortalSelfCheck,
    )
}

@Composable
private fun EvalItemRow(
    item: EvalItem,
    submitting: Boolean,
    enabled: Boolean,
    blockedReason: String? = null,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle =
        listOf(item.teacherName, item.linkName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    val isBlocked = !item.evaluated && !blockedReason.isNullOrBlank()

    MintCard(
        modifier = modifier,
        shape = shape,
        onClick = if (enabled) onClick else null,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.courseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isBlocked) {
                    Text(
                        blockedReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val rowStatus =
                when {
                    submitting -> EvalRowStatus.SUBMITTING
                    item.evaluated -> EvalRowStatus.DONE
                    isBlocked -> EvalRowStatus.BLOCKED
                    else -> EvalRowStatus.PENDING
                }
            MintContentSwap(
                targetState = rowStatus,
                contentAlignment = Alignment.CenterEnd,
                label = "eval-row-status",
            ) { status ->
                when (status) {
                    EvalRowStatus.SUBMITTING -> {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }

                    EvalRowStatus.DONE -> {
                        Tag(
                            text = stringResource(R.string.eval_status_done),
                            bg = MintTheme.colors.success.copy(alpha = 0.14f),
                            fg = MintTheme.colors.success,
                        )
                    }

                    EvalRowStatus.BLOCKED -> {
                        Tag(
                            text = stringResource(R.string.eval_status_not_open),
                            bg = MaterialTheme.colorScheme.surfaceContainerHighest,
                            fg = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    EvalRowStatus.PENDING -> {
                        Tag(
                            text = stringResource(R.string.eval_status_pending),
                            bg = MaterialTheme.colorScheme.primaryContainer,
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }
}

private enum class EvalRowStatus {
    SUBMITTING,
    DONE,
    BLOCKED,
    PENDING,
}

@Composable
private fun BatchConfirmDialog(
    pendingCount: Int,
    preset: EvalPreset,
    comment: String,
    onCommentChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.eval_batch_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.eval_batch_confirm_body, pendingCount, presetLabel(preset)))
                TonalField(
                    label = stringResource(R.string.eval_comment_label),
                    value = comment,
                    onChange = onCommentChange,
                    placeholder = stringResource(R.string.eval_comment_placeholder),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.eval_submit))
            }
        },
    )
}

@Composable
private fun ResubmitConfirmDialog(
    courseName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ConfirmDialog(
        title = stringResource(R.string.eval_resubmit_confirm_title),
        text = stringResource(R.string.eval_resubmit_confirm_body, courseName),
        confirm = stringResource(R.string.eval_resubmit),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun EvaluationDetailSheet(
    item: EvalItem,
    form: EvalForm?,
    loading: Boolean,
    error: String?,
    defaultPreset: EvalPreset,
    submitting: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (EvalForm, EvalSubmission) -> Unit,
    errorKind: JxfwException.Kind? = null,
) {
    val initialAnswers =
        remember(form) {
            form?.let { EvalLogic.buildPresetAnswers(it, defaultPreset) } ?: emptyMap()
        }
    var answers by remember(form) { mutableStateOf(initialAnswers) }
    val impressionState = remember(form) { SliderState(value = defaultPreset.impressionDefault.toFloat(), trackRange = 1f..100f) }
    var comment by remember(item.pdm) { mutableStateOf("") }
    var scoreReason by remember(item.pdm) { mutableStateOf("") }
    var showDiscardConfirm by remember(item.pdm) { mutableStateOf(false) }

    val isDirty =
        isEvaluationDraftDirty(
            hasForm = form != null,
            submitting = submitting,
            answers = answers,
            initialAnswers = initialAnswers,
            requireImpression = item.requireImpression,
            impressionScore = impressionState.value.roundToInt(),
            initialImpressionScore = defaultPreset.impressionDefault,
            comment = comment,
            scoreReason = scoreReason,
        )

    val currentScore =
        remember(form, answers) {
            form?.let { EvalLogic.computeScore(it, answers) } ?: 0.0
        }
    val needsReason =
        remember(item, currentScore) {
            EvalLogic.requiresScoreReason(item, currentScore)
        }
    val canSubmit =
        form != null &&
            !submitting &&
            EvalLogic.isComplete(form, answers) &&
            (!needsReason || scoreReason.isNotBlank())

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.courseName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(item.teacherName, item.linkName)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (form != null) {
                    Tag(
                        text = stringResource(R.string.eval_score_preview, formatEvalScore(currentScore)),
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            val detailBodyState =
                when {
                    loading -> EvalDetailBodyState.LOADING
                    form == null && errorKind == JxfwException.Kind.REJECTED -> EvalDetailBodyState.REJECTED
                    form == null -> EvalDetailBodyState.ERROR
                    else -> EvalDetailBodyState.FORM
                }
            MintContentSwap(
                targetState = detailBodyState,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                label = "eval-detail-body",
            ) { targetDetail ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (targetDetail) {
                        EvalDetailBodyState.LOADING -> {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    Text(
                                        stringResource(R.string.eval_form_loading),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        EvalDetailBodyState.REJECTED -> {
                            if (!error.isNullOrBlank()) {
                                Text(
                                    error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FilledTonalButton(
                                onClick = onDismiss,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.close))
                            }
                        }

                        EvalDetailBodyState.ERROR -> {
                            if (!error.isNullOrBlank()) {
                                Text(
                                    error,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            FilledTonalButton(
                                onClick = onRetry,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.xk_retry))
                            }
                        }

                        EvalDetailBodyState.FORM -> {
                            val activeForm = form ?: return@Column
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                EvalPreset.entries.forEach { p ->
                                    InlineTabItem(
                                        label = presetLabel(p),
                                        selected = null,
                                        onClick = {
                                            answers = EvalLogic.buildPresetAnswers(activeForm, p)
                                            impressionState.value = p.impressionDefault.toFloat()
                                        },
                                    )
                                }
                            }

                            if (!error.isNullOrBlank()) {
                                Text(
                                    error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (item.requireImpression) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            stringResource(R.string.eval_impression_label, impressionState.value.roundToInt()),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Slider(
                                            state = impressionState,
                                            onValueChange = { impressionState.value = it.roundToInt().toFloat() },
                                        )
                                    }
                                }

                                activeForm.questions.forEachIndexed { idx, q ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "${idx + 1}. ${q.title}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            q.options.forEach { opt ->
                                                InlineTabItem(
                                                    label = opt.label,
                                                    selected = answers[q.id] == opt.id,
                                                    onClick = { answers = answers + (q.id to opt.id) },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (item.hasComment) {
                                    TonalField(
                                        label = stringResource(R.string.eval_comment_label),
                                        value = comment,
                                        onChange = { comment = it },
                                        singleLine = false,
                                        minLines = 2,
                                        placeholder = stringResource(R.string.eval_comment_placeholder),
                                    )
                                }

                                if (needsReason) {
                                    TonalField(
                                        label = stringResource(R.string.eval_reason_label),
                                        value = scoreReason,
                                        onChange = { scoreReason = it },
                                        singleLine = false,
                                        minLines = 2,
                                        placeholder =
                                            stringResource(
                                                R.string.eval_reason_placeholder,
                                                item.minScoreForReason ?: 60,
                                            ),
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    onSubmit(
                                        activeForm,
                                        EvalSubmission(
                                            item = item,
                                            selectedOptionIds = answers,
                                            impressionScore = if (item.requireImpression) impressionState.value.roundToInt() else null,
                                            comment = comment,
                                            scoreReason = scoreReason,
                                        ),
                                    )
                                },
                                enabled = canSubmit,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                if (submitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(stringResource(R.string.eval_submitting))
                                } else {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(if (item.evaluated) R.string.eval_resubmit else R.string.eval_submit))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

private enum class EvalScreenBodyState {
    NOT_LOGGED_IN,
    LOADING,
    CONTENT,
}

private enum class EvalDetailBodyState {
    LOADING,
    REJECTED,
    ERROR,
    FORM,
}

@Composable
private fun presetLabel(preset: EvalPreset): String =
    when (preset) {
        EvalPreset.EXCELLENT -> stringResource(R.string.eval_preset_excellent)
        EvalPreset.GOOD -> stringResource(R.string.eval_preset_good)
        EvalPreset.AVERAGE -> stringResource(R.string.eval_preset_average)
    }

internal fun shouldTriggerBatchSuccessFeedback(result: EvalBatchResult): Boolean = result.submitted > 0 && result.failed == 0

private fun formatEvalScore(value: Double): String {
    val rounded = value.toLong()
    return if (value == rounded.toDouble()) {
        rounded.toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
