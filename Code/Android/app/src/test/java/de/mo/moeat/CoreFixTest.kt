package de.mo.moeat

import de.mo.moeat.ai.DraftIngredient
import de.mo.moeat.ai.DraftRecipe
import de.mo.moeat.ai.parseAiRecipe
import de.mo.moeat.ai.replacePork
import de.mo.moeat.core.*
import de.mo.moeat.data.SeedLoader
import de.mo.moeat.data.Store
import java.io.File
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreFixTest {
    @get:Rule val folder = TemporaryFolder()

    private val seed = SeedLoader.load { checkNotNull(javaClass.getResourceAsStream("/$it")) }
    private val monday = LocalDate.parse("2026-11-23")
    private val rice = seed.ingredients.first { it.id == "rice" }
    private val template = seed.recipes.first { it.id == "rice_bowl" }

    @Test
    fun porkIsFoundInsideWordsWhileNamedSubstitutesPass() {
        val pork = listOf(
            "Schinkenwürfel", "Bauchspeck", "Schweinsbraten", "Schweinefilet", "Mortadella", "Leberkäse", "Leberkaese",
            "Jamón serrano", "Bratwürste", "Wiener Würstchen", "Currywurst", "pork sausage", "Sausages", "Salamipizza",
            "baconbits", "Blattgelatine", "بيكون", "لحم خنزير", "بالخنزير", "carne de porco", "smoked_ham",
        )
        val allowed = listOf(
            "Putenschinken", "Rinderspeck", "Hähnchenbrustschinken", "Rinderbratwurst", "Geflügelwürstchen",
            "Lammwurst", "Sucuk-Wurst", "Putensalami", "Rinder-Mortadella", "beef sausage", "chicken sausages",
            "turkey bacon", "beef_sausage", "Hamburger", "Speiseöl", "Champignons", "نقانق لحم بقر",
        )
        for (text in pork) {
            assertTrue(text, NoPork.mentions(text))
            assertTrue(text, NoPork.rejects(rice.copy(id = "x", name = LocalizedText(de = text))))
        }
        for (text in allowed) {
            assertFalse(text, NoPork.mentions(text))
            assertFalse(text, NoPork.rejects(rice.copy(id = "x", name = LocalizedText(de = text))))
        }
        assertEquals("Rinderwurst grillen, chicken sausage bleibt.",
            replacePork("Bratwurst grillen, chicken sausage bleibt.", "de"))
    }

    @Test
    fun sugarFreeCatchesSweetsAndKeepsLookalikes() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val bundled = json.decodeFromString<List<Ingredient>>(
            File(System.getProperty("moeat.assets"), "seed/ingredients.json").readText(),
        ).associateBy { it.id }
        val sweet = listOf(
            "sweet_chilli_sauce", "digestive_biscuit", "oreo_cookie", "mirin", "sweet_sherry", "sugar_syrup",
            "pomegranate_molasses", "sweetened_condensed_milk", "dark_chocolate", "white_chocolate",
            "apricot_jam", "sorrel_jam", "thai_chilli_jam", "honey", "meringue_nest", "turkish_delight",
            "dried_cranberry", "brown_sugar", "icing_sugar", "vanilla_sugar", "palm_sugar",
        )
        val plain = listOf(
            "sugar_snap_pea", "sweetcorn", "sweet_potato", "evaporated_milk", "paprika", "cocoa", "dry_sherry",
            "sherry_vinegar", "sweet_smoked_paprika", "rice", "flour", "pitted_date",
        )
        for (id in sweet) assertTrue(id, SugarFree.addedTo(bundled.getValue(id)))
        for (id in plain) assertFalse(id, SugarFree.addedTo(bundled.getValue(id)))
        for (name in listOf("Zuckerrübensirup", "Nutella", "Butterkekse", "Chocolate cookies", "Golden syrup", "Süße Chilisauce")) {
            assertTrue(name, SugarFree.addedTo(rice.copy(id = "x", name = LocalizedText(de = name))))
        }
    }

    @Test
    fun allergyKeysAreUnifiedInStoreFilterAndImport() {
        assertEquals(setOf("eggs", "peanuts", "crustaceans", "molluscs", "nuts", "gluten"),
            Allergens.normalize(listOf("egg", "peanut", "shellfish", "tree_nuts", "Gluten", "unknown")))
        assertEquals(14, Allergens.all.size)

        val store = Store(folder.newFolder())
        store.save(MoeatState(settings = Settings(allergies = setOf("egg", "shellfish"))))
        assertEquals(setOf("eggs", "crustaceans", "molluscs"), store.load().settings.allergies)

        val eggs = rice.copy(id = "egg_test", allergens = setOf("eggs"))
        val recipe = template.copy(id = "with_egg", ingredients = listOf(RecipeIngredient(eggs.id, 1.0, "g")))
        val catalog = seed.copy(ingredients = seed.ingredients + eggs, recipes = listOf(recipe))
        assertTrue(Moeat(catalog, MoeatState(settings = Settings(allergies = setOf("egg")))).filterRecipes().isEmpty())

        val ai = Json.parseToJsonElement("""{"isRecipe":true,"title":{"de":"Reis","en":"Rice","ar":"أرز"},"servings":1,
            "prepMin":1,"cookMin":1,"ingredients":[{"name":{"de":"Reis","en":"Rice","ar":"أرز"},"qty":100,"unit":"g",
            "animal":"none","allergens":["egg","Shellfish","wheat"]}],"steps":{"de":["a"],"en":["a"],"ar":["a"]},
            "nutrition":{"kcal":300,"protein":5,"carbs":60,"fat":1}}""")
        assertEquals(setOf("eggs", "crustaceans", "molluscs", "gluten"), parseAiRecipe(ai).ingredients.single().allergens)
    }

    @Test
    fun brokenUserDataIsDroppedAndCountedNotFatal() {
        val goodIngredient = rice.copy(id = "own_rice", name = LocalizedText(de = "Mein Reis"))
        val noPack = rice.copy(id = "no_pack", pack = Pack(0.0, "g"))
        val badUnit = rice.copy(id = "bad_unit", pack = Pack(1.0, "cup"))
        val good = template.copy(id = "good", ingredients = listOf(RecipeIngredient("own_rice", 100.0, "g")))
        val noTitle = good.copy(id = "no_title", title = LocalizedText())
        val cup = good.copy(id = "cup", ingredients = listOf(RecipeIngredient("rice", 1.0, "cup")))
        val missing = good.copy(id = "missing", ingredients = listOf(RecipeIngredient("nowhere", 1.0, "g")))
        val week = WeekPlan(monday.toString(), listOf(Slot(0, "dinner", "cup", 1), Slot(1, "dinner", "good", 1)))
        val state = MoeatState(userIngredients = listOf(goodIngredient, noPack, badUnit),
            userRecipes = listOf(good, noTitle, cup, missing), weeks = mapOf(week.weekStart to week))

        val (checked, kept, dropped) = checkState(state, seed.ingredients.mapTo(hashSetOf()) { it.id })
        assertEquals(2, kept)
        assertEquals(5, dropped)
        assertEquals(listOf("good"), checked.userRecipes.map { it.id })
        assertEquals(listOf("good"), checked.weeks.getValue(week.weekStart).slots.map { it.recipeId })

        // The planner never crashes on the unchecked state either.
        val service = Moeat(seed, state)
        assertTrue(service.planWeek(monday).slots.isNotEmpty())
        assertTrue(service.filterRecipes().none { it.id in setOf("no_title", "cup", "missing") })
    }

    @Test
    fun backupIsWrittenOnlyOnTheFirstSaveOfASession() {
        val directory = folder.newFolder()
        Store(directory).save(MoeatState(foodMarks = stocked("rice")))
        val store = Store(directory)
        store.save(MoeatState(foodMarks = stocked("salt")))
        store.save(MoeatState(foodMarks = stocked("oil")))
        val backup = directory.resolve("moeat.bak.json")
        assertTrue(backup.readText().contains("rice"))
        assertFalse(backup.readText().contains("salt"))
        assertEquals(setOf("oil"), store.load().stockIds)
    }

    @Test
    fun startOverSetsBothUnreadableFilesAside() {
        val directory = folder.newFolder()
        directory.resolve("moeat.json").writeText("{kaputt")
        directory.resolve("moeat.bak.json").writeText("{auch kaputt")
        val store = Store(directory)
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        store.startOver()
        assertEquals(MoeatState(), store.load())
        val aside = directory.listFiles().orEmpty().map { it.name }.filter { ".kaputt-" in it }
        assertEquals(2, aside.size)
        assertTrue(aside.any { it.startsWith("moeat.json.kaputt-") })
    }

    @Test
    fun budgetStatusUsesTheWeeksOwnBudget() {
        val settings = Settings(budgetCents = 10_000)
        assertEquals(BudgetStatus.onBudget, weekBudgetStatus(9_000, null, settings))
        assertEquals(BudgetStatus.over, weekBudgetStatus(9_000, WeekPlan("2026-11-23", budgetCents = 5_000), settings))
        assertEquals(BudgetStatus.roomToSpare, weekBudgetStatus(4_000, WeekPlan("2026-11-23", budgetCents = 5_000), settings))
        assertEquals(BudgetStatus.tight, Moeat(seed, MoeatState(settings = settings))
            .budgetStatus(5_200, WeekPlan("2026-11-23", budgetCents = 5_000)))
    }

    @Test
    fun damagedPrimaryIsKeptAsideBeforeSaving() {
        val directory = folder.newFolder()
        val store = Store(directory)
        directory.resolve("moeat.json").writeText("{kaputt")
        store.save(MoeatState(foodMarks = stocked("rice")))
        val aside = directory.listFiles().orEmpty().single { it.name.startsWith("moeat.json.kaputt-") }
        assertEquals("{kaputt", aside.readText())
        assertEquals(setOf("rice"), store.load().stockIds)
    }

    @Test
    fun missingKcalMarksRecipeIncompleteAndKeepsItOutOfCaloriePlans() {
        val unknown = DraftIngredient(LocalizedText(de = "Wunderkraut"), 50.0, "g")
        assertTrue(unknown.toUserIngredient().kcalMissing)
        val known = unknown.copy(kcal100 = 120.0).toUserIngredient()
        assertFalse(known.kcalMissing)
        assertEquals(120.0, known.kcal100, 0.0)

        val (draft, added) = DraftRecipe(LocalizedText(de = "Kräuterreis"), LocalizedSteps(de = listOf("Kochen.")),
            listOf(DraftIngredient(LocalizedText(de = "Reis"), 100.0, "g"), unknown), servings = 1)
            .build(seed.ingredients, "import")
        assertTrue(draft.recipe.nutritionIncomplete)
        assertTrue(draft.warnings.any { it.startsWith("Nährwerte unvollständig") })
        assertNull(estimateNutrition(draft.recipe, (seed.ingredients + added).associateBy { it.id }))

        val incomplete = template.copy(id = "incomplete", mealTypes = setOf("dinner"), nutrition = Nutrition())
        val catalog = seed.copy(recipes = listOf(incomplete))
        val settings = Settings(cookDays = setOf(0), mealTypes = setOf("dinner"))
        val withGoal = Moeat(catalog, MoeatState(settings = settings))
        assertTrue(withGoal.planWeek(monday).slots.isEmpty())
        assertEquals(listOf("incomplete"), withGoal.filterRecipes("dinner").map { it.id })
        val noGoal = Moeat(catalog, MoeatState(settings = settings.copy(nutritionGoal = null)))
        assertEquals(listOf("incomplete"), noGoal.planWeek(monday).slots.map { it.recipeId })
    }
}
