package app.goke

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import app.goke.core.util.MintJson
import app.goke.lanweb.LanWebManager
import app.goke.notify.Notifications
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(application = SmokeTestApp::class, sdk = [35])
class LanWebManagerTest {
    private lateinit var app: SmokeTestApp
    private lateinit var scope: CoroutineScope
    private lateinit var manager: LanWebManager
    private val fakeClock = AtomicLong(1_700_000_000_000L)
    private val fakeLanIp = AtomicReference<String?>("192.168.1.10")

    @Before
    fun setUp() =
        runBlocking {
            app = ApplicationProvider.getApplicationContext()
            app.repo.load()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            manager =
                LanWebManager(
                    context = app,
                    repo = app.repo,
                    scope = scope,
                    clock = { fakeClock.get() },
                    lanIpProvider = { fakeLanIp.get() },
                )
        }

    @After
    fun tearDown() {
        manager.stop()
        waitUntil { !manager.state.value.running }
        scope.cancel()
    }

    @Test
    fun networkCallbackRefreshesLanIpAndNotificationAndUnregistersOnStop() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val cm = app.getSystemService(ConnectivityManager::class.java)!!
        val shadowCm = shadowOf(cm)

        manager.start()
        waitUntil { manager.state.value.running && shadowCm.networkCallbacks.isNotEmpty() }

        val initialState = manager.state.value
        assertEquals("192.168.1.10", initialState.lanIp)
        assertTrue(shadowCm.networkCallbacks.isNotEmpty())

        // 模拟后台切换 Wi-Fi 导致局域网 IP 变化
        fakeLanIp.set("192.168.50.88")
        val callback = shadowCm.networkCallbacks.first()
        val activeNetwork = cm.activeNetwork
        callback.onLinkPropertiesChanged(activeNetwork!!, LinkProperties())

        waitUntil { manager.state.value.lanIp == "192.168.50.88" }
        assertEquals("http://192.168.50.88:${initialState.port}", manager.state.value.url)

        val nm = app.getSystemService(NotificationManager::class.java)!!
        waitUntil { shadowOf(nm).getNotification(Notifications.NOTIFY_LAN_WEB_ID) != null }
        val notif = shadowOf(nm).getNotification(Notifications.NOTIFY_LAN_WEB_ID)
        assertNotNull(notif)
        val notifText =
            notif.extras
                .getCharSequence(Notification.EXTRA_TEXT)
                ?.toString()
                .orEmpty()
        assertTrue("Expected updated LAN URL in notification, got: $notifText", notifText.contains("192.168.50.88"))

