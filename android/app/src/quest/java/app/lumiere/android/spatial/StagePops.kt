package app.lumiere.android.spatial

import app.lumiere.android.R
import com.meta.spatial.core.Entity
import com.meta.spatial.core.Pose
import com.meta.spatial.core.Quaternion
import com.meta.spatial.core.Vector3
import com.meta.spatial.runtime.Scene
import com.meta.spatial.toolkit.Transform
import com.meta.spatial.toolkit.createPanelEntity

/**
 * What pops up over a film, each placed before you as it opens: the player's
 * menus just above the bar's right end (BarMenu), and Where to Watch a little
 * under your eyes (PlacePicker). Each goes when it closes.
 */
class StagePops(private val scene: Scene) {
    private var menu: Entity? = null
    private var picker: Entity? = null
    private var pause: Entity? = null

    fun tick() {
        // Where to Watch opened from a menu: the menu goes, or it floats in front of the picker's right side.
        if (PlacePicker.open && BarMenu.kind != null) BarMenu.kind = null
        if ((BarMenu.kind != null) != (menu != null)) menu = swap(menu, BarMenu.kind != null) { head, ahead ->
            R.id.lumiere_menu to Recline.at(head, ahead, TheaterStage.MENU_M,
                -(TheaterStage.BAR_BELOW_M - BarMenu.HEIGHT_M / 2 - 0.08f), FilmBar.WIDTH_M / 2 - BarMenu.WIDTH_M / 2)
        }
        // "You're watching" just above the film's bar, where the eye already is (PauseCard).
        if (PauseCard.shown != (pause != null)) pause = swap(pause, PauseCard.shown) { head, ahead ->
            R.id.lumiere_pause to Recline.at(head, ahead, TheaterStage.BAR_M,
                -(TheaterStage.BAR_BELOW_M - FilmBar.WIDTH_M / FilmBar.ASPECT / 2 - PauseCard.HEIGHT_M / 2 - 0.03f))
        }
        if (PlacePicker.open != (picker != null)) picker = swap(picker, PlacePicker.open) { head, ahead ->
            R.id.lumiere_places to Recline.at(head, ahead, TheaterStage.PICKER_M, -TheaterStage.PICKER_BELOW_M)
        }
    }

    private fun swap(old: Entity?, show: Boolean, where: (Vector3, Vector3) -> Pair<Int, Vector3>): Entity? {
        old?.let { runCatching { it.destroy() } }
        if (!show) return null
        val head = scene.getViewerPose()
        val (id, at) = where(head.t, level(head.forward()))
        return Entity.createPanelEntity(id, Transform(Pose(at, Quaternion.fromDirection((at - head.t).normalize()))))
    }
}
