package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StockTest {
    private val rice = Ingredient(id = "rice", name = LocalizedText("Reis"), aisle = "vorrat", baseUnit = "g",
        pack = Pack(500.0, "g"), priceCents = 100)
    private val egg = Ingredient(id = "egg", name = LocalizedText("Ei"), aisle = "milch_eier", baseUnit = "stk",
        pack = Pack(10.0, "stk"), priceCents = 200)
    private val recipe = Recipe(id = "r", source = "test", title = LocalizedText("Reis mit Ei"), servings = 1,
        mealTypes = setOf("lunch"), nutrition = Nutrition(500.0, 20.0, 70.0, 10.0),
        ingredients = listOf(RecipeIngredient("rice", 80.0, "g"), RecipeIngredient("egg", 2.0, "stk")))
    private val ingredients = listOf(rice, egg).associateBy { it.id }
    private val recipes = mapOf("r" to recipe)
    private val week = "2026-11-23"

    private fun state(stock: Map<String, Double>, enough: Set<String> = emptySet()) =
        MoeatState(foodMarks = amounts(stock) + stocked(*enough.toTypedArray()), weeks = mapOf(week to WeekPlan(week, listOf(Slot(0, "lunch", "r", 1)))))

    @Test
    fun cookingTakesTheUsedAmountAndUndoGivesItBack() {
        val cooked = state(mapOf("rice" to 200.0)).withCooked(week, "0:lunch", true, recipes, ingredients)
        assertEquals(120.0, cooked.amountOf("rice")!!, 1e-9)
        assertEquals(mapOf("rice" to 80.0), cooked.weeks.getValue(week).slots.single().taken)
        val undone = cooked.withCooked(week, "0:lunch", false, recipes, ingredients)
        assertEquals(200.0, undone.amountOf("rice")!!, 1e-9)
        assertTrue(undone.weeks.getValue(week).slots.single().taken.isEmpty())
    }

    @Test
    fun aUsedUpItemLeavesThePantryAndItemsWithoutAmountStay() {
        val cooked = state(mapOf("rice" to 50.0), enough = setOf("egg")).withCooked(week, "0:lunch", true, recipes, ingredients)
        assertFalse("rice" in cooked.stockIds)
        assertTrue("egg" in cooked.stockIds)
        val undone = cooked.withCooked(week, "0:lunch", false, recipes, ingredients)
        assertEquals(50.0, undone.amountOf("rice")!!, 1e-9)
        assertTrue("rice" in undone.stockIds)
    }

    @Test
    fun theShoppingListBuysOnlyWhatTheStockLacks() {
        val plan = WeekPlan(week, listOf(Slot(0, "lunch", "r", 1), Slot(1, "lunch", "r", 1)))
        val catalog = SeedCatalog(listOf(rice, egg), listOf(recipe), listOf(Market("aldi_sued", "Aldi Süd", 1.0)))
        fun list(state: MoeatState) = Moeat(catalog, state.copy(weeks = mapOf(week to plan))).shoppingList(plan)
        val enough = list(MoeatState(foodMarks = amounts(mapOf("rice" to 500.0))))
        assertTrue(enough.alreadyHave.any { it.ingredient.id == "rice" })
        val short = list(MoeatState(foodMarks = amounts(mapOf("rice" to 100.0))))
        assertTrue(short.itemsByAisle.values.flatten().any { it.ingredient.id == "rice" && it.packs == 1 })
        assertEquals(enough.totalCents + 100, short.totalCents)
    }
}
