package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pages that made the detector's newer parts (spares, tiles, fromChat) go wrong. */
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

    @Test fun `the stories row stays in landscape`() {
        val wide = Bounds(0, 0, 2400, 1080)
        val page = feed(1080, stories, post(492, 1080))
        val turned = page.copy(window = wide, root = page.root.edit { it.copy(bounds = it.bounds.run { copy(left = left * 20 / 9, right = right * 20 / 9) }) })
        assertEquals(Bounds(0, 492, 2400, 954), turned.feedArea())
    }

    private fun post(top: Int, bottom: Int) = node(null, row(top, bottom), node("row_feed_profile_header", row(top, minOf(bottom, top + 130))))

    private fun gappy(vararg inList: ScreenNode) =
        feed(2400, *inList).copy(hasGaps = true).detect().single { it.section == Section.INSTAGRAM_FEED }

    @Test fun `a stories row that couldn't be read isn't covered, and the posts below it are`() {
        assertEquals("missing", row(492, 2274), gappy(post(492, 1400), post(1400, 2274)).region)
        assertEquals("its contents are missing", row(492, 2274), gappy(node(null, row(147, 492)), post(492, 2274)).region)
        assertNull("no post was read either", gappy().region)
        assertEquals("for when Stories is blocked too", row(147, 2274), gappy().whole)
    }

    @Test fun `a scrolled feed is covered, although something is missing in every read`() {
        assertEquals(row(147, 2274), gappy(post(-300, 1100), post(1100, 2274)).region)
    }

    @Test fun `one wide picture doesn't become thousands of tiles`() {
        fun page(picture: Bounds) = screen(INSTAGRAM,
            node("recycler_view", row(132, 2211), node("grid_card_layout_container", picture), type = RECYCLER, scrollable = true),
            node("explore_action_bar", row(132, 279), node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = BUTTON)),
            tabBar(2211, 2337, "search_tab"))
        for (bottom in listOf(1200, 761, 760, 700, 401)) {
            val picture = Bounds(0, 400, 720, bottom)
            assertEquals(listOf(picture), page(picture).detect().single().tiles)
        }
        val low = page(Bounds(0, 400, 180, 401)).detect().single().tiles
        assertTrue("${low.size} tiles", low.size <= 201)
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
