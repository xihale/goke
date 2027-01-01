package app.goke.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.calendar.CalendarSyncResult
import app.goke.calendar.LocalCalendarResult
import app.goke.calendar.SystemCalendarSync
import app.goke.core.sync.WebDavClient
import app.goke.sync.RemoteBackupsState
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.CopyErrorButton
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintCheck
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintClickable
import app.goke.ui.components.rememberCalendarPermissionRequester
import app.goke.ui.icons.ExpandMore
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SYNC_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")
private val REMOTE_BACKUP_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun syncStamp(ms: Long): String = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(SYNC_STAMP)

private fun formatRemoteBackupTimestamp(millis: Long): String =
    Instant
        .ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(REMOTE_BACKUP_TIME_FORMATTER)

/** 「同步设置」：WebDAV 加密云同步与系统日历双向同步统一设置页（从设置主页进入）。 */
@Composable
fun CalendarSyncScreen(onBack: () -> Unit) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val calState by app.calendarSync.state.collectAsStateWithLifecycle()
    val subState by app.calendarSubscriptions.state.collectAsStateWithLifecycle()
    val davState by app.webDavSync.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.calendarSubscriptions.ensureLoaded() } }

    MintScreen(
        title = stringResource(R.string.cal_sync_title),
        onBack = onBack,
        onRefresh = {
            scope.launch {
                val subRes = runCatching { app.calendarSubscriptions.refreshAll(dueOnly = false) }.getOrNull()
                val subHasFailures = subRes?.hasFailures == true
                if (davState.prefs.isConfigured) {
                    app.webDavSync.syncNow().onSuccess { outcome ->
                        if (!subHasFailures) {
                            actions.feedback(FeedbackEvent.SUCCESS)
                        }
                        actions.toast(
                            resources.getString(
                                R.string.webdav_sync_done_toast,
                                outcome.mergeResult.pulledCount,
                                outcome.mergeResult.pushedCount,
                            ),
                        )
                    }
                }
                if (calState.prefs.enabled && app.calendarSync.hasPermissions()) {
                    when (val calRes = app.calendarSync.syncNow()) {
                        is CalendarSyncResult.Synced -> {
                            if (subHasFailures) {
                                actions.toast(
                                    resources.getString(
                                        R.string.cal_sub_refreshed_with_err_toast,
                                        subRes.refreshedCount,
                                        subRes.failedCount,
                                    ),
                                )
                            } else {
                                actions.feedback(FeedbackEvent.SUCCESS)
                                actions.toast(resources.getString(R.string.cal_sync_done_toast, calRes.changedCount))
                            }
                        }

                        is CalendarSyncResult.Skipped,
                        is CalendarSyncResult.Failed,
                        -> {
                            if (subHasFailures) {
                                actions.toast(
                                    resources.getString(
                                        R.string.cal_sub_refreshed_with_err_toast,
                                        subRes.refreshedCount,
                                        subRes.failedCount,
                                    ),
                                )
                            }
                        }
                    }
                } else if (subRes != null) {
                    if (subHasFailures) {
                        actions.toast(
                            resources.getString(
                                R.string.cal_sub_refreshed_with_err_toast,
                                subRes.refreshedCount,
                                subRes.failedCount,
                            ),
                        )
                    } else {
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.toast(
                            resources.getString(
                                R.string.cal_sub_refreshed_toast,
                                subRes.refreshedCount,
                                subRes.notModifiedCount,
                            ),
                        )
                    }
                }
            }
        },
        isRefreshing = calState.syncing || subState.isRefreshingAll || davState.syncing,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            WebDavSyncSection()
            CalendarSubscriptionSection()
            SystemCalendarSection()
        }
    }
}

