package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager.LayoutParams
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/**
 * Hides or guards areas and takes the touches inside them, with one window for each area. Windows are
 * moved and used again when the areas change, so the app underneath doesn't show through in between.
 *
 * A blank cover has the background colour of the app: remembered or from a table at first, then as
 * seen in a picture of the app's bars if the user agreed to pictures.
 *
 * The status bar and navigation buttons are never covered. Only touches are taken: a hardware
 * keyboard or a screen reader can still reach what is underneath.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val colours: AppColours,
) : CoverOverlay {
    private var covers = emptyList<Cover>()
    private var over: CoveredApp? = null
    private var dark = false
    private val media = MediaPause(service)
    private val picture = ColourPicture(service)

    override fun show(areas: List<CoverArea>, over: CoveredApp) {
        // Without a screen to measure there is nothing to put a window on either.
        val screen = OverlayWindow.usableScreen(service)
        if (areas.isEmpty() || screen == null) return hide()
        val visible = areas.map { it.copy(region = it.region.within(screen)) }.filterNot { it.region.isEmpty }
        noteChanges(visible, over)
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
        lookAtColours()
    }

    /** Only for covers that Android really put on screen. */
    private fun matchSound() = if (covers.any { it.isOpen && it.section.playsVideo }) media.start() else media.stop()

    override fun hide() {
        val old = covers
        covers = emptyList()
        over = null
        old.forEach { it.close() }
        colours.stopLooking()
        media.stop()
    }

    // Colours

    private fun noteChanges(areas: List<CoverArea>, over: CoveredApp) {
        val sameApp = over.app == this.over?.app
        this.over = over
        val before = covers.filter { it.area.isBlank }.map { it.section }
        if (areas.any { it.isBlank && (!sameApp || it.section !in before) }) colours.coverAppeared(newApp = !sameApp)
        val dark = isDark()
        if (dark != this.dark && sameApp) colours.coloursChange(SystemClock.elapsedRealtime())
        this.dark = dark
    }

    /** Runs again by itself until the colours are known, or the tries are used up. */
    private fun lookAtColours() {
        val over = over
        val window = OverlayWindow.usableScreen(service)?.let { over?.bounds?.within(it) }
        val blank = covers.map { it.area }.filter { it.isBlank }
        if (over == null || window == null || window.isEmpty || blank.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return colours.stopLooking()
        }
        val areas = blank.groupBy { it.place }.mapValues { (place, blanks) ->
            if (place == Place.PAGE) barsOf(window) else blanks.flatMap { besides(it.region, window) }
        }
        val dark = dark
        colours.look(
            over.app, dark, Look(over.windowId, over.bounds, areas, blank.map { it.region }),
            now = SystemClock::elapsedRealtime,
            take = picture::take,
            // A picture of the whole screen may show another app if the user has just left this one.
            stillShown = { this.over == over && this.dark == dark },
            learned = { covers.forEach { it.paint() } },
            again = ::lookAtColours,
        )
    }

    private fun colourOf(area: CoverArea): Int {
        val app = over?.app ?: area.section.app
        return if (area.isBlank) colours.of(Surroundings(app, dark, area.place)) else Color.TRANSPARENT
    }

    /** The phone's own setting. Dimmer's resources follow the choice made in Dimmer, so they come second. */
    private fun isDark(): Boolean =
        when (attempt("Reading dark mode") { service.getSystemService(UiModeManager::class.java)?.nightMode }) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            // By the clock. This doesn't say which of the two it is now.
            else -> service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }

    private inner class Cover(area: CoverArea) {
        var area = area
            private set
        val section: Section get() = area.section

        private val params = OverlayWindow.params().apply { place(area.region) }
        private val retry = WindowRetry()
        private var window: OverlayWindow? = null

        val isOpen: Boolean get() = window?.isOpen == true

        /** Open, or refused and about to be tried again. */
        val isWanted: Boolean get() = isOpen || retry.waiting

        fun open() = retry.open(
            open = {
                val new = OverlayWindow(service, onGone = ::drop)
                window = new
                paint()
                new.open(params).also { matchSound() }
            },
            refused = ::drop,
        )

        private fun drop() {
            covers = covers - this
            matchSound()
        }

        fun paint() {
            window?.paint(colourOf(area), OverlayText.of(area))
        }

        fun change(area: CoverArea) {
            val moved = area.region != this.area.region
            this.area = area
            paint()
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

private val CoverArea.isBlank get() = style == CoverStyle.BLANK
private val CoverArea.place get() = if (section.kind == SectionKind.BUTTON) Place.BAR else Place.PAGE

@SuppressLint("RtlHardcoded") // Screen pixels count from the left in every language.
private fun LayoutParams.place(area: Bounds) {
    gravity = Gravity.TOP or Gravity.LEFT
    x = area.left
    y = area.top
    width = area.width
    height = area.height
}
