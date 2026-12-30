package app.goke.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.goke.R
import app.goke.data.CourseColorMode
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeContrast
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import app.goke.ui.components.LocalInBottomSheet
import com.materialkolor.Contrast
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import kotlinx.coroutines.launch
import android.graphics.Color as AndroidColor

/** 默认蓝色主题种子（系统动态取色不可用时自动回退）。 */
val DefaultBlueSeed = Color(0xFF2B6CB0)

@Immutable
data class MintColors(
    val courseBg: List<Color>,
    val courseFg: List<Color>,
    val added: Color,
    val modified: Color,
    val onModified: Color,
    val removed: Color,
    val conflictBg: Color,
    val success: Color,
    /** 优先级语义色 [低, 中, 高]；旗子、圈粗、菜单、chip 同源取色。 */
    val priority: List<Color>,
    /** 课表卡片便签式待办提醒（底色 / 描边 / 深字）。 */
    val stickyBg: Color,
    val stickyBorder: Color,
    val stickyFg: Color,
    val dark: Boolean,
) {
    fun bg(i: Int) = courseBg[((i % 8) + 8) % 8]

    fun fg(i: Int) = courseFg[((i % 8) + 8) % 8]

    fun resolveBg(
        colorIndex: Int,
        customColor: Int? = null,
    ): Color = customColor?.let { resolveCustomCourseColors(it, dark).first } ?: bg(colorIndex)

    fun resolveFg(
        colorIndex: Int,
        customColor: Int? = null,
    ): Color = customColor?.let { resolveCustomCourseColors(it, dark).second } ?: fg(colorIndex)
}

/** 扩展课程色预设（不透明 ARGB），供自定义取色器一键选用。 */
val ExtendedCourseColorPresets: List<Int> =
    listOf(
        0xFFE55353.toInt(), // 珊瑚红
        0xFFE87A3E.toInt(), // 橘橙
        0xFFD99B26.toInt(), // 琥珀黄
        0xFF7CB342.toInt(), // 青柠绿
        0xFF2E9E6B.toInt(), // 翡翠绿
        0xFF1E9B9B.toInt(), // 苍青
        0xFF2B8CBE.toInt(), // 天蓝
        0xFF3B6FD8.toInt(), // 钴蓝
        0xFF635AD9.toInt(), // 靛紫
        0xFF9354C9.toInt(), // 紫罗兰
        0xFFC94F92.toInt(), // 梅红
        0xFF607385.toInt(), // 岩灰蓝
    )

/**
 * 由自定义 ARGB 色推导深/浅模式下与植物色板视觉和谐的 (bg, fg) 对，
 * 强制不透明 alpha=0xFF，并保证前景色相对背景色至少满足 WCAG AA 4.5:1 对比度。
 */
fun resolveCustomCourseColors(
    customColor: Int,
    dark: Boolean,
): Pair<Color, Color> {
    val opaque = customColor or 0xFF000000.toInt()
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(opaque, hsl)
    val hue = hsl[0]
    val sat = hsl[1]
    val light = hsl[2]
    val achromatic = sat < 0.08f

    val bgSat = if (achromatic) sat * 0.5f else (sat * 0.55f).coerceIn(if (dark) 0.24f else 0.22f, if (dark) 0.50f else 0.52f)
    val bgLight =
        if (dark) {
            (0.22f + light * 0.06f).coerceIn(0.22f, 0.28f)
        } else {
            (0.84f + light * 0.07f).coerceIn(0.84f, 0.91f)
        }
    val bgInt = ColorUtils.HSLToColor(floatArrayOf(hue, bgSat, bgLight)) or 0xFF000000.toInt()

    val fgSat = if (achromatic) sat * 0.4f else (sat * 0.72f).coerceIn(if (dark) 0.32f else 0.28f, if (dark) 0.68f else 0.58f)
    var fgLight = if (dark) 0.82f else 0.30f
    var fgInt = ColorUtils.HSLToColor(floatArrayOf(hue, fgSat, fgLight)) or 0xFF000000.toInt()
    while (ColorUtils.calculateContrast(fgInt, bgInt) < 4.5) {
        if (dark) {
            if (fgLight >= 0.97f) break
            fgLight = (fgLight + 0.03f).coerceAtMost(0.97f)
        } else {
            if (fgLight <= 0.05f) break
            fgLight = (fgLight - 0.03f).coerceAtLeast(0.05f)
        }
        fgInt = ColorUtils.HSLToColor(floatArrayOf(hue, fgSat, fgLight)) or 0xFF000000.toInt()
    }
    if (ColorUtils.calculateContrast(fgInt, bgInt) < 4.5) {
        val fallbackLight = 0xFFF5F7FA.toInt()
        val fallbackDark = 0xFF14181C.toInt()
        fgInt =
            if (ColorUtils.calculateContrast(fallbackLight, bgInt) >= ColorUtils.calculateContrast(fallbackDark, bgInt)) {
                fallbackLight
            } else {
                fallbackDark
            }
    }
    return Color(bgInt) to Color(fgInt)
}

