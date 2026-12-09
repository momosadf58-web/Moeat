package de.mo.moeat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.recipeText(recipe: Recipe, ingredients: Map<String, Ingredient>, language: String, portions: Double): String {
    val lines = mutableListOf(recipe.title.inLanguage(language), "")
    recipe.ingredients.forEach { part ->
        val ingredient = ingredients[part.id] ?: return@forEach
        val quantity = ingredient.toBase(part.qty * portions / recipe.servings, part.unit)
        lines += "${ingredient.name.inLanguage(language)}: ${amount(niceQty(quantity, ingredient.baseUnit), ingredient.baseUnit)}"
    }
    lines += ""
    recipe.steps.inLanguage(language).forEachIndexed { index, step -> lines += "${index + 1}. $step" }
    recipe.sourceUrl?.let { lines += listOf("", it) }
    return lines.joinToString("\n").trim()
}

/** Basics nobody buys per recipe; the ingredient list names them once at the end, without amounts. */
private val basics = setOf("water", "salt", "sea_salt", "black_pepper")

@Composable
internal fun RecipeScreen(
    vm: AppViewModel, start: String, recipeId: String, slotKey: String?, back: () -> Unit,
    edit: (String) -> Unit, cook: (String, Double) -> Unit, place: (String) -> Unit,
) {
    val recipe = vm.recipes[recipeId]
    if (recipe == null) {
        Page {
            Title(stringResource(R.string.recipe), back)
            Note(stringResource(R.string.empty_recipe))
        }
        return
    }
    val language = LocalLanguage.current
    val context = LocalContext.current
    val state = vm.state
    val settings = state.settings
    val slot = slotKey?.let { key -> vm.week(start).slots.firstOrNull { it.key == key && it.recipeId == recipeId } }
    val name = recipe.title.inLanguage(language)
    var portions by rememberSaveable(recipeId) { mutableIntStateOf(slot?.servings ?: settings.servings) }
    // Planned portions follow the calorie goal (slot.portionScale), like the shopping list does.
    val scale = slot?.portionScale ?: 1.0
    val amount = portions * scale
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var books by rememberSaveable { mutableStateOf(false) }
    var delete by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val favorite = state.cookbooks.any { it.id == "favorites" && recipeId in it.recipeIds }
    val inBook = state.editableBooks().any { recipeId in it.recipeIds }
    val feedback = state.recipeFeedback[recipeId] ?: 0
    val own = state.userRecipes.any { it.id == recipeId }
    val hasSteps = recipe.steps.inLanguage(language).isNotEmpty()
    val photo = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { vm.savePhoto(recipeId, it) } }
    fun rate(value: Int) = vm.update {
        it.copy(recipeFeedback = if (feedback == value) it.recipeFeedback - recipeId else it.recipeFeedback + (recipeId to value))
    }
    // Cooking also takes the used amounts from the pantry stock; undoing gives them back.
    fun toggleCooked() = slot?.let { current ->
        vm.update { it.withCooked(start, current.key, !current.cooked, vm.recipes, vm.ingredients) }
    }
    val actions: @Composable RowScope.() -> Unit = {
        FilledTonalIconButton({ vm.book("favorites", recipeId) }) {
            if (favorite) Icon(Icons.Filled.Favorite, stringResource(R.string.remove_favorite), tint = LocalSaffron.current)
            else Icon(Icons.Outlined.FavoriteBorder, stringResource(R.string.add_favorite))
        }
        FilledTonalIconButton({
            runCatching { context.shareText(context.recipeText(recipe, vm.ingredients, language, amount)) }
                .onFailure { vm.show(R.string.error_general) }
        }) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
        FilledTonalIconButton({ books = true }) {
            Icon(if (inBook) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, stringResource(R.string.add_to_book))
        }
        Box {
            FilledTonalIconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.w_more_actions)) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.add_to_list)) }, {
                    menu = false
                    vm.addIngredients(start, recipe, amount)
                    vm.show(R.string.added_to_list)
                }, leadingIcon = { Icon(Icons.Outlined.ShoppingBasket, null) })
                if (slot != null) DropdownMenuItem({ Text(stringResource(if (slot.cooked) R.string.cooked else R.string.mark_cooked)) }, {
                    menu = false
                    toggleCooked()
                }, leadingIcon = { Icon(if (slot.cooked) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle, null) })
                DropdownMenuItem({ Text(stringResource(R.string.own_photo)) }, {
                    menu = false
                    photo.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                }, leadingIcon = { Icon(Icons.Outlined.AddAPhoto, null) })
                if (own) {
                    DropdownMenuItem({ Text(stringResource(R.string.edit)) }, {
                        menu = false
                        edit(recipeId)
                    }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }, {
                        menu = false
                        delete = true
                    }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) })
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val bar: @Composable (Modifier) -> Unit = { modifier ->
                Row(modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                    Spacer(Modifier.weight(1f))
                    actions()
                }
            }
            // Without a photo the page starts with the title, not with an empty area.
            if (recipe.image.isNullOrBlank()) bar(Modifier) else Box {
                FoodPhoto(recipe.image, Modifier.fillMaxWidth().height(280.dp)
                    .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)))
                // Label photos that illustrate a similar dish.
                val photoLabel = when {
                    recipe.id in vm.state.aiPhotos -> R.string.ai_photo
                    recipe.id.startsWith("mo_") && recipe.id !in vm.state.recipePhotos -> R.string.example_photo
                    else -> null
                }
                if (photoLabel != null) Text(stringResource(photoLabel),
                    Modifier.align(Alignment.BottomEnd).padding(16.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
                bar(Modifier)
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, style = MaterialTheme.typography.headlineMedium)
                    val factor = fraction(scale).takeIf { settings.nutritionGoal != null && it != "1" }
                    Note(facts(recipe.mealTypes.joinToString(listSeparator()) { context.meal(it) },
                        stringResource(R.string.w_minutes, number(recipe.prepMin + recipe.cookMin)),
                        factor?.let { stringResource(R.string.w_portion_factor, it) }))
                }
                Panel {
                    Text(stringResource(R.string.per_portion), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.w_kcal, number(recipe.nutrition.kcal * scale)), style = MaterialTheme.typography.titleLarge)
                    Note(stringResource(R.string.w_macros, number(recipe.nutrition.protein * scale),
                        number(recipe.nutrition.carbs * scale), number(recipe.nutrition.fat * scale)))
                    if (recipe.nutritionIncomplete) Note(stringResource(R.string.b_nutrition_missing))
                    recipe.proteinRatio?.let { ratio ->
                        val state = when {
                            ratio <= GOLDEN_RATIO -> RatioState.GOLD
                            vm.engine.meetsProteinRule(recipe) -> RatioState.TOLERATED
                            else -> RatioState.OVER
                        }
                        RatioBadge(stringResource(when (state) {
                            RatioState.GOLD -> R.string.r_ratio_gold
                            RatioState.TOLERATED -> R.string.r_ratio_tolerated
                            RatioState.OVER -> R.string.r_ratio
                        }, number(ratio, 1)), state)
                        if (state == RatioState.OVER && vm.state.settings.highProtein) Note(stringResource(R.string.r_ratio_over_hint))
                    }
                    Note(stringResource(R.string.r_computed))
                    val without = vm.engine.without(recipe).mapNotNull { vm.ingredients[it]?.name?.inLanguage(language) }
                    if (without.isNotEmpty()) Note(stringResource(R.string.r_without, without.joinToString(", ")))
                }
                Stepper(stringResource(R.string.portions), number(portions),
                    { portions = (portions - 1).coerceAtLeast(1) }, { portions = (portions + 1).coerceAtMost(48) })
                if (slot?.cooked == true || feedback != 0) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.w_how_was_it), Modifier.weight(1f))
                    IconButton({ rate(1) }) {
                        if (feedback > 0) Icon(Icons.Filled.ThumbUp, stringResource(R.string.like), tint = MaterialTheme.colorScheme.primary)
                        else Icon(Icons.Outlined.ThumbUp, stringResource(R.string.like))
                    }
                    IconButton({ rate(-1) }) {
                        if (feedback < 0) Icon(Icons.Filled.ThumbDown, stringResource(R.string.dislike), tint = MaterialTheme.colorScheme.error)
                        else Icon(Icons.Outlined.ThumbDown, stringResource(R.string.dislike))
                    }
                }
                SourceLine(recipe)
                TabRow(tab, containerColor = MaterialTheme.colorScheme.background) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.ingredients)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.instructions)) })
                }
                if (tab == 0) IngredientList(vm, recipe, amount, start.takeIf { slot == null })
                else {
                    val steps = recipe.steps.inLanguage(language)
                    if (steps.isEmpty()) Note(stringResource(R.string.no_steps))
                    steps.forEachIndexed { index, step ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(number(index + 1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(step, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        // Main action in thumb reach: cook what is planned, otherwise plan it.
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val cookNow: @Composable RowScope.(Boolean) -> Unit = { primary ->
                    if (primary) Button({ cook(recipeId, amount) }, Modifier.weight(1f)) { Text(stringResource(R.string.w_cook_now)) }
                    else OutlinedButton({ cook(recipeId, amount) }, Modifier.weight(1f)) { Text(stringResource(R.string.w_cook_now)) }
                }
                if (slot != null && hasSteps) {
                    cookNow(true)
                    OutlinedButton({ place(recipeId) }, Modifier.weight(1f)) { Text(stringResource(R.string.add_to_week)) }
                } else {
                    Button({ place(recipeId) }, Modifier.weight(1f)) { Text(stringResource(R.string.add_to_week)) }
                    if (hasSteps) cookNow(false)
                }
            }
        }
    }
    if (books) Sheet(R.string.choose_books, { books = false }) {
        state.editableBooks().forEach { book ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(recipeId in book.recipeIds, { vm.book(book.id, recipeId) })
                Text(bookName(book))
            }
        }
    }
    if (delete) Confirm(R.string.delete_recipe_confirm, { delete = false }) {
        delete = false
        vm.deleteRecipe(recipeId, back)
    }
}

