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
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.TapTarget
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/** Answers [Phone] through the running accessibility service. */
internal class AndroidPhone(
    private val service: AccessibilityService,
    background: Executor,
    /** A window that events didn't name has told its app, or won't. */
    private val onOwnerFound: () -> Unit,
) : Phone {
    private val power: PowerManager? = service.getSystemService(PowerManager::class.java)
    private val keyguard: KeyguardManager? = service.getSystemService(KeyguardManager::class.java)
    private val audio: AudioManager? = service.getSystemService(AudioManager::class.java)
    private val reader = SnapshotReader(SystemClock::elapsedRealtime)
    private val versions = ConcurrentHashMap<String, String>()

    private var level = Listening.NOTHING

    private val handler = Handler(Looper.getMainLooper())

    private val owners = WindowOwners(
        { background.execute(it) }, { service.mainExecutor.execute(it) }, { millis, ask -> handler.postDelayed(ask, millis) },
    ) {
        // Asking can make Android keep a copy again.
        if (level != Listening.SCREEN) attempt("Forgetting a window") { keepNothing() }
        onOwnerFound()
    }

    override fun usable(): Boolean = attempt("Looking at the lock screen", otherwise = false) {
        power?.isInteractive != false && keyguard?.isKeyguardLocked != true
    }

    private val screen = ScreenName(::isActivity)

    /** What an event says about its window. */
    fun onWindowEvent(windowId: Int, packageName: String?, className: String?) {
        if (packageName != null) owners.learn(windowId, packageName)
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

    override fun windows(look: Look): List<WindowFacts> =
        attempt("Listing windows", otherwise = emptyList()) { listWindows(look) }

    private fun listWindows(look: Look): List<WindowFacts> {
        when {
            look == Look.QUICK -> Unit
            canClearCache || look == Look.BEFORE_ACTING -> forgetWhatWasRead()
        }
        val windows = service.windows
        val ids = windows.map { it.id }
        screen.onWindows(ids)
        owners.onWindows(ids)
        return windows.map { window ->
            val kind = when (window.type) {
                AccessibilityWindowInfo.TYPE_APPLICATION -> WindowKind.APP
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowKind.KEYBOARD
                AccessibilityWindowInfo.TYPE_SYSTEM -> WindowKind.SYSTEM
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> WindowKind.OVERLAY
                else -> WindowKind.OTHER
            }
            val owner = if (kind == WindowKind.APP) owners[window.id] else null
            if (kind == WindowKind.APP && owner == null && look == Look.SETTLED) askOwner(window)
            WindowFacts(
                id = window.id,
                kind = kind,
                packageName = owner,
                bounds = Rect().also(window::getBoundsInScreen).toBounds(),
                layer = window.layer,
                focused = window.isFocused,
                pictureInPicture = window.isInPictureInPictureMode,
                unnamed = kind == WindowKind.APP && owners.mayStillBeNamed(window.id),
            )
        }
    }

    private fun askOwner(window: AccessibilityWindowInfo) = owners.ask(window.id) {
        val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Only the top element: the rest of this app is none of our business.
            window.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_ANCESTORS)
        } else {
            window.root
        }
        root?.packageName?.toString()
    }

    /**
     * While Android keeps a copy of elements for this process it also sends it every app's changes, typing included,
     * whatever [listen] asked for. Only possible to turn off since Android 13.
     */
    private fun keepNothing() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.setCacheEnabled(false)
    }

    override fun ringing(): Boolean = attempt("Checking for a call", otherwise = false) { audio?.mode == AudioManager.MODE_RINGTONE }

    /** When unsure it is, because then Back isn't pressed. */
    override fun isHome(packageName: String): Boolean = attempt("Finding the home screen", otherwise = true) {
        if (packageName == service.packageName || packageName == SYSTEM_UI) return true
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launcher = service.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        launcher?.activityInfo?.packageName == packageName
    }

    override fun capture(window: AppWindow, fresh: Boolean, keepGoing: () -> Boolean): Reading? {
        fun top(fresh: Boolean): UiNode? {
            if (fresh) forgetWhatWasRead()
            val root = service.windows.firstOrNull { it.id == window.id }?.root ?: return null
            return AndroidNode(root).takeIf { root.packageName?.toString() == window.packageName }
        }
        // Without a cheap way to forget, only when the reader finds that what is remembered can't be right.
        return reader.readWindow(
            fresh && canClearCache, ::top, window.packageName, versionOf(window.packageName), window.bounds, screen.of(window), keepGoing,
        )
    }

    private fun versionOf(packageName: String): String? = versions[packageName] ?: try {
        service.packageManager.getPackageInfo(packageName, 0).versionName?.also { versions[packageName] = it }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Android remembers windows and elements until an event says they changed, and that can be late. */
    private fun forgetWhatWasRead() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            service.clearCache()
        } else {
            // Setting the same info again also does it, but is too much work for every look and read.
            service.serviceInfo?.let { service.serviceInfo = it }
        }
    }

    private val canClearCache get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun back() { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }

    override fun home() { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }

    override fun find(window: AppWindow, target: TapTarget): (() -> Boolean)? {
        forgetWhatWasRead()
        val root = service.windows.firstOrNull { it.id == window.id }?.root ?: return null
        if (root.packageName?.toString() != window.packageName) return null
        val found = TapSearch(SystemClock::elapsedRealtime).find(AndroidNode(root), target) ?: return null
        return { found.node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
    }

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
    }
}

private class AndroidNode(val node: AccessibilityNodeInfo) : UiNode {
    override val resourceName: String? get() = node.viewIdResourceName
    override val className: String? get() = node.className?.toString()
    /** Text is never read, except for the title that tells Instagram's feeds apart. */
    override val label: String? get() = node.contentDescription?.toString()
        ?: if (node.viewIdResourceName?.endsWith(":id/title_text") == true && isInstagram) node.text?.toString() else null
    private val isInstagram get() = AppPackages.realName(node.packageName?.toString().orEmpty()) == "com.instagram.android"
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
