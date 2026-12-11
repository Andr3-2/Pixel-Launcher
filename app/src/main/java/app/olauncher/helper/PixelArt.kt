package app.olauncher.helper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lock-screen pixel art, ported from the design prototype's drawArt.
 * Each design is a 64 x 56 grid in two layers: 1 = full ink, 2 = dim ink (40%).
 * [draw] is a pure function of (kind, frame), so the same code can animate later.
 */
object PixelArt {
    const val W = 64
    const val H = 56
    private const val DIM_ALPHA = 0x66 // 40%

    private class Grid {
        val a = ByteArray(W * H)

        fun set(x: Double, y: Double, v: Int = 1) {
            val xi = x.roundJs()
            val yi = y.roundJs()
            if (xi < 0 || yi < 0 || xi >= W || yi >= H) return
            val i = yi * W + xi
            if (v == 1 || a[i].toInt() == 0) a[i] = v.toByte()
        }

        fun set(x: Int, y: Int, v: Int = 1) = set(x.toDouble(), y.toDouble(), v)

        fun line(x0: Double, y0: Double, x1: Double, y1: Double, v: Int = 1) {
            val n = max(max(abs(x1 - x0), abs(y1 - y0)), 1.0)
            var i = 0
            while (i <= n) {
                set(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, v)
                i++
            }
        }

        fun line(x0: Number, y0: Number, x1: Number, y1: Number, v: Int = 1) =
            line(x0.toDouble(), y0.toDouble(), x1.toDouble(), y1.toDouble(), v)

        fun rect(x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 1) {
            line(x0, y0, x1, y0, v); line(x0, y1, x1, y1, v)
            line(x0, y0, x0, y1, v); line(x1, y0, x1, y1, v)
        }

        fun ring(cx: Double, cy: Double, r: Double, v: Int = 1) {
            var a = 0
            while (a < 360) {
                set(cx + r * cos(a * PI / 180), cy + r * sin(a * PI / 180), v)
                a += 3
            }
        }
    }

    // JavaScript's Math.round (halves round up), so the art matches the prototype pixel for pixel
    private fun Double.roundJs(): Int = floor(this + 0.5).toInt()

    private fun hash(x: Double, y: Double, z: Double): Double {
        val n = sin(x * 12.9898 + y * 78.233 + z * 37.719) * 43758.5453
        return n - floor(n)
    }

    private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    private class Tower(val x: Int, val w: Int, val h: Int, val ant: Boolean)
    private class Star(val x: Int, val y: Int, val p: Int)

    // Fixed skyline and stars, seeded so they are the same every time
    private val towers = mutableListOf<Tower>()
    private val stars = mutableListOf<Star>()

    init {
        var seed = 7.0
        fun rnd(): Double {
            seed = (seed * 9301 + 49297) % 233280
            return seed / 233280
        }
        var x = 0
        while (x < 64) {
            val w = 4 + floor(rnd() * 5).toInt()
            towers.add(Tower(x, w, 12 + floor(rnd() * 22).toInt(), rnd() < 0.3))
            x += w + if (rnd() < 0.4) 1 else 0
        }
        repeat(18) { stars.add(Star(floor(rnd() * 64).toInt(), floor(rnd() * 18).toInt(), floor(rnd() * 12).toInt())) }
    }

    /** Returns W * H cells: 0 = empty, 1 = ink, 2 = dim ink. */
    fun draw(kind: String, t: Int): ByteArray {
        val g = Grid()
        when (kind) {
            "sunset" -> sunset(g, t)
            "city" -> city(g, t)
            "moon" -> moon(g, t)
            "tape" -> tape(g, t)
            "tv" -> tv(g, t)
            "globe" -> globe(g, t)
        }
        return g.a
    }

