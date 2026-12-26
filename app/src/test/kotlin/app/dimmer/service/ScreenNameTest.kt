package app.dimmer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenNameTest {
    private val name = ScreenName { packageName, className -> packageName == INSTAGRAM && className.endsWith("Activity") }
    private fun window(id: Int, packageName: String = INSTAGRAM) = AppWindow(id, packageName, SCREEN)

    @Test fun `an activity is remembered for its own window only`() {
        name.onWindowEvent(1, INSTAGRAM, "MainActivity")
        assertEquals("MainActivity", name.of(window(1)))
        assertNull(name.of(window(2)))
        assertNull(name.of(window(1, YOUTUBE)))
    }

    @Test fun `dialogs, popups and plain views are skipped`() {
        name.onWindowEvent(1, INSTAGRAM, "MainActivity")
        name.onWindowEvent(2, INSTAGRAM, "android.app.Dialog")
        name.onWindowEvent(1, INSTAGRAM, "android.widget.FrameLayout")
        name.onWindowEvent(3, "app.dimmer", "PauseActivity")
        assertNull(name.of(window(2)))
        assertEquals("MainActivity", name.of(window(1)))
    }

    @Test fun `a missed event gives nothing, not the screen before`() {
        name.onWindowEvent(1, INSTAGRAM, "MainActivity")
        name.onWindowEvent(2, INSTAGRAM, "ReelActivity")
        assertNull("Back on the first window without an event", name.of(window(1)))
    }

    @Test fun `it is forgotten when the visit ends`() {
        name.onWindowEvent(1, INSTAGRAM, "MainActivity")
        name.forget(YOUTUBE)
        assertEquals("Not the app that was left", "MainActivity", name.of(window(1)))
        name.forget(INSTAGRAM)
        assertNull(name.of(window(1)))
        val h = Harness().start()
        h.open(); h.open(LAUNCHER)
        assertEquals(1, h.phone.log.count { it == "forget $INSTAGRAM" })
    }

    @Test fun `it is forgotten when its window closes, but not before the window is listed`() {
        name.onWindowEvent(1, INSTAGRAM, "StoryActivity")
        name.onWindows(listOf(8))
        assertEquals("The event came first", "StoryActivity", name.of(window(1)))
        name.onWindows(listOf(1, 8))
        name.onWindows(listOf(8))
        assertNull(name.of(window(1)))
    }

    @Test fun `events without a window or a class are ignored`() {
        name.onWindowEvent(-1, INSTAGRAM, "MainActivity")
        name.onWindowEvent(1, INSTAGRAM, null)
        name.onWindowEvent(1, null, "MainActivity")
        assertNull(name.of(window(1)))
    }
}
