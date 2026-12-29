package app.goke.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.goke.R
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp

/**
 * 教务（JWXT）统一内联错误横幅，基于 [MintErrorBanner] 封装：
 * 自动映射 [ErrorMessageMapper.mapJxfwMessage] 中文文案，并按错误类型提供重试、
 * 重新登录（[ErrorMessageMapper.suggestsRelogin]）、验证码验证、短信认证门户跳转与诊断复制操作。
 */
@Composable
fun JxfwErrorBanner(
    kind: JxfwException.Kind?,
    raw: String?,
    source: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = stringResource(R.string.error_banner_retry),
    retryEnabled: Boolean = true,
    onOpenJxfw: (() -> Unit)? = null,
    reloginLabel: String = stringResource(R.string.error_banner_relogin),
    onStartCaptcha: (() -> Unit)? = null,
    onPortalSelfCheck: (() -> Unit)? = null,
    onOfflineImport: (() -> Unit)? = null,
    offlineImportLabel: String = stringResource(R.string.jxfw_offline_import_fallback),
) {
    val app = LocalApp.current
    val message = ErrorMessageMapper.mapJxfwMessage(kind, raw)
    val needsRelogin = onOpenJxfw != null && ErrorMessageMapper.suggestsRelogin(raw, kind)
    val suggestsSelfCheck = ErrorMessageMapper.suggestsPortalSelfCheck(raw, kind)
    val isUnexpected =
        kind == null ||
            kind == JxfwException.Kind.PROTOCOL ||
            kind == JxfwException.Kind.OTHER
    val host = app.jxfw.portalHost
    val showOfflineImport = (isUnexpected || kind == JxfwException.Kind.UNSUPPORTED) && onOfflineImport != null
    val showCaptcha = kind == JxfwException.Kind.CAPTCHA && onStartCaptcha != null
    val showSms = kind == JxfwException.Kind.SMS && host.isNotBlank()
    val showCopy = isUnexpected && !raw.isNullOrBlank()
    val extraContext =
        remember(source, kind, raw, host) {
            buildMap {
                put("source", source)
                kind?.name?.let { put("kind", it) }
                if (host.isNotBlank()) put("portal", host)
                if (!raw.isNullOrBlank()) put("raw", raw)
            }
        }

    MintErrorBanner(
        message = message,
        modifier = modifier,
        title = title,
        subtitle = subtitle,
        primaryActionLabel = if (onRetry != null) retryLabel else null,
        onPrimaryAction = onRetry,
        primaryActionEnabled = retryEnabled,
        secondaryActionLabel = if (needsRelogin) reloginLabel else null,
        onSecondaryAction = if (needsRelogin) onOpenJxfw else null,
        onPortalSelfCheck = if (suggestsSelfCheck) onPortalSelfCheck else null,
        trailingAction =
            if (showOfflineImport || showCaptcha || showSms || showCopy) {
                {
                    if (showOfflineImport) {
                        TextButton(
                            onClick = onOfflineImport,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors =
                                ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                        ) {
                            Text(offlineImportLabel)
                        }
                    }
                    if (showCaptcha) {
                        TextButton(
                            onClick = onStartCaptcha,
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors =
                                ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                        ) {
                            Text(stringResource(R.string.jxfw_captcha_action))
                        }
                    }
                    if (showSms) {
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
                            colors =
                                ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                        ) {
                            Text(host.removePrefix("https://"))
                        }
                    }
                    if (showCopy) {
                        CopyErrorButton(
                            errorSummary = raw,
                            extraContext = extraContext,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            } else {
                null
            },
    )
}
