package app.goke.ui

import androidx.compose.ui.unit.dp
import app.goke.ui.screens.TimetableTopBarLayout
import app.goke.ui.screens.resolveTimetableTopBarLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class TimetableTopBarLayoutTest {
    @Test
    fun wideScreenKeepsAllFourActionsInline() {
        assertEquals(
            TimetableTopBarLayout.EXPANDED,
            resolveTimetableTopBarLayout(containerWidth = 430.dp, fontScale = 1.0f),
        )
        assertEquals(
            TimetableTopBarLayout.EXPANDED,
            resolveTimetableTopBarLayout(containerWidth = 600.dp, fontScale = 1.2f),
        )
    }

    @Test
    fun standardPhoneUsesOverflowMenuWithFullBackPill() {
        assertEquals(
            TimetableTopBarLayout.COMPACT_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 360.dp, fontScale = 1.0f),
        )
        assertEquals(
            TimetableTopBarLayout.COMPACT_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 392.dp, fontScale = 1.0f),
        )
        assertEquals(
            TimetableTopBarLayout.COMPACT_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 360.dp, fontScale = 1.2f),
        )
    }

    @Test
    fun narrowPhoneOrLargeFontSwitchesToCompactPill() {
        assertEquals(
            TimetableTopBarLayout.NARROW_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 320.dp, fontScale = 1.2f),
        )
        assertEquals(
            TimetableTopBarLayout.NARROW_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 360.dp, fontScale = 1.45f),
        )
    }

    @Test
    fun ultraNarrowSplitScreenCollapsesAllActionsIntoOverflowMenu() {
        assertEquals(
            TimetableTopBarLayout.ULTRA_NARROW_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 260.dp, fontScale = 1.0f),
        )
        assertEquals(
            TimetableTopBarLayout.ULTRA_NARROW_OVERFLOW,
            resolveTimetableTopBarLayout(containerWidth = 320.dp, fontScale = 1.5f),
        )
    }
}
