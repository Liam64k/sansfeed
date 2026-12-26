package app.dimmer.inspector

import android.view.View
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InspectorTest {
    @get:Rule val folder = TemporaryFolder()
    private val snapshot = ScreenSnapshot("com.instagram.android", window = Bounds(5, 8, 90, 120),
        root = ScreenNode(label = "private"))
    private val section = Section.INSTAGRAM_REELS
    private val matches = listOf(Detection(section, Escape.GO_BACK), Detection(section, Escape.COVER))
    private val panel = FakeReadout()
    private val inspector = DebugInspector(panel, { error("unexpected disk access") })

    @Before fun enable() { InspectorState.enabled.value = true }

    @After fun reset() {
        InspectorState.active?.close()
        InspectorState.enabled.value = false
    }

    @Test fun readoutUsesOnlySectionAndRuleAndRejectsOwnWindow() {
        inspector.show(snapshot, matches, mapOf(section to "clips.selected"))
        assertEquals("Reels · clips.selected\nSave layout", panel.text)
        inspector.show(snapshot.copy(packageName = "app.dimmer.debug"), matches)
        assertEquals(1, panel.removed)
        assertNull(InspectorState.active)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, READOUT_ACCESSIBILITY)
        assertTrue(READOUT_FLAGS and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
    }

    @Test fun replacementAndServiceStopRemoveEachWindowOnce() {
        inspector.show(snapshot, matches)
        val next = FakeReadout()
        val replacement = DebugInspector(next, { error("unused") })
        replacement.show(snapshot, matches)
        assertEquals(1, panel.removed)
        inspector.show(snapshot, matches)
        assertSame(replacement, InspectorState.active)
        replacement.close()
        replacement.close()
        replacement.show(snapshot, matches)
        assertEquals(1, next.removed)
        assertNull(InspectorState.active)
    }

    @Test fun serviceDestructionClosesReadoutWithoutExplicitClear() {
        val service = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        service.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        val sink = DebugInspector(panel, { error("unused") }, service)
        sink.show(snapshot, matches)
        service.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        sink.show(snapshot, matches)
        assertNull(InspectorState.active)
        assertEquals(1, panel.removed)
    }

    @Test fun systemDetachDropsSnapshotAndAllowsReattachment() {
        inspector.show(snapshot, matches)
        panel.detached()
        panel.save()
        assertNull(InspectorState.active)
        inspector.show(snapshot, matches)
        assertSame(inspector, InspectorState.active)
    }

    @Test fun displayNeverWalksTreeAndSaveRunsOffCallerThread() = runBlocking {
        val caller = Thread.currentThread()
        val nodes = object : AbstractList<ScreenNode>() {
            override val size: Int get() {
                assertNotSame(caller, Thread.currentThread())
                return 1
            }
            override fun get(index: Int) = ScreenNode(label = "private")
        }
        val input = snapshot.copy(root = ScreenNode(children = nodes))
        inspector.show(input, matches)
        assertTrue(writeCapture({
            assertNotSame(caller, Thread.currentThread())
            folder.root
        }, input))
        assertFalse(folder.root.listFiles()!!.single().readText().contains("private"))
    }

    @Test fun workerDoesNotPropagateSensitiveExceptionDetails() = runBlocking {
        assertFalse(writeCapture({ error("private typed message") }, snapshot))
    }

    private class FakeReadout : Readout {
        var removed = 0
        var text = ""
        lateinit var detached: () -> Unit
        lateinit var save: () -> Unit
        override fun attach(save: () -> Unit, detached: () -> Unit): Boolean {
            this.save = save
            this.detached = detached
            return true
        }
        override fun render(text: String) { this.text = text }
        override fun remove() { removed++ }
    }
}
