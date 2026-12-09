package de.mo.moeat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The eight most frequent seed cuisines as adjectives; all others are found through the search. */
private val topCuisines = linkedMapOf(
    "Turkish" to R.string.e_cuisine_turkish, "British" to R.string.e_cuisine_british, "India" to R.string.e_cuisine_indian,
    "Thai" to R.string.e_cuisine_thai, "United States" to R.string.e_cuisine_american, "Spanish" to R.string.e_cuisine_spanish,
    "Chinese" to R.string.e_cuisine_chinese, "Algerian" to R.string.e_cuisine_algerian,
)

@Composable
private fun RecipeCard(recipe: Recipe, modifier: Modifier, onClick: () -> Unit) {
    val name = recipe.title.inLanguage(LocalLanguage.current)
    // Only the photo is rounded; clipping the whole card cut the first letter of the last line in the corner.
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FoodPhoto(recipe.image, Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.medium))
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Note(recipeMeta(recipe, showRatio = false))
    }
}

@Composable
internal fun bookName(book: Cookbook): String = when (book.id) {
    "favorites" -> stringResource(R.string.favorites)
    "saved" -> stringResource(R.string.saved)
    "mos_classics" -> stringResource(R.string.mos_classics)
    "current_week" -> stringResource(R.string.this_week)
    else -> book.title
}

internal fun MoeatState.editableBooks(): List<Cookbook> =
    listOf("favorites", "saved").map { key -> cookbooks.firstOrNull { it.id == key } ?: Cookbook(key, "") } +
        cookbooks.filterNot { it.id in setOf("favorites", "saved") }

