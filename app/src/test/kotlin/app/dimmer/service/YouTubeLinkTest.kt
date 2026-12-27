package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Short that a link in another app opened. Pages as in [ReplayTest], from tolerance and Break. What YouTube does after Back is assumed. */
class YouTubeLinkTest {
    private fun box(id: String?, area: Bounds, vararg children: ScreenNode, label: String? = null, clickable: Boolean = false, selected: Boolean = false, scrollable: Boolean = false) =
        ScreenNode(id, "android.widget.Button", label, area, selected = selected, scrollable = scrollable, clickable = clickable, children = children.toList())
    private fun row(id: String?, top: Int, bottom: Int, vararg children: ScreenNode, scrollable: Boolean = false) =
        box(id, Bounds(0, top, 1080, bottom), *children, scrollable = scrollable)
    private fun page(vararg parts: ScreenNode) = row(null, 0, 2400, *parts, row("pivot_bar", 2082, 2214, row(null, 2082, 2214,
        *listOf("Home", "Shorts", "Create", "You").mapIndexed { i, name ->
            box(null, Bounds(i * 270, 2082, i * 270 + 270, 2214), label = name, clickable = true, selected = i == 0)
        }.toTypedArray())))

    private val short = page(row("toolbar_container", 0, 215), row("reel_recycler", 0, 2082, row("reel_player_page_container", 0, 2082), scrollable = true))
    private fun home(vararg more: ScreenNode) = page(
        row("toolbar_container", 0, 215, box("youtube_logo", Bounds(0, 80, 360, 215))),
        row("tabs_bar", 215, 347, row(null, 215, 347,
            box("tabs_bar_text_tab_view", Bounds(44, 215, 176, 347), label = "Home", clickable = true, selected = true),
            box("tabs_bar_text_tab_view", Bounds(176, 215, 354, 347), label = "Subs", clickable = true))),
        row("results", 347, 2214, scrollable = true), *more)

    private fun open(settings: AppSettings, first: ScreenNode) = Harness(AppSettings(), mapOf(SocialApp.YOUTUBE to settings)).start().apply {
        phone.windowClass = null
        phone.shape = first
        windows(app(YOUTUBE))
    }

    /** What is pressed after the first page of a visit that began in [from]. Home leads to YouTube's Home, and Back to that app. */
    private fun pressedFrom(from: String, first: ScreenNode = short, afterHome: ScreenNode = home(), backWorks: Boolean = true, taps: Boolean = false, readTakes: Long = 0, earlier: ScreenNode? = null, nameless: Boolean = false): List<String> {
        val h = Harness(AppSettings(), mapOf(SocialApp.YOUTUBE to blocked(Section.YOUTUBE_SHORTS))).start()
        val done = mutableListOf<String>()
        h.phone.windowClass = null
        // YouTube was used before, and is still open on that page.
        if (earlier != null) { h.phone.shape = earlier; h.windows(app(YOUTUBE)); h.play(5_000, packageName = YOUTUBE) }
        h.phone.onTap = { done += "Home"; h.phone.shape = afterHome; h.session.onContent(YOUTUBE) }
        h.phone.onBack = { done += "Back"; if (backWorks) h.windows(app(from)) }
        h.phone.onHome = { done += "phone's Home" }
        h.windows(app(from)); h.pass(2_000)
        h.phone.shape = first
        h.phone.readTakes = readTakes
        if (nameless) { h.windows(app(YOUTUBE).copy(packageName = null, layer = 5, unnamed = true), app(from, focused = false)); h.pass(100) }
        h.windows(app(YOUTUBE))
        if (taps) { h.pass(100); h.session.onTap(YOUTUBE) { null } }
        h.play(8_000, packageName = YOUTUBE)
        return done
    }

    /** Back alone can leave the Short playing in a small window, so Home comes first. */
    @Test fun `a Short opened by a link in another app leads back to that app`() =
        assertEquals(listOf("Home", "Back"), pressedFrom(CHROME))

