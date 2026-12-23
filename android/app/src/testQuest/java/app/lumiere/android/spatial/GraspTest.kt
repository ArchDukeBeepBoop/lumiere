package app.lumiere.android.spatial

import app.lumiere.android.QuestPlaces
import app.lumiere.android.Sources
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a closing hand takes, and where it goes. */
class GraspTest {
    private val eye = Vector3(0f, 1.2f, 0f)
    private val frame = HandReach.Frame(eye, Vector3(0f, 0f, 1f), 0f)

    /** The bar within reach, made as the stage makes it. */
    private val bar: Grasp.Body = HandReach.bar(HandReach.Mode.TOUCH).let { s ->
        val at = frame.at(s)
        Grasp.Body(1, Pose(at, Grasp.facing(at, eye)), FilmBar.WIDTH_M * s.scale, FilmBar.WIDTH_M / FilmBar.ASPECT * s.scale)
    }
    /** A screen floating in your room. */
    private val screen = Vector3(0f, 1.3f, 2.5f).let { at -> Grasp.Body(2, Pose(at, Grasp.facing(at, eye)), 1.6f, 0.9f) }

    private fun towardEye(b: Grasp.Body, m: Float) = b.pose.t + (eye - b.pose.t).normalize() * m
    private fun angle(a: Vector3, b: Vector3) = Math.toDegrees(acos(a.normalize().dot(b.normalize()).coerceIn(-1f, 1f)).toDouble())

    @Test fun `regression - a hand closed over the bar's face takes it, not only at handles round its edges`() {
        val hand = towardEye(bar, 0.03f)
        val taken = Grasp.take(listOf(screen, bar), hand, (bar.pose.t - hand).normalize(), eye)
        assertEquals(bar, taken?.body)
        assertTrue("in hand, not from afar", taken!!.near)
    }

    @Test fun `a hand just past an edge takes it, a hand well clear of it doesn't`() {
        val pastRight = bar.pose * Vector3(bar.widthM / 2 + 0.05f, 0f, -0.02f)
        assertNotNull(Grasp.around(bar, pastRight))
        val clear = bar.pose * Vector3(bar.widthM / 2 + 0.20f, 0f, -0.02f)
        assertNull(Grasp.around(bar, clear))
        // Nor one well before its face: a fist made in the air between you and it.
        assertNull(Grasp.around(bar, towardEye(bar, 0.2f)))
    }

    // As told by the headset on 2026-12-23: a fist made under the bar, 18 cm below its middle and 12 cm before it.
    @Test fun `regression - a hand reaching up from under the bar takes it, one in your lap doesn't`() {
        val under = bar.pose * Vector3(0.02f, -0.18f, -0.12f)
        assertEquals(true, Grasp.take(listOf(screen, bar), under, Vector3(0f, 1f, 0f), eye)?.near)
        assertEquals("16 cm before it", true, Grasp.take(listOf(screen, bar), bar.pose * Vector3(-0.01f, -0.10f, -0.165f), Vector3(0f, 1f, 0f), eye)?.near)
        assertNull(Grasp.take(listOf(screen, bar), bar.pose * Vector3(0.01f, -0.32f, 0.04f), Vector3(0f, 1f, 0f), eye))
        assertNull("not from as far above", Grasp.around(bar, bar.pose * Vector3(0.02f, 0.21f, -0.12f)))
    }

    @Test fun `pointed at from your seat with the hand raised the screen is taken from afar`() {
        // The arm out toward it: beyond the bar, which a hand at it would take instead.
        val hand = Vector3(0.15f, 1.1f, 0.5f)
        assertNull(Grasp.around(bar, hand))
        val taken = Grasp.take(listOf(screen, bar), hand, (screen.pose.t - hand).normalize(), eye)
        assertEquals(screen, taken?.body)
        assertFalse(taken!!.near)
        // Pointing beside it takes nothing.
        assertNull(Grasp.take(listOf(screen), hand, (screen.pose.t + Vector3(1.5f, 0f, 0f) - hand).normalize(), eye))
    }

