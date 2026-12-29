package app.goke.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.SyncDiffReport
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.apply
import app.goke.core.jxfw.JxfwPlan
import app.goke.core.model.Snapshot
import app.goke.debug.DebugHooks
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwNoticesState
import app.goke.jxfw.JxfwState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.Event
import app.goke.ui.icons.Grade
import app.goke.ui.icons.MeetingRoom
import app.goke.ui.icons.NotificationsNone
import app.goke.ui.icons.OpenInNew
import app.goke.ui.icons.RestartAlt
import app.goke.ui.icons.Sync
import app.goke.ui.liveSnapshot
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

internal fun jxfwStamp(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(STAMP)

/** 「教务系统」：登录学校教务 → 自动导入课表 / 考试，每周日晚增量同步；[returnToCaller] 为 true 时仅登录并返回调用页。 */
@Composable
fun JxfwScreen(
    onBack: () -> Unit,
    returnToCaller: Boolean = false,
) {
    val app = LocalApp.current
    val state by app.jxfw.state.collectAsStateWithLifecycle()
    val noticesState by app.jxfw.noticesState.collectAsStateWithLifecycle()
    var weeklyRefreshTrigger by remember { mutableIntStateOf(0) }
    MintScreen(
        title = stringResource(R.string.jxfw_title),
        onBack = onBack,
        onRefresh =
            if (state.loggedIn && !returnToCaller && app.jxfw.isSupported) {
                { weeklyRefreshTrigger++ }
            } else {
                null
            },
        isRefreshing = state.busy,
        refreshContentDescription = stringResource(R.string.jxfw_sync_week),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DebugHooks.JxfwDebugBanner()
            if (!app.jxfw.isSupported && (!state.loggedIn || returnToCaller)) {
                MintCard {
                    Text(
                        stringResource(R.string.adapter_unavailable_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            MintContentSwap(
                targetState = state.loggedIn && !returnToCaller,
                animateSize = true,
                label = "jxfw-auth-panel",
            ) { showAccount ->
                if (showAccount) {
                    AccountPanel(
                        state = state,
                        noticesState = noticesState,
                        weeklyRefreshTrigger = weeklyRefreshTrigger,
                    )
                } else {
                    LoginPanel(
                        state = state,
                        noticesState = noticesState,
                        returnToCaller = returnToCaller,
                        onReturnToCaller = onBack,
                    )
                }
            }
        }
    }
}

internal fun isUnexpectedJxfwError(kind: JxfwException.Kind?): Boolean =
    kind == null ||
        kind == JxfwException.Kind.PROTOCOL ||
        kind == JxfwException.Kind.OTHER

@Composable
internal fun jxfwErrorText(
    kind: JxfwException.Kind?,
    raw: String?,
): String? =
    if (kind == null && raw.isNullOrBlank()) {
        null
    } else {
        ErrorMessageMapper.mapJxfwMessage(kind, raw)
    }

private data class JxfwErrorSnapshot(
    val kind: JxfwException.Kind?,
    val raw: String?,
    val msg: String,
)

private enum class JxfwHeroStatus {
    IDLE,
    BUSY,
    RESULT,
}

@Composable
internal fun JxfwErrorGuidance(
    kind: JxfwException.Kind?,
    raw: String?,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = stringResource(R.string.jxfw_retry),
    retryEnabled: Boolean = true,
    onStartCaptcha: (() -> Unit)? = null,
    captchaActionColor: Color = Color.Unspecified,
    onPortalSelfCheck: (() -> Unit)? = null,
    onOfflineImport: (() -> Unit)? = null,
) {
    val msg = jxfwErrorText(kind, raw)
    var lastError by remember { mutableStateOf<JxfwErrorSnapshot?>(null) }
    if (msg != null) {
        lastError = JxfwErrorSnapshot(kind = kind, raw = raw, msg = msg)
    }
    AnimatedVisibility(
        visible = msg != null,
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
    ) {
        val active = lastError ?: return@AnimatedVisibility
        val activeKind = active.kind
        val activeRaw = active.raw
        val activeMsg = active.msg
        val ctx = LocalContext.current
        val app = LocalApp.current
        val isUnexpected = isUnexpectedJxfwError(activeKind)
        val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(activeRaw, activeKind) && onPortalSelfCheck != null
        val suggestsOfflineImport = (isUnexpected || activeKind == JxfwException.Kind.UNSUPPORTED) && onOfflineImport != null
        val host = app.jxfw.portalHost
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (isUnexpected) {
                SelectionContainer {
                    Text(
                        activeMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                val extraContext =
                    remember(activeKind, activeRaw, host) {
                        buildMap {
                            put("source", "Jxfw")
                            activeKind?.name?.let { put("kind", it) }
                            if (host.isNotBlank()) put("portal", host)
                            if (!activeRaw.isNullOrBlank()) put("raw", activeRaw)
                        }
                    }
                CopyErrorButton(
                    errorSummary = activeRaw?.takeIf { it.isNotBlank() } ?: activeMsg,
                    extraContext = extraContext,
                )
            } else {
                Text(
                    activeMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if ((activeKind == JxfwException.Kind.NETWORK && onRetry != null) || suggestsSelfCheck || suggestsOfflineImport) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (activeKind == JxfwException.Kind.NETWORK && onRetry != null) {
                        TextButton(
                            onClick = onRetry,
                            enabled = retryEnabled,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(retryLabel)
                        }
                    }
                    if (suggestsSelfCheck) {
                        TextButton(
                            onClick = onPortalSelfCheck,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.error_banner_portal_check))
                        }
                    }
                    if (suggestsOfflineImport) {
                        TextButton(
                            onClick = onOfflineImport,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.jxfw_offline_import_fallback))
                        }
                    }
                }
            }
            if (activeKind == JxfwException.Kind.CAPTCHA && onStartCaptcha != null) {
                TextButton(
                    onClick = onStartCaptcha,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors =
                        if (captchaActionColor != Color.Unspecified) {
                            ButtonDefaults.textButtonColors(contentColor = captchaActionColor)
                        } else {
                            ButtonDefaults.textButtonColors()
                        },
                ) {
                    Text(stringResource(R.string.jxfw_captcha_action))
                }
            }
            if (activeKind == JxfwException.Kind.SMS && host.isNotBlank()) {
                TextButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, host.toUri())
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(host.removePrefix("https://"))
                }
            }
        }
    }
}

