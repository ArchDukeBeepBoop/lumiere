package app.lumiere.android.spatial

import app.lumiere.android.QuestPlaces
import app.lumiere.android.R
import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    @Test fun theCinemasScreenIsItsOwnFromTheBackRow() {
        val s = Place.CINEMA.screen(1920, 1080, size = 4)
        // 20 m across at 19 m, on the drawn one (its pictures are a pair: StereoRoomTest); Screen Size doesn't change it.
        assertEquals(20f, s.widthM, 0.01f)
        assertEquals(19.06f, s.distanceM, 0.01f)
        assertEquals(s.widthM, Place.CINEMA.screen(1920, 1080, size = 0).widthM, 0.01f)
    }

    @Test fun aFilmFitsInsideARoomsScreenKeepingItsShape() {
        // The cabin's pictures are a pair, so its screen is the drawn one's own size (StereoRoomTest).
        val scope = Place.CABIN.screen(1920, 804, 1)
        assertEquals(5.5f, scope.widthM, 0.01f)
        assertEquals(1920f / 804f, scope.widthM / scope.heightM, 0.01f)
        val tall = Place.CABIN.screen(1440, 1080, 1)
        assertEquals(5.5f * 9f / 16f, tall.heightM, 0.01f)
        // The station's pictures are a pair too: its screen is the drawn one's 4 m.
        assertEquals(4f, Place.STATION.screen(1920, 804, 1).widthM, 0.01f)
    }

    @Test fun outdoorsTheScreenIsYourSizeAtThePlacesDistance() {
        val lake = Place.LAKE.screen(1920, 1080, size = 1)
        assertEquals(TheaterGeometry.span(TheaterGeometry.SIZE_DEGREES[1], 14f), lake.widthM, 0.01f)
        assertEquals(14f, lake.distanceM, 0.01f)
        assertTrue("larger sizes are wider", Place.LAKE.screen(1920, 1080, 3).widthM > lake.widthM)
    }

    @Test fun yourRoomIsAsBeforeAndHasNoPicture() {
        assertTrue(Place.ROOM.passthrough)
        assertNull(Place.ROOM.pictureFor(film = true))
        assertEquals(TheaterGeometry.room(1920, 1080, 1).widthM, Place.ROOM.screen(1920, 1080, 1).widthM, 0.01f)
    }

    @Test fun theLightsGoDownForAFilm() {
        assertEquals(R.drawable.pano_lake_dark, Place.LAKE.pictureFor(true)!!.first)
        assertEquals(R.drawable.pano_cinema_s0_dark to 1f, Place.CINEMA.pictureFor(true))
        assertEquals(1f, Place.CINEMA.pictureFor(false)!!.second, 1e-4f)
    }

    @Test fun anUnknownNameIsYourRoom() = assertEquals(Place.ROOM, Place.named("PALACE"))

    @Test fun theWindowsWhereToWatchOffersTheTheatersPlaces() =
        assertEquals(Place.entries.map { it.name to it.label }, QuestPlaces.all)

    @Test fun thePickersShelvesHoldEveryPlaceOnce() {
        val shelves = PlacePicker.shelves()
        assertEquals(Place.entries.toSet(), shelves.flatMap { it.second }.toSet())
        assertEquals(Place.entries.size, shelves.sumOf { it.second.size })
        assertEquals(listOf(Place.ROOM, Place.SPACE, Place.DARK), shelves.first { it.first == Place.Group.SIMPLE }.second)
        assertEquals(listOf(Place.CINEMA, Place.CABIN, Place.STATION), shelves.first { it.first == Place.Group.THEATERS }.second)
        assertEquals(listOf(Place.LAKE, Place.CLOUDS, Place.MOON), shelves.first { it.first == Place.Group.LANDSCAPES }.second)
    }

    // The film's bar floats nearer than Where to Watch; it sat across the picker's lower third and took the pointer.
    @Test fun `regression - the pointer reaches the place picker's last shelf, clear of the film's bar`() {
        assertTrue("picker foot ${PickerReach.footDownDeg}° vs bar top ${PickerReach.barTopDownDeg}°", PickerReach.isClear)
        // Not so high you crane for its title: its top within 25° of your eye line.
        val topUp = Math.toDegrees(atan2(PlacePicker.HEIGHT_M / 2 - TheaterStage.PICKER_BELOW_M, TheaterStage.PICKER_M).toDouble())
        assertTrue("picker top $topUp° up", topUp <= 25.0)
    }

    @Test fun aShelfWithNoPlacesIsLeftOut() =
        assertEquals(listOf(Place.Group.THEATERS), PlacePicker.shelves(listOf(Place.CINEMA)).map { it.first })

    @Test fun theLightsComeUpOnlyAfterAPauseHasLasted() {
        assertTrue(!Lights.up(paused = true, pausedForMs = 400))
        assertTrue(Lights.up(paused = true, pausedForMs = Lights.RISE_MS))
        // Playing again, they're down at once, however long the pause was.
        assertTrue(!Lights.up(paused = false, pausedForMs = 60_000))
    }

    @Test fun pausedTheCinemaIsItsLitPictureAndPlayingItsDarkOne() {
        assertEquals(R.drawable.pano_cinema_s0, Place.CINEMA.pictureFor(film = false)!!.first)
        assertEquals(R.drawable.pano_cinema_s0_dark, Place.CINEMA.pictureFor(film = true)!!.first)
        // Space has one picture: nothing to raise.
        assertEquals(Place.SPACE.pictureFor(false), Place.SPACE.pictureFor(true))
    }

    @Test fun eachPlaceKeepsItsOwnSeatAndSize() {
        assertEquals("size.LAKE", QuestPlaces.key("size", Place.LAKE.name))
        assertTrue(QuestPlaces.key("seat", "LAKE") != QuestPlaces.key("seat", "DARK"))
    }

    @Test fun theCinemaHasAFrontAMiddleAndABackRow() {
        val rows = Place.CINEMA.rows!!
        assertEquals(listOf("Front", "Middle", "Back"), rows.map { it.label })
        // Each row its own pictures, nearer the screen the further forward, which fills more of your view.
        assertEquals(rows.map { it.picture }.toSet().size, 3)
        val share = rows.map { Place.CINEMA.screen(1920, 1080, 2, seat = rows.indexOf(it)).let { s -> s.widthM / s.distanceM } }
        assertTrue("front to back, a smaller share: $share", share[0] > share[1] && share[1] > share[2])
        assertEquals(rows[0].picture, Place.CINEMA.pictureFor(film = false, seat = 0)!!.first)
        assertEquals(rows[1].dark, Place.CINEMA.pictureFor(film = true, seat = 1)!!.first)
        // Elsewhere a seat picks no picture: the cabin is drawn from one.
        assertEquals(Place.CABIN.pictureFor(film = true), Place.CABIN.pictureFor(film = true, seat = 0))
        assertNull(Place.CABIN.rows)
    }

    @Test fun `regression - the cinema opens in the back row, whatever seat other places use`() {
        val q = QuestPlaces
        assertEquals(Place.CINEMA.rows!!.lastIndex, Place.CINEMA.defaultSeat)
        assertEquals(Place.CINEMA.drawn, Place.CINEMA.drawnFrom(Place.CINEMA.defaultSeat))
        // Near chosen at the lake (the start for places not yet set) leaves the cinema in its back row ...
        val store = mapOf("seat" to 0, "seat.LAKE" to 0)
        assertEquals(2, q.seatOf("CINEMA") { k, d -> store[k] ?: d })
        assertEquals(0, q.seatOf("MOON") { k, d -> store[k] ?: d })
        // ... and a row chosen in the cinema is the cinema's alone.
        assertEquals(listOf("seat.CINEMA"), q.seatKeys("CINEMA"))
        assertEquals(listOf("seat.LAKE", "seat"), q.seatKeys("LAKE"))
        // Settings' copy of the rows (shared code, which can't see Place) is the theater's own.
        assertEquals(Place.entries.mapNotNull { p -> p.rows?.let { p.name to it.map { r -> r.label } } }.toMap(), q.ROWS)
    }

    // A pair is the left eye's picture above the right's: cut from the middle, the card showed one eye's floor over the other's ceiling.
    @Test fun `regression - a stereo place's postcard is one eye's view ahead, not the seam between the eyes`() {
        val (_, y, _, h) = PlacePicker.postcardCut(512, 512, stereo = true)
        assertTrue("cut rows $y..${y + h} of the upper eye's 0..256", y >= 0 && y + h <= 256)
        assertEquals(128f, y + h / 2f, 1f)
        // A flat picture's card is cut about its own horizon, as before.
        val (_, fy, _, fh) = PlacePicker.postcardCut(512, 256, stereo = false)
        assertEquals(128f, fy + fh / 2f, 1f)
    }
}

/** Whether a ray reaches all of Where to Watch: its foot must clear the film's bar, which is nearer and takes the pointer first. Degrees under your eye line. */
internal object PickerReach {
    val footDownDeg = down(TheaterStage.PICKER_BELOW_M + PlacePicker.HEIGHT_M / 2, TheaterStage.PICKER_M)
    val barTopDownDeg = down(TheaterStage.BAR_BELOW_M - FilmBar.WIDTH_M / FilmBar.ASPECT / 2, TheaterStage.BAR_M)
    val isClear = footDownDeg + 1.5f <= barTopDownDeg

    private fun down(below: Float, ahead: Float) = Math.toDegrees(atan2(below, ahead).toDouble()).toFloat()
}
