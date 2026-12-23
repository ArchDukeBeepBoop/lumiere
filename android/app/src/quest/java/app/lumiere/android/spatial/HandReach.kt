package app.lumiere.android.spatial

import com.meta.spatial.core.Vector3
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where the film's controls stand for how you reach: with hands alone, near enough to press with a fingertip and with
 * every button 22 mm or more; with a controller, where its ray finds them. Horizon OS asks for 42 to 46 cm from the
 * eyes for touch, and that half a metre to 80 cm be left alone, as neither touch nor pointing.
 */
object HandReach {
    enum class Mode { RAY, TOUCH }

    /** How the controls are laid out now; set by the stage. */
    @Volatile var now = Mode.RAY

    /** A controller in use points, hands alone touch, and neither keeps what was (null). */
    fun mode(handsActive: Boolean, controllersActive: Boolean): Mode? = when {
        controllersActive -> Mode.RAY
        handsActive -> Mode.TOUCH
        else -> null
    }

    /** Your eyes to the middle of what you press. */
    const val TOUCH_M = 0.44f
    /** Under your eye line, so the arm reaches forward rather than up. */
    const val TOUCH_DOWN_DEG = 35f
    /** Horizon OS's 48 dp is 22 mm at touch distance. */
    const val MM_PER_DP = 22f / 48f
    /** Between the bar and what opens over it: room for a fingertip's slip. */
    const val GAP_DEG = 1.5f

    /** [aheadM] before your eyes, [upM] above them, [rightM] to the right (Recline.at), drawn at [scale]. */
    data class Spot(val aheadM: Float, val upM: Float, val rightM: Float = 0f, val scale: Float = 1f) {
        val distanceM: Float get() = sqrt(aheadM * aheadM + upM * upM + rightM * rightM)

        /** Moved by [n], at the same scale. */
        fun moved(n: Nudge): Spot = copy(aheadM = aheadM + n.aheadM, upM = upM + n.upM, rightM = rightM + n.rightM)
    }

    /** How far something was carried from where it starts, on Spot's own axes. */
    data class Nudge(val aheadM: Float = 0f, val upM: Float = 0f, val rightM: Float = 0f) {
        val isNone: Boolean get() = aheadM == 0f && upM == 0f && rightM == 0f

        /** "0.12,-0.05,0.30", as it's kept. */
        fun saved(): String = "$aheadM,$upM,$rightM"

        companion object {
            /** The way from [from] to [to]. */
            fun between(from: Spot, to: Spot) = Nudge(to.aheadM - from.aheadM, to.upM - from.upM, to.rightM - from.rightM)

            /** Read back from [saved]. Anything that isn't three distances within reason reads as none. */
            fun read(saved: String?): Nudge {
                val v = saved?.split(',')?.mapNotNull { it.trim().toFloatOrNull() } ?: return Nudge()
                if (v.size != 3 || v.any { it.isNaN() || kotlin.math.abs(it) > MOST_M }) return Nudge()
                return Nudge(v[0], v[1], v[2])
            }

            /** Farther than this in any direction was no deliberate place. */
            const val MOST_M = 3f
        }
    }

    /**
     * Where something was laid out from: your eyes, ahead (level, of length 1), and how far it was tipped (Recline).
     * [spotOf] undoes [at], so a carried panel's place is kept relative to you.
     */
    data class Frame(val eye: Vector3, val ahead: Vector3, val degrees: Float) {
        fun at(s: Spot): Vector3 = Recline.at(eye, ahead, s.aheadM, s.upM, s.rightM, degrees)

        fun spotOf(p: Vector3): Spot {
            val o = Recline.tip(ahead, p - eye, -degrees)
            val right = Vector3(-ahead.z, 0f, ahead.x)
            return Spot(o.x * ahead.x + o.z * ahead.z, o.y, o.x * right.x + o.z * right.z)
        }
    }

    /** The scale at which a panel [widthDp] laid out [widthM] wide has 22 mm for every 48 dp. */
    fun touchScale(widthDp: Float, widthM: Float): Float = widthDp * MM_PER_DP / 1000f / widthM

