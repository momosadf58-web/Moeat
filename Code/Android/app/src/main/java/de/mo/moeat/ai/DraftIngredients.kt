package de.mo.moeat.ai

import de.mo.moeat.core.ANIMAL_UNKNOWN
import de.mo.moeat.core.Allergens
import de.mo.moeat.core.Ingredient
import de.mo.moeat.core.LocalizedText
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.Pack
import de.mo.moeat.core.foodText
import de.mo.moeat.core.values
import java.util.UUID

private val separators = Regex("""[^\p{L}\p{N}]+""")
internal fun ingredientKey(name: String): String = foodText(name)
    .replace('ى', 'ي').replace("ـ", "").replace(separators, " ").trim()

private val aliases = listOf(
    listOf("Karotte", "Karotten", "Möhre", "Möhren", "Carrot", "Carrots"),
    listOf("Zwiebel", "Zwiebeln", "Onion", "Onions", "yellow onion", "yellow onions"),
    listOf("Tomate", "Tomaten", "Tomato", "Tomatoes", "بندورة", "طماطم"),
    listOf("Kartoffel", "Kartoffeln", "Potato", "Potatoes", "بطاطس", "بطاطا"),
    listOf("Paprika", "Bell pepper", "Bell peppers", "sweet pepper", "فلفل رومي"),
    listOf("Ei", "Eier", "Egg", "Eggs", "Hühnerei"),
    listOf("Kichererbse", "Kichererbsen", "Chickpea", "Chickpeas", "Garbanzo beans"),
    listOf("Zitrone", "Zitronen", "Lemon", "Lemons"),
    listOf("Salz", "Salt", "sea salt", "Meersalz", "kosher salt"),
    listOf("Rapsöl", "Rapeseed oil", "canola oil"),
    listOf("Hähnchen", "Chicken", "Huhn", "دجاج"),
    listOf("Rindfleisch", "Beef", "لحم بقر", "لحم بقري"),
    listOf("Putenfleisch", "Turkey", "Truthahn", "لحم ديك رومي"),
).map { group -> group.map(::ingredientKey) }

private val fillers = Regex(
    """\b(kleine?[nrs]?|grosse?[nrs]?|mittelgrosse?[nrs]?|frische?[nrs]?|bio|stange[n]?|bund|zehe[n]?|dose[n]?|packung(en)?|""" +
        """getrocknete?[nrs]?|gehackte?[nrs]?|gemahlene?[nrs]?|tk|tiefgekuhlte?[nrs]?|aus der muhle|nach belieben|etwas|ca|evtl|""" +
        """und|oder|fein|grob|gewurfelte?[nrs]?)\b""")

internal class IngredientIndex(ingredients: List<Ingredient>) {
    private val byName = mutableMapOf<String, Ingredient>()

    init {
        val usable = ingredients.filterNot(NoPork::rejects)
        // German names first, then everyday aliases, then English/Arabic names, IDs last: "Paprika" is the vegetable
        // (alias of red_bell_pepper), not the spice whose English name and ID happen to be "paprika".
        for (ingredient in usable) put(ingredient.name.de, ingredient)
        for (ingredient in usable) ingredient.aliases.forEach { put(it, ingredient) }
        for (ingredient in usable) listOf(ingredient.name.en, ingredient.name.ar).forEach { put(it, ingredient) }
        for (ingredient in usable) put(ingredient.id, ingredient)
        for (group in aliases) {
            val ingredient = group.firstNotNullOfOrNull(byName::get) ?: continue
            for (name in group) byName.putIfAbsent(name, ingredient)
        }
    }

    private fun put(name: String, ingredient: Ingredient) {
        // "Thymian (frisch)" is also found as "Thymian".
        for (variant in listOf(name, name.replace(Regex("""\(.*?\)"""), " "))) {
            val key = ingredientKey(variant)
            if (key.isNotEmpty()) byName.putIfAbsent(key, ingredient)
        }
    }

