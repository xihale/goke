package app.goke.data

import android.os.DeadSystemException
import app.goke.jxfw.JxfwException
import app.goke.jxfw.TzcsException
import kotlinx.coroutines.CancellationException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/**
 * 遥测降噪与脱敏规则：
 * 1. 过滤预期内网络故障、用户输入/凭据类错误、协程取消与 system_server 死亡连带异常；
 * 2. 对文本、URL 与事件属性做脱敏（剥离 query/fragment/userinfo、替换 Bearer/Cookie/Token/密码）与限长；
 * 3. 从 PostHog `distinct_id` 派生 8 位匿名短码，供用户反馈时排查对照。
 */
object TelemetryFilters {
    private const val MAX_CAUSE_DEPTH = 16
    private const val MAX_DETAIL_BREADCRUMBS = 12
    const val DEFAULT_MAX_TEXT_CHARS = 500
    const val SHORT_CODE_LENGTH = 8

    private val URL_REGEX = Regex("""https?://[^\s,;)}\]]+""", RegexOption.IGNORE_CASE)
    private val BEARER_REGEX = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._\-+/=]{8,}""")
    private val SECRET_KV_REGEX =
        Regex(
            """\b(password|passwd|pwd|cookie|set-cookie|jsessionid|route|token|secret|authorization|ticket)\s*([:=])\s*([^\s;,&"'\])}\]]+)""",
            RegexOption.IGNORE_CASE,
        )
    private val SENSITIVE_KEY_REGEX =
        Regex("""(password|passwd|pwd|cookie|token|secret|authorization|jsessionid)""", RegexOption.IGNORE_CASE)
    private val URL_PROP_KEY_REGEX =
        Regex("(^\\\$current_url$|^\\\$referrer$|^\\\$initial_current_url$|^\\\$initial_referrer$|url|uri|link)", RegexOption.IGNORE_CASE)

    private val DROPPED_EXCEPTION_TYPES =
        setOf(
            "CancellationException",
            "JobCancellationException",
            "DeadSystemException",
            "DeadSystemRuntimeException",
            "UnknownHostException",
            "ConnectException",
            "SocketTimeoutException",
            "NoRouteToHostException",
            "PortUnreachableException",
            "SocketException",
            "SSLException",
            "SSLHandshakeException",
            "SSLPeerUnverifiedException",
            "SSLProtocolException",
        )

    private val CREDENTIAL_MESSAGE_MARKERS =
        listOf(
            "wrong password",
            "invalid password",
            "invalid credentials",
            "bad credentials",
            "captcha",
            "session expired",
            "token expired",
            "密码错误",
            "账号或密码错误",
            "用户名或密码错误",
            "验证码错误",
            "验证码不正确",
            "验证码失效",
            "验证码已过期",
            "需要验证码",
            "会话已过期",
            "登录已过期",
            "登录已失效",
            "登录失效",
            "请重新登录",
            "账号已锁定",
            "密码不正确",
        )

    /** 识别由协程取消引发的正常控制流异常。 */
    fun isCancellation(throwable: Throwable): Boolean = causeChain(throwable).any { it is CancellationException }

    /** 识别由 system_server 死亡引发的连带异常，避免将系统级崩溃误报为应用自身故障。 */
    fun isSystemProcessDeath(throwable: Throwable): Boolean = causeChain(throwable).any { it is DeadSystemException }

    /** 识别离线/校园网不可达等非致命连接异常链（含包装 cause），命中时返回简短异常名。 */
    fun transientNetworkReason(throwable: Throwable): String? {
        for (current in causeChain(throwable)) {
            if (current is UnknownHostException ||
                current is ConnectException ||
                current is SocketTimeoutException ||
                current is NoRouteToHostException
            ) {
                return current.javaClass.simpleName.ifBlank { "IOException" }
            }
        }
        return null
    }

    /**
     * 判定异常是否属于预期内的网络不可达 / DNS / 超时 / 连接中断故障（含校园适配器 `Kind.NETWORK`）。
     * 命中时仅记录面包屑，不上报 `$exception`。
     */
    fun isExpectedNetworkFailure(throwable: Throwable): Boolean =
        causeChain(throwable).any { cause ->
            when (cause) {
                is UnknownHostException,
                is ConnectException,
                is SocketTimeoutException,
                is NoRouteToHostException,
                is PortUnreachableException,
                is SocketException,
                is SSLException,
                -> true

                is JxfwException -> cause.kind == JxfwException.Kind.NETWORK

                is TzcsException -> cause.kind == TzcsException.Kind.NETWORK

                else -> false
            }
        }

    /**
     * 判定异常是否属于用户输入 / 凭据 / 验证码 / 会话过期等预期内业务错误。
     * 命中时仅记录面包屑，不上报 `$exception`。
     */
    fun isUserCredentialOrInputError(throwable: Throwable): Boolean =
        causeChain(throwable).any { cause ->
            when (cause) {
                is JxfwException -> {
                    cause.kind == JxfwException.Kind.CREDENTIALS ||
                        cause.kind == JxfwException.Kind.CAPTCHA ||
                        cause.kind == JxfwException.Kind.SMS ||
                        cause.kind == JxfwException.Kind.SESSION ||
                        cause.kind == JxfwException.Kind.BLOCKED ||
                        cause.kind == JxfwException.Kind.REJECTED ||
                        cause.kind == JxfwException.Kind.UNSUPPORTED
                }

                is TzcsException -> {
                    cause.kind == TzcsException.Kind.CREDENTIALS ||
                        cause.kind == TzcsException.Kind.CAPTCHA ||
                        cause.kind == TzcsException.Kind.SESSION ||
                        cause.kind == TzcsException.Kind.UNSUPPORTED
                }

                else -> {
                    val msg = cause.message?.lowercase(Locale.ROOT).orEmpty()
                    msg.isNotEmpty() && CREDENTIAL_MESSAGE_MARKERS.any { marker -> marker in msg }
                }
            }
        }

    /** 是否应在进入 PostHog `$exception` 前丢弃该异常。 */
    fun shouldDropException(throwable: Throwable): Boolean =
        isCancellation(throwable) ||
            isSystemProcessDeath(throwable) ||
            isExpectedNetworkFailure(throwable) ||
            isUserCredentialOrInputError(throwable)

    /**
     * 判定 PostHog 自动捕获的 `$exception` 事件属性是否命中降噪规则
     * （预期内网络故障、凭据/用户输入错误、协程取消或 system_server 死亡）。
     */
    fun shouldDropExceptionEvent(properties: Map<String, Any?>): Boolean {
        val rawList = properties["\$exception_list"] as? Iterable<*> ?: return false
        for (item in rawList) {
            val entry = item as? Map<*, *> ?: continue
            val type = (entry["type"] as? String).orEmpty().trim()
            val simpleType = type.substringAfterLast('.').substringAfterLast('$')
            if (simpleType in DROPPED_EXCEPTION_TYPES) return true
            val value = (entry["value"] as? String).orEmpty().lowercase(Locale.ROOT)
            if (value.isNotEmpty() && CREDENTIAL_MESSAGE_MARKERS.any { marker -> marker in value }) return true
        }
        return false
    }

    fun isSensitiveContextKey(key: String): Boolean = SENSITIVE_KEY_REGEX.containsMatchIn(key)

    /** 将 URL 脱敏为 `scheme://host[:port]/path`，剥离 userinfo、query 与 fragment。 */
    fun redactUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host
            if (!scheme.isNullOrBlank() && !host.isNullOrBlank()) {
                val portPart = if (uri.port != -1) ":${uri.port}" else ""
                val pathPart = uri.rawPath.orEmpty()
                "$scheme://$host$portPart$pathPart"
            } else {
                trimmed.substringBefore('?').substringBefore('#')
            }
        }.getOrElse {
            trimmed.substringBefore('?').substringBefore('#')
        }
    }

    /** 对任意文本做敏感凭据与 URL 查询参数脱敏并限长。 */
    fun sanitizeSensitiveText(
        raw: String,
        maxChars: Int = DEFAULT_MAX_TEXT_CHARS,
    ): String {
        if (raw.isEmpty()) return ""
        val urlsRedacted = URL_REGEX.replace(raw) { match -> redactUrl(match.value) }
        val bearerRedacted = urlsRedacted.replace(BEARER_REGEX, "$1<redacted>")
        val secretsRedacted =
            SECRET_KV_REGEX.replace(bearerRedacted) { match ->
                val key = match.groupValues[1]
                val sep = match.groupValues[2]
                val value = match.groupValues[3]
                if (key.equals("ticket", ignoreCase = true) && value.equals("present", ignoreCase = true)) {
                    match.value
                } else {
                    "$key$sep<redacted>"
                }
            }
        return if (secretsRedacted.length > maxChars) secretsRedacted.take(maxChars) else secretsRedacted
    }

    /** 单行诊断值脱敏。 */
    fun sanitizeDiagnosticValue(
        raw: String,
        maxChars: Int = DEFAULT_MAX_TEXT_CHARS,
    ): String {
        val singleLine = raw.replace('\r', ' ').replace('\n', ' ').trim()
        if (singleLine.isEmpty()) return ""
        return sanitizeSensitiveText(singleLine, maxChars)
    }

    /**
     * 对即将发送到 PostHog 的事件属性字典做清洗：
     * - 强制设置 `$geoip_disable = true`；
     * - 丢弃空值与敏感 key（如 password/token/cookie）；
     * - 递归清洗嵌套的 Map / List / Array；
     * - 对 URL 类属性剥离 query/fragment；
     * - 对字符串属性执行凭据脱敏与长度上限保护。
     */
    fun sanitizeProperties(
        properties: Map<String, Any?>,
        maxStringChars: Int = DEFAULT_MAX_TEXT_CHARS,
    ): MutableMap<String, Any> {
        val cleaned = sanitizeMap(properties, maxStringChars)
        cleaned["\$geoip_disable"] = true
        return cleaned
    }

    private fun sanitizeMap(
        map: Map<*, *>,
        maxStringChars: Int,
    ): LinkedHashMap<String, Any> {
        val cleaned = LinkedHashMap<String, Any>(map.size)
        for ((rawKey, value) in map) {
            val key = rawKey as? String ?: continue
            if (value == null) continue
            if (key.startsWith("\$geoip_")) continue
            if (key == "\$ip") continue
            if (isSensitiveContextKey(key)) continue
            val sanitized = sanitizeValue(key, value, maxStringChars) ?: continue
            cleaned[key] = sanitized
        }
        return cleaned
    }

    private fun sanitizeValue(
        key: String?,
        value: Any?,
        maxStringChars: Int,
    ): Any? =
        when (value) {
            null -> {
                null
            }

            is String -> {
                val stripped =
                    if (key != null &&
                        URL_PROP_KEY_REGEX.containsMatchIn(key) &&
                        (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true))
                    ) {
                        redactUrl(value)
                    } else {
                        value
                    }
                sanitizeSensitiveText(stripped, maxStringChars)
            }

            is Map<*, *> -> {
                sanitizeMap(value, maxStringChars)
            }

            is Iterable<*> -> {
                value.mapNotNull { element -> sanitizeValue(null, element, maxStringChars) }
            }

            is Array<*> -> {
                value.mapNotNull { element -> sanitizeValue(null, element, maxStringChars) }
            }

            else -> {
                value
            }
        }

    /** 压缩面包屑：同 `[tag] 消息` 只保留首次出现，并只取最近 [maxCount] 条。 */
    fun compactBreadcrumbs(
        crumbs: List<String>,
        maxCount: Int = MAX_DETAIL_BREADCRUMBS,
    ): List<String> {
        val seen = HashSet<String>()
        val kept =
            crumbs.filter { line ->
                val key = line.substringAfter('[', line)
                seen.add(key)
            }
        return if (kept.size > maxCount) kept.takeLast(maxCount) else kept
    }

    /** 从 PostHog `distinct_id` 派生 8 位匿名短码（仅保留字母数字并转大写），供用户反馈排查对照。 */
    fun anonymousShortCode(distinctId: String?): String? {
        val normalized =
            distinctId
                ?.filter { it.isLetterOrDigit() }
                ?.uppercase(Locale.US)
                .orEmpty()
        if (normalized.isEmpty()) return null
        return normalized.take(SHORT_CODE_LENGTH)
    }

    private fun causeChain(throwable: Throwable): Sequence<Throwable> =
        sequence {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                yield(current)
                current = current.cause
                depth++
            }
        }
}
