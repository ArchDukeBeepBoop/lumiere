package app.lumiere.android.spatial

/**
 * TV Mode: a screen on your wall or pinned in the air, sized as a TV is sold, by the diagonal of a 16:9 panel in
 * inches. A wider film fills the panel's width.
 */
object TvMode {
    val INCHES = listOf(32, 43, 50, 55, 65, 75, 85, 98, 100, 120, 150, 200)
    /** 65″. */
    const val DEFAULT = 4

    val NAMES = INCHES.map { "$it″" }

    /** A 16:9 panel's width for a diagonal, in metres. */
    fun widthM(inches: Int): Float = inches * 0.0254f * 16f / kotlin.math.sqrt(16f * 16f + 9f * 9f)

    /** The panel's width for size [index], no wider than [maxWidthM]; and whether it was cut down. */
    fun fitted(index: Int, maxWidthM: Float): Pair<Float, Boolean> {
        val wanted = widthM(INCHES[index.coerceIn(0, INCHES.lastIndex)])
        return if (wanted <= maxWidthM) wanted to false else maxWidthM to true
    }

    /** The largest size that fits [maxWidthM], or null. */
    fun largestFitting(maxWidthM: Float): Int? = INCHES.lastOrNull { widthM(it) <= maxWidthM }
}
