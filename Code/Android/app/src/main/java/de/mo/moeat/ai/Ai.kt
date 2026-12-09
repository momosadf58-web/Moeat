package de.mo.moeat.ai

import de.mo.moeat.core.Ingredient
import de.mo.moeat.core.Recipe
import kotlinx.serialization.Serializable

/**
 * Vertrag zwischen Oberfläche und KI-/Importschicht.
 * Die UI programmiert nur gegen diese Typen; die Umsetzung liefert `AiServices.create`.
 * [ImportDraft.ingredients] sind die neuen, noch nicht gespeicherten Zutaten des Entwurfs;
 * sie werden erst zusammen mit dem Rezept gespeichert.
 */
@Serializable
data class ImportDraft(
    val recipe: Recipe,
    val warnings: List<String> = emptyList(),
    val ingredients: List<Ingredient> = emptyList(),
)

data class FoundIngredient(val ingredientId: String?, val name: String, val confidence: Double)

enum class AiFailure { NO_KEY, NETWORK, QUOTA, TIMEOUT, INVALID_RESPONSE, NOT_A_RECIPE }

class AiException(val failure: AiFailure, message: String? = null) : Exception(message ?: failure.name)

interface AiServices {
    /** Rezept aus Link (JSON-LD zuerst, sonst Gemini). */
    suspend fun importFromLink(url: String): ImportDraft
    /** Rezept aus eingefügtem oder geteiltem Text (TikTok/Instagram-Beschreibung, Notiz). */
    suspend fun importFromText(text: String): ImportDraft
    /** Rezept aus 1–3 Fotos einer Kochbuchseite (JPEG-Bytes). */
    suspend fun importFromPhotos(jpegs: List<ByteArray>): ImportDraft
    /** Zutaten auf 1–4 Fotos (Kühlschrank/Vorrat), nach Konfidenz sortiert. */
    suspend fun scanFridge(jpegs: List<ByteArray>): List<FoundIngredient>
    /** KI-Rezeptidee für eine Mahlzeitart anhand der aktuellen Einstellungen. */
    suspend fun recipeIdea(wish: String, mealType: String): ImportDraft
    /** Essensfoto von Gemini für ein Gericht ohne Foto (Bytes eines PNG/JPEG) oder null. */
    suspend fun foodImage(title: String): ByteArray? = null
    /** Prüft den gespeicherten Gemini-Schlüssel. */
    suspend fun testKey(): Boolean
    /** Ob ein Schlüssel gespeichert ist (sonst zeigt die UI den Weg ins Profil). */
    val hasKey: Boolean
}
