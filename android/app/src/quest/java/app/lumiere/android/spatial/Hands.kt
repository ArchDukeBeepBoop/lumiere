package app.lumiere.android.spatial

import android.util.Log
import com.meta.spatial.core.Query
import com.meta.spatial.isdk.IsdkSystem
import com.meta.spatial.runtime.PointerEvent
import com.meta.spatial.runtime.PointerEventType
import com.meta.spatial.runtime.SemanticType
import com.meta.spatial.toolkit.Controller
import com.meta.spatial.toolkit.ControllerType
import com.meta.spatial.toolkit.Panel

/**
 * Which hands or controllers are in use, and what each press was, told in the log as "hands:". A fingertip on a panel
 * arrives as an ordinary pointer press. What a closed hand does is Carry's.
 */
object Hands {
    /** What is in use now, from the headset's own tracking. */
    fun sense(): HandReach.Mode? {
        var hands = false
        var controllers = false
        for (e in Query.where { has(Controller.id) }.eval()) {
            val c = e.getComponent<Controller>()
            if (!c.isActive) continue
            when (c.type) {
                ControllerType.HAND -> hands = true
                ControllerType.CONTROLLER -> controllers = true
                else -> {}
            }
        }
        return HandReach.mode(hands, controllers)
    }

    /** Each press and release told in the log: by what, and on which panel ([name] of its id). */
    fun watch(isdk: IsdkSystem, name: (Int) -> String) {
        isdk.registerObserver { e -> runCatching { tell(isdk, e, name) } }
    }

    private fun tell(isdk: IsdkSystem, e: PointerEvent, name: (Int) -> String) {
        val type = PointerEventType.entries.firstOrNull { it.id == e.type } ?: return
        if (type != PointerEventType.Select && type != PointerEventType.Unselect && type != PointerEventType.Cancel) return
        val kind = SemanticType.entries.firstOrNull { it.id == e.semanticType }?.name ?: "?"
        val how = runCatching { isdk.getInteractionEventSourceBehavior(e)?.name }.getOrNull() ?: "?"
        val hand = runCatching { isdk.getHandForPointerEvent(e)?.name }.getOrNull() ?: "controller"
        val on = runCatching { e.hitInfo.entity?.tryGetComponent<Panel>()?.panelRegistrationId }.getOrNull()?.let(name) ?: "nothing"
        Log.i("Lumiere", "hands: ${type.name.lowercase()} $kind by $hand ($how) on $on, ${HandReach.now.name.lowercase()}")
    }
}
