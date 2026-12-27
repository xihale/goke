package app.goke.core.agenda

import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.model.Snapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CountdownScheduleTest {
    private val today = LocalDate.of(2026, 6, 1)

    private fun countdownEvent(
        id: String,
        title: String,
        date: LocalDate,
        kind: EventKind = EventKind.COUNTDOWN,
        important: Boolean = false,
        category: String = "",
        deletedAt: Long? = null,
        recurrence: Recurrence? = null,
    ): Event =
        Event(
            id = id,
            title = title,
            start = date.atStartOfDay(),
            end = date.atTime(23, 59),
            allDay = true,
            category = category,
            kind = kind,
            important = important,
            deletedAt = deletedAt,
            recurrence = recurrence,
        )

    @Test
    fun `collects countdown and exam events while ignoring normal, shift, and deleted events`() {
        val snap =
            Snapshot(
                events =
                    listOf(
                        countdownEvent("c1", "CET-6", today.plusDays(14), EventKind.COUNTDOWN),
                        countdownEvent("e1", "Linear Algebra Final", today.plusDays(5), EventKind.EXAM),
                        countdownEvent("n1", "Club Meeting", today.plusDays(2), EventKind.NORMAL),
                        countdownEvent("s1", "Holiday Shift", today.plusDays(3), EventKind.SHIFT),
                        countdownEvent("d1", "Deleted Milestone", today.plusDays(1), EventKind.COUNTDOWN, deletedAt = 100L),
                    ),
            )

        val state = CountdownSchedule.build(snap, today)
        assertEquals(listOf("e1", "c1"), state.upcoming.map { it.id })
        assertTrue(state.completed.isEmpty())
    }

    @Test
    fun `pins important milestones to top before sorting remaining by soonest date`() {
        val snap =
            Snapshot(
                events =
                    listOf(
                        countdownEvent("soon", "Tomorrow Quiz", today.plusDays(1), EventKind.EXAM, important = false),
                        countdownEvent("pin-later", "Graduation", today.plusDays(120), EventKind.COUNTDOWN, important = true),
                        countdownEvent("pin-sooner", "Graduate Exam", today.plusDays(60), EventKind.COUNTDOWN, important = true),
                        countdownEvent("mid", "CET-6", today.plusDays(14), EventKind.COUNTDOWN, important = false),
                    ),
            )

        val state = CountdownSchedule.build(snap, today)
        assertEquals(listOf("pin-sooner", "pin-later", "soon", "mid"), state.upcoming.map { it.id })
        assertEquals(listOf("pin-sooner", "pin-later"), state.pinnedUpcoming.map { it.id })
        assertEquals(listOf("soon", "mid"), state.unpinnedUpcoming.map { it.id })
    }

    @Test
    fun `archives past milestones in reverse chronological order and supports filtering`() {
        val snap =
            Snapshot(
                events =
                    listOf(
                        countdownEvent("today", "Defense Day", today, EventKind.COUNTDOWN),
                        countdownEvent("past-old", "Midterm", today.minusDays(20), EventKind.EXAM),
                        countdownEvent("past-recent", "Project Demo", today.minusDays(2), EventKind.COUNTDOWN),
                        countdownEvent("exam-future", "OS Final", today.plusDays(10), EventKind.EXAM),
                    ),
            )

        val state = CountdownSchedule.build(snap, today)
        assertEquals(listOf("today", "exam-future"), state.upcoming.map { it.id })
        assertEquals(0L, state.upcoming.first().daysRemaining)
        assertEquals(listOf("past-recent", "past-old"), state.completed.map { it.id })
        assertEquals(-2L, state.completed.first().daysRemaining)

        val customOnly = state.filtered(CountdownFilter.CUSTOM)
        assertEquals(listOf("today"), customOnly.upcoming.map { it.id })
        assertEquals(listOf("past-recent"), customOnly.completed.map { it.id })

        val examOnly = state.filtered(CountdownFilter.EXAM)
        assertEquals(listOf("exam-future"), examOnly.upcoming.map { it.id })
        assertEquals(listOf("past-old"), examOnly.completed.map { it.id })
    }

    @Test
    fun `resolves recurring yearly countdown to next upcoming date`() {
        val pastBirthday =
            countdownEvent(
                id = "bday",
                title = "Birthday",
                date = LocalDate.of(2025, 8, 15),
                recurrence = Recurrence(freq = Freq.YEARLY, interval = 1),
            )
        val state = CountdownSchedule.build(Snapshot(events = listOf(pastBirthday)), today)
        assertEquals(1, state.upcoming.size)
        assertEquals(LocalDate.of(2026, 8, 15), state.upcoming.first().targetDate)
        assertTrue(state.completed.isEmpty())
    }

    @Test
    fun `widget target resolution supports auto mode, pinned selection, and fallback when deleted`() {
        val snap =
            Snapshot(
                events =
                    listOf(
                        countdownEvent("c1", "CET-6", today.plusDays(14)),
                        countdownEvent("c2", "Kaoyan", today.plusDays(200)),
                    ),
            )
        val state = CountdownSchedule.build(snap, today)

        val auto = state.resolveWidgetTarget(null)
        assertEquals("c1", auto.entry?.id)
        assertFalse(auto.fellBackFromMissingSelection)

        val pinned = state.resolveWidgetTarget("c2")
        assertEquals("c2", pinned.entry?.id)
        assertFalse(pinned.fellBackFromMissingSelection)

        val fallback = state.resolveWidgetTarget("deleted-id")
        assertEquals("c1", fallback.entry?.id)
        assertTrue(fallback.fellBackFromMissingSelection)

        val emptyFallback = CountdownScheduleState().resolveWidgetTarget("deleted-id")
        assertNull(emptyFallback.entry)
        assertTrue(emptyFallback.fellBackFromMissingSelection)
    }

    @Test
    fun `ExamSchedule build remains strictly limited to EXAM events`() {
        val snap =
            Snapshot(
                events =
                    listOf(
                        countdownEvent("c1", "CET-6", today.plusDays(14), EventKind.COUNTDOWN),
                        countdownEvent("e1", "Algorithms", today.plusDays(5), EventKind.EXAM),
                    ),
            )
        val examState = ExamSchedule.build(snap, LocalDateTime.of(2026, 6, 1, 9, 0))
        assertEquals(listOf("event:e1"), examState.upcoming.map { it.key })
    }
}
