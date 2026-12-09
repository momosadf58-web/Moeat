package de.mo.moeat.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*

private val eatingChoices = listOf(FastingPreset.OFF to R.string.s_eat_normal,
    FastingPreset.FAST_16_8 to R.string.s_eat_16_8, FastingPreset.FAST_18_6 to R.string.s_eat_18_6)

/** Favourite cuisines; the planner gives points to recipes whose cuisine or diet tags match. */
private val cuisineChoices = listOf(
    R.string.c_orient to setOf("Middle Eastern", "middle_eastern"), R.string.c_turkish to setOf("Turkish"),
    R.string.c_indian to setOf("Indian"), R.string.c_asian to setOf("Asian", "asian", "Japanese", "Thai", "Chinese"),
    R.string.c_mediterranean to setOf("Mediterranean", "mediterranean", "Greek", "Italian"),
    R.string.c_mexican to setOf("Mexican", "mexican"), R.string.c_german to setOf("German"),
)

/** Welcome → ten short steps, one question each → result. Everything stays editable in the profile. */
@Composable
internal fun SetupScreen(vm: AppViewModel, start: String, finish: () -> Unit, cancel: (() -> Unit)? = null) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var settings by rememberSaveable(stateSaver = SettingsSaver) {
        mutableStateOf(vm.state.settings.let { saved ->
            // The setup enables "Eiweißreich" by default and offers a switch to turn it off.
            (if (saved.onboardingDone) saved else saved.copy(
                appliances = if (saved.appliances == setOf("stove")) setOf("stove", "oven", "microwave") else saved.appliances,
            )).copy(highProtein = true)
        })
    }
    var kept by rememberSaveable { mutableStateOf(false) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val back: (() -> Unit)? = when {
        vm.busy -> null
        page == 1 && step > 0 -> {{ step-- }}
        page == 1 -> {{ page = 0 }}
        page == 2 -> finish
        else -> cancel
    }
    BackHandler(enabled = back != null || vm.busy) { back?.invoke() }
    when (page) {
        0 -> Welcome(vm.recipes.values.firstOrNull { it.image.orEmpty().startsWith("meals/") }?.image, cancel) { page = 1 }
        1 -> {
            val steps = setupSteps(vm, settings) { settings = it }
            val last = step >= steps.lastIndex
            // Show how many dishes match the current choices.
            val fitting = remember(settings, vm.catalog) {
                Moeat(vm.catalog, vm.state.copy(settings = settings)).let { engine ->
                    engine.filterRecipes().count { !settings.highProtein || engine.meetsProteinRule(it) }
                }
            }
            Fixed(button = {
                if (vm.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), gapSize = 0.dp)
                    Note(planningText(settings))
                }
                Note(stringResource(R.string.s_fitting, number(fitting)), error = fitting < 40)
                Button({
                    if (!last) step++ else {
                        val before = vm.planGeneration
                        vm.plan(start, settings, false, setup = true) {
                            kept = vm.planGeneration == before
                            page = 2
                        }
                    }
                }, Modifier.fillMaxWidth(), enabled = !vm.busy) {
                    Text(stringResource(if (last) R.string.plan_week else R.string.s_next))
                }
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ back?.invoke() }, Modifier.offset(x = (-12).dp), enabled = !vm.busy) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                    LinearProgressIndicator({ (step + 1f) / steps.size }, Modifier.weight(1f), gapSize = 0.dp)
                    Text("  ${step + 1}/${steps.size}", style = MaterialTheme.typography.labelLarge)
                }
                val (title, content) = steps[step.coerceIn(0, steps.lastIndex)]
                Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
                content()
            }
        }
        else -> Result(vm, start, settings, kept, finish)
    }
}

