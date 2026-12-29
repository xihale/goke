package app.goke.calendar

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class IcsFeedFetcherTest {
    private fun withServer(block: (server: HttpServer, baseUrl: String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.start()
        try {
            block(server, "http://127.0.0.1:${server.address.port}")
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test
    fun `sequential fetches redirects 304 and errors reuse a single TCP connection`() {
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
        withServer { server, baseUrl ->
            server.createContext("/redirect") { ex ->
                clientPorts.add(ex.remoteAddress.port)
                val body = "moved".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Location", "/feed.ics")
                ex.sendResponseHeaders(302, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/feed.ics") { ex ->
                clientPorts.add(ex.remoteAddress.port)
                if (ex.requestHeaders.getFirst("If-None-Match") == "\"v1\"") {
                    ex.responseHeaders.add("ETag", "\"v1\"")
                    ex.sendResponseHeaders(304, -1)
                    ex.close()
                } else {
                    val body = "BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n".toByteArray(Charsets.UTF_8)
                    ex.responseHeaders.add("ETag", "\"v1\"")
                    ex.responseHeaders.add("Content-Type", "text/calendar; charset=utf-8")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
            }
            server.createContext("/missing.ics") { ex ->
                clientPorts.add(ex.remoteAddress.port)
                val body = "not found".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(404, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }

            val client = HttpIcsFeedClient(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxBytes = 4_096)

            val first = client.fetch("$baseUrl/redirect", etag = null, lastModified = null, allowInsecureHttp = true)
            assertTrue("Expected Success, got $first", first is IcsFetchResult.Success)
            assertEquals("\"v1\"", (first as IcsFetchResult.Success).etag)

            val second = client.fetch("$baseUrl/feed.ics", etag = "\"v1\"", lastModified = null, allowInsecureHttp = true)
            assertTrue("Expected NotModified, got $second", second is IcsFetchResult.NotModified)

            val third = client.fetch("$baseUrl/missing.ics", etag = null, lastModified = null, allowInsecureHttp = true)
            assertEquals(IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "HTTP 404"), third)

            val fourth = client.fetch("$baseUrl/feed.ics", etag = null, lastModified = null, allowInsecureHttp = true)
            assertTrue("Expected Success, got $fourth", fourth is IcsFetchResult.Success)

            assertEquals("Expected single reused TCP connection, saw ports=$clientPorts", 1, clientPorts.size)
        }
    }

    @Test
    fun `oversized responses disconnect and return TOO_LARGE`() {
        withServer { server, baseUrl ->
            server.createContext("/too-large-length") { ex ->
                val body = ByteArray(4_096) { 'A'.code.toByte() }
                ex.sendResponseHeaders(200, body.size.toLong())
                runCatching { ex.responseBody.use { it.write(body) } }
            }
            server.createContext("/too-large-chunked") { ex ->
                ex.sendResponseHeaders(200, 0)
                val chunk = ByteArray(1_024) { 'B'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        repeat(8) {
                            out.write(chunk)
                            out.flush()
                        }
                    }
                }
            }

            val client = HttpIcsFeedClient(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxBytes = 512)
            assertEquals(
                IcsFetchResult.Error(IcsFetchErrorCode.TOO_LARGE),
                client.fetch("$baseUrl/too-large-length", null, null, allowInsecureHttp = true),
            )
            assertEquals(
                IcsFetchResult.Error(IcsFetchErrorCode.TOO_LARGE),
                client.fetch("$baseUrl/too-large-chunked", null, null, allowInsecureHttp = true),
            )
        }
    }

    @Test
    fun `io error mid-body disconnects and returns NETWORK`() {
        val server = ServerSocket(0)
        val port = server.localPort
        val t =
            thread(start = true) {
                server.use { ss ->
                    val sock = ss.accept()
                    sock.use { s ->
                        val header = "HTTP/1.1 200 OK\r\nContent-Length: 1024\r\n\r\npartial"
                        s.getOutputStream().write(header.toByteArray(Charsets.UTF_8))
                        s.getOutputStream().flush()
                        s.setSoLinger(true, 0)
                    }
                }
            }
        try {
            val client = HttpIcsFeedClient(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxBytes = 4_096)
            val result = client.fetch("http://127.0.0.1:$port/broken", null, null, allowInsecureHttp = true)
            assertTrue("Expected NETWORK error, got $result", result is IcsFetchResult.Error && result.code == IcsFetchErrorCode.NETWORK)
        } finally {
            t.join(3_000)
        }
    }
}