    // A relaxed hand curls on its own, and a lap is where it rests: the screen it happened to point at moved.
    @Test fun `regression - a hand resting in your lap never takes what it happens to point at`() {
        val lap = Vector3(0.15f, eye.y - 0.6f, 0.3f)
        assertNull(Grasp.take(listOf(screen), lap, (screen.pose.t - lap).normalize(), eye))
    }

    @Test fun `a hand closing at your face, on a cup or your glasses, doesn't take the screen beyond it`() {
        val mouth = eye + Vector3(0.05f, -0.10f, 0.12f)
        assertNull(Grasp.take(listOf(screen), mouth, (screen.pose.t - mouth).normalize(), eye))
        val reaching = eye + Vector3(0.05f, -0.10f, 0.35f)
        assertNotNull(Grasp.take(listOf(screen), reaching, (screen.pose.t - reaching).normalize(), eye))
    }

    @Test fun `what the hand is round wins over what it points at, and the nearest face first`() {
        val hand = towardEye(bar, 0.02f)
        // Pointing at the screen while round the bar: the bar.
        assertEquals(bar, Grasp.take(listOf(screen, bar), hand, (screen.pose.t - hand).normalize(), eye)?.body)
        val behind = bar.copy(key = 3, pose = Pose(bar.pose.t + (bar.pose.t - eye).normalize() * 0.08f, bar.pose.q))
        assertEquals(bar, Grasp.take(listOf(behind, bar), hand, (bar.pose.t - hand).normalize(), eye)?.body)
    }

    @Test fun `held near it goes where the hand goes`() {
        val from = Pose(towardEye(bar, 0.03f), Quaternion.fromDirection(Vector3(0f, 0f, 1f)))
        val now = Pose(from.t + Vector3(-0.12f, 0.05f, 0.02f), Quaternion.fromDirection(Vector3(0.3f, 0.2f, 1f).normalize()))
        val at = Grasp.carried(bar.pose.t, from, now, near = true)
        assertEquals(0f, (at - (bar.pose.t + Vector3(-0.12f, 0.05f, 0.02f))).length(), 1e-5f)
    }

