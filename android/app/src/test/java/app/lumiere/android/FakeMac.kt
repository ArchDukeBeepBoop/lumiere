package app.lumiere.android

import app.lumiere.android.api.Server
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/** A server on this machine that answers as it is told to: with an error where [answer] gives null, and with a 404 for [NONE]. For what talks to the Mac. */
class FakeMac(private val answer: (request: String) -> String? = { "{}" }) : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val server = Server("http://127.0.0.1:${socket.localPort}", "device", "token")
    /** Everything asked, as "POST /Sessions/Playing {"ItemId":…}". */
    val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    init {
        thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use(::serve) } }
    }

    private fun serve(call: Socket) {
        val lines = BufferedReader(InputStreamReader(call.getInputStream()))
        val request = lines.readLine()?.substringBeforeLast(' ') ?: return
        val headers = generateSequence { lines.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        val length = headers.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
        val body = String(CharArray(length) { lines.read().toChar() })
        val said = answer(request)
        asked += "$request $body".trim()
        val bytes = said.orEmpty().toByteArray()
        val status = when (said) { null -> "500 No"; NONE -> "404 None"; else -> "200 OK" }
        call.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
    }

    override fun close() = socket.close()

    companion object { const val NONE = "none" }
}
