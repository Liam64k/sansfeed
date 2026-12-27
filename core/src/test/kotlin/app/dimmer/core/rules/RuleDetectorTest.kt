package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What each part of the rule format means, then checks that hold for every app. */
class RuleDetectorTest {
    private fun detect(rule: String, screen: ScreenSnapshot, unless: String = "[]", section: String = "instagram_reels"): List<Detection> {
        val json = """{"apps":[{"app":"instagram","unless":$unless,"sections":[
            {"section":"$section","evidence":["test"],"rules":[$rule]}]}]}"""
        return RuleDetector(RuleSet.parse(json)).detect(screen)
    }

    private fun matches(match: String, screen: ScreenSnapshot) = detect("""{"escape":"GO_BACK","all":[$match]}""", screen).isNotEmpty()

    private val list = node(
        "main_list", Bounds(0, 600, 1080, 1800),
        node("first", Bounds(0, 600, 1080, 900), label = "Home, tab 1"),
        node("second", Bounds(0, 900, 540, 1200), selected = true),
        type = RECYCLER, scrollable = true,
    )
    private val sample = screen(INSTAGRAM, list, node("bar", row(1700, 1800)))

    @Test fun `every kind of condition`() {
        val yes = listOf(
            """{"ids":["other","main_list"]}""", """{"idContains":"in_li"}""", """{"className":"$RECYCLER"}""",
            """{"labelPrefixes":["Home"]}""", """{"ids":["second"],"selected":true}""", """{"ids":["first"],"selected":false}""",
            """{"ids":["main_list"],"scrollable":true}""", """{"ids":["second"],"index":1}""", """{"ids":["main_list"],"minChildren":2}""",
            """{"ids":["main_list"],"minWidth":1.0,"minHeight":0.5,"maxHeight":0.5,"minTop":0.25,"maxBottom":0.75}""",
            """{"ids":["second"],"minWidth":0.5,"maxWidth":0.5,"maxLeft":0.0}""",
            """{"ids":["first"],"parent":{"ids":["main_list"]}}""", """{"ids":["first"],"inside":{"className":"$FRAME","minHeight":1.0}}""",
            """{"ids":["main_list"],"has":[{"selected":true},{"ids":["first"]}]}""", """{"ids":["second"],"any":[{"index":5},{"selected":true}]}""",
            """{"ids":["first"],"over":{"ids":["main_list"]}}""", """{"ids":["bar"],"over":{"ids":["main_list"]}}""",
            """{"ids":["bar"],"outside":{"ids":["main_list"]}}""",
            """{"ids":["bar"],"after":{"ids":["main_list"]}}""", """{"ids":["second"],"after":{"ids":["first"]}}""",
        )
        val no = listOf(
            """{"ids":["main"]}""", """{"idContains":"nope"}""", """{"className":"RecyclerView"}""", """{"labelPrefixes":["tab"]}""",
            """{"ids":["first"],"selected":true}""", """{"ids":["first"],"scrollable":true}""", """{"ids":["second"],"index":0}""",
            """{"ids":["main_list"],"minChildren":3}""", """{"ids":["main_list"],"minHeight":0.51}""", """{"ids":["main_list"],"maxHeight":0.49}""",
            """{"ids":["second"],"minWidth":0.51}""", """{"ids":["second"],"maxWidth":0.49}""", """{"ids":["main_list"],"minTop":0.26}""",
            """{"ids":["main_list"],"maxBottom":0.74}""", """{"ids":["first"],"parent":{"className":"$RECYCLER","minHeight":1.0}}""",
            """{"ids":["main_list"],"inside":{"ids":["main_list"]}}""", """{"ids":["first"],"has":[{"selected":true}]}""", """{"ids":["main_list"],"has":[{"selected":true},{"ids":["bar"]}]}""",
            """{"ids":["main_list"],"over":{"ids":["first"]}}""", """{"ids":["bar"],"over":{"ids":["bar"]}}""",
            """{"ids":["second"],"any":[{"index":5},{"scrollable":true}]}""",
            """{"ids":["first"],"outside":{"ids":["main_list"]}}""",
            """{"ids":["main_list"],"after":{"ids":["bar"]}}""", """{"ids":["first"],"after":{"ids":["main_list"]}}""",
            """{"ids":["bar"],"after":{"ids":["bar"]}}""", """{"ids":["bar"],"after":{"ids":["gone"]}}""",
        )
        yes.forEach { assertTrue(it, matches(it, sample)) }
        no.forEach { assertTrue(it, !matches(it, sample)) }
    }

