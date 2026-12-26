package app.dimmer.service

/**
 * The class of the activity in front, such as "com.example.VideoActivity".
 *
 * Android only names it in the event sent when a window opens or gets the focus. It is kept together with that
 * window's id, so it can never be used for another screen: when an event is missed the answer is null, not the
 * screen before.
 */
internal class ScreenName(
    /** False for dialogs, popups and plain views, which report their own class the same way. */
    private val isActivity: (packageName: String, className: String) -> Boolean,
) {
    private class Known(val windowId: Int, val packageName: String, val className: String)

    /** Written on the main thread, read while the screen is read. */
    @Volatile private var known: Known? = null

    fun onWindowEvent(windowId: Int, packageName: String?, className: String?) {
        if (windowId < 0 || packageName == null || className == null) return
        if (known?.let { it.windowId == windowId && it.className == className } == true) return
        if (isActivity(packageName, className)) known = Known(windowId, packageName, className)
    }

    fun of(window: AppWindow): String? =
        known?.takeIf { it.windowId == window.id && it.packageName == window.packageName }?.className

    fun forget() { known = null }
}
