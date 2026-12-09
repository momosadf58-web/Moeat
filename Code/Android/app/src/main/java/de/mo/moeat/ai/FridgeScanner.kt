package de.mo.moeat.ai

import de.mo.moeat.core.Ingredient
import de.mo.moeat.core.NoPork
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.doubleOrNull

internal class FridgeScanner(private val gemini: Gemini, seed: List<Ingredient>) {
    private val ingredients = IngredientIndex(seed)

    suspend fun scan(photos: List<ByteArray>): List<FoundIngredient> {
        if (photos.size !in 1..4) {
            throw AiException(AiFailure.INVALID_RESPONSE, "Wähle ein bis vier Fotos vom Kühlschrank oder Vorrat.")
        }
        val response = gemini.generate(
            "Erkenne sichtbare Lebensmittel auf allen Fotos. Gib je Lebensmittel den deutschen Namen " +
                "ohne Marke und confidence als Zahl von 0 bis 1 an. Lass bloß vermutete Zutaten und Schweineprodukte weg.",
            arraySchema(objectSchema("name" to schema("STRING"), "confidence" to schema("NUMBER"))), photos,
        )
        return parseFridgeResponse(response, ingredients)
    }
}

internal fun parseFridgeResponse(json: JsonElement, ingredients: IngredientIndex): List<FoundIngredient> {
    val entries = json.array() ?: throw invalidResponse()
    return entries.mapNotNull { item ->
        val entry = item.obj() ?: throw invalidResponse()
        val name = entry.text("name").ifBlank { entry.text("name_de") }
        val confidence = entry["confidence"]?.primitive()?.doubleOrNull
            ?.takeIf { it in 0.0..1.0 } ?: throw invalidResponse()
        if (ingredientKey(name).isBlank()) throw invalidResponse()
        if (NoPork.mentions(name)) null else FoundIngredient(ingredients.find(name)?.id, name, confidence)
    }.sortedByDescending { it.confidence }.distinctBy { it.ingredientId ?: ingredientKey(it.name) }
}
