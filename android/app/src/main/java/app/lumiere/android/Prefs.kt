package app.lumiere.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.api.Item
import app.lumiere.android.api.languageCode
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.json.JSONObject

/**
 * Every preference, each one a Settings option, as on the Mac. Compose state over the device's store, so a switch
 * flipped in Settings is seen at once.
 */
class Prefs(private val store: SharedPreferences) {

    /** One preference: its key, how Lumiere comes, and what it is now. */
    private inner class Kept<T : Any>(
        val key: String, val default: T, load: () -> T, private val save: SharedPreferences.Editor.(T) -> Unit,
    ) : ReadWriteProperty<Any?, T> {
        private val state = mutableStateOf(load())
        var now: T
            get() = state.value
            set(v) { state.value = v; store.edit().also { it.save(v) }.apply() }

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = now
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { now = value }

        fun reset() { state.value = default; store.edit().remove(key).apply() }

        /** Takes this preference from another device's answer; true when it changed. */
        fun take(from: JSONObject): Boolean {
            val theirs = from.opt(key)
            @Suppress("UNCHECKED_CAST")
            val v = (when (default) { is Int -> (theirs as? Number)?.toInt(); is Boolean -> theirs as? Boolean; else -> null }) as T? ?: return false
            return (v != now).also { if (it) now = v }
        }
    }

    /** The switches and choices, which Settings › Your Setup lists when they differ from how Lumiere comes. */
    private val choices = linkedMapOf<String, Kept<*>>()

    private fun flag(key: String, default: Boolean) =
        Kept(key, default, { store.getBoolean(key, default) }) { putBoolean(key, it) }.also { choices[key] = it }
    private fun number(key: String, default: Int) =
        Kept(key, default, { store.getInt(key, default) }) { putInt(key, it) }.also { choices[key] = it }
    private fun text(key: String, default: String) =
        Kept(key, default, { store.getString(key, null) ?: default }) { putString(key, it) }
    private fun share(key: String, default: Float) =
        Kept(key, default, { store.getFloat(key, default) }) { putFloat(key, it) }.also { choices[key] = it }
    private fun names(key: String) =
        Kept(key, emptySet(), { store.getStringSet(key, null)?.toSet().orEmpty() }) { putStringSet(key, it) }
    private fun list(key: String, separator: String = ",") = Kept(
        key, emptyList(), { store.getString(key, null).orEmpty().split(separator).filter { it.isNotBlank() } },
    ) { putString(key, it.joinToString(separator)) }

    // MARK: playing

    var playsNext by flag("playsNext", true)
    /** On a phone: a video's sound goes on with the screen off or the app left, with lock-screen controls. */
    var videoInBackground by flag("videoInBackground", false)
    /** How far up the picture subtitles sit, as a share of its height. Two fingers drag it on a phone. */
    var subtitleLift by share("subtitleLift", 0.06f)
    /** Skip intros without asking, rather than offering the button. */
    var skipsIntros by flag("skipsIntros", false)
    /** On a TV, Skip Intro counts down and skips by itself unless dismissed. */
    var skipCountdown by flag("skipCountdown", true)
    /** Episodes in a row with nobody touching anything before asking. 0 never asks. */
    var stillWatchingAfter by number("stillWatchingAfter", 3)
    var subtitlesOn by flag("subtitlesOn", true)
    /** The subtitle language to prefer, and to fetch when a title has none. */
    private val language = text("subtitleLanguage", "en").also { choices["subtitleLanguage"] = it }
    var subtitleLanguage by language
    /** Japanese audio and English subtitles in a library named Anime. */
    var animeJapanese by flag("animeJapanese", true)
    /** Anime subtitles drawn into the picture rather than over it, which is heavier. */
    var burnsInSubtitles by flag("burnsInSubtitles", false)
    /** 0 outline, 1 drop shadow, 2 dark box, for plain subtitles. */
    var subtitleStyle by number("subtitleStyle", 0)
    /** Extra loudness in decibels for small speakers: 0, 3, 6 or 9. */
    var dialogueBoost by number("dialogueBoost", 0)
    /** Loud scenes quieter and quiet ones louder. */
    var nightSound by flag("nightSound", false)
    /** From 10 pm to 6 am, night sound and a little dialogue boost by themselves. */
    var nightAuto by flag("nightAuto", true)
    /** 0 neutral, 1 warmer, 2 cooler: a light tint for projectors that run blue or yellow. */
    var pictureTone by number("pictureTone", 0)
    /** Films get the warm picture tone by themselves, whatever the everyday tone is. */
    var filmsWarm by flag("filmsWarm", false)
    /** The screen or lamp at full brightness while a film plays. */
    var lampBright by flag("lampBright", false)
    /** A song heard to its end counts as played on the Mac, which ranks Top 10 Artists. */
    var countsMusicPlays by flag("countsMusicPlays", true)

