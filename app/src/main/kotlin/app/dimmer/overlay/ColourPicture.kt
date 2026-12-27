package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.annotation.RequiresApi
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** What to look at in one picture. All in screen pixels. */
internal class Look(
    val windowId: Int,
    val window: Bounds,
    /** Where a page has its background colour. Empty when no page is covered. */
    val page: List<Bounds>,
    /** The app's usual backgrounds, light and dark. */
    val shades: List<Int>,
    val buttons: Map<Section, Bounds>,
    /** The rows of the bar beside each button, as seen before. */
    val known: Map<Section, List<Int>>,
    /** Dimmer's own blank covers. They are in the picture on Android 11 to 13. */
    val covers: List<Bounds>,
)

/** The clear colours in one picture. [bars] has the rows beside each button, or [dimmed] while a menu makes them darker. */
internal data class Found(
    val page: Int? = null,
    val bars: Map<Section, List<Int>> = emptyMap(),
    val dimmed: Map<Section, List<Int>> = emptyMap(),
) {
    fun isAllOf(look: Look) = (page != null || look.page.isEmpty()) && bars.keys == look.buttons.keys
}

/**
 * Finds the background colours of an app in a picture of its window. The picture exists only in
 * memory and only until its colours are counted. It is never kept, saved or logged.
 */
internal class ColourPicture(private val service: AccessibilityService) {
    /**
     * [found] gets the places with a clear colour, on the main thread. Null if Android refused the picture.
     * [stillWanted] is asked before the picture is read.
     */
    fun take(look: Look, stillWanted: () -> Boolean, found: (Found?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val asked = attempt("Asking for a picture") {
            val size = service.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val screen = Bounds(size.left, size.top, size.right, size.bottom)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                service.takeScreenshotOfWindow(look.windowId, background, Reader(look, look.window, screen, stillWanted, found))
            } else {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, background, Reader(look, screen, screen, stillWanted, found))
            }
        }
        if (asked == null) report(null, found)
    }

    private fun report(colours: Found?, found: (Found?) -> Unit) =
        service.mainExecutor.execute { found(colours) }

    /** The picture is of [window], or of all of [screen]. */
    @RequiresApi(Build.VERSION_CODES.R)
    private inner class Reader(
        private val look: Look,
        private val window: Bounds,
        private val screen: Bounds,
        private val stillWanted: () -> Boolean,
        private val found: (Found?) -> Unit,
    ) : TakeScreenshotCallback {
        override fun onSuccess(screenshot: ScreenshotResult) {
            if (!stillWanted()) return screenshot.hardwareBuffer.close()
            val colours = attempt("Reading a picture") { screenshot.readable()?.let(::coloursIn) }
            report(colours ?: Found(), found)
        }

        /** Too soon after the last one, a protected window, or a window that has gone. */
        override fun onFailure(errorCode: Int) {
            Log.w("DimmerOverlay", "Picture refused: $errorCode")
            report(null, found)
        }

        private fun coloursIn(picture: Bitmap): Found = try {
            val shown = pictured(picture.width, picture.height, window, screen)
            if (shown == null) {
                Log.w("DimmerOverlay", "A picture of another size than the window")
                Found()
            } else {
                val colourAt = { x: Int, y: Int ->
                    // The picture can be smaller than the window.
                    val column = (x - shown.left) * picture.width / shown.width
                    val row = (y - shown.top) * picture.height / shown.height
                    picture.getPixel(column.coerceIn(0, picture.width - 1), row.coerceIn(0, picture.height - 1))
                }
                // In a picture of the window alone, the bar can be seen under Dimmer's own covers too.
                val inPicture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) emptyList() else look.covers
                val dimmed = look.known.mapNotNull { (section, rows) ->
                    look.buttons[section]?.let { dimmedBeside(it, look.window, inPicture, rows, colourAt) }?.let { section to it }
                }.toMap()
                Found(
                    page = if (look.page.isEmpty()) null else pageColour(look.page, look.covers, look.shades, colourAt),
                    bars = (look.buttons - dimmed.keys).mapNotNull { (section, button) ->
                        barBeside(button, look.window, inPicture, colourAt)?.let { section to it }
                    }.toMap(),
                    dimmed = dimmed,
                )
            }
        } finally {
            picture.recycle()
        }
    }

    private companion object {
        val background = Dispatchers.Default.asExecutor()
    }
}

/** The picture is in graphics memory, where its pixels can't be read. */
@RequiresApi(Build.VERSION_CODES.R)
private fun ScreenshotResult.readable(): Bitmap? = hardwareBuffer.use { buffer ->
    val inGraphicsMemory = Bitmap.wrapHardwareBuffer(buffer, colorSpace) ?: return null
    try {
        inGraphicsMemory.copy(Bitmap.Config.ARGB_8888, false)
    } finally {
        inGraphicsMemory.recycle()
    }
}
