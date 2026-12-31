package app.lumiere.android.music

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * Keeps music going with the screen off. Media3 draws the notification and the lock screen's controls from its session, and
 * stops being a foreground service by itself once playback stops.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? { swap(); return session }

    override fun onCreate() {
        super.onCreate()
        running = this
        swap()
    }

    /** A video with its sound on in the background takes the session from music while it lasts. */
    private fun swap() {
        val player = video ?: Music.player ?: return
        val s = session
        if (s == null) session = build(player).also(::addSession) else if (s.player !== player) s.player = player
    }

    @OptIn(UnstableApi::class)
    private fun build(player: Player): MediaSession {
        // The Mac wants its token for pictures too, which Media3's own loader does not have.
        val signedIn = Call.Factory { (Music.server?.http ?: OkHttpClient()).newCall(it) }
        return MediaSession.Builder(this, player)
            .setBitmapLoader(DataSourceBitmapLoader(DataSourceBitmapLoader.DEFAULT_EXECUTOR_SERVICE.get(), OkHttpDataSource.Factory(signedIn)))
            .build()
    }

    override fun onDestroy() {
        running = null
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private var running: PlaybackService? = null

        /** Music was closed. A video that has the session keeps it. */
        fun musicOver(context: Context) { if (video == null) context.stopService(Intent(context, PlaybackService::class.java)) }

        /** The video on the lock screen, or null to hand it back to music. */
        var video: Player? = null
            set(v) { field = v; running?.swap() }
    }
}