/** The setup steps: one question each, built from the same fields as the profile. */
@Composable
private fun setupSteps(vm: AppViewModel, settings: Settings, change: (Settings) -> Unit): List<Pair<Int, @Composable () -> Unit>> {
    val update: ((Settings) -> Settings) -> Unit = { change(it(settings)) }
    return listOf(
        R.string.st_body to { BodyFields(settings.body) { change(settings.copy(body = it)) } },
        R.string.st_goal to {
            Toggle(R.string.st_high_protein, settings.highProtein) { change(settings.copy(highProtein = it)) }
            Note(stringResource(R.string.st_high_protein_hint))
            NutritionFields(settings, change)
        },
        R.string.st_people to {
            Household(settings, change)
            Section(R.string.s_when)
            Flow {
                eatingChoices.forEach { (preset, label) ->
                    Chip(stringResource(label), settings.fastingWindow.preset == preset) {
                        change(settings.copy(fastingWindow = FastingWindow(preset)))
                    }
                }
            }
            MealFields(settings.mealTypes) { change(settings.copy(mealTypes = it)) }
        },
        R.string.st_days to { DayFields(settings, change) },
        R.string.st_diet to {
            DietChips(settings, change, keto = false)
            Toggle(R.string.sugar_free, settings.sugarFree) { change(settings.copy(sugarFree = it)) }
            Toggle(R.string.s_strict_low_carb, settings.lowCarb) { change(settings.copy(lowCarb = it)) }
        },
        R.string.st_cuisines to {
            Note(stringResource(R.string.st_cuisines_hint))
            Flow {
                cuisineChoices.forEach { (label, keys) ->
                    val on = keys.any { it in settings.styles }
                    Chip(stringResource(label), on) { change(settings.copy(styles = if (on) settings.styles - keys else settings.styles + keys)) }
                }
            }
        },
        R.string.st_never to { AvoidFields(settings, vm.ingredients, vm.state.avoided, vm::dislike, update) },
        R.string.st_appliances to { ApplianceFields(settings.appliances) { change(settings.copy(appliances = it)) } },
        R.string.st_pantry to { QuickPick(vm) },
        R.string.st_budget to { BudgetField(settings.budgetCents) { change(settings.copy(budgetCents = it)) } },
    )
}

@Composable
private fun Result(vm: AppViewModel, start: String, settings: Settings, kept: Boolean, finish: () -> Unit) {
    val result = vm.week(start)
    Fixed(button = { Button(finish, Modifier.fillMaxWidth()) { Text(stringResource(R.string.s_see_week)) } }) {
        Spacer(Modifier.height(32.dp))
        Text(stringResource(R.string.setup_result), style = MaterialTheme.typography.headlineMedium)
        if (kept || result.slots.isEmpty()) {
            Note(stringResource(if (vm.seedMissing) R.string.error_seed else R.string.error_plan), error = true)
        }
        if (kept && result.slots.isNotEmpty()) Note(stringResource(R.string.plan_kept))
        if (result.slots.isNotEmpty()) {
            val count = result.slots.size
            Text(pluralStringResource(R.plurals.s_result_line, count, number(count),
                euros(vm.engine.shoppingList(result).totalCents), euros(settings.budgetCents)), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                result.slots.map { it.recipeId }.distinct().mapNotNull { vm.recipes[it] }.take(4).forEach { recipe ->
                    FoodPhoto(recipe.image, Modifier.size(64.dp).clip(CircleShape))
                }
            }
        }
    }
}

/** Scrolling content with the main button fixed in the thumb zone. */
@Composable
private fun Fixed(button: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).clipToBounds().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        // The button area takes every touch itself, so a tap never falls through to a row scrolled underneath.
        Column(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures {} }.navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = button)
    }
}

/** Welcome: large wordmark, a big round plate, text and button low in the thumb zone. */
@Composable
private fun Welcome(photo: String?, back: (() -> Unit)?, next: () -> Unit) {
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (back != null) IconButton(back, Modifier.offset(x = (-12).dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
            }
            Spacer(Modifier.weight(1f))
        }
        Brand(large = true)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            FoodPhoto(photo, Modifier.fillMaxWidth(0.8f).aspectRatio(1f, matchHeightConstraintsFirst = true)
                .clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.surfaceVariant, CircleShape))
        }
        Text(stringResource(R.string.welcome))
        Button(next, Modifier.fillMaxWidth()) { Text(stringResource(R.string.get_started)) }
    }
}
