package app.lumiere.android.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.request.ImageRequest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

/** A panel over the page, in a little of the picture's colour and with a fine light edge. Solid: Android 11 can't blur what is behind it, and its words would show through. */
fun Modifier.frosted(radius: Int = 18): Modifier = this
    .background(lerp(Palette.surface, Ambient.colour ?: Palette.surface, 0.3f), RoundedCornerShape(radius.dp))
    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(radius.dp))

/** The time of day. */
@Composable
fun TimeNow(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(15_000) } }
    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(now), modifier, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f))
}

/** What frosted panels are tinted with: the colour of the title on the page, or of the film behind. */
object Ambient {
    var colour by mutableStateOf<Color?>(null)

    suspend fun learn(context: Context, url: String?) {
        colour = null
        colour = average(context, url)
    }

    /** A picture's own colour, from a copy of it 24 pixels across. */
    suspend fun average(context: Context, picture: Any?): Color? {
        if (picture == null) return null
        val small = Coil.imageLoader(context).execute(ImageRequest.Builder(context).data(picture).size(24).allowHardware(false).build())
        val bitmap = (small.drawable as? BitmapDrawable)?.bitmap ?: return null
        return ArtColour.average(bitmap.pixels())?.let { Color(it.r, it.g, it.b) }
    }
}
