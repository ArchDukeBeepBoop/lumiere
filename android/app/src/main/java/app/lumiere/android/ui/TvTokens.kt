package app.lumiere.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Flavor

/** The TV's sizes of type, for a screen across the room. Every TV page takes its own from here. */
object TvType {
    val display = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 44.sp, color = Color.White)
    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    val strip = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
    val row = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.92f))
    val body = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, color = Color.White.copy(alpha = 0.9f))
    // Faint text is brighter than on a monitor: a projector softens low contrast first.
    val meta = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f))
    val badge = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.88f))
    val button = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
}

/** Its spaces. [banner], [strip] and [landing] are shares of the screen's height. */
object TvSpace {
    val margin = 56.dp
    val cardGap = 24.dp
    /** A round button. Horizon OS asks for 48 dp at the least where a hand aims. */
    val button = if (Flavor.quest) 56.dp else 40.dp
    /** The spotlight at the top of Home. The headset's curved window opens on more of the picture. */
    val banner = if (Flavor.quest) 0.70f else 0.62f
    /** The same picture once the rows have the remote. */
    const val strip = 0.24f
    /** Where the chosen row comes to rest. */
    const val landing = 0.26f
}
