package app.lumiere.android.spatial

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import app.lumiere.android.FakeStore
import app.lumiere.android.PrefNames
import app.lumiere.android.Prefs
import app.lumiere.android.Sources
import app.lumiere.android.ui.Look
import app.lumiere.android.ui.Night
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.RoomTheme
import app.lumiere.android.ui.TICK_SLOT_DP
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The theater's glass and what is written on it (Glass), from its numbers and the panels' own sources. */
class GlassTest {
    private val panels = listOf("FilmBar.kt", "BarMenu.kt", "PlacePicker.kt", "PauseCard.kt", "BarTime.kt", "Glass.kt")

    /** The glass as you see it with a white sky behind it, the hardest ground for light words: its top and its foot. */
    private fun overWhite(): List<Color> = listOf(Glass.top(Palette.canvas), Glass.foot(Palette.canvas)).map { over(it, Color.White) }

    private fun eachLook(check: (String) -> Unit) {
        try {
            for (room in listOf(false, true)) for (night in listOf(false, true)) {
                RoomTheme.isOn = room; Night.on = night
                check("room=$room night=$night")
            }
        } finally { RoomTheme.isOn = false; Night.on = false }
    }

    // Horizon OS asks 4.5:1 for words and 3:1 for marks; a panel here can't blur the room behind it, so the glass must carry it.
    @Test fun everyWordOnTheGlassReadsWithAWhiteSkyBehindIt() = eachLook { look ->
        for (ground in overWhite()) {
            for ((name, ink) in listOf("textPrimary" to Palette.textPrimary, "textSecondary" to Palette.textSecondary)) {
                val ratio = contrast(ink, ground)
                assertTrue("$name on the glass is $ratio:1 ($look)", ratio >= 4.5)
            }
            val mark = contrast(Palette.accent, ground)
            assertTrue("the accent's marks are $mark:1 ($look)", mark >= 3.0)
        }
    }

    @Test fun `every accent and background there is to choose marks the glass clearly`() {
        try {
            for (accent in PrefNames.ACCENTS.indices) for (ground in PrefNames.BACKGROUNDS.indices) {
                Look.by(Prefs(FakeStore("accent" to accent, "background" to ground)))
                overWhite().forEach { val mark = contrast(Palette.accent, it); assertTrue("accent $accent on background $ground is $mark:1", mark >= 3.0) }
            }
        } finally { Look.by(Prefs(FakeStore())) }
    }

    // Why the next two hold: on the same glass the muted grey and the evening's accent are under 4.5:1 as words.
    @Test fun theMutedGreyAndTheEveningAccentAreTooFaintForWordsOnGlass() {
        val foot = over(Glass.foot(Palette.canvas), Color.White)
        assertTrue(contrast(Palette.textMuted, foot) < 4.5)
        // The private room's; the others are chosen, so no words may count on any of them.
        try { RoomTheme.isOn = true; Night.on = true; assertTrue(contrast(Palette.accent, over(Glass.foot(Palette.canvas), Color.White)) < 4.5) } finally { RoomTheme.isOn = false; Night.on = false }
    }

    // Headings were in the muted grey, and Loading and the held time in the accent.
    @Test fun `regression - no small words on the theater's glass are in the muted grey or the accent`() {
        for (file in panels) {
            val text = Sources.quest(file)
            assertFalse("$file writes in the muted grey", text.contains("color = Palette.textMuted"))
            assertFalse("$file writes in the accent", Regex("""TextStyle\([^)]*color = Palette\.accent""").containsMatchIn(text) ||
                Regex("""color = if \([^)]*\) Palette\.accent""").containsMatchIn(text))
        }
    }

    // Where to Watch drew in colours of its own, so the private room's greys never reached it.
    @Test fun `regression - Where to Watch takes the theater's palette, not colours of its own`() {
        // A scrim on a photograph is fixed whatever the palette, as the Mac's onArtwork is.
        val allowed = mapOf("PlacePicker.kt" to setOf("private val SCRIM = Color(0xFF05060C)"))
        for (file in panels) {
            val literals = Sources.quest(file).lines().filter { it.contains("Color(0x") }.map { it.trim() }
                .filterNot { line -> allowed[file].orEmpty().any { line.contains(it) } }
            assertTrue("$file: $literals", literals.isEmpty())
        }
    }

