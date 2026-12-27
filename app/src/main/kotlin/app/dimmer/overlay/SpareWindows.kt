package app.dimmer.overlay

/**
 * Windows that are open before anything has to be covered. On a slow phone a new one took up to two seconds until it was drawn,
 * while the page showed and its hidden button could be pressed.
 */
internal class SpareWindows<W : Any>(private val later: Later, private val open: () -> W?, private val close: (W) -> Unit) {
    private val spares = ArrayDeque<W>()
    private var wanted = false

    /** Until [release]. Safe to call again. */
    fun prepare() {
        wanted = true
        fill()
    }

    /** One that is ready, or null. */
    fun take(): W? = spares.removeFirstOrNull()

    /** After covers went away with their windows. Not at once: what goes away comes first. */
    fun refill() {
        if (wanted) later.run(REFILL_MILLIS, ::fill)
    }

    /** The system took it away. */
    fun lost(window: W) {
        spares -= window
    }

    fun release() {
        wanted = false
        later.cancel()
        // Closing one may report it as lost.
        val old = spares.toList()
        spares.clear()
        old.forEach(close)
    }

    private fun fill() {
        while (wanted && spares.size < COUNT) spares += open() ?: return
    }

    private companion object {
        /** A page and a button. */
        const val COUNT = 2
        const val REFILL_MILLIS = 500L
    }
}
