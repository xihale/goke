package app.goke.http

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

internal const val MAX_LINE_BYTES = 8 * 1024
internal const val MAX_BODY_BYTES = 2 * 1024 * 1024
internal const val MAX_HEADERS = 64

internal class PayloadTooLargeException : RuntimeException()

internal class BadRequestException(
    message: String,
) : RuntimeException(message)

internal class HttpRequest(
    val method: String,
    val path: String,
    val queryParams: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray,
)

internal fun writeResponse(
    out: OutputStream,
    status: Int,
    reason: String,
    extraHeaders: List<Pair<String, String>> = emptyList(),
    contentType: String? = null,
    body: ByteArray,
) {
    writeHeaderBlock(out, status, reason, extraHeaders, contentType, body.size)
    if (body.isNotEmpty()) out.write(body)
    out.flush()
}

internal fun writeHeadResponse(
    out: OutputStream,
    status: Int,
    reason: String,
    extraHeaders: List<Pair<String, String>>,
    contentType: String,
    contentLength: Int,
) {
    writeHeaderBlock(out, status, reason, extraHeaders, contentType, contentLength)
    out.flush()
}

internal fun writeHeaderBlock(
    out: OutputStream,
    status: Int,
    reason: String,
    extraHeaders: List<Pair<String, String>>,
    contentType: String?,
    contentLength: Int,
) {
    val sb = StringBuilder()
    sb
        .append("HTTP/1.1 ")
        .append(status)
        .append(' ')
        .append(reason)
        .append("\r\n")
    if (contentType != null) {
        sb.append("Content-Type: ").append(contentType).append("\r\n")
    }
    sb.append("Content-Length: ").append(contentLength).append("\r\n")
    sb.append("Connection: close\r\n")
    for ((k, v) in extraHeaders) {
        sb
            .append(k)
            .append(": ")
            .append(v)
            .append("\r\n")
    }
    sb.append("\r\n")
    out.write(sb.toString().toByteArray(Charsets.US_ASCII))
}

internal fun readHttpRequest(
    input: InputStream,
    output: OutputStream,
): HttpRequest? {
    val requestLine = readAsciiLine(input, MAX_LINE_BYTES) ?: return null
    if (requestLine.isEmpty()) return null
    val parts = requestLine.split(' ')
    if (parts.size < 2) return null
    val method = parts[0].uppercase()
    val rawTarget = parts[1]
    val path = rawTarget.substringBefore('?').ifEmpty { "/" }
    val query = rawTarget.substringAfter('?', "")
    val queryParams = parseQueryParams(query)

    val headers = LinkedHashMap<String, String>()
    var headerCount = 0
    while (true) {
        val line = readAsciiLine(input, MAX_LINE_BYTES) ?: throw EOFException("Unexpected EOF in headers")
        if (line.isEmpty()) break
        if (++headerCount > MAX_HEADERS) throw PayloadTooLargeException()
        val colon = line.indexOf(':')
        if (colon > 0) {
            val key = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            headers[key] = value
        }
    }

    if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
        output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    val transferEncoding = headers["transfer-encoding"]?.lowercase().orEmpty()
    val body =
        when {
            transferEncoding.contains("chunked") -> {
                readChunkedBody(input)
            }

            headers.containsKey("content-length") -> {
                val len = headers["content-length"]?.toIntOrNull() ?: 0
                if (len < 0 || len > MAX_BODY_BYTES) throw PayloadTooLargeException()
                readExact(input, len)
            }

            else -> {
                ByteArray(0)
            }
        }
    return HttpRequest(method, path, queryParams, headers, body)
}

internal fun parseQueryParams(query: String): Map<String, String> {
    if (query.isEmpty()) return emptyMap()
    val out = LinkedHashMap<String, String>()
    for (pair in query.split('&')) {
        if (pair.isEmpty()) continue
        val eq = pair.indexOf('=')
        val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
        val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
        val key = runCatching { URLDecoder.decode(rawKey, Charsets.UTF_8.name()) }.getOrDefault(rawKey)
        val value = runCatching { URLDecoder.decode(rawVal, Charsets.UTF_8.name()) }.getOrDefault(rawVal)
        if (key.isNotEmpty()) out[key] = value
    }
    return out
}

internal fun readChunkedBody(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    while (true) {
        val sizeLine = readAsciiLine(input, MAX_LINE_BYTES) ?: throw EOFException("Unexpected EOF in chunk size")
        val hex = sizeLine.substringBefore(';').trim()
        if (hex.isEmpty()) continue
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            throw BadRequestException("Invalid chunk size")
        }
        val normalizedHex = hex.trimStart('0')
        if (normalizedHex.isEmpty()) {
            while (true) {
                val trailer = readAsciiLine(input, MAX_LINE_BYTES) ?: break
                if (trailer.isEmpty()) break
            }
            break
        }
        val chunkSize = normalizedHex.toLongOrNull(16) ?: throw PayloadTooLargeException()
        val remaining = (MAX_BODY_BYTES - out.size()).toLong()
        if (chunkSize > remaining) throw PayloadTooLargeException()
        out.write(readExact(input, chunkSize.toInt()))
        readAsciiLine(input, MAX_LINE_BYTES)
    }
    return out.toByteArray()
}

internal fun readExact(
    input: InputStream,
    len: Int,
): ByteArray {
    if (len < 0) throw BadRequestException("Invalid content length")
    if (len > MAX_BODY_BYTES) throw PayloadTooLargeException()
    if (len == 0) return ByteArray(0)
    val buf = ByteArray(len)
    var off = 0
    while (off < len) {
        val n = input.read(buf, off, len - off)
        if (n < 0) throw EOFException("Unexpected EOF in body")
        off += n
    }
    return buf
}

internal fun readAsciiLine(
    input: InputStream,
    maxBytes: Int,
): String? {
    val buf = ByteArrayOutputStream()
    while (true) {
        val b = input.read()
        if (b < 0) {
            return if (buf.size() == 0) null else buf.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
        }
        if (b == '\n'.code) {
            return buf.toString(Charsets.ISO_8859_1.name()).trimEnd('\r')
        }
        if (buf.size() >= maxBytes) throw PayloadTooLargeException()
        buf.write(b)
    }
}