    /** The show on screen: what is chosen for its subtitles' size and its fit is kept for it, and the shared choice comes back after it. */
    class Showing(val seriesId: String)
    var showing by mutableStateOf<Showing?>(null)
    /** Bumped when a show's own look changes, so what reads it is drawn again. */
    private var looks by mutableIntStateOf(0)

    private val sharedSize = number("subtitleSize", 1)
    private val sharedFill = flag("fillsScreen", false)

    /** 0 small, 1 medium, 2 large, 3 extra large, for plain subtitles. */
    var subtitleSize: Int
        get() = looks.let { showing }?.let { store.getInt("subSize.${it.seriesId}", -1) }?.takeIf { it >= 0 } ?: sharedSize.now
        set(v) { showing?.let { show -> store.edit().putInt("subSize.${show.seriesId}", v).apply(); looks++ } ?: run { sharedSize.now = v } }

    /** Zoom to fill, cropping the edges of wide films. Off fits the whole picture. */
    var fillsScreen: Boolean
        get() = looks.let { showing }?.let { "fill.${it.seriesId}" }?.takeIf { it in store }?.let { store.getBoolean(it, false) } ?: sharedFill.now
        set(v) { showing?.let { show -> store.edit().putBoolean("fill.${show.seriesId}", v).apply(); looks++ } ?: run { sharedFill.now = v } }

    /** A show's audio and subtitle language, as last chosen: [NO_SUBTITLES] for none, [UNNAMED] for a track that names no language. */
    fun tracksFor(seriesId: String): Pair<String?, String?>? {
        val kept = store.getString("tracks.$seriesId", null) ?: return null
        val (audio, text) = (kept.split('|') + listOf("", "")).map { said -> said.ifEmpty { null }?.let { languageCode(it) ?: it } }
        return audio to text
    }

    fun rememberTracks(seriesId: String, audio: String? = null, text: String? = null) {
        val (a, t) = tracksFor(seriesId) ?: (null to null)
        store.edit().putString("tracks.$seriesId", "${audio ?: a ?: ""}|${text ?: t ?: ""}").apply()
    }

    // MARK: the private room

    /** Libraries kept out of sight until the private room is opened. */
    var privateLibraries by names("privateLibraries")
    /** Use the Mac's private libraries rather than a list of this device's own. */
    var privateFollowsMac by flag("privateFollowsMac", true)
    /** Opening the room asks for the device's fingerprint, face or PIN. */
    var roomRequiresUnlock by flag("roomRequiresUnlock", true)
    /** No screenshots, recordings or app-switcher preview while in the room. */
    var roomBlocksCapture by flag("roomBlocksCapture", true)
    /** Minutes away from the app before the room shuts; 0 at once, -1 never. */
    var roomLockMinutes by number("roomLockMinutes", 0)
    /** The room drawn in grey, so it is plain which space is open. */
    var roomUsesOwnTheme by flag("roomUsesOwnTheme", true)
    /** Covers in the room blurred in lists; clear on a title's own page. The TV keeps its own choice. */
    var roomBlursCovers by flag("roomBlursCovers", true)
    var tvBlursCovers by flag("tvBlursCovers", false)
    /** A PIN for Settings and the private room on a shared device; empty for none. */
    var devicePin by text("devicePin", "")

    // MARK: downloads

    /** The most downloads may take, in GB; 0 for no limit. */
    var downloadCapGb by number("downloadCapGb", 0)
    var downloadsWifiOnly by flag("downloadsWifiOnly", true)
    /** The next two episodes of what is playing kept on the device, within the download space. */
    var keepNextReady by flag("keepNextReady", true)

    // MARK: what was looked for and opened

    /** The last searches that found something, newest first. */
    var recentSearches by list("recentSearches", "\n")
        private set
    /** Titles last opened outside the private room, newest first: Search's trail before anything is typed. */
    var recentlyOpened by list("recentlyOpened", "\n")
        private set

    fun rememberSearch(term: String) { recentSearches = latestFirst(term, recentSearches) }

    fun rememberOpened(id: String) { recentlyOpened = (listOf(id) + (recentlyOpened - id)).take(8) }

    fun clearSearches() { recentSearches = emptyList(); recentlyOpened = emptyList() }

    // MARK: Home and the library

