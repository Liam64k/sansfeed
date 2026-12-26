package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenSnapshot

/** Everything [AppSession] asks of Android, so its rules can be tested without a phone. */
internal interface Phone {
    /** The screen is on and unlocked. */
    fun usable(): Boolean

    fun windows(look: Look = Look.QUICK): List<WindowFacts>

    fun call(): CallState

    /** The home screen, or a part of Android or Dimmer the user passes through, instead of another app. */
    fun isHome(packageName: String): Boolean

    /**
     * Reads one window. Runs away from the main thread. Null when Android wouldn't hand it over. With a slow app
     * [onPart] gets what has been read so far now and then.
     */
    fun capture(
        window: AppWindow,
        fresh: Boolean,
        keepGoing: () -> Boolean,
        onPart: (ScreenSnapshot) -> Unit,
    ): ScreenSnapshot?

    /** The visit has ended, so nothing remembered about the app's screen may be used again. */
    fun forgetScreen(packageName: String)

    fun back()
    fun home()
    /** False if Android refused, so it has to be asked again. */
    fun listen(level: Listening): Boolean
}

/** How much a list of windows may rely on what Android remembers in this process. */
internal enum class Look {
    QUICK,
    FRESH,
    /** Events have had time to name every new window, so one that is still unnamed may be asked. */
    SETTLED,
    BEFORE_ACTING,
}

/** What Android should tell the service about. */
internal enum class Listening {
    NOTHING,
    /** Only which windows are open. */
    WINDOWS,
    /** Changes inside the app in front as well. */
    SCREEN,
}

internal enum class CallState {
    NONE,
    RINGING,
    /** A call inside an app, such as Instagram. Which app is unknown, so a pause could hide the button that ends it. */
    INTERNET_CALL,
}

internal enum class WindowKind {
    APP, KEYBOARD,
    /** The notification shade, lock screen, bars and bubbles. */
    SYSTEM,
    /** Dimmer's own overlays, and those of other accessibility services. */
    OVERLAY,
    OTHER,
}

/** One window on screen. [packageName] is only known for [WindowKind.APP]. */
internal data class WindowFacts(
    val id: Int,
    val kind: WindowKind,
    val packageName: String?,
    val bounds: Bounds,
    /** Higher is nearer the user. */
    val layer: Int,
    val focused: Boolean = false,
    val pictureInPicture: Boolean = false,
    /** An event will probably name the app soon. */
    val unnamed: Boolean = false,
)

internal data class AppWindow(val id: Int, val packageName: String, val bounds: Bounds)
