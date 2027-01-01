package app.goke.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.goke.ui.theme.LocalForegroundBlurDp
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.LocalGlobalWallpaperCardOpacity
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalPowerSaveMode
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * 哑光磨砂层档位（无高光描边、无镜面渐变、无拟物玻璃质感）：
 * - [Regular]：悬浮底栏、提示胶囊等高频前景控件，平衡透背景与文字可读性；
 * - [Clear]：覆盖在自定义壁纸上的轻提示卡与顶栏小胶囊，保留更多壁纸流动感；
 * - [Sheet]：底部抽屉与重要公告横幅，更高磨砂覆盖率确保表单与长文案清晰易读；
 * - [Tinted]：主色悬浮按钮（如 FAB）与回跳胶囊，带主题色容器着色。
 */
enum class LiquidGlassStyle {
    Regular,
    Clear,
    Sheet,
    Tinted,
}

@Immutable
data class LiquidGlassSpec(
    val lightTintAlpha: Float,
    val darkTintAlpha: Float,
)

fun liquidGlassSpec(style: LiquidGlassStyle): LiquidGlassSpec =
    when (style) {
        LiquidGlassStyle.Regular -> {
            LiquidGlassSpec(
                lightTintAlpha = 0.62f,
                darkTintAlpha = 0.58f,
            )
        }

        LiquidGlassStyle.Clear -> {
            LiquidGlassSpec(
                lightTintAlpha = 0.52f,
                darkTintAlpha = 0.48f,
            )
        }

        LiquidGlassStyle.Sheet -> {
            LiquidGlassSpec(
                lightTintAlpha = 0.82f,
                darkTintAlpha = 0.80f,
            )
        }

        LiquidGlassStyle.Tinted -> {
            LiquidGlassSpec(
                lightTintAlpha = 0.78f,
                darkTintAlpha = 0.76f,
            )
        }
    }

internal const val DEFAULT_LIQUID_GLASS_RECORD_INTERVAL_NS: Long = 50_000_000L
internal const val MIN_LIQUID_GLASS_BLUR_SCALE: Float = 0.25f
internal const val MAX_LIQUID_GLASS_BLUR_SCALE: Float = 0.5f

internal data class LiquidGlassRecordingRegion(
    val origin: Offset,
    val size: IntSize,
)

internal fun resolveLiquidGlassBlurScale(blurPx: Float): Float {
    if (!blurPx.isFinite() || blurPx <= 0f) return MAX_LIQUID_GLASS_BLUR_SCALE
    return when {
        blurPx >= 48f -> MIN_LIQUID_GLASS_BLUR_SCALE
        blurPx >= 24f -> 0.375f
        else -> MAX_LIQUID_GLASS_BLUR_SCALE
    }
}

internal fun resolveLiquidGlassBlurSize(
    widthPx: Float,
    heightPx: Float,
    blurScale: Float,
): IntSize {
    val safeScale =
        if (blurScale.isFinite()) {
            blurScale.coerceIn(MIN_LIQUID_GLASS_BLUR_SCALE, MAX_LIQUID_GLASS_BLUR_SCALE)
        } else {
            MAX_LIQUID_GLASS_BLUR_SCALE
        }
    val safeW = if (widthPx.isFinite()) widthPx else 0f
    val safeH = if (heightPx.isFinite()) heightPx else 0f
    return IntSize(
        width = (safeW * safeScale).roundToInt().coerceAtLeast(1),
        height = (safeH * safeScale).roundToInt().coerceAtLeast(1),
    )
}

/**
 * 磨砂背景采样源。
 *
 * 将底层内容录制到独立的 [GraphicsLayer]，供兄弟前景组件（如底栏、悬浮胶囊、横幅）
 * 实时裁切偏移并施加高斯模糊，避免任何自引用递归绘制。
 */
