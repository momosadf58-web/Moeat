package de.mo.moeat.core

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Calculates plans and shopping results from a catalog and a snapshot of local state. */
class Moeat(catalog: SeedCatalog, private val state: MoeatState = MoeatState()) {
    private val settings = state.settings
    /** Usable pork-free catalog and own ingredients by ID. */
    internal val ingredients = catalog.usableIngredients +
        state.userIngredients.filter { it.isUsable() && !NoPork.rejects(it) }.associateBy { it.id }
    /** Usable pork-free recipes whose ingredients are all known, by ID. */
    internal val recipes = (catalog.usableRecipes + state.userRecipes.filter { it.isUsable() && !NoPork.rejects(it, ingredients) }
        .map { it.withComputedNutrition(ingredients) })
        .filter { recipe -> recipe.ingredients.all { it.id in ingredients } }
        .associateBy { it.id }
    private val allergies = Allergens.normalize(settings.allergies)
    private val shopping = Shopping(state, ingredients, recipes, catalog.stores)
    private val meals = settings.activeMeals()
    private val mealTargets = settings.mealTargets(meals)
    private val goal = settings.nutritionGoal?.kcal

    private val mainIngredients = recipes.mapValues { (_, recipe) ->
        recipe.ingredients.mapNotNull { part ->
            val ingredient = ingredients[part.id] ?: return@mapNotNull null
            if (ingredient.staple) return@mapNotNull null
            part.id to ingredient.grams(part.qty, part.unit)
        }.groupBy({ it.first }, { it.second }).maxByOrNull { it.value.sum() }?.key
    }
    /** True when some stock item has a known amount; only then does the week's use change what is at home. */
    private val amountsKnown = state.foodMarks.values.any { it.status == StockStatus.IN_STOCK && it.amountBase != null }
    private val favoriteFoods = state.foodMarks.filterValues { it.preference == FoodPreference.FAVORITE }.keys
    private val blocked = state.foodMarks.filterValues { it.preference == FoodPreference.BLOCKED }.keys
    private val disliked = state.foodMarks.filterValues { it.preference == FoodPreference.DISLIKE }.keys
    internal val pantry = PantryScore(state, ingredients)

    val mosClassics = Cookbook("mos_classics", "Mos Klassiker",
        recipes.values.filter { it.source == "Mo" }.mapTo(linkedSetOf()) { it.id })
    private val eligible = recipes.values.filter(::matchesSettings)

    private val favorites = state.cookbooks.firstOrNull { it.id == "favorites" }?.recipeIds.orEmpty()

    /** Classics, favorites and positively rated dishes can use the tolerance up to 14 kcal/g. */
    fun isLiked(recipe: Recipe) = recipe.source == "Mo" || recipe.id in favorites || (state.recipeFeedback[recipe.id] ?: 0) > 0

    /** The protein rule for this recipe: 10 kcal/g, or 14 for a liked dish. */
    fun meetsProteinRule(recipe: Recipe) = recipe.meetsProteinRule(isLiked(recipe))

    /** With "Eiweißreich" only dishes within the protein rule are planned, swapped in or suggested; the cookbook shows all. */
    private fun golden(recipe: Recipe) = !settings.highProtein || meetsProteinRule(recipe)
    // With a kcal goal the planner skips recipes whose nutrition is incomplete.
    private val mealCandidates = eligible.filter { (goal == null || !it.nutritionIncomplete) && golden(it) }
        .flatMap { recipe -> recipe.mealTypes.filter(recipe::fitsMeal).map { it to recipe } }
        .groupBy({ it.first }, { it.second })
    private val servingCosts = eligible.associate { it.id to shopping.servingCost(it) }

