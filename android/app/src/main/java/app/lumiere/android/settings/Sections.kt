package app.lumiere.android.settings

import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
import app.lumiere.android.AppState
import app.lumiere.android.BuildConfig
import app.lumiere.android.Flavor
import app.lumiere.android.PrefNames
import app.lumiere.android.Prefs
import app.lumiere.android.QuestPlaces
import app.lumiere.android.Screen
import app.lumiere.android.Updater
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.roomDoor
import app.lumiere.android.roomLook
import app.lumiere.android.ui.LibrariesEditor
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Question
import kotlin.math.abs

/**
 * Everything there is to set, for the phone, the TV and the headset alike: each draws the same list, less what is another's.
 * [app] is asked for only by what does something, so a test reads the list from the preferences alone.
 */
internal fun sections(p: Prefs, app: () -> AppState): List<Section> = listOf(
    Section("Your Setup", Icons.Default.Settings, setup(app)),
    Section("Headset", Icons.Default.ViewInAr, if (Flavor.quest) headset(p) { QuestPlaces.of(app().app) } else emptyList()),
    Section("Playback", Icons.Default.PlayArrow, playback(p)),
    Section("Subtitles & Sound", Icons.Default.Subtitles, sound(p)),
    Section("Appearance", Icons.Default.Tune, appearance(p)),
    Section("Home & Library", Icons.Default.Home, home(p, app)),
    Section("Private Room", Icons.Default.Lock, room(p, app)),
    Section("Downloads", Icons.Default.Download, downloads(p, app)),
    Section("This Device", Icons.Default.Memory, device(p, app)),
    Section("Account", Icons.Default.Person, account(app)),
).filter { it.options.isNotEmpty() }

private fun changes(app: () -> AppState) =
    Opt.Custom("Your Changes", "What you have set differently from how Lumiere comes.", folds = true) { YourChanges(app().settings) }

/** The libraries and their folders are left to the Mac and the TV in a headset. */
private fun setup(app: () -> AppState) = if (Flavor.quest) emptyList() else listOf(
    Opt.Action("Open the Setup Guide", "Libraries, rooms, posters and a few first choices, step by step.") { app().push(Screen.Setup) },
    Opt.Custom("Libraries & Folders", "Every library on the server and the folders it reads.", folds = true) { LibrariesEditor(app()) },
    changes(app),
)

private fun playback(p: Prefs) = listOfNotNull(
    Opt.Toggle(p::playsNext, "The next one counts down in the credits, then plays."),
    choice(p::stillWatchingAfter, listOf(0, 2, 3, 4, 5, 8), "After this many in a row with nobody pressing anything."),
    Opt.Toggle(p::skipsIntros, "When off, a button offers it."),
    Opt.Toggle(p::skipCountdown, "The button waits six seconds, then skips. Back keeps the intro.").takeUnless { Flavor.phone },
    Opt.Toggle(p::animeJapanese, "With English subtitles, in any library named Anime."),
    Opt.Toggle(p::videoInBackground, "A video goes on as sound when you lock the phone or leave the app.").takeIf { Flavor.phone },
)

private fun sound(p: Prefs) = listOfNotNull(
    Opt.Toggle(p::subtitlesOn, "When off, only the subtitles for foreign lines show."),
    choice(p::subtitleLanguage, listOf("en", "fr", "es", "de", "it", "pt", "ja"), "Chosen first when a title has several, and fetched when it has none."),
    choice(p::subtitleSize, PrefNames.SIZES.indices.toList(), "For plain subtitles. Styled ones keep their own.", sample = Sample.Subtitles),
    choice(p::subtitleStyle, PrefNames.LOOKS.indices.toList(), "For plain subtitles.", sample = Sample.Subtitles),
    height(p).takeIf { Flavor.phone },
    // The headset's theater draws its own captions, so there is no picture to burn them into.
    Opt.Toggle(p::burnsInSubtitles, "Anime's styled subtitles become part of the picture. It is heavier, and some 10-bit files refuse it.").takeUnless { Flavor.quest },
    choice(p::dialogueBoost, PrefNames.BOOSTS, "Voices louder over music and effects."),
    Opt.Toggle(p::nightSound, "Loud scenes quieter, quiet ones louder."),
    Opt.Toggle(p::nightAuto, "Night sound and clearer voices by themselves, until 6 am."),
    Opt.Toggle(p::countsMusicPlays, "A song heard to its end counts as played. Top 10 Artists goes by it."),
)

/** Two fingers may have left them anywhere, so it says the nearest. */
private fun height(p: Prefs) = PrefNames.HEIGHTS.let { heights ->
    Opt.Pick(PrefNames.of("subtitleLift"), "Two fingers move them during a video too.", { heights.map { it.second } },
        { heights.indices.minBy { abs(heights[it].first - p.subtitleLift) } }, "subtitleLift") { p.subtitleLift = heights[it].first }
}

