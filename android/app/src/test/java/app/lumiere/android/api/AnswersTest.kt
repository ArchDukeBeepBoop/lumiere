package app.lumiere.android.api

import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswersTest {
    /** regression: a wrong PIN route said "check the current password" when the Mac was simply out of reach. */
    @Test fun `regression - no answer, a refusal and an unreadable answer are told apart`() {
        assertEquals("Couldn't reach the Mac.", IOException("timeout").inWords())
        assertEquals("Couldn't reach the Mac.", UnknownHostException("mac.local").inWords())
        assertEquals("The server answered 500.", ServerError("The server answered 500.", 500).inWords())
        assertEquals("The Mac's answer couldn't be read.", JSONException("Unterminated object").inWords())
    }

    /** regression: a title without a match and a movie database that was away both read "The server answered 409." */
    @Test fun `regression - the Mac's own reason is what is said`() {
        assertEquals("This title has no match to refresh from.", refusal(409, "{\"Message\":\"this title has no match to refresh from\"}"))
        assertEquals("Try again later!", refusal(502, "{\"Message\":\"Try again later!\"}"))
        listOf("", "<html>", "{}", "{\"Message\":\"\"}").forEach { assertEquals("The server answered 500.", refusal(500, it)) }
        assertTrue("a sign-in that ended is said as before", refusal(401, "{\"Message\":\"no\"}").contains("signed out"))
    }

    /** regression: a search replaced by a newer one went on to say "nothing found" over it. */
    @Test fun `regression - work that was called off has not failed`() {
        assertThrows(CancellationException::class.java) { tryTo<Unit> { throw CancellationException() } }
        assertTrue(tryTo { throw IOException() }.isFailure)
        assertEquals(1, tryTo { 1 }.getOrNull())
    }
}

class ServerHeaderTest {
    /** regression: a device named with a curly apostrophe could not sign in, or crashed OkHttp. */
    @Test fun `regression - a header carries only what a header can`() {
        assertEquals("Sams Phone", headerSafe("Sam’s Phone"))
        assertEquals("My Phone", headerSafe("My \"Phone\"\n"))
        assertEquals("Android", headerSafe("テレビ"))
    }

    /** regression: pictures fetched from a movie database's own host were sent the server's token. */
    @Test fun `regression - only the server's own address is given the token`() {
        val server = Server("http://10.0.0.2:8096", "device", "secret")
        assertTrue(server.isOurs("http://10.0.0.2:8096/Items/1/Images/Primary".toHttpUrl()))
        assertFalse(server.isOurs("https://image.tmdb.org/t/p/w500/a.jpg".toHttpUrl()))
        assertFalse("another service on the same Mac", server.isOurs("http://10.0.0.2:9000/a.jpg".toHttpUrl()))
    }
}
