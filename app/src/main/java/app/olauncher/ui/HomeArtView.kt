package app.olauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import app.olauncher.data.PixelTheme
import app.olauncher.data.Prefs
import app.olauncher.helper.PixelArt
import kotlin.math.floor
import kotlin.math.min

/**
 * The lock screen's pixel art, animated, in the empty space above the Home grid.
 * Sits behind [grid] (same bounds) and draws only in the part the grid's rows leave free,
 * so it never runs under the apps. Shown only while a tint is on and its art is not "plain".
 */
class HomeArtView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    companion object {
        /** Parked for now: off everywhere, and its Theme toggle is hidden. Flip to bring it back. */
        const val ENABLED = false
    }

    /** The grid this view sits behind; its rows' total height is kept clear. */
    var grid: ViewGroup? = null

    private val prefs = Prefs(context)
    private val fill = Paint().apply { style = Paint.Style.FILL; isAntiAlias = false }
    private var ink = 0
    private var art = "plain"
    private var frame = 0
    private var running = false
    private val gap = 16 * resources.displayMetrics.density

    private val tick = object : Runnable {
        override fun run() {
            frame++
            invalidate()
            postDelayed(this, Const.FRAME_MS)
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        refresh()
    }

    /** Re-reads the tint, the art and the setting. */
    fun refresh() {
        val tint = PixelTheme.tint(prefs.tint)
        art = if (ENABLED && tint != null && prefs.homeArt) prefs.lockArt else "plain"
        ink = tint?.ink ?: 0
        visibility = if (art == "plain") GONE else VISIBLE
        updateTicking()
        invalidate()
    }

    /** Animates only while Home is started; a still frame otherwise. */
    fun setRunning(value: Boolean) {
        running = value
        updateTicking()
    }

    private fun updateTicking() {
        removeCallbacks(tick)
        val animate = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        if (running && animate && art != "plain" && isAttachedToWindow) postDelayed(tick, Const.FRAME_MS)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateTicking()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (art == "plain") return
        var rows = 0
        grid?.let { g -> for (i in 0 until g.childCount) g.getChildAt(i).takeIf { it.visibility != GONE }?.let { rows += it.height } }
        val free = height - rows - gap
        // Whole device pixels per art pixel keep the squares sharp; no wider than 55% of the screen
        // and 75% of the free height, so it stays a quiet background
        val cell = floor(min(width * 0.55f / PixelArt.W, free * 0.75f / PixelArt.H))
        if (cell < 2f) return
        val left = floor((width - cell * PixelArt.W) / 2)
        val top = floor((free - cell * PixelArt.H) / 2)
        val cells = PixelArt.draw(art, frame)
        for (y in 0 until PixelArt.H) for (x in 0 until PixelArt.W) {
            val v = cells[y * PixelArt.W + x].toInt()
            if (v == 0) continue
            fill.color = (ink and 0x00FFFFFF) or ((if (v == 1) Const.FULL_ALPHA else Const.DIM_ALPHA) shl 24)
            canvas.drawRect(left + x * cell, top + y * cell, left + (x + 1) * cell, top + (y + 1) * cell, fill)
        }
    }

    private object Const {
        const val FRAME_MS = 140L
        // Fainter than the lock screen (full 100%, dim 40%) so the art sits behind the apps
        const val FULL_ALPHA = 0x99 // 60%
        const val DIM_ALPHA = 0x40 // 25%
    }
}
