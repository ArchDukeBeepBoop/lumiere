package app.lumiere.android.music

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.lumiere.android.Device
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.appScope
import app.lumiere.android.player.offersPlay
import app.lumiere.android.ui.Notice
import app.lumiere.android.widget.NowPlayingWidget
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * The queue of songs, the Mac's or this phone's own, and the one player they go through, for every screen. [PlaybackService]
 * keeps it going with the app out of sight and puts it on the lock screen. ExoPlayer answers on the main thread alone.
 */
@SuppressLint("StaticFieldLeak") // The application's context, which outlives everything.
@OptIn(UnstableApi::class)
object Music {
    var player: ExoPlayer? = null
        private set
    var server: Server? = null
        private set

    var queue by mutableStateOf(SongQueue())
        private set
    /** Heard right now. What its button does is [offersPlay]'s to say. */
    var isPlaying by mutableStateOf(false)
        private set
    var offersPlay by mutableStateOf(true)
        private set
    var position by mutableDoubleStateOf(0.0)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var shuffle by mutableStateOf(false)
        private set
    /** Player.REPEAT_MODE_OFF, _ALL or _ONE. */
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set

    val current: Item? get() = queue.current

    /** The songs of the private room: nothing outside the window may name them. */
    private var roomSongs = emptySet<String>()
    val isPrivate: Boolean get() = current?.id in roomSongs

    private lateinit var app: Context
    private val main = MainScope()

    fun play(context: Context, server: Server?, songs: List<Item>, start: Int = 0, fromRoom: Boolean = false) {
        if (songs.isEmpty()) return
        val p = ready(context, server)
        roomSongs = if (fromRoom) songs.mapTo(HashSet()) { it.id } else emptySet()
        val given = SongQueue(songs, start.coerceIn(songs.indices))
        queue = if (shuffle) given.shuffled() else given
        p.setMediaItems(queue.songs.map(::mediaItem), queue.at, 0)
        p.prepare()
        p.play()
        app.startService(Intent(app, PlaybackService::class.java))
    }

    fun toggle() = go { if (offersPlay) play() else pause() }
    fun next() = go { seekToNextMediaItem() }
    fun previous() = go { seekToPrevious() }
    fun seek(seconds: Double) = go { seekTo((seconds * 1000).toLong()) }
    fun jump(to: Int) = go { seekTo(to, 0); play() }

    /** A player that has failed waits to be prepared again: any button is another try. */
    private inline fun go(what: Player.() -> Unit) {
        val p = player ?: return
        p.what()
        if (p.playbackState == Player.STATE_IDLE && queue.songs.isNotEmpty()) p.prepare()
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        arrange(if (shuffle) queue.shuffled() else queue.inOrder())
    }

