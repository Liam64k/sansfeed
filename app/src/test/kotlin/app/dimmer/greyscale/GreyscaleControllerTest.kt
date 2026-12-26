package app.dimmer.greyscale

import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_ACCESS
import app.dimmer.greyscale.GreyscaleAvailability.READY
import app.dimmer.greyscale.GreyscaleAvailability.UNSUPPORTED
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
        @Volatile var failures = 0
        @Volatile var calls = 0
        @Volatile var forgets = 0
        /** Like Android's mode: once the user stops it by hand it stays off until it is told "off". */
        @Volatile var stoppedByHand = false
        private fun fails(): Boolean {
            calls++
            return !works || (failures > 0).also { if (it) failures-- }
        }
        override fun availability() = state
        override fun turnOn(): Boolean {
            if (fails()) return false
            if (!stoppedByHand) grey = true
            return true
        }
        override fun turnOff(): Boolean {
            if (fails()) return false
            stoppedByHand = false
            grey = false
            return true
        }
        override fun forget() { forgets++ }
    }

    /** Runs work only when told to, with a clock that only moves in [pass]. */
    private open class ManualWorker : GreyWorker {
        private val queue = ArrayDeque<Runnable>()
        private val waiting = mutableListOf<Pair<Long, Runnable>>()
        private var now = 0L
        val waitingCount get() = waiting.size
        override fun execute(command: Runnable) { queue.addLast(command) }
        override fun later(delayMillis: Long, task: Runnable) { waiting += (now + delayMillis) to task }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
        fun pass(millis: Long) {
            val end = now + millis
            while (true) {
                val next = waiting.filter { it.first <= end }.minByOrNull { it.first } ?: break
                waiting -= next
                now = next.first
                next.second.run()
                runAll()
            }
            now = end
        }
    }

    /** Runs work at once, and delayed work in [pass]. */
    private class DirectWorker : ManualWorker() {
        override fun execute(command: Runnable) = command.run()
    }

    private class RealWorker : GreyWorker {
        val threads: java.util.concurrent.ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
        override fun execute(command: Runnable) = threads.execute(command)
        override fun later(delayMillis: Long, task: Runnable) = Unit
    }

    private val now = DirectWorker()
    private val hour = 3_600_000L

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
        val queue = ManualWorker()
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
        val queue = ManualWorker()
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
        val queue = ManualWorker()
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
        val queue = ManualWorker()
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
            val worker = RealWorker()
            val grey = GreyscaleController(listOf(route), worker)
            val noise = List(4) { n ->
                thread { repeat(50) { i -> when ((i + n) % 3) { 0 -> grey.recover(); 1 -> grey.refresh(); else -> grey.set(i % 2 == 0) } } }
            }
            noise.forEach { it.join() }
            val last = round % 2 == 0
            grey.set(last)
            val late = List(3) { thread { grey.recover(); grey.refresh() } }
            late.forEach { it.join() }
            worker.threads.shutdown()
            assertTrue(worker.threads.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals("round $round", last, route.grey)
        }
    }

    @Test fun `asking again after a failed turn off is not dropped`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.failures = 1
        grey.set(false)
        assertTrue(route.grey)
        grey.set(false)
        assertFalse(route.grey)
    }

    @Test fun `a turn off that fails once is retried by itself`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.failures = 1
        grey.set(false)
        assertTrue(route.grey)
        now.pass(1_000)
        assertFalse(route.grey)
    }

    @Test fun `a turn off that fails several times is retried with growing pauses`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.failures = 4
        grey.set(false)
        now.pass(35_000)
        assertTrue(route.grey)
        now.pass(hour)
        assertFalse(route.grey)
    }

    @Test fun `retries end, and the next request starts them again`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.works = false
        val before = route.calls
        grey.set(false)
        now.pass(hour)
        assertEquals(5, route.calls - before)
        assertEquals(0, now.waitingCount)
        grey.set(false)
        route.works = true
        now.pass(1_000)
        assertFalse(route.grey)
    }

    @Test fun `many failing requests share one line of retries`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.works = false
        repeat(20) { grey.set(false) }
        assertEquals(1, now.waitingCount)
    }

    @Test fun `grey wanted again during a retry stays on`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.failures = 1
        grey.set(false)
        grey.set(true)
        now.pass(hour)
        assertTrue(route.grey)
        grey.set(false)
        assertFalse(route.grey)
    }

    @Test fun `access taken away and given back finishes the turn off`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        route.state = NEEDS_ACCESS
        route.works = false
        grey.accessChanged()
        grey.set(false)
        now.pass(hour)
        assertTrue(route.grey)
        assertEquals(NEEDS_ACCESS, grey.availability.value)
        route.state = READY
        route.works = true
        grey.accessChanged()
        assertFalse(route.grey)
        assertEquals(READY, grey.availability.value)
    }

    @Test fun `new access uncovers grey left by an earlier process`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.recover()
        route.grey = true
        grey.accessChanged()
        assertFalse(route.grey)
    }

    @Test fun `stopping grey by hand lasts for that visit only`() {
        val route = FakeRoute()
        val worker = ManualWorker()
        val grey = GreyscaleController(listOf(route), worker)
        grey.set(true)
        worker.runAll()
        route.stoppedByHand = true
        route.grey = false
        grey.set(true)
        worker.runAll()
        assertFalse(route.grey)
        // Straight into the next app, before the worker gets to run.
        grey.set(false)
        grey.set(true)
        worker.runAll()
        assertTrue(route.grey)
    }

    @Test fun `forgets the old setting only once it is surely restored`() {
        val route = FakeRoute()
        val grey = GreyscaleController(listOf(route), now)
        grey.set(true)
        grey.set(false)
        assertEquals(0, route.forgets)
        grey.set(true)
        now.pass(hour)
        assertEquals(0, route.forgets)
        grey.set(false)
        now.pass(hour)
        assertEquals(1, route.forgets)
    }

    @Test fun `a crash during a slow turn on still ends without grey`() {
        val started = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val route = object : GreyRoute {
            @Volatile var grey = false
            @Volatile var busy = false
            @Volatile var overlapped = false
            override fun availability() = READY
            override fun turnOn(): Boolean {
                busy = true
                started.countDown()
                finish.await()
                grey = true
                busy = false
                return true
            }
            override fun turnOff(): Boolean {
                if (busy) overlapped = true
                grey = false
                return true
            }
        }
        val worker = RealWorker()
        val grey = GreyscaleController(listOf(route), worker)
        grey.set(true)
        started.await()
        Thread.currentThread().interrupt()
        grey.shutDown()
        finish.countDown()
        worker.threads.shutdown()
        assertTrue(worker.threads.awaitTermination(5, TimeUnit.SECONDS))
        assertFalse(route.grey)
        assertFalse(route.overlapped)
    }
}
