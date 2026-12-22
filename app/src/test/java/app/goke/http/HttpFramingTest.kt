package app.goke.http

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException

class HttpFramingTest {
    @Test
    fun readHttpRequestParsesMethodPathQueryHeadersAndContentLengthBody() {
        val bodyText = """{"hello":"world"}"""
        val raw =
            buildString {
                append("post /api/v1/pull?cursor=42&tag=a%20b+c HTTP/1.1\r\n")
                append("Host: 127.0.0.1\r\n")
                append("Content-Type: application/json\r\n")
                append("X-Custom:  trimmed value  \r\n")
                append("Content-Length: ${bodyText.toByteArray().size}\r\n")
                append("\r\n")
                append(bodyText)
            }
        val out = ByteArrayOutputStream()
        val req = readHttpRequest(ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)), out)

        assertNotNull(req)
        req!!
        assertEquals("POST", req.method)
        assertEquals("/api/v1/pull", req.path)
        assertEquals(mapOf("cursor" to "42", "tag" to "a b c"), req.queryParams)
        assertEquals("127.0.0.1", req.headers["host"])
        assertEquals("application/json", req.headers["content-type"])
        assertEquals("trimmed value", req.headers["x-custom"])
        assertEquals(bodyText, req.body.toString(Charsets.UTF_8))
        assertEquals(0, out.size())
    }

    @Test
    fun readHttpRequestNormalizesEmptyPathBeforeQueryToRoot() {
        val raw = "GET ?foo=bar HTTP/1.1\r\nHost: localhost\r\n\r\n"
        val req = readHttpRequest(ByteArrayInputStream(raw.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())

        assertNotNull(req)
        assertEquals("/", req!!.path)
        assertEquals(mapOf("foo" to "bar"), req.queryParams)
    }

    @Test
    fun readHttpRequestReturnsNullForEmptyOrMalformedRequestLine() {
        assertNull(readHttpRequest(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream()))
        assertNull(readHttpRequest(ByteArrayInputStream("\r\n".toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream()))
        assertNull(readHttpRequest(ByteArrayInputStream("INVALID\r\n\r\n".toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream()))
    }

    @Test
    fun readHttpRequestHandlesExpect100Continue() {
        val bodyText = "payload"
        val raw =
            "POST /mcp HTTP/1.1\r\n" +
                "Expect: 100-Continue\r\n" +
                "Content-Length: ${bodyText.length}\r\n" +
                "\r\n" +
                bodyText
        val out = ByteArrayOutputStream()
        val req = readHttpRequest(ByteArrayInputStream(raw.toByteArray(Charsets.US_ASCII)), out)

        assertNotNull(req)
        assertEquals("HTTP/1.1 100 Continue\r\n\r\n", out.toString(Charsets.US_ASCII.name()))
        assertEquals(bodyText, req!!.body.toString(Charsets.US_ASCII))
    }

    @Test
    fun readHttpRequestDecodesChunkedBodyWithExtensionsAndTrailers() {
        val raw =
            "POST /mcp HTTP/1.1\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "\r\n" +
                "5;ext=1\r\n" +
                "hello\r\n" +
                "6\r\n" +
                " world\r\n" +
                "0\r\n" +
                "X-Trailer: done\r\n" +
                "\r\n"
        val req = readHttpRequest(ByteArrayInputStream(raw.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())

        assertNotNull(req)
        assertEquals("hello world", req!!.body.toString(Charsets.US_ASCII))
    }

    @Test
    fun parseQueryParamsDecodesUtf8AndHandlesEdgeCases() {
        assertEquals(emptyMap<String, String>(), parseQueryParams(""))
        assertEquals(
            mapOf(
                "name" to "hello world",
                "flag" to "",
                "bad" to "%ZZ",
                "utf8" to "a/b",
            ),
            parseQueryParams("name=hello+world&&flag&=ignored&bad=%ZZ&utf8=a%2Fb"),
        )
    }

    @Test
    fun readAsciiLineEnforcesMaxBytesBoundary() {
        val exactLf = "a".repeat(MAX_LINE_BYTES) + "\n"
        assertEquals("a".repeat(MAX_LINE_BYTES), readAsciiLine(ByteArrayInputStream(exactLf.toByteArray(Charsets.US_ASCII)), MAX_LINE_BYTES))

        val exactCrLf = "a".repeat(MAX_LINE_BYTES - 1) + "\r\n"
        assertEquals("a".repeat(MAX_LINE_BYTES - 1), readAsciiLine(ByteArrayInputStream(exactCrLf.toByteArray(Charsets.US_ASCII)), MAX_LINE_BYTES))

        val tooLong = "a".repeat(MAX_LINE_BYTES + 1) + "\n"
        assertThrows(PayloadTooLargeException::class.java) {
            readAsciiLine(ByteArrayInputStream(tooLong.toByteArray(Charsets.US_ASCII)), MAX_LINE_BYTES)
        }
    }

    @Test
    fun readHttpRequestEnforcesMaxHeadersBoundary() {
        val exactHeaders =
            buildString {
                append("GET / HTTP/1.1\r\n")
                for (i in 1..MAX_HEADERS) {
                    append("X-H-$i: v$i\r\n")
                }
                append("\r\n")
            }
        val okReq = readHttpRequest(ByteArrayInputStream(exactHeaders.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        assertNotNull(okReq)
        assertEquals(MAX_HEADERS, okReq!!.headers.size)

        val tooManyHeaders =
            buildString {
                append("GET / HTTP/1.1\r\n")
                for (i in 1..(MAX_HEADERS + 1)) {
                    append("X-H-$i: v$i\r\n")
                }
                append("\r\n")
            }
        assertThrows(PayloadTooLargeException::class.java) {
            readHttpRequest(ByteArrayInputStream(tooManyHeaders.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        }
    }

    @Test
    fun readHttpRequestEnforcesBodySizeLimitsForContentLengthAndChunked() {
        val tooLargeContentLength =
            "POST /mcp HTTP/1.1\r\n" +
                "Content-Length: ${MAX_BODY_BYTES + 1}\r\n" +
                "\r\n"
        assertThrows(PayloadTooLargeException::class.java) {
            readHttpRequest(ByteArrayInputStream(tooLargeContentLength.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        }

        val negativeContentLength =
            "POST /mcp HTTP/1.1\r\n" +
                "Content-Length: -1\r\n" +
                "\r\n"
        assertThrows(PayloadTooLargeException::class.java) {
            readHttpRequest(ByteArrayInputStream(negativeContentLength.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        }

        val tooLargeChunked =
            "POST /mcp HTTP/1.1\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "\r\n" +
                "${(MAX_BODY_BYTES + 1).toString(16)}\r\n"
        assertThrows(PayloadTooLargeException::class.java) {
            readHttpRequest(ByteArrayInputStream(tooLargeChunked.toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        }
    }

    @Test
    fun readExactAndFramingThrowEofOnTruncatedInput() {
        assertArrayEquals(ByteArray(0), readExact(ByteArrayInputStream(ByteArray(0)), 0))
        assertThrows(EOFException::class.java) {
            readExact(ByteArrayInputStream("ab".toByteArray(Charsets.US_ASCII)), 4)
        }
        assertThrows(EOFException::class.java) {
            readHttpRequest(ByteArrayInputStream("GET / HTTP/1.1\r\nHost: a".toByteArray(Charsets.US_ASCII)), ByteArrayOutputStream())
        }
        assertThrows(BadRequestException::class.java) {
            readChunkedBody(ByteArrayInputStream("not-hex\r\n".toByteArray(Charsets.US_ASCII)))
        }
    }

    @Test
    fun writeResponseAndWriteHeadResponseSerializeExpectedHeadersAndBody() {
        val responseOut = ByteArrayOutputStream()
        writeResponse(
            out = responseOut,
            status = 200,
            reason = "OK",
            extraHeaders = listOf("X-Test" to "1", "Cache-Control" to "no-store"),
            contentType = "application/json; charset=utf-8",
            body = """{"ok":true}""".toByteArray(Charsets.UTF_8),
        )
        assertEquals(
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: 11\r\n" +
                "Connection: close\r\n" +
                "X-Test: 1\r\n" +
                "Cache-Control: no-store\r\n" +
                "\r\n" +
                """{"ok":true}""",
            responseOut.toString(Charsets.UTF_8.name()),
        )

        val noContentOut = ByteArrayOutputStream()
        writeResponse(
            out = noContentOut,
            status = 204,
            reason = "No Content",
            extraHeaders = listOf("X-Frame-Options" to "DENY"),
            contentType = null,
            body = ByteArray(0),
        )
        assertEquals(
            "HTTP/1.1 204 No Content\r\n" +
                "Content-Length: 0\r\n" +
                "Connection: close\r\n" +
                "X-Frame-Options: DENY\r\n" +
                "\r\n",
            noContentOut.toString(Charsets.US_ASCII.name()),
        )

        val headOut = ByteArrayOutputStream()
        writeHeadResponse(
            out = headOut,
            status = 200,
            reason = "OK",
            extraHeaders = listOf("Cache-Control" to "no-cache"),
            contentType = "text/html; charset=utf-8",
            contentLength = 1234,
        )
        assertEquals(
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: 1234\r\n" +
                "Connection: close\r\n" +
                "Cache-Control: no-cache\r\n" +
                "\r\n",
            headOut.toString(Charsets.US_ASCII.name()),
        )
    }
}
