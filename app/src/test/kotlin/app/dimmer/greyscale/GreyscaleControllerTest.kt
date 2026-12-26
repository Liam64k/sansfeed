package app.dimmer.greyscale

import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_ACCESS
import app.dimmer.greyscale.GreyscaleAvailability.READY
import app.dimmer.greyscale.GreyscaleAvailability.UNSUPPORTED
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GreyscaleControllerTest {
    private class FakeRoute(@Volatile var state: GreyscaleAvailability = READY, @Volatile var grey: Boolean = false) : GreyRoute {
        @Volatile var works = true
        @Volatile var calls = 0
        override fun availability() = state
        override fun turnOn(): Boolean {
            calls++
            if (!works) return false
            grey = true
            return true
        }
        override fun turnOff(): Boolean {
            calls++
            if (!works) return false
            grey = false
            return true
        }
    }

    /** Holds work back until [runAll], to test what happens when calls pile up. */
    private class QueuedExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue.addLast(command) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private val now = Executor { it.run() }

    @Test fun `turns on and off`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        assertTrue(route.grey)
        grey.set(false)
        assertFalse(route.grey)
    }

    @Test fun `repeated calls with the same value do no work`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        repeat(50) { grey.set(true) }
        assertEquals(1, route.calls)
        repeat(50) { grey.set(false) }
        assertEquals(2, route.calls)
    }

    @Test fun `a failing route is not hammered, and is tried again after refresh`() {
        val route = FakeRoute(NEEDS_ACCESS)
        val grey = GreyscaleController(listOf(route), now)
        repeat(50) { grey.set(true) }
        assertEquals(0, route.calls)
        route.state = READY
        grey.refresh()
        assertTrue(route.grey)
        assertEquals(READY, grey.availability.value)
    }

    @Test fun `recover undoes grey left by an earlier process`() {
        val route = FakeRoute(grey = true)
        GreyscaleController(listOf(route), now).recover()
        assertFalse(route.grey)
    }

    @Test fun `recover leaves grey that is wanted now`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        repeat(3) { grey.recover() }
        assertTrue(route.grey)
    }

    @Test fun `a late recover never undoes a newer set`() {
        val route = FakeRoute(grey = true)
        val queue = QueuedExecutor()
        val grey = GreyscaleController(listOf(route), queue)
        grey.recover()
        grey.set(true)
        grey.recover()
        queue.runAll()
        assertTrue(route.grey)
    }

    @Test fun `recover after recovery costs nothing`() {
        val route = FakeRoute(grey = true)
        val grey = GreyscaleController(listOf(route), now)
        repeat(5) { grey.recover() }
        assertEquals(1, route.calls)
    }

    @Test fun `recover tries again if undoing failed`() {
        val route = FakeRoute(grey = true).apply { works = false }
        val grey = GreyscaleController(listOf(route), now)
        grey.recover()
        assertTrue(route.grey)
        route.works = true
        grey.recover()
        assertFalse(route.grey)
    }

    @Test fun `refresh finishes a turn off that failed`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.works = false
        grey.set(false)
        assertTrue(route.grey)
        route.works = true
        grey.refresh()
        assertFalse(route.grey)
    }

    @Test fun `quick changes end in the last wanted state`() {
        val route = FakeRoute()
        val queue = QueuedExecutor()
        val grey = GreyscaleController(listOf(route), queue)
        grey.set(true); grey.set(false); grey.set(true); grey.set(false)
        queue.runAll()
        assertFalse(route.grey)
        grey.set(true); grey.set(false); grey.set(true)
        queue.runAll()
        assertTrue(route.grey)
    }

    @Test fun `uses the first ready route and turns off every route`() {
        val first = FakeRoute(NEEDS_ACCESS)
        val second = FakeRoute()
        val grey = GreyscaleController(listOf(first, second), now)
        grey.set(true)
        assertFalse(first.grey)
        assertTrue(second.grey)
        first.state = READY
        first.grey = true
        grey.set(false)
        assertFalse(first.grey)
        assertFalse(second.grey)
    }

    @Test fun `falls through to the next route when the first one fails`() {
        val first = FakeRoute().apply { works = false }
        val second = FakeRoute()
        GreyscaleController(listOf(first, second), now).set(true)
        assertTrue(second.grey)
    }

    @Test fun `a throwing route counts as a failure`() {
        val broken = object : GreyRoute {
            override fun availability(): GreyscaleAvailability = throw SecurityException()
            override fun turnOn(): Boolean = throw SecurityException()
            override fun turnOff(): Boolean = throw SecurityException()
        }
        val second = FakeRoute()
        val grey = GreyscaleController(listOf(broken, second), now)
        grey.set(true)
        assertTrue(second.grey)
        grey.set(false)
        assertFalse(second.grey)
    }

    @Test fun `availability is the best any route offers`() {
        fun of(vararg s: GreyscaleAvailability) =
            GreyscaleController(s.map { FakeRoute(it) }, now).availability.value
        assertEquals(READY, of(UNSUPPORTED, READY))
        assertEquals(READY, of(NEEDS_ACCESS, READY))
        assertEquals(NEEDS_ACCESS, of(NEEDS_ACCESS, UNSUPPORTED))
        assertEquals(UNSUPPORTED, of(UNSUPPORTED, UNSUPPORTED))
    }

    @Test fun `a crash turns grey off at once and for good`() {
        val route = FakeRoute()
        val queue = QueuedExecutor()
        val grey = GreyscaleController(listOf(route), queue)
        grey.set(true)
        queue.runAll()
        grey.shutDown()
        assertFalse(route.grey)
        grey.set(false); grey.set(true)
        queue.runAll()
        assertFalse(route.grey)
    }

    @Test fun `a crash while turning on is waiting still ends without grey`() {
        val route = FakeRoute()
        val queue = QueuedExecutor()
        val grey = GreyscaleController(listOf(route), queue)
        grey.set(true)
        grey.shutDown()
        queue.runAll()
        assertFalse(route.grey)
    }

    @Test fun `a crash without grey does no work`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true); grey.set(false)
        val before = route.calls
        grey.shutDown()
        assertEquals(before, route.calls)
    }

    @Test fun `calls from many threads end in the last wanted state`() {
        repeat(100) { round ->
            val route = FakeRoute(grey = true)
            val worker = Executors.newSingleThreadExecutor()
            val grey = GreyscaleController(listOf(route), worker)
            val noise = List(4) { n ->
                thread { repeat(50) { i -> when ((i + n) % 3) { 0 -> grey.recover(); 1 -> grey.refresh(); else -> grey.set(i % 2 == 0) } } }
            }
            noise.forEach { it.join() }
            val last = round % 2 == 0
            grey.set(last)
            val late = List(3) { thread { grey.recover(); grey.refresh() } }
            late.forEach { it.join() }
            worker.shutdown()
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals("round $round", last, route.grey)
        }
    }
}
