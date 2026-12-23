package app.lumiere.android.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Stop after this episode, or after a number of minutes. */
internal object SleepTimer {
    /** The choices of every menu: 0 for off, [EPISODE] for the end of this one, else minutes. */
    val CHOICES = listOf(0, -1, 30, 60, 90)
    const val EPISODE = -1

    /** What was chosen, and is still to come. */
    var chosen by mutableIntStateOf(0)
        private set
    private var until = 0L

    fun set(choice: Int) {
        chosen = choice
        until = System.currentTimeMillis() + choice * 60_000L
    }

    fun name(choice: Int): String = when (choice) { 0 -> "Off"; EPISODE -> "End of Episode"; else -> "$choice Minutes" }

    /** "Off", "End of Episode", "24 min left". */
    val label: String get() = if (chosen > 0) "${((until - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)} min left" else name(chosen)

    /** True once, when its minutes have run out. */
    fun ran(now: Long = System.currentTimeMillis()): Boolean = (chosen > 0 && now >= until).also { if (it) chosen = 0 }

    /** True once, at the end of an episode it was set for. */
    fun endsHere(): Boolean = (chosen == EPISODE).also { if (it) chosen = 0 }
}
