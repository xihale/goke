package app.goke.share

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class TimetableShareClientTest {
    @Test
    fun parseShareInput_handlesCodeUrlsAndDeepLinks() {
        val plain = TimetableShareClient.parseShareInput("12345678")
        assertNotNull(plain)
        assertEquals("12345678", plain!!.code)
        assertNull(plain.serverUrl)

        val shortUrl = TimetableShareClient.parseShareInput("这是我的课表：https://goke.xeed.ink/s/87654321，快来看看！")
        assertNotNull(shortUrl)
        assertEquals("87654321", shortUrl!!.code)
        assertEquals("https://goke.xeed.ink", shortUrl.serverUrl)

        val viewUrl = TimetableShareClient.parseShareInput("https://goke.xeed.ink/s/view?code=11223344")
        assertNotNull(viewUrl)
        assertEquals("11223344", viewUrl!!.code)
        assertEquals("https://goke.xeed.ink", viewUrl.serverUrl)

        val apiUrl = TimetableShareClient.parseShareInput("https://custom.example.com:8443/api/v1/share/55667788")
        assertNotNull(apiUrl)
        assertEquals("55667788", apiUrl!!.code)
        assertEquals("https://custom.example.com:8443", apiUrl.serverUrl)

        val deepLinkPath = TimetableShareClient.parseShareInput("goke://share/99887766")
        assertNotNull(deepLinkPath)
        assertEquals("99887766", deepLinkPath!!.code)
        assertNull(deepLinkPath.serverUrl)

        val deepLinkUrl = TimetableShareClient.parseShareInput("goke://share?url=https%3A%2F%2Fgoke.xeed.ink%2Fs%2F44332211")
        assertNotNull(deepLinkUrl)
        assertEquals("44332211", deepLinkUrl!!.code)
        assertEquals("https://goke.xeed.ink", deepLinkUrl.serverUrl)

        val doubleNested =
            TimetableShareClient.parseShareInput(
                "goke://share?url=goke%3A%2F%2Fshare%3Furl%3Dhttps%253A%252F%252Fgoke.xeed.ink%252Fs%252F44332211",
            )
        assertNotNull(doubleNested)
        assertEquals("44332211", doubleNested!!.code)
        assertEquals("https://goke.xeed.ink", doubleNested.serverUrl)

        val tripleNested =
            TimetableShareClient.parseShareInput(
                "goke://share?url=goke%3A%2F%2Fshare%3Furl%3Dgoke%253A%252F%252Fshare%253Furl%253Dhttps%25253A%25252F%25252Fgoke.xeed.ink%25252Fs%25252F44332211",
            )
        assertNull(tripleNested)

        assertNull(TimetableShareClient.parseShareInput("not a valid share"))
        assertNull(TimetableShareClient.parseShareInput("123"))
    }

    @Test
    fun resolveAllowedServer_enforcesDefaultOrConfiguredServerOnly() {
        // Default server allowed
        assertEquals(
            "https://goke.xeed.ink",
            TimetableShareClient.resolveAllowedServer("https://goke.xeed.ink", ""),
        )
        // Untrusted third-party host rejected
        assertNull(
            TimetableShareClient.resolveAllowedServer("https://evil.example.com", ""),
        )
        // User-configured custom server allowed
        assertEquals(
            "https://my.school.edu",
            TimetableShareClient.resolveAllowedServer("https://my.school.edu", "my.school.edu"),
        )
        // Plain code falls back to configured custom server, then default
        assertEquals(
            "https://my.school.edu",
            TimetableShareClient.resolveAllowedServer(null, "https://my.school.edu/"),
        )
        assertEquals(
            "https://goke.xeed.ink",
            TimetableShareClient.resolveAllowedServer(null, ""),
        )
    }

    @Test
    fun getShare_maps404And410ToClearUserFacingError() {
        for (status in listOf(404, 410)) {
            val server = ServerSocket(0)
            val port = server.localPort
            val t =
                thread(start = true) {
                    server.use { ss ->
                        val sock = ss.accept()
                        sock.use { s ->
                            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val resp = "HTTP/1.1 $status Not Found\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}"
                            s.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                            s.getOutputStream().flush()
                        }
                    }
                }
            try {
                val client = TimetableShareClient("http://127.0.0.1:$port")
                var caught: ShareException? = null
                try {
                    runBlocking { client.getShare("12345678") }
                } catch (e: ShareException) {
                    caught = e
                }
                assertNotNull(caught)
                assertEquals(status, caught!!.status)
                assertTrue("Expected friendly error, got: ${caught.message}", caught.message!!.contains("过期") || caught.message!!.contains("不存在"))
            } finally {
                t.join(3000)
            }
        }
    }

    @Test
    fun sequentialCallsReuseSingleTcpConnection() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
        server.createContext("/api/v1/share/") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            if (ex.requestURI.path.endsWith("/missing1")) {
                val body = """{"message":"expired"}""".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(404, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                val body = """{"code":"12345678","url":"https://goke.xeed.ink/s/12345678"}""".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.start()
        try {
            val client = TimetableShareClient("http://127.0.0.1:${server.address.port}")
            runBlocking {
                runCatching { client.getShare("missing1") }
                runCatching { client.getShare("missing1") }
                runCatching { client.getShare("missing1") }
            }
            assertEquals("Expected single reused TCP connection, saw ports=$clientPorts", 1, clientPorts.size)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
