package de.mo.moeat.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Foods almost every household has; quick picks always start with these. */
private val commonAtHome = listOf(
    "chicken_breast", "basmati_rice", "bread", "egg", "rice", "protein_wrap", "milk", "butter", "onion", "garlic", "potato", "tomato", "carrot", "cucumber", "cheese", "gouda", "yogurt", "low_fat_quark", "apple", "banana", "lemon", "noodle", "spaghetti", "canned_tomato", "tomato_puree", "rolled_oat", "frozen_mixed_vegetable", "red_bell_pepper", "chicken_breast", "beef_mince", "tuna", "honey", "mustard", "tomato_ketchup", "mayonnaise", "cream", "sour_cream", "lettuce", "peas", "red_lentil", "chickpea", "toast", "cream_cheese", "sweetcorn",
)

/** Common everyday ingredients that can be added to stock with one tap. */
private val quickFresh = listOf(
    "egg", "chicken_breast", "lean_ground_beef", "cooked_chicken_breast_strip", "low_fat_quark", "skyr",
    "light_cheese_slices", "kashkaval", "onion", "tomato", "cucumber", "carrot", "red_bell_pepper", "mushroom",
    "frozen_mixed_vegetable", "broccoli", "salmon", "tuna", "lactose_free_milk", "banana", "avocado",
)

/**
 * "Zuhause": what is at home and what can be cooked from it. Search or tap to add, amounts with buttons,
 * "immer da" for durable basics, recipes grouped by what is missing, "Jetzt gekocht" takes the amounts off.
 */
@Composable
internal fun HomeScreen(vm: AppViewModel, start: String, openRecipe: (String) -> Unit, place: (String) -> Unit) {
    val language = LocalLanguage.current
    val state = vm.state
    var query by rememberSaveable { mutableStateOf("") }
    val settled = debounced(query)
    Page {
        Text(stringResource(R.string.h_title), style = MaterialTheme.typography.headlineLarge)
        Field(query, { query = it }, R.string.h_search)
        if (settled.trim().length >= 2) SearchResults(vm, settled) { query = "" }
        else QuickPick(vm)

        Suggestions(vm, start, openRecipe, place)

        val stock = state.stockIds.mapNotNull { vm.ingredients[it] }.sortedBy { it.name.inLanguage(language) }
        Section(R.string.h_stock)
        if (stock.isEmpty()) Note(stringResource(R.string.h_stock_empty))
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stock.forEach { StockRow(vm, it) }
        }

        Section(R.string.h_always)
        Note(stringResource(R.string.h_always_hint))
        val always = vm.ingredients.values.filter { state.status(it) == StockStatus.ALWAYS_AVAILABLE }
            .sortedBy { it.name.inLanguage(language) }
        Flow {
            always.forEach { ingredient ->
                Chip(ingredient.name.inLanguage(language), true) {
                    vm.update { it.withStatus(ingredient, ingredient.id, StockStatus.NONE) }
                }
            }
            alwaysSuggestions.mapNotNull { vm.ingredients[it] }.filter { state.status(it) == StockStatus.NONE }.forEach { ingredient ->
                Chip(ingredient.name.inLanguage(language), false, leading = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) }) {
                    vm.update { it.withStatus(ingredient, ingredient.id, StockStatus.ALWAYS_AVAILABLE) }
                }
            }
        }

        Section(R.string.h_likes)
        Note(stringResource(R.string.h_likes_hint))
        val favorites = state.foodMarks.filterValues { it.preference == FoodPreference.FAVORITE }.keys.mapNotNull { vm.ingredients[it] }
        val dislikes = state.foodMarks.filterValues { it.preference == FoodPreference.DISLIKE }.keys.mapNotNull { vm.ingredients[it] }
        if (favorites.isNotEmpty()) Flow {
            favorites.forEach { ingredient ->
                Chip("♥ " + ingredient.name.inLanguage(language), true) { vm.update { it.withPreference(ingredient.id, FoodPreference.NEUTRAL) } }
            }
        }
        Flow {
            (dislikes + topDislikes.mapNotNull { vm.ingredients[it] }.filter { it !in dislikes }).forEach { ingredient ->
                val on = ingredient in dislikes
                Chip(ingredient.name.inLanguage(language), on) { vm.dislike(ingredient.id) }
            }
        }
    }
}

/** The most disliked foods (surveys in Germany and the UK); one tap marks "mag ich nicht". */
internal val topDislikes = listOf(
    "coriander", "mushroom", "black_olives", "aubergine", "fennel", "celeriac", "liver", "beetroot", "brussels_sprouts",
    "blue_cheese", "anchovy", "dill", "goat_cheese", "tofu", "okra", "kidney", "raisin", "capers", "radish", "pickle",
)

/** A catalog staple whose default "immer da" status has yet to be confirmed. */
private fun unconfirmedStaple(state: MoeatState, ingredient: Ingredient) =
    state.foodMarks[ingredient.id]?.status == null && state.status(ingredient) == StockStatus.ALWAYS_AVAILABLE

/** How many quick picks are shown at once; a tapped one is replaced in place by the next. */
private const val QUICK_COUNT = 30

