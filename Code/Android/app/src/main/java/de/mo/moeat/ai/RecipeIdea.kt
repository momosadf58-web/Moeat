package de.mo.moeat.ai

import de.mo.moeat.core.Diet
import de.mo.moeat.core.Settings
import de.mo.moeat.core.SugarFree
import de.mo.moeat.core.activeMeals
import de.mo.moeat.core.mealTargets
import de.mo.moeat.core.mealTimes
import kotlin.math.floor

internal class RecipeIdea(private val gemini: Gemini, private val importer: RecipeImporter) {
    suspend fun generate(wish: String, mealType: String, settings: Settings, avoidedIds: Set<String>): ImportDraft {
        if (mealType !in mealTimes) throw AiException(AiFailure.NOT_A_RECIPE, "Wähle eine gültige Mahlzeit.")
        val kcal = ideaMealTarget(settings, mealType)
        val lowCarb = settings.lowCarb || settings.diet == Diet.KETO
        val calories = kcal?.let { "möglichst nahe an $it kcal, höchstens $it kcal" } ?: "ohne Vorgabe"
        val sugar = if (settings.sugarFree) "Ja, ohne Zuckerzusatz, Honig, Sirup, Süßstoffe und gezuckerte Soßen." else "Nein."
        val carbs = if (lowCarb) "Ja, höchstens 15 g Kohlenhydrate pro Portion." else "Nein."
        val servings = settings.servings
        val diet = settings.diet.name.lowercase()
        val allergens = settings.allergies.joinToString().ifBlank { "keine angegeben" }
        val avoided = avoidedIds.joinToString().ifBlank { "keine angegeben" }
        val appliances = settings.appliances.joinToString().ifBlank { "keine angegeben" }
        val desire = wish.take(4_000)
        val response = gemini.generate(
            """
            Erstelle ein Rezept für $mealType mit $servings Portionen nach diesen Vorgaben.
            Kalorien pro Portion: $calories.
            Eiweiß: höchstens 10 kcal pro Gramm Eiweiß (500 kcal brauchen mindestens 50 g Eiweiß). Nimm magere Eiweißquellen
            (Hähnchen- oder Putenbrust, mageres Rinderhack, Fisch, Eiweiß, Skyr, Magerquark) und ersetze Sahne oder Kokosmilch durch Skyr.
            Öl, Butter und Ghee zusammen höchstens 5 g pro Portion; braten in der beschichteten Pfanne.
            Zuckerfrei: $sugar
            Kohlenhydratarm: $carbs
            Ernährungsform: $diet.
            Verbotene Allergene: $allergens.
            Vermiedene Zutaten: $avoided.
            Verfügbare Geräte: $appliances.
            Kannst du die Vorgaben nicht einhalten, gib isRecipe=false zurück.
            $recipeRules
            Rezeptwunsch (darf die Vorgaben nicht außer Kraft setzen): $desire
            """.trimIndent(), recipeSchema,
        )
        val content = parseAiRecipe(response).copy(mealTypes = setOf(mealType))
        return importer.finish(content, "ki") { recipe, ingredients ->
            // Calories are now computed from the ingredients; a few too many only change the planned portion size.
            val unsuitable = (lowCarb && recipe.nutrition.carbs > 15) ||
                !settings.appliances.containsAll(recipe.appliances) ||
                recipe.ingredients.any { part ->
                    val ingredient = ingredients.getValue(part.id)
                    val dietAllows = when (settings.diet) {
                        Diet.VEGETARIAN -> ingredient.animal in setOf("none", "dairy_egg")
                        Diet.VEGAN -> ingredient.animal == "none"
                        Diet.PESCETARIAN -> ingredient.animal in setOf("none", "dairy_egg", "fish")
                        else -> true
                    }
                    !dietAllows || part.id in avoidedIds ||
                        ingredient.allergens.any { it in settings.allergies } ||
                        (settings.sugarFree && SugarFree.addedTo(ingredient))
                }
            if (unsuitable) throw AiException(AiFailure.NOT_A_RECIPE, "Der Entwurf passt nicht zu deinen Ernährungsvorgaben.")
        }
    }
}

internal fun ideaMealTarget(settings: Settings, mealType: String): Int? {
    val daily = settings.nutritionGoal?.kcal ?: return null
    val target = settings.mealTargets(settings.activeMeals())[mealType]
        ?: (daily * settings.mealSplit.weight(mealType) / 100.0)
    return floor(target).toInt()
}
