package app.goke.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.jxfw.JxfwSliderTrack
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** 滑块手柄宽度（dp）：拖动上限 = 画布长 - 手柄宽，与官方脚本一致。 */
private const val SLIDER_HANDLE_WIDTH = 40

/** 滑轨高度（dp）。 */
private const val SLIDER_TRACK_HEIGHT = 40

/** 轨迹采样最小间隔（毫秒），照抄官方脚本。 */
private const val TRACK_SAMPLE_INTERVAL_MS = 20L

/** 轨迹采样最小位移（画布单位），照抄官方脚本。 */
private const val TRACK_SAMPLE_MIN_STEP = 2f

/** 加载态占位高度，与模型默认画布高一致。 */
private val LOADING_PLACEHOLDER_HEIGHT = 155.dp

/**
 * 教务统一认证（CAS）滑块拼图验证码。
 *
 * 渲染与上报口径必须与官方脚本（longbow.slidercaptcha.js）完全一致，否则服务端校验不过：
 * - 画布 1dp = 1 画布单位；背景铺满 `(canvasLength - 2) x canvasHeight`，左上角对齐；
 * - 拼图块宽 = `round(原始宽 * canvasLength / 背景原始宽) - 2`，高 = 画布高，纵向从 0 起，横向随拖动位移；
 * - 拖动位移夹在 `[0, canvasLength - 40]`；松手上报 `canvasLength` / `moveLength`（位移取整）与轨迹采样数组。
 */
@Composable
fun SliderCaptchaSheet(
    challenge: JxfwSliderChallenge?,
    loading: Boolean,
    verifying: Boolean,
    error: String?,
    onSubmit: (canvasLength: Int, moveLength: Int, tracks: List<JxfwSliderTrack>) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    SliderCaptchaSheetContent(
        challenge = challenge,
        loading = loading,
        verifying = verifying,
        error = error,
        onSubmit = onSubmit,
        onRefresh = onRefresh,
        onDismiss = onDismiss,
        decodeImages = { current -> withContext(Dispatchers.IO) { decodeCaptchaImages(current) } },
    )
}