internal enum class JxfwSyncFeedbackKind {
    SKIPPED,
    APPLIED,
    UP_TO_DATE_FULL,
    UP_TO_DATE_WEEKLY,
    EMPTY_RESULT,
}

internal data class JxfwSyncOutcome(
    val kind: JxfwSyncFeedbackKind,
    val toastMessage: String?,
    val playSuccessFeedback: Boolean,
    val diffReport: SyncDiffReport? = null,
)

internal fun resolveJxfwSyncOutcome(
    beforeSnap: Snapshot,
    plan: JxfwPlan?,
    full: Boolean,
    forceReset: Boolean,
    resources: android.content.res.Resources,
    fallbackSkipMessage: String? = null,
): JxfwSyncOutcome {
    val skippedReason = plan?.skippedReason?.takeIf { it.isNotBlank() }
    if (skippedReason != null) {
        return JxfwSyncOutcome(
            kind = JxfwSyncFeedbackKind.SKIPPED,
            toastMessage = skippedReason,
            playSuccessFeedback = false,
        )
    }
    if (plan != null && !plan.isNoop) {
        val report = TimetableDiff.fromChangeSet(beforeSnap, plan.changeSet)
        val message =
            when {
                forceReset -> resources.getString(R.string.jxfw_reset_done_toast)
                !report.isEmpty -> resources.getString(R.string.sync_diff_done_toast, report.notificationSummary())
                else -> resources.getString(R.string.jxfw_done_toast)
            }
        return JxfwSyncOutcome(
            kind = JxfwSyncFeedbackKind.APPLIED,
            toastMessage = message,
            playSuccessFeedback = true,
            diffReport = report.takeIf { !it.isEmpty },
        )
    }
    if (full) {
        if (plan == null || (plan.courseCount == 0 && plan.examCount == 0)) {
            return JxfwSyncOutcome(
                kind = JxfwSyncFeedbackKind.EMPTY_RESULT,
                toastMessage = resources.getString(R.string.jxfw_empty_sync_toast),
                playSuccessFeedback = false,
            )
        }
        val message =
            resources.getString(
                if (forceReset) R.string.jxfw_reset_done_toast else R.string.jxfw_noop_full_toast,
            )
        return JxfwSyncOutcome(
            kind = JxfwSyncFeedbackKind.UP_TO_DATE_FULL,
            toastMessage = message,
            playSuccessFeedback = true,
        )
    }
    return if (plan != null) {
        JxfwSyncOutcome(
            kind = JxfwSyncFeedbackKind.UP_TO_DATE_WEEKLY,
            toastMessage = resources.getString(R.string.jxfw_noop_weekly_toast),
            playSuccessFeedback = true,
        )
    } else {
        JxfwSyncOutcome(
            kind = JxfwSyncFeedbackKind.SKIPPED,
            toastMessage = fallbackSkipMessage?.takeIf { it.isNotBlank() },
            playSuccessFeedback = false,
        )
    }
}

