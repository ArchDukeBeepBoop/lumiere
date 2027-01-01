package app.lumiere.android.settings

import android.os.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import app.lumiere.android.AppState
import app.lumiere.android.BuildConfig
import app.lumiere.android.Flavor
import app.lumiere.android.PrefNames
import app.lumiere.android.Prefs
import app.lumiere.android.QuestPlaces
import app.lumiere.android.Screen
import app.lumiere.android.Updater
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.roomDoor
import app.lumiere.android.roomLook
import app.lumiere.android.ui.LibrariesEditor
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Question
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.cards.ProgressLook
import kotlin.math.abs

/**
 * Everything there is to set, for the phone, the TV and the headset alike: each draws the same list, less what is another's.
 * [app] is asked for only by what does something, so a test reads the list from the preferences alone.
 */
internal fun sections(p: Prefs, app: () -> AppState): List<Section> = listOf(
    Section("At a Glance", Symbols.stats, "What changed lately, health and libraries", glance(p, app)),
    Section("Headset", Marks.headset, "Where films play, the screen and your seat", if (Flavor.quest) headset(p) { QuestPlaces.of(app().app) } else emptyList()),
    Section("Playback", Symbols.play, "What plays next, intros and languages", playback(p)),
    Section("Subtitles & Sound", Symbols.subtitles, "Their size and look, voices and night sound", sound(p)),
    Section("Appearance", Symbols.tone, "Background, accent, text size and motion", appearance(p)),
    Section("Home & Library", Symbols.home, "Shelves, cards and how titles open", home(p, app)),
    Section("Private Room", Marks.key, "Its lock, its look and what it hides", room(p, app)),
    Section("Downloads", Symbols.download, "How much space, and when they are fetched", downloads(p, app)),
    Section("This Device", if (Flavor.phone) Symbols.phone else if (Flavor.quest) Marks.headset else Marks.screen, "Updates, storage and what is sent to the Mac", device(p, app)),
    Section("Account", Marks.person, "Who is signed in, and where", account(p, app)),
).filter { it.options.isNotEmpty() }

private fun changes(app: () -> AppState) =
    Opt.Custom("Your Changes", "What you have set differently from how Lumiere comes.", folds = true) { YourChanges(app().settings) }

private fun lately(p: Prefs, app: () -> AppState) =
    Opt.Custom("Changed Lately", if (p.lately().isEmpty()) "What you change here is listed, so that it can be undone." else "") { ChangedLately(app()) }

/** The libraries and their folders are left to the Mac and the TV in a headset. */
private fun glance(p: Prefs, app: () -> AppState) = if (Flavor.quest) emptyList() else listOf(
    lately(p, app),
    Opt.Action("Library Health", "What is wrong in the library, and what Lumiere can mend.") { app().push(Screen.Health) }.alsoCalled("broken missing duplicate repair fix incomplete"),
    Opt.Action("Open the Setup Guide", "Libraries, rooms, posters and a few first choices, step by step.") { app().push(Screen.Setup) },
    Opt.Custom("Libraries & Folders", "Every library on the server and the folders it reads.", folds = true) { LibrariesEditor(app()) },
    changes(app),
)

private fun playback(p: Prefs) = listOfNotNull(
    Opt.Toggle(p::playsNext, "The next one counts down in the credits, then plays."),
    Opt.Toggle(p::nextAfterClips, "Off, no card counts down over a home video. Play All still goes on to the next.").needs(p::playsNext).seldom().alsoCalled("clips loose countdown card"),
    choice(p::stillWatchingAfter, listOf(0, 2, 3, 4, 5, 8), "After this many in a row with nobody pressing anything."),
    Opt.Toggle(p::skipsIntros, "When off, a button offers it."),
    Opt.Toggle(p::skipCountdown, "The button waits six seconds, then skips. Cancel keeps the intro.").needs(p::skipsIntros, false).takeUnless { Flavor.phone },
    Opt.Toggle(p::goesOnHere, "What another of your devices sends here plays at the same second. It asks first when something is on, or when the title is private.").alsoCalled("handoff continue cast send phone tv"),
    Opt.Toggle(p::animeJapanese, "With English subtitles, in any library named Anime."),
    Opt.Toggle(p::videoInBackground, "A video goes on as sound when you lock the phone or leave the app.").alsoCalled("background audio").takeIf { Flavor.phone },
)

