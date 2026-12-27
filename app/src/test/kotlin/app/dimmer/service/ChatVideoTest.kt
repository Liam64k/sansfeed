package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A short video that someone sent is blocked like the others, and the way out is the chat it was opened from. */
class ChatVideoTest {
    private val video = REELS.copy(fromChat = true)
    private val reels = setOf(INSTAGRAM_REELS)

    private fun inChat() = Harness(blocked(INSTAGRAM_REELS)).start().apply { open(); pass(6_000) }

    @Test fun `it is empty at once and one Back returns to the chat`() {
        val h = inChat()
        var backAt = 0L
        h.phone.onBack = { backAt = h.now(); h.show() }
        val openedAt = h.now()
        h.show(video); h.play(100)
        assertEquals("Can't be watched or scrolled", reels, h.cover.blank)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        while (h.phone.backs == 0) h.play(50)
        assertTrue("${backAt - openedAt} ms", backAt - openedAt <= 500)
        h.play(300)
        assertTrue("The chat is free", h.cover.areas.isEmpty())
        h.play(60_000)
        assertEquals("Empty once, and never the chat", listOf(reels, emptySet()), h.cover.log)
        assertEquals(listOf(1, 0, 0), listOf(h.phone.backs, h.phone.taps, h.phone.homes))
    }

    @Test fun `when Back does nothing it stays empty, and the app isn't left`() {
        for (page in listOf(video, video.copy(tap = HOME_TAB))) {
            val h = inChat()
            h.show(page); h.play(120_000)
            assertEquals(listOf(1, 0, 0), listOf(h.phone.backs, h.phone.taps, h.phone.homes))
            assertEquals("Without a gap", listOf(reels), h.cover.log)
            h.show(); h.play(1_000)
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `opened from a notification it gets one Back, never a second`() {
        for (closes in listOf(true, false)) for (late in listOf(0L, 700L, 1_300L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.windows(app(CHROME)); h.pass(5_000)
            h.phone.sections = listOf(video); h.open()
            while (h.phone.backs == 0) h.play(50)
            h.play(late)
            if (closes) h.windows(app(CHROME))
            h.play(30_000)
            assertEquals("$closes, $late", listOf(1, 0), listOf(h.phone.backs, h.phone.homes))
        }
    }

    @Test fun `also when Android refuses Back`() {
        val h = inChat()
        h.phone.refusesBack = true
        h.show(video); h.play(60_000)
        assertEquals(0, h.phone.homes)
        assertEquals(listOf(reels), h.cover.log)
    }

    @Test fun `a slow app doesn't get a second Back in the chat`() {
        for (late in listOf(300L, 700L, 1_100L, 1_550L, 3_100L, 6_000L)) {
            val h = inChat()
            h.show(video)
            while (h.phone.backs == 0) h.play(50)
            h.play(late); h.show(); h.play(30_000)
            assertEquals("$late", 1, h.phone.backs)
        }
    }

    @Test fun `also when the check whether the video has gone is wrong or gives no answer`() {
        for (answer in listOf({ true }, null)) for (late in listOf(300L, 700L, 1_100L, 1_550L, 3_100L, 6_000L)) for (read in listOf(0L, 300, 700)) {
            val h = inChat()
            h.phone.hasGone = answer
            h.phone.readTakes = read
            h.show(video)
            while (h.phone.backs == 0) h.play(50)
            h.play(late); h.show(); h.play(30_000)
            assertEquals("$late, reads $read, ${answer?.invoke()}", listOf(1, 0), listOf(h.phone.backs, h.phone.homes))
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    /** How long after the video opened it was empty, with something that happens [during] its first read. */
    private fun emptyAfter(read: Long, during: Harness.() -> Unit): Long? {
        val h = inChat()
        h.phone.readTakes = read
        val openedAt = h.now()
        h.show(video)
        while (h.phone.freshReads.none { it >= openedAt }) h.pass(10)
        h.pass(read / 2); h.during()
        while (h.cover.blank.isEmpty() && h.now() < openedAt + 5_000) h.pass(10)
        return h.now() - h.phone.freshReads.first { it >= openedAt }
    }

    @Test fun `the first read that finds it is enough, though the app changes or reports a window meanwhile`() {
        for (read in listOf(150L, 390, 700)) for (during in listOf<Harness.() -> Unit>({ session.onContent(INSTAGRAM) }, { session.onWindows(fresh = true) }, { mainBusyUntil = now() + read / 2 + 50 })) {
            val after = emptyAfter(read, during)!!
            assertTrue("$after ms, reads $read", after <= read + 80)
        }
    }

    @Test fun `who is back in the chat before the read ends never sees it empty`() {
        for (read in listOf(150L, 390, 700, 1_500)) {
            val h = inChat()
            h.phone.readTakes = read
            h.show(video)
            val reads = h.phone.freshReads.size
            while (h.phone.freshReads.size == reads) h.pass(10)
            // The read has the video already, and the check after it asks the video itself.
            h.pass(read / 2)
            var ended = false
            h.phone.duringRead = { ended = true; h.phone.hasGone = { true }; h.phone.sections = emptyList() }
            h.session.onContent(INSTAGRAM)
            while (!ended) h.pass(5)
            h.pass(30)
            repeat(200) { assertEquals("reads $read", emptySet<Section>(), h.cover.blank); h.play(50) }
        }
    }

    @Test fun `the chat is free when the video has gone, before a read has seen that`() {
        for (read in listOf(60L, 700, 1_500)) {
            val h = inChat()
            var hasGone = false
            h.phone.hasGone = { hasGone }
            h.phone.hasGaps = true
            h.phone.readTakes = read
            h.show(video)
            while (h.phone.backs == 0) h.play(50)
            h.play(300)
            h.show(); hasGone = true
            val gone = h.now()
            while (h.cover.blank.isNotEmpty() && h.now() < gone + 5_000) h.play(25)
            assertTrue("${h.now() - gone} ms, reads $read", h.now() - gone <= 100)
            h.play(10_000)
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `opening it again and again leads back to the chat, never out of the app`() {
        val h = inChat()
        h.phone.onBack = { h.show() }
        repeat(20) { h.show(video); h.play(700); h.show(); h.play(500) }
        assertEquals(listOf(0, 0), listOf(h.phone.taps, h.phone.homes))
        assertTrue("${h.phone.backs}", h.phone.backs >= 5)
    }

    @Test fun `an app that opens on it goes back to the chat as well`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(video)
        h.phone.onBack = { h.show() }
        h.open(); h.play(1_000)
        assertEquals(1, h.phone.backs)
        h.play(30_000)
        assertEquals(listOf(1, 0), listOf(h.phone.backs, h.phone.homes))
    }

    @Test fun `beside another app in use it is only empty`() {
        val h = inChat()
        h.phone.sections = listOf(video)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)); h.play(10_000)
        assertEquals(0, h.phone.backs + h.phone.homes)
        assertEquals(reels, h.cover.blank)
    }

    @Test fun `nothing happens when short videos are allowed`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start().apply { open(); pass(6_000) }
        h.show(video); h.play(20_000)
        assertEquals(0, h.phone.backs)
        assertTrue(h.cover.log.isEmpty())
    }
}
