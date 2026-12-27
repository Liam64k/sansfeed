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

    /** Rows that a menu makes darker, for as long as the last picture showed them so. */
    private var dimmed = emptyMap<Section, List<Int>>()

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
            dimmed = emptyMap()
            known.forget()
            later.cancel()
        }

    internal fun page(at: Place): Int = known.page(at)

    internal fun isDark(at: Place): Boolean = known.isDark(at)

    /**
     * The rows of the bar beside [button]. If they were never seen in this app and theme, the likely ones, but only while the first
     * pictures may still come: a guess that nothing corrects would stay as a square in the bar. Null then. [fills] is as in [firstBar].
     */
    internal fun bar(at: Place, button: Section, height: Int, fills: Boolean = false): List<Int>? = dimmed[button]?.takeIf { it.size == height }
        ?: known.bar(at, button, height)
        ?: if (picturesAllowed && turns.areFirst) firstBar(at, known.page(at), height, fills) else null

    /** Without a guess, and as it is when no menu is open. */
    internal fun knownBar(at: Place, button: Section, height: Int): List<Int>? = known.bar(at, button, height)

    internal fun coverAppeared(newApp: Boolean = false) {
        round++
        turns.coverAppeared(newApp)
    }

    internal fun coloursChange(now: Long) {
        round++
        dimmed = emptyMap()
        turns.coloursChange(now)
    }

    /**
     * The bar can have another colour now, so a picture of the page before says nothing. [buttons] are the hidden ones with their heights.
     * With [coverAppeared] a page was covered at the same time, and its colour is looked for in any case.
     */
    internal fun pageChanged(at: Place, buttons: Map<Section, Int>, now: Long, coverAppeared: Boolean = false) {
        round++
        dimmed = emptyMap()
        when {
            !known.isSure(at, buttons) -> turns.pageChanged(known.isNew(at))
            !coverAppeared -> turns.knownPage(now)
        }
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
            known.looksAt(at)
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
                }
                learned()
                lookLater(now(), again)
            }
        }
        // Also when no answer comes at all.
        lookLater(now(), again)
    }

    /** A bar that isn't clear, such as one dimmed behind a menu, changes nothing: a hidden button stays hidden. */
    private fun learn(at: Place, look: Look, found: Found) {
        dimmed = found.dimmed
        found.page?.let { known.learnPage(at, it) }
        found.bars.forEach { (button, rows) -> known.learnBar(at, button, rows) }
    }

    /** Call when nothing blank is on screen any more. */
    internal fun stopLooking() = later.cancel()

    private fun lookLater(now: Long, again: () -> Unit) {
        later.cancel()
        turns.nextIn(now)?.let { later.run(it, again) }
    }
}
