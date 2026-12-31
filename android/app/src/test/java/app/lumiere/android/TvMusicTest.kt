package app.lumiere.android

import android.view.KeyEvent
import app.lumiere.android.api.Item
import app.lumiere.android.api.LyricLine
import app.lumiere.android.music.LETTERS
import app.lumiere.android.music.Lyrics
import app.lumiere.android.music.MusicChoice
import app.lumiere.android.music.SingAlong
import app.lumiere.android.music.closest
import app.lumiere.android.music.fromLetter
import app.lumiere.android.music.letterOf
import app.lumiere.android.music.needleAt
import app.lumiere.android.music.SongQueue
import app.lumiere.android.ui.Pages
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Music on a TV: found, jumped along, and always in reach to be closed. */
class TvMusicTest {
    /** regression: the bar with the song on it was left off the TV, which showed what plays on Home alone. */
    @Test fun `regression - the song playing is on every page of the TV, and can be closed there`() {
        holds("Shell.kt", "val songBar = tv && !Flavor.quest && !fullScreen", "if (songBar) SongBar(state)")
        holds("tv/SongBar.kt", "TvPill({ OnPage.back(); Music.stop() })", "Text(\"Close\")", "TvPill({ OnPage.back(); state.push(Screen.NowPlaying) })", "up && OnPage.back()")
        assertFalse("and said once", "Music." in Sources.main("ui/TvSpotlight.kt"))
        holds("RemoteKeys.kt", "KEYCODE_MEDIA_STOP", "closesMusic(event, down) || play(event, down)", "if (SongBar.on) OnPage.back()", "if ((Music.isPlaying || SongBar.on) && event")
    }

    /** regression: closed, the music left its session behind, and the TV's own launcher went on showing a player. */
    @Test fun `regression - closing music ends its session, and never a video's`() {
        assertTrue("PlaybackService.musicOver(app)" in Sources.body(Sources.main("music/Music.kt"), "fun stop()"))
        holds("music/PlaybackService.kt", "if (video == null) context.stopService(")
    }

    /** regression: the front page scrolled by another amount for every row, and its lines swelled as the remote passed. */
    @Test fun `regression - the front page moves only from row to row, and no line of a list grows`() {
        val page = Sources.main("music/Listen.kt").substringAfter("internal fun TvListen(").substringBefore("\n}\n")
        assertTrue("SteeredPage {" in page && "SteeredList(" in page && "Follow.Reach" !in page)
        assertTrue(".focusLine(onClick)" in Sources.main("music/MusicScreen.kt").substringAfter("fun TrackRow("))
        val line = Sources.main("ui/FocusLine.kt").substringAfter("fun Modifier.focusLine")
        assertFalse("graphicsLayer" in line || "scale" in line)
    }

    /** regression: with a line of the lyrics longer or shorter, the cover beside it moved. */
    @Test fun `regression - the cover stays where it is whatever is sung`() {
        val idle = Sources.main("ui/Screensaver.kt").substringAfter("private fun SongSaver(")
        assertTrue("the words have a width and a height of their own", "Row(Modifier.fillMaxWidth()" in idle && "Column(Modifier.weight(1f).height(side))" in idle)
    }

    /** regression: with lyrics to show, Down from the controls was theirs, and Up Next under them could not be reached. */
    @Test fun `regression - Down goes past every control before the lyrics take the screen`() =
        holds("tv/TvNowPlaying.kt", "if (!focus.moveFocus(FocusDirection.Down)) asked = true")

    /** regression: Right from the only card of a row went up to the tabs, the nearest thing on that side. */
    @Test fun `regression - Right stops at the last card of a row`() {
        holds("ui/Steer.kt", "row.saveFocusedChild(); if (way == FocusDirection.Right) FocusRequester.Cancel")
        holds("music/Listen.kt", "Row(Modifier.endsAtRight()")
    }

    /** regression: a genre chosen, the remote went to the first tab. */
    @Test fun `regression - the remote goes back to what asked for the choice`() =
        holds("tv/TvChooser.kt", "done = true; OnPage.back(); pick(); onClose()", "Modifier.holdsRemote { done }")

    /** regression: the letter the remote is on was cut to the height of its line. */
    @Test fun `regression - the letter chosen is whole, and large beside the others`() =
        holds("music/LetterRail.kt", "Text(letter, Modifier.wrapContentSize(unbounded = true)", "Text(LETTERS[at], fontSize = 44.sp")

    /** regression: Back from the lyrics was taken as it went down, and let go it closed the whole player. */
    @Test fun `regression - Back from the lyrics keeps the player`() =
        holds("tv/TvNowPlaying.kt", "BackHandler(lyricsOnly) { asked = false }", "key.keyCode == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false")

