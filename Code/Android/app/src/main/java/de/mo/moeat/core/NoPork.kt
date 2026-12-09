package de.mo.moeat.core

import java.text.Normalizer

private val combiningMarks = Regex("\\p{M}+")

/** Za'atar, Za’atar and Zaatar are one search word. */
private val apostrophes = Regex("['’‘`´]")

internal fun foodText(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(combiningMarks, "").replace("ß", "ss")
        .replace(apostrophes, "")

internal fun foodTerms(terms: String): Regex = Regex("(?<![\\p{L}\\p{N}])(?:$terms)(?![\\p{L}\\p{N}])")

internal fun LocalizedText.values(): List<String> = listOf(de, en, ar)

object NoPork {
    // Not Kalbs-: Kalbsleberwurst, Kalbsbratwurst and Kalbsschinken usually contain pork.
    private const val SAFE_ANIMAL = "rinds?|rinder|puten?|truthahn|hahnchen|geflugel|lamm|sucuk"
    private val allowedSubstitute = Regex(
        "(?<![\\p{L}\\p{N}])(?:(?:beef|turkey|chicken|lamb|veggie|plant[ _-]+based|vegan)[ _-]+(?:bacon|ham|sausages?)|" +
            "butterschmalz|ganseschmalz|gaenseschmalz|" +
            "(?:$SAFE_ANIMAL)[ _-]?(?:brust)?(?:speck|schinken|mortadella|salami|bacon)|" +
            "(?:$SAFE_ANIMAL)[ _-]?(?:brat|grill|koch|bruh|mett|knack|leber|salami|fleisch)?wurst(?:chen)?)"
    )
    // Matched inside words, e.g. Schinkenwürfel, Bratwurst, baconbits, بالخنزير.
    private val forbiddenParts = Regex(
        "schinken|speck|schwein|mortadella|leberk(?:a|ae)s|jamon|wurst|sausage|bacon|salami|chorizo|gelatin|" +
            "ka(?:ss|ß)e?ler|hackepeter|spanferkel|eisbein|grieben|schmalz|cabanossi|lyoner|salsiccia|spare[ _-]*ribs|" +
            "بيكون|خنزير|جيلاتين"
    )
    private val forbidden = foodTerms(
        "pork|ham|lard|lardons?|prosciutto|pancetta|gammon|pepperoni|guanciale|porcine|porc|porco|cerdo|" +
            "surfleisch|jambon|lardo|n?duja|coppa|" +
            // Mett as word or compound end (Mettbrötchen, Zwiebelmett), not Limette or Schmetterling.
            "mett(?!age)\\p{L}*|\\p{L}*mett"
    )
    // Gemischtes Hackfleisch is half pork, also when name and note of an ingredient line are split.
    private val mixedMince = Regex(
        "(?<![\\p{L}\\p{N}])hack(?:fleisch\\p{L}*)?(?![\\p{L}\\p{N}])[^.;!?\\n]{0,25}?(?:gemischt|halb[ _-]+(?:und|&)[ _-]+halb)|" +
            "(?:gemischt\\p{L}*|halb[ _-]+(?:und|&)[ _-]+halb)[ _-]+(?:\\p{L}+[ _-]+)?hack|" +
            "mixed[ _-]+(?:minced?|ground)|(?:minced?|ground)[ _-]+meat[ ,(_-]+mixed"
    )

    /** Checks a catalog ingredient's ID and all localized names for pork terms. */
    fun rejects(ingredient: Ingredient): Boolean = (ingredient.name.values() + ingredient.id).any(::mentions)

    /** Checks recipe text, ingredient references and any available linked ingredient names. */
    fun rejects(recipe: Recipe, ingredients: Map<String, Ingredient> = emptyMap()): Boolean =
        (recipe.title.values() + recipe.steps.de + recipe.steps.en + recipe.steps.ar + recipe.id).any(::mentions) ||
            recipe.ingredients.any { part ->
                val names = ingredients[part.id]?.name?.values().orEmpty() + part.id
                val notes = part.note?.values().orEmpty()
                names.any(::mentions) || notes.any(::mentions) ||
                    names.any { name -> notes.any { note -> mentions("$name $note") } } ||
                    ingredients[part.id]?.let(::rejects) == true
            }

    /** True when free text names pork, pork products or gelatine. Allowed substitutes such as Putenschinken pass. */
    fun mentions(text: String): Boolean {
        val rest = foodText(text).replace('_', ' ').replace(allowedSubstitute, " ")
        return forbiddenParts.containsMatchIn(rest) || forbidden.containsMatchIn(rest) || mixedMince.containsMatchIn(rest)
    }
}
