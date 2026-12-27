package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.TapTarget

/** Everything [AppSession] asks of Android, so its rules can be tested without a phone. */
internal interface Phone {
    /** The screen is on and unlocked. */
    fun usable(): Boolean

    fun windows(look: Look = Look.QUICK): List<WindowFacts>

    fun ringing(): Boolean

    /** Reads one window. Runs away from the main thread. Null when Android wouldn't hand it over. */
    fun capture(window: AppWindow, fresh: Boolean, keepGoing: () -> Boolean): Reading?

    /** It is the app of the phone's home screen. */
    fun isLauncher(packageName: String): Boolean

    /** The visit has ended, so nothing remembered about the app's screen may be used again. */
    fun forgetScreen(packageName: String)

    /** False if Android refused. */
    fun back(): Boolean

    /** Leaves the app for the phone's home screen. In split screen that closes both halves. False if Android refused. */
    fun home(): Boolean

    /**
     * Finds [target] in [window] if it is still there, unchanged and in the same place, and [landmarks] as well.
     * Runs away from the main thread.
     */
    fun find(window: AppWindow, target: TapTarget, landmarks: Set<String>): Found

    /**
     * What tells, on the thread that reads, whether the page with these [landmarks] in [window] has gone since it was
     * last read, even if it is open again. Large elements without a name count as well. Null when that read had neither.
     */
    fun watch(window: AppWindow, landmarks: Set<String>): (() -> Boolean)?

    /** Finds the list that fills [region] of [window]. Pressing it scrolls it back a page. Runs away from the main thread. */
    fun findList(window: AppWindow, region: Bounds): Found

    /** Whether this is an app that a link can be in, not the home screen or a part of Android. False when it isn't known. */
    fun isOrdinaryApp(packageName: String): Boolean

    /** False if Android refused, so it has to be asked again. */
    fun listen(level: Listening): Boolean
}

/** What moved, and whether it moved up or down. */
internal class Scrolled(val area: Bounds, val upOrDown: Boolean)

/** What the user pressed, and whether it is a tab that is shown as the open one by now. Some apps select it before they report the press. */
internal class Tapped(val area: Bounds, val isOpen: Boolean)

internal sealed interface Found {
    /**
     * [press] runs on the main thread and is false if the app wouldn't take it. After it, [hasWorked] asks the app
     * whether it has left the page, on the thread that reads. False can also mean that nothing shows it.
     */
    class Button(val hasWorked: () -> Boolean = { false }, val press: () -> Boolean) : Found
    data object Nothing : Found
    /** A landmark is gone, so this is another page than the one that was read. */
    data object OtherPage : Found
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
