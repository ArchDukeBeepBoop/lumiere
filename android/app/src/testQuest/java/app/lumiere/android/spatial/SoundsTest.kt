package app.lumiere.android.spatial

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A hand feels nothing, so it hears its presses and what it picks up and sets down. */
class SoundsTest {
    private val tones = mapOf(
        "press" to Sounds.pressTone(Sounds.RATE), "lift" to Sounds.liftTone(Sounds.RATE), "set down" to Sounds.setTone(Sounds.RATE))

    @Test fun `each sound is short and soft, and starts and ends at rest`() {
        for ((name, pcm) in tones) {
            val ms = pcm.size * 1000 / Sounds.RATE
            assertTrue("$name lasts $ms ms", ms in 10..120)
            val peak = pcm.maxOf { abs(it.toInt()) } / Short.MAX_VALUE.toFloat()
            assertTrue("$name peaks at $peak of full scale", peak in 0.1f..0.5f)
            // No click of its own at either end.
            assertTrue("$name starts at ${pcm.first()}", abs(pcm.first().toInt()) < 0.02 * Short.MAX_VALUE)
            assertEquals("$name ends at rest", 0, pcm.last().toInt())
        }
    }

    @Test fun `a press is the shortest, over before a fingertip has left the glass`() {
        assertTrue(tones.getValue("press").size < tones.getValue("lift").size)
        assertTrue(tones.getValue("press").size * 1000 / Sounds.RATE <= 30)
    }

    @Test fun `each is a playable WAV file`() {
        val pcm = tones.getValue("lift")
        val b = ByteBuffer.wrap(Sounds.wav(pcm, Sounds.RATE)).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int) = String(ByteArray(4) { b.get(at + it) })
        assertEquals("RIFF", tag(0)); assertEquals("WAVE", tag(8)); assertEquals("fmt ", tag(12)); assertEquals("data", tag(36))
        assertEquals(36 + pcm.size * 2, b.getInt(4))
        assertEquals(1, b.getShort(20).toInt()); assertEquals(1, b.getShort(22).toInt())
        assertEquals(Sounds.RATE, b.getInt(24)); assertEquals(16, b.getShort(34).toInt())
        assertEquals(pcm.size * 2, b.getInt(40))
        assertEquals(pcm[100], b.getShort(44 + 200))
    }
}
