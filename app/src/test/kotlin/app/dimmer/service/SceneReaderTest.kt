package app.dimmer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneReaderTest {
    private fun read(vararg windows: WindowFacts, current: String? = INSTAGRAM) =
        SceneReader.read(windows.toList(), setOf(INSTAGRAM, YOUTUBE), current)

    private fun standing(scene: Scene) = (scene as Scene.Here).standing

    @Test fun `in front, with or without a dialog of its own`() {
        assertEquals(Standing.IN_FRONT, standing(read(app(INSTAGRAM))))
        val dialog = read(app(INSTAGRAM, focused = false), app(INSTAGRAM, TOP_HALF, layer = 2, id = 7)) as Scene.Here
        assertEquals(7, dialog.window.id)
        assertTrue(dialog.focused)
    }

    @Test fun `other apps in front are away`() {
        assertEquals(Scene.Away(CHROME), read(app(CHROME)))
        assertEquals(Scene.Away(CHROME), read(app(CHROME), current = null))
    }

    @Test fun `an unknown window in front holds everything until Android names it`() {
        val unknown = WindowFacts(5, WindowKind.APP, null, SCREEN, 1, focused = true)
        assertEquals(Scene.Behind(), read(unknown))
        assertEquals(Scene.Away(null), read(unknown, current = null))
        assertEquals(Scene.Behind(), read(ownOverlay(), unknown.copy(focused = false)))
    }

    @Test fun `a window that is about to be named holds everything and keeps the pause`() {
        val new = WindowFacts(5, WindowKind.APP, null, SCREEN, 3, focused = true, unnamed = true)
        assertEquals(Scene.Unclear(SCREEN), read(new, app(INSTAGRAM, focused = false)))
        assertEquals(Scene.Away(null), read(new, current = null))
    }

    @Test fun `still listed under another app during a switch is behind, not in front`() {
        assertEquals(Scene.Behind(), read(app(LAUNCHER, layer = 2), app(INSTAGRAM, focused = false)))
        assertEquals(Scene.Away(LAUNCHER), read(app(LAUNCHER, layer = 2), app(INSTAGRAM, focused = false), current = null))
    }

    @Test fun `split screen depends on which half has the focus`() {
        val mine = app(INSTAGRAM, TOP_HALF)
        val other = app(CHROME, BOTTOM_HALF, layer = 2)
        assertEquals(Standing.IN_FRONT, standing(read(mine, other.copy(focused = false))))
        assertEquals(Standing.BESIDE, standing(read(mine.copy(focused = false), other)))
        assertEquals("With Dimmer's pause over both", Standing.IN_FRONT,
            standing(read(ownOverlay(), mine.copy(focused = false), other.copy(focused = false))))
    }

    @Test fun `two controlled apps side by side follow the focus`() {
        val scene = read(app(INSTAGRAM, TOP_HALF, focused = false), app(YOUTUBE, BOTTOM_HALF, layer = 2)) as Scene.Here
        assertEquals(YOUTUBE, scene.window.packageName)
    }

    @Test fun `the shade and no focus at all hold everything`() {
        assertEquals(Standing.UNDER_SYSTEM, standing(read(shade(), app(INSTAGRAM, focused = false))))
        assertEquals(Standing.UNDER_SYSTEM, standing(read(app(INSTAGRAM, focused = false))))
        assertEquals(Scene.Unclear(), read(shade()))
        assertEquals(Scene.Unclear(), read())
    }

    @Test fun `picture in picture never counts, even with the focus`() {
        val small = app(YOUTUBE, TOP_HALF, layer = 9, pip = true)
        assertEquals(Scene.Unclear(), read(small))
        assertEquals(INSTAGRAM, (read(small, app(INSTAGRAM, focused = false)) as Scene.Here).window.packageName)
        assertEquals(Scene.Away(LAUNCHER), read(small, app(LAUNCHER, focused = false), current = YOUTUBE))
    }

    @Test fun `a thin bar isn't a keyboard`() {
        val bar = keyboard().copy(bounds = app.dimmer.core.screen.Bounds(0, 2300, 1080, 2400))
        assertEquals(null, (read(app(INSTAGRAM), bar) as Scene.Here).keyboard)
        assertEquals(keyboard().bounds, (read(app(INSTAGRAM), keyboard()) as Scene.Here).keyboard)
    }
}
