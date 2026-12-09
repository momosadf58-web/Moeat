package de.mo.moeat.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mo.moeat.R
import de.mo.moeat.ai.*
import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import de.mo.moeat.data.orphanedPhotos
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

internal class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = Store(app.filesDir)
    private val writes = Mutex()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    var state by mutableStateOf(MoeatState())
        private set
    var catalog by mutableStateOf(SeedCatalog(emptyList(), emptyList(), emptyList()))
        private set
    var loading by mutableStateOf(true)
        private set
    var storageUnavailable by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Int?>(null)
        private set
    /** Format arguments for [notice], e.g. the counts of a restored backup. */
    var noticeArgs by mutableStateOf<Array<Any>>(emptyArray())
        private set
    var keyStored by mutableStateOf(false)
        private set
    // Rebuilt when the catalog changes, e.g. after a successful seed retry.
    private val ai by derivedStateOf { createAiServices(app, store, catalog) }
    private var draft by mutableStateOf<ImportDraft?>(null)

    val engine by derivedStateOf { Moeat(catalog, state) }
    // The same pork, usability and reference checks as the planner.
    val ingredients by derivedStateOf { engine.ingredients }
    val recipes by derivedStateOf {
        engine.recipes.mapValues { (id, recipe) -> recipe.copy(image = state.recipePhotos[id] ?: recipe.image) }
    }
    val seedMissing get() = catalog.recipes.isEmpty() || catalog.ingredients.isEmpty() || catalog.stores.isEmpty()

    private var seedsRead = false

    /** The large food directory (BLS), loaded once in the background; empty until then. */
    var directory by mutableStateOf<List<DirectoryFood>>(emptyList())
        private set

    /**
     * Makes a directory food a usable ingredient (once) and returns its ID. A food the catalog already has (same
     * BLS code) maps to that catalog ingredient, so there is never a second ID for the same food.
     */
    fun adopt(food: DirectoryFood): String {
        ingredients.values.firstOrNull { it.bls == food.code }?.let { return it.id }
        update { snapshot ->
            if (snapshot.userIngredients.any { it.id == food.ingredientId }) snapshot
            else snapshot.copy(userIngredients = snapshot.userIngredients + food.toIngredient())
        }
        return food.ingredientId
    }

    var animatedWeek by mutableStateOf<String?>(null)
        private set
    var planGeneration by mutableIntStateOf(0)
        private set

    init {
        load()
        viewModelScope.launch {
            directory = withContext(Dispatchers.IO) {
                runCatching { Directory.parse(app.assets.open("seed/directory.json").bufferedReader().use { it.readText() }) }
                    .getOrDefault(emptyList())
            }
        }
    }

    fun load() {
        loading = true
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                if (!seedsRead) {
                    val loaded = runCatching { SeedLoader.load { app.assets.open(it) } }.getOrNull()
                    withContext(Dispatchers.Main) {
                        // Only a successful read counts, so "retry" also reloads the seeds.
                        if (loaded != null) {
                            catalog = loaded
                            seedsRead = true
                        }
                    }
                }
                runCatching { store.loadWithSource() to (store.loadGeminiKey() != null) }
            }
            saved.onSuccess { (loaded, key) ->
                val (snapshot, source) = loaded
                state = snapshot
                keyStored = key
                storageUnavailable = false
                runCatching { Reminders.schedule(app, state) }
                fillFoodImages()
                runCatching { writes.withLock { withContext(Dispatchers.IO) { orphanedPhotos(app.filesDir, snapshot, source).forEach(File::delete) } } }
            }.onFailure { storageUnavailable = true }
            loading = false
        }
    }

    /** Sets both unreadable data files aside (`moeat.json.kaputt-<time>`) and starts with empty data. */
    fun startOver() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { store.startOver() } }
            load()
        }
    }

    private suspend fun deletePhoto(path: String?) {
        if (path == null) return
        val directory = File(app.filesDir, "photos").canonicalPath + File.separator
        withContext(Dispatchers.IO) {
            File(app.filesDir, path).takeIf { it.canonicalPath.startsWith(directory) }?.delete()
        }
    }

    fun show(message: Int, vararg args: Any) {
        noticeArgs = arrayOf(*args)
        notice = message
    }
    fun clearNotice() { notice = null }
    fun week(start: String): WeekPlan = state.weeks[start] ?: WeekPlan(start)

    fun update(change: (MoeatState) -> MoeatState) {
        viewModelScope.launch {
            try {
                writes.withLock { commit(change(state)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                show(R.string.error_storage)
            }
        }
    }

    private suspend fun commit(next: MoeatState) {
        if (next == state) return
        withContext(Dispatchers.IO) { store.save(next) }
        val reminderChanged = next.reminders != state.reminders
        state = next
        if (reminderChanged) runCatching { Reminders.schedule(app, next) }.onFailure { show(R.string.error_general) }
    }

    fun settings(change: (Settings) -> Settings) = update { it.copy(settings = change(it.settings)) }
    fun pantry(ingredientId: String) = update { it.toggleStock(ingredients[ingredientId], ingredientId) }
    fun dislike(ingredientId: String) = update { it.toggleDislike(ingredientId) }

    /** "Jetzt gekocht" without a plan: takes the recipe's amounts for the household from the stock. */
    fun cooked(recipe: Recipe) {
        update { it.consumeRecipe(recipe, it.settings.servings.toDouble(), ingredients).first }
        show(R.string.h_cooked_done)
    }

    fun plan(start: String, choices: Settings, ownOnly: Boolean, setup: Boolean = false, onlyGaps: Boolean = false, done: () -> Unit) {
        work {
            writes.withLock {
                val snapshot = state
                val old = week(start)
                val ids = snapshot.cookbooks.flatMap { it.recipeIds }.toSet() + snapshot.userRecipes.map { it.id }
                // Days that are already over are neither planned nor bought; the saved cooking days stay as chosen.
                val today = LocalDate.now()
                val planned = choices.copy(cookDays = daysFromToday(LocalDate.parse(start), today, choices.cookDays),
                    budgetCents = budgetFromToday(choices.budgetCents, LocalDate.parse(start), today))
                val result = withContext(Dispatchers.Default) {
                    val source = if (ownOnly) catalog.copy(recipes = catalog.recipes.filter { it.id in ids }) else catalog
                    val draftPlan = Moeat(source, snapshot.copy(settings = planned)).planWeek(LocalDate.parse(start))
                    val kept = if (onlyGaps) old else withoutDays(old, planned.cookDays)
                    val added = if (onlyGaps) gapsOnly(old, draftPlan.slots) else draftPlan.slots
                    kept.copy(slots = (kept.slots + added).sortedBy { it.day },
                        budgetCents = weekBudget(kept, choices.budgetCents, planned.budgetCents))
                }
                if (onlyGaps && result.slots.size == old.slots.size) {
                    show(R.string.plan_no_gaps)
                    return@withLock
                }
                val empty = result.slots.none { it.day in planned.cookDays }
                if (empty && !setup) {
                    show(if (seedMissing && recipes.isEmpty()) R.string.error_seed else R.string.error_plan)
                    return@withLock
                }
                val settings = if (setup) choices.copy(onboardingDone = true) else snapshot.settings.copy(
                    sugarFree = choices.sugarFree, lowCarb = choices.lowCarb, fastingWindow = choices.fastingWindow,
                )
                // An empty result during setup keeps the old plan; the settings are still taken over.
                if (empty) commit(snapshot.copy(settings = settings))
                else {
                    commit(snapshot.copy(settings = settings, weeks = snapshot.weeks + (start to result),
                        shopping = snapshot.shopping + (start to withStandards(snapshot, start))))
                    animatedWeek = start
                    planGeneration++
                    fillFoodImages()
                }
                done()
            }
        }
    }

    /** The week's list plus the "Standards" items it does not contain yet. */
    private fun withStandards(snapshot: MoeatState, start: String): ShoppingState {
        val current = snapshot.shopping[start] ?: ShoppingState()
        val known = current.manual.map { it.text.trim().lowercase() }.toSet()
        val standards = snapshot.lists.firstOrNull { it.id == "standards" }?.items.orEmpty()
            .filter { it.text.trim().lowercase() !in known }.map { it.copy(id = id(), checked = false) }
        return current.copy(manual = current.manual + standards)
    }

    fun changeWeek(start: String, change: (WeekPlan) -> WeekPlan) = update { snapshot ->
        snapshot.copy(weeks = snapshot.weeks + (start to change(snapshot.weeks[start] ?: WeekPlan(start))))
    }

    fun swap(start: String, key: String, recipeId: String, done: () -> Unit) = work {
        writes.withLock {
            val old = week(start)
            val result = runCatching { engine.applySwap(old, key, recipeId) }.getOrNull()
            if (result == null) show(R.string.error_limits)
            else {
                commit(state.copy(weeks = state.weeks + (start to result)))
                done()
            }
        }
    }

    fun place(start: String, day: Int, meal: String?, recipeId: String, portions: Int, done: () -> Unit) = work {
        writes.withLock {
            val old = week(start)
            val recipe = recipes[recipeId] ?: return@withLock
            val settings = state.settings
            val activeMeals = settings.activeMeals()
            val result = if (meal == null) {
                val extras = old.copy(extras = old.extras + Extra(day, recipeId, portions))
                val total = engine.dayNutrition(extras, day)
                extras.takeIf {
                    engine.filterRecipes().any { it.id == recipeId } &&
                        (settings.fastingWindow.startMinute == null || activeMeals.isNotEmpty()) &&
                        (settings.nutritionGoal == null || total.kcal <= settings.nutritionGoal.kcal + NUTRITION_EPSILON) &&
                        (!settings.lowCarb || settings.nutritionGoal == null || total.carbs <= DAILY_CARB_LIMIT + NUTRITION_EPSILON)
                }
            } else if (meal in activeMeals) {
                val existing = old.slots.firstOrNull { it.day == day && it.mealType == meal }
                val placeholder = Slot(day, meal, "", portions)
                runCatching {
                    engine.applySwap(if (existing != null) old else old.copy(slots = old.slots + placeholder),
                        existing?.key ?: placeholder.key, recipeId)
                }.getOrNull()
            } else null
            if (result == null) show(R.string.error_limits)
            else {
                commit(state.copy(weeks = state.weeks + (start to result)))
                done()
            }
        }
    }

    fun shopping(start: String, change: (ShoppingState) -> ShoppingState) = update {
        it.copy(shopping = it.shopping + (start to change(it.shopping[start] ?: ShoppingState())))
    }

    fun addIngredients(start: String, recipe: Recipe, portions: Double, only: Set<String>? = null) {
        val items = recipe.ingredients.filter { only == null || it.id in only }.mapNotNull { part ->
            ingredients[part.id]?.let {
                ManualItem(id(), it.name.inLanguage("de"),
                    it.toBase(part.qty * portions / recipe.servings, part.unit), it.baseUnit)
            }
        }
        shopping(start) { it.copy(manual = it.manual + items) }
    }

    fun book(bookId: String, recipeId: String) = update { snapshot ->
        val books = snapshot.cookbooks.toMutableList()
        val index = books.indexOfFirst { it.id == bookId }
        if (index >= 0) books[index] = books[index].copy(recipeIds = books[index].recipeIds.toggle(recipeId))
        else if (bookId in setOf("favorites", "saved")) books.add(Cookbook(bookId, "", setOf(recipeId)))
        snapshot.copy(cookbooks = books)
    }

    fun deleteRecipe(recipeId: String, done: () -> Unit) = work {
        writes.withLock {
            val snapshot = state
            val photo = snapshot.recipePhotos[recipeId]
            commit(snapshot.copy(userRecipes = snapshot.userRecipes.filterNot { it.id == recipeId },
                recipePhotos = snapshot.recipePhotos - recipeId,
                recipeFeedback = snapshot.recipeFeedback - recipeId,
                cookbooks = snapshot.cookbooks.map { it.copy(recipeIds = it.recipeIds - recipeId) },
                weeks = snapshot.weeks.mapValues { (_, plan) -> plan.copy(
                    slots = plan.slots.filterNot { it.recipeId == recipeId },
                    extras = plan.extras.filterNot { it.recipeId == recipeId },
                ) }))
            deletePhoto(photo)
            done()
        }
    }

    fun saveRecipe(recipe: Recipe, ingredientsFromEditor: List<Ingredient>, bookId: String?, done: () -> Unit) = work {
        writes.withLock {
            val snapshot = state
            // New ingredients of an imported draft are stored only now, together with the recipe that uses them.
            val newIngredients = ingredientsToSave(recipe, ingredientsFromEditor, draft, ingredients, snapshot.userIngredients)
            val all = ingredients + newIngredients.associateBy { it.id }
            val existing = snapshot.userRecipes.any { it.id == recipe.id }
            if (NoPork.rejects(recipe, all) || newIngredients.any(NoPork::rejects)) {
                show(R.string.error_pork)
                return@withLock
            }
            if (!validRecipe(recipe, all)) {
                show(R.string.error_form)
                return@withLock
            }
            if (!existing && recipe.id in recipes) {
                show(R.string.error_form)
                return@withLock
            }
            val books = if (bookId == null || snapshot.cookbooks.any { it.id == bookId }) snapshot.cookbooks
                else snapshot.cookbooks + Cookbook(bookId, "")
            commit(snapshot.copy(
                userRecipes = snapshot.userRecipes.filterNot { it.id == recipe.id } + recipe,
                userIngredients = snapshot.userIngredients.filterNot { old -> newIngredients.any { it.id == old.id } } + newIngredients,
                cookbooks = books.map { if (it.id == bookId) it.copy(recipeIds = it.recipeIds + recipe.id) else it },
            ))
            if (draft?.recipe?.id == recipe.id) {
                draft = null
                withContext(Dispatchers.IO) { app.deleteFile(DRAFT_FILE) }
            }
            done()
        }
    }

    fun savePhoto(recipeId: String, uri: Uri) = work(R.string.error_photo) {
        val path = withContext(Dispatchers.IO) {
            val directory = File(app.filesDir, "photos").apply { mkdirs() }
            "photos/${id()}.jpg".also { path ->
                File(directory, path.substringAfter('/')).writeBytes(photoJpeg(app, uri))
            }
        }
        writes.withLock {
            val old = state.recipePhotos[recipeId]
            commit(state.copy(recipePhotos = state.recipePhotos + (recipeId to path), aiPhotos = state.aiPhotos - recipeId))
            deletePhoto(old)
        }
    }

    fun saveKey(key: String) = work {
        withContext(Dispatchers.IO) { store.saveGeminiKey(key.trim()) }
        keyStored = key.isNotBlank()
        show(R.string.key_saved)
        fillFoodImages()
    }

    private var imagesRunning = false
    private val imagesTried = mutableSetOf<String>()

    /**
     * With a Gemini key, planned dishes of this and next week that have no photo get one from Gemini, quietly
     * in the background, at most eight per app start. The first failure (no image model, quota) ends the run.
     */
    private fun fillFoodImages() {
        if (imagesRunning || !keyStored) return
        imagesRunning = true
        viewModelScope.launch {
            try {
                val monday = monday()
                val weeks = listOf(monday.toString(), monday.plusWeeks(1).toString())
                val wanted = weeks.flatMap { week(it).slots + week(it).extras.map { e -> Slot(e.day, "extra", e.recipeId, 1) } }
                    .map { it.recipeId }.distinct()
                    .filter { id -> recipes[id]?.image.isNullOrBlank() && id !in imagesTried }
                    .take(8)
                for (id in wanted) {
                    imagesTried += id
                    val recipe = recipes[id] ?: continue
                    val bytes = ai.foodImage(recipe.title.en.ifBlank { recipe.title.de }) ?: break
                    val path = withContext(Dispatchers.IO) {
                        val directory = File(app.filesDir, "photos").apply { mkdirs() }
                        "photos/ai_${id()}.img".also { File(directory, it.substringAfter('/')).writeBytes(bytes) }
                    }
                    writes.withLock {
                        commit(state.copy(recipePhotos = state.recipePhotos + (id to path), aiPhotos = state.aiPhotos + id))
                    }
                }
            } finally {
                imagesRunning = false
            }
        }
    }
    fun testKey() = aiWork {
        if (!ai.hasKey) throw AiException(AiFailure.NO_KEY)
        show(if (ai.testKey()) R.string.key_ok else R.string.key_invalid)
    }

    fun import(text: String, photos: List<Uri>, done: () -> Unit) = aiWork {
        val found = when {
            photos.isNotEmpty() -> ai.importFromPhotos(withContext(Dispatchers.IO) { photos.map { photoJpeg(app, it) } })
            else -> {
                val url = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matchEntire(text.trim())?.value
                if (url != null) ai.importFromLink(url) else ai.importFromText(text.trim())
            }
        }
        openDraft(found, "import", done)
        deleteCameraPhotos(photos)
    }

    fun idea(wish: String, meal: String, done: () -> Unit) = aiWork {
        openDraft(ai.recipeIdea(wish.trim(), meal), "ki", done)
    }

    private suspend fun openDraft(found: ImportDraft, source: String, done: () -> Unit) {
        val proposed = found.copy(recipe = found.recipe.copy(id = id(), source = source))
        withContext(Dispatchers.IO) {
            app.openFileOutput(DRAFT_FILE, 0).bufferedWriter().use { it.write(json.encodeToString(proposed)) }
        }
        draft = proposed
        done()
    }

    fun readDraft(done: (ImportDraft?) -> Unit) {
        viewModelScope.launch {
            val found = draft ?: withContext(Dispatchers.IO) {
                runCatching {
                    val text = app.openFileInput(DRAFT_FILE).bufferedReader().use { it.readText() }
                    // Older drafts held only the recipe.
                    runCatching { json.decodeFromString<ImportDraft>(text) }
                        .getOrElse { ImportDraft(json.decodeFromString<Recipe>(text)) }
                }.getOrNull()
            }
            draft = found
            done(found)
        }
    }

    fun scan(photos: List<Uri>, done: (List<FoundIngredient>) -> Unit) = aiWork {
        val found = ai.scanFridge(withContext(Dispatchers.IO) { photos.map { photoJpeg(app, it) } })
        deleteCameraPhotos(photos)
        done(found)
    }

    /** Removes our own camera shots from the cache once they were used. Gallery photos are never touched. */
    private suspend fun deleteCameraPhotos(photos: List<Uri>) = withContext(Dispatchers.IO) {
        val camera = File(app.cacheDir, "camera").canonicalPath + File.separator
        photos.mapNotNull { it.path?.takeIf { _ -> it.scheme == "file" }?.let(::File) }
            .filter { it.canonicalPath.startsWith(camera) }.forEach { it.delete() }
    }

    private fun aiWork(block: suspend () -> Unit) = work {
        try {
            block()
        } catch (e: AiException) {
            show(when (e.failure) {
                AiFailure.NO_KEY -> R.string.error_no_key
                AiFailure.NETWORK -> R.string.error_network
                AiFailure.QUOTA -> R.string.error_quota
                AiFailure.TIMEOUT -> R.string.error_timeout
                AiFailure.INVALID_RESPONSE -> R.string.error_response
                AiFailure.NOT_A_RECIPE -> R.string.error_recipe
            })
        } catch (_: PhotoReadException) {
            show(R.string.error_photo)
        }
    }

    fun exportBackup(uri: Uri) = work {
        val snapshot = state
        withContext(Dispatchers.IO) { writeBackup(app, uri, snapshot) }
        show(R.string.backup_exported)
    }

    fun importBackup(uri: Uri, done: () -> Unit) = work(R.string.error_backup) {
        writes.withLock {
            var counts = 0 to 0
            val next = withContext(Dispatchers.IO) {
                readBackup(app, uri, catalog, state) { kept, dropped -> counts = kept to dropped }
            }
            commit(next)
            done()
            show(R.string.backup_report, counts.first, counts.second)
        }
    }

    private fun work(error: Int = R.string.error_general, block: suspend () -> Unit) {
        if (busy) {
            show(R.string.working)
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                show(error)
            } finally {
                busy = false
            }
        }
    }
}

