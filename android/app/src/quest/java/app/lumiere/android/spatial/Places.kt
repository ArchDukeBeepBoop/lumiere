package app.lumiere.android.spatial

import app.lumiere.android.R
import com.meta.spatial.core.Vector3

/**
 * Where a film plays: your own room, or a 360° picture round you. The cinema, the cabin and the station have a screen
 * drawn in their picture, and the film's screen sits on it. Elsewhere it stands at the place's own distance, at the
 * size and seat you choose.
 */
enum class Place(
    val label: String,
    /** The picture round you, if any. */
    val picture: Int?,
    /** The same with the lights down. Null: [picture] dimmed instead. */
    val dark: Int?,
    /** The screen drawn in the picture, from the back row. */
    val drawn: Drawn?,
    /** Elsewhere: how far the screen stands, and how far above your eyes its middle is. */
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
     * A screen drawn in a place's picture, measured from the eye it was taken at. Scripts/env writes these as it
     * renders each picture (testQuest/resources/drawn), and StereoRoomTest holds the two together.
     */
    data class Drawn(val widthM: Float, val heightM: Float, val distanceM: Float, val aboveEyesM: Float)

    /** A seat a place is drawn from, where there is more than one: its name, pictures and screen. */
    data class Row(val label: String, val picture: Int, val dark: Int, val drawn: Drawn)

    /** The rows you can sit in, front first, or null where a place is drawn from one seat. */
    val rows: List<Row>? get() = if (this == CINEMA) CINEMA_ROWS else null

    /** Where you sit until you choose: the back row, or Middle. */
    val defaultSeat: Int get() = rows?.lastIndex ?: 1

    fun row(seat: Int): Row? = rows?.let { it[seat.coerceIn(0, it.lastIndex)] }

    fun drawnFrom(seat: Int): Drawn? = row(seat)?.drawn ?: drawn

    /** The picker's shelves. */
    enum class Group(val label: String) { SIMPLE("Simple"), THEATERS("Theaters"), LANDSCAPES("Landscapes") }

    val group: Group get() = when {
        drawn != null -> Group.THEATERS
        panorama -> Group.LANDSCAPES
        else -> Group.SIMPLE
    }

    /** A line under its name in the picker. */
    val blurb: String get() = when {
        this == ROOM -> "Your own room, or on your wall"
        this == DARK -> "Nothing but the film"
        rows != null -> "Its own screen, from the row you choose"
        drawn != null -> "Its own screen, from the back row"
        else -> "Your screen size and seat"
    }

    /**
     * Whether its picture is a pair, the left eye's above the right's (Sky). A flat picture reads as equally far off to
     * both eyes, so what is near in it looks giant; in a pair it reads at its own size.
     */
    val stereo: Boolean get() = this in STEREO

    /** Whether you see your own room here. */
    val passthrough: Boolean get() = this == ROOM

    /** Whether it's a view of somewhere real, not the starfield. */
    val panorama: Boolean get() = picture != null && this != SPACE

    /**
     * The film's screen here: fitted inside the drawn one where there is one, else [size] at the place's distance and never
     * taller than your view comfortably takes. A pair was drawn for eyes [PICTURE_EYES_M] apart: eyes [eyesApartM] apart see
     * its depths scaled by the ratio of the two, so the screen is moved and sized by it too, and stays flat on the drawn one.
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

    /** The picture from [seat], with the lights down for a [film], and how bright to show it. */
    fun pictureFor(film: Boolean, seat: Int = defaultSeat): Pair<Int, Float>? {
        val r = row(seat)
        val lit = r?.picture ?: picture ?: return null
        if (!film) return lit to 1f
        return (r?.dark ?: dark)?.let { it to 1f } ?: (lit to if (drawn != null) DIMMED else 1f)
    }

    companion object {
        /** A lit picture's brightness for a film, where there is no dark one. */
        const val DIMMED = 0.32f
        val STEREO = setOf(CINEMA, CABIN, STATION, LAKE, CLOUDS, MOON)
        /** How far apart the eyes the pairs were drawn for are. */
        const val PICTURE_EYES_M = 0.064f

        /** How far apart your eyes are, from the headset's offsets; [PICTURE_EYES_M] when those aren't believable. */
        fun eyesApart(left: Vector3, right: Vector3): Float =
            left.distanceTo(right).takeIf { it in 0.045f..0.085f } ?: PICTURE_EYES_M

        fun named(name: String?): Place = entries.firstOrNull { it.name == name } ?: ROOM

        /** Rows 4, 7 and 11 of the cinema's twelve, the screen filling 85°, 70° and 55° of your view. */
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
 * House lights: a place goes dark for the film and comes back lit once a pause has lasted [RISE_MS], so a quick pause
 * to catch a line doesn't flash the room.
 */
object Lights {
    const val RISE_MS = 1500L

    /** Set by the theater from Settings. */
    var enabled: () -> Boolean = { true }

    /** Whether the place is lit now, [paused] by you for [pausedForMs]. */
    fun up(paused: Boolean, pausedForMs: Long): Boolean = paused && pausedForMs >= RISE_MS
}