    /** regression: with the song's bar under it, an album's cover pushed its own buttons to half their height. */
    @Test fun `regression - an album's buttons keep their height over the song's bar`() =
        holds("music/AlbumScreen.kt", "val side = (maxHeight -", "Modifier.size(side), 10.dp, open = true)")

    @Test fun `music is narrowed as the server is asked for it`() {
        assertEquals(mapOf("Filters" to null, "Genres" to null, "Years" to null), MusicChoice().asked)
        val asked = MusicChoice(starred = true, unheard = true, genre = "Jazz, Cool", decade = 1990).asked
        assertEquals("IsFavorite,IsUnplayed", asked["Filters"])
        assertEquals("Jazz, Cool", asked["Genres"])
        assertEquals((1990..1999).joinToString(","), asked["Years"])
    }

    @Test fun `a letter with nothing under it goes to what comes after`() {
        val names = listOf("4 Winds", "Ann North", "The Harbour", "Kay Reed")
        assertEquals(0, fromLetter(names, "#"))
        assertEquals(1, fromLetter(names, "A"))
        assertEquals("nothing at C", 2, fromLetter(names, "C"))
        assertNull("nothing from M on", fromLetter(names, "M"))
        assertEquals(27, LETTERS.size)
        assertEquals(listOf("#", "H", "T", "#"), listOf(letterOf("4 Winds"), letterOf("The Harbour", artist = true), letterOf("The Harbour"), letterOf("雨")))
    }

    @Test fun `a jump reads as far as it has to, and no further`() = runBlocking {
        val all = (0 until 3_000).map { "t$it" }
        val asks = mutableListOf<Int>()
        val pages = Pages(100, { it: String -> it }) { start, count -> asks += count; all.drop(start).take(count) }
        pages.more()
        assertEquals(700, pages.upTo("t700"))
        assertEquals(listOf(100, 500, 500), asks)
        assertNull("one that is not in the list", pages.upTo("gone"))
        assertTrue(pages.ended)
        assertEquals(all, pages.rows)
    }

    /** regression in the making: a jump and the list's own scrolling asked for the same page, and the one after it was skipped. */
    @Test fun `two readings at once skip nothing`() = runBlocking {
        val all = (0 until 40).map { "t$it" }
        val pages = Pages(10, { it: String -> it }) { start, count -> delay(5); all.drop(start).take(count) }
        List(5) { async { pages.more() } }.awaitAll()
        assertEquals(all, pages.rows)
    }

    @Test fun `what begins with the words typed comes first`() =
        assertEquals(listOf("Harbour", "First Harbour", "Unharboured"), closest("harb", listOf("Unharboured", "First Harbour", "Harbour")) { it })

    @Test fun `the needle goes from the edge to the label`() {
        assertEquals(0.93f, needleAt(0.0), 0.001f)
        assertEquals(0.42f, needleAt(1.0), 0.001f)
        assertEquals("of no known length", 0.93f, needleAt(0.0 / 0.0), 0.001f)
        assertEquals("past its end", 0.42f, needleAt(4.0), 0.001f)
    }

    @Test fun `singing along, a line can be gone to`() {
        val lines = Lyrics.Lines((0..4).map { LyricLine("line $it", null) }).let { Lyrics.Lines(it.lines.mapIndexed { i, l -> l.copy(start = 5.0 + i * 10) }) }
        val along = SingAlong()
        var at: Double? = null
        var paused = 0
        fun press(key: Int) = along.take(key, lines, { at = it }, { paused++ })
        assertTrue(press(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("with none chosen OK pauses", 1, paused)
        press(KeyEvent.KEYCODE_DPAD_DOWN); press(KeyEvent.KEYCODE_DPAD_DOWN); press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(1, along.chosen)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(15.0, at!!, 0.0)
        assertNull(along.chosen)
        repeat(9) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("never past the last", 4, along.chosen)
        assertFalse("anything else puts the lyrics away", press(KeyEvent.KEYCODE_BACK))
    }

    @Test fun `songs like this one follow it in place of the rest`() {
        fun song(id: String) = Item(id = id, name = id, type = "Audio")
        val queue = SongQueue(listOf("a", "b", "c", "d").map(::song), 1)
        val then = SongQueue(queue.songs.take(queue.at + 1), queue.at).append(listOf(song("x"), song("a"), song("y")))
        assertEquals(listOf("a", "b", "x", "y"), then.songs.map { it.id })
        assertEquals("b", then.current?.id)
        holds("music/Music.kt", "arrange(SongQueue(queue.songs.take(queue.at + 1), queue.at).append(songs))")
    }
}
