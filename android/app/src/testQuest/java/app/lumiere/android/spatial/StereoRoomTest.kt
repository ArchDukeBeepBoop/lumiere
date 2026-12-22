package app.lumiere.android.spatial

import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Properties

/**
 * The rooms drawn as a pair of pictures, one per eye: the cabin's furniture read as giant from a flat
 * picture (2026-11-15). A pair shown as one picture, or one picture shown as a pair, splits the room
 * across your eyes, so each place's pictures are checked for the shape their kind needs.
 */
class StereoRoomTest {
    private fun file(id: Int): File = drawableFile(id)

    /** A JPEG's width and height, from its frame header (SOF0-SOF2). */
    private fun shape(id: Int): Pair<Int, Int> {
        val b = file(id).readBytes()
        var i = 2
        while (i + 9 < b.size) {
            if (b[i] != 0xFF.toByte()) { i++; continue }
            val marker = b[i + 1].toInt() and 0xFF
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (marker in 0xC0..0xC2) {
                val h = ((b[i + 5].toInt() and 0xFF) shl 8) or (b[i + 6].toInt() and 0xFF)
                val w = ((b[i + 7].toInt() and 0xFF) shl 8) or (b[i + 8].toInt() and 0xFF)
                return w to h
            }
            i += 2 + len
        }
        error("no frame header in ${file(id)}")
    }

    // The cinema's doors and seats, and the station's sofa and laptop, read as giant too (2026-11-15); so would a
    // landscape's deck and chairs, and every view round you is drawn for both eyes (2026-12-20).
    @Test fun everyPlaceWithAViewIsDrawnForBothEyes() {
        assertEquals(Place.entries.filter { it.panorama }.toSet(), Place.STEREO)
        assertTrue("every room with a screen of its own", Place.entries.filter { it.drawn != null }.all { it.stereo })
    }

    /** A seat a room is drawn from: its number, its pictures, and the screen drawn as seen from it. */
    private data class Seat(val place: Place, val index: Int, val picture: Int, val dark: Int?, val drawn: Place.Drawn) {
        override fun toString() = place.rows?.let { "${place.name} ${it[index].label}" } ?: place.name
    }

    /** Every seat of every room with a screen of its own: the cinema's rows, the others' one. */
    private fun seats(): List<Seat> = Place.entries.flatMap { p ->
        p.rows?.mapIndexed { i, r -> Seat(p, i, r.picture, r.dark, r.drawn) }
            ?: listOfNotNull(p.drawn?.let { d -> Seat(p, p.defaultSeat, p.picture!!, p.dark, d) })
    }

    /** What Scripts/env wrote of the screen drawn in [picture] as it was made (drawn_screen, PANO_SCREEN_OUT). */
    private fun record(picture: Int): Properties {
        val name = file(picture).nameWithoutExtension
        val f = listOf("src/testQuest/resources/drawn", "app/src/testQuest/resources/drawn").map { File(it, "$name.properties") }
            .firstOrNull { it.exists() } ?: error("$name: no record of its drawn screen; put Scripts/env's PANO_SCREEN_OUT beside it")
        return Properties().apply { f.inputStream().use { load(it) } }
    }

    // The film hung 5 cm below the cabin's drawn screen: its numbers were for a seat higher than its picture's.
    @Test fun `regression - a room's film screen is where its picture's screen is drawn, to half a centimetre`() {
        for (s in seats()) {
            val d = s.drawn
            val r = record(s.picture)
            fun num(key: String) = r.getProperty(key).toFloat()
            assertEquals("$s: width", num("width"), d.widthM, 0.005f)
            assertEquals("$s: height", num("height"), d.heightM, 0.005f)
            assertEquals("$s: the film's face on the drawn screen's", num("distance"), d.distanceM, 0.005f)
            assertEquals("$s: the film's middle on the drawn screen's", num("aboveEyes"), d.aboveEyesM, 0.005f)
        }
    }

    // A copy of the back row's pictures for another row would put its screen beside the drawn one.
    @Test fun everyRowHasPicturesOfItsOwn() {
        for ((p, rows) in seats().groupBy { it.place }) {
            val all = rows.flatMap { listOfNotNull(it.picture, it.dark) }.map { file(it).readBytes().contentHashCode() }
            assertEquals("${p.name}: a picture shared between rows", all.size, all.toSet().size)
        }
    }