    @Test fun `all of a rule has to match and one rule of a section is enough`() {
        val both = """{"escape":"GO_BACK","all":[{"ids":["first"]},{"ids":["gone"]}]}"""
        val one = """{"escape":"GO_BACK","all":[{"ids":["first"]}]}"""
        assertEquals(0, detect(both, sample).size)
        assertEquals(1, detect("$both,$one,$one", sample).size)
    }

    @Test fun `a page from a chat says so and never names the Home button`() {
        fun found(chat: String, screen: ScreenSnapshot = sample) = RuleDetector(RuleSet.parse(
            """{"apps":[{"app":"instagram","home":{"ids":["home"]},"sections":[{"section":"instagram_reels","evidence":["test"],"fromChat":$chat,
            "rules":[{"escape":"GO_BACK","all":[{"ids":["first"]}],"region":{"of":{"ids":["main_list"]}}}]}]}]}""",
        )).detect(screen).single()
        val withHome = sample.copy(root = node(null, PHONE, sample.root, node("home", Bounds(0, 2200, 216, 2337), clickable = true)))
        assertEquals(true, found("""[{"ids":["gone"]},{"ids":["second"]}]""", withHome).fromChat)
        assertNull(found("""[{"ids":["second"]}]""", withHome).tap)
        assertEquals(false, found("""[{"ids":["gone"]}]""", withHome).fromChat)
        assertEquals("home", found("""[{"ids":["gone"]}]""", withHome).tap?.viewId)
        assertEquals("only what is on screen counts", false, found("[]").fromChat)
    }

    @Test fun `what is covered never comes from a chat, also when the same section can be left`() {
        fun found(covers: String, leaves: String) = RuleDetector(RuleSet.parse(
            """{"apps":[{"app":"instagram","home":{"ids":["home"]},"sections":[{"section":"instagram_reels","evidence":["test"],"fromChat":[{"ids":["second"]}],
            "rules":[{"escape":"COVER","all":[{"ids":["$covers"]}],"region":{"of":{"ids":["main_list"]}}},
            {"escape":"GO_BACK","all":[{"ids":["$leaves"]}],"region":{"of":{"ids":["main_list"]}}}]}]}]}""",
        )).detect(sample.copy(root = node(null, PHONE, sample.root, node("home", Bounds(0, 2200, 216, 2337), clickable = true)))).single()
        val covered = found(covers = "first", leaves = "gone")
        assertEquals(Escape.COVER to false, covered.escape to covered.fromChat)
        val left = found(covers = "gone", leaves = "first")
        assertEquals(Escape.GO_BACK to true, left.escape to left.fromChat)
        assertNull("the chat is behind it, not Home", left.tap)
    }

    @Test fun `unless stops a match and needs a complete screen`() {
        val rule = """{"escape":"GO_BACK","all":[{"ids":["first"]}],"unless":[{"ids":["second"]}]}"""
        val without = screen(INSTAGRAM, list.copy(children = list.children.take(1)))
        assertEquals(0, detect(rule, sample).size)
        assertEquals(1, detect(rule, without).size)
        assertEquals(0, detect(rule, without.copy(complete = false)).size)
        val plain = """{"escape":"GO_BACK","all":[{"ids":["first"]}]}"""
        assertEquals("nothing depends on absence", 1, detect(plain, without.copy(complete = false)).size)
        assertEquals("the app-wide part counts too", 0, detect(plain, without.copy(complete = false), """[{"ids":["second"]}]""").size)
        assertEquals(0, detect(plain, sample, """[{"ids":["second"]}]""").size)
    }

