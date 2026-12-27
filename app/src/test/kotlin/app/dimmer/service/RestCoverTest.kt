package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** After too many presses Dimmer rests for a while. A blocked page that is open then is empty instead. */
class RestCoverTest {
    private val reels = setOf(INSTAGRAM_REELS)

    /** Came back to Reels so often that the next press has to wait. */
    private fun resting() = Harness(blocked(INSTAGRAM_REELS)).start().apply {
        phone.sections = listOf(FEED)
        phone.onTap = { show(FEED) }
        open(); pass(5_200)
        repeat(12) { show(REELS_WITH_HOME); play(350); show(FEED); play(400) }
        assertEquals(12, phone.taps)
        assertTrue("Not before the rest", cover.log.isEmpty())
    }

    /** The longest time that Reels was open and in sight without a break. */
    private fun Harness.longestInSight(millis: Long, reopenEvery: Long): Long {
        var longest = 0L
        var inSight = 0L
        for (time in 0 until millis step 10) {
            if (time % reopenEvery == 0L && time < 10_000) show(REELS_WITH_HOME)
            play(10)
            inSight = if (phone.sections == listOf(REELS_WITH_HOME) && INSTAGRAM_REELS !in cover.blank) inSight + 10 else 0
            longest = maxOf(longest, inSight)
        }
        return longest
    }

    @Test fun `opening Reels 15 times in 10 seconds never leaves it in sight for long`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(FEED)
        h.phone.onTap = { h.show(FEED) }
        h.open(); h.pass(5_200)
        // A normal reaction takes at most 320 ms on a busy page, and the half second comes on top.
        val longest = h.longestInSight(30_000, reopenEvery = 660)
        assertTrue("$longest ms", longest <= 820)
        assertEquals("Left in the end", listOf(FEED), h.phone.sections)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `it never lies over an allowed page or messages`() {
        for (next in listOf(emptyList(), listOf(EXPLORE), listOf(STORY))) {
            val h = resting()
            h.show(REELS_WITH_HOME); h.play(2_000)
            assertEquals(reels, h.cover.blank)
            h.show(*next.toTypedArray()); h.play(300)
            h.cover.log.clear()
            h.play(20_000)
            assertTrue("$next: ${h.cover.log}", h.cover.areas.isEmpty() && h.cover.log.isEmpty())
        }
    }

    @Test fun `the page is empty during the rest, with the bars free, and is left after it`() {
        val h = resting()
        h.show(REELS_WITH_HOME); h.play(850)
        assertEquals(12, h.phone.taps)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        assertEquals(reels, h.cover.blank)
        h.cover.log.clear()
        h.play(11_000)
        assertEquals(13, h.phone.taps)
        assertTrue(h.cover.areas.isEmpty())
        assertEquals("Without a gap", listOf(emptySet<Any>()), h.cover.log)
    }

    @Test fun `it goes at once when the user goes to another page`() {
        val h = resting()
        h.show(REELS_WITH_HOME); h.play(2_000)
        assertEquals(reels, h.cover.blank)
        h.show(FEED); h.play(300)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `on a page that fills the window both bars' places stay free`() {
        val h = resting()
        h.show(REELS_WITH_HOME.copy(region = SCREEN)); h.play(2_000)
        assertEquals(listOf(SCREEN.copy(top = 168, bottom = SCREEN.bottom - 168)), h.cover.areas.map { it.region })
    }

    @Test fun `when no press helps it stays empty until the phone's home`() {
        val h = resting()
        h.phone.onTap = {}
        h.phone.onHome = { h.open(LAUNCHER) }
        h.show(REELS_WITH_HOME); h.play(850)
        h.cover.log.clear()
        h.play(30_000)
        assertEquals(1, h.phone.homes)
        assertEquals(listOf(emptySet<Any>()), h.cover.log)
    }

    @Test fun `a detector that switches between two pages doesn't make it flash`() {
        for (every in listOf(200L, 300L, 450L)) {
            val h = resting()
            repeat(30) { h.show(REELS_WITH_HOME); h.play(every); h.show(FEED); h.play(every) }
            assertFalse("$every", h.cover.log.any { it.isNotEmpty() })
        }
    }
}
