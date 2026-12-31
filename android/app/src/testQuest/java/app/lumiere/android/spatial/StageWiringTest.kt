package app.lumiere.android.spatial

import app.lumiere.android.Sources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the stage and the theater are wired, read from their sources since no headset runs here. */
class StageWiringTest {
    private val stage = Sources.quest("TheaterStage.kt")
    private val space = Sources.quest("LumiereSpace.kt")

    // Ten times a second, the screen slid off a place's drawn one and snapped back as you leaned.
    @Test fun `regression - the screen keeps to the drawn one every frame, not on the stage's tick`() {
        assertFalse("the screen follows your head in tick()", Sources.body(stage, "fun tick()").contains("follow.tick("))
        assertTrue(Sources.body(stage, "fun eachFrame()").contains("follow.tick("))
        assertTrue("EachFrame drives eachFrame", space.contains("EachFrame { theater?.eachFrame() }"))
    }

    // ExoPlayer's clearVideoSurface waits for the decoder to stop drawing; unmaking the screen first could leave it drawing there.
    @Test fun `regression - the player lets go of the screen's surface before the screen is unmade`() {
        val clear = Sources.body(stage, "private fun clearScreen()")
        val letGo = clear.indexOf("clearVideoSurface(")
        val unmade = clear.indexOf(".destroy()")
        assertTrue("let go at $letGo, unmade at $unmade", letGo in 0 until unmade)
    }

    // Reset View did nothing in the cinema once a screen had been hung at home: it asked for the wall, not for this place's.
    @Test fun `regression - Reset View brings everything back in every place`() {
        val reset = Sources.body(stage, "fun resetView()")
        assertTrue(reset.contains("remake = true") && reset.contains("HandReach.Mode.TOUCH") && reset.contains("HandReach.Mode.RAY"))
        assertFalse("it asks about a wall", reset.contains("mount"))
        assertTrue("the headset's own Reset View too", space.contains("theater?.resetView()"))
    }

    // The colour was fetched again for every new seat, size or place, and the light flashed white meanwhile.
    @Test fun `regression - a film's colour is fetched once, whatever is made again`() {
        val light = Sources.body(stage, "private fun lightFrom(")
        val kept = light.indexOf("filmColour?.takeIf { it.first == itemId }")
        assertTrue("kept at $kept", kept in 0 until light.indexOf("FilmLight.fetch("))
    }

    // The lobby shares the theater's process: hooks left behind held the closed theater, and its stage took the next grab.
    @Test fun `regression - closing the theater lets go of everything that outlives it`() {
        val close = Sources.body(stage, "fun close()")
        for (hook in listOf("Theater.menu = null", "Theater.barButton = null", "PlacePicker.close()", "FilmBar.close()", "BarMenu.close()")) assertTrue(hook, close.contains(hook))
        assertTrue(Sources.body(space, "override fun onDestroy()").contains("theater?.close()"))
    }

    // Android destroyed the last theater after the next film's had opened, and that turned the new one off: a black room.
    @Test fun `regression - a theater closing late leaves the next one's hooks alone`() {
        assertTrue(space.contains("latest = this"))
        assertTrue(Sources.body(space, "override fun onDestroy()").contains("if (isFinishing && latest === this)"))
    }

    // Notices were drawn in the player's window, which is hidden during a film: "TV Mode" never said it had pinned the screen instead.
    @Test fun `regression - what the theater has to say is shown on the film's bar`() {
        assertTrue(stage.contains("= Notice.show(title, detail)"))
        val bar = Sources.quest("FilmBar.kt")
        assertTrue("its words", bar.contains("val notice = Notice.current"))
        assertTrue("the bar comes up for it", bar.contains("Notice.current != null) wake()"))
    }

    @Test fun `regression - pressing a paused film's card plays it`() {
        assertTrue(Regex("""\.pointed\([^\n]*label = "Play", lifts = false\) \{ Theater\.player\?\.play\(\)""").containsMatchIn(Sources.quest("PauseCard.kt")))
    }

    // Each card was a 64 MB picture read whole on the main thread and shrunk to 170 px: Where to Watch opened late, and soft.
    @Test fun `regression - a place's card is cut out of its picture off the main thread`() {
        val picker = Sources.quest("PlacePicker.kt")
        assertTrue(picker.contains("withContext(decoding)") && picker.contains("BitmapRegionDecoder.newInstance("))
        assertFalse(picker.contains("BitmapFactory.decodeResource("))
        assertTrue("let go of with the theater", Sources.body(picker, "fun close()").contains("cards.clear()"))
    }

    // A private film went on for whoever put the headset on next.
    @Test fun `regression - a private film closes as the headset comes off, and one not yet known counts as private`() {
        // Told by the headset, by its lying still where it can't tell, or by its going to sleep.
        assertTrue(Sources.body(space, "override fun onHMDUnmounted()").contains("closePrivate("))
        assertTrue(Sources.body(space, "private fun watchForStillness()").contains("closePrivate("))
        assertTrue("it is watched", space.contains("runCatching { watchForStillness() }"))
        assertTrue(Sources.body(space, "override fun onStop()").contains("isInteractive) closePrivate("))
        val off = Sources.body(space, "private fun closePrivate(why: String)")
        assertTrue(off.contains("if (!closes || !Theater.isPrivate()) return"))
        assertTrue("the room behind it too", off.contains("Front.app.takenOff()"))
        assertTrue("its place kept", off.contains("Theater.leave?.invoke() ?: finishAndRemoveTask()"))
        assertTrue(Sources.main("player/Theater.kt").contains("Theater.isPrivate = { film.item == null || film.isPrivate }"))
    }
}
