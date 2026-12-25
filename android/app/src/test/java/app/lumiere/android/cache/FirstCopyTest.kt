package app.lumiere.android.cache

import app.lumiere.android.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstCopyTest {
    private val kept = mutableMapOf<String, String>()
    /** As the app opens it each time. */
    private fun copy() = FirstCopy(kept::get) { key, value -> if (value == null) kept.remove(key) else kept[key] = value }

    /** regression: 45,000 episodes were read again from the first each time the app was left before the last. */
    @Test fun `regression - a first copy cut short goes on from where it stopped`() {
        copy().apply { begin(71); whole("films"); reached("shows", 1_200) }
        val again = copy()
        assertEquals("the feed from before it began", 71L, again.since())
        assertNull("all of it is here", again.from("films"))
        assertEquals("a page back", 800, again.from("shows"))
        assertEquals("not begun", 0, again.from("anime"))
    }

    @Test fun `cut short in its first page, a library is read from its start`() {
        copy().reached("shows", 400)
        assertEquals(0, copy().from("shows"))
    }

    @Test fun `once over, nothing is left of it, and a copy begun again is whole`() {
        copy().apply { begin(71); whole("films"); over(setOf("films")) }
        assertEquals(emptyMap<String, String>(), kept)
        assertEquals(0, copy().from("films"))
    }

    @Test fun `the sync keeps it as it reads`() {
        val sync = Sources.main("cache/CacheSync.kt")
        assertTrue(sync.contains("first.since() ?: changes(server, 0, 0).getLong(\"Next\").also(first::begin)"))
        assertTrue("one read whole is not emptied again", sync.contains("if (start == 0) cache.clearLibrary(libraryId)"))
        val read = Sources.body(sync, "private suspend fun readWhole(")
        assertTrue("kept only once they are here", read.indexOf("cache.upsert(") in 0 until read.indexOf("first.reached("))
    }
}
