package app.dimmer.overlay

import app.dimmer.core.model.SocialApp

/**
 * The background colours of the apps, and whether pictures may be taken to learn them. Share one between
 * services and set [picturesAllowed] whenever the settings change. Main thread only.
 */
class AppColours {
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
            if (value) turns.coverAppeared() else known.forget()
        }

    internal fun of(where: Surroundings): Int = known.of(where)

    internal fun coverAppeared() = turns.coverAppeared()

    internal fun coloursChange(now: Long) = turns.coloursChange(now)

    /**
     * Takes a picture with [take] if that is allowed and it is time for one.
     * It counts only if the same app is [stillShown] afterwards. [learned] runs when it did.
     */
    internal fun look(
        app: SocialApp,
        dark: Boolean,
        look: Look,
        now: Long,
        take: (Look, stillWanted: () -> Boolean, found: (Map<Place, Int>) -> Unit) -> Unit,
        stillShown: () -> Boolean,
        learned: () -> Unit,
    ) {
        if (!picturesAllowed || !turns.take(now)) return
        val asked = answers
        take(look, { answers == asked }) { found ->
            if (answers != asked || !stillShown()) return@take
            found.forEach { (place, colour) -> known.learn(Surroundings(app, dark, place), colour) }
            if (found.keys == look.areas.keys) turns.succeeded()
            learned()
        }
    }
}
