package app.goke.mcp

import app.goke.core.campus.HotWaterAdapter
import app.goke.core.campus.JxfwAdapter
import app.goke.core.campus.TzcsAdapter
import app.goke.core.campus.WorkStudyAdapter
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.data.Repository
import app.goke.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean

data class McpState(
    val prefs: McpPrefs = McpPrefs(),
    val running: Boolean = false,
    val boundPort: Int = McpPrefs.DEFAULT_PORT,
    val token: String = "",
    val lanIp: String? = null,
    val requestCount: Int = 0,
    val lastRequestAt: Long? = null,
    val lastError: String? = null,
) {
    val endpointHost: String
        get() = if (prefs.allowLan) (lanIp ?: "0.0.0.0") else "127.0.0.1"

    val endpointUrl: String
        get() = "http://$endpointHost:${if (running) boundPort else prefs.port}/mcp"
}

/**
 * 本地 MCP 服务的生命周期控制器：监听 [McpStore] 配置变化启停 [LocalMcpServer]，
 * 并提供一键复制给 Claude Code / Cursor / Cherry Studio / T3 Code 的标准 `mcpServers` JSON。
 */
class LocalMcpManager(
    private val repo: Repository,
    private val store: McpStore,
    private val scope: CoroutineScope,
    private val settings: () -> Settings = { Settings() },
    private val jxfw: JxfwAdapter? = null,
    private val tzcs: TzcsAdapter? = null,
    private val hotWater: HotWaterAdapter? = null,
    private val workStudy: WorkStudyAdapter? = null,
    private val shiftCourseTitle: () -> String = { WorkStudyLogic.DEFAULT_COURSE_TITLE },
    private val lanIpProvider: () -> String? = Companion::detectLanIpv4,
) {
    private val tools =
        LocalMcpTools(
            repo = repo,
            settings = settings,
            jxfw = jxfw,
            tzcs = tzcs,
            hotWater = hotWater,
            workStudy = workStudy,
            shiftCourseTitle = shiftCourseTitle,
        )
    private val mutex = Mutex()
    private val initialized = AtomicBoolean(false)
    private var server: LocalMcpServer? = null
    private var idleJob: Job? = null

    @Volatile
    private var lastActivityMs: Long = 0L
    private val prettyJson = Json { prettyPrint = true }

    private val _state =
        MutableStateFlow(
            McpState(
                prefs = store.prefs.value,
                boundPort = store.prefs.value.port,
            ),
        )
    val state: StateFlow<McpState> = _state.asStateFlow()

    init {
        // 未开启 MCP 时不在冷启动路径触碰 Keystore 或枚举网卡；仅在已开启时自动拉起监听与服务
        if (store.prefs.value.enabled) {
            ensureInitialized()
        }
    }

    /** 按需初始化令牌、局域网地址与配置监听（打开 MCP 设置页或启用 MCP 时调用，幂等）。 */
    fun ensureInitialized() {
        if (!initialized.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            store.prefs.collect { prefs ->
                reconcile(prefs)
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled) ensureInitialized()
        store.update { it.copy(enabled = enabled) }
        if (!enabled && !initialized.get()) {
            _state.update { it.copy(prefs = store.prefs.value, running = false, lastError = null) }
        }
    }

    fun setAllowLan(allowLan: Boolean) {
        ensureInitialized()
        store.update { it.copy(allowLan = allowLan) }
    }

    fun setPort(port: Int) {
        ensureInitialized()
        store.update { it.copy(port = port.coerceIn(1024, 65535)) }
    }

    fun setAutoCloseMinutes(minutes: Int) {
        ensureInitialized()
        store.update { it.copy(autoCloseMinutes = minutes.coerceAtLeast(0)) }
    }

    fun refreshNetwork() {
        val ip = lanIpProvider()
        _state.update { it.copy(lanIp = ip) }
    }

    fun regenerateToken(): String {
        val next = store.regenerateToken()
        _state.update { it.copy(token = next) }
        return next
    }

    fun clientConfigJson(): String {
        val s = _state.value
        val token =
            s.token.ifBlank {
                store.ensureToken().also { ensured ->
                    _state.update { it.copy(token = ensured) }
                }
            }
        val root =
            buildJsonObject {
                putJsonObject("mcpServers") {
                    putJsonObject("goke") {
                        put("type", "http")
                        put("url", s.endpointUrl)
                        putJsonObject("headers") {
                            put("Authorization", "Bearer $token")
                        }
                    }
                }
            }
        return prettyJson.encodeToString(
            kotlinx.serialization.json.JsonObject
                .serializer(),
            root,
        )
    }

    private suspend fun reconcile(prefs: McpPrefs) =
        mutex.withLock {
            idleJob?.cancel()
            idleJob = null
            server?.stop()
            server = null
            val lanIp = lanIpProvider()
            val token = store.ensureToken()
            if (!prefs.enabled) {
                _state.update {
                    it.copy(
                        prefs = prefs,
                        running = false,
                        boundPort = prefs.port,
                        token = token,
                        lanIp = lanIp,
                        lastError = null,
                    )
                }
                return@withLock
            }
            val bindHost = if (prefs.allowLan) "0.0.0.0" else "127.0.0.1"
            val srv =
                LocalMcpServer(
                    tools = tools,
                    host = bindHost,
                    port = prefs.port,
                    tokenProvider = { _state.value.token.ifBlank { store.ensureToken() } },
                    onRequest = {
                        val now = System.currentTimeMillis()
                        lastActivityMs = now
                        _state.update { it.copy(requestCount = it.requestCount + 1, lastRequestAt = now) }
                    },
                )
            runCatching { srv.start() }
                .onSuccess {
                    server = srv
                    lastActivityMs = System.currentTimeMillis()
                    scheduleIdleClose(srv, prefs.autoCloseMinutes)
                    _state.update {
                        it.copy(
                            prefs = prefs,
                            running = true,
                            boundPort = srv.boundPort,
                            token = token,
                            lanIp = lanIp,
                            lastError = null,
                        )
                    }
                }.onFailure { err ->
                    srv.stop()
                    _state.update {
                        it.copy(
                            prefs = prefs,
                            running = false,
                            boundPort = prefs.port,
                            token = token,
                            lanIp = lanIp,
                            lastError = err.message ?: err::class.simpleName,
                        )
                    }
                }
        }

    private fun scheduleIdleClose(
        target: LocalMcpServer,
        timeoutMinutes: Int,
    ) {
        idleJob?.cancel()
        idleJob = null
        if (timeoutMinutes <= 0) return
        val timeoutMs = timeoutMinutes * 60_000L
        idleJob =
            scope.launch(Dispatchers.IO) {
                while (isActive) {
                    val elapsed = System.currentTimeMillis() - lastActivityMs
                    val remaining = timeoutMs - elapsed
                    if (remaining <= 0L) {
                        val shouldClose =
                            mutex.withLock {
                                server === target &&
                                    store.prefs.value.enabled &&
                                    store.prefs.value.autoCloseMinutes == timeoutMinutes &&
                                    (System.currentTimeMillis() - lastActivityMs) >= timeoutMs
                            }
                        if (shouldClose) {
                            store.update { it.copy(enabled = false) }
                            break
                        }
                        delay(1_000L)
                    } else {
                        delay(remaining.coerceAtLeast(1_000L))
                    }
                }
            }
    }

    companion object {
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
