@file:OptIn(ExperimentalFoundationApi::class)

package app.lumiere.android

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import app.lumiere.android.api.Item
import app.lumiere.android.api.libraries
import app.lumiere.android.api.tryTo
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.downloads.DownloadsScreen
import app.lumiere.android.downloads.MakeRoomScreen
import app.lumiere.android.downloads.SavedShowScreen
import app.lumiere.android.downloads.TripScreen
import app.lumiere.android.downloads.keepUp
import app.lumiere.android.handoff.Arrivals
import app.lumiere.android.health.HealthKindScreen
import app.lumiere.android.health.HealthScreen
import app.lumiere.android.local.OnThisPhoneScreen
import app.lumiere.android.music.AlbumScreen
import app.lumiere.android.music.ArtistScreen
import app.lumiere.android.music.Music
import app.lumiere.android.music.MusicGenreScreen
import app.lumiere.android.music.MusicScreen
import app.lumiere.android.music.PhoneNowPlaying
import app.lumiere.android.player.ImmersiveLandscape
import app.lumiere.android.player.PlayerScreen
import app.lumiere.android.remote.PairingCode
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.remote.RemoteScreen
import app.lumiere.android.settings.PhoneSettings
import app.lumiere.android.settings.PhoneSettingsPage
import app.lumiere.android.settings.TvSettings
import app.lumiere.android.tv.DiagnosticsScreen
import app.lumiere.android.tv.QuickToggles
import app.lumiere.android.tv.TvActions
import app.lumiere.android.tv.TvDetailScreen
import app.lumiere.android.tv.TvLibraryScreen
import app.lumiere.android.tv.TvNowPlayingScreen
import app.lumiere.android.tv.TvPersonScreen
import app.lumiere.android.tv.TvSearchScreen
import app.lumiere.android.ui.Asking
import app.lumiere.android.ui.CollectionsScreen
import app.lumiere.android.ui.DetailScreen
import app.lumiere.android.ui.EditScreen
import app.lumiere.android.ui.ExitDialog
import app.lumiere.android.ui.FavouritesScreen
import app.lumiere.android.ui.GenreScreen
import app.lumiere.android.ui.HistoryScreen
import app.lumiere.android.ui.HomeScreen
import app.lumiere.android.ui.LibraryFilters
import app.lumiere.android.ui.LibraryScreen
import app.lumiere.android.music.hold
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.LocalChanges
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.LocalLedger
import app.lumiere.android.ui.Night
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.PersonScreen
import app.lumiere.android.ui.PhoneActions
import app.lumiere.android.ui.PhoneLibraryScreen
import app.lumiere.android.ui.PinPad
import app.lumiere.android.ui.PlaylistScreen
import app.lumiere.android.ui.PlaylistsScreen
import app.lumiere.android.ui.SavedSearchScreen
import app.lumiere.android.ui.Screensaver
import app.lumiere.android.ui.SearchScreen
import app.lumiere.android.ui.SetupScreen
import app.lumiere.android.ui.SignInScreen
import app.lumiere.android.ui.Tint
import app.lumiere.android.ui.WhileSeen
import app.lumiere.android.ui.rememberTvScroll
import app.lumiere.android.widget.ResumeWidget
import coil.compose.LocalImageLoader
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything a window shows. [theater]: the Quest's second window, which only plays the film; what the app does by itself is the lobby's. */
@Composable
internal fun App(state: AppState, theater: Boolean, onExit: () -> Unit) {
    val tv = LocalFormFactor.current.isTv
    val activity = checkNotNull(LocalActivity.current)
    state.isTv = tv
    LookEffects(state, activity)
    if (!theater) Upkeep(state, activity, tv)

    val server = state.server
    if (state.session == null || server == null) {
        SignInScreen(state)
        return
    }
    BackHandler {
        when {
            state.pop() -> Unit
            tv && !Flavor.quest && !state.tvMenuOpen -> state.tvMenuOpen = true
            else -> state.confirmExit = true
        }
    }

    @Suppress("DEPRECATION")
    CompositionLocalProvider(
        LocalImageLoader provides remember(server) { Artwork.loader(activity, server, tv) },
        LocalCardMenu provides { item: Item -> state.hold(item) },
        LocalBringIntoViewSpec provides if (tv) rememberTvScroll() else LocalBringIntoViewSpec.current,
        LocalLedger provides state.ledger,
        LocalChanges provides state.changes,
    ) {
        Box(Modifier.fillMaxSize().onFocusChanged { state.hasRemote = it.hasFocus }) {
            // Whoever has the device when the room shuts sees nothing of it slide or fade away.
            key(state.timesShut) {
                if (!tv && state.top is Screen.Player) ImmersiveLandscape()
                Shell(state) { Page(state, it, tv) }
                // The TV's alone: a phone has its own lock screen.
                if (Flavor.tv && state.top !is Screen.Player) Screensaver(state, state.saverPool)
                if (tv) TvActions(state) else PhoneActions(state)
                state.filtering?.let { shelf -> LibraryFilters(shelf) { state.filtering = null } }
                QuickToggles(state)
                Notice.Host()
                PairingCode()
                if (state.confirmExit) ExitDialog(onStay = { state.confirmExit = false; state.tvMenuOpen = false }, onLeave = onExit)
                state.pinFor?.let { action ->
                    PinPad("Enter this device's PIN", takes = { pin ->
                        (pin == state.settings.devicePin).also { right -> if (right) { state.pinOpen = true; state.pinFor = null; action() } }
                    }, onCancel = { state.pinFor = null })
                }
                if (state.choosingPin) PinPad("Choose a four-digit PIN", takes = { state.settings.devicePin = it; state.pinOpen = true; state.choosingPin = false; true },
                    onCancel = { state.choosingPin = false })
                state.question?.let { Asking(it) { state.question = null } }
            }
            // Over everything but a film: the tabs, the menus and the questions light a dark room as much as the page does.
            if (Night.on && !state.top.fillsTheScreen) Box(Modifier.fillMaxSize().background(Palette.atNight))
        }
    }
}

