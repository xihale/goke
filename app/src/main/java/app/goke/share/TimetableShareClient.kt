package app.goke.share

import app.goke.core.export.SharedCourse
import app.goke.core.export.SharedCourseException
import app.goke.core.export.SharedSemester
import app.goke.core.export.SharedTimetable
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.net.HttpUrlConnectionHelpers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** 课表快速分享相关错误。[status] 为 HTTP 状态码，网络错误时为 0。 */
class ShareException(
    message: String,
    val status: Int = 0,
) : Exception(message)

@Serializable
data class SharedTimetableBody(
    val semester: SharedSemester,
    val courses: List<SharedCourse>,
    val exceptions: List<SharedCourseException> = emptyList(),
)

@Serializable
data class PutShareRequest(
    val studentId: String,
    val manageToken: String? = null,
    val name: String,
    val expiresAt: Long,
    val timetable: SharedTimetableBody,
)

@Serializable
data class PutShareResponse(
    val code: String,
    val shareUrl: String,
    val manageToken: String? = null,
    val name: String,
    val updatedAt: Long,
    val expiresAt: Long,
    val experimental: Boolean = true,
)

@Serializable
data class ShareStatusRequest(
    val studentId: String,
    val manageToken: String,
)

@Serializable
data class ShareStatusResponse(
    val exists: Boolean = false,
    val code: String? = null,
    val shareUrl: String? = null,
    val name: String? = null,
    val semesterName: String? = null,
    val updatedAt: Long? = null,
    val expiresAt: Long? = null,
)

@Serializable
data class DeleteShareRequest(
    val studentId: String,
    val manageToken: String,
)

@Serializable
data class DeleteShareResponse(
    val deleted: Boolean = false,
)

@Serializable
private data class ShareErrorBody(
    val error: String = "",
    val message: String = "",
)