    /** Plans a Monday-based week with the configured eating window and personal nutrition limits. */
    fun planWeek(weekStart: LocalDate): WeekPlan {
        require(weekStart.dayOfWeek == DayOfWeek.MONDAY)
        var plan = WeekPlan(weekStart.toString())
        for (day in settings.cookDays.sorted()) {
            val fixed = plan.slots.filter { it.day == day }.associateBy { it.mealType }
            val menus = meals.map { meal ->
                val leftover = fixed[meal]
                if (leftover != null) listOf(MealChoice(meal, recipes.getValue(leftover.recipeId), leftover.portionScale))
                else ranked(plan, meal, "$day:$meal").map { MealChoice(meal, it) }
            }
            val portions = choosePortions(menus, mealTargets, goal, settings.lowCarb)
            val slots = plan.slots.toMutableList()
            for ((choice, scale) in portions) {
                if (choice.fixedScale != null) continue
                val group = prepDays(day, choice.meal)
                val root = Slot(day, choice.meal, choice.recipe.id, settings.servings * group.size, scale)
                slots += root
                group.drop(1).forEach {
                    slots += Slot(it, choice.meal, choice.recipe.id, settings.servings, scale, root.key)
                }
            }
            plan = plan.copy(slots = slots)
        }
        val ordered = plan.copy(slots = plan.slots.sortedWith(compareBy<Slot> { it.day }.thenBy { meals.indexOf(it.mealType) }))
        return fitBudget(ordered)
    }

    /** Returns up to ten eligible replacements with their weekly price change and personal kcal. */
    fun swapCandidates(plan: WeekPlan, slotKey: String, limit: Int = 10, filter: (Recipe) -> Boolean = { true }): List<SwapCandidate> {
        val root = cookingSlot(plan, slotKey)
        val currentTotal = shopping.total(plan)
        return ranked(plan, root.mealType, root.key).asSequence()
            .filter { it.id != root.recipeId && filter(it) }
            .mapNotNull { recipe ->
                val scale = swapScale(plan, root, recipe) ?: return@mapNotNull null
                val swapped = replaceGroup(plan, root, recipe, scale)
                SwapCandidate(recipe, shopping.total(swapped) - currentTotal, recipe.nutrition.kcal * scale)
            }.take(limit).toList()
    }

    /** Replaces a cooking slot and its leftovers. The returned plan drives the recalculated shopping list. */
    fun applySwap(plan: WeekPlan, slotKey: String, recipeId: String): WeekPlan {
        val root = cookingSlot(plan, slotKey)
        val recipe = mealCandidates[root.mealType].orEmpty().firstOrNull { it.id == recipeId }
        requireNotNull(recipe) { "Recipe $recipeId is ineligible for ${root.mealType}" }
        if (recipe.id == root.recipeId) return plan
        val scale = requireNotNull(swapScale(plan, root, recipe)) { "Recipe $recipeId does not fit the plan limits" }
        return replaceGroup(plan, root, recipe, scale)
    }

    /** Builds the week's shopping list, using the cheapest selected market by default. */
    fun shoppingList(plan: WeekPlan, storeId: String? = null): ShoppingList = shopping.list(plan, storeId)

    /** Compares the same basket at all seed markets, cheapest first. */
    fun compareStores(plan: WeekPlan): List<MarketComparison> = shopping.compare(plan)

    /** Sums the day's meals, leftovers and extras for one person. */
    fun dayNutrition(plan: WeekPlan, day: Int): Nutrition = remainingNutrition(plan, day)

    /** Returns personal kcal by meal, kcal from extras, the total and the configured daily maximum. */
    fun dayCalories(plan: WeekPlan, day: Int): DayCalories {
        val byMeal = plan.slots.filter { it.day == day }.mapNotNull { slot ->
            slotNutrition(slot)?.let { slot.mealType to it.kcal }
        }.groupingBy { it.first }.fold(0.0) { total, (_, kcal) -> total + kcal }
        val extras = plan.extras.filter { it.day == day }.sumOf { recipes[it.recipeId]?.nutrition?.kcal ?: 0.0 }
        return DayCalories(byMeal, extras, byMeal.values.sum() + extras, goal)
    }

    /** Lists recipes matching the active dietary filters and optionally a Discover meal filter. */
    fun filterRecipes(mealType: String? = null): List<Recipe> =
        if (mealType == null) eligible else eligible.filter { mealType in it.mealTypes && it.fitsMeal(mealType) }

    private fun slotNutrition(slot: Slot): Nutrition? = recipes[slot.recipeId]?.nutrition?.scaled(slot.portionScale)

    private fun remainingNutrition(plan: WeekPlan, day: Int, exceptGroup: String? = null): Nutrition {
        val meals = plan.slots.filter { it.day == day && it.key != exceptGroup &&
            (exceptGroup == null || it.leftoverOf != exceptGroup) }.mapNotNull(::slotNutrition)
        val extras = plan.extras.filter { it.day == day }.mapNotNull { recipes[it.recipeId]?.nutrition }
        return (meals + extras).fold(Nutrition(), Nutrition::plus)
    }

