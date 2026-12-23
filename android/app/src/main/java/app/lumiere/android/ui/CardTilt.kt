package app.lumiere.android.ui

import androidx.compose.ui.geometry.Offset

/** A card tipped toward the pointer, in the headset: where on the card it is, from -1 (left or top) to 1 (right or bottom), and how far that tips it. */
object CardTilt {
    /** The tip at a card's very edge, in degrees. */
    const val DEGREES = 12f

    fun aim(x: Float, y: Float, width: Float, height: Float): Offset {
        if (width <= 0f || height <= 0f) return Offset.Zero
        return Offset((x / width * 2 - 1).coerceIn(-1f, 1f), (y / height * 2 - 1).coerceIn(-1f, 1f))
    }
}

/**
 * The light on a card under the pointer: a bright spot where it is, a glossy band that slides the other way as the card
 * tips, and the nearest edges lit. Places are shares of the card, 0 to 1.
 */
object CardGlass {
    /** How strong each is with the card fully lifted. */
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

/** The light that passes across a TV's card as it is chosen: a slanted band, clear of the card before it starts and once it is through. */
internal object CardShine {
    private val along = Offset(0.96f, 0.28f)

    /** Where the band begins and ends, [part] of its way, on a card of this size. */
    fun band(part: Float, width: Float, height: Float): Pair<Offset, Offset> {
        val half = width * 0.3f
        val middle = -half + part * (width * along.x + height * along.y + 2 * half)
        return along * (middle - half) to along * (middle + half)
    }
}
