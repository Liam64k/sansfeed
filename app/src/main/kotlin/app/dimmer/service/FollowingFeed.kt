package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapStep

/**
 * How far one app has been taken to the feed of people the user follows. That happens once each time the app is opened,
 * with one more try. After that nothing is pressed, and the suggested feed is empty whenever the user goes there.
 *
 * It outlives a visit, because leaving an app for a moment doesn't open it again.
 */
internal class FollowingFeed {
    /** The app's window that has the feeds. An app that starts again has another one. */
    private var window: Int? = null
    private var leftAt: Long? = null
    private var presses = 0
    private var rows = 0
    private var misses = 0
    /** Something was pressed that leads to the other feed. */
    private var led = false
    private var absences = 0

    /** Nothing more is pressed until the app is opened again. */
    var done = false
        private set

    /**
     * The followed feed is open in the place of the suggested one. Its title scrolls away, and then the two look the
     * same. So this holds until the suggested feed is seen for certain.
     */
    var isFollowed = false
        private set

    fun opened(at: Long) {
        if (leftAt.let { it != null && at - it >= AWAY_MILLIS }) renew()
        leftAt = null
    }

    fun left(at: Long) { leftAt = at }

    /** Everything may be tried again. */
    fun renew() {
        presses = 0
        rows = 0
        misses = 0
        led = false
        absences = 0
        done = false
    }

    /** A read of the app's window [windowId]. [found] is the suggested feed in it, and [onHome] the page that has either feed. */
    fun read(found: Detection?, onHome: Boolean, windowId: Int, provesAbsence: Boolean) {
        if (found?.tap?.step == TapStep.IN_MENU || found != null && found.region == null) return
        if (found != null || onHome) movedTo(windowId)
        when {
            found?.escape == Escape.TAP -> { isFollowed = false; absences = 0 }
            found != null || !provesAbsence -> Unit
            onHome -> { isFollowed = true; done = true }
            led && windowId == window && ++absences >= SURELY_AWAY -> done = true
        }
    }

    private fun movedTo(windowId: Int) {
        if (window == windowId) return
        if (window != null) renew()
        isFollowed = false
        window = windowId
    }

    fun mayPress(step: TapStep): Boolean = !done && misses < MOST_MISSES && when (step) {
        TapStep.ONLY, TapStep.OPENS_MENU -> presses < MOST_PRESSES
        TapStep.IN_MENU -> rows < MOST_PRESSES
    }

    fun pressed(step: TapStep) {
        if (step == TapStep.IN_MENU) rows++ else { presses++; rows = 0 }
        if (step != TapStep.OPENS_MENU) led = true
        absences = 0
    }

    /** What should be pressed wasn't there any more, or the app wouldn't take it. */
    fun missed() { misses++ }

    fun giveUp() { done = true }

    companion object {
        const val MOST_PRESSES = 2
        const val MOST_MISSES = 3
        private const val SURELY_AWAY = 2
        /** Whoever returns later than this opens the app anew. */
        const val AWAY_MILLIS = 30_000L

        /** The page that shows either feed, for apps that can show both in the same place without a tab that says which. */
        val HOMES = mapOf(Section.INSTAGRAM_SUGGESTED to Section.INSTAGRAM_FEED)
    }
}
