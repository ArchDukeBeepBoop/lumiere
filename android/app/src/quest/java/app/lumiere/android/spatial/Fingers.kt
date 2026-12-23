package app.lumiere.android.spatial

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import app.lumiere.android.BuildConfig
import com.meta.spatial.core.Hand
import com.meta.spatial.core.SpatialSDKExperimentalAPI
import com.meta.spatial.runtime.Scene

/**
 * Where each finger's joints are, from the headset's own tracking (src/quest/native/fingers.c), for telling a closed
 * hand from an open one (Fist). The Spatial SDK tells an app a hand's pinches and nothing else.
 */
@OptIn(SpatialSDKExperimentalAPI::class)
class Fingers(context: Context) {
    private external fun follow(instance: Long, session: Long, find: Long): Int
    private external fun read(hand: Int, atNs: Long, out: FloatArray): Int

    private val kept = context.applicationContext.getSharedPreferences("lumiere.fingers", Context.MODE_PRIVATE)
    private val joints = FloatArray(JOINTS * 3)
    /** The session whose hands are followed, and whether the headset agreed to it. */
    private var session = 0L
    private var following = false
    private var told = false

    /** The joints of the hand on [side], x y z each as OpenXR orders them, or null while it isn't seen. The same array each time. */
    fun of(scene: Scene, side: Hand): FloatArray? {
        val now = scene.getOpenXrSessionHandle()
        if (now != session) { session = now; following = now != 0L && begin(scene, now) }
        if (!following) return null
        val seen = read(if (side == Hand.LEFT) 0 else 1, System.nanoTime(), joints)
        if (seen >= 0) return joints.takeIf { seen == 1 }
        if (!told) { told = true; Log.w("Lumiere", "hands: the fingers can't be read: OpenXR answered $seen") }
        return null
    }

    /**
     * A fault in native code stops the app and can't be caught. So each version leaves a mark before it first asks, and
     * takes it back once answered: were it to stop there, the theater opens the next time without this.
     */
    @SuppressLint("ApplySharedPref")
    private fun begin(scene: Scene, session: Long): Boolean {
        if (kept.getInt(ASKING, 0) == BuildConfig.VERSION_CODE) {
            Log.w("Lumiere", "hands: this version stopped the last time it asked for the fingers, so it doesn't ask again")
            return false
        }
        kept.edit().putInt(ASKING, BuildConfig.VERSION_CODE).commit()
        val answer = runCatching {
            System.loadLibrary("fingers")
            follow(scene.getOpenXrInstanceHandle(), session, scene.getOpenXrGetInstanceProcAddrHandle()).also { if (it == 0) read(0, System.nanoTime(), joints) }
        }
        kept.edit().remove(ASKING).apply()
        answer.onSuccess { Log.i("Lumiere", if (it == 0) "hands: the fingers are followed" else "hands: the fingers aren't followed: OpenXR answered $it") }
            .onFailure { Log.w("Lumiere", "hands: the fingers aren't followed", it) }
        return answer.getOrNull() == 0
    }

    companion object {
        /** The palm, the wrist, four of the thumb, then five of each finger from its root to its tip. */
        const val JOINTS = 26
        private const val ASKING = "asking"
    }
}
