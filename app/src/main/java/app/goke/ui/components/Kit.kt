package app.goke.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.goke.R
import app.goke.ui.LocalRouteBackHolder
import app.goke.ui.Tab
import app.goke.ui.icons.CalendarMonth
import app.goke.ui.icons.CalendarViewWeek
import app.goke.ui.icons.Inbox
import app.goke.ui.icons.WbSunny
import app.goke.ui.theme.LocalGlobalWallpaperActive
import app.goke.ui.theme.LocalGlobalWallpaperCardOpacity
import app.goke.ui.theme.LocalLiquidGlassEnabled
import app.goke.ui.theme.LocalOpaqueColorScheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 统一的不确定环形进度指示器：正常动效下复用 Material 3 [CircularProgressIndicator]，
 * 开启 [LocalReduceMotion] 时退化为固定 270° 静态圆弧，保留尺寸、线宽、色彩与无障碍进度语义。
 */
@Composable
fun MintProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.circularColor,
    strokeWidth: Dp = ProgressIndicatorDefaults.CircularStrokeWidth,
    trackColor: Color = ProgressIndicatorDefaults.circularIndeterminateTrackColor,
    strokeCap: StrokeCap = ProgressIndicatorDefaults.CircularIndeterminateStrokeCap,
) {
    if (LocalReduceMotion.current) {
        val resolvedTrackColor = if (trackColor == Color.Transparent) color.copy(alpha = 0.2f) else trackColor
        Canvas(modifier = modifier.progressSemantics().size(40.dp)) {
            val strokePx = strokeWidth.toPx()
            val arcDimen = size.minDimension - strokePx
            if (arcDimen <= 0f) return@Canvas
            val topLeft = Offset((size.width - arcDimen) / 2f, (size.height - arcDimen) / 2f)
            val arcSize = Size(arcDimen, arcDimen)
            val stroke = Stroke(width = strokePx, cap = strokeCap)
            drawArc(
                color = resolvedTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke,
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke,
            )
        }
    } else {
        // ui-lint-ok: MintProgressIndicator 已按 LocalReduceMotion 降级为静态圆弧
        CircularProgressIndicator(
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth,
            trackColor = trackColor,
            strokeCap = strokeCap,
        )
    }
}

/**
 * 统一的不确定线性进度指示器：正常动效下复用 Material 3 [LinearProgressIndicator]，
 * 开启 [LocalReduceMotion] 时退化为静态水平轨道与居中进度段，保留尺寸、色彩、端点样式与无障碍进度语义。
 */
@Composable
fun MintLinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color = ProgressIndicatorDefaults.linearTrackColor,
    strokeCap: StrokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
) {
    if (LocalReduceMotion.current) {
        val resolvedTrackColor = if (trackColor == Color.Transparent) color.copy(alpha = 0.2f) else trackColor
        Canvas(modifier = modifier.progressSemantics().size(width = 240.dp, height = 4.dp)) {
            val strokeWidth = size.height
            if (strokeWidth <= 0f || size.width <= 0f) return@Canvas
            val yOffset = strokeWidth / 2f
            val capOffset = if (strokeCap == StrokeCap.Butt || size.height > size.width) 0f else strokeWidth / 2f
            val trackStart = capOffset
            val trackEnd = (size.width - capOffset).coerceAtLeast(trackStart)
            drawLine(
                color = resolvedTrackColor,
                start = Offset(trackStart, yOffset),
                end = Offset(trackEnd, yOffset),
                strokeWidth = strokeWidth,
                cap = strokeCap,
            )
            val barStart = (size.width * 0.25f).coerceIn(trackStart, trackEnd)
            val barEnd = (size.width * 0.75f).coerceIn(barStart, trackEnd)
            drawLine(
                color = color,
                start = Offset(barStart, yOffset),
                end = Offset(barEnd, yOffset),
                strokeWidth = strokeWidth,
                cap = strokeCap,
            )
        }
    } else {
        // ui-lint-ok: MintLinearProgressIndicator 已按 LocalReduceMotion 降级为静态进度条
        LinearProgressIndicator(
            modifier = modifier,
            color = color,
            trackColor = trackColor,
            strokeCap = strokeCap,
        )
    }
}

/**
 * 统一的下拉刷新指示器：正常动效下委托 [PullToRefreshDefaults.Indicator]，
 * 开启 [LocalReduceMotion] 时以静态圆形容器展示 [MintProgressIndicator] 或静态刷新图标。
 */
@Composable
fun MintPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    containerColor: Color = PullToRefreshDefaults.indicatorContainerColor,
    color: Color = PullToRefreshDefaults.indicatorColor,
) {
    if (LocalReduceMotion.current) {
        if (!isRefreshing && state.distanceFraction <= 0f) return
        Surface(
            modifier = modifier.padding(top = 16.dp).size(40.dp),
            shape = CircleShape,
            color = containerColor,
            tonalElevation = 3.dp,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (isRefreshing) {
                    MintProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = color,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    } else {
        PullToRefreshDefaults.Indicator(
            state = state,
            isRefreshing = isRefreshing,
            modifier = modifier,
            containerColor = containerColor,
            color = color,
        )
    }
}

/** 统一顶栏刷新按钮：空闲时展示 `Icons.Rounded.Refresh`，刷新中禁用并经 [MintContentSwap] 切换为 `18.dp` 环形进度条。 */
@Composable
fun MintRefreshAction(
    onClick: () -> Unit,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = stringResource(R.string.refresh),
    tint: Color = LocalContentColor.current,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled && !isRefreshing,
        modifier = modifier.size(48.dp).semantics { this.contentDescription = contentDescription },
    ) {
        MintContentSwap(
            targetState = isRefreshing,
            contentAlignment = Alignment.Center,
            label = "mint-refresh-action",
        ) { refreshing ->
            if (refreshing) {
                MintProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = tint,
                )
            }
        }
    }
}