    @Test fun `also when YouTube's window has no name at first`() {
        assertEquals(listOf("Home", "Back"), pressedFrom(CHROME, nameless = true))
        assertEquals(listOf("Home"), pressedFrom(LAUNCHER, nameless = true))
    }

    @Test fun `a video that a link in another controlled app opens isn't covered like the Home that was left`() {
        val h = open(blocked(Section.YOUTUBE_HOME), home())
        h.play(6_000, packageName = YOUTUBE)
        assertEquals(setOf(Section.YOUTUBE_HOME), h.cover.sections)
        h.windows(app(LAUNCHER)); h.pass(20_000)
        h.phone.shape = row(null, 0, 2400)
        h.windows(app(INSTAGRAM)); h.play(6_000)
        h.cover.log.clear()
        h.phone.shape = video
        h.windows(app(YOUTUBE)); h.play(5_000, packageName = YOUTUBE)
        assertEquals(emptyList<Any>(), h.cover.log)
    }

    @Test fun `a Back that does nothing isn't tried again`() =
        assertEquals(listOf("Home", "Back"), pressedFrom(CHROME, backWorks = false))

    @Test fun `once the user has pressed something there is no Back`() {
        // The tap comes while the Short is being read for the first time.
        assertEquals(listOf("Home"), pressedFrom(CHROME, taps = true, readTakes = 300))
        assertEquals(listOf("Home", "Back"), pressedFrom(CHROME, readTakes = 300))
    }

    @Test fun `YouTube opened from the home screen on a Short stays open`() =
        assertEquals(listOf("Home"), pressedFrom(LAUNCHER))

    private val video = row(null, 0, 2400, row("watch_player", 80, 690), row("watch_list", 690, 2400, scrollable = true))

    @Test fun `a video opened by a link is left alone`() {
        assertEquals(emptyList<String>(), pressedFrom(CHROME, first = video))
        assertEquals("nor Home", emptyList<String>(), pressedFrom(CHROME, first = home()))
    }

    @Test fun `with a video open in YouTube the link still leads back to its app`() =
        assertEquals(listOf("Home", "Back"), pressedFrom(CHROME, earlier = video))

    /** Nobody knows what Back does then. It could open the video. */
    @Test fun `with that video in the small player YouTube's Home stays open`() {
        val small = home(box("watch_player", Bounds(540, 1770, 1060, 2062)))
        assertEquals(listOf("Home"), pressedFrom(CHROME, earlier = video, afterHome = small))
    }

    @Test fun `coming back to a video or to Home without a link presses nothing`() {
        for (page in listOf(video, home())) for (from in listOf(CHROME, LAUNCHER)) {
            assertEquals(from, emptyList<String>(), pressedFrom(from, first = page, earlier = page))
        }
    }

    @Test fun `coming back to a Short that YouTube was left on stays in YouTube`() {
        val h = open(blocked(Section.YOUTUBE_SHORTS), short)
        h.play(600, packageName = YOUTUBE)
        h.windows(app(CHROME)); h.pass(2_000)
        val before = h.phone.backs
        h.phone.onTap = { h.phone.shape = home(); h.session.onContent(YOUTUBE) }
        h.windows(app(YOUTUBE)); h.play(8_000, packageName = YOUTUBE)
        assertEquals(before, h.phone.backs)
    }

    @Test fun `without YouTube's Home in sight there is no Back`() =
        assertEquals(listOf("Home"), pressedFrom(CHROME, afterHome = page(row("toolbar_container", 0, 215), row("results", 215, 2082, scrollable = true))))

    @Test fun `a Short opened from YouTube's Home after coming from another app stays in YouTube`() {
        val h = open(blocked(Section.YOUTUBE_SHORTS), home())
        h.windows(app(CHROME)); h.pass(2_000)
        h.windows(app(YOUTUBE)); h.play(3_000, packageName = YOUTUBE)
        h.phone.onTap = { h.phone.shape = home(); h.session.onContent(YOUTUBE) }
        h.phone.shape = short
        h.play(8_000, packageName = YOUTUBE)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs)
    }
}