@Composable
internal fun SliderCaptchaSheetContent(
    challenge: JxfwSliderChallenge?,
    loading: Boolean,
    verifying: Boolean,
    error: String?,
    onSubmit: (canvasLength: Int, moveLength: Int, tracks: List<JxfwSliderTrack>) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    decodeImages: suspend (JxfwSliderChallenge) -> CaptchaImages?,
) {
    val submit = rememberUpdatedState(onSubmit)
    val latestDecodeImages by rememberUpdatedState(decodeImages)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    val reduce = LocalReduceMotion.current
    val currentReduce by rememberUpdatedState(reduce)
    val scope = rememberCoroutineScope()
    val hint = stringResource(R.string.jxfw_captcha_hint)
    val decodeState by produceState<CaptchaDecodeState>(
        initialValue = if (challenge == null) CaptchaDecodeState.Idle else CaptchaDecodeState.Decoding,
        key1 = challenge,
    ) {
        val current = challenge
        if (current == null) {
            value = CaptchaDecodeState.Idle
            return@produceState
        }
        value = CaptchaDecodeState.Decoding
        val decoded = latestDecodeImages(current)
        value =
            if (decoded != null) {
                CaptchaDecodeState.Ready(current, decoded)
            } else {
                CaptchaDecodeState.DecodeFailed(current)
            }
    }
    val effectiveDecodeState =
        when {
            challenge == null -> CaptchaDecodeState.Idle
            decodeState is CaptchaDecodeState.Ready && (decodeState as CaptchaDecodeState.Ready).challenge === challenge -> decodeState
            decodeState is CaptchaDecodeState.DecodeFailed && (decodeState as CaptchaDecodeState.DecodeFailed).challenge === challenge -> decodeState
            else -> CaptchaDecodeState.Decoding
        }
    val contentState =
        when {
            loading -> {
                SliderCaptchaContentState.Loading
            }

            challenge == null -> {
                SliderCaptchaContentState.LoadFailed
            }

            else -> {
                when (effectiveDecodeState) {
                    is CaptchaDecodeState.Ready -> SliderCaptchaContentState.Ready(challenge, effectiveDecodeState.images)

                    is CaptchaDecodeState.DecodeFailed -> SliderCaptchaContentState.DecodeFailed(challenge)

                    CaptchaDecodeState.Idle,
                    CaptchaDecodeState.Decoding,
                    -> SliderCaptchaContentState.Decoding(challenge)
                }
            }
        }
    // 换图（challenge 变化）时整体重建：位移与轨迹一并归零。
    val drag = remember(challenge) { SliderCaptchaDragState() }
    var wasVerifying by remember(drag) { mutableStateOf(false) }

    LaunchedEffect(drag, verifying, error, reduce) {
        if (verifying) {
            wasVerifying = true
            return@LaunchedEffect
        }
        val shouldReset = wasVerifying || !error.isNullOrBlank()
        if (shouldReset) {
            wasVerifying = false
            if (!drag.dragging && drag.offset.value != 0f) {
                drag.activeOffset = 0f
                if (reduce) {
                    drag.offset.snapTo(0f)
                } else {
                    drag.offset.animateTo(0f, MintTheme.gestureSettleSpec(reduce))
                }
            }
        }
    }

    val showBottomError = !error.isNullOrBlank() && contentState !is SliderCaptchaContentState.LoadFailed
    var lastError by remember { mutableStateOf("") }
    if (showBottomError) lastError = error.orEmpty()

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.jxfw_captcha_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRefresh, enabled = !verifying && !loading) {
                    Text(stringResource(R.string.jxfw_captcha_refresh))
                }
            }
            Spacer(Modifier.height(10.dp))
            val contentFadeSpec = MintTheme.fastEffects<Float>()
            val contentSizeSpec = MintTheme.spec<IntSize>()
            AnimatedContent(
                targetState = contentState,
                transitionSpec = {
                    (fadeIn(contentFadeSpec) togetherWith fadeOut(contentFadeSpec)).using(
                        if (reduce) null else SizeTransform(clip = true) { _, _ -> contentSizeSpec },
                    )
                },
                contentKey = { it.contentKey },
                label = "slider-captcha-content",
            ) { state ->
                when (state) {
                    SliderCaptchaContentState.Loading -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(LOADING_PLACEHOLDER_HEIGHT),
                            contentAlignment = Alignment.Center,
                        ) {
                            CaptchaLoadingPlaceholder()
                        }
                    }

                    SliderCaptchaContentState.LoadFailed -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(LOADING_PLACEHOLDER_HEIGHT),
                            contentAlignment = Alignment.Center,
                        ) {
                            CaptchaRecoveryPanel(
                                message = error?.takeIf { it.isNotBlank() } ?: stringResource(R.string.jxfw_captcha_load_failed),
                                retryEnabled = !verifying && !loading,
                                onRetry = onRefresh,
                            )
                        }
                    }

                    is SliderCaptchaContentState.Decoding -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(state.challenge.canvasLength.dp)
                                        .height(state.challenge.canvasHeight.dp)
                                        .clipToBounds(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CaptchaLoadingPlaceholder()
                            }
                        }
                    }

                    is SliderCaptchaContentState.DecodeFailed -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(state.challenge.canvasLength.dp)
                                        .height(state.challenge.canvasHeight.dp)
                                        .clipToBounds(),
                                contentAlignment = Alignment.Center,
                            ) {
                                CaptchaRecoveryPanel(
                                    message = stringResource(R.string.jxfw_captcha_decode_failed),
                                    retryEnabled = !verifying && !loading,
                                    onRetry = onRefresh,
                                )
                            }
                        }
                    }

                    is SliderCaptchaContentState.Ready -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(state.challenge.canvasLength.dp)
                                        .height(state.challenge.canvasHeight.dp)
                                        .clipToBounds(),
                            ) {
                                Image(
                                    bitmap = state.images.background,
                                    contentDescription = null,
                                    modifier = Modifier.size((state.challenge.canvasLength - 2).dp, state.challenge.canvasHeight.dp),
                                    contentScale = ContentScale.FillBounds,
                                )
                                Image(
                                    bitmap = state.images.piece,
                                    contentDescription = null,
                                    modifier =
                                        Modifier
                                            .graphicsLayer {
                                                translationX =
                                                    drag.offset.value.dp
                                                        .toPx()
                                            }.size(state.images.pieceWidth.dp, state.challenge.canvasHeight.dp),
                                    contentScale = ContentScale.FillBounds,
                                )
                            }
                        }
                    }
                }
            }
            val activeChallenge = contentState.challengeOrNull
            var lastChallenge by remember { mutableStateOf<JxfwSliderChallenge?>(null) }
            if (activeChallenge != null) lastChallenge = activeChallenge
            AnimatedVisibility(
                visible = activeChallenge != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.fastEffects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                val displayChallenge = activeChallenge ?: lastChallenge
                if (displayChallenge != null) {
                    val canDrag = activeChallenge != null && !loading && !verifying && effectiveDecodeState is CaptchaDecodeState.Ready
                    val maxTravel = (displayChallenge.canvasLength - SLIDER_HANDLE_WIDTH).coerceAtLeast(0)
                    val trackFillColor = MaterialTheme.colorScheme.primaryContainer
                    val handleContainerColor by animateColorAsState(
                        targetValue =
                            if (canDrag) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                            },
                        animationSpec = MintTheme.effects(),
                        label = "captcha-handle-bg",
                    )
                    val handleIconTint by animateColorAsState(
                        targetValue =
                            if (canDrag) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                        animationSpec = MintTheme.effects(),
                        label = "captcha-handle-icon",
                    )
                    val helperText =
                        when {
                            verifying -> stringResource(R.string.jxfw_captcha_verifying)
                            contentState is SliderCaptchaContentState.Decoding -> stringResource(R.string.jxfw_captcha_decoding_hint)
                            contentState is SliderCaptchaContentState.DecodeFailed -> stringResource(R.string.jxfw_captcha_decode_failed_hint)
                            else -> hint
                        }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(displayChallenge.canvasLength.dp)
                                    .height(SLIDER_TRACK_HEIGHT.dp)
                                    .clip(RoundedCornerShape(SLIDER_TRACK_HEIGHT.dp / 2))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .drawBehind {
                                        val fillWidth =
                                            drag.offset.value
                                                .coerceAtLeast(0f)
                                                .dp
                                                .toPx()
                                                .coerceIn(0f, size.width)
                                        if (fillWidth > 0f) {
                                            drawRect(
                                                color = trackFillColor,
                                                size = Size(fillWidth, size.height),
                                            )
                                        }
                                    },
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .graphicsLayer {
                                            translationX =
                                                drag.offset.value.dp
                                                    .toPx()
                                        }.size(SLIDER_HANDLE_WIDTH.dp, SLIDER_TRACK_HEIGHT.dp)
                                        .clip(RoundedCornerShape(SLIDER_TRACK_HEIGHT.dp / 2))
                                        .background(handleContainerColor)
                                        .semantics {
                                            contentDescription = hint
                                            if (!canDrag) disabled()
                                        }.pointerInput(displayChallenge, canDrag, density) {
                                            if (!canDrag) return@pointerInput
                                            val limit = maxTravel.toFloat()
                                            detectDragGestures(
                                                onDragStart = {
                                                    drag.dragging = true
                                                    drag.activeOffset = 0f
                                                    drag.cumulativeY = 0f
                                                    scope.launch { drag.offset.snapTo(0f) }
                                                    drag.recorder.begin(System.currentTimeMillis())
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    drag.cumulativeY += dragAmount.y / density
                                                    val next = (drag.activeOffset + dragAmount.x / density).coerceIn(0f, limit)
                                                    drag.activeOffset = next
                                                    scope.launch { drag.offset.snapTo(next) }
                                                    drag.recorder.onMove(
                                                        next,
                                                        drag.cumulativeY,
                                                        System.currentTimeMillis(),
                                                    )
                                                },
                                                onDragEnd = {
                                                    drag.dragging = false
                                                    val finalOffset = drag.activeOffset
                                                    val tracks =
                                                        drag.recorder.end(
                                                            finalOffset,
                                                            drag.cumulativeY,
                                                            System.currentTimeMillis(),
                                                        )
                                                    val moveLength = finalOffset.roundToInt()
                                                    drag.cumulativeY = 0f
                                                    submit.value(displayChallenge.canvasLength, moveLength, tracks)
                                                },
                                                onDragCancel = {
                                                    drag.dragging = false
                                                    drag.activeOffset = 0f
                                                    drag.cumulativeY = 0f
                                                    scope.launch {
                                                        val r = currentReduce
                                                        if (r) {
                                                            drag.offset.snapTo(0f)
                                                        } else {
                                                            drag.offset.animateTo(0f, MintTheme.gestureSettleSpec(r))
                                                        }
                                                    }
                                                },
                                            )
                                        },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = handleIconTint,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = helperText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = showBottomError,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.fastEffects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MintTheme.colors.removed,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptchaLoadingPlaceholder() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        MintProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.jxfw_captcha_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CaptchaRecoveryPanel(
    message: String,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onRetry,
            enabled = retryEnabled,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.jxfw_retry))
        }
    }
}

