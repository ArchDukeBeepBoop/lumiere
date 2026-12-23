package app.lumiere.android.spatial

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A closed hand told from every other, from where its joints are. */
class FistTest {
    /** A hand whose fingers, the index first, are each bent [bends] degrees in all, turned [turn] degrees and held at [at]. */
    private fun hand(vararg bends: Float, turn: Double = 0.0, at: Float = 0f): FloatArray {
        val j = FloatArray(Fingers.JOINTS * 3) { at }
        val c = cos(Math.toRadians(turn)).toFloat(); val s = sin(Math.toRadians(turn)).toFloat()
        bends.forEachIndexed { f, bend ->
            var y = 0f; var z = 0f; var way = 0.0
            val x = f * 0.02f
            for (i in 0..4) {
                val o = (6 + f * 5 + i) * 3
                j[o] = at + c * x - s * y; j[o + 1] = at + s * x + c * y; j[o + 2] = at + z
                if (i == 4) break
                // The knuckle takes a third of a finger's bend, the next joint the most.
                if (i > 0) way += Math.toRadians(bend * listOf(0.33, 0.40, 0.27)[i - 1])
                val bone = listOf(0.06f, 0.04f, 0.025f, 0.02f)[i]
                y += bone * cos(way).toFloat(); z -= bone * sin(way).toFloat()
            }
        }
        return j
    }

    private val open = hand(15f, 15f, 15f, 20f)
    private val rest = hand(80f, 100f, 110f, 115f)
    private val shut = hand(230f, 250f, 250f, 240f)

    /** A hand first seen as [from], then held as [to] for [ms]. */
    private fun after(from: FloatArray, to: FloatArray, ms: Long = 200): Boolean {
        val f = Fist()
        f.follow(from, 1_000)
        for (t in 1_011L..(1_000 + ms) step 11) f.follow(to, t)
        return f.closed
    }

    @Test fun `how far a finger bends is the same wherever the hand is and whichever way it's turned`() {
        val bends = floatArrayOf(60f, 120f, 200f, 240f)
        assertArrayEquals(bends, Fist.bendsOf(hand(*bends)), 0.6f)
        assertArrayEquals(bends, Fist.bendsOf(hand(*bends, turn = 137.0, at = 0.8f)), 0.6f)
    }

    // A tracked hand gives an app its pinches alone, so a closed hand took hold of nothing, twice over.
    @Test fun `regression - a closing hand is known from its fingers`() {
        assertTrue(after(open, shut))
        assertTrue("from rest too", after(rest, shut))
        assertTrue("loosely, as round something", after(open, hand(160f, 180f, 185f, 175f)))
    }

    @Test fun `a pinch, a pointing finger and a hand at rest aren't a closed hand`() {
        assertFalse("pinching", after(open, hand(140f, 60f, 50f, 50f)))
        assertFalse("pointing, as it presses a button", after(open, hand(40f, 230f, 240f, 235f)))
        assertFalse("at rest", after(open, rest))
    }

    @Test fun `it opens at a lesser bend than it closes at, once more than one finger has`() {
        assertTrue("loosened", after(shut, hand(130f, 135f, 140f, 130f)))
        assertTrue("one finger lifted", after(shut, hand(30f, 240f, 240f, 230f)))
        assertFalse("let go", after(shut, rest.copyOf().also { hand(80f, 90f, 100f, 100f).copyInto(it) }))
    }

    @Test fun `one odd reading changes nothing`() {
        val f = Fist()
        f.follow(open, 1_000); f.follow(shut, 1_011)
        assertFalse(f.closed)
        f.follow(open, 1_022); f.follow(shut, 1_033)
        assertFalse("nor two that are apart", f.closed)
        val g = Fist()
        g.follow(shut, 1_000); g.follow(open, 1_011); g.follow(shut, 1_022)
        assertTrue(g.closed)
    }

    @Test fun `regression - a hand that comes into sight already closed takes nothing until it has opened`() {
        val hands = Closing()
        assertFalse("raised round a cup", hands.follow(1, true))
        assertFalse(hands.follow(1, true))
        assertFalse(hands.follow(1, false))
        assertTrue("opened, then closed", hands.follow(1, true))
        assertFalse("once", hands.follow(1, true))
        // Open when it was last seen, closed as it comes back: it closed out of sight.
        hands.follow(1, false); hands.follow(1, null)
        assertFalse(hands.follow(1, true))
        assertFalse("each hand its own", hands.follow(2, true))
        // As it is first seen, it is that at once: waiting for it to be steady would make it look as if it closed.
        assertTrue(Fist().follow(shut, 1_000))
        assertEquals(false, Fist().follow(open, 1_000))
    }

    @Test fun `regression - an index finger that closes less than the others still makes a fist`() {
        assertTrue(Fist.closes(floatArrayOf(138f, 204f, 207f, 207f)))
        assertFalse("a pinch, the others curled", Fist.closes(floatArrayOf(105f, 190f, 195f, 190f)))
        assertFalse("pointing", Fist.closes(floatArrayOf(30f, 210f, 215f, 210f)))
        assertFalse("at rest", Fist.closes(floatArrayOf(100f, 100f, 100f, 100f)))
    }
}
