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
    /** The app was just opened, so another window is another start of it. Turning the phone gives one as well. */
    private var arriving = true
    private var wasBlocked = false
    /** Something was pressed that leads to the other feed. */
    private var led = false
    private var absences = 0
    /** When the switch through a menu began. */
    private var switchingSince: Long? = null
    private var firstPressAt: Long? = null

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
        arriving = true
        // Nothing came of it before they left, and the page is covered anew.
        if (presses == 0) switchingSince = null
    }

    fun left(at: Long) { leftAt = at }

    /** Everything may be tried again. */
    fun renew() {
        presses = 0
        rows = 0
        misses = 0
        led = false
        absences = 0
        switchingSince = null
        firstPressAt = null
        done = false
        // What was seen then is no proof now.
        isFollowed = false
    }

    /** Blocking the suggested feed again leads to the other one again. */
    fun blocked(now: Boolean) {
        if (now && !wasBlocked) renew()
        wasBlocked = now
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
        val opened = arriving
        arriving = false
        if (window == windowId) return
        if (window != null && opened) renew()
        isFollowed = false
        window = windowId
    }

    fun mayPress(step: TapStep, now: Long): Boolean = !done && misses < MOST_MISSES && when (step) {
        TapStep.ONLY -> presses < MOST_PRESSES
        // Another menu would be one more than the user should notice, and so would one that opens in plain sight.
        TapStep.OPENS_MENU -> presses < MOST_PRESSES && rows == 0 && (switchingSince == null || isSwitching(now))
        TapStep.IN_MENU -> presses + rows <= MOST_PRESSES
    }

    fun pressed(step: TapStep, now: Long) {
        if (firstPressAt == null) firstPressAt = now
        if (step == TapStep.IN_MENU) rows++ else presses++
        if (step != TapStep.OPENS_MENU) led = true
        absences = 0
    }

    /** Whether the page is still about to be left through a menu, which nobody is to see. */
    fun isSwitching(now: Long): Boolean {
        if (switchingSince == null) switchingSince = now
        return !done && now < switchEnds()!!
    }

    private fun switchEnds(): Long? = switchingSince?.let { since ->
        maxOf(since + SWITCH_MILLIS, firstPressAt?.plus(AFTER_PRESS_MILLIS) ?: 0)
    }

    fun switchEndsIn(now: Long): Long? = switchEnds()?.takeIf { !done }?.let { it - now }

    /** [surely] it wasn't there any more or the app wouldn't take it. Else something came between. */
    fun missed(surely: Boolean = true) { misses += if (surely) 2 else 1 }

    fun giveUp() { done = true }

    companion object {
        const val MOST_PRESSES = 2
        /** A switch that takes longer than this gives the rest of the page back. */
        const val SWITCH_MILLIS = 4_000L
        /** How long it may last after the first press, which can come late on a slow phone. */
        const val AFTER_PRESS_MILLIS = 2_500L
        const val MOST_MISSES = 6
        private const val SURELY_AWAY = 2
        /** Whoever returns later than this opens the app anew. */
        const val AWAY_MILLIS = 30_000L

        /** The page that shows either feed, for apps that can show both in the same place without a tab that says which. */
        val HOMES = mapOf(Section.INSTAGRAM_SUGGESTED to Section.INSTAGRAM_FEED)
    }
}
