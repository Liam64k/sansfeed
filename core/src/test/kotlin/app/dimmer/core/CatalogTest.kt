package app.dimmer.core

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    @Test fun `every app has at least one section`() =
        SocialApp.entries.forEach { assertTrue(it.name, it.sections.isNotEmpty()) }

    @Test fun `no package belongs to two apps`() {
        val all = SocialApp.entries.flatMap { it.packages }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun `package lookup finds the app`() {
        assertEquals(SocialApp.INSTAGRAM, SocialApp.fromPackage("com.instagram.android"))
        assertEquals(null, SocialApp.fromPackage("com.example"))
        assertEquals(Section.INSTAGRAM_REELS.app, SocialApp.INSTAGRAM)
    }
}
