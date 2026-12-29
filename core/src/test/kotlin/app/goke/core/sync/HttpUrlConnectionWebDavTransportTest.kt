package app.goke.core.sync

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.Collections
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

    @Test
    fun `streaming attachment upload and download round-trips with fixed Content-Length and enforces download cap`() {
        var uploadedBody: ByteArray? = null
        var uploadedContentLength: Long? = null
        withServer { server, baseUrl ->
            server.createContext("/goke-sync/attachments/") { ex ->
                when (ex.requestMethod) {
                    "PUT" -> {
                        uploadedContentLength = ex.requestHeaders.getFirst("Content-Length")?.toLongOrNull()
                        uploadedBody = ex.requestBody.use { it.readBytes() }
                        ex.sendResponseHeaders(201, -1)
                        ex.close()
                    }

                    "GET" -> {
                        val body = uploadedBody ?: ByteArray(0)
                        ex.sendResponseHeaders(200, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }

                    else -> {
                        ex.sendResponseHeaders(405, -1)
                        ex.close()
                    }
                }
            }
            server.createContext("/oversized-stream") { ex ->
                ex.sendResponseHeaders(200, 0)
                val chunk = ByteArray(4096) { 'Z'.code.toByte() }
                runCatching {
                    ex.responseBody.use { out ->
                        repeat(16) {
                            out.write(chunk)
                            out.flush()
                        }
                    }
                }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 4_096)
            val client = WebDavClient(transport = transport)
            val config =
                WebDavConfig(
                    serverUrl = baseUrl,
                    username = "u",
                    password = "p",
                    remotePath = "/goke-sync",
                    passphrase = "stream-passphrase",
                    allowInsecureHttp = true,
                )
            val plain = ByteArray(16_384) { (it % 251).toByte() }
            val expectedLength = SyncCrypto.encodedAttachmentBlobLength(plain.size, iterations = 10_000)
            val putResp =
                transport.executeUpload(
                    request =
                        WebDavHttpRequest(
                            method = "PUT",
                            url = "$baseUrl/goke-sync/attachments/notes.bin.enc",
                            headers = mapOf("Content-Type" to "application/json; charset=utf-8"),
                        ),
                    contentLength = expectedLength,
                ) { out ->
                    SyncCrypto.encodeAttachmentBlobToStream(plain, config.passphrase, out, iterations = 10_000)
                }
            assertEquals(201, putResp.statusCode)
            assertEquals(expectedLength, uploadedContentLength)
            assertEquals(expectedLength, uploadedBody!!.size.toLong())

            val downloaded = client.downloadAttachment(config, "notes.bin")
            assertTrue(plain.contentEquals(downloaded))

            val streamErr =
                assertThrows(WebDavException::class.java) {
                    transport.executeDownload(
                        WebDavHttpRequest(method = "GET", url = "$baseUrl/oversized-stream", maxResponseBytes = 4_096),
                    ) { _, _, stream ->
                        stream.readBytes()
                    }
                }
            assertEquals(WebDavErrorCode.NETWORK_ERROR, streamErr.code)
            assertEquals(200, streamErr.statusCode)
        }
    }

    @Test
    fun `sequential requests through HttpUrlConnectionWebDavTransport reuse a single TCP connection`() {
        val clientPorts = Collections.synchronizedSet(LinkedHashSet<Int>())
        withServer { server, baseUrl ->
            server.createContext("/dav/") { ex ->
                clientPorts.add(ex.remoteAddress.port)
                when (ex.requestURI.path) {
                    "/dav/item" -> {
                        when (ex.requestMethod) {
                            "PUT" -> {
                                ex.requestBody.use { it.readBytes() }
                                ex.sendResponseHeaders(201, -1)
                                ex.close()
                            }

                            "GET" -> {
                                val body = "sync-payload".toByteArray(Charsets.UTF_8)
                                ex.sendResponseHeaders(200, body.size.toLong())
                                ex.responseBody.use { it.write(body) }
                            }

                            "DELETE" -> {
                                ex.sendResponseHeaders(204, -1)
                                ex.close()
                            }

                            else -> {
                                ex.sendResponseHeaders(405, -1)
                                ex.close()
                            }
                        }
                    }

                    "/dav/missing" -> {
                        val body = "not found".toByteArray(Charsets.UTF_8)
                        ex.sendResponseHeaders(404, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }

                    "/dav/redirect" -> {
                        val body = "redirecting".toByteArray(Charsets.UTF_8)
                        ex.responseHeaders.add("Location", "$baseUrl/dav/item")
                        ex.sendResponseHeaders(307, body.size.toLong())
                        ex.responseBody.use { it.write(body) }
                    }

                    else -> {
                        ex.sendResponseHeaders(404, -1)
                        ex.close()
                    }
                }
            }

            val transport = HttpUrlConnectionWebDavTransport(connectTimeoutMs = 5_000, readTimeoutMs = 5_000, maxResponseBytes = 16_384)

            val putResp =
                transport.execute(
                    WebDavHttpRequest(method = "PUT", url = "$baseUrl/dav/item", body = "hello".toByteArray(Charsets.UTF_8)),
                )
            assertEquals(201, putResp.statusCode)

            val getResp = transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/dav/item"))
            assertEquals(200, getResp.statusCode)
            assertEquals("sync-payload", getResp.body.toString(Charsets.UTF_8))

            // Partial read in executeDownload drains remaining unread bytes and keeps the socket pooled.
            val firstByte =
                transport.executeDownload(WebDavHttpRequest(method = "GET", url = "$baseUrl/dav/item")) { code, _, stream ->
                    assertEquals(200, code)
                    stream.read()
                }
            assertEquals('s'.code, firstByte)

            val missingResp = transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/dav/missing"))
            assertEquals(404, missingResp.statusCode)

            val redirectResp = transport.execute(WebDavHttpRequest(method = "GET", url = "$baseUrl/dav/redirect"))
            assertEquals(307, redirectResp.statusCode)

            val delResp = transport.execute(WebDavHttpRequest(method = "DELETE", url = "$baseUrl/dav/item"))
            assertEquals(204, delResp.statusCode)

            assertEquals(1, clientPorts.size, "Expected WebDAV requests to reuse one TCP connection, saw ports=$clientPorts")
        }
    }
}
