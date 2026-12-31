package app.lumiere.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefJournalTest {
    private val store = FakeStore("upNextApart" to true)
    private val p = Prefs(store)

    @Test fun `what was changed is listed newest first, and undone to what it was before`() {
        p.subtitleSize = 2; p.playsNext = false; p.subtitleSize = 3
        assertEquals(listOf("subtitleSize" to "Medium", "playsNext" to "On"), p.lately().map { it.key to it.was })
        assertEquals("kept for the next time it is opened", 2, Prefs(store).lately().size)
        p.undo("subtitleSize")
        assertEquals(1, p.subtitleSize)
        assertEquals(listOf("playsNext"), p.lately().map { it.key })
    }

    @Test fun `changed back by hand is no change, and putting one back can be undone too`() {
        p.playsNext = false; p.playsNext = true
        assertTrue(p.lately().isEmpty())
        p.dialogueBoost = 6
        p.journal.forget("dialogueBoost")
        p.reset("dialogueBoost")
        p.undo("dialogueBoost")
        assertEquals(6, p.dialogueBoost)
    }

    @Test fun `another device's choices are not what was changed here`() {
        val other = Prefs(FakeStore("upNextApart" to true)).apply { subtitleSize = 3 }
        assertTrue(p.importShared(other.exportShared()))
        assertEquals(3, p.subtitleSize)
        assertTrue(p.lately().isEmpty())
    }

    @Test fun `regression - what the app marks for itself is not a change of yours`() {
        p.setupDone = true; p.tvTourShown = true
        assertEquals("they left an empty Changed Lately in Settings, and took the place of real ones", 0, p.journal.entries.size)
    }

    @Test fun `nothing private is written into it`() {
        p.devicePin = "1234"; p.privateLibraries = setOf("hidden")
        assertTrue(p.journal.entries.isEmpty())
    }
}