    fun cycleRepeat() {
        repeat = when (repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player?.repeatMode = repeat
    }

    fun move(from: Int, to: Int) {
        if (from !in queue.songs.indices || to !in queue.songs.indices) return
        player?.moveMediaItem(from, to)
        queue = queue.move(from, to)
    }

    fun remove(index: Int) {
        if (index == queue.at || index !in queue.songs.indices) return
        player?.removeMediaItem(index)
        queue = queue.remove(index)
    }

    /** [songs] after the one that is on, or after all the rest. */
    fun add(context: Context, server: Server?, songs: List<Item>, fromRoom: Boolean, next: Boolean) {
        if (player == null || queue.songs.isEmpty()) return play(context, server, songs, fromRoom = fromRoom)
        if (fromRoom) roomSongs = roomSongs + songs.map { it.id }
        player?.addMediaItems(if (next) queue.at + 1 else queue.songs.size, songs.map(::mediaItem))
        queue = if (next) queue.next(songs) else queue.last(songs)
    }

    /** Songs that go with those in the queue, after the last of them. */
    fun append(songs: List<Item>) {
        val before = queue
        if (isPrivate) roomSongs = roomSongs + songs.map { it.id }
        queue = before.append(songs)
        player?.addMediaItems(queue.songs.drop(before.songs.size).map(::mediaItem))
    }

    /** The song that is on, and then [songs] in place of what was to follow. */
    fun goOnWith(songs: List<Item>) {
        if (isPrivate) roomSongs = roomSongs + songs.map { it.id }
        shuffle = false
        arrange(SongQueue(queue.songs.take(queue.at + 1), queue.at).append(songs))
    }

    /** The private room shut: its song stops, and those still to come leave the queue. */
    fun leaveRoom() {
        if (roomSongs.isEmpty()) return
        if (isPrivate) return stop()
        arrange(queue.without(roomSongs))
        roomSongs = emptySet()
    }

    /** The player's list put in [to]'s order around the song that is on, which plays through. */
    private fun arrange(to: SongQueue) {
        queue = to
        val p = player?.takeIf { it.mediaItemCount > 0 } ?: return
        p.removeMediaItems(p.currentMediaItemIndex + 1, p.mediaItemCount)
        p.removeMediaItems(0, p.currentMediaItemIndex)
        p.addMediaItems(0, to.songs.take(to.at).map(::mediaItem))
        p.addMediaItems(to.songs.drop(to.at + 1).map(::mediaItem))
    }

    /** When music stops by itself, in millis; null for never. */
    var sleepAt by mutableStateOf<Long?>(null)
        private set
    private var sleeper: Job? = null
    fun sleepIn(minutes: Int?) {
        sleeper?.cancel()
        sleepAt = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        sleeper = minutes?.let { main.launch { delay(it * 60_000L); stop() } }
    }

    /** Music off: the queue empties, and nothing of it is left on screen. */
    fun stop() {
        val p = player ?: return
        over()
        queue = SongQueue()
        roomSongs = emptySet()
        p.stop()
        p.clearMediaItems()
        position = 0.0
        duration = 0.0
        sleepIn(null)
        // Its session too, or the TV's own launcher goes on showing a player with nothing in it.
        PlaybackService.musicOver(app)
        NowPlayingWidget.update(app)
    }

    private fun mediaItem(song: Item): MediaItem = songItem(song, server, private = song.id in roomSongs)

    private fun ready(context: Context, server: Server?): ExoPlayer {
        player?.takeIf { server == null || server === this.server }?.let { return it }
        app = context.applicationContext
        player?.release()
        this.server = server
        return ExoPlayer.Builder(app)
            // Songs from the Mac over its signed-in connection, and the phone's own from where they are.
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(app, OkHttpDataSource.Factory(server?.http ?: OkHttpClient()))))
            // Ducks for a notification, pauses for a call or another app.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // Or the phone sleeps with the screen off, and the song stops once what was read ahead runs out.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().also {
                it.repeatMode = repeat
                it.addListener(events)
                player = it
            }
    }

    // MARK: what the player tells

    private val events = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            follow(playing)
            if (playing) began() else report("Sessions/Playing/Progress")
        }

        /** Once all else about a change has been told. */
        override fun onEvents(player: Player, events: Player.Events) {
            if (offersPlay == player.offersPlay) return
            offersPlay = player.offersPlay
            NowPlayingWidget.update(app)
        }

        /** Told of the song that is left before anything else is, with how far it had got. */
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val ended = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
            if (ended || old.windowUid != new.windowUid) over()
            tick()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val p = player ?: return
            queue = queue.at(p.currentMediaItemIndex)
            Listening.changed(Prefs.of(app))
            tick()
            if (p.isPlaying) began()
            NowPlayingWidget.update(app)
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED) return
            over()
            // The queue is over: back at its first song, waiting, so that Play has something to play.
            player?.run { pause(); seekTo(0, 0) }
        }

        override fun onPlayerError(error: PlaybackException) = Notice.failed(whyNot(error, current))
    }

    private var ticker: Job? = null
    private fun follow(playing: Boolean) {
        ticker?.cancel()
        ticker = if (playing) main.launch { while (true) { tick(); Listening.tick(Prefs.of(app)); delay(if (Device.lowMemory) 500 else 250) } } else null
        tick()
    }

    private fun tick() {
        val p = player ?: return
        position = p.currentPosition / 1000.0
        duration = if (p.duration > 0) p.duration / 1000.0 else (current?.runtimeTicks ?: 0) / TICKS_PER_SECOND.toDouble()
    }

    // MARK: what the Mac is told

    /** One playing of one song. */
    private class Hearing(val song: Item) { val id = UUID.randomUUID().toString().replace("-", "") }
    private var hearing: Hearing? = null

    private fun began() {
        val song = current?.takeIf { !it.onPhone } ?: return
        if (hearing?.song?.id != song.id) hearing = Hearing(song)
        report("Sessions/Playing")
    }

    private fun report(path: String) {
        val h = hearing ?: return
        val s = server ?: return
        val p = player ?: return
        val ticks = p.currentPosition.coerceAtLeast(0) * 10_000
        val paused = !p.isPlaying
        appScope.launch { s.report(path, h.song.id, ticks, h.id, paused) }
    }

    /** The song is left. The place told is its start: songs are not resumed, and the server counts anything stopped near its end whatever Settings says. */
    private fun over() {
        val h = hearing ?: return
        val s = server ?: return
        hearing = null
        appScope.launch { s.report("Sessions/Playing/Stopped", h.song.id, 0, h.id, false) }
    }
}
