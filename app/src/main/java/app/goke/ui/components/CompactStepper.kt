package app.goke.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.goke.ui.theme.MintTheme

/**
 * 紧凑步进器（`−` / 数值 / `+`）：与 `Stepper` 共享 48dp 热区圆形步进按钮与纵向数值过渡动效，
 * 适用于行内重复间隔、周数等数值微调场景。
 */
@Composable
fun CompactStepper(
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    display: (Int) -> String = { it.toString() },
    decreaseContentDescription: String? = null,
    increaseContentDescription: String? = null,
    valueMinWidth: Dp = 36.dp,
) {
    val slideSpec = MintTheme.spec<IntOffset>()
    val fadeSpec = MintTheme.effects<Float>()
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        StepperCircleButton(
            symbol = "−",
            enabled = value > min,
            contentDescription = decreaseContentDescription,
            onClick = { onChange((value - 1).coerceAtLeast(min)) },
        )
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                val sign = if (targetState > initialState) 1 else -1
                (
                    (slideInVertically(slideSpec) { sign * it / 2 } + fadeIn(fadeSpec)) togetherWith
                        (slideOutVertically(slideSpec) { -sign * it / 2 } + fadeOut(fadeSpec))
                ).using(null)
            },
            label = "compact-stepper",
        ) { v ->
            Text(
                display(v),
                Modifier.defaultMinSize(minWidth = valueMinWidth),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
            )
        }
        StepperCircleButton(
            symbol = "+",
            enabled = value < max,
            contentDescription = increaseContentDescription,
            onClick = { onChange((value + 1).coerceAtMost(max)) },
        )
    }
}

@Composable
private fun StepperCircleButton(
    symbol: String,
    enabled: Boolean,
    contentDescription: String?,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(48.dp)
            .mintClickable(enabled = enabled, pressedScale = 0.92f, role = Role.Button, onClick = onClick)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .alpha(if (enabled) 1f else 0.35f)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                symbol,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
        }
    }
}