    /** Classifies a cent total against [week]'s own budget, or the configured one. */
    fun budgetStatus(totalCents: Int, week: WeekPlan? = null): BudgetStatus = weekBudgetStatus(totalCents, week, settings)

    /** Estimates the setup budget from the mean per-serving cost of eligible meals. */
    fun estimateWeek(week: WeekPlan? = null): WeekEstimate {
        var servings = 0
        var total = 0.0
        for (meal in meals) {
            val candidates = mealCandidates[meal].orEmpty()
            if (candidates.isEmpty()) continue
            val portions = settings.cookDays.size * settings.servings
            servings += portions
            total += portions * candidates.map { servingCosts.getValue(it.id) * portionScale(it, meal) }.average()
        }
        val cents = total.roundToInt()
        return WeekEstimate(cents, if (servings == 0) 0 else (total / servings).roundToInt(),
            servings, budgetStatus(cents, week))
    }

    /**
     * Recipes from what is at home (plus [foundIds], e.g. a fridge scan): "ready" when every ingredient is there
     * (15 % tolerance), "one or two missing", or "small shop". Sorted by missing main ingredients first. Within a group the
     * golden protein rule and the share at home decide, then the price.
     */
    fun recipesMatchingPantry(foundIds: Set<String> = emptySet(), mealType: String? = null): Map<PantryGroup, List<PantryMatch>> {
        val scorer = if (foundIds.isEmpty()) pantry else PantryScore(state, ingredients, foundIds)
        val pool = (if (mealType == null) eligible else filterRecipes(mealType)).filter(::golden)
        val matches = pool.map { recipe ->
            val rating = scorer.rate(recipe, settings.servings.toDouble())
            PantryMatch(recipe, rating.missing, rating.share, rating.missingMain, nutritionPoints(recipe), without(recipe))
        }.sortedWith(compareBy<PantryMatch> { it.missingMain }.thenByDescending { it.points + PANTRY_POINTS * it.share }
            .thenBy { servingCosts.getValue(it.recipe.id) }.thenBy { it.recipe.id })
        // "Sofort kochbereit" only when nothing is missing, spices included (Codex test, 29.11.2026).
        return matches.groupBy {
            when (it.missingIngredientIds.size) {
                0 -> PantryGroup.READY
                1, 2 -> PantryGroup.ONE_OR_TWO_MISSING
                else -> PantryGroup.MORE_MISSING
            }
        }
    }

    private fun matchesSettings(recipe: Recipe): Boolean {
        if (!settings.appliances.containsAll(recipe.appliances)) return false
        if ((settings.diet == Diet.KETO || settings.lowCarb) && recipe.nutrition.carbs > 15) return false
        return recipe.ingredients.all { part ->
            val ingredient = ingredients[part.id] ?: return@all false
            val dietAllows = when (settings.diet) {
                Diet.VEGETARIAN -> ingredient.animal in setOf("none", "dairy_egg")
                Diet.VEGAN -> ingredient.animal == "none"
                Diet.PESCETARIAN -> ingredient.animal in setOf("none", "dairy_egg", "fish")
                Diet.ALL, Diet.KETO -> true
            }
            dietAllows && part.id !in blocked && (part.id !in disliked || part.id in without(recipe)) &&
                ingredient.allergens.none { it in allergies } &&
                (!settings.sugarFree || !SugarFree.addedTo(ingredient))
        }
    }

    /**
     * Disliked ingredients this recipe can do without: not its main ingredient, under 15 % of its kcal and under
     * 20 % of its weight. Shown as "ohne X"; a disliked main ingredient keeps the recipe out entirely.
     */
    fun without(recipe: Recipe): Set<String> {
        if (disliked.isEmpty()) return emptySet()
        val grams = recipe.ingredients.associate { part -> part.id to (ingredients[part.id]?.grams(part.qty, part.unit) ?: 0.0) }
        val totalGrams = grams.values.sum().takeIf { it > 0 } ?: return emptySet()
        val totalKcal = recipe.ingredients.sumOf { part -> (grams[part.id] ?: 0.0) * (ingredients[part.id]?.kcal100 ?: 0.0) / 100 }
        return recipe.ingredients.mapNotNullTo(linkedSetOf()) { part ->
            part.id.takeIf { id ->
                id in disliked && id != mainIngredients[recipe.id] && (grams[id] ?: 0.0) < 0.2 * totalGrams &&
                    (grams[id] ?: 0.0) * (ingredients[id]?.kcal100 ?: 0.0) / 100 < 0.15 * maxOf(totalKcal, 1.0)
            }
        }
    }

