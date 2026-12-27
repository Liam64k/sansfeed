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
 * were seen for the first time it stays visible and only takes the touches, because any other colour would be a square in the bar.
 *
 * The status bar and navigation buttons are never covered. Only touches are taken: a hardware
 * keyboard or a screen reader can still reach what is underneath.
 */
class WindowCoverOverlay(
    private val service: AccessibilityService,
    private val colours: AppColours,
) : CoverOverlay {
    private var covers = emptyList<Cover>()
    /** What a page shows around a bar that floats over it. */
    private var aroundBar: Cover? = null
    /** Pieces that are no longer needed, until the others have taken their place. */
    private var leaving = emptyList<Cover>()
    private val settling: Later = HandlerLater()
    private var settles = false
    private var over: CoveredApp? = null
    private var dark = false
    private val media = MediaPause(service)
    /** Taking a picture can wait until new covers are drawn. */
    private val looking: Later = HandlerLater()
    private var opensNew = false
    private val picture = ColourPicture(service)
    private val row = RowCover(HandlerLater(), ::openRow)
    /** The one that [row] belongs to, and what is painted there. */
    private var underRow: Cover? = null
    private var rowPart: RowPart? = null

    override fun show(areas: List<CoverArea>, over: CoveredApp) {
        // Without a screen to measure there is nothing to put a window on either.
        val screen = OverlayWindow.usableScreen(service)
        if (areas.isEmpty() || screen == null) return hide()
        val visible = areas.map { it.copy(region = it.region.within(screen), whole = it.whole?.within(screen)) }.filterNot { it.region.isEmpty }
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
        followRow(over)
        going.forEach { it.close() }
        leaving = leaving + staying
        if (!settles && (leaving.isNotEmpty() || covers.any { it.isSpread })) {
            settles = true
            settling.run(SETTLE_MILLIS, ::settle)
        }
        coverAroundBar(visible, screen)
        // The sound of a video would go on under its cover. Other pages may have the user's music playing over them.
        matchSound()
        if (opensNew) looking.run(DRAW_MILLIS, ::lookAtColours) else lookAtColours()
        opensNew = false
    }

    /** Only over a page in one piece. */
    private fun followRow(over: CoveredApp) {
        val cover = covers.filter { it.area.isBlank && !it.area.isButton }.singleOrNull()
        if (cover != underRow) row.close()
        underRow = cover
        cover?.run { row.follow(area.region, occupied, area.whole, over.menuTakesTouches, grow = ::grow) }
    }

    private fun openRow(place: Bounds): RowWindow? = RowPart(place).also { rowPart = it }.takeIf { it.open() }

    /** Takes no touches: the bar is in the middle of it. */
    private fun coverAroundBar(areas: List<CoverArea>, screen: Bounds) {
        val area = areas.firstOrNull { it.isBlank && it.behindBar != null }
        val behind = area?.behindBar
        val region = behind?.area?.within(screen)
        if (area == null || behind == null || region == null || region.isEmpty) {
            aroundBar?.close()
            aroundBar = null
            return
        }
        val wanted = area.copy(region = region)
        val cover = aroundBar?.takeIf { it.isWanted } ?: return Cover(wanted, touchable = false).let { aroundBar = it; it.open() }
        cover.change(wanted, gently = false)
    }

    /** Only for covers that Android really put on screen. */
    private fun matchSound() = if (covers.any { it.isOpen && it.section.playsVideo }) media.start() else media.stop()

    override fun hide() {
        val old = covers
        covers = emptyList()
        row.close()
        underRow = null
        over = null
        old.forEach { it.close() }
        aroundBar?.close()
        aroundBar = null
        settling.cancel()
        settle()
        looking.cancel()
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
        val last = this.over
        val sameApp = over.app == last?.app
        this.over = over
        val before = covers.filter { it.area.isBlank }.map { it.section }
        val appeared = areas.any { it.isBlank && (!sameApp || it.section !in before) }
        if (appeared) colours.coverAppeared(newApp = !sameApp)
        val dark = isDark()
        val themeChanged = dark != this.dark
        this.dark = dark
        if (sameApp && themeChanged) return colours.coloursChange(SystemClock.elapsedRealtime())
        if (areas.none { it.isBlank && it.isButton }) return
        // A page that is covered now and wasn't before is another one too.
        val pages = areas.filterNot { it.isButton }.mapTo(mutableSetOf()) { it.section }
        val samePages = pages == covers.map { it.area }.filterNot { it.isButton }.mapTo(mutableSetOf()) { it.section }
        if (sameApp && over.page == last?.page && over.windowId == last.windowId && samePages) {
            colours.checkBar(SystemClock.elapsedRealtime())
        } else {
            val buttons = areas.filter { it.isBlank && it.isButton }.associate { it.section to it.region.height }
            colours.pageChanged(place(over.app), buttons, SystemClock.elapsedRealtime(), appeared)
        }
    }

    private fun place(app: SocialApp) = Place(app, dark, over?.page ?: 0)

    /** Runs again by itself until the colours are known, or the tries are used up. */
    private fun lookAtColours() {
        val over = over
        val window = OverlayWindow.usableScreen(service)?.let { over?.bounds?.within(it) }
        val blank = covers.map { it.area }.filter { it.isBlank }
        if (over == null || window == null || window.isEmpty || blank.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return colours.stopLooking()
        }
        val (buttons, pages) = blank.partition { it.isButton }
        val at = place(over.app)
        colours.look(
            at,
            Look(
                over.windowId, over.bounds,
                page = if (pages.isEmpty()) emptyList() else barsOf(window),
                shades = listOf(usualBackground(over.app, dark = false), usualBackground(over.app, dark = true)),
                buttons = buttons.associate { it.section to it.region },
                known = buttons.mapNotNull { button -> colours.knownBar(at, button.section, button.region.height)?.let { button.section to it } }.toMap(),
                covers = (covers + leaving + listOfNotNull(aroundBar)).filter { it.area.isBlank }.map { it.occupied } + listOfNotNull(row.hidden),
            ),
            now = SystemClock::elapsedRealtime,
            take = picture::take,
            // A picture of the whole screen may show another app if the user has just left this one.
            stillShown = { this.over == over && this.dark == at.dark },
            learned = { (covers + listOfNotNull(aroundBar)).forEach { it.paint(fades = true) } },
            again = ::lookAtColours,
        )
    }

    private fun faceOf(area: CoverArea, occupied: Bounds, holes: List<Hole>): Face {
        val app = area.section.app
        return when {
            !area.isBlank -> pressable(app)
            area.isButton -> colours.bar(place(app), area.section, area.region.height, over?.let { fillsWidth(area.region, it.bounds) } == true)?.let { Face(rows = it) } ?: pressable(app)
            else -> Face(colours.page(place(app)), tiles = tilesOn(occupied, area.tiles), holes = holes)
        }
    }

    /** Invisible until it is touched. */
    private fun pressable(app: SocialApp) = Face(press = if (colours.isDark(place(app))) LIGHT_PRESS else DARK_PRESS)

    /** The phone's own setting. Dimmer's resources follow the choice made in Dimmer, so they come second. */
    private fun isDark(): Boolean =
        when (attempt("Reading dark mode") { service.getSystemService(UiModeManager::class.java)?.nightMode }) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            // By the clock. This doesn't say which of the two it is now.
            else -> service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }

    private inner class Cover(area: CoverArea, private val touchable: Boolean = true) {
        var area = area
            private set
        val section: Section get() = area.section

        /** Where the window is now. */
        var occupied = area.region
            private set
        val isSpread: Boolean get() = occupied != area.region && !hasRow
        /** The rest of its area is covered by [row]. */
        private var hasRow = false

        private val params = OverlayWindow.params(touchable).apply { place(area.region) }
        private val retry = WindowRetry()
        private var window: OverlayWindow? = null

        val isOpen: Boolean get() = window?.isOpen == true

        /** Open, or refused and about to be tried again. */
        val isWanted: Boolean get() = isOpen || retry.waiting

        fun open() {
            letThrough()
            retry.open(
                open = {
                    opensNew = true
                    val new = OverlayWindow(service, onGone = ::drop)
                    window = new
                    paint()
                    new.open(params).also { matchSound() }
                },
                refused = ::drop,
            )
        }

        private fun drop() {
            covers = covers - this
            leaving = leaving - this
            if (aroundBar == this) aroundBar = null
            matchSound()
        }

        fun paint(fades: Boolean = false) {
            val tiles = area.tiles
            val above = rowPart?.takeIf { this == underRow }
            window?.paint(faceOf(area, occupied, if (touchable) emptyList() else holes()), OverlayText.of(area), fades, above?.run { { showTiles(tiles) } })
            // In the same colour, also when the phone turns dark.
            above?.paint(fades)
        }

        private fun holes(): List<Hole> =
            area.behindBar?.let { holesFor(it, occupied, service.resources.displayMetrics.density) }.orEmpty()

        fun change(area: CoverArea, gently: Boolean) {
            this.area = area
            letThrough()
            hasRow = this == underRow && row.takes(area.region, occupied)
            if (!hasRow) moveTo(if (gently) occupied.around(area.region) else area.region)
            paint()
        }

        fun grow() {
            hasRow = false
            settle()
        }

        fun settle() {
            if (!hasRow) moveTo(area.region)
            paint()
        }

        private fun letThrough() {
            val flags = OverlayWindow.withTouches(params.flags, touchable && over?.menuTakesTouches != true)
            if (flags == params.flags) return
            params.flags = flags
            window?.update(params)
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

    /** The window of [row]. */
    private inner class RowPart(private val place: Bounds) : RowWindow {
        private val params = OverlayWindow.params(touchable = false).apply { place(place) }
        private val window = OverlayWindow(service, onGone = {})
        private var line: Int? = null
        /** Those that the cover below has been drawn with. New ones wait for that, or a grid would begin with one row. */
        private var tilesBelow = emptyList<Bounds>()

        override val isOpen: Boolean get() = window.isOpen

        fun open(): Boolean {
            paint()
            return window.open(params)
        }

        override fun blankFrom(line: Int?) {
            this.line = line
            paint()
        }

        fun showTiles(tiles: List<Bounds>) {
            if (tiles == tilesBelow) return
            tilesBelow = tiles
            paint()
        }

        fun paint(fades: Boolean = false) {
            val area = underRow?.area
            val line = line
            if (area == null || line == null) return window.paint(Face(), "", fades = false)
            // A page without tiles has none here either, at once.
            val shown = if (area.tiles.isEmpty()) emptyList() else tilesBelow
            val tiles = tilesOn(area.region, shown).map { it.from(Bounds(place.left - area.region.left, place.top - area.region.top, 0, 0)) }
            val page = faceOf(area, place, holes = emptyList())
            window.paint(page.copy(tiles = tiles, free = line - place.top), OverlayText.of(area), fades)
        }

        override fun takeTouches(on: Boolean) {
            params.flags = OverlayWindow.withTouches(params.flags, on)
            window.update(params)
        }

        override fun close() = window.close()
    }
}

/** About a tenth of white or black. */
private const val LIGHT_PRESS = 0x1AFFFFFF
private const val DARK_PRESS = 0x14000000

/** Time for a new window to be drawn. */
private const val SETTLE_MILLIS = 150L
private const val DRAW_MILLIS = 150L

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