    /** Titles added to Up Next before they are started, newest first. */
    var watchlist by list("watchlist")
    fun setQueued(id: String, on: Boolean) { watchlist = ((if (on) listOf(id) else emptyList()) + (watchlist - id)).take(40) }

    /** Collections given a row of their own on Home (Show on Home, in a collection's menu). */
    var pinnedCollections by list("pinnedCollections")
    /** Titles marked Not Interested: kept off Home's rows. */
    var notInterested by list("notInterested")
    /** Rows on TV Home: 0 for all, otherwise the most shown. */
    var homeRows by number("homeRows", 0)
    private val rowOrder = list("tvRowOrder")
    /** The TV Home's rows, in order: the Mac's Home Order. */
    var tvRowOrder: List<String>
        get() = RowOrder.merged(rowOrder.now.ifEmpty { TvRows.all }, TvRows.all)
        set(v) { rowOrder.now = v }
    var tvRowsHidden by names("tvRowsHidden")
    /** Continue Watching, Next Up and Finish the Season as one row, Up Next. */
    var tvUpNextMerged by flag("tvUpNextMerged", true)
    var phoneUpNextMerged by flag("phoneUpNextMerged", true)
    /** A silent clip in Home's spotlight after a few seconds on it. Off by default where memory is short. */
    var bannerPreviews by flag("bannerPreviews", !Device.lowMemory)
    /** Posters across a TV library: 6, 7, 8 or 10. */
    var libraryColumns by number("libraryColumns", 6)
    /** An episode chosen on a show's page opens its own page first, rather than playing at once. */
    var episodesOpenPage by flag("episodesOpenPage", false)
    /** Unwatched episodes show their number only, not their name or story. */
    var hidesSpoilers by flag("hidesSpoilers", false)
    fun hides(e: Item): Boolean = hidesSpoilers && e.isEpisode && !e.played && e.positionTicks == 0L
    /** [e] as a list may tell of it: without its name and story while those are hidden. */
    fun unspoiled(e: Item): Item = if (hides(e)) e.copy(name = "", overview = null) else e
    /** TV Home as the immersive browse screen, on the sample catalog. */
    var immersivePreview by flag("immersivePreview", false)

    /** A show's seasons newest first, for long-running ones. */
    fun seasonsNewestFirst(seriesId: String): Boolean = store.getBoolean("newestFirst.$seriesId", false)
    fun setSeasonsNewestFirst(seriesId: String, on: Boolean) = store.edit().putBoolean("newestFirst.$seriesId", on).apply()

    // MARK: how it looks and sounds

    /** On a phone from Android 12: the accent from the wallpaper rather than Lumiere's own. */
    var wallpaperColours by flag("wallpaperColours", false)
    /** The screen stays on while the app is in front, whatever is showing. */
    var keepAwake by flag("keepAwake", false)
    /** 0 normal, 1 larger, 2 largest, for a screen seen from across a room. */
    var textScale by number("textScale", 0)
    /** No tilt, sweep or drift, and quick fades. On where memory is short, and in a headset, where motion tires the eyes. */
    var reduceMotion by flag("reduceMotion", Device.lowMemory || Flavor.quest)
    var showsClock by flag("showsClock", true)
    /** Menus darker from 10 pm to 6 am, so a projected menu does not light the room. */
    var dimsAtNight by flag("dimsAtNight", true)
    /** Minutes still on a menu before the backdrop screensaver; 0 never. */
    var screensaverMinutes by number("screensaverMinutes", 5)
    /** A soft tick as the remote moves. */
    var focusSound by flag("focusSound", false)

    // MARK: the Quest

    /** Home behind the titles' pictures, as on the TV. Off, on colour. */
    var questArtBackdrop by flag("questArtBackdrop", false)
    /** The ground's glow takes the colour of the card pointed at. */
    var questGlowFollows by flag("questGlowFollows", true)
    // The theater reads these four from the store by the same keys.
    /** A soft click as you press in the theater, and a note as the hand picks something up and sets it down. */
    var questTouchSounds by flag("questTouchSounds", true)
    /** A place's lights come up while a film is paused. */
    var questLightsOnPause by flag("questLightsOnPause", true)
    /** A soft glow in the film's colours behind its screen. */
    var questScreenGlow by flag("questScreenGlow", true)
    /** A place's light takes on the colour of the film's backdrop. */
    var questFilmLight by flag("questFilmLight", true)

    // MARK: the phone as a remote, and the Mac

