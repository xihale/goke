package app.goke.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalTcpServerTest {
    @Test
    fun lifecycleStartServesClientsAndStopClosesCleanly() {
        val acceptErrors = CopyOnWriteArrayList<Throwable>()
        val server =
            LocalTcpServer(
                host = "127.0.0.1",
                port = 0,
                maxConcurrentConnections = 4,
                onAcceptError = { acceptErrors.add(it) },
                onClient = { socket ->
                    socket.use { sock ->
                        sock.getOutputStream().write("pong".toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                    }
                },
            )

        assertFalse(server.isRunning)
        assertEquals(0, server.boundPort)

        try {
            server.start()
            assertTrue(server.isRunning)
            val boundPort = server.boundPort
            assertTrue("Expected ephemeral bound port > 0, got $boundPort", boundPort > 0)

            // Idempotent start() should keep the existing socket and port.
            server.start()
            assertTrue(server.isRunning)
            assertEquals(boundPort, server.boundPort)

            val response =
                Socket("127.0.0.1", boundPort).use { client ->
                    client.soTimeout = 3_000
                    client.getInputStream().readBytes().toString(Charsets.US_ASCII)
                }
            assertEquals("pong", response)

            server.stop()
            assertFalse(server.isRunning)
            assertEquals(0, server.boundPort)

            // Idempotent stop() should not throw.
            server.stop()
            assertFalse(server.isRunning)

            var connectFailed = false
            val deadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadline && !connectFailed) {
                try {
                    Socket("127.0.0.1", boundPort).use { }
                    Thread.sleep(20)
                } catch (_: IOException) {
                    connectFailed = true
                }
            }
            assertTrue("Expected connection to fail after stop()", connectFailed)
            assertTrue("Shutdown SocketException should not trigger onAcceptError", acceptErrors.isEmpty())
        } finally {
            server.stop()
        }
    }

    @Test
    fun concurrencyGatingDropsExcessConnectionsAndReleasesPermits() {
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val handledCount = AtomicInteger(0)

        val server =
            LocalTcpServer(
                host = "127.0.0.1",
                port = 0,
                maxConcurrentConnections = 2,
                onClient = { socket ->
                    socket.use { sock ->
                        val id = handledCount.incrementAndGet()
                        if (id <= 2) {
                            entered.countDown()
                            release.await(5, TimeUnit.SECONDS)
                        }
                        sock.getOutputStream().write("ok-$id".toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                    }
                },
            )

        try {
            server.start()
            val port = server.boundPort

            val client1 = Socket("127.0.0.1", port).apply { soTimeout = 5_000 }
            val client2 = Socket("127.0.0.1", port).apply { soTimeout = 5_000 }
            try {
                assertTrue("Timed out waiting for 2 active handlers", entered.await(5, TimeUnit.SECONDS))

                // 3rd concurrent connection exceeds semaphore capacity and must be closed immediately.
                val rejectedRead =
                    Socket("127.0.0.1", port).use { excess ->
                        excess.soTimeout = 3_000
                        try {
                            excess.getInputStream().read()
                        } catch (_: IOException) {
                            -1
                        }
                    }
                assertEquals(-1, rejectedRead)

                // Release first two handlers and confirm they complete normally.
                release.countDown()
                val body1 = client1.getInputStream().readBytes().toString(Charsets.US_ASCII)
                val body2 = client2.getInputStream().readBytes().toString(Charsets.US_ASCII)
                assertTrue(body1.startsWith("ok-"))
                assertTrue(body2.startsWith("ok-"))
            } finally {
                runCatching { client1.close() }
                runCatching { client2.close() }
            }

            // Permits must have been released so a subsequent connection succeeds.
            val afterRelease =
                Socket("127.0.0.1", port).use { client ->
                    client.soTimeout = 3_000
                    client.getInputStream().readBytes().toString(Charsets.US_ASCII)
                }
            assertEquals("ok-3", afterRelease)
        } finally {
            release.countDown()
            server.stop()
        }
    }

    @Test
    fun handlerExceptionStillReleasesSemaphorePermit() {
        val attempts = AtomicInteger(0)
        val server =
            LocalTcpServer(
                host = "127.0.0.1",
                port = 0,
                maxConcurrentConnections = 1,
                onClient = { socket ->
                    socket.use { sock ->
                        if (attempts.incrementAndGet() == 1) {
                            error("simulated handler failure")
                        }
                        sock.getOutputStream().write("recovered".toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                    }
                },
            )

        try {
            server.start()
            val port = server.boundPort

            // First connection triggers an exception inside onClient.
            Socket("127.0.0.1", port).use { first ->
                first.soTimeout = 3_000
                runCatching { first.getInputStream().read() }
            }

            // Retry briefly until the first handler's finally block releases the sole permit.
            var recovered: String? = null
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline && recovered == null) {
                val body =
                    Socket("127.0.0.1", port).use { next ->
                        next.soTimeout = 1_000
                        runCatching { next.getInputStream().readBytes().toString(Charsets.US_ASCII) }.getOrDefault("")
                    }
                if (body == "recovered") {
                    recovered = body
                } else {
                    Thread.sleep(20)
                }
            }
            assertEquals("recovered", recovered)
        } finally {
            server.stop()
        }
    }
}