    private fun prepDays(firstDay: Int, meal: String): List<Int> {
        if (meal == "breakfast" || meal == "snack") return listOf(firstDay)
        var last = firstDay
        while (last - firstDay < 4 && last in settings.prepJoins && last + 1 in settings.cookDays) last++
        return (firstDay..last).toList()
    }

    private fun kcalTarget(recipe: Recipe, meal: String): Double =
        mealTargets[meal] ?: recipe.nutrition.kcal

    private fun portionScale(recipe: Recipe, meal: String): Double {
        val kcal = recipe.nutrition.kcal
        return if (kcal > 0) (kcalTarget(recipe, meal) / kcal).coerceIn(0.5, maxScale(meal, kcal)) else 1.0
    }

    private fun swapScale(plan: WeekPlan, root: Slot, recipe: Recipe): Double? = swapScale(swapDays(plan, root), root, recipe)

    /**
     * For each day of [root]'s group: the day's nutrition without the group and the day's current kcal.
     * Null when the meal lies outside the eating window. Computed once per slot, not per candidate.
     */
    private fun swapDays(plan: WeekPlan, root: Slot): List<Pair<Nutrition, Double>>? {
        val time = mealTimes[root.mealType] ?: return null
        if (!settings.fastingWindow.contains(time)) return null
        if (goal == null) return emptyList()
        return plan.slots.filter { it.key == root.key || it.leftoverOf == root.key }.map { it.day }.distinct()
            .map { remainingNutrition(plan, it, root.key) to dayNutrition(plan, it).kcal }
    }

    private fun swapScale(days: List<Pair<Nutrition, Double>>?, root: Slot, recipe: Recipe): Double? {
        if (days == null) return null
        val goal = goal ?: return 1.0
        val (kcal, _, carbs) = recipe.nutrition
        var upper = maxScale(root.mealType, kcal)
        var preferred = portionScale(recipe, root.mealType)
        for ((other, _) in days) {
            val availableKcal = goal - other.kcal
            val availableCarbs = DAILY_CARB_LIMIT - other.carbs
            if (availableKcal < 0.0 || (settings.lowCarb && availableCarbs < 0.0)) return null
            if (kcal > 0) upper = minOf(upper, availableKcal / kcal)
            if (settings.lowCarb && carbs > 0) upper = minOf(upper, availableCarbs / carbs)
            if (upper < 0.5) return null
            if (kcal > 0) preferred = maxOf(preferred, (goal * 0.9 - other.kcal) / kcal)
        }
        var scale = preferred.coerceIn(0.5, upper)
        if (scale > 0.5 && days.any { (it) ->
                it.kcal + kcal * scale > goal || (settings.lowCarb && it.carbs + carbs * scale > DAILY_CARB_LIMIT)
            }) scale = Math.nextDown(scale)
        for ((other, old) in days) {
            val new = other.kcal + kcal * scale
            if (old + NUTRITION_EPSILON >= goal * 0.9 && new + NUTRITION_EPSILON < goal * 0.9) return null
        }
        return scale
    }

