package de.mo.moeat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import de.mo.moeat.R
import de.mo.moeat.core.Settings
import de.mo.moeat.core.avoided
import java.time.LocalDate

/** One profile line; its content opens in a sheet. */
private class Entry(
    val key: String, val icon: ImageVector, @StringRes val label: Int, val value: String? = null,
    val content: @Composable ColumnScope.() -> Unit,
)

@Composable
internal fun ProfileScreen(vm: AppViewModel, restartSetup: () -> Unit) {
    val context = LocalContext.current
    val state = vm.state
    val settings = state.settings
    val change: (Settings) -> Unit = { next -> vm.settings { next } }
    var open by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") } // never in the saved-state bundle
    var restore by remember { mutableStateOf<Uri?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.show(R.string.notifications_denied)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(vm::exportBackup)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restore = uri }
    val entries = listOf(
        Entry("budget", Icons.Outlined.Euro, R.string.week_budget, stringResource(R.string.s_budget_value, euros(settings.budgetCents))) {
            BudgetField(settings.budgetCents) { cents -> vm.settings { it.copy(budgetCents = cents) } }
        },
        Entry("body", Icons.Outlined.MonitorWeight, R.string.n_body, bodyText(settings.body)) {
            BodyFields(settings.body) { body -> vm.settings { it.copy(body = body) } }
        },
        Entry("goal", Icons.Outlined.LocalFireDepartment, R.string.nutrition_goals, goalText(settings.nutritionGoal)) {
            NutritionFields(settings, change)
            LimitFields(settings, change)
            MealSplitFields(settings, change)
        },
        Entry("household", Icons.Outlined.Group, R.string.household, portions(settings)) { Household(settings, change) },
        Entry("meals", Icons.Outlined.CalendarMonth, R.string.meals_days) {
            MealFields(settings.mealTypes) { meals -> vm.settings { it.copy(mealTypes = meals) } }
            DayFields(settings, change)
        },
        Entry("diet", Icons.Outlined.Eco, R.string.diet_section, stringResource(dietLabels.getValue(settings.diet))) {
            DietFields(settings, change)
            Section(R.string.which_vibes)
            VibeFields(settings.vibes) { vibes -> vm.settings { it.copy(vibes = vibes) } }
        },
        Entry("never", Icons.Outlined.Block, R.string.s_never) { AvoidFields(settings, vm.ingredients, state.avoided, vm::dislike, vm::settings) },
        Entry("markets", Icons.Outlined.Storefront, R.string.markets) {
            MarketFields(vm.catalog.stores, settings.stores) { stores -> vm.settings { it.copy(stores = stores) } }
        },
        Entry("appliances", Icons.Outlined.Kitchen, R.string.appliances) {
            ApplianceFields(settings.appliances) { appliances -> vm.settings { it.copy(appliances = appliances) } }
        },
        // The pantry lives in the Zuhause tab; a second entry here was a duplicate (Gemini review, 29.11.2026).
        Entry("theme", Icons.Outlined.DarkMode, R.string.theme_section, stringResource(themeLabel(settings.theme))) {
            Flow {
                listOf("system", "light", "dark").forEach { option ->
                    Chip(stringResource(themeLabel(option)), settings.theme == option) { vm.settings { it.copy(theme = option) } }
                }
            }
        },
        Entry("key", Icons.Outlined.Key, R.string.gemini_key) {
            Note(stringResource(if (vm.keyStored) R.string.key_stored_note else R.string.key_missing_note))
            OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.new_key)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
            Flow {
                Button({ vm.saveKey(key); key = "" }, enabled = key.isNotBlank() && !vm.busy) { Text(stringResource(R.string.save)) }
                OutlinedButton(vm::testKey, enabled = vm.keyStored && !vm.busy) { Text(stringResource(R.string.test_key)) }
                if (vm.keyStored) TextButton({ vm.saveKey("") }, enabled = !vm.busy) { Text(stringResource(R.string.remove_key)) }
            }
            if (vm.busy) Status(R.string.working)
        },
        Entry("reminders", Icons.Outlined.Notifications, R.string.reminders) {
            listOf(Reminders.MORNING to R.string.reminder_morning_label, Reminders.SHOPPING to R.string.reminder_shopping_label,
                Reminders.PLAN to R.string.reminder_plan_label).forEach { (reminder, label) ->
                Toggle(label, reminder in state.reminders) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                            Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    vm.update { it.copy(reminders = if (on) it.reminders + reminder else it.reminders - reminder) }
                }
            }
        },
        Entry("backup", Icons.Outlined.Backup, R.string.backup) {
            Note(stringResource(R.string.backup_note))
            Flow {
                OutlinedButton({ export.launch("moeat-${LocalDate.now()}.json") }, enabled = !vm.busy) {
                    Text(stringResource(R.string.export_backup))
                }
                OutlinedButton({ import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, enabled = !vm.busy) {
                    Text(stringResource(R.string.import_backup))
                }
            }
        },
        Entry("sources", Icons.Outlined.Info, R.string.sources) {
            Note(stringResource(R.string.source_note))
            Note(stringResource(R.string.license_note))
            Note(stringResource(R.string.directory_source))
        },
    )
    Page {
        Title(stringResource(R.string.profile))
        Column {
            entries.forEach { entry -> SettingRow(entry.icon, stringResource(entry.label), entry.value, onClick = { open = entry.key }) }
            SettingRow(Icons.Outlined.RestartAlt, stringResource(R.string.restart_setup), onClick = restartSetup)
        }
    }
    entries.firstOrNull { it.key == open }?.let { entry -> Sheet(entry.label, { open = "" }, entry.content) }
    restore?.let { uri ->
        Confirm(R.string.import_backup_confirm, { restore = null }) {
            restore = null
            vm.importBackup(uri) {}
        }
    }
}

private fun themeLabel(theme: String): Int = when (theme) {
    "light" -> R.string.theme_light
    "dark" -> R.string.theme_dark
    else -> R.string.theme_system
}

