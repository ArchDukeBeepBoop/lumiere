package app.lumiere.android

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseRulesTest {
    private val app = File("proguard-rules.pro").takeIf { it.exists() } ?: File("app/proguard-rules.pro")

    /** regression: R8 stripped Media3's effects, which burned-in subtitles build by reflection, so in the released app they never worked. */
    @Test fun `regression - the release keeps Media3's effects pipeline`() {
        val rules = app.readLines().map { it.trim() }.filterNot { it.startsWith("#") }
        assertTrue("proguard-rules.pro must keep androidx.media3.effect", rules.any { it.startsWith("-keep class androidx.media3.effect.**") })
    }
}
