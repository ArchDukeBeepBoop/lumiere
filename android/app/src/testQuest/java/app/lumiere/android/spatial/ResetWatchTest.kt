package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResetWatchTest {
    private val ahead = Vector3(0f, 0f, 1f)

    @Test fun aHeadTurnOrAStepIsNotAReset() {
        val turned = Vector3(sin(0.3f), 0f, cos(0.3f))   // 17°
        assertFalse(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0.05f, 0f, 0f), turned))
    }

    @Test fun aSuddenTurnOrJumpIsAReset() {
        assertTrue(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0f), Vector3(1f, 0f, 0f)))
        assertTrue(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0.8f, 0f, 0f), ahead))
    }

    // Back from the Meta menu, or the headset put on again, facing elsewhere: the place swung round to the new gaze.
    @Test fun `regression - a turn made while the app stood still is not a Reset View`() {
        val right = Vector3(1f, 0f, 0f)
        assertFalse(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0f), right, gapMs = 2_000))
        assertFalse(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0.8f, 0f, 0f), ahead, gapMs = ResetWatch.MAX_GAP_MS + 1))
        // The same turn a tick apart is still one.
        assertTrue(ResetWatch.isReset(Vector3(0f), ahead, Vector3(0f), right, gapMs = 110))
    }
}