    private fun ranked(plan: WeekPlan, meal: String, slotKey: String): List<Recipe> {
        val date = LocalDate.parse(plan.weekStart)
        val previous = state.weeks[date.minusWeeks(1).toString()]
        val previousIds = previous?.slots.orEmpty().mapTo(hashSetOf()) { it.recipeId }
        previous?.extras.orEmpty().mapTo(previousIds) { it.recipeId }
        val others = plan.slots.filter { it.leftoverOf == null && it.key != slotKey }.map { it.recipeId } +
            plan.extras.map { it.recipeId }
        val useCounts = others.groupingBy { it }.eachCount()
        val mainCounts = others.mapNotNull { mainIngredients[it] }.groupingBy { it }.eachCount()
        val today = slotKey.substringBefore(':').toIntOrNull()
        val planned = plan.slots.filter { it.leftoverOf == null && it.key != slotKey }.mapNotNull { slot -> blocks(slot.recipeId)?.let { slot.day to it } }
        val sauceCounts = planned.groupingBy { it.second.sauce }.eachCount()
        val sideCounts = planned.flatMap { listOf(it.second.carb, it.second.veg) }.groupingBy { it }.eachCount()
        val saucesYesterday = planned.filter { today != null && it.first == today - 1 }.mapTo(hashSetOf()) { it.second.sauce }
        val candidates = staticScores(meal)
        val used = if (amountsKnown) pantry.used(plan, recipes, slotKey) else emptyMap()
        val tiebreaks = tiebreakCache.getOrPut("${plan.weekStart}:$slotKey") {
            DoubleArray(candidates.size) {
                Random(date.toEpochDay() + 31 * "$slotKey:${candidates[it].recipe.id}".hashCode().toLong()).nextDouble()
            }
        }
        return candidates.mapIndexed { index, (recipe, fixed, penalty) ->
            val score = (fixed - (if (recipe.id in previousIds) 6 else 0) -
                4 * (mainCounts[mainIngredients[recipe.id]] ?: 0)) -
                servingCosts.getValue(recipe.id) / 100 - penalty +
                (if (amountsKnown) PANTRY_POINTS * pantry.rate(recipe, settings.servings.toDouble(), used).share else 0.0) -
                (blocks(recipe.id)?.let { b ->
                    8 * (sauceCounts[b.sauce] ?: 0) + (if (b.sauce in saucesYesterday) 12 else 0) +
                        3 * ((sideCounts[b.carb] ?: 0) + (sideCounts[b.veg] ?: 0))
                } ?: 0)
            Ranked(recipe, useCounts[recipe.id] ?: 0, score, tiebreaks[index])
        }.sortedWith(compareBy<Ranked> { it.uses }.thenByDescending { it.score }.thenBy { it.tiebreak }
            .thenBy { it.recipe.id }).map { it.recipe }
    }

    /** Sides and sauce of a Baukasten dish, encoded in its ID: bk__protein__carb__veg__sauce. */
    private data class Blocks(val carb: String, val veg: String, val sauce: String)

    private val blockCache = recipes.keys.filter { it.startsWith("bk__") }.associateWith { id ->
        id.split("__").takeIf { it.size == 5 }?.let { Blocks(it[2], it[3], it[4]) }
    }

    private fun blocks(recipeId: String): Blocks? = blockCache[recipeId]

    private class Ranked(val recipe: Recipe, val uses: Int, val score: Double, val tiebreak: Double)

    private val scoreCache = java.util.concurrent.ConcurrentHashMap<String, List<Candidate>>()

    /** The plan-independent parts of a candidate's score: whole-number bonus points and the calorie penalty. */
    private data class Candidate(val recipe: Recipe, val points: Int, val caloriePenalty: Double)

    /** Computed once per meal; [ranked] only adds what depends on the plan. */
    private fun staticScores(meal: String): List<Candidate> = scoreCache.getOrPut(meal) {
        mealCandidates[meal].orEmpty().map { recipe ->
            val tags = recipe.diets + recipe.cuisine
            Candidate(recipe, 3 * tags.count { it in settings.styles } +
                3 * recipe.vibes.count { it in settings.vibes } - 4 * without(recipe).size +
                3 * recipe.ingredients.map { it.id }.distinct().count { it in favoriteFoods } +
                4 * (state.recipeFeedback[recipe.id] ?: 0) + (if (recipe.id in favorites) 2 else 0) +
                (if (recipe.source == "Mo") 9 else 0) + nutritionPoints(recipe) +
                (if (amountsKnown) 0 else Math.round(PANTRY_POINTS * pantry.rate(recipe, settings.servings.toDouble()).share).toInt()),
                caloriePenalty(recipe, meal))
        }
    }

    private val proteinGoal = settings.highProtein || (settings.nutritionGoal?.macros?.protein ?: 0) > 30

