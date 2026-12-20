package app.goke.core

import app.goke.core.parcel.ParcelPlaceHighlight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParcelPlaceHighlightTest {
    private fun highlights(text: String): List<String> = ParcelPlaceHighlight.findHighlights(text).map { it.slice(text) }

    @Test
    fun directionalNumberedFengchaoAndBeehive() {
        assertEquals(listOf("西区左侧3号丰巢"), highlights("梅苑西区左侧3号丰巢"))
        assertEquals(listOf("右侧2号丰巢柜"), highlights("教学楼右侧2号丰巢柜"))
        assertEquals(listOf("左侧1号蜂巢柜前"), highlights("梅苑三饭左侧1号蜂巢柜前"))
        assertEquals(listOf("西门8号蜂巢柜前"), highlights("西门8号蜂巢柜前"))
        assertEquals(listOf("右侧5号丰巢智能柜"), highlights("南区食堂右侧5号丰巢智能柜"))
        assertEquals(listOf("11号丰巢柜前"), highlights("11号丰巢柜前"))
        assertEquals(listOf("丰巢左侧3号柜"), highlights("梅苑丰巢左侧3号柜"))
        assertEquals(listOf("丰巢柜右侧"), highlights("梅苑丰巢柜右侧"))
    }

    @Test
    fun realCorpusAddressesFromParcelRuleTest() {
        assertEquals(listOf("西区11号丰巢柜前代收点"), highlights("梅苑西区11号丰巢柜前代收点"))
        assertEquals(listOf("南门岗亭旁丰巢柜"), highlights("翠湖苑南门岗亭旁丰巢柜"))
        assertEquals(listOf("三号楼一层快递柜"), highlights("梅苑三号楼一层快递柜"))
        assertEquals(listOf("一层B柜"), highlights("梅苑三饭一层B柜"))
        assertEquals(listOf("东门顺丰摊位"), highlights("梅苑东门顺丰摊位"))
        assertEquals(listOf("三号楼一层妈妈驿站"), highlights("梅苑三号楼一层妈妈驿站"))
        assertEquals(listOf("三号楼一层驿站"), highlights("梅苑三号楼一层驿站"))
        assertEquals(listOf("1号店"), highlights("梅苑三饭1号店"))
        assertEquals(listOf("1号岗亭保安室旁"), highlights("首创禧瑞阅府1号岗亭保安室旁"))
        assertEquals(listOf("西区驿站"), highlights("梅苑西区驿站"))
        assertEquals(listOf("西门驿站门口"), highlights("梅苑西门驿站门口"))
        assertEquals(listOf("东门代收点"), highlights("翠湖苑东门代收点"))
        assertEquals(listOf("西区妈妈驿站"), highlights("梅苑西区妈妈驿站"))
        assertEquals(listOf("西门送档口"), highlights("梅苑西门送档口"))
        assertEquals(listOf("北门菜鸟驿站"), highlights("大学城北门菜鸟驿站"))
        assertEquals(listOf("4号丰巢前面中通快递点"), highlights("广工西区三饭4号丰巢前面中通快递点"))
    }

    @Test
    fun stationAndShelfAndMultiZonePatterns() {
        assertEquals(listOf("菜鸟驿站"), highlights("菜鸟驿站"))
        assertEquals(listOf("菜鸟驿站3号货架"), highlights("菜鸟驿站3号货架"))
        assertEquals(listOf("2栋1层菜鸟驿站"), highlights("东苑2栋1层菜鸟驿站"))
        assertEquals(listOf("A区2排3号柜"), highlights("A区2排3号柜"))
        assertEquals(listOf("二号门右侧快递柜旁"), highlights("二号门右侧快递柜旁"))
        assertEquals(listOf("西区11号丰巢柜前代收点"), highlights("梅苑西区11号丰巢柜前代收点 · 递管家"))
    }

    @Test
    fun fallbackForBuildingOrDirectionWithoutLockerKeyword() {
        assertEquals(listOf("三号楼一层"), highlights("梅苑三号楼一层"))
        assertEquals(listOf("右侧"), highlights("教学楼右侧"))
    }

    @Test
    fun noHighlightForPlainCompanyOrBlankOrDates() {
        assertTrue(ParcelPlaceHighlight.findHighlights("").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("   ").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("顺丰").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("中通快递").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("韵达").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("待取快递").isEmpty())
        assertTrue(ParcelPlaceHighlight.findHighlights("11月3号 18:00").isEmpty())
    }

    @Test
    fun spansAreValidAndOrdered() {
        val text = "梅苑西区11号丰巢柜前代收点"
        val spans = ParcelPlaceHighlight.findHighlights(text)
        assertEquals(1, spans.size)
        val span = spans.single()
        assertTrue(span.start in 0 until span.endExclusive)
        assertTrue(span.endExclusive <= text.length)
        assertEquals("西区11号丰巢柜前代收点", span.slice(text))
    }

    @Test
    fun extractKeyLocationReturnsOnlyHighlightOrFallback() {
        assertEquals("西区左侧3号丰巢", ParcelPlaceHighlight.extractKeyLocation("梅苑西区左侧3号丰巢"))
        assertEquals("左侧1号蜂巢柜前", ParcelPlaceHighlight.extractKeyLocation("梅苑三饭左侧1号蜂巢柜前"))
        assertEquals("西区11号丰巢柜前代收点", ParcelPlaceHighlight.extractKeyLocation("梅苑西区11号丰巢柜前代收点 · 递管家"))
        assertEquals("顺丰", ParcelPlaceHighlight.extractKeyLocation("  顺丰  "))
        assertEquals("", ParcelPlaceHighlight.extractKeyLocation("   "))
    }
}
