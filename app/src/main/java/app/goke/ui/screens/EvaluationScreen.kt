package app.goke.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.jxfw.EvalForm
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.EvalLogic
import app.goke.core.jxfw.EvalPreset
import app.goke.core.jxfw.EvalSubmission
import app.goke.core.jxfw.JxfwParse
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwException
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabItem
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintDialog
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SliderCaptchaSheet
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.expressiveItemShape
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
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val jxfwState by app.jxfw.state.collectAsState()
    val evalState by app.jxfw.evalState.collectAsState()

    var activeItem by remember { mutableStateOf<EvalItem?>(null) }
    var activeForm by remember { mutableStateOf<EvalForm?>(null) }
    var formLoading by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingResubmit by remember { mutableStateOf<Pair<EvalForm, EvalSubmission>?>(null) }
    var selectedPreset by rememberSaveable { mutableStateOf(EvalPreset.EXCELLENT) }
    var showBatchConfirm by remember { mutableStateOf(false) }
    var batchComment by rememberSaveable { mutableStateOf("") }

    var captchaVisible by remember { mutableStateOf(false) }
    var captchaChallenge by remember { mutableStateOf<JxfwSliderChallenge?>(null) }
    var captchaLoading by remember { mutableStateOf(false) }
    var captchaVerifying by remember { mutableStateOf(false) }
    var captchaError by remember { mutableStateOf<String?>(null) }

    val onRefresh: () -> Unit = {
        scope.launch {
            app.jxfw.loadEvaluations()
        }
    }

    val captchaFailedText = stringResource(R.string.jxfw_captcha_failed)

    /**
     * 拉取一张新的滑块挑战图；[keepError] 为真时保留上一次校验失败的提示。
     * 服务端判定无需验证码（挑战为 null）时直接重试加载教评。
     */
    val prepareCaptcha: (Boolean) -> Unit = { keepError ->
        scope.launch {
            captchaLoading = true
            app.jxfw
                .prepareLoginCaptcha(jxfwState.username.orEmpty())
                .onSuccess { challenge ->
                    captchaLoading = false
                    captchaChallenge = challenge
                    if (!keepError) captchaError = null
                    if (challenge == null) {
                        captchaVisible = false
                        captchaError = null
                        app.jxfw.loadEvaluations()
                    } else {
                        captchaVisible = true
                    }
                }.onFailure { err ->
                    captchaLoading = false
                    captchaError = err.message
                    captchaVisible = true
                }
        }
    }

    val onStartCaptcha: () -> Unit = {
        captchaChallenge = null
        captchaError = null
        captchaLoading = true
        captchaVisible = true
        prepareCaptcha(false)
    }

    val onCaptchaSubmit: (Int, Int, List<JxfwSliderTrack>) -> Unit = { canvasLength, moveLength, tracks ->
        scope.launch {
            captchaVerifying = true
            app.jxfw
                .verifyLoginCaptcha(canvasLength, moveLength, tracks)
                .onSuccess { passed ->
                    captchaVerifying = false
                    if (passed) {
                        captchaVisible = false
                        captchaChallenge = null
                        captchaError = null
                        app.jxfw.loadEvaluations()
                    } else {
                        // 一次挑战只能校验一次，换一张新图再试。
                        captchaError = captchaFailedText
                        prepareCaptcha(true)
                    }
                }.onFailure { err ->
                    captchaVerifying = false
                    captchaError = err.message
                    prepareCaptcha(true)
                }
        }
    }

    val onCaptchaDismiss: () -> Unit = {
        captchaVisible = false
        captchaChallenge = null
        captchaLoading = false
        captchaVerifying = false
        captchaError = null
    }

    LaunchedEffect(jxfwState.loggedIn) {
        if (jxfwState.loggedIn && evalState.fetchedAt == null && !evalState.loading) {
            app.jxfw.loadEvaluations()
        }
    }

    val onOpenItem: (EvalItem) -> Unit = { item ->
        if (!evalState.batchRunning && evalState.submittingPdm == null) {
            activeItem = item
            activeForm = null
            formError = null
            formLoading = true
            scope.launch {
                app.jxfw
                    .loadEvaluationForm(item)
                    .onSuccess { form ->
                        activeForm = form
                        formLoading = false
                    }.onFailure { err ->
                        formError = err.message
                        formLoading = false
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
            matches.isEmpty() -> actions.toast(ctx.getString(R.string.eval_course_not_found_toast, target))
            else -> actions.toast(ctx.getString(R.string.eval_course_ambiguous_toast, matches.size, target))
        }
    }

    EvaluationContent(
        loggedIn = jxfwState.loggedIn,
        evalState = evalState,
        preset = selectedPreset,
        onPresetChange = { selectedPreset = it },
        onBack = onBack,
        onOpenJxfw = { nav.push(Route.Jxfw) },
        onRefresh = onRefresh,
        onRequestBatch = { showBatchConfirm = true },
        onOpenItem = onOpenItem,
        onStartCaptcha = onStartCaptcha,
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
                            actions.feedback(FeedbackEvent.SUCCESS)
                            val msg =
                                if (res.failed == 0) {
                                    ctx.getString(R.string.eval_batch_done_toast, res.submitted)
                                } else {
                                    ctx.getString(R.string.eval_batch_partial_toast, res.submitted, res.failed)
                                }
                            actions.toast(msg)
                        }
                }
            },
        )
    }

    if (captchaVisible) {
        SliderCaptchaSheet(
            challenge = captchaChallenge,
            loading = captchaLoading,
            verifying = captchaVerifying,
            error = captchaError,
            onSubmit = onCaptchaSubmit,
            onRefresh = { prepareCaptcha(false) },
            onDismiss = onCaptchaDismiss,
        )
    }

    val submitNow: (EvalForm, EvalSubmission) -> Unit = { form, submission ->
        scope.launch {
            app.jxfw
                .submitEvaluation(form, submission)
                .onSuccess {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(
                        ctx.getString(
                            if (form.item.evaluated) R.string.eval_resubmit_done_toast else R.string.eval_single_done_toast,
                        ),
                    )
                    activeItem = null
                    activeForm = null
                    formError = null
                }.onFailure { err ->
                    formError = err.message
                }
        }
    }

    activeItem?.let { item ->
        EvaluationDetailSheet(
            item = item,
            form = activeForm,
            loading = formLoading,
            error = formError,
            defaultPreset = selectedPreset,
            submitting = evalState.submittingPdm == item.pdm,
            onRetry = { onOpenItem(item) },
            onDismiss = {
                if (evalState.submittingPdm != item.pdm) {
                    activeItem = null
                    activeForm = null
                    formError = null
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
) {
    val pendingItems = remember(evalState.items) { evalState.items.filter { !it.evaluated } }
    val doneItems = remember(evalState.items) { evalState.items.filter { it.evaluated } }

    MintScreen(
        title = stringResource(R.string.eval_title),
        onBack = onBack,
        actions = {
            if (loggedIn) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !evalState.loading && !evalState.batchRunning,
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.eval_refresh_cd),
                    )
                }
            }
        },
    ) {
        if (!loggedIn) {
            EmptyState(
                title = stringResource(R.string.eval_not_logged_in_title),
                hint = null,
                icon = Icons.Rounded.School,
                actionLabel = stringResource(R.string.jxfw_card_bind_action),
                onAction = onOpenJxfw,
                modifier = Modifier.padding(top = 48.dp, start = 24.dp, end = 24.dp),
            )
            return@MintScreen
        }

        if (evalState.loading && evalState.items.isEmpty()) {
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
            return@MintScreen
        }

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

            if (hasError) {
                item(key = "error") {
                    Box(Modifier.padding(top = 8.dp)) {
                        EvalErrorBanner(
                            evalState = evalState,
                            showTitle = evalState.items.isEmpty(),
                            onOpenJxfw = onOpenJxfw,
                            onRefresh = onRefresh,
                            onStartCaptcha = onStartCaptcha,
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
                    submitting = evalState.submittingPdm == item.pdm,
                    enabled = !evalState.batchRunning && evalState.submittingPdm == null,
                    shape = expressiveItemShape(idx, pendingItems.size),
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
                        onClick = { onOpenItem(item) },
                    )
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
    val done = evalState.doneCount
    val total = evalState.items.size
    val headline =
        if (pending > 0) {
            stringResource(R.string.eval_pending_count, pending)
        } else {
            stringResource(R.string.eval_all_done)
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
            if (pending > 0) {
                Button(
                    onClick = onRequestBatch,
                    enabled = !evalState.batchRunning && !evalState.loading && evalState.submittingPdm == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    if (evalState.batchRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            stringResource(R.string.eval_batch_progress, evalState.batchDone, evalState.batchTotal),
                            maxLines = 1,
                        )
                    } else {
                        Text(stringResource(R.string.eval_batch_action), maxLines = 1)
                    }
                }
            }
        }

        if (pending > 0) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                EvalPreset.entries.forEach { p ->
                    InlineTabItem(
                        label = presetLabel(p),
                        selected = preset == p,
                        onClick = { if (!evalState.batchRunning) onPresetChange(p) },
                    )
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
) {
    MintCard(color = MintTheme.colors.conflictBg) {
        if (showTitle) {
            Text(
                stringResource(R.string.eval_error_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
        }
        JxfwErrorGuidance(
            kind = evalState.lastErrorKind,
            raw = evalState.lastError,
            onRetry = onRefresh,
        )
        if (evalState.lastErrorKind == JxfwException.Kind.CREDENTIALS || evalState.lastErrorKind == JxfwException.Kind.CAPTCHA) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.Start),
            ) {
                if (evalState.lastErrorKind == JxfwException.Kind.CREDENTIALS) {
                    TextButton(
                        onClick = onOpenJxfw,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.eval_relogin_jxfw))
                    }
                }
                if (evalState.lastErrorKind == JxfwException.Kind.CAPTCHA) {
                    TextButton(
                        onClick = onStartCaptcha,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.jxfw_captcha_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun EvalItemRow(
    item: EvalItem,
    submitting: Boolean,
    enabled: Boolean,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: () -> Unit,
) {
    val subtitle =
        listOf(item.teacherName, item.linkName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

    MintCard(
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
            }
            when {
                submitting -> {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }

                item.evaluated -> {
                    Tag(
                        text = stringResource(R.string.eval_status_done),
                        bg = MintTheme.colors.success.copy(alpha = 0.14f),
                        fg = MintTheme.colors.success,
                    )
                }

                else -> {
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

@Composable
private fun BatchConfirmDialog(
    pendingCount: Int,
    preset: EvalPreset,
    comment: String,
    onCommentChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    MintDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    stringResource(R.string.eval_batch_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(R.string.eval_batch_confirm_body, pendingCount, presetLabel(preset)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TonalField(
                    label = stringResource(R.string.eval_comment_label),
                    value = comment,
                    onChange = onCommentChange,
                    placeholder = stringResource(R.string.eval_comment_placeholder),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.eval_submit))
                    }
                }
            }
        }
    }
}

@Composable
private fun ResubmitConfirmDialog(
    courseName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    MintDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    stringResource(R.string.eval_resubmit_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(R.string.eval_resubmit_confirm_body, courseName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.eval_resubmit))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EvaluationDetailSheet(
    item: EvalItem,
    form: EvalForm?,
    loading: Boolean,
    error: String?,
    defaultPreset: EvalPreset,
    submitting: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (EvalForm, EvalSubmission) -> Unit,
) {
    var answers by remember(form) {
        mutableStateOf(form?.let { EvalLogic.buildPresetAnswers(it, defaultPreset) } ?: emptyMap())
    }
    var impressionScore by remember(form) { mutableIntStateOf(defaultPreset.impressionDefault) }
    var comment by remember(item.pdm) { mutableStateOf("") }
    var scoreReason by remember(item.pdm) { mutableStateOf("") }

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

    MintBottomSheet(onDismissRequest = onDismiss) {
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

            when {
                loading -> {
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

                form == null -> {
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

                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        EvalPreset.entries.forEach { p ->
                            InlineTabItem(
                                label = presetLabel(p),
                                selected = null,
                                onClick = {
                                    answers = EvalLogic.buildPresetAnswers(form, p)
                                    impressionScore = p.impressionDefault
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
                                    stringResource(R.string.eval_impression_label, impressionScore),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Slider(
                                    value = impressionScore.toFloat(),
                                    onValueChange = { impressionScore = it.roundToInt().coerceIn(1, 100) },
                                    valueRange = 1f..100f,
                                )
                            }
                        }

                        form.questions.forEachIndexed { idx, q ->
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
                                form,
                                EvalSubmission(
                                    item = item,
                                    selectedOptionIds = answers,
                                    impressionScore = if (item.requireImpression) impressionScore else null,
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

@Composable
private fun presetLabel(preset: EvalPreset): String =
    when (preset) {
        EvalPreset.EXCELLENT -> stringResource(R.string.eval_preset_excellent)
        EvalPreset.GOOD -> stringResource(R.string.eval_preset_good)
        EvalPreset.AVERAGE -> stringResource(R.string.eval_preset_average)
    }

private fun formatEvalScore(value: Double): String {
    val rounded = value.toLong()
    return if (value == rounded.toDouble()) {
        rounded.toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
