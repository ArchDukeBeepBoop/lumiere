package app.lumiere.android.remote

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.lumiere.android.AppState
import app.lumiere.android.api.clock
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.LField
import app.lumiere.android.ui.LIconButton
import app.lumiere.android.ui.LTextButton
import app.lumiere.android.ui.Palette
import kotlin.math.abs
import kotlin.math.sign

/**
 * The phone as the TV's remote: which TV, its code the first time, what is playing, a surface to swipe or the arrows, and
 * a keyboard for the TV's search. The TV is held only while this is in front.
 */
@Composable
fun RemoteScreen(state: AppState) {
    val context = LocalContext.current
    LifecycleStartEffect(Unit) {
        RemoteClient.discover(context)
        onStopOrDispose { RemoteClient.leave(context) }
    }
    Column(Modifier.fillMaxSize().background(Palette.canvas).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IosLargeTitle("TV Remote", 0.dp)
        TvPicker()
        when (RemoteClient.status) {
            RemoteClient.Status.NeedsCode -> CodeEntry()
            RemoteClient.Status.Connected -> {
                NowPlaying()
                if (state.settings.remoteTouchpad) Touchpad() else Arrows()
                Keys()
                if (RemoteClient.state.typing) Keyboard()
            }
            RemoteClient.Status.Connecting -> Text("Connecting to ${RemoteClient.tv?.name}…", style = MaterialTheme.typography.bodyMedium)
            RemoteClient.Status.Failed -> {
                Text(RemoteClient.problem ?: "The connection was lost.", style = MaterialTheme.typography.bodyMedium)
                RemoteClient.tv?.let { tv -> LButton(onClick = { RemoteClient.connect(context, tv) }) { Text("Try Again") } }
            }
            RemoteClient.Status.Idle -> if (RemoteClient.found.isNotEmpty())
                Text("Choose a TV above to connect.", style = MaterialTheme.typography.bodyMedium, color = Palette.textSecondary)
        }
    }
}

@Composable
private fun TvPicker() {
    val context = LocalContext.current
    if (RemoteClient.found.isEmpty()) {
        Text("Looking for a TV on this Wi-Fi… Open Lumiere on the TV.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(RemoteClient.found, key = { it.name }) { tv ->
            LChip(selected = RemoteClient.tv?.name == tv.name && RemoteClient.status != RemoteClient.Status.Idle,
                onClick = { RemoteClient.connect(context, tv) }, label = { Text(tv.name) })
        }
    }
}

@Composable
private fun CodeEntry() {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    Text("Enter the code ${RemoteClient.tv?.name ?: "the TV"} shows. This phone is remembered after that.",
        style = MaterialTheme.typography.bodyMedium)
    RemoteClient.problem?.let { Text(it, color = Palette.accent, style = MaterialTheme.typography.labelMedium) }
    LField(code, { typed ->
        code = typed.filter(Char::isDigit).take(4)
        if (code.length == 4) RemoteClient.pair(context, code)
    }, label = "Code", keys = KeyboardType.NumberPassword)
}

@Composable
private fun NowPlaying() {
    val tv = RemoteClient.state
    if (tv.itemId == null) return
    Column(Modifier.fillMaxWidth().background(Palette.surface, MaterialTheme.shapes.medium).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A TV never says what it plays from its private room.
        Text(if (tv.isPrivate) "Playing on ${RemoteClient.tv?.name}" else tv.title, style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (tv.subtitle.isNotEmpty()) Text(tv.subtitle, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        var dragging by remember { mutableStateOf<Float?>(null) }
        if (tv.duration > 0) {
            Slider(value = dragging ?: (tv.position / tv.duration).toFloat().coerceIn(0f, 1f),
                onValueChange = { dragging = it },
                onValueChangeFinished = { dragging?.let { RemoteClient.send(Remote.seek(it * tv.duration)) }; dragging = null },
                colors = SliderDefaults.colors(thumbColor = Palette.accent, activeTrackColor = Palette.accent))
            Text("${clock(dragging?.let { it * tv.duration } ?: tv.position)} / ${clock(tv.duration)}", style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Control(Icons.Default.Replay10, "Back 10 seconds") { RemoteClient.send(Remote.skip(-10)) }
            Control(if (tv.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (tv.playing) "Pause" else "Play") {
                RemoteClient.send(Remote.key("playpause"))
            }
            Control(Icons.Default.Forward10, "Forward 10 seconds") { RemoteClient.send(Remote.skip(10)) }
        }
        Tracks("Audio", tv.audio) { RemoteClient.send(Remote.audio(it)) }
        Tracks("Subtitles", listOf(TvTrack(-1, "Off", tv.subtitles.none { it.selected })) + tv.subtitles) { RemoteClient.send(Remote.subtitle(it)) }
    }
}

@Composable
private fun Tracks(title: String, tracks: List<TvTrack>, onPick: (Int) -> Unit) {
    if (tracks.size < 2) return
    Text(title, style = MaterialTheme.typography.labelMedium)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tracks, key = { it.index }) { t -> LChip(t.selected, { onPick(t.index) }, { Text(t.label, maxLines = 1) }) }
    }
}

@Composable
private fun Control(icon: ImageVector, label: String, onClick: () -> Unit) {
    LIconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
        Icon(icon, label, tint = Palette.textPrimary, modifier = Modifier.size(36.dp))
    }
}

/** Presses one of [Remote.KEYS] on the TV, with a tick under the finger. */
@Composable
private fun rememberPress(): (String) -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) { { key -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); RemoteClient.send(Remote.key(key)) } }
}

