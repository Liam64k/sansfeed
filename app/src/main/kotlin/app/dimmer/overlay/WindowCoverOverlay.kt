package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds

/**
 * Hides areas and takes the touches inside them, with one window for each area. A section's window
 * is moved when its area changes, so the app underneath doesn't show through in between.
 *
 * The status bar and navigation buttons are never covered.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val theme: OverlayTheme = OverlayTheme(),
) : CoverOverlay {
    private var covers = emptyList<Cover>()

    override fun show(areas: List<CoverArea>, onOpen: (Section) -> Unit) {
        if (areas.isEmpty()) return hide()
        val screen = OverlayWindow.usableScreen(service)
        val old = covers.toMutableList()
        val new = mutableListOf<Cover>()
        for (area in areas) {
            val visible = area.region.clipTo(screen)
            if (visible.isEmpty) continue
            val existing = old.firstOrNull { it.section == area.section }
            if (existing != null) {
                old -= existing
                existing.moveTo(visible)
                new += existing
            } else {
                Cover(area.section, visible).takeIf { it.open() }?.let { new += it }
            }
        }
        // Old ones go last, so an area that only changed section is never bare. One that turned
        // out to be gone when it was moved is dropped, and comes back with the next decision.
        covers = new.filter { it.isOpen }
        old.forEach { it.close() }
    }

    override fun hide() {
        val old = covers
        covers = emptyList()
        old.forEach { it.close() }
    }

    private inner class Cover(val section: Section, private var region: Bounds) {
        private val params = OverlayWindow.params(
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            format = PixelFormat.OPAQUE,
        ).apply { place(region) }

        private val window = OverlayWindow(service, onGone = { covers = covers - this }) {
            CoverContent(OverlayText.blocked(section), theme.colors())
        }

        val isOpen: Boolean get() = window.isOpen

        fun open(): Boolean = window.open(params)

        fun moveTo(region: Bounds) {
            if (region == this.region) return
            this.region = region
            params.place(region)
            window.update(params)
        }

        fun close() = window.close()
    }
}

@SuppressLint("RtlHardcoded") // Screen pixels count from the left in every language.
private fun LayoutParams.place(area: Bounds) {
    gravity = Gravity.TOP or Gravity.LEFT
    x = area.left
    y = area.top
    width = area.width
    height = area.height
}

@Composable
private fun CoverContent(text: String, colors: OverlayColors) {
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
