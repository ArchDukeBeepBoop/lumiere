package app.lumiere.android

import app.lumiere.android.ui.QuestTabs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseRulesTest {
    private val app = File("proguard-rules.pro").takeIf { it.exists() } ?: File("app/proguard-rules.pro")

    /**
     * regression: R8 stripped Media3's effects pipeline, which libass's burned-in subtitles build by
     * reflection — in the released app the video renderer failed at once (NoSuchMethodException:
     * DefaultVideoFrameProcessor$Factory$Builder.<init>) and the TV's "Burn subtitles in" never worked.
     */
    @Test fun `regression - the release keeps Media3's effects pipeline`() {
        val rules = app.readLines().map { it.trim() }.filterNot { it.startsWith("#") }
        assertTrue("proguard-rules.pro must keep androidx.media3.effect", rules.any { it.startsWith("-keep class androidx.media3.effect.**") })
    }

    /** regression: the Quest's tabs said Movies and TV Shows for pages that weren't those. */
    @Test fun `regression - the Quest's tabs are Home, Library, Music and Search`() {
        assertEquals(listOf("Home", "Library", "Music", "Search"), QuestTabs.MAIN)
        assertFalse(QuestTabs.MAIN.any { it == "Movies" || it == "TV Shows" })
    }
}
