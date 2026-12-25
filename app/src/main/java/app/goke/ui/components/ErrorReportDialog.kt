package app.goke.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.data.ErrorReport
import app.goke.data.ErrorReporter
import app.goke.data.ErrorUploadResult
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val ERROR_LOG_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

/**
 * 异常堆栈诊断弹窗：展示异常摘要与完整堆栈，支持一键匿名上报生成识别码或复制到剪贴板。
 */
@Composable
fun ErrorReportDialog(
    report: ErrorReport,
    onDismiss: () -> Unit,
    onUpload: (suspend (ErrorReport) -> ErrorUploadResult)? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember(report.id) { mutableStateOf(false) }
    var codeCopied by remember(report.id) { mutableStateOf(false) }
    var uploading by remember(report.id) { mutableStateOf(false) }
    var uploadFailed by remember(report.id) { mutableStateOf(false) }
    var uploadedCode by remember(report.id, report.uploadedCode) { mutableStateOf(report.uploadedCode) }
    val copiedToast = stringResource(R.string.error_modal_copied)
    val codeCopiedToast = stringResource(R.string.error_modal_code_copied)

    MintAlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                stringResource(if (report.fatal) R.string.error_modal_title_crash else R.string.error_modal_title),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.error_modal_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uploadedCode.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.error_modal_upload_code_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SelectionContainer {
                                Text(
                                    text = uploadedCode,
                                    style =
                                        MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            TextButton(
                                onClick = {
                                    copyErrorText(ctx, uploadedCode, codeCopiedToast)
                                    codeCopied = true
                                },
                            ) {
                                Text(
                                    stringResource(
                                        if (codeCopied) R.string.error_modal_copy_done else R.string.error_modal_copy_code,
                                    ),
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.error_modal_upload_code_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                } else if (uploadFailed) {
                    Text(
                        stringResource(R.string.error_modal_upload_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .padding(12.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = report.detail,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        copyErrorText(ctx, report.detail, copiedToast)
                        copied = true
                    },
                ) {
                    Text(stringResource(if (copied) R.string.error_modal_copy_done else R.string.error_modal_copy))
                }
                if (onUpload != null && uploadedCode.isEmpty()) {
                    Button(
                        enabled = !uploading,
                        onClick = {
                            uploading = true
                            uploadFailed = false
                            scope.launch {
                                when (val res = onUpload(report)) {
                                    is ErrorUploadResult.Success -> {
                                        uploadedCode = res.code
                                        uploadFailed = false
                                    }

                                    ErrorUploadResult.Failed -> {
                                        uploadFailed = true
                                    }
                                }
                                uploading = false
                            }
                        },
                    ) {
                        if (uploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(stringResource(R.string.error_modal_upload))
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

/**
 * 历史异常记录列表弹窗（入口在「关于」页）：方便用户在错失实时弹窗后随时查看、一键匿名上报、复制或清理堆栈记录。
 */
@Composable
fun ErrorLogListDialog(
    reports: List<ErrorReport>,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    onUpload: (suspend (ErrorReport) -> ErrorUploadResult)? = null,
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val active = selectedId?.let { id -> reports.firstOrNull { it.id == id } }
    if (active != null) {
        ErrorReportDialog(
            report = active,
            onDismiss = { selectedId = null },
            onUpload = onUpload,
        )
        return
    }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = { Text(stringResource(R.string.error_log_title)) },
        text = {
            if (reports.isEmpty()) {
                Text(
                    stringResource(R.string.error_log_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    reports.forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .mintClickable(pressedScale = 0.98f, role = Role.Button) {
                                    selectedId = item.id
                                }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                val formattedTime =
                                    Instant
                                        .ofEpochMilli(item.timestampMs)
                                        .atZone(ZoneId.systemDefault())
                                        .format(ERROR_LOG_TIME_FORMATTER)
                                Text(
                                    text =
                                        if (item.uploadedCode.isNotEmpty()) {
                                            "${item.source} · $formattedTime · ${item.uploadedCode}"
                                        } else {
                                            "${item.source} · $formattedTime"
                                        },
                                    style = MaterialTheme.typography.labelMedium,
                                    color =
                                        if (item.fatal) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
        dismissButton =
            if (reports.isNotEmpty()) {
                {
                    TextButton(onClick = onClear) {
                        Text(stringResource(R.string.error_log_clear))
                    }
                }
            } else {
                null
            },
    )
}

@Composable
internal fun CopyErrorButton(
    errorSummary: String,
    reports: List<ErrorReport>,
    modifier: Modifier = Modifier,
    extraContext: Map<String, String> = emptyMap(),
    recentBreadcrumbs: List<String> = emptyList(),
    networkSummary: String? = null,
    reporter: ErrorReporter? = null,
    contentColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val ctx = LocalContext.current
    var copied by remember(errorSummary, reports.firstOrNull()?.id, extraContext) { mutableStateOf(false) }
    val copiedToast = stringResource(R.string.error_modal_copied)
    TextButton(
        onClick = {
            val crumbs = recentBreadcrumbs.ifEmpty { reporter?.recentBreadcrumbs().orEmpty() }
            val network = networkSummary ?: reporter?.networkSummary()
            val payload =
                ErrorReporter.buildCopyPayload(
                    errorSummary = errorSummary,
                    reports = reports,
                    extraContext = extraContext,
                    recentBreadcrumbs = crumbs,
                    networkSummary = network,
                    portalSummary = reporter?.latestPortalSummary(),
                )
            copyErrorText(ctx, payload, copiedToast)
            copied = true
        },
        colors =
            if (contentColor != androidx.compose.ui.graphics.Color.Unspecified) {
                androidx.compose.material3.ButtonDefaults
                    .textButtonColors(contentColor = contentColor)
            } else {
                androidx.compose.material3.ButtonDefaults
                    .textButtonColors()
            },
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(stringResource(if (copied) R.string.error_modal_copy_done else R.string.error_modal_copy))
    }
}

internal fun copyErrorText(
    ctx: Context,
    detail: String,
    toastText: String,
) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("goke_error_report", detail))
    Toast.makeText(ctx, toastText, Toast.LENGTH_SHORT).show()
}
