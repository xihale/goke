package app.goke.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 浮起滑选菜单的数据项。
 * [dotColor] 非空时在文字前渲染一枚 8dp 语义色点（如优先级、清单色）。
 */
data class HoldDragOption<T>(
    val value: T,
    val label: String,
    val dotColor: Color? = null,
    val subtitle: String? = null,
)

/** 浮起滑选命中结果：包含命中行下标、行内磁吸微移与远端橡皮筋偏移。 */
internal data class HoldDragHitResult(
    val index: Int?,
    val microDriftYPx: Float = 0f,
    val rubberBandYPx: Float = 0f,
)

/**
 * 纯几何计算器：计算 [HoldDragMenu] 的弹出方向、手指滑动命中行、磁吸微移与远端橡皮筋，便于单测验证。
 */
internal object HoldDragMath {
    /** 决定菜单在触发器上方还是下方展开：优先上方，上方空间不足时翻转到下方。 */
    fun shouldOpenAbove(
        anchorTopInWindowPx: Float,
        menuHeightPx: Float,
        gapPx: Float,
        minTopClearancePx: Float,
    ): Boolean = anchorTopInWindowPx >= menuHeightPx + gapPx + minTopClearancePx

    /** 行内磁吸微移：手指偏离行中心时给予有界阻尼偏移。 */
    fun magneticMicroDrift(
        deltaFromRowCenterPx: Float,
        maxDriftPx: Float,
        factor: Float = 0.14f,
    ): Float {
        if (maxDriftPx <= 0f) return 0f
        return (deltaFromRowCenterPx * factor).coerceIn(-maxDriftPx, maxDriftPx)
    }

    /** 远端越界橡皮筋阻力曲线：单调递增且渐近受限于 [limitPx]。 */
    fun rubberBand(
        overshootPx: Float,
        limitPx: Float,
    ): Float {
        if (overshootPx == 0f || limitPx <= 0f) return 0f
        val sign = if (overshootPx > 0f) 1f else -1f
        val mag = abs(overshootPx)
        return sign * limitPx * (1f - exp(-mag / (limitPx * 3f)))
    }

    /**
     * 根据手指相对触发器左上角的坐标 [pointerLocal]，返回命中的选项下标（无命中返回 null）。
     * 水平方向放宽 [horizontalSlopPx] 容差，便于单手拇指自然滑选。
     */
    fun hitTestIndex(
        pointerLocalX: Float,
        pointerLocalY: Float,
        anchorHeightPx: Float,
        menuLeftRelativeToAnchorPx: Float,
        menuWidthPx: Float,
        menuPaddingVerticalPx: Float,
        rowHeightPx: Float,
        gapPx: Float,
        optionCount: Int,
        openAbove: Boolean,
        horizontalSlopPx: Float,
    ): Int? {
        if (optionCount <= 0 || rowHeightPx <= 0f) return null
        val menuRight = menuLeftRelativeToAnchorPx + menuWidthPx
        if (pointerLocalX < menuLeftRelativeToAnchorPx - horizontalSlopPx ||
            pointerLocalX > menuRight + horizontalSlopPx
        ) {
            return null
        }
        val menuHeight = menuPaddingVerticalPx * 2f + rowHeightPx * optionCount
        val menuTop =
            if (openAbove) {
                -gapPx - menuHeight
            } else {
                anchorHeightPx + gapPx
            }
        val relY = pointerLocalY - (menuTop + menuPaddingVerticalPx)
        if (relY < 0f || relY >= rowHeightPx * optionCount) return null
        return (relY / rowHeightPx).toInt().coerceIn(0, optionCount - 1)
    }

