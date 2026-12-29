package app.goke.ui.components

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.goke.R
import app.goke.jxfw.JxfwException

/**
 * UI-layer error message mapper that translates raw exception text, HTTP/BLE/socket errors,
 * and protocol details into plain user-facing copy while preserving raw detail only for
 * diagnostic copy actions.
 */
object ErrorMessageMapper {
    enum class ErrorCategory {
        NETWORK,
        TIMEOUT,
        SESSION_EXPIRED,
        CREDENTIALS,
        PERMISSION,
        BLUETOOTH,
        SERVER,
        PORT_IN_USE,
        UNSUPPORTED,
        UNKNOWN,
    }

    private val technicalPatterns =
        listOf(
            "exception",
            "throwable",
            "java.",
            "javax.",
            "android.",
            "kotlin.",
            "okhttp",
            "retrofit",
            "errno",
            "econn",
            "eaddrinuse",
            "ehostunreach",
            "enetunreach",
            "gatt",
            "status=",
            "http 4",
            "http 5",
            "http/1.",
            "http/2",
            "sslhandshake",
            "certpath",
            "cleartext",
            "unable to resolve host",
            "failed to connect",
            "connection reset",
            "connection refused",
            "socket closed",
            "timed out",
            "timeout",
            "unexpected end of stream",
            "broken pipe",
            "address already in use",
            "permission denied",
            "securityexception",
            "json",
            "eof",
            "nullpointer",
            "illegalstate",
            "illegalargument",
            "stacktrace",
        )

    private val timeoutTokens =
        listOf(
            "timed out",
            "timeout",
            "sockettimeout",
            "connecttimeout",
            "readtimeout",
            "超时",
        )

    private val networkTokens =
        listOf(
            "unknownhost",
            "unable to resolve host",
            "connectexception",
            "failed to connect",
            "connection refused",
            "connection reset",
            "no route to host",
            "network is unreachable",
            "ehostunreach",
            "enetunreach",
            "econnrefused",
            "econnreset",
            "ssl",
            "handshake",
            "certpath",
            "cleartext",
            "socket",
            "ioexception",
            "offline",
            "network",
            "dns",
            "断网",
            "网络",
        )

    private val portTokens =
        listOf(
            "address already in use",
            "eaddrinuse",
            "bindexception",
            "端口被占用",
            "端口已被占用",
        )

    private val bluetoothTokens =
        listOf(
            "gatt",
            "bluetooth",
            "蓝牙",
        )

    private val bleWordRegex = Regex("\\bble\\b")

    private val permissionTokens =
        listOf(
            "securityexception",
            "permission denied",
            "missing permission",
            "未授权",
            "无权限",
            "权限不足",
            "缺少权限",
        )

    private val sessionTokens =
        listOf(
            "session",
            "token expired",
            "unauthorized",
            "401",
            "403",
            "登录已过期",
            "登录过期",
            "会话过期",
            "会话已过期",
            "重新登录",
            "请先登录",
        )

    private val credentialTokens =
        listOf(
            "invalid credentials",
            "wrong password",
            "authentication failed",
            "auth failed",
            "密码错误",
            "账号或密码",
            "学号或密码",
            "认证失败",
        )

    private val serverTokens =
        listOf(
            "http 500",
            "http 502",
            "http 503",
            "http 504",
            "500 internal",
            "502 bad gateway",
            "503 service",
            "504 gateway",
            "server error",
            "服务器异常",
            "服务暂不可用",
            "系统维护",
        )

    private val unsupportedTokens =
        listOf(
            "unsupported",
            "未包含",
            "暂不支持",
            "不可用",
        )

    /** Returns true if [raw] contains raw exception, protocol, or non-localized technical text. */
    fun looksTechnical(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return true
        val lower = text.lowercase()
        if (technicalPatterns.any { lower.contains(it) }) return true
        val hasCjk = text.any { it.code in 0x4E00..0x9FFF }
        if (!hasCjk) return true
        return false
    }