@Stable
class LiquidGlassBackdrop(
    val layer: GraphicsLayer,
    internal val minRecordIntervalNs: Long = DEFAULT_LIQUID_GLASS_RECORD_INTERVAL_NS,
    internal val clockNanos: () -> Long = System::nanoTime,
) {
    internal var sourceCoords: LayoutCoordinates? by mutableStateOf(null)
    internal var hasRecording: Boolean by mutableStateOf(false)
    internal var isRecording: Boolean = false
    internal var sourceWidth: Float = 0f
    internal var sourceHeight: Float = 0f
    internal var sourceBounds: Rect? = null
        private set
    internal var activeConsumers: Int by mutableIntStateOf(0)
        private set

    // Non-snapshot backing counter avoids read-observation of recordingGeneration inside liquidGlassSource.
    private var nextRecordingGeneration: Long = 0L
    internal var recordingGeneration: Long by mutableLongStateOf(0L)
        private set
    internal var recordingOrigin: Offset = Offset.Zero
        private set
    internal var recordingSize: IntSize = IntSize.Zero
        private set

    private val consumerTokens = LinkedHashSet<Any>()
    private val consumerBounds = HashMap<Any, Rect>()
    private val consumerBlurPx = HashMap<Any, Float>()
    private var lastRecordTimeNs: Long = Long.MIN_VALUE
    private var recordingDirty: Boolean = true

    internal fun registerConsumer() {
        activeConsumers += 1
        recordingDirty = true
    }

    internal fun registerConsumer(token: Any) {
        if (consumerTokens.add(token)) {
            activeConsumers += 1
            recordingDirty = true
        }
    }

    internal fun unregisterConsumer() {
        if (activeConsumers > 0) {
            activeConsumers -= 1
            if (activeConsumers > 0) {
                recordingDirty = true
            }
        }
    }

    internal fun unregisterConsumer(token: Any) {
        consumerBounds.remove(token)
        consumerBlurPx.remove(token)
        if (consumerTokens.remove(token) && activeConsumers > 0) {
            activeConsumers -= 1
            if (activeConsumers > 0) {
                recordingDirty = true
            }
        }
    }

    internal fun updateSourceBounds(coords: LayoutCoordinates) {
        sourceCoords = coords
        sourceWidth = coords.size.width.toFloat()
        sourceHeight = coords.size.height.toFloat()
        val next = coordsToRootRect(coords)
        if (next != sourceBounds) {
            sourceBounds = next
            recordingDirty = true
        }
    }

    internal fun updateSourceBounds(bounds: Rect?) {
        if (bounds != sourceBounds) {
            sourceBounds = bounds
            sourceWidth = bounds?.width ?: 0f
            sourceHeight = bounds?.height ?: 0f
            recordingDirty = true
        }
    }

    internal fun updateConsumerBounds(
        token: Any,
        coords: LayoutCoordinates?,
        blurPx: Float = 0f,
    ) {
        val rect = coords?.let(::coordsToRootRect) ?: Rect.Zero
        updateConsumerBounds(token, rect, blurPx)
    }

    internal fun updateConsumerBounds(
        token: Any,
        bounds: Rect,
        blurPx: Float = 0f,
    ) {
        val sanitizedBlur = if (blurPx.isFinite()) blurPx.coerceAtLeast(0f) else 0f
        val previous = consumerBounds.put(token, bounds)
        val previousBlur = consumerBlurPx.put(token, sanitizedBlur)
        if (previous != bounds || previousBlur != sanitizedBlur) {
            val src = sourceBounds
            val overlappedBefore = src != null && previous != null && !previous.isEmpty && src.overlaps(previous)
            val overlapsNow = src != null && !bounds.isEmpty && src.overlaps(bounds)
            if (src == null || overlappedBefore || overlapsNow) {
                recordingDirty = true
            }
        }
    }

    internal fun hasOverlappingConsumer(): Boolean {
        if (activeConsumers <= 0) return false
        // Anonymous consumers registered via no-arg registerConsumer() are treated as active.
        if (activeConsumers > consumerTokens.size) return true
        val src = sourceBounds ?: return true
        if (src.isEmpty) return false
        for (token in consumerTokens) {
            val rect = consumerBounds[token] ?: return true
            if (!rect.isEmpty && src.overlaps(rect)) return true
        }
        return false
    }

    internal fun computeConsumerUnionBounds(paddingPx: Float = 0f): Rect? {
        if (activeConsumers <= 0) return null
        val src = sourceBounds ?: return null
        if (src.isEmpty) return null
        if (activeConsumers > consumerTokens.size) return src

        val basePadding = if (paddingPx.isFinite()) paddingPx.coerceAtLeast(0f) else 0f
        var hasOverlap = false
        var unionLeft = Float.POSITIVE_INFINITY
        var unionTop = Float.POSITIVE_INFINITY
        var unionRight = Float.NEGATIVE_INFINITY
        var unionBottom = Float.NEGATIVE_INFINITY

        for (token in consumerTokens) {
            val rect = consumerBounds[token] ?: return src
            if (rect.isEmpty || !src.overlaps(rect)) continue
            val margin = (consumerBlurPx[token] ?: 0f).coerceAtLeast(basePadding)
            val left = rect.left - margin
            val top = rect.top - margin
            val right = rect.right + margin
            val bottom = rect.bottom + margin
            if (!hasOverlap) {
                unionLeft = left
                unionTop = top
                unionRight = right
                unionBottom = bottom
                hasOverlap = true
            } else {
                if (left < unionLeft) unionLeft = left
                if (top < unionTop) unionTop = top
                if (right > unionRight) unionRight = right
                if (bottom > unionBottom) unionBottom = bottom
            }
        }

        if (!hasOverlap) return null

        val clampedLeft = unionLeft.coerceIn(src.left, src.right)
        val clampedTop = unionTop.coerceIn(src.top, src.bottom)
        val clampedRight = unionRight.coerceIn(src.left, src.right)
        val clampedBottom = unionBottom.coerceIn(src.top, src.bottom)
        if (clampedRight <= clampedLeft || clampedBottom <= clampedTop) return null
        return Rect(clampedLeft, clampedTop, clampedRight, clampedBottom)
    }

    internal fun resolveRecordingRegion(
        sourcePixelSize: IntSize,
        fallbackPaddingPx: Float = 0f,
    ): LiquidGlassRecordingRegion? {
        if (sourcePixelSize.width <= 0 || sourcePixelSize.height <= 0) return null
        val src = sourceBounds
        if (src == null || src.isEmpty) {
            return if (hasOverlappingConsumer()) {
                LiquidGlassRecordingRegion(origin = Offset.Zero, size = sourcePixelSize)
            } else {
                null
            }
        }
        val unionRoot = computeConsumerUnionBounds(paddingPx = fallbackPaddingPx) ?: return null
        val localLeft = floor(unionRoot.left - src.left).toInt().coerceIn(0, sourcePixelSize.width - 1)
        val localTop = floor(unionRoot.top - src.top).toInt().coerceIn(0, sourcePixelSize.height - 1)
        val localRight = ceil(unionRoot.right - src.left).toInt().coerceIn(localLeft + 1, sourcePixelSize.width)
        val localBottom = ceil(unionRoot.bottom - src.top).toInt().coerceIn(localTop + 1, sourcePixelSize.height)
        return LiquidGlassRecordingRegion(
            origin = Offset(localLeft.toFloat(), localTop.toFloat()),
            size = IntSize(width = localRight - localLeft, height = localBottom - localTop),
        )
    }

    internal fun clearRecording() {
        hasRecording = false
        recordingDirty = true
        recordingOrigin = Offset.Zero
        recordingSize = IntSize.Zero
    }

    internal fun shouldRecordNow(nowNs: Long = clockNanos()): Boolean {
        if (!hasOverlappingConsumer()) return false
        if (!hasRecording || recordingDirty || lastRecordTimeNs == Long.MIN_VALUE) return true
        return (nowNs - lastRecordTimeNs) >= minRecordIntervalNs
    }

    internal fun markRecorded(
        nowNs: Long = clockNanos(),
        origin: Offset = Offset.Zero,
        size: IntSize = IntSize.Zero,
    ) {
        recordingOrigin = origin
        recordingSize = size
        nextRecordingGeneration += 1L
        recordingGeneration = nextRecordingGeneration
        hasRecording = true
        lastRecordTimeNs = nowNs
        recordingDirty = false
    }

    internal fun relativeOffset(targetCoords: LayoutCoordinates?): Offset? {
        val src = sourceCoords ?: return null
        val dst = targetCoords ?: return null
        if (!src.isAttached || !dst.isAttached) return null
        val srcPos = src.positionInRoot()
        val dstPos = dst.positionInRoot()
        return Offset(dstPos.x - srcPos.x, dstPos.y - srcPos.y)
    }

    private fun coordsToRootRect(coords: LayoutCoordinates): Rect {
        if (!coords.isAttached || coords.size.width <= 0 || coords.size.height <= 0) {
            return Rect.Zero
        }
        return Rect(
            offset = coords.positionInRoot(),
            size = Size(coords.size.width.toFloat(), coords.size.height.toFloat()),
        )
    }
}

