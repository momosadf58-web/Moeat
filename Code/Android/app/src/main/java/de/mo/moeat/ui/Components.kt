package de.mo.moeat.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.mo.moeat.R
import de.mo.moeat.core.*
import java.io.File
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

internal fun id() = UUID.randomUUID().toString()
internal fun monday(date: LocalDate = LocalDate.now()): LocalDate =
    date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

private fun numberLocale(): Locale = Locale.GERMANY
internal fun number(value: Number, digits: Int = 0): String = NumberFormat.getNumberInstance(numberLocale())
    .apply { maximumFractionDigits = digits }.format(value)
/** Euros with two decimals: "1,35 €". */
internal fun euros(cents: Int): String {
    val value = NumberFormat.getNumberInstance(numberLocale())
        .apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(abs(cents) / 100.0)
    val sign = if (cents < 0) "-" else ""
    return "$sign$value\u00A0€"
}
/** Separator for running lists in the app language. */
internal fun listSeparator(): String = ", "
/** Joins short facts of one line as a plain list, e.g. "40 Min, 720 kcal" (DESIGN.md: no dot chains). */
internal fun facts(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(listSeparator())

/** Rounds a quantity for display: pieces up to ¼/½/¾ or whole, g/ml to 5 (<100) or 10. */
internal fun niceQty(qty: Double, unit: String): Double {
    if (!qty.isFinite() || qty <= 0.0) return 0.0
    return when (unit) {
        // Below 10 g whole grams, so a gram of cinnamon never turns into 0 or 5.
        "g", "ml" -> when {
            qty < 10 -> max(1.0, halfUp(qty))
            qty < 100 -> max(10.0, halfUp(qty / 5) * 5)
            else -> halfUp(qty / 10) * 10
        }
        else -> if (qty >= 4) halfUp(qty) else max(0.25, halfUp(qty * 4) / 4)
    }
}
private fun halfUp(value: Double) = floor(value + 0.5)
/** A quarter-rounded value with fraction glyphs: "¼", "1½", "3". */
internal fun fraction(value: Double): String {
    val quarters = round(value * 4).toInt()
    val glyph = when (quarters % 4) { 1 -> "¼"; 2 -> "½"; 3 -> "¾"; else -> "" }
    return if (quarters / 4 == 0 && glyph.isNotEmpty()) glyph else number(quarters / 4) + glyph
}
internal fun time(minute: Int): String = String.format(Locale.GERMANY, "%02d:%02d", minute / 60, minute % 60)

internal fun LocalizedText.inLanguage(language: String): String =
    (when (language) { "ar" -> ar; "en" -> en; else -> de }).ifBlank { en.ifBlank { de.ifBlank { ar } } }
internal fun LocalizedSteps.inLanguage(language: String): List<String> =
    (when (language) { "ar" -> ar; "en" -> en; else -> de }).ifEmpty { en.ifEmpty { de.ifEmpty { ar } } }
internal fun LocalizedText.withLanguage(language: String, value: String) = when (language) {
    "ar" -> copy(ar = value)
    "en" -> copy(en = value)
    else -> copy(de = value)
}
internal fun LocalizedSteps.withLanguage(language: String, value: List<String>) = when (language) {
    "ar" -> copy(ar = value)
    "en" -> copy(en = value)
    else -> copy(de = value)
}

internal val mealLabels = linkedMapOf(
    "breakfast" to R.string.breakfast, "lunch" to R.string.lunch,
    "dinner" to R.string.dinner, "snack" to R.string.snack,
)
internal val weekdayLabels = listOf(R.string.mon, R.string.tue, R.string.wed, R.string.thu, R.string.fri, R.string.sat, R.string.sun)
internal val unitLabels = mapOf("g" to R.string.gram, "ml" to R.string.ml, "stk" to R.string.piece,
    "el" to R.string.tbsp, "tl" to R.string.tsp, "prise" to R.string.pinch, "bund" to R.string.bunch, "dose" to R.string.can)
/** Recipe-only meal types; kept apart from [mealLabels], which lists the four plannable meals. */
internal val courseLabels = mapOf("side" to R.string.b_side, "dessert" to R.string.b_dessert)
internal fun Context.meal(meal: String): String = (mealLabels[meal] ?: courseLabels[meal])?.let(::getString) ?: meal
/** Formats only; callers round with [niceQty] where a rounded display is wanted. Quarters show as ¼ ½ ¾. */
internal fun Context.amount(value: Double, unit: String): String {
    val quarter = value > 0 && value < 1000 && value * 4 == floor(value * 4)
    return getString(R.string.w_amount, if (quarter && value % 1.0 != 0.0) fraction(value) else number(value, 1),
        unitLabels[unit]?.let(::getString) ?: unit)
}
internal fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

@Composable
internal fun Title(text: String, back: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
        }
        Text(text, style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable internal fun Section(@StringRes label: Int) =
    Text(stringResource(label), style = MaterialTheme.typography.titleLarge)

@Composable internal fun Note(text: String, error: Boolean = false) =
    Text(text, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp), content = content,
    )
}

