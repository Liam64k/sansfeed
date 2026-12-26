package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.within
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back is pressed at most twice for one stay in a section, and never at the wrong app. */
class BackTest {
    private val blockReels = blocked(Section.INSTAGRAM_REELS)

    @Test fun `a blocked section is left with one Back`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.onBack = { h.show() }
        h.show(REELS); h.pass(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(listOf(Section.INSTAGRAM_REELS), h.notices)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `Back that doesn't leave is tried twice, then the section is covered for good`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS)
        h.play(60_000)
        assertEquals(2, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        assertEquals("Said once", 1, h.notices.size)
    }

    @Test fun `with nothing to cover it stops after two tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS_NO_REGION)
        h.play(60_000)
        assertEquals(2, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
        assertEquals(0, h.phone.homes)
    }

    @Test fun `the second try waits for the screen to settle and is judged on a newer read`() {
        val h = Harness(blockReels).start()
        val times = mutableListOf<Long>()
        h.phone.onBack = { times += h.now() }
        h.open(); h.pass(5_000); h.show(REELS)
        h.play(5_000)
        assertTrue("$times", times[1] - times[0] >= 600)
        assertTrue(h.phone.reads.any { it >= times[0] + 600 && it <= times[1] })
    }

    @Test fun `a slow screen change doesn't cause a second Back`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS)
        h.play(200)
        assertEquals(1, h.phone.backs)
        h.play(300)
        h.show()
        h.play(10_000)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `losing the section for a moment doesn't give new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        repeat(20) {
            h.show(REELS); h.play(700)
            h.show(); h.play(700)
        }
        assertEquals(2, h.phone.backs)
    }

    @Test fun `incomplete reads don't give new tries quickly`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        repeat(10) {
            h.phone.complete = true
            h.show(REELS); h.play(700)
            h.phone.complete = false
            h.show(); h.play(3_000)
        }
        assertEquals(2, h.phone.backs)
    }

    @Test fun `failed reads are neither proof nor a reason to act`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertEquals(2, h.phone.backs)
        h.phone.readable = false
        h.play(20_000)
        assertEquals(2, h.phone.backs)
        assertTrue("A cover that can't be checked is taken down", h.cover.areas.isEmpty())
        h.phone.readable = true
        h.play(6_000)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
    }

    @Test fun `an app that can't be read is tried less and less often`() {
        val h = Harness(blockReels).start()
        h.phone.readable = false
        h.open(); h.pass(30_000)
        val before = h.phone.reads.size
        assertTrue("$before", before <= 7)
        h.pass(600_000)
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before in 10..21)
        h.phone.readable = true
        h.show(REELS); h.play(1_000)
        assertTrue("The next change is read again", h.phone.reads.size > before)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
    }

    @Test fun `a read that is waiting is dropped when no setting needs it any more`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.session.onContent(INSTAGRAM); h.pass(0)
        h.session.onContent(INSTAGRAM)
        val before = h.phone.reads.size
        h.change { app.dimmer.core.model.AppSettings() }
        h.pass(5_000)
        assertEquals(before, h.phone.reads.size)
    }

    @Test fun `coming back to the section later gets new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.onBack = { h.show() }
        repeat(3) {
            h.show(REELS); h.play(1_000)
            h.play(4_000)
        }
        assertEquals(3, h.phone.backs)
        assertEquals(3, h.notices.size)
    }

    @Test fun `leaving the section takes the cover down`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertTrue(h.cover.areas.isNotEmpty())
        h.show(); h.play(1_300)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a link from another app gets one Back, never a second`() {
        val h = Harness(blockReels).start()
        h.open(CHROME); h.pass(5_000)
        h.phone.sections = listOf(REELS)
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        // Somewhere else in the app first, so the usual two tries apply again.
        h.show(); h.play(3_000)
        h.show(REELS); h.play(10_000)
        assertEquals(3, h.phone.backs)
    }

    @Test fun `a link whose Back returns to the other app ends there`() {
        val h = Harness(blockReels).start()
        h.open(CHROME); h.pass(5_000)
        h.phone.onBack = { h.open(CHROME) }
        h.phone.sections = listOf(REELS)
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a new window of the same app voids what was read in the old one`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        val dialog = app(INSTAGRAM, layer = 2, id = 77)
        h.phone.duringRead = {
            h.phone.duringRead = {}
            h.phone.windows = listOf(dialog)
            h.phone.sections = emptyList()
        }
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `a new window of the same app takes the cover down but gives no new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertTrue(h.cover.areas.isNotEmpty())
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        assertTrue(h.cover.areas.isEmpty())
        h.play(5_000); h.open(); h.play(5_000)
        assertEquals(2, h.phone.backs)
    }

    @Test fun `an app that opens on the section is covered, because Back would close it every time`() {
        val h = Harness(blockReels).start()
        // A start screen first, then the section.
        h.phone.screen = app.dimmer.core.screen.ScreenNode()
        h.open(); h.play(4_000)
        h.phone.screen = app.dimmer.core.screen.ScreenNode(children = List(40) { app.dimmer.core.screen.ScreenNode() })
        h.show(REELS); h.play(10_000)
        assertEquals(0, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        // The tabs still work. After another screen there is something to go back to.
        h.show(); h.play(3_000)
        assertTrue(h.cover.areas.isEmpty())
        h.phone.onBack = { h.show() }
        h.show(REELS); h.play(5_000)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `without an area to cover, an app that opens on the section stays open`() {
        val h = Harness(blockReels).start()
        h.phone.sections = listOf(REELS_NO_REGION)
        h.open(); h.play(10_000)
        assertEquals(0, h.phone.backs)
        assertEquals(0, h.phone.homes)
    }

    @Test fun `a dialog over the section gives no new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        repeat(5) {
            h.phone.windowClass = null
            h.phone.sections = emptyList()
            h.windows(app(INSTAGRAM, layer = 2, id = 77)); h.play(4_000)
            assertTrue(h.cover.areas.isEmpty())
            h.phone.windowClass = "MainActivity"
            h.phone.sections = listOf(REELS)
            h.open(); h.play(4_000)
        }
        assertEquals(2, h.phone.backs)
    }

    @Test fun `another screen of the app in its own window does end the stay`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        h.phone.windowClass = "ProfileActivity"
        h.phone.sections = emptyList()
        h.windows(app(INSTAGRAM, id = 78)); h.play(3_000)
        h.phone.sections = listOf(REELS)
        h.open(); h.play(400)
        assertEquals(3, h.phone.backs)
    }

    @Test fun `a cover doesn't flicker when its area is lost for a moment`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(1_000)
        repeat(10) {
            h.show(EXPLORE.copy(region = null).takeIf { _ -> it % 2 == 0 } ?: REELS_NO_REGION)
            repeat(8) { h.play(50); assertEquals(EXPLORE.region, h.cover.areas.single().region) }
            h.show(EXPLORE); h.play(500)
        }
    }

    @Test fun `a cover goes about a second after its area was last found`() {
        for (change in listOf<(Harness) -> Unit>({ it.phone.sections = emptyList() }, { it.phone.readable = false })) {
            val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
            h.phone.sections = listOf(EXPLORE)
            h.open(); h.play(5_000)
            change(h)
            h.pass(1_300) // Android reports nothing.
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `a cover stays on a screen where nothing changes`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(1_000)
        repeat(100) { h.pass(100); assertEquals(1, h.cover.areas.size) }
        assertTrue("${h.phone.reads.size}", h.phone.reads.size < 30)
    }

    @Test fun `allowing a covered section takes the cover down at once`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(1_000)
        h.change { app.dimmer.core.model.AppSettings() }
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `the app is left while the screen is being read`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.duringRead = { h.phone.windows = listOf(app(YOUTUBE)) }
        h.show(REELS); h.pass(5_000)
        assertEquals(0, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `Android's window list is out of date when Back is about to be pressed`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.windowsWhenFresh = listOf(app(DIALER))
        h.show(REELS); h.pass(5_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `switching away and back quickly never presses Back in the other app`() {
        val h = Harness(blockReels).start()
        h.phone.onBack = { assertEquals(INSTAGRAM, h.phone.windows.single().packageName) }
        h.phone.sections = listOf(REELS)
        repeat(30) {
            h.open(); h.pass(37L * it % 200)
            h.open(CHROME); h.pass(53L * it % 170)
        }
        h.open(CHROME)
        val before = h.phone.backs
        h.pass(60_000)
        assertEquals(before, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `no Back while typing, but as soon as the keyboard closes`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.windows(app(INSTAGRAM), keyboard())
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
        h.open(); h.pass(300)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `the notification shade gets no Back and the tries are remembered`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(200)
        assertEquals(1, h.phone.backs)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.play(5_000)
        h.windows(shade()); h.play(5_000)
        assertEquals(1, h.phone.backs)
        h.open(); h.play(20_000)
        assertEquals(2, h.phone.backs)
    }

    @Test fun `a permission question gets no Back and the tries are remembered`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(200)
        h.windows(app("com.google.android.permissioncontroller")); h.play(5_000)
        assertEquals(1, h.phone.backs)
        h.open(); h.play(20_000)
        assertEquals(2, h.phone.backs)
    }

    @Test fun `split screen next to another app covers instead of pressing Back there`() {
        val h = Harness(blockReels).start()
        h.phone.sections = listOf(REELS)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
        h.play(5_000)
        assertEquals(0, h.phone.backs)
        assertEquals(VIDEO.within(TOP_HALF), h.cover.areas.single().region)
        // Going back there by using this half works as usual.
        h.show(); h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false))
        h.play(4_000)
        h.show(REELS); h.play(500)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `picture in picture is not being in the app`() {
        val h = Harness(others = mapOf(SocialApp.YOUTUBE to blocked(Section.YOUTUBE_SHORTS))).start()
        h.phone.sections = listOf(app.dimmer.core.screen.Detection(Section.YOUTUBE_SHORTS, app.dimmer.core.screen.Escape.GO_BACK, VIDEO))
        h.windows(app(LAUNCHER), app(YOUTUBE, Bounds(600, 1800, 1000, 2000), layer = 9, focused = false, pip = true))
        h.play(5_000, packageName = YOUTUBE)
        assertEquals(0, h.phone.backs)
        assertEquals(0, h.phone.reads.size)
    }

    @Test fun `turning the phone many times doesn't add tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        repeat(10) {
            val wide = Bounds(0, 0, 2400, 1080)
            h.phone.windows = emptyList(); h.session.onScreenChanged()
            assertTrue("The old area is wrong now", h.cover.areas.isEmpty())
            h.pass(100)
            h.windows(app(INSTAGRAM, if (it % 2 == 0) wide else SCREEN)); h.play(1_000)
        }
        assertEquals(2, h.phone.backs)
    }

    @Test fun `a rule that fails does nothing`() {
        val h = Harness(blockReels).start()
        h.detectorFails = true
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
        assertNull(h.pause.showing)
    }

    @Test fun `ringing holds everything until it stops`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.call = CallState.RINGING
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
        h.phone.call = CallState.NONE
        h.phone.onBack = { h.show() }
        h.play(1_500)
        assertEquals(1, h.phone.backs)
    }
}

private typealias Bounds = app.dimmer.core.screen.Bounds
