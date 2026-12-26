package app.goke.core.sync

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class HttpUrlConnectionWebDavTransportTest {
    private fun withServer(block: (server: HttpServer, baseUrl: String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            block(server, baseUrl)
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test
    fun `rejects response when Content-Length exceeds maxResponseBytes without buffering full body`() {
        val bytesWritten = AtomicLong(0)
        withServer { server, baseUrl ->
            server.createContext("/oversized-length") { ex ->
                val totalSize = 2 * 1024 * 1024
                ex.sendResponseHeaders(200, totalSize.toLong())
                val chunk = ByteArray(16 * 1024) { 'A'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        var remaining = totalSize
                        while (remaining > 0) {
                            val toWrite = minOf(chunk.size, remaining)
                            out.write(chunk, 0, toWrite)
                            out.flush()
                            bytesWritten.addAndGet(toWrite.toLong())
                            remaining -= toWrite
                        }
                    }
                }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 4_096)
            val err =
                assertThrows(WebDavException::class.java) {
                    transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/oversized-length"))
                }
            assertEquals(WebDavErrorCode.NETWORK_ERROR, err.code)
            assertEquals(200, err.statusCode)
        }
    }

    @Test
    fun `rejects chunked response exceeding maxResponseBytes without buffering full body`() {
        val bytesWritten = AtomicLong(0)
        withServer { server, baseUrl ->
            server.createContext("/oversized-chunked") { ex ->
                ex.sendResponseHeaders(200, 0)
                val chunk = ByteArray(64 * 1024) { 'B'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        repeat(128) {
                            out.write(chunk)
                            out.flush()
                            bytesWritten.addAndGet(chunk.size.toLong())
                        }
                    }
                }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 4_096)
            val err =
                assertThrows(WebDavException::class.java) {
                    transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/oversized-chunked"))
                }
            assertEquals(WebDavErrorCode.NETWORK_ERROR, err.code)
            assertEquals(200, err.statusCode)
            assertTrue(bytesWritten.get() < 8L * 1024 * 1024, "Expected server stream to abort early, wrote ${bytesWritten.get()}")
        }
    }

    @Test
    fun `rejects oversized error response body`() {
        withServer { server, baseUrl ->
            server.createContext("/oversized-error") { ex ->
                ex.sendResponseHeaders(500, 0)
                val chunk = ByteArray(8 * 1024) { 'E'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        repeat(4) {
                            out.write(chunk)
                            out.flush()
                        }
                    }
                }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 2_048)
            val err =
                assertThrows(WebDavException::class.java) {
                    transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/oversized-error"))
                }
            assertEquals(WebDavErrorCode.NETWORK_ERROR, err.code)
            assertEquals(500, err.statusCode)
        }
    }

    @Test
    fun `fetchRemoteBackup aborts early on 25 MiB chunked server with default cap`() {
        val totalToSend = 25L * 1024 * 1024
        val bytesWritten = AtomicLong(0)
        withServer { server, baseUrl ->
            server.createContext("/goke-sync/backups/backup-20261225-000000.json") { ex ->
                ex.sendResponseHeaders(200, 0)
                val chunk = ByteArray(64 * 1024) { 'X'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        var sent = 0L
                        while (sent < totalToSend) {
                            out.write(chunk)
                            out.flush()
                            sent += chunk.size
                            bytesWritten.addAndGet(chunk.size.toLong())
                        }
                    }
                }
            }

            val config = WebDavConfig(baseUrl, "testuser", "testpass", "/goke-sync", null, true, 5)
            val client = WebDavClient(HttpUrlConnectionWebDavTransport(15_000, 30_000), System::currentTimeMillis)
            val err =
                assertThrows(WebDavException::class.java) {
                    client.fetchRemoteBackup(config, "backup-20261225-000000.json")
                }
            assertEquals(WebDavErrorCode.NETWORK_ERROR, err.code)
            assertTrue(bytesWritten.get() < totalToSend, "Expected client to abort before 25 MiB, wrote ${bytesWritten.get()}")
        }
    }

    @Test
    fun `allows response within maxResponseBytes and does not follow 307 redirect`() {
        val targetHits = AtomicInteger(0)
        withServer { server, baseUrl ->
            server.createContext("/ok") { ex ->
                val payload = "hello-webdav".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            server.createContext("/redirect") { ex ->
                ex.responseHeaders.add("Location", "$baseUrl/target")
                ex.sendResponseHeaders(307, -1)
                ex.close()
            }
            server.createContext("/target") { ex ->
                targetHits.incrementAndGet()
                val payload = "secret".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 4_096)

            val okResp = transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/ok"))
            assertEquals(200, okResp.statusCode)
            assertEquals("hello-webdav", okResp.body.toString(Charsets.UTF_8))

            val redirectResp = transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/redirect"))
            assertEquals(307, redirectResp.statusCode)
            assertEquals("$baseUrl/target", redirectResp.header("Location"))
            assertEquals(0, targetHits.get())
        }
    }
}
