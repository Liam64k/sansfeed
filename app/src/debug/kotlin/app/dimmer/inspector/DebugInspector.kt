package app.dimmer.inspector

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.dimmer.R
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Main thread only. Clear on window loss. Close on service unbind or destruction. */
interface InspectorSink : AutoCloseable {
    /** Pass immutable snapshots and static rule IDs. Detection itself exposes only the section and escape. */
    fun show(snapshot: ScreenSnapshot, detections: List<Detection>, ruleIds: Map<Section, String> = emptyMap())
    fun clear()
    override fun close() = clear()
}

internal object InspectorState {
    val enabled = mutableStateOf(false)
    val revision = mutableStateOf(0)
    var active: InspectorSink? = null
}

internal interface Readout {
    fun attach(save: () -> Unit, detached: () -> Unit): Boolean
    fun render(text: String)
    fun remove()
}

class DebugInspector internal constructor(
    private val panel: Readout,
    private val directory: () -> File,
    private val owner: LifecycleOwner? = null,
) : InspectorSink, DefaultLifecycleObserver {
    constructor(service: AccessibilityService) : this(
        AndroidReadout(service),
        { File(service.applicationContext.noBackupFilesDir, CAPTURE_DIRECTORY) },
        service as? LifecycleOwner,
    )

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main)
    private var latest: ScreenSnapshot? = null
    private var summary = ""
    private var status = SAVE
    private var saving = false

    init {
        owner?.lifecycle?.let {
            if (it.currentState == androidx.lifecycle.Lifecycle.State.DESTROYED) close()
            else it.addObserver(this)
        }
    }

    override fun onDestroy(owner: LifecycleOwner) = close()

    override fun show(snapshot: ScreenSnapshot, detections: List<Detection>, ruleIds: Map<Section, String>) {
        if (!job.isActive) return
        val app = SocialApp.fromPackage(snapshot.packageName)
        if (!InspectorState.enabled.value || app == null) {
            clear()
            return
        }
        if (InspectorState.active !== this) {
            InspectorState.active?.close()
            if (!panel.attach(::save, ::clear)) return
            InspectorState.active = this
        }
        // Keep only the latest immutable reference. Walk the tree only on an explicit save.
        latest = snapshot
        summary = detections.map { it.section }.filter { it.app == app }.distinct().joinToString("\n") { section ->
            val id = ruleIds[section]?.takeIf(rulePattern::matches)
            section.displayName + (id?.let { " · $it" } ?: "")
        }.ifEmpty { "No section detected" }
        render()
    }

    private fun render() = panel.render("$summary\n$status")

    private fun save() {
        val snapshot = latest ?: return
        if (saving) return
        saving = true
        status = "Saving…"
        render()
        scope.launch {
            val saved = writeCapture(directory, snapshot)
            if (saved) InspectorState.revision.value++
            saving = false
            status = if (saved) "Saved · Save again" else "Save failed · Retry"
            render()
        }
    }

    override fun clear() {
        latest = null
        job.cancelChildren()
        saving = false
        status = SAVE
        if (InspectorState.active !== this) return
        InspectorState.active = null
        panel.remove()
    }

    override fun close() {
        job.cancel()
        owner?.lifecycle?.removeObserver(this)
        clear()
    }

    private companion object {
        const val SAVE = "Save layout"
        val rulePattern = Regex("[A-Za-z0-9_.-]{1,64}")
    }
}

internal suspend fun writeCapture(directory: () -> File, snapshot: ScreenSnapshot): Boolean =
    withContext(Dispatchers.IO) {
        try {
            saveCapture(directory(), snapshot)
            true
        } catch (_: Exception) {
            // Exception details can include source data. Only return a fixed failure signal.
            false
        }
    }

internal const val READOUT_ACCESSIBILITY = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
internal const val READOUT_FLAGS = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL

private class AndroidReadout(private val service: AccessibilityService) : Readout {
    private val windows = service.getSystemService(WindowManager::class.java)!!
    private var panel: TextView? = null

    override fun attach(save: () -> Unit, detached: () -> Unit): Boolean {
        val space = (8 * service.resources.displayMetrics.density).toInt()
        val view = object : TextView(service) {
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                if (panel === this) {
                    panel = null
                    detached()
                }
            }
        }.apply {
            importantForAccessibility = READOUT_ACCESSIBILITY
            isSaveEnabled = false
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
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, READOUT_FLAGS, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = space
        }
        try {
            windows.addView(view, params)
        } catch (_: WindowManager.BadTokenException) {
            return false
        } catch (_: WindowManager.InvalidDisplayException) {
            return false
        }
        panel = view
        return true
    }

    override fun render(text: String) {
        panel?.let { if (it.text != text) it.text = text }
    }

    override fun remove() {
        val view = panel ?: return
        panel = null
        view.setOnClickListener(null)
        try {
            windows.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // The system already removed the service window.
        }
    }
}
