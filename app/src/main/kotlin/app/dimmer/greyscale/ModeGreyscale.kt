package app.dimmer.greyscale

import android.app.Application
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The ways to turn this phone grey, the best first. [mode] and [shortcut] are null where Android has none. */
internal fun greyRoutes(colorCorrection: GreyRoute, mode: GreyRoute?, shortcut: GreyRoute?, manufacturer: String): List<GreyRoute> {
    val ignoresMode = manufacturer.equals("samsung", ignoreCase = true)
    return listOfNotNull(colorCorrection, if (mode != null && ignoresMode) OffOnly(mode) else mode, shortcut)
}

/** Samsung accepts the mode but leaves the screen in colour. Version 0.2.0 may have left it on, so it can still be ended. */
private class OffOnly(private val route: GreyRoute) : GreyRoute by route {
    override fun availability() = GreyscaleAvailability.UNSUPPORTED
    override fun canTry() = false
    override fun turnOn() = false
}

/**
 * Turns the whole screen grey: with colour correction where a computer allowed it, otherwise with an Android mode, and
 * where that doesn't work with the accessibility shortcut.
 *
 * All of them outlive our process, so grey is undone in several places: before a crash or shutdown ends the process, and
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
            val threads = Executors.newSingleThreadScheduledExecutor { Thread(it, "greyscale") }
            val worker = object : GreyWorker {
                override fun execute(command: Runnable) = threads.execute(command)
                override fun later(delayMillis: Long, task: Runnable) {
                    threads.schedule(task, delayMillis, TimeUnit.MILLISECONDS)
                }
            }
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) ModeRoute(context) else null
            val shortcut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ShortcutRoute(context) else null
            return GreyscaleController(greyRoutes(ColorCorrectionRoute(context), mode, shortcut, Build.MANUFACTURER), worker).also {
                endBeforeCrash(it)
                watch(context, it)
                (context as? Application)?.registerActivityLifecycleCallbacks(OwnScreens(it::ownScreen))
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
                    when (intent.action) {
                        Intent.ACTION_SHUTDOWN -> controller.shutDown()
                        NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED -> controller.refresh()
                        else -> controller.accessChanged()
                    }
                }
            }
            val filter = IntentFilter(Intent.ACTION_SHUTDOWN).apply {
                addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
                addAction(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
                // Back from another user: Android 15 can bring back a mode that was turned off meanwhile.
                addAction(Intent.ACTION_USER_FOREGROUND)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) = controller.settingsChanged()
            }
            ShortcutRoute.settings.forEach { context.contentResolver.registerContentObserver(it, false, observer) }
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
