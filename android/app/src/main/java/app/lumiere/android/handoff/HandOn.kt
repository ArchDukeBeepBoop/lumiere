package app.lumiere.android.handoff

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.AppState
import app.lumiere.android.api.OtherDevice
import app.lumiere.android.api.Sent
import app.lumiere.android.api.inWords
import app.lumiere.android.api.otherDevices
import app.lumiere.android.api.sendOn
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Notice
import kotlinx.coroutines.launch

/** "TV", "Phone" or "Headset", or its own name where its kind isn't known. */
internal val OtherDevice.called: String get() = when (kind) { "phone" -> "Phone"; "tv" -> "TV"; "headset" -> "Headset"; else -> name }

internal val OtherDevice.standing: String get() = listOfNotNull(name.takeIf { it != called }, if (isOpen) "Open now" else "Lumiere isn't open there").joinToString(" · ")

/** What is said once it has been sent, taken or not. */
internal fun outcome(sent: Sent, to: OtherDevice): String = theDevice(to.kind, to.name).let { there ->
    when {
        sent.taken -> "Playing on $there"
        sent.isOpen -> "Not taken on $there so far."
        else -> "Open Lumiere on $there within ten minutes, and it goes on from here."
    }
}

/** The film's way to another of your devices, at the second it is at. */
@Stable
internal class HandOn(private val state: AppState) {
    /** Where it could go. Empty until that is known, and nothing is offered then. */
    var devices by mutableStateOf<List<OtherDevice>>(emptyList())
        private set

    suspend fun find() { state.server?.let { server -> tryTo { server.otherDevices() }.onSuccess { devices = it } } }

    /** [item] at [position], held here meanwhile. [leave]: it goes on there, so it is over here. */
    fun send(to: OtherDevice, item: String, position: Double, leave: () -> Unit) {
        val server = state.server ?: return
        Notice.show("Sending to ${theDevice(to.kind, to.name)}…")
        state.scope.launch {
            tryTo { server.sendOn(to, item, position) }.onSuccess { sent -> if (sent.taken) leave(); Notice.show(outcome(sent, to)) }.onFailure { Notice.failed(it.inWords()) }
        }
    }
}
