package de.mo.moeat.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double

/**
 * One food of the large food directory (Bundeslebensmittelschlüssel 4.0, Max Rubner-Institut, CC BY 4.0),
 * values per 100 g. Built by Werkzeuge/rezeptdaten/bls-verzeichnis.py into assets/seed/directory.json.
 */
data class DirectoryFood(
    val code: String, val de: String, val en: String, val aisle: String,
    val kcal: Double, val protein: Double, val carbs: Double, val fat: Double,
) {
    val ingredientId: String get() = "bls_" + code.lowercase()

    /** A user ingredient for this food: nutrition from the directory, price unknown until known. */
    fun toIngredient(): Ingredient {
        val drink = aisle == "getraenke"
        return Ingredient(
            id = ingredientId, name = LocalizedText(de, en, ""), aisle = aisle,
            baseUnit = if (drink) "ml" else "g", pack = Pack(if (drink) 1000.0 else 500.0, if (drink) "ml" else "g"),
            priceCents = null, kcal100 = kcal, protein100 = protein, carbs100 = carbs, fat100 = fat,
            animal = when {
                aisle == "fleisch_fisch" -> ANIMAL_UNKNOWN
                // BLS main groups: E = eggs, M = milk and dairy.
                aisle == "milch_eier" || code.startsWith("E") || code.startsWith("M") -> "dairy_egg"
                else -> "none"
            },
        )
    }
}

object Directory {
    /** Parses directory.json and drops anything the pork filter rejects. */
    fun parse(text: String): List<DirectoryFood> = Json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
        val row = element as? JsonArray ?: return@mapNotNull null
        val food = DirectoryFood(
            row[0].jsonPrimitive.content, row[1].jsonPrimitive.content, row[2].jsonPrimitive.content,
            row[3].jsonPrimitive.content, row[4].jsonPrimitive.double, row[5].jsonPrimitive.double,
            row[6].jsonPrimitive.double, row[7].jsonPrimitive.double,
        )
        food.takeUnless { NoPork.mentions(it.de) || NoPork.mentions(it.en) }
    }

    /**
     * Foods whose German or English name contains every word of [query] (case and accents ignored), raw
     * products first, then shorter names. Empty for queries under two letters.
     */
    fun search(foods: List<DirectoryFood>, query: String, limit: Int = 12): List<DirectoryFood> {
        val words = foodText(query).split(' ', '\t').filter { it.isNotBlank() }
        if (words.sumOf { it.length } < 2) return emptyList()
        return foods.asSequence()
            .filter { food -> val text = foodText(food.de + " " + food.en); words.all { it in text } }
            .sortedWith(compareBy<DirectoryFood> { if (foodText(it.de).startsWith(words.first())) 0 else 1 }
                .thenBy { if ("roh" in it.de) 0 else 1 }.thenBy { it.de.length })
            .take(limit).toList()
    }
}
