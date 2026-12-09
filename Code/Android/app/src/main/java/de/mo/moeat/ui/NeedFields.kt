package de.mo.moeat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.mo.moeat.R
import de.mo.moeat.core.Body
import de.mo.moeat.core.Needs
import de.mo.moeat.core.NutritionGoal
import de.mo.moeat.core.Settings
import de.mo.moeat.core.Sex
import de.mo.moeat.core.WeightGoal
import de.mo.moeat.core.defaultNutritionGoal
import kotlin.math.roundToInt

private val palLabels = linkedMapOf(1.2 to R.string.n_pal_12, 1.4 to R.string.n_pal_14, 1.6 to R.string.n_pal_16,
    1.8 to R.string.n_pal_18, 2.0 to R.string.n_pal_20)
private val goalLabels = linkedMapOf(WeightGoal.LOSE to R.string.n_goal_lose, WeightGoal.KEEP to R.string.n_goal_keep,
    WeightGoal.GAIN to R.string.n_goal_gain)

@Composable
internal fun goalText(goal: NutritionGoal?): String =
    goal?.let { stringResource(R.string.n_goal_value, number(it.kcal), number(it.grams.protein)) }
        ?: stringResource(R.string.s_no_goal)

@Composable
internal fun bodyText(body: Body?): String =
    body?.takeIf { it.isValid() }?.let {
        stringResource(R.string.n_body_value, number(it.age), number(it.heightCm), number(it.weightKg, 1))
    } ?: stringResource(R.string.n_body_missing)

/**
 * Sex, age, height, weight, activity and goal; each valid change is saved at once. A value out of range shows an
 * error and puts back the body from when the sheet opened, so "400" never ends as 40 kg (Codex test, 29.11.2026).
 */
@Composable
internal fun BodyFields(body: Body?, change: (Body) -> Unit) {
    // Nothing is saved until age, height and weight are all entered: no need from made-up defaults.
    val opened = remember { body?.takeIf { it.isValid() } }
    var draft by remember { mutableStateOf(body ?: Body()) }
    var age by rememberSaveable { mutableStateOf(body?.let { number(it.age) }.orEmpty()) }
    var height by rememberSaveable { mutableStateOf(body?.let { number(it.heightCm) }.orEmpty()) }
    var weight by rememberSaveable { mutableStateOf(body?.let { number(it.weightKg, 1) }.orEmpty()) }
    val ageOk = whole(age)?.let { it in 14..100 } == true
    val heightOk = whole(height)?.let { it in 120..230 } == true
    val weightOk = decimal(weight)?.let { it in 35.0..300.0 } == true
    fun saveIfComplete(next: Body = draft) {
        draft = next
        val valid = next.copy(age = whole(age) ?: 0, heightCm = whole(height) ?: 0, weightKg = decimal(weight) ?: 0.0)
            .takeIf(Body::isValid)
        when {
            valid != null -> change(valid)
            opened != null && body != opened -> change(opened.copy(sex = next.sex, pal = next.pal, goal = next.goal))
        }
    }
    Flow {
        Chip(stringResource(R.string.n_male), draft.sex == Sex.MALE) { saveIfComplete(draft.copy(sex = Sex.MALE)) }
        Chip(stringResource(R.string.n_female), draft.sex == Sex.FEMALE) { saveIfComplete(draft.copy(sex = Sex.FEMALE)) }
    }
    Field(age, { age = it; saveIfComplete() }, R.string.n_age, keyboard = KeyboardType.Number)
    if (age.isNotBlank() && !ageOk) Note(stringResource(R.string.n_age_range), error = true)
    Field(height, { height = it; saveIfComplete() }, R.string.n_height, keyboard = KeyboardType.Number)
    if (height.isNotBlank() && !heightOk) Note(stringResource(R.string.n_height_range), error = true)
    Field(weight, { weight = it; saveIfComplete() }, R.string.n_weight, keyboard = KeyboardType.Decimal)
    if (weight.isNotBlank() && !weightOk) Note(stringResource(R.string.n_weight_range), error = true)
    val incomplete = age.isBlank() || height.isBlank() || weight.isBlank()
    if (incomplete || !ageOk || !heightOk || !weightOk) {
        Note(stringResource(if (opened != null) R.string.n_kept else R.string.n_body_fill))
    }
    Section(R.string.n_activity)
    Flow { palLabels.forEach { (pal, label) -> Chip(stringResource(label), draft.pal == pal) { saveIfComplete(draft.copy(pal = pal)) } } }
    Section(R.string.n_goal)
    Flow { goalLabels.forEach { (goal, label) -> Chip(stringResource(label), draft.goal == goal) { saveIfComplete(draft.copy(goal = goal)) } } }
    if (body != null && body.isValid() && ageOk && heightOk && weightOk) {
        val need = Needs.of(body)
        Note(stringResource(R.string.n_need, number(need.bmr), number(need.tdee), number(need.kcal), number(need.protein)))
        Note(stringResource(R.string.n_bmi, number(need.bmi, 1)))
    }
    Note(stringResource(R.string.n_sources))
}

/**
 * Calories plus protein in grams or percent; fat automatic or set; carbohydrates take the rest.
 * With body data the computed need and a one-tap suggestion are shown.
 */
