package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/** Where the user is, seen from the controlled app they are visiting. */
internal sealed interface Scene {
    /** Not in a controlled app. [front] is where they are instead, if known. */
    data class Away(val front: String?) : Scene

    /** Android lists no app or a nameless one: the notification shade, the phone turning or a window just opening. */
    data class Unclear(/** The edges of the nameless window. */ val opening: Bounds? = null) : Scene

    /** A dialog from Android or another app is in front. The user hasn't left, but nothing may be done. [dialog] is one of Android's own. */
    data class Behind(val dialog: AppWindow? = null) : Scene

    data class Here(
        val window: AppWindow,
        val standing: Standing,
        /** The app surely receives Back. Neither Back nor Home may be pressed when this is false. */
        val focused: Boolean,
        val keyboard: Bounds?,
        /** The window of the other app in use, when [standing] is [Standing.BESIDE]. */
        val inUse: Bounds? = null,
        /** Another app is on screen next to this one, whichever is in use. */
        val hasNeighbour: Boolean = false,
        /** Nothing has the focus, as for a moment whenever a window opens or closes. */
        val noFocus: Boolean = false,
    ) : Scene
}

internal enum class Standing {
    IN_FRONT,
    /** On screen next to the app being used, in split screen. */
    BESIDE,
    /** The notification shade or a bubble has the focus. */
    UNDER_SYSTEM,
}

internal object SceneReader {

    /** [current] is the package being visited now. */
    fun read(windows: List<WindowFacts>, controlled: Set<String>, current: String?): Scene {
        val apps = windows.filter { it.kind == WindowKind.APP && !it.pictureInPicture }.sortedByDescending { it.layer }
        // A new window is listed a moment before Android names its app. That is no reason to end the visit.
        if (apps.isEmpty()) return Scene.Unclear()
        if (current != null && apps.first().unnamed) return Scene.Unclear(apps.first().bounds)
        // Android can report two focused windows during a switch. The one on top is what the user sees.
        val focus = windows.filter { it.focused && !(it.kind == WindowKind.APP && it.pictureInPicture) }.maxByOrNull { it.layer }

        if (focus?.kind == WindowKind.APP) {
            if (focus.packageName in controlled) {
                val above = apps.firstOrNull { it.layer > focus.layer && it.packageName != focus.packageName && focus.isUnder(it) }
                return when {
                    above == null -> focus.here(windows, Standing.IN_FRONT, focused = true)
                    focus.packageName == current -> Scene.Behind()
                    else -> Scene.Away(above.packageName)
                }
            }
            val behind = apps.firstOrNull { it.packageName == current && current in controlled }
                ?: apps.firstOrNull { it.packageName in controlled }
            return when {
                behind != null && !behind.isUnder(focus) -> behind.here(windows, Standing.BESIDE).copy(inUse = focus.bounds)
                current != null && (behind?.packageName == current || focus.mayBeDialog()) ->
                    Scene.Behind(focus.packageName?.takeIf { it in DIALOG_PACKAGES }?.let { AppWindow(focus.id, it, focus.bounds) })
                else -> Scene.Away(focus.packageName)
            }
        }

        // Something without an app has the focus: another overlay, the shade, or nothing during a switch.
        val mine = apps.firstOrNull { it.packageName == current && current in controlled }
            ?: apps.firstOrNull { it.packageName in controlled }
            ?: return if (current != null && apps.first().mayBeDialog()) Scene.Behind()
            else Scene.Away(apps.first().packageName)
        val above = apps.firstOrNull { it.layer > mine.layer && it.packageName != mine.packageName && mine.isUnder(it) }
        return when {
            // An overlay keeps the focus when a call or another app opens beneath it.
            above != null && mine.packageName == current -> Scene.Behind()
            above != null -> Scene.Away(above.packageName)
            focus?.kind == WindowKind.OVERLAY -> mine.here(windows, Standing.IN_FRONT)
            else -> mine.here(windows, Standing.UNDER_SYSTEM).copy(noFocus = focus == null)
        }
    }

    /** When even asking didn't tell whose window it is, nothing may be done, but it is no proof that they left. */
    private fun WindowFacts.mayBeDialog() = packageName == null || packageName in DIALOG_PACKAGES

    private fun WindowFacts.here(windows: List<WindowFacts>, standing: Standing, focused: Boolean = false) = Scene.Here(
        AppWindow(id, packageName!!, bounds),
        standing,
        focused,
        // A thin bar, such as the one shown with a physical keyboard, isn't typing.
        keyboard = windows.firstOrNull { it.kind == WindowKind.KEYBOARD && it.bounds.height * 10 > bounds.height }?.bounds,
        hasNeighbour = windows.any {
            it.kind == WindowKind.APP && !it.pictureInPicture && it.packageName != packageName && !it.bounds.isEmpty && !it.isUnder(this)
        },
    )

    /** Mostly hidden by [other]. Someone with a small pop-up window over the app is still using it. */
    private fun WindowFacts.isUnder(other: WindowFacts): Boolean = bounds.shareIn(other.bounds) > 0.5

    /** Permission questions, "open with" and share lists run as apps, but answering one isn't leaving. */
    private val DIALOG_PACKAGES = setOf(
        "android",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.intentresolver",
        "com.android.credentialmanager",
    )
}

/** How much of this area lies inside [other], from 0 to 1. */
internal fun Bounds.shareIn(other: Bounds): Double {
    val shared = within(other)
    return if (isEmpty || shared.isEmpty) 0.0 else shared.width.toDouble() * shared.height / (width.toDouble() * height)
}
