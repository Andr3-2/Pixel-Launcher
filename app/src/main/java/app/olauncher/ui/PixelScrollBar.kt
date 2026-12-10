package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.R
import app.olauncher.helper.getColorFromAttr
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Two-colour scroll bar for a RecyclerView: a 2dp outlined track with a square ink thumb.
 * Drag or tap the track to scroll. Draws nothing when the list fits on screen.
 */
class PixelScrollBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val unit = resources.displayMetrics.density * 2 // one "pixel" of the design: 2dp
    private val ink = context.getColorFromAttr(R.attr.primaryColor)
    private val outline = Paint().apply {
        color = ink
        style = Paint.Style.STROKE
        strokeWidth = unit
    }
    private val fill = Paint().apply {
        color = ink
        style = Paint.Style.FILL
    }

    private var recyclerView: RecyclerView? = null
    private var dragging = false

    /** Called when the user starts dragging the bar, e.g. to hide the keyboard. */
    var onDragStart: (() -> Unit)? = null

    fun attach(recyclerView: RecyclerView) {
        this.recyclerView = recyclerView
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = invalidate()
        })
        recyclerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
        invalidate()
    }

    private fun scrollable(rv: RecyclerView) = rv.computeVerticalScrollRange() > rv.computeVerticalScrollExtent()

    /** Snaps a length to whole design pixels so the thumb moves in visible steps. */
    private fun snap(value: Float) = (value / unit).roundToInt() * unit

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rv = recyclerView ?: return
        if (!scrollable(rv)) return
        val range = rv.computeVerticalScrollRange().toFloat()
        val extent = rv.computeVerticalScrollExtent().toFloat()
        val offset = rv.computeVerticalScrollOffset().toFloat()

        val half = unit / 2
        canvas.drawRect(half, half, width - half, height - half, outline)

        // Thumb sits inside the track with a one-pixel gap
        val gap = unit * 2
        val innerTop = gap
        val innerHeight = height - gap * 2
        val thumbHeight = snap(max(unit * 8, innerHeight * extent / range)).coerceAtMost(innerHeight)
        val progress = (offset / (range - extent)).coerceIn(0f, 1f)
        val thumbTop = innerTop + snap((innerHeight - thumbHeight) * progress)
        canvas.drawRect(gap, thumbTop, width - gap, thumbTop + thumbHeight, fill)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rv = recyclerView ?: return false
        if (!scrollable(rv)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                rv.stopScroll()
                onDragStart?.invoke()
                scrollTo(rv, event.y)
            }

            MotionEvent.ACTION_MOVE -> if (dragging) scrollTo(rv, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    /** Puts the thumb's centre under the finger. */
    private fun scrollTo(rv: RecyclerView, y: Float) {
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        val fraction = (y / height).coerceIn(0f, 1f)
        val target = ((range - extent) * fraction).roundToInt()
        rv.scrollBy(0, target - rv.computeVerticalScrollOffset())
    }
}
