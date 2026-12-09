package de.mo.moeat.ui

import de.mo.moeat.core.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextMealTest {
    private val breakfast = Slot(2, "breakfast", "oats", 1)
    private val lunch = Slot(2, "lunch", "soup", 1)
    private val snack = Slot(2, "snack", "fruit", 1)
    private val dinner = Slot(2, "dinner", "rice", 1)
    private val day = listOf(dinner, snack, lunch, breakfast)

    @Test
    fun followsTheClockAndKeepsAMealForTwoHoursAfterItsTime() {
        assertEquals(breakfast, nextMeal(day, 7 * 60))
        assertEquals(breakfast, nextMeal(day, 9 * 60 + 59))
        assertEquals(lunch, nextMeal(day, 10 * 60 + 1))
        assertEquals(snack, nextMeal(day, 16 * 60))
        assertEquals(dinner, nextMeal(day, 19 * 60))
        assertNull(nextMeal(day, 20 * 60 + 1))
    }

    @Test
    fun cookedMealsAreSkipped() {
        assertEquals(dinner, nextMeal(listOf(lunch.copy(cooked = true), dinner), 12 * 60))
        assertNull(nextMeal(listOf(lunch.copy(cooked = true)), 12 * 60))
        assertNull(nextMeal(emptyList(), 12 * 60))
    }
}
