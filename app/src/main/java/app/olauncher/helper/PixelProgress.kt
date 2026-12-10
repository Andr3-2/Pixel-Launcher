package app.olauncher.helper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import app.olauncher.R

/** A flat progress line: a dim track in the ink colour with the played part in full ink. */
class PixelProgress @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val ink = Paint().apply { color = inkColor(context) }
    private val track = Paint().apply { color = ink.color; alpha = 0x40 }

    /** Played fraction, 0 to 1. */
    var fraction: Float = 0f
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (clamped != field) {
                field = clamped
                invalidate()
            }
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, track)
        // Whole pixels only, so the edge stays crisp
        val played = (w * fraction).toInt().toFloat()
        if (played > 0f) canvas.drawRect(0f, 0f, played, h, ink)
    }

    private fun inkColor(context: Context): Int {
        val value = TypedValue()
        context.theme.resolveAttribute(R.attr.primaryColor, value, true)
        return value.data
    }
}
