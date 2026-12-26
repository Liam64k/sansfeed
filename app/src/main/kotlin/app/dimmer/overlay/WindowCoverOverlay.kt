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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/**
 * Hides areas and takes the touches inside them, with one window for each area. Windows are
 * moved and used again when the areas change, so the app underneath doesn't show through in between.
 *
 * The status bar and navigation buttons are never covered. Only touches are taken: a hardware
 * keyboard or a screen reader can still reach what is underneath.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val theme: OverlayTheme = OverlayTheme(),
) : CoverOverlay {
    private var covers = emptyList<Cover>()
    private val media = MediaPause(service)

    override fun show(areas: List<CoverArea>, over: CoveredApp) {
        // Without a screen to measure there is nothing to put a window on either.
        val screen = OverlayWindow.usableScreen(service)
        if (areas.isEmpty() || screen == null) return hide()
        val visible = areas.map { it.copy(region = it.region.within(screen)) }.filterNot { it.region.isEmpty }
        val spare = covers.toMutableList()
        val kept = visible.map { area ->
            spare.firstOrNull { it.section == area.section }?.also { spare -= it }
        }
        // A window left over from another section is used again. A new one takes a moment to draw,
        // and the app underneath would show in between.
        covers = visible.mapIndexed { i, area ->
            (kept[i] ?: spare.removeFirstOrNull())?.also { it.change(area) } ?: Cover(area).also { it.open() }
        }.filter { it.isWanted }
        // One that turned out to be gone is dropped, and comes back with the next decision.
        spare.forEach { it.close() }
        // The sound of a video would go on under its cover. Other pages may have the user's music playing over them.
        matchSound()
    }

    /** Only for covers that Android really put on screen. */
    private fun matchSound() = if (covers.any { it.isOpen && it.section.playsVideo }) media.start() else media.stop()

    override fun hide() {
        val old = covers
        covers = emptyList()
        old.forEach { it.close() }
        media.stop()
    }

    private inner class Cover(area: CoverArea) {
        private var area by mutableStateOf(area)
        val section: Section get() = area.section

        private val params = OverlayWindow.params(
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL,
            format = PixelFormat.OPAQUE,
        ).apply { place(area.region) }

        private val retry = WindowRetry()
        private var window: OverlayWindow? = null

        private fun newWindow() = OverlayWindow(service, onGone = ::drop) {
            BlockedCover(OverlayText.blocked(section), showsText = section.kind != SectionKind.BUTTON, theme.colors())
        }

        val isOpen: Boolean get() = window?.isOpen == true

        /** Open, or refused and about to be tried again. */
        val isWanted: Boolean get() = isOpen || retry.waiting

        fun open() = retry.open(
            open = { newWindow().also { window = it }.open(params).also { matchSound() } },
            refused = ::drop,
        )

        private fun drop() {
            covers = covers - this
            matchSound()
        }

        fun change(area: CoverArea) {
            val moved = area.region != this.area.region
            this.area = area
            if (!moved) return
            params.place(area.region)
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
private fun BlockedCover(text: String, showsText: Boolean, colors: OverlayColors) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clearAndSetSemantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        if (showsText && maxHeight >= OverlaySize.coverTextMinHeight && maxWidth >= OverlaySize.coverTextMinWidth) {
            CoverText(text, colors, Modifier.padding(horizontal = OverlaySize.step * 2))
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
