package app.dimmer.greyscale

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Turns the whole screen grey, with an Android mode where possible and colour correction where a computer allowed it.
 *
 * Both outlive our process, so grey is undone in several places: before a crash or shutdown ends the process, and
 * by [recover] when it starts again, which [GreyscaleLifeline] and [GreyscaleRecoveryReceiver] make happen.
 * Every instance shares one state, so none of them can undo what another one wants.
 */
class ModeGreyscale(context: Context) : Greyscale by shared(context) {
    companion object {
        @Volatile private var controller: GreyscaleController? = null

        private fun shared(context: Context): GreyscaleController = controller ?: synchronized(this) {
            controller ?: create(context.applicationContext ?: context).also { controller = it }
        }

        private fun create(context: Context): GreyscaleController {
            val worker = Executors.newSingleThreadExecutor { Thread(it, "greyscale") }
            val routes = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) add(ModeRoute(context))
                add(ColorCorrectionRoute(context))
            }
            return GreyscaleController(routes, worker).also {
                endBeforeCrash(it)
                watch(context, it)
            }
        }

        /** Runs before Android's own handler, which can keep a crashed app alive behind its dialog. */
        private fun endBeforeCrash(controller: GreyscaleController) {
            val next = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching { controller.shutDown() }
                next?.uncaughtException(thread, error)
            }
        }

        private fun watch(context: Context, controller: GreyscaleController) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SHUTDOWN) controller.shutDown() else controller.refresh()
                }
            }
            val filter = IntentFilter(Intent.ACTION_SHUTDOWN).apply {
                addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
                addAction(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        /** Android's screen for allowing greyscale: access for Dimmer, or its mode if the user disabled that. */
        fun accessIntent(context: Context): Intent {
            val disabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                runCatching { ModeRoute(context).disabledRuleId() }.getOrNull()
            } else null
            return if (disabled != null) {
                Intent(Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS).putExtra(Settings.EXTRA_AUTOMATIC_ZEN_RULE_ID, disabled)
            } else {
                Intent(ACCESS_DETAIL_SETTINGS, Uri.fromParts("package", context.packageName, null))
            }
        }

        /** Public since Android 10, but left out of the documented constants. */
        private const val ACCESS_DETAIL_SETTINGS = "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS"
    }
}
