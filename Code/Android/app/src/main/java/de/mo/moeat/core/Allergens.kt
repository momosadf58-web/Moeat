package de.mo.moeat.core

/** The 14 EU allergen keys used by the seed, the filter and imports. */
object Allergens {
    val all = listOf(
        "gluten", "crustaceans", "eggs", "fish", "peanuts", "soy", "milk",
        "nuts", "celery", "mustard", "sesame", "sulphites", "lupin", "molluscs",
    )
    private val aliases = mapOf(
        "egg" to listOf("eggs"), "peanut" to listOf("peanuts"), "nut" to listOf("nuts"), "tree_nuts" to listOf("nuts"),
        "shellfish" to listOf("crustaceans", "molluscs"), "crustacean" to listOf("crustaceans"),
        "mollusc" to listOf("molluscs"), "mollusk" to listOf("molluscs"), "mollusks" to listOf("molluscs"),
        "soya" to listOf("soy"), "dairy" to listOf("milk"), "lactose" to listOf("milk"), "wheat" to listOf("gluten"),
        "sulphite" to listOf("sulphites"), "sulfite" to listOf("sulphites"), "sulfites" to listOf("sulphites"),
        "lupine" to listOf("lupin"), "tree_nut" to listOf("nuts"),
        "soybean" to listOf("soy"), "soybeans" to listOf("soy"), "sesame_seed" to listOf("sesame"),
        "sesame_seeds" to listOf("sesame"), "celeriac" to listOf("celery"),
        "crustacean_shellfish" to listOf("crustaceans"),
    )
    private val separators = Regex("[ -]+")

    /** Maps old or English variants (egg, peanut, shellfish …) to [all] and drops unknown keys. */
    fun normalize(keys: Collection<String>): Set<String> = keys.flatMapTo(linkedSetOf()) { key ->
        val clean = key.trim().lowercase().replace(separators, "_")
        if (clean in all) listOf(clean) else aliases[clean].orEmpty()
    }
}
