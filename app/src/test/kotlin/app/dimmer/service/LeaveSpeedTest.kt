package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long a blocked page can be seen: from the first change that Android reports on it until something is pressed. */
class LeaveSpeedTest {
    /** Reading a new page takes [size] ms. Its video reports a change on every frame. */
    private fun times(hasHome: Boolean, busyBefore: Boolean, size: Int): List<Long> = (0L..480L step 16).map { offset ->
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        if (hasHome) h.homeOnPage = HOME_TAB
        h.phone.page = SlowPage(size, 1, hasSection = false, isFeed = true)
        h.open(); h.pass(3_000)
        if (busyBefore) h.frames(5_000 + offset) else h.pass(5_000 + offset)
        h.phone.page = SlowPage(size, 1)
        val from = h.now()
        while (h.phone.backs + h.phone.taps == 0 && h.now() < from + 10_000) h.frames(16)
        h.now() - from
    }

    private fun Harness.frames(millis: Long) = repeat((millis / 16).toInt()) {
        phone.page?.changed(); session.onContent(INSTAGRAM); pass(16)
    }

    @Test fun `a blocked page is left before it can be watched`() {
        for ((hasHome, busyBefore, limit) in listOf(
            Triple(true, false, 100L), Triple(true, true, 350L), Triple(false, false, 170L), Triple(false, true, 420L),
        )) {
            val times = times(hasHome, busyBefore, size = 60).sorted()
            println("LEAVE Home button: $hasHome, moving before: $busyBefore: median ${times[times.size / 2]} ms, at most ${times.last()} ms")
            assertTrue("$hasHome, $busyBefore: $times", times.last() <= limit)
        }
    }
}
