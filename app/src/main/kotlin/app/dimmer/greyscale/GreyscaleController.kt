package app.dimmer.greyscale

import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One way to turn the screen grey. Everything it changes outlives our process, so it must be able to undo it later. */
internal interface GreyRoute {
    fun availability(): GreyscaleAvailability

    /** Returns false if it didn't work. */
    fun turnOn(): Boolean

    /** Undoes only what Dimmer did, also in an earlier process. Returns false if it should be tried again. */
    fun turnOff(): Boolean
}

/**
 * Keeps the phone in the last wanted state. All calls are safe from any thread and return at once: the phone is
 * changed on [worker], which must run one task at a time. Each task reads [wanted] when it runs, so an old request
 * can never undo a newer one.
 */
internal class GreyscaleController(private val routes: List<GreyRoute>, private val worker: Executor) : Greyscale {
    private val request = Any()

    /** Null until the first [set] in this process. */
    @Volatile private var wanted: Boolean? = null
    @Volatile private var stopped = false

    private val phone = ReentrantLock()

    /** What this process last did to the phone. Null when unknown: nothing done yet, or it failed. */
    @Volatile private var applied: Boolean? = null

    private val _availability = MutableStateFlow(bestAvailability())
    override val availability: StateFlow<GreyscaleAvailability> = _availability.asStateFlow()

    override fun set(enabled: Boolean) {
        synchronized(request) {
            if (stopped || wanted == enabled) return
            wanted = enabled
        }
        worker.execute(::apply)
    }

    override fun refresh() = worker.execute {
        _availability.value = bestAvailability()
        apply()
    }

    override fun recover() {
        if (wanted == true || applied == false) return
        worker.execute(::apply)
    }

    /**
     * For a crash or shutdown: ends grey before returning and ignores every later request. Does not wait long for
     * [worker], because a crashed process may never finish what it was doing.
     */
    fun shutDown() {
        synchronized(request) {
            stopped = true
            wanted = false
        }
        val locked = runCatching { phone.tryLock(SHUT_DOWN_WAIT_MILLIS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        try {
            if (applied != false) applied = if (turnOff()) false else null
        } finally {
            if (locked) phone.unlock()
        }
    }

    private fun apply() {
        phone.lock()
        try {
            val on = wanted == true
            if (applied == on) return
            applied = if (if (on) turnOn() else turnOff()) on else null
        } finally {
            phone.unlock()
        }
    }

    private fun turnOn(): Boolean = routes.any { route ->
        attempt { route.availability() == GreyscaleAvailability.READY && route.turnOn() }
    }

    /** Every route, because access may have changed since grey was turned on. */
    private fun turnOff(): Boolean = routes.map { route -> attempt { route.turnOff() } }.all { it }

    private fun bestAvailability(): GreyscaleAvailability {
        val all = routes.map { runCatching { it.availability() }.getOrDefault(GreyscaleAvailability.UNSUPPORTED) }
        return GreyscaleAvailability.entries.firstOrNull { it in all } ?: GreyscaleAvailability.UNSUPPORTED
    }

    /** System calls throw when access is taken away between the check and the call. */
    private inline fun attempt(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)

    private companion object {
        const val SHUT_DOWN_WAIT_MILLIS = 500L
    }
}
