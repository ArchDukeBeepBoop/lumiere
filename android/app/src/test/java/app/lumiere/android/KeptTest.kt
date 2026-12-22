package app.lumiere.android

import app.lumiere.android.ui.Kept
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptTest {
    /** regression: a request that timed out emptied Home's Recently Added and Watched Lately rows. */
    @Test fun `regression - no answer keeps what the row showed`() {
        assertEquals(listOf("a", "b"), Kept.orOld(null, listOf("a", "b")))
    }

    @Test fun `a real answer replaces it, an empty one included`() {
        assertEquals(emptyList<String>(), Kept.orOld(emptyList(), listOf("a", "b")))
        assertEquals(listOf("c"), Kept.orOld(listOf("c"), listOf("a")))
    }

    @Test fun `nothing before and no answer is empty`() {
        assertEquals(emptyList<String>(), Kept.orOld<String>(null, null))
    }
}

class EmptyWordsTest {
    /** regression: Favourites said "Nothing starred yet" when the Mac simply hadn't answered. */
    @Test fun `regression - a page the Mac didn't answer for doesn't claim to be empty`() {
        assertEquals(app.lumiere.android.ui.EmptyWords.UNANSWERED, app.lumiere.android.ui.EmptyWords.of(true, "Nothing starred yet."))
        assertEquals("Nothing starred yet.", app.lumiere.android.ui.EmptyWords.of(false, "Nothing starred yet."))
    }
}

/** Every list of titles the server suggests passes the one privacy rule (AppState.visible) where it is asked for. */
class PrivacyRuleTest {
    private val main = java.io.File("src/main/java").takeIf { it.exists() } ?: java.io.File("app/src/main/java")

    /** regression: More Like This at a film's end showed the private room's titles after a public film. */
    @Test fun `regression - suggestions and search results go through visible()`() {
        val asks = Regex("""server\.(similar|search)\(""")
        val leaks = main.walkTopDown().filter { it.extension == "kt" && !it.path.contains("/api/") }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line -> "${f.name}:${i + 1}".takeIf { asks.containsMatchIn(line) && !line.contains("visible(") } }
        }.toList()
        assertEquals("these ask the server for titles without AppState.visible()", emptyList<String>(), leaks)
    }
}