@Composable
private fun SourceLine(recipe: Recipe) {
    val context = LocalContext.current
    val label = when (recipe.source) {
        "Mo" -> R.string.source_mo
        "eigen" -> R.string.source_own
        "import" -> R.string.source_import
        "ki" -> R.string.source_ai
        "Moeat" -> R.string.source_moeat
        "Moeat-Baukasten" -> R.string.source_baukasten
        "Web" -> R.string.source_web
        else -> R.string.source_mealdb
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Note(stringResource(label))
        val url = recipe.sourceUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (url != null) TextButton({
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }) {
            Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.open_source))
        }
    }
}

@Composable
/**
 * Ingredients with a tick for "hab ich". A planned recipe's shopping list follows at once; for an unplanned one
 * [listWeek] offers "Fehlendes auf die Liste" (manual items in that week's list).
 */
private fun IngredientList(vm: AppViewModel, recipe: Recipe, portions: Double, listWeek: String? = null) {
    val language = LocalLanguage.current
    val context = LocalContext.current
    val extras = recipe.ingredients.mapNotNull { part -> part.id.takeIf { it in basics }?.let { vm.ingredients[it] } }
        .distinctBy { it.id }.map { it.name.inLanguage(language) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Note(stringResource(R.string.r_tick_hint))
        recipe.ingredients.forEach { part ->
            if (part.id in basics) return@forEach
            val ingredient = vm.ingredients[part.id] ?: return@forEach
            val name = ingredient.name.inLanguage(language)
            val quantity = ingredient.toBase(part.qty * portions / recipe.servings, part.unit)
            val have = vm.state.atHome(ingredient)
            val toggle = {
                vm.update {
                    when {
                        !have -> it.withStatus(ingredient, ingredient.id, StockStatus.IN_STOCK)
                        it.status(ingredient) == StockStatus.IN_STOCK -> it.leaveStock(ingredient.id)
                        else -> it.withStatus(ingredient, ingredient.id, StockStatus.NONE)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IngredientPhoto(ingredient, Modifier.size(40.dp).clip(CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(name)
                    part.note?.inLanguage(language)?.takeIf { it.isNotBlank() }?.let { Note(it) }
                }
                Text(context.amount(niceQty(quantity, ingredient.baseUnit), ingredient.baseUnit))
                Checkbox(have, { toggle() })
            }
        }
        val missing = recipe.ingredients.filter { it.id !in basics && vm.ingredients[it.id]?.let(vm.state::atHome) == false }.map { it.id }.toSet()
        if (listWeek != null && missing.isNotEmpty()) OutlinedButton({
            vm.addIngredients(listWeek, recipe, portions, missing)
            vm.show(R.string.added_to_list)
        }) { Text(stringResource(R.string.missing_to_list)) }
        if (extras.isNotEmpty()) Note(stringResource(R.string.w_also, extras.joinToString(listSeparator())))
    }
}

@Composable
internal fun CookMode(vm: AppViewModel, recipeId: String, portions: Double?, back: () -> Unit) {
    val recipe = vm.recipes[recipeId]
    val language = LocalLanguage.current
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val steps = recipe?.steps?.inLanguage(language).orEmpty()
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Title(recipe?.title?.inLanguage(language) ?: stringResource(R.string.recipe), back)
        if (steps.isEmpty()) {
            Note(stringResource(R.string.no_steps))
            return
        }
        var showIngredients by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Note(stringResource(R.string.step_of, number(pager.currentPage + 1), number(steps.size))) }
            // The amounts chosen on the recipe page, reachable without leaving the current step.
            if (recipe != null) TextButton({ showIngredients = true }) { Text(stringResource(R.string.ingredients)) }
        }
        if (showIngredients && recipe != null) Sheet(R.string.ingredients, { showIngredients = false }) {
            IngredientList(vm, recipe, portions ?: recipe.servings.toDouble())
        }
        LinearProgressIndicator(progress = { (pager.currentPage + 1f) / steps.size }, Modifier.fillMaxWidth())
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.CenterStart) {
                Text(steps[page], style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Default,
                    fontSize = 26.sp, lineHeight = 36.sp))
            }
        }
        StepTimer(stepMinutes(steps[pager.currentPage]))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                Modifier.weight(1f), enabled = pager.currentPage > 0) { Text(stringResource(R.string.previous_step)) }
            if (pager.currentPage < steps.lastIndex) {
                Button({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.next_step))
                }
            } else Button(back, Modifier.weight(1f)) { Text(stringResource(R.string.done)) }
        }
    }
}

