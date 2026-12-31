package app.lumiere.android

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.json.JSONObject

/** What keeps the preferences: one value each, in the device's store and as Compose state. */
open class PrefStore(protected val store: SharedPreferences) {

    /** One preference: its key, how Lumiere comes, and what it is now. */
    protected inner class Kept<T : Any>(
        val key: String, val default: T, load: () -> T, private val save: SharedPreferences.Editor.(T) -> Unit,
    ) : ReadWriteProperty<Any?, T> {
        private val state = mutableStateOf(load())
        var now: T
            get() = state.value
            set(v) {
                if (key in choices && key !in INTERNAL && v != state.value) journal.note(key, "${state.value}", "$v")
                state.value = v; store.edit().also { it.save(v) }.apply()
            }

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = now
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { now = value }

        fun reset() {
            if (default != state.value) journal.note(key, "${state.value}", "$default")
            state.value = default; store.edit().remove(key).apply()
        }

        /** [said] as this preference's own kind of value. */
        fun read(said: String): Any? = when (default) { is Int -> said.toIntOrNull(); is Boolean -> said.toBooleanStrictOrNull(); is Float -> said.toFloatOrNull(); else -> said }

        /** Puts back what it [said] before; false when that can't be read any more. */
        @Suppress("UNCHECKED_CAST")
        fun restore(said: String): Boolean = (read(said) as T?)?.let { now = it; true } ?: false

        /** Takes this preference from another device's answer; true when it changed. */
        fun take(from: JSONObject): Boolean {
            val theirs = from.opt(key)
            @Suppress("UNCHECKED_CAST")
            val v = (when (default) { is Int -> (theirs as? Number)?.toInt(); is Boolean -> theirs as? Boolean; is String -> theirs as? String; else -> null }) as T? ?: return false
            return (v != now).also { if (it) now = v }
        }
    }

    /** What was changed lately. */
    val journal = PrefJournal(store)

    /** The switches and choices, which Settings › Your Setup lists when they differ from how Lumiere comes. */
    protected val choices = linkedMapOf<String, Kept<*>>()

    protected fun flag(key: String, default: Boolean) =
        Kept(key, default, { store.getBoolean(key, default) }) { putBoolean(key, it) }.also { choices[key] = it }
    protected fun number(key: String, default: Int) =
        Kept(key, default, { store.getInt(key, default) }) { putInt(key, it) }.also { choices[key] = it }
    protected fun text(key: String, default: String) =
        Kept(key, default, { store.getString(key, null) ?: default }) { putString(key, it) }
    protected fun share(key: String, default: Float) =
        Kept(key, default, { store.getFloat(key, default) }) { putFloat(key, it) }.also { choices[key] = it }
    protected fun names(key: String) =
        Kept(key, emptySet(), { store.getStringSet(key, null)?.toSet().orEmpty() }) { putStringSet(key, it) }
    protected fun list(key: String, separator: String = ",") = Kept(
        key, emptyList(), { store.getString(key, null).orEmpty().split(separator).filter { it.isNotBlank() } },
    ) { putString(key, it.joinToString(separator)) }

    /** A preference that differs from how Lumiere comes: its key, what it is, and what it was. */
    data class Change(val key: String, val now: String, val was: String)

    fun changes(): List<Change> = choices.values.filter { it.key !in INTERNAL && it.now != it.default }
        .map { Change(it.key, PrefNames.value(it.key, it.now), PrefNames.value(it.key, it.default)) }
        .sortedBy { PrefNames.of(it.key) }

    /** What was changed lately, newest first: each with what it was and what it is. */
    fun lately(): List<Change> = journal.entries.filter { it.key !in INTERNAL }.mapNotNull { (key, was) ->
        val kept = choices[key] ?: return@mapNotNull null
        Change(key, PrefNames.value(key, kept.now), PrefNames.value(key, kept.read(was) ?: return@mapNotNull null))
    }

    /** Puts a preference back as it was before it was last changed. */
    fun undo(key: String) {
        val was = journal.entries.firstOrNull { it.key == key }?.was ?: return
        if (choices[key]?.restore(was) == true) journal.forget(key)
    }

    fun isChanged(key: String): Boolean = choices[key]?.let { it.now != it.default } == true

    /** Puts one preference back as Lumiere comes. */
    fun reset(key: String) { choices[key]?.reset() }

    /** Every switch and choice, for the test that each has a name and each shared one exists. */
    internal val keys: Set<String> get() = choices.keys

    companion object {
        /** Bookkeeping, not choices. */
        internal val INTERNAL = setOf("setupDone", "tvTourShown")
    }
}
