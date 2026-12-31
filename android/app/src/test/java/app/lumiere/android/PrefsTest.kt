package app.lumiere.android

import app.lumiere.android.PrefNames
import app.lumiere.android.api.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsTest {
    private fun prefs(vararg kept: Pair<String, Any>) = Prefs(FakeStore(*kept))

    @Test fun `regression - every setting said to follow a person between devices does`() {
        val here = prefs()
        assertEquals("shared, but no such setting", emptyList<String>(), Prefs.SHARED.filter { it !in here.keys })
        // Each changed here, and taken in on another device.
        here.playsNext = false; here.skipsIntros = true; here.stillWatchingAfter = 0; here.subtitlesOn = false; here.animeJapanese = false
        here.burnsInSubtitles = true; here.subtitleSize = 3; here.subtitleStyle = 2; here.dialogueBoost = 6; here.nightSound = true
        here.skipCountdown = false; here.privateFollowsMac = false; here.roomLockMinutes = 5; here.roomUsesOwnTheme = false
        here.roomBlursCovers = false; here.tvUpNextMerged = true
        here.nextAfterClips = true; here.variedShelves = false; here.progressLook = 2; here.rowLabels = false; here.homeNotes = false; here.musicEvensVolume = false; here.musicKeepsPlaying = false
        here.ratingsOnCards = false; here.cardStyles = "films=Poster"
        val there = prefs()
        assertTrue(there.importShared(here.exportShared()))
        assertEquals(here.changes(), there.changes())
        assertEquals(Prefs.SHARED.size, there.changes().size)
        assertFalse("nothing new the second time", there.importShared(here.exportShared()))
    }

    /** regression: a new version told the Mac its own settings before it had asked for the Mac's, so a new device undid everyone's. */
    @Test fun `regression - a device that has only just been installed has nothing to tell the Mac`() {
        val new = prefs()
        assertFalse(new.sharedUnsent)
        val older = prefs().apply { tvUpNextMerged = true; playsNext = false }.exportShared().apply { remove("variedShelves") }
        new.importShared(older)
        assertFalse("the rest of the Mac's is taken", new.playsNext)
        assertFalse("but not the one row it had before there were two", new.tvUpNextMerged)
    }

    @Test fun `regression - Your Changes says what a setting is in words`() {
        val p = prefs()
        assertEquals(emptyList<PrefStore.Change>(), p.changes())
        p.subtitleSize = 2; p.stillWatchingAfter = 0; p.nightSound = true
        assertEquals(listOf("Large" to "Medium", "On" to "Off", "Never" to "After 3 episodes").toSet(), p.changes().map { it.now to it.was }.toSet())
        assertEquals("settings with no name", emptyList<String>(), p.keys.filter { it !in PrefStore.INTERNAL && !PrefNames.has(it) })
        p.reset("subtitleSize")
        assertEquals(1, p.subtitleSize)
    }

    @Test fun `regression - a show's own subtitle size and fit leave the shared ones alone`() {
        val p = prefs()
        p.showing = Prefs.Showing("show")
        p.subtitleSize = 3; p.fillsScreen = true
        p.showing = Prefs.Showing("another")
        assertEquals(1, p.subtitleSize)
        assertFalse(p.fillsScreen)
        p.showing = null
        assertEquals(1, p.subtitleSize)
        p.showing = Prefs.Showing("show")
        assertEquals(3, p.subtitleSize)
        assertTrue(p.fillsScreen)
    }

    @Test fun `regression - shows that were only given a copy of the shared size follow it again`() {
        val p = prefs("subtitleSize" to 1, "subSize.copied" to 1, "subSize.chosen" to 3, "fill.copied" to false)
        p.subtitleSize = 2
        p.showing = Prefs.Showing("copied")
        assertEquals(2, p.subtitleSize)
        p.showing = Prefs.Showing("chosen")
        assertEquals(3, p.subtitleSize)
    }

    @Test fun `regression - a show's languages are read back by one name, whoever wrote them`() {
        val p = prefs("tracks.old" to "jpn|eng", "tracks.new" to "ja|en", "tracks.none" to "|off", "tracks.unnamed" to "und|und")
        assertEquals("ja" to "en", p.tracksFor("old"))
        assertEquals("ja" to "en", p.tracksFor("new"))
        assertEquals(null to Prefs.NO_SUBTITLES, p.tracksFor("none"))
        assertEquals(Prefs.UNNAMED to Prefs.UNNAMED, p.tracksFor("unnamed"))
        assertNull(p.tracksFor("never chosen"))
        p.rememberTracks("old", text = Prefs.NO_SUBTITLES)
        assertEquals("ja" to Prefs.NO_SUBTITLES, p.tracksFor("old"))
    }

    @Test fun `Up Next by hand holds a title once, newest first`() {
        val p = prefs()
        p.setQueued("a", true); p.setQueued("b", true); p.setQueued("a", true)
        assertEquals(listOf("a", "b"), p.watchlist)
        p.setQueued("a", false)
        assertEquals(listOf("b"), p.watchlist)
    }

    @Test fun `spoilers are hidden of an episode not yet begun, and of nothing else`() {
        val p = prefs().apply { hidesSpoilers = true }
        val episode = Item(id = "e", name = "Who Did It", type = "Episode")
        assertTrue(p.hides(episode))
        assertFalse(p.hides(episode.copy(played = true)))
        assertFalse(p.hides(episode.copy(positionTicks = 1)))
        assertFalse(p.hides(Item(id = "f", name = "A Film", type = "Movie")))
        p.hidesSpoilers = false
        assertFalse(p.hides(episode))
    }
}