internal fun shouldRecordLiquidGlassSource(
    sdkInt: Int,
    liquidGlassEnabled: Boolean,
    reduceMotion: Boolean,
    active: Boolean,
    activeConsumers: Int,
    powerSaveMode: Boolean = false,
): Boolean =
    sdkInt >= Build.VERSION_CODES.S &&
        liquidGlassEnabled &&
        !reduceMotion &&
        !powerSaveMode &&
        active &&
        activeConsumers > 0

internal fun resolveLiquidGlassTintAlpha(
    spec: LiquidGlassSpec,
    dark: Boolean,
    style: LiquidGlassStyle,
    tintOverride: Color?,
    reduceMotion: Boolean,
    powerSaveMode: Boolean,
    globalWallpaper: Boolean,
    globalCardOpacity: Float,
): Float =
    when {
        tintOverride != null && tintOverride.alpha < 0.999f -> {
            tintOverride.alpha
        }

        reduceMotion || powerSaveMode -> {
            (if (dark) spec.darkTintAlpha else spec.lightTintAlpha).coerceAtLeast(0.86f)
        }

        globalWallpaper && tintOverride == null && (style == LiquidGlassStyle.Regular || style == LiquidGlassStyle.Clear) -> {
            (globalCardOpacity + 0.06f).coerceIn(0.16f, 0.85f)
        }

        else -> {
            if (dark) spec.darkTintAlpha else spec.lightTintAlpha
        }
    }

