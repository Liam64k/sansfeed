package app.dimmer.core.rules.review

import app.dimmer.core.model.Section
import app.dimmer.core.rules.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** Shapes from public captures that the other tests don't have. Made by hand: only names, classes and places. */
class ReplayPagesTest {
    private val bar = node(null, row(2208, 2337), *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337)) }, type = LINEAR)
    private val topTabs = node(null, Bounds(147, 132, 933, 284), type = "android.widget.HorizontalScrollView")

    private fun tiktok(inPlayer: ScreenNode?, over: ScreenNode? = null) = screen(
        "com.ss.android.ugc.trill",
        node(
            "okr", PHONE,
            node("view_pager_layout_wrapper", row(0, 2208), node("view_rootview", row(0, 2208), node("player_view", row(96, 2208), *listOfNotNull(inPlayer).toTypedArray()))),
            topTabs, *listOfNotNull(over).toTypedArray(), bar, type = "android.widget.TabHost",
        ),
    )

    // enkaku, Samsung SM-A075F, September 2026: two text fields inside player_view on For You, without a comment sheet.
    @Test fun `FAILS - TikTok's feed is found while a video has a text field in the player`() {
        val field = node(null, Bounds(514, 570, 570, 620), type = EDIT_TEXT)
        assertEquals(row(284, 2208), tiktok(field).detect().single { it.section == Section.TIKTOK_FEED }.region)
    }

    @Test fun `TikTok's field for a comment, outside the player, still counts`() {
        assertNothing("comments", tiktok(null, node(null, row(1949, 2030), type = EDIT_TEXT)))
    }
}
