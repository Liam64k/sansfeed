package app.dimmer.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** What a cover looks like: one [colour], or a colour for each of its [rows] of pixels. */
internal data class Face(val colour: Int = Color.TRANSPARENT, val rows: List<Int> = emptyList()) {
    companion object { val INVISIBLE = Face() }
}

/** A plain View, because that is on screen sooner than Compose. */
internal open class CoverView(context: Context) : View(context) {
    private val paint = Paint()

    init {
        // One UI can darken the colours of apps in dark mode, which would turn white into grey.
        isForceDarkAllowed = false
    }

    var face = Face.INVISIBLE
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        canvas.fill(face.colour, 0, height)
        for ((from, to, colour) in face.rows.runs()) canvas.fill(colour, from, to)
    }

    private fun Canvas.fill(colour: Int, top: Int, bottom: Int) {
        if (colour == Color.TRANSPARENT) return
        paint.color = colour
        drawRect(0f, top.toFloat(), width.toFloat(), bottom.toFloat(), paint)
    }
}

/** Rows of the same colour together, as first row, row after the last one, and colour. */
internal fun List<Int>.runs(): List<Triple<Int, Int, Int>> {
    val starts = indices.filter { it == 0 || this[it] != this[it - 1] }
    return starts.mapIndexed { i, start -> Triple(start, starts.getOrElse(i + 1) { size }, this[start]) }
}
