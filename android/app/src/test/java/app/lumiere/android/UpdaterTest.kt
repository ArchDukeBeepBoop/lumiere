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
        val (title, line) = Updater.describe(Updater.Status.Unreachable(why), "1.3", 400, now)
        assertEquals("Check Again", title)
        assertEquals(why, line)
    }

    @Test fun wordsFollowTheDownload() {
        val u = Updater.Available(500, "1.4")
        assertEquals("Update to 1.4", Updater.describe(Updater.Status.Ready(u), "1.3", 400, now).first)
        assertEquals("Downloading…", Updater.describe(Updater.Status.Fetching(u, null), "1.3", 400, now).first)
        assertEquals("Downloading… 42%", Updater.describe(Updater.Status.Fetching(u, 0.42f), "1.3", 400, now).first)
        assertEquals("Try 1.4 Again", Updater.describe(Updater.Status.Failed(u, "cut off"), "1.3", 400, now).first)
        assertTrue(Updater.describe(Updater.Status.Current(now - 5 * 60_000), "1.3", 400, now).second.endsWith("Checked 5 minutes ago."))
    }

    @Test fun `regression - a version is one a person can read, and two builds of one day are told apart`() {
        val utc = java.time.ZoneId.of("UTC")
        assertEquals("1.7.0, built 29 December 2026", Version.words("1.7.0", 522457, zone = utc))
        assertEquals("1.7.0, built 29 December 2026", Version.words("1.7.0", 522457, besides = 519468, zone = utc))
        assertEquals("1.7.0, built 29 December 2026 at 19:37", Version.words("1.7.0", 522457, besides = 522460, zone = utc))
        assertEquals("Built 29 December 2026", Version.said("", "2026-12-29T19:37:00Z", utc))
        assertEquals("Lumiere 1.7.0", Version.said("1.7.0", null, utc))
        assertEquals("", Version.said("", null, utc))
        assertTrue("called 1.362.1173 before", Regex("""\d+\.\d{1,2}\.\d{1,2}""").matches(BuildConfig.VERSION_NAME))
        val both = Updater.describe(Updater.Status.Ready(Updater.Available(402, "1.7.0")), "1.7.0", 400, now).second
        assertEquals("the same day and version, both with their times: $both", 2, Regex(" at \\d\\d:\\d\\d").findAll(both).count())
    }
}