private sealed interface CaptchaDecodeState {
    data object Idle : CaptchaDecodeState

    data object Decoding : CaptchaDecodeState

    data class Ready(
        val challenge: JxfwSliderChallenge,
        val images: CaptchaImages,
    ) : CaptchaDecodeState

    data class DecodeFailed(
        val challenge: JxfwSliderChallenge,
    ) : CaptchaDecodeState
}

private sealed interface SliderCaptchaContentState {
    val contentKey: String
    val challengeOrNull: JxfwSliderChallenge?
        get() = null

    data object Loading : SliderCaptchaContentState {
        override val contentKey: String = "loading"
    }

    data object LoadFailed : SliderCaptchaContentState {
        override val contentKey: String = "load-failed"
    }

    data class Decoding(
        val challenge: JxfwSliderChallenge,
    ) : SliderCaptchaContentState {
        override val contentKey: String = "decoding"
        override val challengeOrNull: JxfwSliderChallenge = challenge
    }

    data class Ready(
        val challenge: JxfwSliderChallenge,
        val images: CaptchaImages,
    ) : SliderCaptchaContentState {
        override val contentKey: String = "ready"
        override val challengeOrNull: JxfwSliderChallenge = challenge
    }

    data class DecodeFailed(
        val challenge: JxfwSliderChallenge,
    ) : SliderCaptchaContentState {
        override val contentKey: String = "decode-failed"
        override val challengeOrNull: JxfwSliderChallenge = challenge
    }
}

