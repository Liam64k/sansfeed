package app.dimmer.greyscale

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import androidx.annotation.RequiresApi
import app.dimmer.MainActivity
import app.dimmer.R
import app.dimmer.greyscale.GreyscaleAvailability.NEEDS_ACCESS
import app.dimmer.greyscale.GreyscaleAvailability.READY

/**
 * Owns an Android mode that only turns the screen grey: every notification still comes through. Android itself
 * remembers that the mode is ours, so nothing needs saving and the user's own colour settings are never touched.
 */
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
internal class ModeRoute(private val context: Context) : GreyRoute {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val condition = Uri.Builder().scheme(Condition.SCHEME).authority(context.packageName).appendPath("greyscale").build()

    /** This process turned the mode on and hasn't turned it off yet. */
    private var sentOn = false

    override val staysEnded get() = true

    override fun availability() = when {
        !manager.isNotificationPolicyAccessGranted -> NEEDS_ACCESS
        rule()?.value?.isEnabled == false -> NEEDS_ACCESS
        else -> READY
    }

    override fun turnOn(): Boolean {
        val existing = rule()
        // Sending "on" to a mode the user disabled would turn the screen grey the moment they enable it again.
        if (existing?.value?.isEnabled == false) return false
        sentOn = true
        send(existing?.key ?: manager.addAutomaticZenRule(newRule()), on = true)
        return true
    }

    override fun turnOff(): Boolean {
        // Without access the mode is normally gone as well. If it was on, try again in case access comes back.
        if (!manager.isNotificationPolicyAccessGranted) return !sentOn
        // Sent even if the mode looks off: the user may have stopped it by hand, which holds until we say "off".
        rule()?.let { send(it.key, on = false) }
        sentOn = false
        return true
    }

    /** The id of our mode when the user has disabled it in Android's settings. */
    fun disabledRuleId(): String? =
        if (manager.isNotificationPolicyAccessGranted) rule()?.takeIf { !it.value.isEnabled }?.key else null

    private fun rule() = manager.automaticZenRules.entries.firstOrNull { it.value.conditionId == condition }

    private fun send(id: String, on: Boolean) {
        val text = context.getString(if (on) R.string.greyscale_mode_on else R.string.greyscale_mode_off)
        val state = if (on) Condition.STATE_TRUE else Condition.STATE_FALSE
        // SOURCE_CONTEXT, not SOURCE_USER_ACTION, so Android keeps grey off after the user stops it by hand.
        manager.setAutomaticZenRuleState(id, Condition(condition, text, state, Condition.SOURCE_CONTEXT))
    }

    private fun newRule() = AutomaticZenRule.Builder(context.getString(R.string.greyscale_mode_name), condition)
        .setType(AutomaticZenRule.TYPE_OTHER)
        .setTriggerDescription(context.getString(R.string.greyscale_mode_trigger))
        .setIconResId(R.drawable.ic_greyscale_mode)
        .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
        .setManualInvocationAllowed(false)
        .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build())
        .build()
}
