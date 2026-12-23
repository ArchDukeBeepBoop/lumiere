package app.lumiere.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where things are typed, by the source: a keyboard can't be opened in a unit test. */
class TypingTest {
    /** On Android 15 and later the window no longer shrinks for the keyboard: the story and Save were behind it on Edit Details. */
    @Test fun `regression - what is typed stays above the keyboard`() {
        val shell = Sources.main("Shell.kt").substringAfter("fun Shell(").substringBefore("Column(")
        assertTrue(shell.contains("tv -> Modifier.systemBarsPadding().imePadding()"))
        assertTrue(shell.contains("else -> Modifier.navigationBarsPadding().imePadding()"))
        // Signing in comes before the shell, and safeDrawing counts the keyboard.
        assertTrue(Sources.main("ui/SignInScreen.kt").contains(".safeDrawingPadding()"))
        // Before Android 15 the window does shrink, if it is told to.
        assertTrue(Sources.file("main/AndroidManifest.xml").readText().contains("android:windowSoftInputMode=\"adjustResize\""))
    }

    /** The remote going down Edit Details opened the keyboard for each field on its way to Save, and could be stuck in the first. */
    @Test fun `regression - on a TV a field opens the keyboard with OK, and not as the remote passes`() {
        val field = Sources.main("ui/Field.kt")
        assertTrue(field.contains("if (tv) Framed(modifier)"))
        val frame = field.substringAfter("private fun Framed(")
        assertTrue(frame.contains(".focusRequester(frame).focusable("))
        assertTrue(frame.contains("key.keyCode in OK_KEYS"))
        val bare = Sources.kotlin("main").filter { it.readText().contains(Regex("""\b(Outlined|Basic)?TextField\(""")) }.map { it.name }.toSet()
        // The phone's search has a look of its own, and no TV shows it.
        assertEquals(setOf("Field.kt", "Ios.kt"), bare)
    }
}
