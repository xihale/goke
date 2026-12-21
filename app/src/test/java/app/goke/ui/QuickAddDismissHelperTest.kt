package app.goke.ui

import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.ui.screens.decodeDismissedTokens
import app.goke.ui.screens.encodeDismissedTokens
import app.goke.ui.screens.pruneDismissedTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickAddDismissHelperTest {
    @Test
    fun encodeAndDecodeRoundTripIncludingColonTime() {
        val original =
            setOf(
                QuickToken("1/2", QuickTokenKind.DATE),
                QuickToken("15:30", QuickTokenKind.TIME),
            )
        val encoded = encodeDismissedTokens(original)
        assertEquals(listOf("DATE:1/2", "TIME:15:30"), encoded)
        assertEquals(original, decodeDismissedTokens(encoded))
    }

    @Test
    fun decodeSkipsInvalidEntries() {
        val decoded = decodeDismissedTokens(listOf("BAD", "UNKNOWN:foo", "DATE:", "TIME:18:00"))
        assertEquals(setOf(QuickToken("18:00", QuickTokenKind.TIME)), decoded)
    }

    @Test
    fun pruneRemovesTokensNoLongerPresentInText() {
        val dismissed =
            setOf(
                QuickToken("1/2", QuickTokenKind.DATE),
                QuickToken("15:30", QuickTokenKind.TIME),
            )
        assertEquals(setOf(QuickToken("1/2", QuickTokenKind.DATE)), pruneDismissedTokens(dismissed, "看 1/2 决赛"))
        assertTrue(pruneDismissedTokens(dismissed, "看决赛").isEmpty())
    }
}
