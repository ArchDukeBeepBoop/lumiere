package app.lumiere.android.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.local.PhonePicture
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.Palette
import coil.compose.AsyncImage

/** A song's cover, for Coil: its album's on the Mac, or the one inside a file on this phone. */
fun cover(song: Item, server: Server?, size: Int): Any? =
    if (song.onPhone) PhonePicture(song.id) else server?.imageUrl(song.albumId ?: song.id, "Primary", null, size)

/** An album's or a song's cover, or a note where it has none. [modifier] gives its width. [open]: on its own page, where the private room leaves covers clear. */
@Composable
fun AlbumArt(picture: Any?, modifier: Modifier, corner: Dp = 8.dp, name: String? = null, open: Boolean = false) {
    var none by remember(picture) { mutableStateOf(picture == null) }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(corner)).background(Palette.surface), Alignment.Center) {
        if (none) Icon(Icons.Default.MusicNote, null, Modifier.fillMaxSize(0.4f), tint = Palette.textMuted)
        if (open) AsyncImage(picture, name, Modifier.matchParentSize(), contentScale = ContentScale.Crop, onError = { none = true })
        else Cover(picture, name, Modifier.matchParentSize()) { none = true }
    }
}
