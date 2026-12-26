package app.dimmer.greyscale

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.RequiresApi
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_COMPUTER
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_SETUP
import app.dimmer.greyscale.GreyscaleAvailability.READY

/**
 * Presses the volume keys' accessibility shortcut, which the user has given to Color correction. It works without any
 * permission, but only while Dimmer's accessibility service runs.
 *
 * The shortcut is a toggle and can belong to anything, such as TalkBack. So everything is read again right before each
 * press, and nothing is pressed unless it can only do what is wanted.
 *
 * Android carries a press out later, or never. One that isn't answered at once may still turn the screen over at any
 * moment, so for a while nothing seen on the phone is final: the note stays, and the controller keeps looking.
 */
internal class ShortcutRoute(private val phone: Phone, private val memory: Memory) : GreyRoute {
    @RequiresApi(Build.VERSION_CODES.S)
    constructor(context: Context) : this(AndroidPhone(context), PreferencesMemory(context))

    /** Each setting is null when it was never set or can't be read. */
    interface Phone {
        fun shortcutTargets(): String?
        fun type(): String?
        fun enabled(): String?
        fun pause(millis: Long)
        /** Milliseconds on a clock that nobody can change. */
        fun now(): Long
    }

    interface Memory {
        /** Dimmer turned grey on, or was about to. */
        val ours: Boolean
        /** Returns true once the value is on disk. */
        fun save(ours: Boolean): Boolean
        /** A press has worked on this phone. */
        var worked: Boolean
    }

    private var press: (() -> Boolean)? = null

    /** Until then a press may still arrive. Null until the note of an earlier process has been looked at. */
    private var doubtUntil: Long? = null

    /** Presses since the phone was last known to have none on its way. */
    private var tries = 0

    /** After a press without an answer, the next one has to wait, because two would undo each other. */
    private var waitUntil = Long.MIN_VALUE
    private var greyAtPress = false

    /** When a second press in a row went unanswered. */
    private var unansweredAt: Long? = null

    /** This process ended grey and hasn't turned it on since, so grey found now is the user's own. */
    private var restored = false

    override fun availability() = when {
        !isSetUp() -> NEEDS_SETUP
        // The user is still in the middle of it. Once a press has worked, grey of their own is a choice.
        isGrey() && !memory.ours && !memory.worked -> NEEDS_SETUP
        // The shortcut may do nothing on this phone, and then only the other way is left.
        unansweredAt.let { it != null && phone.now() < it + UNANSWERED_MILLIS } && !memory.worked -> NEEDS_COMPUTER
        else -> READY
    }

    /** Also after unanswered presses, because the next one may work. */
    override fun canTry() = isSetUp()

    override fun turnOn(): Boolean {
        if (!isSetUp()) return false
        lookBack()
        if (isGrey()) {
            // The user's own, which gets no note.
            if (!memory.ours) return true
            if (restored) {
                forget()
                return true
            }
            return !inDoubt()
        }
        if (press == null || !memory.save(true)) return false
        restored = false
        return press(grey = true)
    }

    override fun turnOff(): Boolean {
        if (!memory.ours || restored) return true
        lookBack()
        if (isGrey()) {
            restored = press(grey = false)
        } else if (!inDoubt()) {
            tries = 0
            restored = true
        }
        return restored
    }

    override fun forget() {
        if (memory.ours) memory.save(false)
    }

    override fun connect(press: (() -> Boolean)?) {
        this.press = press
    }

    override fun allowOneMore() {
        tries = tries.coerceAtMost(MOST_TRIES - 1)
    }

    override fun lookAgainMillis(): Long? {
        val now = phone.now()
        val end = doubtUntil ?: return null
        if (now >= end || tries >= MOST_TRIES) return null
        return listOf(LOOK_AGAIN_MILLIS, end - now, waitUntil - now).filter { it > 0 }.min()
    }

    private fun inDoubt() = phone.now() < (doubtUntil ?: Long.MIN_VALUE)

