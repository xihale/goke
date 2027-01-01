package app.goke.ui.screens

import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.calendar.SubscriptionRefreshOutcome
import app.goke.core.importer.Palette
import app.goke.core.subscription.CalendarSubscription
import app.goke.core.subscription.SubscriptionRefreshInterval
import app.goke.core.subscription.SubscriptionUrlValidator
import app.goke.core.subscription.UrlInvalidReason
import app.goke.core.subscription.UrlValidationResult
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ColorPicker
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCheck
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.TonalField
import app.goke.ui.components.isSubscriptionDraftDirty
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.Event
import app.goke.ui.icons.Sync
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 独立的「日历 URL 订阅」设置区块（与系统日历权限解耦）：
 * - 顶部区块标题 +「添加订阅」主色胶囊按钮；
 * - 分组圆角卡片展示各订阅源（色点、名称、刷新频率/上次同步时间/日程数或错误重试、可见开关）；
 * - 卡片底栏提供「刷新订阅」胶囊按钮与「只读时间轴叠加」说明。
 */
@Composable
internal fun CalendarSubscriptionSection() {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val state by app.calendarSubscriptions.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.calendarSubscriptions.ensureLoaded() } }

    var showAddSheet by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<CalendarSubscription?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.subscriptions.isEmpty()) {
            ExpressiveGroup(title = stringResource(R.string.cal_sub_section)) {
                item {
                    EmptyState(
                        title = stringResource(R.string.cal_sub_empty_title),
                        hint = stringResource(R.string.cal_sub_empty_desc),
                        icon = Icons.Rounded.Event,
                        actionLabel = stringResource(R.string.cal_sub_add_url),
                        onAction = { showAddSheet = true },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SectionLabel(
                    text = stringResource(R.string.cal_sub_section),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { showAddSheet = true },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.cal_sub_add_url),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            ExpressiveGroup {
                state.subscriptions.forEach { sub ->
                    item {
                        SubscriptionFeedRow(
                            sub = sub,
                            isRefreshing = sub.id in state.refreshingIds,
                            onClick = { editingSub = sub },
                            onToggle = { enabled ->
                                scope.launch {
                                    app.calendarSubscriptions.toggleEnabled(sub.id, enabled)
                                }
                            },
                            onRetry = {
                                scope.launch {
                                    when (app.calendarSubscriptions.refreshOne(sub.id)) {
                                        is SubscriptionRefreshOutcome.Updated,
                                        is SubscriptionRefreshOutcome.NotModified,
                                        -> actions.feedback(FeedbackEvent.SUCCESS)

                                        is SubscriptionRefreshOutcome.Failed,
                                        SubscriptionRefreshOutcome.Missing,
                                        -> Unit
                                    }
                                }
                            },
                        )
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val hasEnabled = state.subscriptions.any { it.enabled }
                        FilledTonalButton(
                            enabled = !state.isRefreshingAll && hasEnabled,
                            onClick = {
                                scope.launch {
                                    val res = app.calendarSubscriptions.refreshAll(dueOnly = false)
                                    val msg =
                                        if (res.hasFailures) {
                                            resources.getString(R.string.cal_sub_refreshed_with_err_toast, res.refreshedCount, res.failedCount)
                                        } else {
                                            actions.feedback(FeedbackEvent.SUCCESS)
                                            resources.getString(R.string.cal_sub_refreshed_toast, res.refreshedCount, res.notModifiedCount)
                                        }
                                    actions.toast(msg)
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            if (state.isRefreshingAll) {
                                MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.cal_sub_refresh_feeds),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.cal_sub_readonly_overlay),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        SubscriptionEditorSheet(
            initial = null,
            nextColorIndex = state.subscriptions.size % Palette.SIZE,
            onDismiss = { showAddSheet = false },
            onSaved = { showAddSheet = false },
        )
    }

    editingSub?.let { sub ->
        SubscriptionEditorSheet(
            initial = sub,
            nextColorIndex = sub.colorIndex,
            onDismiss = { editingSub = null },
            onSaved = { editingSub = null },
        )
    }
}

@Composable
private fun SubscriptionFeedRow(
    sub: CalendarSubscription,
    isRefreshing: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    val resources = LocalResources.current
    val colors = MintTheme.colors
    val dotColor =
        animateColorAsState(
            targetValue = if (sub.enabled) colors.fg(sub.colorIndex) else MaterialTheme.colorScheme.outline,
            animationSpec = MintTheme.effects(),
            label = "subscription-feed-dot-color",
        )

    Column(
        Modifier
            .fillMaxWidth()
            .mintClickable(role = Role.Button) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .drawBehind { drawCircle(dotColor.value) },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = sub.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatSubscriptionSubtitle(resources, sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedVisibility(
                visible = isRefreshing,
                enter = expandHorizontally(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkHorizontally(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "subscription-feed-refreshing",
            ) {
                MintProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            Switch( // ui-lint-ok: 拆分点击行，外层点击编辑订阅，开关独立切换启用状态
                checked = sub.enabled,
                onCheckedChange = onToggle,
            )
        }
        val errText = sub.lastError?.takeIf { it.isNotBlank() }
        var cachedErrText by remember(sub.id) { mutableStateOf(errText) }
        if (errText != null) {
            cachedErrText = errText
        }
        val showError = errText != null
        AnimatedVisibility(
            visible = showError,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            label = "subscription-feed-error",
        ) {
            val activeErr = cachedErrText
            if (activeErr != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = activeErr,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !isRefreshing && showError,
                        onClick = onRetry,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.error_banner_retry), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionEditorSheet(
    initial: CalendarSubscription?,
    nextColorIndex: Int,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val colors = MintTheme.colors

    val initialUrl = remember(initial?.id) { initial?.url.orEmpty() }
    val initialTitle = remember(initial?.id) { initial?.title.orEmpty() }
    val initialColorIndex = remember(initial?.id) { initial?.colorIndex ?: nextColorIndex }
    val initialInterval = remember(initial?.id) { initial?.refreshInterval ?: SubscriptionRefreshInterval.HOURS_12 }
    val initialAllowInsecureHttp = remember(initial?.id) { initial?.allowInsecureHttp ?: false }

    var url by remember(initial?.id) { mutableStateOf(initialUrl) }
    var title by remember(initial?.id) { mutableStateOf(initialTitle) }
    var colorIndex by remember(initial?.id) { mutableIntStateOf(initialColorIndex) }
    var interval by remember(initial?.id) { mutableStateOf(initialInterval) }
    var allowInsecureHttp by remember(initial?.id) { mutableStateOf(initialAllowInsecureHttp) }
    var saving by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var refreshFeedback by remember { mutableStateOf<RefreshInlineFeedback?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember(initial?.id) { mutableStateOf(false) }
    val busy = saving || refreshing

    val isHttpUrl = remember(url) { url.trim().startsWith("http://", ignoreCase = true) }
    val isDirty =
        !saving &&
            isSubscriptionDraftDirty(
                url = url,
                title = title,
                colorIndex = colorIndex,
                interval = interval,
                allowInsecureHttp = allowInsecureHttp,
                initialUrl = initialUrl,
                initialTitle = initialTitle,
                initialColorIndex = initialColorIndex,
                initialInterval = initialInterval,
                initialAllowInsecureHttp = initialAllowInsecureHttp,
            )

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(if (initial == null) R.string.cal_sub_sheet_add_title else R.string.cal_sub_sheet_edit_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            TonalField(
                label = stringResource(R.string.cal_sub_field_url),
                value = url,
                onChange = {
                    if (!busy) {
                        url = it
                        validationError = null
                        refreshFeedback = null
                        if (!it.trim().startsWith("http://", ignoreCase = true)) {
                            allowInsecureHttp = false
                        }
                    }
                },
                placeholder = stringResource(R.string.cal_sub_field_url_hint),
                singleLine = true,
                isError = validationError != null,
                supporting = validationError,
                modifier = Modifier.fillMaxWidth(),
            )

            AnimatedErrorBanner(
                visible = isHttpUrl,
                label = "cal-sub-http-warning",
            ) {
                MintErrorBanner(
                    message = stringResource(R.string.cal_sub_http_warning),
                    trailingAction = {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(role = Role.Checkbox) {
                                    allowInsecureHttp = !allowInsecureHttp
                                    validationError = null
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            MintCheck(
                                checked = allowInsecureHttp,
                                onChange = {
                                    allowInsecureHttp = it
                                    validationError = null
                                },
                                size = 18.dp,
                            )
                            Text(
                                text = stringResource(R.string.cal_sub_http_confirm_checkbox),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    },
                )
            }

            TonalField(
                label = stringResource(R.string.cal_sub_field_title),
                value = title,
                onChange = { if (!busy) title = it },
                placeholder = stringResource(R.string.cal_sub_field_title_hint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.cal_sub_field_color),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ColorPicker(
                    selected = colorIndex,
                    onSelect = { colorIndex = it },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.cal_sub_field_interval),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SegmentedPill(
                    options = SubscriptionRefreshInterval.entries.map { it to intervalLabel(resources, it) },
                    selected = interval,
                    onSelect = { interval = it },
                    enabled = !busy,
                )
            }

            var cachedFeedback by remember { mutableStateOf(refreshFeedback) }
            if (refreshFeedback != null) {
                cachedFeedback = refreshFeedback
            }
            AnimatedVisibility(
                visible = refreshFeedback != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "cal-sub-refresh-feedback",
            ) {
                val feedback = cachedFeedback ?: return@AnimatedVisibility
                Text(
                    text = feedback.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (feedback.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (initial != null) {
                    TextButton(
                        enabled = !busy,
                        onClick = { showDeleteConfirm = true },
                    ) {
                        Text(
                            text = stringResource(R.string.cal_sub_unsubscribe),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    FilledTonalButton(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                refreshing = true
                                refreshFeedback = null
                                val outcome = app.calendarSubscriptions.refreshOne(initial.id)
                                refreshing = false
                                when (outcome) {
                                    is SubscriptionRefreshOutcome.Updated -> {
                                        actions.feedback(FeedbackEvent.SUCCESS)
                                        refreshFeedback =
                                            RefreshInlineFeedback(
                                                message =
                                                    resources.getString(
                                                        R.string.cal_sub_refresh_inline_updated,
                                                        outcome.subscription.eventCount,
                                                    ),
                                                isError = false,
                                            )
                                    }

                                    is SubscriptionRefreshOutcome.NotModified -> {
                                        actions.feedback(FeedbackEvent.SUCCESS)
                                        refreshFeedback =
                                            RefreshInlineFeedback(
                                                message = resources.getString(R.string.cal_sub_refresh_inline_not_modified),
                                                isError = false,
                                            )
                                    }

                                    is SubscriptionRefreshOutcome.Failed -> {
                                        refreshFeedback =
                                            RefreshInlineFeedback(
                                                message = outcome.errorMessage,
                                                isError = true,
                                            )
                                    }

                                    SubscriptionRefreshOutcome.Missing -> {
                                        refreshFeedback =
                                            RefreshInlineFeedback(
                                                message = resources.getString(R.string.cal_sub_err_not_found),
                                                isError = true,
                                            )
                                    }
                                }
                            }
                        },
                    ) {
                        if (refreshing) {
                            MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.cal_sub_refresh_now))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = !busy,
                    onClick = {
                        when (val res = SubscriptionUrlValidator.validate(url, allowInsecureHttp = allowInsecureHttp)) {
                            is UrlValidationResult.Invalid -> {
                                validationError =
                                    when (res.reason) {
                                        UrlInvalidReason.EMPTY -> {
                                            resources.getString(R.string.cal_sub_err_url_empty)
                                        }

                                        UrlInvalidReason.UNSUPPORTED_SCHEME -> {
                                            resources.getString(R.string.cal_sub_err_url_scheme)
                                        }

                                        UrlInvalidReason.MALFORMED -> {
                                            resources.getString(R.string.cal_sub_err_url_invalid)
                                        }

                                        UrlInvalidReason.INSECURE_HTTP_REQUIRES_CONFIRMATION -> {
                                            resources.getString(R.string.cal_sub_err_http_confirm)
                                        }
                                    }
                            }

                            is UrlValidationResult.Valid -> {
                                scope.launch {
                                    saving = true
                                    val result =
                                        if (initial == null) {
                                            app.calendarSubscriptions.addSubscription(
                                                rawUrl = url,
                                                title = title,
                                                colorIndex = colorIndex,
                                                refreshInterval = interval,
                                                allowInsecureHttp = allowInsecureHttp,
                                            )
                                        } else {
                                            app.calendarSubscriptions.updateSubscription(
                                                id = initial.id,
                                                rawUrl = url,
                                                title = title,
                                                colorIndex = colorIndex,
                                                refreshInterval = interval,
                                                allowInsecureHttp = allowInsecureHttp,
                                            )
                                        }
                                    saving = false
                                    result
                                        .onSuccess { saveOutcome ->
                                            val fetchError = saveOutcome.refreshError
                                            if (fetchError != null) {
                                                actions.toast(
                                                    resources.getString(
                                                        if (initial == null) {
                                                            R.string.cal_sub_added_with_err_toast
                                                        } else {
                                                            R.string.cal_sub_saved_with_err_toast
                                                        },
                                                        fetchError,
                                                    ),
                                                )
                                            } else {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(
                                                    resources.getString(
                                                        if (initial == null) {
                                                            R.string.cal_sub_added_toast
                                                        } else {
                                                            R.string.cal_sub_saved_toast
                                                        },
                                                    ),
                                                )
                                            }
                                            onSaved()
                                        }.onFailure { err ->
                                            // ui-lint-ok: CalendarSubscriptionManager 已返回本地化校验与查找错误文案
                                            val rawMessage = err.message
                                            validationError =
                                                rawMessage?.takeIf { it.isNotBlank() }
                                                    ?: resources.getString(R.string.cal_sub_err_url_invalid)
                                        }
                                }
                            }
                        }
                    },
                ) {
                    if (saving) {
                        MintProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && initial != null) {
        ConfirmDialog(
            title = stringResource(R.string.cal_sub_unsubscribe),
            text = stringResource(R.string.cal_sub_unsubscribe_confirm, initial.title),
            confirm = stringResource(R.string.cal_sub_unsubscribe),
            danger = true,
            onConfirm = {
                scope.launch {
                    app.calendarSubscriptions.deleteSubscription(initial.id)
                    actions.feedback(FeedbackEvent.DELETE)
                    actions.toast(resources.getString(R.string.cal_sub_deleted_toast))
                    onSaved()
                }
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

private data class RefreshInlineFeedback(
    val message: String,
    val isError: Boolean,
)

private fun intervalLabel(
    resources: Resources,
    interval: SubscriptionRefreshInterval,
): String =
    when (interval) {
        SubscriptionRefreshInterval.HOURS_6 -> resources.getString(R.string.cal_sub_interval_6h)
        SubscriptionRefreshInterval.HOURS_12 -> resources.getString(R.string.cal_sub_interval_12h)
        SubscriptionRefreshInterval.HOURS_24 -> resources.getString(R.string.cal_sub_interval_24h)
        SubscriptionRefreshInterval.MANUAL -> resources.getString(R.string.cal_sub_interval_manual)
    }

private fun formatSubscriptionSubtitle(
    resources: Resources,
    sub: CalendarSubscription,
): String {
    val freqText = intervalLabel(resources, sub.refreshInterval)
    val syncText =
        sub.lastCheckedAt?.let { ts ->
            val deltaMin = ((System.currentTimeMillis() - ts) / 60_000L).coerceAtLeast(0L)
            when {
                deltaMin < 1L -> resources.getString(R.string.cal_sub_synced_just_now)
                deltaMin < 60L -> resources.getString(R.string.cal_sub_synced_min_ago, deltaMin.toInt())
                deltaMin < 24L * 60L -> resources.getString(R.string.cal_sub_synced_hour_ago, (deltaMin / 60L).toInt())
                else -> resources.getString(R.string.cal_sub_synced_day_ago, (deltaMin / (24L * 60L)).toInt())
            }
        } ?: resources.getString(R.string.cal_sub_not_synced)
    val tailText =
        if (!sub.enabled) {
            resources.getString(R.string.cal_sub_hidden)
        } else {
            resources.getString(R.string.cal_sub_events_count, sub.eventCount)
        }
    return "$freqText · $syncText · $tailText"
}
