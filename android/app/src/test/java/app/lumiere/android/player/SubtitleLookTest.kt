package app.lumiere.android.player

import app.lumiere.android.PrefNames
import app.lumiere.android.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleLookTest {
    @Test fun `the italics are offered under their name, in a face of their own, with its licence`() {
        assertEquals("Italic", PrefNames.LOOKS[SubtitleStyle.ITALIC])
        assertEquals("a look nobody can choose, or a name with no look", 4, PrefNames.LOOKS.size)
        assertTrue(Sources.file("main/res/font/source_sans_semibold_italic.ttf").length() > 100_000)
        assertTrue("SIL OPEN FONT LICENSE" in Sources.file("main/assets/licences/SourceSansPro.txt").readText())
        assertTrue("drawn as tall as the others", SubtitleStyle.larger(SubtitleStyle.ITALIC) > SubtitleStyle.larger(0))
    }
}
