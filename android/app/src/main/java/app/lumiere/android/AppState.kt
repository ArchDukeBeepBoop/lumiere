package app.lumiere.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.api.Item
import app.lumiere.android.api.LibraryQuery
import app.lumiere.android.api.Server
import app.lumiere.android.api.Session
import app.lumiere.android.api.SnapshotCache
import app.lumiere.android.api.tryTo
import app.lumiere.android.cache.CacheSync
import app.lumiere.android.cache.LibraryCache
import app.lumiere.android.cache.WatchLedger
import app.lumiere.android.cache.itemOrSaved
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.downloads.KeptShows
import app.lumiere.android.downloads.ShowKeeper
import app.lumiere.android.music.Music
import app.lumiere.android.tv.WatchNext
import app.lumiere.android.ui.Idle
import app.lumiere.android.ui.LibraryShelf
import app.lumiere.android.ui.LocalChanges
import app.lumiere.android.ui.Look
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Question
import app.lumiere.android.ui.RoomTheme
import app.lumiere.android.widget.ResumeWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One window's session and screen stack. What outlives a window, or is shared by two, is one per app: the stores below.
 * [scope] is the window's: what a menu starts is run in it, so that it goes on once the menu has closed.
 */
class AppState(context: Context, val scope: CoroutineScope) {
    val app: Context = context.applicationContext
    private val prefs = context.getSharedPreferences("lumiere", Context.MODE_PRIVATE)
    private val saved = SavedSession(prefs)
    private val keeper = SignInKeeper(prefs)
    val settings = Prefs.of(context).also(Look::by)
    /** Positions and watched marks kept here first, sent to the Mac after. */
    val ledger = WatchLedger.of(context)
    val downloads = Downloads.of(context)
    val savedSearches = SavedSearches.of(context)
    /** The device's copy of the video libraries, and what keeps it current. */
    val cache = LibraryCache.of(context)
    val cacheSync = CacheSync.of(context)

    /** Starts keeping the copy current, when signed in. */
    fun followLibrary() {
        val s = session ?: return
        server?.let { cacheSync.start(it, s.userId) }
    }

    /** Whether the private room is open right now. Never saved: the app opens with it shut, and leaving the app shuts it (MainActivity). */
    var roomOpen by mutableStateOf(false)

    /** How often it has shut. What it showed goes from the screen with that, at once: see App. */
    var timesShut by mutableIntStateOf(0)
        private set

    /**
     * The Mac's private libraries, from the server; see Prefs.privateFollowsMac. Kept between launches, because the
     * saved Home is drawn before the Mac answers.
     */
    private var _macPrivate by mutableStateOf(prefs.getStringSet("macPrivate", null)?.toSet())
    var macPrivate: Set<String>
        get() = _macPrivate.orEmpty()
        set(v) { _macPrivate = v; prefs.edit().putStringSet("macPrivate", v).apply() }

    /** Whether it is known yet which libraries are private. Until it is, the ordinary room shows nothing rather than risk showing them all. */
    val privacyKnown: Boolean get() = !settings.privateFollowsMac || _macPrivate != null

    val privateLibraries: Set<String>
        get() = if (settings.privateFollowsMac) macPrivate else settings.privateLibraries

    /** The card the remote is on, for Play/Pause to start it. */
    var focusedItem: Item? = null

