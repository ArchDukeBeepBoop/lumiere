package app.lumiere.android.handoff

import app.lumiere.android.FakeMac
import app.lumiere.android.Sources
import app.lumiere.android.api.OtherDevice
import app.lumiere.android.api.Sent
import app.lumiere.android.api.answer
import app.lumiere.android.api.arrival
import app.lumiere.android.api.otherDevices
import app.lumiere.android.api.sendOn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffTest {
    private val tv = OtherDevice("t1", "Beam 4", "tv", true)

    @Test fun `it plays at once, but never over something else, and never a private title in the open`() {
        assertEquals(Welcome.Play, Welcome.of(isPrivate = false, roomOpen = false, busy = false))
        assertEquals(Welcome.AskFirst, Welcome.of(isPrivate = false, roomOpen = false, busy = true))
        for (busy in listOf(true, false)) assertEquals(Welcome.AskForRoom, Welcome.of(isPrivate = true, roomOpen = false, busy = busy))
        assertEquals(Welcome.Play, Welcome.of(isPrivate = true, roomOpen = true, busy = false))
        assertEquals(Welcome.AskFirst, Welcome.of(isPrivate = true, roomOpen = true, busy = true))
    }

    @Test fun `a private title is not named, in the question or the log`() {
        val code = Sources.main("handoff/Arrivals.kt")
        val asked = code.substringAfter("Welcome.AskForRoom -> state.question").substringBefore("\n            }")
        assertFalse("heading" in asked || "item.name" in asked)
        assertFalse(code.lines().any { "Diagnostics" in it && ("item" in it || "heading" in it) })
        assertTrue("one whose library isn't known counts as private", "item.libraryId == null || state.isPrivate(item.libraryId)" in code)
    }

    @Test fun `the sender is told what became of it`() {
        assertEquals("Playing on the TV", outcome(Sent(isOpen = true, taken = true), tv))
        assertTrue("Not taken" in outcome(Sent(isOpen = true, taken = false), tv))
        assertTrue("Open Lumiere on the TV" in outcome(Sent(isOpen = false, taken = false), tv))
        assertEquals("TV" to "Beam 4 · Open now", tv.called to tv.standing)
        val unknown = OtherDevice("x", "Beam 4", "", false)
        assertEquals("Beam 4" to "Lumiere isn't open there", unknown.called to unknown.standing)
    }

    @Test fun `what is sent is the second it is at, and what comes is answered`() = runBlocking {
        FakeMac { ask ->
            when {
                ask.startsWith("GET /Lumiere/Continue/Waiting") -> if ("seen=o1" in ask) "" else """{"Id":"o1","Item":"film","Position":61.5,"From":"Pixel","Kind":"phone"}"""
                ask.startsWith("GET /Lumiere/Continue") -> """{"Devices":[{"Id":"t1","Name":"Beam 4","Kind":"tv","Open":true}]}"""
                ask.startsWith("POST /Lumiere/Continue") -> """{"Open":true,"Taken":true}"""
                else -> ""
            }
        }.use { mac ->
            val to = mac.server.otherDevices().single()
            assertEquals(listOf("t1", "Beam 4", "tv", true), listOf(to.id, to.name, to.kind, to.isOpen))
            assertTrue(mac.server.sendOn(to, "film", 61.5).taken)
            assertTrue("\"Position\":61.5" in mac.asked.last() && "\"To\":\"t1\"" in mac.asked.last())
            val sent = mac.server.arrival("tv", null)!!
            assertEquals(listOf("film", 61.5, "phone"), listOf(sent.item, sent.position, sent.kind))
            assertEquals("nothing else has come", null, mac.server.arrival("tv", "o1"))
            mac.server.answer(sent, taken = false)
            assertTrue(mac.asked.last().startsWith("DELETE /Lumiere/Continue/o1?taken=0"))
        }
    }

    @Test fun `it is held here until it is taken there, and only that showing is left`() {
        val send = Sources.main("player/Menus.kt").substringAfter("fun Film.sendTo(").substringBefore("\n}")
        assertTrue("player.pause()" in send && "clock.now()" in send && "if (state.top === asked) leave()" in send)
        assertTrue("if (sent.taken) leave()" in Sources.main("handoff/HandOn.kt"))
        assertTrue("WhileSeen(server, signedIn, settings.goesOnHere)" in Sources.main("App.kt"))
    }
}
