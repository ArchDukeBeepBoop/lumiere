package app.lumiere.android.api

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageTest {
    /** regression: the file says "jpn" and the player "ja", so a language chosen for a show never matched the next episode's. */
    @Test fun `regression - one language has one name, whoever says it`() {
        for ((said, meant) in listOf("jpn" to "ja", "ja" to "ja", "eng" to "en", "en-US" to "en", "EN" to "en", "ger" to "de", "deu" to "de",
            "fre" to "fr", "fra" to "fr", "chi" to "zh", "zh-Hans" to "zh", "pt-BR" to "pt", "no-nob" to "nb", "ms-ind" to "id", "iw" to "he"))
            assertEquals(said, meant, languageCode(said))
    }

    @Test fun `no language is no language`() {
        for (said in listOf(null, "", " ", "und", "mul", "zxx")) assertNull(said, languageCode(said))
        assertEquals("one with no two letters keeps its three", "fil", languageCode("fil"))
    }

    @Test fun `it is named in words`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        try {
            assertEquals("Japanese", languageName("jpn"))
            assertEquals("Japanese", languageName("ja"))
            assertEquals("QQQ", languageName("qqq"))
        } finally { Locale.setDefault(before) }
    }
}

class ItemWordsTest {
    private val episode = Item(id = "e", name = "Pilot", type = "Episode", seriesName = "The Show", parentIndexNumber = 1, indexNumber = 4)

    @Test fun `a title in words`() {
        assertEquals("The Show", episode.heading)
        assertEquals("S1 · E4 · Pilot", episode.episodeLine)
        val film = Item(id = "f", name = "The Film", type = "Movie", runtimeTicks = 92 * 60 * TICKS_PER_SECOND)
        assertEquals("The Film", film.heading)
        assertNull(film.episodeLine)
        assertEquals("1 hr 32 min", film.length)
        assertNull("no length known", episode.length)
    }

    @Test fun `lengths in words`() {
        assertEquals(listOf("45 min", "1 hr", "2 hr 5 min"), listOf(45L, 60L, 125L).map(::minutesInWords))
    }
}
