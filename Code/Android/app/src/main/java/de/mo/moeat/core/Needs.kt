package de.mo.moeat.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class Sex { @SerialName("male") MALE, @SerialName("female") FEMALE }

@Serializable
enum class WeightGoal { @SerialName("lose") LOSE, @SerialName("keep") KEEP, @SerialName("gain") GAIN }

/**
 * Body data for the need calculation, with example defaults. [pal] is the physical activity level (DGE): 1.2 hardly moving,
 * 1.4 office, 1.6 office plus sport, 1.8 standing work or much sport, 2.0 hard physical work.
 */
@Serializable
data class Body(
    val sex: Sex = Sex.MALE,
    val age: Int = 30,
    val heightCm: Int = 175,
    val weightKg: Double = 75.0,
    val pal: Double = 1.6,
    val goal: WeightGoal = WeightGoal.KEEP,
) {
    fun isValid() = age in 14..100 && heightCm in 120..230 && weightKg in 35.0..300.0 && pal in 1.1..2.5
}

/** What the body needs per day, computed from [Body]. */
data class Need(
    val bmr: Int, val tdee: Int, val kcal: Int, val protein: Int, val referenceKg: Double, val bmi: Double,
)

/**
 * Energy and protein need with established formulas:
 * - Resting energy: Mifflin-St Jeor (1990), the most accurate common formula for adults incl. overweight.
 * - Total need: resting energy × PAL (DGE activity levels).
 * - Losing weight: 500 kcal less per day (about 0.5 kg fat per week), at most 25 % below the need and never
 *   under the resting energy or 1,500 kcal (men) / 1,200 kcal (women). Gaining: 300 kcal more.
 * - Protein: 1.8 g per kg while losing (1.6 otherwise), within the 1.6 to 2.2 g/kg that studies support for
 *   keeping muscle (Morton 2018, ISSN). The studies count per kg of actual body weight, so Moeat does too.
 *   Only with obesity (BMI 30 or more) it counts per kg of the weight at BMI 25, as clinical practice does,
 *   so fat mass does not inflate the target (changed 29.11.2026, before: already from BMI 25).
 */
object Needs {
    const val LOW_CARBS_GRAMS = 100
    const val MIN_FAT_PER_KG = 0.6

    fun bmr(body: Body): Double = 10 * body.weightKg + 6.25 * body.heightCm - 5 * body.age +
        if (body.sex == Sex.MALE) 5 else -161

    /** Actual weight; with a BMI of 30 or more the weight at BMI 25. */
    fun referenceKg(body: Body): Double {
        val meters = body.heightCm / 100.0
        return if (body.weightKg / (meters * meters) < OBESE_BMI) body.weightKg else 25 * meters * meters
    }

    private const val OBESE_BMI = 30.0

    fun of(body: Body): Need {
        val bmr = bmr(body)
        val tdee = bmr * body.pal
        val floor = maxOf(bmr, if (body.sex == Sex.MALE) 1500.0 else 1200.0)
        val target = when (body.goal) {
            WeightGoal.LOSE -> minOf(maxOf(tdee - minOf(500.0, tdee * 0.25), floor), tdee)
            WeightGoal.KEEP -> tdee
            WeightGoal.GAIN -> tdee + 300
        }
        val reference = referenceKg(body)
        val perKg = if (body.goal == WeightGoal.LOSE) 1.8 else 1.6
        val meters = body.heightCm / 100.0
        return Need(bmr.roundToInt(), tdee.roundToInt(), (target / 50).roundToInt().times(50).coerceIn(1200, 4500),
            (reference * perKg).roundToInt(), reference, body.weightKg / (meters * meters))
    }

    /** The goal Moeat suggests for [body]: computed calories and protein, fat automatic. */
    fun suggestedGoal(body: Body): NutritionGoal {
        val need = of(body)
        return NutritionGoal(need.kcal, MacroPreset.HIGH_PROTEIN, proteinGrams = need.protein)
    }
}