/** 通用页面骨架：状态栏避让 + 顶栏（返回 / 标题 / 右侧操作）+ 可选下拉刷新与顶栏刷新动作。 */
@Composable
fun MintScreen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.background,
    topBarColor: Color = Color.Transparent,
    maxContentWidth: Dp = 680.dp,
    navigationIcon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack,
    navigationContentDescription: String = stringResource(R.string.back),
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    refreshEnabled: Boolean = true,
    refreshContentDescription: String = stringResource(R.string.refresh),
    content: @Composable () -> Unit,
) {
    val existingScope = LocalMintModalScope.current
    val resolvedContainerColor =
        if (LocalGlobalWallpaperActive.current && containerColor == MaterialTheme.colorScheme.background) {
            Color.Transparent
        } else {
            containerColor
        }
    val triggerRefresh: () -> Unit = {
        if (refreshEnabled && !isRefreshing) {
            onRefresh?.invoke()
        }
    }
    val body: @Composable () -> Unit = {
        Column(
            modifier
                .fillMaxSize()
                .background(resolvedContainerColor)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(topBarColor)
                    .statusBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .widthIn(max = maxContentWidth)
                        .fillMaxWidth()
                        .height(64.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(navigationIcon, navigationContentDescription) }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    actions()
                    if (onRefresh != null) {
                        MintRefreshAction(
                            onClick = triggerRefresh,
                            isRefreshing = isRefreshing,
                            enabled = refreshEnabled,
                            contentDescription = refreshContentDescription,
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val pullState = if (onRefresh != null) rememberPullToRefreshState() else null
                val pullModifier =
                    if (pullState != null) {
                        Modifier.pullToRefresh(
                            isRefreshing = isRefreshing,
                            state = pullState,
                            enabled = refreshEnabled,
                            onRefresh = triggerRefresh,
                        )
                    } else {
                        Modifier
                    }
                Box(
                    Modifier
                        .fillMaxHeight()
                        .widthIn(max = maxContentWidth)
                        .fillMaxWidth()
                        .then(pullModifier),
                ) {
                    content()
                    if (pullState != null) {
                        MintPullToRefreshIndicator(
                            state = pullState,
                            isRefreshing = isRefreshing,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
            }
        }
    }
    if (existingScope == null) {
        ProvideMintModalScope { body() }
    } else {
        body()
    }
}

/**
 * 统一编辑页骨架：封装 [MintScreen]、顶栏 [TextButton] 确认键、未保存修改的返回拦截
 * （含 [LocalRouteBackHolder] 预测性返回集成）以及放弃/删除二次确认 [ConfirmDialog]。
 */
@Composable
fun MintEditorScreen(
    title: String,
    dirty: Boolean,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    confirmLabel: String = stringResource(R.string.confirm),
    committed: Boolean = false,
    guardBack: Boolean = true,
    interceptCleanBack: Boolean = false,
    extraActions: @Composable RowScope.() -> Unit = {},
    menuItems: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? = null,
    deleteTitle: String? = null,
    deleteText: String = stringResource(R.string.delete_to_trash_hint),
    deleteConfirmLabel: String = stringResource(R.string.delete),
    onDelete: (() -> Unit)? = null,
    onDiscard: () -> Unit = onBack,
    externalDiscardPrompt: Boolean = false,
    onDismissExternalDiscardPrompt: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pageMenu by remember { mutableStateOf(false) }

    fun requestBack() {
        when {
            committed -> onBack()
            dirty -> confirmDiscard = true
            else -> onBack()
        }
    }

    BackHandler(enabled = guardBack && !committed && (dirty || interceptCleanBack)) {
        requestBack()
    }

    if (!interceptCleanBack) {
        val backHolder = LocalRouteBackHolder.current
        SideEffect {
            backHolder?.onCommitBack = if (guardBack && !committed && !dirty) ::requestBack else null
        }
        DisposableEffect(backHolder) {
            onDispose { backHolder?.onCommitBack = null }
        }
    }

    MintScreen(
        title = title,
        onBack = { requestBack() },
        modifier = modifier,
        actions = {
            extraActions()
            TextButton(
                enabled = confirmEnabled,
                onClick = onConfirm,
            ) {
                Text(confirmLabel)
            }
            if (onDelete != null || menuItems != null) {
                Box {
                    IconButton(onClick = { pageMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options))
                    }
                    MintOverflowMenu(
                        expanded = pageMenu,
                        onDismissRequest = { pageMenu = false },
                    ) {
                        menuItems?.invoke(this) { pageMenu = false }
                        if (onDelete != null) {
                            DropdownMenuItem(
                                text = { Text(deleteConfirmLabel) },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = {
                                    pageMenu = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                }
            }
        },
        content = content,
    )

    if (confirmDiscard || externalDiscardPrompt) {
        ConfirmDialog(
            title = stringResource(R.string.detail_editor_discard_title),
            text = stringResource(R.string.detail_editor_discard_desc),
            confirm = stringResource(R.string.detail_editor_discard),
            onConfirm = {
                confirmDiscard = false
                onDismissExternalDiscardPrompt()
                onDiscard()
            },
            onDismiss = {
                confirmDiscard = false
                onDismissExternalDiscardPrompt()
            },
            danger = true,
        )
    }

    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            title = deleteTitle ?: deleteConfirmLabel,
            text = deleteText,
            confirm = deleteConfirmLabel,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
            danger = true,
        )
    }
}

@Composable
fun MintCard(
    modifier: Modifier = Modifier,
    color: Color = MintTheme.card,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.large,
    onClick: (() -> Unit)? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    glass: Boolean = false,
    glassStyle: LiquidGlassStyle = LiquidGlassStyle.Clear,
    content: @Composable ColumnScope.() -> Unit,
) {
    val useGlass = glass && LocalLiquidGlassEnabled.current
    val resolvedColor =
        when {
            useGlass -> Color.Transparent
            color == MintTheme.card -> mintFrostedSurface(color)
            else -> color
        }
    val resolvedBorder = if (useGlass) null else border
    val glassModifier = if (useGlass) Modifier.liquidGlass(shape = shape, style = glassStyle) else Modifier
    val inner: @Composable () -> Unit = { Column(Modifier.fillMaxWidth().padding(contentPadding), content = content) }
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            modifier = modifier.mintPressScale(interaction, 0.98f).then(glassModifier),
            shape = shape,
            color = resolvedColor,
            border = resolvedBorder,
            interactionSource = interaction,
            content = inner,
        )
    } else {
        Surface(
            modifier = modifier.then(glassModifier),
            shape = shape,
            color = resolvedColor,
            border = resolvedBorder,
            content = inner,
        )
    }
}

/** 全局磨砂背景启用时，将默认的实色卡片底色替换为轻盈通透的雾感半透明底色（已由 Theme.kt 注入透明通道或位于底部抽屉内的 token 直接透传避免双重衰减或与抽屉底色融合）。 */
@Composable
fun mintFrostedSurface(base: Color = MintTheme.card): Color {
    if (!LocalGlobalWallpaperActive.current || LocalInBottomSheet.current || base.alpha < 0.99f) return base
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val neutral =
        if (dark) lerp(scheme.surfaceContainerHigh.copy(alpha = 1f), scheme.onSurface, 0.14f) else scheme.surfaceContainerLowest.copy(alpha = 1f)
    return neutral.copy(alpha = LocalGlobalWallpaperCardOpacity.current)
}

/** 指示当前行是否位于 [ExpressiveGroup] 分段卡片内部，便于自动补齐水平内边距。 */
val LocalInExpressiveGroup = compositionLocalOf { false }

/** 指示当前内容位于主色容器（primaryContainer）之上，避免内部 InlineTabItem 等组件与容器底色撞色。 */
val LocalOnPrimaryContainer = compositionLocalOf { false }

/** MD3 Expressive 分段列表圆角：单项 24dp，首项上 24/下 4，中项 4，末项上 4/下 24。 */
fun expressiveItemShape(
    index: Int,
    count: Int,
): RoundedCornerShape =
    when {
        count <= 1 -> RoundedCornerShape(24.dp)
        index <= 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
        index >= count - 1 -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
        else -> RoundedCornerShape(4.dp)
    }

/** [ExpressiveGroup] DSL 作用域。 */
class ExpressiveGroupScope internal constructor() {
    internal val items = mutableListOf<@Composable () -> Unit>()

    fun item(content: @Composable () -> Unit) {
        items.add(content)
    }
}

/** MD3 Expressive 分段卡片组：2dp 间距、默认跟随 [MintTheme.card] 色阶、无分割线、无阴影。 */
@Composable
fun ExpressiveGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    spacing: Dp = 2.dp,
    containerColor: Color = MintTheme.card,
    content: ExpressiveGroupScope.() -> Unit,
) {
    val defaultContainerColor = MintTheme.card
    val resolvedContainerColor =
        if (containerColor == defaultContainerColor) {
            mintFrostedSurface(containerColor)
        } else {
            containerColor
        }
    val scope = ExpressiveGroupScope().apply(content)
    val count = scope.items.size
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            SectionLabel(
                text = title,
                trailing = trailing,
                trailingColor = trailingColor,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            CompositionLocalProvider(LocalInExpressiveGroup provides true) {
                scope.items.forEachIndexed { index, itemContent ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = expressiveItemShape(index, count),
                        color = resolvedContainerColor,
                    ) {
                        itemContent()
                    }
                }
            }
        }
    }
}

/** 独立的 MD3 Expressive 分段列表项容器，适用于动态列表或 LazyColumn。 */
@Composable
fun ExpressiveGroupItem(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    color: Color = MintTheme.card,
    content: @Composable () -> Unit,
) {
    val defaultColor = MintTheme.card
    val resolvedColor =
        if (color == defaultColor) {
            mintFrostedSurface(color)
        } else {
            color
        }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = expressiveItemShape(index, count),
        color = resolvedColor,
    ) {
        CompositionLocalProvider(LocalInExpressiveGroup provides true) {
            content()
        }
    }
}

