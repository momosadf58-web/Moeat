package de.mo.moeat.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.round

@Serializable
data class LocalizedText(val de: String = "", val en: String = "", val ar: String = "")

@Serializable
data class LocalizedSteps(
    val de: List<String> = emptyList(),
    val en: List<String> = emptyList(),
    val ar: List<String> = emptyList(),
)

@Serializable
data class Pack(val size: Double, val unit: String, val label: String = "")

/** Animal type of an imported ingredient nobody has classified yet. */
const val ANIMAL_UNKNOWN = "unknown"

@Serializable
data class Ingredient(
    val id: String,
    val name: LocalizedText,
    val aisle: String,
    val baseUnit: String,
    val gPerStk: Double = 0.0,
    val pack: Pack,
    val priceCents: Int? = null,
    val kcal100: Double = 0.0,
    val protein100: Double = 0.0,
    val carbs100: Double = 0.0,
    val fat100: Double = 0.0,
    val allergens: Set<String> = emptySet(),
    /** meat, fish, dairy_egg, none or [ANIMAL_UNKNOWN]. */
    val animal: String = "none",
    val staple: Boolean = false,
    val image: String? = null,
    /** BLS 4.0 code when the values per 100 g come from the Bundeslebensmittelschlüssel. */
    val bls: String? = null,
    /** Everyday names and spellings that also find this ingredient ("Hack", "Möhren", "Wrap"). */
    val aliases: List<String> = emptyList(),
    /** True for user ingredients whose kcal per 100 g nobody has entered yet. */
    val kcalMissing: Boolean = false,
)

@Serializable
data class RecipeIngredient(
    val id: String,
    val qty: Double,
    val unit: String,
    val note: LocalizedText? = null,
)

@Serializable
data class Nutrition(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
) {
    internal fun scaled(scale: Double) = Nutrition(kcal * scale, protein * scale, carbs * scale, fat * scale)
    internal operator fun plus(other: Nutrition) =
        Nutrition(kcal + other.kcal, protein + other.protein, carbs + other.carbs, fat + other.fat)
}

@Serializable
data class Recipe(
    val id: String,
    val source: String,
    val sourceUrl: String? = null,
    val image: String? = null,
    val title: LocalizedText,
    val category: String = "",
    val cuisine: String = "",
    val servings: Int,
    val prepMin: Int = 0,
    val cookMin: Int = 0,
    val mealTypes: Set<String>,
    val vibes: Set<String> = emptySet(),
    val diets: Set<String> = emptySet(),
    val appliances: Set<String> = emptySet(),
    val ingredients: List<RecipeIngredient>,
    val steps: LocalizedSteps = LocalizedSteps(),
    val nutrition: Nutrition,
)

typealias UserRecipe = Recipe

@Serializable
data class Market(val id: String, val name: String, val priceIndex: Double)

data class SeedCatalog(val ingredients: List<Ingredient>, val recipes: List<Recipe>, val stores: List<Market>) {
    // Checked once per loaded catalog, not on every state change.
    internal val usableIngredients by lazy { ingredients.filter { it.isUsable() && !NoPork.rejects(it) }.associateBy { it.id } }
    /** Seed nutrition is computed from the ingredients by Werkzeuge/rezeptdaten/naehrwerte-2026-11-28.py (RealSeedTest checks it). */
    internal val usableRecipes by lazy { recipes.filter { it.isUsable() && !NoPork.rejects(it, usableIngredients) } }
}

@Serializable
data class MacroSplit(val protein: Int = 30, val carbs: Int = 40, val fat: Int = 30)

/** Daily macronutrients in grams. */
data class MacroGrams(val protein: Int, val carbs: Int, val fat: Int)

/** Automatic fat: 25 % of the energy (DGE/EFSA range 20 to 35 %). */
const val AUTO_FAT_SHARE = 0.25

private fun Double.roundToIntIn(min: Int, max: Int) = Math.round(this).toInt().coerceIn(min, max)

@Serializable
enum class MacroPreset {
    @SerialName("balanced") BALANCED,
    @SerialName("high_protein") HIGH_PROTEIN,
    @SerialName("low_carb") LOW_CARB,
    @SerialName("custom") CUSTOM,
}

