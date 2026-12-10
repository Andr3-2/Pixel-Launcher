package app.olauncher.helper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelMaskTest {

    private val clear = 0x00000000
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    /** An (n*4)² image where block (bx, by) gets colour [colour] (bx, by). */
    private fun image(n: Int, colour: (Int, Int) -> Int): IntArray {
        val size = n * PixelMask.SAMPLE
        return IntArray(size * size) { i -> colour((i % size) / PixelMask.SAMPLE, (i / size) / PixelMask.SAMPLE) }
    }

    private fun render(mask: BooleanArray, n: Int) =
        (0 until n).joinToString("\n") { y -> (0 until n).joinToString("") { x -> if (mask[y * n + x]) "#" else "." } }

    @Test
    fun transparentIconHasNoPixels() {
        val mask = PixelMask.mask(image(8) { _, _ -> clear }, 8)
        assertTrue(mask.none { it })
    }

    @Test
    fun silhouetteFollowsAlpha() {
        // A plus sign on a transparent background
        val n = 8
        val mask = PixelMask.mask(image(n) { x, y -> if (x == 3 || y == 3) black else clear }, n)
        val expected = BooleanArray(n * n) { (it % n) == 3 || (it / n) == 3 }
        assertArrayEquals(expected, mask)
    }

    @Test
    fun faintAlphaIsDropped() {
        // Soft shadow at alpha 80: under the 100 threshold
        val shadow = 0x50000000
        val mask = PixelMask.mask(image(8) { x, _ -> if (x < 4) black else shadow }, 8)
        assertEquals(8 * 4, mask.count { it })
    }

    @Test
    fun opaquePlateUsesTheMinorityBrightness() {
        // White plate covering everything, with a small black square figure in the middle
        val n = 8
        val mask = PixelMask.mask(image(n) { x, y -> if (x in 3..4 && y in 3..4) black else white }, n)
        println(render(mask, n))
        val expected = BooleanArray(n * n) { (it % n) in 3..4 && (it / n) in 3..4 }
        assertArrayEquals(expected, mask)
    }

    @Test
    fun flatOpaquePlateStaysFull() {
        val mask = PixelMask.mask(image(8) { _, _ -> white }, 8)
        assertTrue(mask.all { it })
    }
}