/** MD3 Expressive Hero 卡片：28dp 圆角吨色容器、无阴影。 */
@Composable
fun ExpressiveHeroCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val onPrimaryContainer = containerColor == MaterialTheme.colorScheme.primaryContainer
    val resolvedContainerColor =
        if (LocalGlobalWallpaperActive.current && onPrimaryContainer) {
            containerColor.copy(alpha = (LocalGlobalWallpaperCardOpacity.current + 0.14f).coerceAtMost(0.92f))
        } else {
            containerColor
        }
    val shape = RoundedCornerShape(28.dp)
    val inner: @Composable () -> Unit = {
        CompositionLocalProvider(LocalOnPrimaryContainer provides onPrimaryContainer) {
            Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
        }
    }
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().mintPressScale(interaction, 0.98f),
            shape = shape,
            color = resolvedContainerColor,
            interactionSource = interaction,
            content = inner,
        )
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = resolvedContainerColor,
            content = inner,
        )
    }
}

/** 36dp 吨色图标徽章，内部 18dp 矢量图标。 */
@Composable
fun TonalIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp),
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(shape)
                .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val scheme = MaterialTheme.colorScheme
    val globalWallpaper = LocalGlobalWallpaperActive.current
    val dark = MintTheme.colors.dark
    val titleColor = if (globalWallpaper && dark) scheme.onSurface.copy(alpha = 0.92f) else scheme.onSurfaceVariant
    val textShadow =
        if (globalWallpaper) {
            Shadow(
                color = (if (dark) scheme.scrim else scheme.surface).copy(alpha = if (dark) 0.65f else 0.78f),
                offset = Offset(0f, 1f),
                blurRadius = 8f,
            )
        } else {
            null
        }
    val pillBg =
        if (trailingColor == scheme.onSurfaceVariant) {
            if (globalWallpaper) scheme.surfaceContainerHigh.copy(alpha = 0.78f) else scheme.surfaceContainerHigh
        } else {
            trailingColor.copy(alpha = if (globalWallpaper) 0.24f else 0.14f)
        }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall.copy(shadow = textShadow),
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailing != null) {
            val fade = MintTheme.fastEffects<Float>()
            AnimatedContent(
                trailing,
                transitionSpec = { (fadeIn(fade) togetherWith fadeOut(fade)).using(null) },
                label = "section-trailing",
                modifier = Modifier.padding(start = 8.dp),
            ) { t ->
                Text(
                    t,
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(pillBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Medium,
                    color = if (globalWallpaper && trailingColor == scheme.onSurfaceVariant) scheme.onSurface else trailingColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun Tag(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    tabularNums: Boolean = false,
) {
    val textStyle =
        if (tabularNums) {
            MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
        } else {
            MaterialTheme.typography.labelMedium
        }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text,
            modifier =
                Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .then(if (border != null) Modifier.border(border, CircleShape) else Modifier)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            style = textStyle,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 勾选框：两态保持相同轮廓，命中区保底 48dp；轻量单节点直接绘制圆角框与勾选路径，点击不振动，静止零协程。 */
@Composable
fun MintCheck(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    /** 圈的颜色（如清单色）；null 用主题默认。 */
    tint: Color? = null,
    /** 圈的粗细（如用粗细表示优先级）。 */
    strokeWidth: Dp = 2.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val checkColor = scheme.onSurfaceVariant
    val strokeColor = tint ?: scheme.outline
    val burstColor = MintTheme.colors.added
    val reduceMotion = LocalReduceMotion.current
    Box(
        modifier =
            modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(CircleShape)
                .toggleable(
                    value = checked,
                    interactionSource = null,
                    indication = null,
                    role = Role.Checkbox,
                    onValueChange = { onChange(!checked) },
                ).then(
                    MintCheckElement(
                        checked = checked,
                        boxSize = size,
                        strokeWidth = strokeWidth,
                        checkColor = checkColor,
                        strokeColor = strokeColor,
                        burstColor = burstColor,
                        reduceMotion = reduceMotion,
                    ),
                ),
    )
}

private data class MintCheckElement(
    val checked: Boolean,
    val boxSize: Dp,
    val strokeWidth: Dp,
    val checkColor: Color,
    val strokeColor: Color,
    val burstColor: Color,
    val reduceMotion: Boolean,
) : ModifierNodeElement<MintCheckNode>() {
    override fun create(): MintCheckNode =
        MintCheckNode(
            checked = checked,
            boxSize = boxSize,
            strokeWidth = strokeWidth,
            checkColor = checkColor,
            strokeColor = strokeColor,
            burstColor = burstColor,
            reduceMotion = reduceMotion,
        )

    override fun update(node: MintCheckNode) {
        node.update(
            checked = checked,
            boxSize = boxSize,
            strokeWidth = strokeWidth,
            checkColor = checkColor,
            strokeColor = strokeColor,
            burstColor = burstColor,
            reduceMotion = reduceMotion,
        )
    }
}

private class MintCheckNode(
    private var checked: Boolean,
    private var boxSize: Dp,
    private var strokeWidth: Dp,
    private var checkColor: Color,
    private var strokeColor: Color,
    private var burstColor: Color,
    private var reduceMotion: Boolean,
) : Modifier.Node(),
    DrawModifierNode {
    private var progress: Float = if (checked) 1f else 0f
    private var burstProgress: Float = 0f
    private var animatable: Animatable<Float, AnimationVector1D>? = null
    private var burstAnimatable: Animatable<Float, AnimationVector1D>? = null
    private var animJob: Job? = null
    private var burstJob: Job? = null
    private var checkPath: Path? = null

    override fun onAttach() {
        progress = if (checked) 1f else 0f
        burstProgress = 0f
    }

    override fun onDetach() {
        animJob?.cancel()
        animJob = null
        burstJob?.cancel()
        burstJob = null
        progress = if (checked) 1f else 0f
        burstProgress = 0f
    }

    fun update(
        checked: Boolean,
        boxSize: Dp,
        strokeWidth: Dp,
        checkColor: Color,
        strokeColor: Color,
        burstColor: Color,
        reduceMotion: Boolean,
    ) {
        val checkedChanged = this.checked != checked
        val visualChanged =
            this.boxSize != boxSize ||
                this.strokeWidth != strokeWidth ||
                this.checkColor != checkColor ||
                this.strokeColor != strokeColor ||
                this.burstColor != burstColor
        this.checked = checked
        this.boxSize = boxSize
        this.strokeWidth = strokeWidth
        this.checkColor = checkColor
        this.strokeColor = strokeColor
        this.burstColor = burstColor
        this.reduceMotion = reduceMotion

        if (checkedChanged) {
            val target = if (checked) 1f else 0f
            animJob?.cancel()
            animJob = null
            burstJob?.cancel()
            burstJob = null
            burstProgress = 0f
            if (!isAttached || reduceMotion) {
                progress = target
                invalidateDraw()
            } else {
                val anim = animatable ?: Animatable(progress).also { animatable = it }
                animJob =
                    coroutineScope.launch {
                        if (anim.value != progress) {
                            anim.snapTo(progress)
                        }
                        anim.animateTo(target, MintTheme.pressSpec(reduceMotion)) {
                            progress = value
                            invalidateDraw()
                        }
                        progress = target
                        invalidateDraw()
                    }
                if (checked) {
                    val burst = burstAnimatable ?: Animatable(0f).also { burstAnimatable = it }
                    burstJob =
                        coroutineScope.launch {
                            burst.snapTo(0f)
                            burst.animateTo(1f, MintTheme.burstSpec(reduceMotion)) {
                                burstProgress = value
                                invalidateDraw()
                            }
                            burstProgress = 0f
                            invalidateDraw()
                        }
                }
            }
        } else if (visualChanged) {
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val t = progress.coerceIn(0f, 1f)
        val b = burstProgress.coerceIn(0f, 1f)
        val boxPx = boxSize.toPx()
        val strokePx = strokeWidth.toPx()
        val halfStroke = strokePx / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val left = cx - boxPx / 2f + halfStroke
        val top = cy - boxPx / 2f + halfStroke
        val rectSize = boxPx - strokePx
        val cornerPx = 4.dp.toPx()
        val currentStrokeColor =
            when {
                t <= 0f -> strokeColor
                t >= 1f -> checkColor
                else -> lerp(strokeColor, checkColor, t)
            }
        val popScale = if (b > 0f && b < 1f) 1f + 0.12f * kotlin.math.sin(b * kotlin.math.PI).toFloat() else 1f
        val drawCheckBox: DrawScope.() -> Unit = {
            drawRoundRect(
                color = currentStrokeColor,
                topLeft = Offset(left, top),
                size = Size(rectSize, rectSize),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = strokePx),
            )
            if (t > 0f) {
                val checkStrokePx = 2.dp.toPx()
                val boxLeft = cx - boxPx / 2f
                val boxTop = cy - boxPx / 2f
                val path = checkPath ?: Path().also { checkPath = it }
                path.rewind()
                path.moveTo(boxLeft + boxPx * 0.28f, boxTop + boxPx * 0.52f)
                path.lineTo(boxLeft + boxPx * 0.44f, boxTop + boxPx * 0.70f)
                path.lineTo(boxLeft + boxPx * 0.74f, boxTop + boxPx * 0.34f)
                val drawBlock: DrawScope.() -> Unit = {
                    drawPath(
                        path = path,
                        color = if (t >= 1f) checkColor else checkColor.copy(alpha = t),
                        style =
                            Stroke(
                                width = checkStrokePx,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                    )
                }
                if (t >= 0.999f) {
                    drawBlock()
                } else {
                    scale(scaleX = t, scaleY = t, pivot = Offset(cx, cy), block = drawBlock)
                }
            }
        }
        if (popScale != 1f) {
            scale(scaleX = popScale, scaleY = popScale, pivot = Offset(cx, cy), block = drawCheckBox)
        } else {
            drawCheckBox()
        }
        if (b > 0f && b < 1f) {
            val dotAlpha = (1f - b).coerceIn(0f, 1f) * 0.85f
            val radius = boxPx * (0.56f + 0.44f * b)
            val dotRadius = (2.1f * (1f - b * 0.72f)).dp.toPx()
            val dotColor = burstColor.copy(alpha = dotAlpha)
            for (i in 0 until 6) {
                val angle = (i * 60.0 - 30.0) * kotlin.math.PI / 180.0
                val dx = (kotlin.math.cos(angle) * radius).toFloat()
                val dy = (kotlin.math.sin(angle) * radius).toFloat()
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(cx + dx, cy + dy))
            }
        }
        drawContent()
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    iconContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    tonalIcon: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val inGroup = LocalInExpressiveGroup.current
    Row(
        Modifier
            .fillMaxWidth()
            .mintClickable(enabled = enabled, pressedScale = 0.98f, role = Role.Switch) { onChange(!checked) }
            .semantics { toggleableState = ToggleableState(checked) }
            .padding(horizontal = if (inGroup) 16.dp else 0.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (tonalIcon) {
                TonalIconBadge(icon, containerColor = iconContainerColor, contentColor = iconTint)
            } else {
                Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = typography.bodyLarge, color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant)
            if (subtitle != null) Text(subtitle, style = typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun NavRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: String? = null,
    enabled: Boolean = true,
    tonalIcon: Boolean = true,
    iconContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val variantColor = scheme.onSurfaceVariant
    val inGroup = LocalInExpressiveGroup.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (enabled) Modifier else Modifier.alpha(0.38f))
            .mintClickable(enabled = enabled, pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = if (inGroup) 16.dp else 0.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (tonalIcon) {
                TonalIconBadge(icon, containerColor = iconContainerColor, contentColor = iconTint)
            } else {
                Icon(icon, null, tint = variantColor, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = typography.bodyLarge, color = if (enabled) scheme.onSurface else variantColor)
            if (subtitle != null) Text(subtitle, style = typography.bodySmall, color = variantColor)
        }
        if (trailing != null) {
            Text(
                trailing,
                style = typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = variantColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp).padding(end = 4.dp),
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = variantColor)
    }
}

/** 底栏岛高 68，上下各 12，浮层让位 92；列表再多留 84，末行才能滚到岛上方。 */
val NavIslandHeight = 68.dp
val NavIslandPadding = 12.dp
val NavClearance = NavIslandHeight + NavIslandPadding * 2
val NavListInset = NavClearance + 84.dp

/** 浮动胶囊底栏。岛和选中块是同一套胶囊：选中块四周等距内缩，端头圆弧和岛同心。选中块滑动，按下只缩放图标。 */
private data class NavItem(
    val tab: Tab,
    val icon: ImageVector,
    val label: Int,
)

private val NAV_ITEMS =
    listOf(
        NavItem(Tab.TODAY, Icons.Rounded.WbSunny, R.string.tab_today),
        NavItem(Tab.TIMETABLE, Icons.Rounded.CalendarViewWeek, R.string.tab_timetable),
        NavItem(Tab.CALENDAR, Icons.Rounded.CalendarMonth, R.string.tab_calendar),
        NavItem(Tab.TODO, Icons.Rounded.CheckCircle, R.string.tab_todo),
        NavItem(Tab.ME, Icons.Rounded.Person, R.string.tab_me),
    )

@Composable
fun FloatingNavBar(
    tab: Tab,
    onTab: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = NAV_ITEMS
    val maxIndex = (items.size - 1).coerceAtLeast(0).toFloat()
    val selectedIndex = items.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    val travel = remember { Animatable(selectedIndex.toFloat()) }
    val dragLift = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var settleNonce by remember { mutableIntStateOf(0) }
    val pendingInitialVelocity = remember { floatArrayOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }

    val reduce = LocalReduceMotion.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnTab by rememberUpdatedState(onTab)
    val currentSelected by rememberUpdatedState(selectedIndex)

    // 哑光滑动透镜阻尼弹簧：参考 mini-bangumi ZenFloatingBottomBar，减少动画时直接吸附
    val slideSpec =
        remember(reduce) {
            MintTheme.liquidGlideSpec<Float>(reduce, visibilityThreshold = 0.001f)
        }
    val liftSpec =
        remember(reduce) {
            MintTheme.liquidGlideSpec<Float>(reduce, visibilityThreshold = 0.005f)
        }

    val isMoving by
        remember(selectedIndex, reduce) {
            androidx.compose.runtime.derivedStateOf { !reduce && (isDragging || abs(travel.value - selectedIndex.toFloat()) > 0.06f) }
        }

    LaunchedEffect(selectedIndex, reduce, isDragging, settleNonce) {
        if (isDragging) return@LaunchedEffect
        val initialVelocity = pendingInitialVelocity[0]
        pendingInitialVelocity[0] = 0f
        val target = selectedIndex.toFloat()
        if (reduce) {
            travel.snapTo(target)
        } else if (travel.value != target || initialVelocity != 0f) {
            travel.animateTo(
                targetValue = target,
                animationSpec = slideSpec,
                initialVelocity = initialVelocity,
            )
        }
    }
    LaunchedEffect(isMoving, reduce) {
        val target = if (isMoving && !reduce) 1f else 0f
        if (reduce) {
            dragLift.snapTo(target)
        } else {
            dragLift.animateTo(target, liftSpec)
        }
    }

    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val globalWallpaper = LocalGlobalWallpaperActive.current
    val cardOpacity = LocalGlobalWallpaperCardOpacity.current
    val bar = if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainer
    val barOpaque =
        if (dark) {
            lerp(scheme.background, scheme.surfaceContainerHigh.copy(alpha = 1f), 0.36f)
        } else {
            scheme.surfaceContainerLowest
        }
    val glassBarTint =
        if (glassEnabled && globalWallpaper) {
            barOpaque.copy(alpha = maxOf(cardOpacity, if (dark) 0.76f else 0.84f))
        } else {
            null
        }
    // 深色里选中滑块只做克制的一档亮度抬升，既能分辨当前项又保证 primary 图标文字高对比度
    val thumb = if (dark) lerp(bar, scheme.onSurface, 0.09f) else scheme.surfaceContainerHighest
    val lensColor =
        when {
            glassEnabled && globalWallpaper -> {
                scheme.secondaryContainer.copy(alpha = if (dark) 0.92f else 0.96f)
            }

            glassEnabled -> {
                thumb.copy(alpha = if (dark) 0.90f else 0.88f)
            }

            else -> {
                thumb
            }
        }
    val activeColor = if (glassEnabled && globalWallpaper) scheme.onSecondaryContainer else scheme.primary
    val inactiveColor = scheme.onSurfaceVariant

    val restingVerticalInsetPx = with(density) { 4.dp.toPx() }
    val overflowVerticalPx = with(density) { 4.dp.toPx() }
    val activeHorizontalExpandPx = with(density) { 5.dp.toPx() }
    val horizontalInsetPx = with(density) { 4.dp.toPx() }

    val lensPath = remember { Path() }
    val baseClipPath = remember { Path() }
    val activeClipPath = remember { Path() }
    val updateLens: Path.(width: Float, height: Float) -> Unit = { width, height ->
        reset()
        if (items.isNotEmpty() && width > 0f && height > 0f) {
            val contentW = (width - horizontalInsetPx * 2f).coerceAtLeast(0f)
            val tabW = contentW / items.size
            val lift = if (reduce) 0f else dragLift.value.coerceIn(0f, 1f)
            val expandX = activeHorizontalExpandPx * lift
            val left = horizontalInsetPx + travel.value * tabW - expandX
            val right = left + tabW + expandX * 2f
            val top =
                androidx.compose.ui.util
                    .lerp(restingVerticalInsetPx, -overflowVerticalPx, lift)
            val bottom =
                androidx.compose.ui.util.lerp(
                    height - restingVerticalInsetPx,
                    height + overflowVerticalPx,
                    lift,
                )
            val corner = ((bottom - top) / 2f).coerceAtLeast(0f)
            addRoundRect(
                RoundRect(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    cornerRadius = CornerRadius(corner, corner),
                ),
            )
        }
    }

    Box(
        modifier =
            modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = NavIslandPadding)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .height(NavIslandHeight)
                .onSizeChanged { barWidthPx = it.width.toFloat() }
                .pointerInput(items.size, reduce) {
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
                            val slotW = ((barWidthPx - horizontalInsetPx * 2f) / items.size).coerceAtLeast(1f)
                            totalDragPx += dragAmount
                            val raw = dragStartIndex + totalDragPx / slotW
                            val banded = liquidRubberBand(raw, maxIndex, reduceMotion = reduce)
                            latestDragIndex = banded
                            scope.launch { travel.snapTo(banded) }
                            val nearest = banded.roundToInt().coerceIn(0, items.lastIndex)
                            if (nearest != lastHapticSlot) {
                                lastHapticSlot = nearest
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val slotW = ((barWidthPx - horizontalInsetPx * 2f) / items.size).coerceAtLeast(1f)
                            val release =
                                resolvePillDragRelease(
                                    currentIndex = latestDragIndex,
                                    velocityPxPerSec = velocityTracker.calculateVelocity().x,
                                    slotWidthPx = slotW,
                                    lastIndex = items.lastIndex,
                                    reduceMotion = reduce,
                                )
                            pendingInitialVelocity[0] = release.initialSlotVelocity
                            isDragging = false
                            settleNonce++
                            currentOnTab(items[release.targetIndex].tab)
                        },
                        onDragCancel = {
                            pendingInitialVelocity[0] = 0f
                            isDragging = false
                            settleNonce++
                        },
                    )
                },
    ) {
        // 外层哑光磨砂胶囊底座：独立绘制阴影并避免裁切滑动透镜的纵向微溢
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .shadow(
                        elevation = if (glassEnabled) 8.dp else 3.dp, // ui-lint-ok: 悬浮底栏需柔和阴影以分离前景层级
                        shape = CircleShape,
                        clip = false,
                        ambientColor =
                            scheme.scrim.copy(
                                alpha =
                                    if (globalWallpaper) {
                                        0.12f
                                    } else if (dark) {
                                        0.28f
                                    } else {
                                        0.14f
                                    },
                            ),
                        spotColor =
                            scheme.scrim.copy(
                                alpha =
                                    if (globalWallpaper) {
                                        0.12f
                                    } else if (dark) {
                                        0.28f
                                    } else {
                                        0.14f
                                    },
                            ),
                    ).then(
                        if (glassEnabled) {
                            Modifier.liquidGlass(
                                shape = CircleShape,
                                style = LiquidGlassStyle.Regular,
                                tintOverride = glassBarTint,
                            )
                        } else {
                            Modifier
                                .clip(CircleShape)
                                .background(if (globalWallpaper) barOpaque else bar)
                        },
                    ),
        )

        // 扁平哑光滑动透镜：无高光描边或渐变，切换与拖拽时轻微向上下溢出
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        lensPath.updateLens(size.width, size.height)
                        drawPath(path = lensPath, color = lensColor)
                    },
        )

        // 底层未选中内容：使用 ClipOp.Difference 排除透镜覆盖区域
        Row(
            Modifier
                .matchParentSize()
                .drawWithContent {
                    baseClipPath.updateLens(size.width, size.height)
                    clipPath(path = baseClipPath, clipOp = ClipOp.Difference) {
                        this@drawWithContent.drawContent()
                    }
                }.padding(horizontal = 4.dp),
        ) {
            items.forEach { item ->
                NavBarItemView(
                    item = item,
                    selected = item.tab == tab,
                    fg = inactiveColor,
                    includeSemantics = true,
                    onTab = onTab,
                )
            }
        }

        // 顶层高亮内容：使用 ClipOp.Intersect 仅在透镜覆盖区域内显示主色调
        Row(
            Modifier
                .matchParentSize()
                .clearAndSetSemantics {}
                .drawWithContent {
                    activeClipPath.updateLens(size.width, size.height)
                    clipPath(path = activeClipPath, clipOp = ClipOp.Intersect) {
                        this@drawWithContent.drawContent()
                    }
                }.padding(horizontal = 4.dp),
        ) {
            items.forEach { item ->
                NavBarItemView(
                    item = item,
                    selected = item.tab == tab,
                    fg = activeColor,
                    includeSemantics = false,
                    onTab = onTab,
                )
            }
        }
    }
}

@Composable
private fun RowScope.NavBarItemView(
    item: NavItem,
    selected: Boolean,
    fg: Color,
    includeSemantics: Boolean,
    onTab: (Tab) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(CircleShape)
            .then(
                if (includeSemantics) {
                    Modifier.selectable(
                        selected = selected,
                        interactionSource = interaction,
                        // 按下不做高亮：选中态由滑动的哑光透镜表达；也不振动——
                        // 标签点击切换是导航，不是手势，只有横向拖拽跨格才给轻刻度触觉
                        indication = null,
                        role = Role.Tab,
                        onClick = { onTab(item.tab) },
                    )
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) {
            Icon(
                item.icon,
                null,
                tint = fg,
                modifier = Modifier.mintPressScale(interaction, 0.96f).size(24.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(item.label),
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    dismiss: String = stringResource(R.string.cancel),
    neutral: String? = null,
    onNeutral: (() -> Unit)? = null,
    neutralDanger: Boolean = false,
    confirmTag: String? = null,
    dismissTag: String? = null,
    neutralTag: String? = null,
) {
    var handled by remember { mutableStateOf(false) }
    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                enabled = !handled,
                onClick = {
                    if (handled) return@TextButton
                    handled = true
                    onConfirm()
                    onDismiss()
                },
                modifier = if (confirmTag != null) Modifier.testTag(confirmTag) else Modifier,
            ) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = if (dismissTag != null) Modifier.testTag(dismissTag) else Modifier,
            ) {
                Text(dismiss)
            }
            if (neutral != null && onNeutral != null) {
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
                    Text(
                        neutral,
                        color = if (neutralDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        shape = RoundedCornerShape(28.dp),
    )
}

/**
 * 日期选择弹窗：用 [MintDialog] 包裹精简 [MonthPager]，提供「今天/明天」单手直达且展示农历/周次标记，
 * 同时统一弹簧入退场动效与预测性返回手势。
 */
@Composable
fun DatePickerDlg(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    var picked by remember { mutableStateOf(initial ?: LocalDate.now()) }
    var handled by remember { mutableStateOf(false) }

    fun confirm(date: LocalDate) {
        if (handled) return
        handled = true
        onPick(date)
        onDismiss()
    }
    MintDialog(onDismissRequest = onDismiss, maxWidth = 380.dp) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp)) {
                Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !handled, onClick = { confirm(LocalDate.now()) }) { Text(stringResource(R.string.today)) }
                    TextButton(enabled = !handled, onClick = { confirm(LocalDate.now().plusDays(1)) }) { Text(stringResource(R.string.tomorrow)) }
                }
                Box(Modifier.padding(horizontal = 8.dp)) {
                    MonthPager(selected = picked, initial = YearMonth.from(initial ?: LocalDate.now()), onPick = { picked = it })
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(enabled = !handled, onClick = { confirm(picked) }) { Text(stringResource(R.string.ok)) }
                }
            }
        }
    }
}

@Composable
fun TimePickerDlg(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var handled by remember { mutableStateOf(false) }
    MintAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = !handled,
                onClick = {
                    if (handled) return@TextButton
                    handled = true
                    onPick(LocalTime.of(hour, minute))
                    onDismiss()
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimeWheels(hour, minute, { hour = it }, { minute = it }) },
        shape = RoundedCornerShape(28.dp),
    )
}

