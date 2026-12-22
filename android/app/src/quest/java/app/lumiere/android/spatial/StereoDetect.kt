package app.lumiere.android.spatial

/**
 * What kind of picture a film is, as NEX and the other Quest players tell:
 * flat, 3D side by side or over-under, or 180° or 360° round you. From the
 * title's own words first — SBS, HSBS, LR, OU, TB, 180, 360, as separate
 * words, so "Absolution" and "Tobacco" stay flat — then the picture's shape:
 * two 16:9 frames side by side are over 3.2:1, and a 360° picture is exactly
 * 2:1 at 4K or more. A title's own choice in the player wins over both
 * (ScreenPlace.formatFor). Pure, so it's tested without a headset.
 *
 * A word is believed only where it can't be ordinary words: "ou" and "fou"
 * are French ("Pierrot le Fou" played split between your eyes), "tab", "TB"
 * and "LR" are words too, so they count only beside a "3D"; and a bare 180
 * or 360 is an episode's number or a size as often ("One Piece - 360",
 * "(360p)"), so it counts only on a frame shaped as a round picture's.
 */
object StereoDetect {
    enum class Format(val label: String) {
        FLAT("Flat"), SBS("Side by Side"), OU("Over-Under"),
        VR180_SBS("180°"), VR360_MONO("360°"), VR360_OU("360° 3D"),
        /** A 3D film watched flat, one eye's picture to both (chosen in the 3D menu, never guessed). */
        SBS_2D("Side by Side, in 2D"), OU_2D("Over-Under, in 2D");

        val stereo: Boolean get() = this == SBS || this == OU || this == VR180_SBS || this == VR360_OU
        val sphere: Boolean get() = this == VR180_SBS || this == VR360_MONO || this == VR360_OU
    }

    /** Tags no ordinary word is. */
    private val SIDE = setOf("sbs", "hsbs", "3d-sbs", "half-sbs", "fsbs", "full-sbs")
    private val OVER = setOf("hou", "half-ou", "half-tab", "full-ou")
    /** Tags that are words as well, counted only beside a "3D". */
    private val SIDE_WORDS = setOf("lr")
    private val OVER_WORDS = setOf("ou", "tb", "tab", "fou")

    fun of(name: String, width: Int, height: Int): Format {
        val lower = name.lowercase()
        val words = lower.split(' ', '.', '_', '[', ']', '(', ')', ',').filter { it.isNotEmpty() }.toSet()
        // "3D-SBS" and "Half-SBS" keep their hyphen; the rest split on it too.
        val parts = words + words.flatMap { it.split('-') }.filter { it.isNotEmpty() }
        val threeD = "3d" in parts
        val side = parts.any { it in SIDE } || (threeD && parts.any { it in SIDE_WORDS })
        val over = parts.any { it in OVER } || (threeD && parts.any { it in OVER_WORDS })
        // A round picture's frame: 2:1 (360° flat, or 180° as two square eyes side by side) or 1:1 (360° over-under).
        val frame = if (width > 0 && height > 0) width.toFloat() / height else 0f
        val round = near(frame, 2f) || near(frame, 1f)
        val has180 = "vr180" in parts || ("180" in parts && round)
        val has360 = "vr360" in parts || ("360" in parts && round)
        when {
            has180 && (side || !over) -> return Format.VR180_SBS
            has360 && (over || near(frame, 1f)) -> return Format.VR360_OU
            has360 -> return Format.VR360_MONO
            side -> return Format.SBS
            over -> return Format.OU
        }
        if (width <= 0 || height <= 0) return Format.FLAT
        if (width >= 3.2f * height) return Format.SBS
        if (width == 2 * height && width >= 3840) return Format.VR360_MONO
        return Format.FLAT
    }

    /** Whether a frame [frame] wide to 1 tall is [shape] to 1, within a few percent. */
    private fun near(frame: Float, shape: Float): Boolean = frame > 0f && kotlin.math.abs(frame - shape) <= shape * 0.06f

    /**
     * One eye's picture shape: a full side-by-side frame is two pictures wide
     * (each half the width), a half one squeezes them into a normal frame
     * (shown at the frame's shape); over-under the same, up and down.
     */
    fun eyeAspect(format: Format, width: Int, height: Int): Float {
        if (width <= 0 || height <= 0) return 16f / 9f
        val frame = width.toFloat() / height
        return when (format) {
            Format.SBS, Format.SBS_2D -> if (frame >= 3.2f) frame / 2 else frame
            Format.OU, Format.OU_2D -> if (frame <= 1.0f) frame * 2 else frame
            else -> frame
        }
    }
}
