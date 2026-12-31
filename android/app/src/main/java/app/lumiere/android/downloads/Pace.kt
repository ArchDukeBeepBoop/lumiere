package app.lumiere.android.downloads

import app.lumiere.android.api.minutesInWords
import java.util.concurrent.ConcurrentHashMap

/** How fast the downloads come, from how much more is here at each look. */
internal class Pace(private val over: Long = 20_000) {
    private val looks = ArrayDeque<Pair<Long, Long>>()

    /** [come] bytes were here at [now], in milliseconds. */
    fun look(come: Long, now: Long) {
        // Fewer than before: one was finished or taken off, and the count began anew.
        if (looks.isNotEmpty() && come < looks.last().second) looks.clear()
        looks += now to come
        while (looks.size > 2 && now - looks.first().first > over) looks.removeFirst()
    }

    /** "About 6 min left" of [left] bytes. Null until there is something to go by. */
    fun timeFor(left: Long): String? {
        val (since, had) = looks.firstOrNull() ?: return null
        val (now, have) = looks.last()
        if (now - since < 3_000 || have <= had || left <= 0) return null
        val minutes = left * (now - since) / (have - had) / 60_000
        return if (minutes < 1) "Less than a minute left" else "About ${minutesInWords(minutes)} left"
    }
}

/** The titles that came or are coming in one go. It begins anew once nothing is on its way. */
internal class Together {
    private val ids = ConcurrentHashMap.newKeySet<String>()

    fun look(arrivals: Map<String, Arrival>) {
        val moving = arrivals.filterValues { it.onItsWay }.keys
        if (moving.isEmpty()) ids.clear() else ids += moving
    }

    operator fun contains(id: String) = id in ids
}

/** All that is on its way, as one. [done] came with it and is counted still, so that the bar never goes back when one is finished. */
internal class OnItsWay(val these: List<Here>, done: List<Here> = emptyList()) {
    val failed = these.filter { it.arrival?.stage == Arrival.Stage.Failed }
    /** What is coming now leads. */
    val moving = (these - failed.toSet()).sortedByDescending { it.arrival?.stage == Arrival.Stage.Coming }
    private val here = done.sumOf { it.bytes }
    val whole = moving.sumOf { it.bytes } + here
    val come = (moving.sumOf { it.arrival?.come ?: 0 } + here).coerceAtMost(whole)
    val share: Float = if (whole > 0) come.toFloat() / whole else 0f
    val isWaiting = moving.isNotEmpty() && moving.all { it.arrival?.stage == Arrival.Stage.Waiting }
}