/**
 * 统一的数字时长输入弹窗：支持范围校验、可选快捷预设、可选零值提示与键盘 Done 确认。
 */
@Composable
fun DurationPickerDlg(
    title: String,
    initialMinutes: Int,
    range: IntRange,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    fieldLabel: String = stringResource(R.string.focus_custom_minutes_label),
    zeroHint: String? = null,
    presets: List<Int> = emptyList(),
    inputTestTag: String? = null,
    confirmTestTag: String? = null,
) {
    var input by remember(initialMinutes, range) { mutableStateOf(initialMinutes.toString()) }
    var handled by remember { mutableStateOf(false) }
    val parsed = input.trim().toIntOrNull()
    val isValid = parsed != null && parsed in range
    val filteredPresets = remember(presets, range) { presets.filter { it in range } }

    fun confirm() {
        if (handled || parsed == null || !isValid) return
        handled = true
        onConfirm(parsed)
        onDismiss()
    }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (filteredPresets.isNotEmpty()) {
                    val presetOptions =
                        filteredPresets.map { minutes ->
                            val label =
                                when {
                                    minutes < 60 -> stringResource(R.string.focus_minutes_short, minutes)
                                    minutes % 60 == 0 -> stringResource(R.string.dur_h, minutes / 60)
                                    else -> stringResource(R.string.dur_h_m, minutes / 60, minutes % 60)
                                }
                            minutes as Int? to label
                        }
                    InlineTabStrip(
                        options = presetOptions,
                        selected = parsed?.takeIf { it in filteredPresets },
                        onSelect = { picked ->
                            if (picked != null) input = picked.toString()
                        },
                        contentPadding = PaddingValues(0.dp),
                    )
                }
                TonalField(
                    label = fieldLabel,
                    value = input,
                    onChange = { raw -> input = raw.filter { it.isDigit() }.take(6) },
                    number = true,
                    isError = input.isNotBlank() && !isValid,
                    supporting =
                        when {
                            !isValid -> stringResource(R.string.focus_custom_minutes_range, range.first, range.last)
                            zeroHint != null -> zeroHint
                            else -> stringResource(R.string.focus_custom_minutes_range, range.first, range.last)
                        },
                    imeAction = ImeAction.Done,
                    onImeAction = ::confirm,
                    modifier = if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = ::confirm,
                enabled = isValid && !handled,
                modifier = if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier,
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/**
 * 时刻滚轮：时、分两列，中间一行是当前值。
 * 不用 Material 圆盘——24 小时双环挤在一个表盘上，读数和拨动都差。
 */
@Composable
fun TimeWheels(
    hour: Int,
    minute: Int,
    onHour: (Int) -> Unit,
    onMinute: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().height(WHEEL_ITEM * WHEEL_VISIBLE), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .height(WHEEL_ITEM)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            WheelColumn(24, hour.coerceIn(0, 23), stringResource(R.string.dial_hours), onHour)
            Text(
                ":",
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WheelColumn(60, minute.coerceIn(0, 59), stringResource(R.string.dial_minutes), onMinute)
        }
    }
}

private val WHEEL_ITEM = 36.dp
private const val WHEEL_VISIBLE = 5
private const val WHEEL_LOOPS = 40

@Composable
private fun WheelColumn(
    count: Int,
    selected: Int,
    label: String,
    onSelect: (Int) -> Unit,
) {
    val selectedCoerced = selected.coerceIn(0, count - 1)
    val anchor = WHEEL_LOOPS / 2 * count + selectedCoerced
    val state = rememberLazyListState(initialFirstVisibleItemIndex = anchor)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state) {
        snapshotFlow { wheelCenter(state) }
            .distinctUntilChanged()
            .drop(1)
            .collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to wheelCenter(state) }
            .filter { (scrolling, _) -> !scrolling }
            .collect { (_, idx) ->
                val value = idx?.let { it % count }
                if (value != null && value != selectedCoerced) onSelect(value)
            }
    }
    LaunchedEffect(selectedCoerced) {
        val center = wheelCenter(state)
        if (center == null || center % count != selectedCoerced) state.scrollToItem(anchor)
    }
    LazyColumn(
        state = state,
        modifier =
            Modifier
                .width(72.dp)
                .height(WHEEL_ITEM * WHEEL_VISIBLE)
                .semantics { contentDescription = "$label $selectedCoerced" },
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = WHEEL_ITEM * (WHEEL_VISIBLE / 2)),
    ) {
        items(WHEEL_LOOPS * count) { i ->
            val value = i % count
            val raw = abs(value - selectedCoerced)
            val dist = if (raw > count / 2) count - raw else raw
            Box(Modifier.fillMaxWidth().height(WHEEL_ITEM), contentAlignment = Alignment.Center) {
                Text(
                    "%02d".format(value),
                    textAlign = TextAlign.Center,
                    style =
                        (if (dist == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge).copy(
                            fontFeatureSettings = "tnum",
                        ),
                    fontWeight = if (dist == 0) FontWeight.Medium else FontWeight.Normal,
                    color =
                        when {
                            dist == 0 -> MaterialTheme.colorScheme.onSurface
                            dist == 1 -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.outline
                        },
                )
            }
        }
    }
}