@Serializable
data class NutritionGoal(
    val kcal: Int,
    val preset: MacroPreset = MacroPreset.BALANCED,
    val customMacros: MacroSplit? = null,
    /** Daily protein in grams; when set it decides, and fat and carbohydrates follow (see [grams]). */
    val proteinGrams: Int? = null,
    /** Daily fat in grams; null means automatic (a quarter of the energy). */
    val fatGrams: Int? = null,
) {
    private val presetMacros: MacroSplit
        get() = when (preset) {
            MacroPreset.BALANCED -> MacroSplit()
            MacroPreset.HIGH_PROTEIN -> MacroSplit(35, 40, 25)
            MacroPreset.LOW_CARB -> MacroSplit(35, 20, 45)
            MacroPreset.CUSTOM -> requireNotNull(customMacros)
        }

    /** Daily grams: protein (set or from the old percent split), fat (set or automatic), carbohydrates the rest. */
    val grams: MacroGrams
        get() {
            val protein = proteinGrams ?: Math.round(kcal * presetMacros.protein / 400.0).toInt()
            val fat = fatGrams ?: if (proteinGrams == null) Math.round(kcal * presetMacros.fat / 900.0).toInt()
                else Math.round(kcal * AUTO_FAT_SHARE / 9.0).toInt()
            val carbs = maxOf(0, Math.round((kcal - protein * 4.0 - fat * 9.0) / 4.0).toInt())
            return MacroGrams(protein, carbs, fat)
        }

    val macros: MacroSplit
        get() {
            if (proteinGrams == null && fatGrams == null) return presetMacros
            val g = grams
            val protein = (g.protein * 400.0 / kcal).roundToIntIn(0, 100)
            val fat = (g.fat * 900.0 / kcal).roundToIntIn(0, 100 - protein)
            return MacroSplit(protein, 100 - protein - fat, fat)
        }

    init {
        require(kcal in 1200..4500)
        val split = macros
        require(split.protein in 0..100 && split.carbs in 0..100 && split.fat in 0..100)
        require(split.protein + split.carbs + split.fat == 100)
    }
}

@Serializable
enum class Diet {
    @SerialName("all") ALL,
    @SerialName("vegetarian") VEGETARIAN,
    @SerialName("vegan") VEGAN,
    @SerialName("pescetarian") PESCETARIAN,
    @SerialName("keto") KETO,
}

internal val defaultNutritionGoal = NutritionGoal(2000, MacroPreset.HIGH_PROTEIN, proteinGrams = Needs.of(Body()).protein)

@Serializable
data class Settings(
    val language: String = "de",
    /** "system", "light" or "dark". */
    val theme: String = "system",
    val stores: List<String> = listOf("aldi_sued", "lidl", "kaufland"),
    val adults: Int = 1,
    val kids: Int = 0,
    val mealTypes: Set<String> = mealTimes.keys,
    val cookDays: Set<Int> = (0..6).toSet(),
    // Each entry joins this day to the next one, starting at Monday = 0.
    val prepJoins: Set<Int> = emptySet(),
    val diet: Diet = Diet.ALL,
    val styles: Set<String> = emptySet(),
    val vibes: Set<String> = emptySet(),
    val nutritionGoal: NutritionGoal? = defaultNutritionGoal,
    /** Body data for calculating energy and protein needs, if entered. */
    val body: Body? = null,
    val allergies: Set<String> = emptySet(),
    /** Old "mag ich nicht" list, only read to move it into MoeatState.foodMarks. */
    val avoidIngredients: Set<String> = emptySet(),
    val appliances: Set<String> = setOf("stove", "oven", "microwave"),
    val budgetCents: Int = 7000,
    val onboardingDone: Boolean = false,
    val mealSplit: MealSplit = MealSplit(),
    val fastingWindow: FastingWindow = FastingWindow(),
    val sugarFree: Boolean = false,
    val lowCarb: Boolean = false,
    /** "Eiweißreich": the planner uses the protein ratio limit for each dish. */
    val highProtein: Boolean = false,
) {
    val servings: Int get() = (adults + ceil(kids / 2.0).toInt()).coerceAtLeast(1)

    init {
        require(stores.size <= 3)
        require(cookDays.all { it in 0..6 } && prepJoins.all { it in 0..5 })
        require(budgetCents >= 0)
    }
}

typealias Pantry = Set<String>
/** Maps ingredient IDs to pack prices by market. The key "default" applies across markets. */
typealias PriceOverrides = Map<String, Map<String, Int>>
typealias RecipeFeedback = Map<String, Int>

@Serializable
data class Cookbook(val id: String, val title: String, val recipeIds: Set<String> = emptySet())