    /** Whether anything on the screen has the remote, as far as Compose says. A page asks for certain: see Place.held. */
    var hasRemote by mutableStateOf(false)
    /** The TV's menu, opened with Back, or with Left from the page's first card. */
    var tvMenuOpen by mutableStateOf(false)
    /** "Row 3 of 9" of Home, for the menu. */
    var homePosition by mutableStateOf<String?>(null)
    /** Set at start: this is the TV layout, whose blur setting is its own. */
    var isTv = false
    /** Home's quick toggles (hold Menu on Home). */
    var quickToggles by mutableStateOf(false)
    /** Up Next's first title on Home, for Play pressed twice. */
    var upNextTop: Item? = null
    /** Each library's order and filters, kept while the app is open. */
    val libraryQueries = mutableMapOf<String, LibraryQuery>()
    /** The library whose filters are open over the page. */
    var filtering by mutableStateOf<LibraryShelf?>(null)
    /** The genres asked for so far, by the libraries they are of. See [genreCards]. */
    val knownGenres = mutableMapOf<Set<String>, List<GenreCard>>()
    /** Searches made inside the room: kept in memory only, gone when it shuts. */
    var roomSearches by mutableStateOf<List<String>>(emptyList())
    /** Titles just marked watched: kept off Up Next before the server's next answer. */
    var justWatched by mutableStateOf<Set<String>>(emptySet())
    /** "Leave Lumiere?" is showing. */
    var confirmExit by mutableStateOf(false)
    /** Something being asked before it is done. */
    var question by mutableStateOf<Question?>(null)
    /** The pad for this device's own PIN is open. */
    var choosingPin by mutableStateOf(false)

    /** A card whose actions are open; see TvActions and PhoneActions. */
    var actionsFor by mutableStateOf<Item?>(null)
    /** How often something a page may be showing was changed by hand: a mark, a star, a list. See [LocalChanges]. */
    var changes by mutableIntStateOf(0)

    /** Backdrops for the screensaver: what Home last showed. */
    var saverPool by mutableStateOf<List<Item>>(emptyList())

    /** Waiting on the device PIN before this runs; see [guarded]. */
    var pinFor by mutableStateOf<(() -> Unit)?>(null)
    /** The PIN was given since the app last came to the front. */
    var pinOpen = false

    /** Runs [action], after the PIN where Settings has one. */
    fun guarded(action: () -> Unit) {
        if (settings.devicePin.isEmpty() || pinOpen) action() else pinFor = action
    }

    /** When the app was left with the room open, for the lock timer. */
    var leftAt: Long? = null

    fun closeRoom() {
        roomOpen = false
        timesShut++
        actionsFor = null
        filtering = null
        Notice.clear()
        roomSearches = emptyList()
        RoomTheme.isOn = false
        RoomTheme.blursCovers = false
        RoomTheme.inside = false
        Music.leaveRoom()
    }

    /** Hidden right now: the private libraries outside the room, the rest inside. */
    fun hides(libraryId: String?): Boolean {
        if (!privacyKnown && !roomOpen) return true
        val private = libraryId != null && libraryId in privateLibraries
        return if (roomOpen) !private else private
    }

    /** Of the private room: opened inside it, kept in one of its libraries, or not known yet not to be. Never named outside the window. */
    fun isPrivate(libraryId: String?): Boolean = roomOpen || !privacyKnown || (libraryId != null && libraryId in privateLibraries)

    fun visible(items: List<Item>): List<Item> = when {
        !privacyKnown && !roomOpen -> emptyList()
        privateLibraries.isEmpty() && !roomOpen -> items
        else -> items.filter { !hides(it.libraryId) }
    }

    /** Of [items], those that may be shown here and that "Not Interested" has not turned away. */
    fun wanted(items: List<Item>): List<Item> {
        val turnedAway = settings.notInterested.toSet()
        return visible(items).filter { it.id !in turnedAway && it.seriesId !in turnedAway }
    }

    fun visibleViews(views: List<Item>): List<Item> = when {
        !privacyKnown && !roomOpen -> emptyList()
        privateLibraries.isEmpty() && !roomOpen -> views
        else -> views.filter { !hides(it.id) }
    }

    val deviceId: String get() = saved.deviceId

    var session by mutableStateOf(saved.load())
        private set

    var server: Server? = session?.let(saved::server)
        private set

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val top: Screen get() = stack.last()

    /** The libraries, kept from Home: the player tells an anime library by them, and the tab bar whether there is music. */
    var views by mutableStateOf<List<Item>>(emptyList())

    /** Episodes started by themselves in a row; any episode chosen by hand resets it. */
    var autoStreak = 0
    /** When the current run of episodes playing by themselves began. */
    var autoSince: Long? = null

    /** Where a film plays instead of here, if anywhere (the Quest's theater, from its lobby window); true when taken. */
    var playElsewhere: ((Screen.Player) -> Boolean)? = null