private fun wheelCenter(state: LazyListState): Int? {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return null
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index
}

/**
 * 统一按压反馈：按下轻微缩放，不做背景高亮。用于自绘可点击块（课程格、格子等）。
 * 触觉只留给手势本身（长按启动拖动、拖动吸附），普通点击一律不振动。
 */
@Composable
fun Modifier.mintPressable(
    pressedScale: Float = 0.96f,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return this
        .mintPressScale(source, pressedScale, enabled)
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

/**
 * 按压几何回弹：基于 DrawModifierNode 按需监听与绘制，未按下时零协程、零动画对象、零硬件图层；
 * 仅在按压与回弹期间通过 Canvas scale 缩放绘制内容，静止态直接 drawContent()。
 */
fun Modifier.mintPressScale(
    source: InteractionSource,
    pressedScale: Float,
    enabled: Boolean = true,
): Modifier = this then PressScaleElement(source, pressedScale, enabled)

private data class PressScaleElement(
    val source: InteractionSource,
    val pressedScale: Float,
    val enabled: Boolean,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create(): PressScaleNode = PressScaleNode(source, pressedScale, enabled)

    override fun update(node: PressScaleNode) {
        node.update(source, pressedScale, enabled)
    }
}

private class PressScaleNode(
    private var source: InteractionSource,
    private var pressedScale: Float,
    private var enabled: Boolean,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    DrawModifierNode {
    private var currentScale: Float = 1f
    private var collectJob: Job? = null
    private var animJob: Job? = null
    private var animatable: Animatable<Float, AnimationVector1D>? = null

    override fun onAttach() {
        syncCollector()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animJob?.cancel()
        animJob = null
        currentScale = 1f
    }

    fun update(
        source: InteractionSource,
        pressedScale: Float,
        enabled: Boolean,
    ) {
        val sourceChanged = this.source != source
        val enabledChanged = this.enabled != enabled
        this.source = source
        this.pressedScale = pressedScale
        this.enabled = enabled
        if (!enabled) {
            collectJob?.cancel()
            collectJob = null
            animJob?.cancel()
            animJob = null
            if (currentScale != 1f) {
                currentScale = 1f
                invalidateDraw()
            }
        } else if (sourceChanged || enabledChanged) {
            if (sourceChanged) {
                animJob?.cancel()
                animJob = null
                if (currentScale != 1f) {
                    currentScale = 1f
                    invalidateDraw()
                }
            }
            syncCollector()
        }
    }

    private fun syncCollector() {
        collectJob?.cancel()
        collectJob = null
        if (!isAttached || !enabled) return
        val currentSource = source
        collectJob =
            coroutineScope.launch {
                val activePresses = mutableListOf<PressInteraction.Press>()
                var isPressed = false
                currentSource.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> activePresses.add(interaction)
                        is PressInteraction.Release -> activePresses.remove(interaction.press)
                        is PressInteraction.Cancel -> activePresses.remove(interaction.press)
                    }
                    val nowPressed = activePresses.isNotEmpty()
                    if (nowPressed != isPressed) {
                        isPressed = nowPressed
                        animateToScale(if (nowPressed && enabled) pressedScale else 1f)
                    }
                }
            }
    }

    private fun animateToScale(target: Float) {
        animJob?.cancel()
        animJob = null
        if (!isAttached) {
            currentScale = target
            return
        }
        val reduce = currentValueOf(LocalReduceMotion)
        if (reduce) {
            if (currentScale != 1f) {
                currentScale = 1f
                invalidateDraw()
            }
            return
        }
        val anim = animatable ?: Animatable(currentScale).also { animatable = it }
        animJob =
            coroutineScope.launch {
                if (anim.value != currentScale) {
                    anim.snapTo(currentScale)
                }
                anim.animateTo(target, MintTheme.pressSpec(false)) {
                    currentScale = value
                    invalidateDraw()
                }
                currentScale = target
                invalidateDraw()
            }
    }

    override fun ContentDrawScope.draw() {
        val s = currentScale
        if (s >= 0.999f) {
            drawContent()
        } else {
            scale(scaleX = s, scaleY = s, pivot = center) {
                this@draw.drawContent()
            }
        }
    }
}

