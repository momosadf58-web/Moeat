package de.mo.moeat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepMinutesTest {
    @Test
    fun findsTheCookingTimeInAllThreeLanguages() {
        assertEquals(15, stepMinutes("Lass die Linsen 15–17 Minuten köcheln."))
        assertEquals(22, stepMinutes("Koche die Linsen 22 Minuten in einem Topf."))
        assertEquals(8, stepMinutes("Bake for 8 minutes until golden."))
        assertEquals(10, stepMinutes("اطبخ العدس 10 دقائق على نار هادئة."))
        assertEquals(5, stepMinutes("Brate alles 5 Min an."))
    }

    @Test
    fun stepsWithoutATimeGiveNull() {
        assertNull(stepMinutes("Würfle die Zwiebel."))
        assertNull(stepMinutes("Heize den Ofen auf 200 Grad vor."))
    }
}
