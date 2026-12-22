package app.goke.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.GokeApp
import app.goke.R
import app.goke.core.agenda.SyncDiffReport
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.apply
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.core.model.Snapshot
import app.goke.debug.DebugHooks
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwNoticesState
import app.goke.jxfw.JxfwState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.ExpressiveHeroCard
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SliderCaptchaSheet
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.icons.Checklist
import app.goke.ui.icons.Event
import app.goke.ui.icons.Grade
import app.goke.ui.icons.MeetingRoom
import app.goke.ui.icons.NotificationsNone
import app.goke.ui.icons.OpenInNew
import app.goke.ui.icons.RestartAlt
import app.goke.ui.icons.Sync
import app.goke.ui.theme.LocalThemeScope
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

internal fun jxfwStamp(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(STAMP)

/** 「教务系统」：登录学校教务 → 自动导入课表 / 考试，每周日晚增量同步。 */
@Composable
fun JxfwScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val state by app.jxfw.state.collectAsState()
    val noticesState by app.jxfw.noticesState.collectAsState()
    MintScreen(title = stringResource(R.string.jxfw_title), onBack = onBack) {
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
            if (!app.jxfw.isSupported && !state.loggedIn) {
                MintCard {
                    Text(
                        stringResource(R.string.adapter_unavailable_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.loggedIn) AccountPanel(state, noticesState) else LoginPanel(state, noticesState)
        }
    }
}

@Composable
internal fun jxfwErrorText(
    kind: JxfwException.Kind?,
    raw: String?,
): String? =
    when (kind) {
        null -> raw
        JxfwException.Kind.CREDENTIALS -> stringResource(R.string.jxfw_err_credentials)
        JxfwException.Kind.CAPTCHA -> stringResource(R.string.jxfw_err_captcha)
        JxfwException.Kind.SMS -> stringResource(R.string.jxfw_err_sms)
        JxfwException.Kind.BLOCKED -> stringResource(R.string.jxfw_err_blocked)
        JxfwException.Kind.NETWORK -> raw?.takeIf { it.isNotBlank() } ?: stringResource(R.string.jxfw_err_network)
        JxfwException.Kind.UNSUPPORTED -> stringResource(R.string.jxfw_err_unsupported)
        else -> raw
    }

@Composable
internal fun JxfwErrorGuidance(
    kind: JxfwException.Kind?,
    raw: String?,
) {
    val msg = jxfwErrorText(kind, raw) ?: return
    val ctx = LocalContext.current
    val app = LocalApp.current
    val isUnexpected =
        kind == null ||
            kind == JxfwException.Kind.NETWORK ||
            kind == JxfwException.Kind.PROTOCOL ||
            kind == JxfwException.Kind.OTHER
    val host = app.jxfw.portalHost
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (isUnexpected) {
            SelectionContainer {
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            val reports by app.errors.reports.collectAsState()
            val extraContext =
                remember(kind, raw, host) {
                    buildMap {
                        put("source", "Jxfw")
                        kind?.name?.let { put("kind", it) }
                        if (host.isNotBlank()) put("portal", host)
                        if (!raw.isNullOrBlank()) put("raw", raw)
                    }
                }
            CopyErrorButton(
                errorSummary = msg,
                reports = reports,
                extraContext = extraContext,
                reporter = app.errors,
            )
        } else {
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if ((kind == JxfwException.Kind.CAPTCHA || kind == JxfwException.Kind.SMS) && host.isNotBlank()) {
            TextButton(
                onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(host))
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

/**
 * 统一认证滑块验证码会话：封装「准备挑战 → 用户拖动 → 提交校验 → 失败换图」。
 *
 * 一次挑战只能校验一次，[submit] 失败后须重新 [prepare] 换新图；
 * 校验通过后由调用方继续（登录或重试同步）。
 */
private class JxfwCaptchaSession(
    private val app: GokeApp,
    private val ctx: Context,
) {
    /** 抽屉是否打开。 */
    var visible by mutableStateOf(false)

    /** 当前挑战图；null 表示尚未取到或服务端判定无需验证码。 */
    var challenge by mutableStateOf<JxfwSliderChallenge?>(null)

    /** 正在准备挑战图。 */
    var loading by mutableStateOf(false)

    /** 正在提交拖动轨迹校验。 */
    var verifying by mutableStateOf(false)

    /** 抽屉内展示的错误文案。 */
    var error by mutableStateOf<String?>(null)

    /**
     * 探测是否需要验证码：成功且有挑战时填入 [challenge]，null 表示无需验证码；
     * 失败写入 [error]（调用方决定降级策略）。
     */
    suspend fun prepare(username: String): Result<JxfwSliderChallenge?> {
        val result = callPrepare(username)
        challenge = result.getOrNull()
        if (result.isFailure) {
            error = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.jxfw_err_network)
        }
        return result
    }

    /**
     * 提交拖动轨迹：通过则关闭抽屉并返回 true；失败写入 [error] 并换一张新挑战图。
     */
    suspend fun submit(
        username: String,
        canvasLength: Int,
        moveLength: Int,
        tracks: List<JxfwSliderTrack>,
    ): Boolean {
        val result = callVerify(canvasLength, moveLength, tracks)
        val failure = result.exceptionOrNull()
        if (failure == null && result.getOrNull() == true) {
            challenge = null
            visible = false
            return true
        }
        error =
            if (failure != null) {
                failure.message?.takeIf { it.isNotBlank() } ?: ctx.getString(R.string.jxfw_err_network)
            } else {
                ctx.getString(R.string.jxfw_captcha_failed)
            }
        prepare(username)
        return false
    }

    /** 关闭抽屉并丢弃当前挑战。 */
    fun dismiss() {
        visible = false
        challenge = null
        error = null
    }

    private suspend fun callPrepare(username: String): Result<JxfwSliderChallenge?> {
        loading = true
        return try {
            app.jxfw.prepareLoginCaptcha(username)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            loading = false
        }
    }

    private suspend fun callVerify(
        canvasLength: Int,
        moveLength: Int,
        tracks: List<JxfwSliderTrack>,
    ): Result<Boolean> {
        verifying = true
        return try {
            app.jxfw.verifyLoginCaptcha(canvasLength, moveLength, tracks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            verifying = false
        }
    }
}

@Composable
private fun LoginPanel(
    state: JxfwState,
    noticesState: JxfwNoticesState,
) {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var localBusy by remember { mutableStateOf(false) }
    val busy = localBusy || state.busy
    val captcha = remember { JxfwCaptchaSession(app, ctx) }

    /** 真正的登录动作：验证码通过或无需验证码时调用。 */
    suspend fun runLogin() {
        try {
            app.jxfw.login(user.trim(), password)
            password = ""
            actions.feedback(FeedbackEvent.SUCCESS)
        } catch (_: JxfwException) {
            // 错误已写入状态并显示
        }
    }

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
        JxfwErrorGuidance(state.lastErrorKind, state.lastError)
        Spacer(Modifier.height(4.dp))
        Button(
            enabled = !busy && !captcha.visible && user.isNotBlank() && password.isNotEmpty(),
            onClick = {
                localBusy = true
                app.scope.launch {
                    try {
                        captcha.error = null
                        val prepared = captcha.prepare(user.trim())
                        if (prepared.getOrNull() == null) {
                            // 无需验证码（或准备失败降级）：直接登录，保持今天的行为
                            captcha.visible = false
                            runLogin()
                        } else {
                            captcha.visible = true
                        }
                    } finally {
                        localBusy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            if (busy) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
                    Text(state.progress ?: stringResource(R.string.jxfw_progress_login))
                }
            } else {
                Text(stringResource(R.string.jxfw_login))
            }
        }
        Text(
            stringResource(R.string.jxfw_keystore_reassurance),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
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

    if (captcha.visible) {
        SliderCaptchaSheet(
            challenge = captcha.challenge,
            loading = captcha.loading,
            verifying = captcha.verifying,
            error = captcha.error,
            onSubmit = { canvasLength, moveLength, tracks ->
                if (captcha.verifying) return@SliderCaptchaSheet
                app.scope.launch {
                    val ok = captcha.submit(user.trim(), canvasLength, moveLength, tracks)
                    if (ok) {
                        localBusy = true
                        try {
                            runLogin()
                        } finally {
                            localBusy = false
                        }
                    }
                }
            },
            onRefresh = {
                if (captcha.loading) return@SliderCaptchaSheet
                captcha.error = null
                app.scope.launch { captcha.prepare(user.trim()) }
            },
            onDismiss = { captcha.dismiss() },
        )
    }
}

@Composable
private fun AccountPanel(
    state: JxfwState,
    noticesState: JxfwNoticesState,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var showLogout by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val currentTerm = remember { app.jxfw.currentTerm() }
    val terms = remember(currentTerm, state.term) { app.jxfw.availableTerms(state.term) }
    var selectedTerm by remember(state.term) { mutableStateOf(state.term ?: currentTerm) }
    val captcha = remember { JxfwCaptchaSession(app, ctx) }
    var pendingFullSync by remember { mutableStateOf(true) }
    var pendingForceReset by remember { mutableStateOf(false) }
    var lastSyncDiff by remember { mutableStateOf<Triple<Snapshot, Snapshot, SyncDiffReport>?>(null) }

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
            actions.feedback(FeedbackEvent.SUCCESS)
            val report = plan?.takeIf { !it.isNoop }?.let { TimetableDiff.fromChangeSet(beforeSnap, it.changeSet) }
            if (plan != null && report != null && !report.isEmpty) {
                val afterSnap = beforeSnap.apply(plan.changeSet, plan.changeSet.createdAt)
                lastSyncDiff = Triple(beforeSnap, afterSnap, report)
                app.advanced.stageSyncDiffPreview(beforeSnap, afterSnap, report)
                actions.toast(
                    if (forceReset) {
                        ctx.getString(R.string.jxfw_reset_done_toast)
                    } else {
                        ctx.getString(R.string.sync_diff_done_toast, report.notificationSummary())
                    },
                )
                nav.tab = Tab.TIMETABLE
                nav.clearToRoot()
            } else if (forceReset) {
                actions.toast(ctx.getString(R.string.jxfw_reset_done_toast))
            } else if (full) {
                actions.toast(ctx.getString(R.string.jxfw_done_toast))
            }
        } catch (_: JxfwException) {
            // 错误已写入状态并显示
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
            if (state.busy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = heroFg)
                        Text(state.progress.orEmpty(), style = MaterialTheme.typography.bodySmall, color = heroFg)
                    }
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = heroFg, trackColor = heroFg.copy(alpha = 0.2f))
                }
            } else {
                state.lastResult?.let { InfoLine(stringResource(R.string.jxfw_last_result), it) }
            }
            JxfwErrorGuidance(state.lastErrorKind, state.lastError)
            if (state.lastErrorKind == JxfwException.Kind.CAPTCHA) {
                TextButton(
                    onClick = {
                        captcha.visible = true
                        captcha.error = null
                        scope.launch {
                            val prepared = captcha.prepare(state.username.orEmpty())
                            if (prepared.isSuccess && prepared.getOrNull() == null) {
                                // 服务端此刻不再要求验证码，直接重试上一次的同步
                                captcha.visible = false
                                runSync(pendingFullSync, pendingForceReset)
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = heroFg),
                ) {
                    Text(stringResource(R.string.jxfw_captcha_action))
                }
            }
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

    lastSyncDiff?.let { (beforeSnap, afterSnap, report) ->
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
                        report.notificationSummary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        app.advanced.stageSyncDiffPreview(beforeSnap, afterSnap, report)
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
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                FlatOptionGroup(
                    options =
                        terms.map { code ->
                            val label = jxfwTermLabel(ctx, code)
                            code to if (code == currentTerm) "$label · $currentLabel" else label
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

    if (captcha.visible) {
        SliderCaptchaSheet(
            challenge = captcha.challenge,
            loading = captcha.loading,
            verifying = captcha.verifying,
            error = captcha.error,
            onSubmit = { canvasLength, moveLength, tracks ->
                if (captcha.verifying) return@SliderCaptchaSheet
                scope.launch {
                    val ok = captcha.submit(state.username.orEmpty(), canvasLength, moveLength, tracks)
                    if (ok) runSync(pendingFullSync, pendingForceReset)
                }
            },
            onRefresh = {
                if (captcha.loading) return@SliderCaptchaSheet
                captcha.error = null
                scope.launch { captcha.prepare(state.username.orEmpty()) }
            },
            onDismiss = { captcha.dismiss() },
        )
    }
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