    fun push(screen: Screen) {
        if (screen is Screen.Player && playElsewhere?.invoke(screen) == true) return
        if (screen is Screen.Player) autoStreak = if (screen.auto) autoStreak + 1 else 0
        if (screen is Screen.Player) autoSince = if (screen.auto) autoSince ?: System.currentTimeMillis() else null
        stack += screen
        // Never from the room: nothing private is kept outside it.
        if (screen is Screen.Detail && !roomOpen) settings.rememberOpened(screen.id)
    }

    /** A tab from the bar: Home underneath it, so Back returns Home. */
    fun tab(screen: Screen) {
        tvMenuOpen = false
        stack.clear()
        stack += Screen.Home
        if (screen != Screen.Home) stack += screen
    }

    /** [screen] in place of the one on top: the same title opened again, which counts as no other episode. */
    fun replace(screen: Screen) { stack[stack.lastIndex] = screen }

    /** False when there is nothing to go back to, so the activity closes. */
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** A new token in place of an old one, now and then: see [SignInKeeper]. */
    suspend fun freshenSignIn() {
        val token = keeper.freshen(server ?: return, System.currentTimeMillis()) ?: return
        session = session?.copy(token = token)
    }

    fun signedIn(session: Session, server: Server) {
        keeper.signedIn(System.currentTimeMillis())
        // Someone else: the marks still waiting to be sent, and the searches kept, are the last person's.
        if (prefs.getString("userId", null).let { it != null && it != session.userId }) { ledger.forget(); savedSearches.forget() }
        prefs.edit()
            .putString("server", session.serverUrl).putString("userId", session.userId)
            .putString("userName", session.userName).putString("token", session.token)
            .putString("serverName", session.serverName).apply()
        // Another account or server: the copy belongs to the last one.
        if (prefs.getString("cacheOwner", null) != "${session.serverUrl}|${session.userId}") {
            cacheSync.forget()
            prefs.edit().putString("cacheOwner", "${session.serverUrl}|${session.userId}").apply()
        }
        this.server = server
        this.session = session
        stack.clear()
        stack += Screen.Home
        followLibrary()
    }

    fun signOut() {
        // Forgotten here alone, the token went on opening the library for whoever had a copy of it.
        server?.let { mac -> appScope.launch { keeper.end(mac) } }
        prefs.edit().remove("token").remove("cacheOwner").apply()
        SnapshotCache.clear()
        cacheSync.forget()
        _macPrivate = null
        prefs.edit().remove("macPrivate").apply()
        // Its next episodes would be asked for in the next account's name.
        KeptShows.of(app).forgetAll()
        ShowKeeper.schedule(app)
        closeRoom()
        Music.stop()
        libraryQueries.clear()
        knownGenres.clear()
        views = emptyList()
        saverPool = emptyList()
        justWatched = emptySet()
        Idle.leftOff = null
        session = null
        server = null
        // Nor do the widget and the launcher's row go on showing this account's titles.
        ResumeWidget.update(app)
        if (isTv) appScope.launch { WatchNext.publish(app, emptyList()) }
    }

    val lastServer: String? get() = prefs.getString("server", null)
    val lastUser: String? get() = prefs.getString("userName", null)
}

/** Opening the room: its palette on, if Settings says so. */
fun AppState.openRoom() {
    roomOpen = true
    roomLook()
}

/** The open room as Settings has it. */
fun AppState.roomLook() {
    RoomTheme.inside = true
    RoomTheme.isOn = settings.roomUsesOwnTheme
    RoomTheme.blursCovers = if (isTv) settings.tvBlursCovers else settings.roomBlursCovers
}

/**
 * Opens a title asked for from outside the window: the widget, the Play Next row or a phone. Not while it is private and
 * the room is shut, nor when which it is cannot be told.
 */
suspend fun AppState.openFromOutside(id: String, screen: (Item) -> Screen) {
    val item = tryTo { itemOrSaved(id) }.getOrNull() ?: return
    if (!hides(item.libraryId)) push(screen(item))
}