    /** Takes in what happened since the last call. */
    private fun lookBack() {
        // A press of the process before this one may still be on its way.
        if (doubtUntil == null) doubtUntil = phone.now() + if (memory.ours) DOUBT_MILLIS else 0
        // The only press on its way has arrived, so the next one needn't wait.
        if (tries == 1 && inDoubt() && isGrey() != greyAtPress) {
            tries = 0
            waitUntil = Long.MIN_VALUE
            worked()
        }
    }

    /** Returns true if it worked and no other press can still arrive. */
    private fun press(grey: Boolean): Boolean {
        val press = press ?: return false
        val at = phone.now()
        if (tries >= MOST_TRIES || at < waitUntil || !isSetUp() || isGrey() == grey) return false
        val doubted = inDoubt()
        greyAtPress = !grey
        if (!press()) return false
        val answered = becomes(grey)
        if (answered) worked()
        if (answered && !doubted) {
            tries = 0
            return true
        }
        tries++
        doubtUntil = at + DOUBT_MILLIS
        if (!answered) {
            waitUntil = at + if (tries == 1) FIRST_WAIT_MILLIS else DOUBT_MILLIS
            if (tries > 1) unansweredAt = at
        }
        return false
    }

    /** Android passes the press on, so even on a fast phone the setting changes a moment later. */
    private fun becomes(grey: Boolean): Boolean {
        repeat(LOOKS) {
            if (isGrey() == grey) return true
            phone.pause(LOOK_MILLIS)
        }
        return isGrey() == grey
    }

    private fun worked() {
        unansweredAt = null
        if (!memory.worked) memory.worked = true
    }

    private fun isSetUp() =
        phone.shortcutTargets()?.split(':')?.filter { it.isNotBlank() } == listOf(COLOR_CORRECTION) && phone.type() == GREY

    private fun isGrey() = phone.enabled() == ON && phone.type() == GREY

    private class AndroidPhone(context: Context) : Phone {
        private val resolver = context.contentResolver
        override fun shortcutTargets() = read(TARGETS_SETTING)
        override fun type() = read(TYPE_SETTING)
        override fun enabled() = read(ENABLED_SETTING)
        override fun pause(millis: Long) = Thread.sleep(millis)
        override fun now() = SystemClock.elapsedRealtime()

        /** Android throws for a setting that apps may not read. */
        private fun read(name: String): String? = try {
            Settings.Secure.getString(resolver, name)
        } catch (_: SecurityException) {
            null
        }
    }

    private class PreferencesMemory(context: Context) : Memory {
        private val preferences = context.getSharedPreferences("greyscale-shortcut", Context.MODE_PRIVATE)
        override val ours get() = preferences.getBoolean("ours", false)

        // commit, not apply: the note must be on disk before the press.
        @SuppressLint("ApplySharedPref")
        override fun save(ours: Boolean) = preferences.edit().putBoolean("ours", ours).commit()

        override var worked
            get() = preferences.getBoolean("worked", false)
            set(value) = preferences.edit().putBoolean("worked", value).apply()
    }

    companion object {
        /** Everything [availability] depends on. */
        val settings: List<Uri> get() = listOf(TARGETS_SETTING, TYPE_SETTING, ENABLED_SETTING).map(Settings.Secure::getUriFor)

        const val COLOR_CORRECTION = "com.android.server.accessibility/Daltonizer"
        private const val TARGETS_SETTING = "accessibility_shortcut_target_service"
        private const val TYPE_SETTING = "accessibility_display_daltonizer"
        private const val ENABLED_SETTING = "accessibility_display_daltonizer_enabled"
        private const val ON = "1"
        private const val GREY = "0"
        /** In a row, unless something new asks for grey or for its end. */
        private const val MOST_TRIES = 4
        /** How long a press may take to arrive. */
        private const val DOUBT_MILLIS = 60_000L
        private const val FIRST_WAIT_MILLIS = 10_000L
        /** In case Android doesn't report a change. */
        private const val LOOK_AGAIN_MILLIS = 5_000L
        private const val UNANSWERED_MILLIS = 3_600_000L
        private const val LOOKS = 60
        private const val LOOK_MILLIS = 50L
    }
}
