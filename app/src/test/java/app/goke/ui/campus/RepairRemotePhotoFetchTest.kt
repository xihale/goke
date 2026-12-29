package app.goke.ui.campus

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors

class RepairRemotePhotoFetchTest {
    @Test
    fun `sequential fetchRemotePhotoBytes calls reuse a single TCP connection and reject oversized bodies`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
        val photoA = "fake-jpeg-a".toByteArray(Charsets.UTF_8)
        val photoB = "fake-jpeg-b".toByteArray(Charsets.UTF_8)

        server.createContext("/photo-a.jpg") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            ex.sendResponseHeaders(200, photoA.size.toLong())
            ex.responseBody.use { it.write(photoA) }
        }
        server.createContext("/photo-b.jpg") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            ex.sendResponseHeaders(200, photoB.size.toLong())
            ex.responseBody.use { it.write(photoB) }
        }
        server.createContext("/missing.jpg") { ex ->
            clientPorts.add(ex.remoteAddress.port)
            val body = "not found".toByteArray(Charsets.UTF_8)
            ex.sendResponseHeaders(404, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/huge.jpg") { ex ->
            val body = ByteArray(2_048) { 'H'.code.toByte() }
            ex.sendResponseHeaders(200, body.size.toLong())
            runCatching { ex.responseBody.use { it.write(body) } }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            assertArrayEquals(photoA, fetchRemotePhotoBytes("$baseUrl/photo-a.jpg", maxBytes = 1_024))
            assertNull(fetchRemotePhotoBytes("$baseUrl/missing.jpg", maxBytes = 1_024))
            assertArrayEquals(photoB, fetchRemotePhotoBytes("$baseUrl/photo-b.jpg", maxBytes = 1_024))
            assertEquals("Expected single reused TCP connection, saw ports=$clientPorts", 1, clientPorts.size)

            assertNull(fetchRemotePhotoBytes("$baseUrl/huge.jpg", maxBytes = 256))
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
