package app.lumiere.android

import app.lumiere.android.api.Discovery
import app.lumiere.android.api.currentLyric
import app.lumiere.android.api.parseItems
import app.lumiere.android.api.parseLyrics
import app.lumiere.android.api.toLrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicTest {
    @Test fun syncedLyricsFollowTheSong() {
        val lines = parseLyrics("""{"Lyrics":[{"Text":"Lights along the pier","Start":94300000},{"Text":"Nobody out tonight","Start":138400000}]}""")!!
        assertNull(currentLyric(lines, 5.0))
        assertEquals(0, currentLyric(lines, 10.0))
        assertEquals(1, currentLyric(lines, 20.0))
        assertEquals("[00:09.43]Lights along the pier\n[00:13.84]Nobody out tonight", toLrc(lines))
    }

    @Test fun plainLyricsHaveNoCurrentLine() {
        val lines = parseLyrics("""{"Lyrics":[{"Text":"First"},{"Text":"Second"}]}""")!!
        assertNull(currentLyric(lines, 100.0))
        assertEquals("First\nSecond", toLrc(lines))
    }

    @Test fun trackCarriesItsAlbumAndLibrary() {
        val track = parseItems("""{"Items":[{"Id":"t","Name":"Harbour","Type":"Audio","ParentId":"al","Album":"First Light",
            "AlbumArtist":"Kay Reed","Artists":["Kay Reed","Jay C"],"TopParentId":"music","UserData":{"IsFavorite":true}}]}""").single()
        assertEquals("al", track.albumId)
        assertEquals("music", track.libraryId)
        assertEquals(listOf("Kay Reed", "Jay C"), track.artists)
        assertEquals(true, track.favorite)
    }

    /** regression: a private song's own tags named it on the lock screen: whatever is left out is filled in from the file. */
    @Test fun `regression - every field of a private song is blanked`() {
        val unnamed = Sources.main("music/SongItem.kt").substringAfter("private val unnamed =").substringBefore(".build()")
        for (field in listOf("Title", "DisplayTitle", "Subtitle", "Description", "Artist", "AlbumTitle", "AlbumArtist", "Composer", "Writer", "Conductor", "Genre", "Station", "ArtworkData"))
            assertTrue(field, ".set$field(" in unnamed)
    }

    /** regression: a song's first full play was counted twice, and one that was skipped near its end counted too. */
    @Test fun `regression - a song counts once, when it has ended by itself`() {
        holds("music/Music.kt", "val ended = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION", "s.report(\"Sessions/Playing/Stopped\", h.song.id, 0, h.id, false)")
        assertEquals(1, Regex("setPlayed\\(").findAll(Sources.main("music/Music.kt")).count())
    }

    /** regression: while a song loaded its button said Play, and pressing it did nothing: the player was already set to. */
    @Test fun `regression - the button of a song that loads is Pause`() {
        holds("music/Music.kt", "fun toggle() = go { if (offersPlay) play() else pause() }", "offersPlay = player.offersPlay")
        val own = (Sources.kotlin("main") + Sources.kotlin("quest"))
            .filter { Regex("Music\\.isPlaying\\) (\"Pause\"|\"Play\"|Icons|android\\.R)").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals("every page draws PlayPause's", emptyList<String>(), own)
    }

    /** regression: pausing a song took Now Playing out of the TV's menu, the only way back to it. */
    @Test fun `regression - a paused song is still in the TV's menu`() {
        holds("tv/TvMenu.kt", "if (Music.current != null) Item(\"Now Playing\"")
    }

    /** regression: with music on, the TV remote's Play/Pause started whatever film it was on, and the music could not be paused by it. */
    @Test fun `regression - Play and Pause on the TV's remote is the music's while it is heard`() {
        val play = Sources.body(Sources.main("RemoteKeys.kt"), "private fun play(")
        assertTrue("first of all", play.indexOf("if (Music.isPlaying && event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)") in 0..<play.indexOf("state.focusedItem"))
    }

    /** regression: with the screen off a song stopped once what had been read ahead ran out. */
    @Test fun `regression - music keeps the phone awake enough to go on`() {
        holds("music/Music.kt", "setWakeMode(C.WAKE_MODE_NETWORK)")
        assertTrue(Sources.file("main/AndroidManifest.xml").readText().contains("android.permission.WAKE_LOCK"))
    }
}

class DiscoveryTest {
    @Test fun scansTheRestOfTheHomeNetwork() {
        val hosts = Discovery.hostsAround(byteArrayOf(192.toByte(), 168.toByte(), 50, 28))
        assertEquals(253, hosts.size)
        assertEquals("192.168.50.1", hosts.first())
        assertEquals(false, "192.168.50.28" in hosts)
    }
}
