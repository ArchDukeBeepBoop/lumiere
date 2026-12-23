package app.lumiere.android.player

import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.AppState
import app.lumiere.android.Diagnostics
import app.lumiere.android.OpenApp
import app.lumiere.android.Prefs
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Segment
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.tryTo
import app.lumiere.android.appScope
import app.lumiere.android.isAnime
import app.lumiere.android.libraryOf
import app.lumiere.android.tv.Languages
import app.lumiere.android.ui.Idle
import app.lumiere.android.ui.Notice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One showing of a title: its player, how it is getting on, what is open over it, and where it goes from here. The screen,
 * the phone's remote and the Quest's theater all read it.
 */
@OptIn(UnstableApi::class)
@Stable
internal class Film(
    val state: AppState, val server: Server, private val asked: Screen.Player, val player: ExoPlayer,
    val scope: CoroutineScope, val isTv: Boolean,
) {
    private val prefs = state.settings
    val clock = Clock(player)
    private val reporter = Reporter(server, clock, state.ledger, scope)
    private val retries = Retries()

    /** What plays: the title asked for, or the next episode of the show asked for. */
    var item by mutableStateOf<Item?>(null)
        private set
    /** What follows it, once that is known. */
    var next by mutableStateOf<Item?>(null)
        private set
    private var segments = emptyList<Segment>()
    /** The player has the file to play, whether or not any of it has come. */
    var loaded by mutableStateOf(false)
        private set

    /** Why it isn't playing, in words. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** Its picture has begun. */
    var seen by mutableStateOf(false)
        private set
    /** Nothing to show yet: the file is still arriving. */
    var waiting by mutableStateOf(true)
        private set
    /** The Mac has gone, and is asked for until it is back. */
    var reconnecting by mutableStateOf(false)
        private set
    /** What there is to offer where it is now. */
    var moment by mutableStateOf(Moment())
        private set
    private var tracks by mutableStateOf(Tracks.EMPTY)

    var over by mutableStateOf<Over?>(null)
    private var turnedDown by mutableStateOf<Offer?>(null)

    val isPrivate: Boolean get() = state.isPrivate(item?.libraryId)
    /** Something waits for an answer, so the controls leave the remote to it. */
    val asking: Boolean get() = over != null || problem != null
    /** It has to be answered before anything else goes on. */
    val questioned: Boolean get() = over is Over.Question || problem != null

    /** Another try when the file doesn't come, the next episode once in the credits, else the way past an intro, a recap or the credits. */
    val offer: Offer?
        get() {
            if (asking || reconnecting) return null
            if (waited >= LONG_WAIT) return Offer.Again.takeIf { it != turnedDown }
            val next = next?.takeIf { moment.credits }?.let { Offer.Next(it) }
            val skip = moment.part?.takeUnless { it.type == "Intro" && prefs.skipsIntros }?.let { Offer.Skip(it) }
            return (next ?: skip)?.takeIf { it != turnedDown }
        }

    fun take() {
        when (val offer = offer) {
            is Offer.Skip -> clock.seek(offer.part.endSeconds)
            is Offer.Next -> playNext()
            Offer.Again -> again()
            null -> Unit
        }
    }

    fun turnDown() { turnedDown = offer }

    /** Seconds until [offer] is taken by itself. Null when it waits to be asked. */
    var counting by mutableStateOf<Int?>(null)
        private set

    /** Counts [offer] down, where Settings asks, and takes it. */
    suspend fun countDown(offer: Offer?) {
        counting = secondsFor(offer, isTv, prefs.playsNext, prefs.skipCountdown)
        while (true) {
            val left = counting ?: return
            if (left == 0) return take()
            delay(1_000)
            // Only while the picture plays: a slow start would spend it before the intro was on screen.
            if (player.isPlaying) counting = left - 1
        }
    }

    /** Seconds the file has kept us waiting, this time. */
    var waited by mutableIntStateOf(0)
        private set

    suspend fun countWait() {
        waited = 0
        if (turnedDown == Offer.Again) turnedDown = null
        while (waiting) { delay(1_000); waited++ }
    }

    // MARK: how it starts

    /** Finds what to play, checks that this device can, and starts it. */
    suspend fun load() {
        val found = tryTo { state.toPlay(asked.id) }.getOrElse { problem = whyNotFound(it, isTv); return }
        item = found
        clock.runtime = (found.runtimeTicks ?: 0) / TICKS_PER_SECOND.toDouble()
        val saved = state.downloads.playable(found.id)
        // Subtitles the Mac has found since it was saved, if the Mac answers.
        if (saved != null) withTimeoutOrNull(2_000) { state.downloads.beside.fetch(server, found) }
        val anime = prefs.animeJapanese && state.libraryOf(found)?.isAnime == true
        val chosen = prefs.tracksFor(Languages.key(found))
        Playback.applyTrackPrefs(player, prefs.subtitlesOn, anime, chosen, prefs.subtitleLanguage)
        val video = found.streams.firstOrNull { it.type == "Video" }
        val audio = Compatibility.chooseAudio(found, anime, chosen?.first)
        Diagnostics.note("play ${found.type}: video ${video?.codec} ${video?.width}x${video?.height} ${video?.bitDepth ?: 8}-bit, audio ${audio?.codec}, " +
            "${found.streams.count { it.type == "Subtitle" }} subtitle tracks" + if (saved != null) ", from a download" else "")
        // What a download holds is known to play here, or it would not have been kept.
        if (saved == null) Compatibility.videoProblem(video)?.let { problem = it; Diagnostics.note("not played: $it"); return }
        val start = asked.startSeconds ?: (found.positionTicks / TICKS_PER_SECOND.toDouble())
        if (saved == null && audio != null && !Compatibility.canDecodeAudio(audio.codec)) {
            Diagnostics.note("audio ${audio.codec} converted on the server")
            clock.offset = start
            clock.restartAt = { at -> Playback.loadConverted(player, server, found, at, audio.index) }
            Playback.loadConverted(player, server, found, start, audio.index)
        } else {
            Playback.load(player, server, found, start, saved, state.downloads.beside)
        }
        loaded = true
        // Started before, and nobody has said where to begin: held on its first frame until they do.
        if (isTv && asked.startSeconds == null && start > 60) over = Over.Resume(start)
        player.playWhenReady = over == null
        reporter.started(found.id)
        // Asked for after the file, which they would hold up: none of this is needed in the first seconds.
        tryTo { server.segments(found.id) }.onSuccess { segments = it }
        next = state.nextAfter(found)
    }

    // MARK: what the player tells of it

    val events = object : Player.Listener {
        private var tracksKnown = false

        override fun onPlaybackStateChanged(state: Int) {
            waiting = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
            if (state == Player.STATE_ENDED) ended()
        }

        override fun onRenderedFirstFrame() { seen = true }

        override fun onTracksChanged(now: Tracks) {
            tracks = now
            if (now.isEmpty || tracksKnown) return
            tracksKnown = true
            chooseRemembered()
        }

        override fun onPlayerError(e: PlaybackException) = failed(e)
    }

    private fun failed(e: PlaybackException) {
        val at = clock.now()
        when {
            Playback.connectionLost(e.errorCode) && retries.again(at) -> reconnect(at)
            Playback.burningFailed(e.errorCode) && asked.burnsIn -> {
                Diagnostics.note("burned-in subtitles refused: playing on without them")
                say("Subtitles can't be drawn into this file's picture. They show over it instead.")
                again(burnsIn = false)
            }
            else -> {
                problem = Playback.explain(e)
                Diagnostics.note("playback failed: ${e.errorCodeName} ${e.cause?.message}")
                // Sent at once, so that a failure never waits for someone to press a button.
                appScope.launch { Diagnostics.send(server) }
            }
        }
    }

    /** Waits for the Mac, then carries on from the same place, playing or paused as it was. */
    private fun reconnect(at: Double) {
        reconnecting = true
        scope.launch {
            while (tryTo { server.publicInfo() }.isFailure) {
                // Saved since it began: that copy needs no Mac.
                if (item?.let { state.downloads.playable(it.id) } != null) return@launch again()
                delay(5_000)
            }
            reconnecting = false
            clock.seek(at)
            player.prepare()
        }
    }

    private var skipped: Segment? = null

    /** Where it is now, and what that has to offer. */
    fun reached() {
        val now = Moment.at(clock.now(), clock.duration(), segments)
        val intro = now.part?.takeIf { it.type == "Intro" && prefs.skipsIntros && it != skipped }
        moment = now
        // Once for each intro: going back into one on purpose is left alone.
        if (intro != null) { skipped = intro; clock.seek(intro.endSeconds) }
    }

    fun progress() = reporter.progress()
    fun watched() = reporter.watched()

    /** The sleep timer has run out: stopped, its place kept. */
    fun sleep() { player.pause(); leave() }

    private fun ended() {
        val item = item ?: return
        scope.launch {
            reporter.stopped(finished = true)
            val follows = if (prefs.playsNext) next ?: state.nextAfter(item) else null
            val running = state.autoSince?.let { System.currentTimeMillis() - it } ?: 0
            when (val then = endingOf(follows, isTv && !item.isEpisode, SleepTimer.endsHere(), state.autoStreak, prefs.stillWatchingAfter, running)) {
                Ending.Leave -> leave()
                Ending.Choose -> over = Over.Ended
                is Ending.Ask -> over = Over.StillWatching(then.next)
                is Ending.Play -> open(then.next.id, 0.0, auto = true)
            }
        }
    }

    /** The screen has gone: where it was left is told, and the player let go. */
    fun close() {
        // Offered back by the screensaver, which anyone may see.
        item?.takeIf { reporter.telling && !isPrivate && !moment.watched }?.let { Idle.leftOff = it }
        reporter.stopped(finished = moment.watched)
        player.release()
    }

    // MARK: where it goes

    /** Back to the page it was opened from. The Quest's theater has none, and closes. */
    fun leave() { if (!state.pop()) OpenApp.quit?.invoke() }

    /** Another title in this one's place. */
    fun open(id: String, at: Double?, auto: Boolean = false) {
        state.pop()
        state.push(Screen.Player(id, at, auto))
    }

    /** The next episode now, this one counted as watched. */
    fun playNext() {
        val next = next ?: return
        reporter.stopped(finished = true)
        open(next.id, 0.0, auto = true)
    }

    /** This title again from where it is, with a new player: once more, from its download, or with a subtitle the Mac has just found. */
    fun again(burnsIn: Boolean = asked.burnsIn) =
        state.replace(Screen.Player(item?.id ?: asked.id, if (loaded) clock.now() else asked.startSeconds, burnsIn = burnsIn))

    /** On from the question of where to begin. */
    fun begin(at: Double?) {
        over = null
        at?.let(clock::seek)
        player.play()
    }

    /** From the start, once it has ended. */
    fun watchAgain() {
        begin(0.0)
        item?.let { reporter.started(it.id) }
    }

    private var pace by mutableIntStateOf(100)
    /** In hundredths of the usual speed. */
    var speed: Int
        get() = pace
        set(v) { pace = v; player.setPlaybackSpeed(v / 100f) }

    // MARK: its tracks

    fun audio(): List<TrackChoice> = tracks.choices(C.TRACK_TYPE_AUDIO)
    fun subtitles(): List<TrackChoice> = tracks.choices(C.TRACK_TYPE_TEXT)

    fun chooseAudio(choice: TrackChoice) {
        player.choose(C.TRACK_TYPE_AUDIO, choice)
        item?.let { prefs.rememberTracks(Languages.key(it), audio = choice.language) }
    }

    /** Null for none. */
    fun chooseSubtitles(choice: TrackChoice?) {
        player.choose(C.TRACK_TYPE_TEXT, choice)
        item?.let { prefs.rememberTracks(Languages.key(it), text = if (choice == null) Prefs.NO_SUBTITLES else choice.language ?: Prefs.UNNAMED) }
    }

    /** The show's own audio and subtitles, once the file's tracks are known. */
    private fun chooseRemembered() {
        val (audio, text) = item?.let { prefs.tracksFor(Languages.key(it)) } ?: (null to null)
        audio?.let { lang -> audio().firstOrNull { it.language == lang } }?.let { player.choose(C.TRACK_TYPE_AUDIO, it) }
        if (text == Prefs.NO_SUBTITLES) return player.choose(C.TRACK_TYPE_TEXT, null)
        val all = subtitles()
        val meant = if (text == null) SubtitlePick.better(all, all.firstOrNull { it.selected }, { it.label }, { it.language })
            else SubtitlePick.full(all.filter { (it.language ?: Prefs.UNNAMED) == text }) { it.label }
        meant?.let { player.choose(C.TRACK_TYPE_TEXT, it) }
    }

    private fun say(words: String) = Notice.show(words)

    private companion object {
        /** Seconds before another try is offered. */
        const val LONG_WAIT = 15
    }
}
