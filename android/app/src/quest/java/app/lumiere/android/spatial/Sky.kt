package app.lumiere.android.spatial

import android.graphics.Color
import android.util.Log
import androidx.core.net.toUri
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.SceneObject
import com.meta.spatial.runtime.StereoMode
import com.meta.spatial.toolkit.Material
import com.meta.spatial.toolkit.Mesh
import com.meta.spatial.toolkit.MeshCollision
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.Visible
import java.util.concurrent.CompletableFuture
import kotlin.math.cos
import kotlin.math.sin

/**
 * The picture round you in a place, as the SDK's skybox. Only one may exist at a time: with a second, even a hidden
 * one, every sky draws white in the headset. And a Material's picture changed later isn't loaded again. So a new
 * picture always means the old sky unmade and a new one made (docs/quest/HANDOVER.md §3).
 */
class Sky(private val sceneObjects: (Entity) -> CompletableFuture<SceneObject>?) {
    private var sky: Entity? = null
    private var shown: Int? = null
    private var level = 1f
    private var tint: FilmLight.Rgb? = null
    private var applied: Triple<Float, Float, Float>? = null
    /** The next picture is a pair, the left eye's above the right's (Place.stereo). */
    var stereo = false
    /** Tipped up this many degrees (Recline), so a place's drawn screen stays behind the film's. */
    var tip = 0f

    /** [picture] (a drawable) round you, its middle ahead along [yaw] radians, at [brightness]. None for null. */
    fun show(picture: Int?, yaw: Float, brightness: Float = 1f) {
        if (picture != shown) {
            sky?.let { runCatching { it.destroy() } }
            sky = null
            shown = picture
            if (picture != null) sky = Entity.create(listOf(
                Mesh("mesh://skybox".toUri(), hittable = MeshCollision.NoCollision),
                Material().apply { baseTextureAndroidResourceId = picture; unlit = true },
                Transform(Pose(Vector3(0f), facing(yaw))),
                // A pair is hidden until it's split, or you'd see both halves at once for a moment.
                Visible(!stereo),
            ))
            if (picture != null && stereo) sky?.let { e ->
                val made = sceneObjects(e)
                // Nothing to wait on: shown at once, split or not.
                if (made == null) { Log.w("Lumiere", "sky stereo: no scene object"); e.setComponent(Visible(true)) }
                else made.thenAccept { obj ->
                    runCatching { obj.mesh?.materials?.forEach { it.setStereoMode(StereoMode.UpDown) } }
                        .onFailure { Log.w("Lumiere", "sky stereo", it) }
                    runCatching { if (sky == e) e.setComponent(Visible(true)) }
                }
            }
            level = 1f
            applied = null
            tint = null
        } else sky?.setComponent(Transform(Pose(Vector3(0f), facing(yaw))))
        level = brightness
        apply()
    }

    /** The film's colour on the place's light, or none. */
    fun tint(colour: FilmLight.Rgb?) { tint = colour; apply() }

    /** The picture dimmed and tinted. Whether the SDK honours a skybox's albedo hasn't been confirmed on the headset. */
    private fun apply() {
        val want = FilmLight.light(level, tint)
        if (want == applied || (applied == null && want == Triple(1f, 1f, 1f))) return
        val e = sky ?: return
        applied = want
        sceneObjects(e)?.thenAccept { obj ->
            runCatching { obj.mesh?.materials?.forEach { it.setAlbedoColor(Color.valueOf(want.first, want.second, want.third, 1f)) } }
        }
    }

    fun clear() = show(null, 0f)

    /** The skybox's middle faces away from a seat's ahead, so it's turned half round as well. Quaternion is (w, x, y, z). */
    private fun facing(yaw: Float): Quaternion {
        val up = Math.toRadians(tip.toDouble())
        val level = cos(up).toFloat()
        return Quaternion.fromDirection(Vector3(sin(yaw) * level, sin(up).toFloat(), cos(yaw) * level)) *
            Quaternion(0f, 0f, 1f, 0f)
    }
}
