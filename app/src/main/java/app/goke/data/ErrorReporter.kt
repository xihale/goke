package app.goke.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.DeadSystemException
import android.util.Log
import app.goke.BuildConfig
import app.goke.jxfw.JxfwException
import app.goke.jxfw.TzcsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLException

@Serializable
data class ErrorReport(
    val id: String,
    val timestampMs: Long,
    val source: String,
    val summary: String,
    val detail: String,
    val fatal: Boolean,
    val acknowledged: Boolean = false,
    val uploadedCode: String = "",
)

/**
 * 全局异常记录与诊断弹窗状态管理：
 * 1. 捕获未处理线程崩溃（持久化至本地，下次启动弹出 Modal 供复制反馈）；
 * 2. 捕获协程或关键异步路径上的意外异常（实时弹出 Modal，并持久化历史记录）。
 */
class ErrorReporter(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(ErrorReport.serializer())
    private var reportFile: File? = null
    private var appContext: Context? = null
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)
    private var lastCrumbKey: String? = null

    /** Optional provider returning the latest sanitized campus-portal reachability summary. */
    @Volatile
    var portalSummaryProvider: (() -> String?)? = null

    private val _reports = MutableStateFlow<List<ErrorReport>>(emptyList())
    val reports: StateFlow<List<ErrorReport>> = _reports.asStateFlow()

    private val _pendingModal = MutableStateFlow<ErrorReport?>(null)
    val pendingModal: StateFlow<ErrorReport?> = _pendingModal.asStateFlow()

    val coroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            record(source = "Coroutine", throwable = throwable, fatal = false)
        }

    fun attach(context: Context) {
        val appCtx = context.applicationContext ?: context
        val file = File(appCtx.filesDir, FILE_NAME)
        synchronized(lock) {
            appContext = appCtx
            reportFile = file
            val loaded = readLocked(file)
            _reports.value = loaded
            _pendingModal.value = loaded.firstOrNull { !it.acknowledged }
        }
        installUncaughtHandler()
    }

    /** 记录脱敏的运行步骤面包屑，异常上报时附带最近轨迹以便排查。 */
    fun breadcrumb(
        tag: String,
        message: String,
    ) {
        val body = message.replace('\n', ' ').take(MAX_BREADCRUMB_CHARS)
        val time =
            Instant
                .ofEpochMilli(clock())
                .atZone(ZoneId.systemDefault())
                .format(BREADCRUMB_TIME_FORMATTER)
        val line = "$time [$tag] $body"
        if (BuildConfig.DEBUG) Log.i(BREADCRUMB_LOG_TAG, line)
        synchronized(lock) {
            // 连续重复的步骤（如自动刷新重试）只留一条，避免报告被同一行刷屏
            val key = "$tag|$body"
            if (key == lastCrumbKey) return
            lastCrumbKey = key
            if (breadcrumbs.size >= MAX_BREADCRUMBS) breadcrumbs.removeFirst()
            breadcrumbs.addLast(line)
        }
    }

    /** 返回最近面包屑的线程安全快照（已去重并限量），供复制错误报告兜底路径附带上下文。 */
    fun recentBreadcrumbs(): List<String> = synchronized(lock) { compactBreadcrumbs(breadcrumbs.toList()) }

    /** 返回当前网络状态摘要（未 attach 时为 "unknown"）。 */
    fun networkSummary(): String = currentNetworkSummary()

    /** 返回最近一次校园门户连通性自检摘要（未检测时为 null）。 */
    fun latestPortalSummary(): String? = portalSummaryProvider?.invoke()?.trim()?.takeIf { it.isNotEmpty() }

    /** 构建未命中 ErrorReport 时的兜底诊断文本，包含环境、网络、额外上下文与最近面包屑。 */
    fun formatFallbackDetail(
        errorSummary: String,
        extraContext: Map<String, String> = emptyMap(),
        recentBreadcrumbs: List<String> = recentBreadcrumbs(),
        networkSummary: String? = currentNetworkSummary(),
    ): String =
        Companion.formatFallbackDetail(
            errorSummary = errorSummary,
            extraContext = extraContext,
            recentBreadcrumbs = recentBreadcrumbs,
            networkSummary = networkSummary,
        )

    fun record(
        source: String,
        throwable: Throwable,
        fatal: Boolean = false,
        threadName: String = Thread.currentThread().name,
    ) {
        if (throwable is CancellationException || isSystemProcessDeath(throwable)) return
        if (!fatal && isExpectedNetworkFailure(throwable)) {
            breadcrumb(source, "network failure: ${buildSummary(throwable)}")
            return
        }
        val now = clock()
        val summary = buildSummary(throwable)
        val detail = formatDetail(source = source, throwable = throwable, fatal = fatal, timestampMs = now, threadName = threadName)
        synchronized(lock) {
            val current = _reports.value
            val latest = current.firstOrNull()
            if (latest != null &&
                !latest.acknowledged &&
                latest.source == source &&
                latest.summary == summary &&
                now - latest.timestampMs in 0..DEDUP_WINDOW_MS
            ) {
                return
            }
            val entry =
                ErrorReport(
                    id = UUID.randomUUID().toString(),
                    timestampMs = now,
                    source = source,
                    summary = summary,
                    detail = detail,
                    fatal = fatal,
                    acknowledged = false,
                )
            val updated = (listOf(entry) + current).take(MAX_REPORTS)
            _reports.value = updated
            _pendingModal.value = entry
            writeLocked(reportFile, updated)
        }
    }

    fun dismissPending() {
        synchronized(lock) {
            val current = _reports.value
            if (current.none { !it.acknowledged }) {
                _pendingModal.value = null
                return
            }
            val updated = current.map { if (it.acknowledged) it else it.copy(acknowledged = true) }
            _reports.value = updated
            _pendingModal.value = null
            writeLocked(reportFile, updated)
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            _reports.value = emptyList()
            _pendingModal.value = null
            reportFile?.let { file ->
                runCatching { if (file.exists()) file.delete() }
            }
        }
    }

    /** 记录某条异常报告已成功匿名上报后返回的短识别码，便于后续随时查看与复制。 */
    fun markUploaded(
        reportId: String,
        code: String,
    ) {
        val cleanCode = code.trim()
        if (cleanCode.isEmpty()) return
        synchronized(lock) {
            val current = _reports.value
            if (current.none { it.id == reportId }) return
            val updated = current.map { if (it.id == reportId) it.copy(uploadedCode = cleanCode) else it }
            _reports.value = updated
            val pending = _pendingModal.value
            if (pending != null && pending.id == reportId) {
                _pendingModal.value = pending.copy(uploadedCode = cleanCode)
            }
            writeLocked(reportFile, updated)
        }
    }

    private fun installUncaughtHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val base = if (previous is GokeUncaughtHandler) previous.previous else previous
        Thread.setDefaultUncaughtExceptionHandler(GokeUncaughtHandler(base, this))
    }

    private fun readLocked(file: File): List<ErrorReport> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else json.decodeFromString(listSerializer, raw).take(MAX_REPORTS)
        }.getOrDefault(emptyList())
    }

    private fun writeLocked(
        file: File?,
        items: List<ErrorReport>,
    ) {
        file ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val encoded = json.encodeToString(listSerializer, items)
            file.writeText(encoded, Charsets.UTF_8)
        }
    }

    private fun buildSummary(throwable: Throwable): String {
        val name = throwable::class.java.simpleName.ifBlank { throwable::class.java.name }
        val msg = throwable.message?.trim()?.takeIf { it.isNotEmpty() }
        return if (msg != null) "$name: $msg" else name
    }

    private fun formatDetail(
        source: String,
        throwable: Throwable,
        fatal: Boolean,
        timestampMs: Long,
        threadName: String,
    ): String {
        val timeText =
            Instant
                .ofEpochMilli(timestampMs)
                .atZone(ZoneId.systemDefault())
                .format(REPORT_TIME_FORMATTER)
        val abi =
            Build.SUPPORTED_ABIS
                .firstOrNull()
                .orEmpty()
                .ifBlank { "unknown" }
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val stack =
            throwable.stackTraceToString().let { raw ->
                if (raw.length > MAX_STACK_CHARS) {
                    raw.take(MAX_STACK_CHARS) + "\n... (truncated)"
                } else {
                    raw
                }
            }
        val recentCrumbs = synchronized(lock) { compactBreadcrumbs(breadcrumbs.toList()) }
        val networkInfo = currentNetworkSummary()
        return buildString {
            appendLine("=== Goke Error Report ===")
            appendLine("Version: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
            appendLine("Device: $device ($abi)")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Network: $networkInfo")
            appendLine("Time: $timeText")
            appendLine("Source: $source (${if (fatal) "fatal" else "non-fatal"})")
            appendLine("Thread: $threadName")
            if (recentCrumbs.isNotEmpty()) {
                appendLine()
                appendLine("=== Recent Breadcrumbs ===")
                recentCrumbs.forEach { appendLine(it) }
            }
            appendLine()
            append(stack.trimEnd())
        }
    }

    private fun currentNetworkSummary(): String {
        val ctx = appContext ?: return "unknown"
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "unavailable"
            val network = cm.activeNetwork ?: return "none"
            val caps = cm.getNetworkCapabilities(network) ?: return "none"
            val transports =
                buildList {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("WIFI")
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("CELLULAR")
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("ETHERNET")
                }
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val base = if (transports.isEmpty()) "OTHER" else transports.joinToString("+")
            if (validated) "$base (validated)" else "$base (unvalidated)"
        }.getOrElse { "unknown (${it.javaClass.simpleName})" }
    }

    private class GokeUncaughtHandler(
        val previous: Thread.UncaughtExceptionHandler?,
        private val reporter: ErrorReporter,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(
            thread: Thread,
            throwable: Throwable,
        ) {
            try {
                reporter.record(
                    source = "UncaughtException",
                    throwable = throwable,
                    fatal = true,
                    threadName = thread.name,
                )
            } catch (_: Throwable) {
                // 避免记录异常时再次抛出覆盖原始崩溃
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    companion object {
        private const val FILE_NAME = "error_reports.json"
        private const val BREADCRUMB_LOG_TAG = "GokeCrumb"
        private const val MAX_REPORTS = 20
        private const val MAX_BREADCRUMBS = 40
        private const val MAX_BREADCRUMB_CHARS = 160
        private const val MAX_DETAIL_BREADCRUMBS = 12
        private const val MAX_STACK_CHARS = 24_000
        private const val MAX_CONTEXT_VALUE_CHARS = 500
        private const val DEDUP_WINDOW_MS = 1_500L
        private const val MIN_NORMALIZED_MATCH_LEN = 6
        private const val MAX_CAUSE_DEPTH = 16

        private val URL_REGEX = Regex("""https?://[^\s,;)}\]]+""", RegexOption.IGNORE_CASE)
        private val SECRET_KV_REGEX =
            Regex(
                """\b(password|passwd|pwd|cookie|set-cookie|token|authorization|ticket)\s*([:=])\s*([^\s,;)\]}]+)""",
                RegexOption.IGNORE_CASE,
            )
        private val SENSITIVE_KEY_REGEX =
            Regex("""(password|passwd|pwd|cookie|token|secret|authorization)""", RegexOption.IGNORE_CASE)
        private val PAREN_CONTENT_REGEX = Regex("""[（(]([^()（）]+)[）)]""")
        private val BREADCRUMB_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
        private val REPORT_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

        internal fun isSensitiveContextKey(key: String): Boolean = SENSITIVE_KEY_REGEX.containsMatchIn(key)

        /** 识别由 system_server 死亡引发的连带异常，避免将系统级崩溃误报为应用自身故障。 */
        internal fun isSystemProcessDeath(throwable: Throwable): Boolean {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                if (current is DeadSystemException) return true
                current = current.cause
                depth++
            }
            return false
        }

        /** 识别离线/校园网不可达等非致命连接异常链（含包装 cause），命中时返回简短异常名。 */
        internal fun transientNetworkReason(throwable: Throwable): String? {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < MAX_CAUSE_DEPTH) {
                if (current is UnknownHostException ||
                    current is ConnectException ||
                    current is SocketTimeoutException ||
                    current is NoRouteToHostException
                ) {
                    return current.javaClass.simpleName.ifBlank { "IOException" }
                }
                current = current.cause
                depth++
            }
            return null
        }

        /**
         * 压缩面包屑：同 `[tag] 消息` 只保留首次出现，并只取最近 [MAX_DETAIL_BREADCRUMBS] 条，
         * 让报告聚焦异常发生前的关键步骤，而不是被重复重试与无关模块刷屏。
         */
        internal fun compactBreadcrumbs(crumbs: List<String>): List<String> {
            val seen = HashSet<String>()
            val kept =
                crumbs.filter { line ->
                    val key = line.substringAfter('[', line)
                    seen.add(key)
                }
            return if (kept.size > MAX_DETAIL_BREADCRUMBS) kept.takeLast(MAX_DETAIL_BREADCRUMBS) else kept
        }

        /** 将 URL 脱敏为 `scheme://host[:port]/path`，剥离 userinfo、query 与 fragment。 */
        internal fun redactUrl(rawUrl: String): String {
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

        internal fun sanitizeDiagnosticValue(raw: String): String {
            val singleLine = raw.replace('\r', ' ').replace('\n', ' ').trim()
            if (singleLine.isEmpty()) return ""
            val urlsRedacted = URL_REGEX.replace(singleLine) { match -> redactUrl(match.value) }
            val secretsRedacted =
                SECRET_KV_REGEX.replace(urlsRedacted) { match ->
                    val key = match.groupValues[1]
                    val sep = match.groupValues[2]
                    val value = match.groupValues[3]
                    if (key.equals("ticket", ignoreCase = true) && value.equals("present", ignoreCase = true)) {
                        match.value
                    } else {
                        "$key$sep<redacted>"
                    }
                }
            return secretsRedacted.take(MAX_CONTEXT_VALUE_CHARS)
        }

        internal fun findMatchingReport(
            errorSummary: String,
            reports: List<ErrorReport>,
            extraContext: Map<String, String> = emptyMap(),
        ): ErrorReport? {
            if (reports.isEmpty()) return null
            val raw = extraContext["raw"]?.trim()?.takeIf { it.isNotBlank() }
            val summary = errorSummary.trim().takeIf { it.isNotBlank() }
            val primaryNeedles = listOfNotNull(raw, summary).distinct()
            for (needle in primaryNeedles) {
                reports.firstOrNull { needle in it.detail || needle in it.summary }?.let { return it }
            }

            val sourceHint = extraContext["source"]?.trim()?.takeIf { it.isNotBlank() }
            val scopedReports =
                if (sourceHint != null) {
                    reports.filter { it.source.equals(sourceHint, ignoreCase = true) }.ifEmpty { reports }
                } else {
                    reports
                }

            val derivedNeedles =
                primaryNeedles
                    .flatMap { extractNormalizedCandidates(it) }
                    .distinct()
                    .filter { it.length >= MIN_NORMALIZED_MATCH_LEN }
            for (needle in derivedNeedles) {
                scopedReports.firstOrNull { needle in it.detail || needle in it.summary }?.let { return it }
            }

            for (report in scopedReports) {
                val coreMsg = report.summary.substringAfter(": ", "").trim()
                if (coreMsg.length >= MIN_NORMALIZED_MATCH_LEN &&
                    primaryNeedles.any { needle ->
                        needle.contains(coreMsg) || (needle.length >= MIN_NORMALIZED_MATCH_LEN && coreMsg.contains(needle))
                    }
                ) {
                    return report
                }
            }
            return null
        }

        internal fun buildCopyPayload(
            errorSummary: String,
            reports: List<ErrorReport>,
            extraContext: Map<String, String> = emptyMap(),
            recentBreadcrumbs: List<String> = emptyList(),
            networkSummary: String? = null,
            portalSummary: String? = null,
        ): String {
            val mergedExtra =
                if (!portalSummary.isNullOrBlank() && "portal_check" !in extraContext) {
                    extraContext + ("portal_check" to portalSummary)
                } else {
                    extraContext
                }
            val matched = findMatchingReport(errorSummary, reports, mergedExtra)
            if (matched != null) {
                val base = matched.detail.trimEnd()
                val extraLines =
                    sanitizedExtraEntries(mergedExtra).filter { (k, v) ->
                        !isAlreadyPresentInDetail(base, k, v)
                    }
                if (extraLines.isEmpty()) return base
                return buildString {
                    appendLine(base)
                    appendLine()
                    appendLine("=== Extra Context ===")
                    extraLines.forEach { (k, v) -> appendLine("$k=$v") }
                }.trimEnd()
            }
            return formatFallbackDetail(
                errorSummary = errorSummary,
                extraContext = mergedExtra,
                recentBreadcrumbs = recentBreadcrumbs,
                networkSummary = networkSummary,
            )
        }

        internal fun formatFallbackDetail(
            errorSummary: String,
            extraContext: Map<String, String> = emptyMap(),
            recentBreadcrumbs: List<String> = emptyList(),
            networkSummary: String? = null,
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
            val cleanError = sanitizeDiagnosticValue(errorSummary)
            val extraLines = sanitizedExtraEntries(extraContext)
            val cleanNetwork = networkSummary?.trim()?.takeIf { it.isNotBlank() }
            val cleanCrumbs =
                compactBreadcrumbs(recentBreadcrumbs)
                    .map { sanitizeDiagnosticValue(it) }
                    .filter { it.isNotBlank() }

            return buildString {
                appendLine("=== Goke Error Report (Fallback) ===")
                appendLine("version=v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
                appendLine("device=$device ($abi)")
                appendLine("sdk=${Build.VERSION.SDK_INT} (Android ${Build.VERSION.RELEASE.orEmpty()})")
                if (cleanNetwork != null) {
                    appendLine("network=$cleanNetwork")
                }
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

        private fun sanitizedExtraEntries(extraContext: Map<String, String>): List<Pair<String, String>> =
            extraContext.entries.mapNotNull { (rawKey, rawVal) ->
                val key = rawKey.trim()
                if (key.isEmpty() || isSensitiveContextKey(key)) return@mapNotNull null
                val cleanVal = sanitizeDiagnosticValue(rawVal)
                if (cleanVal.isEmpty()) return@mapNotNull null
                key to cleanVal
            }

        private fun isAlreadyPresentInDetail(
            detail: String,
            key: String,
            value: String,
        ): Boolean {
            if (key.equals("source", ignoreCase = true) && detail.contains("Source: $value", ignoreCase = true)) {
                return true
            }
            if (key.equals("raw", ignoreCase = true) && detail.contains(value)) {
                return true
            }
            return detail.contains("$key=$value") || detail.contains("$key: $value", ignoreCase = true)
        }

        /**
         * 判定异常是否属于预期内的网络不可达 / DNS / 超时 / 连接中断故障（含校园适配器 `Kind.NETWORK`）。
         * 命中时仅记录面包屑，不触发阻断式 [ErrorReportDialog] 弹窗或错误遥测上报。
         */
        fun isExpectedNetworkFailure(throwable: Throwable): Boolean =
            generateSequence(throwable) { it.cause }.any { cause ->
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

        private fun extractNormalizedCandidates(text: String): List<String> =
            buildList {
                val firstLine =
                    text
                        .lineSequence()
                        .firstOrNull()
                        ?.trim()
                        .orEmpty()
                if (firstLine.isNotEmpty() && firstLine != text) add(firstLine)
                val beforeParen = firstLine.substringBefore('（').substringBefore('(').trim()
                if (beforeParen.isNotEmpty() && beforeParen != firstLine) add(beforeParen)
                PAREN_CONTENT_REGEX.findAll(text).forEach { m ->
                    val inner = m.groupValues[1].trim()
                    if (inner.isNotEmpty()) add(inner)
                }
            }
    }
}
