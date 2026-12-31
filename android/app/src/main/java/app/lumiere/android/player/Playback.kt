package app.lumiere.android.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.SubtitleView
import app.lumiere.android.Device
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.inWords
import app.lumiere.android.api.sidecars
import app.lumiere.android.api.tryTo
import app.lumiere.android.downloads.SideFiles
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.buildWithAssSupport
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Builds the player and gives it files. What it decides is pure, so that it is tested. */
@OptIn(UnstableApi::class)
internal object Playback {
    /**
     * A player whose every request goes through the signed-in client. Anime subtitles keep their fonts, colours and places:
     * libass draws them over the picture, in [subtitles], or into it where [mode] says so.
     */
    fun build(context: Context, server: Server, subtitles: SubtitleView, mode: SubtitleMode): ExoPlayer {
        val data = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(server.http))
        // The next decoder where the first won't start.
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        // One second of picture in hand to start, not two and a half. A device short of memory reads less ahead, unless it is on a wire.
        val (least, most) = when {
            !Device.lowMemory -> 15_000 to 50_000
            Device.wired -> 15_000 to 35_000
            else -> 10_000 to 25_000
        }
        val builder = ExoPlayer.Builder(context)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(least, most, 1_000, 2_000).build())
            // A slow projector can take longer than the usual half second to let go of a network stream.
            .setReleaseTimeoutMs(2_000)
        if (!mode.styled) return builder.setRenderersFactory(renderers).setMediaSourceFactory(DefaultMediaSourceFactory(data)).build()
        // CANVAS goes through Media3's effects, which is heavier and may refuse 10-bit files.
        val type = if (mode.burnIn) AssRenderType.EFFECTS_CANVAS else AssRenderType.OVERLAY_CANVAS
        return builder.buildWithAssSupport(context, type, AssHandlerConfig(), subtitles, data, DefaultExtractorsFactory(), renderers)
    }

    /** A player of the picture alone, for a glimpse of a title on Home. */
    fun silent(context: Context, server: Server): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(server.http)))).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }

    /**
     * The settings' choice of tracks, and what was last chosen for the show, before the file loads: a change a second in
     * stalls a small box. In an [anime] library, Japanese with English subtitles.
     */
    fun applyTrackPrefs(player: ExoPlayer, subtitlesOn: Boolean, anime: Boolean, chosen: Pair<String?, String?>?, language: String) {
        val (audio, text) = chosen ?: (null to null)
        val off = text == Prefs.NO_SUBTITLES || (text == null && !subtitlesOn && !anime)
        val parameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, off)
            .setPreferredTextLanguage(text.takeUnless { off || it == Prefs.UNNAMED } ?: if (anime) "en" else language)
            // A track that names no language is taken when nothing matches. Asking for one alone left such files with none.
            .setSelectUndeterminedTextLanguage(true)
        parameters.setPreferredAudioLanguages(*listOfNotNull(audio, "ja".takeIf { anime }).toTypedArray())
        player.trackSelectionParameters = parameters.build()
    }

    /** How subtitles are drawn: [burnIn] into the picture, [styled] by libass, else as plain words. */
    data class SubtitleMode(val burnIn: Boolean, val styled: Boolean)

    /**
     * In the Quest's theater the window is out of sight, so what libass draws there is never seen, and burning in left the
     * room's screen black. Subtitles come as plain words instead, for the room's own captions.
     */
    fun subtitleMode(burnAsked: Boolean, inTheater: Boolean, refused: Boolean) =
        SubtitleMode(burnIn = burnAsked && !inTheater && !refused, styled = !inTheater)

    /** The connection gone, which is worth waiting for. A refusal (401, 404) was given while the Mac was up, and would be given again. */
    fun connectionLost(errorCode: Int): Boolean = errorCode in setOf(
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    /** Subtitles could not be drawn into this file's picture. */
    fun burningFailed(errorCode: Int): Boolean = errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED

    /** The file from [start] seconds with the subtitle files beside it, or its [saved] copy with those [kept] with it. */
    fun load(player: ExoPlayer, server: Server, item: Item, start: Double, saved: File?, kept: SideFiles) {
        val beside = item.sidecars.mapNotNull { stream ->
            val from = if (saved == null) Uri.parse(server.subtitleUrl(item, stream)) else kept.find(item, stream)?.let(Uri::fromFile)
            if (from == null) null else MediaItem.SubtitleConfiguration.Builder(from)
                .setMimeType(when (stream.codec?.lowercase()) {
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    "vtt", "webvtt" -> MimeTypes.TEXT_VTT
                    else -> MimeTypes.APPLICATION_SUBRIP
                })
                .setLanguage(stream.language)
                .setLabel(listOfNotNull(ownTitle(stream.title, stream.language), "beside the file").joinToString(" · "))
                .build()
        }
        val source = saved?.let(Uri::fromFile) ?: Uri.parse(server.streamUrl(item.id, item.mediaSourceId))
        player.setMediaItem(MediaItem.Builder().setUri(source).setMediaId(item.id).setSubtitleConfigurations(beside).build(),
            (start * 1000).toLong().coerceAtLeast(0))
        player.prepare()
    }

    /**
     * The file from [start] seconds, its sound converted on the Mac and its picture as it is. The subtitle files beside it
     * count from the film's beginning and this stream does not, so only those inside it show.
     */
    fun loadConverted(player: ExoPlayer, server: Server, item: Item, start: Double, audioIndex: Int) {
        val url = server.url("Videos/${item.id}/aac.mkv", mapOf("start" to "%.3f".format(Locale.ROOT, start), "audio" to "$audioIndex"))
        player.setMediaItem(MediaItem.Builder().setUri(url.toString()).setMediaId(item.id).build())
        player.prepare()
    }

    /** A video of the phone's own, from [start] seconds. */
    fun loadOwn(player: ExoPlayer, uri: String, start: Double) {
        player.setMediaItem(MediaItem.Builder().setUri(uri).setMediaId(uri).build(), (start * 1000).toLong().coerceAtLeast(0))
        player.prepare()
    }

    /** [explain] for a video of the phone's own, which no Mac has to do with. */
    fun explainOwn(e: PlaybackException): String =
        if (e.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) "The file is no longer where it was." else "This video can't be played here."

    /** What the device could not do, in words. */
    fun explain(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "This device can't decode the file's video or audio. It plays on the Mac."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> refused((e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode)
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file is no longer where it was."
        else -> if (connectionLost(e.errorCode)) "Lost the connection to the Mac. Check that it is awake and on the same Wi-Fi."
            else "This file couldn't be played (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})."
    }

    /** Why the Mac would not send the file, as its server answers: see `Stream` there. */
    fun refused(status: Int?): String = when (status) {
        404 -> "The file is no longer where it was."
        422 -> "This file is empty, because its download never finished. It has to be downloaded again."
        503 -> "The disk with this file can't be read right now. Check that it's connected to the Mac, then try again."
        else -> "The Mac refused the file. Try signing out and in again."
    }

    /** Readies [next] ahead of time: its details, and the start of its file read from the Mac's disk. */
    suspend fun warm(server: Server, userId: String, next: Item) = withContext(Dispatchers.IO) {
        tryTo { server.item(userId, next.id) }
        tryTo {
            val start = Request.Builder().url(server.streamUrl(next.id, next.mediaSourceId)).header("Range", "bytes=0-4194303").build()
            server.http.newCall(start).execute().use { it.body?.bytes() }
        }
    }
}

/** Why a title couldn't be opened, and what to do about it. */
internal fun whyNotFound(e: Throwable, isTv: Boolean): String = if (e is IOException && e !is ServerError)
    "Can't reach the Mac. Check that this ${if (isTv) "device" else "phone"} is on your home Wi-Fi. A VPN has to allow local connections. " +
        "Downloaded titles play without the Mac."
    else e.inWords()
