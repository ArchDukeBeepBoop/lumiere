package app.lumiere.android

import app.lumiere.android.api.parseItem
import app.lumiere.android.api.parseItems
import app.lumiere.android.api.parseSegments
import app.lumiere.android.ui.normalise
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingTest {
    @Test fun episodeFromTheServerShape() {
        val body = """{"Items":[{"Id":"abc","Name":"The Long Tide","Type":"Episode","SeriesName":"Harbour",
            "SeriesId":"s1","IndexNumber":1,"ParentIndexNumber":1,"RunTimeTicks":14632739999,
            "UserData":{"PlaybackPositionTicks":7316369999,"Played":false},
            "ImageTags":{"Primary":"t1"},"MediaSources":[{"Id":"abc","MediaStreams":[
              {"Index":2,"Type":"Subtitle","Language":"eng","IsExternal":true,"Codec":"subrip"}]}]}]}"""
        val item = parseItems(body).single()
        assertEquals("S1 · E1", item.episodeLabel)
        assertEquals(0.5f, item.progress!!, 0.01f)
        assertEquals("abc", item.mediaSourceId)
        assertTrue(item.streams.single().isExternal)
    }

    @Test fun latestIsABareArray() {
        assertEquals(2, parseItems("""[{"Id":"a","Name":"A","Type":"Movie"},{"Id":"b","Name":"B","Type":"Series"}]""").size)
    }

    @Test fun unstartedHasNoProgress() {
        assertNull(parseItems("""[{"Id":"a","Name":"A","Type":"Movie","RunTimeTicks":100}]""").single().progress)
    }

    @Test fun segmentsInSeconds() {
        val s = parseSegments("""{"Items":[{"Type":"Intro","StartTicks":0,"EndTicks":900000000}]}""").single()
        assertEquals(90.0, s.endSeconds, 0.0)
    }

    @Test fun addressesGetTheirSchemeAndPort() {
        assertEquals("http://192.168.60.5:8098", normalise("192.168.60.5"))
        assertEquals("http://mac.local:9000", normalise("http://mac.local:9000/"))
    }

    /** regression: the Mac keeps a place for a title seen to its last second, and Resume played that second and went on to the next. */
    @Test fun `regression - a title seen to its end has nothing to resume`() {
        fun left(at: Long, played: Boolean) = parseItem(JSONObject("""{"Id":"e","Name":"E","Type":"Episode","RunTimeTicks":1000,"UserData":{"PlaybackPositionTicks":$at,"Played":$played}}"""))
        for (played in listOf(true, false)) {
            assertEquals(0L, left(999, played).positionTicks)
            assertTrue("whatever its flag says", left(999, played).played)
        }
        assertEquals("ten minutes from the end of a long film is a place", 920L, left(920, false).positionTicks)
        assertFalse(left(920, false).played)
        assertEquals("no length known", 999L, parseItem(JSONObject("""{"Id":"e","Name":"E","Type":"Episode","UserData":{"PlaybackPositionTicks":999}}""")).positionTicks)
    }

    /** regression: 18 shows seen episode by episode had no tick and offered "Mark as Watched"; 2 with a new episode kept their tick. */
    @Test fun `regression - a show has been watched when nothing in it is left to see`() {
        fun title(type: String, flag: Boolean, left: Int?) =
            parseItem(JSONObject().put("Id", "t").put("Name", "T").put("Type", type).put("UserData", JSONObject().put("Played", flag).apply { left?.let { put("UnplayedItemCount", it) } })).played
        for (type in listOf("Series", "Season", "BoxSet")) {
            assertTrue(type, title(type, flag = false, left = 0))
            assertFalse(type, title(type, flag = true, left = 1))
            assertTrue("no count: its own flag", title(type, flag = true, left = null))
        }
        assertFalse("a folder's count leaves out the folders in it", title("Folder", flag = false, left = 0))
        assertFalse(title("Folder", flag = true, left = 2))
        assertTrue(title("Movie", flag = true, left = null))
    }
}
