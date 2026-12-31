package app.lumiere.android

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What was changed in Settings lately, newest first, each once, so that a change can be found again and undone. */
class PrefJournal(private val store: SharedPreferences) {
    /** [was]: what the preference was before it was first touched, as words. */
    data class Entry(val key: String, val was: String)

    var entries by mutableStateOf(store.getString(KEY, null).orEmpty().split('\n').mapNotNull { line ->
        line.split('\t', limit = 2).takeIf { it.size == 2 }?.let { (key, was) -> Entry(key, was) }
    })
        private set
    private var quiet = false

    /** Changed and changed again is one change, and changed back is none. */
    internal fun note(key: String, was: String, now: String) {
        if (quiet) return
        val first = entries.firstOrNull { it.key == key }?.was ?: was
        val others = entries.filter { it.key != key }
        keep(if (first == now) others else (listOf(Entry(key, first)) + others).take(MOST))
    }

    fun forget(key: String) = keep(entries.filter { it.key != key })

    /** [work] changes preferences that nobody here chose. */
    internal fun <T> quietly(work: () -> T): T {
        quiet = true
        try { return work() } finally { quiet = false }
    }

    private fun keep(new: List<Entry>) {
        entries = new
        store.edit().putString(KEY, new.joinToString("\n") { "${it.key}\t${it.was}" }).apply()
    }

    private companion object {
        const val KEY = "changedLately"
        const val MOST = 8
    }
}
