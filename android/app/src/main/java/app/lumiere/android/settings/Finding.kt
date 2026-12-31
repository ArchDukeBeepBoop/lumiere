package app.lumiere.android.settings

import app.lumiere.android.PrefNames
import app.lumiere.android.Prefs
import kotlin.reflect.KProperty0

/** One that few would look for: it waits behind "Show more" until it is asked for, or has been changed. */
internal fun <T : Opt> T.seldom(): T = apply { everyday = false }

/** Found in a search by these too: what others call it. */
internal fun <T : Opt> T.alsoCalled(words: String): T = apply { this.words = words }

/** It does nothing until [other] is [wanted], and says so then. */
internal fun <T : Opt> T.needs(other: KProperty0<Boolean>, wanted: Boolean = true): T = apply {
    blocked = { if (other.get() == wanted) null else "Works when “${PrefNames.of(other.name)}” is ${PrefNames.value(other.name, wanted)}." }
}

/** What of a section is shown, and how many more there are. One alone isn't worth asking for. */
internal fun Section.split(showsAll: Boolean, p: Prefs): Pair<List<Opt>, Int> {
    val shown = options.filter { o -> showsAll || o.everyday || o.key?.let(p::isChanged) == true }
    val more = options.size - shown.size
    return if (more == 1) options to 0 else shown to more
}

/** How many of a section's settings are not as Lumiere comes. */
internal fun Section.changed(p: Prefs): Int = options.count { it.key?.let(p::isChanged) == true }

/** The sections as a phone lists them: what is going on first, then what is set, then the device and whose it is. */
internal fun inGroups(sections: List<Section>): List<List<Section>> =
    sections.groupBy { when (it.name) { "At a Glance" -> 0; "This Device", "Account", "Downloads" -> 2; else -> 1 } }.toSortedMap().values.toList()

/** The settings with every word of [term] in their name, what is said of them, or their section's name. Those named so come first. */
internal fun List<Section>.find(term: String): List<Opt> {
    val words = term.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return flatMap { section -> section.options.map { it to "${it.title} ${it.note} ${it.words} ${section.name}".lowercase() } }
        .filter { (_, all) -> words.all { it in all } }.map { it.first }
        .sortedByDescending { o -> words.count { it in o.title.lowercase() } }
}
