package app.dimmer.greyscale

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_SETUP
import app.dimmer.greyscale.GreyscaleAvailability.READY

/**
 * Presses the volume keys' accessibility shortcut, which the user has given to Color correction. It works without any
 * permission, but only while Dimmer's accessibility service runs.
 *
 * The shortcut is a toggle and can belong to anything, such as TalkBack. So everything is read again right before each
 * press, and nothing is pressed unless it can only do what is wanted.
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
    }

    interface Memory {
        /** Dimmer turned grey on, or was about to. */
        val ours: Boolean
        /** Returns true once the value is on disk. */
        fun save(ours: Boolean): Boolean
    }

    private var press: (() -> Boolean)? = null

    /** Presses in a row that changed nothing. */
    private var ignored = 0

    /** How many more times to look for a press that was meant to turn grey on and may still arrive. */
    private var lateLooks = 0

    /** This process ended grey and hasn't turned it on since, so grey found now is the user's own. */
    private var restored = false

    override fun availability() = if (isSetUp() && ignored < MOST_IGNORED) READY else NEEDS_SETUP

    override fun turnOn(): Boolean {
        if (!isSetUp()) return false
        // Either ours from an earlier process, which keeps its note, or the user's own, which gets none.
        if (isGrey()) {
            if (restored) forget()
            return true
        }
        if (press == null || ignored >= MOST_IGNORED || !memory.save(true)) return false
        restored = false
        if (pressUntil(grey = true)) return true
        lateLooks = LATE_LOOKS
        return false
    }

    override fun turnOff(): Boolean {
        if (!memory.ours || restored) return true
        if (!isGrey()) {
            if (lateLooks > 0) {
                lateLooks--
                return false
            }
            restored = true
            return true
        }
        restored = pressUntil(grey = false)
        return restored
    }

    override fun forget() {
        if (memory.ours) memory.save(false)
    }

    override fun connect(press: (() -> Boolean)?) {
        this.press = press
        ignored = 0
    }

    override fun settingsChanged() {
        ignored = 0
    }

    /** Android passes the press on, so the setting changes a moment later. */
    private fun pressUntil(grey: Boolean): Boolean {
        val press = press ?: return false
        if (!isSetUp() || isGrey() == grey || ignored >= MOST_IGNORED) return false
        if (!press()) return false
        repeat(LOOKS) {
            if (isGrey() == grey) {
                // An earlier press may only have been slow. If it still arrives, it undoes this one.
                if (ignored > 0) phone.pause(LATE_MILLIS)
                ignored = 0
                lateLooks = 0
                return isGrey() == grey
            }
            phone.pause(LOOK_MILLIS)
        }
        ignored++
        return false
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
        /** The first press and one retry. After that only a change on the phone makes it worth trying. */
        private const val MOST_IGNORED = 2
        private const val LATE_LOOKS = 2
        private const val LATE_MILLIS = 3_000L
        private const val LOOKS = 60
        private const val LOOK_MILLIS = 50L
    }
}
