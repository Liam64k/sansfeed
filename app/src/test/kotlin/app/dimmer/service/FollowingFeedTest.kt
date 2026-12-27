package app.dimmer.service

import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowingFeedTest {
    private val titled = SUGGESTED.copy(tap = MENU)
    /** The title is out of sight, so it can be either feed. */
    private val untitled = SUGGESTED.copy(escape = Escape.COVER, tap = null)
    private val feed = FollowingFeed()

    private fun read(found: Detection?, onHome: Boolean = found != null, window: Int = 1, sure: Boolean = true) =
        feed.read(found, onHome, window, sure)

    @Test fun `a tab is pressed twice at most, and not at all after it worked`() {
        repeat(2) { assertTrue(feed.mayPress(TapStep.ONLY, 0)); feed.pressed(TapStep.ONLY, 0); read(SUGGESTED) }
        assertFalse(feed.mayPress(TapStep.ONLY, 0))
        feed.renew()
        read(SUGGESTED); feed.pressed(TapStep.ONLY, 0)
        read(null)
        assertFalse("One read can miss it", feed.done)
        read(null)
        assertTrue(feed.done)
        read(SUGGESTED)
        assertFalse("The user went back", feed.mayPress(TapStep.ONLY, 0))
    }

    @Test fun `opening the menu isn't getting there, and there are three presses in all`() {
        read(titled); feed.pressed(TapStep.OPENS_MENU, 0)
        repeat(3) { read(null) }
        assertFalse(feed.done)
        repeat(2) { assertTrue(feed.mayPress(TapStep.IN_MENU, 0)); feed.pressed(TapStep.IN_MENU, 0) }
        assertFalse(feed.mayPress(TapStep.IN_MENU, 0))
        assertFalse("No second menu once a row was pressed", feed.mayPress(TapStep.OPENS_MENU, 0))
        feed.renew()
        repeat(2) { assertTrue(feed.mayPress(TapStep.OPENS_MENU, 0)); feed.pressed(TapStep.OPENS_MENU, 0) }
        assertFalse(feed.mayPress(TapStep.OPENS_MENU, 0))
        assertTrue(feed.mayPress(TapStep.IN_MENU, 0)); feed.pressed(TapStep.IN_MENU, 0)
        assertFalse(feed.mayPress(TapStep.IN_MENU, 0))
    }

    @Test fun `what came between counts for half a miss`() {
        repeat(6) { assertTrue(feed.mayPress(TapStep.ONLY, 0)); feed.missed(surely = false) }
        assertFalse(feed.mayPress(TapStep.ONLY, 0))
    }

    @Test fun `another window without leaving the app is no new start`() {
        read(titled); repeat(2) { feed.pressed(TapStep.OPENS_MENU, 0) }
        read(titled, window = 2)
        assertFalse(feed.mayPress(TapStep.OPENS_MENU, 0))
        feed.left(1_000); feed.opened(2_000)
        read(titled, window = 3)
        assertTrue("The app started again", feed.mayPress(TapStep.OPENS_MENU, 0))
    }

    @Test fun `blocking it again starts anew`() {
        feed.blocked(true); read(titled); repeat(2) { feed.pressed(TapStep.OPENS_MENU, 0) }
        feed.blocked(true)
        assertFalse(feed.mayPress(TapStep.OPENS_MENU, 0))
        feed.blocked(false); feed.blocked(true)
        assertTrue(feed.mayPress(TapStep.OPENS_MENU, 0))
    }

    @Test fun `three misses are enough`() {
        repeat(3) { assertTrue(feed.mayPress(TapStep.ONLY, 0)); feed.missed() }
        assertFalse(feed.mayPress(TapStep.ONLY, 0))
    }

    @Test fun `a followed feed stays one without its title, until the suggested one is certain`() {
        read(untitled)
        assertFalse("Never confirmed", feed.isFollowed)
        read(null, onHome = true)
        assertTrue(feed.isFollowed)
        repeat(5) { read(untitled) }
        read(null) // Another tab of the app.
        read(null, onHome = true, sure = false)
        assertTrue(feed.isFollowed)
        read(titled)
        assertFalse(feed.isFollowed)
        read(untitled)
        assertFalse(feed.isFollowed)
    }

    @Test fun `an unsure read confirms nothing`() {
        read(null, onHome = true, sure = false)
        assertFalse(feed.isFollowed)
    }

    @Test fun `only an app that started again or was away for long is opened anew`() {
        read(titled); read(null, onHome = true)
        feed.left(1_000); feed.opened(20_000)
        assertTrue(feed.done && feed.isFollowed)
        feed.left(21_000); feed.opened(60_000)
        assertFalse(feed.done)
        assertFalse("What was seen a minute ago is no proof", feed.isFollowed)
        read(null, onHome = true)
        assertTrue(feed.isFollowed)
        feed.left(61_000); feed.opened(62_000)
        read(untitled, window = 2)
        assertFalse("Its first page isn't known", feed.isFollowed)
        assertTrue(feed.mayPress(TapStep.OPENS_MENU, 0))
    }

    @Test fun `the menu's own window isn't another start of the app`() {
        read(titled); feed.pressed(TapStep.OPENS_MENU, 0)
        read(SUGGESTED.copy(region = null, tap = FOLLOWING_ROW), window = 2)
        read(SUGGESTED.copy(region = null, tap = null), window = 2)
        feed.pressed(TapStep.OPENS_MENU, 0)
        read(titled)
        assertEquals(false, feed.mayPress(TapStep.OPENS_MENU, 0))
    }

    @Test fun `the page is empty for 4 s at most until the first press, and 2500 ms after it`() {
        read(titled)
        assertTrue(feed.isSwitching(1_000))
        assertTrue(feed.mayPress(TapStep.OPENS_MENU, 4_900)); feed.pressed(TapStep.OPENS_MENU, 4_900)
        assertTrue(feed.isSwitching(7_300))
        assertFalse(feed.isSwitching(7_400))
        assertFalse("In plain sight", feed.mayPress(TapStep.OPENS_MENU, 7_400))
    }

    @Test fun `a switch that takes too long to begin isn't begun until they open the app again`() {
        read(titled)
        assertTrue(feed.isSwitching(1_000))
        assertFalse(feed.mayPress(TapStep.OPENS_MENU, 5_000))
        feed.left(6_000); feed.opened(7_000)
        assertTrue(feed.mayPress(TapStep.OPENS_MENU, 7_000))
    }
}
