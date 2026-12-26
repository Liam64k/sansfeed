package app.dimmer.lab

import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** What happens inside the practice app, with times. The checks run in the same process and read it. */
internal object LabLog {
    class Visit(val page: String) {
        val from = SystemClock.elapsedRealtime()
        /** Null while the page is still open. */
        @Volatile var until: Long? = null
    }

    val visits = CopyOnWriteArrayList<Visit>()
    /** The page in front, or null while the app isn't. */
    val open: Visit? get() = visits.lastOrNull()?.takeIf { it.until == null }

    fun shown(page: String) {
        if (open?.page == page) return
        closed()
        visits += Visit(page)
    }

    fun closed() { open?.until = SystemClock.elapsedRealtime() }

    /** The last button that got a press, by the page it opens. */
    @Volatile var pressed: String? = null
    /** Presses are only noted, so that one page is enough to try every button. */
    @Volatile var holdStill = false
}