    /**
     * 基于实际测得浮层偏移与各行真实边界（支持大字号与副标题变高行）执行命中测试、磁吸微移与远端橡皮筋计算。
     */
    fun hitTestAtOffset(
        pointerLocalX: Float,
        pointerLocalY: Float,
        menuLeftRelativeToAnchorPx: Float,
        menuTopRelativeToAnchorPx: Float,
        menuWidthPx: Float,
        rowTopsPx: FloatArray,
        rowHeightsPx: FloatArray,
        optionCount: Int,
        openAbove: Boolean,
        horizontalSlopPx: Float,
        overshootZonePx: Float,
        maxMicroDriftPx: Float,
        rubberLimitPx: Float,
        microDriftFactor: Float = 0.14f,
    ): HoldDragHitResult {
        if (optionCount <= 0 || rowTopsPx.size < optionCount || rowHeightsPx.size < optionCount) {
            return HoldDragHitResult(null)
        }
        val menuRight = menuLeftRelativeToAnchorPx + menuWidthPx
        if (pointerLocalX < menuLeftRelativeToAnchorPx - horizontalSlopPx ||
            pointerLocalX > menuRight + horizontalSlopPx
        ) {
            return HoldDragHitResult(null)
        }
        val pointerMenuY = pointerLocalY - menuTopRelativeToAnchorPx
        val firstTop = rowTopsPx[0]
        val lastIndex = optionCount - 1
        val lastBottom = rowTopsPx[lastIndex] + rowHeightsPx[lastIndex]

        if (pointerMenuY in firstTop..lastBottom) {
            var matched = lastIndex
            for (i in 0 until optionCount) {
                val rBottom = rowTopsPx[i] + rowHeightsPx[i]
                if (pointerMenuY < rBottom || i == lastIndex) {
                    matched = i
                    break
                }
            }
            val centerY = rowTopsPx[matched] + rowHeightsPx[matched] * 0.5f
            val drift = magneticMicroDrift(pointerMenuY - centerY, maxMicroDriftPx, microDriftFactor)
            return HoldDragHitResult(index = matched, microDriftYPx = drift, rubberBandYPx = 0f)
        }

        if (openAbove && pointerMenuY < firstTop) {
            val overshoot = pointerMenuY - firstTop
            if (-overshoot <= overshootZonePx) {
                val drift = magneticMicroDrift(-rowHeightsPx[0] * 0.5f, maxMicroDriftPx, microDriftFactor)
                return HoldDragHitResult(
                    index = 0,
                    microDriftYPx = drift,
                    rubberBandYPx = rubberBand(overshoot, rubberLimitPx),
                )
            }
            return HoldDragHitResult(null)
        }

        if (!openAbove && pointerMenuY > lastBottom) {
            val overshoot = pointerMenuY - lastBottom
            if (overshoot <= overshootZonePx) {
                val drift = magneticMicroDrift(rowHeightsPx[lastIndex] * 0.5f, maxMicroDriftPx, microDriftFactor)
                return HoldDragHitResult(
                    index = lastIndex,
                    microDriftYPx = drift,
                    rubberBandYPx = rubberBand(overshoot, rubberLimitPx),
                )
            }
            return HoldDragHitResult(null)
        }

        return HoldDragHitResult(null)
    }
}

private class RowBoundsCache(
    val count: Int,
) {
    val top = FloatArray(count)
    val height = FloatArray(count)
    val valid = BooleanArray(count)

    fun fillFallback(
        verticalPadPx: Float,
        rowHeightPx: Float,
    ) {
        for (i in 0 until count) {
            if (!valid[i]) {
                top[i] = verticalPadPx + i * rowHeightPx
                height[i] = rowHeightPx
            }
        }
    }

    fun centerY(
        index: Int,
        verticalPadPx: Float,
        rowHeightPx: Float,
    ): Float {
        if (index !in 0 until count) return verticalPadPx + rowHeightPx * 0.5f
        val t = if (valid[index]) top[index] else verticalPadPx + index * rowHeightPx
        val h = if (valid[index]) height[index] else rowHeightPx
        return t + h * 0.5f
    }

    fun heightOf(
        index: Int,
        rowHeightPx: Float,
    ): Float = if (index in 0 until count && valid[index]) height[index] else rowHeightPx
}

/**
 * 按下弹出 · 手指滑选 · 抬手确认的轻量化浮层选择器。
 *
 * 交互设计：
 * - **一气呵成滑选**：按住触发器（110ms）或纵向轻拂即在上方（或下方）绽放无边框色调菜单，
 *   手指不离屏滑动至目标项（连续液态胶囊跟手 + 跨项轻微刻度触觉），抬手即选中并收起。
 * - **横向滚动无冲突**：在横向滚动条内水平滑动优先让位给父容器，不误弹菜单。
 * - **防误触取消与远端容错**：向触发器方向回退取消；略微越过远端边缘触发橡皮筋阻尼并保留边缘项选中。
 * - **兼顾点按习惯**：轻点后抬手保持菜单展开，可再次点选任意项、点空白处或按返回键关闭。
 */
