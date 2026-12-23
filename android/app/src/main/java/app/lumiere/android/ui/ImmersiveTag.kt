package app.lumiere.android.ui

/** What the headset marks a title as, by the words in its name: 180°, 360° or 3D. Whole words only, so "Absolution" stays plain. */
object ImmersiveTag {
    private val STEREO = setOf("3d", "sbs", "hsbs", "fsbs", "ou", "hou", "tab", "3d-sbs", "half-sbs", "full-sbs", "half-ou")
    private val LIBRARY = setOf("3d", "vr", "immersive", "180", "360")

    fun of(name: String): String? {
        val words = name.lowercase().split(' ', '.', '_', '[', ']', '(', ')', ',').filter { it.isNotEmpty() }
        val parts = words + words.flatMap { it.split('-') }
        return when {
            parts.any { it == "180" || it == "vr180" } -> "180°"
            parts.any { it == "360" || it == "vr360" } -> "360°"
            parts.any { it in STEREO } -> "3D"
            else -> null
        }
    }

    /** A library of such titles, by its name. */
    fun isLibrary(name: String): Boolean = name.lowercase().split(' ', '-', '_').any { it in LIBRARY }
}
