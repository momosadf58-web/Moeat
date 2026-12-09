package de.mo.moeat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.ai.DraftIngredient
import de.mo.moeat.core.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class EditorState(
    val recipe: Recipe,
    val warnings: List<String> = emptyList(),
    val added: List<Ingredient> = emptyList(),
    val steps: String = "",
    /** Ingredients that came without kcal; they keep their two input fields while being filled in. */
    val unknown: Set<String> = emptySet(),
    /** Nutrition was estimated from the ingredients and follows their changes until edited by hand. */
    val auto: Boolean = false,
    /** Bumped when nutrition is set from outside, so its fields show the new values. */
    val round: Int = 0,
)

/** Fills nutrition from ingredient values while it is missing or still the estimate. */
private fun EditorState.estimated(known: Map<String, Ingredient>): EditorState {
    if (!recipe.nutritionIncomplete && !auto) return this
    val found = estimateNutrition(recipe, known + added.associateBy { it.id })
    return when {
        found == recipe.nutrition -> copy(auto = true)
        found != null -> copy(recipe = recipe.copy(nutrition = found), auto = true, round = round + 1)
        auto -> copy(recipe = recipe.copy(nutrition = Nutrition()), auto = false, round = round + 1)
        else -> this
    }
}

private val animalLabels = linkedMapOf("none" to R.string.b_animal_none, "dairy_egg" to R.string.b_animal_dairy_egg,
    "fish" to R.string.b_animal_fish, "meat" to R.string.b_animal_meat)

private val EditorSaver = Saver<EditorState?, String>(
    save = { it?.let(Json::encodeToString) ?: "" },
    restore = { text -> text.takeIf { it.isNotEmpty() }?.let { Json.decodeFromString<EditorState>(it) } },
)

