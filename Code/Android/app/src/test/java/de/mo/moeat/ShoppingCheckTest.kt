package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoppingCheckTest {
    private val rice = Ingredient(id = "rice", name = LocalizedText("Reis"), aisle = "vorrat", baseUnit = "g",
        pack = Pack(500.0, "g"), priceCents = 100)
    private val recipe = Recipe(id = "r", source = "test", title = LocalizedText("Reis"), servings = 1,
        mealTypes = setOf("lunch"), nutrition = Nutrition(300.0, 6.0, 66.0, 0.5),
        ingredients = listOf(RecipeIngredient("rice", 80.0, "g")))
    private val week = "2026-11-23"
    private val plan = WeekPlan(week, listOf(Slot(0, "lunch", "r", 1), Slot(1, "lunch", "r", 1)))
    private val catalog = SeedCatalog(listOf(rice), listOf(recipe), listOf(Market("aldi_sued", "Aldi Süd", 1.0)))
    private fun riceLine(state: MoeatState) = Moeat(catalog, state.copy(weeks = mapOf(week to plan))).shoppingList(plan)
        .itemsByAisle.values.flatten().single { it.ingredient.id == "rice" }

    @Test
    fun checkingPutsThePackInStockAndTheItemStaysOnTheList() {
        val checked = MoeatState().withChecked(week, rice, 1, true)
        assertEquals(500.0, checked.amountOf("rice")!!, 1e-9)
        val line = riceLine(checked)
        assertEquals(1, line.packs)
        assertTrue(line.checked)
        val unchecked = checked.withChecked(week, rice, 1, false)
        assertNull(unchecked.amountOf("rice"))
        assertFalse("rice" in unchecked.stockIds)
    }

    @Test
    fun uncheckingTakesBackAtMostWhatIsLeftAndEnoughStaysEnough() {
        val checked = MoeatState(weeks = mapOf(week to plan)).withChecked(week, rice, 1, true)
        val cooked = checked.withCooked(week, "0:lunch", true, mapOf("r" to recipe), mapOf("rice" to rice))
        assertEquals(420.0, cooked.amountOf("rice")!!, 1e-9)
        assertFalse("rice" in cooked.withChecked(week, rice, 1, false).stockIds)
        val enough = MoeatState(foodMarks = stocked("rice")).withChecked(week, rice, 1, true)
        assertNull(enough.amountOf("rice"))
        assertTrue(enough.enough(rice))
        assertTrue("rice" in enough.withChecked(week, rice, 1, false).stockIds)
    }

    @Test
    fun nextWeeksListDoesNotCountStockThisWeekStillNeeds() {
        val nextWeek = "2026-11-30"
        val next = WeekPlan(nextWeek, listOf(Slot(0, "lunch", "r", 1)))
        val state = MoeatState(foodMarks = amounts(mapOf("rice" to 200.0)), weeks = mapOf(week to plan, nextWeek to next))
        val list = Moeat(catalog, state).shoppingList(next)
        assertTrue(list.itemsByAisle.values.flatten().any { it.ingredient.id == "rice" && it.packs == 1 })
    }
}
