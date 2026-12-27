package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_STORIES
import app.dimmer.core.model.Section.YOUTUBE_SHORTS
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user comes back to an app whose window was only out of sight. What was empty in it is empty from the start. */
class ReturnTest {
    private val feed = setOf(INSTAGRAM_FEED)
    private val nameless = app(INSTAGRAM, id = 77).copy(packageName = null, layer = 5, unnamed = true)

    /** On the empty feed, and then on the phone's home screen. */
    private fun left(millis: Long = 20_000): Harness = Harness(blocked(INSTAGRAM_FEED), mapOf(SocialApp.YOUTUBE to blocked(YOUTUBE_SHORTS))).apply {
        phone.sections = listOf(FEED)
        start(); open(); play(6_000)
        assertEquals(feed, cover.sections)
        windows(app(LAUNCHER)); pass(millis)
        assertTrue(cover.areas.isEmpty())
        cover.log.clear()
    }

    /** Without the moment that a read takes. Android numbers a window anew each time it was out of sight. */
    private fun Harness.back(vararg windows: WindowFacts = arrayOf(app(INSTAGRAM, id = 77))) {
        phone.windows = windows.toList()
        session.onWindows()
    }

    @Test fun `the feed is empty before it has been read, and stays so`() {
        for (millis in listOf(300L, 20_000L, 9 * MINUTE)) {
            val h = left(millis)
            h.back()
            assertEquals("after $millis ms", feed, h.cover.sections)
            h.play(5_000); h.pass(20_000)
            assertEquals("after $millis ms: ${h.cover.log}", listOf(feed), h.cover.log)
        }
    }

    @Test fun `also on a slow phone`() {
        for (takes in listOf(200L, 600L, 1_200L)) {
            val h = left()
            h.phone.readTakes = takes
            h.back()
            h.play(8_000)
            assertEquals("reads of $takes ms: ${h.cover.log}", listOf(feed), h.cover.log)
        }
    }

    @Test fun `and after leaving over the list of open apps`() {
        val h = Harness(blocked(INSTAGRAM_FEED)).apply { phone.sections = listOf(FEED); start(); open(); play(6_000) }
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(300)
        h.windows(app(LAUNCHER)); h.pass(5_000)
        h.back()
        assertEquals(feed, h.cover.sections)
    }

    /** The empty feed with a video under the cover, which is read only every 2 s, left [after] ms later. */
    private fun leftVideo(after: Long, last: Harness.() -> Unit = {}): Harness = Harness(blocked(INSTAGRAM_FEED)).apply {
        val video = Bounds(0, 700, 1080, 1700)
        phone.sections = listOf(FEED)
        start(); open()
        repeat(120) { session.onContent(INSTAGRAM) { video }; pass(100) }
        repeat((after / 100).toInt()) { session.onContent(INSTAGRAM) { video }; pass(100) }
        last()
        windows(app(LAUNCHER)); letReaderGo(); pass(5_000)
        assertTrue(cover.areas.isEmpty())
        cover.log.clear()
    }

    @Test fun `also with a video under the cover, whenever it is left`() {
        val open = (0L..2_000L step 100).filter { after -> leftVideo(after).run { back(); cover.sections != feed } }
        assertEquals("left that many ms later", emptyList<Long>(), open)
    }

    @Test fun `and a chat goes with the first read there too`() {
        for (after in 0L..2_000L step 100) {
            val h = leftVideo(after)
            h.phone.sections = emptyList()
            h.back(); h.pass(110)
            assertTrue("left $after ms later", h.cover.areas.isEmpty())
        }
    }

    @Test fun `nothing is empty at first when another page may have opened over the video`() {
        // Right after a read it still counts, as on every page.
        val ways = mapOf<String, Harness.() -> Unit>(
            "the page changed" to { phone.readable = false; session.onContent(INSTAGRAM) { SCREEN }; pass(600) },
            "the app hasn't said where" to { holdReader(); session.onContent(INSTAGRAM) { SCREEN }; pass(600) },
        )
        for ((what, last) in ways) {
            val h = leftVideo(0, last)
            h.phone.readable = true
            h.back()
            assertTrue(what, h.cover.areas.isEmpty())
        }
    }

    @Test fun `when a chat is open instead, it goes with the first read`() {
        val h = left()
        h.phone.sections = emptyList()
        h.back()
        h.pass(110)
        assertTrue(h.cover.areas.isEmpty())
        h.play(5_000)
        assertTrue("${h.cover.log}", h.cover.log.size <= 2)
    }

