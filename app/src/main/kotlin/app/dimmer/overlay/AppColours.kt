package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp

/** [found] gets the places with a clear colour, or null if Android refused the picture. */
internal typealias TakePicture = (Look, stillWanted: () -> Boolean, found: (Found?) -> Unit) -> Unit

/**
 * The background colours of the apps, and whether pictures may be taken to learn them. Share one between
 * services and set [picturesAllowed] whenever the settings change. Main thread only.
 */
class AppColours internal constructor(private val later: Later) {
    constructor() : this(HandlerLater())

    private val known = KnownColours()
    private val turns = PictureTurns()

    /**
     * Goes up when a cover appears, the colours change or the user's answer does, so a picture asked for before that
     * is dropped. Also read while one is processed.
     */
    @Volatile private var round = 0

    private var pictures = 0
    /** The newest picture that came in. An older one that comes in later is dropped. */
    private var newestSeen = 0

    /** Only true once the user has agreed. Taking that back forgets everything learned. */
    var picturesAllowed = false
        set(value) {
            if (value == field) return
            field = value
            if (value) return coverAppeared()
            round++
            known.forget()
            later.cancel()
        }

    /** How often no clear bar was seen in a row beside a button. */
    private val unclear = mutableMapOf<Section, Int>()

    internal fun page(app: SocialApp, dark: Boolean): Int = known.page(app, dark)

    internal fun isDark(app: SocialApp, dark: Boolean): Boolean = known.isDark(app, dark)

    /** The rows of the bar beside [button], or null while they aren't known. */
    internal fun bar(app: SocialApp, dark: Boolean, button: Section, height: Int): List<Int>? = known.bar(app, dark, button, height)

    internal fun coverAppeared(newApp: Boolean = false) {
        round++
        turns.coverAppeared(newApp)
    }

    internal fun coloursChange(now: Long) {
        round++
        turns.coloursChange(now)
    }

    /** A bar can change its colour while the button stays where it is. [newPage] is when that is likely. */
    internal fun checkBar(now: Long, newPage: Boolean) = turns.lookAgain(now, newPage)

    /**
     * Takes a picture with [take] if that is allowed and it is time for one. A still page causes no new decision, so
     * while a colour is missing or unchecked [again] runs when the next picture is due. It must call this with what is covered then.
     * A picture counts only if the same app is [stillShown] afterwards. [learned] runs when it did.
     */
    internal fun look(
        app: SocialApp,
        dark: Boolean,
        look: Look,
        now: () -> Long,
        take: TakePicture,
        stillShown: () -> Boolean,
        learned: () -> Unit,
        again: () -> Unit,
    ) {
        if (!picturesAllowed) return
        if (turns.take(now())) {
            val asked = round
            val picture = ++pictures
            take(look, { round == asked }) { found ->
                if (round != asked || picture < newestSeen || !stillShown()) return@take
                when {
                    found == null -> turns.refused()
                    found.isAllOf(look) -> turns.succeeded()
                    else -> turns.unclear()
                }
                if (found != null) {
                    newestSeen = picture
                    learn(app, dark, look, found)
                    learned()
                }
                lookLater(now(), again)
            }
        }
        // Also when no answer comes at all.
        lookLater(now(), again)
    }

    private fun learn(app: SocialApp, dark: Boolean, look: Look, found: Found) {
        found.page?.let { known.learnPage(app, dark, it) }
        for (button in look.buttons.keys) {
            val rows = found.bars[button]
            val times = if (rows == null) (unclear[button] ?: 0) + 1 else 0
            unclear[button] = times
            // Once can be a moment in between, such as a menu that closes.
            if (rows != null || times >= UNCLEAR_TIMES) known.learnBar(app, dark, button, rows)
        }
    }

    /** Call when nothing blank is on screen any more. */
    internal fun stopLooking() = later.cancel()

    private fun lookLater(now: Long, again: () -> Unit) {
        later.cancel()
        turns.nextIn(now)?.let { later.run(it, again) }
    }

    private companion object {
        const val UNCLEAR_TIMES = 2
    }
}
