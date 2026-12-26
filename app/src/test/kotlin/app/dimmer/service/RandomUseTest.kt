package app.dimmer.service

import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Thousands of random events in odd orders. The rules that must always hold are checked after each one. */
class RandomUseTest {

    @Test fun `nothing lands on the wrong app, whatever happens`() = repeat(150) { seed -> run(seed) }

    private fun run(seed: Int) {
        val random = Random(seed)
        val base = blocked(Section.INSTAGRAM_REELS).let {
            it.copy(sections = it.sections + (Section.INSTAGRAM_EXPLORE to SectionMode.WAIT), waitBeforeOpening = random.nextBoolean(),
                unlockMinutes = 5, greyscale = GreyscaleMode.entries.random(random), dailyLimitMinutes = 15)
        }
        val h = Harness(base).start()
        val removed = h.settings.value.copy(apps = emptyMap())
        val added = h.settings.value
        var inFront = 0L
        fun mayAct() = h.phone.usable && h.phone.call != CallState.RINGING &&
            h.phone.windows.any { it.packageName == INSTAGRAM && !it.pictureInPicture && it.focused }
        h.phone.onBack = {
            assertTrue("Back outside the app, seed $seed", mayAct())
            assertNull("Back into Dimmer's own pause, seed $seed", h.pause.showing)
        }
        val waits = listOf(1L, 20, 90, 160, 400, 900, 2_500, 20_000, 70_000)
        repeat(250) {
            when (random.nextInt(18)) {
                0, 1, 2 -> h.windows(app(INSTAGRAM))
                3 -> h.windows(app(LAUNCHER))
                4 -> h.windows(app(DIALER))
                5 -> h.windows(shade(), app(INSTAGRAM, focused = false))
                6 -> h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
                7 -> h.windows(app(INSTAGRAM, layer = 2, id = random.nextInt(5)))
                8 -> h.windows()
                9 -> h.windows(app(INSTAGRAM), keyboard())
                10, 11 -> h.show(listOf(REELS, REELS_NO_REGION).random(random))
                12 -> h.show(EXPLORE)
                13 -> h.show()
                14 -> if (h.pause.showing != null) when (random.nextInt(3)) {
                    0 -> h.pause.tapOpen()
                    1 -> h.pause.tapNotNow()
                    else -> h.pause.startNotNow()
                }
                15 -> { h.phone.usable = random.nextBoolean(); h.session.onWindows() }
                16 -> { h.phone.call = CallState.entries.random(random); h.session.onClockOrCallChanged() }
                17 -> h.settings.value = if (random.nextInt(3) == 0) removed else added
            }
            h.phone.complete = random.nextInt(5) > 0
            h.phone.readable = random.nextInt(8) > 0
            val wait = waits.random(random)
            h.pass(0)
            val here = h.phone.usable && h.settings.value.apps.isNotEmpty() && h.phone.windows.any { it.packageName == INSTAGRAM }
            // With no windows at all or only the shade, the last visit still stands.
            val left = !h.phone.usable || h.settings.value.apps.isEmpty() || h.phone.windows.isNotEmpty() && !here
            if (left || h.phone.call == CallState.RINGING) {
                assertNull("Pause after leaving, seed $seed", h.pause.showing)
                assertTrue("Cover after leaving, seed $seed", h.cover.areas.isEmpty())
            }
            if (left) assertFalse("Grey after leaving, seed $seed", h.grey.on)
            if (here) inFront += wait
            h.pass(wait)
            h.pause.finishNotNow()
        }
        h.settings.value = added
        h.phone.usable = true
        h.windows(app(LAUNCHER)); h.pass(1_000)
        val counted = h.usage.saved.value.filterKeys { it.first == SocialApp.INSTAGRAM }.values.sum()
        assertTrue("Counted $counted of $inFront, seed $seed", counted <= inFront)
        val backs = h.phone.backs
        h.pass(600_000)
        assertEquals(backs, h.phone.backs)
        assertFalse("Back while the pause still had the focus, seed $seed", "lost back" in h.phone.log)
        h.session.stop(); h.pass(0)
    }
}
