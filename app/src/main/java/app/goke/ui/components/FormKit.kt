package app.goke.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.ui.icons.Visibility
import app.goke.ui.icons.VisibilityOff
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.LocalGlobalWallpaperCardOpacity
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalOpaqueColorScheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 圆角微色阶输入容器（12dp surfaceContainerHighest）：取代底边横线输入，
 * 聚焦时平滑过渡主色细描边，支持密码显隐切换、校验提示、自定义 IME 动作与尾置插槽。
 */
@Composable
fun TonalField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    number: Boolean = false,
    secret: Boolean = false,
    placeholder: String? = null,
    isError: Boolean = false,
    supporting: String? = null,
    imeAction: ImeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    shape: Shape = RoundedCornerShape(12.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    showFocusBorder: Boolean = containerColor != Color.Transparent,
    focusRequester: FocusRequester? = null,
) {
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var revealSecret by remember { mutableStateOf(false) }
    val effectiveMinLines = if (singleLine) 1 else minLines.coerceAtLeast(1)
    val effectiveMaxLines = if (singleLine) 1 else maxLines.coerceAtLeast(effectiveMinLines)
    val effectiveContainerColor =
        if (enabled || containerColor == Color.Transparent) {
            containerColor
        } else {
            containerColor.copy(alpha = containerColor.alpha * 0.6f)
        }
    val labelColor =
        when {
            !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
            isError -> scheme.error
            focused -> scheme.primary
            else -> scheme.onSurfaceVariant
        }
    val borderColor by animateColorAsState(
        when {
            !showFocusBorder || !enabled -> Color.Transparent
            isError -> scheme.error
            focused -> scheme.primary.copy(alpha = 0.65f)
            else -> Color.Transparent
        },
        MintTheme.fastEffects(),
        label = "field-border",
    )
    val outerVerticalPad = if (label.isNotBlank() || supporting != null || containerColor != Color.Transparent) 4.dp else 0.dp
    val keyboardActions =
        if (onImeAction != null) {
            KeyboardActions(
                onDone = { onImeAction() },
                onGo = { onImeAction() },
                onNext = { onImeAction() },
                onSearch = { onImeAction() },
                onSend = { onImeAction() },
            )
        } else {
            KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) })
        }
    Column(modifier.fillMaxWidth().padding(vertical = outerVerticalPad)) {
        if (label.isNotBlank()) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            enabled = enabled,
            interactionSource = interaction,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                    .semantics { if (label.isNotBlank()) contentDescription = label },
            textStyle = textStyle.copy(color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.5f)),
            cursorBrush = SolidColor(scheme.primary),
            singleLine = singleLine,
            minLines = effectiveMinLines,
            maxLines = effectiveMaxLines,
            visualTransformation = if (secret && !revealSecret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType =
                        when {
                            secret -> KeyboardType.Password
                            number -> KeyboardType.Decimal
                            else -> KeyboardType.Text
                        },
                    imeAction = imeAction,
                ),
            keyboardActions = keyboardActions,
            decorationBox = { inner ->
                val containerMod =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .background(effectiveContainerColor)
                        // ui-lint-ok: focus ring
                        .let { if (showFocusBorder) it.border(1.5.dp, borderColor, shape) else it }
                        .padding(
                            start = if (containerColor == Color.Transparent) 0.dp else 14.dp,
                            end =
                                when {
                                    trailingContent != null -> 0.dp
                                    secret -> 6.dp
                                    containerColor == Color.Transparent -> 0.dp
                                    else -> 14.dp
                                },
                            top = if (trailingContent != null && singleLine) 0.dp else 10.dp,
                            bottom = if (trailingContent != null && singleLine) 0.dp else 10.dp,
                        )
                Row(
                    containerMod,
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                placeholder,
                                style = textStyle,
                                color = scheme.onSurfaceVariant.copy(alpha = if (enabled) 0.55f else 0.38f),
                                maxLines = effectiveMaxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                    if (secret && value.isNotEmpty()) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .mintClickable(enabled = enabled, pressedScale = 0.96f, role = Role.Button) {
                                    revealSecret = !revealSecret
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (revealSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = if (enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (trailingContent != null) {
                        trailingContent()
                    }
                }
            },
        )
        if (supporting != null) {
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color =
                    when {
                        !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
                        isError -> scheme.error
                        else -> scheme.onSurfaceVariant
                    },
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
    }
}

/**
 * 统一无描边色调搜索条：最小高度 48dp，清空与可选提交按钮均保证 48dp 触控热区，
 * 遵循无描边、无点击振动的简约规范。
 */
@Composable
fun MintSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    clearContentDescription: String? = null,
    onClear: (() -> Unit)? = { onValueChange("") },
    onSearch: (() -> Unit)? = null,
    submitContentDescription: String? = null,
    submitEnabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    inputTestTag: String? = null,
    clearTestTag: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape: Shape = RoundedCornerShape(14.dp),
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val onSurfaceVariant = scheme.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(containerColor)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = null,
            tint = onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = typography.bodyLarge.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (submitEnabled) onSearch?.invoke() }),
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
                    .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                    .let { if (contentDescription != null) it.semantics { this.contentDescription = contentDescription } else it }
                    .let { if (inputTestTag != null) it.testTag(inputTestTag) else it },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = typography.bodyLarge,
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (value.isNotEmpty() && onClear != null) {
            IconButton(
                onClick = onClear,
                modifier =
                    Modifier
                        .size(48.dp)
                        .let { if (clearTestTag != null) it.testTag(clearTestTag) else it },
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = clearContentDescription,
                    tint = onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (submitContentDescription != null && onSearch != null) {
            IconButton(
                onClick = onSearch,
                enabled = submitEnabled,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = submitContentDescription,
                    tint = if (submitEnabled) scheme.primary else onSurfaceVariant.copy(alpha = 0.38f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** 兼容现有表单调用点：全部统一走圆角微色阶输入 [TonalField]。 */
@Composable
fun FieldText(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    number: Boolean = false,
    secret: Boolean = false,
    placeholder: String? = null,
    isError: Boolean = false,
    supporting: String? = null,
) {
    TonalField(
        label = label,
        value = value,
        onChange = onChange,
        modifier = modifier,
        singleLine = singleLine,
        minLines = minLines,
        number = number,
        secret = secret,
        placeholder = placeholder,
        isError = isError,
        supporting = supporting,
    )
}

/**
 * 滑动胶囊分段选择器（2–4 项等宽互斥选项）：滑块走 MintTheme.spec() 空间弹簧，
 * 与底栏胶囊同构，消除裸文字单选的点击边界模糊。
 */
@Composable
fun <T> SegmentedPill(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowReselect: Boolean = false,
    optionTestTag: ((T) -> String?)? = null,
) {
    if (options.isEmpty()) return
    val maxIndex = (options.size - 1).coerceAtLeast(0).toFloat()
    val rawIndex = options.indexOfFirst { it.first == selected }
    val selectedIndex = rawIndex.coerceAtLeast(0)
    val travel = remember { Animatable(selectedIndex.toFloat()) }
    val dragLift = remember { Animatable(0f) }
    var hasInitialized by remember { mutableStateOf(rawIndex >= 0) }
    var isDragging by remember { mutableStateOf(false) }
    var settleNonce by remember { mutableIntStateOf(0) }
    val pendingInitialVelocity = remember { floatArrayOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }

    val reduce = LocalReduceMotion.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelected by rememberUpdatedState(selectedIndex)

    val liquidSpec =
        remember(reduce) {
            MintTheme.liquidGlideSpec<Float>(reduce, visibilityThreshold = 0.001f)
        }
    val liftSpec =
        remember(reduce) {
            MintTheme.liquidGlideSpec<Float>(reduce, visibilityThreshold = 0.005f)
        }
    LaunchedEffect(rawIndex, reduce, isDragging, settleNonce) {
        if (isDragging) return@LaunchedEffect
        val initialVelocity = pendingInitialVelocity[0]
        pendingInitialVelocity[0] = 0f
        if (rawIndex >= 0) {
            val target = rawIndex.toFloat()
            if (!hasInitialized || reduce) {
                travel.snapTo(target)
                hasInitialized = true
            } else if (travel.value != target || initialVelocity != 0f) {
                travel.animateTo(
                    targetValue = target,
                    animationSpec = liquidSpec,
                    initialVelocity = initialVelocity,
                )
            }
        }
    }
    LaunchedEffect(enabled) {
        if (!enabled) {
            pendingInitialVelocity[0] = 0f
            isDragging = false
        }
    }
    LaunchedEffect(isDragging, reduce) {
        val target = if (isDragging && !reduce) 1f else 0f
        if (reduce) {
            dragLift.snapTo(target)
        } else {
            dragLift.animateTo(target, liftSpec)
        }
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.5f,
        animationSpec = MintTheme.fastEffects(),
        label = "seg-pill-alpha",
    )

    val scheme = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelLarge
    val activeFg = scheme.primary
    val inactiveFg = scheme.onSurfaceVariant
    val globalWallpaper = LocalGlobalWallpaperActive.current
    val cardOpacity = LocalGlobalWallpaperCardOpacity.current
    val dark = scheme.background.luminance() < 0.5f
    val track =
        if (globalWallpaper) {
            scheme.surfaceContainerLow
        } else {
            val baseTrack = if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainerHighest
            if (glassEnabled) baseTrack.copy(alpha = if (dark) 0.55f else 0.52f) else baseTrack
        }
    val thumb =
        if (dark) {
            lerp(scheme.surfaceContainerHigh.copy(alpha = 1f), scheme.onSurface, 0.12f).copy(alpha = if (globalWallpaper) 0.55f else 1f)
        } else {
            scheme.surface
        }
    Box(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 48.dp)
            .graphicsLayer { alpha = contentAlpha }
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .pointerInput(options.size, reduce, enabled) {
                if (!enabled || options.size <= 1) return@pointerInput
                val velocityTracker = VelocityTracker()
                var hasVelocitySample = false
                var dragStartIndex = 0f
                var latestDragIndex = 0f
                var totalDragPx = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        hasVelocitySample = false
                        pendingInitialVelocity[0] = 0f
                        isDragging = true
                        dragStartIndex = travel.value
                        latestDragIndex = dragStartIndex
                        totalDragPx = 0f
                        lastHapticSlot = currentSelected
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        if (!hasVelocitySample) {
                            velocityTracker.addPosition(change.previousUptimeMillis, change.previousPosition)
                            hasVelocitySample = true
                        }
                        velocityTracker.addPointerInputChange(change)
                        val slotW = (trackWidthPx / options.size).coerceAtLeast(1f)
                        totalDragPx += dragAmount
                        val raw = dragStartIndex + totalDragPx / slotW
                        val banded = liquidRubberBand(raw, maxIndex, reduceMotion = reduce)
                        latestDragIndex = banded
                        scope.launch { travel.snapTo(banded) }
                        val nearest = banded.roundToInt().coerceIn(0, options.lastIndex)
                        if (nearest != lastHapticSlot) {
                            lastHapticSlot = nearest
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onDragEnd = {
                        val slotW = (trackWidthPx / options.size).coerceAtLeast(1f)
                        val release =
                            resolvePillDragRelease(
                                currentIndex = latestDragIndex,
                                velocityPxPerSec = velocityTracker.calculateVelocity().x,
                                slotWidthPx = slotW,
                                lastIndex = options.lastIndex,
                                reduceMotion = reduce,
                            )
                        pendingInitialVelocity[0] = release.initialSlotVelocity
                        isDragging = false
                        settleNonce++
                        if (release.targetIndex != currentSelected) {
                            currentOnSelect(options[release.targetIndex].first)
                        }
                    },
                    onDragCancel = {
                        pendingInitialVelocity[0] = 0f
                        isDragging = false
                        settleNonce++
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(CircleShape)
                .background(track),
        ) {
            Canvas(Modifier.matchParentSize()) {
                if (rawIndex >= 0) {
                    val inset = 3.dp.toPx()
                    val slot = size.width / options.size
                    val baseW = (slot - inset * 2).coerceAtLeast(0f)
                    val baseH = (size.height - inset * 2).coerceAtLeast(0f)
                    val vel = if (reduce) 0f else travel.velocity
                    val velEnergy = (abs(vel) * 0.14f).coerceIn(0f, 1f)
                    val lift = dragLift.value
                    val stretch =
                        if (reduce) {
                            0f
                        } else {
                            (abs(vel) * 0.015f).coerceIn(0f, 0.12f) * slot + lift * 4.dp.toPx()
                        }
                    val liftExpandH = lift * 2.dp.toPx() + velEnergy * 0.5.dp.toPx()
                    val centerX = travel.value * slot + inset + baseW * 0.5f
                    val stretchedW = baseW + stretch
                    val minLeft = inset
                    val maxRight = (size.width - inset).coerceAtLeast(minLeft)
                    val left = (centerX - stretchedW * 0.5f).coerceIn(minLeft, (maxRight - stretchedW).coerceAtLeast(minLeft))
                    val clampedW = stretchedW.coerceAtMost(maxRight - left).coerceAtLeast(0f)
                    val h = (baseH + liftExpandH).coerceAtMost(size.height - inset)
                    val top = (size.height - h) * 0.5f

                    drawMatteSliderLens(
                        left = left,
                        top = top,
                        width = clampedW,
                        height = h,
                        color = thumb,
                    )
                }
            }
        }
        // 触控层与视觉 40dp 轨道解耦，保证每个选项满足 48dp 最小触控高度
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEach { (v, label) ->
                val on = v == selected
                val interaction = remember { MutableInteractionSource() }
                val fg by animateColorAsState(
                    if (on) activeFg else inactiveFg,
                    MintTheme.fastEffects(),
                    label = "seg-pill-fg",
                )
                val tag = optionTestTag?.invoke(v)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .let { if (tag != null) it.testTag(tag) else it }
                        .clip(CircleShape)
                        .selectable(
                            selected = on,
                            enabled = enabled,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { if (allowReselect || !on) onSelect(v) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        modifier = Modifier.mintPressScale(interaction, 0.96f, enabled = enabled).padding(horizontal = 4.dp),
                        style = labelStyle,
                        color = fg,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 一行「标签 + 当前值」，点击后由调用方弹出选择器。
 * 标签弱化、值为主体；带 chevron 表达可点。
 */
@Composable
fun ValueRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val inGroup = LocalInExpressiveGroup.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (inGroup) 16.dp else 0.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 16.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            color = valueColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp).size(20.dp),
        )
    }
}

/** 一组设置：只有小标题，不再套卡片。 */
@Composable
fun FormSection(
    title: String? = null,
    trailing: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = if (title != null) 16.dp else 4.dp, bottom = 4.dp)) {
        if (title != null) SectionLabel(title, trailing = trailing, trailingColor = trailingColor)
        content()
    }
}

internal enum class MintModalKind { SHEET, DIALOG }

@Stable
internal class MintModalEntry(
    val id: Long,
    val kind: MintModalKind,
    val sheetShape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    val maxWidth: Dp = Dp.Unspecified,
) {
    var visible by mutableStateOf(true)
    var disposed by mutableStateOf(false)
    var dismissNotified by mutableStateOf(false)
    var onDismissRequest by mutableStateOf<() -> Unit>({})
    var modifier by mutableStateOf<Modifier>(Modifier)
    var dismissOnClickOutside by mutableStateOf(true)
    var dismissOnBackPress by mutableStateOf(true)
    var needsConfirmOnDismiss by mutableStateOf(false)
    var onDismissConfirmRequest by mutableStateOf<(() -> Unit)?>(null)
    var sheetContent by mutableStateOf<@Composable ColumnScope.() -> Unit>({})
    var dialogContent by mutableStateOf<@Composable () -> Unit>({})
}

/** 当前所属 Tab / Route / 悬浮层子树内的模态弹层容器：保证同窗弹簧动效、预测性返回与焦点隔离。 */
@Stable
internal class MintModalScope {
    val entries = mutableStateListOf<MintModalEntry>()
    private var nextId = 1L

    fun pushSheet(
        shape: Shape,
        maxWidth: Dp,
    ): MintModalEntry =
        MintModalEntry(
            id = nextId++,
            kind = MintModalKind.SHEET,
            sheetShape = shape,
            maxWidth = maxWidth,
        ).also { entries += it }

    fun pushDialog(maxWidth: Dp): MintModalEntry =
        MintModalEntry(
            id = nextId++,
            kind = MintModalKind.DIALOG,
            maxWidth = maxWidth,
        ).also { entries += it }

    fun dismiss(id: Long) {
        entries.firstOrNull { it.id == id }?.let { it.visible = false }
    }

    fun remove(id: Long) {
        entries.removeAll { it.id == id }
    }
}

internal val LocalMintModalScope = compositionLocalOf<MintModalScope?> { null }
internal val LocalMintModalDismiss = compositionLocalOf<(() -> Unit)?> { null }

/** 为所属 Tab / Route / 悬浮层提供同窗模态弹层层，统一弹簧入退场、拖拽与预测性返回。 */
@Composable
internal fun ProvideMintModalScope(
    active: Boolean = true,
    onSheetOpenChange: (Boolean) -> Unit = {},
    onModalOpenChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val scope = remember { MintModalScope() }
    val hasVisibleSheet by remember {
        derivedStateOf { scope.entries.any { it.kind == MintModalKind.SHEET && it.visible } }
    }
    val hasVisibleModal by remember {
        derivedStateOf { scope.entries.any { it.visible } }
    }
    LaunchedEffect(hasVisibleSheet) { onSheetOpenChange(hasVisibleSheet) }
    LaunchedEffect(hasVisibleModal) { onModalOpenChange(hasVisibleModal) }
    DisposableEffect(Unit) {
        onDispose {
            onSheetOpenChange(false)
            onModalOpenChange(false)
        }
    }

    CompositionLocalProvider(LocalMintModalScope provides scope) {
        Box(Modifier.fillMaxSize()) {
            content()
            val topVisibleId = scope.entries.lastOrNull { it.visible }?.id
            scope.entries.forEach { entry ->
                key(entry.id) {
                    val isTopModal = active && entry.visible && entry.id == topVisibleId
                    when (entry.kind) {
                        MintModalKind.SHEET -> {
                            MintSheetOverlay(
                                visible = entry.visible,
                                onDismissRequest = { entry.visible = false },
                                modifier = entry.modifier,
                                scrimAlpha = 0.32f,
                                canDragDismiss = isTopModal,
                                predictiveBackEnabled = isTopModal,
                                needsConfirmOnDismiss = entry.needsConfirmOnDismiss,
                                onDismissConfirmRequest = entry.onDismissConfirmRequest,
                                onExited = {
                                    scope.remove(entry.id)
                                    if (!entry.disposed && !entry.dismissNotified) {
                                        entry.dismissNotified = true
                                        entry.onDismissRequest()
                                    }
                                },
                                sheetModifier =
                                    Modifier
                                        .statusBarsPadding()
                                        .padding(top = 16.dp)
                                        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
                                shape = entry.sheetShape,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                maxWidth = entry.maxWidth,
                                dragHandle = true,
                            ) {
                                CompositionLocalProvider(
                                    LocalMintModalDismiss provides { entry.visible = false },
                                    LocalInBottomSheet provides true,
                                ) {
                                    entry.sheetContent(this)
                                }
                            }
                        }

                        MintModalKind.DIALOG -> {
                            MintDialogOverlay(
                                visible = entry.visible,
                                onDismissRequest = { entry.visible = false },
                                modifier = entry.modifier,
                                dismissOnClickOutside = entry.dismissOnClickOutside,
                                dismissOnBackPress = entry.dismissOnBackPress,
                                predictiveBackEnabled = isTopModal,
                                maxWidth = entry.maxWidth,
                                onExited = {
                                    scope.remove(entry.id)
                                    if (!entry.disposed && !entry.dismissNotified) {
                                        entry.dismissNotified = true
                                        entry.onDismissRequest()
                                    }
                                },
                            ) {
                                CompositionLocalProvider(LocalMintModalDismiss provides { entry.visible = false }) {
                                    entry.dialogContent()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 指示当前内容位于 [MintBottomSheet] 底部抽屉内部，用于卡片与分组容器自动步进色调层级。 */
val LocalInBottomSheet = compositionLocalOf { false }

/**
 * 应用统一底部模态抽屉：基于窗口内 [MintSheetOverlay]（28dp 顶角、弹簧入退场、1:1 下拉关闭与预测性返回）。
 * 在当前所属 Tab / Route / 悬浮层的 [ProvideMintModalScope] 中按栈顺序弹出，避免跨窗体 Binder 卡顿与返回失灵。
 */
@Composable
fun MintBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = Dp.Unspecified,
    needsConfirmOnDismiss: Boolean = false,
    onDismissConfirmRequest: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val modalScope = LocalMintModalScope.current
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    if (modalScope == null) {
        val currentOnDismiss by rememberUpdatedState(onDismissRequest)
        var shown by remember { mutableStateOf(false) }
        var dismissNotified by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        MintSheetOverlay(
            visible = shown,
            onDismissRequest = { shown = false },
            modifier = modifier,
            scrimAlpha = 0.32f,
            canDragDismiss = true,
            needsConfirmOnDismiss = needsConfirmOnDismiss,
            onDismissConfirmRequest = onDismissConfirmRequest,
            onExited = {
                if (!dismissNotified) {
                    dismissNotified = true
                    currentOnDismiss()
                }
            },
            dragHandle = true,
            shape = shape,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            maxWidth = maxWidth,
            sheetModifier =
                Modifier
                    .statusBarsPadding()
                    .padding(top = 16.dp)
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        ) {
            CompositionLocalProvider(
                LocalMintModalDismiss provides { shown = false },
                LocalInBottomSheet provides true,
            ) {
                content()
            }
        }
        return
    }

    val entry =
        remember(modalScope) {
            modalScope.pushSheet(shape = shape, maxWidth = maxWidth)
        }
    SideEffect {
        entry.onDismissRequest = onDismissRequest
        entry.modifier = modifier
        entry.needsConfirmOnDismiss = needsConfirmOnDismiss
        entry.onDismissConfirmRequest = onDismissConfirmRequest
        entry.sheetContent = content
    }
    DisposableEffect(modalScope, entry.id) {
        onDispose {
            entry.disposed = true
            modalScope.dismiss(entry.id)
        }
    }
}

/** 统一的未保存修改放弃确认弹窗（复用标准编辑页文案与危险操作样式）。 */
@Composable
fun DiscardChangesDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDialog(
        title = stringResource(R.string.detail_editor_discard_title),
        text = stringResource(R.string.detail_editor_discard_desc),
        confirm = stringResource(R.string.detail_editor_discard),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        danger = true,
    )
}

/**
 * 统一的单字段输入弹窗：内置自动聚焦、[ImeAction.Done] 提交、防重复点击保护、
 * 数字键盘、内联错误反馈与可选中性动作（如恢复默认）。
 */
@Composable
fun SingleFieldInputDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.ok),
    dismissLabel: String = stringResource(R.string.cancel),
    fieldLabel: String = "",
    placeholder: String? = null,
    number: Boolean = false,
    isError: Boolean = false,
    supporting: String? = null,
    canSubmit: Boolean = !isError,
    dismissOnConfirm: Boolean = true,
    leadingContent: (@Composable ColumnScope.() -> Unit)? = null,
    neutralLabel: String? = null,
    onNeutral: (() -> Unit)? = null,
    inputTag: String? = null,
    confirmTag: String? = null,
    dismissTag: String? = null,
    neutralTag: String? = null,
) {
    var handled by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    fun submit() {
        if (handled || !canSubmit) return
        handled = true
        onConfirm()
        if (dismissOnConfirm) onDismiss()
    }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                leadingContent?.invoke(this)
                TonalField(
                    label = fieldLabel,
                    value = value,
                    onChange = onValueChange,
                    placeholder = placeholder,
                    singleLine = true,
                    number = number,
                    isError = isError,
                    supporting = supporting,
                    imeAction = ImeAction.Done,
                    onImeAction = ::submit,
                    focusRequester = focusRequester,
                    modifier = if (inputTag != null) Modifier.testTag(inputTag) else Modifier,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit && !handled,
                onClick = ::submit,
                modifier = if (confirmTag != null) Modifier.testTag(confirmTag) else Modifier,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = if (dismissTag != null) Modifier.testTag(dismissTag) else Modifier,
            ) {
                Text(dismissLabel)
            }
            if (neutralLabel != null && onNeutral != null) {
                TextButton(
                    enabled = !handled,
                    onClick = {
                        if (handled) return@TextButton
                        handled = true
                        onNeutral()
                        onDismiss()
                    },
                    modifier = if (neutralTag != null) Modifier.testTag(neutralTag) else Modifier,
                ) {
                    Text(neutralLabel)
                }
            }
        },
        shape = RoundedCornerShape(28.dp),
    )
}

/**
 * 居中模态弹窗容器：同窗渲染，提供弹簧缩放+淡入退场、点击遮罩关闭及 1:1 预测性返回手势。
 */
@Composable
fun MintDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    maxWidth: Dp = 420.dp,
    content: @Composable () -> Unit,
) {
    val modalScope = LocalMintModalScope.current
    if (modalScope == null) {
        val currentOnDismiss by rememberUpdatedState(onDismissRequest)
        var shown by remember { mutableStateOf(false) }
        var dismissNotified by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        MintDialogOverlay(
            visible = shown,
            onDismissRequest = { shown = false },
            modifier = modifier,
            dismissOnClickOutside = dismissOnClickOutside,
            dismissOnBackPress = dismissOnBackPress,
            onExited = {
                if (!dismissNotified) {
                    dismissNotified = true
                    currentOnDismiss()
                }
            },
            maxWidth = maxWidth,
        ) {
            CompositionLocalProvider(LocalMintModalDismiss provides { shown = false }) {
                content()
            }
        }
        return
    }

    val entry = remember(modalScope, maxWidth) { modalScope.pushDialog(maxWidth = maxWidth) }
    SideEffect {
        entry.onDismissRequest = onDismissRequest
        entry.modifier = modifier
        entry.dismissOnClickOutside = dismissOnClickOutside
        entry.dismissOnBackPress = dismissOnBackPress
        entry.dialogContent = content
    }
    DisposableEffect(modalScope, entry.id) {
        onDispose {
            entry.disposed = true
            modalScope.dismiss(entry.id)
        }
    }
}

/** 统一居中提醒 / 确认弹窗：28dp 圆角、surfaceContainerHigh 色阶与 [MintDialog] 一致动效和返回手势。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MintAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = Color.Unspecified,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
) {
    MintDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        dismissOnClickOutside = dismissOnClickOutside,
        dismissOnBackPress = dismissOnBackPress,
        maxWidth = 420.dp,
    ) {
        val scheme = MaterialTheme.colorScheme
        val resolvedContainerColor = if (containerColor == Color.Unspecified) scheme.surfaceContainerHigh else containerColor
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = resolvedContainerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                if (icon != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides scheme.secondary) {
                            icon()
                        }
                    }
                }
                if (title != null) {
                    Box(Modifier.fillMaxWidth().padding(bottom = if (text != null) 16.dp else 24.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall.copy(color = scheme.onSurface)) {
                            title()
                        }
                    }
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant)) {
                            text()
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

@Composable
private fun OverlayTransitionEffect(
    visible: Boolean,
    reduce: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    predictiveProgress: Animatable<Float, AnimationVector1D>,
    onEnterReset: suspend () -> Unit = {},
    onBeforeExit: suspend () -> Float = { 0f },
    onExitReset: suspend () -> Unit = {},
    onExited: () -> Unit,
) {
    val currentOnEnterReset by rememberUpdatedState(onEnterReset)
    val currentOnBeforeExit by rememberUpdatedState(onBeforeExit)
    val currentOnExitReset by rememberUpdatedState(onExitReset)
    val currentOnExited by rememberUpdatedState(onExited)

    LaunchedEffect(visible, reduce) {
        if (visible) {
            currentOnEnterReset()
            predictiveProgress.snapTo(0f)
            if (reduce) {
                progress.snapTo(1f)
            } else {
                progress.animateTo(
                    1f,
                    MintTheme.overlayEnterSpec(reduce, visibilityThreshold = 0.001f),
                )
            }
        } else {
            val exitVelocity = currentOnBeforeExit()
            if (!reduce && progress.value > 0.001f) {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = MintTheme.tuckExitSpec(reduce, visibilityThreshold = 0.002f),
                    initialVelocity = exitVelocity,
                )
            } else {
                progress.snapTo(0f)
            }
            currentOnExitReset()
            predictiveProgress.snapTo(0f)
            currentOnExited()
        }
    }
}

@Composable
private fun OverlayPredictiveBackHandler(
    enabled: Boolean,
    reduce: Boolean,
    scope: CoroutineScope,
    predictiveProgress: Animatable<Float, AnimationVector1D>,
    onSwipeEdgeChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentReduce by rememberUpdatedState(reduce)
    val currentOnSwipeEdgeChange by rememberUpdatedState(onSwipeEdgeChange)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    PredictiveBackHandler(enabled = enabled) { flow ->
        try {
            flow.collect { event ->
                if (currentReduce) {
                    if (predictiveProgress.value != 0f) predictiveProgress.snapTo(0f)
                } else {
                    currentOnSwipeEdgeChange(event.swipeEdge)
                    predictiveProgress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            }
            currentOnDismiss()
        } catch (e: CancellationException) {
            scope.launch {
                if (predictiveProgress.value > 0f && !currentReduce) {
                    predictiveProgress.animateTo(
                        0f,
                        MintTheme.pressSpec(currentReduce, visibilityThreshold = 0.001f),
                    )
                } else {
                    predictiveProgress.snapTo(0f)
                }
            }
            throw e
        }
    }
}

/** 同窗居中弹窗物理动效容器：弹簧缩放淡入退场 + 遮罩同步 + 预测性返回手势。 */
@Composable
fun MintDialogOverlay(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.36f,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    predictiveBackEnabled: Boolean = visible,
    onExited: () -> Unit = {},
    maxWidth: Dp = 420.dp,
    content: @Composable () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val scrimColor = MaterialTheme.colorScheme.scrim

    var isPresented by remember { mutableStateOf(visible) }
    if (visible && !isPresented) isPresented = true
    if (!visible && !isPresented) return

    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    val predictiveProgress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    val currentVisible by rememberUpdatedState(visible)
    val currentReduce by rememberUpdatedState(reduce)
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val currentCanClickOutside by rememberUpdatedState(dismissOnClickOutside)

    OverlayTransitionEffect(
        visible = visible,
        reduce = reduce,
        progress = progress,
        predictiveProgress = predictiveProgress,
        onExited = {
            isPresented = false
            onExited()
        },
    )

    if (dismissOnBackPress) {
        OverlayPredictiveBackHandler(
            enabled = predictiveBackEnabled,
            reduce = reduce,
            scope = scope,
            predictiveProgress = predictiveProgress,
            onSwipeEdgeChange = { swipeEdge = it },
            onDismiss = { currentOnDismiss() },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = if (currentReduce && currentVisible) 1f else progress.value.coerceIn(0f, 1f)
                    val pred = predictiveProgress.value.coerceIn(0f, 1f)
                    alpha = p * (1f - pred * 0.65f)
                }.background(scrimColor.copy(alpha = scrimAlpha))
                .pointerInput(Unit) {
                    detectTapGestures {
                        if (currentVisible && currentCanClickOutside) currentOnDismiss()
                    }
                },
        )
        Box(
            modifier =
                Modifier
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .widthIn(min = 280.dp, max = maxWidth)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = if (currentReduce && currentVisible) 1f else progress.value.coerceIn(0f, 1f)
                        val pred = predictiveProgress.value.coerceIn(0f, 1f)
                        val dir = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                        val sc = (0.90f + 0.10f * p) * (1f - 0.10f * pred)
                        scaleX = sc
                        scaleY = sc
                        translationX = dir * 14.dp.toPx() * pred
                        translationY = 12.dp.toPx() * (1f - p) + 12.dp.toPx() * pred
                        alpha = (p * 1.4f).coerceIn(0f, 1f) * (1f - 0.2f * pred)
                    }.pointerInput(Unit) { detectTapGestures {} },
        ) {
            val opaqueScheme = LocalOpaqueColorScheme.current
            if (opaqueScheme != null) {
                CompositionLocalProvider(LocalGlobalWallpaperActive provides false) {
                    MaterialTheme(colorScheme = opaqueScheme, content = content)
                }
            } else {
                content()
            }
        }
    }
}

/**
 * 窗口内 / 桌面悬浮层通用底部抽屉物理容器（参考 Apple Sheet 与 Google M3 预测性返回规范）：
 * - 入场/退场使用无回弹阻尼弹簧，遮罩透明度与抽屉位移/手势进度连续同步，无闪烁与 0ms 截断；
 * - 支持 1:1 下拉关闭手势与上拉橡皮筋阻力，释放或快速甩动时从当前位置丝滑退场；
 * - 内置 [PredictiveBackHandler]：边缘返回手势跟手微缩下沉并淡出遮罩，取消平滑回弹，提交连续退场。
 */
@Composable
fun MintSheetOverlay(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.28f,
    canDragDismiss: Boolean = true,
    handlePredictiveBack: Boolean = true,
    predictiveBackEnabled: Boolean = visible,
    needsConfirmOnDismiss: Boolean = false,
    onDismissConfirmRequest: (() -> Unit)? = null,
    onExited: () -> Unit = {},
    sheetModifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    maxWidth: Dp = Dp.Unspecified,
    dragHandle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val scrimColor = MaterialTheme.colorScheme.scrim

    var isPresented by remember { mutableStateOf(visible) }
    if (visible && !isPresented) isPresented = true
    if (!visible && !isPresented) return

    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val predictiveProgress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var pendingExitVelocityPx by remember { mutableFloatStateOf(0f) }
    var dragCursorActive by remember { mutableStateOf(false) }
    var dragCursor by remember { mutableFloatStateOf(0f) }
    var dragSnapJob by remember { mutableStateOf<Job?>(null) }

    fun currentDragOffset(): Float = if (dragCursorActive) dragCursor else dragOffsetY.value

    fun clearDragCursor() {
        dragSnapJob?.cancel()
        dragSnapJob = null
        dragCursorActive = false
        dragCursor = 0f
    }

    fun updateDragOffset(next: Float) {
        dragCursor = next
        dragCursorActive = true
        dragSnapJob?.cancel()
        dragSnapJob = scope.launch { dragOffsetY.snapTo(next) }
    }

    val currentVisible by rememberUpdatedState(visible)
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val currentOnConfirm by rememberUpdatedState(onDismissConfirmRequest ?: onDismissRequest)
    val currentNeedsConfirm by rememberUpdatedState(needsConfirmOnDismiss)
    val currentCanDrag by rememberUpdatedState(canDragDismiss)
    val currentReduce by rememberUpdatedState(reduce)

    val dismissThresholdPx = with(density) { 96.dp.toPx() }
    val flingVelocityPx = with(density) { 800.dp.toPx() }
    val maxRubberUpPx = with(density) { 26.dp.toPx() }
    val fallbackSlidePx = with(density) { 320.dp.toPx() }

    OverlayTransitionEffect(
        visible = visible,
        reduce = reduce,
        progress = progress,
        predictiveProgress = predictiveProgress,
        onEnterReset = {
            pendingExitVelocityPx = 0f
            clearDragCursor()
            dragOffsetY.snapTo(0f)
        },
        onBeforeExit = {
            val slidePx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackSlidePx
            val cur = currentDragOffset()
            clearDragCursor()
            val velPx = pendingExitVelocityPx
            pendingExitVelocityPx = 0f
            if (cur > 0f && slidePx > 0f) {
                val nextProgress = (progress.value - cur / slidePx).coerceIn(0f, 1f)
                progress.snapTo(nextProgress)
                dragOffsetY.snapTo(0f)
            } else {
                dragOffsetY.snapTo(0f)
            }
            if (velPx > 0f && slidePx > 0f) -(velPx / slidePx) else 0f
        },
        onExitReset = {
            pendingExitVelocityPx = 0f
            clearDragCursor()
            dragOffsetY.snapTo(0f)
        },
        onExited = {
            isPresented = false
            onExited()
        },
    )

    if (handlePredictiveBack) {
        if (needsConfirmOnDismiss) {
            BackHandler(enabled = predictiveBackEnabled) {
                currentOnConfirm()
            }
        } else {
            OverlayPredictiveBackHandler(
                enabled = predictiveBackEnabled,
                reduce = reduce,
                scope = scope,
                predictiveProgress = predictiveProgress,
                onSwipeEdgeChange = { swipeEdge = it },
                onDismiss = { currentOnDismiss() },
            )
        }
    }

    fun applyDragDelta(dy: Float): Float {
        if (!currentCanDrag || !currentVisible) return 0f
        val cur = currentDragOffset()
        if (currentReduce) {
            val next = (cur + dy).coerceAtLeast(0f)
            val consumed = next - cur
            if (consumed == 0f) return 0f
            updateDragOffset(next)
            return consumed
        }
        val next =
            when {
                cur + dy >= 0f -> cur + dy
                dy > 0f -> cur + dy
                cur > 0f -> ((cur + dy) * 0.18f).coerceAtLeast(-maxRubberUpPx)
                else -> (cur + dy * 0.18f).coerceAtLeast(-maxRubberUpPx)
            }
        updateDragOffset(next)
        return dy
    }

    suspend fun finishDrag(velocityY: Float) {
        if (!currentVisible) return
        val cur = currentDragOffset()
        clearDragCursor()
        if (cur == 0f) return
        val shouldDismiss = currentCanDrag && (cur > dismissThresholdPx || (cur > 0f && velocityY > flingVelocityPx))
        if (shouldDismiss) {
            if (currentNeedsConfirm) {
                scope.launch {
                    if (currentReduce) {
                        dragOffsetY.snapTo(0f)
                    } else {
                        dragOffsetY.animateTo(0f, MintTheme.gestureSettleSpec(currentReduce))
                    }
                }
                currentOnConfirm()
            } else {
                val slidePx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackSlidePx
                val nextProgress = (progress.value - cur / slidePx).coerceIn(0f, 1f)
                pendingExitVelocityPx = velocityY.coerceAtLeast(0f)
                progress.snapTo(nextProgress)
                dragOffsetY.snapTo(0f)
                currentOnDismiss()
            }
        } else {
            scope.launch {
                if (currentReduce) {
                    dragOffsetY.snapTo(0f)
                } else {
                    dragOffsetY.animateTo(0f, MintTheme.gestureSettleSpec(currentReduce))
                }
            }
        }
    }

    val nestedScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (!currentCanDrag || !currentVisible || source != NestedScrollSource.UserInput) return Offset.Zero
                    val cur = currentDragOffset()
                    if (cur > 0f && available.y < 0f) {
                        val next = (cur + available.y).coerceAtLeast(0f)
                        val consumed = next - cur
                        updateDragOffset(next)
                        return Offset(0f, consumed)
                    }
                    if (!currentReduce && cur < 0f && available.y > 0f) {
                        val next = (cur + available.y).coerceAtMost(0f)
                        val consumed = next - cur
                        updateDragOffset(next)
                        return Offset(0f, consumed)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (!currentCanDrag || !currentVisible || source != NestedScrollSource.UserInput || available.y == 0f) {
                        return Offset.Zero
                    }
                    return Offset(0f, applyDragDelta(available.y))
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (currentDragOffset() != 0f) {
                        finishDrag(available.y)
                        return available
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity {
                    if (currentDragOffset() != 0f) {
                        finishDrag(available.y)
                    }
                    return Velocity.Zero
                }
            }
        }

    fun requestTapDismiss() {
        if (!currentVisible) return
        if (currentNeedsConfirm) currentOnConfirm() else currentOnDismiss()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val p = if (currentReduce && currentVisible) 1f else progress.value.coerceIn(0f, 1f)
                    val pred = predictiveProgress.value.coerceIn(0f, 1f)
                    val slidePx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackSlidePx
                    val dragFrac = (dragOffsetY.value / slidePx).coerceIn(0f, 1f)
                    alpha = p * (1f - dragFrac * 0.85f) * (1f - pred * 0.65f)
                }.background(scrimColor.copy(alpha = scrimAlpha))
                .pointerInput(Unit) { detectTapGestures { requestTapDismiss() } },
        )

        val surfaceModifier =
            sheetModifier
                .let { if (maxWidth != Dp.Unspecified) it.widthIn(max = maxWidth) else it }
                .fillMaxWidth()
                .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                .nestedScroll(nestedScrollConnection)
                .graphicsLayer {
                    val p = if (currentReduce && currentVisible) 1f else progress.value.coerceIn(0f, 1f)
                    val pred = predictiveProgress.value.coerceIn(0f, 1f)
                    val slidePx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackSlidePx
                    val dir = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                    val predTx = dir * 16.dp.toPx() * pred
                    val predTy = 24.dp.toPx() * pred
                    val sc =
                        if (pred > 0.001f) {
                            (1f - 0.08f * pred) - (1f - p) * 0.05f
                        } else {
                            1f - (1f - p) * 0.02f
                        }
                    scaleX = sc
                    scaleY = sc
                    translationX = predTx
                    translationY = (1f - p) * slidePx + dragOffsetY.value + predTy
                    alpha =
                        if (pred > 0.01f && !currentVisible) {
                            p
                        } else {
                            (p * 3.5f).coerceIn(0f, 1f)
                        }
                }.pointerInput(Unit) { detectTapGestures {} }

        val sheetGlass = LocalLiquidGlassEnabled.current && LocalLiquidGlassBackdrop.current != null
        val globalWallpaper = LocalGlobalWallpaperActive.current
        val scheme = MaterialTheme.colorScheme
        val opaqueScheme = LocalOpaqueColorScheme.current
        val sheetTintColor =
            if (globalWallpaper && opaqueScheme != null && containerColor.alpha < 0.99f) {
                opaqueScheme.surfaceContainerLow
            } else {
                containerColor
            }
        val resolvedSheetColor =
            when {
                sheetGlass -> {
                    Color.Transparent
                }

                globalWallpaper && opaqueScheme != null && containerColor.alpha < 0.99f -> {
                    opaqueScheme.surfaceContainerLow
                }

                globalWallpaper && containerColor.alpha < 0.99f -> {
                    lerp(scheme.background, scheme.surfaceContainerHigh.copy(alpha = 1f), 0.35f)
                }

                else -> {
                    containerColor
                }
            }
        val renderSheetSurface: @Composable () -> Unit = {
            Surface(
                modifier =
                    surfaceModifier.then(
                        if (sheetGlass) {
                            Modifier.liquidGlass(shape = shape, style = LiquidGlassStyle.Sheet, tintOverride = sheetTintColor)
                        } else {
                            Modifier
                        },
                    ),
                shape = shape,
                color = resolvedSheetColor,
                tonalElevation = if (sheetGlass) 0.dp else tonalElevation,
                shadowElevation = shadowElevation,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    if (dragHandle) {
                        val dragState = rememberDraggableState { applyDragDelta(it) }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .draggable(
                                        state = dragState,
                                        orientation = Orientation.Vertical,
                                        enabled = canDragDismiss && visible,
                                        onDragStopped = { finishDrag(it) },
                                    ).padding(top = 12.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(width = 36.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.36f)),
                            )
                        }
                    }
                    content()
                }
            }
        }
        if (opaqueScheme != null) {
            CompositionLocalProvider(LocalGlobalWallpaperActive provides false) {
                MaterialTheme(colorScheme = opaqueScheme, content = renderSheetSurface)
            }
        } else {
            renderSheetSurface()
        }
    }
}