private const val DRAFT_FILE = "recipe-draft.json"

/**
 * Own ingredients to store with [recipe]: editor changes to new or stored own ingredients, plus new ingredients
 * of the draft that belongs to this recipe. A draft ingredient never overwrites a known ingredient.
 */
internal fun ingredientsToSave(
    recipe: Recipe,
    fromEditor: List<Ingredient>,
    draft: ImportDraft?,
    known: Map<String, Ingredient>,
    stored: List<Ingredient>,
): List<Ingredient> {
    val used = recipe.ingredients.mapTo(hashSetOf()) { it.id }
    val draftCopies = draft?.takeIf { it.recipe.id == recipe.id }?.ingredients.orEmpty()
    val edited = fromEditor.filter { new ->
        new !in draftCopies.filter { it.id in known } && (new.id !in known || stored.any { it.id == new.id && it != new })
    }
    val drafted = draftCopies.filter { it.id !in known }
    return (edited + drafted).filter { it.id in used }.distinctBy { it.id }
}

internal fun validRecipe(recipe: Recipe, ingredients: Map<String, Ingredient>): Boolean =
    recipe.id.isNotBlank() && recipe.servings in 1..100 && recipe.prepMin in 0..1440 && recipe.cookMin in 0..1440 &&
        recipe.title.values().any { it.isNotBlank() } && recipe.mealTypes.isNotEmpty() &&
        recipe.mealTypes.all { it in mealLabels } && recipe.ingredients.isNotEmpty() &&
        recipe.ingredients.all { it.id in ingredients && it.qty.isFinite() && it.qty > 0 && it.unit in unitLabels } &&
        with(recipe.nutrition) { listOf(kcal, protein, carbs, fat).all { it.isFinite() && it >= 0 } }

