package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Android sometimes doesn't return a part of the screen, and can go on doing so. What is missing then proves nothing. */
class GapsRulesTest {
    private val snapchat = "com.snapchat.android"

    private fun tabs(vararg ids: String, on: String? = null) = ids.mapIndexed { i, id ->
        node(id, Bounds(i * 216, 2211, i * 216 + 216, 2337), type = GROUP, selected = id == on, clickable = true)
    }.toTypedArray()

    private fun assertNeedsWhole(section: Section, page: ScreenSnapshot) {
        assertEquals("$section, all of it", listOf(section), page.sections())
        assertNothing("$section, with gaps", page.copy(hasGaps = true))
    }

    private fun assertFoundWithGaps(section: Section, page: ScreenSnapshot) =
        assertEquals("$section, with gaps", listOf(section), page.copy(hasGaps = true).sections())

    private val pager = node("clips_viewer_view_pager", row(132, 2337))

    @Test fun `a Reel from a message isn't left when its sender is what's missing`() {
        val comment = node("comment_composer_text_view", row(2200, 2300))
        val sender = node(null, row(132, 300), node("sender_username_or_fullname", Bounds(200, 150, 600, 210)))
        assertNothing("nothing missing", screen(INSTAGRAM, pager, comment, sender))
        // As SnapshotReader leaves a part that Android didn't return.
        assertNothing("the sender is missing", screen(INSTAGRAM, pager, comment, ScreenNode(visible = false)).copy(hasGaps = true))
        assertNeedsWhole(Section.INSTAGRAM_REELS, screen(INSTAGRAM, pager, comment))
    }

    @Test fun `Reels with a mark of their own are found with gaps`() {
        val bar = node("tab_bar", row(2211, 2337), *tabs("feed_tab", "clips_tab", on = "clips_tab"))
        assertFoundWithGaps(Section.INSTAGRAM_REELS, screen(INSTAGRAM, pager, bar))
        assertFoundWithGaps(Section.INSTAGRAM_REELS, screen(INSTAGRAM, node("swipeable_tab_view_pager", row(132, 2337), pager)))
    }

    @Test fun `Shorts are found with gaps while YouTube's bar is below them`() {
        val short = node("reel_recycler", row(91, 2211))
        assertFoundWithGaps(Section.YOUTUBE_SHORTS, screen(YOUTUBE, short, node("pivot_bar", row(2211, 2337))))
        assertNeedsWhole(Section.YOUTUBE_SHORTS, screen(YOUTUBE, short))
    }

    @Test fun `Snapchat's pages can lie under a chat`() {
        val bar = node(null, row(2211, 2337), *tabs("ngs_map_icon_container", "ngs_chat_icon_container", "ngs_spotlight_icon_container"))
        assertNeedsWhole(Section.SNAPCHAT_SPOTLIGHT, screen(snapchat, node("spotlight_container", PHONE), bar))
        assertNeedsWhole(Section.SNAPCHAT_MAP, screen(snapchat, node("mapview", row(0, 2211)), bar))
        assertNeedsWhole(Section.SNAPCHAT_DISCOVER, screen(snapchat, node("opera_viewer", PHONE), node("context_chrome_header/chrome_subscribe_button", Bounds(800, 100, 1000, 200))))
    }

    @Test fun `an old window class says nothing when the page itself is missing`() {
        assertNeedsWhole(Section.TIKTOK_LIVE, screen(TIKTOK, node(null, PHONE), windowClass = "com.ss.android.ugc.aweme.live.LivePlayActivity"))
        assertNeedsWhole(Section.FACEBOOK_STORIES, screen(FACEBOOK, node(null, row(80, 100), type = "android.widget.ProgressBar"),
            node(null, row(2200, 2337), type = EDIT_TEXT), windowClass = "com.facebook.stories.viewer.activity.StoryViewerActivity"))
    }

    @Test fun `TikTok's feed and Facebook's Reels are known by what is there`() {
        val bar = node(null, row(2208, 2337), *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337), selected = it == 0) }, type = LINEAR)
        assertFoundWithGaps(Section.TIKTOK_FEED, screen(TIKTOK, node(null, PHONE, node("view_rootview", row(0, 2208)), bar, type = "android.widget.TabHost")))
        val page = node(null, row(80, 2150), node(null, row(80, 2150), type = BUTTON), type = RECYCLER, scrollable = true)
        assertFoundWithGaps(Section.FACEBOOK_REELS, screen(FACEBOOK, page, node(null, row(2090, 2150), type = "android.widget.SeekBar")))
    }

    /** So that a new rule that leaves a page can't forget about gaps. */
    @Test fun `the rules that leave a page with gaps are the ones chosen here`() {
        val withGaps = bundled.apps.values.flatMap { it.sections }
            .associate { entry -> entry.section to entry.rules.count { it.escape == Escape.GO_BACK && !it.needsWhole } }.filterValues { it > 0 }
        assertEquals(mapOf(Section.INSTAGRAM_REELS to 2, Section.YOUTUBE_SHORTS to 1, Section.FACEBOOK_REELS to 3, Section.FACEBOOK_MARKETPLACE to 1), withGaps)
    }
}
