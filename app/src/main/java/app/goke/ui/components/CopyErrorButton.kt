package app.goke.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.goke.BuildConfig
import app.goke.GokeApp
import app.goke.R
import app.goke.data.Telemetry
import app.goke.data.TelemetryFilters
import app.goke.ui.FeedbackEvent
import app.goke.ui.postToast

/**
 * 轻量复制诊断信息按钮：在业务错误横幅中一键复制脱敏后的错误摘要、上下文与最近面包屑。
 */
@Composable
internal fun CopyErrorButton(
    errorSummary: String,
    modifier: Modifier = Modifier,
    extraContext: Map<String, String> = emptyMap(),
    recentBreadcrumbs: List<String> = emptyList(),
    contentColor: Color = Color.Unspecified,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var copied by remember(errorSummary, extraContext) { mutableStateOf(false) }
    val copiedToast = stringResource(R.string.error_modal_copied)
    TextButton(
        onClick = {
            val crumbs = recentBreadcrumbs.ifEmpty { Telemetry.recentBreadcrumbs() }
            val payload =
                buildSanitizedErrorCopyPayload(
                    errorSummary = errorSummary,
                    extraContext = extraContext,
                    recentBreadcrumbs = crumbs,
                )
            copyPlainText(ctx, "goke_error_report", payload, copiedToast, view)
            copied = true
        },
        colors =
            if (contentColor != Color.Unspecified) {
                ButtonDefaults.textButtonColors(contentColor = contentColor)
            } else {
                ButtonDefaults.textButtonColors()
            },
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(stringResource(if (copied) R.string.error_modal_copy_done else R.string.error_modal_copy))
    }
}

internal fun buildSanitizedErrorCopyPayload(
    errorSummary: String,
    extraContext: Map<String, String> = emptyMap(),
    recentBreadcrumbs: List<String> = emptyList(),
): String {
    val abi =
        Build.SUPPORTED_ABIS
            ?.firstOrNull()
            .orEmpty()
            .ifBlank { "unknown" }
    val device =
        "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}"
            .trim()
            .ifBlank { "unknown" }
    val cleanError = TelemetryFilters.sanitizeDiagnosticValue(errorSummary)
    val extraLines =
        extraContext.entries.mapNotNull { (rawKey, rawVal) ->
            val key = rawKey.trim()
            if (key.isEmpty() || TelemetryFilters.isSensitiveContextKey(key)) return@mapNotNull null
            val cleanVal = TelemetryFilters.sanitizeDiagnosticValue(rawVal)
            if (cleanVal.isEmpty()) return@mapNotNull null
            key to cleanVal
        }
    val cleanCrumbs =
        TelemetryFilters
            .compactBreadcrumbs(recentBreadcrumbs)
            .map { TelemetryFilters.sanitizeDiagnosticValue(it) }
            .filter { it.isNotBlank() }

    return buildString {
        appendLine("=== Goke Error Report ===")
        appendLine("version=v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
        appendLine("device=$device ($abi)")
        appendLine("sdk=${Build.VERSION.SDK_INT} (Android ${Build.VERSION.RELEASE.orEmpty()})")
        appendLine("error=$cleanError")
        extraLines.forEach { (k, v) ->
            appendLine("$k=$v")
        }
        if (cleanCrumbs.isNotEmpty()) {
            appendLine()
            appendLine("=== Recent Breadcrumbs ===")
            cleanCrumbs.forEach { appendLine(it) }
        }
    }.trimEnd()
}

internal fun copyPlainText(
    ctx: Context,
    label: String,
    text: String,
    toastText: String,
    view: View? = null,
) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    (ctx.applicationContext as? GokeApp)?.feedback?.play(FeedbackEvent.SOFT_TICK, view)
    postToast(ctx, toastText)
}
