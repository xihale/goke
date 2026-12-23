package app.goke.core

import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.todo.QuickAdd
import app.goke.core.todo.QuickAddConfig
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class QuickAddRegexCacheTest {
    private val now: LocalDateTime = LocalDateTime.of(2026, 10, 26, 8, 0)

    @Test
    fun switchingCustomRemindKeywordsUpdatesMatchingCleanly() {
        val cfgAlarm = QuickAddConfig(remindKeyword = "闹钟", remindMinutesList = listOf(10))
        val cfgPing = QuickAddConfig(remindKeyword = "ping", remindMinutesList = listOf(5))
        val cfgDefaultPadded = QuickAddConfig(remindKeyword = "  提醒  ")

        // Default -> Custom A
        val rDefault = QuickAdd.parse("明天下午3点 开会 提醒", now)
        assertEquals("开会", rDefault.title)
        assertEquals(listOf(0, 15), rDefault.remindMinutesList)
        assertFalse(rDefault.remindPersistent)

        val rAlarm = QuickAdd.parse("明天下午3点 开会 闹钟", now, cfgAlarm)
        assertEquals("开会", rAlarm.title)
        assertEquals(listOf(10), rAlarm.remindMinutesList)
        assertEquals(listOf(QuickToken("闹钟", QuickTokenKind.REMIND)), rAlarm.tokens.filter { it.kind == QuickTokenKind.REMIND })

        // Custom A should not match default keyword
        val rAlarmMiss = QuickAdd.parse("开会 提醒", now, cfgAlarm)
        assertEquals("开会 提醒", rAlarmMiss.title)
        assertTrue(rAlarmMiss.remindMinutesList.isEmpty())

        // Custom A -> Custom B (cache replacement)
        val rPing = QuickAdd.parse("提前15分钟ping! 交报告", now, cfgPing)
        assertEquals("交报告", rPing.title)
        assertEquals(listOf(15), rPing.remindMinutesList)
        assertTrue(rPing.remindPersistent)

        // Custom B should not match Custom A
        val rPingMiss = QuickAdd.parse("开会 闹钟", now, cfgPing)
        assertEquals("开会 闹钟", rPingMiss.title)
        assertTrue(rPingMiss.remindMinutesList.isEmpty())

        // Custom B -> Custom A again
        val rAlarmAgain = QuickAdd.parse("开会 闹钟20分钟!", now, cfgAlarm)
        assertEquals("开会", rAlarmAgain.title)
        assertEquals(listOf(20), rAlarmAgain.remindMinutesList)
        assertTrue(rAlarmAgain.remindPersistent)

        // Custom A -> Padded default keyword (normalized to DEFAULT_REMIND_KEYWORD)
        val rDefaultPadded = QuickAdd.parse("开会 提醒!", now, cfgDefaultPadded)
        assertEquals("开会", rDefaultPadded.title)
        assertEquals(listOf(0, 15), rDefaultPadded.remindMinutesList)
        assertTrue(rDefaultPadded.remindPersistent)
    }

    @Test
    fun customRemindKeywordWithRegexMetacharactersIsEscaped() {
        val metacharKeywords = listOf("r+d?", "[提醒]", "(a|b).*", "\$alert^", "remind.me\\now")
        for (kw in metacharKeywords) {
            val cfg = QuickAddConfig(remindKeyword = kw, remindMinutesList = listOf(12))

            val standalone = QuickAdd.parse("交作业 $kw", now, cfg)
            assertEquals("交作业", standalone.title, "standalone failed for keyword: $kw")
            assertEquals(listOf(12), standalone.remindMinutesList, "standalone minutes failed for: $kw")
            assertFalse(standalone.remindPersistent)

            val prefix = QuickAdd.parse("提前10分钟$kw! 交作业", now, cfg)
            assertEquals("交作业", prefix.title, "prefix failed for keyword: $kw")
            assertEquals(listOf(10), prefix.remindMinutesList, "prefix minutes failed for: $kw")
            assertTrue(prefix.remindPersistent)

            val suffix = QuickAdd.parse("交作业 ${kw}30分钟", now, cfg)
            assertEquals("交作业", suffix.title, "suffix failed for keyword: $kw")
            assertEquals(listOf(30), suffix.remindMinutesList, "suffix minutes failed for: $kw")
            assertFalse(suffix.remindPersistent)
        }

        // Verify regex metacharacters do NOT match unintended literals (e.g. "r+d?" must not match "rrd")
        val regexLikeCfg = QuickAddConfig(remindKeyword = "r+d?", remindMinutesList = listOf(10))
        val nonMatch = QuickAdd.parse("交作业 rrd", now, regexLikeCfg)
        assertEquals("交作业 rrd", nonMatch.title)
        assertTrue(nonMatch.remindMinutesList.isEmpty())
    }

    @Test
    fun emptyAndWhitespaceKeywordsSkipAllReminderMatching() {
        for (blankKw in listOf("", "   ", "\t\n ")) {
            val cfg = QuickAddConfig(remindKeyword = blankKw)
            val r = QuickAdd.parse("明天下午3点 交作业 提醒 提醒! 重要提醒 持续提醒 提前15分钟提醒", now, cfg)
            assertEquals("交作业 提醒 提醒! 重要提醒 持续提醒 提前15分钟提醒", r.title)
            assertEquals(LocalDateTime.of(2026, 10, 27, 15, 0), r.due)
            assertTrue(r.remindMinutesList.isEmpty())
            assertFalse(r.remindPersistent)
            assertTrue(r.tokens.none { it.kind == QuickTokenKind.REMIND })
        }
    }

    @Test
    fun parseLinesHandlesListMarkersAndIndentation() {
        val batch =
            QuickAdd.parseLines(
                """
                1. 准备期末复习 明天下午3点 #学习 @数学 !高 提醒30分钟
                  - 整理错题本 后天上午9点
                  * 刷真题卷
                2、提交实验报告 /物理 每周五 18:00
                • 买文具
                """.trimIndent(),
                now,
            )
        assertEquals(5, batch.size)

        assertNull(batch[0].parentIndex)
        assertEquals("准备期末复习", batch[0].result.title)
        assertEquals(3, batch[0].result.priority)
        assertEquals("学习", batch[0].result.listName)
        assertEquals(listOf("数学"), batch[0].result.tags)
        assertEquals(listOf(30), batch[0].result.remindMinutesList)

        assertEquals(0, batch[1].parentIndex)
        assertEquals("整理错题本", batch[1].result.title)

        assertEquals(0, batch[2].parentIndex)
        assertEquals("刷真题卷", batch[2].result.title)

        assertNull(batch[3].parentIndex)
        assertEquals("提交实验报告", batch[3].result.title)
        assertEquals("物理", batch[3].result.courseName)
        assertEquals(Recurrence(freq = Freq.WEEKLY, byDays = setOf(5)), batch[3].result.repeat)

        assertNull(batch[4].parentIndex)
        assertEquals("买文具", batch[4].result.title)
    }

    @Test
    fun benchmarkParseAndParseLinesRepresentativeInputs() {
        val inputs =
            listOf(
                "明天下午3点半 开组会 #工作 @重要 !高 提前15分钟提醒!",
                "每周五 晚上8点 提交周报 /软件工程 持续提醒",
                "10/28 差一刻九点 去图书馆自习 提醒30分钟",
                "2026-11-05 14:30 买车票 #生活 @出行 !2",
                "Standup every weekday 9:30 #eng",
                "普通待办事项没有任何日期或标签",
            )
        val multiLineBatch =
            """
            1. 准备课程汇报 下周三下午2点 #学习 @小组 !高 提醒!
              - 制作PPT 明天晚上8点
              - 核对实验数据 后天上午10点半
            2、整理报销发票 每月25号 #财务 提前1小时提醒
              * 收集电子发票
            3. 周末去跑步 每周六 7:30 #健康
            """.trimIndent()
        val customCfg = QuickAddConfig(remindKeyword = "闹钟", remindMinutesList = listOf(10))

        // Warmup JIT
        repeat(200) { i ->
            QuickAdd.parse(inputs[i % inputs.size], now)
            QuickAdd.parse("明天下午3点 开会 闹钟15分钟!", now, customCfg)
        }
        repeat(50) {
            QuickAdd.parseLines(multiLineBatch, now)
        }

        val parseIterations = 2_000
        val parseStartNs = System.nanoTime()
        var parseCheckSum = 0
        repeat(parseIterations) { i ->
            val r = QuickAdd.parse(inputs[i % inputs.size], now)
            parseCheckSum += r.title.length + r.tokens.size
        }
        val parseElapsedMs = (System.nanoTime() - parseStartNs) / 1_000_000.0

        val customIterations = 2_000
        val customStartNs = System.nanoTime()
        var customCheckSum = 0
        repeat(customIterations) {
            val r = QuickAdd.parse("明天下午3点 开会 闹钟15分钟!", now, customCfg)
            customCheckSum += r.title.length + r.remindMinutesList.size
        }
        val customElapsedMs = (System.nanoTime() - customStartNs) / 1_000_000.0

        val batchIterations = 500
        val batchStartNs = System.nanoTime()
        var batchCheckSum = 0
        repeat(batchIterations) {
            val items = QuickAdd.parseLines(multiLineBatch, now)
            batchCheckSum += items.size
        }
        val batchElapsedMs = (System.nanoTime() - batchStartNs) / 1_000_000.0

        assertTrue(parseCheckSum > 0)
        assertTrue(customCheckSum > 0)
        assertEquals(batchIterations * 6, batchCheckSum)
        println(
            "QuickAdd benchmark: " +
                "parse(${parseIterations}x)=${"%.2f".format(parseElapsedMs)}ms (${"%.3f".format(parseElapsedMs / parseIterations)}ms/op), " +
                "customParse(${customIterations}x)=${"%.2f".format(customElapsedMs)}ms (${"%.3f".format(customElapsedMs / customIterations)}ms/op), " +
                "parseLines(${batchIterations}x6 lines)=${"%.2f".format(batchElapsedMs)}ms (${"%.3f".format(batchElapsedMs / batchIterations)}ms/op)",
        )
    }
}