private fun sound(p: Prefs) = listOfNotNull(
    Opt.Toggle(p::subtitlesOn, "When off, only the subtitles for foreign lines show."),
    choice(p::subtitleLanguage, listOf("en", "fr", "es", "de", "it", "pt", "ja"), "Chosen first when a title has several, and fetched when it has none."),
    choice(p::subtitleSize, PrefNames.SIZES.indices.toList(), "For plain subtitles. Styled ones keep their own.", sample = Sample.Subtitles),
    choice(p::subtitleStyle, PrefNames.LOOKS.indices.toList(), "For plain subtitles.", sample = Sample.Subtitles),
    height(p).takeIf { Flavor.phone },
    // The headset's theater draws its own captions, so there is no picture to burn them into.
    Opt.Toggle(p::burnsInSubtitles, "Anime's styled subtitles become part of the picture. It is heavier, and some 10-bit files refuse it.").seldom().takeUnless { Flavor.quest },
    choice(p::dialogueBoost, PrefNames.BOOSTS, "Voices louder over music and effects."),
    Opt.Toggle(p::nightSound, "Loud scenes quieter, quiet ones louder.").alsoCalled("volume late"),
    Opt.Toggle(p::nightAuto, "Night sound and clearer voices by themselves, until 6 am.").needs(p::nightSound, false).seldom(),
    Opt.Toggle(p::musicKeepsPlaying, "When the queue ends. Off, it stops.").alsoCalled("radio autoplay"),
    Opt.Toggle(p::musicEvensVolume, "Each song is measured the first time it plays.").alsoCalled("loudness normalise volume").seldom(),
    Opt.Toggle(p::countsMusicPlays, "Half of a song, or four minutes of it, counts as a play. The Top 10s go by it.").seldom(),
)

/** Two fingers may have left them anywhere, so it says the nearest. */
private fun height(p: Prefs) = PrefNames.HEIGHTS.let { heights ->
    Opt.Pick(PrefNames.of("subtitleLift"), "Two fingers move them during a video too.", { heights.map { it.second } },
        { heights.indices.minBy { abs(heights[it].first - p.subtitleLift) } }, "subtitleLift") { p.subtitleLift = heights[it].first }
}

private fun appearance(p: Prefs) = listOfNotNull(
    choice(p::background, PrefNames.BACKGROUNDS.indices.toList(), "Black goes to the screen's edges, for an OLED.").alsoCalled("theme colour dark oled"),
    choice(p::accent, PrefNames.ACCENTS.indices.toList(), "What is chosen, and how far you have got. The private room keeps its own.").alsoCalled("theme highlight"),
    Opt.Toggle(p::wallpaperColours, "In place of Lumiere's own accent.").takeIf { Flavor.phone && Build.VERSION.SDK_INT >= 31 },
    Opt.Toggle(p::ratingsOnCards, "Out of ten, as the viewers of its own site have it.").alsoCalled("star score"),
    choice(p::textScale, listOf(0, 1, 2), if (Flavor.tv) "Larger for a screen read from across the room." else ""),
    Opt.Toggle(p::reduceMotion, "No tilting or drifting, and quick fades.").alsoCalled("animation"),
    choice(p::pictureTone, PrefNames.TONES.indices.toList(), "A light tint, for a projector that runs blue or yellow.", sample = Sample.Tone).takeIf { Flavor.tv },
    Opt.Toggle(p::filmsWarm, "Everything else keeps the tone above.").seldom().takeIf { Flavor.tv },
    Opt.Toggle(p::lampBright, "While a film plays. The device's own level comes back after.").seldom().takeIf { Flavor.tv },
    Opt.Toggle(p::dimsAtNight, "From 10 pm to 6 am, so that a menu doesn't light the room.").takeUnless { Flavor.quest },
    Opt.Toggle(p::showsClock, "In the menu and on the screensaver.").seldom().takeIf { Flavor.tv },
    choice(p::screensaverMinutes, listOf(0, 2, 5, 10, 30), "Your backdrops drift by once a menu has been left alone.").takeIf { Flavor.tv },
    Opt.Toggle(p::keepAwake, "The phone doesn't dim or lock while Lumiere is open.").takeIf { Flavor.phone },
)

