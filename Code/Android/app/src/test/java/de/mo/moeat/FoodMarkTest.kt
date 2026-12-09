package de.mo.moeat

import de.mo.moeat.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Items in stock without an amount ("enough"). */
internal fun stocked(vararg ids: String): Map<String, FoodMark> = ids.associateWith { FoodMark(StockStatus.IN_STOCK) }

/** Items in stock with a known amount. */
internal fun amounts(amounts: Map<String, Double>): Map<String, FoodMark> =
    amounts.mapValues { FoodMark(StockStatus.IN_STOCK, it.value) }

class FoodMarkTest {
    private fun ingredient(id: String, staple: Boolean = false) = Ingredient(id = id, name = LocalizedText(id),
        aisle = "vorrat", baseUnit = "g", pack = Pack(500.0, "g"), priceCents = 100, staple = staple)
    private val salt = ingredient("salt", staple = true)
    private val milk = ingredient("milk", staple = true)
    private val rice = ingredient("rice")

    @Test
    fun oldPantryStockAndDislikesMoveIntoMarksOnce() {
        val old = MoeatState(pantry = setOf("rice", "carrot"), stock = mapOf("rice" to 300.0),
            settings = Settings(avoidIngredients = setOf("onion")))
        val moved = checkState(old).state
        assertEquals(FoodMark(StockStatus.IN_STOCK, 300.0), moved.foodMarks["rice"])
        assertEquals(FoodMark(StockStatus.IN_STOCK), moved.foodMarks["carrot"])
        assertEquals(FoodPreference.DISLIKE, moved.preference("onion"))
        assertTrue(moved.pantry.isEmpty() && moved.stock.isEmpty() && moved.settings.avoidIngredients.isEmpty())
        assertEquals(moved, checkState(moved).state)
    }

    @Test
    fun catalogStaplesAreAlwaysThereExceptFreshOnesAndCanBeSwitchedOff() {
        val state = MoeatState()
        assertEquals(StockStatus.ALWAYS_AVAILABLE, state.status(salt))
        assertEquals(StockStatus.NONE, state.status(milk))
        assertTrue(state.enough(salt))
        val off = state.withStatus(salt, "salt", StockStatus.NONE)
        assertEquals(StockStatus.NONE, off.status(salt))
        assertEquals(StockStatus.NONE, checkState(off).state.status(salt))
        assertTrue(off.withStatus(salt, "salt", StockStatus.ALWAYS_AVAILABLE).foodMarks.isEmpty())
    }

    @Test
    fun statusAndPreferenceAreIndependent() {
        val liked = MoeatState().withPreference("rice", FoodPreference.FAVORITE).toggleStock(rice, "rice")
        assertTrue("rice" in liked.stockIds)
        val removed = liked.toggleStock(rice, "rice")
        assertFalse("rice" in removed.stockIds)
        assertEquals(FoodPreference.FAVORITE, removed.preference("rice"))
        assertTrue(removed.toggleDislike("rice").avoided == setOf("rice"))
    }

    @Test
    fun buyingNeverTurnsEnoughIntoALimitedAmount() {
        val enough = MoeatState(foodMarks = stocked("rice"))
        assertEquals(enough, enough.withBought(rice, 500.0))
        assertEquals(MoeatState(), MoeatState().withBought(salt, 500.0))
        val limited = MoeatState(foodMarks = amounts(mapOf("rice" to 100.0))).withBought(rice, 500.0)
        assertEquals(600.0, limited.amountOf("rice")!!, 1e-9)
        assertEquals(500.0, MoeatState().withBought(rice, 500.0).amountOf("rice")!!, 1e-9)
    }

    @Test
    fun clearingAnAmountKeepsTheItemAsEnough() {
        val state = MoeatState(foodMarks = amounts(mapOf("rice" to 100.0))).withStock("rice", null)
        assertTrue("rice" in state.stockIds)
        assertNull(state.amountOf("rice"))
        assertTrue(state.enough(rice))
    }

    @Test
    fun cookingWithoutAPlanTakesTheAmounts() {
        val recipe = Recipe(id = "r", source = "test", title = LocalizedText("Reis"), servings = 2,
            mealTypes = setOf("lunch"), nutrition = Nutrition(400.0, 10.0, 80.0, 2.0),
            ingredients = listOf(RecipeIngredient("rice", 200.0, "g")))
        val (after, taken) = MoeatState(foodMarks = amounts(mapOf("rice" to 150.0)))
            .consumeRecipe(recipe, 1.0, mapOf("rice" to rice))
        assertEquals(mapOf("rice" to 100.0), taken)
        assertEquals(50.0, after.amountOf("rice")!!, 1e-9)
        assertEquals(150.0, after.restore(taken).amountOf("rice")!!, 1e-9)
    }

    @Test
    fun aStapleTakenOutOfStockOrUsedUpStaysAlwaysThere() {
        val tracked = MoeatState().withStock("salt", 100.0)
        assertEquals(StockStatus.IN_STOCK, tracked.status(salt))
        assertEquals(StockStatus.ALWAYS_AVAILABLE, tracked.toggleStock(salt, "salt").status(salt))
        assertEquals(StockStatus.ALWAYS_AVAILABLE, tracked.leaveStock("salt").status(salt))
    }
}
