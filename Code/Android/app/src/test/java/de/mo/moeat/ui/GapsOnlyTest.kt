package de.mo.moeat.ui

import de.mo.moeat.core.Slot
import de.mo.moeat.core.WeekPlan
import org.junit.Assert.assertEquals
import org.junit.Test

class GapsOnlyTest {
    @Test
    fun keepsPlannedMealsAndAddsOnlyFreePlaces() {
        val old = WeekPlan("2026-11-23", listOf(Slot(0, "lunch", "mine", 1)))
        val draft = listOf(Slot(0, "lunch", "new", 1), Slot(0, "dinner", "rice", 1), Slot(1, "lunch", "soup", 1))
        assertEquals(listOf("0:dinner", "1:lunch"), gapsOnly(old, draft).map { it.key })
    }

    @Test
    fun dropsLeftoversWhoseDishWasNotAdded() {
        val old = WeekPlan("2026-11-23", listOf(Slot(0, "lunch", "mine", 1)))
        val draft = listOf(
            Slot(0, "lunch", "stew", 2), Slot(1, "lunch", "stew", 1, leftoverOf = "0:lunch"),
            Slot(0, "dinner", "curry", 2), Slot(1, "dinner", "curry", 1, leftoverOf = "0:dinner"),
        )
        assertEquals(listOf("0:dinner", "1:dinner"), gapsOnly(old, draft).map { it.key })
    }
}