    private fun sunset(g: Grid, t: Int) {
        val cx = 32; val cy = 24; val r = 13; val hz = 33; val off = (t / 2) % 4
        for (y in -r..r) for (x in -r..r) {
            if (x * x + y * y > r * r || cy + y >= hz) continue
            if (y > 1 && (y + off) % 4 == 0) continue
            g.set(cx + x, cy + y)
        }
        g.line(0, hz, 63, hz)
        val ph = (t % 8) / 8.0
        for (k in 0 until 8) {
            val z = (k + ph) / 8
            val y = hz + 22 * z * z
            g.line(0.0, y, 63.0, y)
        }
        for (i in -9..9) g.line(32 + i * 1.5, hz.toDouble(), 32.0 + i * 10, (H - 1).toDouble(), 2)
    }

    private fun city(g: Grid, t: Int) {
        stars.forEach { s -> if ((t + s.p * 5) % 60 < 44) g.set(s.x, s.y, 2) }
        val mx = 52; val my = 8
        for (y in -4..4) for (x in -4..4)
            if (x * x + y * y <= 16 && (x + 2) * (x + 2) + (y - 1) * (y - 1) > 10) g.set(mx + x, my + y)
        towers.forEachIndexed { i, tw ->
            val top = H - tw.h
            for (y in top until H) {
                var x = tw.x
                while (x < tw.x + tw.w && x < W) {
                    val edge = x == tw.x || x == tw.x + tw.w - 1 || y == top
                    val win = !edge && (x - tw.x) % 2 == 1 && (y - top) % 3 == 1
                    if (!(win && hash(x.toDouble(), y.toDouble(), (t / 10 + i).toDouble()) > 0.35)) g.set(x, y)
                    x++
                }
            }
            val mid = tw.x + tw.w / 2
            if (tw.ant) g.line(mid, top - 4, mid, top - 1)
            if (tw.ant && t % 16 < 8) g.set(mid, top - 5)
        }
    }

    private fun moon(g: Grid, t: Int) {
        val cx = 32; val cy = 21; val r = 16
        val ang = t * 0.025
        val lx = cos(ang); val lz = sin(ang)
        for (y in -r..r) for (x in -r..r) {
            val d = x * x + y * y
            if (d > r * r) continue
            val nx = x.toDouble() / r; val ny = y.toDouble() / r
            val nz = sqrt(max(0.0, 1 - nx * nx - ny * ny))
            var b = 0.55 * (nx * lx + nz * (0.4 + 0.6 * abs(lz))) + 0.45
            val cr = hash(floor((x + 40) / 4.0), floor((y + 40) / 4.0), 3.0)
            if (cr > 0.82) b -= 0.25
            val th = bayer[((y + 64) % 4) * 4 + ((x + 64) % 4)] / 16.0
            if (b > th) g.set(cx + x, cy + y, 1)
            else if (d > (r - 1) * (r - 1)) g.set(cx + x, cy + y, 2)
        }
        intArrayOf(41, 44, 47, 50, 53).forEachIndexed { i, y ->
            for (x in 0 until W) {
                val dir = if (i % 2 == 1) 1 else -1
                if ((x + t * dir + i * 7 + 640) % (10 + i * 2) > 1) g.set(x, y, if (i < 2) 2 else 1)
            }
        }
    }

    private fun tape(g: Grid, t: Int) {
        g.rect(6, 12, 57, 44); g.rect(10, 16, 53, 32, 2)
        for (x in 12..51) g.set(x, 18, 2)
        g.rect(20, 21, 43, 29)
        fun reel(cx: Int, cy: Int) {
            g.ring(cx.toDouble(), cy.toDouble(), 3.0)
            val a = t * 0.6
            for (k in 0 until 3) {
                val aa = a + k * 2.094
                g.line(cx.toDouble(), cy.toDouble(), cx + 2.5 * cos(aa), cy + 2.5 * sin(aa))
            }
        }
        reel(26, 25); reel(37, 25)
        val spool = 1 + (t % 120) / 60.0
        var k = 0
        while (k < spool) { g.ring(26.0, 25.0, 4 + k * 0.5, 2); k++ }
        g.line(16, 44, 20, 37); g.line(47, 44, 43, 37); g.line(20, 37, 43, 37)
        intArrayOf(24, 28, 32, 36, 40).forEach { x -> g.set(x, 41) }
        g.set(9, 15); g.set(54, 15); g.set(9, 41); g.set(54, 41)
    }

