package app.dimmer.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.dimmer.core.model.SocialApp
import app.dimmer.service.AppPackages
import app.dimmer.core.model.ThemeMode
import app.dimmer.greyscale.ModeGreyscale
import app.dimmer.ui.state.GreyStatus
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** What the interface asks the phone. */
interface PhoneInfo {
    fun installed(): Set<SocialApp>
    /** The real icons of installed apps. One that can't be loaded is missing, and its app gets its logo instead. */
    fun installedIcons(): Map<SocialApp, ImageBitmap>
    /** True while Android has Dimmer's service running. */
    fun accessOn(): Boolean
    /** True when Dimmer's switch in Android's Accessibility settings is on, whether the service runs or not. */
    fun accessSwitchedOn(): Boolean
    /** True when Dimmer may change Android's modes, which is how it turns the screen grey. */
    fun greyscaleAllowed(): Boolean
    /** How long a message with a button stays: [millis], or longer for people who told Android they need more time. */
    fun messageMillis(millis: Long): Long
    fun clock24(): Boolean
    /** Apps can't take pictures of the screen on Android 10. */
    fun takesPictures(): Boolean
    /** The local time. Sends the new one every minute, and when the clock or time zone is changed. */
    val now: Flow<ZonedDateTime>
}

/** [enabled] is Android's list of services that are switched on, separated by colons. */
internal fun isListed(enabled: String?, vararg names: String): Boolean = enabled.orEmpty().split(':').any { it in names }

/** Questions to, and doors into, the phone itself. */
class Phone(private val context: Context) : PhoneInfo {
    private val service = ComponentName(context.packageName, SERVICE_CLASS)

    override fun installed(): Set<SocialApp> = SocialApp.entries.filterTo(mutableSetOf()) { app ->
        AppPackages.of(app).any { name ->
            try {
                context.packageManager.getApplicationInfo(name, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    override fun installedIcons(): Map<SocialApp, ImageBitmap> {
        // Drawn at the largest size used on screen, so it is never scaled up.
        val px = (48 * context.resources.displayMetrics.density).toInt()
        return SocialApp.entries.mapNotNull { app ->
            // Not those of the practice apps, which have none of their own.
            app.packages.firstNotNullOfOrNull { name ->
                try {
                    context.packageManager.getApplicationIcon(name).toBitmap(px, px).asImageBitmap()
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: RuntimeException) {
                    // Costs one app its icon, not all of them.
                    null
                }
            }?.let { app to it }
        }.toMap()
    }

    override fun accessOn(): Boolean = context.getSystemService(AccessibilityManager::class.java)
        ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .orEmpty()
        .any { info -> info.resolveInfo?.serviceInfo?.let { ComponentName(it.packageName, it.name) } == service }

    override fun accessSwitchedOn(): Boolean = isListed(
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
        service.flattenToString(), service.flattenToShortString(),
    )

    override fun greyscaleAllowed(): Boolean =
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    override fun messageMillis(millis: Long): Long =
        context.getSystemService(AccessibilityManager::class.java)?.getRecommendedTimeoutMillis(
            millis.toInt(), AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
        )?.toLong() ?: millis

    override fun clock24(): Boolean = DateFormat.is24HourFormat(context)

    override fun takesPictures(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    override val now: Flow<ZonedDateTime> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate().map { ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES) }.distinctUntilChanged()

    /** Android 13 and newer refuse this permission to apps installed outside a store until the user allows it. */
    fun mayBeRestricted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val installer = runCatching { context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName }
        return installer.getOrNull() != "com.android.vending"
    }

    fun openAccessibilitySettings() {
        // Scrolls to and highlights Dimmer where the phone supports it. Other phones ignore it.
        val key = service.flattenToString()
        open(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", key)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) }),
        )
    }

    fun openAppInfo() = open(appInfo())

    private fun appInfo() =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /** Samsung's list of apps that it never puts to sleep. Whether Dimmer is on it can't be read. */
    fun openNeverSleepingApps() = open(
        // Documented at developer.samsung.com/mobile/app-management.html. 2 is the list of never sleeping apps.
        Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
            .setPackage("com.samsung.android.lool").putExtra("activity_type", 2),
        // Dimmer's battery page. Not a documented constant, so App info comes after it.
        Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", Uri.fromParts("package", context.packageName, null)),
        appInfo(),
    )

    /** Color correction where greyscale has to be set up. Otherwise Dimmer's own access page, or its mode if that was turned off. */
    fun openGreyscaleAccess(status: GreyStatus) =
        if (status == GreyStatus.NEEDS_SETUP) open(Intent(COLOR_CORRECTION_SETTINGS), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        else open(ModeGreyscale.accessIntent(context), Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    /**
     * Android 12 and newer remember the choice for the whole app, so the launch screen and the covers drawn by
     * the background service follow it too.
     */
    fun applyTheme(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val night = when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        }
        // The pages have the theme already. Without this only the launch screen and the covers miss out.
        runCatching { context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(night) }
    }

    /**
     * Opens the first of these this phone has. Always as a new page with nothing under it: an App info page from
     * before Android refused Dimmer lacks the menu that allows it, and Back has to lead here.
     */
    private fun open(vararg intents: Intent) {
        for (intent in intents.toList() + Intent(Settings.ACTION_SETTINGS)) {
            try {
                return context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                // Some phones have the page but keep it to themselves.
                continue
            }
        }
    }

    private companion object {
        /** In Android's own Settings app since before Android 10, but not a documented constant. */
        const val COLOR_CORRECTION_SETTINGS = "com.android.settings.ACCESSIBILITY_COLOR_SPACE_SETTINGS"

        /** The package name differs in debug builds, the class name doesn't. */
        const val SERVICE_CLASS = "app.dimmer.service.DimmerAccessibilityService"
    }
}
