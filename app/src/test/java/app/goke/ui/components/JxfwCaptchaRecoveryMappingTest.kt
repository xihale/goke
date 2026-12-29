package app.goke.ui.components

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.data.Settings
import app.goke.jxfw.JxfwException
import app.goke.ui.LocalApp
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class JxfwCaptchaRecoveryMappingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val sampleChallenge =
        JxfwSliderChallenge(
            background = byteArrayOf(1, 2, 3),
            piece = byteArrayOf(4, 5, 6),
            canvasLength = 280,
            canvasHeight = 155,
        )

    private val sampleTracks = listOf(JxfwSliderTrack(0, 0, 0), JxfwSliderTrack(120, 1, 80))

    @Test
    fun `rememberJxfwCaptchaRecovery maps network TLS HTTP and JxfwException failures`() {
        var prepareResult: Result<JxfwSliderChallenge?> =
            Result.failure(UnknownHostException("Unable to resolve host \"authserver.gdut.edu.cn\""))
        var verifyResult: Result<Boolean> =
            Result.failure(IOException("HTTP 503 Service Unavailable"))

        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true

                override suspend fun prepareLoginCaptcha(username: String): Result<JxfwSliderChallenge?> = prepareResult

                override suspend fun verifyLoginCaptcha(
                    canvasLength: Int,
                    moveLength: Int,
                    tracks: List<JxfwSliderTrack>,
                ): Result<Boolean> = verifyResult
            }

        app.setJxfwForTest(fake)
        try {
            var recovery: JxfwCaptchaRecovery? = null
            rule.setContent {
                CompositionLocalProvider(LocalApp provides app) {
                    GokeTheme(Settings()) {
                        recovery =
                            rememberJxfwCaptchaRecovery(
                                username = "3125000001",
                                onRetry = {},
                            )
                    }
                }
            }
            rule.waitForIdle()
            val controller = requireNotNull(recovery)

            // 1. Raw network error during prepareLoginCaptcha
            rule.runOnIdle { controller.start() }
            rule.waitForIdle()
            assertEquals(ctx.getString(R.string.error_banner_network), controller.error)
            assertFalse(controller.error.orEmpty().contains("UnknownHostException"))

            // 2. TLS handshake error during prepareLoginCaptcha
            prepareResult = Result.failure(SSLHandshakeException("CertPathValidatorException: Trust anchor not found"))
            rule.runOnIdle { controller.refresh() }
            rule.waitForIdle()
            assertEquals(ctx.getString(R.string.error_banner_network), controller.error)
            assertFalse(controller.error.orEmpty().contains("SSLHandshakeException"))

            // 3. HTTP 503 error during verifyLoginCaptcha
            prepareResult = Result.success(sampleChallenge)
            rule.runOnIdle { controller.refresh() }
            rule.waitForIdle()
            assertNotNull(controller.challenge)

            rule.runOnIdle { controller.submit(280, 120, sampleTracks) }
            rule.waitForIdle()
            assertEquals(ctx.getString(R.string.error_banner_server), controller.error)
            assertFalse(controller.error.orEmpty().contains("HTTP 503"))

            // 4. JxfwException(SESSION) during verifyLoginCaptcha
            verifyResult = Result.failure(JxfwException("JSESSIONID expired", JxfwException.Kind.SESSION))
            rule.runOnIdle { controller.submit(280, 120, sampleTracks) }
            rule.waitForIdle()
            assertEquals(ctx.getString(R.string.error_banner_session_expired), controller.error)
            assertFalse(controller.error.orEmpty().contains("JSESSIONID"))
        } finally {
            app.setJxfwForTest(null)
        }
    }
}
