package app.dimmer.greyscale

import kotlinx.coroutines.flow.StateFlow

/** The best comes first. */
enum class GreyscaleAvailability {
    /** Ready to use. */
    READY,
    /** The user must allow access first. */
    NEEDS_ACCESS,
    /** Works after one command from a computer. */
    NEEDS_COMPUTER,
    /** This phone has no way to do it. */
    UNSUPPORTED,
}

interface Greyscale {
    val availability: StateFlow<GreyscaleAvailability>
    fun refresh()
    fun set(enabled: Boolean)
    /** Undoes grey left behind by a crash or restart. Safe to call at any time, never touches the user's own setting. */
    fun recover()
}
