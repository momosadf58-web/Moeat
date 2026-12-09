package de.mo.moeat.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import de.mo.moeat.R
import de.mo.moeat.core.SwapCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SwapSheet(vm: AppViewModel, start: String, key: String, close: () -> Unit) {
    val plan = vm.week(start)
    val engine = vm.engine
    val language = LocalLanguage.current
    var query by rememberSaveable { mutableStateOf("") }
    var own by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    val ids = remember(vm.state.cookbooks, vm.state.userRecipes) {
        vm.state.cookbooks.flatMap { it.recipeIds }.toSet() + vm.state.userRecipes.map { it.id }
    }
    val search = debounced(query)
    val result by produceState<Result<List<SwapCandidate>>?>(null, engine, plan, key, search, own, language) {
        value = null
        value = withContext(Dispatchers.Default) {
            runCatching {
                engine.swapCandidates(plan, key, if (search.isBlank() && !own) 10 else 50) {
                    (!own || it.id in ids) && it.title.inLanguage(language).contains(search.trim(), true)
                }
            }
        }
    }
    Sheet(R.string.swap, { if (!vm.busy) close() }) {
        Field(query, { query = it }, R.string.search)
        Chip(stringResource(R.string.from_my_recipes), own) { own = !own }
        if (vm.busy || result == null) Status(R.string.working)
        if (result?.isFailure == true) Note(stringResource(R.string.error_general), error = true)
        val candidates = result?.getOrNull()
        if (candidates?.isEmpty() == true) Note(stringResource(R.string.empty_swap))
        candidates.orEmpty().forEach { choice ->
            val recipe = vm.recipes[choice.recipe.id] ?: choice.recipe
            val sign = if (choice.differenceCents > 0) "+" else ""
            RecipeRow(recipe, { if (!vm.busy) confirm = recipe.id }, meta = facts(
                stringResource(R.string.w_minutes, number(recipe.prepMin + recipe.cookMin)),
                stringResource(R.string.w_kcal, number(choice.kcal)),
                stringResource(R.string.w_per_week, sign + euros(choice.differenceCents))))
        }
    }
    if (confirm != null) Confirm(R.string.swap, { confirm = null }) {
        confirm?.let { vm.swap(start, key, it, close) }
        confirm = null
    }
}
