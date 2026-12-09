package de.mo.moeat.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ScanScreen(
    vm: AppViewModel, start: String, back: () -> Unit, openRecipe: (String) -> Unit,
    place: (String) -> Unit, openProfile: () -> Unit,
) {
    val language = LocalLanguage.current
    var photos by rememberPhotos()
    var camera by rememberSaveable { mutableStateOf(false) }
    var scanned by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(setOf<String>()) }
    var unknown by rememberSaveable { mutableStateOf(listOf<String>()) }
    if (camera) {
        CameraCapture(photos.size, 4, { photos = (photos + it).take(4) }, { camera = false })
        return
    }
    val engine = vm.engine
    val groups by produceState<Map<PantryGroup, List<PantryMatch>>?>(null, engine, selected, scanned) {
        value = null
        if (scanned) value = withContext(Dispatchers.Default) { engine.recipesMatchingPantry(selected) }
    }
    Page {
        Title(stringResource(R.string.scan_ingredients), back)
        if (!scanned) {
            if (!vm.keyStored) KeyHint(R.string.key_hint_ai, openProfile)
            Note(stringResource(R.string.scan_hint))
            PhotoPicker(photos, 4, { photos = it }) { camera = true }
            if (vm.busy) Status(R.string.scanning)
            Button({
                vm.scan(photos) { found ->
                    selected = found.mapNotNull { it.ingredientId }.filter { it in vm.ingredients }.toSet()
                    unknown = found.filter { it.ingredientId == null || it.ingredientId !in vm.ingredients }.map { it.name }.distinct()
                    scanned = true
                }
            }, Modifier.fillMaxWidth(), enabled = !vm.busy && photos.isNotEmpty()) { Text(stringResource(R.string.recognize)) }
            TextButton({ scanned = true }, enabled = !vm.busy) { Text(stringResource(R.string.pick_manually)) }
            return@Page
        }
        Section(R.string.found_ingredients)
        if (unknown.isNotEmpty()) Note(stringResource(R.string.unmatched, unknown.joinToString(", ")))
        IngredientsFields(vm.ingredients.values, selected, photos = true) { selected = selected.toggle(it) }
        Flow {
            OutlinedButton({
                vm.update { state -> selected.filter { it !in state.stockIds }.fold(state) { s, id -> s.toggleStock(vm.ingredients[id], id) } }
                vm.show(R.string.added_pantry)
            }, enabled = selected.isNotEmpty()) { Text(stringResource(R.string.to_pantry)) }
            TextButton({
                scanned = false
                photos = emptyList()
                selected = emptySet()
                unknown = emptyList()
            }) { Text(stringResource(R.string.rescan)) }
        }
        val result = groups
        if (result == null) Status(R.string.loading_recipes)
        else if (result.values.all { it.isEmpty() }) Note(stringResource(R.string.empty_matches))
        else listOf(PantryGroup.READY to R.string.ready, PantryGroup.ONE_OR_TWO_MISSING to R.string.one_two_missing,
            PantryGroup.MORE_MISSING to R.string.small_shop).forEach { (group, label) ->
            val matches = result[group].orEmpty().take(if (group == PantryGroup.MORE_MISSING) 8 else 12)
            if (matches.isEmpty()) return@forEach
            Section(label)
            matches.forEach { match ->
                val recipe = vm.recipes[match.recipe.id] ?: match.recipe
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val missing = match.missingIngredientIds.mapNotNull { vm.ingredients[it]?.name?.inLanguage(language) }
                    RecipeRow(recipe, { openRecipe(recipe.id) },
                        if (missing.isEmpty()) null else stringResource(R.string.missing, missing.joinToString(", ")))
                    Flow {
                        TextButton({ place(recipe.id) }) { Text(stringResource(R.string.add_to_week)) }
                        if (match.missingIngredientIds.isNotEmpty()) TextButton({
                            vm.addIngredients(start, recipe, vm.state.settings.servings.toDouble(), match.missingIngredientIds)
                            vm.show(R.string.added_to_list)
                        }) { Text(stringResource(R.string.missing_to_list)) }
                    }
                }
            }
        }
    }
}