/** Puts a recipe on a chosen day and meal, or as an extra. */
@Composable
internal fun PlaceSheet(vm: AppViewModel, start: String, recipeId: String, close: () -> Unit) {
    val recipe = vm.recipes[recipeId]
    val active = vm.state.settings.activeMeals()
    val today = (java.time.LocalDate.now().dayOfWeek.value - 1).takeIf { start == monday().toString() } ?: 0
    var day by rememberSaveable { mutableIntStateOf(today) }
    var meal by rememberSaveable { mutableStateOf(recipe?.mealTypes?.firstOrNull { it in active } ?: active.firstOrNull() ?: "") }
    Sheet(R.string.add_to_week, { if (!vm.busy) close() }) {
        if (recipe == null) {
            Note(stringResource(R.string.empty_recipe))
            return@Sheet
        }
        Section(R.string.choose_day)
        Flow { weekdayLabels.forEachIndexed { index, label -> Chip(stringResource(label), day == index) { day = index } } }
        Section(R.string.choose_meal)
        Flow {
            active.forEach { key -> Chip(LocalContext.current.meal(key), meal == key) { meal = key } }
            Chip(stringResource(R.string.extra), meal.isEmpty()) { meal = "" }
        }
        if (vm.busy) Status(R.string.working)
        Button({
            vm.place(start, day, meal.ifEmpty { null }, recipeId, vm.state.settings.servings) {
                vm.show(R.string.placed)
                close()
            }
        }, enabled = !vm.busy) { Text(stringResource(R.string.add_to_week)) }
    }
}

