package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** The shipped rules, the engine and the session together. Where the pages come from: RedditPinterestThreadsTest in core. */
class RedditPinterestThreadsWalkTest {
    private val window = Bounds(0, 0, 1080, 2400)

    private fun box(id: String?, area: Bounds, vararg children: ScreenNode, selected: Boolean = false, clickable: Boolean = false, scrollable: Boolean = false) =
        ScreenNode(id, "android.view.View", null, area, selected = selected, clickable = clickable, scrollable = scrollable, children = children.toList())

    private fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)

    private class Walk(val app: SocialApp, first: ScreenNode, vararg blocked: Section) {
        val name = app.packages.single()
        val h = Harness(others = mapOf(app to blocked(*blocked))).start()

        init {
            h.phone.windowClass = null
            h.phone.shape = first
            h.windows(app(name))
            h.play(6_000, packageName = name)
            h.phone.log.clear()
        }

        fun show(page: ScreenNode, millis: Long = 4_000) {
            h.phone.shape = page
            h.session.onContent(name)
            h.play(millis, packageName = name)
        }

        fun covers() = h.cover.areas.map { it.region }
    }

    // Reddit

    private fun reddit(drawer: Boolean = false) = box(null, window, box("drawer_layout", window, *listOfNotNull(
        box("frame_container", window,
            box("home_screen_surface", row(83, 2400), box("feed_lazy_column", row(83, 2400), scrollable = true)),
            box("home_revamp_m1_app_bar", row(83, 390)), box("bottom_nav", row(2200, 2400))),
        box(null, Bounds(0, 0, 900, 2400), box(null, Bounds(0, 300, 900, 500), clickable = true)).takeIf { drawer },
    ).toTypedArray()))

    private val chat = box(null, window, box("inbox_screen", row(83, 2200), *Array(12) { box(null, row(200 + it * 150, 300 + it * 150)) }), box("bottom_nav", row(2200, 2400)))

    private val video = box(null, window, box("fbp_screen", window,
        box("fbp_horizontal_pager", window, box("fbp_video", row(110, 2330))), box("fbp_header", Bounds(20, 130, 1060, 240))))

    @Test fun `a video that a friend shared on Reddit leads back to the chat`() {
        val walk = Walk(SocialApp.REDDIT, chat, Section.REDDIT_VIDEOS)
        walk.h.phone.onBack = { walk.h.phone.shape = chat; walk.h.session.onContent(walk.name) }
        walk.show(video)
        assertEquals(listOf("back"), walk.h.phone.log)
        assertEquals(emptyList<Bounds>(), walk.covers())
    }

    @Test fun `Reddit's community menu can be used over a blocked feed`() {
        val walk = Walk(SocialApp.REDDIT, reddit(), Section.REDDIT_HOME)
        assertEquals(listOf(row(390, 2200)), walk.covers())
        walk.show(reddit(drawer = true), millis = 1_500)
        assertEquals("open", emptyList<Bounds>(), walk.covers())
        walk.show(reddit())
        assertEquals("closed again", listOf(row(390, 2200)), walk.covers())
        assertEquals("nothing is pressed", emptyList<String>(), walk.h.phone.log)
    }

    // Pinterest

    private val buttons = listOf(Bounds(282, 2075, 439, 2232), Bounds(461, 2075, 618, 2232), Bounds(640, 2075, 797, 2232))

    private fun pinterest(open: Int, vararg page: ScreenNode) = box(null, window, *page,
        box("bottom_nav_bar", row(2075, 2274), *listOf("bottom_nav_home_icon", "menu_search", "profile_menu_view").mapIndexed { i, id ->
            box(id, buttons[i], selected = i == open, clickable = true)
        }.toTypedArray()))

    private val pins = pinterest(0, box("home_feed_greeting_header_view", row(128, 254)),
        box("home_feed_container", row(254, 2274), box("recycler_adapter_view", row(254, 2274), scrollable = true)))

    @Test fun `Pinterest's feed is empty, and an opened pin is left alone`() {
        val walk = Walk(SocialApp.PINTEREST, pins, Section.PINTEREST_HOME)
        val before = listOf(row(254, 2075))
        assertEquals(before, walk.covers())
        walk.show(pins, millis = 20_000)
        assertEquals("while nothing changes", before, walk.covers())
        walk.show(pinterest(0, box("closeup_back_button", Bounds(0, 128, 144, 254), clickable = true), box(null, row(254, 2274), scrollable = true)))
        assertEquals("a pin", emptyList<Bounds>(), walk.covers())
    }
}