@Composable
private fun WebDavSyncSection() {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val state by app.webDavSync.state.collectAsStateWithLifecycle()

    var serverUrl by remember { mutableStateOf(state.prefs.serverUrl) }
    var username by remember { mutableStateOf(state.prefs.username) }
    var password by remember { mutableStateOf(app.webDavSync.storedPassword()) }
    var remotePath by remember { mutableStateOf(state.prefs.remotePath) }
    var passphrase by remember { mutableStateOf(app.webDavSync.storedPassphrase()) }
    var allowInsecureHttp by remember { mutableStateOf(state.prefs.allowInsecureHttp) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var pendingRestoreBackupFileName by remember { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    val statusText =
        when {
            state.syncing -> stringResource(R.string.webdav_syncing)
            state.attachmentSyncing -> stringResource(R.string.webdav_attachment_syncing)
            state.lastError != null || state.lastAttachmentSyncError != null -> stringResource(R.string.webdav_status_error)
            state.prefs.enabled && state.prefs.isConfigured -> stringResource(R.string.webdav_status_on)
            state.prefs.isConfigured -> stringResource(R.string.webdav_status_configured)
            else -> stringResource(R.string.webdav_status_off)
        }
    val statusColor =
        when {
            state.syncing || state.attachmentSyncing -> MaterialTheme.colorScheme.primary
            state.lastError != null || state.lastAttachmentSyncError != null -> MaterialTheme.colorScheme.error
            state.prefs.enabled && state.prefs.isConfigured -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val summarySubtitle =
        when {
            state.lastError != null -> state.lastError.orEmpty()
            state.lastAttachmentSyncError != null -> state.lastAttachmentSyncError.orEmpty()
            state.attachmentSyncSkippedNoPassphrase -> stringResource(R.string.webdav_attachment_skipped_no_passphrase_short)
            state.prefs.lastSyncAt != null -> stringResource(R.string.webdav_summary_last_sync, syncStamp(state.prefs.lastSyncAt!!))
            state.prefs.isConfigured -> state.prefs.serverUrl.ifBlank { stringResource(R.string.webdav_summary_configured_desc) }
            else -> stringResource(R.string.webdav_summary_unconfigured_desc)
        }

    LaunchedEffect(state.prefs.isConfigured) {
        if (!state.prefs.isConfigured) {
            serverUrl = ""
            username = ""
            password = ""
            remotePath = state.prefs.remotePath
            passphrase = ""
            allowInsecureHttp = false
        }
    }

    val shouldAutoLoadBackups =
        expanded && state.prefs.isConfigured && state.backupsState is RemoteBackupsState.Idle
    LaunchedEffect(shouldAutoLoadBackups) {
        if (shouldAutoLoadBackups) {
            scope.launch { app.webDavSync.refreshRemoteBackups() }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth()) {
            ExpressiveGroup(title = stringResource(R.string.webdav_section)) {
                item {
                    val chevronRotationState =
                        animateFloatAsState(
                            targetValue = if (expanded) 180f else 0f,
                            animationSpec = MintTheme.spec(),
                            label = "webdav-chevron-rotation",
                        )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .mintClickable(role = Role.Button) { expanded = !expanded }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = summarySubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state.syncing || state.attachmentSyncing) {
                            MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = stringResource(if (expanded) R.string.webdav_collapse_desc else R.string.webdav_expand_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer { rotationZ = chevronRotationState.value },
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                ExpressiveGroup(modifier = Modifier.padding(top = 2.dp)) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TonalField(
                                label = stringResource(R.string.webdav_server_url),
                                value = serverUrl,
                                onChange = { serverUrl = it },
                                placeholder = stringResource(R.string.webdav_server_url_placeholder),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TonalField(
                                label = stringResource(R.string.webdav_username),
                                value = username,
                                onChange = { username = it },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TonalField(
                                label = stringResource(R.string.webdav_password),
                                value = password,
                                onChange = { password = it },
                                secret = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TonalField(
                                label = stringResource(R.string.webdav_remote_path),
                                value = remotePath,
                                onChange = { remotePath = it },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TonalField(
                                label = stringResource(R.string.webdav_passphrase),
                                value = passphrase,
                                onChange = { passphrase = it },
                                secret = true,
                                supporting = stringResource(R.string.webdav_passphrase_hint),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item {
                        SwitchRow(
                            title = stringResource(R.string.webdav_allow_http),
                            subtitle = stringResource(R.string.webdav_allow_http_desc),
                            checked = allowInsecureHttp,
                            onChange = { allowInsecureHttp = it },
                        )
                    }
                    if (state.prefs.isConfigured || state.connectionVerified) {
                        item {
                            SwitchRow(
                                title = stringResource(R.string.webdav_enable_auto),
                                subtitle = stringResource(R.string.webdav_enable_auto_desc),
                                checked = state.prefs.enabled,
                                onChange = { enabled ->
                                    app.webDavSync.saveConfig(
                                        serverUrl = serverUrl,
                                        username = username,
                                        password = password,
                                        remotePath = remotePath,
                                        passphrase = passphrase,
                                        allowInsecureHttp = allowInsecureHttp,
                                        enabled = enabled,
                                    )
                                    if (enabled) {
                                        scope.launch { app.webDavSync.syncNow() }
                                    }
                                },
                            )
                        }
                    }
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(
                                    enabled = !state.testing && !state.syncing && serverUrl.isNotBlank(),
                                    onClick = {
                                        scope.launch {
                                            app.webDavSync
                                                .testConnection(
                                                    serverUrl = serverUrl,
                                                    username = username,
                                                    password = password,
                                                    remotePath = remotePath,
                                                    allowInsecureHttp = allowInsecureHttp,
                                                ).onSuccess {
                                                    actions.feedback(FeedbackEvent.SUCCESS)
                                                    actions.toast(resources.getString(R.string.webdav_test_success))
                                                }
                                        }
                                    },
                                ) {
                                    if (state.testing) {
                                        MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.webdav_testing))
                                    } else {
                                        Text(stringResource(R.string.webdav_test_connection))
                                    }
                                }

                                FilledTonalButton(
                                    enabled = !state.syncing && !state.testing && serverUrl.isNotBlank(),
                                    onClick = {
                                        app.webDavSync.saveConfig(
                                            serverUrl = serverUrl,
                                            username = username,
                                            password = password,
                                            remotePath = remotePath,
                                            passphrase = passphrase,
                                            allowInsecureHttp = allowInsecureHttp,
                                            enabled = state.prefs.enabled || state.connectionVerified,
                                        )
                                        scope.launch {
                                            app.webDavSync.syncNow().onSuccess { outcome ->
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(
                                                    resources.getString(
                                                        R.string.webdav_sync_done_toast,
                                                        outcome.mergeResult.pulledCount,
                                                        outcome.mergeResult.pushedCount,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    if (state.syncing) {
                                        MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.webdav_syncing))
                                    } else {
                                        Text(
                                            stringResource(
                                                if (state.prefs.isConfigured) R.string.sync_now else R.string.webdav_save_and_sync,
                                            ),
                                        )
                                    }
                                }
                            }

                            InfoLine(
                                stringResource(R.string.webdav_encryption_status),
                                stringResource(
                                    if (passphrase.isNotEmpty() || state.prefs.hasPassphrase) {
                                        R.string.webdav_encryption_on
                                    } else {
                                        R.string.webdav_encryption_off
                                    },
                                ),
                            )
                            val attachmentPausedNoPassphrase =
                                state.attachmentSyncSkippedNoPassphrase ||
                                    (state.prefs.isConfigured && !state.prefs.hasPassphrase && passphrase.isEmpty())
                            val attachmentStatusValue =
                                when {
                                    state.attachmentSyncing -> {
                                        stringResource(R.string.webdav_attachment_syncing)
                                    }

                                    attachmentPausedNoPassphrase -> {
                                        stringResource(R.string.webdav_attachment_paused_no_passphrase)
                                    }

                                    state.lastAttachmentSyncSummary != null -> {
                                        val s = state.lastAttachmentSyncSummary!!
                                        stringResource(
                                            R.string.webdav_attachment_sync_stats,
                                            s.uploaded,
                                            s.downloaded,
                                            s.deletedRemote,
                                        )
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            attachmentStatusValue?.let { statusVal ->
                                InfoLine(stringResource(R.string.webdav_attachment_status), statusVal)
                            }
                            if (attachmentPausedNoPassphrase) {
                                Text(
                                    text = stringResource(R.string.webdav_attachment_no_passphrase_notice),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            state.prefs.lastSyncAt?.let { ts ->
                                InfoLine(stringResource(R.string.sync_last), syncStamp(ts))
                                InfoLine(
                                    stringResource(R.string.webdav_last_result),
                                    stringResource(
                                        R.string.webdav_sync_stats,
                                        state.prefs.lastPulledCount,
                                        state.prefs.lastPushedCount,
                                        state.prefs.lastConflictCount,
                                    ),
                                )
                            }

                            var lastSyncError by remember { mutableStateOf(state.lastError) }
                            if (state.lastError != null) {
                                lastSyncError = state.lastError
                            }
                            AnimatedVisibility(
                                visible = state.lastError != null,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                val err = lastSyncError ?: return@AnimatedVisibility
                                val extraContext =
                                    remember(state.prefs.serverUrl, state.prefs.remotePath, state.prefs.hasPassphrase, err) {
                                        buildMap {
                                            put("source", "WebDavSync")
                                            put("remotePath", state.prefs.remotePath)
                                            put("encrypted", state.prefs.hasPassphrase.toString())
                                            put("raw", err)
                                        }
                                    }
                                MintErrorBanner(
                                    message = err,
                                    modifier = Modifier.padding(top = 4.dp),
                                    primaryActionLabel = stringResource(R.string.error_banner_retry),
                                    onPrimaryAction = {
                                        scope.launch {
                                            app.webDavSync.syncNow().onSuccess { outcome ->
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(
                                                    resources.getString(
                                                        R.string.webdav_sync_done_toast,
                                                        outcome.mergeResult.pulledCount,
                                                        outcome.mergeResult.pushedCount,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                    primaryActionEnabled = !state.syncing,
                                    trailingAction = {
                                        CopyErrorButton(
                                            errorSummary = err,
                                            extraContext = extraContext,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    },
                                )
                            }

                            var lastAttachmentError by remember { mutableStateOf(state.lastAttachmentSyncError) }
                            if (state.lastAttachmentSyncError != null) {
                                lastAttachmentError = state.lastAttachmentSyncError
                            }
                            AnimatedVisibility(
                                visible = state.lastAttachmentSyncError != null,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                            ) {
                                val attErr = lastAttachmentError ?: return@AnimatedVisibility
                                val extraContext =
                                    remember(state.prefs.serverUrl, state.prefs.remotePath, state.prefs.hasPassphrase, attErr) {
                                        buildMap {
                                            put("source", "WebDavAttachmentSync")
                                            put("remotePath", state.prefs.remotePath)
                                            put("encrypted", state.prefs.hasPassphrase.toString())
                                            put("raw", attErr)
                                        }
                                    }
                                MintErrorBanner(
                                    message = stringResource(R.string.webdav_attachment_error_prefix, attErr),
                                    modifier = Modifier.padding(top = 4.dp),
                                    primaryActionLabel = stringResource(R.string.error_banner_retry),
                                    onPrimaryAction = {
                                        scope.launch {
                                            app.webDavSync.syncAttachmentsNow(requireEnabled = false).onSuccess {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                            }
                                        }
                                    },
                                    primaryActionEnabled = !state.attachmentSyncing && !state.syncing,
                                    trailingAction = {
                                        CopyErrorButton(
                                            errorSummary = attErr,
                                            extraContext = extraContext,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    },
                                )
                            }

                            if (state.prefs.isConfigured) {
                                TextButton(
                                    onClick = { showDisconnectConfirm = true },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) {
                                    Text(stringResource(R.string.webdav_disconnect))
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = expanded && state.prefs.isConfigured,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
        ) {
            val backupsState = state.backupsState
            val isLoadingBackups = backupsState is RemoteBackupsState.Loading
            val isRestoringBackup = state.restoringBackupFileName != null
            ExpressiveGroup(title = stringResource(R.string.webdav_backups_section)) {
                item {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                enabled = !isLoadingBackups && !state.syncing,
                                onClick = { scope.launch { app.webDavSync.refreshRemoteBackups() } },
                            ) {
                                if (isLoadingBackups) {
                                    MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text(stringResource(R.string.webdav_backups_refresh))
                                }
                            }
                        }
                        var lastRestoreError by remember { mutableStateOf(state.lastBackupRestoreError) }
                        if (state.lastBackupRestoreError != null) {
                            lastRestoreError = state.lastBackupRestoreError
                        }
                        AnimatedVisibility(
                            visible = state.lastBackupRestoreError != null,
                            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                        ) {
                            val restoreErr = lastRestoreError ?: return@AnimatedVisibility
                            val extraContext =
                                remember(
                                    state.prefs.serverUrl,
                                    state.prefs.remotePath,
                                    state.prefs.hasPassphrase,
                                    restoreErr,
                                ) {
                                    buildMap {
                                        put("source", "WebDavBackupRestore")
                                        put("backupFileName", restoreErr.fileName)
                                        put("remotePath", state.prefs.remotePath)
                                        put("encrypted", state.prefs.hasPassphrase.toString())
                                        put("raw", restoreErr.message)
                                    }
                                }
                            MintErrorBanner(
                                message =
                                    stringResource(
                                        R.string.webdav_backup_restore_error_prefix,
                                        restoreErr.fileName,
                                        restoreErr.message,
                                    ),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                primaryActionLabel = stringResource(R.string.error_banner_retry),
                                onPrimaryAction = { pendingRestoreBackupFileName = restoreErr.fileName },
                                primaryActionEnabled = !state.syncing && !isRestoringBackup,
                                trailingAction = {
                                    CopyErrorButton(
                                        errorSummary = restoreErr.message,
                                        extraContext = extraContext,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                },
                            )
                        }
                    }
                }
                item {
                    MintContentSwap(
                        targetState = backupsState,
                        animateSize = true,
                        label = "webdav-backups-state",
                        contentKey = { active ->
                            when (active) {
                                RemoteBackupsState.Idle,
                                RemoteBackupsState.Loading,
                                -> "loading"

                                is RemoteBackupsState.Error -> "error:${active.message}"

                                is RemoteBackupsState.Loaded -> if (active.backups.isEmpty()) "empty" else "loaded"
                            }
                        },
                    ) { activeBackupsState ->
                        when (activeBackupsState) {
                            RemoteBackupsState.Idle,
                            RemoteBackupsState.Loading,
                            -> {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(
                                        stringResource(R.string.webdav_backups_loading),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            is RemoteBackupsState.Error -> {
                                val listErr = activeBackupsState.message
                                val extraContext =
                                    remember(
                                        state.prefs.serverUrl,
                                        state.prefs.remotePath,
                                        state.prefs.hasPassphrase,
                                        listErr,
                                    ) {
                                        buildMap {
                                            put("source", "WebDavBackupsList")
                                            put("remotePath", state.prefs.remotePath)
                                            put("encrypted", state.prefs.hasPassphrase.toString())
                                            put("raw", listErr)
                                        }
                                    }
                                MintErrorBanner(
                                    message = stringResource(R.string.webdav_backups_load_error_prefix, listErr),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    primaryActionLabel = stringResource(R.string.error_banner_retry),
                                    onPrimaryAction = { scope.launch { app.webDavSync.refreshRemoteBackups() } },
                                    primaryActionEnabled = !isLoadingBackups && !state.syncing,
                                    trailingAction = {
                                        CopyErrorButton(
                                            errorSummary = listErr,
                                            extraContext = extraContext,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    },
                                )
                            }

                            is RemoteBackupsState.Loaded -> {
                                if (activeBackupsState.backups.isEmpty()) {
                                    Text(
                                        stringResource(R.string.webdav_backups_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                    )
                                } else {
                                    val context = LocalContext.current
                                    Column(Modifier.fillMaxWidth()) {
                                        activeBackupsState.backups.forEach { backup ->
                                            val timeLabel =
                                                remember(backup.timestampMillis) {
                                                    backup.timestampMillis?.let(::formatRemoteBackupTimestamp)
                                                }
                                            val sizeLabel =
                                                remember(backup.sizeBytes, context) {
                                                    backup.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
                                                }
                                            val metaLabel =
                                                when {
                                                    timeLabel != null && sizeLabel != null -> {
                                                        stringResource(R.string.webdav_backup_meta, timeLabel, sizeLabel)
                                                    }

                                                    timeLabel != null -> {
                                                        timeLabel
                                                    }

                                                    sizeLabel != null -> {
                                                        sizeLabel
                                                    }

                                                    else -> {
                                                        null
                                                    }
                                                }
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = backup.fileName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    if (metaLabel != null) {
                                                        Text(
                                                            text = metaLabel,
                                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                TextButton(
                                                    enabled = !state.syncing && !isRestoringBackup,
                                                    onClick = { pendingRestoreBackupFileName = backup.fileName },
                                                ) {
                                                    if (state.restoringBackupFileName == backup.fileName) {
                                                        MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                                    } else {
                                                        Text(stringResource(R.string.webdav_backup_restore))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisconnectConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.webdav_disconnect_title),
            text = stringResource(R.string.webdav_disconnect_body),
            confirm = stringResource(R.string.webdav_disconnect_confirm),
            danger = true,
            onConfirm = {
                app.webDavSync.disconnect()
                actions.toast(resources.getString(R.string.webdav_disconnected_toast))
            },
            onDismiss = { showDisconnectConfirm = false },
        )
    }

    pendingRestoreBackupFileName?.let { target ->
        val loadedBackups = (state.backupsState as? RemoteBackupsState.Loaded)?.backups
        val targetTimestamp =
            remember(target, loadedBackups) {
                val ts =
                    loadedBackups?.firstOrNull { it.fileName == target }?.timestampMillis
                        ?: WebDavClient.parseBackupTimestampMillis(target)
                ts?.let(::formatRemoteBackupTimestamp)
            }
        ConfirmDialog(
            title = stringResource(R.string.webdav_backup_restore_title),
            text =
                if (targetTimestamp != null) {
                    stringResource(R.string.webdav_backup_restore_body_with_time, target, targetTimestamp)
                } else {
                    stringResource(R.string.webdav_backup_restore_body, target)
                },
            confirm = stringResource(R.string.webdav_backup_restore_confirm),
            danger = true,
            onConfirm = {
                scope.launch {
                    app.webDavSync.restoreRemoteBackup(target).onSuccess {
                        actions.feedback(FeedbackEvent.SUCCESS)
                        actions.toast(resources.getString(R.string.webdav_backup_restored_toast, target))
                    }
                }
            },
            onDismiss = { pendingRestoreBackupFileName = null },
        )
    }
}

@Composable
private fun SystemCalendarSection() {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val state by app.calendarSync.state.collectAsStateWithLifecycle()
    var hasPerm by remember { mutableStateOf(app.calendarSync.hasPermissions()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPerm = app.calendarSync.hasPermissions()
        if (hasPerm) scope.launch { app.calendarSync.refreshCalendars() }
    }
    LaunchedEffect(hasPerm) {
        if (hasPerm) app.calendarSync.refreshCalendars()
    }

    val requestCalendarPermissions =
        rememberCalendarPermissionRequester { granted ->
            hasPerm = granted
            if (granted) {
                scope.launch {
                    app.calendarSync.refreshCalendars()
                    app.calendarSync.setEnabled(true, app.uiActive.value)
                }
            }
        }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ExpressiveGroup(title = stringResource(R.string.cal_sync_section)) {
            if (!hasPerm) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.cal_sync_enable), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.cal_sync_enable_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(onClick = requestCalendarPermissions) {
                            Text(stringResource(R.string.cal_sync_grant))
                        }
                    }
                }
            } else {
                item {
                    SwitchRow(
                        title = stringResource(R.string.cal_sync_enable),
                        subtitle = stringResource(R.string.cal_sync_enable_desc),
                        checked = state.prefs.enabled,
                        onChange = { app.calendarSync.setEnabled(it, app.uiActive.value) },
                    )
                }
                if (state.prefs.enabled) {
                    item {
                        Column(Modifier.fillMaxWidth()) {
                            SwitchRow(
                                title = stringResource(R.string.cal_sync_courses),
                                subtitle = stringResource(R.string.cal_sync_courses_desc),
                                checked = state.prefs.exportCourses,
                                onChange = { app.calendarSync.setExportCourses(it) },
                            )
                            Text(
                                stringResource(R.string.cal_sync_duplicate_reminder_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            }
        }

        if (hasPerm && state.prefs.enabled) {
            ExpressiveGroup(title = stringResource(R.string.cal_sync_accounts)) {
                if (state.calendars.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.cal_sync_no_calendars),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                } else {
                    state.calendars.forEach { cal ->
                        item {
                            val checked = cal.id in state.prefs.selectedCalendarIds
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .mintClickable(role = Role.Checkbox) { app.calendarSync.toggleCalendar(cal.id) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MintCheck(
                                    checked = checked,
                                    onChange = { app.calendarSync.toggleCalendar(cal.id) },
                                    size = 20.dp,
                                )
                                Box(
                                    Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(cal.color or 0xFF000000.toInt())),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(cal.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (cal.accountName.isNotBlank() && cal.accountName != cal.displayName) {
                                        Text(
                                            cal.accountName,
                                            style = MaterialTheme.typography.bodySmall,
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
                item {
                    val hasLocalMint = state.calendars.any { it.accountName == SystemCalendarSync.LOCAL_ACCOUNT_NAME }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalButton(
                                enabled = !state.syncing && state.prefs.selectedCalendarIds.isNotEmpty(),
                                onClick = {
                                    scope.launch {
                                        when (val res = app.calendarSync.syncNow()) {
                                            is CalendarSyncResult.Synced -> {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(resources.getString(R.string.cal_sync_done_toast, res.changedCount))
                                            }

                                            is CalendarSyncResult.Skipped,
                                            is CalendarSyncResult.Failed,
                                            -> {
                                                // Error banner displays mapped failure; suppress success feedback.
                                            }
                                        }
                                    }
                                },
                            ) {
                                if (state.syncing) {
                                    MintProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text(stringResource(R.string.sync_now))
                                }
                            }
                            if (!hasLocalMint) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            when (app.calendarSync.ensureLocalCalendar()) {
                                                is LocalCalendarResult.Created,
                                                is LocalCalendarResult.AlreadyExists,
                                                -> {
                                                    actions.feedback(FeedbackEvent.SUCCESS)
                                                    actions.toast(resources.getString(R.string.cal_sync_local_created))
                                                }

                                                is LocalCalendarResult.Failed -> {
                                                    actions.toast(resources.getString(R.string.cal_sync_local_create_failed))
                                                }
                                            }
                                        }
                                    },
                                ) {
                                    Text(stringResource(R.string.cal_sync_create_local))
                                }
                            }
                        }

                        state.prefs.lastSyncAt?.let { ts ->
                            InfoLine(stringResource(R.string.sync_last), syncStamp(ts))
                        }
                        state.lastError?.let { err ->
                            val mappedMessage = ErrorMessageMapper.mapMessage(err)
                            val extraContext =
                                remember(state.prefs.enabled, state.prefs.exportCourses, state.prefs.selectedCalendarIds.size, err) {
                                    buildMap {
                                        put("source", "SystemCalendarSync")
                                        put("enabled", state.prefs.enabled.toString())
                                        put("exportCourses", state.prefs.exportCourses.toString())
                                        put(
                                            "selectedCalendars",
                                            state.prefs.selectedCalendarIds.size
                                                .toString(),
                                        )
                                        put("raw", err)
                                    }
                                }
                            MintErrorBanner(
                                message = mappedMessage,
                                modifier = Modifier.padding(top = 8.dp),
                                primaryActionLabel = stringResource(R.string.error_banner_retry),
                                onPrimaryAction = {
                                    scope.launch {
                                        when (val res = app.calendarSync.syncNow()) {
                                            is CalendarSyncResult.Synced -> {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                actions.toast(resources.getString(R.string.cal_sync_done_toast, res.changedCount))
                                            }

                                            is CalendarSyncResult.Skipped,
                                            is CalendarSyncResult.Failed,
                                            -> {
                                                // Error banner displays mapped failure; suppress success feedback.
                                            }
                                        }
                                    }
                                },
                                primaryActionEnabled = !state.syncing,
                                trailingAction = {
                                    CopyErrorButton(
                                        errorSummary = err,
                                        extraContext = extraContext,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(
    label: String,
    value: String,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), modifier = Modifier.padding(start = 16.dp))
    }
}
