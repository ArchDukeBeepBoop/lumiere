package app.lumiere.android.spatial

import app.lumiere.android.R
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.Scene
import com.meta.spatial.toolkit.Scale
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.createPanelEntity

/**
 * What opens over a film: the player's menus (BarMenu), a paused film's card (PauseCard) and Where to Watch
 * (PlacePicker). Each is made as it opens, laid out from the bar wherever that was carried ([layout]), or from your
 * eyes before there is a bar, and unmade as it closes.
 */
class StagePops(private val scene: Scene, private val layout: (HandReach.Spot) -> Pose?) {
    private class Pop(val panel: Int, val widthM: Float, val heightM: Float, val shown: () -> Boolean, val spot: (HandReach.Mode) -> HandReach.Spot) {
        var entity: Entity? = null
        var scale = 1f
    }

    private val pops = listOf(
        Pop(R.id.lumiere_menu, BarMenu.WIDTH_M, BarMenu.HEIGHT_M, { BarMenu.kind != null }, HandReach::menu),
        Pop(R.id.lumiere_pause, PauseCard.WIDTH_M, PauseCard.HEIGHT_M, { PauseCard.shown }, HandReach::pause),
        Pop(R.id.lumiere_places, PlacePicker.WIDTH_M, PlacePicker.HEIGHT_M, { PlacePicker.open }, HandReach::picker),
    )
    /** How you reached when the open ones were placed: hands put down or a controller picked up places them again. */
    private var placedFor = HandReach.now

    fun tick() {
        if (placedFor != HandReach.now) { placedFor = HandReach.now; pops.forEach(::unmake) }
        // Where to Watch takes the whole view: a menu would float in front of it.
        if (PlacePicker.open && BarMenu.kind != null) BarMenu.close()
        for (p in pops) {
            val shown = p.shown()
            if (shown == (p.entity != null)) continue
            if (shown) make(p) else unmake(p)
        }
    }

    fun open(): List<Entity> = pops.mapNotNull { it.entity }

    /** What's open, for the hand to take hold of: each with its size as seen. */
    fun parts(): List<Carry.Part> = pops.mapNotNull { p -> p.entity?.let { Carry.Part(it, p.widthM * p.scale, p.heightM * p.scale, Carry.Group.CONTROLS) } }

    private fun make(p: Pop) {
        val s = p.spot(HandReach.now)
        val pose = layout(s) ?: run {
            val head = scene.getViewerPose()
            val at = Recline.at(head.t, level(head.forward()), s.aheadM, s.upM, s.rightM)
            Pose(at, Quaternion.fromDirection((at - head.t).normalize()))
        }
        p.scale = s.scale
        p.entity = Entity.createPanelEntity(p.panel, Transform(pose), Scale(Vector3(s.scale)))
    }

    private fun unmake(p: Pop) {
        p.entity?.let { runCatching { it.destroy() } }
        p.entity = null
    }
}
