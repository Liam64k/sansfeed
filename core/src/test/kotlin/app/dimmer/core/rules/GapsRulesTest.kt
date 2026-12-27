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

    /** They may lie under an open chat, but gaps that keep hiding every mark of that chat are less likely than gaps in a video page. */
    @Test fun `Snapchat's pages are found with gaps by what only they have`() {
        val bar = node(null, row(2211, 2337), *tabs("ngs_map_icon_container", "ngs_chat_icon_container", "ngs_spotlight_icon_container"))
        assertFoundWithGaps(Section.SNAPCHAT_SPOTLIGHT, screen(snapchat, node("spotlight_container", PHONE), bar))
        assertFoundWithGaps(Section.SNAPCHAT_MAP, screen(snapchat, node("mapview", row(0, 2211)), bar))
        assertNeedsWhole(Section.SNAPCHAT_MAP, screen(snapchat, node("mapview", row(0, 2211))))
        val chat = node("chat_message_list", row(200, 2200))
        assertNothing("a chat over it", screen(snapchat, node("spotlight_container", PHONE), bar, chat).copy(hasGaps = true))
        // A friend's story doesn't have this button.
        assertFoundWithGaps(Section.SNAPCHAT_DISCOVER, screen(snapchat, node("opera_viewer", PHONE), node("context_chrome_header/chrome_subscribe_button", Bounds(800, 100, 1000, 200))))
    }

    /** One opened video of a post was seen with fbp_horizontal_pager instead. */
    @Test fun `Reddit's video feed has a pager of its own`() {
        fun video(pager: String) = screen("com.reddit.frontpage", node(pager, PHONE, node("fbp_video", PHONE)))
        assertFoundWithGaps(Section.REDDIT_VIDEOS, video("fbp_vertical_pager"))
        assertNothing("a post's video", video("fbp_horizontal_pager").copy(hasGaps = true))
    }

    /**
     * No page to leave alone is known inside these two windows. The exclusions are for a window name that is out of date, and
     * the next window corrects that. A gap would have to last as well, and hide TikTok's whole page or Facebook's list and all its tabs.
     */
    @Test fun `pages known by their window are found with gaps`() {
        assertFoundWithGaps(Section.TIKTOK_LIVE, screen(TIKTOK, node(null, PHONE), windowClass = "com.ss.android.ugc.aweme.live.LivePlayActivity"))
        assertFoundWithGaps(Section.FACEBOOK_STORIES, screen(FACEBOOK, node(null, row(80, 100), type = "android.widget.ProgressBar"),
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
        assertEquals(mapOf(
            Section.INSTAGRAM_REELS to 3, Section.INSTAGRAM_STORIES to 1, Section.YOUTUBE_SHORTS to 1, Section.TIKTOK_LIVE to 1, Section.TIKTOK_FEED to 1,
            Section.FACEBOOK_REELS to 3, Section.FACEBOOK_MARKETPLACE to 1, Section.FACEBOOK_STORIES to 1,
            Section.SNAPCHAT_SPOTLIGHT to 1, Section.SNAPCHAT_DISCOVER to 1, Section.SNAPCHAT_MAP to 1, Section.REDDIT_VIDEOS to 1,
        ), withGaps)
    }
}
