package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import coil.compose.AsyncImage

/** A person or an artist, round: their photo, or their initials where there is none. */
@Composable
fun Portrait(name: String, photo: String?, modifier: Modifier, letters: TextStyle = if (LocalFormFactor.current.isTv) TvType.title else IosType.title) {
    Box(modifier.clip(CircleShape).background(Palette.surfaceRaised), Alignment.Center) {
        Text(initials(name), style = letters, color = Palette.textSecondary)
        photo?.let { AsyncImage(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    }
}
