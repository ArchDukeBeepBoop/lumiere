package app.lumiere.android.settings

import androidx.compose.runtime.snapshots.Snapshot
import app.lumiere.android.FakeStore
import app.lumiere.android.Flavor
import app.lumiere.android.PrefNames
import app.lumiere.android.PrefStore
import app.lumiere.android.Prefs
import app.lumiere.android.QuestPlaces
import app.lumiere.android.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list each app really shows: these run once for the phone, once for the TV and once for the headset. */
class SectionsTest {
    private val prefs = Prefs(FakeStore())
    private val sections = sections(prefs) { error("Settings asked for the app before anything was pressed") }
    private val all = sections.flatMap { it.options }
    private val titles = all.map { it.title }

    /** Set elsewhere: from a player, a menu or a remote. */
    private val elsewhere = setOf("fillsScreen", "roomBlursCovers", "tvBlursCovers", "phoneUpNextMerged", "tvUpNextMerged", "cardStyles")

    @Test fun `no setting is listed twice, and none is without a name`() {
        assertEquals(titles.toSet().size, titles.size)
        assertEquals(emptyList<String>(), all.mapNotNull { it.key }.filter { !PrefNames.has(it) })
    }

    @Test fun `regression - every preference can be set on the app that goes by it`() {
        val headsetOnly = setOf("questArtBackdrop", "questGlowFollows", "questTouchSounds", "questLightsOnPause", "questScreenGlow", "questFilmLight", "questClosesPrivate")
        val phoneOnly = setOf("videoInBackground", "subtitleLift", "keepAwake", "remoteTouchpad", "phonePosters")
        val tvOnly = setOf("pictureTone", "filmsWarm", "lampBright", "showsClock", "screensaverMinutes", "focusSound", "homeRows", "phoneRemote")
        val notPhone = setOf("skipCountdown", "episodesOpenPage", "bannerPreviews", "libraryColumns")
        val others = when {
            Flavor.quest -> phoneOnly + tvOnly + setOf("burnsInSubtitles", "dimsAtNight", "roomBlocksCapture", "wallpaperColours")
            // There is no Android version in a unit test, so the wallpaper's colours are not offered in one.
            Flavor.phone -> headsetOnly + tvOnly + notPhone + "wallpaperColours"
            else -> headsetOnly + phoneOnly + "wallpaperColours"
        }
        assertEquals(others.sorted(), (prefs.keys - PrefStore.INTERNAL - elsewhere - all.mapNotNull { it.key }.toSet()).sorted())
    }

    @Test fun `the room's look and Up Next are set for the app that is open`() {
        val keys = all.mapNotNull { it.key }
        val (mine, others) = listOf("roomBlursCovers", "phoneUpNextMerged") to listOf("tvBlursCovers", "tvUpNextMerged")
        assertEquals(if (Flavor.phone) mine else others, keys.filter { it in mine + others }.sortedBy { it != "roomBlursCovers" && it != "tvBlursCovers" })
    }

    @Test fun `every choice has something chosen, in words`() {
        all.filterIsInstance<Opt.Pick>().filter { it.key != null }.forEach { pick ->
            assertEquals("${pick.title} says one thing twice", pick.labels().size, pick.labels().toSet().size)
            assertEquals(pick.said, pick.labels()[pick.now])
            pick.labels().indices.forEach { i -> pick.choose(i); assertEquals(pick.title, i, pick.now) }
            prefs.reset(pick.key!!)
        }
        all.filterIsInstance<Opt.Toggle>().forEach { toggle ->
            val was = toggle.on
            // The room's look is told to the open window as well, and there is none here.
            runCatching { toggle.turn() }
            assertEquals(toggle.title, !was, toggle.on)
            prefs.reset(toggle.key)
        }
        assertEquals("a choice taken and given back is not a change", emptyList<PrefStore.Change>(), prefs.changes())
    }

    /** Whether a page that has [read] something is drawn again after [change], as Compose decides it. */
    private fun drawnAgain(read: () -> Unit, change: () -> Unit): Boolean {
        val seen = mutableSetOf<Any>()
        Snapshot.observe({ seen += it }) { read() }
        Snapshot.sendApplyNotifications()
        var told = false
        val watch = Snapshot.registerApplyObserver { changed, _ -> told = told || changed.any { it in seen } }
        change()
        Snapshot.sendApplyNotifications()
        watch.dispose()
        return told
    }

