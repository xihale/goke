package app.goke.data

import android.content.Context
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.net.ssl.SSLHandshakeException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PortalReachabilityCheckerTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @Test
    fun classifiesDnsFailureAndLinksVpnFaq() =
        runTest {
            val checker =
                PortalReachabilityChecker(
                    timeoutMs = 5_000,
                    isOnlineProvider = { true },
                    dnsResolver = { host ->
                        if (host == "authserver.gdut.edu.cn") {
                            throw UnknownHostException("Unable to resolve host")
                        }
                        arrayOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))
                    },
                    httpsHeadProber = { _, _ -> throw SocketTimeoutException("connect timed out") },
                )

            val snapshot = checker.runCheck(context)
            assertEquals(2, snapshot.results.size)
            val authResult = snapshot.results[0]
            val jxfwResult = snapshot.results[1]
            assertEquals(PortalProbeStatus.DnsFailure, authResult.status)
            assertEquals(FaqCatalog.ARTICLE_VPN_GUIDE, authResult.recommendedFaqArticleId)
            assertEquals(PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = true), jxfwResult.status)
            assertEquals(FaqCatalog.ARTICLE_PORTAL_TIMEOUT_TLS, jxfwResult.recommendedFaqArticleId)
            assertTrue(snapshot.hasAnyFailure)
            assertFalse(snapshot.allReachable)
        }

    @Test
    fun classifiesReachableOfflineAndTlsFailures() =
        runTest {
            var now = 1_000L
            val reachableChecker =
                PortalReachabilityChecker(
                    clock = {
                        now += 42L
                        now
                    },
                    isOnlineProvider = { true },
                    dnsResolver = { arrayOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2))) },
                    httpsHeadProber = { _, _ -> 302 },
                )
            val okSnap = reachableChecker.runCheck(context)
            assertTrue(okSnap.allReachable)
            assertTrue((okSnap.results[0].status as PortalProbeStatus.Reachable).latencyMs >= 1L)

            val offlineChecker =
                PortalReachabilityChecker(
                    isOnlineProvider = { false },
                    dnsResolver = { error("Should not resolve DNS when offline") },
                    httpsHeadProber = { _, _ -> error("Should not connect when offline") },
                )
            val offlineSnap = offlineChecker.runCheck(context)
            assertTrue(offlineSnap.results.all { it.status == PortalProbeStatus.Offline })

            val tlsChecker =
                PortalReachabilityChecker(
                    isOnlineProvider = { true },
                    dnsResolver = { arrayOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 3))) },
                    httpsHeadProber = { _, _ -> throw SSLHandshakeException("CertPathValidatorException") },
                )
            val tlsSnap = tlsChecker.runCheck(context)
            assertTrue(tlsSnap.results.all { it.status == PortalProbeStatus.ConnectionOrTlsFailure(isTimeout = false) })
        }

    @Test
    fun diagnosticSummaryIncludesPortalStatusAndStripsSensitiveData() {
        val snapshot =
            PortalCheckSnapshot(
                results =
                    listOf(
                        PortalProbeResult(PortalCheckSnapshot.DEFAULT_TARGETS[0], PortalProbeStatus.DnsFailure),
                        PortalProbeResult(PortalCheckSnapshot.DEFAULT_TARGETS[1], PortalProbeStatus.Reachable(88)),
                    ),
                checkedAtMs = 1_700_000_000_000L,
            )
        val rawError =
            "Cookie: JSESSIONID=SECRET_COOKIE_123; CASTGC=TGT-999-abc; ticket=ST-12345; " +
                "student=3122001234; Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig; " +
                "path=/data/user/0/app.goke/files/session.json\n" +
                "\tat app.goke.jxfw.JxfwClient.login(JxfwClient.kt:42)"

        val summary =
            PortalDiagnosticsFormatter.formatSummary(
                snapshot = snapshot,
                networkSummary = "WIFI (validated)",
                recentErrorSummary = rawError,
            )

        assertTrue(summary.contains("Portal[authserver.gdut.edu.cn]: dns_failure"))
        assertTrue(summary.contains("Portal[jxfw.gdut.edu.cn]: reachable(88ms)"))
        assertFalse(summary.contains("SECRET_COOKIE_123"))
        assertFalse(summary.contains("TGT-999-abc"))
        assertFalse(summary.contains("ST-12345"))
        assertFalse(summary.contains("3122001234"))
        assertFalse(summary.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(summary.contains("/data/user/0/app.goke"))
        assertFalse(summary.contains("JxfwClient.kt:42"))
    }

    @Test
    fun diagnosticSummaryFormatsCheckedAtTimestampWithAsciiDigits() {
        val checkedAtMs = 1_700_000_000_000L
        val expectedCheckedAt =
            DateTimeFormatter
                .ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(Instant.ofEpochMilli(checkedAtMs).atZone(ZoneId.systemDefault()))
        val snapshot = PortalCheckSnapshot(checkedAtMs = checkedAtMs)

        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val summary = PortalDiagnosticsFormatter.formatSummary(snapshot = snapshot, networkSummary = "WIFI")
            assertTrue(summary.contains("CheckedAt: $expectedCheckedAt"))
            assertTrue(Regex("""CheckedAt: \d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").containsMatchIn(summary))
        } finally {
            Locale.setDefault(previousLocale)
        }

        val uncheckedSummary =
            PortalDiagnosticsFormatter.formatSummary(
                snapshot = PortalCheckSnapshot(checkedAtMs = null),
                networkSummary = "WIFI",
            )
        assertTrue(uncheckedSummary.contains("CheckedAt: not_checked"))
    }
}
