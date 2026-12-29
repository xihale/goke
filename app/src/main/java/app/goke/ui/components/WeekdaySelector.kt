package app.goke.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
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

/** 星期多选 7 列行（周一至周日，暴露 `Role.Checkbox` 与 `selected` 语义；可选保底至少选中一天）。 */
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in 1..7) {
                val on = isSelected(d)
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(if (on) scheme.primary else scheme.surfaceContainerHighest)
                        .mintClickable(pressedScale = 0.96f, role = role, selected = on) {
                            onDayClick(d)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        ctx.weekdayShort(d),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
