package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Leaning back: everything before you tipped up together about your eyes, nothing moved relative to the rest. */
class ReclineTest {
    private val eye = Vector3(0.3f, 1.1f, -0.4f)
    private val ahead = Vector3(0.6f, 0f, 0.8f)   // level, length 1, not along an axis

    private fun len(v: Vector3) = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
    private fun close(a: Vector3, b: Vector3, msg: String) {
        assertEquals("$msg x", a.x, b.x, 1e-4f); assertEquals("$msg y", a.y, b.y, 1e-4f); assertEquals("$msg z", a.z, b.z, 1e-4f)
    }

    @Test fun uprightMovesNothing() {
        close(eye + ahead * 3f + Vector3(0f, -0.05f, 0f), Recline.at(eye, ahead, 3f, -0.05f, degrees = 0f), "screen")
        close(ahead, Recline.facing(ahead, 0f), "facing")
    }

    @Test fun everyoneStartsUpright() = assertEquals(0f, Recline.degrees(Recline.START), 0f)

    @Test fun reclinedRaisesTheScreenByItsAngleAndKeepsItsDistance() {
        val flat = Recline.at(eye, ahead, 3f, 0f, degrees = 0f) - eye
        val tipped = Recline.at(eye, ahead, 3f, 0f, degrees = Recline.degrees(2)) - eye
        assertEquals(len(flat), len(tipped), 1e-4f)
        val up = Math.toDegrees(atan2(tipped.y.toDouble(), sqrt((tipped.x * tipped.x + tipped.z * tipped.z).toDouble())))
        assertEquals(40.0, up, 1e-3)
        // Still straight ahead of you, only higher: no drift to a side.
        assertEquals(0f, tipped.x * ahead.z - tipped.z * ahead.x, 1e-4f)
        // And it faces you along that line.
        val f = Recline.facing(ahead, 40f)
        close(tipped * (1f / len(tipped)), f, "faces you")
    }

    @Test fun theBarStaysUnderTheScreenAsFarBelowItInYourView() {
        fun angleBetween(a: Vector3, b: Vector3): Double {
            val d = (a.x * b.x + a.y * b.y + a.z * b.z) / (len(a) * len(b))
            return Math.toDegrees(acos(d.coerceIn(-1f, 1f).toDouble()))
        }
        val upright = angleBetween(Recline.at(eye, ahead, 3f, -0.05f, degrees = 0f) - eye,
            Recline.at(eye, ahead, TheaterStage.BAR_M, -TheaterStage.BAR_BELOW_M, degrees = 0f) - eye)
        for (deg in listOf(20f, 40f)) {
            val screen = Recline.at(eye, ahead, 3f, -0.05f, degrees = deg) - eye
            val bar = Recline.at(eye, ahead, TheaterStage.BAR_M, -TheaterStage.BAR_BELOW_M, degrees = deg) - eye
            val menu = Recline.at(eye, ahead, TheaterStage.MENU_M, -0.2f, 0.1f, degrees = deg) - eye
            assertEquals("bar as far under the screen at $deg°", upright, angleBetween(screen, bar), 1e-2)
            assertTrue("bar below the screen at $deg°", bar.y < screen.y)
            assertEquals("menu keeps its distance at $deg°", len(Recline.at(eye, ahead, TheaterStage.MENU_M, -0.2f, 0.1f, degrees = 0f) - eye), len(menu), 1e-4f)
        }
    }

    @Test fun somethingToYourSideStaysAtYourSide() {
        val right = Vector3(-ahead.z, 0f, ahead.x)
        val p = Recline.at(eye, ahead, 0f, 0f, 0.5f, degrees = 40f) - eye
        close(right * 0.5f, p, "across")
    }
}
