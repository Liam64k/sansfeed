package app.dimmer.greyscale

import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_SETUP
import app.dimmer.greyscale.GreyscaleAvailability.READY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real controller and shortcut route on one made-up clock, with Android reporting each change of the settings. */
class ShortcutOnSlowPhoneTest {
    private val memory = object : ShortcutRoute.Memory {
        override var ours = false
        override var worked = false
        override fun save(ours: Boolean): Boolean { this.ours = ours; return true }
    }

    private inner class World : GreyWorker, ShortcutRoute.Phone {
        var now = 0L
        /** From a press until Android carries it out. Null: the press is lost. */
        var delay: Long? = 100
        var enabled = "0"
        var presses = 0
        /** Changes of the screen, as grey or not. */
        val seen = mutableListOf<Boolean>()
        var onChange: () -> Unit = {}
        private val arriving = mutableListOf<Long>()
        private val queue = ArrayDeque<Runnable>()
        private val waiting = mutableListOf<Pair<Long, Runnable>>()

        fun press(): Boolean { presses++; delay?.let { arriving += now + it }; return true }
        override fun shortcutTargets() = ShortcutRoute.COLOR_CORRECTION
        override fun type() = "0"
        override fun enabled() = enabled
        /** The worker sleeps here, so only the phone goes on. */
        override fun pause(millis: Long) = tick(now + millis)
        override fun now() = now

        private fun tick(until: Long) {
            while (true) {
                val next = arriving.minOrNull()?.takeIf { it <= until } ?: break
                arriving -= next
                now = maxOf(now, next)
                enabled = if (enabled == "1") "0" else "1"
                seen += enabled == "1"
                onChange()
            }
            now = maxOf(now, until)
        }

        override fun execute(command: Runnable) { queue.addLast(command) }
        override fun later(delayMillis: Long, task: Runnable) { waiting += (now + delayMillis) to task }

        fun forgetWork() { queue.clear(); waiting.clear() }

        fun pass(millis: Long) {
            val end = now + millis
            while (true) {
                while (queue.isNotEmpty()) queue.removeFirst().run()
                val task = waiting.minByOrNull { it.first }
                val next = listOfNotNull(task?.first, arriving.minOrNull()).minOrNull()?.takeIf { it <= end } ?: break
                tick(next)
                if (task != null && task.first <= now) { waiting -= task; queue.addLast(task.second) }
            }
            tick(maxOf(now, end))
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private val phone = World()
    private val route = ShortcutRoute(phone, memory)
    private val grey = GreyscaleController(listOf(route), phone).also { phone.onChange = it::settingsChanged }

    private fun start() { grey.recover(); grey.connect(phone::press); phone.pass(60_000) }

    @Test fun `leaving a grey app on a slow phone doesn't leave the phone grey for ever`() {
        val stuck = (3_000L..9_000L step 500).filter { slow ->
            val phone = World()
            val memory = object : ShortcutRoute.Memory {
                override var ours = false
                override var worked = false
                override fun save(ours: Boolean): Boolean { this.ours = ours; return true }
            }
            val grey = GreyscaleController(listOf(ShortcutRoute(phone, memory)), phone).also { phone.onChange = it::settingsChanged }
            grey.connect(phone::press)
            grey.set(true)
            phone.pass(60_000)
            assertEquals("1", phone.enabled)
            phone.delay = slow
            grey.set(false)
            phone.pass(3_600_000)
            // Nor does anything that normally cleans up.
            grey.recover(); grey.refresh()
            phone.pass(60_000)
            phone.enabled == "1"
        }
        assertEquals("Grey an hour after leaving, with presses that take this many ms", emptyList<Long>(), stuck)
    }

    @Test fun `opening Dimmer after a slow press doesn't make it forget that press`() {
        start()
        phone.delay = 5_000
        grey.set(true)
        phone.pass(100)
        grey.set(false)
        grey.refresh() // MainActivity.onResume
        phone.pass(3_600_000)
        assertEquals("0", phone.enabled)
    }

    @Test fun `one visit with lost presses doesn't end greyscale for good`() {
        start()
        phone.delay = null
        grey.set(true)
        phone.pass(5_000)
        grey.set(true) // AppSession.tryGreyAgain
        phone.pass(5_000)
        grey.set(false)
        phone.pass(24 * 3_600_000L)
        // The next day the phone answers again, and the user opens Dimmer.
        phone.delay = 100
        grey.refresh()
        phone.pass(1_000)
        assertEquals("Everything is set up, so it must not ask for setup", READY, grey.availability.value)
        grey.set(true)
        phone.pass(10_000)
        assertEquals("1", phone.enabled)
    }

    @Test fun `going from one grey app straight to another keeps the screen grey`() {
        start()
        grey.set(true)
        phone.pass(10_000)
        phone.seen.clear()
        grey.set(false); grey.set(true)
        phone.pass(10_000)
        assertFalse("The screen went back to colour in between: ${phone.seen}", false in phone.seen)
    }

    @Test fun `setup isn't finished while Color correction itself is still on`() {
        phone.enabled = "1"
        assertEquals(NEEDS_SETUP, route.availability())
    }

    @Test fun `quick switching on a normal phone ends in colour`() {
        start()
        repeat(200) { i ->
            phone.delay = 50L + i * 37 % 2_500
            grey.set(true)
            phone.pass((i * 791L) % 6_000)
            grey.set(false)
            phone.pass((i * 313L) % 4_000)
        }
        phone.pass(60_000)
        assertEquals("0", phone.enabled)
        assertTrue(phone.presses > 50)
    }

    /** Every mix of quick, slow and lost presses, and of leaving and coming back in the middle of it. */
    @Test fun `whatever happens to presses, a phone that answers again ends in colour`() {
        val stuck = (0 until 2_000).filter { seed ->
            val random = kotlin.random.Random(seed)
            val phone = World()
            val memory = object : ShortcutRoute.Memory {
                override var ours = false
                override var worked = false
                override fun save(ours: Boolean): Boolean { this.ours = ours; return true }
            }
            var grey = GreyscaleController(listOf(ShortcutRoute(phone, memory)), phone).also { phone.onChange = it::settingsChanged }
            grey.connect(phone::press)
            repeat(12) {
                phone.delay = when (random.nextInt(4)) { 0 -> null; 1 -> random.nextLong(3_000, 55_000); else -> random.nextLong(50, 4_000) }
                when (random.nextInt(8)) {
                    0, 1, 2 -> grey.set(true)
                    3, 4, 5 -> grey.set(false)
                    6 -> grey.refresh()
                    // Killed: its waiting work is gone, and Android starts it again.
                    else -> {
                        phone.forgetWork()
                        grey = GreyscaleController(listOf(ShortcutRoute(phone, memory)), phone).also { phone.onChange = it::settingsChanged }
                        grey.recover()
                        grey.connect(phone::press)
                    }
                }
                phone.pass(random.nextLong(0, 15_000))
            }
            phone.delay = 100
            grey.set(false)
            grey.recover()
            phone.pass(300_000)
            phone.enabled == "1"
        }
        assertEquals("Seeds that left the phone grey", emptyList<Int>(), stuck)
    }
}
