package app.lumiere.android.spatial

import android.util.Log
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.SystemBase
import com.meta.spatial.core.Vector3
import com.meta.spatial.toolkit.Transform

/**
 * Keeps a screen on the one drawn in the picture round you. A 360° picture moves with your head, being as far off as
 * the sky, so a screen standing still in the room slides off its drawn one as you lean: a degree for every ten
 * centimetres in the cabin.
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

/** [work] done every frame. A failure in the SDK's frame loop would stop the app, so it's caught, and told once. */
class EachFrame(private val work: () -> Unit) : SystemBase() {
    private var told = false

    override fun execute() {
        runCatching(work).onFailure { if (!told) { told = true; Log.w("Lumiere", "each frame", it) } }
    }
}
