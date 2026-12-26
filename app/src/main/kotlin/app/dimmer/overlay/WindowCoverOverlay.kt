package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds

/**
 * Hides one area and takes the touches inside it. The same window is moved when the area
 * changes, so the app underneath doesn't show through in between.
 */
class WindowCoverOverlay(private val service: AccessibilityService) : CoverOverlay {
    private var section by mutableStateOf<Section?>(null)
    private var window: OverlayWindow? = null
    private var params: LayoutParams? = null
    private var region: Bounds? = null

    /** [region] is in screen pixels. The status bar and navigation buttons are never covered. */
    override fun show(section: Section, region: Bounds) {
        val visible = region.clipTo(OverlayWindow.usableScreen(service))
        if (visible.isEmpty) return hide()

        this.section = section
        val window = window
        if (window == null) {
            open(visible)
        } else if (visible != this.region) {
            this.region = visible
            window.update(params!!.apply { place(visible) })
        }
    }

    override fun hide() {
        window?.close()
        window = null
        params = null
        region = null
        section = null
    }

    private fun open(visible: Bounds) {
        val params = OverlayWindow.params(
            title = "Dimmer",
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            format = PixelFormat.OPAQUE,
        ).apply { place(visible) }
        val opened = OverlayWindow(service, onGone = ::hide) { section?.let { CoverContent(OverlayText.blocked(it)) } }
        if (opened.open(params)) {
            window = opened
            this.params = params
            region = visible
        } else {
            hide()
        }
    }

    @android.annotation.SuppressLint("RtlHardcoded") // Screen pixels count from the left in every language.
    private fun LayoutParams.place(area: Bounds) {
        gravity = Gravity.TOP or Gravity.LEFT
        x = area.left
        y = area.top
        width = area.width
        height = area.height
    }
}

@Composable
private fun CoverContent(text: String) {
    val colors = overlayColors()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clearAndSetSemantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        if (maxHeight >= OverlaySize.coverTextMinHeight && maxWidth >= OverlaySize.coverTextMinWidth) {
            BasicText(
                text = text,
                style = OverlayType.label.copy(color = colors.text, textAlign = TextAlign.Center),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = OverlaySize.step * 2),
            )
        }
    }
}
