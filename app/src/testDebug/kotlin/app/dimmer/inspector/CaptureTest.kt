package app.dimmer.inspector

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureTest {
    @get:Rule val folder = TemporaryFolder()

    private val leaf = ScreenNode(
        viewId = "clips_tab",
        className = "android.widget.Button",
        bounds = Bounds(1, 2, 30, 40),
        clickable = true,
        selected = true,
    )

    private fun snapshot(root: ScreenNode) =
        ScreenSnapshot("com.instagram.android", "1.2", 1080, 1920, root)

    @Test fun removesEveryLabelBeforeWritingAndKeepsStructure() {
        val original = snapshot(
            ScreenNode(
                label = "private name",
                children = listOf(
                    ScreenNode(label = "typed input", children = listOf(leaf.copy(label = "message\nsecond line"))),
                    leaf.copy(label = ""),
                ),
            ),
        )
        val directory = folder.newFolder()
        saveCapture(directory, original)
        val json = directory.listFiles()!!.single().readText()
        for (token in listOf("label", "private", "typed", "message")) {
            assertFalse(json.contains(token))
        }
        val expected = snapshot(
            ScreenNode(children = listOf(ScreenNode(children = listOf(leaf)), leaf)),
        )
        assertEquals(expected, Json.decodeFromString(ScreenSnapshot.serializer(), json))
        assertEquals("private name", original.root.label)
    }

    @Test fun rejectsFreeTextInStructuralFields() {
        val input = snapshot(leaf.copy(viewId = "typed input", className = "private name"))
            .copy(appVersion = "a message")
        val clean = input.forCapture()
        assertEquals(null, clean.appVersion)
        assertEquals(null, clean.root.className)
        assertEquals(null, clean.root.viewId)
    }

    @Test fun keepsLatestTwoHundredEvenWhenClockMovesBackwards() {
        val directory = folder.newFolder()
        repeat(201) { index ->
            saveCapture(directory, snapshot(leaf.copy(label = "private")), 1000L - index)
        }
        val files = directory.listFiles()!!
        assertEquals(200, files.size)
        assertFalse(File(directory, "1000.json").exists())
        assertFalse(files.any { it.readText().contains("private") })
    }
}
