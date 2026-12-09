package de.mo.moeat.core

internal val recipeUnits = setOf("g", "ml", "stk", "el", "tl", "prise", "bund", "dose")
private val baseUnits = setOf("g", "ml", "stk")

/** [kept] and [dropped] count the user's own recipes and ingredients. */
data class CheckedState(val state: MoeatState, val kept: Int, val dropped: Int)

internal fun Ingredient.isUsable(): Boolean = id.isNotBlank() && baseUnit in baseUnits &&
    name.values().any(String::isNotBlank) && pack.unit in recipeUnits &&
    toBase(pack.size, pack.unit).let { it.isFinite() && it > 0.0 }

internal fun Recipe.isUsable(): Boolean = id.isNotBlank() && title.values().any(String::isNotBlank) && servings > 0 &&
    ingredients.isNotEmpty() && ingredients.all { it.unit in recipeUnits && it.qty.isFinite() && it.qty > 0.0 }

/** Seed ingredients merged into another one on 25.11.2026; saved data may still use the old IDs. */
internal val mergedIngredientIds = mapOf(
    "eggplant" to "aubergine", "cider_vinegar" to "apple_cider_vinegar", "white_cabbage" to "cabbage",
    "canola_oil" to "rapeseed_oil", "condensed_milk" to "sweetened_condensed_milk", "starch" to "cornstarch",
    "phyllo_dough" to "filo_pastry", "instant_yeast" to "yeast", "squash" to "pumpkin",
)
private val renamedTags = mapOf("fresh" to "light", "fiber" to "high_fiber", "airfryer" to "air_fryer")

/** Moves saved references from merged ingredient IDs and renamed tags to the current ones; "high_protein" is no style. */
internal fun MoeatState.withCurrentIds(): MoeatState {
    fun Set<String>.ids() = mapTo(linkedSetOf()) { mergedIngredientIds[it] ?: it }
    fun Set<String>.tags() = mapTo(linkedSetOf()) { renamedTags[it] ?: it }
    val movedPrices = priceOverrides.filterKeys { it in mergedIngredientIds }
        .mapKeys { mergedIngredientIds.getValue(it.key) }.filterKeys { it !in priceOverrides }
    return copy(
        settings = settings.copy(avoidIngredients = settings.avoidIngredients.ids(), appliances = settings.appliances.tags(),
            vibes = settings.vibes.tags(), styles = settings.styles - "high_protein"),
        pantry = pantry.ids(),
        stock = stock.mapKeys { mergedIngredientIds[it.key] ?: it.key }.filterValues { it.isFinite() && it > 0.0 },
        foodMarks = foodMarks.entries.associate { (id, mark) ->
            (mergedIngredientIds[id] ?: id) to mark.copy(amountBase = mark.amountBase?.takeIf { it.isFinite() && it > 0.0 })
        },
        userRecipes = userRecipes.map { recipe ->
            recipe.copy(ingredients = recipe.ingredients.map { it.copy(id = mergedIngredientIds[it.id] ?: it.id) },
                vibes = recipe.vibes.tags(), appliances = recipe.appliances.tags())
        },
        priceOverrides = priceOverrides - mergedIngredientIds.keys + movedPrices,
        shopping = shopping.mapValues { (_, list) -> list.copy(checked = list.checked.ids(), removed = list.removed.ids()) },
    ).withFoodMarks()
}

/**
 * Cleans stored or imported state: drops pork, broken ingredients and recipes (and their plan slots)
 * and maps old allergy keys and ingredient IDs. With [knownIngredientIds], recipes must only use those or the user's own IDs.
 */
fun checkState(saved: MoeatState, knownIngredientIds: Set<String>? = null): CheckedState {
    val state = saved.withCurrentIds()
    val ingredients = state.userIngredients.filter { it.isUsable() && !NoPork.rejects(it) }
        .map { it.copy(allergens = Allergens.normalize(it.allergens)) }
    val keptIds = ingredients.mapTo(hashSetOf()) { it.id }
    val droppedIds = state.userIngredients.mapTo(hashSetOf()) { it.id } - keptIds
    val known = knownIngredientIds?.plus(keptIds)
    val all = state.userIngredients.associateBy { it.id }
    val recipes = state.userRecipes.filter { recipe ->
        recipe.isUsable() && !NoPork.rejects(recipe, all) &&
            recipe.ingredients.all { it.id !in droppedIds && (known == null || it.id in known) }
    }
    val rejected = state.userRecipes.mapTo(hashSetOf()) { it.id } - recipes.mapTo(hashSetOf()) { it.id }
    val cleaned = state.copy(
        settings = state.settings.copy(allergies = Allergens.normalize(state.settings.allergies)),
        userIngredients = ingredients,
        userRecipes = recipes,
        cookbooks = state.cookbooks.map { it.copy(recipeIds = it.recipeIds - rejected) },
        weeks = state.weeks.mapValues { (_, plan) ->
            val rejectedSlots = plan.slots.filter { it.recipeId in rejected }.mapTo(hashSetOf()) { it.key }
            plan.copy(slots = plan.slots.filterNot { it.key in rejectedSlots || it.leftoverOf in rejectedSlots },
                extras = plan.extras.filterNot { it.recipeId in rejected })
        },
    )
    val kept = ingredients.size + recipes.size
    return CheckedState(cleaned, kept, state.userIngredients.size + state.userRecipes.size - kept)
}

/** Weight in grams (ml count as g) for nutrition and main-ingredient detection. */
internal fun Ingredient.grams(qty: Double, unit: String): Double {
    val base = toBase(qty, unit)
    return if (baseUnit == "stk") base * (gPerStk.takeIf { it > 0 } ?: 100.0) else base
}

/** Nutrition as entered or imported is missing: such recipes are skipped by the planner while a kcal goal is active. */
val Recipe.nutritionIncomplete: Boolean get() = nutrition.kcal <= 0.0

/**
 * Nutrition per serving is always the sum of the ingredients (amount × value per 100 g, raw), never a stored
 * guess. Only while an ingredient is unknown or lacks kcal does the stored value stay.
 */
fun Recipe.withComputedNutrition(ingredients: Map<String, Ingredient>): Recipe =
    estimateNutrition(this, ingredients)?.let { copy(nutrition = it.rounded()) } ?: this

private fun Nutrition.rounded() = Nutrition(Math.round(kcal).toDouble(), Math.round(protein * 10) / 10.0,
    Math.round(carbs * 10) / 10.0, Math.round(fat * 10) / 10.0)

/** Per-serving nutrition from ingredient values, or null while an ingredient is unknown or lacks kcal. */
fun estimateNutrition(recipe: Recipe, ingredients: Map<String, Ingredient>): Nutrition? =
    recipe.ingredients.fold(Nutrition()) { total, part ->
        val ingredient = ingredients[part.id]?.takeUnless { it.kcalMissing } ?: return null
        val scale = ingredient.grams(part.qty, part.unit) / 100.0 / recipe.servings
        total + Nutrition(ingredient.kcal100, ingredient.protein100, ingredient.carbs100, ingredient.fat100).scaled(scale)
    }