@Composable
private fun Page(state: AppState, screen: Screen, tv: Boolean) {
    when (screen) {
        Screen.Home -> HomeScreen(state)
        is Screen.Library -> if (tv) TvLibraryScreen(state, screen.view.id) else LibraryScreen(state, screen.view)
        is Screen.Detail -> if (tv) TvDetailScreen(state, screen.id, screen.seasonId) else DetailScreen(state, screen.id, screen.seasonId)
        // Every showing has a player and a view of its own. One kept for the next film played its sound to a view whose player had gone.
        is Screen.Player -> key(screen) { PlayerScreen(state, screen) }
        Screen.Search -> if (tv) TvSearchScreen(state) else SearchScreen(state)
        Screen.Settings -> if (tv) TvSettings(state) else PhoneSettings(state)
        is Screen.SettingsPage -> PhoneSettingsPage(state, screen.section)
        is Screen.SavedSearch -> SavedSearchScreen(state, screen.words)
        Screen.Downloads -> DownloadsScreen(state)
        is Screen.SavedShow -> SavedShowScreen(state, screen.show)
        Screen.Trip -> TripScreen(state)
        Screen.MakeRoom -> MakeRoomScreen(state)
        Screen.Remote -> RemoteScreen(state)
        Screen.PhoneLibrary -> PhoneLibraryScreen(state)
        Screen.OnThisPhone -> OnThisPhoneScreen(state)
        is Screen.Music -> MusicScreen(state, screen.view)
        is Screen.Album -> AlbumScreen(state, screen.id)
        is Screen.Artist -> ArtistScreen(state, screen.artist, screen.libraryId, screen.ids, screen.imageId, screen.imageTag)
        Screen.NowPlaying -> if (tv) TvNowPlayingScreen(state) else PhoneNowPlaying(state)
        is Screen.Edit -> EditScreen(state, screen.id)
        Screen.Favourites -> FavouritesScreen(state)
        Screen.History -> HistoryScreen(state)
        Screen.Collections -> CollectionsScreen(state)
        Screen.Playlists -> PlaylistsScreen(state)
        is Screen.Playlist -> PlaylistScreen(state, screen.id, screen.name)
        is Screen.Person -> if (tv) TvPersonScreen(state, screen.id, screen.name) else PersonScreen(state, screen.id, screen.name)
        is Screen.Genre -> GenreScreen(state, screen.name, screen.tag)
        is Screen.MusicGenre -> MusicGenreScreen(state, screen.name, screen.libraryId, tv)
        Screen.DiagnosticsView -> DiagnosticsScreen(state)
        Screen.Health -> HealthScreen(state)
        is Screen.HealthOf -> HealthKindScreen(state, screen.kind)
        Screen.TvLibrary -> TvLibraryScreen(state)
        Screen.Setup -> SetupScreen(state)
    }
}

