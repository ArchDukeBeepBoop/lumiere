package app.lumiere.android.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import app.lumiere.android.remote.RemoteHost
import app.lumiere.android.remote.TvState
import app.lumiere.android.remote.TvTrack

/** The phone remote's hold on the film: seeking, skipping and tracks, and what it is told. Of a private title, only that one plays. */
@Composable
internal fun RemoteHold(film: Film) {
    DisposableEffect(film) {
        RemoteHost.player = RemoteHost.PlayerHooks(
            seek = film.clock::seek,
            skip = { film.clock.seek(film.clock.now() + it) },
            audio = { film.audio().getOrNull(it)?.let(film::chooseAudio) },
            subtitle = { film.chooseSubtitles(film.subtitles().getOrNull(it)) },
            state = film::told,
        )
        onDispose { RemoteHost.player = null }
    }
}

private fun List<TrackChoice>.told(): List<TvTrack> = mapIndexed { i, track -> TvTrack(i, track.label, track.selected) }

private fun Film.told(): TvState {
    val playing = TvState(isPrivate = isPrivate, position = clock.now(), duration = clock.duration(), playing = !player.offersPlay)
    val item = item ?: return playing
    if (isPrivate) return playing.copy(itemId = "private")
    return playing.copy(itemId = item.id, title = item.heading, subtitle = item.episodeLine.orEmpty(), audio = audio().told(), subtitles = subtitles().told())
}
