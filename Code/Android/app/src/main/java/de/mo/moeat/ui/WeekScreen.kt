package de.mo.moeat.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mo.moeat.R
import de.mo.moeat.core.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun Brand(large: Boolean = false) {
    val base = MaterialTheme.typography.headlineLarge
    val style = if (large) base.copy(fontSize = 44.sp, lineHeight = 56.sp) else base
    // The title uses the app name and the icon carries the calligraphy.
    Text(stringResource(R.string.app_name), style = style.copy(fontFamily = Fraunces))
}

@Composable
internal fun WeekScreen(
    vm: AppViewModel, start: String, day: Int, changeWeek: (Int) -> Unit, changeDay: (Int) -> Unit,
    planWeek: () -> Unit, openRecipe: (String, String?) -> Unit, swap: (String) -> Unit,
    add: (Int, String?) -> Unit, shopping: () -> Unit, goToToday: () -> Unit, openProfile: () -> Unit = {},
) {
    val week = vm.week(start)
    val first = LocalDate.parse(start)
    val date = first.plusDays(day.toLong())
    val today = LocalDate.now()
    val locale = Locale.forLanguageTag(LocalLanguage.current)
    val language = LocalLanguage.current
    val context = LocalContext.current
    val daySlots = week.slots.filter { it.day == day }.sortedBy { mealTimes[it.mealType] ?: Int.MAX_VALUE }
    val dayExtras = week.extras.filter { it.day == day }
    val list = remember(week, vm.engine) { vm.engine.shoppingList(week) }
    val meals = mealLabels.keys.filter { it in vm.state.settings.activeMeals() || week.slots.any { slot -> slot.mealType == it } }
    val todayIndex = (today.toEpochDay() - first.toEpochDay()).toInt()
    // The running week was planned from today on: say so instead of showing empty past days as gaps.
    val fromToday = todayIndex in 1..6 && week.slots.isNotEmpty() && week.slots.none { it.day < todayIndex }
    val emptyWeek = week.slots.isEmpty() && week.extras.isEmpty()
    // "Up next" follows the clock, so it re-checks once a minute while the screen stays open.
    var minute by remember { mutableIntStateOf(LocalTime.now().toSecondOfDay() / 60) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); minute = LocalTime.now().toSecondOfDay() / 60 } }
    val next = if (todayIndex in 0..6) nextMeal(week.slots.filter { it.day == todayIndex && it.recipeId in vm.recipes }, minute) else null
    Page {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Brand()
            if (date != today) TextButton(goToToday) { Text(stringResource(R.string.back_to_today)) }
        }
        if (vm.state.settings.body == null && vm.state.settings.nutritionGoal != null) Panel(click = openProfile) {
            Text(stringResource(R.string.w_body_title), style = MaterialTheme.typography.titleMedium)
            Note(stringResource(R.string.w_body_text))
        }
        next?.let { slot -> NextMeal(vm.recipes.getValue(slot.recipeId), slot, slot.recipeId in vm.state.aiPhotos) { openRecipe(slot.recipeId, slot.key) } }
        // An empty week shows "Woche planen" first, without scrolling past the calendar (Codex test, 29.11.2026).
        if (emptyWeek) Panel {
            Note(stringResource(if (vm.seedMissing && vm.recipes.isEmpty()) R.string.error_seed else R.string.empty_week))
            Button(planWeek) { Text(stringResource(R.string.plan_week)) }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.calendar_week, number(first.get(WeekFields.ISO.weekOfWeekBasedYear()))),
                        style = MaterialTheme.typography.titleLarge)
                    val format = DateTimeFormatter.ofPattern(if (language == "de") "d. MMM" else "d MMM", locale)
                    Note("${first.format(format)} – ${first.plusDays(6).format(format)}")
                }
                IconButton({ changeWeek(-1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, stringResource(R.string.previous_week)) }
                IconButton({ changeWeek(1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, stringResource(R.string.next_week)) }
            }
            if (fromToday) Note(stringResource(R.string.w_from_today))
            if (meals.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Sufra(vm, week, meals, day, todayIndex, changeDay, openRecipe, swap, add)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(date.format(DateTimeFormatter.ofPattern(DayPattern, locale)), style = MaterialTheme.typography.titleLarge)
            vm.state.settings.fastingWindow.startMinute?.let { from ->
                Note(stringResource(R.string.window_range, time(from), time(checkNotNull(vm.state.settings.fastingWindow.endMinute))))
            }
        }
        if (daySlots.isEmpty() && dayExtras.isEmpty() && !emptyWeek) Note(stringResource(R.string.empty_day))
        daySlots.forEach { slot ->
            vm.recipes[slot.recipeId]?.let { recipe ->
                val name = recipe.title.inLanguage(language)
                val linkedDays = week.slots.count { it.leftoverOf == slot.key }
                val size = when {
                    vm.state.settings.nutritionGoal == null -> null
                    slot.portionScale < 0.95 -> stringResource(R.string.w_small_portion)
                    slot.portionScale > 1.05 -> stringResource(R.string.w_large_portion)
                    else -> null
                }
                Panel(click = { openRecipe(recipe.id, slot.key) }) {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FoodPhoto(recipe.image, Modifier.align(Alignment.CenterVertically).size(72.dp)
                            .clip(MaterialTheme.shapes.small))
                        Column(Modifier.weight(1f).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Note(context.meal(slot.mealType))
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Note(facts(stringResource(R.string.w_minutes, number(recipe.prepMin + recipe.cookMin)),
                                stringResource(R.string.w_kcal, number(recipe.nutrition.kcal * slot.portionScale)),
                                stringResource(R.string.w_protein_g, number(recipe.nutrition.protein * slot.portionScale)), size))
                            // A dish from an older plan that breaks the protein rule says so at once.
                            if (vm.state.settings.highProtein && !vm.engine.meetsProteinRule(recipe)) recipe.proteinRatio?.let {
                                Note(stringResource(R.string.w_over_rule, number(it, 1)), error = true)
                            }
                        }
                        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End) {
                            IconButton({ swap(slot.key) }, Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.SwapHoriz, stringResource(R.string.swap), tint = MaterialTheme.colorScheme.primary)
                            }
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.padding(end = 8.dp).size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val rootDay = slot.leftoverOf?.substringBefore(':')?.toIntOrNull()
                    if (rootDay != null) {
                        val rootDate = first.plusDays(rootDay.toLong()).format(DateTimeFormatter.ofPattern("EEEE", locale))
                        Note(stringResource(R.string.leftover_from, rootDate))
                    } else if (linkedDays > 0) Note(stringResource(R.string.batch_days, number(linkedDays + 1)))
                    if (slot.cooked) Note(stringResource(R.string.cooked))
                }
            } ?: Note(stringResource(R.string.empty_recipe))
        }
        dayExtras.forEach { extra ->
            vm.recipes[extra.recipeId]?.let { recipe ->
                RecipeRow(recipe, { openRecipe(recipe.id, null) }, stringResource(R.string.extra))
            }
        }
        if (daySlots.none { it.mealType == "snack" } && "snack" in vm.state.settings.activeMeals()) {
            DashedAction(R.string.add_snack) { add(day, "snack") }
        }
        DashedAction(R.string.add_extra) { add(day, null) }
        vm.state.settings.nutritionGoal?.let { goal ->
            val calories = vm.engine.dayCalories(week, day)
            val macros = vm.engine.dayNutrition(week, day)
            val target = (calories.targetKcal ?: goal.kcal).toDouble()
            val parts = mealLabels.keys.mapNotNull { meal -> calories.byMeal[meal]?.let { "${context.meal(meal)} ${number(it)}" } }
                .plus(if (calories.extrasKcal > 0) listOf("${stringResource(R.string.extra)} ${number(calories.extrasKcal)}") else emptyList())
            Panel {
                Section(R.string.today_calories)
                if (parts.isNotEmpty()) Note(parts.joinToString(listSeparator()))
                Text(stringResource(R.string.day_total, number(calories.totalKcal), number(target)),
                    style = MaterialTheme.typography.titleLarge)
                LinearProgressIndicator(progress = { (calories.totalKcal / target).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(), gapSize = 0.dp, drawStopIndicator = {},
                    color = if (calories.totalKcal > target + NUTRITION_EPSILON) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary)
                // Track protein separately from the calorie budget.
                val protein = goal.grams.protein.toDouble()
                Text(stringResource(R.string.w_protein_day, number(macros.protein), number(protein)), style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(progress = { (macros.protein / protein).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(), gapSize = 0.dp, drawStopIndicator = {})
                if (calories.totalKcal > 0 && macros.protein + 1 < protein) Note(stringResource(R.string.w_protein_short, number(protein - macros.protein)))
                Note(stringResource(R.string.w_carbs_fat, number(macros.carbs), number(macros.fat)))
            }
        }
        Panel(click = shopping) {
            Section(R.string.shopping_list)
            Note(stringResource(R.string.shopping_summary, number(list.itemsByAisle.values.sumOf { it.size } + list.manual.size),
                euros(list.totalCents)))
        }
        if (!emptyWeek) OutlinedButton(planWeek) { Text(stringResource(R.string.plan_week)) }
    }
}

/**
 * Today's next uncooked meal: the earliest one whose usual time (mealTimes) is at most two hours past.
 * Null once every meal is cooked or long past, so the card never shows stale food.
 */
internal fun nextMeal(slots: List<Slot>, minuteOfDay: Int): Slot? =
    slots.filterNot { it.cooked }
        .filter { (mealTimes[it.mealType] ?: return@filter false) + 120 >= minuteOfDay }
        .minByOrNull { mealTimes.getValue(it.mealType) }

/** The one wide photo on the week screen: what to eat next today. */
@Composable
private fun NextMeal(recipe: Recipe, slot: Slot, aiPhoto: Boolean, open: () -> Unit) {
    val language = LocalLanguage.current
    val name = recipe.title.inLanguage(language)
    val photo = !recipe.image.isNullOrBlank()
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surface)
        .clickable(onClick = open)) {
        if (photo) Box(Modifier.fillMaxWidth().aspectRatio(2.4f)) {
            FoodPhoto(recipe.image, Modifier.fillMaxSize())
            if (aiPhoto || recipe.id.startsWith("mo_")) Text(stringResource(if (aiPhoto) R.string.ai_photo else R.string.example_photo),
                Modifier.align(Alignment.BottomEnd).padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.up_next, LocalContext.current.meal(slot.mealType)),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(name, style = MaterialTheme.typography.titleLarge)
            Note(facts(stringResource(R.string.w_minutes, number(recipe.prepMin + recipe.cookMin)),
                stringResource(R.string.w_kcal, number(recipe.nutrition.kcal * slot.portionScale))))
        }
    }
}

