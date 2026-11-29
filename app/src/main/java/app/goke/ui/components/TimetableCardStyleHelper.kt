package app.goke.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.goke.R
import app.goke.core.time.TimePhase
import app.goke.data.TimetableCardBackgroundMode
import app.goke.data.TimetableCardBorder
import app.goke.data.TimetableCardFontSize
import app.goke.data.TimetableCardSpacing
import app.goke.data.TimetableCardStyle
import app.goke.ui.theme.MintColors
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort

/** 课表卡片水平外留白（列内左右各留一份，不改变 7 列总宽）。 */
fun TimetableCardStyle.outerInset(): Dp =
    when (spacing) {
        TimetableCardSpacing.COMPACT -> 0.5.dp
        TimetableCardSpacing.STANDARD -> 1.5.dp
        TimetableCardSpacing.LOOSE -> 3.5.dp
    }

/** 课表卡片垂直外留白（节次上下各留一份）。 */
fun TimetableCardStyle.verticalInset(): Dp =
    when (spacing) {
        TimetableCardSpacing.COMPACT -> 1.dp
        TimetableCardSpacing.STANDARD -> 2.dp
        TimetableCardSpacing.LOOSE -> 3.dp
    }

/**
 * 约束课表卡片实际圆角不超过 `blockHeight / 2`（以及可选的 `blockWidth / 2`），
 * 防止单节短卡被裁成胶囊而遮挡正文。
 */
fun TimetableCardStyle.effectiveCornerRadius(
    blockHeight: Dp,
    blockWidth: Dp = Dp.Unspecified,
): Dp {
    val requested = cornerRadiusDp.coerceAtLeast(0).dp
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

/** 按字号档位生成课表卡片字阶；[TimetableCardFontSize.STANDARD] 与原生字阶完全一致。 */
fun TimetableCardStyle.resolveTextStyles(labelSmall: TextStyle): TimetableCardTextStyles =
    when (fontSize) {
        TimetableCardFontSize.SMALL -> {
            TimetableCardTextStyles(
                title = labelSmall.copy(fontSize = 10.sp, lineHeight = 11.5.sp, letterSpacing = 0.sp),
                roomWide = labelSmall.copy(fontSize = 9.5.sp, lineHeight = 11.sp, letterSpacing = 0.sp),
                roomNarrow = labelSmall.copy(fontSize = 9.sp, lineHeight = 10.5.sp, letterSpacing = 0.sp),
                taskTime = labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp, fontFeatureSettings = "tnum"),
            )
        }

        TimetableCardFontSize.STANDARD -> {
            TimetableCardTextStyles(
                title = labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                roomWide = labelSmall.copy(fontSize = 10.5.sp, lineHeight = 12.sp, letterSpacing = 0.sp),
                roomNarrow = labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.sp),
                taskTime = labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp, fontFeatureSettings = "tnum"),
            )
        }

        TimetableCardFontSize.LARGE -> {
            TimetableCardTextStyles(
                title = labelSmall.copy(fontSize = 12.5.sp, lineHeight = 14.5.sp, letterSpacing = 0.sp),
                roomWide = labelSmall.copy(fontSize = 11.5.sp, lineHeight = 13.5.sp, letterSpacing = 0.sp),
                roomNarrow = labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                taskTime = labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp, fontFeatureSettings = "tnum"),
            )
        }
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
 * 所有颜色均来自 [MintColors] 与 [ColorScheme]，零硬编码色值，且保证深浅双模式可读对比度。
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
    val activeFg: Color
    val bgAlpha: Float

    when (style.backgroundMode) {
        TimetableCardBackgroundMode.FOLLOW_COURSE -> {
            activeBg = courseBg
            gradientEndBg = null
            activeFg = courseFg
            bgAlpha = 1f
        }

        TimetableCardBackgroundMode.SOLID -> {
            activeBg = if (colors.dark) scheme.surfaceContainerHighest else scheme.surfaceContainerLow
            gradientEndBg = null
            activeFg = scheme.onSurface
            bgAlpha = 1f
        }

        TimetableCardBackgroundMode.TRANSLUCENT -> {
            val alpha = style.backgroundAlpha.coerceIn(TimetableCardStyle.MIN_ALPHA, TimetableCardStyle.MAX_ALPHA)
            activeBg = courseBg
            gradientEndBg = null
            // 透明度越低，前景越贴近 onSurface，确保浅色宣纸与深色夜底均保持清晰对比度
            activeFg = lerp(courseFg, scheme.onSurface, ((1f - alpha) * 0.45f).coerceIn(0f, 0.35f))
            bgAlpha = alpha
        }

        TimetableCardBackgroundMode.GRADIENT -> {
            activeBg = courseBg
            gradientEndBg =
                if (colors.dark) {
                    lerp(courseBg, scheme.surface, 0.28f)
                } else {
                    lerp(courseBg, courseFg, 0.14f)
                }
            activeFg = if (colors.dark) courseFg else lerp(courseFg, scheme.onSurface, 0.15f)
            bgAlpha = 1f
        }
    }

    val borderWidth =
        when (style.border) {
            TimetableCardBorder.NONE -> null
            TimetableCardBorder.THIN -> 1.dp
            TimetableCardBorder.MEDIUM -> 2.dp
        }
    val borderColor =
        if (borderWidth == null) {
            null
        } else if (style.backgroundMode == TimetableCardBackgroundMode.SOLID) {
            lerp(scheme.outlineVariant, scheme.outline, 0.35f)
        } else {
            activeFg.copy(alpha = if (colors.dark) 0.34f else 0.26f)
        }

    return ResolvedCourseCardPalette(
        activeBg = activeBg,
        gradientEndBg = gradientEndBg,
        activeFg = activeFg,
        bgAlpha = bgAlpha,
        borderWidth = borderWidth,
        borderColor = borderColor,
    )
}

