package de.mo.moeat.core

/** Amounts in stock live in [MoeatState.foodMarks] (see FoodMarks.kt). An item in stock without an amount counts as "enough". */
private const val EMPTY = 1e-6

/**
 * Takes what [portions] of [recipe] need from the known stock amounts and returns the new state and what was
 * taken. A used-up ingredient leaves the stock; its preference stays.
 */
internal fun MoeatState.consumeRecipe(
    recipe: Recipe, portions: Double, ingredients: Map<String, Ingredient>,
): Pair<MoeatState, Map<String, Double>> {
    var next = this
    val taken = linkedMapOf<String, Double>()
    for (part in recipe.ingredients) {
        val have = next.amountOf(part.id) ?: continue
        val ingredient = ingredients[part.id] ?: continue
        val need = ingredient.toBase(part.qty * portions / recipe.servings, part.unit)
        val take = minOf(have, need).takeIf { it > EMPTY } ?: continue
        taken[part.id] = (taken[part.id] ?: 0.0) + take
        val left = have - take
        next = if (left <= EMPTY) next.leaveStock(part.id)
        else next.withStock(part.id, left)
    }
    return next to taken
}

/**
 * Checks a shopping item of [week] off or on again. Checking puts the bought packs into the stock (an item
 * already "enough" stays so) and remembers the added amount; unchecking takes back at most what is still there.
 */
internal fun MoeatState.withChecked(week: String, ingredient: Ingredient, packs: Int, checked: Boolean): MoeatState {
    val list = shopping[week] ?: ShoppingState()
    if ((ingredient.id in list.checked) == checked) return this
    val before = amountOf(ingredient.id) ?: 0.0
    return if (checked) {
        val next = withBought(ingredient, packs * ingredient.toBase(ingredient.pack.size, ingredient.pack.unit))
        val added = (next.amountOf(ingredient.id) ?: 0.0) - before
        val bought = if (added > EMPTY) list.bought + (ingredient.id to (list.bought[ingredient.id] ?: 0.0) + added) else list.bought
        next.copy(shopping = next.shopping + (week to list.copy(checked = list.checked + ingredient.id, bought = bought)))
    } else {
        val take = minOf(list.bought[ingredient.id] ?: 0.0, before)
        val next = when {
            take <= EMPTY -> this
            before - take <= EMPTY -> leaveStock(ingredient.id)
            else -> withStock(ingredient.id, before - take)
        }
        next.copy(shopping = next.shopping + (week to list.copy(checked = list.checked - ingredient.id, bought = list.bought - ingredient.id)))
    }
}

/** Gives back what [consumeRecipe] took. */
internal fun MoeatState.restore(taken: Map<String, Double>): MoeatState =
    taken.entries.fold(this) { state, (id, amount) -> state.withStock(id, (state.amountOf(id) ?: 0.0) + amount) }

/**
 * Marks the slot [key] of the week [start] as cooked or not. Cooking takes the recipe's amounts from the
 * stock (only for ingredients with a known amount) and remembers what it took, so undoing gives back exactly
 * that. Leftover slots take nothing: their batch was cooked earlier.
 */
internal fun MoeatState.withCooked(
    start: String, key: String, cooked: Boolean,
    recipes: Map<String, Recipe>, ingredients: Map<String, Ingredient>,
): MoeatState {
    val plan = weeks[start] ?: return this
    val slot = plan.slots.firstOrNull { it.key == key } ?: return this
    if (slot.cooked == cooked) return this
    val (next, updated) = if (cooked) {
        val recipe = recipes[slot.recipeId]
        if (recipe != null && slot.leftoverOf == null) {
            val (after, taken) = consumeRecipe(recipe, slot.servings * slot.portionScale, ingredients)
            after to slot.copy(cooked = true, taken = taken)
        } else this to slot.copy(cooked = true, taken = emptyMap())
    } else restore(slot.taken) to slot.copy(cooked = false, taken = emptyMap())
    return next.copy(weeks = next.weeks + (start to plan.copy(slots = plan.slots.map { if (it.key == key) updated else it })))
}
