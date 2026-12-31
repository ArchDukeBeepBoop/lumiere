package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.ui.CardShine
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a TV's remote is, and what marks it. */
class RemotePlaceTest {
    private val shell = Sources.main("Shell.kt").substringAfter("private fun KeepsRemote(").substringBefore("\n}\n")

    /** regression: the light that passes across a chosen poster never left it, and its lower half stayed hazy. */
    @Test fun `regression - the light on a chosen card is gone once it is through`() {
        for ((width, height) in listOf(125f to 187f, 160f to 90f, 104f to 104f)) {
            val corners = listOf(0f to 0f, width to 0f, 0f to height, width to height)
            fun shares(part: Float): List<Float> {
                val (from, to) = CardShine.band(part, width, height)
                val way = to - from
                return corners.map { (x, y) -> ((x - from.x) * way.x + (y - from.y) * way.y) / way.getDistanceSquared() }
            }
            assertTrue("before it starts", shares(0f).all { it >= 0.999f })
            assertTrue("once it is through", shares(1f).all { it <= 0.001f })
            assertTrue("in between it is on the card", shares(0.5f).let { it.min() < 0.5f && it.max() > 0.5f })
        }
    }

    /** regression: Android's own mark for a chosen thing, a white haze, lay over every chosen poster and in a box round each portrait. */
    @Test fun `regression - a chosen picture has no haze over it`() {
        val card = Sources.main("ui/FocusCard.kt")
        assertTrue(card.contains("val mark = if (tv) null else LocalIndication.current"))
        assertFalse(card.contains("clickable(onClick = onClick)"))
        val plain = Sources.kotlin("main").filter { it.path.contains("/tv/") }.flatMap { file -> Regex("""\.clickable(\(onClick| \{)""").findAll(file.readText()).map { file.name } }
        assertEquals("a TV's pages mark what is chosen themselves", emptyList<String>(), plain)
    }

    /** regression: a page whose titles came late, a person's for one, was left with the remote on nothing. */
    @Test fun `regression - a page still waiting for the Mac gets the remote when there is something to be on`() {
        // Never to the song's bar, which is there before the page is.
        assertTrue(shell.contains("while (!held() && !SongBar.passedOver { focus.moveFocus(FocusDirection.Down) }) delay("))
    }

    /** regression: a cast member's page opened with the remote on nothing. The row it had been on went whole, of which Compose tells nobody. */
    @Test fun `regression - a page is asked whether it has the remote, once the one before it has gone`() {
        val gone = shell.indexOf("snapshotFlow { places.showing }.first { it == 1 }")
        assertTrue(gone in 0 until shell.indexOf("fun held() = onTabs() || places[name]?.held == true"))
        assertFalse("Compose's word for it isn't enough", shell.contains("if (state.hasRemote"))
        assertTrue(Sources.main("ui/TvHome.kt").contains("if (place.held) return@LaunchedEffect"))
    }

    /** regression: back from a cast member's page the remote was on the first of the cast, by which the row had been come into. */
    @Test fun `regression - a row gives the remote to the card that asks for it`() {
        val entered = Sources.main("ui/Steer.kt").substringAfter("fun Modifier.entered(").substringBefore("\n}\n")
        val asked = entered.indexOf("way == FocusDirection.Enter -> FocusRequester.Default")
        assertTrue(asked in 0 until entered.indexOf("row.restoreFocusedChild()"))
    }

    /** regression: choosing a letter in a library closed the app. Compose's focusRestorer lets go twice of a row that has left the page. */
    @Test fun `regression - a row that goes from the page doesn't take the app with it`() {
        val users = (Sources.kotlin("main") + Sources.kotlin("quest")).filter { it.readText().contains(Regex("""import .*focusRestorer|\.focusRestorer""")) }.map { it.name }
        assertEquals("rows go by Modifier.entered", emptyList<String>(), users)
    }

    /** regression: the bottoms of the row above showed under Home's band wherever something else took some of the screen's height, as the headset's tabs do. */
    @Test fun `regression - a row lands by the height of its own page`() {
        val steer = Sources.main("ui/Steer.kt")
        assertFalse(steer.contains("screenHeightDp"))
        assertEquals(2, Regex("""layoutInfo\.viewportSize\.height \* landing|page\.viewportSize\.height \* landing""").findAll(steer).count())
        // The band is over the top of the page, and what lands under it leaves the row above behind it: 8 dp between them and 8 under the cards.
        assertTrue(TvSpace.landing > TvSpace.strip)
        assertTrue("on a page 480 dp tall or more", (TvSpace.landing - TvSpace.strip) * 480 < 16)
        assertTrue((TvSpace.landing - TvSpace.strip) * 780 < 16)
    }

    /** regression: after Cancel, the remote was on the first thing of the page, which was then taken for where it had been. */
    @Test fun `regression - what opens over a page doesn't lose the place in it`() {
        assertTrue(shell.contains("SideEffect { if (covered) OnPage.covered = true }"))
        assertTrue(shell.contains("LaunchedEffect(covered) { if (!covered) OnPage.back() }"))
        assertTrue(Sources.main("ui/Place.kt").contains("if (it.isFocused && !OnPage.covered)"))
        val over = Regex("""state\.(\w+)""").findAll(shell.substringAfter("val covered = ").substringBefore("SideEffect")).map { it.groupValues[1] }.toSet()
        val drawn = setOf("quickToggles", "tvMenuOpen", "confirmExit", "question", "actionsFor", "filtering", "pinFor", "choosingPin")
        assertEquals(drawn, over)
    }

    /** regression: past the setup guide's first step the remote was on a button far below the screen, so nothing was chosen and Down did nothing. */
    @Test fun `regression - the setup guide's buttons don't scroll away with a step`() {
        val guide = Sources.main("ui/SetupScreen.kt").substringAfter("fun SetupScreen(").substringBefore("\n}\n")
        val steps = guide.substringAfter(".weight(1f).verticalScroll(scroll)").substringBefore("\n        }\n")
        assertTrue(steps.contains("when (step)"))
        assertFalse(steps.contains("Finish Later"))
        assertTrue(guide.substringAfter(steps).contains("Finish Later"))
    }

    /** regression: back in Settings from the PIN pad, the remote was on the box round the button, which can't be seen or pressed. */
    @Test fun `regression - a setting with buttons of its own is come back to by its button`() {
        val box = Sources.main("settings/TvSettings.kt").substringAfter("if (o is Opt.Custom) {").substringBefore("return")
        assertFalse(box.contains("focusGroup()"))
    }

    /** The band over Home went on telling a title's old story after it had been edited. */
    @Test fun `regression - what is told of the chosen title is what the page has now`() {
        fun film(id: String, story: String) = Item(id = id, name = id, type = "Movie", overview = story)
        val was = film("a", "Old")
        assertEquals("New", listOf(film("b", "Other"), film("a", "New")).now(was)?.overview)
        // Gone from the page, it is told of as it was until the remote is somewhere else.
        assertEquals("Old", listOf(film("b", "Other")).now(was)?.overview)
        assertNull(listOf(was).now(null))
        assertTrue(Sources.main("ui/TvHome.kt").substringAfter("private fun Told(").substringBefore("StripOverlay(").contains("page.rows"))
        assertTrue(Sources.main("tv/TvLibraryGrid.kt").contains("pages.rows.now(chosen)"))
        assertTrue(Sources.main("tv/TvDetail.kt").contains("page.listed.now(episode)"))
    }
}