/**
 * mintPressable 的通用版：可选长按、角色语义。
 * 全局 NoIndication 下所有自绘可点区域统一走这里，保证「点了有反应」的基线不丢。
 * 长按的触觉由 combinedClickable 自己发，这里不再叠加一次。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.mintClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    role: Role? = null,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val gesture =
        if (onLongClick != null) {
            Modifier.combinedClickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick, onLongClick = onLongClick)
        } else {
            Modifier.clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
        }
    val semanticsMod =
        if (selected != null) {
            Modifier.semantics { this.selected = selected }
        } else {
            Modifier
        }
    return this
        .mintPressScale(source, pressedScale, enabled)
        .then(gesture)
        .then(semanticsMod)
}

/**
 * 工具栏 / 底栏上的菜单统一用这份 Popup 属性：菜单不抢焦点，键盘保持打开，
 * 浮层位置也不会跟着 IME 的升降重新算——否则会飘在正文上、底下留一条空。
 */
@Composable
fun rememberNoFocusPopup(): PopupProperties = remember { PopupProperties(focusable = false) }

/**
 * 溢出菜单（顶栏 / 行内「更多」）：统一解析 [LocalOpaqueColorScheme] 的不透明 `surfaceContainer`、
 * `24.dp`（[MaterialTheme.shapes.large]）圆角与 [rememberNoFocusPopup]，以自定义 [Popup] + [Surface]
 * 遵循 [LocalReduceMotion] 与 [MintTheme] 动效令牌，确保全局壁纸或液态玻璃下菜单清晰可读且不抢占输入法焦点。
 */