/** 拖动状态：challenge 变化时整体重建，位移与轨迹一并归零。 */
private class SliderCaptchaDragState {
    /** 当前拖动位移（dp，1dp = 1 画布单位）。 */
    val offset = Animatable(0f)

    /** 拖动过程中的同步位移游标（避免协程调度滞后影响位移累计与轨迹采样）。 */
    var activeOffset: Float = 0f

    /** 当前是否处于拖拽中。 */
    var dragging: Boolean = false

    /** 累计纵向位移（画布单位），只用于轨迹上报。 */
    var cumulativeY: Float = 0f

    val recorder = SliderTrackRecorder()
}

/**
 * 轨迹采样器（照抄官方脚本口径）：
 * - 第一个采样固定 `(0, 0, 0)`；
 * - 拖动过程中仅当「距上次采样 ≥ 20ms」且「距上次采样位移 ≥ 2」时才追加；
 * - 松手时总是追加一个最终采样。
 */
private class SliderTrackRecorder {
    private val samples = mutableListOf<JxfwSliderTrack>()
    private var lastAt = 0L
    private var lastX = 0f

    /** 一次拖动开始：重置采样并写入原点采样。 */
    fun begin(now: Long) {
        samples.clear()
        samples += JxfwSliderTrack(0, 0, 0)
        lastAt = now
        lastX = 0f
    }

    /** 拖动过程中的采样点。 */
    fun onMove(
        x: Float,
        y: Float,
        now: Long,
    ) {
        val dt = now - lastAt
        if (dt < TRACK_SAMPLE_INTERVAL_MS) return
        if (abs(x - lastX) < TRACK_SAMPLE_MIN_STEP) return
        samples += JxfwSliderTrack(x.roundToInt(), y.roundToInt(), dt.toInt())
        lastAt = now
        lastX = x
    }

    /** 松手：总是追加最终采样，并返回完整轨迹。 */
    fun end(
        x: Float,
        y: Float,
        now: Long,
    ): List<JxfwSliderTrack> {
        samples += JxfwSliderTrack(x.roundToInt(), y.roundToInt(), (now - lastAt).toInt())
        return samples.toList()
    }
}

/** 解码后的验证码图片与按官方口径换算出的拼图块绘制宽度。 */
internal class CaptchaImages(
    val background: ImageBitmap,
    val piece: ImageBitmap,
    /** 拼图块绘制宽度 = `round(原始宽 * canvasLength / 背景原始宽) - 2`。 */
    val pieceWidth: Int,
)

/** 解码背景图与拼图块，并按官方口径算出拼图块绘制宽度；失败返回 null。 */
internal fun decodeCaptchaImages(challenge: JxfwSliderChallenge): CaptchaImages? {
    val bgBytes = challenge.background
    if (bgBytes.isEmpty()) return null
    val bgBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size, bgBounds)
    val background = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size)?.asImageBitmap() ?: return null
    val pieceBytes = challenge.piece
    if (pieceBytes.isEmpty()) return null
    val pieceBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(pieceBytes, 0, pieceBytes.size, pieceBounds)
    val piece = BitmapFactory.decodeByteArray(pieceBytes, 0, pieceBytes.size)?.asImageBitmap() ?: return null
    val pieceWidth =
        if (bgBounds.outWidth > 0 && pieceBounds.outWidth > 0) {
            (pieceBounds.outWidth.toFloat() * challenge.canvasLength / bgBounds.outWidth).roundToInt() - 2
        } else {
            challenge.canvasLength / 4
        }
    return CaptchaImages(
        background = background,
        piece = piece,
        pieceWidth = pieceWidth.coerceAtLeast(1),
    )
}
