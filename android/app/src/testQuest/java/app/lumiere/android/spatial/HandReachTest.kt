package app.lumiere.android.spatial

import app.lumiere.android.Sources
import app.lumiere.android.player.Theater
import com.meta.spatial.runtime.ButtonBits
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An index finger presses buttons, and the whole hand grabs what floats. */
class HandReachTest {
    private val touch = HandReach.Mode.TOUCH
    private val ray = HandReach.Mode.RAY

    /** What you press, as laid out (dp wide) and as made (metres wide, tall). */
    private class Pressable(val name: String, val spot: HandReach.Spot, val widthDp: Float, val widthM: Float, val heightM: Float) {
        val w get() = widthM * spot.scale
        val h get() = heightM * spot.scale
        /** The farthest corner from your eyes: the panel faces you, so its corners are off its middle square to your line of sight. */
        val farthestM get() = sqrt(spot.distanceM * spot.distanceM + (w / 2) * (w / 2) + (h / 2) * (h / 2))
        val elevationDeg get() = Math.toDegrees(asin(spot.upM / spot.distanceM).toDouble()).toFloat()
        val bottomDeg get() = elevationDeg - HandReach.halfDeg(h)
    }

    private fun pressables(mode: HandReach.Mode) = listOf(
        Pressable("bar", HandReach.bar(mode), FilmBar.WIDTH_DP, FilmBar.WIDTH_M, FilmBar.WIDTH_M / FilmBar.ASPECT),
        Pressable("menu", HandReach.menu(mode), BarMenu.WIDTH_DP, BarMenu.WIDTH_M, BarMenu.HEIGHT_M),
        Pressable("Where to Watch", HandReach.picker(mode), PlacePicker.WIDTH_DP, PlacePicker.WIDTH_M, PlacePicker.HEIGHT_M),
    )

    @Test fun `regression - with hands alone the film's controls are within a fingertip's reach`() {
        for (p in pressables(touch)) {
            assertEquals("${p.name}'s middle at Horizon OS's touch distance", HandReach.TOUCH_M, p.spot.distanceM, 0.02f)
            assertTrue("${p.name}'s far corner ${p.farthestM} m from your eyes", p.farthestM <= 0.55f)
        }
        assertTrue("the bar under your eye line", HandReach.bar(touch).upM < 0f)
        // Why: where a ray finds it, the bar is twice as far as a hand reaches.
        assertTrue(HandReach.bar(ray).distanceM > 0.8f)
    }

    @Test fun `with hands alone every button is 22 mm or more under a fingertip`() {
        for (p in pressables(touch)) {
            val mm = Pointed.TARGET_DP * p.w / p.widthDp * 1000f
            assertTrue("${p.name}'s smallest button is $mm mm", mm >= 21.9f)
        }
    }

    @Test fun `within reach nothing that opens over the bar covers it`() {
        val bar = pressables(touch)[0]
        val top = HandReach.barTopDeg()
        assertEquals(top, bar.elevationDeg + HandReach.halfDeg(bar.h), 0.01f)
        val menu = pressables(touch)[1]
        assertTrue("menu foot ${menu.bottomDeg}° vs bar top $top°", menu.bottomDeg >= top + 1f)
        val p = HandReach.pause(touch)
        val pauseFoot = Math.toDegrees(asin(p.upM / p.distanceM).toDouble()).toFloat() - HandReach.halfDeg(PauseCard.HEIGHT_M * p.scale)
        assertTrue("pause card foot $pauseFoot° vs bar top $top°", pauseFoot >= top + 1f)
        // The menu's right end over the bar's, as with a ray.
        val menuRight = Math.toDegrees(atan2(menu.spot.rightM, menu.spot.aheadM).toDouble()).toFloat() + HandReach.halfDeg(menu.w)
        assertEquals(HandReach.halfDeg(bar.w), menuRight, 0.5f)
    }

    @Test fun `regression - Where to Watch within reach never opens over a bar still there to take the fingertip`() {
        val picker = pressables(touch)[2]
        val bar = pressables(touch)[0]
        // It stands where the bar does...
        assertTrue(picker.bottomDeg <= bar.elevationDeg)
        // ...so the bar isn't there while it's open: faded, it would still take the touch.
        PlacePicker.open = true
        try { assertFalse(HandReach.barShown(touch, FilmBar.covered())) } finally { PlacePicker.open = false }
        assertTrue(HandReach.barShown(touch, covered = false))
        // With a ray the faded bar stays, as ever, clear of the picker.
        assertTrue(HandReach.barShown(ray, covered = true))
        assertTrue(PickerReach.isClear)
    }

