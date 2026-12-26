package app.dimmer.ui

import app.dimmer.ui.state.LicenceFile
import app.dimmer.ui.state.paragraphsOf
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicencesTest {
    private fun original(licence: LicenceFile) = File("src/main/assets/licenses/${licence.file}").readText()

    @Test fun `the font comes with its copyright line and its whole licence`() {
        val shown = paragraphsOf(original(LicenceFile.FONT))
        assertEquals(
            "Copyright 2015 The Google Sans Flex Authors (https://github.com/googlefonts/googlesans-flex)", shown.first(),
        )
        assertTrue("PREAMBLE" in shown)
        assertTrue(shown.last().startsWith("THE FONT SOFTWARE IS PROVIDED \"AS IS\""))
        assertTrue(shown.last().endsWith("DEALINGS IN THE FONT SOFTWARE."))
    }

    @Test fun `joining lines never loses or changes a word`() = LicenceFile.entries.forEach { licence ->
        fun words(text: String) = text.split(Regex("\\s+")).filterNot { word -> word.all { it == '-' } }
        assertEquals(licence.file, words(original(licence)), words(paragraphsOf(original(licence)).joinToString("\n")))
    }

    @Test fun `every file in the folder is shown`() = assertEquals(
        File("src/main/assets/licenses").list()!!.toSet(), LicenceFile.entries.map { it.file }.toSet(),
    )
}
