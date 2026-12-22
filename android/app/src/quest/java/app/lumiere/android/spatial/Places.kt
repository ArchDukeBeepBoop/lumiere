package app.lumiere.android.spatial

import app.lumiere.android.R
import com.meta.spatial.core.Vector3

/**
 * Where a film plays: your own room (passthrough), or a place round you —
 * each a 360° picture drawn from its seat, shown as the sky is. The cinema,
 * the cabin and the space station have a screen of their own in their
 * picture: the film's screen is theirs, at its size, from the cinema's row
 * you choose or the others' one seat. Elsewhere it stands at the place's
 * distance at your Screen Size.
 *
 * Every 360° view is drawn for both eyes ([stereo]), so what is near reads
 * at its own size and depth: the film's screen stands on a drawn one, flat
 * on its wall, or in a landscape at the place's distance, behind the deck
 * at your feet and in front of the water, land or clouds, which its pair
 * draws as far off as the sky — so nothing the screen covers is nearer than
 * it (LandscapeTest). Pure, so it's tested without a headset.
 */
enum class Place(
    val label: String,
    /** The picture round you; none in your room or the dark. */
    val picture: Int?,
    /** The same with the lights down, for a film; null: [picture] dimmed instead. */
    val dark: Int?,
    /** The screen drawn in the picture, as seen from the back row: its width, distance and height over your eyes. */
    val drawn: Drawn?,
    /** Elsewhere: how far the screen stands, and how far above your eyes its middle. */
    val distanceM: Float,
    val aboveEyesM: Float,
) {
    ROOM("Your Room", null, null, null, TheaterGeometry.ROOM_DISTANCE_M, TheaterGeometry.ROOM_ABOVE_EYES_M),
    CINEMA("Cinema", R.drawable.pano_cinema_s0, R.drawable.pano_cinema_s0_dark, Drawn(20f, 11.25f, 19.06f, -0.635f), 0f, 0f),
    CABIN("Cabin", R.drawable.pano_cabin_s0, R.drawable.pano_cabin_s0_dark, Drawn(5.5f, 5.5f * 9f / 16f, 5.288f, 0.57f), 0f, 0f),
    STATION("Space Station", R.drawable.pano_station_s0, R.drawable.pano_station_s0_dark, Drawn(4f, 4f * 9f / 16f, 3.837f, 0.3f), 0f, 0f),
    LAKE("Lakeside", R.drawable.pano_lake, R.drawable.pano_lake_dark, null, 14f, 0.9f),
    CLOUDS("Above the Clouds", R.drawable.pano_clouds, R.drawable.pano_clouds_dark, null, 16f, 0.9f),
    MOON("The Moon", R.drawable.pano_moon, R.drawable.pano_moon_dark, null, 18f, 1.2f),
    SPACE("Space", R.drawable.lumiere_starfield, null, null, 12f, 0.2f),
    DARK("The Dark", null, null, null, 10f, 0.1f);

    /**
     * A screen drawn in a place's picture, from the eye the picture was taken
     * at: as wide and tall, how far its face is, and how far its middle is
     * above your eyes. Scripts/env writes these as each picture is made
     * (drawn_screen); they go in beside it (testQuest/resources/drawn) and
     * StereoRoomTest holds the two together. The cabin's put the film 5 cm
     * below its drawn screen: its picture is taken from a sofa 5 cm lower
     * than the seat its numbers assumed.
     */
    data class Drawn(val widthM: Float, val heightM: Float, val distanceM: Float, val aboveEyesM: Float)

    /** A seat a place is drawn from, where it's drawn from more than one (the cinema's rows): its name, pictures and screen. */
    data class Row(val label: String, val picture: Int, val dark: Int, val drawn: Drawn)

    /**
     * The rows you can sit in, front first, as Seat runs Near to Far: the cinema's front,
     * middle and back (the user's ask, 2026-11-15). Null where a place is drawn from one
     * seat; there Near, Middle and Far move the screen instead, or the place fixes it.
     */
    val rows: List<Row>? get() = if (this == CINEMA) CINEMA_ROWS else null

    /** Where you sit until you choose: the cinema's back row (the user's choice, 2026-10-27); elsewhere Middle. */
    val defaultSeat: Int get() = rows?.lastIndex ?: 1

    /** The row [seat] puts you in; null where the place has rows of none. */
    fun row(seat: Int): Row? = rows?.let { it[seat.coerceIn(0, it.lastIndex)] }

    /** The screen drawn in the picture from where you sit. */
    fun drawnFrom(seat: Int): Drawn? = row(seat)?.drawn ?: drawn

    /** The picker's shelves: the plain ones, the rooms with a screen of their own, and the views. */
    enum class Group(val label: String) { SIMPLE("Simple"), THEATERS("Theaters"), LANDSCAPES("Landscapes") }

    val group: Group get() = when {
        drawn != null -> Group.THEATERS
        panorama -> Group.LANDSCAPES
        else -> Group.SIMPLE
    }

    /** A line under its name in the picker: what watching there is like. */
    val blurb: String get() = when {
        this == ROOM -> "Your own room, or on your wall"
        this == DARK -> "Nothing but the film"
        rows != null -> "Its own screen, from the row you choose"
        drawn != null -> "Its own screen, from the back row"
        else -> "Your screen size and seat"
    }

    /**
     * Whether its pictures are a pair, one for each eye, the left above the right
     * (Sky shows them so). A flat picture reads as far off to both eyes, so what
     * is near in it reads as huge: the cabin's sofa, table and fireplace looked
     * giant (the user's words, 2026-11-15), as did the cinema's doors and seats and
     * the station's sofa, and so would a landscape's deck and chairs. In a pair
     * everything reads at its own size and distance, and the film's screen stands
     * where the drawn one is, or at the place's distance among the pair's depths.
     */
    val stereo: Boolean get() = this in STEREO

    /** Whether you see your own room here (passthrough). */
    val passthrough: Boolean get() = this == ROOM

    /** Whether the picture round you is a 360° view of somewhere: a pair, one per eye, as every one is ([STEREO]). */
    val panorama: Boolean get() = picture != null && this != SPACE

    /**
     * The film's screen here for a [videoWidth] × [videoHeight] picture at [size]:
     * the place's own screen where it has one (the film fitted inside it), else
     * a share of your view at the place's distance, never taller than your view
     * comfortably takes (TheaterGeometry.MAX_TALL_DEGREES, as in your room): a
     * phone's video stood 117° tall at the largest size, down over a landscape's
     * deck, which its pair draws nearer than the screen.
     *
     * Where the place is drawn for both eyes, the screen sits on the drawn one,
     * flat on its wall — never hung in front of it like a projector's (the
     * user's words, 2026-11-15). The pair was drawn for eyes [PICTURE_EYES_M]
     * apart; yours, [eyesApartM] apart, see every depth in it scaled by
     * eyesApartM / PICTURE_EYES_M, so the screen is put as much further and
     * larger: the same size in your view, at the wall's depth as you see it.
     */
    fun screen(videoWidth: Int, videoHeight: Int, size: Int, eyesApartM: Float = PICTURE_EYES_M, seat: Int = defaultSeat): TheaterGeometry.Spec {
        val aspect = if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight else 16f / 9f
        val far = if (stereo) eyesApartM / PICTURE_EYES_M else 1f
        val d = drawnFrom(seat)
        if (d != null) {
            val (w, h) = if (aspect >= d.widthM / d.heightM) d.widthM to d.widthM / aspect else d.heightM * aspect to d.heightM
            return TheaterGeometry.sized(w * far, videoWidth, videoHeight, d.distanceM * far).copy(aboveEyesM = d.aboveEyesM * far)
        }
        val degrees = TheaterGeometry.SIZE_DEGREES[size.coerceIn(0, TheaterGeometry.SIZE_DEGREES.lastIndex)]
        var width = TheaterGeometry.span(degrees, distanceM)
        val tallest = TheaterGeometry.span(TheaterGeometry.MAX_TALL_DEGREES, distanceM)
        if (width / aspect > tallest) width = tallest * aspect
        return TheaterGeometry.sized(width * far, videoWidth, videoHeight, distanceM * far).copy(aboveEyesM = aboveEyesM * far)
    }

    /** The picture to show from [seat] for a film (lights down) or not; and how bright, where there's no dark picture. */
    fun pictureFor(film: Boolean, seat: Int = defaultSeat): Pair<Int, Float>? {
        val r = row(seat)
        val lit = r?.picture ?: picture ?: return null
        if (!film) return lit to 1f
        return (r?.dark ?: dark)?.let { it to 1f } ?: (lit to if (drawn != null) DIMMED else 1f)
    }

    companion object {
        /** A lit room's picture kept this bright for a film, as house lights going down. */
        const val DIMMED = 0.32f
        /** The places whose two pictures are each a pair, one per eye (Scripts/env, PANO_STEREO): every 360° view. */
        val STEREO = setOf(CINEMA, CABIN, STATION, LAKE, CLOUDS, MOON)
        /** How far apart the eyes those pairs were drawn for are (envkit.panorama's interocular distance). */
        const val PICTURE_EYES_M = 0.064f

        /**
         * How far apart your eyes are, from the headset's offsets of each from
         * your head; the pictures' own [PICTURE_EYES_M] when it says nothing
         * believable (nothing yet, or past any headset's range).
         */
        fun eyesApart(left: Vector3, right: Vector3): Float =
            left.distanceTo(right).takeIf { it in 0.045f..0.085f } ?: PICTURE_EYES_M

        fun named(name: String?): Place = entries.firstOrNull { it.name == name } ?: ROOM

        /**
         * The cinema's rows, front first: rows 4, 7 and 11 of its twelve (Scripts/env cinema.py), the screen
         * filling 85°, 70° and 55° of your view. Each screen is its record's (testQuest/resources/drawn).
         */
        private val CINEMA_ROWS by lazy {
            listOf(
                Row("Front", R.drawable.pano_cinema_s2, R.drawable.pano_cinema_s2_dark, Drawn(20f, 11.25f, 11.01f, 2.025f)),
                Row("Middle", R.drawable.pano_cinema_s1, R.drawable.pano_cinema_s1_dark, Drawn(20f, 11.25f, 14.46f, 0.885f)),
                Row("Back", R.drawable.pano_cinema_s0, R.drawable.pano_cinema_s0_dark, CINEMA.drawn!!),
            )
        }
    }
}

/**
 * House lights, as Apple's environments raise theirs: a place goes dark for
 * the film and comes back lit when you pause, once the pause has lasted
 * [RISE_MS] (so a quick pause to catch a line doesn't flash the room), and
 * goes down again the moment the film plays. Pure, so it's tested without a headset.
 */
object Lights {
    const val RISE_MS = 1500L

    /** The headset's "questLightsOnPause" (on unless set off); set by the room. */
    var enabled: () -> Boolean = { true }

    /** Whether the place is lit now: [paused] by you (not buffering or seeking) for [pausedForMs]. */
    fun up(paused: Boolean, pausedForMs: Long): Boolean = paused && pausedForMs >= RISE_MS
}
