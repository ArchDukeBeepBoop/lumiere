package app.lumiere.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private val now = 1_000_000_000L

    @Test fun newerOnTheMacIsReady() {
        val s = Updater.decide(JSONObject("""{"VersionCode": 500, "VersionName": "1.4", "Sha256": "AB"}"""), 400, now)
        assertEquals(Updater.Status.Ready(Updater.Available(500, "1.4", "AB")), s)
    }

    @Test fun sameOrOlderIsCurrent() {
        assertEquals(Updater.Status.Current(now), Updater.decide(JSONObject("""{"VersionCode": 400}"""), 400, now))
        assertEquals(Updater.Status.Current(now), Updater.decide(JSONObject("""{"VersionCode": 300}"""), 400, now))
    }

    @Test fun aRefusedConnectionIsNeverUpToDate() {
        val why = Updater.unreachable(java.net.ConnectException("refused"))
        assertTrue(why.contains("Local Network"))
        val (title, line) = Updater.describe(Updater.Status.Unreachable(why), "1.3", now)
        assertEquals("Check Again", title)
        assertEquals(why, line)
    }

    @Test fun wordsFollowTheDownload() {
        val u = Updater.Available(500, "1.4")
        assertEquals("Update to 1.4", Updater.describe(Updater.Status.Ready(u), "1.3", now).first)
        assertEquals("Downloading…", Updater.describe(Updater.Status.Fetching(u, null), "1.3", now).first)
        assertEquals("Downloading… 42%", Updater.describe(Updater.Status.Fetching(u, 0.42f), "1.3", now).first)
        assertEquals("Try 1.4 Again", Updater.describe(Updater.Status.Failed(u, "cut off"), "1.3", now).first)
        assertTrue(Updater.describe(Updater.Status.Current(now - 5 * 60_000), "1.3", now).second.endsWith("Checked 5 minutes ago."))
    }
}
