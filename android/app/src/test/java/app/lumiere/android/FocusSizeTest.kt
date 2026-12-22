package app.lumiere.android

import app.lumiere.android.ui.FocusSize
import org.junit.Assert.assertEquals
import org.junit.Test

class FocusSizeTest {
    @Test fun aCardIsDecodedAtItsChosenSize() = assertEquals(330 to 495, FocusSize.lifted(300, 450, 1920))
    @Test fun neverWiderThanTheScreen() = assertEquals(1920 to 1080, FocusSize.lifted(1920, 1080, 1920))
    @Test fun nearTheScreenItStopsAtIt() = assertEquals(1920 to 1067, FocusSize.lifted(1800, 1000, 1920))
}
