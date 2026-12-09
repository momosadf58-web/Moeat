package de.mo.moeat.core

import kotlinx.serialization.Serializable

@Serializable
data class MealSplit(val breakfast: Int = 20, val lunch: Int = 40, val dinner: Int = 25, val snack: Int = 15) {
    init {
        val shares = listOf(breakfast, lunch, dinner, snack)
        require(shares.all { it in 1..100 } && shares.sum() == 100)
    }

    internal fun weight(meal: String): Int = when (meal) {
        "breakfast" -> breakfast
        "lunch" -> lunch
        "dinner" -> dinner
        "snack" -> snack
        else -> 0
    }
}

@Serializable
enum class FastingPreset(internal val start: Int? = null, internal val end: Int? = null) {
    OFF, FAST_16_8(12 * 60, 20 * 60), FAST_18_6(12 * 60, 18 * 60),
    FAST_20_4(16 * 60, 20 * 60), OMAD(18 * 60, 19 * 60), CUSTOM,
}

@Serializable
data class FastingWindow(
    val preset: FastingPreset = FastingPreset.OFF,
    val customStartMinute: Int? = null,
    val customEndMinute: Int? = null,
) {
    val startMinute: Int? get() = if (preset == FastingPreset.CUSTOM) customStartMinute else preset.start
    val endMinute: Int? get() = if (preset == FastingPreset.CUSTOM) customEndMinute else preset.end

    init {
        if (preset == FastingPreset.CUSTOM) {
            require(customStartMinute != null && customStartMinute in 0 until 1440)
            require(customEndMinute != null && customEndMinute in 0 until 1440 && customStartMinute != customEndMinute)
        }
    }

    internal fun contains(minute: Int): Boolean {
        val start = startMinute ?: return true
        val end = checkNotNull(endMinute)
        // The end is inclusive, so 18:6 (12–18 Uhr) still holds dinner at 18:00.
        return if (start < end) minute in start..end else minute >= start || minute <= end
    }
}

internal const val SNACK_MAX_KCAL = 350.0
internal const val SNACK_MAX_MINUTES = 15

/** A snack is small and quick: at most 350 kcal per portion and 15 minutes, and never a main dish. */
internal fun Recipe.fitsMeal(meal: String): Boolean = meal != "snack" ||
    (nutrition.kcal <= SNACK_MAX_KCAL && prepMin + cookMin <= SNACK_MAX_MINUTES &&
        "lunch" !in mealTypes && "dinner" !in mealTypes)

/** Largest portion factor for [meal]: twice the recipe, but a snack portion stays within 350 kcal. */
internal fun maxScale(meal: String, kcal: Double): Double =
    if (meal == "snack" && kcal > 0) minOf(2.0, SNACK_MAX_KCAL / kcal).coerceAtLeast(0.5) else 2.0

internal val mealTimes = mapOf("breakfast" to 8 * 60, "lunch" to 12 * 60, "snack" to 15 * 60, "dinner" to 18 * 60)

internal fun Settings.activeMeals(): List<String> =
    mealTimes.filter { (type, time) -> type in mealTypes && fastingWindow.contains(time) }.keys.toList()

internal fun Settings.mealTargets(meals: List<String>): Map<String, Double> {
    val goal = nutritionGoal?.kcal ?: return emptyMap()
    val weights = when {
        // SPEZIFIKATION: 2 meals 45/55, with a snack 40/15/45.
        fastingWindow.preset != FastingPreset.OFF && meals.size == 2 -> listOf(45, 55)
        fastingWindow.preset != FastingPreset.OFF && meals.size == 3 && "snack" in meals -> {
            val primary = meals.filter { it != "snack" }
            meals.map { if (it == "snack") 15 else if (it == primary.first()) 40 else 45 }
        }
        else -> meals.map(mealSplit::weight)
    }
    val total = weights.sum()
    return meals.zip(weights.map { goal.toDouble() * it / total }).toMap()
}
