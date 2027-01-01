package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.api.newPlaylist
import app.lumiere.android.api.removeFromPlaylist
import app.lumiere.android.music.isMusic
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Music, held on a phone. */
class MusicHoldTest {
    /** regression: the name and the songs went where the Mac does not look, and no playlist was ever made. */
    @Test fun `regression - a new playlist is made with its name and its songs`() = FakeMac { """{"Id":"p"}""" }.use { mac ->
        runBlocking { mac.server.newPlaylist("Long Drive", (1..150).map { "s$it" }, private = true) }
        val (made, more) = mac.asked.map { URLDecoder.decode(it, "UTF-8") }
        assertTrue(made, made.startsWith("POST /Playlists?") && "Name=Long Drive" in made && "Room=private" in made && "s100" in made && "s101" !in made)
        assertTrue(more, more.startsWith("POST /Playlists/p/Items?") && "s101" in more && "s150" in more)
    }

    @Test fun `a song leaves a playlist by its own id`() = FakeMac().use { mac ->
        runBlocking { mac.server.removeFromPlaylist("p", "s") }
        assertEquals("DELETE /Playlists/p/Items?EntryIds=s", mac.asked.single())
    }

    /** regression: a song held in a playlist or among Favourites had a film's menu, with "Details" and "Mark as Watched". */
    @Test fun `regression - music has a menu of its own wherever it is held`() {
        for (type in listOf("Audio", "MusicAlbum", "MusicArtist", "MusicGenre", "Playlist")) assertTrue(type, Item("i", "n", type).isMusic)
        for (type in listOf("Movie", "Series", "Episode", "BoxSet")) assertFalse(type, Item("i", "n", type).isMusic)
        holds("ui/PhoneActions.kt", "if (item.isMusic) return MusicMenu(")
        holds("App.kt", "LocalCardMenu provides { item: Item -> state.hold(item) }")
        assertFalse("search held music back", "if (!music) menu" in Sources.main("ui/SearchScreen.kt"))
    }

    @Test fun `every song, album, artist, genre and playlist on a phone can be held`() {
        for (page in listOf("PhoneMusic", "MusicTop", "MiniPlayer")) assertFalse(page, ".iosClick" in Sources.main("music/$page.kt"))
        holds("music/PhoneNowPlaying.kt", "Modifier.held(state, song)", "HeldFrom(queueAt = i)")
        holds("music/Listen.kt", "iosHold({ state.hold(album) })")
        holds("local/LocalLibrary.kt", "HeldFrom(songs = theirs)")
    }
}
