package app.lumiere.android.spatial

import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Watching leaning back: the screen, its bar, the menus and the place round you tipped up together about your eyes, so
 * each keeps its distance and its place among the rest. A screen on your wall or pinned in your room stays where it is.
 */
object Recline {
    val NAMES = listOf("Upright", "Leaning Back", "Reclined")
    private val DEGREES = floatArrayOf(0f, 20f, 40f)
    const val START = 0

    fun degrees(choice: Int): Float = DEGREES[choice.coerceIn(0, DEGREES.lastIndex)]

    /** The tip in use now, in degrees; set by the stage as it makes the screen. */
    var now = 0f

    /** [offset] from your eyes turned up by [degrees] about the line across you. [ahead] is level, of length 1. */
    fun tip(ahead: Vector3, offset: Vector3, degrees: Float): Vector3 {
        if (degrees == 0f) return offset
        val along = offset.x * ahead.x + offset.z * ahead.z
        val acrossX = offset.x - ahead.x * along
        val acrossZ = offset.z - ahead.z * along
        val a = Math.toRadians(degrees.toDouble())
        val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val along2 = along * c - offset.y * s
        val up2 = along * s + offset.y * c
        return Vector3(ahead.x * along2 + acrossX, up2, ahead.z * along2 + acrossZ)
    }

    /** A point [aheadM] before your eyes, [upM] above them and [rightM] to the right, tipped by [degrees]. */
    fun at(eye: Vector3, ahead: Vector3, aheadM: Float, upM: Float, rightM: Float = 0f, degrees: Float = now): Vector3 {
        val right = Vector3(-ahead.z, 0f, ahead.x)
        return eye + tip(ahead, ahead * aheadM + Vector3(0f, upM, 0f) + right * rightM, degrees)
    }

    fun facing(ahead: Vector3, degrees: Float = now): Vector3 = tip(ahead, ahead, degrees)

    fun facingTurn(ahead: Vector3): Quaternion = Quaternion.fromDirection(facing(ahead))
}
