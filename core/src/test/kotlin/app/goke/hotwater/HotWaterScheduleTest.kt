package app.goke.hotwater

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class HotWaterScheduleTest {
    @Test
    fun winterBoundaryIncludesDec1ThroughMar1Inclusive() {
        assertFalse(HotWaterSchedule.isWinterDate(LocalDate.of(2026, 11, 30)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2026, 12, 1)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2026, 12, 31)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2027, 1, 1)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2027, 2, 28)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2028, 2, 29)))
        assertTrue(HotWaterSchedule.isWinterDate(LocalDate.of(2027, 3, 1)))
        assertFalse(HotWaterSchedule.isWinterDate(LocalDate.of(2027, 3, 2)))
    }

    @Test
    fun windowsMatchWinterAndNonWinterSchedules() {
        val winter = HotWaterSchedule.windowsForDate(LocalDate.of(2026, 12, 27))
        assertEquals(listOf("07:00–08:30", "12:00–14:00", "17:30–24:00"), winter.map { it.rangeLabel })

        val summer = HotWaterSchedule.windowsForDate(LocalDate.of(2026, 6, 15))
        assertEquals(listOf("12:00–14:00", "17:30–24:00"), summer.map { it.rangeLabel })
    }

    @Test
    fun statusAtDetectsSupplyingEndingSoonAndOffPeriods() {
        // 冬季早间供水中
        val morning = HotWaterSchedule.statusAt(LocalDateTime.of(2026, 12, 27, 7, 15))
        assertTrue(morning.isWinter)
        assertTrue(morning.isSupplying)
        assertEquals(HotWaterSlotKind.MORNING, morning.activeWindow?.kind)
        assertEquals(75, morning.minutesUntilEnd)
        assertFalse(morning.isEndingSoon)
        assertEquals(HotWaterSlotKind.NOON, morning.nextWindow.kind)

        // 午间即将停水
        val endingSoon = HotWaterSchedule.statusAt(LocalDateTime.of(2026, 12, 27, 13, 45))
        assertTrue(endingSoon.isSupplying)
        assertTrue(endingSoon.isEndingSoon)
        assertEquals(15, endingSoon.minutesUntilEnd)
        assertEquals(HotWaterSlotKind.EVENING, endingSoon.nextWindow.kind)

        // 下午未供水
        val afternoonOff = HotWaterSchedule.statusAt(LocalDateTime.of(2026, 12, 27, 15, 0))
        assertFalse(afternoonOff.isSupplying)
        assertNull(afternoonOff.activeWindow)
        assertEquals(HotWaterSlotKind.EVENING, afternoonOff.nextWindow.kind)

        // 晚间供水中，下一时段为次日冬季早间
        val evening = HotWaterSchedule.statusAt(LocalDateTime.of(2027, 2, 28, 23, 0))
        assertTrue(evening.isSupplying)
        assertEquals(60, evening.minutesUntilEnd)
        assertEquals(HotWaterSlotKind.MORNING, evening.nextWindow.kind)
        assertEquals(LocalDateTime.of(2027, 3, 1, 7, 0), evening.nextWindowStart)

        // 3月1日晚间供水中，次日 3月2日不再是冬季，下一时段为 12:00 午间
        val lastWinterEvening = HotWaterSchedule.statusAt(LocalDateTime.of(2027, 3, 1, 20, 0))
        assertTrue(lastWinterEvening.isWinter)
        assertEquals(HotWaterSlotKind.NOON, lastWinterEvening.nextWindow.kind)
        assertEquals(LocalDateTime.of(2027, 3, 2, 12, 0), lastWinterEvening.nextWindowStart)
    }

    @Test
    fun transitionTimesForDateCoversWindowStartEndingSoonAndWindowEnd() {
        val winterDate = LocalDate.of(2026, 12, 27)
        assertEquals(
            listOf(
                LocalDateTime.of(2026, 12, 27, 7, 0),
                LocalDateTime.of(2026, 12, 27, 8, 10),
                LocalDateTime.of(2026, 12, 27, 8, 30),
                LocalDateTime.of(2026, 12, 27, 12, 0),
                LocalDateTime.of(2026, 12, 27, 13, 40),
                LocalDateTime.of(2026, 12, 27, 14, 0),
                LocalDateTime.of(2026, 12, 27, 17, 30),
                LocalDateTime.of(2026, 12, 27, 23, 40),
                LocalDateTime.of(2026, 12, 28, 0, 0),
            ),
            HotWaterSchedule.transitionTimesForDate(winterDate),
        )

        val nonWinterDate = LocalDate.of(2026, 6, 15)
        assertEquals(
            listOf(
                LocalDateTime.of(2026, 6, 15, 12, 0),
                LocalDateTime.of(2026, 6, 15, 13, 40),
                LocalDateTime.of(2026, 6, 15, 14, 0),
                LocalDateTime.of(2026, 6, 15, 17, 30),
                LocalDateTime.of(2026, 6, 15, 23, 40),
                LocalDateTime.of(2026, 6, 16, 0, 0),
            ),
            HotWaterSchedule.transitionTimesForDate(nonWinterDate),
        )
    }
}