/**
 * 外观设置页的 3 列微缩课表实时预览：包含单节短卡、两节长卡与冲突叠放卡（含背面露出与 +1 徽标），
 * 随每个外观选项即时刷新。
 */
@Composable
fun TimetableCardStylePreview(
    style: TimetableCardStyle,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    val typography = MaterialTheme.typography
    val textStyles = style.resolveTextStyles(typography.labelSmall)
    val outerInset = style.outerInset()
    val vInset = style.verticalInset()
    val rowH = 44.dp
    val timeColW = 24.dp
    val gridH = rowH * 3

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.background)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 列头：周一 / 周二 / 周三
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(timeColW))
            (1..3).forEach { dow ->
                Text(
                    ctx.weekdayShort(dow),
                    modifier = Modifier.weight(1f),
                    style = typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(gridH)) {
            val colW = (maxWidth - timeColW) / 3f
            val cardW = (colW - outerInset * 2).coerceAtLeast(24.dp)
            val stackShift = minOf(1.dp, outerInset)

            // 节次标号与背面冲突叠放卡
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        // 冲突叠放背面卡（第 2 列，1–2 节）
                        val peekPalette = resolveCourseCardPalette(style, colorIndex = 4, colors = colors, scheme = scheme)
                        val col2LeftPx = (timeColW + colW).toPx()
                        val frontLeftPx = col2LeftPx + (outerInset - stackShift).toPx()
                        val peekTopPx = vInset.toPx() + 2.25.dp.toPx()
                        val peekH = (rowH * 2 - vInset * 2).toPx().coerceAtLeast(1f)
                        val peekW = cardW.toPx()
                        val peekCornerPx = style.effectiveCornerRadius(rowH * 2 - vInset * 2, cardW).toPx()
                        val peekBg =
                            if (colors.dark) {
                                lerp(peekPalette.activeBg, scheme.surface, 0.16f)
                            } else {
                                lerp(peekPalette.activeBg, peekPalette.activeFg, 0.09f)
                            }.copy(alpha = peekPalette.bgAlpha)
                        drawRoundRect(
                            color = peekBg,
                            topLeft = Offset(frontLeftPx + 2.5.dp.toPx(), peekTopPx),
                            size = Size(peekW, peekH),
                            cornerRadius = CornerRadius(peekCornerPx, peekCornerPx),
                        )
                    },
            ) {
                for (p in 1..3) {
                    Text(
                        p.toString(),
                        modifier =
                            Modifier
                                .absoluteOffset(0.dp, rowH * (p - 1) + 12.dp)
                                .widthIn(min = timeColW),
                        style = typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }

                // 列 1，第 1 节：单节短卡（检验圆角限幅 <= blockHeight / 2）
                PreviewMiniCard(
                    title = stringResource(R.string.timetable_style_preview_course_short),
                    room = stringResource(R.string.timetable_style_preview_room_short),
                    colorIndex = 0,
                    style = style,
                    textStyles = textStyles,
                    blockWidth = cardW,
                    blockHeight = rowH - vInset * 2,
                    singlePeriod = true,
                    stacked = false,
                    modifier =
                        Modifier
                            .absoluteOffset(timeColW + outerInset, vInset)
                            .width(cardW)
                            .height(rowH - vInset * 2),
                )

                // 列 1，第 2–3 节：两节长卡
                PreviewMiniCard(
                    title = stringResource(R.string.timetable_style_preview_course_multi),
                    room = stringResource(R.string.timetable_style_preview_room_multi),
                    colorIndex = 1,
                    style = style,
                    textStyles = textStyles,
                    blockWidth = cardW,
                    blockHeight = rowH * 2 - vInset * 2,
                    singlePeriod = false,
                    stacked = false,
                    modifier =
                        Modifier
                            .absoluteOffset(timeColW + outerInset, rowH + vInset)
                            .width(cardW)
                            .height(rowH * 2 - vInset * 2),
                )

                // 列 2，第 1–2 节：冲突叠放正面卡 + "+1" 徽标
                PreviewMiniCard(
                    title = stringResource(R.string.timetable_style_preview_course_stack),
                    room = stringResource(R.string.timetable_style_preview_room_stack),
                    colorIndex = 2,
                    style = style,
                    textStyles = textStyles,
                    blockWidth = cardW,
                    blockHeight = rowH * 2 - vInset * 2,
                    singlePeriod = false,
                    stacked = true,
                    modifier =
                        Modifier
                            .absoluteOffset(timeColW + colW + outerInset - stackShift, vInset)
                            .width(cardW)
                            .height(rowH * 2 - vInset * 2),
                )

                // 列 3，第 2 节：另一色单节短卡
                PreviewMiniCard(
                    title = stringResource(R.string.timetable_style_preview_course_alt),
                    room = stringResource(R.string.timetable_style_preview_room_alt),
                    colorIndex = 6,
                    style = style,
                    textStyles = textStyles,
                    blockWidth = cardW,
                    blockHeight = rowH - vInset * 2,
                    singlePeriod = true,
                    stacked = false,
                    modifier =
                        Modifier
                            .absoluteOffset(timeColW + colW * 2 + outerInset, rowH + vInset)
                            .width(cardW)
                            .height(rowH - vInset * 2),
                )
            }
        }
    }
}