@Composable
private fun Key(icon: ImageVector, label: String, key: String) {
    val press = rememberPress()
    LIconButton(onClick = { press(key) }, modifier = Modifier.size(64.dp).background(Palette.surface, CircleShape)) {
        Icon(icon, label, tint = Palette.textPrimary, modifier = Modifier.size(32.dp))
    }
}

/** What every remote has under its arrows, and the volume. */
@Composable
private fun Keys() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Key(Icons.AutoMirrored.Filled.ArrowBack, "Back", "back")
            Key(Icons.Default.Home, "Home", "home")
            Key(Icons.Default.PlayArrow, "Play or pause", "playpause")
            Key(Icons.Default.Menu, "Menu", "menu")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Key(Icons.Default.Remove, "Volume down", "voldown")
            Key(Icons.AutoMirrored.Filled.VolumeOff, "Mute", "mute")
            Key(Icons.Default.Add, "Volume up", "volup")
        }
    }
}

@Composable
private fun Arrows() {
    val press = rememberPress()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Key(Icons.Default.KeyboardArrowUp, "Up", "up")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Key(Icons.Default.KeyboardArrowLeft, "Left", "left")
            Box(Modifier.size(96.dp).background(Palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                LTextButton(onClick = { press("ok") }, modifier = Modifier.size(96.dp)) {
                    Text("OK", color = Palette.onAccent, style = MaterialTheme.typography.titleLarge)
                }
            }
            Key(Icons.Default.KeyboardArrowRight, "Right", "right")
        }
        Key(Icons.Default.KeyboardArrowDown, "Down", "down")
    }
}

/** A surface to swipe across, a step at a time, and to tap to choose. A soft light follows the finger. */
@Composable
private fun Touchpad() {
    val press = rememberPress()
    var touch by remember { mutableStateOf<Offset?>(null) }
    var last by remember { mutableStateOf(Offset.Zero) }
    val glow by animateFloatAsState(if (touch != null) 1f else 0f, label = "glow")
    touch?.let { last = it }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp))
        .background(Brush.verticalGradient(listOf(Palette.surfaceRaised, Palette.surface)))
        .drawBehind {
            val radius = size.minDimension * 0.35f
            if (glow > 0f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f * glow), Color.Transparent), last, radius), radius, last)
        }
        .pointerInput(Unit) {
            val step = 56.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val began = System.currentTimeMillis()
                touch = down.position
                var gone = Offset.Zero
                var moved = false
                while (true) {
                    val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                    gone += finger.position - finger.previousPosition
                    touch = finger.position
                    finger.consume()
                    // One press for each stretch of the swipe, whichever way it mostly goes.
                    while (abs(gone.x) >= step || abs(gone.y) >= step) {
                        moved = true
                        gone = if (abs(gone.x) >= abs(gone.y)) {
                            press(if (gone.x > 0) "right" else "left")
                            gone.copy(x = gone.x - step * sign(gone.x))
                        } else {
                            press(if (gone.y > 0) "down" else "up")
                            gone.copy(y = gone.y - step * sign(gone.y))
                        }
                    }
                }
                touch = null
                if (!moved && System.currentTimeMillis() - began < 450) press("ok")
            }
        }, contentAlignment = Alignment.Center) {
        Text("Swipe to move · Tap to select", style = MaterialTheme.typography.labelMedium, color = Palette.textMuted.copy(alpha = 1f - glow))
    }
}

/** What is typed here fills the TV's search as you go. */
@Composable
private fun Keyboard() {
    var text by remember { mutableStateOf("") }
    LField(text, { text = it; RemoteClient.send(Remote.text(it)) }, label = "Search on the TV")
}
