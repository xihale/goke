package app.goke.http

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException

internal class LocalTcpServer(
    private val host: String,
    private val port: Int,
    maxConcurrentConnections: Int,
    private val backlog: Int = 32,
    private val onAcceptError: (Throwable) -> Unit = {},
    private val onClient: suspend (Socket) -> Unit,
) {
    private val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionSemaphore = Semaphore(maxConcurrentConnections)
    private var acceptJob: Job? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: port

    val isRunning: Boolean
        get() = serverSocket?.let { !it.isClosed } == true

    fun start() {
        if (isRunning) return
        val socket =
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName(host), port), backlog)
            }
        serverSocket = socket
        acceptJob =
            serverScope.launch {
                while (isActive && !socket.isClosed) {
                    val client =
                        try {
                            socket.accept()
                        } catch (_: SocketException) {
                            break
                        } catch (e: Throwable) {
                            onAcceptError(e)
                            continue
                        }
                    if (!connectionSemaphore.tryAcquire()) {
                        runCatching { client.close() }
                        continue
                    }
                    serverScope.launch {
                        try {
                            onClient(client)
                        } finally {
                            connectionSemaphore.release()
                        }
                    }
                }
            }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        serverScope.cancel()
    }
}
