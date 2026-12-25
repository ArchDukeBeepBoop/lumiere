package app.lumiere.android.cache

/** How far the first copy of the libraries has come, kept with the copy: leaving the app part-way used to start it all over. */
internal class FirstCopy(private val get: (String) -> String?, private val set: (String, String?) -> Unit) {

    /** The place in the feed of changes from before it began. What changed since is asked for once it is over. */
    fun since(): Long? = get(SINCE)?.toLongOrNull()
    fun begin(token: Long) = set(SINCE, token.toString())

    /** Where to read a library on from; null when all of it is here. A page back, as titles removed meanwhile move the rest up. */
    fun from(library: String): Int? = when (val at = get(AT + library)) {
        null -> 0
        WHOLE -> null
        else -> (at.toInt() - PAGE).coerceAtLeast(0)
    }

    fun reached(library: String, count: Int) = set(AT + library, count.toString())
    fun whole(library: String) = set(AT + library, WHOLE)

    /** Finished, or to begin again. */
    fun over(libraries: Set<String>) {
        set(SINCE, null)
        libraries.forEach { set(AT + it, null) }
    }

    companion object {
        const val PAGE = 400
        private const val SINCE = "firstSince"
        private const val AT = "firstAt "
        private const val WHOLE = "whole"
    }
}
