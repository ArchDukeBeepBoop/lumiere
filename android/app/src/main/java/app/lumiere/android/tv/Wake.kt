package app.lumiere.android.tv

import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Wakes a sleeping Mac with a wake-on-LAN packet to the whole home network. The Mac has to allow it (System Settings ›
 * Energy › Wake for network access), and its address is learned while it is awake.
 */
object Wake {
    /** Remembers the Mac's address from the server, while it answers. */
    suspend fun learn(server: Server): String? = tryTo { server.json("Lumiere/Server").optString("WakeAddress").ifEmpty { null } }.getOrNull()

    suspend fun send(address: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val mac = address.split(':', '-').map { it.toInt(16).toByte() }
            require(mac.size == 6)
            val packet = ByteArray(6) { 0xFF.toByte() } + (0 until 16).flatMap { mac }.toByteArray()
            DatagramSocket().use { s ->
                s.broadcast = true
                for (port in listOf(9, 7)) s.send(DatagramPacket(packet, packet.size, InetAddress.getByName("255.255.255.255"), port))
            }
        }.isSuccess
    }
}
