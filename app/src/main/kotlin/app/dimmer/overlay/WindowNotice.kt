package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.Section

/** "Reels blocked", near the bottom of the screen for two seconds. Never takes a touch. */
class WindowNotice(
    private val service: AccessibilityService,
    private val theme: OverlayTheme = OverlayTheme(),
) : Notice {
    private val handler = Handler(Looper.getMainLooper())
    private var text by mutableStateOf("")
    private var window: OverlayWindow? = null

    override fun show(section: Section) {
        text = OverlayText.blocked(section)
        val window = window ?: open() ?: return
        window.announce(text)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::hide, visibleMillis())
    }

    /** Call when the service stops. Otherwise the notice goes away by itself. */
    fun hide() {
        handler.removeCallbacksAndMessages(null)
        window?.close()
        window = null
    }

    private fun open(): OverlayWindow? {
        val params = OverlayWindow.params(
            flags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE,
        ).apply {
            width = LayoutParams.WRAP_CONTENT
            height = LayoutParams.WRAP_CONTENT
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (OverlaySize.noticeBottom.value * service.resources.displayMetrics.density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            }
        }
        val opened = OverlayWindow(service, onGone = ::hide) { NoticeContent(text, theme.colors()) }
        if (opened.open(params)) window = opened
        return window
    }

    /** People can ask Android to keep messages up for longer. */
    private fun visibleMillis(): Long = (
        attempt("Notice time") {
            service.getSystemService(AccessibilityManager::class.java)
                ?.getRecommendedTimeoutMillis(VISIBLE_MILLIS, AccessibilityManager.FLAG_CONTENT_TEXT)
        } ?: VISIBLE_MILLIS
        ).toLong()

    private companion object {
        const val VISIBLE_MILLIS = 2000
    }
}

/** Main text colour as the background, so it stands out over any app. */
@Composable
private fun NoticeContent(text: String, colors: OverlayColors) {
    Box(Modifier.padding(horizontal = OverlaySize.margin)) {
        BasicText(
            text = text,
            style = OverlayType.label.copy(color = colors.background, textAlign = TextAlign.Center),
            modifier = Modifier
                .widthIn(max = OverlaySize.noticeMaxWidth)
                .background(colors.text, RoundedCornerShape(24.dp))
                .padding(horizontal = OverlaySize.margin, vertical = OverlaySize.step * 2),
        )
    }
}
