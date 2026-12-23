package app.lumiere.android.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lumiere.android.SavedSession
import app.lumiere.android.api.tryTo
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A TV found on the Wi-Fi. */
data class FoundTv(val name: String, val host: String, val port: Int)

/**
 * The phone's end of the remote: finds the TVs on the Wi-Fi, pairs once with the code the TV shows, then keeps one
 * connection open while the remote is in use. See [Remote] for what is said.
 */
object RemoteClient {
    enum class Status { Idle, Connecting, NeedsCode, Connected, Failed }

    val found = mutableStateListOf<FoundTv>()
    var status by mutableStateOf(Status.Idle)
        private set
    var tv by mutableStateOf<FoundTv?>(null)
        private set
    var state by mutableStateOf(TvState())
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** What is typed or pressed is sent in the order it was. */
    private val inOrder = Dispatchers.IO.limitedParallelism(1)

    private class Line(val socket: Socket, val out: PrintWriter)
    private var line: Line? = null
    private var talk: Job? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    /** "Play on TV", asked before there was a TV to ask: the message, and when it goes stale. */
    private var waiting: Pair<JSONObject, Long>? = null

    private fun kept(context: Context) = context.getSharedPreferences("lumiere.remote", Context.MODE_PRIVATE)

    /** The TV this phone last used, which it connects to by itself. */
    fun lastTv(context: Context): String? = kept(context).getString("last", null)

    fun discover(context: Context) {
        if (discovery != null) return
        val nsd = context.getSystemService(NsdManager::class.java)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) = resolve(context, nsd, info)
            override fun onServiceLost(info: NsdServiceInfo) { scope.launch(Dispatchers.Main) { found.removeAll { it.name == info.serviceName } } }
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { discovery = null }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }
        discovery = listener
        tryTo { nsd.discoverServices(Remote.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { discovery = null }
    }

    private fun resolve(context: Context, nsd: NsdManager, info: NsdServiceInfo, tries: Int = 10) {
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            @Suppress("DEPRECATION")
            override fun onServiceResolved(it: NsdServiceInfo) {
                // TVs alone: an older copy of Lumiere on a headset answers too.
                if (it.attributes["kind"]?.let { kind -> String(kind) } != "tv") return
                val tv = FoundTv(it.serviceName, it.host?.hostAddress ?: return, it.port)
                scope.launch(Dispatchers.Main) {
                    found.removeAll { other -> other.name == tv.name }
                    found += tv
                    if (status == Status.Idle && tv.name == lastTv(context)) connect(context, tv)
                }
            }

            override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                // Before Android 14 only one is looked up at a time, so a second TV waits its turn.
                if (error == NsdManager.FAILURE_ALREADY_ACTIVE && tries > 0) scope.launch { delay(500); resolve(context, nsd, info, tries - 1) }
            }
        })
    }

    /** The remote is out of sight: the TV is let go, and found again on the way back. Held, it would wake the phone every second of a film. */
    fun leave(context: Context) {
        hangUp()
        status = Status.Idle
        state = TvState()
        val listener = discovery ?: return
        discovery = null
        tryTo { context.getSystemService(NsdManager::class.java).stopServiceDiscovery(listener) }
    }

    /** Opens the connection. A phone that has not paired with [to] says nothing, and the TV shows it a code to send. */
    fun connect(context: Context, to: FoundTv) {
        tv = to
        problem = null
        state = TvState()
        open(context, to, kept(context).getString("token:${to.name}", null)?.let { Remote.hello(SavedSession(context).deviceId, it) })
    }

    /** Sends the code the TV shows. */
    fun pair(context: Context, code: String) {
        open(context, tv ?: return, Remote.pair(code, SavedSession(context).deviceId, Build.MODEL))
    }

    private fun open(context: Context, to: FoundTv, first: JSONObject?) {
        hangUp()
        status = Status.Connecting
        talk = scope.launch {
            tryTo {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(to.host, to.port), 4_000)
                    socket.tcpNoDelay = true
                    val out = PrintWriter(socket.getOutputStream(), true)
                    // On the main thread, where a TV chosen meanwhile has called this off.
                    withContext(Dispatchers.Main) {
                        line = Line(socket, out)
                        if (first == null) status = Status.NeedsCode
                    }
                    first?.let { out.println(it) }
                    val lines = socket.getInputStream().bufferedReader()
                    while (true) {
                        val said = JSONObject(lines.readLine() ?: break)
                        withContext(Dispatchers.Main) { receive(context, to, said) }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                line = null
                when (status) {
                    Status.Connected -> { status = Status.Failed; problem = "${to.name} closed the connection." }
                    Status.Connecting -> { status = Status.Failed; problem = "Couldn't reach ${to.name}." }
                    else -> Unit
                }
            }
        }
    }

    private fun receive(context: Context, to: FoundTv, said: JSONObject) {
        when (said.optString("t")) {
            "paired" -> kept(context).edit().putString("token:${to.name}", said.getString("token")).apply()
            "welcome" -> {
                status = Status.Connected
                kept(context).edit().putString("last", to.name).apply()
                waiting?.let { (message, until) -> if (System.currentTimeMillis() < until) send(message) }
                waiting = null
            }
            "refused" -> {
                // A TV that has forgotten this phone: it pairs again.
                kept(context).edit().remove("token:${to.name}").apply()
                problem = said.optString("why").ifEmpty { null }
                status = Status.NeedsCode
            }
            "state" -> state = TvState.from(said)
        }
    }

    /** Plays [itemId] on the TV, now or as soon as one is connected. */
    fun playOnTv(itemId: String, start: Double?) {
        val message = Remote.play(itemId, start)
        if (status == Status.Connected) send(message) else waiting = message to System.currentTimeMillis() + PATIENCE_MS
    }

    fun send(message: JSONObject) {
        val line = line?.takeIf { status == Status.Connected } ?: return
        scope.launch(inOrder) {
            line.out.println(message)
            // Written to nobody: hanging up ends the talk, which says so.
            if (line.out.checkError()) tryTo { line.socket.close() }
        }
    }

    private fun hangUp() {
        talk?.cancel()
        val old = line ?: return
        line = null
        scope.launch { tryTo { old.socket.close() } }
    }

    /** Long enough to find the TV and type its code. Later than that, the film would start on someone else. */
    private const val PATIENCE_MS = 5 * 60_000L
}