/**
 * Quick picks show common everyday ingredients first, followed by those used in the most recipes.
 * Tapping one adds it to stock and replaces it in place with a short crossfade.
 * Stocked ingredients, confirmed staples, disliked and blocked ingredients are excluded.
 */
@Composable
internal fun QuickPick(vm: AppViewModel) {
    val language = LocalLanguage.current
    val state = vm.state
    val popular = remember(vm.recipes) {
        vm.recipes.values.flatMap { recipe -> recipe.ingredients.map { it.id }.distinct() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    val candidates = remember(state.foodMarks, vm.ingredients, popular) {
        (commonAtHome + quickFresh + popular).asSequence().distinct().mapNotNull { vm.ingredients[it] }
            .filter { it.aisle != "gewuerze" && !it.id.endsWith("_oil") && (state.status(it) == StockStatus.NONE || unconfirmedStaple(state, it)) }
            .filter { state.preference(it.id) != FoodPreference.DISLIKE && state.preference(it.id) != FoodPreference.BLOCKED }
            .map { it.id }.toList()
    }
    var slots by rememberSaveable { mutableStateOf(listOf<String>()) }
    // Suggestions skipped with "Neue Auswahl" return after the other candidates have been shown.
    var skipped by rememberSaveable { mutableStateOf(setOf<String>()) }
    val shown = remember(candidates, slots, skipped) {
        val eligible = candidates.toHashSet()
        val fresh = candidates.filter { it !in slots && it !in skipped }.iterator()
        val out = slots.mapNotNull { id -> if (id in eligible) id else if (fresh.hasNext()) fresh.next() else null }.toMutableList()
        while (out.size < QUICK_COUNT && fresh.hasNext()) out += fresh.next()
        out.toList()
    }
    SideEffect { if (shown != slots) slots = shown }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.h_quick), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton({
            val next = skipped + shown
            // Once everything was offered, start again from the top.
            skipped = if (candidates.all { it in next }) emptySet() else next
            slots = emptyList()
        }) {
            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.h_reload))
        }
    }
    Note(stringResource(R.string.h_quick_hint))
    Flow {
        shown.forEachIndexed { index, id ->
            key(index) {
                AnimatedContent(id, transitionSpec = {
                    (fadeIn(tween(220, 60)) + scaleIn(tween(220, 60), initialScale = 0.85f)) togetherWith fadeOut(tween(120))
                }, label = "quick") { current ->
                    val ingredient = vm.ingredients[current] ?: return@AnimatedContent
                    Chip(ingredient.name.inLanguage(language), false,
                        leading = { IngredientPhoto(ingredient, Modifier.size(24.dp).clip(CircleShape)) }) {
                        if (unconfirmedStaple(state, ingredient)) {
                            // A catalog staple (Basmati, Brot): tapping confirms it as "immer da" for good.
                            vm.update { it.withMark(ingredient.id, (it.foodMarks[ingredient.id] ?: FoodMark()).copy(status = StockStatus.ALWAYS_AVAILABLE)) }
                            vm.show(R.string.h_always_added, ingredient.name.inLanguage(language))
                        } else {
                            vm.pantry(ingredient.id)
                            vm.show(R.string.h_added, ingredient.name.inLanguage(language))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(vm: AppViewModel, query: String, done: () -> Unit) {
    val language = LocalLanguage.current
    val catalog = remember(query, vm.ingredients) {
        vm.ingredients.values.filter { it.matches(query) }
            .sortedWith(compareBy<Ingredient> { if (foodText(it.name.inLanguage(language)).startsWith(searchTerms(query).firstOrNull().orEmpty())) 0 else 1 }
                .thenBy { it.name.inLanguage(language).length }).take(10)
    }
    val known = remember(vm.ingredients) { vm.ingredients.values.map { it.name.de.trim().lowercase() }.toSet() }
    val directory = remember(query, vm.directory) {
        val codes = vm.ingredients.values.mapNotNullTo(hashSetOf()) { it.bls }
        Directory.search(vm.directory, query, 8).filter {
            it.de.trim().lowercase() !in known && it.ingredientId !in vm.ingredients && it.code !in codes
        }
    }
    val pork = NoPork.mentions(query)
    if (pork) Note(stringResource(R.string.h_pork), error = true)
    if (catalog.isEmpty() && directory.isEmpty() && !pork) Note(stringResource(R.string.empty_ingredients))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        catalog.forEach { ingredient ->
            val status = vm.state.status(ingredient)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IngredientPhoto(ingredient, Modifier.size(36.dp).clip(CircleShape))
                Text(ingredient.name.inLanguage(language), Modifier.weight(1f))
                FilterChip(status == StockStatus.IN_STOCK, { vm.pantry(ingredient.id); done() }, { Text(stringResource(R.string.h_have)) })
                FilterChip(status == StockStatus.ALWAYS_AVAILABLE, {
                    vm.update { it.withStatus(ingredient, ingredient.id,
                        if (status == StockStatus.ALWAYS_AVAILABLE) StockStatus.NONE else StockStatus.ALWAYS_AVAILABLE) }
                    done()
                }, { Text(stringResource(R.string.h_always_short)) })
                val favorite = vm.state.preference(ingredient.id) == FoodPreference.FAVORITE
                FilterChip(favorite, {
                    vm.update { it.withPreference(ingredient.id, if (favorite) FoodPreference.NEUTRAL else FoodPreference.FAVORITE) }
                }, { Text("♥") })
            }
        }
        if (directory.isNotEmpty()) Note(stringResource(R.string.directory_hint))
        directory.forEach { food ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(food.de, Modifier.weight(1f))
                FilterChip(false, {
                    val id = vm.adopt(food)
                    vm.update { it.withStatus(null, id, StockStatus.IN_STOCK) }
                    done()
                }, { Text(stringResource(R.string.h_have)) })
            }
        }
    }
}

@Composable
private fun StockRow(vm: AppViewModel, ingredient: Ingredient) {
    val language = LocalLanguage.current
    val amount = vm.state.amountOf(ingredient.id)
    val unit = if (ingredient.baseUnit == "stk") "Stk" else ingredient.baseUnit
    val step = when {
        ingredient.baseUnit == "stk" -> 1.0
        ingredient.toBase(ingredient.pack.size, ingredient.pack.unit) >= 400 -> 100.0
        else -> 50.0
    }
    val pack = ingredient.toBase(ingredient.pack.size, ingredient.pack.unit)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IngredientPhoto(ingredient, Modifier.size(40.dp).clip(CircleShape))
        Column(Modifier.weight(1f)) {
            Text(ingredient.name.inLanguage(language))
            Note(amount?.let { "${number(it, if (it < 10) 1 else 0)} $unit" } ?: stringResource(R.string.pantry_enough))
        }
        if (amount == null) {
            TextButton({ vm.update { it.withStock(ingredient.id, pack) } }) { Text(stringResource(R.string.h_set_amount)) }
        } else {
            IconButton({
                val next = amount - step
                vm.update { if (next <= 0.0) it.leaveStock(ingredient.id) else it.withStock(ingredient.id, next) }
            }) { Icon(Icons.Outlined.Remove, stringResource(R.string.h_less)) }
            IconButton({ vm.update { it.withStock(ingredient.id, amount + step) } }) {
                Icon(Icons.Outlined.Add, stringResource(R.string.h_more))
            }
        }
        IconButton({ vm.pantry(ingredient.id) }) { Icon(Icons.Outlined.Close, stringResource(R.string.remove_pantry)) }
    }
}

@Composable
private fun Suggestions(vm: AppViewModel, start: String, openRecipe: (String) -> Unit, place: (String) -> Unit) {
    val language = LocalLanguage.current
    val engine = vm.engine
    val groups by produceState<Map<PantryGroup, List<PantryMatch>>?>(null, engine) {
        value = withContext(Dispatchers.Default) { engine.recipesMatchingPantry() }
    }
    Section(R.string.h_cook)
    if (vm.state.settings.lowCarb) Note(stringResource(R.string.low_carb_hidden))
    val result = groups ?: run { Status(R.string.loading_recipes); return }
    listOf(PantryGroup.READY to R.string.ready, PantryGroup.ONE_OR_TWO_MISSING to R.string.one_two_missing,
        PantryGroup.MORE_MISSING to R.string.small_shop).forEach { (group, label) ->
        // Under a high-protein goal only dishes up to the tolerance of 14 kcal per gram of protein, like the planner's budget limit.
        val lean = (vm.state.settings.nutritionGoal?.macros?.protein ?: 0) > 30
        val matches = result[group].orEmpty().filter { !lean || (it.recipe.proteinRatio ?: Double.MAX_VALUE) <= TOLERATED_RATIO }.take(when (group) { PantryGroup.READY -> 8; PantryGroup.ONE_OR_TWO_MISSING -> 6; else -> 3 })
        if (matches.isEmpty()) return@forEach
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        matches.forEach { match ->
            val recipe = vm.recipes[match.recipe.id] ?: match.recipe
            val missing = match.missingIngredientIds.mapNotNull { vm.ingredients[it]?.name?.inLanguage(language) }
            val without = match.without.mapNotNull { vm.ingredients[it]?.name?.inLanguage(language) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                RecipeRow(recipe, { openRecipe(recipe.id) },
                    listOfNotNull(
                        missing.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.missing, it.joinToString(", ")) },
                        without.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.h_without, it.joinToString(", ")) },
                    ).joinToString("\n").ifEmpty { null })
                Flow {
                    TextButton({ place(recipe.id) }) { Text(stringResource(R.string.add_to_week)) }
                    if (group == PantryGroup.READY) TextButton({ vm.cooked(recipe) }) { Text(stringResource(R.string.h_cooked)) }
                    if (match.missingIngredientIds.isNotEmpty()) TextButton({
                        vm.addIngredients(start, recipe, vm.state.settings.servings.toDouble(), match.missingIngredientIds)
                        vm.show(R.string.added_to_list)
                    }) { Text(stringResource(R.string.missing_to_list)) }
                }
            }
        }
    }
}
