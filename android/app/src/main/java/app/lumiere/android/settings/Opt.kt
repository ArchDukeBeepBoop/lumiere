package app.lumiere.android.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import app.lumiere.android.PrefNames
import kotlin.reflect.KMutableProperty0

/** One row of Settings, on whichever screen draws it. */
internal sealed class Opt(val title: String, val note: String) {
    /** The preference it sets, where it sets one. */
    open val key: String? get() = null

    /** Its name and its line, where they change while they are looked at. */
    open val live: (@Composable () -> Pair<String, String>)? get() = null

    /** See `seldom`, `alsoCalled` and `needs`. */
    var everyday = true
    var words = ""
    var blocked: () -> String? = { null }

    /** The name and the line to show now: what would make it work, while it does nothing. */
    @Composable
    fun shown(): Pair<String, String> = (live?.invoke() ?: (title to note)).let { (name, line) -> name to (blocked() ?: line) }

    /** On or off. [then]: what has to know at once. */
    class Toggle(
        private val of: KMutableProperty0<Boolean>, note: String = "", title: String = PrefNames.of(of.name),
        override val live: (@Composable () -> Pair<String, String>)? = null, private val then: () -> Unit = {},
    ) : Opt(title, note) {
        override val key get() = of.name
        val on: Boolean get() = of.get()
        fun turn() { of.set(!on); then() }
    }

    /** One of a few. [at]: which of the [labels] it is now. */
    class Pick(
        title: String, note: String, val labels: () -> List<String>, private val at: () -> Int,
        override val key: String? = null, val sample: Sample? = null, val choose: (Int) -> Unit,
    ) : Opt(title, note) {
        val now: Int get() = at().coerceIn(0, labels().lastIndex)
        val said: String get() = labels()[now]
    }

    /** Something to do. */
    class Action(title: String, note: String = "", override val live: (@Composable () -> Pair<String, String>)? = null, val run: () -> Unit) : Opt(title, note)

    /** Drawn by hand. [folds]: long, so a phone keeps it shut until it is asked for. */
    class Custom(title: String, note: String = "", val folds: Boolean = false, val draw: @Composable () -> Unit) : Opt(title, note)
}

/** What a choice is shown on as it changes. */
internal enum class Sample { Subtitles, Tone }

/** [about]: the line under its name where the sections are listed. */
internal class Section(val name: String, val icon: ImageVector, val about: String, val options: List<Opt>)

/** A choice among [values] of a preference, each in the words Your Changes has for it. */
internal fun <T : Any> choice(of: KMutableProperty0<T>, values: List<T>, note: String = "", title: String = PrefNames.of(of.name), sample: Sample? = null): Opt.Pick {
    // Another device or an older version may have left one that isn't offered. It is shown as it is.
    fun all() = of.get().let { if (it in values) values else values + it }
    return Opt.Pick(title, note, { all().map { PrefNames.value(of.name, it) } }, { all().indexOf(of.get()) }, of.name, sample) { of.set(all()[it]) }
}
