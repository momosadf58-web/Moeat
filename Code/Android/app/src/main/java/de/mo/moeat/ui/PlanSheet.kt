package de.mo.moeat.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import de.mo.moeat.R
import de.mo.moeat.core.*

@Composable
internal fun PlanSheet(vm: AppViewModel, start: String, close: () -> Unit, done: () -> Unit) {
    val plan = vm.week(start)
    var settings by rememberSaveable(stateSaver = SettingsSaver) {
        mutableStateOf(vm.state.settings.copy(budgetCents = plan.budgetCents ?: vm.state.settings.budgetCents))
    }
    var own by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val change: (Settings) -> Unit = { settings = it }
    // In the running week only today and the days after it are planned; past days stay as they are.
    val firstDay = if (start == monday().toString()) java.time.LocalDate.now().dayOfWeek.value - 1 else 0
    val choices = settings.copy(cookDays = settings.cookDays.filter { it >= firstDay }.toSet())
    fun planNow(onlyGaps: Boolean = false) = vm.plan(start, choices, own, onlyGaps = onlyGaps, done = done)
    Sheet(R.string.plan_week, { if (!vm.busy) close() }) {
        Section(R.string.which_days)
        DayFields(settings, change)
        Section(R.string.which_meals)
        MealFields(settings.mealTypes) { settings = settings.copy(mealTypes = it) }
        LimitFields(settings, change)
        Section(R.string.who_eats)
        Household(settings, change)
        Section(R.string.week_budget)
        BudgetField(settings.budgetCents) { settings = settings.copy(budgetCents = it) }
        Section(R.string.recipe_source)
        Flow {
            Chip(stringResource(R.string.all_recipes), !own) { own = false }
            Chip(stringResource(R.string.only_books), own) { own = true }
        }
        if (vm.seedMissing && vm.recipes.isEmpty()) Note(stringResource(R.string.error_seed))
        if (vm.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Note(planningText(settings)) }
        Button(onClick = {
            if (plan.slots.any { it.day in choices.cookDays } || plan.extras.any { it.day in choices.cookDays }) confirm = true
            else planNow()
        }, enabled = !vm.busy && choices.cookDays.isNotEmpty() && settings.activeMeals().isNotEmpty()) {
            Text(stringResource(R.string.plan))
        }
    }
    // Some chosen days are planned already: filling the free places is the gentle default, replacing is the explicit choice.
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, text = { Text(stringResource(R.string.replace_days)) },
        confirmButton = { TextButton({ confirm = false; planNow(onlyGaps = true) }) { Text(stringResource(R.string.plan_fill_gaps)) } },
        dismissButton = { TextButton({ confirm = false; planNow() }) { Text(stringResource(R.string.plan_replace)) } })
}
