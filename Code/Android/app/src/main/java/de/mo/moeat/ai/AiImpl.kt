package de.mo.moeat.ai

import android.content.Context
import de.mo.moeat.core.SeedCatalog
import de.mo.moeat.core.avoided
import de.mo.moeat.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Suppress("UNUSED_PARAMETER")
fun createAiServices(context: Context, store: Store, catalog: SeedCatalog): AiServices {
    val gemini = Gemini(store)
    val importer = RecipeImporter(gemini, store, catalog.ingredients)
    val scanner = FridgeScanner(gemini, catalog.ingredients)
    val ideas = RecipeIdea(gemini, importer)
    val images = FoodImages(store)
    return object : AiServices {
        override val hasKey: Boolean get() = gemini.hasKey
        override suspend fun testKey() = gemini.testKey()
        override suspend fun foodImage(title: String) = images.create(title)

        override suspend fun importFromLink(url: String) = withContext(Dispatchers.IO) { importer.fromLink(url) }
        override suspend fun importFromText(text: String) = withContext(Dispatchers.IO) { importer.fromText(text) }
        override suspend fun importFromPhotos(jpegs: List<ByteArray>) = withContext(Dispatchers.IO) { importer.fromPhotos(jpegs) }
        override suspend fun scanFridge(jpegs: List<ByteArray>) = scanner.scan(jpegs)
        override suspend fun recipeIdea(wish: String, mealType: String) = withContext(Dispatchers.IO) {
            store.load().let { ideas.generate(wish, mealType, it.settings, it.avoided) }
        }
    }
}
