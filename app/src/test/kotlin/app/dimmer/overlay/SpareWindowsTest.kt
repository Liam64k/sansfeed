package app.dimmer.overlay

import android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpareWindowsTest {
    private val later = object : Later {
        var action: (() -> Unit)? = null
        override fun run(delayMillis: Long, action: () -> Unit) { this.action = action }
        override fun cancel() { action = null }
    }
    private var opened = 0
    private var refuses = false
    private val closed = mutableListOf<Int>()
    private val spares = SpareWindows<Int>(later, open = { if (refuses) null else ++opened }, close = { closed += it })

    @Test fun `two are ready, and no more when asked again`() {
        assertNull(spares.take())
        spares.prepare()
        spares.prepare()
        assertEquals(listOf(1, 2, null), List(3) { spares.take() })
    }

    @Test fun `new ones come a moment after covers went away`() {
        spares.prepare()
        spares.take()
        spares.refill()
        assertEquals(2, opened)
        later.action!!()
        assertEquals(3, opened)
    }

    @Test fun `none is left when the app is, and none comes back`() {
        spares.prepare()
        spares.refill()
        spares.release()
        assertEquals(listOf(1, 2), closed)
        assertNull(later.action)
        spares.refill()
        assertNull(later.action)
        assertNull(spares.take())
    }

    @Test fun `a refused or lost window is no spare`() {
        refuses = true
        spares.prepare()
        assertNull(spares.take())
        refuses = false
        spares.prepare()
        spares.lost(1)
        assertEquals(2, spares.take())
    }

    @Test fun `a window that is only ready takes no touches and no keys`() {
        val flags = OverlayWindow.flagsOf(touchable = false)
        assertEquals(FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE, flags and (FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE))
        assertEquals(0, OverlayWindow.flagsOf(touchable = true) and FLAG_NOT_TOUCHABLE)
    }

    @Test fun `switching the touches leaves the flags alone that Android has added`() {
        val open = OverlayWindow.flagsOf(touchable = true) or FLAG_HARDWARE_ACCELERATED
        assertEquals(open, OverlayWindow.withTouches(open, touchable = true))
        val menu = OverlayWindow.withTouches(open, touchable = false)
        assertEquals(open or FLAG_NOT_TOUCHABLE, menu)
        assertEquals(open, OverlayWindow.withTouches(menu, touchable = true))
    }
}
