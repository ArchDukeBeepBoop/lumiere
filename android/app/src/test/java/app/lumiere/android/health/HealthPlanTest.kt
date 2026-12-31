package app.lumiere.android.health

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthPlanTest {
    private fun report(vararg kinds: String) = parseHealth(JSONObject("""{"Issues":[${kinds.joinToString(",")}]}"""))
    private fun some(kind: String, count: Int, more: String = "") = """{"Kind":"$kind","Count":$count,"Samples":[]$more}"""

    @Test fun `the verdict is a sentence, and what has simply not aired is no fault`() {
        assertEquals("Nothing is wrong.", HealthPlan.verdict(report(some("MissingEpisodes", 40), some("IncompleteVideos", 0))))
        assertEquals("1 thing to look at first, 2 that Lumiere can mend.",
            HealthPlan.verdict(report(some("BackupUnusable", 1), some("MisfiledEpisodes", 9), some("EmptyCollections", 1))))
    }

    @Test fun `this room's count is the one told, and how it changed overnight`() {
        val one = report(some("IncompleteVideos", 30, ""","Here":4,"Since":1""")).single()
        assertEquals(4 to "3 new since yesterday", one.count to one.change)
        assertNull(report(some("IncompleteVideos", 4, ""","Here":null""")).single().change)
    }

    @Test fun `a repair is offered for what is here, each kind of repair once`() {
        val steps = HealthPlan.steps(report(some("MisfiledEpisodes", 2), some("EmptyCollections", 0)))
        assertEquals(listOf(Mend.MoveToSeasons to 2), steps)
    }

    @Test fun `regression - nothing says that private names were looked for`() {
        assertTrue(HealthPlan.well(report(some("PrivateNames", 0))).isEmpty())
    }

    @Test fun `a finding's title and what is wrong with it are apart`() {
        val dash = "\u2014"
        val one = report("""{"Kind":"MissingEpisodes","Count":1,"Samples":[{"ID":"a","Name":"Tides $dash 3 missing","Path":"","Why":"cut"},{"ID":"b","Name":"Harbour","Why":"cut"}]}""").single()
        assertEquals("Tides" to "3 missing", one.samples[0].title to one.samples[0].detail)
        assertEquals("Harbour" to "This file is cut short. The end is missing.", one.samples[1].title to one.samples[1].detail)
    }

    @Test fun `a kind from a newer Mac is shown under its own name`() {
        assertEquals("Odd covers", HealthKind.named("OddCovers").title)
    }

    /** The Mac's list is the one both are drawn from. Skipped where it isn't beside this one. */
    @Test fun `every kind the Mac knows is known here`() {
        val mac = listOf("../Lumiere", "../../Lumiere").map { File("$it/Sources/LumiereKit/Health/HealthKind.swift") }.firstOrNull { it.exists() } ?: return
        val theirs = Regex("""\.init\("(\w+)", """).findAll(mac.readText()).map { it.groupValues[1] }.toList()
        assertTrue(theirs.size > 15)
        assertEquals(emptyList<String>(), theirs - KINDS.map { it.id }.toSet())
    }
}
