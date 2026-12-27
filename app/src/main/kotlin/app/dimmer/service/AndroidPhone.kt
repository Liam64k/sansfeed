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

    /** From the last read, by window. */
    @Volatile private var kept: Pair<Int, List<AndroidNode>>? = null
    /** When Android's copy was last thrown away. */
    @Volatile private var forgotAt = 0L
    /** The service's info is read, changed and written back, by the main thread and by the one that reads. */
    private val infoLock = Any()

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

    /** Null when what was pressed is gone already. */
    fun tapped(event: AccessibilityEvent): Tapped? = attempt("Looking at a tab", otherwise = null) {
        val pressed = event.source ?: return@attempt null
        Tapped(AndroidNode(pressed).bounds, pressed.isSelected || (0 until pressed.childCount).any { pressed.getChild(it)?.isSelected == true })
    }

    /** Asks where something changed, later and on another thread. Gives null when it is gone already. */
    @Suppress("DEPRECATION") // Android 12 and older use the event itself again for the next one.
    fun placeOf(event: AccessibilityEvent): () -> Bounds? {
        val change = AccessibilityEvent.obtain(event)
        return {
            // Only that element: its surroundings aren't needed.
            val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) change.getSource(0) else change.source
            source?.let { AndroidNode(it).bounds }
        }
    }

    /** Null when what moved is gone already. */
    fun scrolled(event: AccessibilityEvent): Scrolled? = attempt("Looking at a list", otherwise = null) {
        val moved = event.source ?: return@attempt null
        val sideways = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && event.scrollDeltaX !in -1..0 && event.scrollDeltaY in -1..0
        Scrolled(AndroidNode(moved).bounds, upOrDown = !sideways)
    }

    override fun isLauncher(packageName: String): Boolean = attempt("Asking for the home screen", otherwise = false) {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        service.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    override fun forgetScreen(packageName: String) {
        kept = null
        screen.forget(packageName)
    }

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

    override fun capture(window: AppWindow, fresh: Boolean, keepGoing: () -> Boolean): Reading? {
        fun top(fresh: Boolean): UiNode? {
            if (fresh) forgetWhatWasRead()
            val root = service.windows.firstOrNull { it.id == window.id }?.root ?: return null
            return AndroidNode(root).takeIf { root.packageName?.toString() == window.packageName }
        }
        // Without a cheap way to forget, not at every read that asks for it. The reading says so.
        val forget = fresh && (canClearCache || SystemClock.elapsedRealtime() - forgotAt >= FORGET_EVERY_MILLIS)
        return reader.readWindow(
            forget, ::top, window.packageName, versionOf(window.packageName), window.bounds, screen.of(window), keepGoing,
        )?.also { kept = window.id to it.kept.filterIsInstance<AndroidNode>() }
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
            synchronized(infoLock) { service.serviceInfo?.let { service.serviceInfo = it } }
        }
        forgotAt = SystemClock.elapsedRealtime()
    }

    private val canClearCache get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun back(): Boolean = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)

    override fun home(): Boolean = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)

    override fun find(window: AppWindow, target: TapTarget, landmarks: Set<String>): Found {
        val search = TapSearch(SystemClock::elapsedRealtime)
        kept?.takeIf { it.first == window.id }?.let { search.findKept(it.second, target, landmarks, window.bounds) }?.let { return button(it, target, window, landmarks) }
        val result = search.find(freshTop(window) ?: return Found.Nothing, target, landmarks, window.bounds)
        val found = result.node ?: return Found.Nothing
        if (!result.hasLandmarks) return Found.OtherPage
        return button(found, target, window, landmarks)
    }

    override fun watch(window: AppWindow, landmarks: Set<String>): (() -> Boolean)? {
        val page = (onPage(window, landmarks) + kept?.takeIf { it.first == window.id }?.second.orEmpty()
            .filter { it.resourceName == null && it.bounds.fillsMostOf(window.bounds) }).ifEmpty { return null }
        return { TapSearch(SystemClock::elapsedRealtime).hasGone(page, window.bounds) }
    }

    private fun onPage(window: AppWindow, landmarks: Set<String>): List<AndroidNode> =
        kept?.takeIf { it.first == window.id }?.second.orEmpty().filter { it.resourceName?.substringAfter(":id/") in landmarks && it.bounds.fillsMostOf(window.bounds) }

    private fun freshTop(window: AppWindow): AndroidNode? {
        forgetWhatWasRead()
        return service.windows.firstOrNull { it.id == window.id }?.root?.takeIf { it.packageName?.toString() == window.packageName }?.let(::AndroidNode)
    }

    override fun findList(window: AppWindow, region: Bounds): Found {
        val list = freshTop(window)?.let { TapSearch(SystemClock::elapsedRealtime).findList(it, region) } ?: return Found.Nothing
        return Found.Button { list.node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) }
    }

    /** It may be pressed some time after it was found. */
    private fun button(found: AndroidNode, target: TapTarget, window: AppWindow, landmarks: Set<String>): Found.Button {
        val search = TapSearch(SystemClock::elapsedRealtime)
        return Found.Button(search.leaving(found, onPage(window, landmarks), window.bounds)) {
            search.isStill(found, target) && found.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    override fun isOrdinaryApp(packageName: String): Boolean = attempt("Looking for the home screen", otherwise = false) {
        val homes = service.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
        homes.isNotEmpty() && packageName !in homes && packageName !in setOf("android", "com.android.systemui")
    }

    /**
     * Without a list of packages, because Android then stops reporting windows opening and closing. Changes inside
     * apps are only asked for while a controlled app is in front.
     */
    override fun listen(level: Listening): Boolean = attempt("Choosing events", otherwise = false) {
        synchronized(infoLock) {
            val info: AccessibilityServiceInfo = service.serviceInfo ?: return false
            info.eventTypes = when (level) {
                Listening.NOTHING -> 0
                Listening.WINDOWS -> WINDOW_EVENTS
                Listening.SCREEN -> WINDOW_EVENTS or SCREEN_EVENTS
            }
            service.serviceInfo = info
        }
        this.level = level
        if (level != Listening.SCREEN) {
            keepNothing()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            service.setCacheEnabled(true)
        }
        true
    }

    companion object {
        /** Only for Android 12 and older. */
        private const val FORGET_EVERY_MILLIS = 500L
        const val WINDOW_EVENTS = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        const val SCREEN_EVENTS = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_CLICKED
    }
}

private val FEED_NAMES = setOf("title_text", "context_menu_item_label")

private class AndroidNode(val node: AccessibilityNodeInfo) : UiNode {
    override val resourceName: String? get() = node.viewIdResourceName
    override val className: String? get() = node.className?.toString()
    /** Text is never read, except for the names of Instagram's own feeds: in the title and in the menu that it opens. */
    override val label: String? get() = node.contentDescription?.toString()?.ifEmpty { null }
        ?: if (node.viewIdResourceName?.substringAfter(":id/") in FEED_NAMES && isInstagram) node.text?.toString() else null
    private val isInstagram get() = AppPackages.realName(node.packageName?.toString().orEmpty()) == "com.instagram.android"
    override val editable: Boolean get() = node.isEditable || node.isPassword
    override val bounds: Bounds get() = Rect().also(node::getBoundsInScreen).toBounds()
    override val visible: Boolean get() = node.isVisibleToUser
    override val selected: Boolean get() = node.isSelected
    override val scrollable: Boolean get() = node.isScrollable
    override val clickable: Boolean get() = node.isClickable
    override val childCount: Int get() = node.childCount
    override fun child(index: Int): UiNode? = node.getChild(index)?.let(::AndroidNode)
    override fun refresh(): Boolean = node.refresh()
}

private fun Rect.toBounds() = Bounds(left, top, right, bottom)
