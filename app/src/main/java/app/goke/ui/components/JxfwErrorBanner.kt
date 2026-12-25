package app.goke.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp

/** 教务页面共享错误横幅：统一映射教务错误文案、重登引导、验证码/短信恢复入口与诊断复制按钮。 */
@Composable
internal fun JxfwErrorBanner(
    error: String?,
    errorKind: JxfwException.Kind?,
    source: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String = stringResource(R.string.error_banner_retry),
    retryEnabled: Boolean = true,
    onOpenJxfw: (() -> Unit)? = null,
    reloginLabel: String = stringResource(R.string.error_banner_relogin),
    onStartCaptcha: (() -> Unit)? = null,
) {
    val app = LocalApp.current
    val message = ErrorMessageMapper.mapJxfwMessage(errorKind, error)
    val needsRelogin = onOpenJxfw != null && ErrorMessageMapper.suggestsRelogin(error, errorKind)
    val isUnexpected =
        errorKind == null ||
            errorKind == JxfwException.Kind.NETWORK ||
            errorKind == JxfwException.Kind.PROTOCOL ||
            errorKind == JxfwException.Kind.OTHER
    val reports by app.errors.reports.collectAsStateWithLifecycle()
    val host = app.jxfw.portalHost
    val extraContext =
        remember(source, errorKind, error, host) {
            buildMap {
                put("source", source)
                errorKind?.name?.let { put("kind", it) }
                if (host.isNotBlank()) put("portal", host)
                if (!error.isNullOrBlank()) put("raw", error)
            }
        }
    MintErrorBanner(
        message = message,
        modifier = modifier,
        primaryActionLabel = retryLabel,
        onPrimaryAction = onRetry,
        primaryActionEnabled = retryEnabled,
        secondaryActionLabel = if (needsRelogin) reloginLabel else null,
        onSecondaryAction = if (needsRelogin) onOpenJxfw else null,
        trailingAction = {
            if (errorKind == JxfwException.Kind.CAPTCHA && onStartCaptcha != null) {
                TextButton(
                    onClick = onStartCaptcha,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) {
                    Text(stringResource(R.string.jxfw_captcha_action))
                }
            }
            if (errorKind == JxfwException.Kind.SMS && host.isNotBlank()) {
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
            if (isUnexpected && !error.isNullOrBlank()) {
                CopyErrorButton(
                    errorSummary = error,
                    reports = reports,
                    extraContext = extraContext,
                    reporter = app.errors,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
    )
}
