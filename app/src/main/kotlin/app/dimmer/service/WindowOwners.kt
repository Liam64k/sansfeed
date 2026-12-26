package app.dimmer.service

/**
 * Which app each window belongs to, which never changes. Events usually say so. Otherwise the window itself can be
 * asked, in the [background] because its app may be slow to answer, and only a few times.
 *
 * Everything else runs on the main thread, [changed] included.
 */
internal class WindowOwners(
    private val background: (() -> Unit) -> Unit,
    private val main: (() -> Unit) -> Unit,
    private val changed: () -> Unit,
) {
    private val names = mutableMapOf<Int, String>()
    private val tries = mutableMapOf<Int, Int>()
    private val asking = mutableSetOf<Int>()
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
        windowId !in names && (windowId in asking || (tries[windowId] ?: 0) < MOST_TRIES)

    /** [question] runs in the background and returns null if the app gave no answer. */
    fun ask(windowId: Int, question: () -> String?) {
        if (windowId in asking || !mayStillBeNamed(windowId)) return
        tries.merge(windowId, 1, Int::plus)
        asking += windowId
        val sent = attempt("Asking a window", otherwise = false) {
            background {
                val name = attempt("Asking a window", otherwise = null, question)
                main {
                    asking -= windowId
                    if (name != null) learn(windowId, name)
                    changed()
                }
            }
            true
        }
        if (!sent) asking -= windowId
    }

    private companion object {
        const val MOST_TRIES = 3
        const val MOST_NAMES = 64
    }
}
