package app.dimmer.overlay

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/** The window over a row that stays free, such as Stories. See-through and without touches until it is needed. */
internal interface RowWindow {
    val isOpen: Boolean
    /** Blank from this line of the screen to its end, or see-through for null. */
    fun blankFrom(line: Int?)
    fun takeTouches(on: Boolean)
    fun close()
}

/**
 * Covers the free row at the top of a feed when the feed moves or another page opens. The cover of the feed could grow over it, but
 * a window that changes its size gets a new surface, which took a third to three quarters of a second on a slow phone. This one is
 * there already and only has to be painted, so the other one stays as it is.
 */
internal class RowCover(private val later: Later, private val open: (Bounds) -> RowWindow?) {
    private enum class Step(val delay: Long) {
        /** After the first frame of the cover, which comes first. */
        OPEN(700),
        /** A change of the touches in the same frame would hold up the painting. */
        TOUCH(100),
        /** Only a part of the row's place is to be covered, and this window can't take the touches of a part. */
        GROW(700),
        /** After the cover was drawn in its new size, which took over a second while the page was moving. */
        CLOSE(2_000),
    }

    private var window: RowWindow? = null
    private var place = Bounds(0, 0, 0, 0)
    private var from: Int? = null
    private var touches = false
    private var grown = false
    private var next: Step? = null

    /** What it hides now. */
    val hidden: Bounds? get() = from?.let { place.copy(top = it) }

    /** True if the cover at [cover] can stay as it is for [wanted], because this window does the rest. It is painted at once. */
    fun takes(wanted: Bounds, cover: Bounds): Boolean {
        val window = window?.takeIf { it.isOpen } ?: return false
        if (grown && wanted == cover) return true
        val fits = wanted.copy(top = cover.top) == cover && wanted.left == place.left && wanted.right == place.right &&
            wanted.top >= place.top && wanted.top < cover.top && cover.top <= place.bottom
        if (!fits) {
            // The cover has to change, and until that is drawn what is blank stays so.
            if (hidden?.let { it.within(wanted) == it } == true) grown = true else uncover()
            return false
        }
        grown = false
        if (from != wanted.top) {
            from = wanted.top
            window.blankFrom(from)
        }
        return true
    }

    /**
     * What comes next, once the covers are changed. [cover] is where the one cover of the page is and [wanted] what it stands for,
     * [whole] the feed with its free row. [grow] gives the cover the size it stands for.
     */
    fun follow(wanted: Bounds, cover: Bounds, whole: Bounds?, menuTakesTouches: Boolean, grow: () -> Unit) {
        if (window?.isOpen == false) forget()
        val from = from
        val free = whole?.takeIf { it.copy(top = wanted.top) == wanted && it.top < wanted.top }
            ?.let { it.copy(bottom = minOf(wanted.top + OVERLAP, wanted.bottom)) }
        if (from == null && free == null) return close()
        val takes = from == place.top && !menuTakesTouches
        if (touches && !takes) takeTouches(false)
        val fits = window != null && free != null && place.copy(bottom = free.bottom) == free && cover.top <= place.bottom
        plan(
            when {
                from == null -> Step.OPEN.takeUnless { fits }
                grown -> Step.CLOSE
                from > place.top -> Step.GROW
                else -> Step.TOUCH.takeIf { takes && !touches }
            },
        ) { step ->
            when (step) {
                Step.OPEN -> if (free != null) {
                    forget()
                    window = open(free)?.also { place = free }
                }
                Step.TOUCH -> takeTouches(true)
                Step.GROW -> {
                    grown = true
                    grow()
                    // Also when nothing changes on the page any more.
                    plan(Step.CLOSE) { close() }
                }
                Step.CLOSE -> close()
            }
        }
    }

    fun close() {
        next = null
        later.cancel()
        forget()
    }

    private fun plan(step: Step?, act: (Step) -> Unit) {
        if (step == next) return
        next = step
        later.cancel()
        if (step == null) return
        later.run(step.delay) {
            next = null
            act(step)
        }
    }

    private fun uncover() {
        if (touches) takeTouches(false)
        grown = false
        if (from == null) return
        from = null
        window?.blankFrom(null)
    }

    private fun takeTouches(on: Boolean) {
        touches = on
        window?.takeTouches(on)
    }

    private fun forget() {
        window?.close()
        window = null
        from = null
        touches = false
        grown = false
    }

    private companion object {
        /** No line can show between the two, and the edge of the feed's cover can move a little. */
        const val OVERLAP = 32
    }
}
