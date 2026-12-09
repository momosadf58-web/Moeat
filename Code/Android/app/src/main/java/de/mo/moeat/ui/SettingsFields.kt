package de.mo.moeat.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

internal val SettingsSaver = Saver<Settings, String>(
    save = { Json.encodeToString(it) }, restore = { Json.decodeFromString(it) },
)
internal val defaultMarkets = listOf(Market("aldi_sued", "Aldi Süd", 1.0), Market("lidl", "Lidl", 1.0), Market("kaufland", "Kaufland", 1.0))
internal val cuisineLabels = mapOf(
    "mediterranean" to R.string.mediterranean, "middle_eastern" to R.string.middle_eastern,
    "asian" to R.string.asian, "italian" to R.string.italian, "mexican" to R.string.mexican,
)
internal val dietLabels = mapOf(
    Diet.ALL to R.string.diet_all, Diet.VEGETARIAN to R.string.vegetarian,
    Diet.VEGAN to R.string.vegan, Diet.PESCETARIAN to R.string.pescetarian, Diet.KETO to R.string.keto,
)
private val applianceLabels = mapOf(
    "stove" to R.string.stove, "oven" to R.string.oven, "microwave" to R.string.microwave,
    "air_fryer" to R.string.air_fryer, "blender" to R.string.blender, "grill" to R.string.grill,
    "slow_cooker" to R.string.slow_cooker, "rice_cooker" to R.string.rice_cooker,
)
private val vibeLabels = mapOf(
    "quick" to R.string.quick, "one_pan" to R.string.one_pan, "meal_prep" to R.string.meal_prep,
    "family" to R.string.family, "comfort" to R.string.comfort, "light" to R.string.light_meals,
    "high_fiber" to R.string.high_fiber, "takeout" to R.string.takeout,
)
internal val allergyLabels = mapOf(
    "gluten" to R.string.gluten, "crustaceans" to R.string.crustaceans, "eggs" to R.string.eggs,
    "fish" to R.string.fish, "peanuts" to R.string.peanuts, "soy" to R.string.soy, "milk" to R.string.milk,
    "nuts" to R.string.nuts, "celery" to R.string.celery, "mustard" to R.string.mustard,
    "sesame" to R.string.sesame, "sulphites" to R.string.sulphites, "lupin" to R.string.lupin,
    "molluscs" to R.string.molluscs,
)
/** Frequent dislikes offered before any search; ids missing from the data are skipped. */
private val commonDislikes = listOf("coriander", "mushroom", "black_olives", "aubergine", "fennel", "dill",
    "beetroot", "tofu", "lamb", "shrimp", "avocado", "goat_cheese")

