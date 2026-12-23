package app.lumiere.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** The remote starts on Stay, so a Back pressed once too often costs nothing. */
@Composable
fun ExitDialog(onStay: () -> Unit, onLeave: () -> Unit) {
    BackHandler(onBack = onStay)
    AlertOver("Leave Lumiere?", null, listOf(AlertButton("Leave", onClick = onLeave), AlertButton("Stay", onClick = onStay)), dim = 0.35f)
}