private fun home(p: Prefs, app: () -> AppState) = listOfNotNull(
    Opt.Toggle(if (Flavor.phone) p::phoneUpNextMerged else p::tvUpNextMerged, "What you're partway through, next episodes and nearly finished seasons together.",
        title = PrefNames.of("tvUpNextMerged")).alsoCalled("continue watching"),
    choice(p::progressLook, ProgressLook.entries.indices.toList(), "How what you're partway through is told from what comes next.").alsoCalled("cards film frame ticket clapperboard"),
    Opt.Toggle(p::variedShelves, "Each library's own card, and mixed shelves taking turns with posters. Off, every shelf is posters.").alsoCalled("landscape layout"),
    Opt.Custom("Cards", "What each library's titles are drawn as.", folds = true) { LibraryCards(app()) }.needs(p::variedShelves).alsoCalled("ticket volume cel tape unit style"),
    Opt.Toggle(p::homeNotes, "Where you left off, or how much is new. Never in the private room.").seldom(),
    Opt.Toggle(p::rowLabels, "Now Showing, Next, New Arrivals.").seldom(),
    Opt.Toggle(p::hidesSpoilers, "Episodes you haven't watched show only their number."),
    Opt.Toggle(p::episodesOpenPage, "Choosing one shows its story first. When off, it plays at once.").takeUnless { Flavor.phone },
    Opt.Toggle(p::bannerPreviews, "A silent clip plays in the spotlight after a few seconds. It uses more memory.").seldom().takeUnless { Flavor.phone },
    Opt.Toggle(p::focusSound, "The device's own soft click, on each move.").seldom().takeIf { Flavor.tv },
    choice(p::phonePosters, listOf(2, 3, 4), "In a library, and wherever titles are in a grid.").takeIf { Flavor.phone }?.alsoCalled("card size larger smaller columns"),
    choice(p::libraryColumns, listOf(6, 7, 8, 10), "The more there are, the smaller each is.").takeUnless { Flavor.phone },
    choice(p::homeRows, listOf(0, 6, 9, 12), "Fewer are lighter on the device's memory.").seldom().takeIf { Flavor.tv },
    Opt.Custom("Order of rows", if (Flavor.quest) "The arrows move a row. The mark shows or hides it." else "OK picks a row up, up and down move it, and OK sets it down. Menu shows or hides it.") {
        if (Flavor.quest) HomeOrderByHand(p) else HomeOrder(p)
    }.takeUnless { Flavor.phone },
    Opt.Action("Show the remote tour again", "The three cards from the first time.") { p.tvTourShown = false; app().tab(Screen.Home) }.seldom().takeIf { Flavor.tv },
)

private fun room(p: Prefs, app: () -> AppState): List<Opt> {
    /** The room may be open as its look is changed. */
    fun look() = app().run { if (roomOpen) roomLook() }
    return listOfNotNull(
        Opt.Custom("What it does", "Its libraries stay off Home, search, Up Next and Downloads until you open it. It keeps them off a screen others can see. It is not encryption.") {},
        Opt.Toggle(p::privateFollowsMac, "When off, this device keeps a list of its own."),
        Opt.Custom("Private libraries") { PrivateLibraries(app()) },
        Opt.Toggle(p::roomRequiresUnlock, title = "Ask to unlock it", live = { "Ask to unlock it" to roomDoor(p) }),
        choice(p::roomLockMinutes, listOf(0, 1, 5, 15, 60, -1), "At once is safest.", title = "Shut it after leaving the app"),
        Opt.Toggle(p::roomUsesOwnTheme, "So it is plain which space is open.", title = "Grey inside", then = ::look),
        Opt.Toggle(p::roomHidesNames, if (Flavor.phone) "Covers alone, in every list." else "A title is named only while it is chosen.", title = "Hide names"),
        choice(p::roomBackdrop, listOf(40, 60, 80, 100), "A share of its regular height.", title = "Spotlight height").seldom(),
        Opt.Toggle(p::roomDamask, "A quiet pattern, a tone above the page.", title = "Damask behind pages").seldom(),
        Opt.Toggle(if (Flavor.phone) p::roomBlursCovers else p::tvBlursCovers, "They are clear only on a title's own page.", title = "Blur covers", then = ::look),
        // A window that can't be captured is black in the headset.
        Opt.Toggle(p::roomBlocksCapture, if (Build.VERSION.SDK_INT >= 33) "No screenshots or recordings. The app switcher never pictures it."
            else "No screenshots or recordings, and no picture in the app switcher.", title = "Block screenshots").takeUnless { Flavor.quest },
        Opt.Custom("This device's PIN", "It guards Settings, and the room where the device has no lock of its own.") { DevicePin(app()) },
    )
}

