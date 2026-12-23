package app.lumiere.android.spatial

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Vector3
import com.meta.spatial.mruk.MRUKAnchor
import com.meta.spatial.mruk.MRUKFeature
import com.meta.spatial.mruk.MRUKLoadDeviceResult
import com.meta.spatial.mruk.MRUKPlane
import com.meta.spatial.mruk.SceneModel
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.TransformParent

/**
 * Your room's walls from the headset's Space Setup, for the screen to hang on (WallMount). Read only when you ask to
 * hang it, or a screen hung before needs its wall again; the first time, Lumiere asks for the headset's spatial data.
 */
class RoomWalls(private val activity: Activity, private val mruk: MRUKFeature) {
    enum class State { UNKNOWN, LOADING, READY, NO_PERMISSION, NO_ROOM, FAILED }

    var state = State.UNKNOWN
        private set
    private val waiting = mutableListOf<(State) -> Unit>()

    fun allowed(): Boolean = activity.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** The room loaded, asking for the permission first if need be, then [done] with how it went. */
    fun load(done: (State) -> Unit) {
        if (state == State.READY) return done(state)
        waiting += done
        if (state == State.LOADING) return
        state = State.LOADING
        if (!allowed()) {
            log("permission", "asking for spatial data ($PERMISSION)")
            activity.requestPermissions(arrayOf(PERMISSION), REQUEST); return
        }
        log("permission", "spatial data allowed")
        readRoom()
    }

    /** The answer to the permission's question (LumiereSpace.onRequestPermissionsResult). */
    fun answered(granted: Boolean) {
        if (state != State.LOADING) return
        log("permission", if (granted) "ok" else "failed",
            if (granted) "spatial data allowed just now" else "spatial data refused: allow it in Settings > Apps > Lumiere > Permissions")
        if (granted) readRoom() else finish(State.NO_PERMISSION)
    }

    private fun readRoom(attempt: Int = 1) {
        val reading = ++reads
        log("Space Setup", "reading the room (attempt $attempt)…")
        // Not answered in time: any walls that came are used, else it's tried once more.
        handler.postDelayed({
            if (reading != reads || state != State.LOADING) return@postDelayed
            val all = walls()
            if (all.isNotEmpty()) {
                log("Space Setup", "no answer in ${TIMEOUT_MS / 1000} s, but ${all.size} wall(s) arrived: using them")
                finish(State.READY)
            } else if (attempt < 2) readRoom(attempt + 1)
            else {
                log("Space Setup", "no answer from the headset's room data after $attempt tries " +
                    "(${runCatching { mruk.rooms.size }.getOrDefault(-1)} rooms known): run Space Setup in the headset's Settings > Physical space, then turn TV Mode on again")
                finish(State.FAILED)
            }
        }, TIMEOUT_MS)
        runCatching {
            // Told not to open Space Setup itself, which could wait for ever.
            mruk.loadSceneFromDevice(false, true, SceneModel.V2_FALLBACK_V1).whenComplete { result, error ->
                activity.runOnUiThread {
                    if (reading != reads || state != State.LOADING) return@runOnUiThread
                    reads++
                    val all = walls()
                    val rooms = runCatching { mruk.rooms.size }.getOrDefault(-1)
                    log("Space Setup", if (error == null && result == MRUKLoadDeviceResult.SUCCESS && all.isNotEmpty()) "ok" else "failed",
                        "load result $result${if (error != null) ", error ${(error.message ?: error.javaClass.simpleName)}" else ""}; " +
                            "$rooms room(s), ${all.size} wall(s) with planes" +
                            (if (all.isNotEmpty()) ": " + all.joinToString { "%.1f×%.1f m".format(it.maxX - it.minX, it.maxY - it.minY) } else "") +
                            "; raw wall entities ${runCatching { mruk.rooms.sumOf { it.walls.size } }.getOrDefault(-1)}")
                    finish(when {
                        all.isNotEmpty() -> State.READY
                        error != null -> State.FAILED
                        result == MRUKLoadDeviceResult.SUCCESS -> State.NO_ROOM
                        result == MRUKLoadDeviceResult.ERROR_NO_ROOMS_FOUND -> State.NO_ROOM
                        result == MRUKLoadDeviceResult.ERROR_PERMISSION_INSUFFICIENT -> State.NO_PERMISSION
                        else -> State.FAILED
                    })
                }
            }
        }.onFailure { reads++; log("Space Setup", "loading the room threw ${(it.message ?: it.javaClass.simpleName)}"); finish(State.FAILED) }
    }

    private var reads = 0
    private val handler = Handler(Looper.getMainLooper())

    private fun finish(s: State) {
        // A refusal or failure can be tried again; a loaded room stays.
        state = if (s == State.READY) s else State.UNKNOWN
        val them = waiting.toList(); waiting.clear()
        them.forEach { runCatching { it(s) } }
    }

    /** Every wall Space Setup knows, with its plane. */
    fun walls(): List<WallMount.Wall> = runCatching {
        mruk.rooms.flatMap { it.walls }.mapNotNull { e ->
            if (!e.hasComponent<MRUKAnchor>() || !e.hasComponent<MRUKPlane>() || !e.hasComponent<Transform>()) return@mapNotNull null
            val anchor = e.getComponent<MRUKAnchor>()
            val plane = e.getComponent<MRUKPlane>()
            // A wall's own Transform is already where it is in the room (HANDOVER §3.7). Its room's applied on top
            // turned every wall twice. Both are logged until a wall has been checked on the headset
            // (docs/QUEST_PLAN.md, M4).
            val own = e.getComponent<Transform>().transform
            Log.i("Lumiere", "walls: ${anchor.uuid.toString().take(8)} own ${describe(own)} " +
                "chained ${describe(worldPose(e))} plane ${"%.2f..%.2f x %.2f..%.2f".format(plane.min.x, plane.max.x, plane.min.y, plane.max.y)}")
            WallMount.Wall(anchor.uuid.toString(), own, plane.min.x, plane.max.x, plane.min.y, plane.max.y)
        }
    }.getOrDefault(emptyList())

    private fun describe(p: Pose): String {
        val n = p.q * Vector3(0f, 0f, 1f)
        val up = p.q * Vector3(0f, 1f, 0f)
        return "at (%.2f, %.2f, %.2f) normal (%.2f, %.2f, %.2f) up (%.2f, %.2f, %.2f)".format(p.t.x, p.t.y, p.t.z, n.x, n.y, n.z, up.x, up.y, up.z)
    }

    /** [e]'s pose carried through its parents', for the log. */
    private fun worldPose(e: Entity): Pose {
        var pose = e.getComponent<Transform>().transform
        var at = e
        repeat(8) {
            val parent = runCatching { at.getComponent<TransformParent>().entity }.getOrNull() ?: return pose
            if (parent == Entity.nullEntity() || !parent.hasComponent<Transform>()) return pose
            val p = parent.getComponent<Transform>().transform
            pose = Pose(p.t + p.q * pose.t, p.q * pose.q)
            at = parent
        }
        return pose
    }

    /** The wall with [id]. Space Setup can be run again and lose one. */
    fun wall(id: String): WallMount.Wall? = walls().firstOrNull { it.id == id }

    private fun log(what: String, vararg words: String) = Log.i("Lumiere", "walls: $what: ${words.joinToString(" ")}")

    companion object {
        const val PERMISSION = "com.oculus.permission.USE_SCENE"
        const val REQUEST = 4207
        const val TIMEOUT_MS = 10_000L
    }
}
