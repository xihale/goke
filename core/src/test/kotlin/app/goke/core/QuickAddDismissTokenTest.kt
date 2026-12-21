package app.goke.core

import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickAddConfig
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuickAddDismissTokenTest {
    private val now: LocalDateTime = LocalDateTime.of(2026, 10, 26, 9, 0)

    @Test
    fun ignoreSingleDateKeepsLiteralTitleAndClearsDue() {
        val r = QuickAdd.parse("看 1/2 决赛", now, ignoredTokens = setOf(QuickToken("1/2", QuickTokenKind.DATE)))
        assertEquals("看 1/2 决赛", r.title)
        assertNull(r.due)
        assertFalse(r.dueHasTime)
        assertTrue(r.tokens.isEmpty())
    }

    @Test
    fun ignoreNestedDateDoesNotRematchSubstring() {
        val iso = QuickAdd.parse("2026-10-24 开会", now, ignoredTokens = setOf(QuickToken("2026-10-24", QuickTokenKind.DATE)))
        assertEquals("2026-10-24 开会", iso.title)
        assertNull(iso.due)
        assertTrue(iso.tokens.isEmpty())

        val monthDay = QuickAdd.parse("11月5号 交材料", now, ignoredTokens = setOf(QuickToken("11月5号", QuickTokenKind.DATE)))
        assertEquals("11月5号 交材料", monthDay.title)
        assertNull(monthDay.due)
        assertTrue(monthDay.tokens.isEmpty())

        val weekend = QuickAdd.parse("下周末 去公园", now, ignoredTokens = setOf(QuickToken("下周末", QuickTokenKind.DATE)))
        assertEquals("下周末 去公园", weekend.title)
        assertNull(weekend.due)
        assertTrue(weekend.tokens.isEmpty())

        val threeDays = QuickAdd.parse("大后天 考试", now, ignoredTokens = setOf(QuickToken("大后天", QuickTokenKind.DATE)))
        assertEquals("大后天 考试", threeDays.title)
        assertNull(threeDays.due)
        assertTrue(threeDays.tokens.isEmpty())
    }

    @Test
    fun ignoreNestedTimeDoesNotRematchSubstring() {
        val r = QuickAdd.parse("差一刻3点 开会", now, ignoredTokens = setOf(QuickToken("差一刻3点", QuickTokenKind.TIME)))
        assertEquals("差一刻3点 开会", r.title)
        assertNull(r.due)
        assertFalse(r.dueHasTime)
        assertTrue(r.tokens.isEmpty())
    }

    @Test
    fun ignoreDateOnlyOrTimeOnlyIndependently() {
        val dropDate = QuickAdd.parse("明天下午3点 开会", now, ignoredTokens = setOf(QuickToken("明天", QuickTokenKind.DATE)))
        assertEquals("明天 开会", dropDate.title)
        assertEquals(LocalDateTime.of(2026, 10, 26, 15, 0), dropDate.due)
        assertTrue(dropDate.dueHasTime)
        assertEquals(listOf(QuickToken("下午3点", QuickTokenKind.TIME)), dropDate.tokens)

        val dropTime = QuickAdd.parse("明天下午3点 开会", now, ignoredTokens = setOf(QuickToken("下午3点", QuickTokenKind.TIME)))
        assertEquals("下午3点 开会", dropTime.title)
        assertEquals(LocalDateTime.of(2026, 10, 27, 0, 0), dropTime.due)
        assertFalse(dropTime.dueHasTime)
        assertEquals(listOf(QuickToken("明天", QuickTokenKind.DATE)), dropTime.tokens)
    }

    @Test
    fun ignoreCombinedRelativeTokenClearsImplicitTime() {
        val r = QuickAdd.parse("明早 取快递", now, ignoredTokens = setOf(QuickToken("明早", QuickTokenKind.DATE)))
        assertEquals("明早 取快递", r.title)
        assertNull(r.due)
        assertFalse(r.dueHasTime)
        assertTrue(r.tokens.isEmpty())
    }

    @Test
    fun ignoreFirstOfTwoDatesAdvancesToSecondAndCanDismissBoth() {
        val one = QuickAdd.parse("把 3号 改成 5号", now, ignoredTokens = setOf(QuickToken("3号", QuickTokenKind.DATE)))
        assertEquals("把 3号 改成", one.title)
        assertEquals(LocalDateTime.of(2026, 11, 5, 0, 0), one.due)
        assertEquals(listOf(QuickToken("5号", QuickTokenKind.DATE)), one.tokens)

        val both =
            QuickAdd.parse(
                "把 3号 改成 5号",
                now,
                ignoredTokens = setOf(QuickToken("3号", QuickTokenKind.DATE), QuickToken("5号", QuickTokenKind.DATE)),
            )
        assertEquals("把 3号 改成 5号", both.title)
        assertNull(both.due)
        assertTrue(both.tokens.isEmpty())
    }

    @Test
    fun parseLinesPropagatesIgnoredTokens() {
        val items =
            QuickAdd.parseLines(
                "看 1/2 决赛\n10/28 买票",
                now,
                QuickAddConfig.DEFAULT,
                ignoredTokens = setOf(QuickToken("1/2", QuickTokenKind.DATE)),
            )
        assertEquals(2, items.size)
        assertEquals("看 1/2 决赛", items[0].result.title)
        assertNull(items[0].result.due)
        assertEquals("买票", items[1].result.title)
        assertEquals(LocalDateTime.of(2026, 10, 28, 0, 0), items[1].result.due)
    }

    @Test
    fun ignoreTokenKeepsOtherTokensActive() {
        val r =
            QuickAdd.parse(
                "10/28 交作业 #学习 !高",
                now,
                ignoredTokens = setOf(QuickToken("10/28", QuickTokenKind.DATE)),
            )
        assertEquals("10/28 交作业", r.title)
        assertNull(r.due)
        assertEquals("学习", r.listName)
        assertEquals(3, r.priority)
        assertEquals(
            listOf(QuickToken("!高", QuickTokenKind.PRIORITY), QuickToken("#学习", QuickTokenKind.LIST)),
            r.tokens,
        )
    }
}
