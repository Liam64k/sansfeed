package app.dimmer.greyscale

import app.dimmer.greyscale.ColorCorrectionRoute.Saved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorCorrectionRouteTest {
    private class FakePhone(var enabled: String?, var mode: String?) : ColorCorrectionRoute.Phone {
        val writes = mutableListOf<String>()
        var writesLeft = Int.MAX_VALUE
        override var granted = true
        override fun enabled() = enabled
        override fun mode() = mode
        override fun setEnabled(value: String?): Boolean {
            if (writesLeft-- <= 0) return false
            enabled = value; writes += "enabled=$value"; return true
        }
        override fun setMode(value: String?): Boolean {
            if (writesLeft-- <= 0) return false
            mode = value; writes += "mode=$value"; return true
        }
        val state get() = enabled to mode
    }

    private class FakeMemory(override var saved: Saved? = null, var works: Boolean = true) : ColorCorrectionRoute.Memory {
        override fun save(value: Saved?): Boolean { if (works) saved = value; return works }
    }

    private val grey = "1" to "0"

    @Test fun `restores a phone that never used colour correction`() {
        val phone = FakePhone(null, null)
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        assertTrue(route.turnOn())
        assertEquals(grey, phone.state)
        assertTrue(route.turnOff())
        assertEquals(null to null, phone.state)
        route.forget()
        assertNull(memory.saved)
    }

    @Test fun `restores the user's own colour correction`() {
        val phone = FakePhone("1", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        assertEquals(grey, phone.state)
        route.turnOff()
        assertEquals("1" to "12", phone.state)
        // The type comes back first, so the screen goes straight from grey to the user's correction.
        assertEquals(listOf("mode=0", "enabled=1", "mode=12", "enabled=1"), phone.writes)
    }

    @Test fun `restores a chosen type that was switched off without showing it`() {
        val phone = FakePhone("0", "11")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        route.turnOff()
        assertEquals("0" to "11", phone.state)
        assertEquals(listOf("enabled=0", "mode=11"), phone.writes.takeLast(2))
    }

    @Test fun `never touches grey the user turned on`() {
        val phone = FakePhone("1", "0")
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        assertTrue(route.turnOn())
        assertNull(memory.saved)
        assertTrue(route.turnOff())
        assertEquals(grey, phone.state)
        assertTrue(phone.writes.isEmpty())
    }

    @Test fun `a new process restores what the old one saved`() {
        val phone = FakePhone("1", "13")
        val memory = FakeMemory()
        ColorCorrectionRoute(phone, memory).turnOn()
        assertTrue(ColorCorrectionRoute(phone, memory).turnOff())
        assertEquals("1" to "13", phone.state)
    }

    @Test fun `turning on again after a crash keeps the first saved setting`() {
        val phone = FakePhone("1", "13")
        val memory = FakeMemory()
        ColorCorrectionRoute(phone, memory).turnOn()
        val next = ColorCorrectionRoute(phone, memory)
        next.turnOn()
        next.turnOff()
        assertEquals("1" to "13", phone.state)
    }

    @Test fun `changes nothing if the old setting can't be saved`() {
        val phone = FakePhone("1", "12")
        assertFalse(ColorCorrectionRoute(phone, FakeMemory(works = false)).turnOn())
        assertEquals("1" to "12", phone.state)
        assertTrue(phone.writes.isEmpty())
    }

    @Test fun `stopped at any point while turning on, recovery restores everything`() {
        for (old in listOf<Pair<String?, String?>>("0" to "12", "1" to "12", null to null)) {
            for (writes in 0..2) {
                val phone = FakePhone(old.first, old.second).apply { writesLeft = writes }
                val memory = FakeMemory()
                ColorCorrectionRoute(phone, memory).turnOn()
                phone.writesLeft = Int.MAX_VALUE
                assertTrue(ColorCorrectionRoute(phone, memory).turnOff())
                assertEquals("$old after $writes writes", old, phone.state)
            }
        }
    }

    @Test fun `stopped at any point while restoring, trying again finishes it`() {
        for (old in listOf<Pair<String?, String?>>("0" to "12", "1" to "12", "0" to "0")) {
            for (writes in 0..1) {
                val phone = FakePhone(old.first, old.second)
                val memory = FakeMemory()
                ColorCorrectionRoute(phone, memory).turnOn()
                phone.writesLeft = writes
                ColorCorrectionRoute(phone, memory).turnOff()
                phone.writesLeft = Int.MAX_VALUE
                ColorCorrectionRoute(phone, memory).turnOff()
                assertEquals("$old after $writes writes", old, phone.state)
            }
        }
    }

    @Test fun `a setting the user changed meanwhile wins`() {
        val phone = FakePhone("0", "12")
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        route.turnOn()
        phone.mode = "11"
        route.turnOff()
        assertEquals("1" to "11", phone.state)
        route.forget()
        assertNull(memory.saved)
    }

    @Test fun `if the user switched colour correction off it stays off`() {
        val phone = FakePhone("1", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        phone.enabled = "0"
        route.turnOff()
        assertEquals("0" to "12", phone.state)
    }

    @Test fun `an old note never overwrites a newer setting`() {
        val phone = FakePhone("1", "11")
        val memory = FakeMemory(Saved("0", "13"))
        val route = ColorCorrectionRoute(phone, memory)
        route.turnOn()
        route.turnOff()
        assertEquals("1" to "11", phone.state)
    }

    @Test fun `without the permission it does nothing and keeps the note`() {
        val phone = FakePhone("1", "0").apply { granted = false }
        val memory = FakeMemory(Saved("0", "12"))
        val route = ColorCorrectionRoute(phone, memory)
        assertEquals(GreyscaleAvailability.NEEDS_COMPUTER, route.availability())
        assertFalse(route.turnOff())
        assertEquals(Saved("0", "12"), memory.saved)
    }

    @Test fun `power lost before Android saved the restored setting`() {
        val phone = FakePhone("1", "12")
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        route.turnOn()
        route.turnOff()
        // Android wrote grey to disk but not yet the restored values, so the phone starts grey.
        phone.enabled = "1"
        phone.mode = "0"
        assertTrue(ColorCorrectionRoute(phone, memory).turnOff())
        assertEquals("1" to "12", phone.state)
    }

    @Test fun `keeps the saved setting through failed restores until one works`() {
        val phone = FakePhone("1", "12")
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        route.turnOn()
        phone.writesLeft = 0
        repeat(3) { assertFalse(route.turnOff()) }
        phone.granted = false
        phone.writesLeft = Int.MAX_VALUE
        assertFalse(route.turnOff())
        assertEquals(Saved("1", "12"), memory.saved)
        phone.granted = true
        assertTrue(route.turnOff())
        assertEquals("1" to "12", phone.state)
    }

    @Test fun `wanted again after a failed restore keeps the saved setting`() {
        val phone = FakePhone("0", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        phone.writesLeft = 0
        assertFalse(route.turnOff())
        phone.writesLeft = Int.MAX_VALUE
        assertTrue(route.turnOn())
        assertEquals(grey, phone.state)
        assertTrue(route.turnOff())
        assertEquals("0" to "12", phone.state)
    }

    @Test fun `on again straight after off saves the user's setting, not grey`() {
        val phone = FakePhone("0", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        repeat(3) { route.turnOn(); route.turnOff() }
        assertEquals("0" to "12", phone.state)
    }

    @Test fun `grey the user turns on right after a restore stays theirs`() {
        val phone = FakePhone("0", "12")
        val memory = FakeMemory()
        val route = ColorCorrectionRoute(phone, memory)
        route.turnOn()
        assertTrue(route.turnOff())
        // Before the note is forgotten.
        phone.enabled = "1"
        phone.mode = "0"
        assertTrue(route.turnOn())
        assertNull("A later process would undo it", memory.saved)
        assertTrue(route.turnOff())
        assertEquals(grey, phone.state)
    }

    @Test fun `restoring twice leaves what the user chose in between`() {
        val phone = FakePhone("0", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        assertTrue(route.turnOff())
        phone.enabled = "1"
        phone.mode = "0"
        // Asked for again when access changes.
        assertTrue(route.turnOff())
        assertEquals(grey, phone.state)
    }

    @Test fun `after the user's own grey has ended, Dimmer's grey is undone again`() {
        val phone = FakePhone("0", "12")
        val route = ColorCorrectionRoute(phone, FakeMemory())
        route.turnOn()
        route.turnOff()
        phone.enabled = "1"
        phone.mode = "0"
        route.turnOn()
        route.turnOff()
        phone.enabled = "0"
        phone.mode = "11"
        assertTrue(route.turnOn())
        assertEquals(grey, phone.state)
        assertTrue(route.turnOff())
        assertEquals("0" to "11", phone.state)
    }

    @Test fun `grey found after the process was killed is undone, because it may be Dimmer's`() {
        val phone = FakePhone("0", "12")
        val memory = FakeMemory()
        ColorCorrectionRoute(phone, memory).run { turnOn(); turnOff() }
        phone.enabled = "1"
        phone.mode = "0"
        val next = ColorCorrectionRoute(phone, memory)
        next.turnOn()
        next.turnOff()
        assertEquals("0" to "12", phone.state)
    }
}