    /** regression: in the headset a row went on showing the place, the size or the seat that was chosen before. */
    @Test fun `regression - every row is drawn again with what was just chosen`() {
        val store = FakeStore()
        val theater = QuestPlaces(store)
        (all.filter { it.key != null } + headset(prefs) { theater }).forEach { o ->
            when (o) {
                is Opt.Toggle -> assertTrue(o.title, drawnAgain({ o.on }) { runCatching { o.turn() } })
                is Opt.Pick -> assertTrue(o.title, drawnAgain({ o.said }) { o.choose((o.now + 1) % o.labels().size) })
                is Opt.Action, is Opt.Custom -> Unit
            }
        }
        assertTrue("changed in the theater itself", drawnAgain({ theater.recline }) { store.edit().putInt("recline", 0).apply() })
    }

    @Test fun `the theater's choices are each place's own, and a new place starts with the last one made`() {
        val theater = QuestPlaces(FakeStore())
        fun at(place: String) = theater.apply { chosen = QuestPlaces.all.indexOfFirst { it.first == place } }
        assertEquals("ROOM" to listOf(1, 1), QuestPlaces.all[theater.chosen].first to listOf(theater.size, theater.seat))
        at("LAKE").run { size = 3; seat = 2 }
        assertEquals(listOf(3, 2), at("DARK").run { listOf(size, seat) })
        at("DARK").size = 0
        assertEquals(3, at("LAKE").size)
        // The cinema's rows are its own, and you start in the back one.
        assertEquals(listOf("Front", "Middle", "Back") to 2, at("CINEMA").run { seatNames to seat })
        at("CINEMA").seat = 0
        assertEquals(listOf(null, 2), at("LAKE").run { listOf(seatNames, seat) })
    }

    @Test fun `regression - a value from another device is shown as it is, not as the first choice`() {
        prefs.downloadCapGb = 100
        val space = all.filterIsInstance<Opt.Pick>().single { it.key == "downloadCapGb" }
        assertEquals("100 GB", space.said)
        space.choose(0)
        assertEquals(0, prefs.downloadCapGb)
        assertFalse("100 GB" in space.labels())
    }

    @Test fun `regression - what suits one screen stays with it`() {
        // A TV's larger words and its tint were copied to the phone, which has no projector and no couch.
        assertEquals(emptyList<String>(), Prefs.SHARED.filter { it in setOf("textScale", "pictureTone", "lampBright", "screensaverMinutes", "downloadCapGb") })
        assertTrue(all.any { it.key == "textScale" })
    }

    @Test fun `regression - Your Changes knows the subtitles' language and height`() {
        prefs.subtitleLanguage = "fr"; prefs.subtitleLift = 0.13f
        assertEquals(setOf("Subtitle language", "Subtitle height"), prefs.changes().map { PrefNames.of(it.key) }.toSet())
        assertTrue(prefs.changes().any { it.now == "Higher" && it.was == "Normal" })
        assertFalse(prefs.changes().any { it.now == "fr" })
        prefs.reset("subtitleLanguage"); prefs.reset("subtitleLift")
        assertEquals("en", prefs.subtitleLanguage)
    }

    @Test fun `what few look for waits to be asked for, and one that was changed never hides`() {
        val home = sections.single { it.name == "Home & Library" }
        val (shown, more) = home.split(false, prefs)
        assertTrue("there is something to ask for", more >= 2)
        assertEquals(home.options.size, shown.size + more)
        val away = home.options.filterIsInstance<Opt.Toggle>().first { it !in shown }
        away.turn()
        assertTrue(away.title, away in home.split(false, prefs).first)
        assertEquals(home.options.size to 0, home.split(true, prefs).let { it.first.size to it.second })
        assertEquals("one alone is just shown", 2 to 0, Section("Two", home.icon, "", listOf(shown[0], away.also { prefs.reset(it.key) })).split(false, prefs).let { it.first.size to it.second })
    }

    @Test fun `a search knows a setting by its name, its note, its section and what others call it`() {
        assertEquals("Incomplete words, any order", emptyList<Opt>(), sections.find("  "))
        assertTrue(sections.find("cards rating").any { it.key == "ratingsOnCards" })
        assertTrue(sections.find("oled").any { it.key == "background" })
        assertTrue(sections.find("home warm quartz").isEmpty())
        assertTrue("the one so named leads", sections.find("ratings").first().title.contains("rating", true))
    }