private fun appearance(p: Prefs) = listOfNotNull(
    Opt.Toggle(p::wallpaperColours, "In place of Lumiere's own accent.").takeIf { Flavor.phone && Build.VERSION.SDK_INT >= 31 },
    choice(p::textScale, listOf(0, 1, 2), if (Flavor.tv) "Larger for a screen read from across the room." else ""),
    Opt.Toggle(p::reduceMotion, "No tilting or drifting, and quick fades."),
    choice(p::pictureTone, PrefNames.TONES.indices.toList(), "A light tint, for a projector that runs blue or yellow.", sample = Sample.Tone).takeIf { Flavor.tv },
    Opt.Toggle(p::filmsWarm, "Everything else keeps the tone above.").takeIf { Flavor.tv },
    Opt.Toggle(p::lampBright, "While a film plays. The device's own level comes back after.").takeIf { Flavor.tv },
    Opt.Toggle(p::dimsAtNight, "From 10 pm to 6 am, so that a menu doesn't light the room.").takeUnless { Flavor.quest },
    Opt.Toggle(p::showsClock, "In the menu and on the screensaver.").takeIf { Flavor.tv },
    choice(p::screensaverMinutes, listOf(0, 2, 5, 10, 30), "Your backdrops drift by once a menu has been left alone.").takeIf { Flavor.tv },
    Opt.Toggle(p::keepAwake, "The phone doesn't dim or lock while Lumiere is open.").takeIf { Flavor.phone },
)

private fun home(p: Prefs, app: () -> AppState) = listOfNotNull(
    Opt.Toggle(if (Flavor.phone) p::phoneUpNextMerged else p::tvUpNextMerged, "What you're partway through, next episodes and nearly finished seasons together.",
        title = PrefNames.of("tvUpNextMerged")),
    Opt.Toggle(p::hidesSpoilers, "Episodes you haven't watched show only their number."),
    Opt.Toggle(p::episodesOpenPage, "Choosing one shows its story first. When off, it plays at once.").takeUnless { Flavor.phone },
    Opt.Toggle(p::bannerPreviews, "A silent clip plays in the spotlight after a few seconds. It uses more memory.").takeUnless { Flavor.phone },
    Opt.Toggle(p::focusSound, "The device's own soft click, on each move.").takeIf { Flavor.tv },
    choice(p::libraryColumns, listOf(6, 7, 8, 10), "The more there are, the smaller each is.").takeUnless { Flavor.phone },
    choice(p::homeRows, listOf(0, 6, 9, 12), "Fewer are lighter on the device's memory.").takeIf { Flavor.tv },
    Opt.Custom("Order of rows", if (Flavor.quest) "The arrows move a row. The mark shows or hides it." else "OK picks a row up, up and down move it, and OK sets it down. Menu shows or hides it.") {
        if (Flavor.quest) HomeOrderByHand(p) else HomeOrder(p)
    }.takeUnless { Flavor.phone },
    Opt.Action("Show the remote tour again", "The three cards from the first time.") { p.tvTourShown = false; app().tab(Screen.Home) }.takeIf { Flavor.tv },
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
    Opt.Action("Free up space", live = { "Free up space" to spaceTaken(app()) }) { app().freeSpace() },
)

private fun device(p: Prefs, app: () -> AppState) = listOfNotNull(
    Opt.Action("Software Update", live = { Updater.describe(Updater.status, BuildConfig.VERSION_NAME, System.currentTimeMillis()) }) { app().updateItself() },
    Opt.Action("Use this phone as the TV's remote", "On the same Wi-Fi as the TV.") { app().push(Screen.Remote) }.takeIf { Flavor.phone },
    Opt.Toggle(p::remoteTouchpad, "Swipe to move and tap to choose, in place of arrows.").takeIf { Flavor.phone },
    Opt.Toggle(p::phoneRemote, "Phones on this Wi-Fi can pair with a code shown here, then steer the TV.").takeIf { Flavor.tv },
    Opt.Action("Pair a phone now", "Shows a code. Enter it in Lumiere on the phone, under TV Remote.") { RemoteHost.pairNow() }.takeIf { Flavor.tv },
    Opt.Action("Forget paired phones", "Each has to pair again with a new code.") {
        app().question = Question("Forget paired phones?", "Each has to pair again with a new code.", "Forget") { RemoteHost.forgetAll(); Notice.show("Paired phones forgotten") }
    }.takeIf { Flavor.tv },
    Opt.Action("Send diagnostics to the Mac", "This device's recent log, for when something is wrong.") { app().sendDiagnostics() }.takeUnless { Flavor.quest },
    Opt.Action("View diagnostics", "What would be sent.") { app().push(Screen.DiagnosticsView) }.takeUnless { Flavor.quest },
    Opt.Custom("About this device") { AboutDevice(app()) },
)

private fun account(app: () -> AppState) = listOfNotNull(
    Opt.Custom("Signed in") { SignedIn(app()) },
    changes(app).takeIf { Flavor.quest },
    Opt.Custom("Change password", folds = true) { ChangePassword(app()) }.takeIf { Flavor.phone },
    Opt.Custom("Signed-in devices", "Sign out one you have lost or no longer use. A device unused for 90 days is signed out by itself.", folds = true) { SignIns(app()) },
    Opt.Action("Sign out", "On this device only.") {
        app().question = Question("Sign out?", "You'll need your password to come back.", "Sign Out") { app().signOut() }
    },
)