    /** The phone's remote as a surface to swipe and tap, rather than arrows. */
    var remoteTouchpad by flag("remoteTouchpad", true)
    /** Phones on the home Wi-Fi may pair and act as this TV's remote. */
    var phoneRemote by flag("phoneRemote", true)
    /** Where to send the signal that wakes the Mac. */
    var wakeAddress by text("wakeAddress", "")
    var tvTourShown by flag("tvTourShown", false)
    /** The first-run guide was finished or put off on this device. */
    var setupDone by flag("setupDone", false)

    init {
        // Changed for everyone once.
        once("libraryColumnsSix") { libraryColumns = 6 }
        // Every show opened was given a copy of the shared size and fit, so a change in Settings never reached it.
        once("ownLooksPruned") {
            val copies = store.all.filter { (k, v) ->
                (k.startsWith("subSize.") && v == sharedSize.now) || (k.startsWith("fill.") && v == sharedFill.now)
            }.keys
            store.edit().apply { copies.forEach { remove(it) } }.apply()
        }
    }

    private fun once(done: String, act: () -> Unit) {
        if (store.getBoolean(done, false)) return
        act()
        store.edit().putBoolean(done, true).apply()
    }

    /** A preference that differs from how Lumiere comes: its key, what it is, and what it was. */
    data class Change(val key: String, val now: String, val was: String)

    fun changes(): List<Change> = choices.values.filter { it.key !in INTERNAL && it.now != it.default }
        .map { Change(it.key, PrefNames.value(it.key, it.now), PrefNames.value(it.key, it.default)) }
        .sortedBy { PrefNames.of(it.key) }

    /** Puts one preference back as Lumiere comes. */
    fun reset(key: String) { choices[key]?.reset() }

    /** The preferences that follow a person between devices, as JSON for the server. */
    fun exportShared(): JSONObject = JSONObject().apply {
        SHARED.forEach { k -> choices[k]?.let { put(k, it.now) } }
        put("tvRowOrder", tvRowOrder.joinToString(","))
        put("tvRowsHidden", tvRowsHidden.joinToString(","))
    }

    /** What another device saved, taken in; returns whether anything changed. */
    fun importShared(o: JSONObject): Boolean {
        var changed = SHARED.map { k -> choices[k]?.take(o) == true }.any { it }
        fun ids(key: String) = o.optString(key).split(',').filter { it.isNotBlank() }
        ids("tvRowOrder").takeIf { it.isNotEmpty() && it != tvRowOrder }?.let { tvRowOrder = it; changed = true }
        if (o.has("tvRowsHidden")) ids("tvRowsHidden").toSet().takeIf { it != tvRowsHidden }?.let { tvRowsHidden = it; changed = true }
        return changed
    }

    /** A shared preference was changed here and the Mac has not taken it yet, so its older copy must not come back over it. */
    var sharedUnsent: Boolean
        get() = store.getBoolean("sharedUnsent", false)
        set(v) = store.edit().putBoolean("sharedUnsent", v).apply()

    /** Runs [onChange] whenever a shared preference is set here, until the returned stop is called. */
    fun watchShared(onChange: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in SHARED || key == "tvRowOrder" || key == "tvRowsHidden") onChange()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        return { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Every switch and choice, for the test that each has a name and each shared one exists. */
    internal val keys: Set<String> get() = choices.keys

    companion object : OnePerApp<Prefs>({
        // Some defaults ask how much memory there is.
        if (Device.totalMb == 0L) Device.detect(it)
        Prefs(it.getSharedPreferences("lumiere.prefs", Context.MODE_PRIVATE))
    }) {
        /** What [rememberTracks] keeps for subtitles turned off. */
        const val NO_SUBTITLES = "off"
        /** And for a track that names no language. */
        const val UNNAMED = "und"

        /** Bookkeeping, not choices. */
        internal val INTERNAL = setOf("setupDone", "tvTourShown")

        /**
         * What suits a person anywhere. What suits one screen, its text size and picture tone among them, stays with the device: larger
         * words for a TV across the room were larger on the phone too.
         */
        internal val SHARED = listOf("playsNext", "skipsIntros", "stillWatchingAfter", "subtitlesOn", "animeJapanese", "burnsInSubtitles",
            "subtitleSize", "subtitleStyle", "dialogueBoost", "nightSound", "skipCountdown", "privateFollowsMac", "roomLockMinutes",
            "roomUsesOwnTheme", "roomBlursCovers", "tvUpNextMerged")
    }
}

/** [term] ahead of the searches [before] it. */
internal fun latestFirst(term: String, before: List<String>): List<String> =
    (listOf(term) + before.filterNot { it.equals(term, ignoreCase = true) }).take(8)
