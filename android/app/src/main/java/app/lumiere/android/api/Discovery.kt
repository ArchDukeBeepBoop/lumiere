package app.lumiere.android.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class FoundServer(val name: String, val address: String, val id: String)

/**
 * Finds servers on the home network the way Jellyfin does: "who is JellyfinServer?" is broadcast on UDP 7359, and each
 * answers with its address. Lumiere's does while "Share on my home network" is on.
 */
object Discovery {
    suspend fun find(context: Context): List<FoundServer> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("lumiere-discovery").apply { setReferenceCounted(false); acquire() }
        val found = linkedMapOf<String, FoundServer>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 400
                val ask = "who is JellyfinServer?".toByteArray()
                socket.send(DatagramPacket(ask, ask.size, InetAddress.getByName("255.255.255.255"), 7359))
                val deadline = System.currentTimeMillis() + 2_500
                val buffer = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    runCatching {
                        val o = JSONObject(String(packet.data, 0, packet.length))
                        val server = FoundServer(o.optString("Name"), o.optString("Address"), o.optString("Id"))
                        if (server.address.isNotEmpty()) found[server.id + server.address] = server
                    }
                }
            }
        } catch (_: Exception) {
            // No network, or broadcasts blocked. The address can still be typed.
        } finally {
            lock.release()
        }
        found.values.toList().ifEmpty { scan(context) }
    }

    /**
     * For when nothing answers the broadcast, as behind a VPN or a router that drops it: each address of the Wi-Fi's own
     * network is asked on Lumiere's port. Over the Wi-Fi itself, so that a VPN doesn't carry the questions away.
     */
    private suspend fun scan(context: Context): List<FoundServer> = withContext(Dispatchers.IO) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val wifi = connectivity.allNetworks.firstOrNull { n ->
            connectivity.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                connectivity.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        } ?: return@withContext emptyList()
        val own = connectivity.getLinkProperties(wifi)?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address }?.address?.address ?: return@withContext emptyList()
        val client = OkHttpClient.Builder()
            .socketFactory(wifi.socketFactory)
            .connectTimeout(700, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .build()
        val hosts = hostsAround(own)
        val found = ConcurrentLinkedQueue<FoundServer>()
        coroutineScope {
            hosts.chunked(64).forEach { batch ->
                batch.map { host ->
                    async {
                        val address = "http://$host:8098"
                        runCatching {
                            client.newCall(Request.Builder().url("$address/System/Info/Public").build())
                                .execute().use { r ->
                                    if (r.isSuccessful) {
                                        val o = JSONObject(r.body!!.string())
                                        found += FoundServer(o.optString("ServerName", "Lumiere"), address, o.optString("Id"))
                                    }
                                }
                        }
                    }
                }.forEach { it.await() }
                if (found.isNotEmpty()) return@coroutineScope
            }
        }
        found.distinctBy { it.id }
    }

    /** Every other address in the phone's /24, which is a home network's usual size. */
    fun hostsAround(own: ByteArray): List<String> {
        val base = own.take(3).joinToString(".") { (it.toInt() and 0xff).toString() }
        val mine = own[3].toInt() and 0xff
        return (1..254).filter { it != mine }.map { "$base.$it" }
    }
}