@Serializable
/** A cooking slot holds the whole batch in [servings]. A leftover slot holds that day's portions. */
data class Slot(
    val day: Int,
    val mealType: String,
    val recipeId: String,
    val servings: Int,
    val portionScale: Double = 1.0,
    val leftoverOf: String? = null,
    val cooked: Boolean = false,
    /** Amounts taken from the stock when this slot was cooked, given back if cooking is undone. */
    val taken: Map<String, Double> = emptyMap(),
) {
    val key: String get() = "$day:$mealType"
}

@Serializable
data class Extra(val day: Int, val recipeId: String, val servings: Int)

@Serializable
data class WeekPlan(val weekStart: String, val slots: List<Slot> = emptyList(), val extras: List<Extra> = emptyList(), val budgetCents: Int? = null)

@Serializable
data class ManualItem(
    val id: String,
    val text: String,
    val qty: Double? = null,
    val unit: String? = null,
    val checked: Boolean = false,
)

@Serializable
data class ShoppingState(
    val checked: Set<String> = emptySet(),
    val removed: Set<String> = emptySet(),
    val manual: List<ManualItem> = emptyList(),
    /** What checking off put into the stock this week, per ingredient in base units. */
    val bought: Map<String, Double> = emptyMap(),
)

@Serializable
data class ShoppingListState(val id: String, val name: String, val items: List<ManualItem> = emptyList())

@Serializable
data class MoeatState(
    val settings: Settings = Settings(),
    /** Old pantry list, only read to move it into [foodMarks]. */
    val pantry: Pantry = emptySet(),
    /** Old pantry amounts, only read to move them into [foodMarks]. */
    val stock: Map<String, Double> = emptyMap(),
    /** One mark per ingredient records stock (with optional amount) and preference. */
    val foodMarks: Map<String, FoodMark> = emptyMap(),
    val userRecipes: List<UserRecipe> = emptyList(),
    val userIngredients: List<Ingredient> = emptyList(),
    val cookbooks: List<Cookbook> = listOf(Cookbook("favorites", "Favoriten"), Cookbook("saved", "Gespeichert")),
    val weeks: Map<String, WeekPlan> = emptyMap(),
    val shopping: Map<String, ShoppingState> = emptyMap(),
    val lists: List<ShoppingListState> = listOf(ShoppingListState("standards", "Standards")),
    val priceOverrides: PriceOverrides = emptyMap(),
    val recipeFeedback: RecipeFeedback = emptyMap(),
    val reminders: Set<String> = emptySet(),
    val recipePhotos: Map<String, String> = emptyMap(),
    /** Recipes whose photo in [recipePhotos] Gemini made; shown with the label "KI-Bild". */
    val aiPhotos: Set<String> = emptySet(),
)

data class ShoppingItem(
    val ingredient: Ingredient,
    val quantity: Double,
    val packs: Int,
    val costCents: Int?,
    val recipeIds: Set<String>,
    val checked: Boolean,
) {
    /** Pieces are always rounded up (1 avocado, never 0.4); other units to one decimal. */
    val displayQuantity: Double get() =
        if (ingredient.baseUnit == "stk") ceil(quantity - 1e-9).coerceAtLeast(1.0) else round(quantity * 10) / 10
}

data class ShoppingList(
    val storeId: String?,
    val itemsByAisle: Map<String, List<ShoppingItem>>,
    val alreadyHave: List<ShoppingItem>,
    val manual: List<ManualItem>,
    val totalCents: Int,
)

data class MarketComparison(
    val market: Market,
    val totalCents: Int,
    val differenceCents: Int,
    val estimated: Boolean = true,
)

enum class BudgetStatus { roomToSpare, onBudget, tight, over }

data class DayCalories(
    val byMeal: Map<String, Double>,
    val extrasKcal: Double,
    val totalKcal: Double,
    val targetKcal: Int?,
)

data class SwapCandidate(val recipe: Recipe, val differenceCents: Int, val kcal: Double)

data class WeekEstimate(val totalCents: Int, val centsPerServing: Int, val servings: Int, val status: BudgetStatus)

enum class PantryGroup { READY, ONE_OR_TWO_MISSING, MORE_MISSING }

/**
 * A recipe rated by what is at home: [share] 0..1 weighted by role, [missingMain] missing non-spice ingredients,
 * [points] nutrition points (golden protein rule), [without] disliked minor ingredients to leave out.
 */
data class PantryMatch(
    val recipe: Recipe, val missingIngredientIds: Set<String>, val share: Double = 0.0, val missingMain: Int = 0,
    val points: Int = 0, val without: Set<String> = emptySet(),
)
