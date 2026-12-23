package app.lumiere.android

import android.app.DownloadManager
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.api.pictureSize
import app.lumiere.android.downloads.Arrival
import app.lumiere.android.downloads.Download
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.downloads.howItIs
import app.lumiere.android.tv.inOrder
import app.lumiere.android.tv.worksInRows
import app.lumiere.android.ui.ImmersiveTag
import app.lumiere.android.ui.ON_DEVICE
import app.lumiere.android.ui.PinTyped
import app.lumiere.android.ui.byWhom
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.driftAt
import app.lumiere.android.ui.howItGoesOn
import app.lumiere.android.ui.initials
import app.lumiere.android.ui.playWords
import app.lumiere.android.ui.sizeInWords
import app.lumiere.android.ui.upNextLine
import app.lumiere.android.ui.whatItIs
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The words a title is told of with, and the orders titles are put in. */
class WordsTest {
    private val minute = 60L * 10_000_000
    private val film = Item(id = "f", name = "The Lamp", type = "Movie", year = 1994, runtimeTicks = 92 * minute, genres = listOf("Drama", "Mystery", "Sea"))
    private val episode = Item(id = "e", name = "The Harbour", type = "Episode", seriesId = "s", seasonId = "s1", seriesName = "Three Winters",
        parentIndexNumber = 1, indexNumber = 4, runtimeTicks = 45 * minute)
    private val before = Locale.getDefault()

    @Before fun english() = Locale.setDefault(Locale.US)
    @After fun back() = Locale.setDefault(before)

    @Test fun `counts and initials`() {
        assertEquals(listOf("0 songs", "1 song", "2 songs"), listOf(0, 1, 2).map { counted(it, "song") })
        assertEquals(listOf("AN", "H", "TY", ""), listOf("Ann North", "hana", "the yellow boats", "").map(::initials))
    }

    /** regression: a title in its last minute said "0 min left", and a clip under a minute was "0 min" long. */
    @Test fun `regression - nothing is 0 minutes long, or has 0 minutes left`() {
        assertEquals("1 min left", film.copy(positionTicks = 92 * minute - 100).timeLeft)
        assertEquals("1 min", film.copy(runtimeTicks = 10_000_000).length)
        assertNull("not begun", film.timeLeft)
        assertNull("no length known", film.copy(runtimeTicks = null, positionTicks = minute).timeLeft)
    }

    @Test fun `how a title goes on`() {
        val under = episode.copy(positionTicks = 10 * minute)
        assertEquals("Resume · S1 · E4 · 35 min left", upNextLine(under))
        assertEquals("Next · S1 · E4 · The Harbour", upNextLine(episode))
        assertEquals("with its name hidden", "Next · S1 · E4", upNextLine(episode.copy(name = "")))
        assertEquals("1994", upNextLine(film))
        assertEquals(listOf("Play", "Play S1 · E4", "Resume S1 · E4"), listOf(film, episode, under).map(::playWords))
        assertEquals("Resume · 35 min left", howItGoesOn(under, listed = false))
        assertEquals(listOf("Up Next", "Next Episode", "Start Watching", "Start Watching"),
            listOf(howItGoesOn(film, true), howItGoesOn(episode, false), howItGoesOn(episode.copy(indexNumber = 1), false), howItGoesOn(film, false)))
    }

    @Test fun `what a title is`() {
        assertEquals("Movie · Drama · Mystery · 1994 · 1 hr 32 min", whatItIs(film))
        assertEquals("S1 · E4 · The Harbour · 45 min", whatItIs(episode))
        assertEquals("a show has no one length", "TV Show · 1995", whatItIs(Item(id = "s", name = "s", type = "Series", year = 1995, runtimeTicks = minute)))
    }

    /** By its width: a film with its black bars cut off is 3840 by 1600, and was "HD". */
    @Test fun `regression - a wide 4K film is 4K`() {
        assertEquals(listOf("4K", "4K", "HD", "HD", null, null), listOf(pictureSize(3840, 1600), pictureSize(3840, 2160), pictureSize(1920, 800),
            pictureSize(1280, 720), pictureSize(720, 576), pictureSize(null, null)))
    }

