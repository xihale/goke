package app.goke.data

import app.goke.jxfw.JxfwException
import app.goke.jxfw.TzcsException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class TelemetryFiltersTest {
    @Test
    fun `expected network failures are filtered`() {
        assertTrue(TelemetryFilters.isExpectedNetworkFailure(UnknownHostException("dns fail")))
        assertTrue(TelemetryFilters.isExpectedNetworkFailure(ConnectException("refused")))
        assertTrue(TelemetryFilters.isExpectedNetworkFailure(SocketTimeoutException("timeout")))
        assertTrue(TelemetryFilters.isExpectedNetworkFailure(JxfwException("net", JxfwException.Kind.NETWORK)))
        assertTrue(TelemetryFilters.isExpectedNetworkFailure(TzcsException("net", TzcsException.Kind.NETWORK)))
        assertTrue(TelemetryFilters.shouldDropException(RuntimeException("wrap", UnknownHostException("offline"))))

        assertEquals("UnknownHostException", TelemetryFilters.transientNetworkReason(UnknownHostException("dns")))
        assertNull(TelemetryFilters.transientNetworkReason(IllegalStateException("parser bug")))
    }

    @Test
    fun `user credential and input errors are filtered`() {
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(JxfwException("bad pwd", JxfwException.Kind.CREDENTIALS)))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(JxfwException("need captcha", JxfwException.Kind.CAPTCHA)))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(JxfwException("expired", JxfwException.Kind.SESSION)))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(JxfwException("还未到结课时间!", JxfwException.Kind.REJECTED)))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(TzcsException("bad pwd", TzcsException.Kind.CREDENTIALS)))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(IllegalStateException("账号或密码错误")))
        assertTrue(TelemetryFilters.isUserCredentialOrInputError(IllegalStateException("captcha verification failed")))
        assertTrue(TelemetryFilters.shouldDropException(JxfwException("expired", JxfwException.Kind.SESSION)))
        assertTrue(TelemetryFilters.shouldDropException(JxfwException("还未到结课时间!", JxfwException.Kind.REJECTED)))

        assertFalse(TelemetryFilters.isUserCredentialOrInputError(IllegalStateException("unexpected HTML table layout")))
        assertFalse(TelemetryFilters.shouldDropException(JxfwException("bad html", JxfwException.Kind.PROTOCOL)))
        assertFalse(TelemetryFilters.shouldDropException(JxfwException("unexpected state", JxfwException.Kind.OTHER)))
    }

    @Test
    fun `cancellation exception is filtered`() {
        assertTrue(TelemetryFilters.isCancellation(CancellationException("cancelled")))
        assertTrue(TelemetryFilters.shouldDropException(CancellationException("cancelled")))
    }

    @Test
    fun `sanitizeSensitiveText redacts secrets and query params and caps length`() {
        val raw =
            "GET https://jxfw.gdut.edu.cn/api/list?code=abc&token=xyz#frag " +
                "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload Cookie: JSESSIONID=123456 password=mySecret"
        val clean = TelemetryFilters.sanitizeSensitiveText(raw, maxChars = 300)

        assertFalse(clean.contains("code=abc"))
        assertFalse(clean.contains("token=xyz"))
        assertFalse(clean.contains("#frag"))
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("123456"))
        assertFalse(clean.contains("mySecret"))
        assertTrue(clean.contains("https://jxfw.gdut.edu.cn/api/list"))
        assertTrue(clean.contains("<redacted>"))

        val longText = "a".repeat(800)
        assertEquals(500, TelemetryFilters.sanitizeSensitiveText(longText).length)
    }

    @Test
    fun `sanitizeProperties forces geoip disable and strips sensitive keys and ip`() {
        val cleaned =
            TelemetryFilters.sanitizeProperties(
                mapOf(
                    "source" to "Jxfw",
                    "password" to "secret123",
                    "\$ip" to "1.2.3.4",
                    "\$geoip_city_name" to "Guangzhou",
                    "url" to "https://goke.xeed.ink/share?code=9999",
                ),
            )

        assertEquals(true, cleaned["\$geoip_disable"])
        assertNull(cleaned["password"])
        assertNull(cleaned["\$ip"])
        assertNull(cleaned["\$geoip_city_name"])
        assertEquals("https://goke.xeed.ink/share", cleaned["url"])
        assertEquals("Jxfw", cleaned["source"])
    }

    @Test
    fun `sanitizeProperties recursively redacts nested maps and lists`() {
        val cleaned =
            TelemetryFilters.sanitizeProperties(
                mapOf(
                    "\$exception_list" to
                        listOf(
                            mapOf(
                                "type" to "java.lang.IllegalStateException",
                                "value" to "GET https://jxfw.gdut.edu.cn/login?token=abc&user=1 password=mySecret",
                                "password" to "drop-me",
                                "url" to "https://goke.xeed.ink/callback?code=9999#frag",
                            ),
                        ),
                    "\$exception_steps" to
                        listOf(
                            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload",
                            "a".repeat(800),
                        ),
                ),
            )

        assertEquals(true, cleaned["\$geoip_disable"])
        @Suppress("UNCHECKED_CAST")
        val exceptions = cleaned["\$exception_list"] as List<Map<String, Any>>
        val entry = exceptions.single()
        val entryValue = entry["value"] as String
        assertFalse(entryValue.contains("token=abc"))
        assertFalse(entryValue.contains("mySecret"))
        assertTrue(entryValue.contains("https://jxfw.gdut.edu.cn/login"))
        assertTrue(entryValue.contains("<redacted>"))
        assertNull(entry["password"])
        assertEquals("https://goke.xeed.ink/callback", entry["url"])
        assertNull(entry["\$geoip_disable"])

        @Suppress("UNCHECKED_CAST")
        val steps = cleaned["\$exception_steps"] as List<String>
        assertFalse(steps[0].contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(steps[0].contains("<redacted>"))
        assertEquals(TelemetryFilters.DEFAULT_MAX_TEXT_CHARS, steps[1].length)
    }

    @Test
    fun `shouldDropExceptionEvent drops expected noise and keeps real crashes`() {
        assertTrue(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf("\$exception_list" to listOf(mapOf("type" to "java.net.UnknownHostException", "value" to "dns"))),
            ),
        )
        assertTrue(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf("\$exception_list" to listOf(mapOf("type" to "kotlinx.coroutines.CancellationException", "value" to "cancelled"))),
            ),
        )
        assertTrue(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf("\$exception_list" to listOf(mapOf("type" to "android.os.DeadSystemException", "value" to ""))),
            ),
        )
        assertTrue(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf(
                    "\$exception_list" to
                        listOf(
                            mapOf("type" to "java.lang.RuntimeException", "value" to "wrapper"),
                            mapOf("type" to "java.net.SocketTimeoutException", "value" to "timeout"),
                        ),
                ),
            ),
        )
        assertTrue(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf("\$exception_list" to listOf(mapOf("type" to "app.goke.jxfw.JxfwException", "value" to "账号或密码错误"))),
            ),
        )
        assertFalse(
            TelemetryFilters.shouldDropExceptionEvent(
                mapOf("\$exception_list" to listOf(mapOf("type" to "java.lang.IllegalStateException", "value" to "bad HTML table"))),
            ),
        )
        assertFalse(TelemetryFilters.shouldDropExceptionEvent(emptyMap()))
    }

    @Test
    fun `anonymousShortCode produces 8 uppercase alphanumeric chars`() {
        assertEquals("A1B2C3D4", TelemetryFilters.anonymousShortCode("a1b2-c3d4-e5f6-7890"))
        assertNull(TelemetryFilters.anonymousShortCode("   "))
        assertNull(TelemetryFilters.anonymousShortCode(null))
    }
}
