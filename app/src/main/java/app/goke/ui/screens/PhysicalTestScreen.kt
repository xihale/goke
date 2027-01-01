package app.goke.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.TzcsCalcInput
import app.goke.core.jxfw.TzcsCalcItemResult
import app.goke.core.jxfw.TzcsCalculator
import app.goke.core.jxfw.TzcsGender
import app.goke.core.jxfw.TzcsGradeLevel
import app.goke.core.jxfw.TzcsGraduationEstimate
import app.goke.core.jxfw.TzcsGraduationEstimator
import app.goke.core.jxfw.TzcsGraduationStatus
import app.goke.core.jxfw.TzcsItem
import app.goke.core.jxfw.TzcsMetric
import app.goke.core.jxfw.TzcsParse
import app.goke.core.jxfw.TzcsRating
import app.goke.core.jxfw.TzcsSummary
import app.goke.core.jxfw.TzcsYearReport
import app.goke.jxfw.TzcsException
import app.goke.jxfw.TzcsState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.InlineTabStrip
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.Tag
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.FitnessCenter
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private enum class TzcsPanel {
    CALCULATOR,
    LOGIN,
    SCORES,
}

/** 「体测成绩」：直连广工体质测试平台（`tzcs.gdut.edu.cn`），本地只读缓存各学年明细与总分。 */
@Composable
fun PhysicalTestScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    val tzcsState by app.tzcs.state.collectAsStateWithLifecycle()
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            app.tzcs.hydrate()
            app.jxfw.hydrate()
        }
    }

    var showVerifyDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(TzcsScreenMode.SCORES) }

    val onRefresh: () -> Unit = {
        scope.launch {
            app.tzcs
                .refreshIfSessionActive()
                .onSuccess { list ->
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(resources.getString(R.string.tzcs_refreshed_toast, list.size))
                }.onFailure { err ->
                    if ((err as? TzcsException)?.kind == TzcsException.Kind.SESSION) {
                        showVerifyDialog = true
                    }
                }
        }
    }

    val reports = tzcsState.reports
    val defaultYear = tzcsState.latestSummaryReport?.year
    var selectedYear by rememberSaveable(defaultYear) { mutableStateOf(defaultYear) }
    val showAllYears = reports.size > 1 && selectedYear == ALL_YEARS_FILTER
    val activeReport =
        remember(reports, selectedYear, showAllYears) {
            if (showAllYears) {
                null
            } else {
                reports.firstOrNull { it.year == selectedYear } ?: tzcsState.latestSummaryReport
            }
        }
    val prefillReport = activeReport ?: tzcsState.latestSummaryReport

    MintScreen(
        title = stringResource(R.string.tzcs_title),
        onBack = onBack,
        onRefresh = if (mode == TzcsScreenMode.SCORES && tzcsState.loggedIn && app.tzcs.isSupported) onRefresh else null,
        isRefreshing = tzcsState.busy,
        refreshContentDescription = stringResource(R.string.tzcs_refresh),
    ) {
        Column(Modifier.fillMaxSize()) {
            SegmentedPill(
                options =
                    listOf(
                        TzcsScreenMode.SCORES to stringResource(R.string.tzcs_tab_scores),
                        TzcsScreenMode.CALCULATOR to stringResource(R.string.tzcs_tab_calculator),
                    ),
                selected = mode,
                onSelect = { mode = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            val activePanel =
                when {
                    mode == TzcsScreenMode.CALCULATOR -> TzcsPanel.CALCULATOR
                    !tzcsState.loggedIn -> TzcsPanel.LOGIN
                    else -> TzcsPanel.SCORES
                }

            MintContentSwap(
                targetState = activePanel,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "tzcs-panel",
            ) { panel ->
                when (panel) {
                    TzcsPanel.CALCULATOR -> {
                        TzcsCalculatorPanel(
                            activeReport = if (tzcsState.loggedIn) prefillReport else null,
                            allReports = if (tzcsState.loggedIn) reports else emptyList(),
                            studentNo = tzcsState.username,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    TzcsPanel.LOGIN -> {
                        Column(Modifier.fillMaxSize()) {
                            if (!app.tzcs.isSupported) {
                                MintCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        stringResource(R.string.adapter_unavailable_banner),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TzcsLoginPanel(
                                state = tzcsState,
                                defaultStudentId = jxfwState.username.orEmpty(),
                            )
                        }
                    }

                    TzcsPanel.SCORES -> {
                        val historySummary =
                            remember(reports) {
                                TzcsParse.summarizeReports(reports)
                            }
                        val graduationEstimate =
                            remember(reports, tzcsState.username) {
                                TzcsGraduationEstimator.estimate(
                                    TzcsGraduationEstimator.scoresFromReports(reports, tzcsState.username),
                                )
                            }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "summary") {
                                TzcsSummaryCard(
                                    report = activeReport,
                                    historySummary = if (showAllYears) historySummary else null,
                                    state = tzcsState,
                                    onRefresh = onRefresh,
                                    modifier = mintAnimateItem(),
                                )
                            }

                            if (graduationEstimate.recordedCount > 0) {
                                item(key = "graduation-summary") {
                                    TzcsGraduationBanner(
                                        estimate = graduationEstimate,
                                        onOpenCalculator = { mode = TzcsScreenMode.CALCULATOR },
                                        modifier = mintAnimateItem(),
                                    )
                                }
                            }

                            if (tzcsState.lastError != null) {
                                item(key = "error") {
                                    TzcsErrorBanner(
                                        message = tzcsState.lastError!!,
                                        isNetworkError = tzcsState.lastErrorKind == TzcsException.Kind.NETWORK,
                                        allowCopy =
                                            tzcsState.lastErrorKind == TzcsException.Kind.PROTOCOL ||
                                                tzcsState.lastErrorKind == TzcsException.Kind.OTHER,
                                        errorKind = tzcsState.lastErrorKind,
                                        onRetry = onRefresh,
                                        retryEnabled = !tzcsState.busy,
                                        modifier = mintAnimateItem(),
                                    )
                                }
                            }

                            if (reports.size > 1) {
                                item(key = "years") {
                                    val yearOptions =
                                        listOf(ALL_YEARS_FILTER to stringResource(R.string.tzcs_all_years)) +
                                            reports.map { it.year to stringResource(R.string.tzcs_year_chip, it.year) }
                                    InlineTabStrip(
                                        options = yearOptions,
                                        selected = if (showAllYears) ALL_YEARS_FILTER else (activeReport?.year ?: ALL_YEARS_FILTER),
                                        onSelect = { selectedYear = it },
                                        modifier = mintAnimateItem().padding(top = 2.dp),
                                        contentPadding = PaddingValues(0.dp),
                                    )
                                }
                            }

                            if (showAllYears) {
                                item(key = "history-header") {
                                    SectionLabel(
                                        stringResource(R.string.tzcs_history_section, reports.size),
                                        modifier = mintAnimateItem().padding(top = 2.dp),
                                    )
                                }
                                item(key = "history-group") {
                                    Column(
                                        modifier = mintAnimateItem(),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        reports.forEachIndexed { index, report ->
                                            ExpressiveGroupItem(index = index, count = reports.size) {
                                                TzcsYearHistoryRow(
                                                    report = report,
                                                    onClick = { selectedYear = report.year },
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                val items = activeReport?.items.orEmpty()
                                if (items.isEmpty()) {
                                    item(key = "empty") {
                                        EmptyState(
                                            title = stringResource(R.string.tzcs_empty_title),
                                            icon = Icons.Rounded.FitnessCenter,
                                            actionLabel = if (tzcsState.busy) null else stringResource(R.string.tzcs_refresh),
                                            onAction = if (tzcsState.busy) null else onRefresh,
                                            modifier = mintAnimateItem().padding(top = 20.dp, start = 8.dp, end = 8.dp),
                                        )
                                    }
                                } else {
                                    item(key = "list-header") {
                                        SectionLabel(
                                            stringResource(R.string.tzcs_items_section, items.size),
                                            modifier = mintAnimateItem().padding(top = 2.dp),
                                        )
                                    }
                                    item(key = "items-group") {
                                        Column(
                                            modifier = mintAnimateItem(),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            items.forEachIndexed { index, item ->
                                                ExpressiveGroupItem(index = index, count = items.size) {
                                                    TzcsItemRow(item)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "account-footer") {
                                Row(
                                    modifier = mintAnimateItem().fillMaxWidth().padding(top = 6.dp, start = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        stringResource(R.string.tzcs_bound_id, tzcsState.username.orEmpty()),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(
                                        onClick = { showLogoutDialog = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.tzcs_logout), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVerifyDialog && tzcsState.username != null) {
        TzcsVerifyRefreshDialog(
            username = tzcsState.username.orEmpty(),
            initialPassword = remember(showVerifyDialog) { app.tzcs.savedPassword().orEmpty() },
            onDismiss = { showVerifyDialog = false },
            onRefreshed = { count ->
                showVerifyDialog = false
                actions.feedback(FeedbackEvent.SUCCESS)
                actions.toast(resources.getString(R.string.tzcs_refreshed_toast, count))
            },
        )
    }

    if (showLogoutDialog) {
        ConfirmDialog(
            title = stringResource(R.string.tzcs_logout),
            text = stringResource(R.string.tzcs_logout_message),
            confirm = stringResource(R.string.tzcs_logout),
            onConfirm = { scope.launch { app.tzcs.logout() } },
            onDismiss = { showLogoutDialog = false },
            danger = true,
        )
    }
}

@Composable
private fun TzcsLoginPanel(
    state: TzcsState,
    defaultStudentId: String,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()

    var user by rememberSaveable { mutableStateOf(defaultStudentId) }
    var password by remember { mutableStateOf("") }
    var vercode by remember { mutableStateOf("") }
    var captchaBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var captchaLoading by remember { mutableStateOf(false) }
    var captchaError by remember { mutableStateOf<String?>(null) }
    var captchaErrorKind by remember { mutableStateOf<TzcsException.Kind?>(null) }
    var captchaErrorUnexpected by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var localErrorKind by remember { mutableStateOf<TzcsException.Kind?>(null) }
    var localErrorUnexpected by remember { mutableStateOf(false) }
    var localBusy by remember { mutableStateOf(false) }
    var showCleartextConsent by remember { mutableStateOf(false) }

    LaunchedEffect(defaultStudentId) {
        if (user.isBlank() && defaultStudentId.isNotBlank()) {
            user = defaultStudentId
        }
    }

    val reloadCaptcha: () -> Unit = {
        if (!captchaLoading) {
            captchaLoading = true
            captchaError = null
            captchaErrorKind = null
            captchaErrorUnexpected = false
            scope.launch {
                app.tzcs
                    .loadCaptcha()
                    .onSuccess { bytes ->
                        captchaBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        if (captchaBitmap == null) {
                            captchaError = resources.getString(R.string.tzcs_campus_net_hint)
                        }
                    }.onFailure { err ->
                        val te = err as? TzcsException
                        captchaErrorKind = te?.kind
                        if (te != null && te.kind != TzcsException.Kind.NETWORK) {
                            captchaError = ErrorMessageMapper.mapMessage(ctx, te, R.string.tzcs_err_unknown)
                            captchaErrorUnexpected = te.kind == TzcsException.Kind.PROTOCOL || te.kind == TzcsException.Kind.OTHER
                        } else {
                            captchaError = resources.getString(R.string.tzcs_campus_net_hint)
                        }
                    }
                captchaLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { reloadCaptcha() }

    val busy = localBusy || state.busy
    val submitError = localError ?: state.lastError

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .padding(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TonalField(
            label = stringResource(R.string.tzcs_username),
            value = user,
            onChange = { user = it },
            number = true,
        )
        TonalField(
            label = stringResource(R.string.tzcs_password),
            value = password,
            onChange = { password = it },
            secret = true,
            placeholder = stringResource(R.string.tzcs_password_placeholder),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TonalField(
                label = stringResource(R.string.tzcs_captcha),
                value = vercode,
                onChange = { vercode = it.take(6) },
                modifier = Modifier.weight(1f),
            )
            CaptchaImageTile(
                bitmap = captchaBitmap,
                loading = captchaLoading,
                error = captchaError != null,
                onRefresh = reloadCaptcha,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        val submitUnexpected =
            if (localError != null) {
                localErrorUnexpected
            } else {
                state.lastErrorKind == TzcsException.Kind.PROTOCOL || state.lastErrorKind == TzcsException.Kind.OTHER
            }
        val activeInlineError =
            when {
                !submitError.isNullOrBlank() -> {
                    TzcsInlineErrorBannerData(
                        message = ErrorMessageMapper.mapMessage(submitError, R.string.tzcs_err_unknown),
                        rawSummary = submitError,
                        stage = "login",
                        kind = if (localError != null) localErrorKind else state.lastErrorKind,
                        unexpected = submitUnexpected,
                    )
                }

                !captchaError.isNullOrBlank() -> {
                    val activeCaptchaError = captchaError!!
                    TzcsInlineErrorBannerData(
                        message = activeCaptchaError,
                        rawSummary = activeCaptchaError,
                        stage = "captcha",
                        kind = captchaErrorKind,
                        unexpected = captchaErrorUnexpected,
                    )
                }

                else -> {
                    null
                }
            }
        AnimatedErrorBanner(
            error = activeInlineError,
            label = "tzcs-login-error",
        ) { banner ->
            val extraContext =
                remember(banner.stage, banner.kind) {
                    buildMap {
                        put("source", "Tzcs")
                        put("stage", banner.stage)
                        banner.kind?.name?.let { put("kind", it) }
                    }
                }
            MintErrorBanner(
                message = banner.message,
                trailingAction =
                    if (banner.unexpected) {
                        {
                            CopyErrorButton(
                                errorSummary = banner.rawSummary,
                                extraContext = extraContext,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    } else {
                        null
                    },
            )
        }
        Spacer(Modifier.height(4.dp))
        val submitLogin: (Boolean) -> Unit = { allowCleartext ->
            localBusy = true
            localError = null
            localErrorKind = null
            localErrorUnexpected = false
            scope.launch {
                app.tzcs
                    .loginAndFetch(user, password, vercode, allowCleartextLogin = allowCleartext)
                    .onSuccess { list ->
                        password = ""
                        vercode = ""
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.toast(resources.getString(R.string.tzcs_refreshed_toast, list.size))
                    }.onFailure { err ->
                        val te = err as? TzcsException
                        localError = ErrorMessageMapper.mapMessage(ctx, err, R.string.tzcs_err_unknown)
                        localErrorKind = te?.kind
                        localErrorUnexpected = te == null || te.kind == TzcsException.Kind.PROTOCOL || te.kind == TzcsException.Kind.OTHER
                        vercode = ""
                        reloadCaptcha()
                    }
                localBusy = false
            }
        }
        Button(
            enabled = !busy && user.isNotBlank() && password.isNotEmpty() && vercode.isNotBlank(),
            onClick = {
                if (app.tzcs.requiresCleartextLogin) {
                    showCleartextConsent = true
                } else {
                    submitLogin(false)
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MintProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
                    Text(stringResource(R.string.tzcs_logging_in))
                }
            } else {
                Text(stringResource(R.string.tzcs_login_action))
            }
        }
        if (showCleartextConsent) {
            ConfirmDialog(
                title = stringResource(R.string.tzcs_cleartext_consent_title),
                text = stringResource(R.string.tzcs_cleartext_consent_body),
                confirm = stringResource(R.string.tzcs_cleartext_consent_confirm),
                onConfirm = {
                    showCleartextConsent = false
                    submitLogin(true)
                },
                onDismiss = { showCleartextConsent = false },
            )
        }
    }
}

@Composable
private fun CaptchaImageTile(
    bitmap: ImageBitmap?,
    loading: Boolean,
    error: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val desc = stringResource(R.string.tzcs_captcha_desc)
    Box(
        modifier =
            modifier
                .width(116.dp)
                .heightIn(min = 48.dp)
                .height(50.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .semantics {
                    role = Role.Button
                    contentDescription = desc
                }.mintClickable(pressedScale = 0.96f, onClick = onRefresh),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.tzcs_captcha_loading),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            bitmap != null -> {
                Image(
                    bitmap = bitmap,
                    contentDescription = desc,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            else -> {
                Text(
                    stringResource(if (error) R.string.tzcs_captcha_retry else R.string.tzcs_captcha_loading),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (error) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TzcsSummaryCard(
    report: TzcsYearReport?,
    historySummary: TzcsSummary?,
    state: TzcsState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dash = stringResource(R.string.tzcs_dash)
    val fetchedText =
        state.fetchedAt?.let {
            stringResource(R.string.tzcs_last_fetched, jxfwStamp(it))
        } ?: stringResource(R.string.tzcs_never_fetched)

    val titleLabel: String
    val scoreDisplay: String
    val badgeText: String?
    val badgeIsBest: Boolean
    val countText: String

    if (historySummary != null) {
        titleLabel = stringResource(R.string.tzcs_best_score_label)
        scoreDisplay =
            historySummary.bestScore?.let {
                stringResource(R.string.tzcs_score_value, formatTzcsDecimal(it))
            } ?: dash
        badgeText = historySummary.bestYear?.let { stringResource(R.string.tzcs_best_year_tag, it) }
        badgeIsBest = true
        countText = stringResource(R.string.tzcs_history_count, historySummary.recordedYearCount, historySummary.yearCount)
    } else {
        val hasRecorded = report != null && TzcsParse.hasRecordedScores(report)
        titleLabel =
            if (report != null) {
                stringResource(R.string.tzcs_total_score_year_label, report.year)
            } else {
                stringResource(R.string.tzcs_total_score_label)
            }
        scoreDisplay =
            if (report != null && hasRecorded && report.totalScore.isNotBlank()) {
                stringResource(R.string.tzcs_score_value, report.totalScore)
            } else {
                dash
            }
        badgeText = report?.totalGrade?.takeIf { it.isNotBlank() }
        badgeIsBest = false
        val items = report?.items.orEmpty()
        val recordedCount = items.count { it.rawValue.isNotBlank() || it.itemScore.isNotBlank() || it.grade.isNotBlank() }
        countText = stringResource(R.string.tzcs_recorded_count, recordedCount, items.size)
    }

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
    ExpressiveHeroCard(modifier = modifier, containerColor = heroBg) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    titleLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = heroSubFg,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        scoreDisplay,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = heroFg,
                    )
                    if (badgeText != null) {
                        val (bg, fg) =
                            if (badgeIsBest) {
                                scheme.surfaceContainerHigh to scheme.onSurface
                            } else {
                                gradeBadgeColors(badgeText)
                            }
                        Tag(text = badgeText, bg = bg, fg = fg)
                    }
                }
            }
            FilledTonalButton(
                enabled = !state.busy,
                onClick = onRefresh,
                modifier = Modifier.heightIn(min = 48.dp),
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurface,
                    ),
            ) {
                if (state.busy) {
                    MintProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.tzcs_refreshing), maxLines = 1)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.tzcs_refresh), maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "$countText · $fetchedText",
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = heroSubFg,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.tzcs_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = heroSubFg,
        )
    }
}

@Composable
private fun TzcsErrorBanner(
    message: String,
    isNetworkError: Boolean = false,
    allowCopy: Boolean = false,
    errorKind: TzcsException.Kind? = null,
    onRetry: (() -> Unit)? = null,
    retryEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val campusHint = stringResource(R.string.tzcs_campus_net_hint)
    val app = LocalApp.current
    val nav = LocalNav.current
    val suggestsSelfCheck = isNetworkError || ErrorMessageMapper.suggestsPortalSelfCheck(message)
    val extraContext =
        remember(errorKind) {
            buildMap {
                put("source", "Tzcs")
                put("stage", "fetch")
                errorKind?.name?.let { put("kind", it) }
            }
        }
    MintErrorBanner(
        message = message,
        modifier = modifier,
        subtitle = if (isNetworkError && message != campusHint) campusHint else null,
        primaryActionLabel = if (onRetry != null) stringResource(R.string.error_banner_retry) else null,
        onPrimaryAction = onRetry,
        primaryActionEnabled = retryEnabled,
        onPortalSelfCheck =
            if (suggestsSelfCheck) {
                {
                    app.portalChecker.requestAutoCheckOnNextOpen()
                    nav.push(Route.Reliability)
                }
            } else {
                null
            },
        trailingAction =
            if (allowCopy) {
                {
                    CopyErrorButton(
                        errorSummary = message,
                        extraContext = extraContext,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            } else {
                null
            },
    )
}

@Composable
private fun TzcsItemRow(item: TzcsItem) {
    val dash = stringResource(R.string.tzcs_dash)
    val rawDisplay = item.rawValue.ifBlank { stringResource(R.string.tzcs_item_unrecorded) }
    val scoreDisplay =
        when {
            item.itemScore.isNotBlank() && item.grade.isNotBlank() -> {
                "${stringResource(R.string.tzcs_score_value, item.itemScore)} · ${item.grade}"
            }

            item.itemScore.isNotBlank() -> {
                stringResource(R.string.tzcs_score_value, item.itemScore)
            }

            item.grade.isNotBlank() -> {
                item.grade
            }

            else -> {
                dash
            }
        }
    val scoreColor =
        when {
            item.itemScore.isBlank() && item.grade.isBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
            "不及格" in item.grade -> MintTheme.colors.removed
            "优秀" in item.grade || "良好" in item.grade || "正常" in item.grade -> MintTheme.colors.success
            else -> MaterialTheme.colorScheme.primary
        }
    val weightedDisplay =
        item.weightedScore?.let { w ->
            val base = stringResource(R.string.tzcs_weighted_points, formatTzcsDecimal(w))
            val bonus = item.bonusScore?.let { " " + stringResource(R.string.tzcs_bonus_points, formatTzcsDecimal(it)) }.orEmpty()
            base + bonus
        }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                rawDisplay,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                scoreDisplay,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = scoreColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (weightedDisplay != null) {
                Text(
                    weightedDisplay,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TzcsVerifyRefreshDialog(
    username: String,
    initialPassword: String,
    onDismiss: () -> Unit,
    onRefreshed: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val scope = rememberCoroutineScope()

    var password by remember { mutableStateOf(initialPassword) }
    var vercode by remember { mutableStateOf("") }
    // 已存密码时只要求填验证码（密码静默复用）；无存密码或密码被服务端拒绝时才露出密码框
    var revealPassword by remember { mutableStateOf(initialPassword.isBlank()) }
    var captchaBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var captchaLoading by remember { mutableStateOf(false) }
    var captchaError by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showCleartextConsent by remember { mutableStateOf(false) }

    val reloadCaptcha: () -> Unit = {
        if (!captchaLoading) {
            captchaLoading = true
            captchaError = null
            scope.launch {
                app.tzcs
                    .loadCaptcha()
                    .onSuccess { bytes ->
                        captchaBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        if (captchaBitmap == null) {
                            captchaError = resources.getString(R.string.tzcs_campus_net_hint)
                        }
                    }.onFailure { err ->
                        val te = err as? TzcsException
                        captchaError =
                            if (te != null && te.kind != TzcsException.Kind.NETWORK) {
                                ErrorMessageMapper.mapMessage(ctx, te, R.string.tzcs_err_unknown)
                            } else {
                                resources.getString(R.string.tzcs_campus_net_hint)
                            }
                    }
                captchaLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { reloadCaptcha() }

    val submitVerify: (Boolean) -> Unit = { allowCleartext ->
        busy = true
        errorMsg = null
        scope.launch {
            app.tzcs
                .loginAndFetch(username, password, vercode, allowCleartextLogin = allowCleartext)
                .onSuccess { list ->
                    onRefreshed(list.size)
                }.onFailure { err ->
                    errorMsg = ErrorMessageMapper.mapMessage(ctx, err, R.string.tzcs_err_unknown)
                    if ((err as? TzcsException)?.kind == TzcsException.Kind.CREDENTIALS) {
                        revealPassword = true
                    }
                    vercode = ""
                    reloadCaptcha()
                }
            busy = false
        }
    }

    MintAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        dismissOnClickOutside = !busy,
        dismissOnBackPress = !busy,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.tzcs_verify_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.tzcs_verify_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (revealPassword) {
                    TonalField(
                        label = stringResource(R.string.tzcs_password),
                        value = password,
                        onChange = { password = it },
                        secret = true,
                        placeholder = stringResource(R.string.tzcs_password_placeholder),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TonalField(
                        label = stringResource(R.string.tzcs_captcha),
                        value = vercode,
                        onChange = { vercode = it.take(6) },
                        modifier = Modifier.weight(1f),
                    )
                    CaptchaImageTile(
                        bitmap = captchaBitmap,
                        loading = captchaLoading,
                        error = captchaError != null,
                        onRefresh = reloadCaptcha,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                if (!errorMsg.isNullOrBlank()) {
                    MintErrorBanner(message = errorMsg!!)
                } else if (!captchaError.isNullOrBlank()) {
                    MintErrorBanner(message = captchaError!!)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && password.isNotEmpty() && vercode.isNotBlank(),
                onClick = {
                    if (app.tzcs.requiresCleartextLogin) {
                        showCleartextConsent = true
                    } else {
                        submitVerify(false)
                    }
                },
            ) {
                if (busy) {
                    MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.tzcs_verify_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
    if (showCleartextConsent) {
        ConfirmDialog(
            title = stringResource(R.string.tzcs_cleartext_consent_title),
            text = stringResource(R.string.tzcs_cleartext_consent_body),
            confirm = stringResource(R.string.tzcs_cleartext_consent_confirm),
            onConfirm = {
                showCleartextConsent = false
                submitVerify(true)
            },
            onDismiss = { showCleartextConsent = false },
        )
    }
}

@Composable
private fun TzcsYearHistoryRow(
    report: TzcsYearReport,
    onClick: () -> Unit,
) {
    val dash = stringResource(R.string.tzcs_dash)
    val hasRecorded = TzcsParse.hasRecordedScores(report)
    val recordedCount = report.items.count { it.rawValue.isNotBlank() || it.itemScore.isNotBlank() || it.grade.isNotBlank() }
    val subtitle =
        if (hasRecorded) {
            stringResource(R.string.tzcs_recorded_count, recordedCount, report.items.size)
        } else {
            stringResource(R.string.tzcs_year_unrecorded)
        }
    val scoreText =
        if (hasRecorded && report.totalScore.isNotBlank()) {
            stringResource(R.string.tzcs_score_value, report.totalScore)
        } else {
            dash
        }
    val scoreColor =
        when {
            !hasRecorded -> MaterialTheme.colorScheme.onSurfaceVariant
            "不及格" in report.totalGrade -> MintTheme.colors.removed
            "优秀" in report.totalGrade || "良好" in report.totalGrade -> MintTheme.colors.success
            else -> MaterialTheme.colorScheme.primary
        }

    Row(
        Modifier
            .fillMaxWidth()
            .mintClickable(pressedScale = 0.98f, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(R.string.tzcs_year_label, report.year),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                scoreText,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = scoreColor,
            )
            if (report.totalGrade.isNotBlank()) {
                Text(
                    report.totalGrade,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private enum class TzcsScreenMode { SCORES, CALCULATOR }

@Composable
private fun TzcsCalculatorPanel(
    activeReport: TzcsYearReport?,
    allReports: List<TzcsYearReport>,
    studentNo: String?,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val actions = LocalActions.current

    var gender by rememberSaveable { mutableStateOf(TzcsGender.MALE) }
    var gradeLevel by rememberSaveable { mutableStateOf(TzcsGradeLevel.FRESHMAN) }
    var heightText by rememberSaveable { mutableStateOf("") }
    var weightText by rememberSaveable { mutableStateOf("") }
    var vitalText by rememberSaveable { mutableStateOf("") }
    var sprintText by rememberSaveable { mutableStateOf("") }
    var sitReachText by rememberSaveable { mutableStateOf("") }
    var jumpText by rememberSaveable { mutableStateOf("") }
    var strengthText by rememberSaveable { mutableStateOf("") }
    var enduranceText by rememberSaveable { mutableStateOf("") }

    val syncedGradScores =
        remember(allReports, studentNo) {
            TzcsGraduationEstimator.scoresFromReports(allReports, studentNo)
        }
    var gradY1 by rememberSaveable { mutableStateOf(syncedGradScores[0]?.let(::formatTzcsDecimal).orEmpty()) }
    var gradY2 by rememberSaveable { mutableStateOf(syncedGradScores[1]?.let(::formatTzcsDecimal).orEmpty()) }
    var gradY3 by rememberSaveable { mutableStateOf(syncedGradScores[2]?.let(::formatTzcsDecimal).orEmpty()) }
    var gradY4 by rememberSaveable { mutableStateOf(syncedGradScores[3]?.let(::formatTzcsDecimal).orEmpty()) }
    var gradInitialized by rememberSaveable { mutableStateOf(syncedGradScores.any { it != null }) }

    LaunchedEffect(syncedGradScores) {
        if (!gradInitialized && syncedGradScores.any { it != null }) {
            gradY1 = syncedGradScores[0]?.let(::formatTzcsDecimal).orEmpty()
            gradY2 = syncedGradScores[1]?.let(::formatTzcsDecimal).orEmpty()
            gradY3 = syncedGradScores[2]?.let(::formatTzcsDecimal).orEmpty()
            gradY4 = syncedGradScores[3]?.let(::formatTzcsDecimal).orEmpty()
            gradInitialized = true
        }
    }

    val heightVal = remember(heightText) { TzcsCalculator.normalizeHeightCm(TzcsCalculator.parseDecimal(heightText)) }
    val weightVal = remember(weightText) { TzcsCalculator.parseDecimal(weightText) }
    val vitalVal = remember(vitalText) { TzcsCalculator.parseDecimal(vitalText) }
    val sprintVal = remember(sprintText) { TzcsCalculator.parseDecimal(sprintText) }
    val sitReachVal = remember(sitReachText) { TzcsCalculator.parseDecimal(sitReachText) }
    val jumpVal = remember(jumpText) { TzcsCalculator.normalizeJumpCm(TzcsCalculator.parseDecimal(jumpText)) }
    val strengthVal = remember(strengthText) { TzcsCalculator.parseIntCount(strengthText)?.takeIf { it >= 0 } }
    val enduranceVal = remember(enduranceText) { TzcsCalculator.parseEnduranceSeconds(enduranceText) }

    val input =
        remember(
            gender,
            gradeLevel,
            heightVal,
            weightVal,
            vitalVal,
            sprintVal,
            sitReachVal,
            jumpVal,
            strengthVal,
            enduranceVal,
        ) {
            TzcsCalcInput(
                gender = gender,
                gradeLevel = gradeLevel,
                heightCm = heightVal,
                weightKg = weightVal,
                vitalCapacityMl = vitalVal,
                sprint50mSec = sprintVal,
                sitAndReachCm = sitReachVal,
                standingLongJumpCm = jumpVal,
                strengthCount = strengthVal,
                enduranceSec = enduranceVal,
            )
        }

    val result = remember(input) { TzcsCalculator.calculate(input) }
    val itemByMetric = remember(result) { result.items.associateBy { it.metric } }
    val gradEstimate =
        remember(gradY1, gradY2, gradY3, gradY4) {
            TzcsGraduationEstimator.estimate(
                listOf(
                    TzcsCalculator.parseDecimal(gradY1),
                    TzcsCalculator.parseDecimal(gradY2),
                    TzcsCalculator.parseDecimal(gradY3),
                    TzcsCalculator.parseDecimal(gradY4),
                ),
            )
        }
    val hasAnyInput =
        heightText.isNotBlank() ||
            weightText.isNotBlank() ||
            vitalText.isNotBlank() ||
            sprintText.isNotBlank() ||
            sitReachText.isNotBlank() ||
            jumpText.isNotBlank() ||
            strengthText.isNotBlank() ||
            enduranceText.isNotBlank()

    val dash = stringResource(R.string.tzcs_dash)
    val invalidNumMsg = stringResource(R.string.tzcs_calc_invalid_number)
    val invalidIntMsg = stringResource(R.string.tzcs_calc_invalid_int)
    val invalidTimeMsg = stringResource(R.string.tzcs_calc_invalid_time)
    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    val heroSubFg = if (campusTheme) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant

    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressiveHeroCard(containerColor = heroBg) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.tzcs_calc_result_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = heroSubFg,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val scoreDisplay =
                            if (result.completedCount > 0) {
                                stringResource(R.string.tzcs_score_value, formatTzcsDecimal(result.totalScore))
                            } else {
                                dash
                            }
                        Text(
                            scoreDisplay,
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = heroFg,
                        )
                        result.rating?.let { rating ->
                            val label = tzcsRatingLabel(rating)
                            val (bg, fg) = tzcsRatingColors(rating)
                            Tag(text = label, bg = bg, fg = fg)
                        }
                    }
                }
                if (hasAnyInput) {
                    TextButton(
                        onClick = {
                            heightText = ""
                            weightText = ""
                            vitalText = ""
                            sprintText = ""
                            sitReachText = ""
                            jumpText = ""
                            strengthText = ""
                            enduranceText = ""
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = heroFg),
                    ) {
                        Text(stringResource(R.string.tzcs_calc_clear))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(
                    R.string.tzcs_calc_standard_bonus,
                    formatTzcsDecimal(result.standardScore),
                    result.bonusScore,
                ) + " · " + stringResource(R.string.tzcs_calc_completed, result.completedCount),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = heroSubFg,
            )
            if (activeReport != null && TzcsParse.hasRecordedScores(activeReport)) {
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = {
                        val pre = TzcsCalculator.prefillFromReport(activeReport, fallbackGender = gender, gradeLevel = gradeLevel)
                        gender = pre.gender
                        heightText = pre.heightCm?.let(::formatTzcsDecimal).orEmpty()
                        weightText = pre.weightKg?.let(::formatTzcsDecimal).orEmpty()
                        vitalText = pre.vitalCapacityMl?.let(::formatTzcsDecimal).orEmpty()
                        sprintText = pre.sprint50mSec?.let(::formatTzcsDecimal).orEmpty()
                        sitReachText = pre.sitAndReachCm?.let(::formatTzcsDecimal).orEmpty()
                        jumpText = pre.standingLongJumpCm?.let(::formatTzcsDecimal).orEmpty()
                        strengthText = pre.strengthCount?.toString().orEmpty()
                        enduranceText = pre.enduranceSec?.let(TzcsCalculator::formatEnduranceSeconds).orEmpty()
                        actions.toast(resources.getString(R.string.tzcs_calc_prefill_toast, activeReport.year))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors =
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.surfaceContainerHigh,
                            contentColor = scheme.onSurface,
                        ),
                ) {
                    Text(
                        stringResource(R.string.tzcs_calc_prefill),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        ExpressiveGroup {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(R.string.tzcs_calc_gender),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    SegmentedPill(
                        options =
                            listOf(
                                TzcsGender.MALE to stringResource(R.string.tzcs_calc_gender_male),
                                TzcsGender.FEMALE to stringResource(R.string.tzcs_calc_gender_female),
                            ),
                        selected = gender,
                        onSelect = { gender = it },
                    )
                    Text(
                        stringResource(R.string.tzcs_calc_grade),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    SegmentedPill(
                        options =
                            listOf(
                                TzcsGradeLevel.FRESHMAN to stringResource(R.string.tzcs_calc_grade_freshman),
                                TzcsGradeLevel.SOPHOMORE to stringResource(R.string.tzcs_calc_grade_sophomore),
                                TzcsGradeLevel.JUNIOR to stringResource(R.string.tzcs_calc_grade_junior),
                                TzcsGradeLevel.SENIOR to stringResource(R.string.tzcs_calc_grade_senior),
                            ),
                        selected = gradeLevel,
                        onSelect = { gradeLevel = it },
                    )
                }
            }
        }

        ExpressiveGroup(title = stringResource(R.string.tzcs_calc_section_body)) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val heightErr = heightText.isNotBlank() && (heightVal == null || heightVal <= 0.0)
                        val weightErr = weightText.isNotBlank() && (weightVal == null || weightVal <= 0.0)
                        TonalField(
                            label = stringResource(R.string.tzcs_calc_height),
                            value = heightText,
                            onChange = { heightText = it },
                            number = true,
                            placeholder = stringResource(R.string.tzcs_calc_height_ph),
                            isError = heightErr,
                            supporting = if (heightErr) invalidNumMsg else null,
                            modifier = Modifier.weight(1f),
                        )
                        TonalField(
                            label = stringResource(R.string.tzcs_calc_weight),
                            value = weightText,
                            onChange = { weightText = it },
                            number = true,
                            placeholder = stringResource(R.string.tzcs_calc_weight_ph),
                            isError = weightErr,
                            supporting = if (weightErr) invalidNumMsg else null,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val bmiItem = itemByMetric[TzcsMetric.BMI]
                    if (result.bmi != null && bmiItem != null) {
                        val bmiScoreText = formatCalcItemSupporting(bmiItem)
                        Text(
                            stringResource(R.string.tzcs_calc_bmi_value, formatTzcsDecimal(result.bmi!!)) +
                                (bmiScoreText?.let { " · $it" }.orEmpty()),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.primary,
                        )
                    }
                }
            }
        }

        ExpressiveGroup(title = stringResource(R.string.tzcs_calc_section_metrics)) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val vitalErr = vitalText.isNotBlank() && (vitalVal == null || vitalVal <= 0.0)
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_vital),
                        value = vitalText,
                        onChange = { vitalText = it },
                        number = true,
                        placeholder = stringResource(R.string.tzcs_calc_vital_ph),
                        isError = vitalErr,
                        supporting = if (vitalErr) invalidNumMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.VITAL_CAPACITY]),
                    )
                    val sprintErr = sprintText.isNotBlank() && (sprintVal == null || sprintVal <= 0.0)
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_sprint),
                        value = sprintText,
                        onChange = { sprintText = it },
                        number = true,
                        placeholder = stringResource(R.string.tzcs_calc_sprint_ph),
                        isError = sprintErr,
                        supporting = if (sprintErr) invalidNumMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.SPRINT_50M]),
                    )
                    val sitReachErr = sitReachText.isNotBlank() && sitReachVal == null
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_sit_reach),
                        value = sitReachText,
                        onChange = { sitReachText = it },
                        number = false,
                        placeholder = stringResource(R.string.tzcs_calc_sit_reach_ph),
                        isError = sitReachErr,
                        supporting = if (sitReachErr) invalidNumMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.SIT_AND_REACH]),
                    )
                    val jumpErr = jumpText.isNotBlank() && (jumpVal == null || jumpVal <= 0.0)
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_jump),
                        value = jumpText,
                        onChange = { jumpText = it },
                        number = true,
                        placeholder = stringResource(R.string.tzcs_calc_jump_ph),
                        isError = jumpErr,
                        supporting = if (jumpErr) invalidNumMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.STANDING_LONG_JUMP]),
                    )
                    val strengthErr = strengthText.isNotBlank() && strengthVal == null
                    TonalField(
                        label =
                            stringResource(
                                if (gender == TzcsGender.MALE) R.string.tzcs_calc_pullup else R.string.tzcs_calc_situp,
                            ),
                        value = strengthText,
                        onChange = { strengthText = it },
                        number = true,
                        placeholder =
                            stringResource(
                                if (gender == TzcsGender.MALE) R.string.tzcs_calc_pullup_ph else R.string.tzcs_calc_situp_ph,
                            ),
                        isError = strengthErr,
                        supporting = if (strengthErr) invalidIntMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.STRENGTH]),
                    )
                    val enduranceErr = enduranceText.isNotBlank() && enduranceVal == null
                    TonalField(
                        label =
                            stringResource(
                                if (gender == TzcsGender.MALE) R.string.tzcs_calc_run1000 else R.string.tzcs_calc_run800,
                            ),
                        value = enduranceText,
                        onChange = { enduranceText = it },
                        placeholder =
                            stringResource(
                                if (gender == TzcsGender.MALE) R.string.tzcs_calc_run1000_ph else R.string.tzcs_calc_run800_ph,
                            ),
                        isError = enduranceErr,
                        supporting = if (enduranceErr) invalidTimeMsg else formatCalcItemSupporting(itemByMetric[TzcsMetric.ENDURANCE]),
                    )
                }
            }
        }

        TzcsGraduationEstimatorSection(
            estimate = gradEstimate,
            y1 = gradY1,
            y2 = gradY2,
            y3 = gradY3,
            y4 = gradY4,
            onY1 = { gradY1 = it },
            onY2 = { gradY2 = it },
            onY3 = { gradY3 = it },
            onY4 = { gradY4 = it },
            hasSyncedReports = syncedGradScores.any { it != null },
            onSyncReports = {
                gradY1 = syncedGradScores[0]?.let(::formatTzcsDecimal).orEmpty()
                gradY2 = syncedGradScores[1]?.let(::formatTzcsDecimal).orEmpty()
                gradY3 = syncedGradScores[2]?.let(::formatTzcsDecimal).orEmpty()
                gradY4 = syncedGradScores[3]?.let(::formatTzcsDecimal).orEmpty()
            },
            calcGradeLevel = gradeLevel,
            calcScore = if (result.completedCount > 0) result.totalScore else null,
            onApplyCalcScore = { score ->
                val formatted = formatTzcsDecimal(score)
                when (gradeLevel) {
                    TzcsGradeLevel.FRESHMAN -> gradY1 = formatted
                    TzcsGradeLevel.SOPHOMORE -> gradY2 = formatted
                    TzcsGradeLevel.JUNIOR -> gradY3 = formatted
                    TzcsGradeLevel.SENIOR -> gradY4 = formatted
                }
            },
        )

        Text(
            stringResource(R.string.tzcs_calc_standard_note),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun TzcsGraduationBanner(
    estimate: TzcsGraduationEstimate,
    onOpenCalculator: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (badgeText, badgeBg, badgeFg) = graduationBadgeSpec(estimate.status)
    val headlineText =
        if (estimate.finalScore != null) {
            stringResource(R.string.tzcs_grad_final_label) + " · " +
                stringResource(R.string.tzcs_score_value, formatTzcsDecimal(estimate.finalScore!!))
        } else {
            stringResource(
                R.string.tzcs_grad_progress,
                formatTzcsDecimal(estimate.currentWeightedProgress),
                estimate.remainingCount,
            )
        }
    ExpressiveGroup(modifier = modifier, title = stringResource(R.string.tzcs_grad_section)) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        headlineText,
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Tag(text = badgeText, bg = badgeBg, fg = badgeFg)
                }
                Text(
                    graduationAdviceText(estimate),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        estimate.lowerAvg?.let {
                            stringResource(R.string.tzcs_grad_lower_avg, formatTzcsDecimal(it))
                        } ?: stringResource(R.string.tzcs_grad_rule),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onOpenCalculator,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.tzcs_grad_open_estimator))
                    }
                }
            }
        }
    }
}

@Composable
private fun TzcsGraduationEstimatorSection(
    estimate: TzcsGraduationEstimate,
    y1: String,
    y2: String,
    y3: String,
    y4: String,
    onY1: (String) -> Unit,
    onY2: (String) -> Unit,
    onY3: (String) -> Unit,
    onY4: (String) -> Unit,
    hasSyncedReports: Boolean,
    onSyncReports: () -> Unit,
    calcGradeLevel: TzcsGradeLevel,
    calcScore: Double?,
    onApplyCalcScore: (Double) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (badgeText, badgeBg, badgeFg) = graduationBadgeSpec(estimate.status)
    val ph = stringResource(R.string.tzcs_grad_score_ph)
    val gradeLabel =
        when (calcGradeLevel) {
            TzcsGradeLevel.FRESHMAN -> stringResource(R.string.tzcs_calc_grade_freshman)
            TzcsGradeLevel.SOPHOMORE -> stringResource(R.string.tzcs_calc_grade_sophomore)
            TzcsGradeLevel.JUNIOR -> stringResource(R.string.tzcs_calc_grade_junior)
            TzcsGradeLevel.SENIOR -> stringResource(R.string.tzcs_calc_grade_senior)
        }

    ExpressiveGroup(title = stringResource(R.string.tzcs_grad_section)) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (estimate.finalScore != null) {
                                stringResource(R.string.tzcs_grad_final_label) + " · " +
                                    stringResource(R.string.tzcs_score_value, formatTzcsDecimal(estimate.finalScore!!))
                            } else {
                                stringResource(
                                    R.string.tzcs_grad_progress,
                                    formatTzcsDecimal(estimate.currentWeightedProgress),
                                    estimate.remainingCount,
                                )
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        estimate.lowerAvg?.let { avg ->
                            Text(
                                stringResource(R.string.tzcs_grad_lower_avg, formatTzcsDecimal(avg)),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Tag(text = badgeText, bg = badgeBg, fg = badgeFg)
                }

                Text(
                    graduationAdviceText(estimate),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color =
                        if (estimate.status == TzcsGraduationStatus.HIGH_RISK ||
                            estimate.status == TzcsGraduationStatus.CRITICAL ||
                            estimate.status == TzcsGraduationStatus.FINAL_FAIL
                        ) {
                            scheme.error
                        } else {
                            scheme.onSurfaceVariant
                        },
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_grade_freshman),
                        value = y1,
                        onChange = onY1,
                        number = true,
                        placeholder = ph,
                        modifier = Modifier.weight(1f),
                    )
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_grade_sophomore),
                        value = y2,
                        onChange = onY2,
                        number = true,
                        placeholder = ph,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_grade_junior),
                        value = y3,
                        onChange = onY3,
                        number = true,
                        placeholder = ph,
                        modifier = Modifier.weight(1f),
                    )
                    TonalField(
                        label = stringResource(R.string.tzcs_calc_grade_senior),
                        value = y4,
                        onChange = onY4,
                        number = true,
                        placeholder = ph,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (calcScore != null || hasSyncedReports) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (calcScore != null) {
                            FilledTonalButton(
                                onClick = { onApplyCalcScore(calcScore) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text(
                                    stringResource(R.string.tzcs_grad_apply_calc, gradeLabel),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (hasSyncedReports) {
                            TextButton(
                                onClick = onSyncReports,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    stringResource(R.string.tzcs_grad_sync_btn),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Text(
                    stringResource(R.string.tzcs_grad_rule),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun graduationBadgeSpec(status: TzcsGraduationStatus): Triple<String, androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        TzcsGraduationStatus.NO_DATA -> {
            Triple(stringResource(R.string.tzcs_grad_badge_no_data), scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
        }

        TzcsGraduationStatus.FINAL_EXCELLENT -> {
            Triple(stringResource(R.string.tzcs_calc_rating_excellent), scheme.primaryContainer, scheme.onPrimaryContainer)
        }

        TzcsGraduationStatus.FINAL_GOOD -> {
            Triple(stringResource(R.string.tzcs_calc_rating_good), scheme.primaryContainer, scheme.onPrimaryContainer)
        }

        TzcsGraduationStatus.FINAL_PASS -> {
            Triple(stringResource(R.string.tzcs_calc_rating_pass), scheme.secondaryContainer, scheme.onSecondaryContainer)
        }

        TzcsGraduationStatus.FINAL_GRAD_ONLY -> {
            Triple(stringResource(R.string.tzcs_grad_badge_grad_only), scheme.secondaryContainer, scheme.onSecondaryContainer)
        }

        TzcsGraduationStatus.FINAL_FAIL -> {
            Triple(stringResource(R.string.tzcs_calc_rating_fail), MintTheme.colors.conflictBg, MintTheme.colors.removed)
        }

        TzcsGraduationStatus.SAFE_GRADUATED -> {
            Triple(stringResource(R.string.tzcs_grad_badge_safe), scheme.primaryContainer, scheme.onPrimaryContainer)
        }

        TzcsGraduationStatus.COMFORTABLE -> {
            Triple(stringResource(R.string.tzcs_grad_badge_comfortable), scheme.secondaryContainer, scheme.onSecondaryContainer)
        }

        TzcsGraduationStatus.MODERATE -> {
            Triple(stringResource(R.string.tzcs_grad_badge_moderate), scheme.tertiaryContainer, scheme.onTertiaryContainer)
        }

        TzcsGraduationStatus.HIGH_RISK -> {
            Triple(stringResource(R.string.tzcs_grad_badge_high_risk), MintTheme.colors.conflictBg, MintTheme.colors.removed)
        }

        TzcsGraduationStatus.CRITICAL -> {
            Triple(stringResource(R.string.tzcs_grad_badge_critical), MintTheme.colors.conflictBg, MintTheme.colors.removed)
        }
    }
}

@Composable
private fun graduationAdviceText(estimate: TzcsGraduationEstimate): String =
    when (estimate.status) {
        TzcsGraduationStatus.NO_DATA -> {
            stringResource(R.string.tzcs_grad_advice_no_data)
        }

        TzcsGraduationStatus.FINAL_EXCELLENT -> {
            stringResource(
                R.string.tzcs_grad_advice_final_pass,
                formatTzcsDecimal(estimate.finalScore!!),
                stringResource(R.string.tzcs_calc_rating_excellent),
            )
        }

        TzcsGraduationStatus.FINAL_GOOD -> {
            stringResource(
                R.string.tzcs_grad_advice_final_pass,
                formatTzcsDecimal(estimate.finalScore!!),
                stringResource(R.string.tzcs_calc_rating_good),
            )
        }

        TzcsGraduationStatus.FINAL_PASS -> {
            stringResource(
                R.string.tzcs_grad_advice_final_pass,
                formatTzcsDecimal(estimate.finalScore!!),
                stringResource(R.string.tzcs_calc_rating_pass),
            )
        }

        TzcsGraduationStatus.FINAL_GRAD_ONLY -> {
            stringResource(
                R.string.tzcs_grad_advice_final_grad_only,
                formatTzcsDecimal(estimate.finalScore!!),
            )
        }

        TzcsGraduationStatus.FINAL_FAIL -> {
            stringResource(
                R.string.tzcs_grad_advice_final_fail,
                formatTzcsDecimal(estimate.finalScore!!),
            )
        }

        TzcsGraduationStatus.SAFE_GRADUATED -> {
            if (estimate.neededPerRemainingForPass <= 0.0) {
                stringResource(R.string.tzcs_grad_advice_safe_pass)
            } else {
                stringResource(
                    R.string.tzcs_grad_advice_safe,
                    estimate.remainingCount,
                    formatTzcsDecimal(estimate.neededPerRemainingForPass),
                )
            }
        }

        TzcsGraduationStatus.CRITICAL -> {
            stringResource(
                R.string.tzcs_grad_advice_critical,
                formatTzcsDecimal(estimate.neededPerRemainingForGrad),
            )
        }

        TzcsGraduationStatus.HIGH_RISK -> {
            if (estimate.isOnlySeniorRemaining) {
                stringResource(
                    R.string.tzcs_grad_advice_senior_high,
                    formatTzcsDecimal(estimate.neededPerRemainingForGrad),
                )
            } else {
                stringResource(
                    R.string.tzcs_grad_advice_multi_high,
                    estimate.remainingCount,
                    formatTzcsDecimal(estimate.neededPerRemainingForGrad),
                )
            }
        }

        TzcsGraduationStatus.COMFORTABLE,
        TzcsGraduationStatus.MODERATE,
        -> {
            if (estimate.isOnlySeniorRemaining) {
                stringResource(
                    R.string.tzcs_grad_advice_senior_ok,
                    formatTzcsDecimal(estimate.neededPerRemainingForGrad),
                    formatTzcsDecimal(estimate.neededPerRemainingForPass),
                )
            } else if (estimate.neededSeniorIfKeepPaceForGrad != null) {
                stringResource(
                    R.string.tzcs_grad_advice_multi_ok,
                    estimate.remainingCount,
                    formatTzcsDecimal(estimate.neededPerRemainingForGrad),
                    formatTzcsDecimal(estimate.neededPerRemainingForPass),
                    formatTzcsDecimal(estimate.neededSeniorIfKeepPaceForGrad!!),
                )
            } else {
                stringResource(
                    R.string.tzcs_grad_advice_remaining_only,
                    estimate.remainingCount,
                    formatTzcsDecimal(estimate.neededPerRemainingForGrad),
                    formatTzcsDecimal(estimate.neededPerRemainingForPass),
                )
            }
        }
    }

@Composable
private fun formatCalcItemSupporting(item: TzcsCalcItemResult?): String? {
    val score = item?.score ?: return null
    val rating = item.rating ?: return null
    val ratingLabel = tzcsRatingLabel(rating)
    return if (item.bonusScore > 0) {
        stringResource(R.string.tzcs_calc_item_score_bonus, score, item.bonusScore, ratingLabel)
    } else {
        stringResource(R.string.tzcs_calc_item_score, score, ratingLabel)
    }
}

@Composable
private fun tzcsRatingLabel(rating: TzcsRating): String =
    when (rating) {
        TzcsRating.EXCELLENT -> stringResource(R.string.tzcs_calc_rating_excellent)
        TzcsRating.GOOD -> stringResource(R.string.tzcs_calc_rating_good)
        TzcsRating.PASS -> stringResource(R.string.tzcs_calc_rating_pass)
        TzcsRating.FAIL -> stringResource(R.string.tzcs_calc_rating_fail)
    }

@Composable
private fun tzcsRatingColors(rating: TzcsRating) =
    if (rating == TzcsRating.FAIL) {
        MintTheme.colors.conflictBg to MintTheme.colors.removed
    } else {
        MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.primary
    }

private const val ALL_YEARS_FILTER = -1

@Composable
private fun gradeBadgeColors(grade: String) =
    if ("不及格" in grade) {
        MintTheme.colors.conflictBg to MintTheme.colors.removed
    } else {
        MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.primary
    }

private fun formatTzcsDecimal(value: Double): String = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).format(value)

private data class TzcsInlineErrorBannerData(
    val message: String,
    val rawSummary: String,
    val stage: String,
    val kind: TzcsException.Kind?,
    val unexpected: Boolean,
)
