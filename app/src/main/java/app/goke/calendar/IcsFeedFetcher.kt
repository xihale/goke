package app.goke.calendar

import app.goke.core.net.HttpUrlConnectionHelpers
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

sealed interface IcsFetchResult {
    data class Success(
        val body: String,
        val etag: String?,
        val lastModified: String?,
    ) : IcsFetchResult

    data class NotModified(
        val etag: String?,
        val lastModified: String?,
    ) : IcsFetchResult

    data class Error(
        val code: IcsFetchErrorCode,
        val detail: String? = null,
    ) : IcsFetchResult
}

enum class IcsFetchErrorCode {
    NETWORK,
    TIMEOUT,
    HTTP_STATUS,
    TOO_LARGE,
    INSECURE_REDIRECT,
    TOO_MANY_REDIRECTS,
}

fun interface IcsFeedClient {
    fun fetch(
        url: String,
        etag: String?,
        lastModified: String?,
        allowInsecureHttp: Boolean,
    ): IcsFetchResult
}

/**
 * 零额外依赖的远程 ICS HTTP 抓取器：
 * - 15 秒连接与读取超时；
 * - 5 MB 最大响应体限制（先检 Content-Length，再边读边计数）；
 * - 支持条件请求 `If-None-Match` / `If-Modified-Since` 与 HTTP 304 Not Modified；
 * - 手动跟随最多 5 次重定向，并在未授权明文 HTTP 时拒绝 https -> http 降级。
 */
class HttpIcsFeedClient(
    private val connectTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
    private val maxBytes: Int = MAX_RESPONSE_BYTES,
    private val maxRedirects: Int = MAX_REDIRECTS,
) : IcsFeedClient {
    override fun fetch(
        url: String,
        etag: String?,
        lastModified: String?,
        allowInsecureHttp: Boolean,
    ): IcsFetchResult {
        var currentUrl = url
        var redirects = 0
        while (true) {
            var conn: HttpURLConnection? = null
            var responseCode = -1
            var streamConsumed = false
            var shouldDisconnect = false
            try {
                val parsed = URL(currentUrl)
                val scheme = parsed.protocol.lowercase()
                if (scheme != "https" && !(scheme == "http" && allowInsecureHttp)) {
                    return IcsFetchResult.Error(IcsFetchErrorCode.INSECURE_REDIRECT, currentUrl)
                }

                conn =
                    (parsed.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = connectTimeoutMs
                        readTimeout = readTimeoutMs
                        instanceFollowRedirects = false
                        useCaches = false
                        setRequestProperty("Accept", "text/calendar, text/plain;q=0.9, */*;q=0.5")
                        setRequestProperty("User-Agent", USER_AGENT)
                        if (!etag.isNullOrBlank()) {
                            setRequestProperty("If-None-Match", etag)
                        }
                        if (!lastModified.isNullOrBlank()) {
                            setRequestProperty("If-Modified-Since", lastModified)
                        }
                    }

                val code = conn.responseCode
                responseCode = code
                if (code in REDIRECT_CODES) {
                    val location = conn.getHeaderField("Location")?.trim()
                    if (location.isNullOrEmpty()) {
                        return IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "HTTP $code")
                    }
                    if (redirects >= maxRedirects) {
                        return IcsFetchResult.Error(IcsFetchErrorCode.TOO_MANY_REDIRECTS)
                    }
                    val resolved = runCatching { URI(currentUrl).resolve(location).toString() }.getOrNull()
                    if (resolved.isNullOrBlank()) {
                        return IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, "invalid redirect")
                    }
                    val nextScheme = runCatching { URI(resolved).scheme?.lowercase() }.getOrNull()
                    if (nextScheme == "http" && !allowInsecureHttp) {
                        return IcsFetchResult.Error(IcsFetchErrorCode.INSECURE_REDIRECT, resolved)
                    }
                    currentUrl = resolved
                    redirects++
                    continue
                }

                val respEtag = conn.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                val respLastMod = conn.getHeaderField("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }

                if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    return IcsFetchResult.NotModified(
                        etag = respEtag ?: etag,
                        lastModified = respLastMod ?: lastModified,
                    )
                }

                if (code !in 200..299) {
                    return IcsFetchResult.Error(IcsFetchErrorCode.HTTP_STATUS, "HTTP $code")
                }

                val contentLength = conn.contentLengthLong
                if (contentLength > maxBytes) {
                    shouldDisconnect = true
                    return IcsFetchResult.Error(IcsFetchErrorCode.TOO_LARGE)
                }

                val bytes =
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) {
                                shouldDisconnect = true
                                return IcsFetchResult.Error(IcsFetchErrorCode.TOO_LARGE)
                            }
                            out.write(buf, 0, n)
                        }
                        streamConsumed = true
                        out.toByteArray()
                    }
                val charset = parseCharset(conn.contentType) ?: Charsets.UTF_8
                return IcsFetchResult.Success(
                    body = String(bytes, charset),
                    etag = respEtag,
                    lastModified = respLastMod,
                )
            } catch (e: java.net.SocketTimeoutException) {
                shouldDisconnect = true
                return IcsFetchResult.Error(IcsFetchErrorCode.TIMEOUT, e.message)
            } catch (e: IOException) {
                shouldDisconnect = true
                return IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, e.message)
            } catch (e: Exception) {
                shouldDisconnect = true
                return IcsFetchResult.Error(IcsFetchErrorCode.NETWORK, e.message)
            } finally {
                conn?.let { activeConn ->
                    if (shouldDisconnect || (!streamConsumed && responseCode <= 0)) {
                        activeConn.disconnect()
                    } else if (!streamConsumed) {
                        HttpUrlConnectionHelpers.drainAndClose(activeConn, responseCode)
                    }
                }
            }
        }
    }

    private fun parseCharset(contentType: String?): java.nio.charset.Charset? {
        if (contentType.isNullOrBlank()) return null
        val match = Regex("charset=([A-Za-z0-9._-]+)", RegexOption.IGNORE_CASE).find(contentType) ?: return null
        return runCatching {
            java.nio.charset.Charset
                .forName(match.groupValues[1])
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 15_000
        const val MAX_RESPONSE_BYTES = 5 * 1024 * 1024
        const val MAX_REDIRECTS = 5
        private const val USER_AGENT = "Goke-Calendar/1.0"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
