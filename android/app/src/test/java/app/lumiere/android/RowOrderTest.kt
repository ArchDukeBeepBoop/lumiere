package app.lumiere.android

import org.junit.Assert.assertEquals
import org.junit.Test

class RowOrderTest {
    private val all = listOf("continue", "nextup", "series", "franchise", "pinned", "libraries", "recent")

    /** regression: a row added in an update landed at the foot of Home for anyone with a saved order. */
    @Test fun `regression - a new row goes after the row it follows, not to the foot`() {
        val saved = listOf("recent", "continue", "series", "libraries", "nextup")
        assertEquals(listOf("recent", "continue", "series", "franchise", "pinned", "libraries", "nextup"), RowOrder.merged(saved, all))
    }

    @Test fun `an order with nothing missing is kept as arranged`() {
        assertEquals(all.reversed(), RowOrder.merged(all.reversed(), all))
    }

    @Test fun `a row that leads the app's order leads, and rows the app dropped go`() {
        assertEquals(listOf("continue", "nextup", "recent"), RowOrder.merged(listOf("nextup", "gone", "recent"), listOf("continue", "nextup", "recent")))
    }
}
