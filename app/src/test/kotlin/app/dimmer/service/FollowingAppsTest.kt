package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Following only in every app that has it, with pages shaped like captures of the real ones and the shipped rules. */
class FollowingAppsTest {
    private fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)
    private fun box(i: Int, top: Int = 2211) = Bounds(i * 216, top, i * 216 + 216, 2337)
    private fun el(
        id: String?, bounds: Bounds, vararg children: ScreenNode, type: String = "android.widget.FrameLayout",
        label: String? = null, selected: Boolean = false, scrollable: Boolean = false, clickable: Boolean = false,
    ) = ScreenNode(id, type, label, bounds, true, selected, scrollable, clickable, children.toList())
    private val linear = "android.widget.LinearLayout"
    private val button = "android.widget.Button"
    private fun page(vararg children: ScreenNode) = el(null, SCREEN, *children)
    private val posts = Array(40) { el(null, Bounds(20, 700 + it * 10, 400, 710 + it * 10)) }

    /** What opens on the followed and on the suggested feed. */
    private class App(val app: SocialApp, val section: Section, val packageName: String, val suggested: ScreenNode, val followed: ScreenNode, val other: ScreenNode)

    private val x: App = run {
        fun main(following: Boolean?) = page(el("MainLanding", SCREEN,
            if (following == null) el("ExploreTabbed", SCREEN, el(null, row(200, 2211), *posts, scrollable = true))
            else el("scaffold_home_tabbed", SCREEN, el(null, SCREEN, *posts, scrollable = true),
                el(null, Bounds(0, 0, 1058, 360), el("home_navigation_bar_title", Bounds(304, 103, 778, 240)), el(null, Bounds(23, 240, 935, 360),
                    el(null, Bounds(46, 240, 336, 360), el(null, Bounds(46, 240, 336, 360), label = "For you"), selected = !following, clickable = following),
                    el(null, Bounds(336, 240, 626, 360), el(null, Bounds(336, 240, 626, 360), label = "Following"), selected = following, clickable = !following), scrollable = true))),
            el(null, row(2211, 2337), *Array(5) { el(null, box(it), selected = it == if (following == null) 1 else 0, clickable = true) })))
        App(SocialApp.X, Section.X_FOR_YOU, "com.twitter.android", main(false), main(true), main(null))
    }

    private val tiktok: App = run {
        fun main(following: Boolean?) = page(el("onj", SCREEN,
            if (following == null) el("l7b", row(248, 2211), *posts, scrollable = true) else el("view_pager_layout_wrapper", row(0, 2211), *posts),
            el(null, Bounds(147, 132, 933, 284), el(null, Bounds(147, 132, 933, 284), *if (following == null) emptyArray() else arrayOf(
                el(null, Bounds(300, 132, 540, 284), label = "Following", selected = following, clickable = true),
                el(null, Bounds(540, 132, 780, 284), label = "For You", selected = !following, clickable = true)), type = linear),
                type = "android.widget.HorizontalScrollView", scrollable = true),
            el(null, row(2211, 2337), *Array(5) { el(null, box(it), selected = it == if (following == null) 3 else 0, clickable = true) }, type = linear),
            type = "android.widget.TabHost"))
        App(SocialApp.TIKTOK, Section.TIKTOK_SUGGESTED, "com.zhiliaoapp.musically", main(false), main(true), main(null))
    }

    private val reddit: App = run {
        val bar = el("bottom_nav", row(2178, 2337), *Array(5) { el(null, box(it, 2178), clickable = true) })
        fun home(following: Boolean) = page(el("home_screen_surface", row(120, 2337), el("feed_lazy_column", row(120, 2337), *posts, scrollable = true)),
            el("home_revamp_m1_app_bar", row(120, 390), el("main_top_app_bar_search", Bounds(180, 126, 900, 270)),
                el("home_tab_home", Bounds(0, 270, 300, 390), clickable = following), el("home_tab_following", Bounds(300, 270, 600, 390), clickable = !following)), bar)
        App(SocialApp.REDDIT, Section.REDDIT_SUGGESTED, "com.reddit.frontpage", home(false), home(true), page(el(null, row(200, 2178), *posts, scrollable = true), bar))
    }

    private val youtube: App = run {
        fun main(tab: Int, chip: Int?) = page(el("results", row(367, 2211), *posts, scrollable = true),
            el("toolbar_container", row(0, 232), el("youtube_logo", Bounds(0, 97, 363, 232))),
            el("tabs_bar", row(232, 367), *if (chip == null) emptyArray() else listOf("Home", "Subs").mapIndexed { i, name ->
                el("tabs_bar_text_tab_view", Bounds(i * 200, 232, i * 200 + 200, 367), type = button, label = name, clickable = true, selected = i == chip)
            }.toTypedArray()),
            el("pivot_bar", row(2211, 2337), el(null, row(2211, 2337), *Array(5) { el(null, box(it), type = button, selected = it == tab, clickable = true) }, type = linear)))
        App(SocialApp.YOUTUBE, Section.YOUTUBE_SUGGESTED, YOUTUBE, main(0, 0), main(0, 1), main(4, null))
    }

    private fun instagram(title: String?, back: Boolean = false, scrolled: Boolean = false): ScreenNode {
        val name = Bounds(300, 150, 780, 260)
        val feed = el("sticky_header_list", row(132, 2211), el("list", row(132, 2211), *posts, scrollable = true))
        if (back) return page(el("layout_listview_parent_container", row(132, 2337), el("list", row(279, 2337), *posts, scrollable = true)),
            el("action_bar_button_back", Bounds(0, 132, 147, 279), clickable = true))
        val head = el("main_feed_action_bar", row(132, 279), el("action_bar_title_view", name, if (title == null) el("title_logo", name) else el("title_text", name, label = title), clickable = true))
        val bar = el("tab_bar", row(2211, 2337), el("feed_tab", box(0), selected = true, clickable = true), el("clips_tab", box(1), clickable = true), el("profile_tab", box(4), clickable = true))
        return if (scrolled) page(feed, bar) else page(feed, head, bar)
    }

    private fun menu(vararg names: String) = el(null, Bounds(300, 200, 780, 200 + names.size * 150), el("context_menu_options_list", Bounds(300, 200, 780, 200 + names.size * 150),
        *names.mapIndexed { i, name -> el("context_menu_item", Bounds(300, 200 + i * 150, 780, 350 + i * 150), type = button, label = name, clickable = true) }.toTypedArray()))

    private fun Harness.show(app: String, page: ScreenNode) { phone.shape = page; session.onContent(app) }

    private fun harness(app: SocialApp, section: Section) =
        Harness(AppSettings(), if (app == SocialApp.INSTAGRAM) emptyMap() else mapOf(app to blocked(section))).apply {
            if (app == SocialApp.INSTAGRAM) change { blocked(section) }
            start()
        }

    @Test fun `apps with a tab open on the followed feed, with the suggested one empty until then`() {
        for (app in listOf(x, tiktok, reddit, youtube)) {
            val h = harness(app.app, app.section)
            var coveredWhenPressed = false
            h.phone.shape = app.suggested
            h.phone.onTap = { coveredWhenPressed = h.cover.areas.isNotEmpty(); h.show(app.packageName, app.followed) }
            h.open(app.packageName); h.play(5_000, packageName = app.packageName)
            assertEquals("${app.app}", 1, h.phone.taps)
            assertTrue("${app.app}", coveredWhenPressed)
            assertEquals("${app.app}", listOf(setOf(app.section), emptySet()), h.cover.log)

            // To another tab and back to the followed feed.
            h.show(app.packageName, app.other); h.play(3_000, packageName = app.packageName)
            h.show(app.packageName, app.followed); h.play(3_000, packageName = app.packageName)
            assertEquals("${app.app}: nothing is touched there", 2, h.cover.log.size)

            // The user goes to the suggested feed, and back.
            h.show(app.packageName, app.suggested); h.play(10_000, packageName = app.packageName)
            assertEquals("${app.app}", setOf(app.section), h.cover.sections)
            h.show(app.packageName, app.followed); h.play(3_000, packageName = app.packageName)
            assertTrue("${app.app}", h.cover.areas.isEmpty())
            assertEquals("${app.app}: pressed once", 1, h.phone.taps)
        }
    }

    @Test fun `an app that ignores the press shows an empty feed, and its tabs stay free`() {
        for (app in listOf(x, tiktok, reddit, youtube)) {
            val h = harness(app.app, app.section)
            h.phone.shape = app.suggested
            h.open(app.packageName); h.play(60_000, packageName = app.packageName)
            assertEquals("${app.app}", 2, h.phone.taps)
            assertEquals("${app.app}: no blinking", listOf(setOf(app.section)), h.cover.log)
            assertTrue("${app.app}: ${h.cover.areas}", h.cover.areas.single().region.let { it.bottom <= 2211 })
        }
    }

    private fun Harness.window(page: ScreenNode, open: Boolean) {
        phone.shape = page
        phone.windowClass = if (open) null else "MainActivity"
        phone.windows = if (open) listOf(app(INSTAGRAM, page.bounds, layer = 2, id = 77), app(INSTAGRAM, focused = false)) else listOf(app(INSTAGRAM))
        session.onWindows()
    }

    @Test fun `Instagram with Following as a page of its own`() {
        val h = harness(SocialApp.INSTAGRAM, Section.INSTAGRAM_SUGGESTED)
        h.phone.shape = instagram(null)
        h.phone.onTap = { if (it.viewId == "context_menu_item") h.window(instagram(null, back = true), false) else h.window(menu("Following", "Favorites"), true) }
        h.open(); h.play(5_000)
        assertEquals(listOf("action_bar_title_view", "context_menu_item"), h.phone.tapsTried.map { it.viewId })
        assertEquals(listOf(setOf(Section.INSTAGRAM_SUGGESTED), emptySet()), h.cover.log)
        h.show(INSTAGRAM, instagram(null)); h.play(10_000)
        assertEquals(setOf(Section.INSTAGRAM_SUGGESTED), h.cover.sections)
        assertEquals(2, h.phone.taps)
    }

    @Test fun `Instagram with Following on Home itself, behind a picker with three rows`() {
        val h = harness(SocialApp.INSTAGRAM, Section.INSTAGRAM_SUGGESTED)
        h.phone.shape = instagram("For you")
        h.phone.onTap = { if (it.viewId == "context_menu_item") h.window(instagram(it.label), false) else h.window(menu("For you", "Following", "Favorites"), true) }
        h.open(); h.play(5_000)
        assertEquals(listOf(null, "Following"), h.phone.tapsTried.map { it.label.takeIf { name -> name != "For you" } })
        assertEquals(listOf(setOf(Section.INSTAGRAM_SUGGESTED), emptySet()), h.cover.log)
        // Down and up again, several times.
        repeat(3) {
            h.show(INSTAGRAM, instagram(null, scrolled = true)); h.play(5_000)
            h.show(INSTAGRAM, instagram("Following")); h.play(2_000)
        }
        h.show(INSTAGRAM, instagram(null, scrolled = true)); h.play(2_000)
        assertEquals("Following is never covered", 2, h.cover.log.size)
        // Home goes back to the suggested one.
        h.show(INSTAGRAM, instagram("For you")); h.play(5_000)
        assertEquals(setOf(Section.INSTAGRAM_SUGGESTED), h.cover.sections)
        h.show(INSTAGRAM, instagram(null, scrolled = true)); h.play(5_000)
        assertEquals("Also when that is scrolled", setOf(Section.INSTAGRAM_SUGGESTED), h.cover.sections)
        assertEquals(2, h.phone.taps)
    }

    @Test fun `Instagram that opens on the followed feed is left alone`() {
        val h = harness(SocialApp.INSTAGRAM, Section.INSTAGRAM_SUGGESTED)
        h.phone.shape = instagram("Gefolgt")
        h.open(); h.play(3_000)
        h.show(INSTAGRAM, instagram(null, scrolled = true)); h.play(20_000)
        assertEquals(0, h.phone.tapsTried.size)
        assertTrue(h.cover.log.isEmpty())
    }
}
