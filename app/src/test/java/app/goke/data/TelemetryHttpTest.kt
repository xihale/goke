package app.goke.data

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class TelemetryHttpTest {
    @Test
    fun `sequential postTelemetryBatch calls reuse a single TCP connection across 200 and 500 responses`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
        var requestCount = 0

        server.createContext("/batch/") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            ex.requestBody.use { it.readBytes() }
            requestCount++
            if (requestCount == 2) {
                val body = """{"error":"temporary"}""".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(500, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            } else {
                val body = """{"status":1}""".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
        }
        server.start()
        try {
            val sink = PostHogHttpTelemetrySink()
            val endpoint = "http://127.0.0.1:${server.address.port}/batch/"
            assertEquals(200, sink.postTelemetryBatch(endpoint, """{"batch":[]}"""))
            assertEquals(500, sink.postTelemetryBatch(endpoint, """{"batch":[]}"""))
            assertEquals(200, sink.postTelemetryBatch(endpoint, """{"batch":[]}"""))
            assertEquals("Expected single reused TCP connection, saw ports=$clientPorts", 1, clientPorts.size)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test
    fun `postTelemetryBatch returns -1 on network failure`() {
        val server = ServerSocket(0)
        val port = server.localPort
        val t =
            thread(start = true) {
                server.use { ss ->
                    val sock = ss.accept()
                    sock.use { s ->
                        s.setSoLinger(true, 0)
                    }
                }
            }
        try {
            val sink = PostHogHttpTelemetrySink()
            assertEquals(-1, sink.postTelemetryBatch("http://127.0.0.1:$port/batch/", """{"batch":[]}"""))
        } finally {
            t.join(3_000)
        }
    }
}
