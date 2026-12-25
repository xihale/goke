package app.goke.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.jxfw.JxfwNotice
import app.goke.core.jxfw.JxfwNoticeSource
import app.goke.jxfw.JxfwException
import app.goke.jxfw.JxfwNoticesState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.OnJxfwAuthReturn
import app.goke.ui.Route
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.JxfwCaptchaRecoveryHost
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.expressiveItemShape
import app.goke.ui.components.rememberJxfwCaptchaRecovery
import app.goke.ui.icons.NotificationsNone
import app.goke.ui.icons.OpenInNew
import kotlinx.coroutines.launch

/** 「教务通知」：极简只读列表展示教务处公开公告与站内消息，点击标记已读并在外部浏览器打开原文。 */
@Composable
fun JxfwNoticesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val jxfwState by app.jxfw.state.collectAsStateWithLifecycle()
    val state by app.jxfw.noticesState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { app.jxfw.hydrateNotices() }

    val onRefresh: () -> Unit = {
        scope.launch {
            app.jxfw.refreshNotices(notify = false).onSuccess {
                actions.feedback(FeedbackEvent.SUCCESS)
            }
        }
    }

    val captchaUsername = jxfwState.username?.trim().orEmpty()
    val captchaRecovery =
        rememberJxfwCaptchaRecovery(
            username = captchaUsername,
            onRetry = onRefresh,
        )
    val onStartCaptcha: (() -> Unit)? = if (captchaUsername.isNotEmpty()) captchaRecovery::start else null

    OnJxfwAuthReturn(nav = nav) {
        if (!state.busy) {
            onRefresh()
        }
    }

    JxfwNoticesContent(
        state = state,
        onBack = onBack,
        onRefresh = onRefresh,
        onOpenJxfw = { nav.push(Route.Jxfw(returnToCaller = true)) },
        onMarkAllRead = { app.jxfw.markAllNoticesRead() },
        onNoticeClick = { notice ->
            app.jxfw.markNoticeRead(notice.id)
            if (notice.url.isNotBlank()) {
                val opened =
                    runCatching {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, notice.url.toUri())
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.isSuccess
                if (!opened) {
                    actions.toast(ctx.getString(R.string.jxfw_notices_open_failed))
                }
            }
        },
        onStartCaptcha = onStartCaptcha,
    )

    JxfwCaptchaRecoveryHost(captchaRecovery)
}

private enum class NoticeFilter {
    ALL,
    INTERNAL,
    PUBLIC,
}

@Composable
internal fun JxfwNoticesContent(
    state: JxfwNoticesState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onMarkAllRead: () -> Unit,
    onNoticeClick: (JxfwNotice) -> Unit,
    onOpenJxfw: (() -> Unit)? = null,
    onStartCaptcha: (() -> Unit)? = null,
) {
    val defaultFilter =
        when {
            !state.publicEnabled && state.internalEnabled -> NoticeFilter.INTERNAL
            state.publicEnabled && !state.internalEnabled -> NoticeFilter.PUBLIC
            else -> NoticeFilter.ALL
        }
    var filter by remember(state.publicEnabled, state.internalEnabled) { mutableStateOf(defaultFilter) }
    val activeUnreadIds = state.activeUnreadIds
    val filterOptions =
        listOf(
            NoticeFilter.ALL to stringResource(R.string.jxfw_notices_filter_all),
            NoticeFilter.INTERNAL to stringResource(R.string.jxfw_notices_filter_internal),
            NoticeFilter.PUBLIC to stringResource(R.string.jxfw_notices_filter_public),
        )
    val selectedSourceDisabled =
        when (filter) {
            NoticeFilter.ALL -> !state.publicEnabled && !state.internalEnabled
            NoticeFilter.INTERNAL -> !state.internalEnabled
            NoticeFilter.PUBLIC -> !state.publicEnabled
        }
    val visibleNotices =
        if (selectedSourceDisabled) {
            emptyList()
        } else {
            when (filter) {
                NoticeFilter.ALL -> state.notices.filter { state.isSourceEnabled(it.source) }
                NoticeFilter.INTERNAL -> state.notices.filter { it.source == JxfwNoticeSource.INTERNAL }
                NoticeFilter.PUBLIC -> state.notices.filter { it.source == JxfwNoticeSource.PUBLIC }
            }
        }

    MintScreen(
        title = stringResource(R.string.jxfw_notices_title),
        onBack = onBack,
        actions = {
            if (activeUnreadIds.isNotEmpty()) {
                TextButton(onClick = onMarkAllRead) {
                    Text(stringResource(R.string.jxfw_notices_mark_all_read))
                }
            }
            IconButton(
                enabled = !state.busy && (state.publicEnabled || state.internalEnabled),
                onClick = onRefresh,
            ) {
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.jxfw_notices_refresh),
                    )
                }
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SegmentedPill(
                options = filterOptions,
                selected = filter,
                onSelect = { filter = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (visibleNotices.isEmpty() && !state.busy) {
                val emptyTitle =
                    when {
                        selectedSourceDisabled && filter == NoticeFilter.PUBLIC -> stringResource(R.string.jxfw_notices_disabled_public)
                        selectedSourceDisabled && filter == NoticeFilter.INTERNAL -> stringResource(R.string.jxfw_notices_disabled_internal)
                        selectedSourceDisabled -> stringResource(R.string.jxfw_notices_disabled_all)
                        filter == NoticeFilter.INTERNAL -> stringResource(R.string.jxfw_notices_empty_internal)
                        filter == NoticeFilter.PUBLIC -> stringResource(R.string.jxfw_notices_empty_public)
                        else -> stringResource(R.string.jxfw_notices_empty)
                    }
                val emptyHint =
                    when {
                        selectedSourceDisabled -> stringResource(R.string.jxfw_notices_disabled_hint)
                        filter == NoticeFilter.INTERNAL -> stringResource(R.string.jxfw_notices_empty_internal_hint)
                        else -> stringResource(R.string.jxfw_notices_empty_hint)
                    }
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.lastError != null) {
                        JxfwNoticesErrorBanner(
                            state = state,
                            onRetry = onRefresh,
                            onOpenJxfw = onOpenJxfw,
                            onStartCaptcha = onStartCaptcha,
                        )
                    }
                    EmptyState(
                        title = emptyTitle,
                        hint = emptyHint,
                        icon = Icons.Rounded.NotificationsNone,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (state.fetchedAt != null || state.lastError != null) {
                    item(key = "meta") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.fetchedAt?.let { ts ->
                                Text(
                                    text = stringResource(R.string.jxfw_notices_last_fetched, jxfwStamp(ts)),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (state.lastError != null) {
                                JxfwNoticesErrorBanner(
                                    state = state,
                                    onRetry = onRefresh,
                                    onOpenJxfw = onOpenJxfw,
                                    onStartCaptcha = onStartCaptcha,
                                )
                            }
                        }
                    }
                }

                itemsIndexed(visibleNotices, key = { _, notice -> notice.id }) { idx, notice ->
                    val unread = notice.id in activeUnreadIds
                    NoticeRow(
                        notice = notice,
                        unread = unread,
                        shape = expressiveItemShape(idx, visibleNotices.size),
                        onClick = { onNoticeClick(notice) },
                    )
                }
            }
        }
    }
}