    private fun screen(vararg parts: ScreenNode) = ScreenNode(bounds = SCREEN, children = parts.toList())
    private val list = ScreenNode("feed", bounds = Bounds(0, 200, 1080, 2200))
    private fun tab(left: Int, selected: Boolean = true) = ScreenNode("tab_icon", bounds = Bounds(left, 2211, left + 216, 2337), selected = selected)
    private val whole = screen(list, tab(0), tab(216, selected = false))

    /** Back in the app after its feed was left, with [first] and nothing blocked on it. */
    private fun backOn(first: ScreenNode, readTakes: Long = 0) = Harness(blocked(INSTAGRAM_FEED)).apply {
        phone.screen = whole; phone.sections = listOf(FEED)
        start(); open(); play(6_000)
        windows(app(LAUNCHER)); pass(5_000)
        cover.log.clear()
        phone.readTakes = readTakes
        phone.screen = first; phone.sections = emptyList()
        back()
    }

    @Test fun `it stays empty while the app shows its page in pieces`() {
        val pieces = mapOf("nothing" to screen(), "the tabs" to screen(tab(0), tab(216, selected = false)), "the list" to screen(list), "a tab that isn't open yet" to screen(tab(0, selected = false)))
        for ((what, first) in pieces) for (takes in listOf(0L, 250L)) {
            val h = backOn(first, takes)
            h.play(600)
            h.phone.screen = whole; h.phone.sections = listOf(FEED)
            h.play(5_000)
            assertEquals("$what, reads of $takes ms", listOf(feed), h.cover.log)
        }
    }

    @Test fun `but not for longer than a second and a half`() {
        val h = backOn(screen(list))
        h.play(1_600)
        assertTrue(h.cover.areas.isEmpty())
        h.play(5_000)
        assertEquals(listOf(feed, emptySet()), h.cover.log)
    }

    @Test fun `another page is free with the first read that shows it, also a page with little on it`() {
        val pages = mapOf(
            "an element of its own" to screen(ScreenNode("messages", bounds = VIDEO)),
            "a field to write in" to screen(ScreenNode(className = "android.widget.EditText", bounds = Bounds(0, 2200, 1080, 2337))),
            "another tab" to screen(list, tab(0, selected = false), tab(216)),
            "no names at all" to pageWith(),
        )
        for ((what, page) in pages) for (takes in listOf(0L, 250L, 700L)) {
            val h = backOn(page, takes)
            h.play(takes + 60, step = 10)
            assertTrue("$what, reads of $takes ms: ${h.cover.log}", h.cover.areas.isEmpty())
            h.play(5_000)
            assertTrue("$what, reads of $takes ms: ${h.cover.log}", h.cover.log.size <= 2)
        }
    }

