package app.dimmer.service

/**
 * Which app each window belongs to, which never changes. Events usually say so. Otherwise the window itself can be
 * asked, in the [background] because its app may be slow to answer. After a few tries that is done only now and then,
 * [later], as long as it is open.
 *
 * Everything else runs on the main thread, [changed] included.
 */
internal class WindowOwners(
    private val background: (() -> Unit) -> Unit,
    private val main: (() -> Unit) -> Unit,
    private val later: (millis: Long, () -> Unit) -> Unit,
    private val changed: () -> Unit,
) {
    private val names = mutableMapOf<Int, String>()
    private val tries = mutableMapOf<Int, Int>()
    private val asking = mutableSetOf<Int>()
    /** Not before [later] has come round. */
    private val resting = mutableSetOf<Int>()
    private var open = emptySet<Int>()

    operator fun get(windowId: Int): String? = names[windowId]

    /** An event can come before the window is listed, so names are kept for windows that aren't open. */
    fun learn(windowId: Int, packageName: String) {
        if (windowId < 0) return
        if (names.size >= MOST_NAMES) names.keys.retainAll(open)
        names[windowId] = packageName
    }

    fun onWindows(ids: Collection<Int>) {
        open = ids.toSet()
        tries.keys.retainAll(open)
    }

    fun mayStillBeNamed(windowId: Int): Boolean =
        windowId !in names && (tries[windowId] ?: 0).let { it < MOST_TRIES || it == MOST_TRIES && windowId in asking }

    /** [question] runs in the background and returns null if the app gave no answer. */
    fun ask(windowId: Int, question: () -> String?) {
        if (windowId in names || windowId in asking || windowId in resting) return
        tries.merge(windowId, 1, Int::plus)
        asking += windowId
        val sent = attempt("Asking a window", otherwise = false) {
            background {
                val name = attempt("Asking a window", otherwise = null, question)
                main {
                    asking -= windowId
                    if (name != null) learn(windowId, name) else if (!mayStillBeNamed(windowId)) rest(windowId)
                    changed()
                }
            }
            true
        }
        if (!sent) asking -= windowId
    }

    private fun rest(windowId: Int) {
        val wait = RESTS_MILLIS[minOf((tries[windowId] ?: MOST_TRIES) - MOST_TRIES, RESTS_MILLIS.size - 1)]
        resting += windowId
        later(wait) {
            resting -= windowId
            if (windowId in open && windowId !in names) changed()
        }
    }

    private companion object {
        const val MOST_TRIES = 3
        val RESTS_MILLIS = listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
        const val MOST_NAMES = 64
    }
}