    @Test fun `hidden and off-screen elements don't exist`() {
        assertTrue(!matches("""{"ids":["first"]}""", screen(INSTAGRAM, list.copy(visible = false))))
        assertTrue(!matches("""{"ids":["first"]}""", sample.copy(window = Bounds(0, 1500, 1080, 2400))))
        assertTrue("an empty wrapper can hold real elements", matches("""{"ids":["first"]}""", screen(INSTAGRAM, list.copy(bounds = Bounds(0, 0, 0, 0)))))
    }

    /** Android leaves hidden views out, but goes on listing a tab that is scrolled out of sight. */
    @Test fun `the second tab isn't taken for the first when that is scrolled out of sight`() {
        val scrolled = sample.copy(root = sample.root.edit { if (it.viewId == "first") it.copy(visible = false) else it })
        assertTrue(!matches("""{"ids":["first"]}""", scrolled))
        assertTrue(!matches("""{"ids":["second"],"index":0}""", scrolled))
        assertTrue(matches("""{"ids":["second"],"index":1}""", scrolled))
    }

    @Test fun `region is cut to the window and around other elements`() {
        fun region(anchors: String, screen: ScreenSnapshot = sample) =
            detect("""{"escape":"COVER","all":[{"ids":["main_list"]}],"region":{"of":{"ids":["main_list"]}$anchors}}""", screen).single().region
        assertEquals(Bounds(0, 600, 1080, 1800), region(""))
        assertEquals(Bounds(0, 900, 1080, 1800), region(""","below":[{"ids":["first"]}]"""))
        assertEquals(Bounds(0, 600, 1080, 900), region(""","above":[{"ids":["second"]}]"""))
        assertEquals("a needed element is missing", null, region(""","below":[{"ids":["gone"]}]"""))
        assertEquals(Bounds(0, 600, 1080, 1800), region(""","belowIfShown":[{"ids":["gone"]}]"""))
        assertEquals("missing proves nothing here", null, region(""","aboveIfShown":[{"ids":["gone"]}]""", sample.copy(complete = false)))
        assertEquals("nothing left", null, region(""","above":[{"ids":["first"]}]"""))
        assertEquals(Bounds(100, 700, 1080, 1000), region("", sample.copy(window = Bounds(100, 700, 1080, 1000))))
    }

    // What to tap

    private val feed = node("feed", row(200, 2200))
    private fun tap(vararg elements: ScreenNode, change: (ScreenSnapshot) -> ScreenSnapshot = { it }): Detection = detect(
        """{"escape":"TAP","all":[{"ids":["feed"]}],"region":{"of":{"ids":["feed"]}},"tap":{"ids":["following"]}}""",
        change(screen(INSTAGRAM, feed, *elements)), section = "instagram_suggested",
    ).single().also {
        assertEquals(Escape.TAP, it.escape)
        assertEquals("what to cover if it doesn't help", feed.bounds, it.region)
    }

    private val word = Bounds(560, 120, 740, 180)
    private val pill = Bounds(540, 100, 760, 200)

    @Test fun `it taps the element itself, or the nearest one around it that takes the press`() {
        val button = node("following", pill, type = BUTTON, clickable = true)
        assertEquals(TapTarget("following", BUTTON, pill), tap(button).tap)
        assertEquals("itself before the one around it", TapTarget("following", BUTTON, pill), tap(node("bar", row(100, 200), button, clickable = true)).tap)

        val text = node("following", word, label = "Following")
        val inPill = node("bar", row(100, 200), node(null, pill, node(null, word, text), type = BUTTON, clickable = true), clickable = true)
        assertEquals(TapTarget(null, BUTTON, pill, label = "Following"), tap(inPill).tap)
        assertNull("nothing to know it by", tap(inPill.edit { it.copy(label = null) }).tap)
        assertEquals("not what is beside or in it", null, tap(node("bar", row(100, 200), node(null, pill, clickable = true), text)).tap)
        assertNull(tap(node("following", pill, node(null, word, clickable = true))).tap)
    }