@Composable
internal fun Panel(click: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val base = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface).border(1.dp, cardEdge(), shape)
    Column(
        (if (click == null) base else base.clickable(onClick = click)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Flow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content)
}

@Composable
internal fun Chip(
    text: String, selected: Boolean = false, enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(selected, onClick, label = { Text(text) }, enabled = enabled, leadingIcon = leading, shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = colors.onSurface, iconColor = colors.onSurface,
            selectedContainerColor = Sage, selectedLabelColor = OnSage, selectedLeadingIconColor = OnSage,
            disabledSelectedContainerColor = Sage.copy(alpha = 0.6f), disabledLabelColor = OnSage,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled, selected,
            borderColor = if (colors.background == Night) ChipEdge else colors.surfaceVariant))
}

@Composable
internal fun Field(
    value: String, onChange: (String) -> Unit, @StringRes label: Int,
    lines: Int = 1, keyboard: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier,
) {
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        singleLine = lines == 1, minLines = lines, keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

@Composable
internal fun Toggle(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

/** A 1-dp edge so cards stand apart from the background (Gemini review, 29.11.2026). */
@Composable @ReadOnlyComposable
internal fun cardEdge(): Color = if (MaterialTheme.colorScheme.background == Night) ChipEdge else MaterialTheme.colorScheme.outlineVariant

/** Where a dish stands against the protein rule. */
enum class RatioState { GOLD, TOLERATED, OVER }

/** A clear pill for "kcal per g protein": sage for the golden rule, quiet for the tolerance, error colour over it. */
@Composable
internal fun RatioBadge(text: String, state: RatioState) {
    val colors = MaterialTheme.colorScheme
    val (back, fore) = when (state) {
        RatioState.GOLD -> Sage to OnSage
        RatioState.TOLERATED -> colors.surfaceVariant to colors.onSurface
        RatioState.OVER -> colors.errorContainer to colors.onErrorContainer
    }
    Text(text, Modifier.clip(CircleShape).background(back).padding(horizontal = 12.dp, vertical = 6.dp),
        color = fore, style = MaterialTheme.typography.labelLarge)
}

/** Night background of the dark scheme; the chip edge #3A3F3B only belongs there. */
private val Night = Color(0xFF121413)
private val ChipEdge = Color(0xFF3A3F3B)

@Composable
internal fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val edge = BorderStroke(1.dp, if (colors.background == Night) ChipEdge else colors.outline)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        OutlinedIconButton(minus, Modifier.size(48.dp), border = edge) { Icon(Icons.Outlined.Remove, stringResource(R.string.w_less)) }
        Text(value, Modifier.widthIn(min = 24.dp), textAlign = TextAlign.Center)
        OutlinedIconButton(plus, Modifier.size(48.dp), border = edge) { Icon(Icons.Outlined.Add, stringResource(R.string.w_more)) }
    }
}

