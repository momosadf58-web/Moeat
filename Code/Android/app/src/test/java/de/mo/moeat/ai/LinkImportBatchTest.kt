package de.mo.moeat.ai

import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.Recipe
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Imports recipe links with the app's own importer (JSON-LD first, Gemini otherwise) and writes the drafts whose
 * ingredients are all in the catalog to MOEAT_IMPORT_OUT. Runs only with GEMINI_KEY and MOEAT_IMPORT_LINKS set.
 */
class LinkImportBatchTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun importLinks() = runBlocking {
        val key = System.getenv("GEMINI_KEY")
        val links = System.getenv("MOEAT_IMPORT_LINKS")?.let(::File)
        assumeTrue(!key.isNullOrBlank() && links?.isFile == true)
        val catalog = SeedLoader.load { File(System.getProperty("moeat.assets"), it).inputStream() }
        val store = Store(folder.newFolder()).apply { saveGeminiKey(key); save(MoeatState()) }
        val importer = RecipeImporter(Gemini(store), store, catalog.ingredients)
        val kept = mutableListOf<Recipe>()
        for (url in links!!.readLines().map { it.trim() }.filter { it.startsWith("http") }) {
            val result = runCatching { importer.fromLink(url) }
            val draft = result.getOrNull()
            val note = when {
                draft == null -> "Fehler ${result.exceptionOrNull()?.message?.take(80)}"
                draft.ingredients.isNotEmpty() -> "unbekannte Zutaten ${draft.ingredients.map { it.name.de }}"
                else -> { kept += draft.recipe.copy(sourceUrl = url); "ok ${draft.recipe.title.de}" }
            }
            println("IMPORT $url -> $note")
            kotlinx.coroutines.delay(5_000)  // free tier: 15 requests per minute
        }
        File(System.getenv("MOEAT_IMPORT_OUT") ?: folder.newFile().path).writeText(Json.encodeToString(kept))
        println("IMPORT fertig: ${kept.size} übernommen")
    }
}
