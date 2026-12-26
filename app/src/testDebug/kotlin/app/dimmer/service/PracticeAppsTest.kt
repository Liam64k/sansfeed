package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeAppsTest {
    @Test fun `every app has one, and rules see the real name`() {
        for (app in SocialApp.entries) {
            val practice = "app.dimmer.lab." + app.name.lowercase()
            assertEquals(app, AppPackages.appOf(practice))
            assertEquals(app.packages.first(), AppPackages.realName(practice))
            for (real in app.packages) assertEquals(real, AppPackages.realName(real))
        }
        assertNull(AppPackages.appOf("app.dimmer.lab.other"))
    }

    @Test fun `a practice app is blocked like the real one`() {
        val h = Harness(blocked(Section.INSTAGRAM_REELS)).start()
        val lab = "app.dimmer.lab.instagram"
        h.open(lab); h.pass(5_000)
        h.phone.onBack = { h.phone.sections = emptyList() }
        h.phone.sections = listOf(REELS)
        h.session.onContent(lab); h.pass(1_000)
        assertEquals(1, h.phone.backs)
        assertEquals(INSTAGRAM, h.detectedIn.last())
        assertTrue(h.usage.adds.isEmpty())
        h.open(LAUNCHER); h.pass(0)
        assertTrue(h.usage.on("2026-03-10") > 0)
    }
}
