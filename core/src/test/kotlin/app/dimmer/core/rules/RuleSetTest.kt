package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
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

    @Test fun `bundled rules cover the first four apps`() {
        for (app in listOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE, SocialApp.TIKTOK, SocialApp.FACEBOOK))
            app.sections.forEach { assertTrue(it.name, bundled.supports(it)) }
    }

    @Test fun `sections without a safe marker have no rule, so the app can leave them out`() = assertEquals(
        setOf(Section.X_EXPLORE, Section.X_VIDEOS, Section.REDDIT_POPULAR, Section.THREADS_HOME),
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
        for (vague in listOf(""""minHeight":0.1""", """"maxWidth":1.0""", """"index":0""", """"minChildren":1""", """"selected":false""", """"scrollable":false""", """"any":[{"selected":true}]"""))
            rejects(file("""{"escape":"GO_BACK","all":[{$vague}]}"""))
        rejects(file("""{"escape":"COVER","all":[{"ids":["a"]}]}"""))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"]}]}""", section = "youtube_shorts"))
        rejects(file("""{"escape":"GO_BACK","all":[{"ids":["a"]}]}""", section = "made_up"))
        rejects("""{"apps":[{"app":"instagram","sections":[{"section":"instagram_reels","evidence":["x"],"rules":[]}]}]}""")
        rejects("""{"apps":[{"app":"instagram","sections":[]},{"app":"instagram","sections":[]}]}""")
        assertEquals(false, RuleSet.parse("""{"apps":[]}""").supports(Section.INSTAGRAM_REELS))
    }
}
