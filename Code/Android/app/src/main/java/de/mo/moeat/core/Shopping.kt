package de.mo.moeat.core

import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.roundToInt

internal fun Ingredient.toBase(qty: Double, unit: String): Double {
    if (unit == baseUnit) return qty
    val gramsPerPiece = gPerStk.takeIf { it > 0.0 } ?: 100.0
    val metric = qty * when (unit) {
        "g", "ml" -> 1.0
        "stk" -> gramsPerPiece
        "el" -> 15.0
        "tl" -> 5.0
        "prise" -> 0.5
        "bund" -> 30.0
        "dose" -> 400.0
        else -> error("Unknown unit: $unit")
    }
    return if (baseUnit == "stk") metric / gramsPerPiece else metric
}

private val aisles = listOf(
    "Obst & Gemüse", "Brot & Backwaren", "Fleisch & Fisch", "Milch & Eier", "Vorrat",
    "Gewürze", "Tiefkühl", "Getränke", "Sonstiges",
)
private val aisleCodes = listOf(
    "produce", "bakery", "meat_fish", "dairy_eggs", "pantry", "spices", "frozen", "drinks", "other",
)
private val aisleSlugs = listOf(
    "obst_gemuese", "brot_backwaren", "fleisch_fisch", "milch_eier", "vorrat",
    "gewuerze", "tiefkuehl", "getraenke", "sonstiges",
)

