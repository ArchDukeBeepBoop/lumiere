package app.lumiere.android.tv

import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguagesTest {
    private fun s(type: String, lang: String?, default: Boolean = false) =
        MediaStream(index = 0, type = type, language = lang, title = null, codec = null, isDefault = default, isExternal = false)
    private val streams = listOf(s("Video", null), s("Audio", "ja", default = true), s("Audio", "en"), s("Audio", "JA"),
        s("Subtitle", "en"), s("Subtitle", "und"), s("Subtitle", "en"), s("Subtitle", null))

    @Test fun `each language once, in the file's order, unnamed tracks left out`() {
        assertEquals(listOf("ja", "en"), Languages.unique(streams, "Audio"))
        assertEquals(listOf("en"), Languages.unique(streams, "Subtitle"))
    }

    @Test fun `the audio chip names what was chosen, else the file's own`() {
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        assertEquals("Japanese", Languages.audioLabel(null, streams))
        assertEquals("English", Languages.audioLabel("en", streams))
        assertNull(Languages.audioLabel(null, listOf(s("Video", null))))
    }

    @Test fun `the subtitle chip says off, a language, or nothing chosen yet`() {
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        assertEquals("Subtitles off", Languages.subtitleLabel("off"))
        assertEquals("English subtitles", Languages.subtitleLabel("en"))
        assertEquals("Subtitles", Languages.subtitleLabel(null))
    }

    /** A film's choice of tracks was never remembered: only a show's was. */
    @Test fun `regression - a film's tracks are filed under the film, an episode's under its show`() {
        assertEquals("film", Languages.key(Item(id = "film", name = "f", type = "Movie")))
        assertEquals("show", Languages.key(Item(id = "ep", name = "e", type = "Episode", seriesId = "show")))
    }
}

class SeasonCoverTest {
    private val show = Item(id = "show", name = "Show", type = "Series", primaryTag = "aaa")

    @Test fun `a season with its own picture shows it beside its episodes`() {
        assertEquals("s2" to "bbb", SeasonCover.of(Item(id = "s2", name = "Season 2", type = "Season", primaryTag = "bbb"), show))
    }

    @Test fun `none, or the show's own standing in, shows nothing`() {
        assertNull(SeasonCover.of(Item(id = "s1", name = "Season 1", type = "Season"), show))
        assertNull(SeasonCover.of(Item(id = "s1", name = "Season 1", type = "Season", primaryTag = "aaa"), show))
    }
}
