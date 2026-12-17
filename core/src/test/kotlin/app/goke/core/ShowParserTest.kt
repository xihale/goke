package app.goke.core

import app.goke.core.show.ShowParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class ShowParserTest {
    private val now = LocalDateTime.of(2026, 12, 17, 19, 42)

    @Test
    fun parsesShowStartSampleSms() {
        val sms = "【秀动】演出将于12-25 20:30开演，进入票夹查看门票：https://t.showstart.com/L/1HgzVO"
        val info = ShowParser.parse(sms, now)
        assertNotNull(info)
        assertEquals("秀动演出", info!!.title)
        assertEquals(LocalDateTime.of(2026, 12, 25, 20, 30), info.start)
        assertEquals("秀动", info.platform)
        assertEquals("", info.venue)
        assertEquals("https://t.showstart.com/L/1HgzVO", info.ticketUrl)
    }

    @Test
    fun rollsOverYearWhenMonthDayAlreadyPassed() {
        val sms = "【秀动】演出将于01-05 20:00开演，进入票夹查看门票：https://t.showstart.com/L/abc"
        val info = ShowParser.parse(sms, now)
        assertNotNull(info)
        assertEquals(LocalDateTime.of(2027, 1, 5, 20, 0), info!!.start)
    }

    @Test
    fun parsesDamaiWithTitleAndVenue() {
        val sms = "【大麦】您购买的《2026巡回演唱会广州站》将于2026年12月28日(周一) 19:30在广州奥体中心体育场开演，请携带身份证入场。"
        val info = ShowParser.parse(sms, now)
        assertNotNull(info)
        assertEquals("2026巡回演唱会广州站", info!!.title)
        assertEquals(LocalDateTime.of(2026, 12, 28, 19, 30), info.start)
        assertEquals("大麦", info.platform)
        assertEquals("广州奥体中心体育场", info.venue)
    }

    @Test
    fun parsesMaoyanCornerBracketsAndChineseDate() {
        val sms = "【猫眼演出】您预订的「声音玩具2026巡演」将于12月25日20:00在MAOLivehouse广州开演，入场时间19:00"
        val info = ShowParser.parse(sms, now)
        assertNotNull(info)
        assertEquals("声音玩具2026巡演", info!!.title)
        assertEquals(LocalDateTime.of(2026, 12, 25, 20, 0), info.start)
        assertEquals("MAOLivehouse广州", info.venue)
    }

    @Test
    fun rejectsVerificationCodePresaleAndRefundSms() {
        assertNull(ShowParser.parse("【秀动】您的验证码为123456，请于12-25 20:30前使用。", now))
        assertNull(ShowParser.parse("【大麦】《某演唱会》将于12-25 12:00开抢，记得定好闹钟！", now))
        assertNull(ShowParser.parse("【票星球】您关注的演出将于12-25 14:00预售开票。", now))
        assertNull(ShowParser.parse("【秀动】您购买的12-25 20:30演出已退票成功，退款将原路返回。", now))
        assertNull(ShowParser.parse("【顺丰速运】您的快递已到驿站，请于12-25 20:30前凭取件码1234取件。", now))
    }
}