/** 课表快速分享 HTTP 客户端：只依赖 HttpURLConnection + kotlinx.serialization。 */
class TimetableShareClient(
    baseUrl: String,
) {
    private val base = normalizeUrl(baseUrl) ?: throw ShareException("服务器地址不正确")
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    suspend fun putShare(req: PutShareRequest): PutShareResponse =
        call("PUT", "/share", json.encodeToString(PutShareRequest.serializer(), req))
            ?.let { json.decodeFromString(PutShareResponse.serializer(), it) }
            ?: fail()

    suspend fun status(req: ShareStatusRequest): ShareStatusResponse =
        call("POST", "/share/status", json.encodeToString(ShareStatusRequest.serializer(), req))
            ?.let { json.decodeFromString(ShareStatusResponse.serializer(), it) }
            ?: fail()

    suspend fun delete(req: DeleteShareRequest): DeleteShareResponse =
        call("DELETE", "/share", json.encodeToString(DeleteShareRequest.serializer(), req))
            ?.let { json.decodeFromString(DeleteShareResponse.serializer(), it) }
            ?: fail()

    /** 按分享码拉取 `goke.timetable.v1` 结构化课表载荷。 */
    suspend fun getShare(code: String): SharedTimetablePayload {
        val cleanCode = code.trim()
        if (!SHARE_CODE_RE.matches(cleanCode)) {
            throw ShareException("分享码格式不正确", 400)
        }
        val encoded = URLEncoder.encode(cleanCode, Charsets.UTF_8.name())
        val raw =
            try {
                call("GET", "/share/$encoded", null)
            } catch (e: ShareException) {
                if (e.status == 404 || e.status == 410) {
                    throw ShareException("分享链接不存在或已过期，请让同学重新生成后再试", e.status)
                }
                throw e
            }
        val body = raw ?: fail()
        return runCatching { SharedTimetable.fromJson(body) }
            .getOrElse { throw ShareException("课表数据格式不正确，请重试") }
    }

    private fun fail(): Nothing = throw ShareException("服务器返回了空响应")

    private suspend fun call(
        method: String,
        path: String,
        body: String?,
    ): String? =
        withContext(Dispatchers.IO) {
            val conn = URL("$base/api/v1$path").openConnection() as HttpURLConnection
            var responseCode = -1
            var streamConsumed = false
            var shouldDisconnect = false
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                responseCode = code
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text =
                    if (stream != null) {
                        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.also {
                            streamConsumed = true
                        }
                    } else {
                        ""
                    }
                if (code !in 200..299) {
                    val msg = runCatching { json.decodeFromString(ShareErrorBody.serializer(), text).message }.getOrNull().orEmpty()
                    val fallback =
                        if (code == 404 || code == 410) {
                            "分享链接不存在或已过期，请让同学重新生成后再试"
                        } else {
                            "服务器返回 $code"
                        }
                    throw ShareException(msg.ifBlank { fallback }, code)
                }
                text.ifBlank { null }
            } catch (e: ShareException) {
                throw e
            } catch (e: IOException) {
                shouldDisconnect = true
                throw ShareException("无法连接到服务器：${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (shouldDisconnect || (!streamConsumed && responseCode <= 0)) {
                    conn.disconnect()
                } else if (!streamConsumed) {
                    HttpUrlConnectionHelpers.drainAndClose(conn, responseCode)
                }
            }
        }

    data class ParsedShareReference(
        val code: String,
        val serverUrl: String? = null,
    )

    companion object {
        private val SHARE_CODE_RE = Regex("^[A-Za-z0-9_-]{6,32}$")
        private val URL_IN_TEXT_RE = Regex("(?:https?|goke)://[A-Za-z0-9._~:/?#\\[\\]@!$&'*+,;=%-]+", RegexOption.IGNORE_CASE)

        /** 规范化分享服务器地址：补全协议（缺省 https）、去掉末尾斜杠；无法识别时返回 null。 */
        fun normalizeUrl(input: String): String? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "https://$s"
            s = s.trimEnd('/')
            val ok =
                runCatching { URL(s) }
                    .getOrNull()
                    ?.let { (it.protocol == "http" || it.protocol == "https") && it.host.isNotEmpty() }
                    ?: false
            return if (ok) s else null
        }

        private const val MAX_SHARE_LINK_PARSE_DEPTH = 2

        /**
         * 解析用户粘贴的分享链接、分享码或 `goke://share/...` 深链。
         * 支持：
         * - 纯分享码（如 `12345678`）
         * - `https://goke.xeed.ink/s/12345678`
         * - `https://goke.xeed.ink/s/view?code=12345678`
         * - `https://goke.xeed.ink/api/v1/share/12345678`
         * - `goke://share/12345678` / `goke://share?code=12345678` / `goke://share?url=...`
         */
        fun parseShareInput(rawInput: String): ParsedShareReference? = parseShareInput(rawInput, depth = 0)

        private fun parseShareInput(
            rawInput: String,
            depth: Int,
        ): ParsedShareReference? {
            if (depth > MAX_SHARE_LINK_PARSE_DEPTH) return null
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null
            if (SHARE_CODE_RE.matches(trimmed)) {
                return ParsedShareReference(code = trimmed, serverUrl = null)
            }
            val candidate =
                URL_IN_TEXT_RE.find(trimmed)?.value?.trimEnd('.', ',', ';', ')', ']', '}', '。', '，', '！', '？')
                    ?: trimmed
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase().orEmpty()
            val queryParams = parseQuery(uri.rawQuery)

            if (scheme == "goke") {
                if (!uri.host.equals("share", ignoreCase = true)) return null
                queryParams["url"]?.takeIf { it.isNotBlank() }?.let { embedded ->
                    if (depth >= MAX_SHARE_LINK_PARSE_DEPTH) return null
                    return parseShareInput(embedded, depth = depth + 1)
                }
                val code =
                    queryParams["code"]?.takeIf { it.isNotBlank() }
                        ?: uri.path
                            ?.split('/')
                            ?.lastOrNull { it.isNotBlank() }
                if (code != null && SHARE_CODE_RE.matches(code)) {
                    val server = queryParams["server"]?.let(::normalizeUrl)
                    return ParsedShareReference(code = code, serverUrl = server)
                }
                return null
            }

            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val origin = normalizeUrl("$scheme://$host$portPart") ?: return null
            val segments =
                uri.path
                    .orEmpty()
                    .split('/')
                    .filter { it.isNotBlank() }

            val codeFromPath =
                when {
                    segments.size >= 2 && segments[0].equals("s", ignoreCase = true) && !segments[1].equals("view", ignoreCase = true) -> {
                        segments[1]
                    }

                    segments.size >= 4 &&
                        segments[0].equals("api", ignoreCase = true) &&
                        segments[1].equals("v1", ignoreCase = true) &&
                        segments[2].equals("share", ignoreCase = true) -> {
                        segments[3]
                    }

                    else -> {
                        null
                    }
                }
            val code = codeFromPath ?: queryParams["code"]
            if (code != null && SHARE_CODE_RE.matches(code)) {
                return ParsedShareReference(code = code, serverUrl = origin)
            }
            return null
        }

        /**
         * 校验目标服务器是否允许访问：仅允许默认官方服务器或用户已配置的自定义分享服务器。
         * 若 [parsedServerUrl] 指向未配置的第三方域名则返回 null。
         */
        fun resolveAllowedServer(
            parsedServerUrl: String?,
            configuredServerUrl: String,
            defaultServerUrl: String = TimetableShareManager.DEFAULT_SERVER_URL,
        ): String? {
            val normalizedDefault = normalizeUrl(defaultServerUrl)
            val normalizedConfigured = normalizeUrl(configuredServerUrl)
            val effectiveDefault = normalizedConfigured ?: normalizedDefault ?: return null
            if (parsedServerUrl.isNullOrBlank()) {
                return effectiveDefault
            }
            val normalizedTarget = normalizeUrl(parsedServerUrl) ?: return null
            val allowed =
                listOfNotNull(normalizedDefault, normalizedConfigured)
                    .mapNotNull(::originOf)
                    .toSet()
            val targetOrigin = originOf(normalizedTarget) ?: return null
            return if (targetOrigin in allowed) normalizedTarget else null
        }

        private fun originOf(normalizedUrl: String): String? {
            val uri = runCatching { URI(normalizedUrl) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
            val defaultPort = if (scheme == "https") 443 else 80
            val port = if (uri.port == -1 || uri.port == defaultPort) "" else ":${uri.port}"
            return "$scheme://$host$port"
        }

        private fun parseQuery(rawQuery: String?): Map<String, String> {
            if (rawQuery.isNullOrBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val k = if (eq >= 0) pair.substring(0, eq) else pair
                val v = if (eq >= 0) pair.substring(eq + 1) else ""
                val key = runCatching { URLDecoder.decode(k, Charsets.UTF_8.name()) }.getOrDefault(k)
                val value = runCatching { URLDecoder.decode(v, Charsets.UTF_8.name()) }.getOrDefault(v)
                out[key.lowercase()] = value
            }
            return out
        }
    }
}