    private fun tv(g: Grid, t: Int) {
        g.line(32, 11, 22, 1); g.line(32, 11, 42, 1)
        g.set(22, 0); g.set(42, 0); g.set(21, 1); g.set(43, 1)
        g.rect(8, 12, 56, 48); g.rect(12, 16, 42, 44)
        for (y in 17 until 44) for (x in 13 until 42) {
            val roll = (y + t) % 28 < 3
            val h = hash(x.toDouble(), y.toDouble(), t.toDouble())
            if (roll) { if (h > 0.25) g.set(x, y, 2) }
            else if (h > 0.62) g.set(x, y, 1)
            else if (h > 0.45) g.set(x, y, 2)
        }
        g.ring(49.0, 21.0, 2.5); g.ring(49.0, 29.0, 2.5)
        val ka = t * 0.2
        g.line(49.0, 21.0, 49 + 2 * cos(ka), 21 + 2 * sin(ka))
        intArrayOf(35, 37, 39, 41, 43).forEach { y -> g.line(46, y, 53, y, 2) }
        g.line(12, 49, 15, 52); g.line(52, 49, 49, 52)
    }

    private fun globe(g: Grid, t: Int) {
        val cx = 32.0; val cy = 27.0; val r = 21.0; val rot = t * 0.04
        g.ring(cx, cy, r); g.ring(cx, cy, r + 0.5)
        intArrayOf(-60, -30, 0, 30, 60).forEach { lat ->
            val la = lat * PI / 180
            val y = cy + r * sin(la); val w = r * cos(la)
            g.line(cx - w, y, cx + w, y, if (lat == 0) 1 else 2)
        }
        for (k in 0 until 8) {
            val lon = rot + k * PI / 4
            var s = -90
            while (s <= 90) {
                val la = s * PI / 180
                val z = cos(la) * cos(lon)
                g.set(cx + r * cos(la) * sin(lon), cy + r * sin(la), if (z > 0) 1 else 2)
                s += 2
            }
        }
        g.line(cx, cy - r - 4, cx, cy - r - 1); g.line(cx, cy + r + 1, cx, cy + r + 4)
        g.line(cx - 6, (H - 2).toDouble(), cx + 6, (H - 2).toDouble())
    }

    /**
     * A full-screen bitmap: [ground] everywhere, with the art drawn in [ink] as crisp
     * squares in a band through the middle of the screen. "plain" draws no art.
     */
    fun renderWallpaper(kind: String, ground: Int, ink: Int, width: Int, height: Int, frame: Int = 0): Bitmap {
        val bitmap = createBitmap(width, height)
        drawWallpaper(Canvas(bitmap), kind, ground, ink, width, height, frame)
        return bitmap
    }

    /** Draws [renderWallpaper]'s picture onto [canvas]; the live lock wallpaper uses it for every frame. */
    fun drawWallpaper(canvas: Canvas, kind: String, ground: Int, ink: Int, width: Int, height: Int, frame: Int = 0) {
        canvas.drawColor(ground)
        if (kind == "plain") return
        val cells = draw(kind, frame)
        // Whole-pixel scale keeps the squares sharp; the band is ~40% of the screen height
        val scale = max(1, minOf(width / W, (height * 0.4 / H).toInt()))
        val left = (width - W * scale) / 2
        val top = (height * 0.36).roundToInt()
        val full = Paint().apply { color = ink; isAntiAlias = false }
        val dim = Paint().apply { color = (ink and 0x00FFFFFF) or (DIM_ALPHA shl 24); isAntiAlias = false }
        for (y in 0 until H) for (x in 0 until W) {
            val v = cells[y * W + x].toInt()
            if (v == 0) continue
            val l = (left + x * scale).toFloat()
            val t = (top + y * scale).toFloat()
            canvas.drawRect(l, t, l + scale, t + scale, if (v == 1) full else dim)
        }
    }
}