private val LightCourse =
    listOf(
        0xFFD9E8EF to 0xFF3B6173,
        0xFFBFDCD5 to 0xFF2C5B53,
        0xFFDAD8EE to 0xFF4F4D7C,
        0xFFF3EBCF to 0xFF75662F,
        0xFFF7DFD2 to 0xFF85503A,
        0xFFDFE8DA to 0xFF4B5F49,
        0xFFF4D9E0 to 0xFF83465A,
        0xFFD2D8EA to 0xFF454F7A,
    )
private val DarkCourse =
    listOf(
        0xFF2B4350 to 0xFFBFE0F0,
        0xFF24463F to 0xFFB2E3D8,
        0xFF38355A to 0xFFD3D0F5,
        0xFF4A4224 to 0xFFF0E5B6,
        0xFF503629 to 0xFFF5D2BF,
        0xFF33442F to 0xFFCFE5C8,
        0xFF56323E to 0xFFF4CBD7,
        0xFF303A5E to 0xFFC9D3F5,
    )

@Immutable
data class ThemeScope(
    val shell: Boolean = true,
    val campus: Boolean = true,
    val courseColorMode: CourseColorMode = CourseColorMode.PLANT_CLASSIC,
    val widgets: Boolean = false,
)

fun mintColors(
    dark: Boolean,
    scheme: ColorScheme? = null,
    mode: CourseColorMode = CourseColorMode.PLANT_CLASSIC,
): MintColors {
    val base = if (dark) DarkCourse else LightCourse
    val (courseBg, courseFg) =
        when {
            scheme == null || mode == CourseColorMode.PLANT_CLASSIC -> {
                base.map { Color(it.first) } to base.map { Color(it.second) }
            }

            mode == CourseColorMode.THEME_HARMONIZED -> {
                base.map { lerp(Color(it.first), scheme.primaryContainer, 0.15f) } to
                    base.map { lerp(Color(it.second), scheme.primary, 0.15f) }
            }

            else -> {
                val bgPairs =
                    listOf(
                        scheme.primaryContainer,
                        scheme.secondaryContainer,
                        scheme.tertiaryContainer,
                        lerp(scheme.primaryContainer, scheme.secondaryContainer, 0.45f),
                        lerp(scheme.secondaryContainer, scheme.tertiaryContainer, 0.45f),
                        lerp(scheme.tertiaryContainer, scheme.primaryContainer, 0.45f),
                        lerp(scheme.primaryContainer, scheme.surfaceContainerHighest, 0.35f),
                        lerp(scheme.tertiaryContainer, scheme.surfaceContainerHighest, 0.35f),
                    )
                val fgPairs =
                    listOf(
                        scheme.onPrimaryContainer,
                        scheme.onSecondaryContainer,
                        scheme.onTertiaryContainer,
                        lerp(scheme.onPrimaryContainer, scheme.onSecondaryContainer, 0.45f),
                        lerp(scheme.onSecondaryContainer, scheme.onTertiaryContainer, 0.45f),
                        lerp(scheme.onTertiaryContainer, scheme.onPrimaryContainer, 0.45f),
                        lerp(scheme.onPrimaryContainer, scheme.onSurface, 0.25f),
                        lerp(scheme.onTertiaryContainer, scheme.onSurface, 0.25f),
                    )
                bgPairs to fgPairs
            }
        }
    return MintColors(
        courseBg = courseBg,
        courseFg = courseFg,
        added = Color(0xFF46A171),
        modified = Color(0xFFD5A03B),
        onModified = if (dark) Color(0xFFF1CF8A) else Color(0xFF9A6B12),
        removed = if (dark) Color(0xFFE56458) else Color(0xFFB23E50),
        conflictBg = if (dark) Color(0xFF4A2A27) else Color(0xFFFCE9E7),
        success = Color(0xFF46A171),
        // 低=中性冷灰（安静），中=金（提醒），高=红（同 removed/错误族）
        priority =
            if (dark) {
                listOf(Color(0xFF98A1AE), Color(0xFFE0B45C), Color(0xFFFF8F84))
            } else {
                listOf(Color(0xFF55606E), Color(0xFFB07F1E), Color(0xFFB23E50))
            },
        stickyBg = if (dark) Color(0xFFF6CF65) else Color(0xFFFFF0A8),
        stickyBorder = if (dark) Color(0xFFD9A734) else Color(0xFFE6C64C),
        stickyFg = if (dark) Color(0xFF3B2804) else Color(0xFF4A3404),
        dark = dark,
    )
}

