package app.goke.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.model.Course
import app.goke.ui.icons.Palette
import app.goke.ui.theme.ExtendedCourseColorPresets
import app.goke.ui.theme.MintTheme
import java.util.Locale

private val HexColorRegex = Regex("^#?([0-9A-Fa-f]{6})$")
private const val OPAQUE_ALPHA_MASK = 0xFF000000.toInt()
private const val RGB_MASK = 0xFFFFFF

/** 解析 6 位十六进制颜色字符串（可带 `#` 前缀），非法输入返回 `null`。 */
fun parseHexColorArgb(input: String): Int? =
    HexColorRegex
        .find(input.trim())
        ?.groupValues
        ?.get(1)
        ?.toInt(16)
        ?.or(OPAQUE_ALPHA_MASK)

/** 过滤并截断 HEX 输入，仅保留 `#` 与十六进制字符（最长 7 位）。 */
fun sanitizeHexColorInput(raw: String): String = raw.filter { it == '#' || it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }.take(7)

/** 将 ARGB 整数格式化为大写 `#RRGGBB`。 */
fun formatHexColor(argb: Int): String = String.format(Locale.US, "#%06X", RGB_MASK and argb)

/**
 * 统一 8 色调色盘选择器：
 * - 全部色块采用 `MintTheme.colors.bg/fg` 自适应浅色、深色与莫奈动态取色；
 * - 统一暴露 `Role.RadioButton`、`selected` 状态、`R.string.color_n` 播报标签与 `≥ 48dp` 触控热区；
 * - 可选挂载「默认」重置项（如学期标识色）、自定义取色弹窗入口与测试标签前缀。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    customColor: Int? = null,
    onCustomColorChange: ((Int?) -> Unit)? = null,
    defaultOptionLabel: String? = null,
    onSelectDefault: (() -> Unit)? = null,
    swatchTestTagPrefix: String? = null,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val showDefault = defaultOptionLabel != null && onSelectDefault != null
    val showCustom = onCustomColorChange != null
    val swatchSize =
        when {
            showDefault -> 30.dp
            showCustom -> 30.dp
            else -> 36.dp
        }
    var showCustomDialog by remember { mutableStateOf(false) }

    if (showDefault) {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            val defaultSelected = customColor == null && selected == null
            val defaultBg by animateColorAsState(
                targetValue = if (defaultSelected) scheme.primaryContainer else scheme.surfaceContainerHigh,
                animationSpec = MintTheme.effects(),
                label = "default-color-pill-bg",
            )
            val defaultFg by animateColorAsState(
                targetValue = if (defaultSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                animationSpec = MintTheme.fastEffects(),
                label = "default-color-pill-fg",
            )
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, selected = defaultSelected) {
                        onSelectDefault()
                        onCustomColorChange?.invoke(null)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .heightIn(min = 28.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(defaultBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        defaultOptionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = defaultFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            for (i in 0 until 8) {
                PaletteColorSwatch(
                    index = i,
                    selected = customColor == null && selected == i,
                    swatchSize = swatchSize,
                    testTag = swatchTestTagPrefix?.let { "$it$i" },
                    modifier = Modifier.size(48.dp),
                    onClick = {
                        onSelect(i)
                        onCustomColorChange?.invoke(null)
                    },
                )
            }
            if (showCustom) {
                CustomColorTriggerSwatch(
                    selectedIndex = (selected ?: 0).coerceIn(0, 7),
                    customColor = customColor,
                    swatchSize = swatchSize,
                    modifier = Modifier.size(48.dp),
                    onClick = { showCustomDialog = true },
                )
            }
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (showCustom) 2.dp else 4.dp),
        ) {
            for (i in 0 until 8) {
                PaletteColorSwatch(
                    index = i,
                    selected = customColor == null && selected == i,
                    swatchSize = swatchSize,
                    testTag = swatchTestTagPrefix?.let { "$it$i" },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    onClick = {
                        onSelect(i)
                        onCustomColorChange?.invoke(null)
                    },
                )
            }
            if (showCustom) {
                CustomColorTriggerSwatch(
                    selectedIndex = (selected ?: 0).coerceIn(0, 7),
                    customColor = customColor,
                    swatchSize = swatchSize,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    onClick = { showCustomDialog = true },
                )
            }
        }
    }

    if (showCustomDialog && onCustomColorChange != null) {
        val fallbackIndex = (selected ?: 0).coerceIn(0, 7)
        val initialArgb =
            Course.normalizeCustomColor(customColor)
                ?: colors.fg(fallbackIndex).toArgb()
        CourseCustomColorDialog(
            initialArgb = initialArgb,
            fallbackColorIndex = fallbackIndex,
            onDismiss = { showCustomDialog = false },
            onConfirm = { picked ->
                onCustomColorChange(Course.normalizeCustomColor(picked))
                showCustomDialog = false
            },
        )
    }
}

@Composable
private fun PaletteColorSwatch(
    index: Int,
    selected: Boolean,
    swatchSize: Dp,
    testTag: String?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MintTheme.colors
    val ring by animateColorAsState(
        targetValue = if (selected) colors.fg(index) else Color.Transparent,
        animationSpec = MintTheme.effects(),
        label = "color-ring",
    )
    val name = stringResource(R.string.color_n, index + 1)
    Box(
        modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .mintClickable(pressedScale = 0.96f, role = Role.RadioButton, selected = selected, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(swatchSize)
                .clip(CircleShape)
                .background(colors.bg(index))
                .border(2.dp, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = scaleIn(animationSpec = MintTheme.press(), initialScale = 0.6f) + fadeIn(MintTheme.fastEffects()),
                exit = scaleOut(animationSpec = MintTheme.press(), targetScale = 0.6f) + fadeOut(MintTheme.fastEffects()),
            ) {
                Icon(Icons.Rounded.Check, null, tint = colors.fg(index), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun CustomColorTriggerSwatch(
    selectedIndex: Int,
    customColor: Int?,
    swatchSize: Dp,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val customSel = customColor != null
    val targetCustomBg = if (customSel) colors.resolveBg(selectedIndex, customColor) else scheme.surfaceContainerHigh
    val targetCustomFg = if (customSel) colors.resolveFg(selectedIndex, customColor) else scheme.onSurfaceVariant
    val customBg by animateColorAsState(
        targetValue = targetCustomBg,
        animationSpec = MintTheme.effects(),
        label = "custom-color-bg",
    )
    val customFg by animateColorAsState(
        targetValue = targetCustomFg,
        animationSpec = MintTheme.fastEffects(),
        label = "custom-color-fg",
    )
    val customRing by animateColorAsState(
        targetValue = if (customSel) targetCustomFg else scheme.outlineVariant,
        animationSpec = MintTheme.effects(),
        label = "custom-color-ring",
    )
    val customBorderWidth by animateDpAsState(
        targetValue = if (customSel) 2.dp else 1.dp,
        animationSpec = MintTheme.press(),
        label = "custom-color-border-width",
    )
    val customDesc = stringResource(R.string.course_custom_color)
    val iconFadeSpec = MintTheme.fastEffects<Float>()
    val iconScaleSpec = MintTheme.press<Float>()
    Box(
        modifier
            .mintClickable(pressedScale = 0.96f, role = Role.Button, selected = customSel, onClick = onClick)
            .semantics { contentDescription = customDesc },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(swatchSize)
                .clip(CircleShape)
                .background(customBg)
                .border(customBorderWidth, customRing, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = customSel,
                transitionSpec = {
                    (
                        fadeIn(iconFadeSpec) +
                            scaleIn(animationSpec = iconScaleSpec, initialScale = 0.7f) togetherWith
                            fadeOut(iconFadeSpec) +
                            scaleOut(animationSpec = iconScaleSpec, targetScale = 0.7f)
                    ).using(null)
                },
                label = "custom-color-icon",
            ) { isCustomSelected ->
                Icon(
                    if (isCustomSelected) Icons.Rounded.Check else Icons.Rounded.Palette,
                    null,
                    tint = customFg,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * 共享 HSV 滑块 + 内联 HEX 编辑器：供课程自定义色弹窗与外观自定义种子色共用。
 * - 拖动滑块时实时同步 HEX 与 [onColorChange]；松手时回调 [onColorCommit]；
 * - 输入合法 6 位 HEX 时同步滑块并立即回调 [onColorChange] 与 [onColorCommit]；非法输入仅显示内联错误提示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HsvHexColorEditor(
    argb: Int,
    onColorChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onColorCommit: ((Int) -> Unit)? = null,
    onValidHexChange: ((Int?) -> Unit)? = null,
    previewContent: (@Composable (activeArgb: Int) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val opaqueArgb = argb or OPAQUE_ALPHA_MASK
    val hsvInit = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(opaqueArgb, it) } }
    val hueState = remember { SliderState(value = hsvInit[0], trackRange = 0f..360f) }
    val satState = remember { SliderState(value = hsvInit[1], trackRange = 0f..1f) }
    val valueState = remember { SliderState(value = hsvInit[2], trackRange = 0f..1f) }
    var hexText by remember { mutableStateOf(formatHexColor(opaqueArgb)) }
    var lastEmittedArgb by remember { mutableIntStateOf(opaqueArgb) }

    LaunchedEffect(opaqueArgb) {
        if (opaqueArgb != lastEmittedArgb) {
            val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(opaqueArgb, it) }
            hueState.value = hsv[0]
            satState.value = hsv[1]
            valueState.value = hsv[2]
            hexText = formatHexColor(opaqueArgb)
            lastEmittedArgb = opaqueArgb
            onValidHexChange?.invoke(opaqueArgb)
        }
    }

    fun currentSliderArgb(): Int = android.graphics.Color.HSVToColor(floatArrayOf(hueState.value, satState.value, valueState.value)) or OPAQUE_ALPHA_MASK

    fun emitFromSliders() {
        val next = currentSliderArgb()
        hexText = formatHexColor(next)
        lastEmittedArgb = next
        onColorChange(next)
        onValidHexChange?.invoke(next)
    }

    val parsedHex = parseHexColorArgb(hexText)
    val activeArgb = parsedHex ?: currentSliderArgb()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.theme_hue), style = typography.bodySmall, color = scheme.onSurfaceVariant)
            Slider(
                state = hueState,
                onValueChange = {
                    hueState.value = it
                    emitFromSliders()
                },
                onValueChangeFinished = {
                    val committed = currentSliderArgb()
                    lastEmittedArgb = committed
                    onColorCommit?.invoke(committed)
                },
            )
            Text(stringResource(R.string.theme_saturation), style = typography.bodySmall, color = scheme.onSurfaceVariant)
            Slider(
                state = satState,
                onValueChange = {
                    satState.value = it
                    emitFromSliders()
                },
                onValueChangeFinished = {
                    val committed = currentSliderArgb()
                    lastEmittedArgb = committed
                    onColorCommit?.invoke(committed)
                },
            )
            Text(stringResource(R.string.theme_lightness), style = typography.bodySmall, color = scheme.onSurfaceVariant)
            Slider(
                state = valueState,
                onValueChange = {
                    valueState.value = it
                    emitFromSliders()
                },
                onValueChangeFinished = {
                    val committed = currentSliderArgb()
                    lastEmittedArgb = committed
                    onColorCommit?.invoke(committed)
                },
            )
        }

        previewContent?.invoke(activeArgb)

        TonalField(
            label = stringResource(R.string.theme_hex),
            value = hexText,
            onChange = { raw ->
                val cleaned = sanitizeHexColorInput(raw)
                hexText = cleaned
                val maybe = parseHexColorArgb(cleaned)
                onValidHexChange?.invoke(maybe)
                if (maybe != null) {
                    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(maybe, it) }
                    hueState.value = hsv[0]
                    satState.value = hsv[1]
                    valueState.value = hsv[2]
                    lastEmittedArgb = maybe
                    onColorChange(maybe)
                    onColorCommit?.invoke(maybe)
                }
            },
            isError = parsedHex == null,
            supporting = if (parsedHex == null) stringResource(R.string.theme_hex_invalid) else null,
        )
    }
}

@Composable
internal fun CourseCustomColorDialog(
    initialArgb: Int,
    fallbackColorIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val initOpaque = initialArgb or OPAQUE_ALPHA_MASK
    var activeArgb by remember(initOpaque) { mutableIntStateOf(initOpaque) }
    var validHex by remember(initOpaque) { mutableStateOf<Int?>(initOpaque) }

    val previewBg = colors.resolveBg(fallbackColorIndex, activeArgb)
    val previewFg = colors.resolveFg(fallbackColorIndex, activeArgb)

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.course_custom_color)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 课表卡片即时预览（展示深浅色自适应后的真实底色与字色）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(previewBg)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(R.string.course_custom_color_preview_title),
                            style = typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = previewFg,
                        )
                        Text(
                            stringResource(R.string.course_custom_color_preview_meta),
                            style = typography.bodySmall,
                            color = previewFg.copy(alpha = 0.8f),
                        )
                    }
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(activeArgb))
                            .border(1.dp, previewFg.copy(alpha = 0.4f), CircleShape),
                    )
                }

                // 扩展预设色板（2 行 × 6 色）
                Text(
                    stringResource(R.string.course_custom_color_presets),
                    style = typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExtendedCourseColorPresets.chunked(6).forEach { rowPresets ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowPresets.forEach { presetArgb ->
                                val presetSel = (activeArgb and RGB_MASK) == (presetArgb and RGB_MASK)
                                val presetBg = colors.resolveBg(fallbackColorIndex, presetArgb)
                                val presetFg = colors.resolveFg(fallbackColorIndex, presetArgb)
                                val hexLabel = formatHexColor(presetArgb)
                                val presetBorderColor by animateColorAsState(
                                    targetValue = if (presetSel) presetFg else scheme.outlineVariant,
                                    animationSpec = MintTheme.effects(),
                                    label = "preset-color-ring",
                                )
                                val presetBorderWidth by animateDpAsState(
                                    targetValue = if (presetSel) 2.dp else 1.dp,
                                    animationSpec = MintTheme.press(),
                                    label = "preset-color-border-width",
                                )
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .mintClickable(pressedScale = 0.94f, role = Role.RadioButton, selected = presetSel) {
                                            val opaquePreset = presetArgb or OPAQUE_ALPHA_MASK
                                            activeArgb = opaquePreset
                                            validHex = opaquePreset
                                        }.semantics { contentDescription = hexLabel },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(presetBg)
                                            .border(
                                                presetBorderWidth,
                                                presetBorderColor,
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = presetSel,
                                            enter = scaleIn(animationSpec = MintTheme.press(), initialScale = 0.6f) + fadeIn(MintTheme.fastEffects()),
                                            exit = scaleOut(animationSpec = MintTheme.press(), targetScale = 0.6f) + fadeOut(MintTheme.fastEffects()),
                                        ) {
                                            Icon(Icons.Rounded.Check, null, tint = presetFg, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HsvHexColorEditor(
                    argb = activeArgb,
                    onColorChange = { activeArgb = it },
                    onValidHexChange = { validHex = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = validHex != null,
                onClick = { onConfirm(validHex!!) },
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