internal data class LiquidGlassBlurCacheKey(
    val recordingGeneration: Long,
    val relX: Float,
    val relY: Float,
    val width: Int,
    val height: Int,
    val blurPx: Float,
    val baseBackground: Color,
    val blurScale: Float = MAX_LIQUID_GLASS_BLUR_SCALE,
    val backdropOriginX: Float = 0f,
    val backdropOriginY: Float = 0f,
)

internal class LiquidGlassBlurCacheState {
    internal var lastKey: LiquidGlassBlurCacheKey? = null
        private set

    internal fun needsRecord(key: LiquidGlassBlurCacheKey): Boolean = lastKey != key

    internal fun markRecorded(key: LiquidGlassBlurCacheKey) {
        lastKey = key
    }

    internal fun invalidate() {
        lastKey = null
    }
}

@Composable
fun rememberLiquidGlassBackdrop(): LiquidGlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassBackdrop(layer) }
}

/** 当前作用域可采样的磨砂背景源；为 null 时自动退化为半透明哑光底色。 */
val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdrop?> { null }

/**
 * 将当前节点子树标记为磨砂层的底层采样源。
 * 注意：消费该 [backdrop] 的磨砂组件必须位于本节点之外（例如兄弟覆盖层）。
 */
fun Modifier.liquidGlassSource(
    backdrop: LiquidGlassBackdrop,
    active: Boolean = true,
): Modifier =
    composed {
        val liquidGlassEnabledState = rememberUpdatedState(LocalLiquidGlassEnabled.current)
        val reduceMotionState = rememberUpdatedState(LocalReduceMotion.current)
        val powerSaveModeState = rememberUpdatedState(LocalPowerSaveMode.current)
        val activeState = rememberUpdatedState(active)
        this
            .onGloballyPositioned { coords ->
                backdrop.updateSourceBounds(coords)
            }.drawWithContent {
                val shouldRecord =
                    shouldRecordLiquidGlassSource(
                        sdkInt = Build.VERSION.SDK_INT,
                        liquidGlassEnabled = liquidGlassEnabledState.value,
                        reduceMotion = reduceMotionState.value,
                        active = activeState.value,
                        activeConsumers = backdrop.activeConsumers,
                        powerSaveMode = powerSaveModeState.value,
                    )
                if (!shouldRecord || backdrop.isRecording) {
                    if (!shouldRecord) {
                        backdrop.clearRecording()
                    }
                    drawContent()
                    return@drawWithContent
                }
                val nowNs = backdrop.clockNanos()
                if (!backdrop.shouldRecordNow(nowNs)) {
                    drawContent()
                    return@drawWithContent
                }
                val sourcePixelSize =
                    IntSize(
                        width = size.width.roundToInt(),
                        height = size.height.roundToInt(),
                    )
                val region = backdrop.resolveRecordingRegion(sourcePixelSize)
                if (region == null) {
                    drawContent()
                    return@drawWithContent
                }
                backdrop.isRecording = true
                try {
                    backdrop.layer.clip = true
                    backdrop.layer.record(size = region.size) {
                        translate(left = -region.origin.x, top = -region.origin.y) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    backdrop.markRecorded(
                        nowNs = nowNs,
                        origin = region.origin,
                        size = region.size,
                    )
                } catch (_: Throwable) {
                    // 软件画布 / Robolectric 等环境不支持离屏录制时静默回退
                    backdrop.clearRecording()
                } finally {
                    backdrop.isRecording = false
                }
                drawContent()
            }
    }

/**
 * 为组件施加纯净的哑光实时磨砂层（参考 mini-bangumi Zen 风格：无高光描边、无镜面反光、无渐变眩光）。
 *
 * - Android 12+（API 31+）且有可用 [backdrop] 时：实时高斯模糊背景层 + 半透明主题着色层；
 * - Android 8–11 或无背景源时：自动退化为自适应半透明哑光底色（更高不透明度以保证可读性）；
 * - [LocalLiquidGlassEnabled] 为 false 或开启系统减少动画时：保留干净的实色/低透明降级表面。
 */
fun Modifier.liquidGlass(
    shape: Shape,
    style: LiquidGlassStyle = LiquidGlassStyle.Regular,
    tintOverride: Color? = null,
    enabled: Boolean = true,
    backdropOverride: LiquidGlassBackdrop? = null,
): Modifier =
    composed {
        val globalEnabled = LocalLiquidGlassEnabled.current
        if (!enabled || !globalEnabled) return@composed this

        val backdrop = backdropOverride ?: LocalLiquidGlassBackdrop.current
        val reduceMotion = LocalReduceMotion.current
        val powerSaveMode = LocalPowerSaveMode.current
        val scheme = MaterialTheme.colorScheme
        val dark = scheme.background.luminance() < 0.5f
        val spec = remember(style) { liquidGlassSpec(style) }
        val density = LocalDensity.current
        val userBlurDp = LocalForegroundBlurDp.current
        val effectiveBlurDp =
            if (reduceMotion || powerSaveMode) {
                0.dp
            } else {
                when (style) {
                    LiquidGlassStyle.Sheet -> (userBlurDp * 1.15f).coerceIn(0f, 40f).dp
                    LiquidGlassStyle.Clear -> (userBlurDp * 0.85f).coerceIn(0f, 36f).dp
                    LiquidGlassStyle.Tinted -> (userBlurDp * 0.85f).coerceIn(0f, 36f).dp
                    LiquidGlassStyle.Regular -> userBlurDp.dp
                }
            }
        val blurPx = with(density) { effectiveBlurDp.toPx() }

        val globalWallpaper = LocalGlobalWallpaperActive.current
        val globalCardOpacity = LocalGlobalWallpaperCardOpacity.current
        val tintColor =
            tintOverride ?: when {
                style == LiquidGlassStyle.Tinted -> {
                    scheme.primaryContainer
                }

                style == LiquidGlassStyle.Sheet -> {
                    if (dark) scheme.surfaceContainerLow.copy(alpha = 1f) else scheme.surfaceContainerLowest.copy(alpha = 1f)
                }

                globalWallpaper -> {
                    if (dark) {
                        lerp(scheme.surfaceContainerHigh.copy(alpha = 1f), scheme.onSurface, 0.14f)
                    } else {
                        scheme.surfaceContainerLowest.copy(alpha = 1f)
                    }
                }

                style == LiquidGlassStyle.Clear -> {
                    if (dark) scheme.surfaceContainerHigh.copy(alpha = 1f) else scheme.surfaceContainerLowest.copy(alpha = 1f)
                }

                else -> {
                    if (dark) scheme.surfaceContainerHigh.copy(alpha = 1f) else scheme.surfaceContainer.copy(alpha = 1f)
                }
            }
        val tintAlpha =
            resolveLiquidGlassTintAlpha(
                spec = spec,
                dark = dark,
                style = style,
                tintOverride = tintOverride,
                reduceMotion = reduceMotion,
                powerSaveMode = powerSaveMode,
                globalWallpaper = globalWallpaper,
                globalCardOpacity = globalCardOpacity,
            )

        val blurScale = resolveLiquidGlassBlurScale(blurPx)
        val scaledBlurPx = blurPx * blurScale
        val cachedBlurEffect =
            remember(blurPx, scaledBlurPx) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f && scaledBlurPx > 0f) {
                    RenderEffect
                        .createBlurEffect(
                            scaledBlurPx,
                            scaledBlurPx,
                            Shader.TileMode.CLAMP,
                        ).asComposeRenderEffect()
                } else {
                    null
                }
            }
        val canBlur =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                !reduceMotion &&
                !powerSaveMode &&
                cachedBlurEffect != null &&
                backdrop != null
        val consumerToken = remember { Any() }
        val targetCoordsState = remember { mutableStateOf<LayoutCoordinates?>(null) }
        val latestBackdrop = rememberUpdatedState(backdrop)
        val latestCanBlur = rememberUpdatedState(canBlur)
        val latestBlurPx = rememberUpdatedState(blurPx)
        if (canBlur && backdrop != null) {
            DisposableEffect(backdrop) {
                backdrop.registerConsumer(consumerToken)
                targetCoordsState.value?.let { coords ->
                    backdrop.updateConsumerBounds(consumerToken, coords, latestBlurPx.value)
                }
                onDispose {
                    backdrop.unregisterConsumer(consumerToken)
                }
            }
            SideEffect {
                targetCoordsState.value?.let { coords ->
                    backdrop.updateConsumerBounds(consumerToken, coords, blurPx)
                }
            }
        }
        val blurLayer = if (canBlur) rememberGraphicsLayer() else null
        val blurCacheState = remember(blurLayer, backdrop) { LiquidGlassBlurCacheState() }
        val baseBackground = scheme.background

        this
            .clip(shape)
            .onGloballyPositioned { coords ->
                targetCoordsState.value = coords
                if (latestCanBlur.value) {
                    latestBackdrop.value?.updateConsumerBounds(consumerToken, coords, latestBlurPx.value)
                }
            }.drawWithCache {
                onDrawWithContent {
                    // 1. 实时背景磨砂模糊层（仅在 API 31+ 且背景已录制且非递归录制时启用）
                    var blurRendered = false
                    if (
                        canBlur &&
                        blurLayer != null &&
                        backdrop != null &&
                        backdrop.hasRecording &&
                        !backdrop.isRecording &&
                        size.width > 0f &&
                        size.height > 0f
                    ) {
                        val rel = backdrop.relativeOffset(targetCoordsState.value)
                        if (rel != null) {
                            blurRendered =
                                runCatching {
                                    val w = size.width.roundToInt().coerceAtLeast(1)
                                    val h = size.height.roundToInt().coerceAtLeast(1)
                                    val scaledSize = resolveLiquidGlassBlurSize(size.width, size.height, blurScale)
                                    val origin = backdrop.recordingOrigin
                                    val cacheKey =
                                        LiquidGlassBlurCacheKey(
                                            recordingGeneration = backdrop.recordingGeneration,
                                            relX = rel.x,
                                            relY = rel.y,
                                            width = w,
                                            height = h,
                                            blurPx = blurPx,
                                            baseBackground = baseBackground,
                                            blurScale = blurScale,
                                            backdropOriginX = origin.x,
                                            backdropOriginY = origin.y,
                                        )
                                    if (blurCacheState.needsRecord(cacheKey)) {
                                        val downScaleX = scaledSize.width.toFloat() / size.width
                                        val downScaleY = scaledSize.height.toFloat() / size.height
                                        val sampleOffsetX = rel.x - origin.x
                                        val sampleOffsetY = rel.y - origin.y
                                        blurLayer.clip = true
                                        blurLayer.renderEffect = cachedBlurEffect
                                        blurLayer.record(size = scaledSize) {
                                            // 先铺不透明底色，防止透明背景源导致底下未模糊的原图层锐利透出
                                            drawRect(color = baseBackground)
                                            scale(
                                                scaleX = downScaleX,
                                                scaleY = downScaleY,
                                                pivot = Offset.Zero,
                                            ) {
                                                translate(left = -sampleOffsetX, top = -sampleOffsetY) {
                                                    drawLayer(backdrop.layer)
                                                }
                                            }
                                        }
                                        blurCacheState.markRecorded(cacheKey)
                                    }
                                    scale(
                                        scaleX = size.width / scaledSize.width.toFloat(),
                                        scaleY = size.height / scaledSize.height.toFloat(),
                                        pivot = Offset.Zero,
                                    ) {
                                        drawLayer(blurLayer)
                                    }
                                    true
                                }.getOrElse {
                                    blurCacheState.invalidate()
                                    false
                                }
                        }
                    }

                    // 2. 纯净哑光主题着色层；未命中实时模糊时提高不透明度避免锐利文字穿透
                    val resolvedTintAlpha = if (blurRendered) tintAlpha else tintAlpha.coerceAtLeast(0.86f)
                    drawRect(color = tintColor.copy(alpha = resolvedTintAlpha))

                    // 3. 绘制真实内容（无高光覆盖、无镜面描边）
                    drawContent()
                }
            }
    }