    @Test fun everyPanelOverTheFilmIsTheSameGlass() {
        for (file in listOf("FilmBar.kt", "BarMenu.kt", "PlacePicker.kt", "PauseCard.kt")) {
            val text = Sources.quest(file)
            assertTrue("$file isn't on the glass", text.contains(".glass(Glass."))
            assertFalse("$file draws a ground of its own", text.contains("background(Palette.canvas.copy("))
        }
        // The panels that pop up ease in; the bar has its own fade.
        for (file in listOf("BarMenu.kt", "PlacePicker.kt", "PauseCard.kt")) assertTrue("$file blinks on", Sources.quest(file).contains(".arrive()"))
    }

    // An empty tick took no room: the chosen row's words stood a tick's width to the right of the rest.
    @Test fun `regression - a chosen row's words line up with the rows around it`() {
        val menu = Sources.quest("BarMenu.kt")
        assertFalse(menu.contains("""if (e.on) "✓" else """""))
        assertTrue(menu.contains("TickSlot(e.on, MenuLayout.TICK_DP)"))
        // The slot holds the 20 dp tick with room after it.
        assertTrue(MenuLayout.TICK_DP >= 20 + 8)
    }

    @Test fun cornersNestInTheirPanels() {
        assertEquals(Glass.PANEL_DP - MenuLayout.INSET_DP, MenuLayout.ROW_DP)
        // A wide gap never sharpens a corner to a point.
        assertEquals(8, Glass.inner(28, 40))
    }

    @Test fun theGlassIsLighterAtItsTopAsIfLitFromAbove() {
        val top = luminance(over(Glass.top(Palette.canvas), Color.Black))
        val foot = luminance(over(Glass.foot(Palette.canvas), Color.Black))
        assertTrue(top > foot)
        assertTrue(Glass.RIM_TOP > Glass.RIM_FOOT)
    }

    @Test fun contrastIsWcags() {
        assertEquals(21.0, contrast(Color.White, Color.Black), 0.01)
        assertEquals(1.0, contrast(Color.Gray, Color.Gray), 1e-9)
    }

    @Test fun theLightGathersUnderThePointerAndStaysOnTheControl() {
        assertEquals(Offset(30f, 10f), Pointed.glareAt(30f, 10f, 100f, 40f))
        assertEquals(Offset(0f, 40f), Pointed.glareAt(-5f, 50f, 100f, 40f))
        // Before the pointer has moved on it: its middle.
        assertEquals(Offset(50f, 20f), Pointed.glareAt(Float.NaN, Float.NaN, 100f, 40f))
    }
}

/** The lobby's own menus, read from their source as the theater's are. */
class LobbyMenuTest {
    // "✓  " against five spaces: in a proportional font the chosen place's name stood off the others' line.
    @Test fun `regression - the places in the More menu line up whichever is chosen`() {
        val bar = Sources.main("ui/QuestTabBar.kt")
        assertFalse(bar.contains(""""✓  " else "     """"))
        assertTrue(bar.contains("Modifier.width(TICK_SLOT_DP.dp)"))
        assertTrue(TICK_SLOT_DP >= 18 + 8)
    }
}

/** [c] laid over an opaque [under]. */
private fun over(c: Color, under: Color): Color = Color(
    c.red * c.alpha + under.red * (1 - c.alpha), c.green * c.alpha + under.green * (1 - c.alpha),
    c.blue * c.alpha + under.blue * (1 - c.alpha))

/** WCAG's relative luminance. */
private fun luminance(c: Color): Double {
    fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
}

/** WCAG's contrast ratio between two opaque colours, 1 to 21. */
private fun contrast(a: Color, b: Color): Double {
    val (hi, lo) = luminance(a).let { la -> luminance(b).let { lb -> maxOf(la, lb) to minOf(la, lb) } }
    return (hi + 0.05) / (lo + 0.05)
}
