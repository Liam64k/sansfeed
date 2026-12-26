package app.dimmer

import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessGreyscaleTest {
    @Test fun startupRecoveryPrecedesServiceChanges() = runTest {
        val calls = mutableListOf<String>()
        val grey = ProcessGreyscale(backgroundScope) {
            calls += "create"
            object : Greyscale {
                override val availability = MutableStateFlow(GreyscaleAvailability.READY)
                override fun recover() { calls += "recover" }
                override fun refresh() { calls += "refresh" }
                override fun set(enabled: Boolean) { calls += enabled.toString() }
            }
        }
        grey.set(true)
        grey.refresh()
        grey.set(false)
        assertTrue(calls.isEmpty())
        testScheduler.runCurrent()
        assertEquals(listOf("create", "recover", "true", "refresh", "false"), calls)
        assertEquals(GreyscaleAvailability.READY, grey.availability.value)
    }
}
