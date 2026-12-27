package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pages that make the detector's newer parts (spares, tiles, fromChat) go wrong. */
class DetectorAttackTest {
    private fun tabBar(top: Int, bottom: Int, selected: String?) = node(
        "tab_bar", row(top, bottom),
        *listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab").mapIndexed { i, tab ->
            node(tab, Bounds(i * 216, top, i * 216 + 216, bottom), selected = tab == selected, clickable = true)
        }.toTypedArray(),
    )

    private fun ScreenSnapshot.feedArea() = detect().single { it.section == Section.INSTAGRAM_FEED }.region!!

    /** Everything keeps its size in a lower window. */
    private fun feed(height: Int, vararg inList: ScreenNode) = ScreenSnapshot(
        INSTAGRAM, "1.0", row(0, height),
        root = node(null, row(0, height),
            node("sticky_header_list", row(0, height - 126),
                node("list", row(0, height - 126), *inList, type = RECYCLER, scrollable = true),
                node("main_feed_action_bar", row(0, 147))),
            tabBar(height - 126, height, "feed_tab")),
    )

    private val stories = node("reels_tray_container", row(147, 492))

    @Test fun `the stories row stays in a low window of a split screen`() {
        for (height in listOf(2400, 1190, 1000, 900, 800, 700)) {
            assertEquals("window of $height", 492, feed(height, stories, node("post", row(492, height))).feedArea().top)
        }
    }

    @Test fun `a stories row that couldn't be read isn't covered`() {
        val page = feed(2400, node("post", row(492, 2274))).copy(hasGaps = true)
        val found = page.detect().filter { it.section == Section.INSTAGRAM_FEED }
        assertTrue("$found", found.none { it.region!!.top < 492 })
    }

    @Test fun `one wide picture doesn't become thousands of tiles`() {
        fun page(picture: Bounds) = screen(INSTAGRAM,
            node("recycler_view", row(132, 2211), node("grid_card_layout_container", picture), type = RECYCLER, scrollable = true),
            node("explore_action_bar", row(132, 279), node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = BUTTON)),
            tabBar(2211, 2337, "search_tab"))
        // The gap comes out as -360. With a height of 360 or less the list of tiles would never end.
        val tiles = page(Bounds(0, 400, 720, 761)).detect().single().tiles
        assertTrue("${tiles.size} tiles", tiles.size < 100)
    }

    @Test fun `a video from a chat whose marks couldn't be read isn't left through Home`() {
        fun video(vararg extra: ScreenNode) = screen(INSTAGRAM,
            node("root_clips_layout", row(132, 2211), node("clips_viewer_view_pager", row(132, 2179), scrollable = true), *extra), tabBar(2211, 2337, null))
        val known = video(node("sender_username_or_fullname", row(140, 200))).detect().single()
        assertTrue(known.fromChat)
        assertNull(known.tap)
        assertNull(video().copy(hasGaps = true).detect().single().tap)
    }
}