    // A pair drawn for eyes 64 mm apart shows its wall further off to eyes wider apart, nearer to eyes closer:
    // a screen at the drawn distance hangs in front of its wall, or sinks into it (the user's words, 2026-11-15).
    @Test fun `regression - for your eyes the screen sits on its drawn wall, not hung in front of it`() {
        for (seat in seats().filter { it.place.stereo }) {
            val d = seat.drawn
            for (eyes in floatArrayOf(0.058f, 0.064f, 0.071f)) {
                val s = seat.place.screen(1920, 1080, 2, eyes, seat.index)
                assertEquals("$seat, eyes ${eyes * 1000} mm apart", d.distanceM * eyes / Place.PICTURE_EYES_M, s.distanceM, 1e-3f)
                // As large and as high in your view: it still covers the drawn screen exactly.
                assertEquals("$seat", d.widthM / d.distanceM, s.widthM / s.distanceM, 1e-4f)
                assertEquals("$seat", d.aboveEyesM / d.distanceM, s.aboveEyesM / s.distanceM, 1e-4f)
            }
        }
        // Where nothing round you is drawn near (Space's stars, the dark), the screen is where it was, however far apart your eyes.
        assertEquals(Place.SPACE.screen(1920, 1080, 2).distanceM, Place.SPACE.screen(1920, 1080, 2, 0.071f).distanceM, 0f)
    }

    @Test fun yourEyesApartAreTheHeadsetsOrElseThePictures() {
        assertEquals(0.0655f, Place.eyesApart(Vector3(-0.0325f, 0f, 0f), Vector3(0.033f, 0f, 0f)), 1e-5f)
        // Nothing yet, or nothing believable: the pictures' own.
        assertEquals(Place.PICTURE_EYES_M, Place.eyesApart(Vector3(0f), Vector3(0f)), 0f)
        assertEquals(Place.PICTURE_EYES_M, Place.eyesApart(Vector3(-1f, 0f, 0f), Vector3(1f, 0f, 0f)), 0f)
    }

    @Test fun `regression - every stereo place's pictures are pairs, one eye above the other, and every other place's are not`() {
        for (p in Place.entries) {
            for (id in listOfNotNull(p.picture, p.dark) + p.rows.orEmpty().flatMap { listOf(it.picture, it.dark) }) {
                val (w, h) = shape(id)
                if (p.stereo) assertEquals("${p.name}: a pair is as tall as it is wide", w, h)
                else assertEquals("${p.name}: one picture is twice as wide as it is tall", w, h * 2)
            }
        }
    }

    @Test fun `regression - a stereo place's screen stands on its drawn one, not six times off`() {
        for (seat in seats().filter { it.place.stereo }) {
            val d = seat.drawn
            val s = seat.place.screen(1920, 1080, 2, seat = seat.index)
            assertEquals("$seat", d.distanceM, s.distanceM, 1e-4f)
            assertEquals("$seat", d.widthM, s.widthM, 1e-3f)
            assertEquals("$seat", d.aboveEyesM, s.aboveEyesM, 1e-4f)
        }
    }

    @Test fun theScreenRidesWithYourHeadAndNeverTurns() {
        val base = Pose(Vector3(0f, 1.6f, 5.3f), Quaternion.fromDirection(Vector3(0f, 0f, 1f)))
        val at = HeadFollow.at(base, Vector3(0f, 1.1f, 0f), Vector3(0.1f, 0.9f, -0.2f))
        assertEquals(0.1f, at.t.x, 1e-5f); assertEquals(1.4f, at.t.y, 1e-5f); assertEquals(5.1f, at.t.z, 1e-5f)
        assertEquals(base.q.w, at.q.w, 0f); assertEquals(base.q.y, at.q.y, 0f)
        // Your head where it was: the screen where it was made.
        val still = HeadFollow.at(base, Vector3(0f, 1.1f, 0f), Vector3(0f, 1.1f, 0f))
        assertEquals(base.t.z, still.t.z, 0f)
    }
}