    @Test fun `without a read it goes after a second and a half`() {
        val h = left()
        h.phone.readable = false
        h.back(); h.pass(1_600)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a chat in an app that hangs is empty for a second and a half at most`() {
        for (takes in listOf(1_600L, 2_500L, 4_900L)) {
            val h = left()
            h.phone.sections = emptyList()
            h.phone.readTakes = takes
            h.back(); h.pass(700)
            // The window settles, which counts as another opening.
            h.phone.windows = listOf(app(INSTAGRAM, SCREEN.copy(bottom = 2_399), id = 77)); h.session.onWindows(fresh = true)
            h.pass(850)
            assertTrue("reads of $takes ms", h.cover.areas.isEmpty())
            h.play(8_000)
            assertEquals("reads of $takes ms", listOf(feed, emptySet()), h.cover.log)
        }
    }

    @Test fun `when Dimmer itself was held up it goes before anything else`() {
        val first = listOf<Harness.() -> Unit>({}, { session.onWindows(fresh = true) }, { session.onContent(INSTAGRAM) }, { session.onClockOrCallChanged() })
        for (act in first) {
            val h = left()
            h.phone.sections = emptyList()
            h.phone.readTakes = 2_000
            h.back()
            h.mainBusyUntil = h.now() + 3_000
            h.pass(2_999); act(h); h.pass(20)
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `the row above the feed stays free as it was`() {
        val list = Bounds(0, 200, 1080, 2200)
        val h = Harness(blocked(INSTAGRAM_FEED)).apply {
            phone.sections = listOf(FEED.copy(region = list.copy(top = 500), whole = list, spares = INSTAGRAM_STORIES))
            start(); open(); play(6_000)
        }
        val before = h.cover.areas.map { it.region }
        assertEquals(listOf(500), before.map { it.top })
        h.windows(app(LAUNCHER)); h.pass(5_000)
        h.back()
        assertEquals(before, h.cover.areas.map { it.region })
    }

    @Test fun `and when the window has no name at first`() {
        val h = left()
        h.windows(nameless, app(LAUNCHER, focused = false)); h.pass(400)
        h.back()
        assertEquals(feed, h.cover.sections)
    }

    /** As on the virtual phone: the window is first behind the system, then nothing is known for a moment. */
    @Test fun `and after leaving in steps`() {
        val h = Harness(blocked(INSTAGRAM_FEED)).apply { phone.sections = listOf(FEED); start(); open(); play(6_000) }
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(100)
        h.windows(); h.pass(100)
        h.windows(app(LAUNCHER)); h.pass(5_000)
        h.back()
        assertEquals(feed, h.cover.sections)
    }

    /** The home screen was in front before YouTube, but it is YouTube that opens the chat. */
    @Test fun `a chat that a link in another controlled app opens is never covered`() {
        for (nameless in listOf(false, true)) {
            val h = left()
            h.phone.sections = emptyList()
            h.windows(app(YOUTUBE)); h.play(6_000, packageName = YOUTUBE)
            if (nameless) { h.windows(this.nameless, app(YOUTUBE, focused = false)); h.pass(100) }
            h.back(); h.play(5_000)
            assertEquals("nameless at first: $nameless", emptyList<Any>(), h.cover.log)
        }
    }

    @Test fun `from the home screen the feed is empty at once, also with another controlled app in between`() {
        val h = left()
        h.phone.sections = emptyList()
        h.windows(app(YOUTUBE)); h.play(6_000, packageName = YOUTUBE)
        h.windows(app(LAUNCHER)); h.pass(3_000)
        h.phone.sections = listOf(FEED)
        h.back()
        assertEquals(feed, h.cover.sections)
    }

    /** Each may have opened another page: a link, a message, or the app that has started again. */
    @Test fun `nothing is empty before the first read when it isn't surely the same page`() {
        fun check(what: String, h: Harness, vararg windows: WindowFacts) {
            if (windows.isEmpty()) h.back() else h.back(*windows)
            assertTrue(what, h.cover.areas.isEmpty())
            h.pass(200)
            assertEquals("$what, once read", feed, h.cover.sections)
        }
        check("from another app", left().apply { windows(app(CHROME)); pass(3_000) })
        check("from a notification", left().apply { windows(shade(), app(LAUNCHER, focused = false)); pass(1_000) })
        val banner = WindowFacts(903, WindowKind.SYSTEM, null, Bounds(30, 80, 1050, 290), 90)
        check("from a banner that is still there", left().apply { windows(banner, app(LAUNCHER)); pass(4_000); }, app(INSTAGRAM), banner)
        check("from a banner that has just gone", left().apply { windows(banner, app(LAUNCHER)); pass(4_000) })
        check("just after the shade closed", left().apply { windows(shade(), app(LAUNCHER, focused = false)); pass(1_000); windows(app(LAUNCHER)); pass(300) })
        check("a slow app from a notification", left().apply { windows(shade(), app(LAUNCHER, focused = false)); pass(1_000); windows(app(LAUNCHER)); pass(3_000) })
        check("a slow app from the lock screen", left().apply { phone.usable = false; session.onWindows(); pass(3_000); phone.usable = true; windows(nameless); pass(6_000) })
        check("from the lock screen", left().apply { phone.usable = false; session.onWindows(); pass(3_000); phone.usable = true })
        check("after a long time", left(11 * MINUTE))
        check("turned meanwhile", left().apply { session.onScreenChanged(); pass(3_000) })
        check("a window of another size", left(), app(INSTAGRAM, SCREEN.copy(bottom = 1_200)))
    }

    @Test fun `some time after the shade the home screen counts again`() {
        val h = left()
        h.windows(shade(), app(LAUNCHER, focused = false)); h.pass(1_000)
        h.windows(app(LAUNCHER)); h.pass(6_000)
        h.back()
        assertEquals(feed, h.cover.sections)
    }