/** 优先级（0..3）取语义色；0 档无色返回 null。 */
fun MintColors.priorityColor(priority: Int): Color? =
    when (priority) {
        0 -> null
        1 -> this.priority[0]
        2 -> this.priority[1]
        else -> this.priority[2]
    }

val LocalMintColors = compositionLocalOf { mintColors(false) }
val LocalReduceMotion = compositionLocalOf { false }
val LocalPowerSaveMode = compositionLocalOf { false }
val LocalLiquidGlassEnabled = compositionLocalOf { true }

/** 是否在其他页面同步启用自定义背景（磨砂）与组件半透明。 */
val LocalGlobalWallpaperActive = compositionLocalOf { false }
val LocalOpaqueColorScheme = compositionLocalOf<ColorScheme?> { null }

/** 其他页面在启用全局磨砂背景时的默认卡片/列表不透明度。 */
val LocalGlobalWallpaperCardOpacity = compositionLocalOf { 0.32f }

/** 前景浮层（底栏/抽屉/横幅/玻璃卡片）实时磨砂模糊半径（dp）。 */
val LocalForegroundBlurDp = compositionLocalOf { 18f }
val LocalThemeScope = compositionLocalOf { ThemeScope() }

/**
 * 只画键盘/无障碍焦点环。按下和悬停不铺底色：手机上的按下反馈交给缩放和触感。
 */
private class FocusRingIndication(
    private val color: Color,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): Modifier.Node = FocusRingNode(interactionSource, color)

    override fun equals(other: Any?) = other is FocusRingIndication && other.color == color

    override fun hashCode() = color.hashCode()
}

private class FocusRingNode(
    private val interactionSource: InteractionSource,
    private val color: Color,
) : Modifier.Node(),
    DrawModifierNode {
    private var focused by mutableStateOf(false)

    override fun onAttach() {
        coroutineScope.launch {
            val active = mutableListOf<FocusInteraction.Focus>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> active.add(interaction)
                    is FocusInteraction.Unfocus -> active.remove(interaction.focus)
                }
                val now = active.isNotEmpty()
                if (now != focused) {
                    focused = now
                    invalidateDraw()
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val stroke = 2.dp.toPx()
        val inset = stroke / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(12.dp.toPx()),
            style = Stroke(width = stroke),
        )
    }
}

object MintTheme {
    val colors: MintColors
        @Composable @ReadOnlyComposable
        get() = LocalMintColors.current

