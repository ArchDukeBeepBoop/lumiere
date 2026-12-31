package app.lumiere.android.widget

import app.lumiere.android.FakeStore
import app.lumiere.android.Prefs
import app.lumiere.android.Sources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    @Test fun `it fills the size it is given`() {
        assertEquals(WidgetShape(false, 1), WidgetShape.of(150f, 150f))
        assertEquals(WidgetShape(false, 2), WidgetShape.of(330f, 150f))
        assertEquals(WidgetShape(false, 3), WidgetShape.of(700f, 150f))
        assertEquals("four by two is frames, as large as they go", WidgetShape(false, 2), WidgetShape.of(367f, 207f))
        assertEquals(WidgetShape(true, 3), WidgetShape.of(330f, 300f))
        assertEquals(WidgetShape(true, WidgetShape.MOST), WidgetShape.of(330f, 900f))
    }

    /** regression: with the Mac away, a title stayed on the home screen though its library had been made private. */
    @Test fun `regression - without an answer nothing known to be private stays`() {
        val prefs = Prefs(FakeStore())
        val shown = "widgetLibraries" to setOf("films", "shows")
        assertTrue(ResumeWidget.standsWithoutAnswer(FakeStore(shown, "macPrivate" to setOf("other")), prefs))
        assertFalse(ResumeWidget.standsWithoutAnswer(FakeStore(shown, "macPrivate" to setOf("shows")), prefs))
        assertFalse("which are private isn't known", ResumeWidget.standsWithoutAnswer(FakeStore(shown), prefs))
        prefs.privateFollowsMac = false
        prefs.privateLibraries = setOf("films")
        assertFalse(ResumeWidget.standsWithoutAnswer(FakeStore(shown, "macPrivate" to setOf("other")), prefs))
        assertTrue("LaunchedEffect(state.privateLibraries) { ResumeWidget.update(activity) }" in Sources.main("App.kt"))
    }

    @Test fun `a tap on the picture goes through the same door as one on the name`() {
        assertTrue("state.openFromOutside(id) { if (plays) Screen.Player(id, null) else Screen.Detail(id) }" in Sources.main("MainActivity.kt"))
    }
}