    fun add(ingredient: Ingredient) {
        for (name in ingredient.name.values() + ingredient.aliases + ingredient.id) put(name, ingredient)
    }

    /**
     * Exact name first; then without amounts and adjectives ("kleines Bund Thymian", "Bio-Orange"); then the last
     * word, which in German names the food ("Stange Lauch" is Lauch); then simple plural/singular forms.
     */
    fun find(name: String): Ingredient? {
        val key = ingredientKey(name)
        byName[key]?.let { return it }
        val cleaned = key.replace(fillers, " ").replace(Regex("""\s+"""), " ").trim()
        byName[cleaned]?.let { return it }
        val last = cleaned.substringAfterLast(' ').takeIf { it.length >= 3 } ?: return null
        return sequenceOf(last, last.removeSuffix("n"), last.removeSuffix("en"), last.removeSuffix("e"), last + "n", last + "e")
            .firstNotNullOfOrNull { byName[it] }
    }
    fun find(name: LocalizedText): Ingredient? = name.values().firstNotNullOfOrNull(::find)
}

internal data class DraftIngredient(
    val name: LocalizedText,
    val qty: Double,
    val unit: String,
    val note: LocalizedText? = null,
    val allergens: Set<String> = emptySet(),
    /** meat, fish, dairy_egg, none or unknown (to be set in the editor; never counts as vegetarian). */
    val animal: String = ANIMAL_UNKNOWN,
    /** kcal per 100 g; null until known, the recipe then counts as nutrition incomplete. */
    val kcal100: Double? = null,
) {
    fun toUserIngredient(): Ingredient {
        val base = when (unit) {
            "ml", "el", "tl" -> "ml"
            "stk" -> "stk"
            else -> "g"
        }
        val key = name.values().first { it.isNotBlank() }.let(::ingredientKey)
        val id = UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8))
        return Ingredient("user_$id", name, "other", base, pack = Pack(1.0, base),
            kcal100 = kcal100 ?: 0.0, allergens = Allergens.normalize(allergens), animal = animal,
            kcalMissing = kcal100 == null)
    }
}

private fun units(vararg groups: Triple<String, Double, String>) = buildMap {
    for ((unit, factor, names) in groups) names.split('|').forEach { put(it, unit to factor) }
}

private val inputUnits = units(
    Triple("g", 1.0, "g|gram|grams|gramm"),
    Triple("g", 1000.0, "kg|kilogram|kilograms|kilogramm"),
    Triple("g", 28.35, "oz|ounce|ounces"),
    Triple("g", 453.592, "lb|lbs|pound|pounds"),
    Triple("ml", 1.0, "ml|milliliter|milliliters|millilitres"),
    Triple("ml", 10.0, "cl"),
    Triple("ml", 100.0, "dl"),
    Triple("ml", 1000.0, "l|liter|liters|litres"),
    Triple("ml", 240.0, "cup|cups|tasse|tassen"),
    Triple("el", 1.0, "el|essloffel|tablespoon|tablespoons|tbsp|tbs"),
    Triple("tl", 1.0, "tl|teeloffel|teaspoon|teaspoons|tsp"),
    Triple("stk", 1.0, "stk|stuck|piece|pieces"),
    Triple("prise", 1.0, "prise|prisen|pinch|pinches"),
    Triple("bund", 1.0, "bund|bunch|bunches"),
    Triple("dose", 1.0, "dose|dosen|can|cans"),
)
private val fractions = mapOf('¼' to "1/4", '½' to "1/2", '¾' to "3/4", '⅓' to "1/3", '⅔' to "2/3",
    '⅛' to "1/8", '⅜' to "3/8", '⅝' to "5/8", '⅞' to "7/8")
private val quantityPrefix = Regex("""^(\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?)(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?\s*""")
private val firstWord = Regex("""^([\p{L}]+)\.?\s*""")