    /** An episode opens its show's page, on its own season. */
    @Test fun `the page that tells of a title`() {
        assertEquals(Screen.Detail("s", "s1"), detailOf(episode))
        assertEquals(Screen.Detail("f"), detailOf(film))
        assertEquals("an episode of no show", Screen.Detail("e"), detailOf(episode.copy(seriesId = null)))
    }

    @Test fun `how a download is getting on`() {
        assertEquals(Arrival(Arrival.Stage.Coming, 0.25f), Downloads.arrival(DownloadManager.STATUS_RUNNING, 25, 100))
        assertEquals("before its size is known", 0f, Downloads.arrival(DownloadManager.STATUS_RUNNING, 25, -1).share)
        assertTrue(Downloads.arrival(DownloadManager.STATUS_PAUSED, 25, 100).onItsWay)
        assertTrue(Downloads.arrival(DownloadManager.STATUS_PENDING, 0, -1).onItsWay)
        assertFalse(Downloads.arrival(DownloadManager.STATUS_FAILED, 25, 100).onItsWay)
        val download = Download("f", 1, File("not there"), film)
        assertEquals("before the first look", "", howItIs(film, download, null))
        assertEquals("Downloading · 25%", howItIs(film, download, Arrival(Arrival.Stage.Coming, 0.25f)))
        assertEquals("Watched · 0 MB", howItIs(film.copy(played = true), download, Arrival(Arrival.Stage.Saved)))
        assertEquals(listOf("820 MB", "1.4 GB"), listOf(820_000_000L, 1_400_000_000L).map(::sizeInWords))
    }

    @Test fun `folders come before the videos in them`() {
        fun entry(name: String, folder: Boolean, added: String) = Item(id = name, name = name, type = if (folder) "Folder" else "Video", isFolder = folder, dateCreated = added)
        val entries = listOf(entry("b", false, "2026-01-02"), entry("Z", true, "2026-01-01"), entry("A", false, "2026-01-01"), entry("y", true, "2026-01-03"))
        assertEquals(listOf("y", "Z", "A", "b"), inOrder(entries, byDate = false).map { it.name })
        assertEquals(listOf("y", "Z", "b", "A"), inOrder(entries, byDate = true).map { it.name })
    }

    @Test fun `someone's titles, the best rated first and then by kind`() {
        val show = Item(id = "s", name = "s", type = "Series", communityRating = 9.0)
        val rows = worksInRows(listOf(film.copy(communityRating = 7.0), show, film.copy(id = "g")))
        assertEquals(listOf("Known For" to listOf("s", "f"), "Movies" to listOf("f", "g"), "TV Shows" to listOf("s")), rows.map { (title, items) -> title to items.map { it.id } })
        assertEquals(emptyList<Any>(), worksInRows(emptyList()))
    }

    @Test fun `regression - numbered folders stand in the order of their numbers`() {
        val parts = listOf("Part 10", "part 2", "Part 1", "Part 02b").map { Item(id = it, name = it, type = "Folder", isFolder = true) }
        assertEquals(listOf("Part 1", "part 2", "Part 02b", "Part 10"), inOrder(parts, byDate = false).map { it.name })
    }

    /** regression: the switch said that the room asks to unlock, on a device with nothing to ask with, where it opened to anybody. */
    @Test fun `regression - a room that opens to anybody says so`() {
        assertEquals("With this device's own lock.", doorInWords(hasLock = true, hasPin = true))
        assertEquals("With the PIN you set for this device.", doorInWords(hasLock = false, hasPin = true))
        assertEquals("This device has no lock and no PIN is set, so it opens without asking.", doorInWords(hasLock = false, hasPin = false))
    }