@Composable
internal fun FoodPhoto(image: String?, modifier: Modifier) {
    val context = LocalContext.current
    val model = when {
        image.isNullOrBlank() -> null
        image.startsWith("photos/") && '/' !in image.removePrefix("photos/") -> File(context.filesDir, image)
        !image.contains("://") && !image.startsWith("/") -> "file:///android_asset/img/${image.removePrefix("img/")}"
        else -> null
    }
    var failed by remember(model) { mutableStateOf(false) }
    // The line plate stands for "dish without photo", so it needs 3:1 against the surface (DESIGN.md, Kontrast).
    val ring = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (model == null || failed) {
            // A quiet line plate instead of a letter: rim and well, 1.5 dp each.
            Box(Modifier.matchParentSize().drawBehind {
                val stroke = Stroke(1.5.dp.toPx())
                val radius = size.minDimension / 2f
                drawCircle(ring, radius * 0.72f, style = stroke)
                drawCircle(ring, radius * 0.46f, style = stroke)
            })
        } else {
            AsyncImage(model, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, onError = { failed = true })
        }
    }
}

/** An ingredient's photo, or one quiet aisle symbol when it has none (no empty line plates, Gemini review). */
@Composable
internal fun IngredientPhoto(ingredient: Ingredient, modifier: Modifier = Modifier) {
    if (!ingredient.image.isNullOrBlank()) return FoodPhoto(ingredient.image, modifier)
    val icon = when (ingredient.aisle) {
        "obst_gemuese" -> Icons.Outlined.Eco
        "fleisch_fisch" -> Icons.Outlined.SetMeal
        "milch_eier" -> Icons.Outlined.Egg
        "gewuerze" -> Icons.Outlined.Spa
        "brot_backwaren" -> Icons.Outlined.BakeryDining
        "tiefkuehl" -> Icons.Outlined.AcUnit
        "getraenke" -> Icons.Outlined.LocalDrink
        else -> Icons.Outlined.Inventory2
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.fillMaxSize(0.6f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "35 Minuten, 520 kcal, 54 g Eiweiß, 9,6 kcal je g Eiweiß" with the golden rule marked. */
@Composable
internal fun recipeMeta(recipe: Recipe, showRatio: Boolean = true): String {
    val base = stringResource(R.string.recipe_meta, number(recipe.prepMin + recipe.cookMin), number(recipe.nutrition.kcal),
        number(recipe.nutrition.protein))
    if (!showRatio) return base
    val ratio = recipe.proteinRatio ?: return base
    return base + ", " + stringResource(if (ratio <= GOLDEN_RATIO) R.string.h_ratio_gold else R.string.h_ratio, number(ratio, 1))
}

@Composable
internal fun RecipeRow(recipe: Recipe, onClick: () -> Unit, description: String? = null, meta: String? = null) {
    val name = recipe.title.inLanguage(LocalLanguage.current)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, cardEdge(), MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FoodPhoto(recipe.image, Modifier.size(60.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Note(meta ?: recipeMeta(recipe))
            if (description != null) Note(description)
        }
    }
}

/** [value] once it has stayed unchanged for 250 ms, so search fields do not recompute on every key press. */
@Composable
internal fun debounced(value: String): String {
    var settled by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        kotlinx.coroutines.delay(250)
        settled = value
    }
    return settled
}

/** The current message, so sheets can show it: the snackbar sits below their window. */
internal val LocalNotice = compositionLocalOf<String?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(@StringRes title: Int, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // Open fully and fold away before leaving composition: removing a visible sheet at once left it stuck on screen.
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { close() } }
    ModalBottomSheet(onDismissRequest = close, sheetState = state, shape = RoundedSheet,
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
            }
            LocalNotice.current?.let { Note(it, error = true) }
            content()
        }
    }
}
private val RoundedSheet = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
internal fun Confirm(@StringRes message: Int, close: () -> Unit, accept: () -> Unit) {
    AlertDialog(onDismissRequest = close, text = { Text(stringResource(message)) },
        confirmButton = { TextButton(accept) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun NameDialog(@StringRes label: Int, close: () -> Unit, save: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(label)) },
        text = { Field(value, { value = it }, R.string.name) },
        confirmButton = { TextButton({ save(value.trim()); close() }, enabled = value.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun Status(message: Int) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Note(stringResource(message))
}

/** Planning status text with the calorie goal and budget; plain text without a goal. */
@Composable
internal fun planningText(settings: Settings): String =
    settings.nutritionGoal?.let { stringResource(R.string.e_planning, number(it.kcal), euros(settings.budgetCents)) }
        ?: stringResource(R.string.planning)
