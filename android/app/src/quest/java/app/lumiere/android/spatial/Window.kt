package app.lumiere.android.spatial

/** The film's host window (TheaterWindow), hidden but for the player's questions: its layout, and its size before the stage scales it. */
object Window {
    const val WIDTH_DP = 1280
    const val HEIGHT_DP = 800
    const val WIDTH_M = 1.6f
    val HEIGHT_M = WIDTH_M * HEIGHT_DP / WIDTH_DP

    /** Eye level of someone seated, for a question asked before the film is up. */
    const val HEIGHT_ABOVE_FLOOR_M = 1.3f
}
