package de.mo.moeat.core

import kotlinx.serialization.Serializable

/** Whether an ingredient is at home. */
@Serializable
enum class StockStatus { NONE, ALWAYS_AVAILABLE, IN_STOCK }

/** Ingredient preference. DISLIKE is "mag ich nicht", BLOCKED excludes the ingredient from recipes. */
@Serializable
enum class FoodPreference { NEUTRAL, FAVORITE, DISLIKE, BLOCKED }

/**
 * Stock and preference for one ingredient. A missing [status] uses the catalog default (see [defaultStatus]), so a
 * new catalog staple reaches old data too and an explicit [StockStatus.NONE] switches a staple off.
 * [amountBase] is the known amount in the ingredient's base unit; null with [StockStatus.IN_STOCK] means "enough".
 */
@Serializable
data class FoodMark(
    val status: StockStatus? = null,
    val amountBase: Double? = null,
    val preference: FoodPreference = FoodPreference.NEUTRAL,
)

private const val EMPTY = 1e-6

/** Catalog staples that are fresh and therefore never "always there" by default. */
internal val freshStaples = setOf("milk", "semi_skimmed_milk", "butter")

/** Durable foods offered as "immer da" in one tap; fresh things (eggs, meat, milk) never. */
val alwaysSuggestions = listOf(
    "salt", "black_pepper", "cooking_oil", "olive_oil", "rice", "basmati_rice", "noodle", "spaghetti",
    "potato", "protein_wrap", "bread", "bread_roll", "bulgur", "rolled_oat", "flour", "sugar",
    "paprika", "cumin", "curry_powder", "garlic_powder", "all_purpose_seasoning", "vegetable_stock_cube",
    "tomato_puree", "canned_tomato", "soy_sauce", "mustard", "vinegar", "red_lentil", "chickpea",
)

internal fun defaultStatus(ingredient: Ingredient?): StockStatus =
    if (ingredient != null && ingredient.staple && ingredient.id !in freshStaples) StockStatus.ALWAYS_AVAILABLE
    else StockStatus.NONE

fun MoeatState.status(ingredient: Ingredient): StockStatus = foodMarks[ingredient.id]?.status ?: defaultStatus(ingredient)

/** Known amount of an item in stock, or null when there is none or "enough" without an amount. */
fun MoeatState.amountOf(id: String): Double? =
    foodMarks[id]?.takeIf { it.status == StockStatus.IN_STOCK }?.amountBase

/** At home in a sufficient amount: always there, or in stock without a known amount. */
fun MoeatState.enough(ingredient: Ingredient): Boolean = when (status(ingredient)) {
    StockStatus.ALWAYS_AVAILABLE -> true
    StockStatus.IN_STOCK -> amountOf(ingredient.id) == null
    StockStatus.NONE -> false
}

fun MoeatState.atHome(ingredient: Ingredient): Boolean = status(ingredient) != StockStatus.NONE

/** Items explicitly added to stock. */
val MoeatState.stockIds: Set<String>
    get() = foodMarks.filterValues { it.status == StockStatus.IN_STOCK }.keys

/** "Mag ich nicht" and blocked ingredients. Phase A keeps both hard; dislikes become soft later. */
val MoeatState.avoided: Set<String>
    get() = foodMarks.filterValues { it.preference == FoodPreference.DISLIKE || it.preference == FoodPreference.BLOCKED }.keys

fun MoeatState.preference(id: String): FoodPreference = foodMarks[id]?.preference ?: FoodPreference.NEUTRAL

/** Stores [mark] for [id]; a mark equal to "no mark" is removed so the file stays small. */
internal fun MoeatState.withMark(id: String, mark: FoodMark): MoeatState =
    if (mark == FoodMark()) copy(foodMarks = foodMarks - id) else copy(foodMarks = foodMarks + (id to mark))

private fun MoeatState.markOf(id: String) = foodMarks[id] ?: FoodMark()

/** Sets the status; the preference stays. A status equal to the catalog default is stored as "default". */
fun MoeatState.withStatus(ingredient: Ingredient?, id: String, status: StockStatus, amount: Double? = null): MoeatState {
    val stored = if (status == defaultStatus(ingredient) && status != StockStatus.IN_STOCK) null else status
    return withMark(id, markOf(id).copy(status = stored, amountBase = amount?.takeIf { status == StockStatus.IN_STOCK && it > EMPTY }))
}

fun MoeatState.withPreference(id: String, preference: FoodPreference): MoeatState =
    withMark(id, markOf(id).copy(preference = preference))

/** Toggles "mag ich nicht". */
fun MoeatState.toggleDislike(id: String): MoeatState =
    withPreference(id, if (preference(id) == FoodPreference.DISLIKE) FoodPreference.NEUTRAL else FoodPreference.DISLIKE)

/**
 * Takes an item out of the stock: back to the catalog default, so a staple stays "immer da" and the preference
 * stays. Only switching "immer da" off on purpose stores [StockStatus.NONE].
 */
fun MoeatState.leaveStock(id: String): MoeatState =
    withMark(id, markOf(id).copy(status = null, amountBase = null))

/** Toggles "im Vorrat" (without amount). Removing keeps the preference. */
fun MoeatState.toggleStock(ingredient: Ingredient?, id: String): MoeatState =
    if (foodMarks[id]?.status == StockStatus.IN_STOCK) leaveStock(id)
    else withStatus(ingredient, id, StockStatus.IN_STOCK)

/**
 * Sets or clears the known amount of [ingredientId]. A positive amount puts it in stock; null or zero keeps
 * it in stock as "enough" if it was there, as before.
 */
internal fun MoeatState.withStock(ingredientId: String, amount: Double?): MoeatState {
    val mark = markOf(ingredientId)
    return if (amount == null || amount <= EMPTY) {
        if (mark.status == StockStatus.IN_STOCK) withMark(ingredientId, mark.copy(amountBase = null)) else this
    } else withMark(ingredientId, mark.copy(status = StockStatus.IN_STOCK, amountBase = amount))
}

/**
 * Adds a bought amount. Something already "enough" (always there, or in stock without amount) stays
 * "enough": buying never turns it into a limited amount.
 */
internal fun MoeatState.withBought(ingredient: Ingredient, amount: Double): MoeatState {
    if (amount <= EMPTY || enough(ingredient)) return this
    return withStock(ingredient.id, (amountOf(ingredient.id) ?: 0.0) + amount)
}

/** Moves the old pantry, stock and avoid lists into [MoeatState.foodMarks] and empties them. Runs on every load. */
internal fun MoeatState.withFoodMarks(): MoeatState {
    if (pantry.isEmpty() && stock.isEmpty() && settings.avoidIngredients.isEmpty()) return this
    val marks = foodMarks.toMutableMap()
    for (id in pantry + stock.keys) {
        val old = marks[id] ?: FoodMark()
        if (old.status == null) marks[id] = old.copy(status = StockStatus.IN_STOCK,
            amountBase = stock[id]?.takeIf { it.isFinite() && it > EMPTY })
    }
    for (id in settings.avoidIngredients) {
        val old = marks[id] ?: FoodMark()
        if (old.preference == FoodPreference.NEUTRAL) marks[id] = old.copy(preference = FoodPreference.DISLIKE)
    }
    return copy(foodMarks = marks, pantry = emptySet(), stock = emptyMap(),
        settings = settings.copy(avoidIngredients = emptySet()))
}
