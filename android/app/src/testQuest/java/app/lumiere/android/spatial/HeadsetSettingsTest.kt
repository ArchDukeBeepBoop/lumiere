package app.lumiere.android.spatial

import app.lumiere.android.settings.RECLINE
import app.lumiere.android.settings.TV_INCHES
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings is shared code and can't see the theater's own names, so it keeps a copy of them. */
class HeadsetSettingsTest {
    @Test fun `Settings and the theater mean the same by each choice`() {
        assertEquals(Recline.NAMES, RECLINE)
        assertEquals(TvMode.INCHES, TV_INCHES)
        assertEquals("TV Mode's first size", 4, TvMode.DEFAULT)
        assertEquals(0, Recline.START)
    }
}