        // 停止服务后必须注销回调，不泄漏系统监听器
        manager.stop()
        waitUntil { !manager.state.value.running }
        assertTrue(shadowCm.networkCallbacks.isEmpty())
    }

    @Test
    fun passivePollsDoNotExtendIdleTimeoutWhileActiveRequestsDo() {
        manager.start()
        waitUntil { manager.state.value.running }

        val initialState = manager.state.value
        val baseUrl = "http://127.0.0.1:${initialState.port}"

        // 登录触发一次活跃时间记录
        fakeClock.addAndGet(5_000L)
        val loginRes = httpRequest("POST", "$baseUrl/api/v1/login", """{"username":"lan","password":"${initialState.pin}"}""")
        assertEquals(200, loginRes.first)
        val token =
            MintJson
                .parseToJsonElement(loginRes.second)
                .jsonObject["token"]!!
                .jsonPrimitive.content
        val expiresAfterLogin = manager.state.value.expiresAtMs!!

        // 推进 10 分钟后发送被动同步与被动 MCP 轮询，expiresAtMs 不得延后
        fakeClock.addAndGet(10L * 60_000L)
        assertEquals(200, httpRequest("GET", "$baseUrl/api/v1/sync/pull?since=0&limit=50&passive=1", bearer = token).first)
        assertEquals(200, httpRequest("GET", "$baseUrl/api/v1/mcp/status?passive=1", bearer = token).first)
        assertEquals(expiresAfterLogin, manager.state.value.expiresAtMs)

        // 发送主动同步请求，expiresAtMs 应顺延 20 分钟
        fakeClock.addAndGet(60_000L)
        val expectedExtended = fakeClock.get() + LanWebManager.IDLE_TIMEOUT_MS
        assertEquals(200, httpRequest("GET", "$baseUrl/api/v1/sync/pull?since=0&limit=50", bearer = token).first)
        assertEquals(expectedExtended, manager.state.value.expiresAtMs)
        assertFalse(!manager.state.value.running)
    }

    @Test
    fun capabilitiesChangedDoesNotInvokeLanIpProvider() {
        val lanIpCalls = AtomicInteger(0)
        val localManager =
            LanWebManager(
                context = app,
                repo = app.repo,
                scope = scope,
                clock = { fakeClock.get() },
                lanIpProvider = {
                    lanIpCalls.incrementAndGet()
                    fakeLanIp.get()
                },
            )
        val cm = app.getSystemService(ConnectivityManager::class.java)!!
        val shadowCm = shadowOf(cm)

        try {
            localManager.start()
            waitUntil { localManager.state.value.running && shadowCm.networkCallbacks.isNotEmpty() }
            assertEquals("Expected single initial LAN IP scan on start", 1, lanIpCalls.get())

            val callback = shadowCm.networkCallbacks.first()
            val activeNetwork = cm.activeNetwork!!
            repeat(5) {
                callback.onCapabilitiesChanged(activeNetwork, NetworkCapabilities())
            }
            Thread.sleep(LanWebManager.NETWORK_REFRESH_DEBOUNCE_MS + 150L)

            assertEquals("onCapabilitiesChanged must not trigger LAN IP refresh", 1, lanIpCalls.get())
        } finally {
            localManager.stop()
            waitUntil { !localManager.state.value.running }
        }
    }

    @Test
    fun rapidLinkPropertiesChangesCoalesceIntoOneRefreshAndStopCancelsPending() {
        val lanIpCalls = AtomicInteger(0)
        val localManager =
            LanWebManager(
                context = app,
                repo = app.repo,
                scope = scope,
                clock = { fakeClock.get() },
                lanIpProvider = {
                    lanIpCalls.incrementAndGet()
                    fakeLanIp.get()
                },
            )
        val cm = app.getSystemService(ConnectivityManager::class.java)!!
        val shadowCm = shadowOf(cm)

        try {
            localManager.start()
            waitUntil { localManager.state.value.running && shadowCm.networkCallbacks.isNotEmpty() }
            assertEquals(1, lanIpCalls.get())

            val callback = shadowCm.networkCallbacks.first()
            val activeNetwork = cm.activeNetwork!!
            fakeLanIp.set("192.168.50.99")

            repeat(5) {
                callback.onLinkPropertiesChanged(activeNetwork, LinkProperties())
                Thread.sleep(30L)
            }

            waitUntil { lanIpCalls.get() == 2 && localManager.state.value.lanIp == "192.168.50.99" }
            Thread.sleep(LanWebManager.NETWORK_REFRESH_DEBOUNCE_MS + 100L)
            assertEquals("Rapid link property callbacks should coalesce into one refresh", 2, lanIpCalls.get())

            // Stopping while a debounced refresh is pending must cancel it
            fakeLanIp.set("192.168.50.100")
            callback.onLinkPropertiesChanged(activeNetwork, LinkProperties())
            localManager.stop()
            waitUntil { !localManager.state.value.running }
            Thread.sleep(LanWebManager.NETWORK_REFRESH_DEBOUNCE_MS + 100L)
            assertEquals("Pending debounced refresh must be cancelled on stop", 2, lanIpCalls.get())
        } finally {
            localManager.stop()
            waitUntil { !localManager.state.value.running }
        }
    }

    @Test
    fun watchdogSleepsDirectlyUntilIdleDeadlineAndHonorsActivityExtension() {
        val recordedDelays = Collections.synchronizedList(mutableListOf<Long>())
        val nextGate = AtomicReference<CompletableDeferred<Unit>?>(null)
        val localManager =
            LanWebManager(
                context = app,
                repo = app.repo,
                scope = scope,
                clock = { fakeClock.get() },
                lanIpProvider = { fakeLanIp.get() },
                delayFn = { ms ->
                    recordedDelays.add(ms)
                    val gate = CompletableDeferred<Unit>()
                    nextGate.set(gate)
                    gate.await()
                },
            )

        try {
            localManager.start()
            waitUntil { localManager.state.value.running && recordedDelays.size == 1 }
            assertEquals(
                "Watchdog should sleep directly for IDLE_TIMEOUT_MS instead of polling",
                LanWebManager.IDLE_TIMEOUT_MS,
                recordedDelays[0],
            )

            // Active login request 5 minutes before deadline extends expiresAtMs
            val baseUrl = "http://127.0.0.1:${localManager.state.value.port}"
            fakeClock.addAndGet(15L * 60_000L)
            val loginRes =
                httpRequest(
                    "POST",
                    "$baseUrl/api/v1/login",
                    """{"username":"lan","password":"${localManager.state.value.pin}"}""",
                )
            assertEquals(200, loginRes.first)

            // Wake watchdog at original 20-minute deadline; it must stay running and sleep for extended 15 min
            fakeClock.addAndGet(5L * 60_000L)
            nextGate.getAndSet(null)?.complete(Unit)

            waitUntil { recordedDelays.size == 2 }
            assertTrue("Server must remain running after activity extension", localManager.state.value.running)
            assertEquals(15L * 60_000L, recordedDelays[1])

            // Advance past the extended deadline and wake watchdog; server should stop
            fakeClock.addAndGet(15L * 60_000L)
            nextGate.getAndSet(null)?.complete(Unit)

            waitUntil { !localManager.state.value.running }
            assertEquals(2, recordedDelays.size)
        } finally {
            nextGate.getAndSet(null)?.complete(Unit)
            localManager.stop()
            waitUntil { !localManager.state.value.running }
        }
    }

    private fun httpRequest(
        method: String,
        url: String,
        body: String? = null,
        bearer: String? = null,
    ): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to text
    }

    private fun waitUntil(
        timeoutMs: Long = 3_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20L)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", condition())
    }
}
