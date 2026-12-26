package app.dimmer.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenSnapshot
import java.util.concurrent.ConcurrentHashMap

/** Answers [Phone] through the running accessibility service. */
internal class AndroidPhone(private val service: AccessibilityService) : Phone {
    private val power: PowerManager? = service.getSystemService(PowerManager::class.java)
    private val keyguard: KeyguardManager? = service.getSystemService(KeyguardManager::class.java)
    private val audio: AudioManager? = service.getSystemService(AudioManager::class.java)
    private val reader = SnapshotReader(SystemClock::elapsedRealtime)
    private val versions = ConcurrentHashMap<String, String>()

    private var level = Listening.NOTHING

    /** Which app a window belongs to never changes. Events usually say so. */
    private val windowOwners = mutableMapOf<Int, String>()
    /** Windows that had to be asked, once, for the name of their app. */
    private val asked = mutableSetOf<Int>()

    override fun usable(): Boolean = attempt("Looking at the lock screen", otherwise = false) {
        power?.isInteractive != false && keyguard?.isKeyguardLocked != true
    }

    private val screen = ScreenName(::isActivity)

    /** What an event says about its window. */
    fun onWindowEvent(windowId: Int, packageName: String?, className: String?) {
        if (packageName != null) rememberOwner(windowId, packageName)
        // Other apps' screens are none of our business.
        if (AppPackages.appOf(packageName) != null) screen.onWindowEvent(windowId, packageName, className)
    }

    override fun forgetScreen(packageName: String) = screen.forget(packageName)

    private fun isActivity(packageName: String, className: String): Boolean = try {
        service.packageManager.getActivityInfo(ComponentName(packageName, className), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun rememberOwner(windowId: Int, packageName: String) {
        if (windowId < 0) return
        if (windowOwners.size >= MOST_OWNERS) windowOwners.clear()
        windowOwners[windowId] = packageName
    }

    override fun windows(look: Look): List<WindowFacts> =
        attempt("Listing windows", otherwise = emptyList()) { listWindows(look) }

    private fun listWindows(look: Look): List<WindowFacts> {
        when {
            look == Look.QUICK -> Unit
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> forgetWhatWasRead()
            // Setting the same info again also clears what is remembered. It is too much work for every look.
            look == Look.BEFORE_ACTING -> service.serviceInfo?.let { service.serviceInfo = it }
        }
        val windows = service.windows
        val ids = windows.map { it.id }
        screen.onWindows(ids)
        asked.retainAll(ids)
        return windows.map { window ->
            val kind = when (window.type) {
                AccessibilityWindowInfo.TYPE_APPLICATION -> WindowKind.APP
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowKind.KEYBOARD
                AccessibilityWindowInfo.TYPE_SYSTEM -> WindowKind.SYSTEM
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowKind.OVERLAY
                else -> WindowKind.OTHER
            }
            val owner = if (kind == WindowKind.APP) ownerOf(window, mayAsk = look == Look.SETTLED) else null
            WindowFacts(
                id = window.id,
                kind = kind,
                packageName = owner,
                bounds = Rect().also(window::getBoundsInScreen).toBounds(),
                layer = window.layer,
                focused = window.isFocused,
                pictureInPicture = window.isInPictureInPictureMode,
                unnamed = kind == WindowKind.APP && owner == null && window.id !in asked,
            )
        }
    }

    private fun ownerOf(window: AccessibilityWindowInfo, mayAsk: Boolean): String? {
        windowOwners[window.id]?.let { return it }
        // Once is enough, because an app that doesn't answer holds up the main thread.
        if (!mayAsk || !asked.add(window.id)) return null
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Only the top element: the rest of this app is none of our business.
            window.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_ANCESTORS).also { if (level != Listening.SCREEN) keepNothing() }
        } else {
            window.root
        }
        return root?.packageName?.toString()?.also { rememberOwner(window.id, it) }
    }

    /**
     * While Android keeps a copy of elements for this process it also sends it every app's changes, typing included,
     * whatever [listen] asked for. Only possible to turn off since Android 13.
     */
    private fun keepNothing() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.setCacheEnabled(false)
    }

    override fun call(): CallState = attempt("Checking for a call", otherwise = CallState.NONE) {
        when (audio?.mode) {
            AudioManager.MODE_RINGTONE -> CallState.RINGING
            AudioManager.MODE_IN_COMMUNICATION -> CallState.INTERNET_CALL
            else -> CallState.NONE
        }
    }

    /** When unsure it is, because then Back isn't pressed. */
    override fun isHome(packageName: String): Boolean = attempt("Finding the home screen", otherwise = true) {
        if (packageName == service.packageName || packageName == SYSTEM_UI) return true
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launcher = service.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        launcher?.activityInfo?.packageName == packageName
    }

    override fun capture(window: AppWindow, fresh: Boolean, keepGoing: () -> Boolean): ScreenSnapshot? {
        if (fresh) forgetWhatWasRead()
        val root = service.windows.firstOrNull { it.id == window.id }?.root ?: return null
        if (root.packageName?.toString() != window.packageName) return null
        return reader.read(
            AndroidNode(root), window.packageName, versionOf(window.packageName), window.bounds, screen.of(window), keepGoing,
        )
    }

    private fun versionOf(packageName: String): String? = versions[packageName] ?: try {
        service.packageManager.getPackageInfo(packageName, 0).versionName?.also { versions[packageName] = it }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Android remembers windows and elements until an event says they changed, and that can be late. */
    private fun forgetWhatWasRead() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
    }

    override fun back() { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }

    override fun home() { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }

    /**
     * Without a list of packages, because Android then stops reporting windows opening and closing. Changes inside
     * apps are only asked for while a controlled app is in front.
     */
    override fun listen(level: Listening): Boolean = attempt("Choosing events", otherwise = false) {
        val info: AccessibilityServiceInfo = service.serviceInfo ?: return false
        info.eventTypes = when (level) {
            Listening.NOTHING -> 0
            Listening.WINDOWS -> WINDOW_EVENTS
            Listening.SCREEN -> WINDOW_EVENTS or SCREEN_EVENTS
        }
        service.serviceInfo = info
        this.level = level
        if (level != Listening.SCREEN) {
            keepNothing()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            service.setCacheEnabled(true)
        }
        true
    }

    companion object {
        const val WINDOW_EVENTS = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        const val SCREEN_EVENTS = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED
        private const val SYSTEM_UI = "com.android.systemui"
        private const val MOST_OWNERS = 64
    }
}

private class AndroidNode(private val node: AccessibilityNodeInfo) : UiNode {
    override val resourceName: String? get() = node.viewIdResourceName
    override val className: String? get() = node.className?.toString()
    override val label: String? get() = node.contentDescription?.toString()
    override val editable: Boolean get() = node.isEditable || node.isPassword
    override val bounds: Bounds get() = Rect().also(node::getBoundsInScreen).toBounds()
    override val visible: Boolean get() = node.isVisibleToUser
    override val selected: Boolean get() = node.isSelected
    override val scrollable: Boolean get() = node.isScrollable
    override val clickable: Boolean get() = node.isClickable
    override val childCount: Int get() = node.childCount
    override fun child(index: Int): UiNode? = node.getChild(index)?.let(::AndroidNode)
}

private fun Rect.toBounds() = Bounds(left, top, right, bottom)
