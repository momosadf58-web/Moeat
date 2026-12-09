package de.mo.moeat.data

import de.mo.moeat.core.Ingredient
import de.mo.moeat.core.Market
import de.mo.moeat.core.NoPork
import de.mo.moeat.core.Recipe
import de.mo.moeat.core.SeedCatalog
import java.io.InputStream
import kotlinx.serialization.json.Json

object SeedLoader {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Loads the three bundled catalogs through an asset opener such as AssetManager::open. */
    fun load(openAsset: (String) -> InputStream): SeedCatalog {
        fun asset(file: String): String = openAsset("seed/$file.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val ingredients = json.decodeFromString<List<Ingredient>>(asset("ingredients"))
        val ingredientsById = ingredients.associateBy { it.id }
        return SeedCatalog(
            ingredients.filterNot(NoPork::rejects),
            json.decodeFromString<List<Recipe>>(asset("recipes")).filterNot { NoPork.rejects(it, ingredientsById) },
            json.decodeFromString<List<Market>>(asset("stores")),
        )
    }
}
