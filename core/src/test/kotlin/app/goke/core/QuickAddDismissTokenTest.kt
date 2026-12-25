package app.goke.core

import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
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

    @Test
    fun parsesChineseAndEnglishRecurrencePhrasesWithDefaultAnchorDue() {
        // 2026-10-26 is Monday 09:00
        val dailyCn = QuickAdd.parse("每天 吃维生素", now)
        assertEquals("吃维生素", dailyCn.title)
        assertEquals(Recurrence(freq = Freq.DAILY), dailyCn.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 26, 0, 0), dailyCn.due)
        assertFalse(dailyCn.dueHasTime)
        assertEquals(listOf(QuickToken("每天", QuickTokenKind.REPEAT)), dailyCn.tokens)

        val dailyEn = QuickAdd.parse("Stretch every day", now)
        assertEquals("Stretch", dailyEn.title)
        assertEquals(Recurrence(freq = Freq.DAILY), dailyEn.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 26, 0, 0), dailyEn.due)
        assertEquals(listOf(QuickToken("every day", QuickTokenKind.REPEAT)), dailyEn.tokens)

        val workdayCn = QuickAdd.parse("工作日 9:30 站会", now)
        assertEquals("站会", workdayCn.title)
        assertEquals(Recurrence(freq = Freq.WEEKLY, byDays = setOf(1, 2, 3, 4, 5)), workdayCn.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 30), workdayCn.due)
        assertTrue(workdayCn.dueHasTime)

        val saturdayNow = LocalDateTime.of(2026, 10, 31, 9, 0)
        val workdayEn = QuickAdd.parse("Standup every weekday", saturdayNow)
        assertEquals("Standup", workdayEn.title)
        assertEquals(Recurrence(freq = Freq.WEEKLY, byDays = setOf(1, 2, 3, 4, 5)), workdayEn.repeat)
        assertEquals(LocalDateTime.of(2026, 11, 2, 0, 0), workdayEn.due)

        val weeklyCn = QuickAdd.parse("每周五 下午3点 周报", now)
        assertEquals("周报", weeklyCn.title)
        assertEquals(Recurrence(freq = Freq.WEEKLY, byDays = setOf(5)), weeklyCn.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 30, 15, 0), weeklyCn.due)
        assertTrue(weeklyCn.dueHasTime)

        val weeklyEn = QuickAdd.parse("Gym every Friday", now)
        assertEquals("Gym", weeklyEn.title)
        assertEquals(Recurrence(freq = Freq.WEEKLY, byDays = setOf(5)), weeklyEn.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 30, 0, 0), weeklyEn.due)

        val monthlyHao = QuickAdd.parse("每月15号 交房租", now)
        assertEquals("交房租", monthlyHao.title)
        assertEquals(Recurrence(freq = Freq.MONTHLY, byDays = setOf(15)), monthlyHao.repeat)
        assertEquals(LocalDateTime.of(2026, 11, 15, 0, 0), monthlyHao.due)

        val monthlyRi = QuickAdd.parse("每月28日 还信用卡", now)
        assertEquals("还信用卡", monthlyRi.title)
        assertEquals(Recurrence(freq = Freq.MONTHLY, byDays = setOf(28)), monthlyRi.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 28, 0, 0), monthlyRi.due)
    }

    @Test
    fun recurrenceCoexistsWithExplicitDateAndRespectsBoundaries() {
        val withDate = QuickAdd.parse("明天 每天 吃药", now)
        assertEquals("吃药", withDate.title)
        assertEquals(Recurrence(freq = Freq.DAILY), withDate.repeat)
        assertEquals(LocalDateTime.of(2026, 10, 27, 0, 0), withDate.due)

        val workdayCalendar = QuickAdd.parse("整理工作日历", now)
        assertEquals("整理工作日历", workdayCalendar.title)
        assertNull(workdayCalendar.repeat)
        assertNull(workdayCalendar.due)
        assertTrue(workdayCalendar.tokens.isEmpty())

        val everydayLiteral = QuickAdd.parse("everyday carry", now)
        assertEquals("everyday carry", everydayLiteral.title)
        assertNull(everydayLiteral.repeat)
        assertNull(everydayLiteral.due)
        assertTrue(everydayLiteral.tokens.isEmpty())

        val outOfRangeMonthly = QuickAdd.parse("每月32号 交水电费", now)
        assertEquals("每月32号 交水电费", outOfRangeMonthly.title)
        assertNull(outOfRangeMonthly.repeat)
        assertNull(outOfRangeMonthly.due)

        val zeroMonthly = QuickAdd.parse("每月0日 交水电费", now)
        assertEquals("每月0日 交水电费", zeroMonthly.title)
        assertNull(zeroMonthly.repeat)
        assertNull(zeroMonthly.due)
    }

    @Test
    fun dismissRecurrenceTokenDoesNotRematchDateSubstring() {
        val weekly = QuickAdd.parse("每周五 复盘", now, ignoredTokens = setOf(QuickToken("每周五", QuickTokenKind.REPEAT)))
        assertEquals("每周五 复盘", weekly.title)
        assertNull(weekly.repeat)
        assertNull(weekly.due)
        assertTrue(weekly.tokens.isEmpty())

        val monthly = QuickAdd.parse("每月15号 复盘", now, ignoredTokens = setOf(QuickToken("每月15号", QuickTokenKind.REPEAT)))
        assertEquals("每月15号 复盘", monthly.title)
        assertNull(monthly.repeat)
        assertNull(monthly.due)
        assertTrue(monthly.tokens.isEmpty())

        val batch =
            QuickAdd.parseLines(
                "每天 晨跑\n每周五 交周报",
                now,
                QuickAddConfig.DEFAULT,
                ignoredTokens = setOf(QuickToken("每周五", QuickTokenKind.REPEAT)),
            )
        assertEquals(2, batch.size)
        assertEquals("晨跑", batch[0].result.title)
        assertEquals(Recurrence(freq = Freq.DAILY), batch[0].result.repeat)
        assertEquals("每周五 交周报", batch[1].result.title)
        assertNull(batch[1].result.repeat)
        assertNull(batch[1].result.due)
    }

    @Test
    fun dismissTimeRangeTokenDoesNotRematchTimeSubstring() {
        val r =
            QuickAdd.parse(
                "明天 14:00-16:00 组会",
                now,
                ignoredTokens = setOf(QuickToken("14:00-16:00", QuickTokenKind.TIME)),
            )
        assertEquals("14:00-16:00 组会", r.title)
        assertEquals(LocalDateTime.of(2026, 10, 27, 0, 0), r.due)
        assertFalse(r.dueHasTime)
        assertNull(r.blockStart)
        assertNull(r.blockMinutes)
        assertEquals(listOf(QuickToken("明天", QuickTokenKind.DATE)), r.tokens)

        val cn =
            QuickAdd.parse(
                "下午2点-4点 实验",
                now,
                ignoredTokens = setOf(QuickToken("下午2点-4点", QuickTokenKind.TIME)),
            )
        assertEquals("下午2点-4点 实验", cn.title)
        assertNull(cn.due)
        assertFalse(cn.dueHasTime)
        assertNull(cn.blockStart)
        assertNull(cn.blockMinutes)
        assertTrue(cn.tokens.isEmpty())
    }
}
