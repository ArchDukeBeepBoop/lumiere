package app.lumiere.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** A search kept on purpose: the titles it found, in their order, and not only the words. What a search finds changes. */
data class SavedSearch(val words: String, val ids: List<String>, val at: Long)

/**
 * The searches kept on this device, each room its own: one from the private room names what is in it. They stay in a file of
 * their own, which neither the settings shared with the Mac nor the diagnostics read.
 */
class SavedSearches(private val store: SharedPreferences) {
    private var outside by mutableStateOf(read(OUTSIDE))
    private var inside by mutableStateOf(read(INSIDE))

    /** Words to be searched for again, for the Search page to take up. */
    var again: String? = null

    fun all(inRoom: Boolean): List<SavedSearch> = (if (inRoom) inside else outside).orEmpty()

    fun named(words: String, inRoom: Boolean): SavedSearch? = all(inRoom).firstOrNull { it.words.equals(words.trim(), ignoreCase = true) }

    /** False when there is nothing to keep, or when what is kept can't be read: it is left as it is then. */
    fun save(words: String, ids: List<String>, inRoom: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        val said = words.trim()
        if (said.isEmpty() || ids.isEmpty()) return false
        return change(inRoom) { kept -> (listOf(SavedSearch(said, ids.distinct(), now)) + kept.filterNot { it.words.equals(said, ignoreCase = true) }).take(MOST) }
    }

    fun remove(words: String, inRoom: Boolean) { change(inRoom) { kept -> kept.filterNot { it.words.equals(words, ignoreCase = true) } } }

    /** Someone else has signed in. */
    fun forget() { store.edit().clear().apply(); outside = emptyList(); inside = emptyList() }

    private fun change(inRoom: Boolean, to: (List<SavedSearch>) -> List<SavedSearch>): Boolean {
        val now = to((if (inRoom) inside else outside) ?: return false)
        if (inRoom) inside = now else outside = now
        val said = JSONArray(now.map { JSONObject().put("words", it.words).put("ids", JSONArray(it.ids)).put("at", it.at) }).toString()
        store.edit().putString(if (inRoom) INSIDE else OUTSIDE, said).apply()
        return true
    }

    /** Null when it can't be read, which is not the same as none. */
    private fun read(key: String): List<SavedSearch>? {
        val kept = store.getString(key, null) ?: return emptyList()
        return runCatching {
            val all = JSONArray(kept)
            List(all.length()) { all.getJSONObject(it) }.map { one ->
                val ids = one.getJSONArray("ids")
                SavedSearch(one.getString("words"), List(ids.length()) { ids.getString(it) }, one.getLong("at"))
            }
        }.getOrNull()
    }

    companion object : OnePerApp<SavedSearches>({ SavedSearches(it.getSharedPreferences("searches", Context.MODE_PRIVATE)) }) {
        private const val OUTSIDE = "saved"
        private const val INSIDE = "savedInRoom"
        /** Enough for what might be forgotten, and still a list to look through. */
        const val MOST = 60
    }
}

/** [term] ahead of the searches [before] it. */
internal fun latestFirst(term: String, before: List<String>): List<String> =
    (listOf(term) + before.filterNot { it.equals(term, ignoreCase = true) }).take(8)