@Composable
internal fun NutritionFields(settings: Settings, change: (Settings) -> Unit) {
    val goal = settings.nutritionGoal
    val body = settings.body?.takeIf { it.isValid() }
    Toggle(R.string.calorie_goal, goal != null) { on ->
        change(settings.copy(nutritionGoal = if (!on) null
            else body?.let(Needs::suggestedGoal) ?: defaultNutritionGoal))
    }
    if (goal == null) return
    fun save(next: NutritionGoal) = change(settings.copy(nutritionGoal = next))
    if (body != null) {
        val need = Needs.of(body)
        Note(stringResource(R.string.n_need, number(need.bmr), number(need.tdee), number(need.kcal), number(need.protein)))
        val suggested = Needs.suggestedGoal(body)
        if (goal.kcal != suggested.kcal || goal.grams.protein != suggested.grams.protein) {
            OutlinedButton({ save(suggested.copy(fatGrams = goal.fatGrams)) }) { Text(stringResource(R.string.n_apply)) }
        }
    } else Note(stringResource(R.string.n_body_hint))

    var kcalSlide by remember { mutableStateOf<Float?>(null) }
    val kcal = kcalSlide?.roundTo(50) ?: goal.kcal
    Text(stringResource(R.string.kcal, number(kcal)), style = MaterialTheme.typography.titleLarge)
    CalmSlider(kcalSlide ?: goal.kcal.toFloat(), { kcalSlide = it }, 1200f..4500f) {
        kcalSlide?.let { save(goal.fixed().copy(kcal = it.roundTo(50))) }
        kcalSlide = null
    }

    val grams = goal.grams
    var percent by rememberSaveable { mutableStateOf(false) }
    var proteinSlide by remember { mutableStateOf<Float?>(null) }
    val maxProtein = (goal.kcal * 0.5 / 4).toFloat()
    val protein = proteinSlide?.let { if (percent) goal.kcal * it / 400f else it }?.roundToInt() ?: grams.protein
    Text(stringResource(R.string.n_protein_value, number(protein), number(protein * 400 / goal.kcal)),
        style = MaterialTheme.typography.titleMedium)
    Flow {
        Chip(stringResource(R.string.n_in_grams), !percent) { percent = false }
        Chip(stringResource(R.string.n_in_percent), percent) { percent = true }
    }
    val proteinValue = if (percent) protein * 400f / goal.kcal else protein.toFloat()
    CalmSlider(proteinSlide ?: proteinValue.coerceIn(if (percent) 10f else 40f, if (percent) 50f else maxProtein),
        { proteinSlide = it }, if (percent) 10f..50f else 40f..maxProtein) {
        proteinSlide?.let { save(goal.fixed().copy(proteinGrams = protein.coerceAtLeast(1))) }
        proteinSlide = null
    }
    body?.let {
        val perKg = protein / Needs.referenceKg(it)
        Note(stringResource(R.string.n_protein_per_kg, number(perKg, 1)), error = perKg > 2.5)
    }

    Toggle(R.string.n_fat_auto, goal.fatGrams == null) { auto ->
        save(goal.fixed().copy(fatGrams = if (auto) null else grams.fat))
    }
    var fatSlide by remember { mutableStateOf<Float?>(null) }
    val fat = fatSlide?.roundToInt() ?: grams.fat
    Text(stringResource(R.string.n_fat_value, number(fat), number(fat * 900 / goal.kcal)), style = MaterialTheme.typography.titleMedium)
    if (goal.fatGrams != null) {
        CalmSlider(fatSlide ?: fat.toFloat().coerceIn(20f, goal.kcal * 0.45f / 9), { fatSlide = it }, 20f..goal.kcal * 0.45f / 9) {
            fatSlide?.let { save(goal.fixed().copy(fatGrams = it.roundToInt())) }
            fatSlide = null
        }
    }
    if (body != null && fat < Needs.MIN_FAT_PER_KG * Needs.referenceKg(body)) Note(stringResource(R.string.n_low_fat), error = true)

    val carbs = maxOf(0, ((goal.kcal - protein * 4 - fat * 9) / 4.0).roundToInt())
    Text(stringResource(R.string.n_carbs_value, number(carbs), number(carbs * 400 / goal.kcal)), style = MaterialTheme.typography.titleMedium)
    if (carbs < Needs.LOW_CARBS_GRAMS) Note(stringResource(R.string.n_low_carbs), error = true)
}

/** Keeps the current grams when kcal changes: protein stays fixed in grams from now on. */
private fun NutritionGoal.fixed(): NutritionGoal = if (proteinGrams != null) this else copy(proteinGrams = grams.protein)

/** Slider without tick marks, stop dot or thumb gap; a round 20 dp thumb. */
@Composable
internal fun CalmSlider(value: Float, onValueChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, done: () -> Unit) {
    val colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)
    Slider(value, onValueChange, valueRange = range, onValueChangeFinished = done, colors = colors,
        thumb = { Box(Modifier.size(20.dp).background(colors.thumbColor, CircleShape)) },
        track = { SliderDefaults.Track(it, colors = colors, drawStopIndicator = null, thumbTrackGapSize = 0.dp) })
}

internal fun Float.roundTo(step: Int) = (this / step).roundToInt() * step
