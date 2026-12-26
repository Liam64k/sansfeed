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
import app.dimmer.core.screen.Bounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** What to look at in one picture. All in screen pixels. */
internal class Look(
    val windowId: Int,
    val window: Bounds,
    val areas: Map<Place, List<Bounds>>,
    /** Dimmer's own blank covers. They are in the picture on Android 11 to 13. */
    val covers: List<Bounds>,
)

/**
 * Finds the background colours of an app in a picture of its window. The picture exists only in
 * memory and only until its colours are counted. It is never kept, saved or logged.
 */
internal class ColourPicture(private val service: AccessibilityService) {
    /**
     * [found] gets the places with a clear colour, on the main thread. Null if Android refused the picture.
     * [stillWanted] is asked before the picture is read.
     */
    fun take(look: Look, stillWanted: () -> Boolean, found: (Map<Place, Int>?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val asked = attempt("Asking for a picture") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                service.takeScreenshotOfWindow(look.windowId, background, Reader(look, look.window, stillWanted, found))
            } else {
                val screen = service.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                val whole = Bounds(screen.left, screen.top, screen.right, screen.bottom)
                service.takeScreenshot(Display.DEFAULT_DISPLAY, background, Reader(look, whole, stillWanted, found))
            }
        }
        if (asked == null) report(null, found)
    }

    private fun report(colours: Map<Place, Int>?, found: (Map<Place, Int>?) -> Unit) =
        service.mainExecutor.execute { found(colours) }

    /** [pictured] is the part of the screen in the picture. */
    @RequiresApi(Build.VERSION_CODES.R)
    private inner class Reader(
        private val look: Look,
        private val pictured: Bounds,
        private val stillWanted: () -> Boolean,
        private val found: (Map<Place, Int>?) -> Unit,
    ) : TakeScreenshotCallback {
        override fun onSuccess(screenshot: ScreenshotResult) {
            if (!stillWanted()) return screenshot.hardwareBuffer.close()
            val colours = attempt("Reading a picture") { screenshot.readable()?.let(::coloursIn) }
            report(colours.orEmpty(), found)
        }

        /** Too soon after the last one, a protected window, or a window that has gone. */
        override fun onFailure(errorCode: Int) {
            Log.w("DimmerOverlay", "Picture refused: $errorCode")
            report(null, found)
        }

        private fun coloursIn(picture: Bitmap): Map<Place, Int> = try {
            look.areas.mapNotNull { (place, areas) ->
                val seen = sample(areas, look.covers) { x, y ->
                    // The picture can be smaller than the window.
                    val column = (x - pictured.left) * picture.width / pictured.width
                    val row = (y - pictured.top) * picture.height / pictured.height
                    picture.getPixel(column.coerceIn(0, picture.width - 1), row.coerceIn(0, picture.height - 1))
                }
                backgroundIn(seen)?.let { place to it }
            }.toMap()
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