/**
 * 滑动胶囊边界橡皮筋阻尼：拖动越过 0 或 [maxIndex] 后产生柔和非线性阻力。
 */
fun liquidRubberBand(
    rawIndex: Float,
    maxIndex: Float,
    overshootCap: Float = 0.28f,
): Float =
    when {
        rawIndex < 0f -> -tanh((-rawIndex) / 1.2f) * overshootCap
        rawIndex > maxIndex -> maxIndex + tanh((rawIndex - maxIndex) / 1.2f) * overshootCap
        else -> rawIndex
    }

internal data class PillDragRelease(
    val targetIndex: Int,
    val initialSlotVelocity: Float,
)

/**
 * 根据松手位置与水平速度计算滑动胶囊目标槽位与初始槽位速度：
 * - 常规模式下将横向像素速度换算为槽位速度并限幅，短距离快划可按动量投影至相邻槽位；
 * - 减少动画模式下忽略速度并直接四舍五入至最近槽位。
 */
internal fun resolvePillDragRelease(
    currentIndex: Float,
    velocityPxPerSec: Float,
    slotWidthPx: Float,
    lastIndex: Int,
    reduceMotion: Boolean = false,
    projectionTimeSec: Float = 0.12f,
    maxSlotVelocity: Float = 12f,
): PillDragRelease {
    if (lastIndex <= 0) return PillDragRelease(targetIndex = 0, initialSlotVelocity = 0f)
    val safeCurrent = if (currentIndex.isFinite()) currentIndex else 0f
    if (reduceMotion) {
        return PillDragRelease(
            targetIndex = safeCurrent.roundToInt().coerceIn(0, lastIndex),
            initialSlotVelocity = 0f,
        )
    }
    val rawSlotVelocity =
        if (velocityPxPerSec.isFinite() && slotWidthPx.isFinite() && slotWidthPx > 0f) {
            velocityPxPerSec / slotWidthPx
        } else {
            0f
        }
    val clampedVelocity = rawSlotVelocity.coerceIn(-maxSlotVelocity, maxSlotVelocity)
    val projectedIndex = (safeCurrent + clampedVelocity * projectionTimeSec).roundToInt().coerceIn(0, lastIndex)
    return PillDragRelease(
        targetIndex = projectedIndex,
        initialSlotVelocity = clampedVelocity,
    )
}

