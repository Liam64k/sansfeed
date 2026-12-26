package app.dimmer.greyscale

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.Settings
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_COMPUTER
import app.dimmer.greyscale.GreyscaleAvailability.READY

/**
 * Uses Android's colour correction setting. Works on every version, but only after a computer has granted
 * WRITE_SECURE_SETTINGS. The setting belongs to the user, so their own choice is saved before the first change.
 */
internal class ColorCorrectionRoute(private val phone: Phone, private val memory: Memory) : GreyRoute {
    constructor(context: Context) : this(AndroidPhone(context), PreferencesMemory(context))

    /** The user's own setting. Null means it was never set. */
    data class Saved(val enabled: String?, val mode: String?)

    interface Phone {
        val granted: Boolean
        fun enabled(): String?
        fun mode(): String?
        fun setEnabled(value: String?): Boolean
        fun setMode(value: String?): Boolean
    }

    interface Memory {
        /** Present while the setting is, or may still be, ours to restore. */
        val saved: Saved?
        /** Returns true once the value is on disk. On false, [saved] is unchanged. */
        fun save(value: Saved?): Boolean
    }

    /**
     * This process gave the user their setting back and hasn't changed it since, so whatever it is now is their choice.
     * The note is kept a while longer, but only for a later process.
     */
    private var restored = false

    override fun availability() = if (phone.granted) READY else NEEDS_COMPUTER

    override fun turnOn(): Boolean {
        if (!phone.granted) return false
        // Either ours from an earlier process, which keeps its note, or the user's own, which gets none.
        if (isGrey()) {
            if (restored) forget()
            return true
        }
        // A note without grey is left over from an earlier change.
        if (!turnOff()) return false
        if (!memory.save(Saved(phone.enabled(), phone.mode()))) return false
        restored = false
        if (phone.setMode(GREY) && phone.setEnabled(ON)) return true
        turnOff()
        return false
    }

    override fun turnOff(): Boolean {
        val old = memory.saved ?: return true
        if (restored) return true
        if (!phone.granted) return false
        restored = when {
            // The user picked another type meanwhile. Theirs wins.
            phone.mode() != GREY -> true
            // The user switched it off meanwhile, or we were stopped halfway. Only the type is still ours.
            phone.enabled() != ON -> phone.setMode(old.mode)
            // Ordered so that a correction the user doesn't have on never flashes up.
            old.enabled == ON -> phone.setMode(old.mode) && phone.setEnabled(old.enabled)
            else -> phone.setEnabled(old.enabled) && phone.setMode(old.mode)
        }
        return restored
    }

    override fun forget() {
        if (memory.saved != null) memory.save(null)
    }

    private fun isGrey() = phone.enabled() == ON && phone.mode() == GREY

    private class AndroidPhone(private val context: Context) : Phone {
        private val resolver = context.contentResolver
        override val granted
            get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        override fun enabled(): String? = Settings.Secure.getString(resolver, ENABLED_SETTING)
        override fun mode(): String? = Settings.Secure.getString(resolver, MODE_SETTING)
        override fun setEnabled(value: String?) = Settings.Secure.putString(resolver, ENABLED_SETTING, value)
        override fun setMode(value: String?) = Settings.Secure.putString(resolver, MODE_SETTING, value)
    }

    private class PreferencesMemory(context: Context) : Memory {
        private val preferences = context.getSharedPreferences("greyscale", Context.MODE_PRIVATE)

        override val saved: Saved?
            get() = if (!preferences.getBoolean("ours", false)) null
            else Saved(preferences.getString("enabled", null), preferences.getString("mode", null))

        // commit, not apply: the note must be on disk before the setting changes.
        @SuppressLint("ApplySharedPref")
        override fun save(value: Saved?): Boolean {
            val before = saved
            if (preferences.edit().put(value).commit()) return true
            // A failed commit still changes what this process reads.
            preferences.edit().put(before).apply()
            return false
        }

        private fun SharedPreferences.Editor.put(value: Saved?) = clear().apply {
            if (value != null) putBoolean("ours", true).putString("enabled", value.enabled).putString("mode", value.mode)
        }
    }

    private companion object {
        const val ENABLED_SETTING = "accessibility_display_daltonizer_enabled"
        const val MODE_SETTING = "accessibility_display_daltonizer"
        const val ON = "1"
        const val GREY = "0"
    }
}