/** Picks a recipe for an empty plate or an extra on a day. */
@Composable
internal fun AddSheet(vm: AppViewModel, start: String, day: Int, meal: String?, close: () -> Unit) {
    val language = LocalLanguage.current
    val engine = vm.engine
    val recipes = vm.recipes
    var query by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable(query) { mutableIntStateOf(30) }
    val found by produceState<List<Recipe>?>(null, engine, meal, query, language) {
        value = null
        value = withContext(Dispatchers.Default) {
            engine.filterRecipes(meal).mapNotNull { recipes[it.id] }
                .filter { it.title.inLanguage(language).contains(query.trim(), true) }
                .sortedBy { it.title.inLanguage(language).lowercase() }
        }
    }
    Sheet(R.string.choose_recipe, { if (!vm.busy) close() }) {
        Note(listOf(stringResource(weekdayLabels[day]), meal?.let { LocalContext.current.meal(it) } ?: stringResource(R.string.extra))
            .joinToString(", "))
        Field(query, { query = it }, R.string.search_recipes)
        val list = found
        if (vm.busy || list == null) Status(R.string.working)
        if (list?.isEmpty() == true) Note(stringResource(R.string.empty_discover))
        list.orEmpty().take(limit).forEach { recipe ->
            RecipeRow(recipe, {
                if (!vm.busy) vm.place(start, day, meal, recipe.id, vm.state.settings.servings) { close() }
            })
        }
        if ((list?.size ?: 0) > limit) TextButton({ limit += 30 }) { Text(stringResource(R.string.more)) }
    }
}

