package app.goke.core.subscription

import app.goke.core.agenda.Agenda
import app.goke.core.agenda.EventItem
import app.goke.core.model.Snapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarSubscriptionTest {
    @Test
    fun `webcal url normalizes to https and extracts suggested title`() {
        val res = SubscriptionUrlValidator.validate("  webcal://calendar.example.edu/feeds/holidays.ics  ")
        assertTrue(res is UrlValidationResult.Valid)
        val valid = res as UrlValidationResult.Valid
        assertEquals("https://calendar.example.edu/feeds/holidays.ics", valid.normalizedUrl)
        assertFalse(valid.isInsecureHttp)
        assertEquals("holidays", valid.suggestedTitle)
    }

    @Test
    fun `http url blocked unless explicitly confirmed`() {
        val blocked = SubscriptionUrlValidator.validate("http://campus.example.edu/cal.ics", allowInsecureHttp = false)
        assertEquals(UrlValidationResult.Invalid(UrlInvalidReason.INSECURE_HTTP_REQUIRES_CONFIRMATION), blocked)

        val allowed = SubscriptionUrlValidator.validate("http://campus.example.edu/cal.ics", allowInsecureHttp = true)
        assertTrue(allowed is UrlValidationResult.Valid)
        assertTrue((allowed as UrlValidationResult.Valid).isInsecureHttp)
    }

    @Test
    fun `unsupported schemes and blank urls are rejected`() {
        assertEquals(UrlValidationResult.Invalid(UrlInvalidReason.EMPTY), SubscriptionUrlValidator.validate("   "))
        assertEquals(
            UrlValidationResult.Invalid(UrlInvalidReason.UNSUPPORTED_SCHEME),
            SubscriptionUrlValidator.validate("file:///etc/passwd"),
        )
        assertEquals(
            UrlValidationResult.Invalid(UrlInvalidReason.MALFORMED),
            SubscriptionUrlValidator.validate("https://"),
        )
    }

    @Test
    fun `parses single and recurring VEVENTs and merges read-only overlay into Agenda`() {
        val ics =
            """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//Test//Feed//EN
            X-WR-CALNAME:University Academic Calendar
            BEGIN:VEVENT
            UID:holiday-1@test
            DTSTART;VALUE=DATE:20261001
            DTEND;VALUE=DATE:20261004
            SUMMARY:National Day Holiday
            END:VEVENT
            BEGIN:VEVENT
            UID:club-1@test
            DTSTART;TZID=Asia/Shanghai:20261005T190000
            DTEND;TZID=Asia/Shanghai:20261005T203000
            RRULE:FREQ=WEEKLY;COUNT=2
            SUMMARY:Robotics Club Meeting
            LOCATION:Lab 302
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()

        val parsed =
            IcsSubscriptionParser.parseFeed(
                subscriptionId = "feed-1",
                colorIndex = 2,
                icsText = ics,
                nowMillis = 1_700_000_000_000L,
                targetZone = ZoneId.of("Asia/Shanghai"),
            )
        assertTrue(parsed.ok)
        val feed = parsed.value!!
        assertEquals("University Academic Calendar", feed.calendarName)
        assertEquals(2, feed.events.size)
        assertTrue(feed.events.all { it.colorIndex == 2 && it.remindMinutes == null })
        assertTrue(feed.events.all { IcsSubscriptionParser.isSubscribedEventId(it.id) })

        val overlay = feed.events.map { SubscribedEvent("feed-1", "University Academic Calendar", it) }
        val agenda =
            Agenda.range(
                snapshot = Snapshot(),
                from = LocalDate.of(2026, 10, 1),
                to = LocalDate.of(2026, 10, 15),
                subscribedEvents = overlay,
            )

        // All-day 3-day holiday (Oct 1, 2, 3)
        for (day in 1..3) {
            val items = agenda[LocalDate.of(2026, 10, day)].orEmpty()
            assertEquals(1, items.size)
            val item = items.first() as EventItem
            assertTrue(item.readOnly)
            assertEquals("feed-1", item.subscriptionId)
            assertEquals("University Academic Calendar", item.subscriptionTitle)
            assertEquals("National Day Holiday", item.event.title)
            assertTrue(item.allDay)
        }
        // Recurring weekly club meeting on Oct 5 and Oct 12
        val oct5 = agenda[LocalDate.of(2026, 10, 5)]?.firstOrNull() as? EventItem
        val oct12 = agenda[LocalDate.of(2026, 10, 12)]?.firstOrNull() as? EventItem
        assertNotNull(oct5)
        assertNotNull(oct12)
        assertEquals("Robotics Club Meeting", oct5!!.event.title)
        assertEquals("Lab 302", oct5.event.location)
        assertTrue(oct12!!.readOnly)
    }

    @Test
    fun `subscription due calculation respects enabled flag and interval`() {
        val base =
            CalendarSubscription(
                id = "s1",
                url = "https://example.com/a.ics",
                title = "Test",
                enabled = true,
                refreshInterval = SubscriptionRefreshInterval.HOURS_6,
                lastCheckedAt = 1_000_000L,
            )
        assertFalse(base.isDue(1_000_000L + 5L * 3600_000L))
        assertTrue(base.isDue(1_000_000L + 6L * 3600_000L))
        assertFalse(base.copy(enabled = false).isDue(1_000_000L + 10L * 3600_000L))
        assertFalse(base.copy(refreshInterval = SubscriptionRefreshInterval.MANUAL).isDue(1_000_000L + 100L * 3600_000L))
    }
}