@Composable
private fun JxfwNoticesErrorBanner(
    state: JxfwNoticesState,
    onRetry: () -> Unit,
    onOpenJxfw: (() -> Unit)?,
    onStartCaptcha: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val kind = state.lastErrorKind
    val raw = state.lastError
    val message = ErrorMessageMapper.mapJxfwMessage(kind, raw)
    val needsRelogin = onOpenJxfw != null && ErrorMessageMapper.suggestsRelogin(raw, kind)
    val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(raw, kind)
    val isUnexpected =
        kind == null ||
            kind == JxfwException.Kind.NETWORK ||
            kind == JxfwException.Kind.PROTOCOL ||
            kind == JxfwException.Kind.OTHER
    val reports by app.errors.reports.collectAsStateWithLifecycle()
    val host = app.jxfw.portalHost
    val extraContext =
        remember(kind, raw, host) {
            buildMap {
                put("source", "JxfwNotices")
                kind?.name?.let { put("kind", it) }
                if (host.isNotBlank()) put("portal", host)
                if (!raw.isNullOrBlank()) put("raw", raw)
            }
        }
    MintErrorBanner(
        message = message,
        primaryActionLabel = stringResource(R.string.error_banner_retry),
        onPrimaryAction = onRetry,
        primaryActionEnabled = !state.busy && (state.publicEnabled || state.internalEnabled),
        secondaryActionLabel = if (needsRelogin) stringResource(R.string.error_banner_relogin) else null,
        onSecondaryAction = if (needsRelogin) onOpenJxfw else null,
        onPortalSelfCheck =
            if (suggestsSelfCheck) {
                {
                    app.portalChecker.requestAutoCheckOnNextOpen()
                    nav.push(Route.Reliability)
                }
            } else {
                null
            },
        trailingAction = {
            if (kind == JxfwException.Kind.CAPTCHA && onStartCaptcha != null) {
                TextButton(
                    onClick = onStartCaptcha,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) {
                    Text(stringResource(R.string.jxfw_captcha_action))
                }
            }
            if (kind == JxfwException.Kind.SMS && host.isNotBlank()) {
                val ctx = LocalContext.current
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
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) {
                    Text(host.removePrefix("https://"))
                }
            }
            if (isUnexpected && !raw.isNullOrBlank()) {
                CopyErrorButton(
                    errorSummary = raw,
                    reports = reports,
                    extraContext = extraContext,
                    reporter = app.errors,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
    )
}

@Composable
private fun NoticeRow(
    notice: JxfwNotice,
    unread: Boolean,
    shape: Shape,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    MintCard(
        shape = shape,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            if (unread) {
                Box(
                    modifier =
                        Modifier
                            .padding(top = 8.dp, end = 10.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(scheme.primary),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val isInternal = notice.source == JxfwNoticeSource.INTERNAL
                    Text(
                        text =
                            stringResource(
                                if (isInternal) R.string.jxfw_notices_internal_tag else R.string.jxfw_notices_public_tag,
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (isInternal) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(if (isInternal) scheme.secondaryContainer else scheme.surfaceContainerHigh)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    if (notice.date.isNotBlank()) {
                        Text(
                            text = notice.date,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (notice.url.isNotBlank()) {
                        Spacer(Modifier.weight(1f))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}
