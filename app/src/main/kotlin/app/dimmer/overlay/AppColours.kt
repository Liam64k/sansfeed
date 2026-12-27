package app.dimmer.overlay

import android.util.Log
import app.dimmer.core.model.Section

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

    internal fun page(at: Place): Int = known.page(at)

    internal fun isDark(at: Place): Boolean = known.isDark(at)

    /** The rows of the bar beside [button], or null while they aren't known on this page. */
    internal fun bar(at: Place, button: Section, height: Int): List<Int>? = known.bar(at, button, height)

    internal fun coverAppeared(newApp: Boolean = false) {
        round++
        turns.coverAppeared(newApp)
    }

    internal fun coloursChange(now: Long) {
        round++
        known.forgetBars()
        turns.coloursChange(now)
    }

    /** The bar can have another colour now, so a picture of the page before says nothing. [isNamed] if this page can be told from others. */
    internal fun pageChanged(isNamed: Boolean) {
        round++
        if (!isNamed) known.forgetBars()
        turns.pageChanged()
    }

    /** Now and then: a bar can also change its colour on the same page. */
    internal fun checkBar(now: Long) = turns.lookAgain(now)

    /**
     * Takes a picture with [take] if that is allowed and it is time for one. A still page causes no new decision, so
     * while a colour is missing or unchecked [again] runs when the next picture is due. It must call this with what is covered then.
     * A picture counts only if the same app is [stillShown] afterwards. [learned] runs when it did.
     */
    internal fun look(
        at: Place,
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
                    // No colours, only what was clear enough.
                    Log.i("DimmerOverlay", "Picture: page ${found.page != null}, bars ${found.bars.size} of ${look.buttons.size}")
                    newestSeen = picture
                    learn(at, look, found)
                    learned()
                }
                lookLater(now(), again)
            }
        }
        // Also when no answer comes at all.
        lookLater(now(), again)
    }

    /** A bar that isn't clear is dimmed behind a menu, or another one than before. The colour from before would stand out in it. */
    private fun learn(at: Place, look: Look, found: Found) {
        found.page?.let { known.learnPage(at, it) }
        for (button in look.buttons.keys) known.learnBar(at, button, found.bars[button])
    }

    /** Call when nothing blank is on screen any more. */
    internal fun stopLooking() = later.cancel()

    private fun lookLater(now: Long, again: () -> Unit) {
        later.cancel()
        turns.nextIn(now)?.let { later.run(it, again) }
    }
}
