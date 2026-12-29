package app.goke.core.net

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

class HttpUrlConnectionHelpersTest {
    @Test
    fun `drainAndClose handles normal exact overflow error stream io exception and non-positive status`() {
        // 1. Normal body within cap -> drained and closed without disconnect.
        val normalConn = FakeHttpURLConnection(inStream = ByteArrayInputStream(ByteArray(32)))
        HttpUrlConnectionHelpers.drainAndClose(normalConn, statusCode = 302, maxBytes = 64)
        assertFalse(normalConn.disconnected)
        assertTrue(normalConn.streamClosed)

        // 2. Exact cap body -> drained to EOF and closed without disconnect.
        val exactConn = FakeHttpURLConnection(inStream = ByteArrayInputStream(ByteArray(64)))
        HttpUrlConnectionHelpers.drainAndClose(exactConn, statusCode = 200, maxBytes = 64)
        assertFalse(exactConn.disconnected)
        assertTrue(exactConn.streamClosed)

        // 3. Body exceeding cap -> disconnected and closed.
        val overflowConn = FakeHttpURLConnection(inStream = ByteArrayInputStream(ByteArray(65)))
        HttpUrlConnectionHelpers.drainAndClose(overflowConn, statusCode = 301, maxBytes = 64)
        assertTrue(overflowConn.disconnected)
        assertTrue(overflowConn.streamClosed)

        // 4. 304 Not Modified with empty stream -> closed without disconnect.
        val notModifiedConn = FakeHttpURLConnection(inStream = ByteArrayInputStream(ByteArray(0)))
        HttpUrlConnectionHelpers.drainAndClose(notModifiedConn, statusCode = 304, maxBytes = 64)
        assertFalse(notModifiedConn.disconnected)
        assertTrue(notModifiedConn.streamClosed)

        // 5. Error status (>= 400) within cap -> drains errorStream without disconnect.
        val errorConn = FakeHttpURLConnection(errStream = ByteArrayInputStream("not found".toByteArray()))
        HttpUrlConnectionHelpers.drainAndClose(errorConn, statusCode = 404, maxBytes = 64)
        assertFalse(errorConn.disconnected)
        assertTrue(errorConn.streamClosed)

        // 6. Error status (>= 400) exceeding cap -> disconnects.
        val largeErrorConn = FakeHttpURLConnection(errStream = ByteArrayInputStream(ByteArray(128)))
        HttpUrlConnectionHelpers.drainAndClose(largeErrorConn, statusCode = 500, maxBytes = 64)
        assertTrue(largeErrorConn.disconnected)
        assertTrue(largeErrorConn.streamClosed)

        // 7. IOException while reading -> disconnects and closes stream.
        val failingStream =
            object : InputStream() {
                override fun read(): Int = throw IOException("boom")
            }
        val ioErrConn = FakeHttpURLConnection(inStream = failingStream)
        HttpUrlConnectionHelpers.drainAndClose(ioErrConn, statusCode = 200, maxBytes = 64)
        assertTrue(ioErrConn.disconnected)
        assertTrue(ioErrConn.streamClosed)

        // 8. IOException when obtaining inputStream -> disconnects.
        val failGetStreamConn = FakeHttpURLConnection(throwOnGetInputStream = true)
        HttpUrlConnectionHelpers.drainAndClose(failGetStreamConn, statusCode = 200, maxBytes = 64)
        assertTrue(failGetStreamConn.disconnected)

        // 9. Non-positive status code -> disconnects immediately.
        val invalidStatusConn = FakeHttpURLConnection(inStream = ByteArrayInputStream(ByteArray(8)))
        HttpUrlConnectionHelpers.drainAndClose(invalidStatusConn, statusCode = -1, maxBytes = 64)
        assertTrue(invalidStatusConn.disconnected)
        assertFalse(invalidStatusConn.streamClosed)
    }

    @Test
    fun `sequential requests using drainAndClose reuse a single loopback TCP connection`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())

        server.createContext("/ok") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            val body = "ok-payload".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/redirect") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            val body = "moved".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Location", "/ok")
            ex.sendResponseHeaders(302, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/not-modified") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            ex.sendResponseHeaders(304, -1)
            ex.close()
        }
        server.createContext("/error") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            val body = "bad request".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(400, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            for (path in listOf("/ok", "/redirect", "/not-modified", "/error", "/ok")) {
                val conn =
                    (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5_000
                        readTimeout = 5_000
                        instanceFollowRedirects = false
                    }
                val code = conn.responseCode
                HttpUrlConnectionHelpers.drainAndClose(conn, code)
            }
            assertEquals(1, clientPorts.size, "Expected single reused TCP connection, saw ports=$clientPorts")
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private class FakeHttpURLConnection(
        private val inStream: InputStream? = null,
        private val errStream: InputStream? = null,
        private val throwOnGetInputStream: Boolean = false,
    ) : HttpURLConnection(URL("http://127.0.0.1/test")) {
        var disconnected: Boolean = false
        var streamClosed: Boolean = false

        private fun trackClose(delegate: InputStream?): InputStream? {
            if (delegate == null) return null
            return object : InputStream() {
                override fun read(): Int = delegate.read()

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int = delegate.read(b, off, len)

                override fun close() {
                    streamClosed = true
                    delegate.close()
                }
            }
        }

        override fun getInputStream(): InputStream {
            if (throwOnGetInputStream) throw IOException("cannot open input stream")
            return trackClose(inStream) ?: throw IOException("no input stream")
        }

        override fun getErrorStream(): InputStream? = trackClose(errStream)

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun connect() = Unit
    }
}