    fun bar(mode: Mode): Spot = when (mode) {
        Mode.RAY -> Spot(TheaterStage.BAR_M, -TheaterStage.BAR_BELOW_M)
        Mode.TOUCH -> at(-TOUCH_DOWN_DEG, 0f, barScale())
    }

    /** The player's menus: over the bar's right end. */
    fun menu(mode: Mode): Spot = when (mode) {
        Mode.RAY -> Spot(TheaterStage.MENU_M, -(TheaterStage.BAR_BELOW_M - BarMenu.HEIGHT_M / 2 - 0.08f), FilmBar.WIDTH_M / 2 - BarMenu.WIDTH_M / 2)
        Mode.TOUCH -> {
            val s = touchScale(BarMenu.WIDTH_DP, BarMenu.WIDTH_M)
            at(barTopDeg() + GAP_DEG + halfDeg(BarMenu.HEIGHT_M * s), halfDeg(FilmBar.WIDTH_M * barScale()) - halfDeg(BarMenu.WIDTH_M * s), s)
        }
    }

    /** A paused film's card, just over the bar. It's one large target, so it keeps the size it looks with a ray. */
    fun pause(mode: Mode): Spot = when (mode) {
        Mode.RAY -> Spot(TheaterStage.BAR_M, -(TheaterStage.BAR_BELOW_M - FilmBar.WIDTH_M / FilmBar.ASPECT / 2 - PauseCard.HEIGHT_M / 2 - 0.03f))
        Mode.TOUCH -> {
            val s = TOUCH_M / pause(Mode.RAY).distanceM
            at(barTopDeg() + GAP_DEG + halfDeg(PauseCard.HEIGHT_M * s), 0f, s)
        }
    }

    /** Where to Watch. Within reach it stands where the bar does, and the bar goes while it's open ([barShown]). */
    fun picker(mode: Mode): Spot = when (mode) {
        Mode.RAY -> Spot(TheaterStage.PICKER_M, -TheaterStage.PICKER_BELOW_M)
        Mode.TOUCH -> {
            val s = touchScale(PlacePicker.WIDTH_DP, PlacePicker.WIDTH_M)
            at(barTopDeg() - 2 * halfDeg(barHeightM()) + halfDeg(PlacePicker.HEIGHT_M * s), 0f, s)
        }
    }

    /** Whether the bar's panel is there at all. Within reach a faded bar would still take the fingertip meant for what stands where it is. */
    fun barShown(mode: Mode, covered: Boolean): Boolean = mode == Mode.RAY || !covered

    /**
     * Whether the screen can be carried. Not one drawn in the place, on your wall ([mounted]), or in a landscape: that
     * one rides with your head (HeadFollow) at a distance set among the picture's own depths (LandscapeTest).
     */
    fun grabbable(place: Place, mounted: Boolean): Boolean = place.drawn == null && !place.stereo && !mounted

    fun barScale(): Float = touchScale(FilmBar.WIDTH_DP, FilmBar.WIDTH_M)
    private fun barHeightM(): Float = FilmBar.WIDTH_M / FilmBar.ASPECT * barScale()
    fun barTopDeg(): Float = -TOUCH_DOWN_DEG + halfDeg(barHeightM())

    /** Half the angle a panel [sizeM] across takes at touch distance. */
    fun halfDeg(sizeM: Float): Float = Math.toDegrees(atan(sizeM / 2 / TOUCH_M).toDouble()).toFloat()

    /** At touch distance, [upDeg] above your eye line and [rightDeg] to your right. */
    private fun at(upDeg: Float, rightDeg: Float, scale: Float): Spot {
        val el = Math.toRadians(upDeg.toDouble()); val az = Math.toRadians(rightDeg.toDouble())
        return Spot((TOUCH_M * cos(el) * cos(az)).toFloat(), (TOUCH_M * sin(el)).toFloat(), (TOUCH_M * cos(el) * sin(az)).toFloat(), scale)
    }
}
