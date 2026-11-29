package app.goke.ui.components

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.data.TimetableCardColorMode
import app.goke.data.TimetableCardStyle
import app.goke.ui.theme.MintColors
import app.goke.ui.theme.autoContrastOnColor

/** 课表卡片水平外留白（列内左右各留一份，不改变 7 列总宽）。 */
fun TimetableCardStyle.outerInset(): Dp = cardInsetDp.coerceIn(TimetableCardStyle.MIN_CARD_INSET_DP, TimetableCardStyle.MAX_CARD_INSET_DP).dp

/** 课表卡片垂直外留白（节次上下各留一份）；默认 1.5dp 对应 2.0dp，与原生 STANDARD 一致。 */
fun TimetableCardStyle.verticalInset(): Dp {
    val clamped = cardInsetDp.coerceIn(TimetableCardStyle.MIN_CARD_INSET_DP, TimetableCardStyle.MAX_CARD_INSET_DP)
    return if (clamped <= 0.05f) 0.dp else (clamped + 0.5f).coerceAtMost(TimetableCardStyle.MAX_CARD_INSET_DP).dp
}

/**
 * 约束课表卡片实际圆角不超过 `blockHeight / 2`（以及可选的 `blockWidth / 2`），
 * 防止单节短卡被裁成胶囊而遮挡正文。
 */
fun TimetableCardStyle.effectiveCornerRadius(
    blockHeight: Dp,
    blockWidth: Dp = Dp.Unspecified,
): Dp {
    val requested = cornerRadiusDp.coerceAtLeast(0f).dp
    if (blockHeight <= 0.dp) return 0.dp
    var cap = blockHeight / 2f
    if (blockWidth != Dp.Unspecified && blockWidth > 0.dp) {
        cap = minOf(cap, blockWidth / 2f)
    }
    return minOf(requested, cap)
}

@Immutable
data class TimetableCardTextStyles(
    val title: TextStyle,
    val roomWide: TextStyle,
    val roomNarrow: TextStyle,
    val taskTime: TextStyle,
)

/** 按连续字号缩放因子生成课表卡片字阶；默认 `fontScale = 1.0f` 与原生字阶完全一致。 */
fun TimetableCardStyle.resolveTextStyles(labelSmall: TextStyle): TimetableCardTextStyles {
    val scale = fontScale.coerceIn(TimetableCardStyle.MIN_FONT_SCALE, TimetableCardStyle.MAX_FONT_SCALE)
    return TimetableCardTextStyles(
        title = labelSmall.copy(fontSize = (11f * scale).sp, lineHeight = (13f * scale).sp, letterSpacing = 0.sp),
        roomWide = labelSmall.copy(fontSize = (10.5f * scale).sp, lineHeight = (12f * scale).sp, letterSpacing = 0.sp),
        roomNarrow = labelSmall.copy(fontSize = (10f * scale).sp, lineHeight = (12f * scale).sp, letterSpacing = 0.sp),
        taskTime = labelSmall.copy(fontSize = (10f * scale).sp, lineHeight = (12f * scale).sp, fontFeatureSettings = "tnum"),
    )
}

@Immutable
data class ResolvedCourseCardPalette(
    val activeBg: Color,
    val gradientEndBg: Color?,
    val activeFg: Color,
    val bgAlpha: Float,
    val borderWidth: Dp?,
    val borderColor: Color?,
)

/**
 * 按当前主题深浅模式与用户自定义样式解析单张课表卡片的底色、渐变、前景字色与边框。
 * 所有颜色均来自 [MintColors]、[ColorScheme] 与 [autoContrastOnColor]，保证深浅双模式可读对比度。
 */
fun resolveCourseCardPalette(
    style: TimetableCardStyle,
    colorIndex: Int,
    colors: MintColors,
    scheme: ColorScheme,
): ResolvedCourseCardPalette {
    val courseBg = colors.bg(colorIndex)
    val courseFg = colors.fg(colorIndex)
    val activeBg: Color
    val gradientEndBg: Color?
    val baseFg: Color

    when (style.colorMode) {
        TimetableCardColorMode.FOLLOW_COURSE -> {
            activeBg = courseBg
            gradientEndBg = null
            baseFg = courseFg
        }

        TimetableCardColorMode.GRADIENT -> {
            if (colors.dark) {
                activeBg = lerp(courseBg, courseFg, 0.22f)
                gradientEndBg = lerp(courseBg, scheme.surface, 0.30f)
                baseFg = courseFg
            } else {
                activeBg = lerp(courseBg, scheme.surface, 0.14f)
                gradientEndBg = lerp(courseBg, courseFg, 0.24f)
                baseFg = lerp(courseFg, scheme.onSurface, 0.12f)
            }
        }

        TimetableCardColorMode.UNIFIED_COLOR -> {
            val base = Color(style.unifiedColorArgb)
            activeBg = base
            gradientEndBg = null
            baseFg = autoContrastOnColor(base)
        }
    }

    val bgAlpha = style.cardOpacity.coerceIn(TimetableCardStyle.MIN_CARD_OPACITY, TimetableCardStyle.MAX_CARD_OPACITY)
    val activeFg =
        if (bgAlpha < 0.65f) {
            lerp(baseFg, scheme.onSurface, ((0.65f - bgAlpha) / 0.50f * 0.55f).coerceIn(0f, 0.55f))
        } else {
            baseFg
        }

    val clampedBorder = style.borderWidthDp.coerceIn(TimetableCardStyle.MIN_BORDER_WIDTH_DP, TimetableCardStyle.MAX_BORDER_WIDTH_DP)
    val borderWidth = clampedBorder.takeIf { it >= 0.1f }?.dp
    val borderColor = borderWidth?.let { activeFg.copy(alpha = if (colors.dark) 0.42f else 0.32f) }

    return ResolvedCourseCardPalette(
        activeBg = activeBg,
        gradientEndBg = gradientEndBg,
        activeFg = activeFg,
        bgAlpha = bgAlpha,
        borderWidth = borderWidth,
        borderColor = borderColor,
    )
}