    /** 普通内容在主画布使用低层容器，在底部抽屉内自动步进至高层容器以保持无阴影色阶分层；主色留给选中态与操作。 */
    val card: Color
        @Composable @ReadOnlyComposable
        get() =
            if (LocalInBottomSheet.current) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }

    /**
     * 位移、尺寸、旋转与缩放共用 M3 standard 的 spatial spring（阻尼 0.9 / 刚度 700）。
     * 旧的阻尼 0.7、低刚度会在底栏和分段上冲过再弹回。颜色与透明度过渡请改用 [effects] / [fastEffects]；系统「移除动画」时直接切换。
     */
    @Composable
    fun <T> spec(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()

    /**
     * 手指下的即时状态（按下回弹、勾选缩放、预测性返回取消）用 M3 fast spatial（阻尼 1 / 刚度 1400）：
     * 帧数约为 standard 的一半，没有回弹尾巴——反馈跟手，也不给每帧重组留时间。
     */
    @Composable
    fun <T> press(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.fastSpatialSpec()

    /**
     * 颜色、透明度、背景染色等非位移过渡用 M3 default effects（临界阻尼 1.0 / 刚度 1600，零过冲）。
     */
    @Composable
    fun <T> effects(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

    /**
     * 悬停文字色、浮层淡入淡出、列表与分段标签着色用 M3 fast effects（临界阻尼 1.0 / 刚度 3800）。
     */
    @Composable
    fun <T> fastEffects(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.fastEffectsSpec()

    /**
     * 浮层绽放、气泡升起、勾选弹出等轻盈前景强调（阻尼 0.78 / 刚度 760）。
     */
    @Composable
    fun <T> expressivePop(): FiniteAnimationSpec<T> = expressivePopSpec(LocalReduceMotion.current)

    /**
     * 浮层收拢退场、气泡回缩、面板收缩（无回弹临界阻尼 / 刚度 1100）。
     */
    @Composable
    fun <T> tuckExit(): FiniteAnimationSpec<T> = tuckExitSpec(LocalReduceMotion.current)

    /**
     * 网格重排、轨道展开与容器尺寸缓动（阻尼 0.85 / 中低刚度）。
     */
    @Composable
    fun <T> layoutSettle(): FiniteAnimationSpec<T> = layoutSettleSpec(LocalReduceMotion.current)

    /**
     * 非 `@Composable` 即时回弹弹簧（临界阻尼 1.0 / 刚度 1400），供 `Animatable`、预测性返回取消与 `Modifier.Node` 使用。
     */
    fun <T> pressSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 1400f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 非 `@Composable` 轻盈前景强调弹簧（阻尼 0.78 / 刚度 760），供浮层与胶囊 `Animatable` 使用。
     */
    fun <T> expressivePopSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.78f,
                stiffness = 760f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 非 `@Composable` 利落收起弹簧（临界阻尼 1.0 / 刚度 1100），供抽屉、弹窗与浮层退场使用。
     */
    fun <T> tuckExitSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 1100f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 二级页压栈 / 弹栈与全屏子视图滑入滑出（临界阻尼 1.0 / 刚度 750）。
     */
    fun <T> routeSettleSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 750f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 模态弹窗与底部抽屉入场（高阻尼 0.92 / 刚度 640，稳重不晃动）。
     */
    fun <T> overlayEnterSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.92f,
                stiffness = 640f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 拖拽释放归位、指示条滑移与周次滑块吸附（阻尼 0.85 / 刚度 750）。
     */
    fun <T> gestureSettleSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.85f,
                stiffness = 750f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 液态滑动透镜与边缘橡皮筋回弹（阻尼 0.76 / 刚度 480）。
     */
    fun <T> liquidGlideSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.76f,
                stiffness = 480f,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 网格重排、轨道展开与标签居中滚动（阻尼 0.85 / 中低刚度）。
     */
    fun <T> layoutSettleSpec(
        reduceMotion: Boolean,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> =
        if (reduceMotion) {
            snap()
        } else {
            spring(
                dampingRatio = 0.85f,
                stiffness = Spring.StiffnessMediumLow,
                visibilityThreshold = visibilityThreshold,
            )
        }

    /**
     * 勾选完成瞬间的粒子绽放节奏（360ms FastOutSlowIn）。
     */
    fun burstSpec(reduceMotion: Boolean): FiniteAnimationSpec<Float> =
        if (reduceMotion) {
            snap()
        } else {
            tween(durationMillis = 360, easing = FastOutSlowInEasing)
        }

    /**
     * 图片缩放平移等惯性滑动衰减（摩擦系数 1.8f）。
     */
    fun <T> panDecaySpec(): DecayAnimationSpec<T> = exponentialDecay(frictionMultiplier = 1.8f)
}

private fun defaultBlueLight() =
    lightColorScheme(
        primary = Color(0xFF2B6CB0),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD6E4F5),
        onPrimaryContainer = Color(0xFF0F3258),
        secondary = Color(0xFF4F6378),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD8E4F0),
        onSecondaryContainer = Color(0xFF1C2E40),
        tertiary = Color(0xFF5D5FA3),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE2E3F8),
        onTertiaryContainer = Color(0xFF242657),
        background = Color(0xFFF5F7FA),
        onBackground = Color(0xFF181C22),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF181C22),
        surfaceVariant = Color(0xFFE6EBF1),
        onSurfaceVariant = Color(0xFF55606E),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF8FAFC),
        surfaceContainer = Color(0xFFEFF3F7),
        surfaceContainerHigh = Color(0xFFE7ECF2),
        surfaceContainerHighest = Color(0xFFDEE5ED),
        outline = Color(0xFF6E7987),
        outlineVariant = Color(0xFFDDE3EA),
        error = Color(0xFFB23E50),
        onError = Color.White,
        errorContainer = Color(0xFFFCE9E7),
        onErrorContainer = Color(0xFF7A2A22),
    )

