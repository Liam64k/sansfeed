package app.dimmer.greyscale

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.notification.ConditionProviderService

/**
 * Android keeps this service running for any app with modes access, and starts it again by itself after a crash, a
 * restart, or a force stop, which ends the watcher service for good. Starting is all it is for: the new process
 * then ends grey left by the old one.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class GreyscaleLifeline : ConditionProviderService() {
    override fun onConnected() = ModeGreyscale(this).recover()
    override fun onSubscribe(conditionId: Uri?) = Unit
    override fun onUnsubscribe(conditionId: Uri?) = Unit
}

/** Covers phones without modes access, where Android doesn't run [GreyscaleLifeline]. */
class GreyscaleRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ModeGreyscale(context).recover()
        }
    }
}
