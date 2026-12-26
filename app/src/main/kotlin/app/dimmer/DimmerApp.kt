package app.dimmer

import android.accessibilityservice.AccessibilityService
import android.app.Application
import app.dimmer.greyscale.ModeGreyscale
import app.dimmer.overlay.ComposePauseOverlay
import app.dimmer.overlay.WindowCoverOverlay
import app.dimmer.overlay.WindowNotice
import app.dimmer.service.AppGraphProvider
import app.dimmer.service.OverlayFactory
import app.dimmer.service.Overlays
import app.dimmer.service.ScreenCaptureSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

class DimmerApp : Application(), AppGraphProvider {
    private val startup = lazy { ProcessGreyscale(CoroutineScope(Dispatchers.IO)) { ModeGreyscale(this) } }
    override val appGraph by lazy { RealAppGraph(this, startup.value) }

    override fun onCreate() {
        super.onCreate()
        // Start recovery even when no accessibility service connects.
        startup.value
    }

    override val overlayFactory = OverlayFactory { service ->
        val notice = WindowNotice(service)
        Overlays(ComposePauseOverlay(service), WindowCoverOverlay(service), notice, notice::hide)
    }

    override fun createCaptureSink(service: AccessibilityService): ScreenCaptureSink =
        DebugWiring.create(service)
}
