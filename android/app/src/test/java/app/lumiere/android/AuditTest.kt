package app.lumiere.android

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the code and its pages are kept to: one of each thing, plain words, short comments. The Mac app has the same (AuditTests). */
class AuditTest {
    private val app = Sources.kotlin("main") + Sources.kotlin("quest")
    private val tests = Sources.kotlin("test") + Sources.kotlin("testQuest")

    /** Where [bad] is so, as "File.kt:12", but in the [except]ed files. */
    private fun lines(files: List<File>, except: Set<String> = emptySet(), bad: (String) -> Boolean): List<String> =
        files.filter { it.name !in except }.flatMap { file -> file.readLines().mapIndexedNotNull { i, line -> "${file.name}:${i + 1}".takeIf { bad(line) } } }

    private fun none(what: String, found: List<String>) = assertEquals(what, emptyList<String>(), found)

    @Test fun `the scan finds the app`() = assertTrue("${app.size} and ${tests.size}", app.size > 200 && tests.size > 40)

    @Test fun `no sparkle or wand icons, and no emoji`() {
        val icons = Regex("AutoAwesome|AutoFix|Sparkle|MagicButton")
        val emoji = Regex("[\\x{1F300}-\\x{1FAFF}\\x{2728}\\x{2B50}]")
        none("say it in words or with a plain symbol", lines(app) { icons in it || emoji in it })
    }

    @Test fun `no sentence is joined by a dash`() {
        val dash = " \u2014 "
        none("make it two sentences", lines(app + tests + Sources.file("../build.gradle.kts")) { dash in it })
        none("on screen too", Sources.file("main/res").walkTopDown().filter { it.extension == "xml" && dash in it.readText() }.map { it.name }.toList())
    }

