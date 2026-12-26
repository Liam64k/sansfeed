package app.dimmer.service

import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import org.junit.Assert.*
import org.junit.Test

/** Ways in which earlier fixes could go wrong. */
class FixRegressionTest {
    @Test(timeout = 10_000)
    fun noEndlessScreenReadsWhenAnotherWindowCoversReels() {
        with(Harness(blocked(INSTAGRAM_REELS)).start()) {
            open()
            pass(2000)
            windows(app(INSTAGRAM), app(DIALER, layer = 2, focused = false))
            show(REELS)
            pass(3000)
            val before = phone.reads.size
            pass(10000)
            assertEquals(0, phone.backs)
            assertTrue("Reads behind dialer: ${phone.reads.size - before}", phone.reads.size - before < 5)
        }
    }

    @Test(timeout = 10_000)
    fun disagreeingWindowListsCannotSpinWithoutAdvancingTime() {
        with(Harness(blocked(INSTAGRAM_REELS)).start()) {
            open()
            pass(2000)
            val behind = listOf(app(DIALER, layer = 2), app(INSTAGRAM, focused = false))
            phone.windowsWhenFresh = behind
            val start = phone.windowLooks
            // Bound the stale cache even on the broken implementation, so runCurrent can finish.
            val stale = listOf(app(INSTAGRAM))
            phone.windows = object : List<WindowFacts> by stale {
                override fun iterator() =
                    (if (phone.windowLooks - start < 100) stale else behind).iterator()
            }
            change { blocked(INSTAGRAM_REELS, INSTAGRAM_EXPLORE) }
            assertTrue("Window queries at one instant: ${phone.windowLooks - start}", phone.windowLooks - start < 20)
        }
    }

    @Test(timeout = 10_000)
    fun changesCannotPostponeTheSettledExitCheckForever() {
        with(Harness(blocked(INSTAGRAM_EXPLORE)).start()) {
            phone.sections = listOf(EXPLORE)
            open()
            pass(2000)
            assertTrue(cover.areas.isNotEmpty())
            // Only a fresh list shows the dialer, and Android no longer hands over the window beneath it.
            phone.windowsWhenFresh = listOf(app(DIALER))
            phone.readable = false
            play(5000)
            assertTrue(cover.areas.isEmpty())
        }
    }

    @Test(timeout = 10_000)
    fun aHigherAppCannotMakeTheCoverOpenAndCloseOnEachFocusEvent() {
        with(Harness(blocked(INSTAGRAM_EXPLORE).copy(greyscale = GreyscaleMode.WHOLE_APP)).start()) {
            phone.sections = listOf(EXPLORE)
            repeat(6) {
                windows(app(INSTAGRAM), app(DIALER, layer = 2, focused = false))
                pass(300)
                assertTrue("The dialer covers Instagram", cover.areas.isEmpty())
                assertFalse(grey.on)
            }
        }
    }
}