    /** Classifies [raw] into a user-facing [ErrorCategory]. */
    fun classify(raw: String?): ErrorCategory {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ErrorCategory.UNKNOWN
        val lower = text.lowercase()
        return when {
            portTokens.any { lower.contains(it) } -> ErrorCategory.PORT_IN_USE
            timeoutTokens.any { lower.contains(it) } -> ErrorCategory.TIMEOUT
            bluetoothTokens.any { lower.contains(it) } || bleWordRegex.containsMatchIn(lower) -> ErrorCategory.BLUETOOTH
            permissionTokens.any { lower.contains(it) } -> ErrorCategory.PERMISSION
            credentialTokens.any { lower.contains(it) } -> ErrorCategory.CREDENTIALS
            sessionTokens.any { lower.contains(it) } -> ErrorCategory.SESSION_EXPIRED
            serverTokens.any { lower.contains(it) } -> ErrorCategory.SERVER
            networkTokens.any { lower.contains(it) } -> ErrorCategory.NETWORK
            unsupportedTokens.any { lower.contains(it) } -> ErrorCategory.UNSUPPORTED
            else -> ErrorCategory.UNKNOWN
        }
    }

    /** Returns true if the error suggests re-authenticating the campus/jxfw account. */
    fun suggestsRelogin(
        raw: String?,
        jxfwKind: JxfwException.Kind? = null,
    ): Boolean {
        if (jxfwKind == JxfwException.Kind.REJECTED) return false
        if (jxfwKind == JxfwException.Kind.CREDENTIALS || jxfwKind == JxfwException.Kind.SESSION) {
            return true
        }
        val category = classify(raw)
        return category == ErrorCategory.CREDENTIALS || category == ErrorCategory.SESSION_EXPIRED
    }

    /** Returns true if the error is a mapped network/timeout failure that benefits from the campus-portal self-check. */
    fun suggestsPortalSelfCheck(
        raw: String?,
        jxfwKind: JxfwException.Kind? = null,
    ): Boolean {
        if (jxfwKind == JxfwException.Kind.REJECTED) return false
        if (jxfwKind == JxfwException.Kind.NETWORK) {
            return true
        }
        val category = classify(raw)
        return category == ErrorCategory.NETWORK || category == ErrorCategory.TIMEOUT
    }

    /** Returns the localized string resource for [category]. */
    @StringRes
    fun messageRes(
        category: ErrorCategory,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): Int =
        when (category) {
            ErrorCategory.NETWORK -> R.string.error_banner_network
            ErrorCategory.TIMEOUT -> R.string.error_banner_timeout
            ErrorCategory.SESSION_EXPIRED -> R.string.error_banner_session_expired
            ErrorCategory.CREDENTIALS -> R.string.error_banner_credentials
            ErrorCategory.PERMISSION -> R.string.error_banner_permission
            ErrorCategory.BLUETOOTH -> R.string.error_banner_bluetooth
            ErrorCategory.SERVER -> R.string.error_banner_server
            ErrorCategory.PORT_IN_USE -> R.string.error_banner_port_in_use
            ErrorCategory.UNSUPPORTED -> R.string.error_banner_unsupported
            ErrorCategory.UNKNOWN -> fallbackRes
        }

    /**
     * Maps [raw] to plain-language user copy in a non-composable context.
     * Clean localized Chinese messages without technical tokens are preserved;
     * raw exceptions, stack fragments, HTTP/BLE/socket errors, and English messages are translated.
     */
    fun mapMessage(
        ctx: Context,
        raw: String?,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ctx.getString(fallbackRes)
        if (!looksTechnical(text)) return text
        return ctx.getString(messageRes(classify(text), fallbackRes))
    }

    /** Non-composable overload mapping a [Throwable] without exposing raw exception text or class names. */
    fun mapMessage(
        ctx: Context,
        error: Throwable?,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): String = mapMessage(ctx, error?.message, fallbackRes)

