package app.dimmer.service

import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/**
 * What someone who uses Dimmer was promised, checked from outside: by what can be seen and where they end up, and never
 * by Dimmer's own rules. Time is counted in reads of the page as well, because a slow phone may take longer.
 */
internal class Promises(private val sim: Sim) {
    private var shown: Pair<Kind, Int>? = null
    private var landed = false
    private var scrolled = 0
    private var bareSince: Long? = null
    private var overSince: Long? = null
    private var sentSince: Long? = null
    private var watchedSince: Long? = null
    private var barePlace = 0
    private val told = mutableSetOf<String>()

    /** The blocked pictures on this page are covered. */
    val isHidden get() = landed

    /** How long blocked pictures were in sight, and how long a cover lay over something else. */
    val bareFor = mutableListOf<Long>()
    val overFor = mutableListOf<Long>()

    private fun reset() { shown = null; landed = false; bareSince = null; overSince = null; sentSince = null; watchedSince = null; told.clear() }
    private fun fail(rule: String, what: String) { if (told.add(rule)) sim.fail(rule, what) }

    /** Reads that began after [since] and are over. */
    private fun readsSince(since: Long) = sim.finished.count { it >= since }
    private fun overdue(since: Long, reads: Int, millis: Long) = sim.now - since > millis && readsSince(since) >= reads
    private fun reads(since: Long) = "for ${sim.now - since} ms and ${readsSince(since)} whole reads, the last took ${sim.readMillis}"

    fun check() {
        val app = sim.inSight() ?: return reset()
        val kind = app.shownKind
        (kind to app.windowId).let { if (it != shown) { reset(); shown = it } }
        val blank = sim.cover.areas.filter { it.style == CoverStyle.BLANK && it.section.kind != SectionKind.BUTTON }.map { it.region }

        val content = app.model.content(kind, app.scrolled, sim::blockedNow)
        if (content == null) landed = false
        val bareAt = content?.let { firstBare(it, blank) }
        // What someone scrolls into sight themselves is no blinking.
        if (app.scrolled != scrolled) { scrolled = app.scrolled; landed = false }
        if (app.whole && content != null) {
            if (landed && bareAt != null) { told -= "COVER BLINKS"; fail("COVER BLINKS", "${app.model} $kind bare at $bareAt again, covers $blank") }
            landed = bareAt == null
        }
        if (bareAt != null && app.whole) {
            val since = bareSince ?: sim.now.also { bareSince = it }
            barePlace = bareAt
            if (overdue(since, 3, 1_000)) fail("STILL IN SIGHT", "${app.model} $kind at $barePlace ${reads(since)}, covers $blank")
        } else { bareSince?.let { bareFor += sim.now - it }; bareSince = null; told -= "STILL IN SIGHT" }

        val isSent = app.isSentVideo && sim.blockedNow(app.model.sent!!) && app.shownKind == app.model.sentKind
        val over = (if (isSent) emptyList() else app.model.free(kind, app.scrolled, sim::blockedNow)).firstNotNullOfOrNull { (name, area) ->
            blank.firstOrNull { it.within(area).let { shared -> shared.width > 8 && shared.height > 8 } }?.let { name to it }
        }
        if (over != null) {
            val since = overSince ?: sim.now.also { overSince = it }
            // After a drag it takes about 1.5 s until the row of stories is free again.
            if (overdue(since, 4, if (over.first == "STORIES") 1_800 else 1_500)) fail("${over.first} COVERED", "${app.model} $kind by ${over.second} ${reads(since)}")
        } else { overSince?.let { overFor += sim.now - it }; overSince = null }

        if (isSent) {
            val since = sentSince ?: sim.now.also { sentSince = it }
            // Dimmer presses Back once. If the app loses that one, the video only has to be empty.
            if (app.obeys && overdue(since, 4, 3_500)) fail("SENT VIDEO STAYS", "${app.model} ${reads(since)}")
        } else sentSince = null
        if (isSent && blank.none { it.height > app.root.bounds.height / 2 }) {
            val since = watchedSince ?: sim.now.also { watchedSince = it }
            if (overdue(since, 2, 1_000)) fail("SENT VIDEO IN SIGHT", "${app.model} ${reads(since)}")
        } else watchedSince = null
    }

    /** The first height at which [area] is not covered. */
    private fun firstBare(area: Bounds, covers: List<Bounds>): Int? {
        for (y in area.top + 2 until area.bottom - 2 step 16) for (x in intArrayOf(5, 360, 720, 1_075))
            if (covers.none { x in it.left until it.right && y in it.top until it.bottom }) return y
        return null
    }
}