/**
 * 滑动胶囊共用拖拽与弹簧回弹状态持有者（供 [SegmentedPill] 与 [FloatingNavBar] 共享）。
 */
@Stable
internal class LiquidPillDragState(
    initialSelectedIndex: Int,
    initialHasInitialized: Boolean,
) {
    val travel: Animatable<Float, AnimationVector1D> = Animatable(initialSelectedIndex.toFloat())
    val dragLift: Animatable<Float, AnimationVector1D> = Animatable(0f)
    var isDragging by mutableStateOf(false)
    var settleNonce by mutableIntStateOf(0)
    var pendingInitialVelocity: Float = 0f
    var lastHapticSlot: Int = initialSelectedIndex
    var hasInitialized: Boolean = initialHasInitialized
    var currentSelectedIndex: Int = initialSelectedIndex
}

/**
 * 记忆并驱动滑动胶囊的弹簧回弹、禁用态重置与拖拽抬升动画。
 *
 * - 当 [rawSelectedIndex] 初始为负（未命中选项）时，[LiquidPillDragState.hasInitialized] 为 false，
 *   待首次出现有效索引时直接吸附至目标槽位；
 * - [liftActive] 可自定义抬升触发条件（如底栏在拖拽或滑动过程中保持抬升），默认仅跟随拖拽状态。
 */
