package app.goke.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import app.goke.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

data class PortalHostTarget(
    val id: String,
    val host: String,
)

sealed interface PortalProbeStatus {
    data object Idle : PortalProbeStatus

    data object Checking : PortalProbeStatus

    data class Reachable(
        val latencyMs: Long,
    ) : PortalProbeStatus

    data object DnsFailure : PortalProbeStatus

    data class ConnectionOrTlsFailure(
        val isTimeout: Boolean,
    ) : PortalProbeStatus

    data object Offline : PortalProbeStatus
}

data class PortalProbeResult(
    val target: PortalHostTarget,
    val status: PortalProbeStatus,
) {
    val recommendedFaqArticleId: String?
        get() =
            when (status) {
                PortalProbeStatus.DnsFailure,
                PortalProbeStatus.Offline,
                -> FaqCatalog.ARTICLE_VPN_GUIDE

                is PortalProbeStatus.ConnectionOrTlsFailure -> FaqCatalog.ARTICLE_PORTAL_TIMEOUT_TLS

                PortalProbeStatus.Idle,
                PortalProbeStatus.Checking,
                is PortalProbeStatus.Reachable,
                -> null
            }

    val isFailure: Boolean
        get() =
            status is PortalProbeStatus.DnsFailure ||
                status is PortalProbeStatus.ConnectionOrTlsFailure ||
                status is PortalProbeStatus.Offline
}

data class PortalCheckSnapshot(
    val results: List<PortalProbeResult> = defaultIdleResults(),
    val checkedAtMs: Long? = null,
    val isChecking: Boolean = false,
) {
    val hasAnyFailure: Boolean
        get() = results.any { it.isFailure }

    val allReachable: Boolean
        get() = results.isNotEmpty() && results.all { it.status is PortalProbeStatus.Reachable }

    val hasChecked: Boolean
        get() = checkedAtMs != null

    companion object {
        val DEFAULT_TARGETS: List<PortalHostTarget> =
            listOf(
                PortalHostTarget(id = "authserver", host = "authserver.gdut.edu.cn"),
                PortalHostTarget(id = "jxfw", host = "jxfw.gdut.edu.cn"),
            )

        fun defaultIdleResults(): List<PortalProbeResult> = DEFAULT_TARGETS.map { PortalProbeResult(target = it, status = PortalProbeStatus.Idle) }
    }
}

/**
 * 校园门户连通性探测引擎：
 * - 仅在用户主动点击检测或刷新时执行；
 * - 单主机最大超时 5000ms；
 * - 仅执行 DNS 解析与无 Cookie、无凭据、不跟随跳转的 HTTPS HEAD 探测，绝不触发 CAS 登录重定向。
 */