internal fun handleJxfwLoginSuccess(
    beforeSnap: Snapshot,
    plan: JxfwPlan?,
    ctx: Context,
    nav: Nav,
    showToast: (String) -> Unit,
    returnToCaller: Boolean = false,
    onReturnToCaller: () -> Unit = { nav.pop() },
    onFeedback: (FeedbackEvent) -> Unit = {},
) {
    if (returnToCaller) {
        onFeedback(FeedbackEvent.SUCCESS)
        showToast(ctx.getString(R.string.jxfw_login_done_toast))
        nav.jxfwAuthTick++
        onReturnToCaller()
        return
    }
    val outcome =
        resolveJxfwSyncOutcome(
            beforeSnap = beforeSnap,
            plan = plan,
            full = true,
            forceReset = false,
            resources = ctx.resources,
        )
    if (outcome.playSuccessFeedback) {
        onFeedback(FeedbackEvent.SUCCESS)
    }
    outcome.toastMessage?.let(showToast)
    if (outcome.kind == JxfwSyncFeedbackKind.APPLIED || outcome.kind == JxfwSyncFeedbackKind.UP_TO_DATE_FULL) {
        plan?.targetSemesterId?.let { nav.pendingSemesterId = it }
        nav.tab = Tab.TIMETABLE
        nav.clearToRoot()
    }
}

