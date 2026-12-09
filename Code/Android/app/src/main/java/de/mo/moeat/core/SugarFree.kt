package de.mo.moeat.core

internal object SugarFree {
    // Names that only sound sweet: sugar snap peas, sweetcorn, honeydew melon, unsweetened evaporated milk.
    private val notAdded = Regex(
        "zuckerschoten?|zuckererbsen?|zuckermais|zuckerhut\\p{L}*|zuckermelonen?|sugar[ _-]+snap|" +
            "kondensmilch[ _(-]*ungesu(?:ss|ß)t"
    )
    // Matched inside words, e.g. Rohrzucker, Granatapfelsirup, Zartbitterschokolade, Butterkekse.
    private val sweetParts = Regex(
        "zucker|sirup|syrup|schokolade|chocolate|konfiture|marmelade|karamell|caramel|keks|biscuit|cookie|" +
            "kondensmilch|condensed[ _-]+milk|nutella|oreo|baiser|meringue|marzipan|" +
            "شوكولات|كراميل|بسكويت|مربى"
    )
    private val sweetWords = foodTerms(
        "sugars?|honig|honey|melasse|molasses|jams?|ketchup|sweeteners?|su(?:ss|ß)stoff|" +
            "dextrose|glucose|fructose|agavendicksaft|mirin|lokum|turkish[ _-]+delight|" +
            "sweet[ _-]+chill?i|su(?:ss|ß)e[ _-]+chil\\p{L}*|sweet[ _-]+sherry|su(?:ss|ß)er[ _-]+sherry|" +
            "su(?:ss|ß)saure[ _-]+so(?:ss|ß)e|teriyaki|hoisin|barbecue[ _-]+sauce|bbq[ _-]+sauce|" +
            "getrocknete[ _-]+cranberrys?|dried[ _-]+cranberr(?:y|ies)|" +
            "سكر|السكر|عسل|العسل|دبس|كاتشب|ميرين|راحة[ _-]+الحلقوم"
    )

    // An ingredient with any name saying unsweetened or sugar-free passes as a whole.
    private val unsweetened = Regex("zuckerfrei|sugar[ _-]*free|ungesu(?:ss|ß)t|unsweetened|خال[يٍ]? من السكر|بدون سكر|غير محل[ىا]")

    fun addedTo(ingredient: Ingredient): Boolean {
        val texts = (ingredient.name.values() + ingredient.id).map { foodText(it).replace('_', ' ') }
        if (texts.any(unsweetened::containsMatchIn)) return false
        return texts.map { it.replace(notAdded, " ") }.any { sweetParts.containsMatchIn(it) || sweetWords.containsMatchIn(it) }
    }
}
