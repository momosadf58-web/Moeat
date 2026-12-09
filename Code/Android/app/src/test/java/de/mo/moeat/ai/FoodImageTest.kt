package de.mo.moeat.ai

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodImageTest {
    private val png = byteArrayOf(-119, 80, 78, 71, 1, 2, 3)
    private val data = Base64.getEncoder().encodeToString(png)

    @Test
    fun readsTheInlineImageInBothSpellings() {
        assertArrayEquals(png, imageFrom("""{"candidates":[{"content":{"parts":[{"text":"hier"},{"inlineData":{"mimeType":"image/png","data":"$data"}}]}}]}"""))
        assertArrayEquals(png, imageFrom("""{"candidates":[{"content":{"parts":[{"inline_data":{"mime_type":"image/png","data":"$data"}}]}}]}"""))
    }

    @Test
    fun answersWithoutAnImageGiveNull() {
        assertNull(imageFrom("""{"candidates":[{"content":{"parts":[{"text":"kein Bild"}]}}]}"""))
        assertNull(imageFrom("kaputt"))
    }
}
