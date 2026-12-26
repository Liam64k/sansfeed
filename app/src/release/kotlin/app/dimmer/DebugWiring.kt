package app.dimmer

import android.accessibilityservice.AccessibilityService
import app.dimmer.service.ScreenCaptureSink

internal object DebugWiring {
    fun create(@Suppress("UNUSED_PARAMETER") service: AccessibilityService): ScreenCaptureSink =
        ScreenCaptureSink.None
}
