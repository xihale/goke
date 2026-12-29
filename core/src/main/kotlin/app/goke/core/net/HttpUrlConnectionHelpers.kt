package app.goke.core.net

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection

/**
 * Shared [HttpURLConnection] cleanup helpers that preserve HTTP keep-alive connection pooling.
 */
object HttpUrlConnectionHelpers {
    const val DEFAULT_DRAIN_MAX_BYTES: Int = 64 * 1024

    /**
     * Drains and closes the response stream (`inputStream` for `< 400`, `errorStream` for `>= 400`)
     * up to [maxBytes] so the underlying [HttpURLConnection] can return its socket to the keep-alive
     * pool. Calls [HttpURLConnection.disconnect] only when [statusCode] is non-positive, reading or
     * closing throws [IOException], or unread response bytes exceed [maxBytes].
     */
    fun drainAndClose(
        conn: HttpURLConnection,
        statusCode: Int,
        maxBytes: Int = DEFAULT_DRAIN_MAX_BYTES,
    ) {
        if (statusCode <= 0) {
            conn.disconnect()
            return
        }
        val stream =
            try {
                if (statusCode < HttpURLConnection.HTTP_BAD_REQUEST) conn.inputStream else conn.errorStream
            } catch (_: IOException) {
                conn.disconnect()
                return
            } ?: return
        drainAndClose(conn, stream, maxBytes)
    }

    /**
     * Drains remaining unread bytes from an already-opened [stream] up to [maxBytes] and closes it,
     * calling [HttpURLConnection.disconnect] only when reading/closing throws [IOException] or
     * unread bytes exceed [maxBytes].
     */
    fun drainAndClose(
        conn: HttpURLConnection,
        stream: InputStream?,
        maxBytes: Int = DEFAULT_DRAIN_MAX_BYTES,
    ) {
        if (stream == null) return
        val buffer = ByteArray(4096)
        var totalRead = 0
        try {
            stream.use { input ->
                while (true) {
                    val remaining = maxBytes - totalRead
                    if (remaining <= 0) {
                        if (input.read() != -1) {
                            conn.disconnect()
                        }
                        break
                    }
                    val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (read == -1) break
                    totalRead += read
                }
            }
        } catch (_: IOException) {
            conn.disconnect()
        }
    }
}
