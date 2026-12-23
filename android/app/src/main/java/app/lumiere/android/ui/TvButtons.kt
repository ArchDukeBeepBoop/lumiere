@file:OptIn(ExperimentalTvMaterial3Api::class)

package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface

// The buttons and badges of a title on the TV, on Home's spotlight and on its own page.

/** The white capsule that plays it. */
@Composable
fun PlayCapsule(words: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.pointable(onClick = onClick), shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.92f), contentColor = Color.Black,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black)) {
        Row(Modifier.height(TvSpace.button).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(Symbols.play, tint = Color.Black)
            Spacer(Modifier.width(8.dp))
            Text(words, style = TvType.button)
        }
    }
}

/** A round frosted one beside it. */
@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    LIconButton(onClick, modifier.size(TvSpace.button).background(Color.White.copy(alpha = 0.2f), CircleShape)) {
        Icon(icon, label, tint = pillTint(Color.White))
    }
}

@Composable
fun Badge(words: String) {
    Text(words, style = TvType.badge, modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
        .padding(horizontal = 5.dp, vertical = 1.dp))
}
