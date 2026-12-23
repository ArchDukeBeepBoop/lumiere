package app.lumiere.android.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// The shapes of what is coming, breathing while it is waited for.

@Composable
private fun Modifier.breathing(): Modifier {
    val alpha by rememberInfiniteTransition(label = "waiting").animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    return graphicsLayer { this.alpha = alpha }
}

/** The first line of a grid of posters, [across] of them. */
@Composable
fun SkeletonLine(across: Int, ratio: Float = 2f / 3f) {
    Row(Modifier.breathing(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(across) { Box(Modifier.weight(1f).aspectRatio(ratio).background(Palette.surface, RoundedCornerShape(10.dp))) }
    }
}

/** A row of Home. */
@Composable
fun SkeletonShelf() {
    val form = LocalFormFactor.current
    Column(Modifier.padding(horizontal = form.gutter, vertical = 10.dp).breathing()) {
        Box(Modifier.width(160.dp).height(18.dp).background(Palette.surface, RoundedCornerShape(4.dp)))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) { Box(Modifier.width(form.wideWidth.dp).aspectRatio(16f / 9f).background(Palette.surface, RoundedCornerShape(10.dp))) }
        }
    }
}
