package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import app.olauncher.R
import app.olauncher.data.PixelTheme
import app.olauncher.data.Prefs
import app.olauncher.helper.PixelArt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

private fun Context.attrColor(attr: Int): Int {
    val value = TypedValue()
    theme.resolveAttribute(attr, value, true)
    return value.data
}

private fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

/**
 * One screen tint to pick: its ground with an ink square inside, framed in the current ink.
 * The chosen one gets a second frame.
 */
@SuppressLint("ViewConstructor")
class TintSwatch(context: Context, val tint: PixelTheme.Tint) : View(context) {

    private val frameInk = context.attrColor(R.attr.primaryColor)
    private val paint = Paint()
    private val stroke = context.dp(2f)

    init {
        contentDescription = tint.label
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // Square, but never under the 44 dp touch target
        setMeasuredDimension(width, maxOf(width, context.dp(44f).toInt()))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = tint.ground
        canvas.drawRect(0f, 0f, w, h, paint)
        // Ink square: shows the tint's second colour
        paint.color = tint.ink
        val s = min(w, h) * 0.34f
        canvas.drawRect(w / 2 - s / 2, h / 2 - s / 2, w / 2 + s / 2, h / 2 + s / 2, paint)
        // Frame in the current theme's ink, doubled when selected
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = frameInk
        canvas.drawRect(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2, paint)
        if (isSelected) {
            val inset = stroke * 2.5f
            canvas.drawRect(inset, inset, w - inset, h - inset, paint)
        }
    }
}

/**
 * A small phone showing the current tint, typeface and lock art: [lock] draws the lock
 * screen (with the art animating at the real 7 fps), otherwise Home. Laid out on the
 * handover's 390 x 844 reference, scaled to fit.
 */
@SuppressLint("ViewConstructor")
class ThemePreview(context: Context, private val lock: Boolean) : View(context) {

    private val prefs = Prefs(context)
    private val tint = PixelTheme.tint(prefs.tint)
    private val ink = tint?.ink ?: context.attrColor(R.attr.primaryColor)
    private val ground = tint?.ground ?: context.attrColor(R.attr.primaryInverseColor)
    private val fill = Paint().apply { style = Paint.Style.FILL }
    private val line = Paint().apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // A styled TextView resolves the launcher's typeface the same way every screen does
        typeface = TextView(context, null, 0, R.style.TextDefault).typeface
    }
    private val textScale = PixelTheme.typeface(prefs.typeface)?.scale ?: 1f
    private val rect = RectF()

    /** Lock art; can change without recreating the screen. */
    var art: String = prefs.lockArt
        set(value) {
            field = value
            frame = 0
            invalidate()
        }

    private var frame = 0
    private val animate = lock &&
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    private val tick = object : Runnable {
        override fun run() {
            frame++
            invalidate()
            postDelayed(this, 140)
        }
    }

    init {
        contentDescription = context.getString(if (lock) R.string.theme_preview_lock else R.string.theme_preview_home)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animate) postDelayed(tick, 140)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width * 844 / 390)
    }

    // Reference units: 1 u = 1 dp on a 390 dp wide phone
    private val u get() = width / 390f

    override fun onDraw(canvas: Canvas) {
        fill.color = ground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        fill.color = ink
        line.color = ink
        line.strokeWidth = maxOf(1f, 2 * u)
        text.color = ink
        if (lock) drawLock(canvas) else drawHome(canvas)
        // Phone outline
        box(canvas, 0f, 0f, 390f, 844f)
    }

    private fun drawLock(canvas: Canvas) {
        label(canvas, clock(), 195f, 170f, 84f, Paint.Align.CENTER)
        label(canvas, date(), 195f, 214f, 18f, Paint.Align.CENTER)
        // Art band, y 290 to 630, whole art pixels only
        if (art != "plain") {
            val cells = PixelArt.draw(art, if (animate) frame else 0)
            val cell = floor(min(370 * u / PixelArt.W, 340 * u / PixelArt.H)).coerceAtLeast(1f)
            val left = (width - cell * PixelArt.W) / 2
            val top = 290 * u + (340 * u - cell * PixelArt.H) / 2
            for (y in 0 until PixelArt.H) for (x in 0 until PixelArt.W) {
                val v = cells[y * PixelArt.W + x].toInt()
                if (v == 0) continue
                fill.alpha = if (v == 1) 0xFF else 0x66
                canvas.drawRect(left + x * cell, top + y * cell, left + (x + 1) * cell, top + (y + 1) * cell, fill)
            }
            fill.alpha = 0xFF
        }
        text.alpha = 0xCC
        label(canvas, context.getString(R.string.theme_preview_unlock), 195f, 720f, 16f, Paint.Align.CENTER)
        text.alpha = 0xFF
    }

    private fun drawHome(canvas: Canvas) {
        // Info box
        box(canvas, 20f, 56f, 370f, 166f)
        label(canvas, clock(), 36f, 130f, 42f, Paint.Align.LEFT)
        label(canvas, date(), 354f, 92f, 14f, Paint.Align.RIGHT)
        bar(canvas, 250f, 112f, 354f, 120f)
        bar(canvas, 280f, 136f, 354f, 144f, dim = true)
        // Widgets
        box(canvas, 20f, 178f, 189f, 310f)
        box(canvas, 201f, 178f, 370f, 310f)
        for (i in 0..2) {
            bar(canvas, 32f, 222f + i * 26, 160f - i * 30, 230f + i * 26, dim = i > 0)
            square(canvas, 213f, 220f + i * 26, 12f)
            bar(canvas, 233f, 222f + i * 26, 340f - i * 24, 230f + i * 26, dim = i > 0)
        }
        // A message row and the player
        square(canvas, 24f, 330f, 14f)
        bar(canvas, 48f, 333f, 300f, 341f)
        box(canvas, 20f, 362f, 370f, 432f)
        square(canvas, 34f, 383f, 26f)
        bar(canvas, 72f, 386f, 200f, 394f)
        bar(canvas, 72f, 404f, 170f, 412f, dim = true)
        for (i in 0..2) square(canvas, 250f + i * 38, 386f, 18f)
        // App grid, right above Other apps
        for (r in 0..1) for (c in 0..3) {
            val cx = 69f + c * 84
            val top = 574f + r * 92
            square(canvas, cx - 24, top, 48f)
            bar(canvas, cx - 22, top + 60, cx + 22, top + 66, dim = true)
        }
        box(canvas, 20f, 764f, 370f, 816f)
        bar(canvas, 150f, 786f, 240f, 794f)
    }

    private fun clock() = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    private fun date() = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date())

    private fun box(canvas: Canvas, l: Float, t: Float, r: Float, b: Float) {
        val half = line.strokeWidth / 2
        rect.set(l * u + half, t * u + half, r * u - half, b * u - half)
        canvas.drawRect(rect, line)
    }

    /** A line of text, drawn as a bar: at this size letters would only be noise. */
    private fun bar(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, dim: Boolean = false) {
        fill.alpha = if (dim) 0xCC else 0xFF
        canvas.drawRect(l * u, t * u, r * u, b * u, fill)
        fill.alpha = 0xFF
    }

    private fun square(canvas: Canvas, l: Float, t: Float, size: Float) =
        canvas.drawRect(l * u, t * u, (l + size) * u, (t + size) * u, fill)

    private fun label(canvas: Canvas, value: String, x: Float, baseline: Float, size: Float, align: Paint.Align) {
        text.textSize = size * u * textScale
        text.textAlign = align
        canvas.drawText(value, x * u, baseline * u, text)
    }
}
