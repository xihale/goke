package app.goke.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.data.FeedbackResult
import app.goke.data.Telemetry

private const val MAX_FEEDBACK_NOTE_CHARS = 500

/**
 * 轻量问题反馈抽屉：
 * - 备注上限 500 字，提交时自动脱敏并发往 PostHog `user_feedback` 事件；
 * - 提交成功后展示 8 位匿名短码，支持一键复制供排查对照；
 * - 当统计未开启或本地未配置 token 时提示用户先开启匿名统计。
 */
@Composable
internal fun FeedbackBottomSheet(
    telemetryEnabled: Boolean,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    var submittedCode by remember { mutableStateOf<String?>(null) }
    var codeCopied by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val copiedToast = stringResource(R.string.feedback_code_copied)
    val isDirty = isFeedbackDraftDirty(submittedCode = submittedCode, note = note)

    fun requestDismiss() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text =
                    stringResource(
                        if (submittedCode != null) R.string.feedback_success_title else R.string.feedback_sheet_title,
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            MintContentSwap(
                targetState = submittedCode,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                contentKey = { it != null },
                label = "feedback-sheet-body",
            ) { code ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (code != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.feedback_short_code_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = code,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    TextButton(
                                        onClick = {
                                            copyPlainText(ctx, "goke_feedback_code", code, copiedToast)
                                            codeCopied = true
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(
                                            stringResource(
                                                if (codeCopied) R.string.error_modal_copy_done else R.string.feedback_copy_code,
                                            ),
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.feedback_short_code_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.close))
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.feedback_sheet_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!telemetryEnabled) {
                            MintErrorBanner(
                                message = stringResource(R.string.feedback_disabled_hint),
                            )
                        }
                        TonalField(
                            label = "",
                            value = note,
                            onChange = { raw ->
                                note = if (raw.length > MAX_FEEDBACK_NOTE_CHARS) raw.take(MAX_FEEDBACK_NOTE_CHARS) else raw
                                errorRes = null
                            },
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                            enabled = telemetryEnabled,
                            placeholder = stringResource(R.string.feedback_note_placeholder),
                            isError = errorRes != null,
                            supporting = stringResource(R.string.feedback_note_count, note.length),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        errorRes?.let { res ->
                            Text(
                                text = stringResource(res),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        ) {
                            TextButton(
                                onClick = ::requestDismiss,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                            Button(
                                onClick = {
                                    when (val result = Telemetry.feedback(note)) {
                                        is FeedbackResult.Success -> {
                                            submittedCode = result.shortCode
                                            codeCopied = false
                                            errorRes = null
                                        }

                                        FeedbackResult.Disabled -> {
                                            errorRes = R.string.feedback_disabled_hint
                                        }

                                        FeedbackResult.EmptyNote -> {
                                            errorRes = R.string.feedback_empty_hint
                                        }
                                    }
                                },
                                enabled = telemetryEnabled && note.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.feedback_submit))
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
