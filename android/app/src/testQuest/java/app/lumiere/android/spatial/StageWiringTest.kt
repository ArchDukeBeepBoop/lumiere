package app.lumiere.android.spatial

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * How the stage is wired, read from its source, since no headset runs here: what must happen every frame,
 * and the order the screen is unmade in. As KeptTest reads the app's own source for what must stay.
 */
class StageWiringTest {
    private fun source(name: String): String =
        listOf("src/quest/java/app/lumiere/android/spatial", "app/src/quest/java/app/lumiere/android/spatial")
            .map { File(it, name) }.first { it.exists() }.readText()

    /** [fn]'s body in [text]: from its declaration to the next function at the class's own indent. */
    private fun body(text: String, fn: String): String {
        val start = text.indexOf(fn).also { assertTrue("no $fn", it >= 0) }
        val ends = listOf("\n    fun ", "\n    private fun ").map { text.indexOf(it, start + fn.length) }.filter { it >= 0 }
        return text.substring(start, ends.minOrNull() ?: text.length)
    }

    // Ten times a second, the screen slid off a place's drawn one and snapped back as you leaned.
    @Test fun `regression - the screen keeps to the drawn one every frame, not on the stage's tick`() {
        val stage = source("TheaterStage.kt")
        assertFalse("the screen follows your head in tick()", body(stage, "fun tick()").contains("follow.tick("))
        assertTrue(body(stage, "fun followHead()").contains("follow.tick("))
        assertTrue("EachFrame drives followHead", source("LumiereSpace.kt").contains("EachFrame { theater?.followHead() }"))
    }

    // ExoPlayer's clearVideoSurface waits for the decoder to stop drawing; unmaking the screen first could leave it drawing there.
    @Test fun `regression - the player lets go of the screen's surface before the screen is unmade`() {
        val clear = body(source("TheaterStage.kt"), "private fun clearScreen()")
        val letGo = clear.indexOf("clearVideoSurface(")
        val unmade = clear.indexOf("screen?.let { runCatching { it.destroy() } }")
        assertTrue("let go at $letGo, unmade at $unmade", letGo in 0 until unmade)
    }
}
