package app.lumiere.android.spatial

import android.content.Context
import app.lumiere.android.QuestPlaces
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Where a film's screen goes and how big it is, kept on the headset. A mount stays until it's taken off, so the next film goes back to the same wall. */
class ScreenPlace(context: Context) {
    private val prefs = context.getSharedPreferences("quest.screen", Context.MODE_PRIVATE)

    /** An index into TheaterGeometry.SIZE_DEGREES. Each place keeps its own; one never set takes the last chosen anywhere. */
    var size: Int
        get() = remembered("size", TheaterGeometry.DEFAULT_SIZE).coerceIn(0, TheaterGeometry.SIZE_DEGREES.size - 1)
        set(v) = remember("size", v.coerceIn(0, TheaterGeometry.SIZE_DEGREES.size - 1))

    /** TV Mode's size, an index into TvMode.INCHES. */
    var tvSize: Int = prefs.getInt("tvSize", TvMode.DEFAULT).coerceIn(0, TvMode.INCHES.lastIndex)
        set(v) { field = v.coerceIn(0, TvMode.INCHES.lastIndex); prefs.edit().putInt("tvSize", field).apply() }

    /** Near, Middle or Far, or the cinema's row: each place's own, kept where Settings keeps it (QuestPlaces.seatOf). */
    var seat: Int
        get() = QuestPlaces.seatOf(where.name) { k, d -> prefs.getInt(k, d) }.coerceIn(0, seatNames.lastIndex)
        set(v) = prefs.edit().apply { QuestPlaces.seatKeys(where.name).forEach { putInt(it, v.coerceIn(0, seatNames.lastIndex)) } }.apply()

    /** The seats here: the cinema's rows, or Near, Middle and Far. */
    val seatNames: List<String> get() = where.rows?.map { it.label } ?: TheaterGeometry.SEAT_NAMES

    /** How you sit (Recline.NAMES), the same in every place. Read fresh, as Settings sets it too. */
    var recline: Int
        get() = prefs.getInt("recline", Recline.START).coerceIn(0, Recline.NAMES.lastIndex)
        set(v) = prefs.edit().putInt("recline", v.coerceIn(0, Recline.NAMES.lastIndex)).apply()

    private fun remembered(what: String, otherwise: Int): Int = prefs.getInt(QuestPlaces.key(what, where.name), prefs.getInt(what, otherwise))

    /** For this place, and as the start for any place not yet set. */
    private fun remember(what: String, v: Int) = prefs.edit().putInt(QuestPlaces.key(what, where.name), v).putInt(what, v).apply()

    /** Where films play: your room, or a place round you. */
    var where: Place = Place.named(prefs.getString("place", null))
        set(v) { field = v; prefs.edit().putString("place", v.name).apply() }

    /** The kind of picture chosen for a title in the player's 3D menu. Null: worked out (StereoDetect). */
    fun formatFor(itemId: String): StereoDetect.Format? =
        prefs.getString("format.$itemId", null)?.let { n -> StereoDetect.Format.entries.firstOrNull { it.name == n } }

    fun setFormat(itemId: String, format: StereoDetect.Format?) {
        prefs.edit().apply { if (format == null) remove("format.$itemId") else putString("format.$itemId", format.name) }.apply()
    }

    /** How far the film's controls were carried from where they start, for hands and for a controller. Settings clears both (QuestPlaces.MOVED_KEYS). */
    fun moved(mode: HandReach.Mode): HandReach.Nudge = HandReach.Nudge.read(prefs.getString(movedKey(mode), null))

    fun setMoved(mode: HandReach.Mode, n: HandReach.Nudge) {
        prefs.edit().apply { if (n.isNone) remove(movedKey(mode)) else putString(movedKey(mode), n.saved()) }.apply()
    }

    /** On a wall ([wall] its id and ([x], [y]) on it), or pinned in the air ([wall] null, at [at] facing [yaw]). */
    data class Mount(val wall: String?, val x: Float, val y: Float, val at: Vector3 = Vector3(0f), val yaw: Float = 0f)

    var mount: Mount? = read()
        set(v) {
            field = v
            prefs.edit().apply {
                if (v == null) remove("mounted") else {
                    putBoolean("mounted", true); putString("wall", v.wall); putFloat("x", v.x); putFloat("y", v.y)
                    putFloat("ax", v.at.x); putFloat("ay", v.at.y); putFloat("az", v.at.z); putFloat("yaw", v.yaw)
                }
            }.apply()
        }

    /** The mount that holds in this place. */
    val mountHere: Mount? get() = mountIn(where, mount)

    private fun read(): Mount? = if (!prefs.getBoolean("mounted", false)) null else Mount(
        prefs.getString("wall", null), prefs.getFloat("x", 0f), prefs.getFloat("y", 0f),
        Vector3(prefs.getFloat("ax", 0f), prefs.getFloat("ay", 1.3f), prefs.getFloat("az", 2f)), prefs.getFloat("yaw", 0f),
    )

    companion object {
        /** How far ahead a screen pinned in the air goes. */
        const val PIN_DISTANCE_M = 2.5f

        /** A screen hung on your wall is your own room's: anywhere else it floats, whatever hangs at home. */
        fun mountIn(place: Place, mount: Mount?): Mount? = mount.takeIf { place == Place.ROOM }

        /** Where [mode]'s carried controls are kept. */
        fun movedKey(mode: HandReach.Mode): String = "moved.${mode.name}"

        fun pinnedPose(m: Mount): Pose = Pose(m.at, Quaternion.fromDirection(Vector3(sin(m.yaw), 0f, cos(m.yaw))))

        /** Screen Size's names, smallest first. */
        val SIZE_NAMES = listOf("Small", "Medium", "Large", "Very Large", "Cinema")
    }
}
