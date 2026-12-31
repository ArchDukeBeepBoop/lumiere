package app.lumiere.android

import org.junit.Assert.assertTrue
import org.junit.Test

/** What is kept between openings, and what stands on the TV's own screen: an older answer never takes a newer one's place. */
class KeptAnswersTest {
    /**
     * regression: a library made private here showed again on the next opening, until the Mac answered: Home's saved copy
     * put the older list back in place of the one kept.
     */
    @Test fun `regression - the saved list of private libraries never replaces the one kept`() {
        val feed = Sources.main("ui/HomeFeed.kt")
        assertTrue(Sources.body(feed, "suspend fun load()").contains("withContext(CacheOnly) { read(server, userId, saved = true) }"))
        assertTrue(feed.contains("if (!saved || !state.privacyKnown) tryTo { server.privateLibraries() }"))
    }

    /** regression: a Play Next row that could not be written counted as written, so what should have left it stayed. */
    @Test fun `regression - the launcher's row is published only once it is written`() {
        val row = Sources.body(Sources.main("tv/WatchNext.kt"), "suspend fun publish(")
        assertTrue(row.contains("}.isSuccess"))
        val order = listOf("if (now == published) return", "published = null", "withContext(Dispatchers.IO)", "if (written) published = now").map(row::indexOf)
        assertTrue(order.all { it >= 0 } && order == order.sorted())
    }
}