internal fun parseIngredientLine(line: String, language: String): DraftIngredient? {
    val input = buildString {
        for (char in line) {
            val fraction = fractions[char]
            if (fraction == null) append(char) else append(" $fraction")
        }
    }.trim()
    val prefix = quantityPrefix.find(input)
    val qty = prefix?.groupValues?.get(1)?.split(Regex("""\s+"""))?.sumOf {
        val pieces = it.split('/')
        val value = pieces[0].replace(',', '.').toDoubleOrNull() ?: return null
        if (pieces.size == 1) value else value / (pieces[1].toDoubleOrNull() ?: return null)
    } ?: 1.0
    val rest = input.drop(prefix?.value?.length ?: 0)
    val word = firstWord.find(rest)
    val metric = word?.groupValues?.get(1)?.let { inputUnits[ingredientKey(it)] }
    val unit = metric?.first ?: if (prefix == null) "prise" else "stk"
    val amount = qty * (metric?.second ?: 1.0)
    val nameAndNote = (if (metric == null) rest else rest.drop(checkNotNull(word).value.length))
        .replace(Regex("""^(?:of|von)\s+""", RegexOption.IGNORE_CASE), "")
    val name = nameAndNote.substringBefore(',').substringBefore('(')
        .replace(Regex("""\s+(?:nach Geschmack|to taste|as needed|nach Bedarf)$""", RegexOption.IGNORE_CASE), "").trim()
    if (ingredientKey(name).isBlank() || !amount.isFinite() || amount <= 0.0) return null
    val note = nameAndNote.removePrefix(name).trim().trimStart(',').trim()
    return DraftIngredient(localized(name, language), amount, unit,
        note.takeIf { it.isNotBlank() }?.let { localized(it, language) })
}

internal fun localized(text: String, language: String): LocalizedText = when (language) {
    "de" -> LocalizedText(de = text)
    "ar" -> LocalizedText(ar = text)
    else -> LocalizedText(en = text)
}

private val porkWords = Regex(
    """\b(?:beef|turkey|chicken|lamb|plant[ _-]+based|vegan|pork)[ _-]+(?:bacon|ham|sausages?)\b|لحم\s+(?:ال)?خنزير|carne de porco|[\p{L}\p{M}]+""",
    RegexOption.IGNORE_CASE,
)
private val beef = LocalizedText("Rindfleisch", "beef", "لحم بقري")
private val beefBacon = LocalizedText("Rinderspeck", "beef bacon", "لحم بقري مقدد")
private val turkeyHam = LocalizedText("Putenschinken", "turkey ham", "لحم ديك رومي مدخن")
private val beefSausage = LocalizedText("Rinderwurst", "beef sausage", "نقانق لحم بقر")

internal fun replacePork(text: String, language: String): String {
    if (!NoPork.mentions(text)) return text
    return porkWords.replace(text) { match ->
        val word = match.value
        if (!NoPork.mentions(word)) return@replace word
        val key = ingredientKey(word)
        if (key.contains("gelatin") || key.contains("جيلاتين")) {
            throw AiException(AiFailure.NOT_A_RECIPE, "Das Rezept enthält Gelatine ohne sichere schweinefreie Alternative.")
        }
        val substitute = when {
            listOf("bacon", "speck", "pancetta", "guanciale", "lardons").any(key::contains) -> beefBacon
            listOf("ham", "schinken", "prosciutto", "jambon", "gammon").any(key::contains) -> turkeyHam
            listOf("wurst", "sausage", "salami", "chorizo", "mortadella").any(key::contains) -> beefSausage
            else -> beef
        }
        val replacement = when (language) {
            "de" -> substitute.de
            "ar" -> substitute.ar
            else -> substitute.en
        }
        replacement.replaceFirstChar { if (word.first().isUpperCase()) it.titlecase() else it.toString() }
    }
}