@Composable
internal fun rememberLiquidPillDragState(
    rawSelectedIndex: Int,
    enabled: Boolean = true,
    reduceMotion: Boolean = LocalReduceMotion.current,
    liftActive: (LiquidPillDragState.() -> Boolean)? = null,
): LiquidPillDragState {
    val selectedIndex = rawSelectedIndex.coerceAtLeast(0)
    val state =
        remember {
            LiquidPillDragState(
                initialSelectedIndex = selectedIndex,
                initialHasInitialized = rawSelectedIndex >= 0,
            )
        }
    SideEffect {
        state.currentSelectedIndex = selectedIndex
    }

    val liquidSpec =
        remember(reduceMotion) {
            MintTheme.liquidGlideSpec<Float>(reduceMotion, visibilityThreshold = 0.001f)
        }
    val liftSpec =
        remember(reduceMotion) {
            MintTheme.liquidGlideSpec<Float>(reduceMotion, visibilityThreshold = 0.005f)
        }

    val currentLiftActive by rememberUpdatedState(liftActive)
    val effectiveLiftActive by
        remember(state, reduceMotion) {
            derivedStateOf {
                if (reduceMotion) {
                    false
                } else {
                    currentLiftActive?.invoke(state) ?: state.isDragging
                }
            }
        }

    LaunchedEffect(rawSelectedIndex, reduceMotion, state.isDragging, state.settleNonce) {
        if (state.isDragging) return@LaunchedEffect
        val initialVelocity = state.pendingInitialVelocity
        state.pendingInitialVelocity = 0f
        if (rawSelectedIndex >= 0) {
            val target = rawSelectedIndex.toFloat()
            if (!state.hasInitialized || reduceMotion) {
                state.travel.snapTo(target)
                state.hasInitialized = true
            } else if (state.travel.value != target || initialVelocity != 0f) {
                state.travel.animateTo(
                    targetValue = target,
                    animationSpec = liquidSpec,
                    initialVelocity = initialVelocity,
                )
            }
        }
    }
    LaunchedEffect(enabled) {
        if (!enabled) {
            state.pendingInitialVelocity = 0f
            state.isDragging = false
        }
    }
    LaunchedEffect(effectiveLiftActive, reduceMotion) {
        val target = if (effectiveLiftActive && !reduceMotion) 1f else 0f
        if (reduceMotion) {
            state.dragLift.snapTo(target)
        } else {
            state.dragLift.animateTo(target, liftSpec)
        }
    }

    return state
}

