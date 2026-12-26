package app.dimmer.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode

/** Questions to, and doors into, the phone itself. */
class Phone(private val context: Context) {

    /** The real icon of every supported app on this phone. An app that isn't installed is missing from the map. */
    fun installedIcons(): Map<SocialApp, ImageBitmap> {
        // Drawn at the largest size used on screen, so it is never scaled up.
        val px = (48 * context.resources.displayMetrics.density).toInt()
        return SocialApp.entries.mapNotNull { app ->
            app.packages.firstNotNullOfOrNull { name ->
                try {
                    context.packageManager.getApplicationIcon(name).toBitmap(px, px).asImageBitmap()
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }?.let { app to it }
        }.toMap()
    }

    /** True when Dimmer's switch in Android's Accessibility settings is on. */
    fun accessOn(): Boolean = context.getSystemService(AccessibilityManager::class.java)
        ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .orEmpty()
        .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }

    /** Android 13 and newer refuse this permission to apps installed outside a store until the user allows it. */
    fun mayBeRestricted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val installer = runCatching { context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName }
        return installer.getOrNull() != "com.android.vending"
    }

    fun openAccessibilitySettings() {
        // Scrolls to and highlights Dimmer where the phone supports it. Other phones ignore it.
        val key = ComponentName(context.packageName, "app.dimmer.service.DimmerAccessibilityService").flattenToString()
        open(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", key)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", key) }),
        )
    }

    fun openAppInfo() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

    fun openGreyscaleAccess() = open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))

    /**
     * Android 12 and newer remember the choice for the whole app, so the launch screen and the pause drawn by
     * the background service follow it too.
     */
    fun applyTheme(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
            when (mode) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    private fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
