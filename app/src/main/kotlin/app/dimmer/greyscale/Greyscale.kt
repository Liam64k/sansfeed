package app.dimmer.greyscale

import kotlinx.coroutines.flow.StateFlow

/** The best comes first. */
enum class GreyscaleAvailability {
    /** Ready to use. */
    READY,
    /** The user must allow access first. */
    NEEDS_ACCESS,
    /** Works once the user has set up Android's accessibility shortcut for it. */
    NEEDS_SETUP,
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

    /** What presses Android's accessibility shortcut, while the service that can do it runs. Null once it ends. */
    fun connect(press: (() -> Boolean)?) = Unit
}