    @Test fun `with a controller everything is where it always was`() {
        assertEquals(HandReach.Spot(TheaterStage.BAR_M, -TheaterStage.BAR_BELOW_M), HandReach.bar(ray))
        assertEquals(HandReach.Spot(TheaterStage.MENU_M, -(TheaterStage.BAR_BELOW_M - BarMenu.HEIGHT_M / 2 - 0.08f),
            FilmBar.WIDTH_M / 2 - BarMenu.WIDTH_M / 2), HandReach.menu(ray))
        assertEquals(HandReach.Spot(TheaterStage.BAR_M,
            -(TheaterStage.BAR_BELOW_M - FilmBar.WIDTH_M / FilmBar.ASPECT / 2 - PauseCard.HEIGHT_M / 2 - 0.03f)), HandReach.pause(ray))
        assertEquals(HandReach.Spot(TheaterStage.PICKER_M, -TheaterStage.PICKER_BELOW_M), HandReach.picker(ray))
        for (s in listOf(HandReach.bar(ray), HandReach.menu(ray), HandReach.pause(ray), HandReach.picker(ray))) assertEquals(1f, s.scale, 0f)
    }

    @Test fun `a controller in use points, hands alone touch, and neither keeps what was`() {
        assertEquals(ray, HandReach.mode(handsActive = true, controllersActive = true))
        assertEquals(ray, HandReach.mode(handsActive = false, controllersActive = true))
        assertEquals(touch, HandReach.mode(handsActive = true, controllersActive = false))
        assertNull(HandReach.mode(handsActive = false, controllersActive = false))
    }

    // A landscape's screen rides with your head every frame (HeadFollow): a grab moved it, and the next frame put it back.
    @Test fun `regression - a screen that rides with your head or stands on a wall is never handed to a grab`() {
        for (p in Place.entries) {
            if (p.stereo || p.drawn != null) assertFalse("$p", HandReach.grabbable(p, mounted = false))
            assertFalse("$p on your wall", HandReach.grabbable(p, mounted = true))
        }
        for (p in listOf(Place.ROOM, Place.SPACE, Place.DARK)) assertTrue("$p", HandReach.grabbable(p, mounted = false))
    }

    // A screen hung on your room's wall (TV Mode) stopped the one floating in Space or The Dark from being carried.
    @Test fun `regression - a screen floating in Space or The Dark is carried though one hangs on your room's wall`() {
        val hung = ScreenPlace.Mount("a wall", 0f, 0f)
        fun carried(p: Place, m: ScreenPlace.Mount?) = HandReach.grabbable(p, mounted = ScreenPlace.mountIn(p, m) != null)
        for (p in listOf(Place.SPACE, Place.DARK)) assertTrue("$p", carried(p, hung))
        assertFalse("your room's own stays on its wall", carried(Place.ROOM, hung))
        assertTrue(carried(Place.ROOM, null))
    }

    @Test fun `a pinch never carries the screen, only the whole hand or a controller grip`() {
        val stage = Sources.quest("TheaterStage.kt")
        assertTrue("the screen's carry is decided by where it floats", stage.contains("screenCarried = HandReach.grabbable(where, mounted = place.mountHere != null)"))
        assertFalse("the toolkit's pinch grab is gone", stage.contains("GrabbableType.FACE"))
        // An index pinch is A or X on a hand, a trigger on a controller.
        val pinches = ButtonBits.ButtonA or ButtonBits.ButtonX or ButtonBits.ButtonTriggerL or ButtonBits.ButtonTriggerR
        assertEquals("a pinch never carries", 0, Carry.SQUEEZE and pinches)
    }

    @Test fun `the stage lays out the bar and what pops up by how you reach, every tick`() {
        val stage = Sources.quest("TheaterStage.kt")
        assertTrue(stage.contains("HandReach.bar(HandReach.now)"))
        assertTrue(Regex("fun tick\\(\\) \\{\\s+watchForReset\\(\\)\\s+reach\\(\\)").containsMatchIn(stage))
        val pops = Sources.quest("StagePops.kt")
        for (s in listOf("HandReach::menu", "HandReach::pause", "HandReach::picker", "p.spot(HandReach.now)")) assertTrue(s, pops.contains(s))
    }

    @Test fun `regression - a fingertip's press just after the faded bar wakes is taken, not swallowed`() {
        PlacePicker.open = false; Theater.chromeUp = false
        FilmBar.up = false
        FilmBar.wake()
        assertTrue("up at once, not at the panel's next look", FilmBar.isUp)
        // Covered, it stays down: the bar steps aside for Where to Watch.
        FilmBar.up = false; PlacePicker.open = true
        try { FilmBar.wake(); assertFalse(FilmBar.isUp) } finally { PlacePicker.open = false; FilmBar.up = true }
    }

    @Test fun `a press is seen, the control giving a little and brightening`() {
        assertTrue(Pointed.light(0.10f, over = true, pressed = true) > Pointed.light(0.10f, over = true))
        assertTrue(Pointed.scale(over = true, pressed = true) < 1f)
        assertTrue(Pointed.scale(over = true, pressed = false) > 1f)
        assertEquals(1f, Pointed.scale(over = false, pressed = false), 0f)
        assertEquals(1f, Pointed.light(0.95f, over = true, pressed = true), 0f)
    }
}
