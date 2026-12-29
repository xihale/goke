package app.goke.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavHabitUnwindTest {
    @Test
    fun popDeletedHabitUnwindsEditAndMatchingDetailToHabits() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Habits)
        nav.push(Route.HabitDetail("H1"))
        nav.push(Route.HabitEdit("H1"))
        val editEntryId = nav.topEntry!!.id

        assertTrue(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertEquals(listOf(Route.Habits), nav.stack.map { it.route })
    }

    @Test
    fun popDeletedHabitUnwindsToRootTabWhenEnteredFromTodayOrTodo() {
        val nav = Nav(initialTab = Tab.TODAY)
        nav.push(Route.HabitDetail("H1"))
        nav.push(Route.HabitEdit("H1"))
        val editEntryId = nav.topEntry!!.id

        assertTrue(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertTrue(nav.stack.isEmpty())
        assertEquals(Tab.TODAY, nav.tab)
    }

    @Test
    fun popDeletedHabitPreservesPrecedingDetailForDifferentHabitId() {
        val nav = Nav(initialTab = Tab.TODO)
        nav.push(Route.HabitDetail("H2"))
        nav.push(Route.HabitEdit("H1"))
        val editEntryId = nav.topEntry!!.id

        assertTrue(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertEquals(listOf(Route.HabitDetail("H2")), nav.stack.map { it.route })
    }

    @Test
    fun popDeletedHabitWithoutPrecedingDetailOnlyPopsEdit() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Habits)
        nav.push(Route.HabitEdit("H1"))
        val editEntryId = nav.topEntry!!.id

        assertTrue(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertEquals(listOf(Route.Habits), nav.stack.map { it.route })
    }

    @Test
    fun popDeletedHabitWithEntryIdIsIdempotentOnRepeatCalls() {
        val nav = Nav(initialTab = Tab.ME)
        nav.push(Route.Habits)
        nav.push(Route.HabitDetail("H1"))
        nav.push(Route.HabitEdit("H1"))
        val editEntryId = nav.topEntry!!.id

        assertTrue(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertFalse(nav.popDeletedHabit(habitId = "H1", entryId = editEntryId))
        assertEquals(listOf(Route.Habits), nav.stack.map { it.route })
    }
}
