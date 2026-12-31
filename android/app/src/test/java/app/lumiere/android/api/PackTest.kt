package app.lumiere.android.api

import app.lumiere.android.FakeMac
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackTest {
    @Test fun `a trip is asked for from the room that is open`() = runBlocking {
        FakeMac { """{"Items":[{"Id":"a","Name":"Film","Type":"Movie","LumiereSize":700}]}""" }.use { mac ->
            val got = mac.server.pack(240, 5_000, listOf("watching"), listOf("av1"), setOf("x"), listOf("y"), private = false)
            assertEquals(listOf("a" to 700L), got.map { it.item.id to it.bytes })
            mac.server.pack(240, 5_000, listOf("new"), emptyList(), emptySet(), emptyList(), private = true)
            assertTrue(mac.asked[0], mac.asked[0].startsWith("POST /Lumiere/Pack {"))
            for (part in listOf("\"Minutes\":240", "\"Bytes\":5000", "\"From\":[\"watching\"]", "\"Skip\":[\"av1\"]", "\"Except\":[\"x\"]", "\"Have\":[\"y\"]")) assertTrue(part, part in mac.asked[0])
            assertTrue(mac.asked[1], mac.asked[1].startsWith("POST /Lumiere/Pack?Room=private"))
        }
    }
}