private fun defaultBlueDark() =
    darkColorScheme(
        primary = Color(0xFF8FB8EE),
        onPrimary = Color(0xFF0A294A),
        primaryContainer = Color(0xFF1E3E66),
        onPrimaryContainer = Color(0xFFD6E6FB),
        secondary = Color(0xFFAEC2DA),
        onSecondary = Color(0xFF1B2D40),
        secondaryContainer = Color(0xFF2A3B4D),
        onSecondaryContainer = Color(0xFFD8E6F5),
        tertiary = Color(0xFFC0C2F2),
        onTertiary = Color(0xFF272852),
        tertiaryContainer = Color(0xFF383A63),
        onTertiaryContainer = Color(0xFFE2E3F8),
        background = Color(0xFF111317),
        onBackground = Color(0xFFE6EAF0),
        surface = Color(0xFF111317),
        onSurface = Color(0xFFE6EAF0),
        surfaceVariant = Color(0xFF272B33),
        onSurfaceVariant = Color(0xFF98A1AE),
        surfaceContainerLowest = Color(0xFF0C0E11),
        surfaceContainerLow = Color(0xFF181B20),
        surfaceContainer = Color(0xFF1D2026),
        surfaceContainerHigh = Color(0xFF252930),
        surfaceContainerHighest = Color(0xFF2E333C),
        outline = Color(0xFF6F7885),
        outlineVariant = Color(0xFF2A2F38),
        error = Color(0xFFFF8F84),
        onError = Color(0xFF3B0A06),
        errorContainer = Color(0xFF4A2A27),
        onErrorContainer = Color(0xFFFCE9E7),
    )

val MintShapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

private val MintTypography =
    Typography().let { t ->
        t.copy(
            headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = 0.sp),
            titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp),
            titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
            bodyLarge = t.bodyLarge.copy(letterSpacing = 0.sp),
            bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, letterSpacing = 0.sp),
            bodySmall = t.bodySmall.copy(letterSpacing = 0.sp),
            labelLarge = t.labelLarge.copy(letterSpacing = 0.sp),
            labelMedium = t.labelMedium.copy(letterSpacing = 0.sp),
            labelSmall = t.labelSmall.copy(letterSpacing = 0.sp),
        )
    }

private fun ThemePaletteStyle.toKolor(): PaletteStyle =
    when (this) {
        ThemePaletteStyle.EXPRESSIVE -> PaletteStyle.Expressive
        ThemePaletteStyle.TONAL_SPOT -> PaletteStyle.TonalSpot
        ThemePaletteStyle.VIBRANT -> PaletteStyle.Vibrant
        ThemePaletteStyle.NEUTRAL -> PaletteStyle.Neutral
        ThemePaletteStyle.MONOCHROME -> PaletteStyle.Monochrome
        ThemePaletteStyle.FIDELITY -> PaletteStyle.Fidelity
    }

private fun ThemeContrast.toKolor(): Contrast =
    when (this) {
        ThemeContrast.REDUCED -> Contrast.Reduced
        ThemeContrast.DEFAULT -> Contrast.Default
        ThemeContrast.MEDIUM -> Contrast.Medium
        ThemeContrast.HIGH -> Contrast.High
    }

private fun ColorScheme.applyAmoled(): ColorScheme =
    copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = lerp(Color(0xFF121212), surfaceContainerLow, 0.20f),
        surfaceContainer = lerp(Color(0xFF181818), surfaceContainer, 0.20f),
        surfaceContainerHigh = lerp(Color(0xFF202020), surfaceContainerHigh, 0.20f),
        surfaceContainerHighest = lerp(Color(0xFF292929), surfaceContainerHighest, 0.20f),
    )

