package app.lumiere.android.spatial

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * What you hear as you press, pick up and set down in the theater, since a hand feels nothing. Settings › Headset ›
 * Sounds as you press. Made here rather than kept as recordings, so their shape is tested.
 */
object Sounds {
    /** Set by the theater from Settings. */
    var enabled: () -> Boolean = { true }

    const val RATE = 48_000
    private val VOLUME = floatArrayOf(0.30f, 0.38f, 0.38f)
    private const val PRESS = 0; private const val LIFT = 1; private const val SET = 2

    private var pool: SoundPool? = null
    private val ids = IntArray(3)
    @Volatile private var ready = BooleanArray(3)

    fun pressed() = play(PRESS)
    fun lifted() = play(LIFT)
    fun setDown() = play(SET)

    private fun play(which: Int) {
        val p = pool ?: return
        if (!ready[which] || !runCatching { enabled() }.getOrDefault(true)) return
        runCatching { p.play(ids[which], VOLUME[which], VOLUME[which], 1, 0, 1f) }
    }

    /** Made into the app's cache and loaded. A failure leaves the theater silent. */
    fun prepare(context: Context) {
        if (pool != null) return
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val p = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
            val made = BooleanArray(3)
            p.setOnLoadCompleteListener { _, id, status -> val i = ids.indexOf(id); if (i >= 0 && status == 0) { made[i] = true; ready = made.copyOf() } }
            listOf(pressTone(RATE), liftTone(RATE), setTone(RATE)).forEachIndexed { i, pcm ->
                val f = File(context.cacheDir, "touch_${i}_v1.wav")
                val bytes = wav(pcm, RATE)
                if (!f.exists() || f.length() != bytes.size.toLong()) f.writeBytes(bytes)
                ids[i] = p.load(f.path, 1)
            }
            pool = p
        }.onFailure { Log.w("Lumiere", "no touch sounds", it) }
    }

    fun release() {
        runCatching { pool?.release() }
        pool = null; ready = BooleanArray(3)
    }

    /** A bright tap that dies at once. */
    fun pressTone(rate: Int): ShortArray = tone(rate, 0.022f, 0.50f, attackS = 0.0008f, decayS = 0.004f) { t -> 2300f - 900f * t }

    /** A soft note rising. */
    fun liftTone(rate: Int): ShortArray = tone(rate, 0.090f, 0.42f, attackS = 0.006f, decayS = 0.030f) { t -> 520f + 300f * t }

    /** A soft note falling. */
    fun setTone(rate: Int): ShortArray = tone(rate, 0.110f, 0.42f, attackS = 0.004f, decayS = 0.035f) { t -> 760f - 300f * t }

    /**
     * [seconds] of a sine at [peak] of full scale, its pitch following [hz] of the share gone (0 to 1). It rises in
     * [attackS], dies away with [decayS] and is brought to rest over its last 3 ms, so its ends don't click.
     */
    fun tone(rate: Int, seconds: Float, peak: Float, attackS: Float, decayS: Float, hz: (Float) -> Float): ShortArray {
        val n = (rate * seconds).toInt().coerceAtLeast(1)
        val tail = (rate * 0.003f).toInt().coerceAtLeast(1)
        var phase = 0.0
        return ShortArray(n) { i ->
            val t = i.toFloat() / rate
            val share = i.toFloat() / n
            phase += 2 * PI * hz(share) / rate
            val rise = if (attackS <= 0f) 1f else (t / attackS).coerceAtMost(1f)
            val fall = exp(-(t - attackS).coerceAtLeast(0f) / decayS)
            val rest = ((n - 1 - i).toFloat() / tail).coerceIn(0f, 1f)
            (sin(phase) * peak * rise * fall * rest * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** [pcm] as a WAV file, 16-bit and mono. */
    fun wav(pcm: ShortArray, rate: Int): ByteArray {
        val data = pcm.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }
}
