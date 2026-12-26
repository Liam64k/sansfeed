package app.dimmer.service

import kotlinx.coroutines.CancellationException

/** For calls to Android, which can fail at any time, for example while access is being taken away. */
internal inline fun <T> attempt(what: String, otherwise: T, call: () -> T): T = try {
    call()
} catch (e: CancellationException) {
    throw e
} catch (e: RuntimeException) {
    logProblem("$what failed", e)
    otherwise
}

/** One step of cleaning up. The steps after it run whatever happens here. */
internal inline fun attempt(what: String, call: () -> Unit) = attempt(what, Unit, call)
