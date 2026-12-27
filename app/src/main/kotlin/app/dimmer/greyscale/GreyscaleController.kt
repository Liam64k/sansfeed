package app.dimmer.greyscale

import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One way to turn the screen grey. Everything it changes outlives our process, so it must be able to undo it later. */
internal interface GreyRoute {
    fun availability(): GreyscaleAvailability

    /** Whether [turnOn] is worth calling. */
    fun canTry(): Boolean = availability() == GreyscaleAvailability.READY

    /** True if grey that the user ended by hand only comes back after [turnOff]. */
    val staysEnded: Boolean get() = false

    /** Returns false if it didn't work. */
    fun turnOn(): Boolean

    /** Undoes only what Dimmer did, also in an earlier process. Returns false if it should be tried again. */
    fun turnOff(): Boolean

    /** Called a while after [turnOff] worked, when Android has surely written the result to disk. */
    fun forget() = Unit

    /** See [Greyscale.connect]. */
    fun connect(press: (() -> Boolean)?) = Unit

    /** Something new happened, so a route that has given up may try once more. */
    fun allowOneMore() = Unit

    /** When the phone has to be looked at again although nobody asks, because it may still change. Null if it needn't. */
    fun lookAgainMillis(): Long? = null
}

/** Runs one task at a time, in order. */
internal interface GreyWorker : Executor {
    fun later(delayMillis: Long, task: Runnable)
}

/**
 * Keeps the phone in the last wanted state. All calls are safe from any thread and return at once, because the phone
 * is only changed on [worker]. Each task reads what is wanted when it runs, so an old request never undoes a newer one.
 */
internal class GreyscaleController(private val routes: List<GreyRoute>, private val worker: GreyWorker) : Greyscale {
    /** Guards the request: [wanted], [ownScreen], [ownChanges], [inColour], [queued], [newVisit] and [stopped]. */
    private val request = Any()

    /** Null until the first [set] in this process. */
    @Volatile private var wanted: Boolean? = null
    private var ownScreen = false
    private var ownChanges = 0

    /** Whatever is wanted: from the moment that Dimmer's own screen opens until a little after it. */
    private var inColour = false
    @Volatile private var stopped = false
    private var queued = false

    /** Off was asked for since grey was last applied, so what the user did by hand no longer counts. */
    private var newVisit = false

    /** Held while the phone is being changed. Guards everything below. */
    private val phone = ReentrantLock()

    /** What this process last did to the phone. Null when unknown: nothing done yet, or it failed. */
    @Volatile private var applied: Boolean? = null

    /** The first ready route when grey was last turned on, even if a later one had to do it. */
    private var firstReady: GreyRoute? = null

    /** The route that last turned grey on. */
    private var used: GreyRoute? = null
    private var retries = 0
    private var retryWaiting = false

    /** Counts planned looks. Only the newest still counts. */
    private var looks = 0
    private var restores = 0

    private val _availability = MutableStateFlow(bestAvailability())
    override val availability: StateFlow<GreyscaleAvailability> = _availability.asStateFlow()

    override fun set(enabled: Boolean) {
        synchronized(request) {
            if (stopped) return
            if (enabled && !ownScreen) inColour = false
            if (wanted == enabled) {
                if (queued || applied == (enabled && !inColour)) return
                // Nothing to gain until access changes, which ends in refresh().
                if (enabled && availability.value != GreyscaleAvailability.READY) return
            }
            if (!enabled && wanted == true) newVisit = true
            wanted = enabled
            queued = true
        }
        worker.execute(::applyAnew)
    }

    /**
     * Dimmer's own screen is in use. It is always in colour, and known here at once, while Android's list of windows
     * can be late. In split screen it can also be beside a grey app.
     */
    fun ownScreen(visible: Boolean) {
        val change: Int
        synchronized(request) {
            if (stopped || ownScreen == visible) return
            ownScreen = visible
            change = ++ownChanges
            if (visible) inColour = true
        }
        if (visible) worker.execute(::applyAnew) else worker.later(AFTER_OWN_SCREEN_MILLIS) { endOwnScreen(change) }
    }

    /**
     * What was wanted before Dimmer opened may be out of date, and the screen would flash grey on the way to another
     * app. Someone who is really back in a grey app gets it at once with [set], or here if that never noticed Dimmer.
     */
    private fun endOwnScreen(change: Int) {
        synchronized(request) {
            if (change != ownChanges || !inColour) return
            inColour = false
        }
        applyAnew()
    }

    override fun refresh() = worker.execute {
        applyAnew()
        _availability.value = bestAvailability()
    }

    override fun recover() {
        if (wanted == true || applied == false) return
        worker.execute(::applyAnew)
    }