    @Test fun `it isn't empty when it is allowed by then`() {
        val h = left()
        h.change { AppSettings() }
        h.back()
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `what wasn't covered when the app was left isn't covered at first`() {
        val h = Harness(blocked(INSTAGRAM_FEED)).apply { phone.sections = listOf(FEED); start(); open(); play(6_000) }
        h.show(); h.play(3_000)
        assertTrue(h.cover.areas.isEmpty())
        h.windows(app(LAUNCHER)); h.pass(5_000)
        h.back()
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a slow app may open what was pressed only after it was left`() {
        for ((wait, before) in listOf(300L to emptySet(), 1_500L to emptySet(), 6_000L to feed)) {
            val h = Harness(blocked(INSTAGRAM_FEED)).apply { phone.sections = listOf(FEED); start(); open(); play(6_000) }
            h.session.onTap(INSTAGRAM) { null }
            h.play(wait)
            assertEquals(feed, h.cover.sections)
            h.windows(app(LAUNCHER)); h.pass(5_000)
            h.back()
            assertEquals("left $wait ms after the tap", before, h.cover.sections)
        }
    }

    @Test fun `nothing is pressed because of what was there before`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.pass(8_000)
        h.phone.showsLeaving = false
        h.show(REELS_WITH_HOME); h.play(1_500)
        h.windows(app(LAUNCHER)); h.pass(5_000)
        h.phone.sections = emptyList()
        h.phone.log.clear()
        h.back()
        h.pass(5_000)
        assertEquals(emptyList<String>(), h.phone.log.filter { it in listOf("tap", "back", "home") })
        assertTrue(h.cover.areas.isEmpty())
    }

    /** Every app, on phones that take [read] ms for a page. */
    private fun everyApp(check: (sim: Sim, what: String) -> Unit) {
        for (model in Model.entries) for (read in listOf(60L, 250L, 600L)) {
            // Snapchat opens with its camera.
            val home = model.sections[Kind.HOME]?.takeIf { model != Model.SNAPCHAT } ?: continue
            val sim = Sim(listOf(model), mapOf(model.app to blocked(home)), read).start()
            sim.open(0); sim.pass(8_000)
            sim.goHome(); sim.pass(5_000)
            sim.bareFor.clear(); sim.leftFor.clear()
            try { check(sim, "${model.name}, reads of $read ms") } finally { sim.stop() }
        }
    }

    /** Slower ones were last read too long ago while a video plays, so there one or two reads decide as always. */
    @Test fun `in every app the feed is only open until Android reports the window`() = everyApp { sim, what ->
        repeat(3) {
            sim.open(0); sim.pass(6_000)
            sim.goHome(); sim.pass(5_000)
        }
        assertTrue("$what: ${sim.bareFor}" + sim.trace.joinToString("\n", "\n"), sim.bareFor.isNotEmpty() && sim.bareFor.all { it <= if (sim.readMillis < 100) 100 else 2 * sim.readMillis + 100 })
    }

    @Test fun `in every app a tab that was opened right before leaving is never empty`() {
        for (model in Model.entries) for (read in listOf(60L, 250L, 600L)) for (gap in listOf(25L, 50L, 100L, 200L, 400L, 800L)) {
            val home = model.sections[Kind.HOME] ?: continue
            if (Kind.INBOX !in model.tabs || Kind.INBOX in model.sections) continue
            val sim = Sim(listOf(model), mapOf(model.app to blocked(home)), read).apply { videoEvery = null }.start()
            sim.open(0); sim.pass(8_000)
            sim.tapTab(Kind.INBOX); sim.pass(gap)
            sim.goHome(); sim.pass(5_000)
            sim.leftFor.clear()
            sim.open(0); sim.pass(6_000)
            sim.stop()
            val wrong = sim.leftFor["not there"].orEmpty()
            assertTrue("${model.name}, left after $gap ms, reads of $read ms: $wrong" + sim.trace.joinToString("\n", "\n"), wrong.isEmpty())
        }
    }

    @Test fun `in every app the feed stays empty while its page is only partly there`() = everyApp { sim, what ->
        val open = mutableListOf<String>()
        val parts = sim.apps[0].root.all().filter { it.id != null }.map { it.key }.distinct().toList()
        for (part in parts) {
            sim.draw = { Drawing(late = { all -> all.filterTo(mutableSetOf()) { it == part } }, lateFor = 400) }
            sim.open(0)
            var covered = false
            repeat(200) {
                sim.pass(10)
                val now = sim.cover.areas.any { it.region.height > 1_000 }
                if (covered && !now) open += "$part after ${it * 10} ms"
                covered = now
            }
            sim.draw = { Drawing() }
            sim.pass(4_000)
            sim.goHome(); sim.pass(5_000)
        }
        assertTrue("$what: $open", open.isEmpty())
    }

    /** Without a sign of what opened it, such as a shortcut on the home screen. */
    @Test fun `in every app a chat that opened meanwhile is empty for one read at most`() = everyApp { sim, what ->
        if (sim.apps[0].model.opens.values.none { Kind.CHAT in it }) return@everyApp
        sim.open(0, Kind.CHAT); sim.pass(6_000)
        val wrong = sim.leftFor["not there"].orEmpty()
        assertTrue("$what: $wrong" + sim.trace.joinToString("\n", "\n"), wrong.all { it <= sim.readMillis + 100 })
        assertEquals(what, 0, sim.backs + sim.homes + sim.taps)
    }
}
