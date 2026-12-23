package app.lumiere.android.tv

import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguagesTest {
    private fun s(type: String, lang: String?, default: Boolean = false) =
        MediaStream(index = 0, type = type, language = lang, title = null, codec = null, isDefault = default, isExternal = false)
    private val streams = listOf(s("Video", null), s("Audio", "ja", default = true), s("Audio", "en"), s("Audio", "ja"),
        s("Subtitle", "en"), s("Subtitle", null), s("Subtitle", "en"))

    @Test fun `each language once, in the file's order, unnamed tracks left out`() {
        assertEquals(listOf("ja", "en"), Languages.of(streams, "Audio"))
        assertEquals(listOf("en"), Languages.of(streams, "Subtitle"))
    }

    @Test fun `the audio chip names what was chosen, else the file's own`() {
        Locale.setDefault(Locale.ENGLISH)
        assertEquals("Japanese", Languages.audioLabel(null, streams))
        assertEquals("English", Languages.audioLabel("en", streams))
        assertNull(Languages.audioLabel(null, listOf(s("Video", null))))
    }

    @Test fun `the subtitle chip says off, a language, or nothing chosen yet`() {
        Locale.setDefault(Locale.ENGLISH)
        assertEquals("Subtitles off", Languages.subtitleLabel("off"))
        assertEquals("English subtitles", Languages.subtitleLabel("en"))
        assertEquals("Subtitles", Languages.subtitleLabel(null))
    }

    @Test fun `regression - a chosen track that names no language is not a language of its own`() {
        assertEquals("Subtitles", Languages.subtitleLabel(Prefs.UNNAMED))
        assertEquals("Japanese", Languages.audioLabel(Prefs.UNNAMED, streams))
    }

    /** A film's choice of tracks was never remembered: only a show's was. */
    @Test fun `regression - a film's tracks are filed under the film, an episode's under its show`() {
        assertEquals("film", Languages.key(Item(id = "film", name = "f", type = "Movie")))
        assertEquals("show", Languages.key(Item(id = "ep", name = "e", type = "Episode", seriesId = "show")))
    }
}

class SeasonCoverTest {
    private val show = Item(id = "show", name = "Show", type = "Series", primaryTag = "aaa")
    private fun season(tag: String?) = Item(id = "s", name = "Season", type = "Season", primaryTag = tag)

    @Test fun `a season with its own picture shows it beside its episodes`() = assertEquals("bbb", ownCover(season("bbb"), show))

    @Test fun `none, or the show's own standing in, shows nothing`() {
        assertNull(ownCover(season(null), show))
        assertNull(ownCover(season("aaa"), show))
    }
}
