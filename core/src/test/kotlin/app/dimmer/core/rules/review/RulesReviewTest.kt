package app.dimmer.core.rules.review

import app.dimmer.core.model.Section
import app.dimmer.core.rules.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * All layouts, layer combinations and dimensions are assumptions.
 * Evidence in rules.json and section-evidence.md supplies the individual markers.
 * These are expected behaviours, not captures.
 */
class RulesReviewTest {
    private val pager = node("clips_viewer_view_pager", PHONE)
    private val tabs = node("tab_bar", row(2200, 2400))
    private val feedTab = node("feed_tab", Bounds(0, 2200, 216, 2400), selected = true)
    private val feed = node("sticky_header_list", PHONE, node("list", PHONE, scrollable = true))

    // Odisej saw the sender markers. Scrolless reports transient disappearance.
    // Assumption: the composer remains and no bottom_sheet_container is exposed.
    @Test fun `opening the comment keyboard on a shared Reel doesn't hide that it is a Reel`() {
        val composer = node("comment_composer_text_view", row(1300, 1450))
        val sender = node("sender_username_or_fullname", row(100, 200))
        for (page in listOf(screen(INSTAGRAM, pager, sender, composer), screen(INSTAGRAM, pager, composer)))
            assertEquals(listOf(Section.INSTAGRAM_REELS), page.sections())
    }

    @Test fun `a story with a message sender stays open`() {
        assertNothing("shared story", screen(INSTAGRAM,
            node("reel_viewer_root", PHONE, node("reel_viewer_media_container", PHONE),
                node("reel_viewer_header_container", row(0, 200)),
                node("sender_timestamp", row(200, 300)))))
    }

    private fun overFeed(id: String) = screen(INSTAGRAM, feedTab, feed, node(id, row(100, 350)))

    @Test fun `a conversation with just its message list exposed stays readable`() {
        assertNothing("conversation", screen(INSTAGRAM, feedTab, feed, node("message_list", row(200, 2100))))
    }

    @Test fun `the inbox stays usable over Home`() {
        assertNothing("inbox", overFeed("direct_inbox_action_bar"))
    }

    @Test fun `a profile opened over Home stays usable`() {
        assertNothing("profile", overFeed("profile_header_metrics_full_width"))
    }

    @Test fun `creating a post leaves the draft accessible`() {
        assertNothing("posting", overFeed("new_post_title"))
    }

    @Test fun `search results stay usable when Explore retains its grid`() {
        // Shared search box is documented. Assume active search exposes a Back button.
        assertNothing("search", screen(INSTAGRAM, tabs, node("search_tab", tabs.bounds, selected = true),
            node("explore_action_bar", row(0, 250),
                node("action_bar_button_back", Bounds(0, 0, 150, 250)),
                node("action_bar_search_edit_text", Bounds(150, 0, 1080, 250))),
            node("recycler_view", PHONE, node("grid_card_layout_container", row(250, 600)), scrollable = true)))
    }

    private val shorts = node("reel_recycler", PHONE)
    private val player = node("watch_player", PHONE)

    @Test fun `selecting another YouTube tab keeps its results accessible`() {
        val other = Bounds(216, 2200, 432, 2400)
        val pivot = node("pivot_bar", tabs.bounds, node(null, Bounds(0, 2200, 216, 2400)),
            node(null, other, node(null, other, selected = true)))
        assertNothing("first child of second tab", screen(YOUTUBE, pivot,
            node("toolbar_container", row(0, 200), node("youtube_logo", Bounds(0, 0, 250, 200))),
            node("results", row(200, 2200))))
    }

    @Test fun `a full screen YouTube video stays open over Shorts`() {
        assertNothing("regular player", screen(YOUTUBE, shorts, player))
    }

    @Test fun `a tablet comments panel keeps Shorts open`() {
        assertNothing("side panel", screen(YOUTUBE, shorts,
            node("shorts_engagement_panel_top_bar", Bounds(650, 0, 1080, 200)))
            .movedTo(Bounds(100, 50, 2100, 1250)))
    }

    @Test fun `a search opened over Shorts stays open`() {
        assertNothing("search", screen(YOUTUBE, shorts, node("search_query", row(0, 200))))
    }

    @Test fun `Shorts always has an area to cover`() {
        assertFinds(Section.YOUTUBE_SHORTS, screen(YOUTUBE, shorts))
        assertFinds(Section.YOUTUBE_SHORTS, screen(YOUTUBE, shorts, node("toolbar_container", row(0, 200)), node("pivot_bar", tabs.bounds)), "toolbar_container", "pivot_bar")
    }