/**
 * 非 Composable 入口：供桌面小组件与后台通知复用与 App 一致的色彩解析。
 *
 * 取色优先级（`ThemeSource.DYNAMIC` 时）：
 * - [preferSystemDynamic] 为 `false`（应用内默认）：优先从自定义背景提取莫奈种子色，未设置时回退系统动态取色（Android 12+）或默认蓝色；
 * - [preferSystemDynamic] 为 `true`（桌面小组件）：始终从系统壁纸动态取色（Android 12+），不受应用内自定义背景影响。
 */
fun resolveColorScheme(
    ctx: Context,
    settings: Settings,
    dark: Boolean,
    preferSystemDynamic: Boolean = false,
): ColorScheme {
    val style = settings.paletteStyle.toKolor()
    val contrast = settings.contrastLevel.toKolor()
    val spec = ColorSpec.SpecVersion.SPEC_2021
    val useCustomWallpaperSeed =
        settings.themeSource == ThemeSource.DYNAMIC &&
            !preferSystemDynamic &&
            settings.timetableCardStyle.hasWallpaper &&
            settings.wallpaperSeedColor != 0
    val raw =
        when {
            useCustomWallpaperSeed -> {
                dynamicColorScheme(
                    seedColor = Color(settings.wallpaperSeedColor),
                    isDark = dark,
                    isAmoled = settings.amoledBlack,
                    style = style,
                    contrastLevel = contrast.value,
                    specVersion = spec,
                )
            }

            settings.themeSource == ThemeSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val seedInt =
                    runCatching {
                        ctx.getColor(android.R.color.system_accent1_500)
                    }.getOrDefault(DefaultBlueSeed.toArgb())
                dynamicColorScheme(
                    seedColor = Color(seedInt),
                    isDark = dark,
                    isAmoled = settings.amoledBlack,
                    style = style,
                    contrastLevel = contrast.value,
                    specVersion = spec,
                )
            }

            settings.themeSource == ThemeSource.CUSTOM -> {
                dynamicColorScheme(
                    seedColor = Color(settings.seedColor),
                    isDark = dark,
                    isAmoled = settings.amoledBlack,
                    style = style,
                    contrastLevel = contrast.value,
                    specVersion = spec,
                )
            }

            else -> {
                if (dark) defaultBlueDark() else defaultBlueLight()
            }
        }
    return if (dark && settings.amoledBlack) raw.applyAmoled() else raw
}

/** 解析最终配色：应用内优先自定义背景莫奈取色，无自定义背景时回退系统动态取色（Android 12+）→ 默认蓝色 / 自定义种子色。 */
@Composable
fun resolveColorScheme(
    settings: Settings,
    dark: Boolean,
    preferSystemDynamic: Boolean = false,
): ColorScheme {
    val ctx = LocalContext.current
    return remember(
        settings.themeSource,
        settings.seedColor,
        settings.wallpaperSeedColor,
        settings.timetableCardStyle.wallpaperUpdatedAt,
        settings.paletteStyle,
        settings.contrastLevel,
        settings.amoledBlack,
        settings.expressiveColorSpec,
        preferSystemDynamic,
        dark,
    ) {
        resolveColorScheme(ctx, settings, dark, preferSystemDynamic)
    }
}

internal fun isPowerSaveModeActive(context: Context): Boolean =
    runCatching {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }.getOrDefault(false)