/** A tappable settings line with an icon, label and optional value. */
@Composable
internal fun SettingRow(icon: ImageVector, label: String, value: String? = null, onClick: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

@Composable
internal fun MarketFields(markets: List<Market>, selected: List<String>, change: (List<String>) -> Unit) {
    Note(stringResource(R.string.max_markets))
    Flow {
        markets.ifEmpty { defaultMarkets }.forEach { market ->
            Chip(market.name, market.id in selected) {
                if (market.id in selected) change(selected - market.id)
                else if (selected.size < 3) change(selected + market.id)
            }
        }
    }
}

@Composable
internal fun portions(settings: Settings) =
    pluralStringResource(R.plurals.s_portions_per_meal, settings.servings, number(settings.servings))

@Composable
internal fun Household(settings: Settings, change: (Settings) -> Unit) {
    Stepper(stringResource(R.string.adults), number(settings.adults),
        { change(settings.copy(adults = (settings.adults - 1).coerceAtLeast(1))) },
        { change(settings.copy(adults = (settings.adults + 1).coerceAtMost(24))) })
    Stepper(stringResource(R.string.children), number(settings.kids),
        { change(settings.copy(kids = (settings.kids - 1).coerceAtLeast(0))) },
        { change(settings.copy(kids = (settings.kids + 1).coerceAtMost(24))) })
    Note(portions(settings))
}

@Composable
internal fun MealFields(selected: Set<String>, change: (Set<String>) -> Unit) {
    Options(mealLabels + courseLabels.filterKeys { it in selected }, selected, change)
}

@Composable
internal fun DayFields(settings: Settings, change: (Settings) -> Unit) {
    val days = settings.cookDays
    val joins = settings.prepJoins
    fun select(next: Set<Int>) {
        change(settings.copy(cookDays = next, prepJoins = joins.filterTo(mutableSetOf()) { it in next && it + 1 in next }))
    }
    Flow {
        for ((label, choice) in listOf(R.string.all to (0..6).toSet(), R.string.workdays to (0..4).toSet(),
            R.string.weekend to setOf(5, 6))) Chip(stringResource(label), days == choice) { select(choice) }
    }
    // Two rows so seven 40 dp days fit 288 dp (profile panel on a 360 dp phone): days on top,
    // the link buttons below, each centred between its two days. Row mirrors itself in RTL.
    val arabic = LocalLanguage.current == "ar"
    Row(Modifier.fillMaxWidth()) {
        (0..6).forEach { day ->
            val on = day in days
            val full = stringResource(weekdayLabels[day])
            // The whole cell (48 dp high) takes the tap; the visible circle stays 40 dp so seven fit.
            Box(Modifier.weight(1f).height(48.dp).toggleable(on, role = Role.Checkbox) { select(days.toggle(day)) }
                .semantics { contentDescription = full }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) Sage else Color.Transparent)
                    .border(1.dp, if (on) Sage else MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(if (arabic) DayOfWeek.of(day + 1).getDisplayName(TextStyle.NARROW, Locale.forLanguageTag("ar")) else full,
                        color = if (on) OnSage else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Spacer(Modifier.weight(0.5f))
        (0..5).forEach { day ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (day in days && day + 1 in days) {
                    val joined = day in joins
                    IconButton(onClick = {
                        val next = joins.toggle(day)
                        if ((0..5).none { start -> (start..start + 4).all { it in next } }) {
                            change(settings.copy(prepJoins = next))
                        }
                    }, modifier = Modifier.size(32.dp)) {
                        Icon(if (joined) Icons.Outlined.Link else Icons.Outlined.Add,
                            stringResource(if (joined) R.string.unlink_days else R.string.link_days), Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.weight(0.5f))
    }
    Note(stringResource(R.string.prep_explanation))
}

@Composable
internal fun DietChips(settings: Settings, change: (Settings) -> Unit, keto: Boolean = true) {
    Flow {
        dietLabels.filterKeys { keto || it != Diet.KETO }.forEach { (diet, label) ->
            Chip(stringResource(label), settings.diet == diet) { change(settings.copy(diet = diet)) }
        }
    }
}

@Composable
internal fun DietFields(settings: Settings, change: (Settings) -> Unit) {
    DietChips(settings, change)
    // Drops the old "high_protein" style: protein now comes from the calorie goal.
    Options(cuisineLabels, settings.styles, { change(settings.copy(styles = it.intersect(cuisineLabels.keys))) })
}

@Composable
internal fun VibeFields(vibes: Set<String>, change: (Set<String>) -> Unit) = Options(vibeLabels, vibes, change)

@Composable
internal fun AllergyFields(allergies: Set<String>, change: (Set<String>) -> Unit) =
    Options(Allergens.all.associateWith { allergyLabels.getValue(it) }, allergies, change)

/** Allergies plus disliked ingredients: everything that must never reach the plan. [update] maps the latest settings. */
@Composable
internal fun AvoidFields(
    settings: Settings, ingredients: Map<String, Ingredient>, avoided: Set<String>,
    toggleAvoid: (String) -> Unit, update: ((Settings) -> Settings) -> Unit,
) {
    Section(R.string.which_allergies)
    AllergyFields(settings.allergies) { allergies -> update { it.copy(allergies = allergies) } }
    Section(R.string.s_dislikes)
    IngredientsFields(ingredients.values, avoided, photos = false, featured = commonDislikes, change = toggleAvoid)
}

@Composable
internal fun ApplianceFields(selected: Set<String>, change: (Set<String>) -> Unit) {
    Flow {
        applianceLabels.forEach { (appliance, label) ->
            val icon = when (appliance) {
                "stove" -> Icons.Outlined.SoupKitchen
                "oven", "microwave", "air_fryer" -> Icons.Outlined.Microwave
                "blender" -> Icons.Outlined.Blender
                "grill" -> Icons.Outlined.OutdoorGrill
                else -> Icons.Outlined.Kitchen
            }
            Chip(stringResource(label), appliance in selected, leading = { Icon(icon, null) }) { change(selected.toggle(appliance)) }
        }
    }
}

internal fun displayTag(value: String) = value.replace('_', ' ').replaceFirstChar { it.titlecase() }

/** Only keys with a translation are shown; unknown selected keys stay saved but hidden. */
@Composable
private fun Options(labels: Map<String, Int>, selected: Set<String>, change: (Set<String>) -> Unit) {
    Flow { labels.forEach { (key, label) -> Chip(stringResource(label), key in selected) { change(selected.toggle(key)) } } }
}

/**
 * Searchable ingredient chips. Ingredients sharing a displayed name form one chip that switches all of them.
 * With [featured], an empty search shows only those plus the selected ones.
 */
@Composable
internal fun IngredientsFields(
    ingredients: Collection<Ingredient>, selected: Set<String>, photos: Boolean,
    featured: List<String>? = null, change: (String) -> Unit,
) {
    val lang = LocalLanguage.current
    var query by rememberSaveable { mutableStateOf("") }
    var aisle by rememberSaveable { mutableStateOf("") }
    var ownedOnly by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable(query, aisle, ownedOnly) { mutableIntStateOf(24) }
    val shortList = featured != null && query.isBlank()
    Field(query, { query = it }, R.string.search_ingredients)
    if (featured == null) Flow {
        Chip(stringResource(R.string.selected_only), ownedOnly) { ownedOnly = !ownedOnly }
        if (photos) ingredients.map { it.aisle }.distinct().forEach { key ->
            Chip(aisleName(key), aisle == key) { aisle = if (aisle == key) "" else key }
        }
    }
    val texts = remember(ingredients) { ingredients.associate { it.id to it.searchText() } }
    val words = remember(query) { searchTerms(query) }
    val groups = ingredients.filter {
        if (shortList) it.id in selected || it.id in featured.orEmpty()
        else (!ownedOnly || it.id in selected) && (aisle.isEmpty() || it.aisle == aisle) &&
            texts[it.id].orEmpty().let { text -> words.all { word -> word in text } }
    }.sortedWith(compareBy<Ingredient> { it.id !in selected }.thenBy { it.name.inLanguage(lang) })
        .groupBy { it.name.inLanguage(lang).trim().lowercase() }.values.toList()
    if (groups.isEmpty()) Note(stringResource(R.string.empty_ingredients))
    Flow {
        groups.take(limit).forEach { group ->
            val item = group.first()
            val name = item.name.inLanguage(lang)
            val on = group.any { it.id in selected }
            val click = { group.filter { (it.id in selected) == on }.forEach { change(it.id) } }
            if (photos) Chip(name, on, leading = { IngredientPhoto(item, Modifier.size(28.dp).clip(CircleShape)) }, onClick = click)
            else Chip(name, on, onClick = click)
        }
    }
    if (limit < groups.size) TextButton({ limit += 24 }) { Text(stringResource(R.string.more)) }
}


/** A large amount (tap it to type) above a slider in 5 € steps. */
@Composable
internal fun BudgetField(cents: Int, change: (Int) -> Unit) {
    var sliding by remember { mutableStateOf<Float?>(null) }
    var typing by rememberSaveable { mutableStateOf(false) }
    if (typing) {
        var text by rememberSaveable { mutableStateOf((cents / 100.0).let { if (cents % 100 == 0) (cents / 100).toString() else it.toString().replace('.', ',') }) }
        Field(text, {
            text = it
            decimal(it)?.takeIf { amount -> amount in 30.0..200.0 }?.let { amount -> change((amount * 100).roundToInt()) }
        }, R.string.budget_euros, keyboard = KeyboardType.Decimal)
        if (decimal(text)?.takeIf { it in 30.0..200.0 } == null) Note(stringResource(R.string.budget_range), error = true)
    } else {
        Text(euros(sliding?.roundTo(5)?.times(100) ?: cents), Modifier.clickable { typing = true },
            style = MaterialTheme.typography.headlineLarge, color = LocalSaffron.current)
    }
    CalmSlider(sliding ?: (cents / 100f).coerceIn(30f, 200f), { sliding = it; typing = false }, 30f..200f) {
        sliding?.let { change(it.roundTo(5) * 100) }
        sliding = null
    }
    Note(stringResource(R.string.s_budget_hint))
}

/**
 * Percent shares of the active meals. Only used without fasting: fasting windows use fixed shares.
 * MealSplit needs every meal at 1 % or more, so inactive meals keep 1 % taken from the largest share
 * and the shown values are scaled back to 100.
 */
@Composable
internal fun MealSplitFields(settings: Settings, change: (Settings) -> Unit) {
    val active = mealLabels.keys.filter { it in settings.activeMeals() }
    if (settings.nutritionGoal == null || settings.fastingWindow.preset != FastingPreset.OFF || active.size < 2) return
    Section(R.string.meal_split)
    PercentFields(active.map(mealLabels::getValue), toHundred(active.map(settings.mealSplit::weight)), minimum = 1) { values ->
        val stored = active.zip(values).toMap().toMutableMap()
        stored.maxBy { it.value }.key.let { stored[it] = stored.getValue(it) - (mealLabels.size - active.size) }
        fun share(meal: String) = stored[meal] ?: 1
        change(settings.copy(mealSplit = MealSplit(share("breakfast"), share("lunch"), share("dinner"), share("snack"))))
    }
}

/** Scales whole numbers to sum 100 (largest remainder). */
private fun toHundred(values: List<Int>): List<Int> {
    val total = values.sum()
    if (total == 100 || total == 0) return values
    val exact = values.map { it * 100.0 / total }
    val result = exact.map { it.toInt() }.toMutableList()
    exact.indices.sortedByDescending { exact[it] - result[it] }.take(100 - result.sum()).forEach { result[it]++ }
    return result
}

/** Saves as soon as the shares are valid and add up to 100. */
@Composable
private fun PercentFields(labels: List<Int>, initial: List<Int>, minimum: Int, save: (List<Int>) -> Unit) {
    var values by rememberSaveable(labels) { mutableStateOf(ArrayList(initial.map(Int::toString))) }
    labels.forEachIndexed { index, label ->
        Field(values[index], { value ->
            values = ArrayList(values).apply { this[index] = value }
            val numbers = values.map { whole(it)?.takeIf { part -> part in minimum..100 } }
            if (numbers.all { it != null } && numbers.sumOf { it!! } == 100 && numbers != initial) save(numbers.filterNotNull())
        }, label, keyboard = KeyboardType.Number)
    }
    val sum = values.sumOf { whole(it) ?: 0 }
    when {
        sum < 100 -> Note(stringResource(R.string.s_percent_left, number(100 - sum)))
        sum > 100 -> Note(stringResource(R.string.s_percent_over, number(sum - 100)), error = true)
        values.any { whole(it)?.takeIf { part -> part in minimum..100 } == null } -> Note(stringResource(R.string.percent_error), error = true)
    }
}

@Composable
internal fun FastingFields(settings: Settings, change: (Settings) -> Unit) {
    val window = settings.fastingWindow
    val context = LocalContext.current
    val labels = listOf(R.string.off, R.string.fast16, R.string.fast18, R.string.fast20, R.string.omad, R.string.custom_window)
    Section(R.string.fasting)
    Flow {
        FastingPreset.entries.forEachIndexed { index, preset ->
            Chip(stringResource(labels[index]), preset == window.preset) {
                if (preset != window.preset) change(settings.copy(fastingWindow =
                    if (preset == FastingPreset.CUSTOM) FastingWindow(preset, window.startMinute ?: 720, window.endMinute ?: 1200)
                    else FastingWindow(preset)))
            }
        }
    }
    if (window.preset == FastingPreset.CUSTOM) {
        val start = checkNotNull(window.startMinute)
        val end = checkNotNull(window.endMinute)
        fun pick(current: Int, other: Int, choose: (Int) -> Unit) {
            TimePickerDialog(context, { _, h, m ->
                val minute = h * 60 + m
                if (minute == other) android.widget.Toast.makeText(context, R.string.fasting_time_error, android.widget.Toast.LENGTH_SHORT).show()
                else choose(minute)
            }, current / 60, current % 60, true).show()
        }
        Flow {
            OutlinedButton({ pick(start, end) { change(settings.copy(fastingWindow = window.copy(customStartMinute = it))) } }) {
                Text(stringResource(R.string.window_start, time(start)))
            }
            OutlinedButton({ pick(end, start) { change(settings.copy(fastingWindow = window.copy(customEndMinute = it))) } }) {
                Text(stringResource(R.string.window_end, time(end)))
            }
        }
    }
    if (window.startMinute != null && settings.activeMeals().isEmpty()) Note(stringResource(R.string.no_window_meals), error = true)
}

@Composable
internal fun LimitFields(settings: Settings, change: (Settings) -> Unit) {
    Toggle(R.string.sugar_free, settings.sugarFree) { change(settings.copy(sugarFree = it)) }
    Toggle(R.string.s_strict_low_carb, settings.lowCarb) { change(settings.copy(lowCarb = it)) }
    FastingFields(settings, change)
}