    @Test fun `a setting that does nothing says what would make it work, by the name on the screen`() {
        prefs.playsNext = false
        val clips = all.single { it.key == "nextAfterClips" }
        assertEquals("Works when “${PrefNames.of("playsNext")}” is On.", clips.blocked())
        prefs.playsNext = true
        assertEquals(null, clips.blocked())
        all.forEach { o -> o.key?.let { prefs.reset(it) } }
    }

    @Test fun `on screen it is said plainly`() {
        val said = all.flatMap { listOf(it.title, it.note) }
        assertEquals(emptyList<String>(), said.filter { " \u2014 " in it || " \u2013 " in it || " · " in it || "Apple" in it || "Google" in it })
        assertEquals("a note is two sentences or three at most", emptyList<String>(), all.map { it.note }.filter { it.count { c -> c == '.' } > 4 || it.length > 190 })
    }

    @Test fun `the headset leads with itself and leaves the Mac's work to the Mac`() {
        assertEquals(if (Flavor.quest) "Headset" else "At a Glance", sections.first().name)
        assertEquals(!Flavor.quest, "Libraries & Folders" in titles)
        assertEquals(!Flavor.quest, "Send diagnostics to the Mac" in titles)
        assertTrue("Your Changes" in titles)
    }

    @Test fun `regression - what an app does not offer it does not do either`() {
        // The headset was dimmed at night, and the phone tinted by the TV's picture tone, with no setting for it on either.
        assertTrue("!Flavor.quest && settings.dimsAtNight" in Sources.main("App.kt"))
        assertTrue("if (!Flavor.tv) return" in Sources.main("player/PlayerScreen.kt").substringBefore("prefs.pictureTone").takeLast(400))
        val quick = Sources.main("tv/QuickToggles.kt")
        listOf("Dim at Night", "Phone Remote", "Diagnostics").forEach { name ->
            assertTrue("$name is the TV's", ".takeIf { Flavor.tv }" in quick.substringAfter("Switch(\"$name\"").substringBefore("Switch(\""))
        }
    }

    /** regression: on a phone every section ran down one page, and what was looked for was far down it. */
    @Test fun `regression - each section has a page of its own, and the first page only lists them`() {
        assertEquals("none is left out of the list, or twice in it", sections.map { it.name }.toSet() to sections.size, inGroups(sections).flatten().let { all -> all.map { it.name }.toSet() to all.size })
        sections.forEach { assertTrue("${it.name} says what is in it", it.about.length in 10..60) }
        val first = Sources.main("settings/PhoneSettings.kt").substringAfter("fun PhoneSettings(").substringBefore("fun PhoneSettingsPage(")
        assertTrue("state.push(Screen.SettingsPage(section.name))" in first)
        assertFalse("a section's settings are on the first page", "split(" in first)
        assertTrue("is Screen.SettingsPage -> PhoneSettingsPage(state, screen.section)" in Sources.main("App.kt"))
    }

    @Test fun `the list says how many of a section were changed`() {
        val playback = sections.single { it.name == "Playback" }
        assertEquals(0, playback.changed(prefs))
        prefs.playsNext = false; prefs.stillWatchingAfter = 0
        assertEquals(2 to 0, playback.changed(prefs) to sections.single { it.name == "Appearance" }.changed(prefs))
        prefs.reset("playsNext"); prefs.reset("stillWatchingAfter")
    }

    @Test fun `regression - one list, and each page draws it`() {
        listOf("settings/PhoneSettings.kt", "settings/TvSettings.kt").forEach { page ->
            assertTrue(page, "sections(state.settings)" in Sources.main(page))
            assertFalse("$page has a setting of its own", Regex("Opt\\.(Toggle|Pick|Action|Custom)\\(").containsMatchIn(Sources.main(page)))
        }
    }

    @Test fun `regression - signing out and forgetting phones are asked about first`() {
        val list = Sources.main("settings/Sections.kt")
        assertTrue(Regex("Question\\(\"Sign out\\?\"[^\n]*\\{ app\\(\\)\\.signOut\\(\\) }").containsMatchIn(list))
        assertTrue(Regex("Question\\(\"Forget paired phones\\?\"[^\n]*\\{ RemoteHost\\.forgetAll\\(\\)").containsMatchIn(list))
    }
}
