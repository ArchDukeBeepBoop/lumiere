package app.lumiere.android.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import app.lumiere.android.Prefs

/**
 * A finger on the picture: a tap shows or hides the controls, two skip ten seconds on that side, a slide up or down sets the
 * brightness on the left and the volume on the right. Two fingers move the subtitles.
 */
internal fun Modifier.gestures(context: Context, transport: Transport, prefs: Prefs): Modifier = this
    .pointerInput(transport) {
        // Seen before the gestures for one finger, and taken from them.
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var lift = prefs.subtitleLift
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.filter { it.pressed }
                if (fingers.size >= 2) {
                    val moved = fingers.map { it.position.y - it.previousPosition.y }.average().toFloat()
                    lift = (lift - moved / size.height).coerceIn(0f, 0.6f)
                    prefs.subtitleLift = lift
                    event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
    .pointerInput(transport) {
        detectTapGestures(
            onTap = { transport.visible = !transport.visible; transport.touch() },
            onDoubleTap = { transport.skip(if (it.x < size.width / 2) -10 else 10) },
        )
    }
    .pointerInput(transport) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val loudest = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        var bright = true
        var level = 0f
        detectVerticalDragGestures(onDragStart = {
            bright = it.x < size.width / 2
            level = if (bright) brightness(context) else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / loudest
        }) { _, drag ->
            level = (level - drag / size.height).coerceIn(0f, 1f)
            if (bright) setBrightness(context, level)
            else audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * loudest).toInt(), AudioManager.FLAG_SHOW_UI)
        }
    }

private fun brightness(context: Context): Float =
    (context as? Activity)?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f

/** For this window alone: the phone's own setting returns on leaving. */
private fun setBrightness(context: Context, level: Float) {
    val window = (context as? Activity)?.window ?: return
    window.attributes = window.attributes.apply { screenBrightness = level.coerceAtLeast(0.02f) }
}
