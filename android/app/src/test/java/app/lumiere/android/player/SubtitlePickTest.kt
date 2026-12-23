package app.lumiere.android.player

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlePickTest {
    private data class T(val label: String, val lang: String?)
    private val signs = T("Signs & Songs / KawaSubs", "en")
    private val full = T("Full Subtitles / KawaSubs", "en")
    private val french = T("Français", "fr")

    @Test fun theFullTrackIsMeantOverSignsAndSongs() {
        assertEquals(full, SubtitlePick.full(listOf(signs, full), { it.label }))
        assertEquals(full, SubtitlePick.better(listOf(signs, full, french), signs, { it.label }, { it.lang }))
    }

    @Test fun aFullTrackChosenIsLeftAlone() {
        assertNull(SubtitlePick.better(listOf(signs, full), full, { it.label }, { it.lang }))
    }

    @Test fun signsAloneStay() {
        // No full track in its language: the signs track is what there is.
        assertNull(SubtitlePick.better(listOf(signs, french), signs, { it.label }, { it.lang }))
        assertEquals(signs, SubtitlePick.full(listOf(signs), { it.label }))
    }

    /** regression: the menus said "English · English subs", and "English · ENG" for a file beside the video. */
    @Test fun `regression - a track says its language once`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        try {
            fun name(language: String?, title: String?, channels: Int = 0, forced: Boolean = false) = trackName(language, title, channels, forced)
            assertEquals("English subs", name("en", "English subs"))
            assertEquals("Spanish[LAT]", name("es", "Spanish[LAT]"))
            assertEquals("English", name("en", "ENG"))
            assertEquals("English", name("en", "English"))
            assertEquals("English · Signs & Songs", name("en", "Signs & Songs"))
            assertEquals("English · Commentary · 5.1", name("en", "Commentary", channels = 6))
            assertEquals("Japanese · Stereo", name("ja", null, channels = 2))
            assertEquals("Forced", name(null, " ", forced = true))
            assertEquals("Track", name(null, null))
        } finally { Locale.setDefault(before) }
    }
}
