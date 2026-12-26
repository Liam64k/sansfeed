package app.dimmer

import android.accessibilityservice.AccessibilityService
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.inspector.DebugInspector
import app.dimmer.inspector.InspectorState
import app.dimmer.service.ScreenCaptureSink

internal object DebugWiring {
    fun create(service: AccessibilityService): ScreenCaptureSink = object : ScreenCaptureSink {
        private val inspector = DebugInspector(service)
        override val wantsScreen get() = InspectorState.enabled.value

        override fun onCapture(snapshot: ScreenSnapshot, detections: List<Detection>) =
            inspector.show(snapshot, detections)

        override fun onLeft() = inspector.clear()
        override fun close() = inspector.close()
    }
}
