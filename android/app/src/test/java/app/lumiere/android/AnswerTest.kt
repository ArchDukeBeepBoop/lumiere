package app.lumiere.android

import app.lumiere.android.ui.Answer
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerTest {
    private var comes: () -> List<String> = { listOf("a", "b") }
    private val answer = Answer { comes() }
    private fun ask() = runBlocking { answer.ask() }

    @Test fun `regression - no answer keeps what the row showed`() {
        ask()
        comes = { throw IOException("timeout") }
        ask()
        assertEquals(listOf("a", "b"), answer.value)
        assertNull("what is shown is not a problem", answer.problem)
    }

    @Test fun `a real answer replaces it, an empty one included`() {
        ask()
        comes = { emptyList() }
        ask()
        assertEquals(emptyList<String>(), answer.value)
    }

    @Test fun `regression - a page the Mac didn't answer for doesn't claim to be empty`() {
        comes = { throw IOException("timeout") }
        ask()
        assertNull(answer.value)
        assertNotNull(answer.problem)
        answer.again()
        assertNull("asking again takes the words away", answer.problem)
    }
}

/** What the server suggests is asked for by whoever shows it, so each has to leave out what the room hides. */
class PrivacyRuleTest {
    @Test fun `regression - suggestions and search results leave out private titles`() {
        val asks = Regex("""server\.(similar|search)\(""")
        val leaks = Sources.kotlin("main").filter { "/api/" !in it.path }.flatMap { file ->
            file.readLines().filter { asks.containsMatchIn(it) && listOf("visible(", "wanted(", "enough(").none { rule -> rule in it } }.map { "${file.name}: ${it.trim()}" }
        }
        assertEquals(emptyList<String>(), leaks)
    }
}
