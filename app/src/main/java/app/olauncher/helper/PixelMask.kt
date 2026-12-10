package app.olauncher.helper

/**
 * Turns an icon rendered at (n * sample)² ARGB pixels into an n × n on/off mask.
 * Pure Kotlin so it can be unit tested.
 *
 * 1. Average each sample × sample block's alpha; a block is "on" when the average is over 100.
 * 2. If that covers most of the grid (an icon drawn on its own opaque plate), the silhouette says
 *    nothing, so switch to brightness: blocks on the minority side of the mean brightness are "on".
 */
object PixelMask {
    const val SAMPLE = 4
    private const val ALPHA_ON = 100
    private const val PLATE_COVERAGE = 0.8f

    fun mask(argb: IntArray, n: Int, sample: Int = SAMPLE): BooleanArray {
        val size = n * sample
        require(argb.size == size * size) { "expected ${size * size} pixels, got ${argb.size}" }
        val alpha = IntArray(n * n)
        val luma = FloatArray(n * n)
        for (by in 0 until n) for (bx in 0 until n) {
            var a = 0
            var l = 0f
            for (y in by * sample until (by + 1) * sample) for (x in bx * sample until (bx + 1) * sample) {
                val c = argb[y * size + x]
                val ca = c ushr 24
                a += ca
                l += luminance(c) * ca
            }
            val b = by * n + bx
            alpha[b] = a / (sample * sample)
            luma[b] = if (a > 0) l / a else 0f
        }

        val on = BooleanArray(n * n) { alpha[it] > ALPHA_ON }
        val covered = on.count { it }
        if (covered < n * n * PLATE_COVERAGE) return on

        // Opaque plate: pick out the figure by brightness instead
        val mean = on.indices.filter { on[it] }.map { luma[it] }.average().toFloat()
        val dark = BooleanArray(n * n) { on[it] && luma[it] < mean - 0.04f }
        val light = BooleanArray(n * n) { on[it] && luma[it] > mean + 0.04f }
        val darkCount = dark.count { it }
        val lightCount = light.count { it }
        if (darkCount == 0 && lightCount == 0) return on // flat colour: keep the plate
        return if (darkCount in 1..lightCount || lightCount == 0) dark else light
    }

    /** Relative brightness 0..1 of an ARGB colour, ignoring alpha. */
    fun luminance(c: Int): Float {
        val r = (c shr 16 and 0xFF) / 255f
        val g = (c shr 8 and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}
