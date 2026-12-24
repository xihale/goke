package app.goke.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.goke.core.model.Freq
import app.goke.core.model.Recurrence
import app.goke.core.todo.QuickAddResult
import app.goke.core.todo.QuickToken
import app.goke.core.todo.QuickTokenKind
import app.goke.ui.screens.QuickAddDraftState
import app.goke.ui.screens.QuickOverride
import app.goke.ui.screens.TaskSchedule
import app.goke.ui.screens.WhenPanelResult
import app.goke.ui.screens.WhenPick
import app.goke.ui.screens.pruneDismissedTokensOnFieldChange
import app.goke.ui.screens.toTaskSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class QuickAddDraftStateTest {
    private val sampleDate = LocalDate.of(2026, 5, 10)
    private val sampleTime = LocalTime.of(14, 30)

    private fun sampleParsed(
        remindMinutesList: List<Int> = emptyList(),
        repeat: Recurrence? = null,
    ): QuickAddResult =
        QuickAddResult(
            title = "复习线代",
            due = LocalDateTime.of(sampleDate, sampleTime),
            dueHasTime = true,
            priority = 0,
            listName = null,
            tags = emptyList(),
            remindMinutesList = remindMinutesList,
            repeat = repeat,
        )

    @Test
    fun toQuickOverrideReturnsNullWhenNoPanelOverridesExist() {
        val state = QuickAddDraftState()
        assertFalse(state.hasPanelOverrides)
        assertNull(state.toQuickOverride())
    }

    @Test
    fun toQuickOverrideBuildsExpectedRecurrenceForDailyWeeklyAndYearly() {
        val state = QuickAddDraftState()
        state.panelWhen = WhenPick(sampleDate, sampleTime, minutes = 45)
        state.setPanelRemind(listOf(5, 15), persistent = true)
        state.panelFreq = Freq.DAILY
        state.panelInterval = 0
        state.panelUntil = sampleDate.plusDays(30)
        state.panelByDays = setOf(1, 3, 5)
        state.panelByMonths = setOf(5, 11)

        assertTrue(state.hasPanelOverrides)
        assertEquals(
            QuickOverride(
                whenPick = WhenPick(sampleDate, sampleTime, minutes = 45),
                remindList = listOf(5, 15),
                persistent = true,
                repeat =
                    Recurrence(
                        freq = Freq.DAILY,
                        interval = 1,
                        byDays = emptySet(),
                        until = sampleDate.plusDays(30),
                        byMonths = emptySet(),
                    ),
            ),
            state.toQuickOverride(),
        )

        state.panelFreq = Freq.WEEKLY
        state.panelInterval = 2
        assertEquals(
            Recurrence(
                freq = Freq.WEEKLY,
                interval = 2,
                byDays = setOf(1, 3, 5),
                until = sampleDate.plusDays(30),
                byMonths = emptySet(),
            ),
            state.toQuickOverride()?.repeat,
        )

        state.panelFreq = Freq.YEARLY
        assertEquals(
            Recurrence(
                freq = Freq.YEARLY,
                interval = 2,
                byDays = setOf(1, 3, 5),
                until = sampleDate.plusDays(30),
                byMonths = setOf(5, 11),
            ),
            state.toQuickOverride()?.repeat,
        )
    }

    @Test
    fun clearPanelStateResetsAllSchedulingOverrides() {
        val state = QuickAddDraftState()
        state.panelWhen = WhenPick(sampleDate, sampleTime)
        state.setPanelRemind(listOf(10), persistent = true)
        state.panelFreq = Freq.MONTHLY
        state.panelInterval = 3
        state.panelUntil = sampleDate.plusMonths(6)
        state.panelByDays = setOf(15)
        state.panelByMonths = setOf(6)

        state.clearPanelState()

        assertFalse(state.hasPanelOverrides)
        assertNull(state.panelWhen)
        assertTrue(state.panelRemindList.isEmpty())
        assertFalse(state.panelPersistent)
        assertNull(state.panelFreq)
        assertEquals(1, state.panelInterval)
        assertNull(state.panelUntil)
        assertTrue(state.panelByDays.isEmpty())
        assertTrue(state.panelByMonths.isEmpty())
        assertNull(state.toQuickOverride())
    }

    @Test
    fun applyWhenResultStripsDateTimeRepeatWhenClearingAll() {
        val state = QuickAddDraftState()
        val parsed =
            sampleParsed(
                remindMinutesList = listOf(10),
                repeat = Recurrence(Freq.WEEKLY),
            )
        val stripped = state.applyWhenResult(WhenPanelResult(whenPick = null), parsed)

        assertEquals(
            setOf(QuickTokenKind.DATE, QuickTokenKind.TIME, QuickTokenKind.REPEAT, QuickTokenKind.REMIND),
            stripped,
        )
        assertFalse(state.hasPanelOverrides)
    }

    @Test
    fun applyWhenResultStripsOnlyClearedParsedRemindAndRepeatWhenDatePresent() {
        val state = QuickAddDraftState()
        val parsed =
            sampleParsed(
                remindMinutesList = listOf(15),
                repeat = Recurrence(Freq.DAILY),
            )
        val result =
            WhenPanelResult(
                whenPick = WhenPick(sampleDate, sampleTime, minutes = 60),
                remindMinutesList = emptyList(),
                remindPersistent = false,
                freq = null,
            )

        val stripped = state.applyWhenResult(result, parsed)

        assertEquals(setOf(QuickTokenKind.REMIND, QuickTokenKind.REPEAT), stripped)
        assertEquals(WhenPick(sampleDate, sampleTime, minutes = 60), state.panelWhen)
        assertTrue(state.panelRemindList.isEmpty())
        assertNull(state.panelFreq)
    }

    @Test
    fun applyWhenResultDoesNotStripWhenRemindAndRepeatRemainSet() {
        val state = QuickAddDraftState()
        val parsed =
            sampleParsed(
                remindMinutesList = listOf(15),
                repeat = Recurrence(Freq.DAILY),
            )
        val result =
            WhenPanelResult(
                whenPick = WhenPick(sampleDate, null),
                remindMinutesList = listOf(5),
                remindPersistent = true,
                freq = Freq.WEEKLY,
                interval = 2,
                until = sampleDate.plusWeeks(4),
                byDays = setOf(2, 4),
                byMonths = setOf(5),
            )

        val stripped = state.applyWhenResult(result, parsed)

        assertTrue(stripped.isEmpty())
        assertEquals(WhenPick(sampleDate, null), state.panelWhen)
        assertEquals(listOf(5), state.panelRemindList)
        assertTrue(state.panelPersistent)
        assertEquals(Freq.WEEKLY, state.panelFreq)
        assertEquals(2, state.panelInterval)
        assertEquals(sampleDate.plusWeeks(4), state.panelUntil)
        assertEquals(setOf(2, 4), state.panelByDays)
        assertEquals(setOf(5), state.panelByMonths)
    }

    @Test
    fun pruneDismissedTokensOnFieldChangeOnlyPrunesWhenTextChanges() {
        val dismissed =
            setOf(
                QuickToken("1/2", QuickTokenKind.DATE),
                QuickToken("15:30", QuickTokenKind.TIME),
            )
        val current = TextFieldValue("看 1/2 决赛", TextRange(0))
        val cursorMoved = TextFieldValue("看 1/2 决赛", TextRange(3))
        val textEdited = TextFieldValue("看决赛", TextRange(3))

        assertEquals(dismissed, pruneDismissedTokensOnFieldChange(current, cursorMoved, dismissed))
        assertTrue(pruneDismissedTokensOnFieldChange(current, textEdited, dismissed).isEmpty())
    }

    @Test
    fun whenPickToTaskScheduleHandlesNullDateOnlyDueTimeAndTimeBlock() {
        val nullPick: WhenPick? = null
        assertEquals(
            TaskSchedule(blockStart = null, blockMinutes = null, due = null, dueHasTime = false),
            nullPick.toTaskSchedule(),
        )

        val dateOnly = WhenPick(sampleDate, start = null, minutes = null)
        assertEquals(
            TaskSchedule(
                blockStart = null,
                blockMinutes = null,
                due = LocalDateTime.of(sampleDate, LocalTime.of(23, 59)),
                dueHasTime = false,
            ),
            dateOnly.toTaskSchedule(),
        )

        val dueTime = WhenPick(sampleDate, start = sampleTime, minutes = null)
        assertEquals(
            TaskSchedule(
                blockStart = null,
                blockMinutes = null,
                due = LocalDateTime.of(sampleDate, sampleTime),
                dueHasTime = true,
            ),
            dueTime.toTaskSchedule(),
        )

        val timeBlock = WhenPick(sampleDate, start = sampleTime, minutes = 90)
        assertEquals(
            TaskSchedule(
                blockStart = LocalDateTime.of(sampleDate, sampleTime),
                blockMinutes = 90,
                due = LocalDateTime.of(sampleDate, LocalTime.of(16, 0)),
                dueHasTime = true,
            ),
            timeBlock.toTaskSchedule(),
        )

        val dateOnlyIgnoringMinutes = WhenPick(sampleDate, start = null, minutes = 60)
        assertEquals(
            TaskSchedule(
                blockStart = null,
                blockMinutes = null,
                due = LocalDateTime.of(sampleDate, LocalTime.of(23, 59)),
                dueHasTime = false,
            ),
            dateOnlyIgnoringMinutes.toTaskSchedule(),
        )
    }
}
