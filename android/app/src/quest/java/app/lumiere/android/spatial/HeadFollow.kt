package app.lumiere.android.spatial

import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Vector3
import com.meta.spatial.toolkit.Transform

/**
 * A screen that keeps its place in a picture round you: a 360° picture is
 * drawn as far off as the sky, so as you lean it comes with you, and a screen
 * standing still in the room slid off the screen drawn in it — a degree for
 * every ten centimetres in the cabin, where the film's screen stands at the
 * drawn one's true distance (Place.stereo). Moved by your head's movement
 * since the screen was made, and never turned, it stays on the drawn one.
 */
class HeadFollow {
    private var base: Pose? = null
    private var from: Vector3? = null

    fun start(pose: Pose, head: Vector3) { base = pose; from = head }

    fun stop() { base = null; from = null }

    fun tick(screen: Entity?, head: Vector3) {
        val b = base ?: return; val f = from ?: return
        val s = screen ?: return
        runCatching { s.setComponent(Transform(at(b, f, head))) }
    }

    companion object {
        /** The screen made at [base] with your head at [from], now your head is at [head]. Pure, so it's tested. */
        fun at(base: Pose, from: Vector3, head: Vector3): Pose = Pose(base.t + (head - from), base.q)
    }
}

/**
 * [work] done every frame, from the SDK's own frame loop (the stage's tick is ten times a second).
 * A failure there would stop the app, so it's caught, and told once rather than every frame.
 */
class EachFrame(private val work: () -> Unit) : com.meta.spatial.core.SystemBase() {
    private var told = false

    override fun execute() {
        runCatching(work).onFailure { if (!told) { told = true; android.util.Log.w("Lumiere", "each frame", it) } }
    }
}
