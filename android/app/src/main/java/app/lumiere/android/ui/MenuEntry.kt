package app.lumiere.android.ui

import androidx.compose.ui.graphics.vector.ImageVector

/** One line of a card's menu, on the phone and the TV: what it says, its symbol, red where it takes something away. */
internal data class MenuEntry(val label: String, val icon: ImageVector, val red: Boolean = false, val run: () -> Unit)