@Composable
internal fun CookbookScreen(
    vm: AppViewModel, start: String, openRecipe: (String) -> Unit, openImport: () -> Unit,
    create: () -> Unit, idea: () -> Unit,
) {
    val lang = LocalLanguage.current
    val context = LocalContext.current
    val plan = vm.week(start)
    val settings = vm.state.settings
    var book by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var cuisine by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf("") }
    var fast by rememberSaveable { mutableStateOf(false) }
    var vegetarian by rememberSaveable { mutableStateOf(false) }
    var lowCarb by rememberSaveable { mutableStateOf(false) }
    var sugarFree by rememberSaveable { mutableStateOf(false) }
    var newBook by rememberSaveable { mutableStateOf(false) }
    var deleteBook by rememberSaveable { mutableStateOf(false) }
    val books = vm.state.editableBooks().filter { it.id != "favorites" && it.id != "saved" }.let { own ->
        vm.state.editableBooks().take(2) + vm.engine.mosClassics + Cookbook("current_week", "",
            (plan.slots.map { it.recipeId } + plan.extras.map { it.recipeId }).toSet()) + own
    }
    val selected = books.firstOrNull { it.id == book }
    val snapshot = vm.state
    val catalog = vm.catalog
    val recipes = vm.recipes
    val engine = vm.engine
    val choices = settings.copy(
        sugarFree = sugarFree || settings.sugarFree, lowCarb = lowCarb || settings.lowCarb,
        diet = if (vegetarian && settings.diet !in setOf(Diet.VEGETARIAN, Diet.VEGAN)) Diet.VEGETARIAN else settings.diet,
    )
    // Filtered and sorted list without the text search; a new engine only when a chip changes the diet settings.
    val filtered by produceState<List<Recipe>?>(null, engine, recipes, choices, cuisine, meal, fast, selected, lang) {
        value = null
        value = withContext(Dispatchers.Default) {
            val source = if (selected != null) selected.recipeIds.mapNotNull(recipes::get)
                else (if (choices == settings) engine else Moeat(catalog, snapshot.copy(settings = choices)))
                    .filterRecipes(meal.ifEmpty { null }).mapNotNull { recipes[it.id] }
                    .filter { (cuisine.isEmpty() || it.cuisine == cuisine) && (!fast || it.prepMin + it.cookMin <= 30) }
            source.sortedBy { it.title.inLanguage(lang).lowercase() }
        }
    }
    val query = debounced(search).trim()
    val discovered = remember(filtered, query, lang) {
        filtered?.let { list ->
            val words = searchWords(query)
            if (words.isEmpty()) list else list.filter { recipe ->
                val cuisineName = topCuisines[recipe.cuisine]?.let { context.getString(it) }.orEmpty()
                val ingredientNames = recipe.ingredients.mapNotNull { vm.ingredients[it.id]?.name }
                matchesSearch(words, listOf(recipe.title) + ingredientNames, recipe.cuisine, cuisineName)
            }
        }
    }
    var limit by rememberSaveable(book, search, cuisine, meal, fast, vegetarian, lowCarb, sugarFree) { mutableIntStateOf(24) }
    var filterSheet by rememberSaveable { mutableStateOf(false) }
    var addMenu by rememberSaveable { mutableStateOf(false) }
    val active = listOf(selected != null, cuisine.isNotEmpty(), meal.isNotEmpty(), fast, vegetarian, lowCarb, sugarFree).count { it }
    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title(stringResource(R.string.cookbook)) }
            Box {
                Button({ addMenu = true }) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.e_add_recipe))
                }
                DropdownMenu(addMenu, { addMenu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.import_recipe)) }, { addMenu = false; openImport() },
                        leadingIcon = { Icon(Icons.Outlined.Link, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.own_recipe)) }, { addMenu = false; create() },
                        leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.ai_idea)) }, { addMenu = false; idea() },
                        leadingIcon = { Icon(Icons.Outlined.AutoAwesome, null) })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field(search, { search = it }, R.string.search_recipes) }
            IconButton({ filterSheet = true }) {
                BadgedBox({ if (active > 0) Badge { Text(number(active)) } }) {
                    Icon(Icons.Outlined.Tune, if (active > 0) stringResource(R.string.e_filter_count, number(active))
                        else stringResource(R.string.e_filter))
                }
            }
        }
        if (selected != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Chip(bookName(selected), true) { book = "" }
            Spacer(Modifier.weight(1f))
            if (selected.id !in setOf("favorites", "saved", "current_week", "mos_classics")) {
                TextButton({ deleteBook = true }) { Text(stringResource(R.string.delete_book)) }
            }
        }
        val result = discovered
        if (result == null) Status(R.string.loading_recipes)
        else if (result.isEmpty()) {
            Note(stringResource(
                if (selected != null) R.string.empty_book
                else if (vm.seedMissing && vm.recipes.isEmpty()) R.string.error_seed else R.string.empty_discover))
            if (vm.state.settings.lowCarb) Note(stringResource(R.string.low_carb_hidden))
        }
        else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Page scrolls already, so a lazy grid would nest scrolling; two plain columns per row instead.
            result.take(limit).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { recipe -> RecipeCard(recipe, Modifier.weight(1f)) { openRecipe(recipe.id) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (result.size > limit) TextButton({ limit += 24 }) { Text(stringResource(R.string.more)) }
        }
    }
    if (filterSheet) Sheet(R.string.e_filter, { filterSheet = false }) {
        Section(R.string.e_books)
        Flow {
            books.forEach { entry -> Chip(bookName(entry), selected?.id == entry.id) { book = if (book == entry.id) "" else entry.id } }
            Chip(stringResource(R.string.new_book)) { newBook = true }
        }
        Section(R.string.filters)
        Flow {
            Chip(stringResource(R.string.quick), fast) { fast = !fast }
            val meatless = settings.diet in setOf(Diet.VEGETARIAN, Diet.VEGAN)
            Chip(stringResource(R.string.vegetarian), vegetarian || meatless, enabled = !meatless) { vegetarian = !vegetarian }
            Chip(stringResource(R.string.sugar_free), sugarFree || settings.sugarFree) { sugarFree = !sugarFree }
            Chip(stringResource(R.string.low_carb), lowCarb || settings.lowCarb) { lowCarb = !lowCarb }
        }
        Section(R.string.e_meal)
        Flow {
            mealLabels.forEach { (key, label) -> Chip(stringResource(label), meal == key) { meal = if (meal == key) "" else key } }
        }
        Section(R.string.cuisine)
        Flow {
            topCuisines.forEach { (key, label) ->
                Chip(stringResource(label), cuisine == key) { cuisine = if (cuisine == key) "" else key }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({
                book = ""; cuisine = ""; meal = ""; fast = false; vegetarian = false; lowCarb = false; sugarFree = false
            }, enabled = active > 0) { Text(stringResource(R.string.e_reset)) }
            Spacer(Modifier.weight(1f))
            Button({ filterSheet = false }) { Text(stringResource(R.string.e_show_results)) }
        }
    }
    if (newBook) NameDialog(R.string.new_book, { newBook = false }) { title ->
        val created = Cookbook(id(), title)
        vm.update { it.copy(cookbooks = it.cookbooks + created) }
        book = created.id
    }
    if (deleteBook && selected != null) Confirm(R.string.delete_book_confirm, { deleteBook = false }) {
        vm.update { it.copy(cookbooks = it.cookbooks.filterNot { entry -> entry.id == selected.id }) }
        book = ""
        deleteBook = false
    }
}

/** Search words without case; "Hähnchen Reis" means both words must appear somewhere in the recipe. */
internal fun searchWords(query: String): List<String> = foodText(query).split(' ', '\t', '\n').filter { it.isNotBlank() }

/** Every word must be found in a title or ingredient name (in any of the three languages) or in the cuisine. */
internal fun matchesSearch(words: List<String>, names: List<LocalizedText>, vararg extra: String): Boolean {
    val haystack = foodText((names.flatMap { listOf(it.de, it.en, it.ar) } + extra).joinToString(" | "))
    return words.all { it in haystack }
}