internal class Shopping(
    private val state: MoeatState,
    private val ingredients: Map<String, Ingredient>,
    private val recipes: Map<String, Recipe>,
    val markets: List<Market>,
) {
    private val selectedMarkets = markets.filter { it.id in state.settings.stores }
        .ifEmpty { markets.take(1) }

    private class Demand(var quantity: Double = 0.0, val recipeIds: MutableSet<String> = linkedSetOf())
    private data class Line(val ingredient: Ingredient, val demand: Demand, val packs: Int, val owned: Boolean)

    private fun stockOf(id: String): Double = state.amountOf(id) ?: 0.0

    /**
     * Stock for [week]'s list without what this list's checked items put there, so a checked item keeps its
     * packs on the list instead of jumping away.
     */
    private fun stockFor(id: String, week: String): Double =
        maxOf(0.0, stockOf(id) - (state.shopping[week]?.bought?.get(id) ?: 0.0) - (earlierUse(week)[id] ?: 0.0))

    private val earlierCache = java.util.concurrent.ConcurrentHashMap<String, Map<String, Double>>()

    /** What still uncooked meals of earlier weeks will take from the stock, so a later list does not count it twice. */
    private fun earlierUse(week: String): Map<String, Double> = earlierCache.getOrPut(week) {
        val used = hashMapOf<String, Double>()
        for ((start, plan) in state.weeks) {
            if (start >= week) continue
            for (slot in plan.slots) {
                if (slot.leftoverOf != null || slot.cooked) continue
                val recipe = recipes[slot.recipeId] ?: continue
                for ((ingredient, base) in parts(recipe)) {
                    used.merge(ingredient.id, base * slot.servings * slot.portionScale / recipe.servings, Double::plus)
                }
            }
        }
        used
    }

    fun servingCost(recipe: Recipe): Double {
        return selectedMarkets.map { servingCost(recipe, it) }.minOrNull() ?: servingCost(recipe, null)
    }

    private fun servingCost(recipe: Recipe, market: Market?): Double = recipe.ingredients.sumOf { part ->
        val ingredient = ingredients.getValue(part.id)
        if (state.enough(ingredient)) 0.0 else {
            val quantity = ingredient.toBase(part.qty, part.unit)
            quantity / packSize(ingredient) * (packPrice(ingredient, market) ?: 0) / recipe.servings
        }
    }

    /** Same result as pricing [lines] at the cheapest selected market, without building the lines. */
    fun total(plan: WeekPlan): Int = total(plan, null, "", 1.0)

    /**
     * Like [total] for [plan] with the cooking slot [swapKey] (if any) cooking [swapRecipe] at [swapScale],
     * so the planner can price a swap without copying the plan.
     */
    fun total(plan: WeekPlan, swapKey: String?, swapRecipe: String, swapScale: Double): Int {
        val removed = state.shopping[plan.weekStart]?.removed.orEmpty()
        val work = scratch.get()
        val quantity = work.quantity
        var count = 0
        fun add(recipeId: String, portions: Double) {
            val recipe = recipes[recipeId] ?: return
            if (portions <= 0.0) return
            val (index, base) = indexedParts(recipe)
            for (k in index.indices) {
                val i = index[k]
                if (removed.isNotEmpty() && ids[i] in removed) continue
                if (!work.seen[i]) {
                    work.seen[i] = true
                    work.touched[count++] = i
                }
                quantity[i] += base[k] * portions / recipe.servings
            }
        }
        for (slot in plan.slots) if (slot.leftoverOf == null) {
            if (slot.key == swapKey) add(swapRecipe, slot.servings * swapScale)
            else add(slot.recipeId, slot.servings * slot.portionScale)
        }
        for (extra in plan.extras) add(extra.recipeId, extra.servings.toDouble())
        val packs = IntArray(count) { n ->
            val i = work.touched[n]
            val missing = quantity[i] - stockAt[i]
            if (missing <= 1e-9) 0 else packCount(missing / packSize(ingredients.getValue(ids[i])), ownedAt[i])
        }
        fun cost(prices: IntArray): Int {
            var sum = 0
            for (n in 0 until count) if (packs[n] > 0) sum += packs[n] * prices[work.touched[n]]
            return sum
        }
        val result = if (selectedMarkets.isEmpty()) cost(neutralPrices) else selectedPrices.minOf(::cost)
        for (n in 0 until count) {
            val i = work.touched[n]
            quantity[i] = 0.0
            work.seen[i] = false
        }
        return result
    }

    private val ids = ingredients.keys.toList()
    private val indexOf = ids.withIndex().associate { it.value to it.index }
    private class Scratch(size: Int) {
        val quantity = DoubleArray(size)
        val seen = BooleanArray(size)
        val touched = IntArray(size)
    }
    private val scratch = ThreadLocal.withInitial { Scratch(ids.size) }
    private val ownedAt by lazy { BooleanArray(ids.size) { state.enough(ingredients.getValue(ids[it])) } }
    private val stockAt by lazy { DoubleArray(ids.size) { stockOf(ids[it]) } }
    // Unknown prices count as 0, as in the list total.
    private fun prices(market: Market?) = IntArray(ids.size) { packPrice(ingredients.getValue(ids[it]), market) ?: 0 }
    private val selectedPrices by lazy { selectedMarkets.map(::prices) }
    private val neutralPrices by lazy { prices(null) }
    private val indexedCache = java.util.concurrent.ConcurrentHashMap<String, Pair<IntArray, DoubleArray>>()

    private fun indexedParts(recipe: Recipe): Pair<IntArray, DoubleArray> = indexedCache.getOrPut(recipe.id) {
        val parts = parts(recipe)
        IntArray(parts.size) { indexOf.getValue(parts[it].first.id) } to DoubleArray(parts.size) { parts[it].second }
    }

    fun list(plan: WeekPlan, storeId: String?): ShoppingList {
        val saved = state.shopping[plan.weekStart] ?: ShoppingState()
        val lines = lines(plan)
        val market = if (storeId == null) cheapest(lines, selectedMarkets)
            else markets.first { it.id == storeId }
        val items = lines.map { (ingredient, demand, packs, owned) ->
            ShoppingItem(
                ingredient, demand.quantity, packs,
                if (owned) 0 else packPrice(ingredient, market)?.times(packs),
                demand.recipeIds.toSet(), ingredient.id in saved.checked,
            )
        }.sortedWith(compareBy<ShoppingItem> { it.checked }
            .thenBy { it.ingredient.name.de.lowercase() }.thenBy { it.ingredient.id })

        val covered = lines.filter { it.owned }.map { it.ingredient.id }.toSet()
        val (alreadyHave, toBuy) = items.partition { it.ingredient.id in covered }
        val grouped = toBuy.groupBy { item ->
            val aisle = item.ingredient.aisle
            when (aisle) {
                in aisles -> aisle
                in aisleCodes -> aisles[aisleCodes.indexOf(aisle)]
                in aisleSlugs -> aisles[aisleSlugs.indexOf(aisle)]
                else -> aisles.last()
            }
        }
        val ordered = aisles.filter { it in grouped }.associateWith { grouped.getValue(it) }
        return ShoppingList(market?.id, ordered, alreadyHave, saved.manual, total(lines, market))
    }

    fun compare(plan: WeekPlan): List<MarketComparison> {
        val lines = lines(plan)
        val sorted = markets.map { it to total(lines, it) }
            .sortedWith(compareBy<Pair<Market, Int>> { it.second }.thenBy { it.first.id })
        val cheapest = sorted.firstOrNull()?.second ?: return emptyList()
        return sorted.map { (market, cost) -> MarketComparison(market, cost, cost - cheapest) }
    }

    private fun cheapest(lines: List<Line>, choices: List<Market>): Market? =
        choices.minWithOrNull(compareBy<Market> { total(lines, it) }.thenBy { it.id })

    private fun total(lines: List<Line>, market: Market?): Int = lines.sumOf { line ->
        if (line.owned) 0 else line.packs * (packPrice(line.ingredient, market) ?: 0)
    }

    private fun lines(plan: WeekPlan): List<Line> {
        val removed = state.shopping[plan.weekStart]?.removed.orEmpty()
        val demand = linkedMapOf<String, Demand>()
        fun add(recipeId: String, portions: Double) {
            val recipe = recipes[recipeId] ?: return
            if (portions <= 0.0) return
            for ((ingredient, base) in parts(recipe)) {
                if (ingredient.id in removed) continue
                val need = demand.getOrPut(ingredient.id) { Demand() }
                need.quantity += base * portions / recipe.servings
                need.recipeIds += recipeId
            }
        }
        plan.slots.filter { it.leftoverOf == null }.forEach { add(it.recipeId, it.servings * it.portionScale) }
        plan.extras.forEach { add(it.recipeId, it.servings.toDouble()) }
        return demand.map { (id, need) ->
            val ingredient = ingredients.getValue(id)
            // Only what the stock does not cover is bought; a fully covered item counts as "already at home".
            val missing = need.quantity - stockFor(id, plan.weekStart)
            val owned = state.enough(ingredient) || missing <= 1e-9
            Line(ingredient, need, packCount(missing / packSize(ingredient), owned), owned)
        }
    }

    private fun packCount(ratio: Double, owned: Boolean): Int {
        if (owned) return 0
        val nearest = round(ratio)
        // Conversion and summation can put an exact pack boundary just above the integer.
        return ceil(if (kotlin.math.abs(ratio - nearest) <= 1e-10) nearest else ratio).toInt().coerceAtLeast(1)
    }

    // The planner prices thousands of candidate weeks, so unit conversions are done once per recipe and pack.
    private val partCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Ingredient, Double>>>()
    private val packCache = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** Known ingredients of [recipe] with positive amounts, converted to their base unit. */
    private fun parts(recipe: Recipe): List<Pair<Ingredient, Double>> = partCache.getOrPut(recipe.id) {
        recipe.ingredients.mapNotNull { part ->
            if (part.qty <= 0.0) return@mapNotNull null
            val ingredient = ingredients[part.id] ?: return@mapNotNull null
            ingredient to ingredient.toBase(part.qty, part.unit)
        }
    }

    private fun packSize(ingredient: Ingredient): Double = packCache.getOrPut(ingredient.id) {
        ingredient.toBase(ingredient.pack.size, ingredient.pack.unit).also { require(it.isFinite() && it > 0.0) }
    }

    private fun packPrice(ingredient: Ingredient, market: Market?): Int? {
        val overrides = state.priceOverrides[ingredient.id]
        return overrides?.get(market?.id) ?: overrides?.get("default")
            ?: ingredient.priceCents?.let { (it * (market?.priceIndex ?: 1.0)).roundToInt() }
    }
}
