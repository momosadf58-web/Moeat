package de.mo.moeat.ui

import de.mo.moeat.ai.AiException
import de.mo.moeat.ai.DraftIngredient
import de.mo.moeat.ai.DraftRecipe
import de.mo.moeat.ai.ImportDraft
import de.mo.moeat.ai.parseIngredientLine
import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import de.mo.moeat.data.orphanedPhotos
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Fix3Test {
    @get:Rule val folder = TemporaryFolder()

    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
    private val rice = seed.ingredients.first { it.id == "rice" }
    private val template = seed.recipes.first { it.id == "rice_bowl" }

    @Test
    fun morePorkNamesAndMixedMinceAreRejected() {
        val pork = listOf(
            "Kassler", "Kasseler Nacken", "Leberkäs", "Leberkas", "Leberkase", "Lardo di Colonnata", "Mett",
            "Zwiebelmett", "Mettbrötchen", "Hackepeter", "Spanferkel", "Eisbein", "Grieben", "Griebenschmalz",
            "Cabanossi", "Lyoner", "Salsiccia", "Nduja", "Coppa", "Spareribs", "spare ribs", "Schmalz",
            "Kalbsleberwurst", "Kalbsbratwurst", "Kalbsschinken", "gemischtes Hackfleisch", "Hackfleisch, gemischt",
            "Hack (halb und halb)", "mixed minced meat", "minced meat, mixed",
        )
        val allowed = listOf(
            "Butterschmalz", "Gänseschmalz", "Ghee", "Limette", "Kaffirlimettenblätter", "Schmetterlingsnudeln",
            "Mettage", "drumettes", "Rinderhackfleisch", "Putenbrustschinken", "Truthahnsalami", "Hähnchenwurst",
            "Rindermettwurst", "Lammbratwurst", "Sucuk", "beef bacon", "chicken sausage", "turkey ham",
            "lamb sausage", "vegan sausage", "Hackfleisch mit Zwiebeln", "minced garlic",
        )
        for (text in pork) assertTrue(text, NoPork.mentions(text))
        for (text in allowed) assertFalse(text, NoPork.mentions(text))

        // Name and note of one ingredient line are checked together.
        val mince = rice.copy(id = "own_mince", name = LocalizedText(de = "Hackfleisch", en = "Minced meat"))
        val line = template.copy(id = "mixed", ingredients = listOf(
            RecipeIngredient(mince.id, 500.0, "g", LocalizedText(de = "gemischt"))))
        assertTrue(NoPork.rejects(line, mapOf(mince.id to mince)))
        assertFalse(NoPork.rejects(line.copy(ingredients = listOf(RecipeIngredient(mince.id, 500.0, "g"))), mapOf(mince.id to mince)))
    }

    @Test
    fun importRejectsMixedMinceSplitIntoNameAndNote() {
        val parsed = checkNotNull(parseIngredientLine("500 g Hackfleisch, gemischt", "de"))
        assertEquals("gemischt", parsed.note?.de)
        val draft = DraftRecipe(LocalizedText(de = "Frikadellen"), LocalizedSteps(de = listOf("Braten.")),
            listOf(parsed), servings = 2)
        assertThrows(AiException::class.java) { draft.build(seed.ingredients, "import") }
    }

    @Test
    fun aliasesAndSugarFreeNames() {
        assertEquals(setOf("nuts", "soy", "sesame", "celery", "crustaceans", "molluscs"), Allergens.normalize(listOf(
            "tree nut", "Tree nuts", "soybean", "soybeans", "sesame seed", "Sesame seeds", "celeriac",
            "crustacean shellfish", "shellfish")))
        assertEquals(setOf("crustaceans"), Allergens.normalize(listOf("crustacean shellfish")))
        for (name in listOf("Zuckerfreier Sirup", "sugar-free syrup", "sugar free chocolate", "Zuckermelone",
            "Ungesüßte Kondensmilch", "unsweetened chocolate", "Kakao ungesüßt")) {
            assertFalse(name, SugarFree.addedTo(rice.copy(id = "x", name = LocalizedText(de = name))))
        }
        assertTrue(SugarFree.addedTo(rice.copy(id = "x", name = LocalizedText(de = "Zuckersirup"))))
        assertFalse(SugarFree.addedTo(rice.copy(id = "sugar_free_syrup",
            name = LocalizedText("Zuckerfreier Sirup", "Sugar-free syrup", "شراب خالٍ من السكر"))))
    }

    @Test
    fun unknownImportedIngredientsNeedATypeAndStayOutOfVegetarianPlans() {
        val parsed = checkNotNull(parseIngredientLine("100 g Wunderkraut", "de"))
        val own = parsed.toUserIngredient()
        assertEquals(ANIMAL_UNKNOWN, own.animal)
        assertTrue(own.kcalMissing)
        val (draft, added) = DraftRecipe(LocalizedText(de = "Kräuterreis"), LocalizedSteps(de = listOf("Kochen.")),
            listOf(parsed), servings = 1).build(seed.ingredients, "import")
        assertTrue(draft.warnings.any { it.contains("Art unbekannt") })

        val recipe = template.copy(id = "herb", mealTypes = setOf("dinner"),
            ingredients = listOf(RecipeIngredient(own.id, 100.0, "g")))
        fun eligible(diet: Diet) = Moeat(seed.copy(recipes = listOf(recipe)),
            MoeatState(settings = Settings(diet = diet), userIngredients = added)).filterRecipes().map { it.id }
        assertEquals(emptyList<String>(), eligible(Diet.VEGETARIAN))
        assertEquals(emptyList<String>(), eligible(Diet.VEGAN))
        assertEquals(emptyList<String>(), eligible(Diet.PESCETARIAN))
        assertEquals(listOf("herb"), eligible(Diet.ALL))
    }

    @Test
    fun draftIngredientsOnlyJoinTheirOwnRecipeAndNeverOverwriteStoredOnes() {
        val stored = DraftIngredient(LocalizedText(de = "Wunderkraut"), 1.0, "g", kcal100 = 50.0, animal = "none").toUserIngredient()
        val fromDraft = stored.copy(kcal100 = 0.0, kcalMissing = true, animal = ANIMAL_UNKNOWN)
        val fresh = DraftIngredient(LocalizedText(de = "Neukraut"), 1.0, "g").toUserIngredient()
        val recipe = template.copy(id = "r1", ingredients = listOf(RecipeIngredient(stored.id, 1.0, "g"), RecipeIngredient(fresh.id, 1.0, "g")))
        val known = seed.ingredients.associateBy { it.id } + (stored.id to stored)
        val draft = ImportDraft(recipe, ingredients = listOf(fromDraft, fresh))

        assertEquals(listOf(fresh), ingredientsToSave(recipe, emptyList(), draft, known, listOf(stored)))
        assertEquals(emptyList<Ingredient>(), ingredientsToSave(recipe, emptyList(), draft.copy(recipe = recipe.copy(id = "other")), known, listOf(stored)))
        val edited = stored.copy(kcal100 = 80.0)
        assertEquals(listOf(edited, fresh), ingredientsToSave(recipe, listOf(edited), draft, known, listOf(stored)))
        // The editor also hands back the draft's copy of a stored ingredient; it must not overwrite it.
        assertEquals(listOf(fresh), ingredientsToSave(recipe, listOf(fromDraft, fresh), draft, known, listOf(stored)))
        // An unchanged stored ingredient or a seed ingredient from the editor is not saved again.
        assertEquals(emptyList<Ingredient>(), ingredientsToSave(recipe.copy(ingredients = recipe.ingredients.take(1)),
            listOf(stored, rice), null, known, listOf(stored)))
    }

    @Test
    fun photosAreOnlyCleanedAfterLoadingTheMainFileWithPhotoReferences() {
        val dir = folder.newFolder()
        val photos = File(dir, "photos").apply { mkdirs() }
        val kept = File(photos, "kept.jpg").apply { writeText("a") }
        val orphan = File(photos, "orphan.jpg").apply { writeText("b") }
        val state = MoeatState(recipePhotos = mapOf("r1" to "photos/kept.jpg"))
        val store = Store(dir)

        assertEquals(Store.Source.EMPTY, store.loadWithSource().second)
        store.save(state)
        assertEquals(Store.Source.MAIN, store.loadWithSource().second)
        store.save(state.copy(pantry = setOf("rice")))
        File(dir, "moeat.json").writeText("{kaputt")
        val (fromBackup, source) = Store(dir).loadWithSource()
        assertEquals(Store.Source.BACKUP, source)

        assertEquals(emptyList<File>(), orphanedPhotos(dir, fromBackup, source))
        assertEquals(emptyList<File>(), orphanedPhotos(dir, MoeatState(), Store.Source.EMPTY))
        assertEquals(emptyList<File>(), orphanedPhotos(dir, MoeatState(), Store.Source.MAIN))
        assertEquals(listOf(orphan.canonicalPath), orphanedPhotos(dir, state, Store.Source.MAIN).map { it.canonicalPath })
        assertTrue(kept.exists())
    }
}