/** Creates, edits or reviews an imported draft. [mode] is "new", "edit" or "draft". */
@Composable
internal fun RecipeEditor(vm: AppViewModel, mode: String, recipeId: String, back: () -> Unit, saved: (String) -> Unit) {
    val language = LocalLanguage.current
    var editor by rememberSaveable(mode, recipeId, stateSaver = EditorSaver) { mutableStateOf<EditorState?>(null) }
    var missing by rememberSaveable { mutableStateOf(false) }
    var book by rememberSaveable { mutableStateOf(if (mode == "edit") "" else "saved") }
    LaunchedEffect(mode, recipeId) {
        if (editor != null) return@LaunchedEffect
        fun open(recipe: Recipe, warnings: List<String> = emptyList(), added: List<Ingredient> = emptyList()) {
            val title = recipe.title.withLanguage(language, recipe.title.inLanguage(language))
            editor = EditorState(recipe.copy(title = title), warnings, added,
                steps = recipe.steps.inLanguage(language).joinToString("\n")).estimated(vm.ingredients)
        }
        when (mode) {
            "draft" -> vm.readDraft { draft -> if (draft == null) missing = true else open(draft.recipe, draft.warnings,
                // A stored ingredient with the same ID wins over the draft's copy.
                draft.ingredients.filter { it.id !in vm.ingredients }) }
            "edit" -> vm.state.userRecipes.firstOrNull { it.id == recipeId }?.let { open(it) } ?: run { missing = true }
            else -> open(Recipe(id(), "eigen", title = LocalizedText(), servings = 2, mealTypes = setOf("dinner"),
                ingredients = emptyList(), nutrition = Nutrition()))
        }
    }
    val titleRes = when (mode) { "draft" -> R.string.check_draft; "edit" -> R.string.edit_recipe; else -> R.string.new_recipe }
    val current = editor
    Page {
        Title(stringResource(titleRes), back)
        if (missing) {
            Note(stringResource(if (mode == "draft") R.string.draft_missing else R.string.empty_recipe), error = true)
            return@Page
        }
        if (current == null) {
            Status(R.string.working)
            return@Page
        }
        val recipe = current.recipe
        fun change(next: Recipe) { editor = current.copy(recipe = next).estimated(vm.ingredients) }
        if (current.warnings.isNotEmpty()) Panel {
            Text(stringResource(R.string.warnings), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            current.warnings.forEach { Note(it) }
        }
        Field(when (language) { "ar" -> recipe.title.ar; "en" -> recipe.title.en; else -> recipe.title.de },
            { change(recipe.copy(title = recipe.title.withLanguage(language, it))) }, R.string.title)
        Stepper(stringResource(R.string.portions), number(recipe.servings),
            { change(recipe.copy(servings = (recipe.servings - 1).coerceAtLeast(1))) },
            { change(recipe.copy(servings = (recipe.servings + 1).coerceAtMost(100))) })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(recipe.prepMin.toString(), { change(recipe.copy(prepMin = minutes(it))) }, R.string.prep_minutes,
                keyboard = KeyboardType.Number, modifier = Modifier.weight(1f))
            Field(recipe.cookMin.toString(), { change(recipe.copy(cookMin = minutes(it))) }, R.string.cook_minutes,
                keyboard = KeyboardType.Number, modifier = Modifier.weight(1f))
        }
        Section(R.string.which_meals)
        MealFields(recipe.mealTypes) { change(recipe.copy(mealTypes = it)) }

        Section(R.string.ingredients)
        if (recipe.ingredients.isEmpty()) Note(stringResource(R.string.no_ingredients))
        recipe.ingredients.forEachIndexed { index, part ->
            val ingredient = current.added.firstOrNull { it.id == part.id } ?: vm.ingredients[part.id]
            fun replace(next: RecipeIngredient?) = change(recipe.copy(ingredients =
                recipe.ingredients.toMutableList().apply { if (next == null) removeAt(index) else set(index, next) }))
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ingredient?.name?.inLanguage(language) ?: part.id, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton({ replace(null) }) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.remove)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DecimalField(part.qty, "${recipe.id}-$index-${part.id}", R.string.quantity, Modifier.weight(1f)) {
                        replace(part.copy(qty = it))
                    }
                    UnitPicker(part.unit) { replace(part.copy(unit = it)) }
                }
                if (ingredient != null && (ingredient.kcalMissing || ingredient.animal == ANIMAL_UNKNOWN || ingredient.id in current.unknown)) {
                    UnknownFields(ingredient, "${recipe.id}-$index-${part.id}") { next ->
                        editor = current.copy(added = current.added.filterNot { it.id == next.id } + next,
                            unknown = current.unknown + next.id).estimated(vm.ingredients)
                    }
                }
            }
        }
        IngredientSearch(vm, current.added) { ingredient, created ->
            val unit = when (ingredient.baseUnit) { "ml" -> "ml"; "stk" -> "stk"; else -> "g" }
            val quantity = if (unit == "stk") 1.0 else 100.0
            editor = current.copy(
                recipe = recipe.copy(ingredients = recipe.ingredients + RecipeIngredient(ingredient.id, quantity, unit)),
                added = if (created) current.added + ingredient else current.added,
            ).estimated(vm.ingredients)
        }

        Section(R.string.instructions)
        Field(current.steps, { editor = current.copy(steps = it) }, R.string.steps_hint, lines = 6)

        Section(R.string.nutrition_per_portion)
        val n = recipe.nutrition
        if (recipe.nutritionIncomplete) Note(stringResource(R.string.b_nutrition_incomplete), error = true)
        else if (current.auto) Note(stringResource(R.string.b_nutrition_estimated))
        fun nutrition(next: Nutrition) { editor = current.copy(recipe = recipe.copy(nutrition = next), auto = false) }
        val key = "${recipe.id}-${current.round}"
        DecimalField(n.kcal, "$key-kcal", R.string.kcal_label) { nutrition(n.copy(kcal = it)) }
        DecimalField(n.protein, "$key-protein", R.string.protein_g) { nutrition(n.copy(protein = it)) }
        DecimalField(n.carbs, "$key-carbs", R.string.carbs_g) { nutrition(n.copy(carbs = it)) }
        DecimalField(n.fat, "$key-fat", R.string.fat_g) { nutrition(n.copy(fat = it)) }

        if (mode != "edit") {
            Section(R.string.save_to_book)
            Flow { vm.state.editableBooks().forEach { entry -> Chip(bookName(entry), book == entry.id) { book = entry.id } } }
        }
        if (vm.busy) Status(R.string.working)
        Button({
            val steps = current.steps.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val final = recipe.copy(steps = recipe.steps.withLanguage(language, steps))
            // New ingredients and stored ones whose type or kcal were filled in here.
            val used = current.added.filter { added -> final.ingredients.any { it.id == added.id } && vm.ingredients[added.id] != added }
            vm.saveRecipe(final, used, book.ifEmpty { null }) { saved(final.id) }
        }, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text(stringResource(R.string.save)) }
    }
}

