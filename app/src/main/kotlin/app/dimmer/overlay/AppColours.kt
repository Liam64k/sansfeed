package app.dimmer.overlay

import app.dimmer.core.model.SocialApp

/** [found] gets the places with a clear colour, or null if Android refused the picture. */
internal typealias TakePicture = (Look, stillWanted: () -> Boolean, found: (Map<Place, Int>?) -> Unit) -> Unit

/**
 * The background colours of the apps, and whether pictures may be taken to learn them. Share one between
 * services and set [picturesAllowed] whenever the settings change. Main thread only.
 */
class AppColours internal constructor(private val later: Later) {
    constructor() : this(HandlerLater())

    private val known = KnownColours()
    private val turns = PictureTurns()

    /** Goes up when the answer changes, so a picture asked for before that is dropped. Also read while one is processed. */
    @Volatile private var answers = 0

    /** Only true once the user has agreed. Taking that back forgets everything learned. */
    var picturesAllowed = false
        set(value) {
            if (value == field) return
            field = value
            answers++
            if (value) return turns.coverAppeared()
            known.forget()
            later.cancel()
        }

    internal fun of(where: Surroundings): Int = known.of(where)

    internal fun coverAppeared(newApp: Boolean = false) = turns.coverAppeared(newApp)

    internal fun coloursChange(now: Long) = turns.coloursChange(now)

    /**
     * Takes a picture with [take] if that is allowed and it is time for one. A still page causes no new decision, so
     * while a colour is missing [again] runs when the next picture is due. It must call this with what is covered then.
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
            val asked = answers
            take(look, { answers == asked }) { found ->
                if (answers != asked || !stillShown()) return@take
                when {
                    found == null -> turns.refused()
                    found.keys == look.areas.keys -> turns.succeeded()
                    else -> turns.unclear()
                }
                if (!found.isNullOrEmpty()) {
                    found.forEach { (place, colour) -> known.learn(Surroundings(app, dark, place), colour) }
                    learned()
                }
                lookLater(now(), again)
            }
        }
        // Also when no answer comes at all.
        lookLater(now(), again)
    }

    /** Call when nothing blank is on screen any more. */
    internal fun stopLooking() = later.cancel()

    private fun lookLater(now: Long, again: () -> Unit) {
        later.cancel()
        turns.nextIn(now)?.let { later.run(it, again) }
    }
}
