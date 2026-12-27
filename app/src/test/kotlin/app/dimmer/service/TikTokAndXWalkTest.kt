package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Like [ReplayTest], with the shipped rules on hand-made pages with the names and places of public captures. */
class TikTokAndXWalkTest {
    private fun box(id: String?, area: Bounds, vararg children: ScreenNode, type: String = "android.widget.FrameLayout", selected: Boolean = false, clickable: Boolean = false, scrollable: Boolean = false) =
        ScreenNode(viewId = id, className = type, bounds = area, selected = selected, clickable = clickable, scrollable = scrollable, children = children.toList())
    private fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)

    private fun start(app: SocialApp, name: String, page: ScreenNode, vararg sections: Section) =
        Harness(AppSettings(), mapOf(app to blocked(*sections))).start().apply {
            phone.windowClass = null
            phone.shape = page
            windows(app(name)); play(6_000, packageName = name)
        }
    private fun Harness.open(name: String, page: ScreenNode, millis: Long) {
        phone.shape = page
        session.onContent(name); play(millis, packageName = name)
    }

    // TikTok: SingleD, 47.7.3.

    private val tiktok = "com.zhiliaoapp.musically"
    private val linear = "android.widget.LinearLayout"
    private val image = "android.widget.ImageView"
    private val text = "android.widget.TextView"
    private val player = box("view_pager_layout_wrapper", row(0, 2208), box("view_rootview", row(0, 2208), box("player_view", row(96, 2208), box("wpc", row(96, 2016), type = "android.view.View"))))
    private fun tabs(on: Int) = box("ok6", row(2208, 2337), *Array(5) { box(null, Bounds(it * 216, 2208, it * 216 + 216, 2337), clickable = true, selected = it == on) }, type = linear)
    private val feed = box(null, SCREEN, box("onj", row(0, 2337), player, box(null, Bounds(147, 132, 933, 284), type = "android.widget.HorizontalScrollView"), tabs(0), type = "android.widget.TabHost"))
    private val inbox = box(null, SCREEN, box("onj", row(0, 2337), box("l7b", row(248, 2208), type = "androidx.recyclerview.widget.RecyclerView", scrollable = true), tabs(3), type = "android.widget.TabHost"))
    private val chat = box(null, SCREEN, box("chat_list", row(248, 2100), type = "androidx.recyclerview.widget.RecyclerView", scrollable = true), box(null, row(2150, 2300), type = "android.widget.EditText"))
    private val sentVideo = box(null, SCREEN, player, box("j3q", row(91, 245),
        box("oyw", Bounds(0, 135, 110, 201), type = image, clickable = true),
        box("j3k", Bounds(143, 91, 816, 245), box("j3i", Bounds(154, 124, 242, 212), type = image), box(null, Bounds(242, 117, 816, 219), box("j3l", Bounds(267, 117, 447, 172), type = text), type = linear), type = linear, clickable = true),
        box("mjh", Bounds(934, 100, 1071, 237), type = image, clickable = true), type = "android.view.ViewGroup"))

    @Test fun `TikTok, a video from a chat leads back to the chat, and the feed is still only covered`() {
        val h = start(SocialApp.TIKTOK, tiktok, feed, Section.TIKTOK_FEED)
        assertEquals(listOf(row(284, 2208)), h.cover.areas.map { it.region })
        assertEquals(0, h.phone.backs)
        h.open(tiktok, inbox, 2_000)
        h.open(tiktok, chat, 2_000)
        repeat(3) {
            h.phone.onBack = { h.phone.shape = chat; h.session.onContent(tiktok) }
            h.phone.log.clear()
            h.cover.log.clear()
            val opened = h.now()
            h.open(tiktok, sentVideo, 3_000)
            assertEquals("once, to the chat", listOf("back"), h.phone.log)
            assertEquals("empty until the chat is back", listOf(setOf(Section.TIKTOK_FEED), emptySet()), h.cover.log)
            assertTrue("${h.now() - opened}", h.phone.shape === chat)
        }
        h.open(tiktok, inbox, 2_000)
        h.phone.log.clear()
        h.open(tiktok, feed, 3_000)
        assertEquals(listOf(row(284, 2208)), h.cover.areas.map { it.region })
        assertEquals(emptyList<String>(), h.phone.log)
    }

    /** The pages someone opened, one on the other. Back closes the top one after [closesAfter]. */
    private inner class Way(readTakes: Long) {
        val h = start(SocialApp.TIKTOK, tiktok, inbox, Section.TIKTOK_FEED)
        val pages = mutableListOf(inbox)
        private var closeAt: Long? = null
        val presses get() = h.phone.log.filter { it == "back" || it == "home" || it == "tap" }
        init { h.phone.readTakes = readTakes }

        fun open(page: ScreenNode, millis: Long, closesAfter: Long? = 0L) {
            h.phone.onBack = { if (closesAfter != null) closeAt = h.now() + closesAfter }
            pages += page
            show()
            repeat((millis / 50).toInt()) {
                if (closeAt?.let { h.now() >= it } == true) { closeAt = null; pages.removeAt(pages.lastIndex); if (pages.isNotEmpty()) show() }
                h.play(50, packageName = tiktok)
            }
        }
        private fun show() { h.phone.shape = pages.last(); h.session.onContent(tiktok) }
    }

    /** The owner: back to the chat, never Home, never out of the app. */
    @Test fun `TikTok, every sent video leads back to its chat with one Back, also on a slow phone`() {
        for (readTakes in listOf(0L, 250L, 700L)) for (closesAfter in listOf(0L, 300L, 700L)) {
            val way = Way(readTakes)
            way.open(chat, 6_000)
            for (video in 1..3) {
                way.open(sentVideo, if (video == 2) 4_000 else 15_000, closesAfter)
                val where = "video $video, reads of $readTakes ms, closed after $closesAfter ms"
                assertEquals(where, listOf(inbox, chat), way.pages)
                assertEquals(where, List(video) { "back" }, way.presses)
            }
        }
    }

    /** A photo post has the same names and the same header: taktik-bot, tt4703_fr_caption_photo_post_link. */
    @Test fun `TikTok, a sent photo stays open and nothing is drawn over it`() {
        val pictures = box("r9r", row(96, 2208), box("wu8", row(96, 2208), type = image), type = "android.view.ViewGroup")
        val sentPhoto = box(null, SCREEN, box("view_pager_layout_wrapper", row(0, 2208), box("view_rootview", row(0, 2208), box("player_view", row(96, 2208), pictures))), sentVideo.children[1])
        for (readTakes in listOf(0L, 700L)) {
            val way = Way(readTakes)
            way.open(chat, 6_000)
            way.open(sentPhoto, 30_000)
            assertEquals(listOf(inbox, chat, sentPhoto), way.pages)
            assertEquals(emptyList<String>(), way.presses)
            assertEquals(emptyList<Bounds>(), way.h.cover.areas.map { it.region })
        }
    }

    @Test fun `TikTok, a sent video that Back doesn't close never leads out of the app`() {
        val way = Way(readTakes = 0)
        way.open(chat, 6_000)
        way.open(sentVideo, 60_000, closesAfter = null)
        assertEquals(listOf("back"), way.presses)
        assertEquals("nothing of it may be seen meanwhile", 1, way.h.cover.areas.size)
    }

    // X: TimeHUD, 12.33.1, and tolerance's feed without its bars.

    private val x = "com.twitter.android"
    private val view = "android.view.View"
    private fun xHome(bars: Boolean, shade: Boolean = false) = box(null, SCREEN, box(null, SCREEN,
        box("MainLanding", SCREEN, box("scaffold_home_tabbed", SCREEN, box(null, SCREEN, type = view, scrollable = true),
            *listOfNotNull(box("home_navigation_bar_title", Bounds(304, 103, 778, 261), type = view).takeIf { bars }).toTypedArray(), type = view),
            *listOfNotNull(
                box(null, row(2200, 2358), *Array(5) { box(null, Bounds(it * 220, 2200, it * 220 + 198, 2358), type = view, selected = it == 0, clickable = it != 0) }, type = view).takeIf { bars },
                box(null, SCREEN, type = view, clickable = true).takeIf { shade },
            ).toTypedArray(), type = view), type = "androidx.compose.ui.platform.ComposeView"))

    private fun Harness.goneAfter(page: ScreenNode): Long {
        phone.shape = page
        val since = now()
        session.onContent(x)
        while (cover.areas.isNotEmpty() && now() - since < 5_000) play(20, packageName = x)
        return now() - since
    }

    @Test fun `X, the patch over the hidden Explore button goes when the bar scrolls away`() {
        val h = start(SocialApp.X, x, xHome(bars = true), Section.X_EXPLORE_BUTTON)
        assertEquals(1, h.cover.areas.size)
        val took = h.goneAfter(xHome(bars = false))
        assertTrue("$took", took <= 400)
    }

    /**
     * A cover stays for 1.2 s after its area was last seen, so that it doesn't flicker. A tap changes that only for a slow
     * page or a known tab, and what opens the menu is neither.
     */
    @Test fun `X, the blank feed makes way for the menu with Profile`() = listOf(true, false).forEach { tapped ->
        val h = start(SocialApp.X, x, xHome(bars = true), Section.X_HOME, Section.X_EXPLORE_BUTTON)
        if (tapped) h.session.onTap(x) { null }
        val took = h.goneAfter(xHome(bars = true, shade = true))
        println("X's menu, tapped $tapped: free after $took ms")
        assertTrue("tapped $tapped: $took", took <= 1_300)
        h.open(x, xHome(bars = true), 1_000)
        assertEquals(setOf(Section.X_HOME, Section.X_EXPLORE_BUTTON), h.cover.sections)
    }
}
