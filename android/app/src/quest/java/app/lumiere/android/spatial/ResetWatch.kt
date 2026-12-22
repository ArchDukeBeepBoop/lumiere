package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3

/**
 * Whether the view jumped as a Reset View moves it: half a metre or more, or
 * a turn of 50° or more, between two looks a tenth of a second apart. A head
 * turns at most about 200° a second in a quick look, so 20° a tick; walking
 * moves it centimetres. Pure, so it's tested without a headset.
 *
 * Only looks truly that close together count: after the app has stood still
 * (the Meta menu open, the headset off, a long frame) an ordinary turn made
 * meanwhile reads as a jump, and was taken for a Reset View, swinging the
 * screen and the whole place round to wherever you then looked. A real Reset
 * View made then still arrives by the SDK's own call (LumiereSpace.onRecenter).
 */
object ResetWatch {
    const val JUMP_M = 0.5f
    const val TURN_DEGREES = 50f
    /** Looks further apart than this prove nothing: you may simply have moved meanwhile. */
    const val MAX_GAP_MS = 250L

    fun isReset(wasAt: Vector3, wasAhead: Vector3, at: Vector3, ahead: Vector3, gapMs: Long = 100L): Boolean {
        if (gapMs > MAX_GAP_MS) return false
        val dx = at.x - wasAt.x; val dz = at.z - wasAt.z
        if (dx * dx + dz * dz >= JUMP_M * JUMP_M) return true
        val dot = (wasAhead.x * ahead.x + wasAhead.z * ahead.z).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(dot).toDouble()) >= TURN_DEGREES
    }
}
