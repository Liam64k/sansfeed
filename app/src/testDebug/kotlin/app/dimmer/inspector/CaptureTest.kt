package app.dimmer.inspector

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import java.util.concurrent.Executors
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
        ScreenSnapshot("com.instagram.android", "1.2", Bounds(40, 500, 1080, 1920), complete = false, root = root)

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

    @Test fun identifierShapedContentNeverReachesDisk() {
        val directory = folder.newFolder()
        val ids = listOf("Liam", "message_Hello", "clips_tab_Alice", "user_123456", "app:id/private")
        val input = snapshot(ScreenNode(children = ids.map {
            ScreenNode(viewId = it, className = "Alice", label = "Hello")
        })).copy(packageName = "com.private.Alice", appVersion = "1.2-Alice")
        saveCapture(directory, input)
        val json = directory.listFiles()!!.single().readText()
        for (token in ids + listOf("Alice", "Hello", "private")) assertFalse(json.contains(token))
        val saved = Json.decodeFromString(ScreenSnapshot.serializer(), json)
        assertEquals("", saved.packageName)
        assertEquals(null, saved.appVersion)
        assertEquals(List(ids.size) { ScreenNode() }, saved.root.children)
    }

    @Test fun keepsElementNamesNobodyHasSeenBefore() {
        val node = ScreenNode(viewId = "brand_new_viewer_pager2", className = "com.example.widget.VideoPager")
        assertEquals(node, snapshot(node).forCapture().root)
    }

    @Test fun keepsTheScreenClassButNotOtherTextInItsPlace() {
        val screen = "com.facebook.stories.viewer.activity.StoryViewerActivity"
        assertEquals(screen, snapshot(leaf).copy(windowClass = screen).forCapture().windowClass)
        assertEquals(null, snapshot(leaf).copy(windowClass = "Chat with Alice").forCapture().windowClass)
    }

    @Test fun concurrentSavesAtOneTimestampKeepExactlyTheNewestTwoHundred() {
        val directory = folder.newFolder()
        val workers = Executors.newFixedThreadPool(8)
        try {
            (1..220).map { index ->
                workers.submit { saveCapture(directory, snapshot(leaf.copy(selected = index % 2 == 0)), 1000L) }
            }.forEach { it.get() }
        } finally {
            workers.shutdownNow()
        }
        assertEquals((1219L downTo 1020L).toList(), captureTimes(directory))
        assertEquals(200, directory.listFiles()!!.size)
        directory.listFiles()!!.forEach {
            assertFalse(Json.decodeFromString(ScreenSnapshot.serializer(), it.readText()).complete)
        }
    }
}
