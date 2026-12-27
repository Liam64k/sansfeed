package app.dimmer.service

/**
 * Fails a test that would go on for ever, and with it hold up everyone who waits to build. [step] is called whenever
 * the session looks at its clock.
 */
internal class Hang(private val now: () -> Long) {
    private val began = System.nanoTime()
    private var at = -1L
    private var steps = 0
    private val last = mutableListOf<String>()

    @Synchronized fun step() {
        if (now() != at) { at = now(); steps = 0; last.clear() }
        steps++
        if (steps > MOST_STEPS - 20) last += Throwable().stackTrace.filter { it.className.startsWith("app.dimmer") }.drop(2).take(3).joinToString(" < ") { "${it.methodName}:${it.lineNumber}" }
        if (steps >= MOST_STEPS) throw AssertionError("$steps steps while the clock stood at $at\n" + last.takeLast(20).joinToString("\n"))
    }

    fun check() {
        val seconds = (System.nanoTime() - began) / 1_000_000_000
        if (seconds >= MOST_SECONDS) throw AssertionError("One simulated phone ran for $seconds s, and its clock is at ${now()}")
    }

    companion object {
        const val MOST_STEPS = 100_000
        const val MOST_SECONDS = 60
    }
}
