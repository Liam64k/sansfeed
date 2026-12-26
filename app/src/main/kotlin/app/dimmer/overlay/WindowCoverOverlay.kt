package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
 * The status bar and navigation buttons are never covered. Only touches are taken: a hardware
 * keyboard or a screen reader can still reach what is underneath.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val theme: OverlayTheme = OverlayTheme(),
) : CoverOverlay {
    private var covers = emptyList<Cover>()
    private var onOpen: (Section) -> Unit = {}

    override fun show(areas: List<CoverArea>, onOpen: (Section) -> Unit) {
        this.onOpen = onOpen
        // Without a screen to measure there is nothing to put a window on either.
        val screen = OverlayWindow.usableScreen(service)
        if (areas.isEmpty() || screen == null) return hide()
        val old = covers.toMutableList()
        val new = mutableListOf<Cover>()
        for (area in areas) {
            val visible = area.region.clipTo(screen)
            if (visible.isEmpty) continue
            val existing = old.firstOrNull { it.section == area.section }
            if (existing != null) {
                old -= existing
                existing.waiting = area.waiting
                existing.moveTo(visible)
                new += existing
            } else {
                new += Cover(area.section, visible, area.waiting).also { it.open() }
            }
        }
        // Old ones go last, so an area that only changed section is never bare. One that turned
        // out to be gone when it was moved is dropped, and comes back with the next decision.
        covers = new.filter { it.isWanted }
        old.forEach { it.close() }
    }

    override fun hide() {
        val old = covers
        covers = emptyList()
        onOpen = {}
        old.forEach { it.close() }
    }

    private inner class Cover(val section: Section, private var region: Bounds, waiting: Boolean) {
        var waiting by mutableStateOf(waiting)

        private val params = OverlayWindow.params(
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            format = PixelFormat.OPAQUE,
        ).apply { place(region) }

        private val retry = WindowRetry()
        private var window: OverlayWindow? = null

        private fun newWindow() = OverlayWindow(service, onGone = ::drop) {
            val colors = theme.colors()
            if (waiting) {
                WaitingCover(OverlayText.paused(section), colors) { onOpen(section) }
            } else {
                BlockedCover(OverlayText.blocked(section), colors)
            }
        }

        /** Open, or refused and about to be tried again. */
        val isWanted: Boolean get() = window?.isOpen == true || retry.waiting

        fun open() = retry.open(
            open = { newWindow().also { window = it }.open(params) },
            refused = ::drop,
        )

        private fun drop() {
            covers = covers - this
        }

        fun moveTo(region: Bounds) {
            if (region == this.region) return
            this.region = region
            params.place(region)
            window?.update(params)
        }

        fun close() {
            retry.cancel()
            window?.close()
        }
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
private fun BlockedCover(text: String, colors: OverlayColors) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clearAndSetSemantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        if (maxHeight >= OverlaySize.coverTextMinHeight && maxWidth >= OverlaySize.coverTextMinWidth) {
            CoverText(text, colors, Modifier.padding(horizontal = OverlaySize.step * 2))
        }
    }
}

/** The text and one button. An area with no room for a button is a button as a whole. */
@Composable
private fun WaitingCover(text: String, colors: OverlayColors, onOpen: () -> Unit) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(colors.background),
        contentAlignment = Alignment.Center,
    ) {
        val spacing = Arrangement.spacedBy(OverlaySize.step * 2, Alignment.CenterHorizontally)
        when {
            maxHeight >= OverlaySize.coverStackedMinHeight && maxWidth >= OverlaySize.coverTextMinWidth -> Column(
                modifier = Modifier.padding(OverlaySize.step * 2),
                verticalArrangement = Arrangement.spacedBy(OverlaySize.step * 2),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CoverText(text, colors, Modifier.weight(1f, fill = false))
                OutlineButton(OverlayText.OPEN, colors, onOpen)
            }

            maxHeight >= OverlaySize.buttonHeight && maxWidth >= OverlaySize.coverRowMinWidth -> Row(
                modifier = Modifier.padding(horizontal = OverlaySize.step * 2),
                horizontalArrangement = spacing,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverText(text, colors, Modifier.weight(1f, fill = false))
                OutlineButton(OverlayText.OPEN, colors, onOpen)
            }

            else -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClickLabel = OverlayText.OPEN, role = Role.Button, onClick = onOpen)
                    .clearAndSetSemantics { contentDescription = text },
            )
        }
    }
}

@Composable
private fun CoverText(text: String, colors: OverlayColors, modifier: Modifier) = BasicText(
    text = text,
    style = OverlayType.label.copy(color = colors.text, textAlign = TextAlign.Center),
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
)
