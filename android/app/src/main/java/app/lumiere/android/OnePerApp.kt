package app.lumiere.android

import android.content.Context

/** One of a thing for the whole app: the Quest has two windows during a film, and with a store each, one wrote the other's changes back. */
abstract class OnePerApp<T : Any>(private val make: (Context) -> T) {
    private var one: T? = null
    @Synchronized fun of(context: Context): T = one ?: make(context.applicationContext).also { one = it }
}
