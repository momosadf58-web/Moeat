package de.mo.moeat.core

private const val MIN_SCALE = 0.5
internal const val DAILY_CARB_LIMIT = 50.0
internal const val NUTRITION_EPSILON = 1e-8

internal data class MealChoice(val meal: String, val recipe: Recipe, val fixedScale: Double? = null) {
    val kcal get() = recipe.nutrition.kcal
    val carbs get() = recipe.nutrition.carbs
    val min get() = fixedScale ?: MIN_SCALE
    val max get() = fixedScale ?: maxScale(meal, kcal)
}

internal data class PlannedPortion(val choice: MealChoice, val scale: Double)

/** Tries ranked menus within both limits, keeping the most meals and closest feasible day as a fallback. */
internal fun choosePortions(
    menus: List<List<MealChoice>>,
    targets: Map<String, Double>,
    goal: Int?,
    lowCarb: Boolean,
): List<PlannedPortion> {
    if (goal == null) {
        val used = hashSetOf<String>()
        return menus.mapNotNull { menu ->
            val choice = menu.firstOrNull { it.recipe.id !in used } ?: menu.firstOrNull()
            choice?.let {
                used += it.recipe.id
                PlannedPortion(it, it.fixedScale ?: 1.0)
            }
        }
    }
    val options = menus.filter { it.isNotEmpty() }
    val carbGoal = if (lowCarb) DAILY_CARB_LIMIT else Double.POSITIVE_INFINITY
    val carbValue = if (lowCarb) goal / carbGoal else 0.0
    val upperCalories = DoubleArray(options.size + 1)
    val upperNet = DoubleArray(options.size + 1)
    fun net(choice: MealChoice): Double {
        val unit = choice.kcal - carbValue * choice.carbs
        return unit * if (unit < 0) choice.min else choice.max
    }
    for (index in options.indices.reversed()) {
        upperCalories[index] = upperCalories[index + 1] + options[index].maxOf { it.kcal * it.max }
        upperNet[index] = upperNet[index + 1] + options[index].maxOf(::net).coerceAtLeast(0.0)
    }

    val selected = mutableListOf<MealChoice>()
    var best = emptyList<PlannedPortion>()
    var bestKcal = 0.0

    fun search(index: Int, minKcal: Double, minCarbs: Double, maxKcal: Double, netKcal: Double): Boolean {
        if (minKcal > goal || minCarbs > carbGoal) return false
        val maxCount = selected.size + options.size - index
        val bound = minOf(maxKcal + upperCalories[index],
            if (lowCarb) netKcal + upperNet[index] + carbValue * carbGoal else goal.toDouble())
        if (maxCount < best.size || (maxCount == best.size && bound <= bestKcal + NUTRITION_EPSILON)) return false
        if (index == options.size) {
            val candidate = fitPortions(selected, targets, goal.toDouble(), carbGoal)
            val kcal = candidate.sumOf { it.choice.kcal * it.scale }
            if (candidate.size > best.size || kcal > bestKcal) {
                best = candidate
                bestKcal = kcal
            }
            return candidate.size == options.size && kcal + NUTRITION_EPSILON >= goal * 0.9
        }

        val menu = options[index]
        val used = selected.mapTo(hashSetOf()) { it.recipe.id }
        val ranked = menu.sortedBy { it.recipe.id in used }
            .distinctBy { it.kcal to if (lowCarb) it.carbs else 0.0 }
        for (choice in ranked) {
            selected += choice
            val done = search(index + 1, minKcal + choice.kcal * choice.min, minCarbs + choice.carbs * choice.min,
                maxKcal + choice.kcal * choice.max, netKcal + net(choice))
            selected.removeAt(selected.lastIndex)
            if (done) return true
        }
        return menu.first().fixedScale == null && search(index + 1, minKcal, minCarbs, maxKcal, netKcal)
    }

    search(0, 0.0, 0.0, 0.0, 0.0)
    return best
}

private fun fitPortions(
    choices: List<MealChoice>, targets: Map<String, Double>, goal: Double, carbGoal: Double,
): List<PlannedPortion> {
    fun fill(preferSplit: Boolean): List<PlannedPortion> {
        val scales = choices.map { it.min }.toDoubleArray()
        var kcalLeft = goal - choices.sumOf { it.kcal * it.min }
        var carbsLeft = carbGoal - choices.sumOf { it.carbs * it.min }
        fun add(index: Int, preferredMax: Double) {
            val choice = choices[index]
            val allowed = minOf(preferredMax - scales[index],
                if (choice.kcal > 0) kcalLeft / choice.kcal else Double.POSITIVE_INFINITY,
                if (choice.carbs > 0) carbsLeft / choice.carbs else Double.POSITIVE_INFINITY)
            val delta = allowed.coerceAtLeast(0.0)
            scales[index] += delta
            kcalLeft -= delta * choice.kcal
            carbsLeft -= delta * choice.carbs
        }

        if (preferSplit) for ((index, choice) in choices.withIndex()) {
            val desired = if (choice.kcal > 0) targets.getValue(choice.meal) / choice.kcal else 1.0
            add(index, desired.coerceIn(choice.min, choice.max))
        }
        val efficient = choices.indices.sortedByDescending {
            val choice = choices[it]
            if (choice.carbs > 0) choice.kcal / choice.carbs else Double.POSITIVE_INFINITY
        }
        for (index in efficient) {
            val choice = choices[index]
            if (choice.kcal > 0) add(index, choice.max)
        }
        // Clamp any rounding overshoot before exposing the portions to the plan.
        for (index in choices.indices.reversed()) {
            val choice = choices[index]
            if (scales[index] <= choice.min) continue
            val excessKcal = choices.indices.sumOf { choices[it].kcal * scales[it] } - goal
            val excessCarbs = choices.indices.sumOf { choices[it].carbs * scales[it] } - carbGoal
            if (excessKcal <= 0.0 && excessCarbs <= 0.0) break
            val reduce = maxOf(if (choice.kcal > 0) excessKcal / choice.kcal else 0.0,
                if (choice.carbs > 0) excessCarbs / choice.carbs else 0.0)
            if (reduce > 0.0) scales[index] = Math.nextDown(scales[index] - reduce).coerceAtLeast(choice.min)
        }
        return choices.mapIndexed { index, choice -> PlannedPortion(choice, scales[index]) }
    }

    val preferred = fill(preferSplit = true)
    if (preferred.sumOf { it.choice.kcal * it.scale } + NUTRITION_EPSILON >= goal * 0.9) return preferred
    return fill(preferSplit = false)
}
