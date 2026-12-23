package app.lumiere.android.spatial

import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Whether a hand is closed, from where its joints are (Fingers). All four fingers count, so a pinch or a pointing finger
 * isn't a closed hand. It opens at a lesser bend than it closes at, and either has to last a moment, so a hand that
 * wavers stays as it was.
 */
class Fist {
    var closed = false
        private set
    private var known = false
    /** Since when the fingers have said otherwise. */
    private var since = 0L
    /** How far each finger is bent, the index first, as last seen. */
    var bends = FloatArray(FINGERS)
        private set

    /** The hand as it is at [nowMs]. As it is first seen, it is that at once. */
    fun follow(joints: FloatArray, nowMs: Long): Boolean {
        bends = bendsOf(joints)
        val says = if (closed) bends.count { it < OPEN_DEG } < 2 else closes(bends)
        when {
            !known -> { known = true; closed = says }
            says == closed -> since = 0L
            since == 0L -> since = nowMs
            nowMs - since >= STEADY_MS -> { closed = says; since = 0L }
        }
        return closed
    }

    /** "251 248 240 233°", for the log. */
    fun told(): String = bends.joinToString(" ") { "%.0f".format(it) } + "°"

    companion object {
        const val FINGERS = 4
        /** How far a finger bends from its knuckle to its tip: about 20° straight, 100° at rest, and 250° in a fist. */
        const val CLOSED_DEG = 150f
        /** The index finger closes less than the others: 155 to 166° in fists where they were near 205°. In a pinch it's at rest. */
        const val INDEX_CLOSED_DEG = 130f
        const val OPEN_DEG = 110f
        const val STEADY_MS = 40L
        /** Where the index finger's joints start in [Fingers]' order. Each finger has five. */
        private const val INDEX = 6

        fun closes(bends: FloatArray): Boolean = bends[0] > INDEX_CLOSED_DEG && (1 until FINGERS).all { bends[it] > CLOSED_DEG }

        fun bendsOf(joints: FloatArray) = FloatArray(FINGERS) { bend(joints, INDEX + it * 5) }

        /** The three angles between a finger's four bones, together. */
        private fun bend(j: FloatArray, root: Int): Float = (0..2).fold(0f) { sum, i -> sum + angle(j, root + i) }

        /** Between the bone from joint [a] to the next, and the bone after it. */
        private fun angle(j: FloatArray, a: Int): Float {
            var dot = 0f; var p = 0f; var q = 0f
            for (k in 0..2) {
                val u = j[(a + 1) * 3 + k] - j[a * 3 + k]
                val v = j[(a + 2) * 3 + k] - j[(a + 1) * 3 + k]
                dot += u * v; p += u * u; q += v * v
            }
            val lengths = sqrt(p * q)
            return if (lengths == 0f) 0f else Math.toDegrees(acos((dot / lengths).coerceIn(-1f, 1f)).toDouble()).toFloat()
        }
    }
}

/** Which hands are closing. Only one last seen open: a hand that comes into sight round a cup is holding that. */
class Closing {
    private val last = HashMap<Long, Boolean>()

    /** Hand [id] is [shut] now, or null while it can't be told. */
    fun follow(id: Long, shut: Boolean?): Boolean {
        val before = if (shut == null) last.remove(id) else last.put(id, shut)
        return shut == true && before == false
    }
}