private fun downloads(p: Prefs, app: () -> AppState) = listOf(
    Opt.Toggle(p::downloadsWifiOnly, "Not over mobile data, nor a hotspot that charges."),
    choice(p::downloadCapGb, if (Flavor.phone) listOf(0, 16, 32, 64, 128) else listOf(0, 2, 4, 8, 12), "One that would go past it isn't started."),
    Opt.Toggle(p::keepNextReady, "The next two episodes of what you're watching are saved here, for when the Mac is asleep. They go once you've watched them."),
    Opt.Custom("Shows Kept Ready", "Their next episodes are always on this device. Choose more from a show's menu.", folds = true) { ShowsKept(app()) }.alsoCalled("offline automatic episodes"),
    Opt.Action("Make Room", live = { "Make Room" to spaceTaken(app()) }) { app().push(Screen.MakeRoom) }.alsoCalled("free up space delete storage"),
)

private fun device(p: Prefs, app: () -> AppState) = listOfNotNull(
    Opt.Action("Software Update", live = { Updater.describe(Updater.status, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, System.currentTimeMillis()) }) { app().updateItself() },
    Opt.Action("Use this phone as the TV's remote", "On the same Wi-Fi as the TV.") { app().push(Screen.Remote) }.takeIf { Flavor.phone },
    Opt.Toggle(p::remoteTouchpad, "Swipe to move and tap to choose, in place of arrows.").takeIf { Flavor.phone },
    Opt.Toggle(p::phoneRemote, "Phones on this Wi-Fi can pair with a code shown here, then steer the TV.").takeIf { Flavor.tv },
    Opt.Action("Pair a phone now", "Shows a code. Enter it in Lumiere on the phone, under TV Remote.") { RemoteHost.pairNow() }.takeIf { Flavor.tv },
    Opt.Action("Forget paired phones", "Each has to pair again with a new code.") {
        app().question = Question("Forget paired phones?", "Each has to pair again with a new code.", "Forget") { RemoteHost.forgetAll(); Notice.show("Paired phones forgotten") }
    }.takeIf { Flavor.tv },
    Opt.Action("Send diagnostics to the Mac", "This device's recent log, for when something is wrong.") { app().sendDiagnostics() }.seldom().takeUnless { Flavor.quest },
    Opt.Action("View diagnostics", "What would be sent.") { app().push(Screen.DiagnosticsView) }.seldom().takeUnless { Flavor.quest },
    Opt.Custom("About this device") { AboutDevice(app()) },
)

private fun account(p: Prefs, app: () -> AppState) = listOfNotNull(
    Opt.Custom("Signed in") { SignedIn(app()) },
    lately(p, app).takeIf { Flavor.quest },
    changes(app).takeIf { Flavor.quest },
    Opt.Custom("Change password", folds = true) { ChangePassword(app()) }.takeIf { Flavor.phone },
    Opt.Custom("Signed-in devices", "Sign out one you have lost or no longer use. A device unused for 90 days is signed out by itself.", folds = true) { SignIns(app()) },
    Opt.Action("Sign out", "On this device only.") {
        app().question = Question("Sign out?", "You'll need your password to come back.", "Sign Out") { app().signOut() }
    },
)
