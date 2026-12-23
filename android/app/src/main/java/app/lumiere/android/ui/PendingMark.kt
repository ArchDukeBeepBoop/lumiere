package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.android.cache.WatchLedger

/** A small cloud on a title whose mark or place the Mac hasn't heard yet (WatchLedger). */
@Composable
fun PendingMark(id: String) {
    val ledger = LocalLedger.current ?: return
    @Suppress("UNUSED_VARIABLE") val version = ledger.version.intValue
    if (ledger.get(id)?.pending != true) return
    Icon(Icons.Filled.CloudUpload, contentDescription = "Waiting to reach the Mac", tint = Color.White,
        modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(4.dp).size(14.dp))
}

/** The device's [WatchLedger], for cards that are not handed the app state. */
val LocalLedger = staticCompositionLocalOf<WatchLedger?> { null }
