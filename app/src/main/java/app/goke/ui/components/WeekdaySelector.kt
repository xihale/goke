package app.goke.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.ui.theme.MintTheme
import app.goke.ui.weekdayShort

/** 星期单选 7 列行（周一至周日，暴露 `Role.RadioButton` 与 `selected` 语义）。 */
@Composable
fun WeekdaySelector(
    selectedDay: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = stringResource(R.string.weekday_label),
) {
    WeekdaySelectorContent(
        isSelected = { it == selectedDay },
        role = Role.RadioButton,
        onDayClick = onSelect,
        modifier = modifier,
        label = label,
    )
}

/** 星期多选 7 列行（周一至周日，暴露 `Role.Checkbox` 与 `ToggleableState` / `selected` 语义；可选保底至少选中一天）。 */
@Composable
fun WeekdaySelector(
    selectedDays: Set<Int>,
    onSelectedDaysChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = stringResource(R.string.weekday_label),
    requireAtLeastOne: Boolean = false,
) {
    WeekdaySelectorContent(
        isSelected = { it in selectedDays },
        role = Role.Checkbox,
        onDayClick = { day ->
            val next =
                if (day in selectedDays) {
                    if (requireAtLeastOne && selectedDays.size <= 1) selectedDays else selectedDays - day
                } else {
                    selectedDays + day
                }
            if (next != selectedDays) {
                onSelectedDaysChange(next)
            }
        },
        modifier = modifier,
        label = label,
    )
}

@Composable
private fun WeekdaySelectorContent(
    isSelected: (Int) -> Boolean,
    role: Role,
    onDayClick: (Int) -> Unit,
    modifier: Modifier,
    label: String?,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wideEnoughForSpacedWeight = maxWidth >= 372.dp
            val wideEnoughWithoutScroll = maxWidth >= 336.dp
            val rowModifier =
                if (wideEnoughWithoutScroll) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                }
            val arrangement =
                when {
                    wideEnoughForSpacedWeight -> Arrangement.spacedBy(6.dp)
                    wideEnoughWithoutScroll -> Arrangement.SpaceBetween
                    else -> Arrangement.spacedBy(4.dp)
                }
            Row(rowModifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
                for (d in 1..7) {
                    val on = isSelected(d)
                    val toggleSemantics =
                        if (role == Role.Checkbox) {
                            Modifier.semantics { toggleableState = ToggleableState(on) }
                        } else {
                            Modifier
                        }
                    val cellModifier =
                        if (wideEnoughForSpacedWeight) {
                            Modifier.weight(1f)
                        } else {
                            Modifier
                        }
                    val chipBg by animateColorAsState(
                        targetValue = if (on) scheme.primary else scheme.surfaceContainerHighest,
                        animationSpec = MintTheme.effects(),
                        label = "weekday-chip-bg",
                    )
                    val chipLabelColor by animateColorAsState(
                        targetValue = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                        animationSpec = MintTheme.fastEffects(),
                        label = "weekday-chip-label",
                    )
                    Box(
                        cellModifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .then(toggleSemantics)
                            .mintClickable(pressedScale = 0.96f, role = role, selected = on) {
                                onDayClick(d)
                            }.padding(2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                                .clip(CircleShape)
                                .background(chipBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                ctx.weekdayShort(d),
                                style = MaterialTheme.typography.labelLarge,
                                color = chipLabelColor,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