@Composable
fun MintOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    shape: Shape = MaterialTheme.shapes.large,
    containerColor: Color = (LocalOpaqueColorScheme.current ?: MaterialTheme.colorScheme).surfaceContainer,
    properties: PopupProperties = rememberNoFocusPopup(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduce = LocalReduceMotion.current
    var isPresented by remember { mutableStateOf(expanded) }
    if (expanded && !isPresented) isPresented = true
    if (reduce && !expanded && isPresented) isPresented = false
    if (!expanded && !isPresented) return

    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    val currentExpanded by rememberUpdatedState(expanded)
    val currentReduce by rememberUpdatedState(reduce)
    val density = LocalDensity.current
    val transformOriginState = remember { mutableStateOf(TransformOrigin(1f, 0f)) }

    LaunchedEffect(expanded, reduce) {
        if (expanded) {
            if (reduce) {
                progress.snapTo(1f)
            } else {
                progress.animateTo(
                    1f,
                    MintTheme.expressivePopSpec(reduce, visibilityThreshold = 0.001f),
                )
            }
        } else {
            if (!reduce && progress.value > 0.001f) {
                progress.animateTo(
                    0f,
                    MintTheme.tuckExitSpec(reduce, visibilityThreshold = 0.002f),
                )
            } else {
                progress.snapTo(0f)
            }
            isPresented = false
        }
    }

    val offsetXPx = with(density) { offset.x.roundToPx() }
    val offsetYPx = with(density) { offset.y.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }
    val positionProvider =
        remember(offsetXPx, offsetYPx, marginPx) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val signedOffsetX = if (isRtl) -offsetXPx else offsetXPx
                    val toRight = anchorBounds.left + signedOffsetX
                    val toLeft = anchorBounds.right - popupContentSize.width + signedOffsetX
                    val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                    val preferredX =
                        if (isRtl) {
                            if (toLeft >= marginPx) toLeft else toRight
                        } else {
                            if (toRight + popupContentSize.width <= windowSize.width - marginPx) toRight else toLeft
                        }
                    val x = preferredX.coerceIn(marginPx, maxX)

                    val toBottom = anchorBounds.bottom + offsetYPx
                    val toTop = anchorBounds.top - popupContentSize.height + offsetYPx
                    val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
                    val openAbove =
                        toBottom + popupContentSize.height > windowSize.height - marginPx &&
                            toTop >= marginPx
                    val y = (if (openAbove) toTop else toBottom).coerceIn(marginPx, maxY)

                    val pivotX =
                        if (popupContentSize.width > 0) {
                            val anchorCenterX = (anchorBounds.left + anchorBounds.right) * 0.5f
                            ((anchorCenterX - x) / popupContentSize.width).coerceIn(0f, 1f)
                        } else {
                            0.5f
                        }
                    transformOriginState.value = TransformOrigin(pivotX, if (openAbove) 1f else 0f)
                    return IntOffset(x, y)
                }
            }
        }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        val renderMenuSurface: @Composable () -> Unit = {
            Surface(
                modifier =
                    Modifier.graphicsLayer {
                        val p = if (currentReduce && currentExpanded) 1f else progress.value.coerceIn(0f, 1f)
                        transformOrigin = transformOriginState.value
                        val s = 0.88f + 0.12f * p
                        scaleX = s
                        scaleY = s
                        alpha = (p * 1.8f).coerceIn(0f, 1f)
                    },
                shape = shape,
                color = containerColor,
                shadowElevation = 3.dp, // ui-lint-ok: 溢出菜单浮层保留 3dp 轻阴影以区分底层内容
            ) {
                Column(
                    modifier =
                        modifier
                            .padding(vertical = 8.dp)
                            .width(IntrinsicSize.Max)
                            .verticalScroll(rememberScrollState()),
                    content = content,
                )
            }
        }
        val opaqueScheme = LocalOpaqueColorScheme.current
        if (opaqueScheme != null) {
            CompositionLocalProvider(LocalGlobalWallpaperActive provides false) {
                MaterialTheme(colorScheme = opaqueScheme, content = renderMenuSurface)
            }
        } else {
            renderMenuSurface()
        }
    }
}

