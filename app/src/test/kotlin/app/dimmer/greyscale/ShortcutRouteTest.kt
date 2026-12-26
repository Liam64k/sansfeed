package app.dimmer.greyscale

import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_COMPUTER
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_SETUP
import app.dimmer.greyscale.GreyscaleAvailability.READY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutRouteTest {
    private class FakePhone(var targets: String? = COLOR, var type: String? = "0", var enabled: String? = null) : ShortcutRoute.Phone {
        var presses = 0
        /** How long Android takes to carry out a press. Null: never. */
        var delay: Long? = 100
        var accepts = true
        private val arriving = mutableListOf<Long>()
        private var now = 0L
        override fun now() = now
        fun press(): Boolean {
            if (!accepts) return false
            presses++
            delay?.let { arriving += now + it }
            return true
        }
        override fun shortcutTargets() = targets
        override fun type() = type
        override fun enabled() = enabled
        override fun pause(millis: Long) {
            now += millis
            arriving.filter { it <= now }.forEach { arriving -= it; enabled = if (enabled == "1") "0" else "1" }
        }
        val grey get() = enabled == "1" && type == "0"
    }

    private class FakeMemory(override var ours: Boolean = false, var works: Boolean = true) : ShortcutRoute.Memory {
        override var worked = false
        override fun save(ours: Boolean): Boolean { if (works) this.ours = ours; return works }
    }

    private val phone = FakePhone()
    private val memory = FakeMemory()
    private fun route() = ShortcutRoute(phone, memory).apply { connect(phone::press) }

    @Test fun `one press turns grey on and one turns it off`() {
        val route = route()
        assertEquals(READY, route.availability())
        assertTrue(route.turnOn())
        assertTrue(phone.grey)
        assertTrue(memory.ours)
        assertTrue(route.turnOn())
        assertEquals(1, phone.presses)
        assertTrue(route.turnOff())
        assertFalse(phone.grey)
        assertTrue(route.turnOff())
        assertEquals(2, phone.presses)
        route.forget()
        assertFalse(memory.ours)
    }

    @Test fun `never presses a shortcut that could start anything else`() {
        val talkBack = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
        for (targets in listOf(null, "", talkBack, "$COLOR:$talkBack", "$talkBack:$COLOR", "$COLOR:$COLOR", "com.android.server.accessibility/ColorInversion")) {
            for (enabled in listOf(null, "0", "1")) {
                val phone = FakePhone(targets, enabled = enabled)
                val route = ShortcutRoute(phone, FakeMemory(ours = true)).apply { connect(phone::press) }
                assertEquals(NEEDS_SETUP, route.availability())
                assertFalse(route.turnOn())
                route.turnOff()
                assertEquals("$targets", 0, phone.presses)
            }
        }
    }

    @Test fun `never presses for another type of colour correction`() {
        for (type in listOf(null, "11", "12", "13", "-1")) for (enabled in listOf("0", "1")) {
            val phone = FakePhone(type = type, enabled = enabled)
            val route = ShortcutRoute(phone, FakeMemory(ours = true)).apply { connect(phone::press) }
            assertEquals(NEEDS_SETUP, route.availability())
            assertFalse(route.turnOn())
            route.turnOff()
            assertEquals(0, phone.presses)
        }
    }

    @Test fun `grey the user already had stays on`() {
        phone.enabled = "1"
        val route = route()
        assertTrue(route.turnOn())
        assertTrue(route.turnOff())
        assertTrue(phone.grey)
        assertEquals(0, phone.presses)
        assertFalse(memory.ours)
    }

    @Test fun `grey the user turns on after Dimmer's has ended stays on`() {
        val route = route()
        route.turnOn()
        route.turnOff()
        phone.enabled = "1"
        assertTrue(route.turnOff())
        assertTrue(route.turnOn())
        assertTrue(route.turnOff())
        assertTrue(phone.grey)
        assertFalse("A later process would undo it", memory.ours)
    }

    @Test fun `grey the user ended by hand isn't pressed back on when leaving`() {
        val route = route()
        route.turnOn()
        phone.enabled = "0"
        assertTrue(route.turnOff())
        assertFalse(phone.grey)
        assertEquals(1, phone.presses)
    }

    @Test fun `the next process ends grey, once the service runs`() {
        route().turnOn()
        val next = ShortcutRoute(phone, memory)
        assertFalse(next.turnOff())
        assertTrue(phone.grey)
        next.connect(phone::press)
        next.turnOff()
        assertFalse(phone.grey)
        // A press of the earlier process may still be on its way.
        phone.enabled = "1"
        next.turnOff()
        assertFalse(phone.grey)
        phone.pause(60_000)
        assertTrue(next.turnOff())
    }

    @Test fun `the note is on disk before the press`() {
        memory.works = false
        assertFalse(route().turnOn())
        assertEquals(0, phone.presses)
    }

    @Test fun `nothing is pressed without the service`() {
        val route = ShortcutRoute(phone, memory)
        assertFalse(route.turnOn())
        assertFalse(memory.ours)
        route.connect(phone::press)
        route.connect(null)
        assertFalse(route.turnOn())
        assertEquals(0, phone.presses)
    }

    @Test fun `a phone that ignores presses isn't called ready, but is tried again`() {
        phone.delay = null
        val route = route()
        assertFalse(route.turnOn())
        assertEquals("One can get lost", READY, route.availability())
        repeat(100) { phone.pause(5_000); assertFalse(route.turnOn()) }
        assertEquals(4, phone.presses)
        // The setup is right, so it must not ask for that.
        assertEquals(NEEDS_COMPUTER, route.availability())
        assertTrue(route.canTry())
        route.allowOneMore()
        phone.delay = 100
        route.turnOn()
        assertTrue(phone.grey)
        assertEquals(READY, route.availability())
    }

    @Test fun `lost presses on a phone where it has worked change nothing about being ready`() {
        val route = route()
        route.turnOn()
        route.turnOff()
        phone.delay = null
        repeat(20) { route.turnOn(); phone.pause(20_000) }
        assertEquals(READY, route.availability())
    }

    @Test fun `a lost press off is tried again, with pauses`() {
        val route = route()
        route.turnOn()
        phone.delay = null
        repeat(10) { assertFalse(route.turnOff()) }
        assertEquals(2, phone.presses)
        assertTrue(memory.ours)
        repeat(100) { phone.pause(5_000); assertFalse(route.turnOff()) }
        assertEquals(5, phone.presses)
        // The user holds the volume keys.
        phone.enabled = "0"
        assertTrue(route.turnOff())
        assertEquals(5, phone.presses)
    }

    @Test fun `a press refused by Android doesn't count`() {
        phone.accepts = false
        val route = route()
        repeat(5) { assertFalse(route.turnOn()) }
        assertEquals(READY, route.availability())
        phone.accepts = true
        assertTrue(route.turnOn())
    }

    @Test fun `a press that never arrives doesn't keep the note for ever`() {
        phone.delay = null
        val route = route()
        assertFalse(route.turnOn())
        assertFalse(route.turnOff())
        phone.pause(60_000)
        assertTrue(route.turnOff())
        route.forget()
        assertFalse(memory.ours)
    }

    @Test fun `grey the user chooses once it has worked is no missing setup`() {
        val route = route()
        phone.enabled = "1"
        assertEquals(NEEDS_SETUP, route.availability())
        phone.enabled = "0"
        route.turnOn()
        assertEquals(READY, route.availability())
        route.turnOff()
        route.forget()
        phone.enabled = "1"
        assertEquals(READY, route.availability())
        assertTrue(route.turnOff())
        assertTrue(phone.grey)
    }

    @Test fun `changing the shortcut while grey stops Dimmer from pressing`() {
        val route = route()
        route.turnOn()
        phone.targets = "a.b/c"
        assertFalse(route.turnOff())
        assertEquals(1, phone.presses)
        phone.targets = COLOR
        assertTrue(route.turnOff())
        assertFalse(phone.grey)
    }

    private companion object {
        const val COLOR = ShortcutRoute.COLOR_CORRECTION
    }
}