    /** Like [refresh], and also undoes older grey that was out of reach until now. */
    fun accessChanged() {
        worker.execute { phone.withLock { if (applied == false) applied = null } }
        refresh()
    }

    override fun connect(press: (() -> Boolean)?) {
        worker.execute { phone.withLock { routes.forEach { it.connect(press) } } }
        refresh()
    }

    /** A setting of the phone that has to do with greyscale was changed, by anyone. */
    fun settingsChanged() = refresh()

    /**
     * For a crash or shutdown: ends grey before returning and ignores every later request. If [worker] is stuck
     * halfway, it is left alone: it ends grey itself when it gets further, and otherwise the next start does.
     */
    fun shutDown() {
        synchronized(request) {
            stopped = true
            wanted = false
        }
        // A crashing thread may be marked as interrupted, which would make the wait fail at once.
        Thread.interrupted()
        if (!phone.tryLock(SHUT_DOWN_WAIT_MILLIS, TimeUnit.MILLISECONDS)) return
        try {
            if (applied != false) turnOff()
        } finally {
            phone.unlock()
        }
    }

    private fun applyAnew() = phone.withLock {
        routes.forEach { it.allowOneMore() }
        apply()
    }

    private fun apply() = phone.withLock {
        val on: Boolean
        val restart: Boolean
        synchronized(request) {
            on = wanted == true && !inColour
            restart = on && newVisit
            newVisit = false
            queued = false
        }
        if (on && applied == true) {
            // Only where it is needed, because the screen goes back to colour in between.
            if (otherRouteFirst() || restart && used?.staysEnded == true) turnOff()
            else if (restart) applied = null
        }
        if (applied != on) if (on) turnOn() else turnOff()
        if (stopped && applied != false) turnOff()
    }

    private fun turnOn() {
        firstReady = routes.firstOrNull(::isReady)
        used = routes.firstOrNull { route -> isReady(route) && attempt { route.turnOn() } }
        applied = if (used != null) true else null
        retries = 0
        cancelLook()
        if (used == null) routes.mapNotNull { it.lookAgainMillis() }.minOrNull()?.let(::lookLater)
    }

    /** Access was given or taken away since grey was turned on, so another route has to take over. */
    private fun otherRouteFirst(): Boolean {
        val first = routes.firstOrNull(::isReady)
        return first != null && first !== firstReady
    }

    private fun isReady(route: GreyRoute) = attempt { route.canTry() }

    /** Uses every route, because access may have changed since grey was turned on. */
    private fun turnOff() {
        val worked = routes.map { route -> attempt { route.turnOff() } }.all { it }
        applied = if (worked) false else null
        if (worked) {
            retries = 0
            cancelLook()
            val restore = ++restores
            worker.later(FORGET_AFTER_MILLIS) { forget(restore) }
        } else {
            val wait = routes.mapNotNull { it.lookAgainMillis() }.minOrNull()
            if (wait != null) lookLater(wait) else retryLater()
        }
    }

    private fun retryLater() {
        if (retryWaiting) return
        if (retries == RETRY_AFTER_MILLIS.size) {
            // Enough for now. The next request, or access coming back, starts again.
            retries = 0
            return
        }
        lookLater(RETRY_AFTER_MILLIS[retries++])
    }

    private fun lookLater(delayMillis: Long) {
        retryWaiting = true
        val look = ++looks
        worker.later(delayMillis) {
            phone.withLock {
                if (look == looks) {
                    retryWaiting = false
                    apply()
                }
            }
        }
    }

    private fun cancelLook() {
        retryWaiting = false
        looks++
    }

    private fun forget(restore: Int) = phone.withLock {
        if (applied == false && restore == restores && !stopped) routes.forEach { runCatching { it.forget() } }
    }

    private fun bestAvailability(): GreyscaleAvailability {
        val all = routes.map { runCatching { it.availability() }.getOrDefault(GreyscaleAvailability.UNSUPPORTED) }
        return GreyscaleAvailability.entries.firstOrNull { it in all } ?: GreyscaleAvailability.UNSUPPORTED
    }

    /** System calls throw when access is taken away between the check and the call. */
    private inline fun attempt(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)

    private companion object {
        const val SHUT_DOWN_WAIT_MILLIS = 500L
        /** Longer than the session waits for a clear list of windows, which is 2 seconds. */
        const val AFTER_OWN_SCREEN_MILLIS = 3_000L
        const val FORGET_AFTER_MILLIS = 10_000L
        val RETRY_AFTER_MILLIS = longArrayOf(1_000, 5_000, 30_000, 120_000)
    }
}
