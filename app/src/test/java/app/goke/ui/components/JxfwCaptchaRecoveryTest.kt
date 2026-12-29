package app.goke.ui.components

import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JxfwCaptchaRecoveryTest {
    private val sampleChallenge1 =
        JxfwSliderChallenge(
            background = byteArrayOf(1, 2, 3),
            piece = byteArrayOf(4, 5, 6),
            canvasLength = 280,
            canvasHeight = 155,
        )

    private val sampleChallenge2 =
        JxfwSliderChallenge(
            background = byteArrayOf(7, 8, 9),
            piece = byteArrayOf(10, 11, 12),
            canvasLength = 280,
            canvasHeight = 155,
        )

    private val sampleTracks = listOf(JxfwSliderTrack(0, 0, 0), JxfwSliderTrack(120, 1, 80))

    @Test
    fun `start with null challenge closes sheet and auto retries`() =
        runBlocking {
            var retryCount = 0
            var preparedUser: String? = null
            val recovery =
                JxfwCaptchaRecovery(
                    scope = this,
                    usernameProvider = { "3123000001" },
                    onRetry = { retryCount++ },
                    prepareChallenge = { user ->
                        preparedUser = user
                        Result.success(null)
                    },
                    verifyChallenge = { _, _, _ -> error("verify should not be called") },
                    failedMessage = "failed",
                    mapError = { "network error" },
                )

            recovery.start()
            yield()

            assertEquals("3123000001", preparedUser)
            assertEquals(1, retryCount)
            assertFalse(recovery.visible)
            assertNull(recovery.challenge)
            assertFalse(recovery.loading)
            assertFalse(recovery.verifying)
            assertNull(recovery.error)
        }

    @Test
    fun `successful verification closes sheet and auto retries`() =
        runBlocking {
            var retryCount = 0
            var verifiedArgs: Triple<Int, Int, List<JxfwSliderTrack>>? = null
            val recovery =
                JxfwCaptchaRecovery(
                    scope = this,
                    usernameProvider = { "3123000001" },
                    onRetry = { retryCount++ },
                    prepareChallenge = { Result.success(sampleChallenge1) },
                    verifyChallenge = { canvasLength, moveLength, tracks ->
                        verifiedArgs = Triple(canvasLength, moveLength, tracks)
                        Result.success(true)
                    },
                    failedMessage = "failed",
                    mapError = { "network error" },
                )

            recovery.start()
            yield()
            assertTrue(recovery.visible)
            assertEquals(sampleChallenge1, recovery.challenge)
            assertEquals(0, retryCount)

            recovery.submit(280, 120, sampleTracks)
            yield()

            assertEquals(Triple(280, 120, sampleTracks), verifiedArgs)
            assertEquals(1, retryCount)
            assertFalse(recovery.visible)
            assertNull(recovery.challenge)
            assertFalse(recovery.loading)
            assertFalse(recovery.verifying)
            assertNull(recovery.error)
        }

    @Test
    fun `failed verification displays error and refreshes challenge`() =
        runBlocking {
            var retryCount = 0
            var prepareCalls = 0
            val recovery =
                JxfwCaptchaRecovery(
                    scope = this,
                    usernameProvider = { "3123000001" },
                    onRetry = { retryCount++ },
                    prepareChallenge = {
                        prepareCalls++
                        Result.success(if (prepareCalls == 1) sampleChallenge1 else sampleChallenge2)
                    },
                    verifyChallenge = { _, _, _ -> Result.success(false) },
                    failedMessage = "mismatch",
                    mapError = { "network error" },
                )

            recovery.start()
            yield()
            assertEquals(sampleChallenge1, recovery.challenge)

            recovery.submit(280, 100, sampleTracks)
            yield()

            assertEquals(0, retryCount)
            assertEquals(2, prepareCalls)
            assertTrue(recovery.visible)
            assertEquals(sampleChallenge2, recovery.challenge)
            assertEquals("mismatch", recovery.error)
            assertFalse(recovery.loading)
            assertFalse(recovery.verifying)
        }

    @Test
    fun `dismiss resets state and ignores late prepare response`() =
        runBlocking {
            var retryCount = 0
            val pendingPrepare = CompletableDeferred<Result<JxfwSliderChallenge?>>()
            val scope = CoroutineScope(coroutineContext + SupervisorJob())
            try {
                val recovery =
                    JxfwCaptchaRecovery(
                        scope = scope,
                        usernameProvider = { "3123000001" },
                        onRetry = { retryCount++ },
                        prepareChallenge = { pendingPrepare.await() },
                        verifyChallenge = { _, _, _ -> Result.success(true) },
                        failedMessage = "failed",
                        mapError = { "network error" },
                    )

                recovery.start()
                yield()
                assertTrue(recovery.visible)
                assertTrue(recovery.loading)

                recovery.dismiss()
                assertFalse(recovery.visible)
                assertNull(recovery.challenge)
                assertFalse(recovery.loading)
                assertFalse(recovery.verifying)
                assertNull(recovery.error)

                // Complete after dismiss to ensure late response does not re-open sheet or trigger retry.
                pendingPrepare.complete(Result.success(null))
                yield()

                assertEquals(0, retryCount)
                assertFalse(recovery.visible)
                assertNull(recovery.challenge)
                assertNull(recovery.error)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `duplicate start and submit calls while in flight are ignored`() =
        runBlocking {
            var prepareCalls = 0
            var verifyCalls = 0
            val pendingPrepare = CompletableDeferred<Result<JxfwSliderChallenge?>>()
            val pendingVerify = CompletableDeferred<Result<Boolean>>()
            val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
            try {
                val recovery =
                    JxfwCaptchaRecovery(
                        scope = scope,
                        usernameProvider = { "3123000001" },
                        onRetry = {},
                        prepareChallenge = {
                            prepareCalls++
                            pendingPrepare.await()
                        },
                        verifyChallenge = { _, _, _ ->
                            verifyCalls++
                            pendingVerify.await()
                        },
                        failedMessage = "failed",
                        mapError = { "network error" },
                    )

                recovery.start()
                recovery.start()
                recovery.refresh()
                assertEquals(1, prepareCalls)

                pendingPrepare.complete(Result.success(sampleChallenge1))
                assertEquals(sampleChallenge1, recovery.challenge)

                recovery.submit(280, 120, sampleTracks)
                recovery.submit(280, 125, sampleTracks)
                recovery.refresh()
                assertEquals(1, verifyCalls)
                assertEquals(1, prepareCalls)

                pendingVerify.complete(Result.success(true))
                assertFalse(recovery.visible)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `probe opens sheet only when challenge is non null`() =
        runBlocking {
            var nextResult: Result<JxfwSliderChallenge?> = Result.success(null)
            val recovery =
                JxfwCaptchaRecovery(
                    scope = this,
                    usernameProvider = { "3123000001" },
                    onRetry = {},
                    prepareChallenge = { nextResult },
                    verifyChallenge = { _, _, _ -> Result.success(true) },
                    failedMessage = "failed",
                    mapError = { "network error" },
                )

            assertFalse(recovery.probe())
            assertFalse(recovery.visible)

            nextResult = Result.success(sampleChallenge1)
            assertTrue(recovery.probe())
            assertTrue(recovery.visible)
            assertEquals(sampleChallenge1, recovery.challenge)
        }

    @Test
    fun `prepare and verify failures route throwables through mapError instead of raw message`() =
        runBlocking {
            val mappedThrowables = mutableListOf<Throwable?>()
            var prepareResult: Result<JxfwSliderChallenge?> =
                Result.failure(RuntimeException("SSLHandshakeException: certpath"))
            val recovery =
                JxfwCaptchaRecovery(
                    scope = this,
                    usernameProvider = { "3123000001" },
                    onRetry = {},
                    prepareChallenge = { prepareResult },
                    verifyChallenge = { _, _, _ -> Result.failure(IllegalStateException("HTTP 503 Service Unavailable")) },
                    failedMessage = "failed",
                    mapError = { err ->
                        mappedThrowables += err
                        "mapped:${err?.javaClass?.simpleName}"
                    },
                )

            recovery.start()
            yield()
            assertEquals("mapped:RuntimeException", recovery.error)
            assertNull(recovery.challenge)

            prepareResult = Result.success(sampleChallenge1)
            recovery.refresh()
            yield()
            assertEquals(sampleChallenge1, recovery.challenge)
            assertNull(recovery.error)

            recovery.submit(280, 120, sampleTracks)
            yield()
            assertEquals("mapped:IllegalStateException", recovery.error)
            assertEquals(2, mappedThrowables.size)
        }
}
