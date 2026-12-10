package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelArtTest {

    private val designs = listOf("sunset", "city", "moon", "tape", "tv", "globe")

    @Test
    fun everyDesignFillsTheGridWithInk() {
        for (kind in designs) {
            val cells = PixelArt.draw(kind, 0)
            assertEquals(PixelArt.W * PixelArt.H, cells.size)
            val ink = cells.count { it.toInt() == 1 }
            assertTrue("$kind draws too little ink: $ink", ink > 80)
            assertTrue("$kind only uses 0, 1 and 2", cells.all { it in 0..2 })
        }
    }

    @Test
    fun plainDrawsNothing() {
        assertTrue(PixelArt.draw("plain", 0).all { it.toInt() == 0 })
    }

    @Test
    fun drawingIsPureAndFramesDiffer() {
        for (kind in designs) {
            assertTrue(kind, PixelArt.draw(kind, 5).contentEquals(PixelArt.draw(kind, 5)))
        }
        assertTrue(!PixelArt.draw("tape", 0).contentEquals(PixelArt.draw("tape", 3)))
    }

    /** Prints each design as text (# ink, . dim) for a quick look in the test log. */
    @Test
    fun printDesigns() {
        for (kind in designs) {
            val cells = PixelArt.draw(kind, 0)
            val sb = StringBuilder("== $kind\n")
            for (y in 0 until PixelArt.H) {
                for (x in 0 until PixelArt.W) sb.append(
                    when (cells[y * PixelArt.W + x].toInt()) { 1 -> '#'; 2 -> '.'; else -> ' ' }
                )
                sb.append('\n')
            }
            println(sb)
        }
    }
}