    @Test fun `it never taps something huge`() {
        val text = node("following", word, label = "Following")
        assertNull("a page", tap(node("page", PHONE, text, clickable = true)).tap)
        assertNull("just over a tenth", tap(node("bar", row(100, 341), text, clickable = true)).tap)
        assertEquals("a tenth", row(100, 340), tap(node("bar", row(100, 340), text, clickable = true)).tap?.bounds)
        assertNull("itself", tap(node("following", row(100, 1000), clickable = true)).tap)
        // Another element that matches can still do.
        assertEquals(pill, tap(node("page", PHONE, text, clickable = true), node("following", pill, clickable = true)).tap?.bounds)
    }

    @Test fun `without something to tap the section is still reported`() {
        assertNull("not there", tap().tap)
        assertNull("nothing takes the press", tap(node("following", pill)).tap)
        assertNull("hidden", tap(node("following", pill, clickable = true, visible = false)).tap)
        assertNull("off screen", tap(node("following", Bounds(1100, 100, 1300, 200), clickable = true)).tap)
        assertNull("no size", tap(node("following", Bounds(540, 100, 540, 200), clickable = true)).tap)
    }

    @Test fun `the size of what is tapped is compared with the app's own window`() {
        val bar = node("following", row(100, 300), clickable = true)
        assertEquals(bar.bounds, tap(bar).tap?.bounds)
        assertNull(detect(
            """{"escape":"TAP","all":[{"ids":["feed"]}],"tap":{"ids":["following"]}}""",
            screen(INSTAGRAM, feed, bar).copy(window = row(0, 1200)), section = "instagram_suggested",
        ).single().tap)
    }

    @Test fun `rules that don't tap report nothing to tap`() =
        assertNull(detect("""{"escape":"GO_BACK","all":[{"ids":["first"]}]}""", sample).single().tap)

    // Buttons

    private fun button(area: Bounds, more: String = "") = detect(
        """{"escape":"COVER","all":[{"ids":["clips_tab"]}],"region":{"of":{"ids":["clips_tab"]}$more}}""",
        screen(INSTAGRAM, node("clips_tab", area)), section = "instagram_reels_button",
    )

    @Test fun `a button is reported only when it is about as large as a button`() {
        val tab = Bounds(216, 2211, 432, 2337)
        assertEquals(listOf(Detection(Section.INSTAGRAM_REELS_BUTTON, Escape.COVER, tab)), button(tab))
        assertEquals("a tenth of the window", 1, button(row(2000, 2240)).size)
        assertEquals("just over", emptyList<Detection>(), button(row(2000, 2241)))
        assertEquals("the whole page", emptyList<Detection>(), button(PHONE))
        assertEquals("no area", emptyList<Detection>(), button(tab, ""","above":[{"ids":["gone"]}]"""))
    }

    @Test fun `the size limit is only for buttons`() = assertEquals(
        PHONE,
        detect("""{"escape":"COVER","all":[{"ids":["page"]}],"region":{"of":{"ids":["page"]}}}""", screen(INSTAGRAM, node("page", PHONE))).single().region,
    )

    @Test fun `empty, unknown and very deep screens`() {
        assertNothing("another app", sample.copy(packageName = "com.example"))
        var deep: ScreenNode = node("clips_viewer_view_pager", PHONE)
        repeat(20_000) { deep = node(null, PHONE, deep) }
        assertEquals("deep", listOf(Section.INSTAGRAM_REELS), ScreenSnapshot(INSTAGRAM, null, PHONE, root = deep).sections())
        for (app in listOf(INSTAGRAM, YOUTUBE, TIKTOK, FACEBOOK)) {
            assertNothing("empty", screen(app))
            assertNothing("no elements", ScreenSnapshot(app, null, PHONE, root = ScreenNode()))
            assertNothing("no window", ScreenSnapshot(app, null, Bounds(0, 0, 0, 0), root = ScreenNode()))
        }
    }