/**
 * 滑动胶囊共用水平拖拽手势修饰符：封装速度追踪、边界橡皮筋阻尼、跨槽位刻度触觉与松手惯性投影。
 */
internal fun Modifier.liquidPillDragGesture(
    state: LiquidPillDragState,
    slotCount: Int,
    enabled: Boolean = true,
    reduceMotion: Boolean,
    slotWidthPx: () -> Float,
    onSelectIndex: (Int) -> Unit,
): Modifier =
    composed {
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val currentSlotWidthPx by rememberUpdatedState(slotWidthPx)
        val currentOnSelectIndex by rememberUpdatedState(onSelectIndex)
        val maxIndex = (slotCount - 1).coerceAtLeast(0).toFloat()
        val lastIndex = (slotCount - 1).coerceAtLeast(0)

        this.pointerInput(state, slotCount, reduceMotion, enabled) {
            if (!enabled || slotCount <= 1) return@pointerInput
            val velocityTracker = VelocityTracker()
            var hasVelocitySample = false
            var dragStartIndex = 0f
            var latestDragIndex = 0f
            var totalDragPx = 0f
            detectHorizontalDragGestures(
                onDragStart = {
                    velocityTracker.resetTracking()
                    hasVelocitySample = false
                    state.pendingInitialVelocity = 0f
                    state.isDragging = true
                    dragStartIndex = state.travel.value
                    latestDragIndex = dragStartIndex
                    totalDragPx = 0f
                    state.lastHapticSlot = state.currentSelectedIndex
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    if (!hasVelocitySample) {
                        velocityTracker.addPosition(change.previousUptimeMillis, change.previousPosition)
                        hasVelocitySample = true
                    }
                    velocityTracker.addPointerInputChange(change)
                    val slotW = currentSlotWidthPx().coerceAtLeast(1f)
                    totalDragPx += dragAmount
                    val raw = dragStartIndex + totalDragPx / slotW
                    val banded = liquidRubberBand(raw, maxIndex)
                    latestDragIndex = banded
                    scope.launch { state.travel.snapTo(banded) }
                    val nearest = banded.roundToInt().coerceIn(0, lastIndex)
                    if (nearest != state.lastHapticSlot) {
                        state.lastHapticSlot = nearest
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
                onDragEnd = {
                    val slotW = currentSlotWidthPx().coerceAtLeast(1f)
                    val release =
                        resolvePillDragRelease(
                            currentIndex = latestDragIndex,
                            velocityPxPerSec = velocityTracker.calculateVelocity().x,
                            slotWidthPx = slotW,
                            lastIndex = lastIndex,
                            reduceMotion = reduceMotion,
                        )
                    state.pendingInitialVelocity = release.initialSlotVelocity
                    state.isDragging = false
                    state.settleNonce++
                    currentOnSelectIndex(release.targetIndex)
                },
                onDragCancel = {
                    state.pendingInitialVelocity = 0f
                    state.isDragging = false
                    state.settleNonce++
                },
            )
        }
    }

/**
 * 绘制扁平哑光滑动胶囊滑块（参考 mini-bangumi `ZenFloatingBottomBar`）：
 * 无阴影、无高光渐变、无镜面描边、无折射色散，仅使用干净的色调层级填充。
 */
fun DrawScope.drawMatteSliderLens(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    color: Color,
) {
    val safeW = width.coerceAtLeast(0f)
    val safeH = height.coerceAtLeast(0f)
    if (safeW <= 0f || safeH <= 0f) return
    val radius = minOf(safeW, safeH) / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(left, top),
        size = Size(safeW, safeH),
        cornerRadius = CornerRadius(radius, radius),
    )
}
