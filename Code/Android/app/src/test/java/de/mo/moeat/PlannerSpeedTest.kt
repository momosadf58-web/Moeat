package de.mo.moeat

import de.mo.moeat.core.Moeat
import de.mo.moeat.core.MoeatState
import de.mo.moeat.core.Settings
import de.mo.moeat.data.SeedLoader
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Test

/** Planning the real seed (1 person, 4 meals, 7 days, 1,800 kcal, 70 €) must stay well under a second on the host. */
class PlannerSpeedTest {
    private val assets = File(System.getProperty("moeat.assets"))

    @Test
    fun realSeedWeekPlansQuickly() {
        val catalog = SeedLoader.load { File(assets, it).inputStream() }
        val state = MoeatState(settings = Settings())
        val monday = LocalDate.of(2026, 11, 23)
        Moeat(catalog, state).planWeek(monday) // warm-up (class loading, JIT)
        val runs = 3
        val started = System.nanoTime()
        repeat(runs) { Moeat(catalog, state).planWeek(monday.plusWeeks(it.toLong())) }
        val millis = (System.nanoTime() - started) / 1_000_000 / runs
        println("PlannerSpeedTest: $millis ms per week")
        assertTrue("Planen dauert $millis ms", millis < 1000)
    }
}