@Composable
private fun LoginPanel(
    state: JxfwState,
    noticesState: JxfwNoticesState,
    returnToCaller: Boolean = false,
    onReturnToCaller: () -> Unit = {},
) {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    var user by remember { mutableStateOf(state.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var localBusy by remember { mutableStateOf(false) }
    val busy = localBusy || state.busy
    var triggerCaptcha: (() -> Unit)? = null

    /** 真正的登录动作：验证码通过或无需验证码时调用。 */
    suspend fun runLogin(allowAutoCaptcha: Boolean = true) {
        val beforeSnap = app.repo.snapshot.value
        try {
            val plan =
                if (returnToCaller) {
                    app.jxfw.loginOnly(user.trim(), password)
                    null
                } else {
                    app.jxfw.login(user.trim(), password)
                }
            password = ""
            handleJxfwLoginSuccess(
                beforeSnap = beforeSnap,
                plan = plan,
                ctx = ctx,
                nav = nav,
                showToast = { actions.toast(it) },
                returnToCaller = returnToCaller,
                onReturnToCaller = onReturnToCaller,
                onFeedback = { actions.feedback(it) },
            )
        } catch (e: JxfwException) {
            // 错误已写入状态并显示；若登录接口直接触发验证码挑战则拉起滑块
            if (e.kind == JxfwException.Kind.CAPTCHA && allowAutoCaptcha) {
                triggerCaptcha?.invoke()
            }
        }
    }

    val captcha =
        rememberJxfwCaptchaRecovery(
            username = user.trim(),
            scope = app.scope,
            onRetry = {
                app.scope.launch {
                    localBusy = true
                    try {
                        runLogin(allowAutoCaptcha = false)
                    } finally {
                        localBusy = false
                    }
                }
            },
        )
    triggerCaptcha = captcha::start

    Column(
        Modifier.padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.jxfw_login_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(2.dp))
        TonalField(
            label = stringResource(R.string.jxfw_username),
            value = user,
            onChange = { user = it },
            number = true,
        )
        TonalField(
            label = stringResource(R.string.jxfw_password),
            value = password,
            onChange = { password = it },
            secret = true,
        )
        val submitLogin: () -> Unit = {
            localBusy = true
            app.scope.launch {
                try {
                    val needsCaptcha = captcha.probe()
                    if (!needsCaptcha) {
                        // 无需验证码（或准备失败降级）：直接登录，保持今天的行为
                        runLogin()
                    }
                } finally {
                    localBusy = false
                }
            }
        }
        val canSubmitLogin = !busy && !captcha.visible && user.isNotBlank() && password.isNotEmpty()
        JxfwErrorGuidance(
            kind = state.lastErrorKind,
            raw = state.lastError,
            onRetry = submitLogin,
            retryEnabled = canSubmitLogin,
            onStartCaptcha = captcha::start,
            onPortalSelfCheck = {
                app.portalChecker.requestAutoCheckOnNextOpen()
                nav.push(Route.Reliability)
            },
            onOfflineImport =
                if (!returnToCaller) {
                    { nav.push(Route.Import(null)) }
                } else {
                    null
                },
        )
        Spacer(Modifier.height(4.dp))
        Button(
            enabled = canSubmitLogin,
            onClick = submitLogin,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MintProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
                    Text(state.progress ?: stringResource(R.string.jxfw_progress_login))
                }
            } else {
                Text(stringResource(if (returnToCaller) R.string.jxfw_card_bind_action else R.string.jxfw_login))
            }
        }
        Text(
            stringResource(R.string.jxfw_keystore_reassurance),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (!returnToCaller) {
            ExpressiveGroup {
                item {
                    NavRow(
                        title = stringResource(R.string.jxfw_notices_title),
                        subtitle = stringResource(R.string.jxfw_notices_entry_desc),
                        icon = Icons.Rounded.NotificationsNone,
                        trailing =
                            noticesState.activeUnreadIds.size
                                .takeIf { it > 0 }
                                ?.let { stringResource(R.string.jxfw_notices_unread_count, it) },
                        onClick = { nav.push(Route.JxfwNotices) },
                    )
                }
            }
        }
    }

    JxfwCaptchaRecoveryHost(captcha)
}

private data class LastSyncDiff(
    val before: Snapshot,
    val after: Snapshot,
    val report: SyncDiffReport,
    val semesterId: String?,
)