    private val host = "android.widget.TabHost"
    private val top = node(null, row(0, 200), type = "android.widget.HorizontalScrollView")
    private val bottom = node(null, tabs.bounds, *Array(5) {
        node(null, Bounds(it * 216, 2200, (it + 1) * 216, 2400), type = VIEW)
    }, type = LINEAR)
    private val video = node("view_pager_layout_wrapper", PHONE)

    @Test fun `an unrelated TikTok page cannot borrow feed bars from another host`() {
        assertNothing("separate hosts", screen(TIKTOK, node(null, PHONE, video, type = host),
            node(null, PHONE, top, bottom, type = host)))
    }

    @Test fun `a TikTok page with no feed controls cannot trigger a section pause`() {
        assertNothing("single video", screen(TIKTOK, node(null, PHONE, video, type = host)))
    }

    @Test fun `TikTok keeps taller bottom tabs usable in landscape`() {
        val tall = bottom.copy(bounds = row(1950, 2400), children = bottom.children.map {
            it.copy(bounds = it.bounds.copy(top = 1950))
        })
        val page = screen(TIKTOK, node(null, PHONE, video, top, tall, type = host))
            .movedTo(Bounds(200, 100, 1800, 700))
        assertEquals(Bounds(200, 150, 1800, 587), page.detect().single().region)
    }

    private val header = node(null, row(0, 150), type = FRAME)
    private val fbList = node("list", PHONE, type = RECYCLER, scrollable = true)
    private fun tab(x: Int, selected: Boolean) =
        node(null, Bounds(x, 2200, x + 180, 2400), type = VIEW, selected = selected)

    /** All real captures list Home first. Mirrored, it is still first but on the right. The mirroring itself is assumed. */
    @Test fun `Facebook notifications on the left in RTL stay available`() {
        val mirrored = node(null, tabs.bounds, *Array(6) { tab(900 - it * 180, selected = it == 5) })
        assertNothing("notifications", screen(FACEBOOK, header, fbList, mirrored))
        val usual = node(null, tabs.bounds, *Array(6) { tab(it * 180, selected = it == 0) })
        assertFinds(Section.FACEBOOK_FEED, screen(FACEBOOK, header, fbList, usual))
    }

    // In all five real captures the seek bar is outside the page in the tree but drawn over its bottom edge.
    @Test fun `an unrelated seek bar cannot turn a full screen Facebook video into Reels`() {
        val page = node(null, row(0, 1800), node(null, row(0, 1800), type = BUTTON),
            type = RECYCLER, scrollable = true)
        assertNothing("seek bar outside page", screen(FACEBOOK, header, page,
            node(null, row(2100, 2150), type = "android.widget.SeekBar")))
    }

    private val storyClass = "com.facebook.stories.viewer.activity.StoryViewerActivity"

    @Test fun `a Facebook story reply draft stays open`() {
        assertNothing("reply", screen(FACEBOOK, node(null, row(0, 30), type = "android.widget.ProgressBar"),
            node(null, row(1200, 1400), type = EDIT_TEXT), windowClass = storyClass))
    }

    @Test fun `a loading dialog after leaving Facebook Stories stays open`() {
        assertNothing("stale activity", screen(FACEBOOK,
            node(null, Bounds(490, 1150, 590, 1250), type = "android.widget.ProgressBar"),
            windowClass = storyClass))
    }

    @Test fun `only the scrollable Facebook list is covered in split screen`() {
        val page = screen(FACEBOOK, header, tab(0, true), fbList.copy(bounds = row(400, 2100)),
            fbList.copy(scrollable = false)).movedTo(Bounds(500, 200, 1040, 1400))
        assertEquals(Bounds(500, 400, 1040, 1250), page.detect().single().region)
    }

    @Test fun `the Instagram Reels fallback leaves the comment composer usable`() {
        val page = screen(INSTAGRAM, pager, tabs, node("clips_tab", tabs.bounds, selected = true),
            node("comment_composer_text_view", row(1900, 2200)))
        assertTrue(page.detect().none { (it.region?.bottom ?: 0) > 1900 })
    }

    @Test fun `a rule with a negative child count cannot send every screen back`() {
        val file = """{"apps":[{"app":"instagram","sections":[{"section":"instagram_reels",
            "evidence":["review"],"rules":[{"escape":"GO_BACK","all":[{"minChildren":-1}]}]}]}]}"""
        assertThrows(IllegalArgumentException::class.java) { RuleSet.parse(file) }
    }

    // The reader stops at 600 elements, so this is more than three times what can arrive. No button anywhere, so each candidate exhausts its subtree.
    @Test(timeout = 5000L)
    fun `deep Facebook lists without a video remain responsive`() {
        var tree: ScreenNode = node(null, PHONE, type = VIEW)
        repeat(2000) { tree = node(null, PHONE, tree, type = RECYCLER, scrollable = true) }
        assertEquals(emptyList<Section>(), screen(FACEBOOK, tree).sections())
    }
}
