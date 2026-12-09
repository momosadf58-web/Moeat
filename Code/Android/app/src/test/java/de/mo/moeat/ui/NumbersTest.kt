package de.mo.moeat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NumbersTest {
    @Test fun parsesLatinArabicAndPersianInput() {
        assertEquals(12.5, decimal("12,5")!!, 0.0)
        assertEquals(12.5, decimal(" 12.5 ")!!, 0.0)
        assertEquals(12.5, decimal("١٢٫٥")!!, 0.0)
        assertEquals(1234.5, decimal("١٬٢٣٤٫٥")!!, 0.0)
        assertEquals(125.0, decimal("١٢٬٥")!!, 0.0)
        assertEquals(3.25, decimal("۳,۲۵")!!, 0.0)
        assertEquals(40, whole("٤٠"))
        assertNull(decimal("abc"))
        assertNull(decimal("1e999"))
    }
}
