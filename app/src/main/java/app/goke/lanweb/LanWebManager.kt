package app.goke.lanweb

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.goke.core.subscription.SubscribedEvent
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.ErrorReporter
import app.goke.data.Repository
import app.goke.data.Settings
import app.goke.mcp.LocalMcpManager
import app.goke.mcp.LocalMcpTools
import app.goke.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

data class LanWebUiState(
    val running: Boolean = false,
    val port: Int = 17531,
    val lanIp: String? = null,
    val pin: String = "",
    val expiresAtMs: Long? = null,
    val lastActivityMs: Long? = null,
    val lastError: String? = null,
) {
    val url: String? get() = lanIp?.let { "http://$it:$port" }
    val adbCommand: String get() = "adb reverse tcp:$port tcp:$port"
    val adbUrl: String get() = "http://127.0.0.1:$port"
}

/**
 * 局域网电脑端管理会话控制器：按需启停 [LanWebServer] 与前台服务 [LanWebService]，
 * 生成一次性 6 位连接码，并在连续 20 分钟无请求后自动关闭。
 */
class LanWebManager internal constructor(
    private val context: Context,
    private val repo: Repository,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val mcp: LocalMcpManager? = null,
    private val settingsProvider: () -> Settings = { Settings() },
    private val shiftCourseTitle: () -> String = { WorkStudyLogic.DEFAULT_COURSE_TITLE },
    private val subscribedEventsProvider: () -> List<SubscribedEvent> = { emptyList() },
    private val lanIpProvider: () -> String? = Companion::detectLanIpv4,
) {
    constructor(
        context: Context,
        repo: Repository,
        mcp: LocalMcpManager? = null,
        settingsProvider: () -> Settings = { Settings() },
        shiftCourseTitle: () -> String = { WorkStudyLogic.DEFAULT_COURSE_TITLE },
        subscribedEventsProvider: () -> List<SubscribedEvent> = { emptyList() },
        errors: ErrorReporter? = null,
    ) : this(
        context = context.applicationContext ?: context,
        repo = repo,
        scope =
            CoroutineScope(
                if (errors != null) {
                    SupervisorJob() + Dispatchers.IO + errors.coroutineExceptionHandler
                } else {
                    SupervisorJob() + Dispatchers.IO
                },
            ),
        clock = System::currentTimeMillis,
        mcp = mcp,
        settingsProvider = settingsProvider,
        shiftCourseTitle = shiftCourseTitle,
        subscribedEventsProvider = subscribedEventsProvider,
    )

    private val mutex = Mutex()
    private val random = SecureRandom()
    private val mcpToolCount: Int by lazy { LocalMcpTools(repo).definitions.size }
    private var server: LanWebServer? = null
    private var watchdogJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val _state = MutableStateFlow(LanWebUiState())
    val state: StateFlow<LanWebUiState> = _state.asStateFlow()

    fun start() {
        scope.launch {
            mutex.withLock {
                startInternal()
            }
        }
    }

    fun stop() {
        scope.launch {
            mutex.withLock {
                stopInternal()
            }
        }
    }

    fun regeneratePin() {
        val nextPin = generatePin()
        var activeState: LanWebUiState? = null
        _state.update { s ->
            if (!s.running) {
                s
            } else {
                s.copy(pin = nextPin).also { activeState = it }
            }
        }
        activeState?.let(::refreshNotification)
    }

    fun refreshNetwork() {
        val ip = lanIpProvider()
        var activeState: LanWebUiState? = null
        _state.update { s ->
            val updated = s.copy(lanIp = ip)
            if (updated.running && ip != s.lanIp) activeState = updated
            updated
        }
        activeState?.let(::refreshNotification)
    }

    private fun startInternal() {
        if (server?.isRunning == true) return
        stopServerOnly()

        val lanIp = lanIpProvider()
        val pin = generatePin()
        var started: LanWebServer? = null
        var lastErr: Throwable? = null

        val candidatePorts = (DEFAULT_PORT..MAX_FALLBACK_PORT).toList() + 0
        for (candidate in candidatePorts) {
            val srv =
                LanWebServer(
                    repo = repo,
                    assetOpener = { path -> context.assets.open(path) },
                    host = "0.0.0.0",
                    port = candidate,
                    pinProvider = { _state.value.pin },
                    onActivity = { recordActivity() },
                    clock = clock,
                    settingsProvider = settingsProvider,
                    shiftCourseTitle = shiftCourseTitle,
                    subscribedEventsProvider = subscribedEventsProvider,
                    mcpStatusProvider = ::buildMcpStatus,
                )
            val result = runCatching { srv.start() }
            if (result.isSuccess) {
                started = srv
                break
            } else {
                lastErr = result.exceptionOrNull()
                srv.stop()
            }
        }

        if (started == null) {
            _state.update {
                it.copy(
                    running = false,
                    lanIp = lanIp,
                    pin = "",
                    expiresAtMs = null,
                    lastActivityMs = null,
                    lastError = lastErr?.message ?: lastErr?.let { e -> e::class.simpleName } ?: "启动失败",
                )
            }
            return
        }

        server = started
        val now = clock()
        val expiresAt = now + IDLE_TIMEOUT_MS
        _state.value =
            LanWebUiState(
                running = true,
                port = started.boundPort,
                lanIp = lanIp,
                pin = pin,
                expiresAtMs = expiresAt,
                lastActivityMs = now,
                lastError = null,
            )
        startWatchdog()
        registerNetworkCallback()
        LanWebService.start(context)
    }

    private fun stopInternal() {
        unregisterNetworkCallback()
        stopServerOnly()
        _state.update {
            it.copy(
                running = false,
                pin = "",
                expiresAtMs = null,
                lastActivityMs = null,
            )
        }
        LanWebService.stop(context)
        Notifications.cancelLanWebNotification(context)
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull() ?: return
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scheduleNetworkRefresh()
                }

                override fun onLost(network: Network) {
                    scheduleNetworkRefresh()
                }

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties,
                ) {
                    scheduleNetworkRefresh()
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    scheduleNetworkRefresh()
                }
            }
        val registered =
            runCatching {
                cm.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
            }.isSuccess
        if (registered) {
            networkCallback = callback
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull() ?: return
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

    private fun scheduleNetworkRefresh() {
        if (!_state.value.running) return
        scope.launch { refreshNetwork() }
    }

    private fun stopServerOnly() {
        watchdogJob?.cancel()
        watchdogJob = null
        server?.stop()
        server = null
    }

    private fun recordActivity() {
        val now = clock()
        val expiresAt = now + IDLE_TIMEOUT_MS
        _state.update { s ->
            if (!s.running) s else s.copy(lastActivityMs = now, expiresAtMs = expiresAt)
        }
    }

    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob =
            scope.launch {
                while (isActive) {
                    val s = _state.value
                    if (!s.running) break
                    val expiresAt = s.expiresAtMs ?: break
                    val remaining = expiresAt - clock()
                    if (remaining <= 0L) {
                        mutex.withLock {
                            val latest = _state.value
                            if (latest.running && (latest.expiresAtMs ?: 0L) <= clock()) {
                                stopInternal()
                            }
                        }
                        break
                    }
                    delay(remaining.coerceAtMost(WATCHDOG_POLL_MS))
                }
            }
    }

    private fun refreshNotification(s: LanWebUiState) {
        Notifications.updateLanWebNotification(
            ctx = context,
            url = s.url ?: s.adbUrl,
            pin = s.pin,
            stopIntent = LanWebService.stopPendingIntent(context),
        )
    }

    private fun generatePin(): String = random.nextInt(1_000_000).toString().padStart(6, '0')

    private fun buildMcpStatus(): McpStatusPayload {
        val manager = mcp ?: return McpStatusPayload.unavailable(toolCount = mcpToolCount)
        val s = manager.state.value
        val port = if (s.running) s.boundPort else s.prefs.port
        val lanEndpoint = s.lanIp?.takeIf { it.isNotBlank() }?.let { "http://$it:$port/mcp" }
        val configJson = runCatching { manager.clientConfigJson() }.getOrDefault("")
        return McpStatusPayload(
            running = s.running,
            host = s.endpointHost,
            port = port,
            endpoint = s.endpointUrl,
            lanEndpoint = lanEndpoint,
            allowLan = s.prefs.allowLan,
            hasToken = s.token.isNotBlank(),
            mcpServersJson = configJson,
            toolCount = mcpToolCount,
        )
    }

    companion object {
        const val DEFAULT_PORT = 17531
        const val MAX_FALLBACK_PORT = 17541
        const val IDLE_TIMEOUT_MS = 20L * 60_000L
        private const val WATCHDOG_POLL_MS = 30_000L

        fun detectLanIpv4(): String? =
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
                var fallback: String? = null
                while (ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    val name = iface.name.lowercase()
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap")) {
                                return ip
                            }
                            if (fallback == null) fallback = ip
                        }
                    }
                }
                fallback
            }.getOrNull()
    }
}
