package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

class TikTokRulesTest {
    private val tabHost = "android.widget.TabHost"
    private val bottomTabs = node(null, row(2208, 2337), *Array(5) {
        node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337))
    }, type = LINEAR, label = "tabs")
    private val topTabs = node(null, Bounds(147, 132, 933, 284), type = "android.widget.HorizontalScrollView", scrollable = true, label = "top tabs")
    private val search = node(null, Bounds(933, 134, 1080, 281), label = "search")

    private fun video(name: String = "view_pager_layout_wrapper", bottom: Int = 2208) = node(name, row(0, bottom), node("player_view", row(0, bottom)))
    private fun main(vararg children: ScreenNode, app: String = TIKTOK) = screen(app, node("onj", PHONE, *children, bottomTabs, type = tabHost))

    @Test fun `feed keeps search and tabs usable`() {
        for (name in listOf("view_pager_layout_wrapper", "view_rootview")) for (app in listOf(TIKTOK, "com.ss.android.ugc.trill")) {
            val found = assertFinds(Section.TIKTOK_FEED, main(video(name), topTabs, search, app = app), "tabs", "top tabs", "search")
            assertEquals(Escape.COVER, found.escape)
        }
    }

    @Test fun `without the top tabs only Home is covered, as the bar below still leads out`() {
        fun on(tab: Int) = screen(TIKTOK, node("onj", PHONE, video(),
            bottomTabs.copy(children = bottomTabs.children.mapIndexed { i, it -> it.copy(selected = i == tab) }), type = tabHost)).detect().single()
        assertEquals(row(0, 2208), on(0).region)
        assertEquals("the bar is there", false, on(0).barsHidden)
        assertEquals("another tab", null, on(1).region)
    }

    @Test fun `a pager on another tab, such as a profile, is not the feed`() {
        val pager = node("zpg", row(900, 2208), type = "androidx.viewpager.widget.ViewPager", scrollable = true)
        val tabs = bottomTabs.copy(children = bottomTabs.children.mapIndexed { i, it -> it.copy(selected = i == 4) })
        assertNothing("profile", screen(TIKTOK, node("onj", PHONE, pager, tabs, type = tabHost)))
    }

    @Test fun `one video from a message, search or a profile is left alone`() {
        assertNothing("no main tabs", screen(TIKTOK, node("viewpager_container", row(0, 2337), video())))
        assertNothing("with a comment field", screen(TIKTOK, video(), node(null, row(2208, 2337), type = EDIT_TEXT)))
    }

    @Test fun `inbox, profile, search and posting are left alone`() {
        val inbox = node("l7b", row(248, 2208), type = RECYCLER, scrollable = true)
        assertNothing("inbox or profile", main(inbox))
        assertNothing("conversation", screen(TIKTOK, inbox, node(null, row(2208, 2337), type = EDIT_TEXT)))
        assertNothing("search", screen(TIKTOK, inbox, node(null, row(132, 248), type = EDIT_TEXT)))
        assertNothing("camera", screen(TIKTOK, node("camera_view", PHONE)))
    }

    @Test fun `comments are left alone`() {
        assertNothing("comments", main(video(), topTabs, node(null, row(1949, 2030), type = EDIT_TEXT)))
    }

    @Test fun `a feed kept off screen doesn't count`() {
        assertNothing("off screen", main(video().copy(bounds = Bounds(-1080, 0, 0, 2208)), topTabs))
    }
}
