package app.dimmer.core

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    @Test fun `every app has at least one page that can be blocked`() =
        SocialApp.entries.forEach { app -> assertTrue(app.name, app.sections.any { it.kind == SectionKind.PAGE }) }

    @Test fun `no package belongs to two apps`() {
        val all = SocialApp.entries.flatMap { it.packages }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun `package lookup finds the app`() {
        assertEquals(SocialApp.INSTAGRAM, SocialApp.fromPackage("com.instagram.android"))
        assertEquals(null, SocialApp.fromPackage("com.example"))
        assertEquals(null, SocialApp.fromPackage(null))
        assertEquals(Section.INSTAGRAM_REELS.app, SocialApp.INSTAGRAM)
    }

    /** Settings files and rules.json hold these names. */
    @Test fun `the saved name of a section is its own name in small letters`() = Section.entries.forEach {
        assertEquals("\"${it.name.lowercase()}\"", Json.encodeToString(Section.serializer(), it))
        assertTrue(it.name, it.name.startsWith(it.app.name + "_"))
    }

    @Test fun `short videos are pages, never a suggested feed or a button`() =
        Section.entries.filter { it.isShortVideo }.forEach { assertEquals(it.name, SectionKind.PAGE, it.kind) }

    @Test fun `an app has at most one suggested feed, and buttons only beside short videos`() {
        for (app in SocialApp.entries) {
            val kinds = app.sections.groupBy { it.kind }
            val buttons = kinds[SectionKind.BUTTON].orEmpty()
            assertTrue(app.name, buttons.size <= (if (app == SocialApp.SNAPCHAT) 2 else 1) && kinds[SectionKind.SUGGESTED].orEmpty().size <= 1)
            if (buttons.isNotEmpty()) assertTrue(app.name, app.sections.any { it.isShortVideo })
        }
    }

    @Test fun `a button opens a page of its own app that has no other button`() {
        val links = Section.entries.filter { it.opens != null }
        for (button in links) {
            assertEquals(button.name, SectionKind.BUTTON, button.kind)
            assertEquals(button.name, SectionKind.PAGE, button.opens!!.kind)
            assertEquals(button.name, button.app, button.opens.app)
        }
        assertEquals(links.size, links.distinctBy { it.opens }.size)
        // No rule recognises X's Explore page, and search is on it.
        assertEquals(listOf(Section.X_EXPLORE_BUTTON), Section.entries.filter { it.kind == SectionKind.BUTTON } - links.toSet())
    }

    @Test fun `every section is in exactly one group, of its own kind`() {
        for (section in SocialApp.entries.flatMap { it.sections }) {
            val group = SectionGroup.all.single { section in it.sections }
            assertEquals(section.name, group, SectionGroup.of(section))
            assertEquals(section.name, section.kind, group.kind)
        }
        for (group in SectionGroup.all) assertFalse(group.displayName, group.sections.isEmpty())
    }

    @Test fun `a part of a section is blocked together with it and never offered`() {
        for (part in Section.entries.filter { it.partOf != null }) {
            val whole = part.partOf!!
            assertTrue(part.name, whole.partOf == null && whole.app == part.app && whole.kind == part.kind)
            assertTrue(part.name, part !in part.app.sections && SectionGroup.all.none { part in it.sections })
            assertTrue(part.name, AppSettings(mapOf(whole to SectionMode.BLOCK)).blocks(part))
            assertFalse(part.name, AppSettings().blocks(part))
        }
    }

    @Test fun `groups start with short videos, then other pages, then the switches`() {
        assertEquals(SectionGroup.SHORT_VIDEOS, SectionGroup.all.first().displayName)
        assertEquals(SectionGroup.all.map { it.kind }.sorted(), SectionGroup.all.map { it.kind })
        assertEquals(listOf(SectionGroup.SUGGESTED, SectionGroup.BUTTONS, "Map button", "Explore button"), SectionGroup.all.takeLast(4).map { it.displayName })
    }
}
