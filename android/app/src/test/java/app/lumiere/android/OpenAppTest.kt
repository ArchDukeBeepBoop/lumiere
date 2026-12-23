package app.lumiere.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAppTest {
    @Test fun homeIsTakenSoonAfterItsAskedAndNeverLater() {
        assertFalse("never asked", OpenApp.homeDue(asked = 0, now = 5_000))
        assertTrue(OpenApp.homeDue(asked = 5_000, now = 5_000))
        assertTrue(OpenApp.homeDue(asked = 5_000, now = 5_000 + OpenApp.HOME_FRESH_MS))
        assertFalse("a press long gone", OpenApp.homeDue(asked = 5_000, now = 5_001 + OpenApp.HOME_FRESH_MS))
        assertFalse("a clock that went back", OpenApp.homeDue(asked = 5_000, now = 4_000))
    }
}