    /** One simple screen per section that every bundled rule should find. */
    private val hits: Map<Section, ScreenSnapshot> = run {
        fun tabBar(on: String) = node("tab_bar", row(2211, 2337), node(on, Bounds(0, 2211, 216, 2337), selected = true))
        val top = node("toolbar_container", row(100, 230), node("youtube_logo", Bounds(0, 100, 300, 230)))
        val pivot = node("pivot_bar", row(2211, 2337), node(null, row(2211, 2337), node(null, Bounds(0, 2211, 216, 2337), type = BUTTON, selected = true)))
        val header = node(null, row(80, 201))
        val firstTab = node(null, Bounds(0, 201, 180, 322), type = VIEW, selected = true)
        mapOf(
            Section.INSTAGRAM_FEED to screen(INSTAGRAM, node("sticky_header_list", row(132, 2211), node("list", row(132, 2211), scrollable = true)), tabBar("feed_tab")),
            Section.INSTAGRAM_REELS to screen(INSTAGRAM, node("clips_viewer_view_pager", row(132, 2211)), tabBar("clips_tab")),
            Section.INSTAGRAM_EXPLORE to screen(INSTAGRAM, node("recycler_view", row(132, 2211), node("grid_card_layout_container", row(300, 700)), scrollable = true), node("explore_action_bar", row(132, 279)), tabBar("search_tab")),
            Section.INSTAGRAM_STORIES to screen(INSTAGRAM, node("reel_viewer_root", row(132, 2337), node("reel_viewer_media_container", row(132, 2100)), node("reel_viewer_header_container", row(132, 300)))),
            Section.YOUTUBE_SHORTS to screen(YOUTUBE, node("reel_recycler", row(100, 2211)), pivot),
            Section.YOUTUBE_HOME to screen(YOUTUBE, node("results", row(230, 2337)), top, pivot),
            Section.TIKTOK_FEED to screen(TIKTOK, node(null, PHONE, node("view_pager_layout_wrapper", row(0, 2208)),
                node(null, Bounds(147, 132, 933, 284), type = "android.widget.HorizontalScrollView"),
                node(null, row(2208, 2337), *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337)) }, type = LINEAR), type = "android.widget.TabHost")),
            Section.FACEBOOK_FEED to screen(FACEBOOK, node("list", row(80, 2300), type = RECYCLER, scrollable = true), header, firstTab),
            Section.FACEBOOK_REELS to screen(FACEBOOK, header, node(null, row(80, 2150), node(null, row(80, 2150), type = BUTTON), type = RECYCLER, scrollable = true),
                node(null, row(2090, 2150), type = "android.widget.SeekBar")),
        )
    }

    @Test fun `each section is found with a region`() = hits.forEach { (section, screen) -> assertFinds(section, screen) }

    @Test fun `a cut-off tree finds nothing`() = hits.forEach { (section, screen) -> assertNothing(section.name, screen.copy(complete = false)) }

    @Test fun `split screen keeps the region inside the app's half`() {
        for ((section, screen) in hits) for (half in listOf(Bounds(0, 0, 1080, 1190), Bounds(0, 1210, 1080, 2400), Bounds(1210, 0, 2400, 1080)))
            assertFinds(section, screen.movedTo(half))
    }

    @Test fun `an unknown version is found by its elements and never by guessing`() {
        for ((section, screen) in hits) {
            assertFinds(section, screen.copy(appVersion = "9999.0"))
            assertFinds(section, screen.copy(appVersion = null))
            val renamed = screen.root.edit { it.copy(viewId = it.viewId?.let { name -> "new_$name" }, className = it.className?.let { "Renamed" }) }
            assertNothing(section.name, screen.copy(root = renamed))
        }
    }
}