/** 一次可撤销操作：条还在时持有对应变更集和当时的说明。 */
data class UndoPrompt(
    val csId: String,
    val seq: Long,
    val text: String,
)

/** 空状态：图标圆底 + 标题 +（可选）说明与操作按钮；出现/消失由调用方用 AnimatedVisibility 包裹。 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    icon: ImageVector = Icons.Rounded.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null,
    quaternaryLabel: String? = null,
    onQuaternary: (() -> Unit)? = null,
    actionModifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (hint != null) {
            Spacer(Modifier.height(4.dp))
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            if (secondaryLabel != null && onSecondary != null) {
                // 用 primary 实心按钮：secondaryContainer 在本主题里偏棕，和整体强调色不是一家
                Button(onClick = onAction, modifier = actionModifier.heightIn(min = 48.dp)) { Text(actionLabel) }
                TextButton(onClick = onSecondary, modifier = Modifier.heightIn(min = 48.dp)) { Text(secondaryLabel) }
                if (tertiaryLabel != null && onTertiary != null) {
                    TextButton(onClick = onTertiary, modifier = Modifier.heightIn(min = 48.dp)) { Text(tertiaryLabel) }
                }
                if (quaternaryLabel != null && onQuaternary != null) {
                    TextButton(onClick = onQuaternary, modifier = Modifier.heightIn(min = 48.dp)) { Text(quaternaryLabel) }
                }
            } else {
                TextButton(onClick = onAction, modifier = actionModifier.heightIn(min = 48.dp)) { Text(actionLabel) }
            }
        }
    }
}

/** 悬浮添加键：出现 / 消失带缩放和淡入，条件渲染时不再凭空蹦出或瞬间消失。 */
@Composable
fun MintFab(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = stringResource(R.string.shortcut_add_task),
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(MintTheme.effects()) + scaleIn(initialScale = 0.6f, animationSpec = MintTheme.spec()),
        exit = fadeOut(MintTheme.fastEffects()) + scaleOut(targetScale = 0.6f, animationSpec = MintTheme.tuckExit()),
        modifier = modifier,
    ) {
        val interaction = remember { MutableInteractionSource() }
        val glassEnabled = LocalLiquidGlassEnabled.current
        val fabShape = RoundedCornerShape(16.dp)
        val scheme = MaterialTheme.colorScheme
        FloatingActionButton(
            onClick = onClick,
            modifier =
                Modifier
                    .mintPressScale(interaction, 0.96f)
                    .then(
                        if (glassEnabled) {
                            Modifier
                                .shadow(
                                    elevation = 4.dp,
                                    shape = fabShape,
                                    clip = false,
                                    ambientColor = scheme.scrim.copy(alpha = 0.18f),
                                    spotColor = scheme.scrim.copy(alpha = 0.18f),
                                ).liquidGlass(shape = fabShape, style = LiquidGlassStyle.Tinted)
                        } else {
                            Modifier
                        },
                    ),
            shape = fabShape,
            containerColor = if (glassEnabled) Color.Transparent else scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            elevation =
                if (glassEnabled) {
                    FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
                } else {
                    FloatingActionButtonDefaults.elevation(
                        defaultElevation = 3.dp,
                        pressedElevation = 3.dp,
                        focusedElevation = 3.dp,
                        hoveredElevation = 3.dp,
                    )
                },
            interactionSource = interaction,
        ) {
            Icon(Icons.Rounded.Add, description)
        }
    }
}

/**
 * 冲突卡：「时间冲突」类提示的统一形态——警示图标 + 标题 + 可点行，
 * 底色用 conflictBg，编辑页 / 待办编辑页共用同一套视觉。
 */
@Composable
fun ConflictCard(
    title: String,
    modifier: Modifier = Modifier,
    rows: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MintTheme.colors.conflictBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Warning, null, tint = MintTheme.colors.removed, modifier = Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, color = MintTheme.colors.removed, fontWeight = FontWeight.Bold)
        }
        rows()
    }
}

/**
 * 统一错误横幅：使用 `errorContainer` / `onErrorContainer` 语义色，
 * 包含警示图标、通俗中文说明、主恢复操作（如重试）及可选次级操作 / 诊断复制按钮；
 * 所有操作按钮保持 ≥48dp 最小触控高度。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MintErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    primaryActionEnabled: Boolean = true,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    secondaryActionEnabled: Boolean = true,
    onPortalSelfCheck: (() -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val hasActions =
        (primaryActionLabel != null && onPrimaryAction != null) ||
            (secondaryActionLabel != null && onSecondaryAction != null) ||
            onPortalSelfCheck != null ||
            trailingAction != null
    MintCard(
        modifier = modifier.fillMaxWidth(),
        color = scheme.errorContainer,
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = if (hasActions) 6.dp else 14.dp,
            ),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = scheme.onErrorContainer,
                    modifier = Modifier.padding(top = 1.dp).size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onErrorContainer,
                        )
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onErrorContainer,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onErrorContainer.copy(alpha = 0.85f),
                        )
                    }
                }
            }
            if (hasActions) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    if (primaryActionLabel != null && onPrimaryAction != null) {
                        TextButton(
                            onClick = onPrimaryAction,
                            enabled = primaryActionEnabled,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(primaryActionLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        TextButton(
                            onClick = onSecondaryAction,
                            enabled = secondaryActionEnabled,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(secondaryActionLabel)
                        }
                    }
                    if (onPortalSelfCheck != null) {
                        TextButton(
                            onClick = onPortalSelfCheck,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.error_banner_portal_check))
                        }
                    }
                    trailingAction?.invoke()
                }
            }
        }
    }
}

/**
 * 面板、视图模式与空状态之间的统一淡入淡出切换原语：
 * - 入场使用 [MintTheme.effects]（临界阻尼无过冲），退场使用 [MintTheme.fastEffects] 避免叠影拖尾；
 * - 可选 [animateSize] 启用 [SizeTransform]（使用 [MintTheme.spec]）平滑过渡高度变化；
 * - [LocalReduceMotion] 开启时退化为无过渡立即切换（`snap()`）。
 */
@Composable
fun <T> MintContentSwap(
    targetState: T,
    modifier: Modifier = Modifier,
    animateSize: Boolean = false,
    contentAlignment: Alignment = Alignment.TopStart,
    label: String = "mint-content-swap",
    contentKey: (targetState: T) -> Any? = { it },
    content: @Composable AnimatedContentScope.(T) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val enterSpec = MintTheme.effects<Float>()
    val exitSpec = MintTheme.fastEffects<Float>()
    val sizeSpec = MintTheme.spec<IntSize>()
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            if (reduce) {
                (EnterTransition.None togetherWith ExitTransition.None).using(null)
            } else {
                val transition = fadeIn(enterSpec) togetherWith fadeOut(exitSpec)
                if (animateSize) {
                    transition.using(SizeTransform(clip = true) { _, _ -> sizeSpec })
                } else {
                    transition.using(null)
                }
            }
        },
        contentAlignment = contentAlignment,
        label = label,
        contentKey = contentKey,
        content = content,
    )
}