private fun minutes(text: String): Int = latinDigits(text).filter { it in '0'..'9' }.take(4).toIntOrNull()?.coerceAtMost(1440) ?: 0

@Composable
private fun DecimalField(value: Double, key: String, label: Int, modifier: Modifier = Modifier, change: (Double) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(if (value == 0.0) "" else number(value, 1).replace(".", "")) }
    Field(text, {
        text = it
        val amount = if (it.isBlank()) 0.0 else decimal(it)?.takeIf { parsed -> parsed >= 0 }
        if (amount != null) change(amount)
    }, label, keyboard = KeyboardType.Decimal, modifier = modifier)
}

/** Type and kcal per 100 g for an ingredient the catalog does not know. Blank kcal keeps it unknown. */
@Composable
private fun UnknownFields(ingredient: Ingredient, key: String, change: (Ingredient) -> Unit) {
    Note(stringResource(R.string.b_unknown_ingredient))
    Flow {
        animalLabels.forEach { (value, label) ->
            Chip(stringResource(label), ingredient.animal == value) { change(ingredient.copy(animal = value)) }
        }
    }
    var text by rememberSaveable(key) {
        mutableStateOf(if (ingredient.kcalMissing) "" else number(ingredient.kcal100, 1).replace(".", ""))
    }
    Field(text, {
        text = it
        val kcal = decimal(it)?.takeIf { value -> value in 0.0..900.0 }
        if (it.isBlank() || kcal != null) change(ingredient.copy(kcal100 = kcal ?: 0.0, kcalMissing = kcal == null))
    }, R.string.b_kcal100, keyboard = KeyboardType.Decimal)
}

@Composable
private fun UnitPicker(unit: String, choose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(unitLabels[unit]?.let { stringResource(it) } ?: unit) }
        DropdownMenu(open, { open = false }) {
            unitLabels.forEach { (key, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { choose(key); open = false })
            }
        }
    }
}

@Composable
private fun IngredientSearch(vm: AppViewModel, added: List<Ingredient>, add: (Ingredient, Boolean) -> Unit) {
    val language = LocalLanguage.current
    var query by rememberSaveable { mutableStateOf("") }
    Field(query, { query = it }, R.string.add_ingredient)
    val text = query.trim()
    if (text.isEmpty()) return
    val matches = (vm.ingredients.values + added).filter { it.name.inLanguage(language).contains(text, true) }
        .sortedBy { it.name.inLanguage(language).length }.take(8)
    Flow {
        matches.forEach { item ->
            Chip(item.name.inLanguage(language)) { add(item, false); query = "" }
        }
        if (matches.none { it.name.inLanguage(language).equals(text, true) }) {
            AssistChip({
                val created = DraftIngredient(LocalizedText(text, text, text), 1.0, "g").toUserIngredient()
                add(created, created.id !in vm.ingredients)
                query = ""
            }, label = { Text(stringResource(R.string.new_ingredient, text)) })
        }
    }
}
