package app.dimmer.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import app.dimmer.core.screen.Bounds

/** What a cover looks like: one [colour], or a colour for each of its [rows] of pixels. */
internal data class Face(
    val colour: Int = Color.TRANSPARENT,
    val rows: List<Int> = emptyList(),
    /** Black, on top of [colour]. In pixels of the cover. */
    val tiles: List<Bounds> = emptyList(),
    /** For a button that can still be seen: the colour of the breath of shade that answers a touch. */
    val press: Int = Color.TRANSPARENT,
)

/** A plain View, because that is on screen sooner than Compose. */
internal open class CoverView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        // One UI can darken the colours of apps in dark mode, which would turn white into grey.
        isForceDarkAllowed = false
    }

    /** From 1 at the touch to 0. */
    private var pressed = 0f
    private val fade = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = PRESS_MILLIS
        addUpdateListener {
            pressed = it.animatedValue as Float
            invalidate()
        }
    }

    var face = Face()
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        canvas.fill(face.colour, 0, height)
        for ((from, to, colour) in face.rows.runs()) canvas.fill(colour, from, to)
        paint.color = Color.BLACK
        for (it in face.tiles) canvas.drawRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), paint)
        if (pressed > 0f && face.press != Color.TRANSPARENT) {
            paint.color = face.press
            paint.alpha = (Color.alpha(face.press) * pressed).toInt()
            canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) * PRESS_RADIUS, paint)
        }
    }

    /** The touch ends here in any case. Without animations, as people can choose in Android, nothing is shown. */
    @SuppressLint("ClickableViewAccessibility") // Nothing can be clicked.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && face.press != Color.TRANSPARENT && ValueAnimator.areAnimatorsEnabled()) {
            fade.start()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        fade.cancel()
    }

    private fun Canvas.fill(colour: Int, top: Int, bottom: Int) {
        if (colour == Color.TRANSPARENT) return
        paint.color = colour
        drawRect(0f, top.toFloat(), width.toFloat(), bottom.toFloat(), paint)
    }
}

private const val PRESS_MILLIS = 150L
private const val PRESS_RADIUS = 0.42f

/** Rows of the same colour together, as first row, row after the last one, and colour. */
internal fun List<Int>.runs(): List<Triple<Int, Int, Int>> {
    val starts = indices.filter { it == 0 || this[it] != this[it - 1] }
    return starts.mapIndexed { i, start -> Triple(start, starts.getOrElse(i + 1) { size }, this[start]) }
}
