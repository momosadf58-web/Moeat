package de.mo.moeat.ui

import de.mo.moeat.core.Slot
import de.mo.moeat.core.WeekPlan
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanFromTodayTest {
    private val monday = LocalDate.parse("2026-11-23")

    @Test
    fun runningWeekPlansFromTodayWithAShareOfTheBudget() {
        val all = (0..6).toSet()
        val wednesday = monday.plusDays(2)
        assertEquals(all, daysFromToday(monday, monday, all))
        assertEquals(setOf(2, 3, 4, 5, 6), daysFromToday(monday, wednesday, all))
        assertEquals(all, daysFromToday(monday.plusWeeks(1), wednesday, all))
        assertEquals(emptySet<Int>(), daysFromToday(monday.minusWeeks(1), wednesday, all))
        assertEquals(7000, budgetFromToday(7000, monday, monday))
        assertEquals(5000, budgetFromToday(7000, monday, wednesday))
        assertEquals(7000, budgetFromToday(7000, monday.plusWeeks(1), wednesday))
        assertEquals(0, budgetFromToday(7000, monday.minusWeeks(1), wednesday))
        // Replanning Wednesday over a plan that keeps Monday: the full budget stays, so nothing looks "over".
        assertEquals(5000, weekBudget(WeekPlan("2026-11-23"), 7000, 5000))
        assertEquals(7000, weekBudget(WeekPlan("2026-11-23", listOf(Slot(0, "dinner", "x", 1))), 7000, 5000))
    }
}