    /** A comment gives the constraint or the reason. The story of a fix goes in its commit. */
    @Test fun `no comment is longer than five lines`() {
        fun longest(file: File): Int {
            var run = 0
            return file.readLines().maxOfOrNull { line -> run = if (line.trim().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }) run + 1 else 0; run } ?: 0
        }
        // Remote.kt's is what the phone and the TV say to each other, one line for each message.
        none("cut it to what the reader needs", (app + tests).filter { it.name != "Remote.kt" && longest(it) > 5 }.map { "${it.name} (${longest(it)})" })
    }

    @Test fun `names are imported, not written out in full`() {
        val full = Regex("""(?<![\w."])(androidx|kotlinx|android|app\.lumiere\.android)\.[a-z]+\.[\w.]*[A-Z]""")
        none("import it", lines(app + tests, except = setOf("AuditTest.kt")) { line ->
            val code = line.trim()
            listOf("import ", "package ", "@file:", "//", "*", "/*").none(code::startsWith) && full in code
        })
    }

    @Test fun `every colour has its name in the theme`() {
        val hex = Regex("""0x[0-9A-Fa-f]{8}""")
        // The theater's own two, over a picture of the sky and not over a page.
        none("name it in Theme.kt", lines(app, except = setOf("Theme.kt", "PlacePicker.kt", "TheaterCaptions.kt")) { hex in it })
    }

    @Test fun `there is one switch, one text field and one search field`() {
        none("use LSwitch", lines(app, except = setOf("Buttons.kt", "QuickToggles.kt")) { Regex("""\bSwitch\(""") in it })
        none("use LField", lines(app, except = setOf("Field.kt", "Ios.kt")) { Regex("""\b(OutlinedTextField|BasicTextField|TextField)\(""") in it })
    }

    /** regression: an answer was parsed on the thread that draws, a long list of titles for half a second on the projector. */
    @Test fun `regression - every answer is read off the drawing thread`() =
        none("ask with Server.items or Server.json", lines(app, except = setOf("Server.kt")) { "parseItems(get(" in it || "JSONObject(get(" in it })

    /** regression: the TV's Folders page and the large pictures over a page stood clear in the private room, with its covers blurred. */
    @Test fun `regression - a title's picture goes through Cover, which blurs the private room's`() {
        val allowed = mapOf(
            "Cards.kt" to "Cover itself", "AlbumArt.kt" to "the cover of a song or an album", "Portrait.kt" to "a face", "TitleLogo.kt" to "a name",
            "DetailScreen.kt" to "the title's own page", "TvDetail.kt" to "the title's own page", "TitleSeasons.kt" to "the title's own page", "PhoneAlbum.kt" to "the artist's own page",
            "TvActionPages.kt" to "pictures to choose from", "Season.kt" to "in the player", "TvTabs.kt" to "in the player", "Offers.kt" to "in the player", "PauseCard.kt" to "in the player",
            "TvNowPlaying.kt" to "the song's own page", "Screensaver.kt" to "the room is shut before it starts", "Shown.kt" to "a setting's sample, of a title this room may show", "LocalLibrary.kt" to "the phone's own videos",
            "BrowseCard.kt" to "made-up titles", "HeroLayer.kt" to "made-up titles",
        )
        none("use Cover, or say here why not", lines(app, except = allowed.keys) { "AsyncImage(" in it && !it.startsWith("import ") })
        assertTrue(Sources.main("settings/Shown.kt").contains("state.visible(state.saverPool)"))
        assertTrue(Sources.main("ui/Screensaver.kt").contains("if (state.roomOpen) { state.closeRoom()"))
        assertTrue("nor does it play", Sources.main("ui/BannerPreview.kt").contains("RoomTheme.blursCovers ||"))
    }

    /** regression: twelve places drew an album's cover, and only two of them showed anything where there was none. */
    @Test fun `regression - songs and albums have one cover`() {
        val music = app.filter { it.path.contains("/music/") || it.name in setOf("TvNowPlaying.kt", "QuickToggles.kt", "QuestTabBar.kt") }
        assertTrue(music.count { "AlbumArt(" in it.readText() } >= 8)
        none("use AlbumArt", lines(music, except = setOf("AlbumArt.kt", "PhoneAlbum.kt", "TvNowPlaying.kt")) { "AsyncImage(" in it && !it.startsWith("import ") })
    }

    /** regression: the names of the phone's pages stood at three heights. A title's own page and an artist's have theirs over the picture. */
    @Test fun `regression - the phone's pages have their names in one place`() =
        none("use IosLargeTitle", lines(app, except = setOf("Ios.kt", "Featured.kt", "DetailScreen.kt", "PhoneAlbum.kt")) { "IosType.largeTitle" in it })

    @Test fun `bars are solid`() {
        assertTrue(Sources.main("Tabs.kt").contains(".background(Palette.chrome)"))
        assertTrue("the song's too, with nothing showing round it", Sources.main("music/MiniPlayer.kt").contains(".background(Palette.chrome).padding("))
        assertTrue("and the TV's menu", Sources.main("tv/TvMenu.kt").contains(".background(lerp(Palette.surface, Ambient.colour ?: Palette.surface, 0.35f))"))
        val seeThrough = Regex("""Palette\.\w+\.copy\(alpha""")
        none("a bar lets nothing through", listOf("Tabs.kt", "music/MiniPlayer.kt").filter { seeThrough in Sources.main(it) })
        none("nor does what opens over a page", listOf("tv/TvLibrary.kt" to "fun LibrarySwitcher(", "ui/HomeScreen.kt" to "fun BoxScope.OldNews(", "ui/Frosted.kt" to "fun Modifier.frosted(", "ui/Notice.kt" to "fun OnTv(")
            .filter { (file, part) -> seeThrough in Sources.main(file).substringAfter(part).substringBefore("\n}\n") }.map { it.first })
    }

    /** Only ever shorter: a file that has been split is taken off the list. */
    @Test fun `no file grows past 300 lines`() {
        val longer = mapOf("TheaterStage.kt" to 460, "Film.kt" to 343, "Prefs.kt" to 344)
        none("split it", (app + tests).map { it.name to it.readLines().size }.filter { (name, lines) -> lines > (longer[name] ?: 300) }.map { (name, lines) -> "$name ($lines)" })
    }
}
