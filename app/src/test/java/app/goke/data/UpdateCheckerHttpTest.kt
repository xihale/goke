package app.goke.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors

class UpdateCheckerHttpTest {
    private suspend fun withServer(block: suspend (server: HttpServer, baseUrl: String) -> Unit) {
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
    fun `redirect manifest fetch and full EOF download reuse a single TCP connection`() =
        runBlocking {
            val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
            val apkPayload = "apk-binary-content".toByteArray(Charsets.UTF_8)
            withServer { server, baseUrl ->
                server.createContext("/latest-redirect") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    val body = "redirecting".toByteArray(Charsets.UTF_8)
                    ex.responseHeaders.add("Location", "/latest.json")
                    ex.sendResponseHeaders(302, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
                server.createContext("/latest.json") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    val body = "[]".toByteArray(Charsets.UTF_8)
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
                server.createContext("/error") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    val body = "unavailable".toByteArray(Charsets.UTF_8)
                    ex.sendResponseHeaders(503, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
                server.createContext("/app.apk") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    ex.sendResponseHeaders(200, apkPayload.size.toLong())
                    ex.responseBody.use { it.write(apkPayload) }
                }

                // 1. Manifest fetch through a 302 redirect.
                val manifest = UpdateChecker.defaultFetchReleasesJson("$baseUrl/latest-redirect")
                assertEquals("[]", manifest)

                // 2. Non-2xx error drains errorStream without breaking keep-alive.
                val err = runCatching { UpdateChecker.defaultFetchReleasesJson("$baseUrl/error") }.exceptionOrNull()
                assertTrue("Expected IOException, got $err", err is IOException)

                // 3. Download stream read to EOF and closed preserves keep-alive.
                val remote = UpdateChecker.defaultOpenDownloadStream("$baseUrl/app.apk")
                val downloaded = remote.stream.use { it.readBytes() }
                remote.close()
                assertArrayEquals(apkPayload, downloaded)

                // 4. Subsequent manifest fetch reuses the same socket.
                val manifest2 = UpdateChecker.defaultFetchReleasesJson("$baseUrl/latest.json")
                assertEquals("[]", manifest2)

                assertEquals("Expected single reused TCP connection, saw ports=$clientPorts", 1, clientPorts.size)
            }
        }

    @Test
    fun `partial download abort disconnects so subsequent request opens a fresh TCP connection`() =
        runBlocking {
            val clientPorts = Collections.synchronizedList(mutableListOf<Int>())
            val largePayload = ByteArray(128 * 1024) { 'P'.code.toByte() }
            withServer { server, baseUrl ->
                server.createContext("/large.apk") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    ex.sendResponseHeaders(200, largePayload.size.toLong())
                    runCatching { ex.responseBody.use { it.write(largePayload) } }
                }
                server.createContext("/ping") { ex ->
                    clientPorts.add(ex.remoteAddress.port)
                    val body = "[]".toByteArray(Charsets.UTF_8)
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }

                val remote = UpdateChecker.defaultOpenDownloadStream("$baseUrl/large.apk")
                val firstByte = remote.stream.read()
                assertEquals('P'.code, firstByte)
                remote.abort()

                val ping = UpdateChecker.defaultFetchReleasesJson("$baseUrl/ping")
                assertEquals("[]", ping)
                assertEquals(2, clientPorts.size)
                assertTrue(
                    "Expected aborted partial download to disconnect and force a new socket, saw ports=$clientPorts",
                    clientPorts[0] != clientPorts[1],
                )
            }
        }
}
