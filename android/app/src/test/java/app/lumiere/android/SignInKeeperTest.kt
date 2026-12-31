package app.lumiere.android

import app.lumiere.android.api.SignIn
import app.lumiere.android.api.signInId
import app.lumiere.android.settings.lineOf
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInKeeperTest {
    private val prefs = FakeStore()
    private val month = 31L * 24 * 3_600_000
    private val old = signInId("token")

    /** regression: a token once sent to a picture server went on working for as long as the app was used. */
    @Test fun `regression - an old token is swapped for a new one, and ended the next time`() = runBlocking {
        FakeMac { """{"AccessToken":"new"}""" }.use { mac ->
            val keeper = SignInKeeper(prefs)
            assertEquals("new", keeper.freshen(mac.server, month))
            assertEquals("new", mac.server.token)
            assertEquals("kept before the old one goes", "new", prefs.getString("token", null))
            assertEquals(listOf("POST /Lumiere/Devices/Renew"), mac.asked)
            assertNull(keeper.freshen(mac.server, month + 1))
            assertEquals("DELETE /Lumiere/Devices/$old", mac.asked.last())
            assertNull("not again for a month", keeper.freshen(mac.server, month + 2))
            assertEquals(2, mac.asked.size)
        }
    }

    @Test fun `with no answer, or an older server, the token stays as it is`() = runBlocking {
        for (said in listOf(null, FakeMac.NONE)) FakeMac { said }.use { mac ->
            assertNull(SignInKeeper(prefs).freshen(mac.server, month))
            assertEquals("token", mac.server.token)
            assertNull(prefs.getString("token", null))
        }
    }

    @Test fun `an old token that couldn't be ended is tried again`() = runBlocking {
        FakeMac { """{"AccessToken":"new"}""" }.use { SignInKeeper(prefs).freshen(it.server, month) }
        FakeMac { null }.use { SignInKeeper(prefs).freshen(it.server, month) }
        FakeMac().use { SignInKeeper(prefs).freshen(it.server, month); assertEquals(listOf("DELETE /Lumiere/Devices/$old"), it.asked) }
    }

    /** regression: signing out forgot the token on the device and left it good on the server for 90 days. */
    @Test fun `regression - signing out ends it on the server too`() = runBlocking {
        FakeMac().use { SignInKeeper(prefs).end(it.server); assertEquals(listOf("DELETE /Lumiere/Devices/$old"), it.asked) }
        assertTrue(Sources.body(Sources.main("AppState.kt"), "fun signOut()").contains("keeper.end(mac)"))
    }

    @Test fun `a device is said in words, with what it runs`() {
        val now = Instant.parse("2026-12-23T12:00:00Z")
        fun line(seen: String?, here: Boolean = false) = lineOf(SignIn("1", "TV", "Lumiere Android", seen, here), now)
        assertEquals("This device, Lumiere ${Version.installed}", line("2026-12-23T11:00:00Z", here = true))
        assertEquals("Lumiere 1.7.0, built 22 December 2026, used today", lineOf(SignIn("1", "TV", "Lumiere Android", "2026-12-23T11:00:00Z", false, "1.7.0", "2026-12-22T12:00:00Z"), now))
        assertEquals("Version not known, used today", line("2026-12-23T11:00:00Z"))
        assertEquals("Version not known, used yesterday", line("2026-12-22T11:00:00Z"))
        assertEquals("Version not known, used 11 days ago", line("2026-12-12T11:00:00Z"))
        assertEquals("Version not known", line(null))
    }
}
