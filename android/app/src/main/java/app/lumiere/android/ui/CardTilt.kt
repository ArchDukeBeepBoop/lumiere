package app.lumiere.android.ui

/**
 * A card tipped toward the pointer, as Meta's TV app's posters are on the
 * Quest: where the pointer is on the card, from -1 (left or top) to 1 (right
 * or bottom), and how far that tips it. Pure, so it's tested.
 */
object CardTilt {
    /** The tip at a card's very edge, in degrees. */
    const val DEGREES = 12f

    fun aim(x: Float, y: Float, width: Float, height: Float): androidx.compose.ui.geometry.Offset {
        if (width <= 0f || height <= 0f) return androidx.compose.ui.geometry.Offset.Zero
        return androidx.compose.ui.geometry.Offset((x / width * 2 - 1).coerceIn(-1f, 1f), (y / height * 2 - 1).coerceIn(-1f, 1f))
    }
}

/**
 * The glass over a poster under the pointer, as the Mac's cards catch the light: a bright
 * spot where the pointer is, added to the picture rather than laid over it; a glossy band
 * across the card that slides the other way as it tips, as a reflection does; and the edge
 * nearest the pointer lit. Positions are fractions of the card, 0 to 1. Pure, so it's tested.
 */
object CardGlass {
    /** The spot's strength at full lift; the Mac's is 0.22 added light, a headset's panel wants a little more. */
    const val SPOT = 0.32f
    const val BAND = 0.18f
    const val RIM = 0.45f

    /** Where the spot sits: under the pointer. */
    fun spot(aimX: Float, aimY: Float) = Pair((aimX + 1) / 2, (aimY + 1) / 2)

    /** Where the glossy band crosses the card's diagonal: against the pointer, as a reflection moves. */
    fun band(aimX: Float, aimY: Float): Float = (0.5f - (aimX + aimY) * 0.35f).coerceIn(-0.2f, 1.2f)

    /** How lit each edge is (left, top, right, bottom): the ones the pointer leans toward. */
    fun rims(aimX: Float, aimY: Float): List<Float> =
        listOf(-aimX, -aimY, aimX, aimY).map { if (it > 0f) it * RIM else 0f }
}
