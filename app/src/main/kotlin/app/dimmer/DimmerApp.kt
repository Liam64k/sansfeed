package app.dimmer

import android.accessibilityservice.AccessibilityService
import android.app.Application
import app.dimmer.greyscale.ModeGreyscale
import app.dimmer.overlay.WindowCoverOverlay
import app.dimmer.service.AppGraphProvider
import app.dimmer.service.OverlayFactory
import app.dimmer.service.Overlays
import app.dimmer.service.ScreenCaptureSink
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

class DimmerApp : Application(), AppGraphProvider {
    override val appGraph by lazy { RealAppGraph(this, ModeGreyscale(this)) }

    override fun onCreate() {
        super.onCreate()
        // Grey left behind by a crash must end even if the service never starts again.
        appGraph.greyscale.recover()
        MainScope().launch { appGraph.removeOldFiles() }
    }

    override val overlayFactory = OverlayFactory { service -> Overlays(WindowCoverOverlay(service)) }

    override fun createCaptureSink(service: AccessibilityService): ScreenCaptureSink =
        DebugWiring.create(service)
}