    @Test fun `held from afar it swings with where the hand points, keeping its distance from the hand`() {
        val hand = Vector3(0.15f, 1.1f, 0.5f)
        val d0 = (screen.pose.t - hand).normalize()
        val turned = Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), 10f) * d0
        val at = Grasp.carried(screen.pose.t, Pose(hand, Quaternion.fromDirection(d0)), Pose(hand, Quaternion.fromDirection(turned)), near = false)
        assertEquals((screen.pose.t - hand).length(), (at - hand).length(), 1e-3f)
        assertEquals(0.0, angle(at - hand, turned), 0.5)
        assertEquals(10.0, angle(at - hand, d0), 0.5)
    }

    @Test fun `what's carried keeps a sensible distance from your eyes`() {
        val tooNear = eye + Vector3(0f, 0f, 0.1f)
        assertEquals(Grasp.CONTROLS_NEAREST_M, (Grasp.kept(tooNear, eye, Grasp.CONTROLS_NEAREST_M, Grasp.CONTROLS_FARTHEST_M) - eye).length(), 1e-4f)
        val tooFar = eye + Vector3(0f, 0f, 40f)
        assertEquals(Grasp.SCREEN_FARTHEST_M, (Grasp.kept(tooFar, eye, Grasp.SCREEN_NEAREST_M, Grasp.SCREEN_FARTHEST_M) - eye).length(), 1e-3f)
        val fine = eye + Vector3(0.1f, -0.2f, 0.4f)
        assertEquals(fine, Grasp.kept(fine, eye, Grasp.CONTROLS_NEAREST_M, Grasp.CONTROLS_FARTHEST_M))
    }

    @Test fun `what's carried turns to face you`() {
        val at = Vector3(0.5f, 0.9f, 0.6f)
        val q = Grasp.facing(at, eye)
        assertEquals(0.0, angle(q * Vector3(0f, 0f, 1f), at - eye), 0.1)
    }

    @Test fun `smoothing is the same however fast the frames come`() {
        val one = Grasp.ease(1f / 36, Grasp.FAR_TAU_S)
        val half = Grasp.ease(1f / 72, Grasp.FAR_TAU_S)
        assertEquals(one, 1f - (1f - half) * (1f - half), 1e-5f)
        assertEquals(0f, Grasp.ease(0f, Grasp.NEAR_TAU_S), 0f)
        assertTrue("a slow frame still nearly catches up", Grasp.ease(0.2f, Grasp.FAR_TAU_S) > 0.95f)
    }

    @Test fun `a place read back from where it was laid out is the place laid out, leaning back or not`() {
        for (degrees in listOf(0f, 20f, 40f)) for (yaw in listOf(0.0, 1.1, -2.5)) {
            val f = HandReach.Frame(eye, Vector3(sin(yaw).toFloat(), 0f, cos(yaw).toFloat()), degrees)
            val s = HandReach.Spot(0.4f, -0.25f, 0.12f)
            val back = f.spotOf(f.at(s))
            assertEquals(s.aheadM, back.aheadM, 1e-4f); assertEquals(s.upM, back.upM, 1e-4f); assertEquals(s.rightM, back.rightM, 1e-4f)
        }
    }

    @Test fun `regression - the controls carried somewhere are laid out there again, what opens over the bar with them`() {
        val start = HandReach.bar(HandReach.Mode.TOUCH)
        val setDown = frame.spotOf(bar.pose.t + Vector3(-0.15f, 0.06f, -0.04f))
        val n = HandReach.Nudge.between(start, setDown)
        // Laid out again (a new film, a new place), the bar goes where it was set down...
        assertEquals(0f, (frame.at(start.moved(n)) - (bar.pose.t + Vector3(-0.15f, 0.06f, -0.04f))).length(), 1e-4f)
        // ...and the menu keeps its place over the bar's right end.
        val menu = HandReach.menu(HandReach.Mode.TOUCH)
        assertEquals(0f, ((frame.at(menu.moved(n)) - frame.at(start.moved(n))) - (frame.at(menu) - frame.at(start))).length(), 1e-4f)
    }

    @Test fun `where the controls were carried is kept as three distances, and nothing odd is read back`() {
        val n = HandReach.Nudge(-0.04f, 0.06f, -0.15f)
        assertEquals(n, HandReach.Nudge.read(n.saved()))
        assertTrue(HandReach.Nudge.read(null).isNone)
        assertTrue(HandReach.Nudge.read("a,b,c").isNone)
        assertTrue(HandReach.Nudge.read("0.1,0.2").isNone)
        assertTrue("thrown behind you is no place to keep", HandReach.Nudge.read("0.1,0.2,9").isNone)
    }

    @Test fun `the theater and Settings keep the carried controls under the same names`() {
        assertEquals(QuestPlaces.MOVED_KEYS.sorted(), HandReach.Mode.entries.map { ScreenPlace.movedKey(it) }.sorted())
    }

    // The SDK gives an app a hand's pinches alone, and its own palm grab never once fired on these panels.
    @Test fun `regression - what a hand carries is taken by its fingers closing, asked every frame`() {
        val carry = Sources.quest("Carry.kt")
        assertTrue(carry.contains("Fist() }.follow(joints, nowMs)"))
        assertTrue("only as it closes", carry.contains("if (closing.follow(e.id, shut) && hold == null) take("))
        val stage = Sources.quest("TheaterStage.kt")
        assertTrue(Regex("fun eachFrame\\(\\) \\{[^}]*carry\\.frame\\(\\)").containsMatchIn(stage))
        // What pops up is laid out from the bar, wherever it was carried.
        assertTrue(stage.contains("StagePops(scene) { s -> barFrame?.let { f -> f.at(s.moved(place.moved(HandReach.now)))"))
        assertTrue(Sources.quest("StagePops.kt").contains("val pose = layout(s) ?:"))
    }
}
