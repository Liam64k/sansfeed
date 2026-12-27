package app.dimmer.core.rules

import app.dimmer.core.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleSetTest {
    private fun file(rule: String, section: String = "instagram_reels", app: String = "instagram", extra: String = "") =
        """{"apps":[{"app":"$app","sections":[{"section":"$section","evidence":["test"],$extra"rules":[$rule]}]}]}"""

    private fun rejects(json: String) {
        assertThrows(IllegalArgumentException::class.java) { RuleSet.parse(json) }
    }

    @Test fun `bundled rules cover the main pages of the first four apps`() {
        for (section in listOf(
            Section.INSTAGRAM_FEED, Section.INSTAGRAM_REELS, Section.INSTAGRAM_EXPLORE, Section.INSTAGRAM_STORIES,
            Section.YOUTUBE_HOME, Section.YOUTUBE_SHORTS, Section.TIKTOK_FEED,
            Section.FACEBOOK_FEED, Section.FACEBOOK_REELS, Section.FACEBOOK_STORIES,
        )) assertTrue(section.name, bundled.supports(section))
    }

    @Test fun `sections without a safe marker have no rule, so the app can leave them out`() = assertEquals(
        setOf(
            Section.INSTAGRAM_LIVE, Section.INSTAGRAM_SHOP, Section.TIKTOK_EXPLORE, Section.TIKTOK_SHOP,
            Section.X_EXPLORE, Section.X_VIDEOS, Section.REDDIT_POPULAR, Section.THREADS_SUGGESTED,
        ),
        Section.entries.filterNot { bundled.supports(it) }.toSet(),
    )

    @Test fun `nothing is called proven yet`() =
        Section.entries.forEach { assertFalse(it.name, bundled.isProven(it)) }

    @Test fun `support and proof come from the file`() {
        val rule = """{"escape":"GO_BACK","all":[{"ids":["a"]}]}"""
        val plain = RuleSet.parse(file(rule))
        assertTrue(plain.supports(Section.INSTAGRAM_REELS))
        assertFalse(plain.isProven(Section.INSTAGRAM_REELS))
        assertFalse(plain.supports(Section.INSTAGRAM_FEED))
        assertFalse(plain.isProven(Section.INSTAGRAM_FEED))
        assertTrue(RuleSet.parse(file(rule, extra = """"proven":true,""")).isProven(Section.INSTAGRAM_REELS))
    }

    @Test fun `a rule that taps says what to tap, and no other rule does`() {
        val all = "\"all\":[{\"ids\":[\"a\"]}]"
        val region = "\"region\":{\"of\":{\"ids\":[\"a\"]}}"
        val tap = "\"tap\":{\"ids\":[\"b\"]}"
        assertTrue(RuleSet.parse(file("{\"escape\":\"TAP\",$all,$region,$tap}", section = "instagram_suggested")).supports(Section.INSTAGRAM_SUGGESTED))
        rejects(file("{\"escape\":\"TAP\",$all,$region}", section = "instagram_suggested"))
        rejects(file("{\"escape\":\"COVER\",$all,$region,$tap}", section = "instagram_suggested"))
        rejects(file("{\"escape\":\"GO_BACK\",$all,$tap}", section = "instagram_suggested"))
        // What to tap is checked like any other matcher.
        for (vague in listOf("{}", "{\"ids\":[\"\"]}", "{\"index\":1}", "{\"ids\":[\"b\"],\"minTop\":70}"))
            rejects(file("{\"escape\":\"TAP\",$all,$region,\"tap\":$vague}", section = "instagram_suggested"))
    }

    @Test fun `the Home button is checked like any other matcher and needs a page to leave`() {
        fun app(home: String, rule: String = "{\"escape\":\"GO_BACK\",\"all\":[{\"ids\":[\"a\"]}]}") =
            file(rule).replace("\"sections\"", "\"home\":$home,\"sections\"")
        assertTrue(RuleSet.parse(app("{\"ids\":[\"b\"]}")).supports(Section.INSTAGRAM_REELS))
        for (vague in listOf("{}", "{\"ids\":[\"\"]}", "{\"index\":0}", "{\"ids\":[\"b\"],\"minTop\":70}")) rejects(app(vague))
        rejects(app("{\"ids\":[\"b\"]}", "{\"escape\":\"COVER\",\"all\":[{\"ids\":[\"a\"]}],\"region\":{\"of\":{\"ids\":[\"a\"]}}}"))
    }

    @Test fun `only a page to go back from can come from a chat`() {
        val back = "{\"escape\":\"GO_BACK\",\"all\":[{\"ids\":[\"a\"]}]}"
        val cover = "{\"escape\":\"COVER\",\"all\":[{\"ids\":[\"a\"]}],\"region\":{\"of\":{\"ids\":[\"a\"]}}}"
        fun chat(match: String) = "\"fromChat\":[$match],"
        assertTrue(RuleSet.parse(file(back, extra = chat("{\"ids\":[\"b\"]}"))).supports(Section.INSTAGRAM_REELS))
        assertTrue("one of its rules is enough", RuleSet.parse(file("$cover,$back", extra = chat("{\"ids\":[\"b\"]}"))).supports(Section.INSTAGRAM_REELS))
        rejects(file(cover, extra = chat("{\"ids\":[\"b\"]}")))
        rejects(file(back, extra = chat("{}")))
    }

    @Test fun `what comes after another element still says what it is, and after what`() {
        fun after(match: String) = file("{\"escape\":\"GO_BACK\",\"all\":[$match]}")
        assertTrue(RuleSet.parse(after("{\"ids\":[\"a\"],\"after\":{\"ids\":[\"b\"]}}")).supports(Section.INSTAGRAM_REELS))
        rejects(after("{\"after\":{\"ids\":[\"b\"]}}"))
        rejects(after("{\"ids\":[\"a\"],\"after\":{\"minWidth\":0.5}}"))
    }

    @Test fun `a feed can spare a row that belongs to a page of the same app`() {
        fun rule(section: String, row: String = "{\"ids\":[\"b\"]}", escape: String = "COVER") = file(
            "{\"escape\":\"$escape\",\"all\":[{\"ids\":[\"a\"]}],\"region\":{\"of\":{\"ids\":[\"a\"]},\"spares\":{\"section\":\"$section\",\"row\":$row}}}",
            section = "instagram_feed",
        )
        assertTrue(RuleSet.parse(rule("instagram_stories")).supports(Section.INSTAGRAM_FEED))
        rejects(rule("facebook_stories"))
        rejects(rule("instagram_feed"))
        rejects(rule("instagram_reels_button"))
        rejects(rule("instagram_stories", row = "{}"))
        rejects(rule("instagram_stories", escape = "GO_BACK"))
    }

    @Test fun `a button can only be covered`() {
        fun rule(escape: String, more: String) = "{\"escape\":\"$escape\",\"all\":[{\"ids\":[\"a\"]}]$more}"
        val cover = rule("COVER", ",\"region\":{\"of\":{\"ids\":[\"a\"]}}")
        assertTrue(RuleSet.parse(file(cover, section = "instagram_reels_button")).supports(Section.INSTAGRAM_REELS_BUTTON))
        rejects(file(rule("COVER", ""), section = "instagram_reels_button"))
        rejects(file(rule("GO_BACK", ""), section = "instagram_reels_button"))
        rejects(file(rule("TAP", ",\"tap\":{\"ids\":[\"b\"]}"), section = "instagram_reels_button"))
        rejects(file("$cover,${rule("GO_BACK", "")}", section = "instagram_reels_button"))
    }

    @Test fun `mistakes in a rule file are refused`() {
        rejects("not json")
        rejects("{}")
        rejects(file("""{"escape":"GO_BACK","all":[]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"],"inside":{}}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":[""]}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"id":"misspelt key"}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"],"minHeight":70}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"],"index":-1}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"],"minChildren":0}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"],"maxChildren":0}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"]}],"tapStep":"IN_MENU"}"""))
        assertTrue(RuleSet.parse(file("""{"escape":"GO_BACK","windowClasses":["a"],"all":[]}""")).supports(Section.INSTAGRAM_REELS))
        for (vague in listOf(""""minHeight":0.1""", """"last":true""", """"maxChildren":2""", """"maxWidth":1.0""", """"index":0""", """"minChildren":1""", """"selected":false""", """"scrollable":false""", """"any":[{"selected":true}]"""))
            rejects(file("""{"escape":"GO_BACK","all":[{$vague}]}"""))
        rejects(file("""{"escape":"COVER","all":[{"ids":["a"]}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"]}]}""", section = "youtube_shorts"))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"]}]}""", section = "made_up"))
        rejects("""{"apps":[{"app":"instagram","sections":[{"section":"instagram_reels","evidence":["x"],"rules":[]}]}]}""")
        rejects("""{"apps":[{"app":"instagram","sections":[]},{"app":"instagram","sections":[]}]}""")
        assertEquals(false, RuleSet.parse("""{"apps":[]}""").supports(Section.INSTAGRAM_REELS))
    }
}
