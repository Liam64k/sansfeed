package app.dimmer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dimmer.ui.theme.DarkColors
import app.dimmer.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ContrastTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private fun ratio(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }

    @Test fun `text and controls stand out enough in both themes`() {
        listOf(LightColors, DarkColors).forEach { c ->
            listOf(c.background, c.surface, c.raised).forEach { behind ->
                assertTrue(ratio(c.text, behind) >= 4.5f)
                assertTrue(ratio(c.secondaryText, behind) >= 4.5f)
                assertTrue("outline ${ratio(c.outline, behind)}", ratio(c.outline, behind) >= 3f)
            }
        }
    }

    @Test fun `the palette has no colour in it`() {
        listOf(LightColors, DarkColors).flatMap { listOf(it.background, it.surface, it.raised, it.text, it.secondaryText, it.outline) }
            .forEach { assertEquals(it.red, it.green, 0f); assertEquals(it.green, it.blue, 0f) }
    }
}