@Composable
fun <T> HoldDragMenu(
    options: List<HoldDragOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    onOpenChange: ((Boolean) -> Unit)? = null,
    trigger: @Composable (expanded: Boolean) -> Unit,
) {
    if (options.isEmpty()) {
        Box(modifier) { trigger(false) }
        return
    }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()

    val latestOptions by rememberUpdatedState(options)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestOnOpenChange by rememberUpdatedState(onOpenChange)
    val latestReduce by rememberUpdatedState(reduce)

    val rowHeightDp = 44.dp
    val verticalPadDp = 6.dp
    val gapDp = 8.dp
    val rowHeightPx = with(density) { rowHeightDp.toPx() }
    val verticalPadPx = with(density) { verticalPadDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }
    val minTopClearancePx = with(density) { 48.dp.toPx() }
    val horizontalSlopPx = with(density) { 36.dp.toPx() }
    val edgeMarginPx = with(density) { 12.dp.roundToPx() }
    val overshootZonePx = with(density) { 28.dp.toPx() }
    val maxMicroDriftPx = with(density) { 3.5.dp.toPx() }
    val rubberLimitPx = with(density) { 6.dp.toPx() }

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val statusTopPx = WindowInsets.statusBars.getTop(density)
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val safeTopPx = statusTopPx + edgeMarginPx
    val safeBottomPx = maxOf(imeBottomPx, navBottomPx) + edgeMarginPx

    var expanded by remember { mutableStateOf(false) }
    var isMounted by remember { mutableStateOf(false) }
    if (expanded && !isMounted) isMounted = true

    var isPressingTrigger by remember { mutableStateOf(false) }
    var justCommitted by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    var prevHoveredIndex by remember { mutableStateOf<Int?>(null) }
    var lastOutsideDismissMs by remember { mutableLongStateOf(0L) }

    var anchorTopInWindowPx by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var anchorSize by remember { mutableStateOf(IntSize.Zero) }
    var popupOffsetFromAnchorX by remember { mutableIntStateOf(0) }
    var popupOffsetFromAnchorY by remember { mutableIntStateOf(0) }
    var popupMeasuredWidthPx by remember { mutableIntStateOf(0) }
    var popupMeasuredHeightPx by remember { mutableIntStateOf(0) }
    var popupPivotX by remember { mutableFloatStateOf(0.5f) }

    val menuHeightPx = verticalPadPx * 2f + rowHeightPx * options.size
    val openAbove =
        HoldDragMath.shouldOpenAbove(
            anchorTopInWindowPx = anchorTopInWindowPx,
            menuHeightPx = menuHeightPx,
            gapPx = gapPx,
            minTopClearancePx = minTopClearancePx,
        )
    val latestOpenAbove by rememberUpdatedState(openAbove)
    var resolvedOpenAbove by remember { mutableStateOf(openAbove) }

    val rowBoundsCache = remember(options.size) { RowBoundsCache(options.size) }
    val latestRowBoundsCache by rememberUpdatedState(rowBoundsCache)

    val openProgress = remember { Animatable(0f) }
    val menuRubberY = remember { Animatable(0f) }
    val triggerScale = remember { Animatable(1f) }
    val capsuleCenterY = remember { Animatable(0f) }
    val capsuleHeight = remember { Animatable(rowHeightPx) }
    val capsuleAlpha = remember { Animatable(0f) }
    val capsuleMicroDriftY = remember { Animatable(0f) }
    val capsuleScale = remember { Animatable(1f) }

    val pressSpec = MintTheme.press<Float>()
    val popSpec = MintTheme.expressivePop<Float>()
    val fastEffectsFloat = MintTheme.fastEffects<Float>()

    fun setOpen(open: Boolean) {
        if (open && !expanded) {
            resolvedOpenAbove = latestOpenAbove
        }
        if (expanded != open) {
            expanded = open
            if (!open) hoveredIndex = null
            latestOnOpenChange?.invoke(open)
        }
    }

    fun commitSelection(index: Int) {
        val opt = latestOptions.getOrNull(index) ?: return
        justCommitted = true
        latestOnSelect(opt.value)
        if (latestReduce) {
            setOpen(false)
        } else {
            hoveredIndex = index
            scope.launch {
                capsuleScale.snapTo(0.97f)
                launch {
                    capsuleScale.animateTo(
                        1f,
                        spring(dampingRatio = 0.78f, stiffness = 760f),
                    )
                }
                delay(45L)
                setOpen(false)
            }
        }
    }

    BackHandler(enabled = expanded) { setOpen(false) }

    LaunchedEffect(expanded, reduce) {
        if (expanded) {
            capsuleScale.snapTo(1f)
            if (reduce) {
                openProgress.snapTo(1f)
            } else {
                openProgress.animateTo(
                    1f,
                    spring(
                        dampingRatio = 0.78f,
                        stiffness = 760f,
                        visibilityThreshold = 0.001f,
                    ),
                )
            }
        } else {
            if (!reduce && openProgress.value > 0.001f) {
                openProgress.animateTo(
                    0f,
                    spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 1100f,
                        visibilityThreshold = 0.002f,
                    ),
                )
            } else {
                openProgress.snapTo(0f)
            }
            menuRubberY.snapTo(0f)
            capsuleMicroDriftY.snapTo(0f)
            capsuleAlpha.snapTo(0f)
            capsuleScale.snapTo(1f)
            hoveredIndex = null
            prevHoveredIndex = null
            popupMeasuredWidthPx = 0
            popupMeasuredHeightPx = 0
            isMounted = false
        }
    }

    LaunchedEffect(isPressingTrigger, reduce) {
        if (reduce) {
            triggerScale.snapTo(1f)
        } else if (isPressingTrigger) {
            triggerScale.animateTo(0.93f, pressSpec)
        } else {
            val releaseSpec = if (justCommitted) popSpec else pressSpec
            justCommitted = false
            triggerScale.animateTo(1f, releaseSpec)
        }
    }

    LaunchedEffect(hoveredIndex, reduce) {
        val target = hoveredIndex
        val prev = prevHoveredIndex
        prevHoveredIndex = target
        if (target != null) {
            val targetCy = rowBoundsCache.centerY(target, verticalPadPx, rowHeightPx)
            val targetH = rowBoundsCache.heightOf(target, rowHeightPx)
            if (prev == null || reduce) {
                capsuleCenterY.snapTo(targetCy)
                capsuleHeight.snapTo(targetH)
                if (reduce) {
                    capsuleAlpha.snapTo(1f)
                } else {
                    capsuleAlpha.animateTo(1f, fastEffectsFloat)
                }
            } else {
                launch {
                    capsuleCenterY.animateTo(
                        targetCy,
                        spring(dampingRatio = 0.82f, stiffness = 1050f),
                    )
                }
                launch {
                    capsuleHeight.animateTo(
                        targetH,
                        spring(dampingRatio = 0.90f, stiffness = 1100f),
                    )
                }
                if (capsuleAlpha.value < 0.99f) {
                    launch { capsuleAlpha.animateTo(1f, fastEffectsFloat) }
                }
            }
        } else {
            if (reduce) {
                capsuleAlpha.snapTo(0f)
                capsuleMicroDriftY.snapTo(0f)
                menuRubberY.snapTo(0f)
            } else {
                launch { capsuleAlpha.animateTo(0f, fastEffectsFloat) }
                launch { capsuleMicroDriftY.animateTo(0f, pressSpec) }
                launch {
                    menuRubberY.animateTo(
                        0f,
                        spring(dampingRatio = 0.80f, stiffness = 800f),
                    )
                }
            }
        }
    }

    Box(
        modifier
            .onGloballyPositioned { coords ->
                anchorTopInWindowPx = coords.positionInWindow().y
                anchorSize = coords.size
            }.pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val wasAlreadyOpen = expanded || (SystemClock.uptimeMillis() - lastOutsideDismissMs < 120L)
                    isPressingTrigger = true

                    var enteredDragSelecting = false
                    var draggedBeyondSlop = false
                    var lastHover: Int? = null
                    var committed = false

                    try {
                        val holdDeadlineMs = SystemClock.uptimeMillis() + 110L
                        var aborted = false
                        var completedTap = false

                        while (true) {
                            val remaining = holdDeadlineMs - SystemClock.uptimeMillis()
                            if (remaining <= 0L) {
                                enteredDragSelecting = true
                                setOpen(true)
                                break
                            }
                            val event = withTimeoutOrNull(remaining) { awaitPointerEvent() }
                            if (event == null) {
                                enteredDragSelecting = true
                                setOpen(true)
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || change.isConsumed) {
                                aborted = true
                                break
                            }
                            if (!change.pressed) {
                                change.consume()
                                if (wasAlreadyOpen) setOpen(false) else setOpen(true)
                                completedTap = true
                                break
                            }
                            val pos = change.position
                            val dx = abs(pos.x - downPos.x)
                            val dy = abs(pos.y - downPos.y)
                            if (hypot(dx, dy) > touchSlop) {
                                if (dx > dy && !wasAlreadyOpen) {
                                    aborted = true
                                    break
                                } else {
                                    change.consume()
                                    draggedBeyondSlop = true
                                    enteredDragSelecting = true
                                    setOpen(true)
                                    break
                                }
                            }
                        }

                        if (!aborted && !completedTap && enteredDragSelecting) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) {
                                    val chosen = lastHover
                                    if (chosen != null) {
                                        committed = true
                                        commitSelection(chosen)
                                    } else if (draggedBeyondSlop) {
                                        setOpen(false)
                                    }
                                    // 长按 >=110ms 且未拖离触发器抬手：保留展开态，便于犹豫用户继续点选
                                    break
                                }
                                val pos: Offset = change.position
                                if (!draggedBeyondSlop && hypot(pos.x - downPos.x, pos.y - downPos.y) > touchSlop) {
                                    draggedBeyondSlop = true
                                }
                                if (draggedBeyondSlop) {
                                    val count = latestOptions.size
                                    val cache = latestRowBoundsCache
                                    cache.fillFallback(verticalPadPx, rowHeightPx)
                                    val effectiveWidth =
                                        if (popupMeasuredWidthPx > 0) {
                                            popupMeasuredWidthPx.toFloat()
                                        } else {
                                            with(density) { 156.dp.toPx() }
                                        }
                                    val effectiveHeight =
                                        if (popupMeasuredHeightPx > 0) {
                                            popupMeasuredHeightPx.toFloat()
                                        } else {
                                            verticalPadPx * 2f + rowHeightPx * count
                                        }
                                    val effectiveMenuTop =
                                        if (popupMeasuredHeightPx > 0) {
                                            popupOffsetFromAnchorY.toFloat()
                                        } else if (resolvedOpenAbove) {
                                            -gapPx - effectiveHeight
                                        } else {
                                            anchorSize.height.toFloat() + gapPx
                                        }
                                    val hitResult =
                                        HoldDragMath.hitTestAtOffset(
                                            pointerLocalX = pos.x,
                                            pointerLocalY = pos.y,
                                            menuLeftRelativeToAnchorPx = popupOffsetFromAnchorX.toFloat(),
                                            menuTopRelativeToAnchorPx = effectiveMenuTop,
                                            menuWidthPx = effectiveWidth,
                                            rowTopsPx = cache.top,
                                            rowHeightsPx = cache.height,
                                            optionCount = count,
                                            openAbove = resolvedOpenAbove,
                                            horizontalSlopPx = horizontalSlopPx,
                                            overshootZonePx = overshootZonePx,
                                            maxMicroDriftPx = maxMicroDriftPx,
                                            rubberLimitPx = rubberLimitPx,
                                        )
                                    if (hitResult.index != lastHover) {
                                        lastHover = hitResult.index
                                        hoveredIndex = hitResult.index
                                        if (hitResult.index != null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    if (!latestReduce && hitResult.index != null) {
                                        scope.launch {
                                            capsuleMicroDriftY.snapTo(hitResult.microDriftYPx)
                                            menuRubberY.snapTo(hitResult.rubberBandYPx)
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        isPressingTrigger = false
                        if (!committed) {
                            scope.launch {
                                if (latestReduce) {
                                    capsuleMicroDriftY.snapTo(0f)
                                    menuRubberY.snapTo(0f)
                                } else {
                                    launch { capsuleMicroDriftY.animateTo(0f, pressSpec) }
                                    launch {
                                        menuRubberY.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.80f, stiffness = 800f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
    ) {
        Box(
            Modifier.graphicsLayer {
                val s = triggerScale.value
                scaleX = s
                scaleY = s
            },
        ) {
            trigger(expanded)
        }

        if (isMounted) {
            val positionProvider =
                remember(resolvedOpenAbove, gapPx, edgeMarginPx, safeTopPx, safeBottomPx) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: IntRect,
                            windowSize: IntSize,
                            layoutDirection: LayoutDirection,
                            popupContentSize: IntSize,
                        ): IntOffset {
                            popupMeasuredWidthPx = popupContentSize.width
                            popupMeasuredHeightPx = popupContentSize.height
                            val idealX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
                            val maxX = (windowSize.width - popupContentSize.width - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                            val clampedX = idealX.coerceIn(edgeMarginPx, maxX)
                            popupOffsetFromAnchorX = clampedX - anchorBounds.left
                            val anchorCenterX = anchorBounds.left + anchorBounds.width * 0.5f
                            popupPivotX =
                                ((anchorCenterX - clampedX) / popupContentSize.width.coerceAtLeast(1))
                                    .coerceIn(0.12f, 0.88f)
                            val gapInt = gapPx.roundToInt()
                            val maxY = (windowSize.height - safeBottomPx - popupContentSize.height).coerceAtLeast(safeTopPx)
                            val rawY =
                                if (resolvedOpenAbove) {
                                    anchorBounds.top - gapInt - popupContentSize.height
                                } else {
                                    anchorBounds.bottom + gapInt
                                }
                            val y = rawY.coerceIn(safeTopPx, maxY)
                            popupOffsetFromAnchorY = y - anchorBounds.top
                            return IntOffset(clampedX, y)
                        }
                    }
                }
            Popup(
                popupPositionProvider = positionProvider,
                onDismissRequest = {
                    if (!isPressingTrigger) {
                        lastOutsideDismissMs = SystemClock.uptimeMillis()
                        setOpen(false)
                    }
                },
                properties =
                    PopupProperties(
                        focusable = false,
                        dismissOnClickOutside = true,
                        clippingEnabled = false,
                    ),
            ) {
                Surface(
                    modifier =
                        Modifier.graphicsLayer {
                            val p = openProgress.value
                            val clamped = p.coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(popupPivotX, if (resolvedOpenAbove) 1f else 0f)
                            val s = 0.84f + 0.16f * p
                            scaleX = s
                            scaleY = s
                            val travelPx = 10.dp.toPx()
                            translationY = (if (resolvedOpenAbove) travelPx else -travelPx) * (1f - p) + menuRubberY.value
                            alpha = (clamped * 2.2f).coerceIn(0f, 1f)
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = scheme.surfaceContainerHigh,
                    shadowElevation = 3.dp,
                ) {
                    Column(
                        Modifier
                            .width(IntrinsicSize.Max)
                            .widthIn(min = 148.dp, max = 240.dp)
                            .drawBehind {
                                val a = capsuleAlpha.value
                                if (a <= 0.005f) return@drawBehind
                                val hInset = 6.dp.toPx()
                                val h = capsuleHeight.value * capsuleScale.value
                                val w = (size.width - hInset * 2f) * (0.985f + 0.015f * capsuleScale.value)
                                val left = (size.width - w) * 0.5f
                                val top = capsuleCenterY.value + capsuleMicroDriftY.value - h * 0.5f
                                drawRoundRect(
                                    color = scheme.primaryContainer.copy(alpha = a),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                                )
                            }.padding(vertical = verticalPadDp, horizontal = 6.dp),
                    ) {
                        options.forEachIndexed { idx, opt ->
                            val isSelected = opt.value == selected
                            val isHovered = hoveredIndex == idx
                            val fg by animateColorAsState(
                                when {
                                    isHovered -> scheme.onPrimaryContainer
                                    isSelected -> scheme.primary
                                    else -> scheme.onSurface
                                },
                                MintTheme.fastEffects(),
                                label = "hold-drag-row-fg",
                            )
                            val subFg by animateColorAsState(
                                if (isHovered) scheme.onPrimaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant,
                                MintTheme.fastEffects(),
                                label = "hold-drag-row-sub-fg",
                            )
                            val checkTint by animateColorAsState(
                                if (isHovered) scheme.onPrimaryContainer else scheme.primary,
                                MintTheme.fastEffects(),
                                label = "hold-drag-row-check",
                            )
                            val contentScale by animateFloatAsState(
                                if (isHovered) 1.015f else 1f,
                                MintTheme.press(),
                                label = "hold-drag-row-scale",
                            )
                            val dotScale by animateFloatAsState(
                                if (isHovered) 1.18f else 1f,
                                MintTheme.expressivePop(),
                                label = "hold-drag-dot-scale",
                            )
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = rowHeightDp)
                                    .onPlaced { coords ->
                                        rowBoundsCache.top[idx] = verticalPadPx + coords.positionInParent().y
                                        rowBoundsCache.height[idx] = coords.size.height.toFloat()
                                        rowBoundsCache.valid[idx] = true
                                    }.clip(RoundedCornerShape(10.dp))
                                    .semantics {
                                        this.selected = isSelected
                                    }.mintClickable(role = Role.RadioButton) {
                                        commitSelection(idx)
                                    }.padding(horizontal = 12.dp, vertical = 8.dp)
                                    .graphicsLayer {
                                        scaleX = contentScale
                                        scaleY = contentScale
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (opt.dotColor != null) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .graphicsLayer {
                                                scaleX = dotScale
                                                scaleY = dotScale
                                            }.clip(CircleShape)
                                            .background(opt.dotColor),
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        opt.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = fg,
                                        fontWeight = if (isSelected || isHovered) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!opt.subtitle.isNullOrBlank()) {
                                        Text(
                                            opt.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = subFg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = checkTint,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 单行轻触发器 + [HoldDragMenu]：替代散浮胶囊堆砌，展示「当前值 ▾」，
 * 支持按住直接滑选或轻点展开选择。
 */
@Composable
fun <T> HoldDragValueTrigger(
    options: List<HoldDragOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    val reduce = LocalReduceMotion.current
    val nudgePx = with(LocalDensity.current) { 4.dp.roundToPx() }
    val fastEffectsFloat = MintTheme.fastEffects<Float>()
    val pressIntOffset = MintTheme.press<IntOffset>()
    val current = options.firstOrNull { it.value == selected }
    HoldDragMenu(
        options = options,
        selected = selected,
        onSelect = onSelect,
        modifier = modifier,
    ) { expanded ->
        val fg by animateColorAsState(
            if (expanded) scheme.primary else scheme.onSurface,
            MintTheme.fastEffects(),
            label = "hold-drag-trigger-fg",
        )
        val chevronTint by animateColorAsState(
            if (expanded) scheme.primary else scheme.onSurfaceVariant,
            MintTheme.fastEffects(),
            label = "hold-drag-trigger-chevron",
        )
        val chevronRot by animateFloatAsState(
            if (expanded) 180f else 0f,
            MintTheme.spec(),
            label = "hold-drag-chevron-rot",
        )
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (current?.dotColor != null) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(current.dotColor))
            }
            AnimatedContent(
                targetState = current?.label ?: placeholder,
                transitionSpec = {
                    if (reduce) {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    } else {
                        (
                            fadeIn(fastEffectsFloat) +
                                slideInVertically(pressIntOffset) { nudgePx }
                        ) togetherWith
                            (
                                fadeOut(fastEffectsFloat) +
                                    slideOutVertically(pressIntOffset) { -nudgePx }
                            )
                    }
                },
                label = "hold-drag-trigger-label",
            ) { labelText ->
                Text(
                    labelText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = fg,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier =
                    Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = chevronRot },
                tint = chevronTint,
            )
        }
    }
}

private class TabBoundsCache(
    size: Int,
) {
    val left = FloatArray(size)
    val width = FloatArray(size)
    val valid = BooleanArray(size)
}

/**
 * 极简无框横排文字筛选条：替代 `LazyRow` / `FlowRow` 椭圆胶囊堆砌。
 * 选中项以主色字重 + 底部 2dp 连续滑动细指示线区分，切换时平滑居中滚入可视区。
 */
@Composable
fun <T> InlineTabStrip(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    itemSpacing: Dp = 18.dp,
) {
    if (options.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val onPrimary = LocalOnPrimaryContainer.current
    val reduce = LocalReduceMotion.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val scrollState = rememberScrollState()

    val selectedIndex = options.indexOfFirst { it.first == selected }
    val boundsCache = remember(options.size) { TabBoundsCache(options.size) }
    var layoutVersion by remember { mutableIntStateOf(0) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }

    val indicatorCenterX = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    var hasPositioned by remember { mutableStateOf(false) }

    val startPaddingPx = with(density) { contentPadding.calculateStartPadding(layoutDirection).toPx() }
    val minIndicatorW = with(density) { 16.dp.toPx() }
    val maxIndicatorW = with(density) { 28.dp.toPx() }
    val indicatorColor by animateColorAsState(
        if (onPrimary) scheme.onPrimaryContainer else scheme.primary,
        MintTheme.fastEffects(),
        label = "inline-tab-strip-indicator",
    )

    LaunchedEffect(selectedIndex, layoutVersion, reduce) {
        if (selectedIndex in options.indices && boundsCache.valid[selectedIndex]) {
            val targetCx = boundsCache.left[selectedIndex] + boundsCache.width[selectedIndex] * 0.5f
            val targetW = (boundsCache.width[selectedIndex] * 0.52f).coerceIn(minIndicatorW, maxIndicatorW)
            if (!hasPositioned || reduce) {
                indicatorCenterX.snapTo(targetCx)
                indicatorWidth.snapTo(targetW)
                hasPositioned = true
            } else {
                launch {
                    indicatorCenterX.animateTo(
                        targetCx,
                        spring(dampingRatio = 0.85f, stiffness = 820f),
                    )
                }
                launch {
                    indicatorWidth.animateTo(
                        targetW,
                        spring(dampingRatio = 0.90f, stiffness = 900f),
                    )
                }
            }
        }
    }

    LaunchedEffect(selectedIndex, layoutVersion, viewportWidthPx, reduce) {
        if (selectedIndex in options.indices &&
            scrollState.maxValue > 0 &&
            viewportWidthPx > 0 &&
            boundsCache.valid[selectedIndex]
        ) {
            val tabCenter = startPaddingPx + boundsCache.left[selectedIndex] + boundsCache.width[selectedIndex] * 0.5f
            val targetScroll = (tabCenter - viewportWidthPx * 0.5f).roundToInt().coerceIn(0, scrollState.maxValue)
            if (reduce) {
                scrollState.scrollTo(targetScroll)
            } else {
                scrollState.animateScrollTo(
                    targetScroll,
                    spring(dampingRatio = 0.92f, stiffness = 560f),
                )
            }
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { viewportWidthPx = it.width },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(contentPadding)
                .drawBehind {
                    if (selectedIndex !in options.indices || !hasPositioned) return@drawBehind
                    val w = indicatorWidth.value
                    if (w <= 0.5f) return@drawBehind
                    val h = 2.dp.toPx()
                    val bottomOffset = 6.dp.toPx()
                    val left = indicatorCenterX.value - w * 0.5f
                    val top = (size.height - bottomOffset - h).coerceAtLeast(0f)
                    drawRoundRect(
                        color = indicatorColor,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(h * 0.5f, h * 0.5f),
                    )
                },
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { idx, (value, label) ->
                InlineTabItem(
                    label = label,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    showIndicator = false,
                    modifier =
                        Modifier.onPlaced { coords ->
                            val x = coords.positionInParent().x
                            val w = coords.size.width.toFloat()
                            if (!boundsCache.valid[idx] ||
                                abs(boundsCache.left[idx] - x) > 0.5f ||
                                abs(boundsCache.width[idx] - w) > 0.5f
                            ) {
                                boundsCache.left[idx] = x
                                boundsCache.width[idx] = w
                                boundsCache.valid[idx] = true
                                layoutVersion++
                            }
                        },
                )
            }
        }
    }
}

/**
 * 单枚无框文字选项（用于自由拼接的横排筛选条或动作项）。
 * [selected] 为 null 时表现为纯文字动作按钮（无选中态语义）。
 */
@Composable
fun InlineTabItem(
    label: String,
    selected: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = if (selected == null) Role.Button else Role.Tab,
    showIndicator: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val onPrimary = LocalOnPrimaryContainer.current
    val isSelected = selected == true
    val fg by animateColorAsState(
        when {
            isSelected && onPrimary -> scheme.onPrimaryContainer
            isSelected -> scheme.primary
            onPrimary -> scheme.onPrimaryContainer.copy(alpha = 0.68f)
            else -> scheme.onSurfaceVariant
        },
        MintTheme.fastEffects(),
        label = "inline-tab-fg",
    )
    val indicatorFraction by animateFloatAsState(
        if (isSelected && showIndicator) 1f else 0f,
        MintTheme.press(),
        label = "inline-tab-indicator",
    )
    Column(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .semantics {
                this.role = role
                if (role != Role.Button) this.selected = isSelected
            }.mintClickable(pressedScale = 0.96f) { onClick() }
            .drawBehind {
                if (!showIndicator || indicatorFraction <= 0.01f) return@drawBehind
                val w = 16.dp.toPx() * indicatorFraction
                val h = 2.dp.toPx()
                val bottomOffset = 6.dp.toPx()
                val left = (size.width - w) * 0.5f
                val top = (size.height - bottomOffset - h).coerceAtLeast(0f)
                drawRoundRect(
                    color = fg.copy(alpha = indicatorFraction.coerceIn(0f, 1f)),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h * 0.5f, h * 0.5f),
                )
            }.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 扁平排版选项组：替代表单/抽屉内的 `ChipChoice` 胶囊堆砌，
 * 竖向排列 `FlatOptionRow`，右侧仅选中项给细勾。
 */
@Composable
fun <T> FlatOptionGroup(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            FlatOptionRow(
                label = label,
                selected = value == selected,
                onClick = { onSelect(value) },
            )
        }
    }
}