    /** regression: the spotlight's slow zoom drew the whole page anew a hundred times a second for as long as Home was open. */
    @Test fun `regression - a picture drifts there and back without a jump, in steps too small to see`() {
        fun at(ms: Long) = driftAt(ms, 1f, 1.07f, 16_000)
        assertEquals(listOf(1f, 1.035f, 1.07f, 1.035f, 1f), listOf(0L, 8_000L, 16_000L, 24_000L, 32_000L).map { Math.round(at(it) * 1000) / 1000f })
        val steps = (0L..32_000L step 66).map(::at).zipWithNext { a, b -> Math.abs(b - a) }
        assertTrue("on a picture 1080 pixels wide", steps.max() * 1080 / 2 < 1f)
    }

    @Test fun `a search made again moves to the front`() {
        assertEquals(listOf("lamp", "sea"), latestFirst("lamp", listOf("sea", "Lamp")))
        assertEquals("eight are kept", 8, latestFirst("new", ('a'..'j').map { it.toString() }).size)
    }

    @Test fun `a library is one of 3D titles by its name`() {
        assertTrue(ImmersiveTag.isLibrary("3D Movies"))
        assertFalse(ImmersiveTag.isLibrary("Movies"))
    }

    @Test fun `an episode not yet watched keeps its name and story to itself, where that is asked for`() {
        val prefs = Prefs(FakeStore())
        assertEquals("The Harbour", prefs.unspoiled(episode).name)
        prefs.hidesSpoilers = true
        assertEquals("", prefs.unspoiled(episode).name)
        assertEquals("one begun is no surprise", "The Harbour", prefs.unspoiled(episode.copy(positionTicks = 1)).name)
        assertEquals("The Lamp", prefs.unspoiled(film).name)
    }

    /** regression: a wrong PIN emptied the pad and said nothing. */
    @Test fun `regression - a wrong PIN is said, and the next try starts afresh`() {
        val pin = PinTyped { it == "1234" }
        listOf(1, 2, 3, 5).forEach(pin::type)
        assertTrue(pin.wrong)
        assertEquals("", pin.digits)
        pin.type(1)
        assertFalse("said until the next digit", pin.wrong)
        pin.type(9); pin.erase()
        listOf(2, 3, 4).forEach(pin::type)
        assertFalse(pin.wrong)
        assertTrue("in a line kept for it, so that no key moves", Sources.main("ui/PinPad.kt").contains("Text(if (pin.wrong) "))
    }

    @Test fun `the clock shows hours only past an hour, and what is left has a true minus`() {
        assertEquals(listOf("42:07", "1:02:05", "0:00"), listOf(2_527.0, 3_725.0, -0.5).map(::clock))
        assertEquals(listOf("\u22123:10", "\u22120:00"), listOf(190.0, -3.0).map(::clockLeft))
    }

    /** regression: a song's time left had a hyphen where a film's has a minus, and the headset had a clock of its own. */
    @Test fun `regression - there is one clock`() {
        val own = (Sources.kotlin("main") + Sources.kotlin("quest")).filter { f -> f.readText().let { "%d:%02d" in it || "\"-\" + " in it } }.map { it.name }
        assertEquals("a time written by hand; use clock and clockLeft", listOf("Models.kt"), own)
    }

    /** regression: the headset's menu said "On This Device" and its page "On This Phone", and a song of the Mac's that named nobody was said to be from the phone. */
    @Test fun `regression - the device's own files have one name, and only they go by it`() {
        assertEquals(if (Flavor.phone) "On This Phone" else "On This Device", ON_DEVICE)
        assertEquals(ON_DEVICE, byWhom(Item(id = "content://media/1", name = "a", type = "Audio")))
        assertEquals("", byWhom(Item(id = "1", name = "a", type = "Audio")))
        assertEquals("Someone", byWhom(Item(id = "1", name = "a", type = "Audio", artists = listOf("Someone"))))
        assertEquals(listOf("Words.kt"), Sources.kotlin("main").filter { "\"On This" in it.readText() }.map { it.name })
    }
}