    /**
     * With a high-protein goal the protein ratio decides first: at most 10 kcal per gram of protein gives +12,
     * up to 12 kcal/g +5, more than 16 kcal/g -5. A lean dish gets +2, a fatty one -3. Without that goal nothing changes.
     */
    internal fun nutritionPoints(recipe: Recipe): Int {
        if (!proteinGoal) return 0
        val kcal = recipe.nutrition.kcal.takeIf { it > 0 } ?: return 0
        val ratio = recipe.proteinRatio ?: Double.MAX_VALUE
        val fatShare = recipe.nutrition.fat * 9 / kcal
        // Below the golden rule is even better: up to 8 more points for very lean dishes.
        val protein = when { ratio <= GOLDEN_RATIO -> 12 + ((GOLDEN_RATIO - ratio) * 2).roundToInt().coerceAtMost(8)
            ratio <= 12 -> 5; ratio > 16 -> -5; else -> 0 }
        val fat = when { fatShare <= 0.30 -> 2; fatShare >= 0.45 -> -3; else -> 0 }
        return protein + fat
    }

    private val tiebreakCache = java.util.concurrent.ConcurrentHashMap<String, DoubleArray>()

    private fun caloriePenalty(recipe: Recipe, meal: String): Double {
        val target = kcalTarget(recipe, meal)
        val mismatch = abs(target - recipe.nutrition.kcal * portionScale(recipe, meal))
        return if (target > 0) 8 * mismatch / target else 0.0
    }

    private fun fitBudget(initial: WeekPlan): WeekPlan {
        var plan = initial
        var total = shopping.total(plan)
        var keepGolden = proteinGoal
        while (total > settings.budgetCents) {
            var bestPlan = plan
            var bestTotal = total
            for (slot in plan.slots) {
                if (slot.leftoverOf != null) continue
                val days = swapDays(plan, slot)
                val golden = recipes[slot.recipeId]?.let(::meetsProteinRule) == true
                // Only the best-ranked candidates: far down the list nothing is worth a swap, and the full list is slow.
                for (recipe in ranked(plan, slot.mealType, slot.key).take(BUDGET_CANDIDATES)) {
                    if (recipe.id == slot.recipeId) continue
                    // First try to save money while keeping the protein ratio within the limit.
                    if (keepGolden && golden && !meetsProteinRule(recipe)) continue
                    // Never save money with a dish that breaks the protein goal badly; then the week is honestly over budget.
                    if (settings.highProtein && !meetsProteinRule(recipe)) continue
                    if (proteinGoal && (recipe.proteinRatio ?: Double.MAX_VALUE) > BUDGET_RATIO_LIMIT) continue
                    val scale = swapScale(days, slot, recipe) ?: continue
                    val cost = shopping.total(plan, slot.key, recipe.id, scale)
                    if (cost >= total) continue
                    if (cost < bestTotal) {
                        bestTotal = cost
                        bestPlan = replaceGroup(plan, slot, recipe, scale)
                    }
                    break
                }
            }
            if (bestTotal == total) {
                if (keepGolden) { keepGolden = false; continue }
                break
            }
            plan = bestPlan
            total = bestTotal
        }
        return plan
    }

    private fun cookingSlot(plan: WeekPlan, slotKey: String): Slot {
        val slot = plan.slots.first { it.key == slotKey }
        return slot.leftoverOf?.let { key -> plan.slots.first { it.key == key } } ?: slot
    }

    private fun replaceGroup(plan: WeekPlan, root: Slot, recipe: Recipe, scale: Double): WeekPlan {
        return plan.copy(slots = plan.slots.map {
            if (it.key == root.key || it.leftoverOf == root.key) {
                it.copy(recipeId = recipe.id, portionScale = scale, cooked = false)
            } else it
        })
    }
}

/** Under a high-protein goal the budget never swaps to dishes with more kcal per gram of protein than this. */
private const val BUDGET_RATIO_LIMIT = 14.0

/** How many ranked candidates per slot the budget fitting looks at. */
private const val BUDGET_CANDIDATES = 60

/** Points for a dish fully at home; a little more than a style match, less than the golden protein rule. */
private const val PANTRY_POINTS = 10.0

/** 85/100/105 % steps against the week's own budget ([WeekPlan.budgetCents]), otherwise [Settings.budgetCents]. */
fun weekBudgetStatus(totalCents: Int, week: WeekPlan?, settings: Settings): BudgetStatus {
    val total = totalCents * 100L
    val budget = (week?.budgetCents ?: settings.budgetCents).toLong()
    return when {
        total < budget * 85 -> BudgetStatus.roomToSpare
        total <= budget * 100 -> BudgetStatus.onBudget
        total <= budget * 105 -> BudgetStatus.tight
        else -> BudgetStatus.over
    }
}
