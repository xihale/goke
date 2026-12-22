package app.goke.mcp

import app.goke.BuildConfig
import app.goke.http.BadRequestException
import app.goke.http.PayloadTooLargeException
import app.goke.http.readHttpRequest
import app.goke.http.writeResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest

/**
 * 轻量无状态 MCP Streamable HTTP 服务端（JSON-RPC 2.0 over HTTP/1.1）。
 * 默认仅绑定 `127.0.0.1` 供本机 AI Agent 连接，开启局域网开关后绑定 `0.0.0.0`，全程强制 Bearer 令牌鉴权。
 */
internal class LocalMcpServer(
    private val tools: LocalMcpTools,
    private val host: String = "127.0.0.1",
    private val port: Int = McpPrefs.DEFAULT_PORT,
    private val tokenProvider: () -> String,
    private val onRequest: () -> Unit = {},
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionSemaphore = Semaphore(MAX_CONCURRENT_CONNECTIONS)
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
                bind(InetSocketAddress(InetAddress.getByName(host), port), 32)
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
                            android.util.Log.w("LocalMcpServer", "accept loop error", e)
                            continue
                        }
                    if (!connectionSemaphore.tryAcquire()) {
                        runCatching { client.close() }
                        continue
                    }
                    launch {
                        try {
                            handleClient(client)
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

    private suspend fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 15_000
            val input = BufferedInputStream(sock.getInputStream())
            val output = sock.getOutputStream()
            val req =
                try {
                    readHttpRequest(input, output)
                } catch (_: PayloadTooLargeException) {
                    writeResponse(output, 413, "Payload Too Large", contentType = "text/plain; charset=utf-8", body = "Payload Too Large".toByteArray())
                    return
                } catch (_: BadRequestException) {
                    writeResponse(output, 400, "Bad Request", contentType = "text/plain; charset=utf-8", body = "Bad Request".toByteArray())
                    return
                } catch (e: Throwable) {
                    android.util.Log.w("LocalMcpServer", "handleClient failed", e)
                    return
                } ?: return

            if (req.method == "OPTIONS") {
                writeResponse(output, 204, "No Content", extraHeaders = corsHeaders(), body = ByteArray(0))
                return
            }

            if (req.method == "GET" && req.path == "/health") {
                val health =
                    buildJsonObject {
                        put("ok", true)
                        put("name", SERVER_NAME)
                        put("version", BuildConfig.VERSION_NAME)
                    }
                writeJson(output, 200, "OK", health)
                return
            }

            if (req.path != "/mcp" && req.path != "/") {
                writeResponse(output, 404, "Not Found", contentType = "text/plain; charset=utf-8", body = "Not Found".toByteArray())
                return
            }

            if (!authorized(req.headers["authorization"], tokenProvider())) {
                writeResponse(
                    output,
                    401,
                    "Unauthorized",
                    extraHeaders = corsHeaders() + ("WWW-Authenticate" to "Bearer realm=\"goke-mcp\""),
                    contentType = "application/json; charset=utf-8",
                    body = """{"error":"unauthorized"}""".toByteArray(),
                )
                return
            }

            // Streamable HTTP 规范：无状态 JSON 服务端不支持服务端主动 SSE 流时，GET /mcp 返回 405；DELETE /mcp 返回 200。
            if (req.method == "GET") {
                writeResponse(
                    output,
                    405,
                    "Method Not Allowed",
                    extraHeaders = corsHeaders() + ("Allow" to "POST, DELETE, OPTIONS"),
                    body = ByteArray(0),
                )
                return
            }
            if (req.method == "DELETE") {
                writeResponse(output, 200, "OK", extraHeaders = corsHeaders(), body = ByteArray(0))
                return
            }
            if (req.method != "POST") {
                writeResponse(
                    output,
                    405,
                    "Method Not Allowed",
                    extraHeaders = corsHeaders() + ("Allow" to "POST, DELETE, OPTIONS"),
                    body = ByteArray(0),
                )
                return
            }

            onRequest()

            val parsed =
                try {
                    json.parseToJsonElement(req.body.toString(Charsets.UTF_8))
                } catch (e: Throwable) {
                    val err = rpcError(JsonNull, -32700, "Parse error: ${e.message}")
                    writeJson(output, 200, "OK", err)
                    return
                }

            when (parsed) {
                is JsonObject -> {
                    val resp = dispatchMessage(parsed)
                    if (resp == null) {
                        writeResponse(output, 202, "Accepted", extraHeaders = corsHeaders(), body = ByteArray(0))
                    } else {
                        writeJson(output, 200, "OK", resp)
                    }
                }

                is JsonArray -> {
                    if (parsed.isEmpty()) {
                        writeJson(output, 200, "OK", rpcError(JsonNull, -32600, "Invalid Request: empty batch"))
                        return
                    }
                    val responses = mutableListOf<JsonObject>()
                    for (item in parsed) {
                        val obj = item as? JsonObject
                        if (obj == null) {
                            responses += rpcError(JsonNull, -32600, "Invalid Request")
                        } else {
                            dispatchMessage(obj)?.let { responses += it }
                        }
                    }
                    if (responses.isEmpty()) {
                        writeResponse(output, 202, "Accepted", extraHeaders = corsHeaders(), body = ByteArray(0))
                    } else {
                        writeJson(output, 200, "OK", JsonArray(responses))
                    }
                }

                else -> {
                    writeJson(output, 200, "OK", rpcError(JsonNull, -32600, "Invalid Request"))
                }
            }
        }
    }

    private suspend fun dispatchMessage(msg: JsonObject): JsonObject? {
        val hasId = "id" in msg && msg["id"] !is JsonNull
        val id = msg["id"] ?: JsonNull
        val method = (msg["method"] as? JsonPrimitive)?.contentOrNull
        if (method.isNullOrBlank()) {
            return if (hasId) rpcError(id, -32600, "Invalid Request: missing method") else null
        }
        // JSON-RPC 通知（无 id，如 notifications/initialized）不产生响应体
        if (!hasId || method.startsWith("notifications/")) {
            return null
        }
        val params = (msg["params"] as? JsonObject) ?: JsonObject(emptyMap())
        return try {
            val result = handleRpcMethod(method, params)
            rpcResult(id, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcMethodException) {
            rpcError(id, e.code, e.message)
        } catch (e: Throwable) {
            rpcError(id, -32603, e.message ?: "Internal error")
        }
    }

    private suspend fun handleRpcMethod(
        method: String,
        params: JsonObject,
    ): JsonElement =
        when (method) {
            "initialize" -> {
                val clientVer = (params["protocolVersion"] as? JsonPrimitive)?.contentOrNull
                val negotiated = if (clientVer in SUPPORTED_VERSIONS) clientVer!! else DEFAULT_PROTOCOL_VERSION
                buildJsonObject {
                    put("protocolVersion", negotiated)
                    putJsonObject("capabilities") {
                        putJsonObject("tools") {
                            put("listChanged", false)
                        }
                        putJsonObject("resources") {
                            put("listChanged", false)
                        }
                    }
                    putJsonObject("serverInfo") {
                        put("name", SERVER_NAME)
                        put("version", BuildConfig.VERSION_NAME)
                    }
                    put(
                        "instructions",
                        "Goke 本地 MCP 服务：可直接查询与修改手机上的课表、调停课、独立日程、排班、考试、日程时间块、待办、清单、回收站与快递，并支持校园只读刷新、空教室查询、空闲时间段计算与 MCP 资源读取。所有修改均记录在操作历史中，支持撤销与重做。",
                    )
                }
            }

            "ping" -> {
                buildJsonObject {}
            }

            "tools/list" -> {
                buildJsonObject {
                    putJsonArray("tools") {
                        for (t in tools.definitions) {
                            add(
                                buildJsonObject {
                                    put("name", t.name)
                                    put("description", t.description)
                                    put("inputSchema", t.inputSchema)
                                },
                            )
                        }
                    }
                }
            }

            "tools/call" -> {
                val toolName =
                    (params["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: throw RpcMethodException(-32602, "Missing tool name")
                val args = (params["arguments"] as? JsonObject) ?: JsonObject(emptyMap())
                try {
                    val out = tools.call(toolName, args)
                    buildJsonObject {
                        putJsonArray("content") {
                            add(
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", json.encodeToString(JsonElement.serializer(), out))
                                },
                            )
                        }
                        put("isError", false)
                    }
                } catch (e: McpToolError) {
                    buildJsonObject {
                        putJsonArray("content") {
                            add(
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", e.message)
                                },
                            )
                        }
                        put("isError", true)
                    }
                }
            }

            "resources/list" -> {
                buildJsonObject {
                    putJsonArray("resources") {
                        for (r in tools.resources) {
                            add(
                                buildJsonObject {
                                    put("uri", r.uri)
                                    put("name", r.name)
                                    put("description", r.description)
                                    put("mimeType", r.mimeType)
                                },
                            )
                        }
                    }
                }
            }

            "resources/read" -> {
                val uri =
                    (params["uri"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: throw RpcMethodException(-32602, "Missing resource uri")
                try {
                    val (def, data) = tools.readResource(uri)
                    buildJsonObject {
                        putJsonArray("contents") {
                            add(
                                buildJsonObject {
                                    put("uri", def.uri)
                                    put("mimeType", def.mimeType)
                                    put("text", json.encodeToString(JsonElement.serializer(), data))
                                },
                            )
                        }
                    }
                } catch (e: McpToolError) {
                    throw RpcMethodException(-32002, e.message)
                }
            }

            else -> {
                throw RpcMethodException(-32601, "Method not found: $method")
            }
        }

    private fun authorized(
        header: String?,
        expectedToken: String,
    ): Boolean {
        if (header.isNullOrBlank() || expectedToken.isBlank()) return false
        val prefix = "Bearer "
        if (!header.startsWith(prefix, ignoreCase = true)) return false
        val provided = header.substring(prefix.length).trim()
        return MessageDigest.isEqual(provided.toByteArray(Charsets.UTF_8), expectedToken.toByteArray(Charsets.UTF_8))
    }

    private fun rpcResult(
        id: JsonElement,
        result: JsonElement,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }

    private fun rpcError(
        id: JsonElement,
        code: Int,
        message: String,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            putJsonObject("error") {
                put("code", code)
                put("message", message)
            }
        }

    private fun writeJson(
        out: OutputStream,
        status: Int,
        reason: String,
        payload: JsonElement,
    ) {
        val bytes = json.encodeToString(JsonElement.serializer(), payload).toByteArray(Charsets.UTF_8)
        writeResponse(
            out = out,
            status = status,
            reason = reason,
            extraHeaders = corsHeaders(),
            contentType = "application/json; charset=utf-8",
            body = bytes,
        )
    }

    private fun corsHeaders(): List<Pair<String, String>> =
        listOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "POST, GET, DELETE, OPTIONS",
            "Access-Control-Allow-Headers" to "Authorization, Content-Type, Accept, Mcp-Session-Id, MCP-Protocol-Version",
        )

    private class RpcMethodException(
        val code: Int,
        override val message: String,
    ) : RuntimeException(message)

    companion object {
        private const val SERVER_NAME = "goke-local"
        private const val DEFAULT_PROTOCOL_VERSION = "2025-03-26"
        private val SUPPORTED_VERSIONS = setOf("2025-06-18", "2025-03-26", "2024-11-05")
        private const val MAX_CONCURRENT_CONNECTIONS = 8
    }
}