class PortalReachabilityChecker(
    private val timeoutMs: Int = MAX_TIMEOUT_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val isOnlineProvider: (Context) -> Boolean = ::defaultIsDeviceOnline,
    private val dnsResolver: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) },
    private val httpsHeadProber: (String, Int) -> Int = ::defaultHttpsHeadProbe,
) {
    private val _snapshot = MutableStateFlow(PortalCheckSnapshot())
    val snapshot: StateFlow<PortalCheckSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var pendingAutoCheck: Boolean = false

    fun requestAutoCheckOnNextOpen() {
        pendingAutoCheck = true
    }

    fun consumePendingAutoCheck(): Boolean {
        val current = pendingAutoCheck
        pendingAutoCheck = false
        return current
    }

    suspend fun runCheck(context: Context): PortalCheckSnapshot =
        withContext(Dispatchers.IO) {
            val targets = PortalCheckSnapshot.DEFAULT_TARGETS
            _snapshot.value =
                PortalCheckSnapshot(
                    results = targets.map { PortalProbeResult(it, PortalProbeStatus.Checking) },
                    checkedAtMs = _snapshot.value.checkedAtMs,
                    isChecking = true,
                )

            val results =
                if (!isOnlineProvider(context)) {
                    targets.map { PortalProbeResult(it, PortalProbeStatus.Offline) }
                } else {
                    coroutineScope {
                        targets
                            .map { target ->
                                async { probeHost(target) }
                            }.map { it.await() }
                    }
                }

            val completed =
                PortalCheckSnapshot(
                    results = results,
                    checkedAtMs = clock(),
                    isChecking = false,
                )
            _snapshot.value = completed
            completed
        }

    internal suspend fun probeHost(target: PortalHostTarget): PortalProbeResult {
        val startMs = clock()
        val status =
            try {
                withTimeout(timeoutMs.toLong()) {
                    // Step 1: DNS resolution
                    val addresses = dnsResolver(target.host)
                    if (addresses.isEmpty()) {
                        return@withTimeout PortalProbeStatus.DnsFailure
                    }
                    // Step 2: HTTPS HEAD without redirects, cookies, or credentials
                    httpsHeadProber(target.host, timeoutMs)
                    val latency = (clock() - startMs).coerceAtLeast(1L)
                    PortalProbeStatus.Reachable(latencyMs = latency)
                }
            } catch (_: UnknownHostException) {
                PortalProbeStatus.DnsFailure
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = true)
            } catch (_: SocketTimeoutException) {
                PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = true)
            } catch (_: SSLException) {
                PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = false)
            } catch (e: IOException) {
                val lower = e.message?.lowercase(Locale.US).orEmpty()
                if ("unable to resolve host" in lower || "unknownhost" in lower) {
                    PortalProbeStatus.DnsFailure
                } else if ("timed out" in lower || "timeout" in lower) {
                    PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = true)
                } else {
                    PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = false)
                }
            } catch (_: Exception) {
                PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = false)
            }
        return PortalProbeResult(target = target, status = status)
    }

    fun latestCompactSummary(): String? {
        val snap = _snapshot.value
        if (!snap.hasChecked) return null
        return PortalDiagnosticsFormatter.formatCompactPortalLine(snap)
    }

    companion object {
        const val MAX_TIMEOUT_MS = 5_000

        private fun defaultIsDeviceOnline(context: Context): Boolean =
            runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(true)

        private fun defaultHttpsHeadProbe(
            host: String,
            timeoutMs: Int,
        ): Int {
            val conn = (URL("https://$host/").openConnection() as HttpsURLConnection)
            return try {
                conn.requestMethod = "HEAD"
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.setRequestProperty("Cache-Control", "no-cache")
                conn.connect()
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}

/**
 * 脱敏诊断摘要生成器：拼接版本、网络概览与门户探测状态，并剥离 Cookie、票据、令牌、密码、学号及内部堆栈路径。
 */
object PortalDiagnosticsFormatter {
    private val STUDENT_ID_REGEX = Regex("""(?<!\d)(?:3[12]\d{8}|21\d{8}|11\d{8})(?!\d)""")
    private val COOKIE_HEADER_REGEX =
        Regex(
            """\b(JSESSIONID|CASTGC|route|SESSION|PHPSESSID|iPlanetDirectoryPro|MOD_AUTH_CAS|TGC|ST-[A-Za-z0-9._-]+)\s*=\s*[^\s;,]+""",
            RegexOption.IGNORE_CASE,
        )
    private val BEARER_REGEX = Regex("""\bBearer\s+[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE)
    private val STACK_FRAME_REGEX = Regex("""(?m)^\s*at\s+[A-Za-z0-9_$.<>]+\([^)]*\)\s*$""")
    private val FILE_PATH_REGEX = Regex("""(?:/(?:data/user|storage/emulated|Users|var/mobile|private/var)/[^\s,;:)\]}]+)""")
    private val CHECKED_AT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun sanitizeForSupport(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutStackFrames = STACK_FRAME_REGEX.replace(raw, "")
        val withoutPaths = FILE_PATH_REGEX.replace(withoutStackFrames, "<path>")
        val withoutCookies = COOKIE_HEADER_REGEX.replace(withoutPaths) { "${it.groupValues[1]}=<redacted>" }
        val withoutBearer = BEARER_REGEX.replace(withoutCookies, "Bearer <redacted>")
        val withoutStudentIds = STUDENT_ID_REGEX.replace(withoutBearer, "<student-id>")
        return withoutStudentIds
            .lineSequence()
            .map { line -> TelemetryFilters.sanitizeDiagnosticValue(line) }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    fun formatCompactPortalLine(snapshot: PortalCheckSnapshot): String =
        snapshot.results.joinToString(" | ") { item ->
            "${item.target.host}=${formatStatusCode(item.status)}"
        }

    fun formatSummary(
        snapshot: PortalCheckSnapshot,
        networkSummary: String,
        recentErrorSummary: String? = null,
    ): String {
        val checkedTime =
            snapshot.checkedAtMs?.let {
                CHECKED_AT_FORMATTER.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
            } ?: "not_checked"
        val raw =
            buildString {
                appendLine("=== Goke Campus Diagnostics ===")
                appendLine("Version: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Platform: Android ${Build.VERSION.RELEASE.orEmpty()} (API ${Build.VERSION.SDK_INT})")
                appendLine("Network: $networkSummary")
                appendLine("CheckedAt: $checkedTime")
                snapshot.results.forEach { result ->
                    appendLine("Portal[${result.target.host}]: ${formatStatusCode(result.status)}")
                }
                if (!recentErrorSummary.isNullOrBlank()) {
                    appendLine("LatestError: $recentErrorSummary")
                }
            }.trimEnd()
        return sanitizeForSupport(raw)
    }

    private fun formatStatusCode(status: PortalProbeStatus): String =
        when (status) {
            PortalProbeStatus.Idle -> "idle"
            PortalProbeStatus.Checking -> "checking"
            is PortalProbeStatus.Reachable -> "reachable(${status.latencyMs}ms)"
            PortalProbeStatus.DnsFailure -> "dns_failure"
            is PortalProbeStatus.ConnectionOrTlsFailure -> if (status.isTimeout) "timeout" else "connection_or_tls_failure"
            PortalProbeStatus.Offline -> "offline"
        }
}
