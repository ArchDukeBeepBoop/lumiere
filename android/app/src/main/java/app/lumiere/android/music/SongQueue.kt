package app.lumiere.android.music

import app.lumiere.android.api.Item
import kotlin.random.Random

/**
 * The songs in the order they will play, and which of them is on. A shuffle reorders the queue itself, so that Up Next
 * tells the truth, and a song added to play next does.
 */
class SongQueue private constructor(private val entries: List<Entry>, val at: Int, val isShuffled: Boolean) {
    /** [place]: where the song came in the order it was given in, for the end of a shuffle to go back to. */
    private data class Entry(val song: Item, val place: Double)

    constructor(songs: List<Item> = emptyList(), at: Int = 0) : this(songs.mapIndexed { i, s -> Entry(s, i.toDouble()) }, at, false)

    val songs: List<Item> = entries.map { it.song }
    val current: Item? get() = songs.getOrNull(at)

    fun at(index: Int) = SongQueue(entries, index, isShuffled)

    /** The song that is on, then the rest in any order. */
    fun shuffled(by: Random = Random): SongQueue {
        val on = entries.getOrNull(at) ?: return SongQueue(entries, at, true)
        return SongQueue(listOf(on) + (entries - on).shuffled(by), 0, true)
    }

    fun inOrder(): SongQueue {
        val given = entries.sortedBy { it.place }
        return SongQueue(given, given.indexOf(entries.getOrNull(at)).coerceAtLeast(0), false)
    }

    fun move(from: Int, to: Int): SongQueue {
        if (from !in entries.indices || to !in entries.indices) return this
        val moved = entries.toMutableList().apply { add(to, removeAt(from)) }
        val now = moved.indexOf(entries[at])
        // Moved by hand in the order given: that is the order now.
        return if (isShuffled) SongQueue(moved, now, true) else SongQueue(moved.map { it.song }, now)
    }

    /** Never the song that is on. */
    fun remove(index: Int): SongQueue =
        if (index == at || index !in entries.indices) this
        else SongQueue(entries.filterIndexed { i, _ -> i != index }, if (index < at) at - 1 else at, isShuffled)

    fun without(ids: Set<String>): SongQueue = entries.indices.reversed().filter { entries[it].song.id in ids }.fold(this) { q, i -> q.remove(i) }

    /** [songs] after everything else, shuffled or not. Those already in it stay where they are. */
    fun append(songs: List<Item>): SongQueue {
        val held = entries.map { it.song.id }.toSet()
        return last(songs.filter { it.id !in held })
    }

    /** [songs] at the very end, those already in it once more. */
    fun last(songs: List<Item>): SongQueue {
        val last = entries.maxOfOrNull { it.place } ?: return SongQueue(songs)
        return SongQueue(entries + songs.mapIndexed { i, s -> Entry(s, last + 1 + i) }, at, isShuffled)
    }

    /** [songs] in their order after the one that is on, and there still once a shuffle ends. */
    fun next(songs: List<Item>): SongQueue {
        val on = entries.getOrNull(at)?.place ?: return SongQueue(songs)
        val after = entries.map { it.place }.filter { it > on }.minOrNull() ?: (on + 1)
        val step = (after - on) / (songs.size + 1)
        return SongQueue(entries.take(at + 1) + songs.mapIndexed { i, s -> Entry(s, on + step * (i + 1)) } + entries.drop(at + 1), at, isShuffled)
    }
}