@Composable
private fun PreviewMiniCard(
    title: String,
    room: String,
    colorIndex: Int,
    style: TimetableCardStyle,
    textStyles: TimetableCardTextStyles,
    blockWidth: Dp,
    blockHeight: Dp,
    singlePeriod: Boolean,
    stacked: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    val palette = resolveCourseCardPalette(style, colorIndex, colors, scheme)
    val shape = RoundedCornerShape(style.effectiveCornerRadius(blockHeight, blockWidth))
    val borderSpec =
        when {
            palette.borderWidth != null && palette.borderColor != null -> palette.borderWidth to palette.borderColor
            stacked -> 0.75.dp to palette.activeFg.copy(alpha = 0.14f)
            else -> null
        }

    Column(
        modifier
            .clip(shape)
            .courseProgressBackground(
                activeBg = palette.activeBg,
                phase = TimePhase.UPCOMING,
                progress = 0f,
                axis = CourseProgressAxis.VERTICAL,
                gradientEndBg = palette.gradientEndBg,
                backgroundAlpha = palette.bgAlpha,
            ).then(if (borderSpec != null) Modifier.border(borderSpec.first, borderSpec.second, shape) else Modifier)
            .padding(horizontal = 5.dp, vertical = if (singlePeriod) 4.dp else 5.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = palette.activeFg,
                style = textStyles.title,
                fontWeight = FontWeight.Bold,
                maxLines = if (singlePeriod) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                room,
                color = palette.activeFg.copy(alpha = 0.82f),
                style = textStyles.roomNarrow,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (stacked) {
            Box(
                Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.activeFg.copy(alpha = 0.16f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    "+1",
                    color = palette.activeFg,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, lineHeight = 10.sp),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}
