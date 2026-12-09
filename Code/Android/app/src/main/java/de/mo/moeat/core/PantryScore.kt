package de.mo.moeat.core

/** What a recipe ingredient is for the dish, with its weight in "how much of this dish is at home". */
enum class Role(val weight: Double) { PROTEIN(3.0), CARB(2.0), VEG(1.0), SPICE(0.2) }

/** Up to 15 % less than the recipe asks for still counts as enough. */
private const val TOLERANCE = 0.85

/** Golden protein rule: at most 10 kcal per gram of protein. */
const val GOLDEN_RATIO = 10.0

/** kcal per gram of protein, or null without protein. */
val Recipe.proteinRatio: Double?
    get() = nutrition.protein.takeIf { it > 0.5 }?.let { nutrition.kcal / it }

val Recipe.meetsGoldenRatio: Boolean get() = (proteinRatio ?: Double.MAX_VALUE) <= GOLDEN_RATIO

/** Classics, favorites and positively rated dishes may use up to 14 kcal per gram of protein. */
const val TOLERATED_RATIO = 14.0

/** The protein rule: at most 10 kcal/g, or at most 14 kcal/g for a liked dish. */
fun Recipe.meetsProteinRule(liked: Boolean): Boolean {
    val ratio = proteinRatio ?: Double.MAX_VALUE
    return ratio <= GOLDEN_RATIO || (liked && ratio <= TOLERATED_RATIO)
}

/**
 * Rates recipes by what is at home. An "enough" item (always there, or in stock without amount) covers any
 * need; a known amount covers its share. [used] are amounts already planned this week, so 500 g chicken do
 * not count for five days.
 */
internal class PantryScore(
    private val state: MoeatState,
    private val ingredients: Map<String, Ingredient>,
    private val found: Set<String> = emptySet(),
) {
    private val roleCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<RecipeIngredient, Role>>>()

    fun roles(recipe: Recipe): List<Pair<RecipeIngredient, Role>> = roleCache.getOrPut(recipe.id) { computeRoles(recipe) }

    private fun computeRoles(recipe: Recipe): List<Pair<RecipeIngredient, Role>> {
        val perServing = recipe.ingredients.map { part ->
            val ingredient = ingredients[part.id]
            part to (ingredient?.grams(part.qty, part.unit)?.div(recipe.servings) ?: 0.0)
        }
        val protein = perServing.sumOf { (part, g) -> g * (ingredients[part.id]?.protein100 ?: 0.0) / 100 }
        val carbs = perServing.sumOf { (part, g) -> g * (ingredients[part.id]?.carbs100 ?: 0.0) / 100 }
        return perServing.map { (part, grams) ->
            val ingredient = ingredients[part.id]
            val role = when {
                ingredient == null -> Role.VEG
                ingredient.aisle == "gewuerze" || grams < 5.0 || (ingredient.kcal100 < 1 && grams < 20) -> Role.SPICE
                ingredient.protein100 >= 8 && grams * ingredient.protein100 / 100 >= 0.3 * protein -> Role.PROTEIN
                ingredient.carbs100 >= 12 && grams * ingredient.carbs100 / 100 >= 0.3 * carbs -> Role.CARB
                else -> Role.VEG
            }
            part to role
        }
    }

    /** Share 0..1 of the need that is at home, after [used]. */
    fun coverage(part: RecipeIngredient, need: Double, used: Map<String, Double>): Double {
        val ingredient = ingredients[part.id] ?: return 0.0
        if (part.id in found || state.enough(ingredient)) return 1.0
        val available = (state.amountOf(part.id) ?: return 0.0) - (used[part.id] ?: 0.0)
        if (available <= 0.0) return 0.0
        return (available / (need * TOLERANCE)).coerceAtMost(1.0)
    }

    fun need(recipe: Recipe, part: RecipeIngredient, portions: Double): Double =
        ingredients[part.id]?.toBase(part.qty * portions / recipe.servings, part.unit) ?: 0.0

    data class Rating(val share: Double, val missing: Set<String>, val missingMain: Int, val proteinAtHome: Boolean)

    fun rate(recipe: Recipe, portions: Double, used: Map<String, Double> = emptyMap()): Rating {
        var have = 0.0
        var total = 0.0
        val missing = linkedSetOf<String>()
        var missingMain = 0
        var proteinAtHome = true
        for ((part, role) in roles(recipe)) {
            val covered = coverage(part, need(recipe, part, portions), used)
            have += role.weight * covered
            total += role.weight
            if (covered < 1.0) {
                missing += part.id
                if (role != Role.SPICE) missingMain++
                if (role == Role.PROTEIN) proteinAtHome = false
            }
        }
        return Rating(if (total > 0) have / total else 0.0, missing, missingMain, proteinAtHome)
    }

    /** Amounts the plan's cooking slots take, per ingredient in base units. */
    fun used(plan: WeekPlan, recipes: Map<String, Recipe>, except: String? = null): Map<String, Double> {
        val used = hashMapOf<String, Double>()
        for (slot in plan.slots) {
            if (slot.leftoverOf != null || slot.key == except || slot.cooked) continue
            val recipe = recipes[slot.recipeId] ?: continue
            for (part in recipe.ingredients) {
                used.merge(part.id, need(recipe, part, slot.servings * slot.portionScale), Double::plus)
            }
        }
        for (extra in plan.extras) {
            val recipe = recipes[extra.recipeId] ?: continue
            for (part in recipe.ingredients) used.merge(part.id, need(recipe, part, extra.servings.toDouble()), Double::plus)
        }
        return used
    }
}
