package app.goke.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.goke.R
import app.goke.data.CourseColorMode
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeContrast
import app.goke.data.ThemePaletteStyle
import app.goke.data.ThemeSource
import com.materialkolor.Contrast
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import kotlinx.coroutines.launch

/** 预设主题：薄荷为品牌主题（手写 Token），其余由种子色生成。 */
enum class Preset(
    val key: String,
    val seed: Color,
    val label: Int,
) {
    MINT("mint", Color(0xFF2E776C), R.string.preset_mint),
    PEACH("peach", Color(0xFFE8836B), R.string.preset_peach),
    LAVENDER("lavender", Color(0xFF7A6CC4), R.string.preset_lavender),
    SKY("sky", Color(0xFF4A90D9), R.string.preset_sky),
    ROSE("rose", Color(0xFFD65C7A), R.string.preset_rose),
    LEMON("lemon", Color(0xFFC9A227), R.string.preset_lemon),
    ;

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: MINT
    }
}

@Immutable
class MintColors(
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
        // 低=中性灰绿（安静），中=金（提醒），高=红（同 removed/错误族）
        priority =
            if (dark) {
                listOf(Color(0xFF93A39E), Color(0xFFE0B45C), Color(0xFFFF8F84))
            } else {
                listOf(Color(0xFF5E6F69), Color(0xFFB07F1E), Color(0xFFB23E50))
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

    /** 普通内容统一使用低层容器，主色留给选中态与操作。 */
    val card: Color
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.colorScheme.surfaceContainerLow

    /**
     * 位移、尺寸、颜色共用 M3 standard 的 spatial spring（阻尼 0.9 / 刚度 700）。
     * 旧的阻尼 0.7、低刚度会在底栏和分段上冲过再弹回。系统「移除动画」时直接切换。
     */
    @Composable
    fun <T> spec(): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()

    /**
     * 手指下的即时状态（按下回弹、勾选、选中色块）用 M3 fast spatial（阻尼 1 / 刚度 1400）：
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
    fun <T> expressivePop(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) {
            snap()
        } else {
            spring(dampingRatio = 0.78f, stiffness = 760f)
        }

    /**
     * 浮层收拢退场、气泡回缩、面板收缩（无回弹临界阻尼 / 刚度 1100）。
     */
    @Composable
    fun <T> tuckExit(): FiniteAnimationSpec<T> =
        if (LocalReduceMotion.current) {
            snap()
        } else {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1100f)
        }
}

private fun brandLight() =
    lightColorScheme(
        primary = Color(0xFF2E776C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCDEBE3),
        onPrimaryContainer = Color(0xFF1B473F),
        secondary = Color(0xFFB4694B),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFBE3D6),
        onSecondaryContainer = Color(0xFF7A4630),
        tertiary = Color(0xFF6C63B5),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE4E0F6),
        onTertiaryContainer = Color(0xFF3D3873),
        background = Color(0xFFF2F7F5),
        onBackground = Color(0xFF24312D),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF24312D),
        surfaceVariant = Color(0xFFE9F1EE),
        // 副文同时落在白卡和页面底上。#5E6F69 在 #F2F7F5 上 4.91:1，在白上 5.31:1
        onSurfaceVariant = Color(0xFF5E6F69),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF8FBFA),
        surfaceContainer = Color(0xFFEFF5F3),
        surfaceContainerHigh = Color(0xFFE6EFEC),
        surfaceContainerHighest = Color(0xFFDCE7E3),
        outline = Color(0xFF6E7F7A),
        outlineVariant = Color(0xFFE4ECE9),
        error = Color(0xFFB23E50),
        onError = Color.White,
        errorContainer = Color(0xFFFCE9E7),
        onErrorContainer = Color(0xFF7A2A22),
    )

