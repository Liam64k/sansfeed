package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** The stories row stays usable above an empty feed. It is in the same list as the posts, so a finger on it can also scroll them. */
class StoriesDragTest {
    private fun box(left: Int, top: Int, right: Int, bottom: Int, vararg children: ScreenNode, id: String? = null, type: String = "android.view.ViewGroup",
        selected: Boolean = false, scrollable: Boolean = false, clickable: Boolean = false) = ScreenNode(viewId = id, className = type,
        bounds = Bounds(left, top, right, bottom), selected = selected, scrollable = scrollable, clickable = clickable, children = children.toList())
    private fun button(left: Int, top: Int, right: Int, bottom: Int) = box(left, top, right, bottom, type = "android.widget.Button", clickable = true)
    private fun list(vararg items: ScreenNode) = box(0, 91, 1080, 2270, *items, id = "list", type = RECYCLER, scrollable = true)

    // SingleD (587) at the top; whitelister (588) for the bars, which leave the tree while the feed is scrolled.
    private val top = box(0, 0, 1080, 2400,
        list(
            box(0, 335, 1080, 335),
            box(0, 335, 1080, 511, button(22, 368, 132, 478), button(165, 376, 926, 471)),
            box(0, 511, 1080, 1151, box(0, 511, 1080, 1145, type = RECYCLER, scrollable = true)),
            box(0, 1151, 1080, 2270, button(0, 1300, 1080, 2000)),
        ),
        box(0, 91, 1080, 212, button(948, 91, 1069, 212), type = "android.widget.FrameLayout"),
        box(0, 212, 1080, 333, *Array(6) { box(it * 180, 212, it * 180 + 180, 333, type = "android.app.ActionBar\$Tab", selected = it == 0, clickable = true) }),
    )
    private val scrolled = box(0, 0, 1080, 2400, list(box(0, 91, 1080, 2270, button(0, 400, 1080, 1500))))

    @Test fun `scrolling the feed by its stories row brings the row back`() {
        val h = Harness(AppSettings(), mapOf(SocialApp.FACEBOOK to blocked(Section.FACEBOOK_FEED))).start()
        fun show(page: ScreenNode) { h.phone.shape = page; h.session.onContent(FACEBOOK) }
        h.phone.windowClass = null
        h.phone.shape = top
        h.phone.onScroll = { show(top) }
        h.windows(app(FACEBOOK))
        h.play(6_000, packageName = FACEBOOK)
        // The cover begins in the empty space under the stories, which end at 1145.
        val belowStories = listOf(Bounds(0, 1145, 1080, 2270))
        assertEquals(belowStories, h.cover.areas.map { it.region })
        repeat(4) {
            show(scrolled)
            h.play(4_000, packageName = FACEBOOK)
            assertEquals("time ${it + 1}", it + 1, h.phone.scrolls.size)
            assertEquals("time ${it + 1}", belowStories, h.cover.areas.map { area -> area.region })
        }
    }

    private companion object {
        const val FACEBOOK = "com.facebook.katana"
        const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
    }
}
