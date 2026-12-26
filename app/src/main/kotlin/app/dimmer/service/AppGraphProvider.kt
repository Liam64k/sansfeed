package app.dimmer.service

import android.accessibilityservice.AccessibilityService
import app.dimmer.AppGraph
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.overlay.CoverOverlay
import app.dimmer.overlay.Notice
import app.dimmer.overlay.PauseOverlay

/** Implemented by the `Application`. Android creates the service itself, so this is how it gets what it needs. */
interface AppGraphProvider {
    val appGraph: AppGraph
    val overlayFactory: OverlayFactory

    /** Debug builds return something that shows or saves what was read. */
    fun createCaptureSink(service: AccessibilityService): ScreenCaptureSink = ScreenCaptureSink.None
}

/** Overlays need the running service, because Android only lets it draw over other apps. */
fun interface OverlayFactory {
    fun create(service: AccessibilityService): Overlays
}

class Overlays(
    val pause: PauseOverlay,
    val cover: CoverOverlay,
    val notice: Notice,
    /** Takes the notice down early, when the user has left the app it was about. */
    val hideNotice: () -> Unit = {},
)

/** Sees every screen read. Main thread only. Snapshots hold labels, so an implementation must never save those. */
interface ScreenCaptureSink {
    /** True to read the screen even when no setting needs it. */
    val wantsScreen: Boolean get() = false
    fun onCapture(snapshot: ScreenSnapshot, detections: List<Detection>) {}
    /** The app that was read is no longer in front. */
    fun onLeft() {}
    /** The service has stopped. */
    fun close() {}

    object None : ScreenCaptureSink
}