    /** Composable overload of [mapMessage]. */
    @Composable
    fun mapMessage(
        raw: String?,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return stringResource(fallbackRes)
        if (!looksTechnical(text)) return text
        return stringResource(messageRes(classify(text), fallbackRes))
    }

    /**
     * Non-composable overload mapping a [JxfwException.Kind] + optional [raw] string to plain-language copy.
     */
    fun mapJxfwMessage(
        ctx: Context,
        kind: JxfwException.Kind?,
        raw: String?,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): String =
        when (kind) {
            JxfwException.Kind.CREDENTIALS -> {
                ctx.getString(R.string.jxfw_err_credentials)
            }

            JxfwException.Kind.SESSION -> {
                ctx.getString(R.string.error_banner_session_expired)
            }

            JxfwException.Kind.CAPTCHA -> {
                ctx.getString(R.string.jxfw_err_captcha)
            }

            JxfwException.Kind.SMS -> {
                ctx.getString(R.string.jxfw_err_sms)
            }

            JxfwException.Kind.BLOCKED -> {
                ctx.getString(R.string.jxfw_err_blocked)
            }

            JxfwException.Kind.NETWORK -> {
                if (raw.isNullOrBlank() || looksTechnical(raw)) {
                    val cat = classify(raw)
                    if (cat == ErrorCategory.TIMEOUT) {
                        ctx.getString(R.string.error_banner_timeout)
                    } else {
                        ctx.getString(R.string.jxfw_err_network)
                    }
                } else {
                    raw.trim()
                }
            }

            JxfwException.Kind.UNSUPPORTED -> {
                ctx.getString(R.string.jxfw_err_unsupported)
            }

            JxfwException.Kind.REJECTED -> {
                mapMessage(ctx, raw, fallbackRes)
            }

            JxfwException.Kind.PROTOCOL, JxfwException.Kind.OTHER, null -> {
                mapMessage(ctx, raw, fallbackRes)
            }
        }

    /** Non-composable overload mapping a [Throwable] (including [JxfwException]) to plain-language copy. */
    fun mapJxfwMessage(
        ctx: Context,
        error: Throwable?,
        @StringRes fallbackRes: Int = R.string.error_banner_generic,
    ): String = mapJxfwMessage(ctx, (error as? JxfwException)?.kind, error?.message, fallbackRes)

    /**
     * Maps a [JxfwException.Kind] + optional [raw] string to plain-language copy,
     * ensuring raw network/protocol/unknown exception strings never leak into primary banner text.
     */
    @Composable
    fun mapJxfwMessage(
        kind: JxfwException.Kind?,
        raw: String?,
    ): String =
        when (kind) {
            JxfwException.Kind.CREDENTIALS -> {
                stringResource(R.string.jxfw_err_credentials)
            }

            JxfwException.Kind.SESSION -> {
                stringResource(R.string.error_banner_session_expired)
            }

            JxfwException.Kind.CAPTCHA -> {
                stringResource(R.string.jxfw_err_captcha)
            }

            JxfwException.Kind.SMS -> {
                stringResource(R.string.jxfw_err_sms)
            }

            JxfwException.Kind.BLOCKED -> {
                stringResource(R.string.jxfw_err_blocked)
            }

            JxfwException.Kind.NETWORK -> {
                if (raw.isNullOrBlank() || looksTechnical(raw)) {
                    val cat = classify(raw)
                    if (cat == ErrorCategory.TIMEOUT) {
                        stringResource(R.string.error_banner_timeout)
                    } else {
                        stringResource(R.string.jxfw_err_network)
                    }
                } else {
                    raw.trim()
                }
            }

            JxfwException.Kind.UNSUPPORTED -> {
                stringResource(R.string.jxfw_err_unsupported)
            }

            JxfwException.Kind.REJECTED -> {
                mapMessage(raw)
            }

            JxfwException.Kind.PROTOCOL, JxfwException.Kind.OTHER, null -> {
                mapMessage(raw)
            }
        }
}
