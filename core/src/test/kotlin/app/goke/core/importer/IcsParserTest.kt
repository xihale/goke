package app.goke.core.importer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class IcsParserTest {
    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun `unfold handles CRLF CR LF and mixed line endings`() {
        val expected = listOf("BEGIN:VCALENDAR", "SUMMARY:HelloWorld", "END:VCALENDAR")

        val crlf = "BEGIN:VCALENDAR\r\nSUMMARY:Hello\r\n World\r\nEND:VCALENDAR\r\n"
        val cr = "BEGIN:VCALENDAR\rSUMMARY:Hello\r World\rEND:VCALENDAR\r"
        val lf = "BEGIN:VCALENDAR\nSUMMARY:Hello\n World\nEND:VCALENDAR\n"
        val mixed = "BEGIN:VCALENDAR\r\nSUMMARY:Hello\r\tWorld\nEND:VCALENDAR"

        assertEquals(expected, IcsParser.unfold(crlf))
        assertEquals(expected, IcsParser.unfold(cr))
        assertEquals(expected, IcsParser.unfold(lf))
        assertEquals(expected, IcsParser.unfold(mixed))
    }

    @Test
    fun `unfold handles deep continuation lines with space and tab prefixes`() {
        val segmentCount = 500
        val payload =
            buildString {
                append("DESCRIPTION:start")
                for (i in 0 until segmentCount) {
                    val prefix = if (i % 2 == 0) ' ' else '\t'
                    append("\r\n")
                    append(prefix)
                    append("seg").append(i)
                }
                // Single-char continuation lines (empty after removing leading space/tab)
                append("\r\n \r\n\t\r\n end")
            }

        val unfolded = IcsParser.unfold(payload)
        assertEquals(1, unfolded.size)
        val expected =
            buildString {
                append("DESCRIPTION:start")
                for (i in 0 until segmentCount) {
                    append("seg").append(i)
                }
                append("end")
            }
        assertEquals(expected, unfolded.single())
    }

    @Test
    fun `unfold skips empty lines without splitting active folded property`() {
        val input =
            "BEGIN:VEVENT\r\n" +
                "\r\n" +
                "DESCRIPTION:Part1\r\n" +
                "\r\n" +
                "\n" +
                "\r" +
                " Part2\n" +
                "\n" +
                "\tPart3\r\n" +
                "\r\n" +
                "END:VEVENT\r\n\r\n"

        assertEquals(
            listOf("BEGIN:VEVENT", "DESCRIPTION:Part1Part2Part3", "END:VEVENT"),
            IcsParser.unfold(input),
        )
        assertEquals(emptyList<String>(), IcsParser.unfold(""))
        assertEquals(emptyList<String>(), IcsParser.unfold("\r\n\n\r\r\n"))
    }

    @Test
    fun `unfold preserves leading whitespace on first non-empty line verbatim`() {
        val leadingSpace = "  FIRST:line\r\n second"
        assertEquals(listOf("  FIRST:linesecond"), IcsParser.unfold(leadingSpace))

        val leadingTabAfterEmpty = "\r\n\n\tFIRST:line\n\tsecond\nNEXT:value"
        assertEquals(listOf("\tFIRST:linesecond", "NEXT:value"), IcsParser.unfold(leadingTabAfterEmpty))
    }

    @Test
    fun `parseDt covers DATE UTC TZID floating and malformed values`() {
        val ics =
            """
            BEGIN:VCALENDAR
            PRODID:-//Goke//Test//EN
            BEGIN:VEVENT
            UID:all-day-param
            SUMMARY:AllDayParam
            DTSTART;VALUE=DATE:20260901
            DTEND;VALUE=DATE:20260902
            END:VEVENT
            BEGIN:VEVENT
            UID:all-day-compact
            SUMMARY:AllDayCompact
            DTSTART:20260903
            END:VEVENT
            BEGIN:VEVENT
            UID:utc-event
            SUMMARY:UtcEvent
            DTSTART:20260901T003000Z
            DTEND:20260901T020000Z
            END:VEVENT
            BEGIN:VEVENT
            UID:tzid-event
            SUMMARY:TzidEvent
            DTSTART;TZID=America/New_York:20260901T080000
            DTEND;TZID=Invalid/Zone:20260901T210000
            END:VEVENT
            BEGIN:VEVENT
            UID:floating-event
            SUMMARY:FloatingEvent
            DTSTART:20260901T141500
            END:VEVENT
            BEGIN:VEVENT
            UID:bad-start
            SUMMARY:BadStart
            DTSTART:not-a-date
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()

        val result = IcsParser.parse(ics, shanghai)
        assertTrue(result.ok)
        val events = result.value!!.events.associateBy { it.uid }

        val allDayParam = events.getValue("all-day-param")
        assertTrue(allDayParam.allDay)
        assertEquals(LocalDateTime.of(2026, 9, 1, 0, 0), allDayParam.start)
        assertEquals(LocalDateTime.of(2026, 9, 2, 0, 0), allDayParam.end)

        val allDayCompact = events.getValue("all-day-compact")
        assertTrue(allDayCompact.allDay)
        assertEquals(LocalDateTime.of(2026, 9, 3, 0, 0), allDayCompact.start)

        val utcEvent = events.getValue("utc-event")
        assertFalse(utcEvent.allDay)
        assertEquals(LocalDateTime.of(2026, 9, 1, 8, 30), utcEvent.start)
        assertEquals(LocalDateTime.of(2026, 9, 1, 10, 0), utcEvent.end)

        val tzidEvent = events.getValue("tzid-event")
        assertFalse(tzidEvent.allDay)
        // America/New_York in Sep is EDT (UTC-4), Asia/Shanghai is UTC+8 -> +12h
        assertEquals(LocalDateTime.of(2026, 9, 1, 20, 0), tzidEvent.start)
        // Invalid TZID falls back to targetZone (no offset shift)
        assertEquals(LocalDateTime.of(2026, 9, 1, 21, 0), tzidEvent.end)

        val floatingEvent = events.getValue("floating-event")
        assertFalse(floatingEvent.allDay)
        assertEquals(LocalDateTime.of(2026, 9, 1, 14, 15), floatingEvent.start)

        val badStart = events.getValue("bad-start")
        assertNull(badStart.start)
        assertEquals(listOf(ImportWarning.InvalidEventStartTime("BadStart")), result.warnings)
    }

    @Test
    fun `parseUntil handles DATE UTC floating and invalid values`() {
        assertEquals(
            LocalDate.of(2026, 12, 31).atTime(LocalTime.MAX),
            IcsParser.parseUntil("20261231", shanghai),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 31, 23, 59, 59),
            IcsParser.parseUntil("20261231T155959Z", shanghai),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 31, 18, 30, 0),
            IcsParser.parseUntil("20261231T183000", shanghai),
        )
        assertNull(IcsParser.parseUntil("invalid", shanghai))
        assertNull(IcsParser.parseUntil("", shanghai))
    }

    @Test
    fun `parseTriggerMinutes handles standard durations signs and invalid values`() {
        assertEquals(18, IcsParser.parseTriggerMinutes("-PT18M"))
        assertEquals(60, IcsParser.parseTriggerMinutes("-PT1H"))
        assertEquals(1440, IcsParser.parseTriggerMinutes("-P1D"))
        assertEquals(1440 + 120 + 30, IcsParser.parseTriggerMinutes("  -P1DT2H30M15S  "))
        assertEquals(-15, IcsParser.parseTriggerMinutes("PT15M"))
        assertEquals(0, IcsParser.parseTriggerMinutes("-PT0M"))
        assertNull(IcsParser.parseTriggerMinutes("15M"))
        assertNull(IcsParser.parseTriggerMinutes("20260901T080000Z"))
        assertNull(IcsParser.parseTriggerMinutes(""))
    }

    @Tag("benchmark")
    @Test
    fun `benchmark multi-megabyte folded ICS parse and verify linear scaling`() {
        val smallFixture = buildFoldedIcsFixture(eventCount = 120, foldedLinesPerDescription = 120)
        val largeFixture = buildFoldedIcsFixture(eventCount = 480, foldedLinesPerDescription = 120)
        val sizeRatio = largeFixture.length.toDouble() / smallFixture.length.toDouble()

        // Warmup JIT
        repeat(2) {
            val res = IcsParser.parse(smallFixture, shanghai)
            assertTrue(res.ok)
            assertEquals(120, res.value!!.events.size)
        }

        val iterations = 3
        var smallTotalNs = 0L
        var largeTotalNs = 0L
        repeat(iterations) {
            val t0 = System.nanoTime()
            val smallRes = IcsParser.parse(smallFixture, shanghai)
            smallTotalNs += System.nanoTime() - t0
            assertNotNull(smallRes.value)
            assertEquals(120, smallRes.value!!.events.size)

            val t1 = System.nanoTime()
            val largeRes = IcsParser.parse(largeFixture, shanghai)
            largeTotalNs += System.nanoTime() - t1
            assertNotNull(largeRes.value)
            assertEquals(480, largeRes.value!!.events.size)
        }

        val smallMs = smallTotalNs / 1_000_000.0 / iterations
        val largeMs = largeTotalNs / 1_000_000.0 / iterations
        val timeRatio = largeMs / smallMs.coerceAtLeast(0.001)

        println(
            "IcsParser benchmark: " +
                "small(${smallFixture.length / 1024} KiB)=${"%.2f".format(smallMs)}ms, " +
                "large(${largeFixture.length / 1024} KiB)=${"%.2f".format(largeMs)}ms, " +
                "sizeRatio=${"%.2f".format(sizeRatio)}x, " +
                "timeRatio=${"%.2f".format(timeRatio)}x",
        )
        // Large fixture is ~4x larger; linear scaling should stay well below quadratic (16x).
        assertTrue(timeRatio < sizeRatio * 2.5, "Expected near-linear scaling, got timeRatio=$timeRatio for sizeRatio=$sizeRatio")
    }

    private fun buildFoldedIcsFixture(
        eventCount: Int,
        foldedLinesPerDescription: Int,
    ): String =
        buildString(eventCount * foldedLinesPerDescription * 75) {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Goke//Benchmark//EN\r\n")
            append("X-WR-CALNAME:Benchmark Calendar\r\n")
            val chunk = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            for (i in 0 until eventCount) {
                val day = (i % 28) + 1
                val dayStr = day.toString().padStart(2, '0')
                append("BEGIN:VEVENT\r\n")
                append("UID:bench-").append(i).append("@goke.app\r\n")
                append("SUMMARY:Event ").append(i).append("\r\n")
                append("DTSTART:202609").append(dayStr).append("T010000Z\r\n")
                append("DTEND:202609").append(dayStr).append("T023000Z\r\n")
                append("RRULE:FREQ=WEEKLY;UNTIL=20261231T155959Z\r\n")
                append("DESCRIPTION:Header-").append(i)
                for (k in 0 until foldedLinesPerDescription) {
                    append("\r\n ").append(chunk)
                }
                append("\r\n")
                append("BEGIN:VALARM\r\n")
                append("ACTION:DISPLAY\r\n")
                append("TRIGGER:-PT15M\r\n")
                append("END:VALARM\r\n")
                append("END:VEVENT\r\n")
            }
            append("END:VCALENDAR\r\n")
        }
}
