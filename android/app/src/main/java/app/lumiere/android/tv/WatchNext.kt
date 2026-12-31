package app.lumiere.android.tv

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import androidx.tvprovider.media.tv.TvContractCompat.buildWatchNextProgramUri
import androidx.tvprovider.media.tv.WatchNextProgram
import app.lumiere.android.MainActivity
import app.lumiere.android.api.Item
import app.lumiere.android.api.TICKS_PER_SECOND
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android TV's own Play Next row: what is half watched, on the TV's home screen. Everyone in front of the TV sees it, so it
 * is only ever given titles that may be named there. A device without the row, as Fire OS is, ignores it.
 */
object WatchNext {
    private const val MARK = "lumiere:"
    private var published: List<Pair<String, Long>>? = null

    /** [titles] in place of those there now. Written again only when they have changed: the row redraws each time. */
    suspend fun publish(context: Context, titles: List<Item>) {
        val shown = titles.take(10)
        val now = shown.map { it.id to it.positionTicks }
        if (now == published) return
        // Refused or interrupted, the next one writes it again: what should have left the row would stay on it.
        published = null
        val written = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.clear()
                shown.forEach { context.contentResolver.insert(WatchNextPrograms.CONTENT_URI, program(context, it).toContentValues()) }
            }.isSuccess
        }
        if (written) published = now
    }

    private fun ContentResolver.clear() {
        val columns = arrayOf(WatchNextPrograms._ID, WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
        query(WatchNextPrograms.CONTENT_URI, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1)?.startsWith(MARK) == true) delete(buildWatchNextProgramUri(c.getLong(0)), null, null)
        }
    }

    /** With no picture: the TV would fetch it with no login, and an address any app can read must not carry one. */
    @SuppressLint("RestrictedApi")
    private fun program(context: Context, title: Item): WatchNextProgram = WatchNextProgram.Builder()
        .setType(if (title.isEpisode) PreviewPrograms.TYPE_TV_EPISODE else PreviewPrograms.TYPE_MOVIE)
        .setWatchNextType(WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
        .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
        .setTitle(title.heading)
        .setEpisodeTitle(if (title.isEpisode) title.name else null)
        .setDescription(title.overview)
        .setLastPlaybackPositionMillis(millis(title.positionTicks))
        .setDurationMillis(millis(title.runtimeTicks ?: 0))
        .setIntentUri(Uri.parse(MainActivity.opening(context, title.id).toUri(Intent.URI_INTENT_SCHEME)))
        .setInternalProviderId(MARK + title.id)
        .build()

    private fun millis(ticks: Long): Int = (ticks / (TICKS_PER_SECOND / 1000)).toInt()
}
