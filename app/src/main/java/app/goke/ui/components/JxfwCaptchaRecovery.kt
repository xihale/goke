package app.goke.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.goke.R
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.ui.LocalApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 教务统一认证滑块验证码恢复控制器：封装「准备挑战 → 用户拖动 → 提交校验 → 失败自动换图 → 通过后自动重试」。
 *
 * - 正在请求（[loading] 或 [verifying]）时忽略重复触发，避免并发覆盖挑战状态；
 * - [dismiss] 会取消在途协程并递增会话代际，确保关闭后迟到的响应不会污染状态或误触发 [onRetry]；
 * - 服务端返回 `null` 挑战表示无需验证码，自动关闭抽屉并触发 [onRetry]。
 */
@Stable
internal class JxfwCaptchaRecovery(
    private val scope: CoroutineScope,
    private val usernameProvider: () -> String,
    private val onRetry: () -> Unit,
    private val prepareChallenge: suspend (username: String) -> Result<JxfwSliderChallenge?>,
    private val verifyChallenge: suspend (canvasLength: Int, moveLength: Int, tracks: List<JxfwSliderTrack>) -> Result<Boolean>,
    private val failedMessage: String,
    private val mapError: (Throwable?) -> String,
) {
    /** 抽屉是否打开。 */
    var visible by mutableStateOf(false)
        private set

    /** 当前挑战图；null 表示尚未取到或服务端判定无需验证码。 */
    var challenge by mutableStateOf<JxfwSliderChallenge?>(null)
        private set

    /** 正在准备挑战图。 */
    var loading by mutableStateOf(false)
        private set

    /** 正在提交拖动轨迹校验。 */
    var verifying by mutableStateOf(false)
        private set

    /** 抽屉内展示的错误文案。 */
    var error by mutableStateOf<String?>(null)
        private set

    private var generation = 0
    private var activeJob: Job? = null

    /**
     * 启动应用内滑块验证恢复流程：立即打开抽屉并拉取挑战图；
     * 若服务端判定无需验证码（返回 `null`），自动关闭抽屉并执行 [onRetry]。
     */
    fun start() {
        if (loading || verifying) return
        val username = usernameProvider()
        generation++
        val token = generation
        activeJob?.cancel()
        visible = true
        challenge = null
        error = null
        loading = true
        activeJob =
            scope.launch {
                runPrepare(username = username, token = token, keepError = false)
            }
    }

    /**
     * 登录前静默探测是否需要滑块验证码：
     * - 返回非空挑战时打开抽屉并返回 `true`；
     * - 无需验证码或探测失败降级时保持抽屉关闭并返回 `false`，由调用方直接继续登录。
     */
    suspend fun probe(): Boolean {
        if (loading || verifying) return visible
        val username = usernameProvider()
        generation++
        val token = generation
        activeJob?.cancel()
        activeJob = null
        error = null
        loading = true
        val result =
            try {
                prepareChallenge(username)
            } catch (e: CancellationException) {
                if (token == generation) loading = false
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        if (token != generation) return false
        loading = false
        val next = result.getOrNull()
        return if (next != null) {
            challenge = next
            visible = true
            true
        } else {
            resetState()
            false
        }
    }

    /** 手动换一张新挑战图。 */
    fun refresh() {
        if (!visible || loading || verifying) return
        val username = usernameProvider()
        val token = generation
        error = null
        loading = true
        activeJob =
            scope.launch {
                runPrepare(username = username, token = token, keepError = false)
            }
    }

    /** 提交滑块拖动轨迹：通过则关闭抽屉并自动执行 [onRetry]；失败则展示错误并自动换一张新图。 */
    fun submit(
        canvasLength: Int,
        moveLength: Int,
        tracks: List<JxfwSliderTrack>,
    ) {
        if (!visible || loading || verifying) return
        val username = usernameProvider()
        val token = generation
        verifying = true
        activeJob =
            scope.launch {
                val result =
                    try {
                        verifyChallenge(canvasLength, moveLength, tracks)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                if (token != generation || !visible) return@launch
                verifying = false
                val failure = result.exceptionOrNull()
                if (failure == null && result.getOrNull() == true) {
                    resetState()
                    onRetry()
                    return@launch
                }
                error =
                    if (failure != null) {
                        mapError(failure)
                    } else {
                        failedMessage
                    }
                loading = true
                runPrepare(username = username, token = token, keepError = true)
            }
    }

    /** 关闭抽屉、取消在途请求并清空所有验证码状态。 */
    fun dismiss() {
        generation++
        activeJob?.cancel()
        activeJob = null
        resetState()
    }

    private suspend fun runPrepare(
        username: String,
        token: Int,
        keepError: Boolean,
    ) {
        val result =
            try {
                prepareChallenge(username)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        if (token != generation || !visible) return
        loading = false
        if (result.isSuccess) {
            val next = result.getOrNull()
            if (next == null) {
                resetState()
                onRetry()
            } else {
                challenge = next
                if (!keepError) error = null
            }
        } else {
            challenge = null
            error = mapError(result.exceptionOrNull())
        }
    }

    private fun resetState() {
        visible = false
        challenge = null
        loading = false
        verifying = false
        error = null
    }
}

/** 创建并记住绑定当前教务客户端的滑块验证码恢复控制器。 */
@Composable
internal fun rememberJxfwCaptchaRecovery(
    username: String,
    onRetry: () -> Unit,
    scope: CoroutineScope = rememberCoroutineScope(),
): JxfwCaptchaRecovery {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val latestUsername by rememberUpdatedState(username)
    val latestOnRetry by rememberUpdatedState(onRetry)
    val failedMessage = stringResource(R.string.jxfw_captcha_failed)
    return remember(app, ctx, scope, failedMessage) {
        JxfwCaptchaRecovery(
            scope = scope,
            usernameProvider = { latestUsername },
            onRetry = { latestOnRetry() },
            prepareChallenge = { user -> app.jxfw.prepareLoginCaptcha(user) },
            verifyChallenge = { canvasLength, moveLength, tracks ->
                app.jxfw.verifyLoginCaptcha(canvasLength, moveLength, tracks)
            },
            failedMessage = failedMessage,
            mapError = { failure ->
                ErrorMessageMapper.mapJxfwMessage(ctx, failure, fallbackRes = R.string.jxfw_err_network)
            },
        )
    }
}

/** 渲染共享的滑块验证码底部抽屉宿主。 */
@Composable
internal fun JxfwCaptchaRecoveryHost(recovery: JxfwCaptchaRecovery) {
    if (recovery.visible) {
        SliderCaptchaSheet(
            challenge = recovery.challenge,
            loading = recovery.loading,
            verifying = recovery.verifying,
            error = recovery.error,
            onSubmit = recovery::submit,
            onRefresh = recovery::refresh,
            onDismiss = recovery::dismiss,
        )
    }
}