/** The [days] (0 = Monday of [start]) that are not over on [today]: a running week plans from today on. */
internal fun daysFromToday(start: LocalDate, today: LocalDate, days: Set<Int>): Set<Int> {
    val first = java.time.temporal.ChronoUnit.DAYS.between(start, today)
    return days.filterTo(linkedSetOf()) { it >= first }
}

/** The week's budget for the days from [today] on: budget × remaining days / 7. */
internal fun budgetFromToday(budgetCents: Int, start: LocalDate, today: LocalDate): Int {
    val remaining = (7 - java.time.temporal.ChronoUnit.DAYS.between(start, today)).coerceIn(0, 7)
    return (budgetCents.toLong() * remaining / 7).toInt()
}

/** The share of the budget only when no earlier day stays planned; kept earlier days count against the full week. */
internal fun weekBudget(kept: WeekPlan, full: Int, share: Int): Int =
    if (kept.slots.isEmpty() && kept.extras.isEmpty()) share else full

internal fun withoutDays(plan: WeekPlan, replacing: Set<Int>): WeekPlan {
    val groups = plan.slots.groupBy { it.leftoverOf ?: it.key }
    val slots = groups.values.flatMap { group ->
        val kept = group.filterNot { it.day in replacing }.sortedBy { it.day }
        val root = group.firstOrNull { it.leftoverOf == null } ?: return@flatMap emptyList()
        val newRoot = kept.firstOrNull() ?: return@flatMap emptyList()
        kept.map { slot ->
            if (slot == newRoot) slot.copy(
                servings = (root.servings.toDouble() / group.size * kept.size).roundToInt().coerceAtLeast(1),
                leftoverOf = null, cooked = root.cooked || slot.cooked,
            ) else slot.copy(leftoverOf = newRoot.key)
        }
    }
    return plan.copy(slots = slots, extras = plan.extras.filterNot { it.day in replacing })
}

/**
 * New slots for places that are still free. Planned meals stay untouched. A leftover is only added
 * together with the dish it comes from, so no meal-prep chain points at a meal that was kept instead.
 */
internal fun gapsOnly(old: WeekPlan, draft: List<Slot>): List<Slot> {
    val taken = old.slots.map { it.key }.toSet()
    val free = draft.filter { it.key !in taken }
    val roots = free.filter { it.leftoverOf == null }.map { it.key }.toSet()
    return free.filter { it.leftoverOf == null || it.leftoverOf in roots }
}
