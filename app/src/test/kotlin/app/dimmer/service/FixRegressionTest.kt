package app.dimmer.service

import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Ways in which earlier fixes could go wrong. */
class FixRegressionTest {
    private val opening = AppSettings(waitBeforeOpening = true)

    @Test(timeout = 10_000)
    fun repeatedWindowRefusalDoesNotStartANewPairEverySecond() {
        with(Harness(opening).start()) {
            open()
            var batches = 0
            repeat(10) {
                if (pause.showing != null) {
                    batches++
                    // WindowRetry calls hide after its second refusal, just before the wake.
                    pass(999)
                    pause.hide()
                    pass(1)
                } else {
                    pass(1000)
                }
            }
            assertTrue("Retry batches on a still screen: $batches", batches < 5)
        }
    }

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
            change { it.copy(waitBeforeOpening = true) }
            assertTrue("Window queries at one instant: ${phone.windowLooks - start}", phone.windowLooks - start < 20)
        }
    }

    @Test(timeout = 10_000)
    fun aHigherAppCannotMakeThePauseOpenAndCloseOnEachFocusEvent() {
        with(Harness(opening).start()) {
            repeat(6) {
                windows(app(INSTAGRAM), app(DIALER, layer = 2, focused = false))
                assertNull("The dialer covers Instagram", pause.showing)
            }
        }
    }

    @Test(timeout = 10_000)
    fun videoChangesCannotPostponeTheSettledExitCheckForever() {
        with(Harness(blocked(INSTAGRAM_REELS).copy(waitBeforeOpening = true)).start()) {
            open()
            pass(2000)
            assertNotNull(pause.showing)
            phone.windowsWhenFresh = listOf(app(DIALER))
            play(5000)
            assertNull(pause.showing)
        }
    }

    @Test(timeout = 10_000)
    fun ringingCancelsPendingHomeEvenIfInstagramRegainsFocus() {
        with(Harness(opening).start()) {
            open()
            phone.windowsWhenFresh = listOf(app(INSTAGRAM, focused = false))
            pause.tapNotNow()
            pass(50)
            phone.call = CallState.RINGING
            session.onClockOrCallChanged()
            phone.windowsWhenFresh = null
            pass(1200)
            assertEquals(0, phone.homes)
        }
    }

    @Test(timeout = 10_000)
    fun ringingHidesThePauseWhileTheNewDaysUsageIsLoading() {
        with(Harness(opening, startAt = "2026-03-10T23:59:58").start()) {
            open()
            pass(1500)
            usage.slow = 5000
            pass(600)
            phone.call = CallState.RINGING
            session.onClockOrCallChanged()
            pass(1100)
            assertNull(pause.showing)
        }
    }

    @Test(timeout = 10_000)
    fun aMomentaryEmptyWindowListDoesNotLoseNotNow() {
        with(Harness(opening).start()) {
            open()
            phone.windowsWhenFresh = emptyList()
            pause.tapNotNow()
            pass(50)
            phone.windowsWhenFresh = null
            open()
            pass(500)
            assertEquals(1, phone.homes)
        }
    }

    @Test(timeout = 10_000)
    fun splitScreenDoesNotSaveBackForTheNextTimeInstagramGetsFocus() {
        with(Harness(waiting(INSTAGRAM_REELS)).start()) {
            val instagram = app(INSTAGRAM, TOP_HALF)
            val chrome = app(CHROME, BOTTOM_HALF, layer = 2, focused = false)
            windows(instagram, chrome)
            pass(2000)
            show(REELS)
            pass(500)
            pause.startNotNow()
            phone.windows = listOf(instagram.copy(focused = false), chrome.copy(focused = true))
            pause.finishNotNow()
            pass(1500)
            assertEquals(0, phone.homes + phone.backs)
            assertTrue(cover.areas.isNotEmpty())
            windows(instagram, chrome)
            pass(500)
            assertEquals("No delayed navigation on refocus", 0, phone.backs)
        }
    }

    private fun declinedExplore() = Harness(waiting(INSTAGRAM_EXPLORE)).start().apply {
        phone.sections = listOf(EXPLORE)
        open()
        pass(2000)
        pause.tapNotNow()
        pass(500)
        assertEquals(INSTAGRAM_EXPLORE, cover.areas.single().section)
    }

    @Test(timeout = 10_000)
    fun declinedWaitOffersOpen() {
        assertTrue(declinedExplore().cover.areas.single().waiting)
    }

    @Test(timeout = 10_000)
    fun openOnTheCoverBringsBackTheWaitWithoutGrantingAccess() {
        with(declinedExplore()) {
            cover.onOpen(INSTAGRAM_EXPLORE)
            pass(500)
            assertEquals(Target.Part(INSTAGRAM_EXPLORE), pause.showing?.target)
            assertTrue(unlocks.unlocks.value.isEmpty())
        }
    }
}
