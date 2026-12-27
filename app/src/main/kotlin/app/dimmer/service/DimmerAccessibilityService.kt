package app.dimmer.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/** Passes Android's events on to [AppSession], which holds all the rules. */
class DimmerAccessibilityService : AccessibilityService() {
    private var running: Running? = null
    private var configuration = Configuration()

    private inner class Running(provider: AppGraphProvider) {
        private val reader = Executors.newSingleThreadExecutor { Thread(it, "ScreenReader") }
        val phone = AndroidPhone(this@DimmerAccessibilityService, reader) { session.onWindows() }
        val session: AppSession = AppSession(
            graph = provider.appGraph,
            overlays = provider.overlayFactory.create(this@DimmerAccessibilityService),
            phone = phone,
            clock = PhoneClock,
            captures = provider.createCaptureSink(this@DimmerAccessibilityService),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            saves = lastingScope,
            readContext = reader.asCoroutineDispatcher(),
        )
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED ->
                    session.onClockOrCallChanged()
                else -> session.onWindows(fresh = true)
            }
        }
        private var stopReceiver: () -> Unit = {}
        private var stopCallUpdates: () -> Unit = {}

        private val greyscale = provider.appGraph.greyscale

        fun start() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                greyscale.connect { performGlobalAction(GLOBAL_ACTION_ACCESSIBILITY_SHORTCUT) }
            }
            session.start()
            val changes = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            attempt("Watching the clock and screen") {
                ContextCompat.registerReceiver(
                    this@DimmerAccessibilityService, receiver, changes, ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                stopReceiver = { unregisterReceiver(receiver) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) attempt("Watching calls") {
                val audio: AudioManager? = getSystemService(AudioManager::class.java)
                val listener = AudioManager.OnModeChangedListener { session.onClockOrCallChanged() }
                audio?.addOnModeChangedListener(mainExecutor, listener)
                stopCallUpdates = { audio?.removeOnModeChangedListener(listener) }
            }
        }

        fun stop() {
            attempt("Stopping") { session.stop() }
            // After the session has asked to end grey, which may need it.
            attempt("Leaving greyscale") { greyscale.connect(null) }
            attempt("Leaving calls") { stopCallUpdates() }
            attempt("Leaving the clock and screen") { stopReceiver() }
            attempt("Ending the reader") { reader.shutdown() }
        }
    }

    override fun onServiceConnected() {
        stopRunning()
        val provider = application as? AppGraphProvider
        if (provider == null) {
            Log.e("Dimmer", "The application doesn't provide an app graph")
            return
        }
        configuration = Configuration(resources.configuration)
        running = Running(provider).also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val running = running ?: return
        val packageName = event.packageName?.toString()
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> running.session.onWindows()
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                running.phone.onWindowEvent(event.windowId, packageName, event.className?.toString())
                running.session.onWindows(fresh = true)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> running.session.onTap(packageName) { running.phone.tapped(event) }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                running.session.onScroll(packageName) { running.phone.scrolled(event) }
                running.session.onContent(packageName)
            }
            else -> running.session.onContent(packageName, running.phone.placeOf(event))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val changes = configuration.diff(newConfig)
        configuration = Configuration(newConfig)
        val session = running?.session ?: return
        if (changes == ActivityInfo.CONFIG_UI_MODE) session.onShadeChanged() else session.onScreenChanged()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        stopRunning()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopRunning()
        super.onDestroy()
    }

    private fun stopRunning() {
        running?.stop()
        running = null
    }

    private companion object {
        /** Finishes saving after the service has gone. */
        val lastingScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