private val minutePattern = Regex("""(\d+)(?:\s*[–-]\s*\d+)?\s*(?:Minuten|Minute|Min\.?|minutes|minute|min|دقيقة|دقائق)""", RegexOption.IGNORE_CASE)

/** The first cooking time in a step ("15–17 Minuten" gives 15), or null when the step names none. */
internal fun stepMinutes(step: String): Int? =
    minutePattern.find(step)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..240 }

/**
 * One tap starts a timer for the time the current step names. It survives turning pages and ends with a tone
 * and a short vibration; the screen already stays on in the cooking mode.
 */
@Composable
private fun StepTimer(minutes: Int?) {
    val context = LocalContext.current
    var endAt by rememberSaveable { mutableLongStateOf(0L) }
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(endAt) {
        while (endAt > 0) {
            left = (endAt - System.currentTimeMillis()).coerceAtLeast(0)
            if (left == 0L) {
                runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 90)
                    .startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 1500) }
                runCatching {
                    val vibrator = context.getSystemService(android.os.Vibrator::class.java)
                    vibrator?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
                }
                endAt = 0L
                break
            }
            kotlinx.coroutines.delay(250)
        }
    }
    when {
        endAt > 0 -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val seconds = (left + 999) / 1000
            Text("%d:%02d".format(seconds / 60, seconds % 60), Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium, color = LocalSaffron.current)
            TextButton({ endAt = 0L }) { Text(stringResource(R.string.timer_stop)) }
        }
        minutes != null -> OutlinedButton({ endAt = System.currentTimeMillis() + minutes * 60_000L }) {
            Icon(Icons.Outlined.Timer, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.timer_start, number(minutes)))
        }
    }
}
