package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StillnessTest {
    private val still = Stillness()
    private var now = 0L

    /** [seconds] of looks a tenth of a second apart; how many of them said it lies still. */
    private fun watch(seconds: Int, at: (Double) -> Vector3 = { Vector3(0f, 1f, 0f) }, tilt: (Double) -> Float = { 0f }): Int =
        (1..seconds * 10).count {
            now += 100
            val t = now / 1000.0
            val a = tilt(t)
            still.lies(at(t), Vector3(0f, 1f, a), now)
        }

    private fun worn(seconds: Int) = watch(seconds, at = { Vector3((0.004 * sin(it)).toFloat(), 1.2f, 0f) })

    // A Quest 3S has no sensor for being worn, so onHMDUnmounted never came and a private film played on.
    @Test fun `regression - a headset taken off and put down is told by its lying still, once`() {
        assertEquals(0, worn(20))
        assertEquals("not before ten seconds", 0, watch(9))
        assertEquals(1, watch(3))
        assertEquals("told once", 0, watch(30))
    }

    @Test fun `the tracking's own noise on a table is still`() {
        worn(5)
        assertEquals(1, watch(12, at = { Vector3((0.0003 * sin(it * 40)).toFloat(), 1f, 0f) }, tilt = { (0.0005 * sin(it * 31)).toFloat() }))
    }

    @Test fun `a head held as still as it can be is not`() {
        worn(5)
        // Breath, four seconds long: two millimetres, or a fifth of a degree with the head against a pillow.
        assertEquals(0, watch(120, at = { Vector3(0f, 1.2f + (0.001 * sin(it * 1.57)).toFloat(), 0f) }))
        assertEquals(0, watch(120, tilt = { (0.0018 * sin(it * 1.57)).toFloat() }))
    }

    @Test fun `a view that never moved is one not yet tracked, and closes nothing`() = assertEquals(0, watch(60))

    @Test fun `time the app stood still, or was behind another, does not count`() {
        worn(5); watch(8)
        now += 60_000
        assertFalse(still.lies(Vector3(0f, 1f, 0f), Vector3(0f, 1f, 0f), now))
        worn(5); watch(8); still.reset()
        assertEquals(0, watch(30))
        assertTrue(Stillness.STILL_MS >= 10_000)
    }
}
