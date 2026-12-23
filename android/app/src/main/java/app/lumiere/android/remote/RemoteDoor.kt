package app.lumiere.android.remote

import app.lumiere.android.api.tryTo
import java.io.BufferedReader
import java.io.Closeable
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Where phones come in: each is let in by [pairing], and what it says after that is handed to [said]. Nothing is obeyed from
 * one that has not been let in. Shut, it hangs up on every phone.
 */
internal class RemoteDoor(
    private val scope: CoroutineScope, private val pairing: Pairing, private val name: String,
    private val joined: (phone: String) -> Unit, private val said: suspend (JSONObject) -> Unit,
) : Closeable {
    private val door = ServerSocket(0)
    private val calls = CopyOnWriteArraySet<Socket>()
    private val phones = CopyOnWriteArraySet<PrintWriter>()

    val port: Int get() = door.localPort
    val isEmpty: Boolean get() = phones.isEmpty()

    init {
        scope.launch {
            while (true) {
                val call = tryTo { door.accept() }.getOrNull() ?: break
                // Each holds a thread for as long as it lasts, out of those the whole app shares.
                if (calls.size >= MOST) { tryTo { call.close() }; continue }
                calls += call
                launch { tryTo { talk(call) } }
            }
        }
    }

    fun tell(state: TvState) {
        val line = state.json().toString()
        phones.forEach { it.println(line) }
    }

    /** Puts a code on the TV for a phone to send. */
    fun showCode() {
        val shown = pairing.show()
        scope.launch { delay(CODE_MS); pairing.hide(shown) }
    }

    /** Hangs up on every phone. Each may call again. */
    fun hangUp() = calls.forEach { tryTo { it.close() } }

    override fun close() {
        tryTo { door.close() }
        hangUp()
    }

    private suspend fun talk(call: Socket) = call.use {
        val out = PrintWriter(call.getOutputStream(), true)
        try {
            call.tcpNoDelay = true
            val lines = call.getInputStream().bufferedReader()
            call.soTimeout = SILENCE_MS
            val first = try { lines.next() ?: return } catch (_: SocketTimeoutException) {
                // A phone this TV has not met calls and says nothing: it needs a code to send.
                showCode()
                call.soTimeout = CODE_MS.toInt()
                lines.next()
                return
            }
            call.soTimeout = 0
            val answer = pairing.answer(JSONObject(first), name)
            answer.lines.forEach(out::println)
            val phone = answer.phone ?: return
            phones += out
            joined(phone)
            while (true) {
                val line = lines.next() ?: return
                tryTo { JSONObject(line) }.getOrNull()?.let { said(it) }
            }
        } finally {
            phones -= out
            calls -= call
        }
    }

    /** The next line. Null at the end, and where one is longer than anything a phone has to say. */
    private fun BufferedReader.next(): String? {
        val line = StringBuilder()
        while (line.length < LONGEST) when (val c = read()) {
            -1 -> return null
            '\n'.code -> return line.toString()
            else -> line.append(c.toChar())
        }
        return null
    }

    private companion object {
        const val MOST = 8
        const val LONGEST = 4_096
        const val SILENCE_MS = 1_500
        const val CODE_MS = 5 * 60_000L
    }
}
