package app.lumiere.android.spatial

import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Watching leaning back: the screen, its bar, the menus and the place round
 * you all tipped up together about your eyes, as a recliner tips you, so
 * nothing is craned at. The user's ask (2026-11-15), after leaning back in
 * a chair; Upright is everyone's start. A screen hung on your wall or pinned
 * where you put it stays where it is: it's in your room, not before you.
 *
 * Tipping is a turn about the line across you through your eyes: what was
 * ahead goes up, what was below your eyes comes round toward ahead, and
 * everything keeps its distance from you and its place relative to the rest
 * (the bar under the screen, the picker clear of the bar). Pure, so it's
 * tested without a headset.
 */
object Recline {
    val NAMES = listOf("Upright", "Leaning Back", "Reclined")
    private val DEGREES = floatArrayOf(0f, 20f, 40f)
    /** Upright: where everyone starts. */
    const val START = 0

    fun degrees(choice: Int): Float = DEGREES[choice.coerceIn(0, DEGREES.lastIndex)]

    /** The tip in use now, in degrees: set by the stage each time it makes the screen, read by what pops up later. */
    var now = 0f

    /** [offset] from your eyes (with [ahead] level, of length 1) turned up by [degrees] about the line across you. */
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

    /** A point [aheadM] before your eyes at [eye], [upM] above them and [rightM] to your right, tipped by [degrees]. */
    fun at(eye: Vector3, ahead: Vector3, aheadM: Float, upM: Float, rightM: Float = 0f, degrees: Float = now): Vector3 {
        val right = Vector3(-ahead.z, 0f, ahead.x)
        return eye + tip(ahead, ahead * aheadM + Vector3(0f, upM, 0f) + right * rightM, degrees)
    }

    /** Which way a screen before you faces: ahead, tipped up as you are. */
    fun facing(ahead: Vector3, degrees: Float = now): Vector3 = tip(ahead, ahead, degrees)

    fun facingTurn(ahead: Vector3, degrees: Float = now): Quaternion = Quaternion.fromDirection(facing(ahead, degrees))
}