/** What the settings do to the whole window: the night dimming, stillness, and what the screen may do. */
@Composable
private fun LookEffects(state: AppState, activity: Activity) {
    val window = activity.window
    val settings = state.settings
    LaunchedEffect(settings.dimsAtNight) {
        while (true) {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            // A headset lights no room but its own.
            Night.on = !Flavor.quest && settings.dimsAtNight && (hour >= 22 || hour < 6)
            delay(5 * 60_000L)
        }
    }
    // Still when asked to be, here or by the device's own Remove Animations, and on a projector while music plays: its little
    // processor is left to the sound.
    WhileSeen(Music.isPlaying, settings.reduceMotion) {
        Motion.reduced = settings.reduceMotion || !ValueAnimator.areAnimatorsEnabled() || (Device.lowMemory && Music.isPlaying)
    }
    // No screenshots or recordings of the private room, where Settings asks. Never on the Quest, where a secure window draws
    // black inside the headset's room.
    val open = state.roomOpen && !Flavor.quest
    val secret = open && settings.roomBlocksCapture
    LaunchedEffect(secret) { window.setFlag(WindowManager.LayoutParams.FLAG_SECURE, secret) }
    // The app switcher's picture outlasts the room, and is what shows first on the way back. Android 13 can leave it out.
    LaunchedEffect(open) { if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!open) }
    LaunchedEffect(settings.keepAwake) { window.setFlag(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, settings.keepAwake) }
}

private fun Window.setFlag(flag: Int, on: Boolean) = if (on) addFlags(flag) else clearFlags(flag)

/** What the app does by itself while it is open: updates, the phone's remote, crash reports, and settings kept in step with the Mac. */
@Composable
private fun Upkeep(state: AppState, activity: Activity, tv: Boolean) {
    val settings = state.settings
    LaunchedEffect(Unit) {
        // The launch window's icon has done its job once a frame is drawn; a plain ground costs the projector nothing to redraw.
        withFrameNanos { }
        activity.window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        CrashGuard.started(activity)
        Diagnostics.privacy = {
            "private libraries ${if (state.privacyKnown) "${state.privateLibraries.size}" else "not yet known"}" +
                " (${if (settings.privateFollowsMac) "from the Mac" else "set here"}), room ${if (state.roomOpen) "open" else "shut"}"
        }
    }
    val server = state.server
    val signedIn = state.session != null
    LaunchedEffect(server) {
        while (server != null) {
            Updater.check(server)
            if (tv) Updater.ready?.let {
                Notice.show("Update available", "Lumiere ${Version.words(it.name, it.code, besides = BuildConfig.VERSION_CODE)} is on the Mac. Install it from Settings.", Icons.Default.SystemUpdate, Tint.blue)
            }
            delay(12 * 3600_000L)
        }
    }
    LaunchedEffect(server) {
        CrashGuard.takeCrash(activity)?.let { crash ->
            Diagnostics.note(crash)
            if (server == null || !Diagnostics.send(server)) Diagnostics.note("(crash report not sent)")
        }
    }
    LaunchedEffect(server, signedIn) { if (server != null && signedIn) settings.followMac(server) }
    LaunchedEffect(server, signedIn) { if (signedIn) state.freshenSignIn() }
    // A server with no libraries yet: the guide, once.
    LaunchedEffect(server, signedIn) {
        if (server == null || !signedIn || settings.setupDone) return@LaunchedEffect
        val libraries = tryTo { server.libraries() }.getOrNull() ?: return@LaunchedEffect
        if (libraries.isEmpty()) state.push(Screen.Setup) else settings.setupDone = true
    }
    val playing = state.top is Screen.Player
    LaunchedEffect(server, signedIn, playing) { if (server != null && signedIn && !playing) state.keepUp() }
    // A library made private is off the device's home screen at once.
    LaunchedEffect(state.privateLibraries) { ResumeWidget.update(activity) }
    WhileSeen(server, signedIn, settings.goesOnHere) { if (server != null && signedIn && settings.goesOnHere) Arrivals(state, activity).follow(server) }
    // The phone as remote: listening only on a TV, only when allowed in Settings.
    LaunchedEffect(tv, settings.phoneRemote, signedIn) {
        if (!Flavor.listensForRemote || !tv || !settings.phoneRemote || !signedIn) { RemoteHost.stop(); return@LaunchedEffect }
        RemoteHost.actions = RemoteHost.Actions(
            key = { pressRemoteKey(activity, state, it) },
            play = { id, start -> state.scope.launch { state.openFromOutside(id) { Screen.Player(id, start) } } },
        )
        RemoteHost.start(activity, "Lumiere on ${Build.MODEL}")
    }
}
