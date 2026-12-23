package app.lumiere.android.remote

import app.lumiere.android.FakeStore
import java.io.BufferedReader
import java.io.IOException
import java.io.PrintWriter
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    private val pairing = Pairing(FakeStore())
    private fun send(o: JSONObject, now: Long = 0) = pairing.answer(o, "TV", now)
    private fun Pairing.Answer.why() = lines.single().optString("why")

    @Test fun `the code on the TV lets a phone in, and its token does from then on`() {
        val first = send(Remote.pair(pairing.show(), "phone-1", "Galaxy"))
        assertEquals("Galaxy", first.phone)
        assertEquals(listOf("paired", "welcome"), first.lines.map { it.getString("t") })
        assertNull("the code is used up", pairing.code)
        val token = first.lines[0].getString("token")
        assertEquals("Galaxy", send(Remote.hello("phone-1", token)).phone)
        assertNull(send(Remote.hello("phone-1", "guess")).phone)
        assertNull(send(Remote.hello("phone-2", token)).phone)
        assertNull("nothing before pairing", send(Remote.key("ok")).phone)
        pairing.forget()
        assertNull("forgotten in Settings", send(Remote.hello("phone-1", token)).phone)
    }

    /** regression: names are kept beside the keys, so a paired phone's name let in whoever gave its id with ".name" after it. */
    @Test fun `regression - a phone's name is no key`() {
        assertEquals("Galaxy", send(Remote.pair(pairing.show(), "phone-1", "Galaxy")).phone)
        assertNull(send(Remote.hello("phone-1.name", "Galaxy")).phone)
        assertNull("nor may one pair as it", send(Remote.pair(pairing.show(), "phone-1.name", "0")).phone)
    }

    /** regression: a wrong code cost nothing, so anything on the Wi-Fi could try all ten thousand in seconds and hold the TV. */
    @Test fun `regression - guessing the code is made to wait`() {
        val right = pairing.show()
        val wrong = if (right == "0000") "0001" else "0000"
        repeat(Pairing.TRIES) { assertNull(send(Remote.pair(wrong, "thief", "Thief")).phone) }
        assertNull("off the screen", pairing.code)
        val fresh = pairing.show()
        assertNull("even the right one, for a minute", send(Remote.pair(fresh, "thief", "Thief"), now = Pairing.REST_MS - 1).phone)
        assertNotNull(send(Remote.pair(fresh, "phone-1", "Galaxy"), now = Pairing.REST_MS).phone)
    }

    @Test fun `a code that has run out is replaced by a new one`() {
        assertNull(pairing.code)
        assertTrue(send(Remote.pair("1234", "phone-1", "Galaxy")).why().contains("new one"))
        assertNotNull(pairing.code)
        val shown = pairing.code!!
        pairing.hide("not that one")
        assertEquals(shown, pairing.code)
        pairing.hide(shown)
        assertNull(pairing.code)
    }
}

class RemoteDoorTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pairing = Pairing(FakeStore())
    private val said = LinkedBlockingQueue<String>()
    private val joined = LinkedBlockingQueue<String>()
    private val door = RemoteDoor(scope, pairing, "TV", { joined += it }) { said += it.optString("key") }

    @After fun close() { door.close(); scope.cancel() }

    private inner class Phone {
        val socket = Socket(InetAddress.getLoopbackAddress(), door.port).apply { soTimeout = 5_000 }
        val out = PrintWriter(socket.getOutputStream(), true)
        val lines: BufferedReader = socket.getInputStream().bufferedReader()
        fun send(o: JSONObject) = out.println(o)
        fun pair() = apply {
            send(Remote.pair(pairing.show(), "phone", "Galaxy"))
            assertEquals(listOf("paired", "welcome"), List(2) { JSONObject(lines.readLine()).getString("t") })
            assertEquals("Galaxy", joined.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test fun `a phone let in is obeyed, and told what the TV is doing`() {
        val phone = Phone().pair()
        phone.send(Remote.key("ok"))
        phone.out.println("not JSON")
        phone.send(Remote.key("back"))
        assertEquals(listOf("ok", "back"), List(2) { said.poll(5, TimeUnit.SECONDS) })
        door.tell(TvState(itemId = "film", title = "A Film", position = 12.0))
        assertEquals(TvState(itemId = "film", title = "A Film", position = 12.0), TvState.from(JSONObject(phone.lines.readLine())))
    }

    @Test fun `one that has not paired is refused and hung up on`() {
        val phone = Phone()
        phone.send(Remote.key("ok"))
        assertEquals("refused", JSONObject(phone.lines.readLine()).getString("t"))
        assertNull(phone.lines.readLine())
        assertTrue(said.isEmpty())
    }

    @Test fun `one that says nothing is shown a code to send`() {
        val phone = Phone()
        val until = System.currentTimeMillis() + 5_000
        while (pairing.code == null && System.currentTimeMillis() < until) Thread.sleep(20)
        assertNotNull(pairing.code)
        phone.socket.close()
    }

    /** Whether the TV has hung up on [phone]. A wait with no answer is not that. */
    private fun hungUpOn(phone: Phone) = try { phone.lines.readLine() == null } catch (_: SocketTimeoutException) { false } catch (_: IOException) { true }

    @Test fun `one that goes on without end is hung up on`() {
        val phone = Phone().pair()
        phone.out.print("x".repeat(100_000))
        phone.out.flush()
        assertTrue(hungUpOn(phone))
        Phone().pair()
    }

    @Test fun `only so many are let call at once`() {
        val held = List(8) { Phone().pair() }
        assertTrue("one more", hungUpOn(Phone()))
        held.first().socket.close()
        val until = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < until) if (runCatching { Phone().pair() }.isSuccess) return
        error("a place that was left is not given again")
    }

    /** regression: with Phone as Remote turned off, or its phones forgotten, a phone already connected went on steering the TV. */
    @Test fun `regression - shut, the door hangs up on the phones already in`() {
        val phone = Phone().pair()
        door.hangUp()
        assertNull("forgotten", phone.lines.readLine())
        val again = Phone().pair()
        door.close()
        assertNull("turned off", again.lines.readLine())
        Thread.sleep(50)
        assertTrue(door.isEmpty)
        assertFalse(said.contains("ok"))
        assertNotEquals(0, door.port)
    }
}
