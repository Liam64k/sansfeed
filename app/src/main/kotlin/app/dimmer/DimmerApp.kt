package app.dimmer

import android.accessibilityservice.AccessibilityService
import android.app.Application
import app.dimmer.greyscale.ModeGreyscale
import app.dimmer.overlay.ComposePauseOverlay
import app.dimmer.overlay.OverlayTheme
import app.dimmer.overlay.WindowCoverOverlay
import app.dimmer.overlay.WindowNotice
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
    }

    /** Follows the saved choice for as long as the process lives. Started by the first service. */
    private val overlayTheme by lazy {
        OverlayTheme().also { theme ->
            MainScope().launch { appGraph.settings.settings.collect { theme.mode = it.theme } }
        }
    }

    override val overlayFactory = OverlayFactory { service ->
        val notice = WindowNotice(service, overlayTheme)
        Overlays(
            ComposePauseOverlay(service, overlayTheme), WindowCoverOverlay(service, overlayTheme), notice, notice::hide,
        )
    }

    override fun createCaptureSink(service: AccessibilityService): ScreenCaptureSink =
        DebugWiring.create(service)
}