@Composable
private fun AccountPanel(
    state: JxfwState,
    noticesState: JxfwNoticesState,
    weeklyRefreshTrigger: Int,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val snap = liveSnapshot()
    val scope = rememberCoroutineScope()
    var showLogout by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val currentTerm = remember { app.jxfw.currentTerm() }
    val terms = remember(currentTerm, state.term) { app.jxfw.availableTerms(state.term) }
    var selectedTerm by remember(state.term) { mutableStateOf(state.term ?: currentTerm) }
    var pendingFullSync by remember { mutableStateOf(true) }
    var pendingForceReset by remember { mutableStateOf(false) }
    var lastSyncDiff by remember { mutableStateOf<LastSyncDiff?>(null) }

    /** 同步动作：完整同步、强制重置或每周增量同步，完成后直接在课表视图上叠加展示变更预览。 */
    suspend fun runSync(
        full: Boolean,
        forceReset: Boolean = false,
    ) {
        val beforeSnap = app.repo.snapshot.value
        try {
            val plan =
                if (full) {
                    app.jxfw.fullSync(selectedTerm, forceReset = forceReset)
                } else {
                    app.jxfw.weeklySync()
                }
            val outcome =
                resolveJxfwSyncOutcome(
                    beforeSnap = beforeSnap,
                    plan = plan,
                    full = full,
                    forceReset = forceReset,
                    resources = resources,
                    fallbackSkipMessage = app.jxfw.state.value.lastResult,
                )
            if (outcome.playSuccessFeedback) {
                actions.feedback(FeedbackEvent.SUCCESS)
            }
            if (plan != null && outcome.diffReport != null) {
                val afterSnap = beforeSnap.apply(plan.changeSet, plan.changeSet.createdAt)
                lastSyncDiff = LastSyncDiff(beforeSnap, afterSnap, outcome.diffReport, plan.targetSemesterId)
                app.advanced.stageSyncDiffPreview(beforeSnap, afterSnap, outcome.diffReport, semesterId = plan.targetSemesterId)
                outcome.toastMessage?.let(actions::toast)
                plan.targetSemesterId?.let { nav.pendingSemesterId = it }
                nav.tab = Tab.TIMETABLE
                nav.clearToRoot()
            } else {
                outcome.toastMessage?.let(actions::toast)
            }
        } catch (_: JxfwException) {
            // 错误已写入状态并显示
        }
    }

    val captcha =
        rememberJxfwCaptchaRecovery(
            username = state.username.orEmpty(),
            scope = scope,
            onRetry = { scope.launch { runSync(pendingFullSync, pendingForceReset) } },
        )

    var handledWeeklyRefreshTrigger by remember { mutableIntStateOf(weeklyRefreshTrigger) }
    LaunchedEffect(weeklyRefreshTrigger) {
        if (weeklyRefreshTrigger > handledWeeklyRefreshTrigger) {
            handledWeeklyRefreshTrigger = weeklyRefreshTrigger
            pendingFullSync = false
            pendingForceReset = false
            runSync(false)
        }
    }

    val scheme = MaterialTheme.colorScheme
    val campusTheme = LocalThemeScope.current.campus
    val heroBg = if (campusTheme) scheme.primaryContainer else scheme.surfaceContainerHigh
    val heroFg = if (campusTheme) scheme.onPrimaryContainer else scheme.onSurface
    ExpressiveHeroCard(containerColor = heroBg) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Sync, null, tint = heroFg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.jxfw_account_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = heroFg,
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoLine(stringResource(R.string.jxfw_account), state.username.orEmpty())
            state.term?.let { InfoLine(stringResource(R.string.jxfw_term), jxfwTermLabel(ctx, it)) }
            InfoLine(stringResource(R.string.jxfw_last_full), state.lastFullAt?.let(::jxfwStamp) ?: stringResource(R.string.jxfw_never))
            InfoLine(stringResource(R.string.jxfw_last_weekly), state.lastWeeklyAt?.let(::jxfwStamp) ?: stringResource(R.string.jxfw_never))
            val heroStatus =
                when {
                    state.busy -> JxfwHeroStatus.BUSY
                    state.lastResult != null -> JxfwHeroStatus.RESULT
                    else -> JxfwHeroStatus.IDLE
                }
            MintContentSwap(
                targetState = heroStatus,
                animateSize = true,
                label = "jxfw-hero-status",
            ) { status ->
                when (status) {
                    JxfwHeroStatus.BUSY -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = heroFg)
                                Text(state.progress.orEmpty(), style = MaterialTheme.typography.bodySmall, color = heroFg)
                            }
                            MintLinearProgressIndicator(Modifier.fillMaxWidth(), color = heroFg, trackColor = heroFg.copy(alpha = 0.2f))
                        }
                    }

                    JxfwHeroStatus.RESULT -> {
                        state.lastResult?.let { InfoLine(stringResource(R.string.jxfw_last_result), it) }
                    }

                    JxfwHeroStatus.IDLE -> {}
                }
            }
            JxfwErrorGuidance(
                kind = state.lastErrorKind,
                raw = state.lastError,
                onRetry = { scope.launch { runSync(pendingFullSync, pendingForceReset) } },
                retryEnabled = !state.busy,
                onStartCaptcha = captcha::start,
                captchaActionColor = heroFg,
                onPortalSelfCheck = {
                    app.portalChecker.requestAutoCheckOnNextOpen()
                    nav.push(Route.Reliability)
                },
                onOfflineImport = { nav.push(Route.Import(null)) },
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !state.busy,
                onClick = {
                    pendingFullSync = true
                    pendingForceReset = false
                    scope.launch { runSync(true) }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.jxfw_sync_full), maxLines = 1) }
            FilledTonalButton(
                enabled = !state.busy,
                onClick = {
                    pendingFullSync = false
                    pendingForceReset = false
                    scope.launch { runSync(false) }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurface,
                    ),
            ) { Text(stringResource(R.string.jxfw_sync_week), maxLines = 1) }
        }
    }

    var lastVisibleSyncDiff by remember { mutableStateOf<LastSyncDiff?>(null) }
    if (lastSyncDiff != null) {
        lastVisibleSyncDiff = lastSyncDiff
    }
    AnimatedVisibility(
        visible = lastSyncDiff != null,
        enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
        exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
    ) {
        val diff = lastVisibleSyncDiff ?: return@AnimatedVisibility
        MintCard(color = MintTheme.colors.bg(0).copy(alpha = 0.55f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.sync_diff_updated_banner_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MintTheme.colors.fg(0),
                    )
                    Text(
                        diff.report.notificationSummary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        app.advanced.stageSyncDiffPreview(diff.before, diff.after, diff.report, semesterId = diff.semesterId)
                        diff.semesterId?.let { nav.pendingSemesterId = it }
                        nav.tab = Tab.TIMETABLE
                        nav.clearToRoot()
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.sync_diff_view_action))
                }
            }
        }
    }

    ExpressiveGroup {
        item {
            NavRow(
                title = stringResource(R.string.grades_title),
                subtitle = stringResource(R.string.grades_jxfw_entry_desc),
                icon = Icons.Rounded.Grade,
                onClick = { nav.push(Route.Grades) },
            )
        }
        item {
            NavRow(
                title = stringResource(R.string.exams_title),
                subtitle = stringResource(R.string.exams_jxfw_entry_desc),
                icon = Icons.Rounded.Event,
                onClick = { nav.push(Route.Exams) },
            )
        }
        item {
            NavRow(
                title = stringResource(R.string.classroom_title),
                subtitle = stringResource(R.string.classroom_jxfw_entry_desc),
                icon = Icons.Rounded.MeetingRoom,
                onClick = { nav.push(Route.Classroom) },
            )
        }
        item {
            NavRow(
                title = stringResource(R.string.xk_title),
                subtitle = stringResource(R.string.xk_jxfw_entry_desc),
                icon = Icons.Rounded.Checklist,
                onClick = { nav.push(Route.CourseSelection) },
            )
        }
        item {
            NavRow(
                title = stringResource(R.string.eval_title),
                subtitle = stringResource(R.string.eval_jxfw_entry_desc),
                icon = Icons.Rounded.Edit,
                onClick = { nav.push(Route.Evaluation()) },
            )
        }
        item {
            NavRow(
                title = stringResource(R.string.jxfw_notices_title),
                subtitle = stringResource(R.string.jxfw_notices_entry_desc),
                icon = Icons.Rounded.NotificationsNone,
                trailing =
                    noticesState.activeUnreadIds.size
                        .takeIf { it > 0 }
                        ?.let { stringResource(R.string.jxfw_notices_unread_count, it) },
                onClick = { nav.push(Route.JxfwNotices) },
            )
        }
    }

    ExpressiveGroup(title = stringResource(R.string.jxfw_term_picker)) {
        item {
            val currentLabel = stringResource(R.string.jxfw_term_current)
            val syncedLabel = stringResource(R.string.jxfw_term_synced)
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                FlatOptionGroup(
                    options =
                        terms.map { code ->
                            val label = jxfwTermLabel(ctx, code)
                            val tags =
                                buildList {
                                    if (code == currentTerm) add(currentLabel)
                                    if (snap.semesterForTerm(code) != null) add(syncedLabel)
                                }
                            code to if (tags.isEmpty()) label else "$label · ${tags.joinToString(" · ")}"
                        },
                    selected = selectedTerm,
                    onSelect = { selectedTerm = it },
                )
            }
        }
    }

    ExpressiveGroup {
        item {
            SwitchRow(
                title = stringResource(R.string.jxfw_auto),
                checked = state.autoSync,
                onChange = { app.jxfw.setAutoSync(it) },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.jxfw_grade_auto),
                subtitle = stringResource(R.string.jxfw_grade_auto_desc),
                checked = state.autoGradeCheck,
                onChange = { app.jxfw.setAutoGradeCheck(it) },
            )
        }
        item {
            SwitchRow(
                title = stringResource(R.string.jxfw_notice_auto),
                subtitle = stringResource(R.string.jxfw_notice_auto_desc),
                checked = noticesState.enabled,
                onChange = { app.jxfw.setNoticeEnabled(it) },
            )
        }
        if (noticesState.enabled) {
            item {
                SwitchRow(
                    title = stringResource(R.string.jxfw_notice_public),
                    subtitle = stringResource(R.string.jxfw_notice_public_desc),
                    checked = noticesState.publicEnabled,
                    onChange = { app.jxfw.setNoticePublicEnabled(it) },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.jxfw_notice_internal),
                    subtitle = stringResource(R.string.jxfw_notice_internal_desc),
                    checked = noticesState.internalEnabled,
                    onChange = { app.jxfw.setNoticeInternalEnabled(it) },
                )
            }
        }
    }
    ExpressiveGroup {
        item {
            NavRow(
                title = stringResource(R.string.jxfw_reset_timetable),
                subtitle = stringResource(R.string.jxfw_reset_timetable_desc),
                icon = Icons.Rounded.RestartAlt,
                onClick = { if (!state.busy) showResetConfirm = true },
            )
        }
    }
    Text(
        stringResource(R.string.jxfw_keystore_reassurance),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    TextButton(onClick = { showLogout = true }) {
        Text(stringResource(R.string.jxfw_logout), color = MaterialTheme.colorScheme.error)
    }

    if (showResetConfirm) {
        ConfirmDialog(
            stringResource(R.string.jxfw_reset_timetable),
            stringResource(R.string.jxfw_reset_timetable_confirm),
            stringResource(R.string.jxfw_reset_timetable_action),
            onConfirm = {
                pendingFullSync = true
                pendingForceReset = true
                scope.launch { runSync(full = true, forceReset = true) }
            },
            onDismiss = { showResetConfirm = false },
            danger = true,
        )
    }

    if (showLogout) {
        ConfirmDialog(
            stringResource(R.string.jxfw_logout),
            stringResource(R.string.jxfw_logout_message),
            stringResource(R.string.jxfw_logout),
            onConfirm = { scope.launch { app.jxfw.logout() } },
            onDismiss = { showLogout = false },
            danger = true,
        )
    }

    JxfwCaptchaRecoveryHost(captcha)
}

/** 把教务学期代码（如 "202601"）格式化为「2026–2027 学年第一学期」。 */
internal fun jxfwTermLabel(
    ctx: Context,
    code: String,
): String {
    val year = code.take(4).toIntOrNull()
    val sem = code.drop(4).toIntOrNull()
    return when {
        year != null && sem == 1 -> ctx.getString(R.string.jxfw_term_first, year, year + 1)
        year != null && sem == 2 -> ctx.getString(R.string.jxfw_term_second, year, year + 1)
        else -> code
    }
}

@Composable
private fun InfoLine(
    label: String,
    value: String,
) {
    val fg = LocalContentColor.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.78f))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}
