package app.lumiere.android

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedSettingsTest {
    private val prefs = Prefs(FakeStore())
    private val macSaysPlay = JSONObject().put("playsNext", true)

    /** Runs [Prefs.follow] until the Mac has been sent something, and gives what. */
    private fun sent(mac: JSONObject?, takes: (Int) -> Boolean = { true }, then: suspend () -> Unit = {}): JSONObject = runBlocking {
        withTimeout(5_000) {
            val taken = CompletableDeferred<JSONObject>()
            var tries = 0
            val following = async { prefs.follow({ mac }, { o -> takes(tries++).also { if (it) taken.complete(o) } }, settle = 1, retry = 5) }
            delay(20)
            then()
            taken.await().also { following.cancel() }
        }
    }

    @Test fun `regression - a change made while the Mac was away is not undone by its older copy`() {
        prefs.playsNext = false
        prefs.sharedUnsent = true
        assertFalse(sent(macSaysPlay).getBoolean("playsNext"))
        assertFalse(prefs.playsNext)
    }

    @Test fun `with nothing waiting the Mac's copy is taken, and a change here is sent`() {
        prefs.playsNext = false
        val told = sent(macSaysPlay) { assertTrue(prefs.playsNext); prefs.dialogueBoost = 6 }
        assertEquals(6, told.getInt("dialogueBoost"))
        assertFalse(prefs.sharedUnsent)
    }

    @Test fun `what the Mac did not take is sent again`() {
        prefs.sharedUnsent = true
        prefs.nightSound = true
        assertTrue(sent(null, takes = { it >= 2 }).getBoolean("nightSound"))
    }
}
