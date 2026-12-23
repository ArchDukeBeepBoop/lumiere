package app.lumiere.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FrontTest {
    private val told = mutableListOf<String>()
    private val front = Front().apply {
        watcher = object : Front.Watcher {
            override fun appLeft() { told += "left" }
            override fun appBack() { told += "back" }
        }
    }

    /** regression: the lobby stops as a film opens the theater, and that shut the private room behind it. */
    @Test fun `regression - a film opening the theater is not leaving the app`() {
        front.enter("lobby")
        front.enter("theater")
        front.leave("lobby")
        front.enter("lobby")
        front.leave("theater")
        assertEquals(emptyList<String>(), told)
    }

    @Test fun `the app is left with its last window, once, and is back with the first`() {
        front.enter("lobby")
        front.leave("lobby")
        front.leave("lobby")
        front.enter("lobby")
        assertEquals(listOf("left", "back"), told)
    }
}
