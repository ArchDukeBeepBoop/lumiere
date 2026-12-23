package app.lumiere.android

import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener

/** The device's store in memory, for what is kept in one. */
class FakeStore(vararg kept: Pair<String, Any>) : SharedPreferences {
    private val values = linkedMapOf(*kept)
    private val listeners = linkedSetOf<OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun contains(key: String) = key in values
    override fun getString(key: String, default: String?) = values[key] as String? ?: default
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: MutableSet<String>?) = (values[key] as Set<String>?)?.toMutableSet() ?: default
    override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
    override fun getLong(key: String, default: Long) = values[key] as Long? ?: default
    override fun getFloat(key: String, default: Float) = values[key] as Float? ?: default
    override fun getBoolean(key: String, default: Boolean) = values[key] as Boolean? ?: default
    override fun registerOnSharedPreferenceChangeListener(l: OnSharedPreferenceChangeListener) { listeners += l }
    override fun unregisterOnSharedPreferenceChangeListener(l: OnSharedPreferenceChangeListener) { listeners -= l }
    override fun edit(): SharedPreferences.Editor = Edit()

    private inner class Edit : SharedPreferences.Editor {
        private val changes = linkedMapOf<String, Any?>()
        private var clears = false
        private fun set(key: String, value: Any?) = apply { changes[key] = value }
        override fun putString(key: String, v: String?) = set(key, v)
        override fun putStringSet(key: String, v: MutableSet<String>?) = set(key, v?.toSet())
        override fun putInt(key: String, v: Int) = set(key, v)
        override fun putLong(key: String, v: Long) = set(key, v)
        override fun putFloat(key: String, v: Float) = set(key, v)
        override fun putBoolean(key: String, v: Boolean) = set(key, v)
        override fun remove(key: String) = set(key, null)
        override fun clear() = apply { clears = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clears) values.clear()
            changes.forEach { (key, v) -> if (v == null) values.remove(key) else values[key] = v }
            changes.keys.forEach { key -> listeners.toList().forEach { it.onSharedPreferenceChanged(this@FakeStore, key) } }
        }
    }
}
