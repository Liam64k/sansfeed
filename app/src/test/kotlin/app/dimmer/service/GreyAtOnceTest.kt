package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import org.junit.Assert.assertTrue
import org.junit.Test

class GreyAtOnceTest {
    @Test fun `a whole grey app turns grey before its first page has been read`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.phone.readTakes = 1_200
        h.open(); h.pass(50)
        assertTrue(h.grey.on)
    }
}
