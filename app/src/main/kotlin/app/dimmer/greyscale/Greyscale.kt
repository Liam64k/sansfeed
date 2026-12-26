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
}
