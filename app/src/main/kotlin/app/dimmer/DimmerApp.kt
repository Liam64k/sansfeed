package app.dimmer

import android.accessibilityservice.AccessibilityService
import android.app.Application
import app.dimmer.greyscale.ModeGreyscale
import app.dimmer.overlay.AppColours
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

    /** Follows the user's answer about pictures for as long as the process lives. Started by the first service. */
    private val appColours by lazy {
        AppColours().also { colours ->
            MainScope().launch { appGraph.settings.settings.collect { colours.picturesAllowed = it.pictureConsent == true } }
        }
    }

    override val overlayFactory = OverlayFactory { service -> Overlays(WindowCoverOverlay(service, appColours)) }

    override fun createCaptureSink(service: AccessibilityService): ScreenCaptureSink =
        DebugWiring.create(service)
}
