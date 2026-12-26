package app.dimmer.inspector

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import app.dimmer.R
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Main thread only. Call clear on loss of the controlled window or service teardown. */
interface InspectorSink {
    /** Rule IDs must be static identifiers from the rule definitions, never matched content. */
    fun show(snapshot: ScreenSnapshot, detections: List<Detection>, ruleIds: Map<Section, String> = emptyMap())
    fun clear()
}

internal object InspectorState {
    val enabled = mutableStateOf(false)
    val revision = mutableStateOf(0)
    var active: InspectorSink? = null
}

class DebugInspector(private val service: AccessibilityService) : InspectorSink {
    private val windows = service.getSystemService(WindowManager::class.java)!!
    private var latest: ScreenSnapshot? = null
    private var panel: TextView? = null
    private var summary = ""
    private var status = "Save layout"
    private var saving = false

    override fun show(snapshot: ScreenSnapshot, detections: List<Detection>, ruleIds: Map<Section, String>) {
        if (!InspectorState.enabled.value) return
        latest = snapshot.forCapture()
        summary = detections.map { it.section }.distinct().joinToString("\n") { section ->
            val id = ruleIds[section]?.takeIf(rulePattern::matches)
            section.displayName + (id?.let { " · $it" } ?: "")
        }.ifEmpty { "No section detected" }
        if (panel == null) {
            val density = service.resources.displayMetrics.density
            val space = (8 * density).toInt()
            val view = TextView(service).apply {
                typeface = Typeface.create(service.resources.getFont(R.font.google_sans_flex), 500, false)
                textSize = 14f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
                setPadding(space * 2, space, space * 2, space)
                minHeight = space * 6
                maxWidth = space * 32
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener { save() }
            }
            val params = LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                y = space
            }
            try {
                windows.addView(view, params)
            } catch (_: WindowManager.BadTokenException) {
                latest = null
                return
            } catch (_: WindowManager.InvalidDisplayException) {
                latest = null
                return
            }
            panel = view
            InspectorState.active = this
        }
        render()
    }

    private fun render() {
        val value = "$summary\n$status"
        panel?.let { if (it.text != value) it.text = value }
    }

    private fun save() {
        val snapshot = latest ?: return
        if (saving) return
        saving = true
        status = "Saving…"
        render()
        val directory = File(service.noBackupFilesDir, CAPTURE_DIRECTORY)
        writes.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { saveCapture(directory, snapshot) }.isSuccess
            }
            if (saved) InspectorState.revision.value++
            saving = false
            status = if (saved) "Saved · Save again" else "Save failed · Retry"
            render()
        }
    }

    override fun clear() {
        latest = null
        if (!saving) status = "Save layout"
        if (InspectorState.active === this) InspectorState.active = null
        val view = panel ?: return
        panel = null
        try {
            windows.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // The system already removed the service window.
        }
    }

    private companion object {
        val rulePattern = Regex("[A-Za-z0-9_.-]{1,64}")
        val writes = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
