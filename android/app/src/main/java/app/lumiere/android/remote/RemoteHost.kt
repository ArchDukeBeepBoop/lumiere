package app.lumiere.android.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.Tint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The TV's end of the phone remote (see [Remote] for what is said). It is offered on the home Wi-Fi while Settings allows it.
 * What it controls is handed in: [actions] by the app, [player] by a film while one is open, [typing] by Search.
 */
object RemoteHost {
    /** What the TV does for a phone. */
    class Actions(
        val key: (String) -> Unit,
        val play: (itemId: String, start: Double?) -> Unit,
    )

    /** A film's part. */
    class PlayerHooks(
        val seek: (Double) -> Unit,
        val skip: (Int) -> Unit,
        val audio: (Int) -> Unit,
        val subtitle: (Int) -> Unit,
        val state: () -> TvState,
    )

    var actions: Actions? = null
    var player: PlayerHooks? = null
        set(v) { field = v; pushState() }
    /** Search's field: what the phone types replaces it. */
    var typing: ((String) -> Unit)? = null
        set(v) { field = v; pushState() }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inOrder = Dispatchers.IO.limitedParallelism(1)
    private var open: Job? = null
    @Volatile private var door: RemoteDoor? = null
    private var pairing by mutableStateOf<Pairing?>(null)

    /** The code on screen for a phone to send. */
    val code: String? get() = pairing?.code

    /** Lets phones in, until [stop]. */
    fun start(context: Context, name: String) {
        if (open?.isActive == true) return
        val app = context.applicationContext
        val before = open
        open = scope.launch {
            before?.cancelAndJoin()
            val known = Pairing(app.getSharedPreferences("lumiere.remote.host", Context.MODE_PRIVATE))
            // Without a network there is nowhere to listen, and this TV is not offered.
            val door = tryTo { RemoteDoor(this, known, name, ::greet) { said -> withContext(Dispatchers.Main) { obey(said) } } }.getOrElse { return@launch }
            door.use {
                this@RemoteHost.door = door
                pairing = known
                val listing = offer(app, name, door.port)
                try {
                    while (true) { delay(1_000); if (player != null) pushState() }
                } finally {
                    withdraw(app, listing)
                    this@RemoteHost.door = null
                    pairing = null
                }
            }
        }
    }

    /** Hangs up on every phone and lets none in. */
    fun stop() { open?.cancel() }

    /** Shows a code now, for a phone about to pair. */
    fun pairNow() { door?.showCode() }

    /** Every phone forgotten, those connected too: each has to pair again. */
    fun forgetAll() {
        pairing?.forget()
        scope.launch { door?.hangUp() }
    }

    private fun offer(context: Context, name: String, port: Int): NsdManager.RegistrationListener {
        val info = NsdServiceInfo().apply {
            serviceName = name; serviceType = Remote.SERVICE_TYPE; this.port = port
            // Marked as a TV's: a phone lists only these.
            setAttribute("kind", "tv")
        }
        val listing = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        tryTo { context.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, listing) }
        return listing
    }

    private fun withdraw(context: Context, listing: NsdManager.RegistrationListener) {
        tryTo { context.getSystemService(NsdManager::class.java).unregisterService(listing) }
    }

    private fun greet(phone: String) {
        Notice.show(phone, "Connected as a remote", Icons.Default.PhoneIphone, Tint.blue)
        pushState()
    }

    private fun obey(said: JSONObject) {
        when (said.optString("t")) {
            "key" -> said.optString("key").takeIf { it in Remote.KEYS }?.let { actions?.key?.invoke(it) }
            "text" -> typing?.invoke(said.optString("text").take(80))
            "seek" -> player?.seek?.invoke(said.optDouble("seconds", 0.0))
            "skip" -> player?.skip?.invoke(said.optInt("by"))
            "audio" -> player?.audio?.invoke(said.optInt("index"))
            "subtitle" -> player?.subtitle?.invoke(said.optInt("index", -1))
            "play" -> said.optString("item").takeIf { it.isNotEmpty() }?.let { id ->
                actions?.play?.invoke(id, if (said.has("start")) said.optDouble("start") else null)
            }
        }
        pushState()
    }

    /** What the TV is doing, told to every phone: on every change, and each second while a film is open. */
    fun pushState() {
        val door = door?.takeUnless { it.isEmpty } ?: return
        // One after another, so that an older state never lands on a newer one.
        scope.launch(inOrder) {
            // The player answers on the main thread alone. Asked from another, every phone was told that nothing plays.
            door.tell(withContext(Dispatchers.Main) { (player?.state?.invoke() ?: TvState()).copy(typing = typing != null) })
        }
    }
}
