package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.music.SongQueue
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SongQueueTest {
    private fun song(id: String) = Item(id, id, "Audio")
    private val queue = SongQueue("abcde".map { song("$it") }, at = 2)
    private val SongQueue.order get() = songs.joinToString("") { it.id }

    /** regression: shuffling moved on to another song, or played the same one twice. */
    @Test fun `regression - a shuffle keeps the song that is on, and each of the rest once`() {
        val mixed = queue.shuffled(Random(4))
        assertEquals("c", mixed.current?.id)
        assertEquals(0, mixed.at)
        assertEquals("abcde", mixed.order.toList().sorted().joinToString(""))
        assertTrue(mixed.isShuffled)
        val back = mixed.at(3).inOrder()
        assertEquals("abcde", back.order)
        assertEquals("the song that is on by then", mixed.songs[3], back.current)
        assertFalse(back.isShuffled)
    }

    /** regression: a song put next in a shuffle was lost, or at the end, once the shuffle was over. */
    @Test fun `regression - what is put next plays next, shuffled or not`() {
        assertEquals("abcXde", queue.next(song("X")).order)
        val mixed = queue.shuffled(Random(4)).next(song("X"))
        assertEquals("X", mixed.songs[1].id)
        assertEquals("abcXde", mixed.inOrder().order)
        assertEquals("of two, the last asked for comes first", "abcYXde", queue.next(song("X")).next(song("Y")).order)
        assertEquals("X", SongQueue().next(song("X")).current?.id)
    }

    @Test fun `moving and removing keep the song that is on`() {
        assertEquals("cabde" to "c", queue.move(2, 0).let { it.order to it.current?.id })
        assertEquals("bcdea" to "c", queue.move(0, 4).let { it.order to it.current?.id })
        assertEquals("bcde" to "c", queue.remove(0).let { it.order to it.current?.id })
        assertSame("the one that is on stays", queue, queue.remove(2))
        assertSame(queue, queue.move(9, 0))
        assertEquals("cde", queue.without(setOf("a", "b", "c")).order)
    }

    @Test fun `an order made by hand is the order a later shuffle ends in`() {
        assertEquals("eabcd", queue.move(4, 0).shuffled(Random(1)).inOrder().order)
    }

    /** Music that keeps going adds to the end, and never the same song twice. */
    @Test fun `similar songs come after everything, shuffled or not`() {
        fun song(id: String) = Item(id = id, name = id, type = "Audio")
        val more = listOf("b", "x", "y").map(::song)
        val queue = SongQueue(listOf("a", "b", "c").map(::song), 1)
        assertEquals(listOf("a", "b", "c", "x", "y"), queue.append(more).songs.map { it.id })
        assertEquals("b", queue.append(more).current?.id)
        val mixed = queue.shuffled(Random(3)).append(more)
        assertEquals(listOf("x", "y"), mixed.songs.takeLast(2).map { it.id })
        assertEquals("in order again, they are still last", listOf("a", "b", "c", "x", "y"), mixed.inOrder().songs.map { it.id })
    }
}
