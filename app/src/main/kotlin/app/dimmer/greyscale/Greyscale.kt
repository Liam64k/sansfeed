package app.dimmer.greyscale

import kotlinx.coroutines.flow.StateFlow

enum class GreyscaleAvailability {
    /** Ready to use. */
    READY,
    /** The user must allow access first. */
    NEEDS_ACCESS,
    /** This phone's Android version has no way to do it. */
    UNSUPPORTED,
}

interface Greyscale {
    val availability: StateFlow<GreyscaleAvailability>
    fun refresh()
    fun set(enabled: Boolean)
    /** Undoes grey left behind by a crash or restart. Safe to call at any time, never touches the user's own setting. */
    fun recover()
}
