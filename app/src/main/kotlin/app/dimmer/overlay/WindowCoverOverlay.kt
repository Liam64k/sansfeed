package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager.LayoutParams
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/**
 * Hides or guards areas and takes the touches inside them, with one window for each area. Windows are
 * moved and used again when the areas change, so the app underneath doesn't show through in between.
 *
 * A blank page has the background colour of the app: remembered or from a table at first, then as seen in a picture
 * of the app's bars if the user agreed to pictures. A hidden button gets the colours of the bar beside it. Until those
 * are known it stays visible and only takes the touches, because any other colour would be a square in the bar.
 *
 * The status bar and navigation buttons are never covered. Only touches are taken: a hardware
 * keyboard or a screen reader can still reach what is underneath.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val colours: AppColours,
) : CoverOverlay {
    private var covers = emptyList<Cover>()
    /** Pieces that are no longer needed, until the others have taken their place. */
    private var leaving = emptyList<Cover>()
    private val settling: Later = HandlerLater()
    private var settles = false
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
        val before = covers
        val reused = reuse(before.map { it.area }, visible)
        val pieces = inPieces(before.map { it.area }, visible)
        val spare = before.filterIndexed { i, _ -> i !in reused }
        covers = visible.mapIndexed { i, area ->
            reused[i]?.let { before[it] }?.also { it.change(area, gently = area.isBlank && area.section in pieces) }
                ?: Cover(area).also { it.open() }
        }.filter { it.isWanted }
        // One that turned out to be gone is dropped, and comes back with the next decision.
        val (staying, going) = spare.partition { old -> old.section in pieces && covers.any { it.section == old.section } }
        going.forEach { it.close() }
        leaving = leaving + staying
        if (!settles && (leaving.isNotEmpty() || covers.any { it.isSpread })) {
            settles = true
            settling.run(SETTLE_MILLIS, ::settle)
        }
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
        settling.cancel()
        settle()
        colours.stopLooking()
        media.stop()
    }

    /**
     * The windows of one section can't change at the same moment. So each first covers its old and new place, and only
     * goes to its new place once the others are drawn.
     */
    private fun settle() {
        settles = false
        val old = leaving
        leaving = emptyList()
        old.forEach { it.close() }
        covers.forEach { it.settle() }
    }

    // Colours

    private fun noteChanges(areas: List<CoverArea>, over: CoveredApp) {
        val sameApp = over.app == this.over?.app
        val newPage = over.page != this.over?.page
        this.over = over
        val before = covers.filter { it.area.isBlank }.map { it.section }
        if (areas.any { it.isBlank && (!sameApp || it.section !in before) }) colours.coverAppeared(newApp = !sameApp)
        val dark = isDark()
        if (dark != this.dark && sameApp) colours.coloursChange(SystemClock.elapsedRealtime())
        this.dark = dark
        if (sameApp && areas.any { it.isBlank && it.isButton }) colours.checkBar(SystemClock.elapsedRealtime(), newPage)
    }

    /** Runs again by itself until the colours are known, or the tries are used up. */
    private fun lookAtColours() {
        val over = over
        val window = OverlayWindow.usableScreen(service)?.let { over?.bounds?.within(it) }
        val blank = covers.map { it.area }.filter { it.isBlank }
        if (over == null || window == null || window.isEmpty || blank.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return colours.stopLooking()
        }
        val (buttons, pages) = blank.partition { it.isButton }
        val dark = dark
        colours.look(
            over.app, dark,
            Look(
                over.windowId, over.bounds,
                page = if (pages.isEmpty()) emptyList() else barsOf(window),
                buttons = buttons.associate { it.section to it.region },
                covers = (covers + leaving).filter { it.area.isBlank }.map { it.occupied },
            ),
            now = SystemClock::elapsedRealtime,
            take = picture::take,
            // A picture of the whole screen may show another app if the user has just left this one.
            stillShown = { this.over?.copy(page = over.page) == over && this.dark == dark },
            learned = { covers.forEach { it.paint() } },
            again = ::lookAtColours,
        )
    }

    private fun faceOf(area: CoverArea, occupied: Bounds): Face {
        val app = area.section.app
        return when {
            !area.isBlank -> pressable(app)
            area.isButton -> colours.bar(app, dark, area.section, area.region.height)?.let { Face(rows = it) } ?: pressable(app)
            else -> Face(colours.page(app, dark), tiles = tilesOn(occupied, area.tiles))
        }
    }

    /** Invisible until it is touched. */
    private fun pressable(app: SocialApp) = Face(press = if (colours.isDark(app, dark)) LIGHT_PRESS else DARK_PRESS)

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

        /** Where the window is now. */
        var occupied = area.region
            private set
        val isSpread: Boolean get() = occupied != area.region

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
            leaving = leaving - this
            matchSound()
        }

        fun paint() {
            window?.paint(faceOf(area, occupied), OverlayText.of(area))
        }

        fun change(area: CoverArea, gently: Boolean) {
            this.area = area
            moveTo(if (gently) occupied.around(area.region) else area.region)
            paint()
        }

        fun settle() {
            moveTo(area.region)
            paint()
        }

        private fun moveTo(region: Bounds) {
            if (region == occupied) return
            occupied = region
            params.place(region)
            window?.update(params)
        }

        fun close() {
            retry.cancel()
            window?.close()
        }
    }
}

/** About a tenth of white or black. */
private const val LIGHT_PRESS = 0x1AFFFFFF
private const val DARK_PRESS = 0x14000000

/** Time for a new window to be drawn. */
private const val SETTLE_MILLIS = 150L

internal val CoverArea.isBlank get() = style == CoverStyle.BLANK
private val CoverArea.isButton get() = section.kind == SectionKind.BUTTON

@SuppressLint("RtlHardcoded") // Screen pixels count from the left in every language.
private fun LayoutParams.place(area: Bounds) {
    gravity = Gravity.TOP or Gravity.LEFT
    x = area.left
    y = area.top
    width = area.width
    height = area.height
}
