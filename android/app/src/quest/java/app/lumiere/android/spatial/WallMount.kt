package app.lumiere.android.spatial

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3

/**
 * Where on a wall of your room (RoomWalls) the screen goes: where your gaze meets it, flush, as large as you chose but
 * never past the wall's edges, its middle no lower than a TV's. A wall is its middle and turn ([pose]) and its extent
 * in its own x (along it) and y (up).
 */
object WallMount {
    data class Wall(val id: String, val pose: Pose, val minX: Float, val maxX: Float, val minY: Float, val maxY: Float) {
        val width get() = maxX - minX
        val height get() = maxY - minY
        fun along(): Vector3 = pose.q * Vector3(1f, 0f, 0f)
        fun up(): Vector3 = pose.q * Vector3(0f, 1f, 0f)
        /** Its face toward [eye]: Space Setup's normal may point either way. */
        fun facing(eye: Vector3): Vector3 {
            val n = pose.q * Vector3(0f, 0f, 1f)
            return if ((eye - pose.t).dot(n) < 0f) -n else n
        }
        fun point(x: Float, y: Float): Vector3 = pose.t + along() * x + up() * y
    }

    /** How far off the wall the screen hangs. */
    const val PROUD = 0.03f
    /** Clear wall left round the screen. */
    const val MARGIN = 0.08f
    /** The screen's middle is at least this high off the floor, where the wall allows. */
    const val LOWEST_MIDDLE = 1.0f

    /** Where a gaze from [eye] along [look] meets [wall], in its own (x, y), or null. */
    fun hit(wall: Wall, eye: Vector3, look: Vector3): Pair<Float, Float>? {
        val n = wall.facing(eye)
        val toward = look.dot(n)
        if (toward > -1e-3f) return null
        val t = (wall.pose.t - eye).dot(n) / toward
        if (t <= 0f) return null
        val at = eye + look * t - wall.pose.t
        val x = at.dot(wall.along()); val y = at.dot(wall.up())
        if (x < wall.minX || x > wall.maxX || y < wall.minY || y > wall.maxY) return null
        return x to y
    }

    /**
     * The wall your gaze meets nearest, with where on it. Failing that, the wall you most nearly face, within 40°:
     * Space Setup's walls can be a little off.
     */
    fun facing(walls: List<Wall>, eye: Vector3, look: Vector3): Pair<Wall, Pair<Float, Float>>? {
        walls.mapNotNull { w -> hit(w, eye, look)?.let { w to it } }
            .minByOrNull { (w, at) -> (w.point(at.first, at.second) - eye).length() }?.let { return it }
        val flat = Vector3(look.x, 0f, look.z).let { if (it.length() < 1e-3f) return null else it.normalize() }
        return walls.mapNotNull { w ->
            val n = w.facing(eye)
            val toward = -flat.dot(n)
            if (toward < kotlin.math.cos(Math.toRadians(40.0)).toFloat()) return@mapNotNull null
            val t = (w.pose.t - eye).dot(n) / flat.dot(n)
            if (t <= 0f) return@mapNotNull null
            val at = eye + flat * t - w.pose.t
            val x = at.dot(w.along()).coerceIn(w.minX, w.maxX)
            val y = (eye.y - w.pose.t.y).coerceIn(w.minY, w.maxY)
            Triple(w, x to y, toward)
        }.maxByOrNull { it.third }?.let { (w, at, _) -> w to at }
    }

    /** How far [eye] stands from [wall]'s face. */
    fun distance(wall: Wall, eye: Vector3): Float = kotlin.math.abs((eye - wall.pose.t).dot(wall.facing(eye)))

    /** The widest screen of [aspect] that [wall] holds. */
    fun widest(wall: Wall, aspect: Float): Float = minOf(wall.width - 2 * MARGIN, (wall.height - 2 * MARGIN) * aspect).coerceAtLeast(0.3f)

    /** Where on [wall] the middle of a screen [w] by [h] goes, asked for at ([x], [y]): the whole screen on the wall. */
    fun fit(wall: Wall, x: Float, y: Float, w: Float, h: Float): Pair<Float, Float> {
        val loX = wall.minX + MARGIN + w / 2; val hiX = wall.maxX - MARGIN - w / 2
        val loY = wall.minY + maxOf(MARGIN + h / 2, LOWEST_MIDDLE)
        val hiY = wall.maxY - MARGIN - h / 2
        val fx = if (loX > hiX) (wall.minX + wall.maxX) / 2 else x.coerceIn(loX, hiX)
        val fy = if (loY > hiY) maxOf(hiY, (wall.minY + wall.maxY) / 2) else y.coerceIn(loY, hiY)
        return fx to fy
    }

    /** The screen's pose at ([x], [y]) on [wall]: a few centimetres off it, upright, facing [eye]. */
    fun pose(wall: Wall, x: Float, y: Float, eye: Vector3): Pose {
        val n = wall.facing(eye)
        val level = Vector3(-n.x, 0f, -n.z).let { if (it.length() < 1e-3f) Vector3(0f, 0f, 1f) else it.normalize() }
        return Pose(wall.point(x, y) + n * PROUD, Quaternion.fromDirection(level))
    }
}