private fun brandDark() =
    darkColorScheme(
        primary = Color(0xFF7CCDBA),
        onPrimary = Color(0xFF0B2A24),
        primaryContainer = Color(0xFF24413B),
        onPrimaryContainer = Color(0xFFBFEDE2),
        secondary = Color(0xFFB3D8CF),
        onSecondary = Color(0xFF14352F),
        secondaryContainer = Color(0xFF1E3632),
        onSecondaryContainer = Color(0xFFCDEBE3),
        tertiary = Color(0xFFC9C3F5),
        onTertiary = Color(0xFF2F2C45),
        tertiaryContainer = Color(0xFF2F2C45),
        onTertiaryContainer = Color(0xFFE4E0F6),
        background = Color(0xFF111716),
        onBackground = Color(0xFFE6EEEB),
        surface = Color(0xFF111716),
        onSurface = Color(0xFFE6EEEB),
        surfaceVariant = Color(0xFF2A3431),
        onSurfaceVariant = Color(0xFF93A39E),
        surfaceContainerLowest = Color(0xFF0C1110),
        surfaceContainerLow = Color(0xFF19201E),
        surfaceContainer = Color(0xFF1E2624),
        surfaceContainerHigh = Color(0xFF26302D),
        surfaceContainerHighest = Color(0xFF2F3A37),
        outline = Color(0xFF6C7C77),
        outlineVariant = Color(0xFF2A3431),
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

/** 非 Composable 入口：供桌面小组件与后台通知复用与 App 一致的色彩解析。 */
fun resolveColorScheme(
    ctx: Context,
    settings: Settings,
    dark: Boolean,
): ColorScheme {
    val style = settings.paletteStyle.toKolor()
    val contrast = settings.contrastLevel.toKolor()
    val spec = ColorSpec.SpecVersion.SPEC_2021
    val raw =
        when {
            settings.themeSource == ThemeSource.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (settings.paletteStyle == ThemePaletteStyle.TONAL_SPOT &&
                    settings.contrastLevel == ThemeContrast.DEFAULT
                ) {
                    if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
                } else {
                    val seedInt =
                        runCatching {
                            ContextCompat.getColor(ctx, android.R.color.system_accent1_500)
                        }.getOrDefault(Preset.MINT.seed.toArgb())
                    dynamicColorScheme(
                        seedColor = Color(seedInt),
                        isDark = dark,
                        isAmoled = settings.amoledBlack,
                        style = style,
                        contrastLevel = contrast.value,
                        specVersion = spec,
                    )
                }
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

            settings.themeSource == ThemeSource.PRESET && Preset.of(settings.preset) != Preset.MINT -> {
                dynamicColorScheme(
                    seedColor = Preset.of(settings.preset).seed,
                    isDark = dark,
                    isAmoled = settings.amoledBlack,
                    style = style,
                    contrastLevel = contrast.value,
                    specVersion = spec,
                )
            }

            else -> {
                if (dark) brandDark() else brandLight()
            }
        }
    return if (dark && settings.amoledBlack) raw.applyAmoled() else raw
}

/** 解析最终配色：动态取色（Android 12+）→ 预设 → 自定义种子色；动态取色不可用时回退薄荷。 */
@Composable
fun resolveColorScheme(
    settings: Settings,
    dark: Boolean,
): ColorScheme {
    val ctx = LocalContext.current
    return remember(
        settings.themeSource,
        settings.preset,
        settings.seedColor,
        settings.paletteStyle,
        settings.contrastLevel,
        settings.amoledBlack,
        settings.expressiveColorSpec,
        dark,
    ) {
        resolveColorScheme(ctx, settings, dark)
    }
}

@Composable
fun GokeTheme(
    settings: Settings,
    transparentBackground: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark =
        when (settings.darkMode) {
            DarkMode.SYSTEM -> isSystemInDarkTheme()
            DarkMode.LIGHT -> false
            DarkMode.DARK -> true
        }
    // 首帧就按系统「移除动画」开关定调，回前台再重读一次（ValueAnimator.areAnimatorsEnabled 覆盖缩放为 0 之外的情况）
    var reduce by remember { mutableStateOf(runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        reduce = runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
    }
    val scheme = resolveColorScheme(settings, dark)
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
    val colors = remember(dark, scheme, settings.courseColorMode) { mintColors(dark, scheme, settings.courseColorMode) }
    CompositionLocalProvider(
        LocalMintColors provides colors,
        LocalReduceMotion provides reduce,
        LocalThemeScope provides themeScope,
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