@Composable
fun GokeTheme(
    settings: Settings,
    transparentBackground: Boolean = false,
    allowGlobalWallpaper: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark =
        when (settings.darkMode) {
            DarkMode.SYSTEM -> isSystemInDarkTheme()
            DarkMode.LIGHT -> false
            DarkMode.DARK -> true
        }
    val ctx = LocalContext.current
    // 首帧就按系统「移除动画」与省电模式开关定调，回前台或系统省电模式变更时同步更新
    var reduce by remember { mutableStateOf(runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)) }
    var powerSaveMode by remember(ctx) { mutableStateOf(isPowerSaveModeActive(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        reduce = runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
        powerSaveMode = isPowerSaveModeActive(ctx)
    }
    DisposableEffect(ctx) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                        powerSaveMode = isPowerSaveModeActive(ctx)
                    }
                }
            }
        val registered =
            runCatching {
                ContextCompat.registerReceiver(
                    ctx,
                    receiver,
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                true
            }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { ctx.unregisterReceiver(receiver) }
            }
        }
    }
    val baseScheme = resolveColorScheme(settings, dark)
    val globalWallpaper = allowGlobalWallpaper && !transparentBackground && settings.wallpaperAllScreens && settings.timetableCardStyle.hasWallpaper
    val cardOpacity = settings.otherCardOpacity.coerceIn(Settings.MIN_OTHER_CARD_OPACITY, Settings.MAX_OTHER_CARD_OPACITY)
    val scheme =
        if (globalWallpaper && !transparentBackground) {
            val frostedBase =
                if (dark) {
                    lerp(baseScheme.surfaceContainerHigh, baseScheme.onSurface, 0.14f)
                } else {
                    baseScheme.surfaceContainerLowest
                }
            baseScheme.copy(
                surfaceContainerLowest =
                    frostedBase.copy(
                        alpha = (cardOpacity * 0.85f).coerceIn(Settings.MIN_SURFACE_CONTAINER_LOWEST_ALPHA, Settings.MAX_OTHER_CARD_OPACITY),
                    ),
                surfaceContainerLow = frostedBase.copy(alpha = cardOpacity),
                surfaceContainer = frostedBase.copy(alpha = (cardOpacity + 0.04f).coerceAtMost(0.95f)),
                surfaceContainerHigh = frostedBase.copy(alpha = (cardOpacity + 0.08f).coerceAtMost(0.95f)),
                surfaceContainerHighest = frostedBase.copy(alpha = (cardOpacity + 0.12f).coerceAtMost(0.95f)),
            )
        } else {
            baseScheme
        }
    val themeScope =
        remember(
            settings.themeScopeShell,
            settings.themeScopeCampus,
            settings.courseColorMode,
            settings.themeScopeWidgets,
        ) {
            ThemeScope(
                shell = settings.themeScopeShell,
                campus = settings.themeScopeCampus,
                courseColorMode = settings.courseColorMode,
                widgets = settings.themeScopeWidgets,
            )
        }
    // 按下不闪浅底。焦点环用主题色，键盘和 TalkBack 仍能看见当前位置。
    // MintColors 是 4 个列表 + 20 个 Color 的对象：按明暗/策略 remember，主题重组不再每次重建
    val baseColors = remember(dark, baseScheme, settings.courseColorMode) { mintColors(dark, baseScheme, settings.courseColorMode) }
    val colors =
        remember(baseColors, globalWallpaper, cardOpacity) {
            if (globalWallpaper) {
                baseColors.copy(
                    conflictBg = baseColors.conflictBg.copy(alpha = (cardOpacity + 0.16f).coerceAtMost(0.90f)),
                )
            } else {
                baseColors
            }
        }
    CompositionLocalProvider(
        LocalMintColors provides colors,
        LocalReduceMotion provides reduce,
        LocalPowerSaveMode provides powerSaveMode,
        LocalLiquidGlassEnabled provides (settings.liquidGlass && !reduce && !powerSaveMode),
        LocalGlobalWallpaperActive provides globalWallpaper,
        LocalGlobalWallpaperCardOpacity provides cardOpacity,
        LocalForegroundBlurDp provides settings.foregroundBlurDp.coerceIn(0f, 36f),
        LocalThemeScope provides themeScope,
        LocalOpaqueColorScheme provides baseScheme,
    ) {
        MaterialTheme(colorScheme = scheme, motionScheme = MotionScheme.standard(), shapes = MintShapes, typography = MintTypography) {
            CompositionLocalProvider(LocalIndication provides remember(scheme.primary) { FocusRingIndication(scheme.primary) }) {
                // 提供默认内容色：没有 Surface 包裹时文字会是黑色，深色模式下看不见；悬浮覆盖层需透出底层桌面
                androidx.compose.material3.Surface(
                    color = if (transparentBackground) Color.Transparent else MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    content = content,
                )
            }
        }
    }
}

/** 系统栏图标明暗跟随应用内深色模式设置（而非系统 uiMode），否则强制深色时图标不可见。 */
@Composable
fun ComponentActivity.SyncSystemBarsEffect(darkMode: DarkMode) {
    val dark =
        when (darkMode) {
            DarkMode.SYSTEM -> isSystemInDarkTheme()
            DarkMode.LIGHT -> false
            DarkMode.DARK -> true
        }
    LaunchedEffect(dark) {
        val style =
            if (dark) {
                SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            } else {
                SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}