/** The week as a table: one row per day, one column per active meal. Tapping a row picks the day. */
@Composable
private fun Sufra(
    vm: AppViewModel, week: WeekPlan, meals: List<String>, day: Int, todayIndex: Int, changeDay: (Int) -> Unit,
    openRecipe: (String, String?) -> Unit, swap: (String) -> Unit, add: (Int, String?) -> Unit,
) {
    val context = LocalContext.current
    val locale = Locale.forLanguageTag(LocalLanguage.current)
    val first = LocalDate.parse(week.weekStart)
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Spacer(Modifier.width(DayColumn))
            meals.forEach { meal ->
                Text(context.meal(meal), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall.copy(hyphens = Hyphens.Auto),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
        weekdayLabels.forEachIndexed { index, label ->
            val item = first.plusDays(index.toLong())
            val chosen = day == index
            val dayName = item.format(DateTimeFormatter.ofPattern(DayPattern, locale))
            // Every day row has the same height, filled or empty (Gemini review, 29.11.2026).
            Row(
                Modifier.fillMaxWidth().height(PlateSize + 6.dp).clip(MaterialTheme.shapes.small)
                    .background(if (chosen) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable(onClickLabel = stringResource(R.string.w_open_day)) { changeDay(index) }
                    .semantics { contentDescription = dayName; selected = chosen },
                verticalAlignment = Alignment.Top,
            ) {
                val tone = when {
                    chosen -> MaterialTheme.colorScheme.primary
                    index == todayIndex -> Sage
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(Modifier.width(DayColumn).height(PlateSize).padding(start = 8.dp), verticalArrangement = Arrangement.Center) {
                    Text(stringResource(label), color = tone, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (chosen || index == todayIndex) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(number(item.dayOfMonth), color = tone, style = MaterialTheme.typography.bodySmall)
                }
                meals.forEach { meal ->
                    val slot = week.slots.firstOrNull { it.day == index && it.mealType == meal }
                    val next = week.slots.firstOrNull { it.day == index + 1 && it.mealType == meal }
                    val linked = slot != null && next?.leftoverOf == (slot.leftoverOf ?: slot.key)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Plate(vm, week, index, meal, slot, index < todayIndex, openRecipe, swap, add)
                        // Meal-prep chains run down the column to the next day in saffron.
                        Box(Modifier.width(2.dp).height(6.dp)
                            .background(if (linked && index < 6) LocalSaffron.current else Color.Transparent))
                    }
                }
            }
        }
    }
}

private const val DayPattern = "EEEE, d. MMMM"

private val PlateSize = 56.dp
private val DayColumn: Dp @Composable @ReadOnlyComposable get() = 52.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Plate(
    vm: AppViewModel, week: WeekPlan, index: Int, meal: String, slot: Slot?, past: Boolean,
    open: (String, String?) -> Unit, swap: (String) -> Unit, add: (Int, String?) -> Unit,
) {
    val recipe = vm.recipes[slot?.recipeId]
    val ring = MaterialTheme.colorScheme.surfaceVariant
    // Strokes that carry meaning (empty place) need 3:1 against the surface; Fladen alone is ~1.3:1.
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    val accent = MaterialTheme.colorScheme.primary
    val animate = vm.animatedWeek == week.weekStart && ValueAnimator.areAnimatorsEnabled()
    var visible by remember(vm.planGeneration, week.weekStart) { mutableStateOf(!animate) }
    LaunchedEffect(vm.planGeneration, week.weekStart) {
        if (animate) delay(index * 40L)
        visible = true
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "plate")
    val title = recipe?.title?.inLanguage(LocalLanguage.current)
    val label = title ?: stringResource(R.string.add_meal, LocalContext.current.meal(meal))
    // At most 56 dp, but always square, so narrow columns (Arabic, four meals, display zoom) keep round plates.
    val circle = Modifier.sizeIn(maxWidth = PlateSize, maxHeight = PlateSize).aspectRatio(1f).graphicsLayer { this.alpha = alpha }.clip(CircleShape)
    if (recipe != null && slot != null && title != null) {
        Box(circle.border(1.dp, ring, CircleShape).combinedClickable(
            onLongClickLabel = stringResource(R.string.swap),
            onClick = { open(recipe.id, slot.key) }, onLongClick = { swap(slot.key) },
        ).semantics { contentDescription = label }) {
            // Only a real photo is dimmed; a line plate would drop below 3:1 (DESIGN.md, Kontrast).
            val dim = slot.leftoverOf != null && !recipe.image.isNullOrBlank()
            FoodPhoto(recipe.image, Modifier.fillMaxSize().graphicsLayer { this.alpha = if (dim) 0.70f else 1f })
            // The ring sits on a small Kohle disc so it reads on any photo.
            if (slot.leftoverOf != null) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(13.dp)
                .background(MaterialTheme.colorScheme.surface, CircleShape).padding(2.dp).border(2.dp, accent, CircleShape))
        }
    } else if (past) {
        // A day that is over gets no "+": nothing can be cooked there any more. The place keeps its size.
        Box(circle)
    } else {
        Box(circle.drawBehind {
            drawCircle(line, radius = size.minDimension / 2f - 1.dp.toPx(),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        }.clickable { add(index, meal) }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Add, null, tint = accent)
        }
    }
}

@Composable
private fun DashedAction(label: Int, action: () -> Unit) {
    val border = MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).drawBehind {
        drawRoundRect(border, cornerRadius = CornerRadius(20.dp.toPx()), style = Stroke(1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
    }.clickable(onClick = action).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(label))
    }
}
