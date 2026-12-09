package de.mo.moeat.core

/** Search words without case and accents; every word must match. */
fun searchTerms(query: String): List<String> = foodText(query).split(' ', '\t', '\n').filter { it.isNotBlank() }

/** All names of an ingredient (German, English, Arabic and everyday aliases) for searching. */
fun Ingredient.searchText(): String =
    foodText((listOf(name.de, name.en, name.ar) + aliases).joinToString(" | "))

/** True when every word of [query] appears in one of the ingredient's names; an empty query matches all. */
fun Ingredient.matches(query: String): Boolean {
    val words = searchTerms(query)
    if (words.isEmpty()) return true
    val text = searchText()
    return words.all { it in text }
}
