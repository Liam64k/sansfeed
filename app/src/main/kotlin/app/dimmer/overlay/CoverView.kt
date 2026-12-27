package app.dimmer.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import app.dimmer.core.screen.Bounds

/** What a cover looks like: one [colour], or a colour for each of its [rows] of pixels. */
internal data class Face(
    val colour: Int = Color.TRANSPARENT,
    val rows: List<Int> = emptyList(),
    /** Black, on top of [colour]. In pixels of the cover. */
    val tiles: List<Bounds> = emptyList(),
    /** What floats over the page and stays free. */
    val holes: List<Hole> = emptyList(),
    /** For a button that can still be seen: the colour of the breath of shade that answers a touch. */
    val press: Int = Color.TRANSPARENT,
    /** Rows of pixels at the top that stay see-through. */
    val free: Int = 0,
)

/** In pixels of the cover. [shadow] is for a bar that has one: its own lies on the page and is covered with it. */
internal data class Hole(val area: Bounds, val radius: Float, val shadow: Boolean)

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

    private var face = Face()
    /** What [face] takes the place of, while it fades in. */
    private var before = Face()
    private var shown = 1f
    private val fadeIn = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = FADE_MILLIS
        addUpdateListener {
            shown = it.animatedValue as Float
            invalidate()
        }
    }

    /** [fades] is for a better colour of the same thing, which must not be noticed as a jump. False if nothing changes. */
    fun show(new: Face, fades: Boolean): Boolean {
        if (new == face) return false
        fadeIn.cancel()
        before = face
        face = new
        shown = 1f
        if (fades && ValueAnimator.areAnimatorsEnabled()) fadeIn.start() else invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (shown < 1f) {
            canvas.draw(before)
            val layer = canvas.saveLayerAlpha(null, (shown * 255).toInt())
            canvas.draw(face)
            canvas.restoreToCount(layer)
        } else {
            canvas.draw(face)
        }
        if (pressed > 0f && face.press != Color.TRANSPARENT) {
            paint.color = face.press
            paint.alpha = (Color.alpha(face.press) * pressed).toInt()
            canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) * PRESS_RADIUS, paint)
        }
    }

    private fun Canvas.draw(face: Face) {
        fill(face.colour, face.free, height)
        for ((from, to, colour) in face.rows.runs()) fill(colour, from, to)
        paint.color = Color.BLACK
        for (it in face.tiles) drawRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), paint)
        for (hole in face.holes) leaveFree(hole, face.colour)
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
        fadeIn.cancel()
    }

    private fun Canvas.leaveFree(hole: Hole, colour: Int) {
        val area = hole.area.run { RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()) }
        if (hole.shadow) {
            val dp = resources.displayMetrics.density
            paint.color = colour
            paint.setShadowLayer(SHADOW_DP * dp, 0f, SHADOW_DP * dp / 4, SHADOW)
            drawRoundRect(area, hole.radius, hole.radius, paint)
            paint.clearShadowLayer()
        }
        paint.blendMode = BlendMode.CLEAR
        drawRoundRect(area, hole.radius, hole.radius, paint)
        paint.blendMode = null
    }

    private fun Canvas.fill(colour: Int, top: Int, bottom: Int) {
        if (colour == Color.TRANSPARENT) return
        paint.color = colour
        drawRect(0f, top.toFloat(), width.toFloat(), bottom.toFloat(), paint)
    }
}

private const val SHADOW_DP = 8
private const val SHADOW = 0x1F000000
private const val FADE_MILLIS = 250L
private const val PRESS_MILLIS = 150L
private const val PRESS_RADIUS = 0.42f

/** Rows of the same colour together, as first row, row after the last one, and colour. */
internal fun List<Int>.runs(): List<Triple<Int, Int, Int>> {
    val starts = indices.filter { it == 0 || this[it] != this[it - 1] }
    return starts.mapIndexed { i, start -> Triple(start, starts.getOrElse(i + 1) { size }, this[start]) }
}
