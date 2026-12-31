package app.lumiere.android.player

import app.lumiere.android.Sources
import app.lumiere.android.api.Item
import app.lumiere.android.api.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentTest {
    private val intro = Segment("Intro", 60.0, 150.0)
    private val credits = Segment("Outro", 1_300.0, 1_390.0)
    private fun at(seconds: Double, duration: Double = 1_420.0) = Moment.at(seconds, duration, listOf(intro, credits, Segment("Preview", 1_390.0, 1_420.0)))

    @Test fun `an intro is offered while it lasts, and not in its last second`() {
        assertNull(at(59.0).part)
        assertEquals(intro, at(60.0).part)
        assertNull(at(149.5).part)
        assertNull("nothing is offered for a preview", at(1_391.0).part)
        assertEquals(listOf("Skip Intro", "Skip Recap", "Skip Credits"), listOf(intro, Segment("Recap", 0.0, 9.0), credits).map { it.skipLabel })
    }

    @Test fun `the credits begin where they are marked, or 25 seconds from the end`() {
        assertTrue(at(1_300.0).credits)
        assertFalse(at(1_299.0).credits)
        assertTrue(Moment.at(5_376.0, 5_400.0, emptyList()).credits)
        assertFalse(Moment.at(5_370.0, 5_400.0, emptyList()).credits)
    }

    /** regression: a clip under 25 seconds was in its credits from the start, so it offered the next one at once and counted as watched. */
    @Test fun `regression - a short clip is not all credits`() {
        assertEquals(Moment(), Moment.at(0.0, 20.0, emptyList()))
        assertTrue(Moment.at(18.5, 20.0, emptyList()).credits)
    }

    @Test fun `watched from the credits, or nearly there`() {
        assertFalse(at(1_000.0).watched)
        assertTrue(at(1_300.0).watched)
        assertTrue(Moment.at(9_600.0, 10_000.0, emptyList()).watched)
        assertEquals("before its length is known", Moment(intro), at(60.0, duration = 0.0))
    }

    @Test fun `what is taken by itself, and after how long`() {
        val next = Offer.Next(Item(id = "b", name = "B", type = "Episode"))
        assertEquals(10, secondsFor(next, isTv = false, playsNext = true, skipsByItself = false))
        assertNull("Settings says not to", secondsFor(next, isTv = true, playsNext = false, skipsByItself = true))
        assertEquals(6, secondsFor(Offer.Skip(intro), isTv = true, playsNext = true, skipsByItself = true))
        assertNull("a phone waits to be asked", secondsFor(Offer.Skip(intro), isTv = false, playsNext = true, skipsByItself = true))
        assertNull("so does a TV for the credits", secondsFor(Offer.Skip(credits), isTv = true, playsNext = true, skipsByItself = true))
        assertNull(secondsFor(Offer.Again, isTv = true, playsNext = true, skipsByItself = true))
        assertNull(secondsFor(null, isTv = true, playsNext = true, skipsByItself = true))
    }
}

class ClipTest {
    private val next = Item(id = "b", name = "B", type = "Video")

    /** The Mac's rule since 28 December: a home video ends without a card over it. */
    @Test fun `no card counts down over a home video, unless Settings asks for one`() {
        assertNull(carded(next, isClip = true, offersAfterClips = false))
        assertEquals(next, carded(next, isClip = true, offersAfterClips = true))
        assertEquals("an episode is offered either way", next, carded(next, isClip = false, offersAfterClips = false))
        assertNull(carded(null, isClip = false, offersAfterClips = true))
    }

    /** A rule nobody calls is no rule. */
    @Test fun `the player asks it, and Play All still goes on`() {
        val film = Sources.main("player/Film.kt")
        assertTrue(film.contains("carded(next, isClip, prefs.nextAfterClips)"))
        assertTrue(film.contains("prefs.playsNext && (!isOwn || prefs.nextAfterClips)"))
    }

    @Test fun `the captions button brings back the subtitles that were on`() {
        val all = listOf("English (Signs & Songs)", "English", "French")
        assertEquals("French", captionsOf(all, "French"))
        assertEquals("the fullest when none were", "English", captionsOf(all, null))
        assertNull(captionsOf(emptyList(), "French"))
    }
}

class EndingTest {
    private val next = Item(id = "b", name = "B", type = "Episode")
    private fun end(follows: Item? = next, filmOnTv: Boolean = false, sleeping: Boolean = false, inARow: Int = 0, askAfter: Int = 3, hours: Int = 0) =
        endingOf(follows, filmOnTv, sleeping, inARow, askAfter, hours * 3_600_000L)

    @Test fun `the next episode plays, until several have with nobody there`() {
        assertEquals(Ending.Play(next), end(inARow = 0))
        assertEquals(Ending.Play(next), end(inARow = 1))
        assertEquals(Ending.Ask(next), end(inARow = 2))
        assertEquals("or for hours", Ending.Ask(next), end(hours = 4))
    }

    /** regression: with Still Watching set to never, it asked all the same after three hours. */
    @Test fun `regression - never means never`() {
        assertEquals(Ending.Play(next), end(inARow = 50, askAfter = 0, hours = 9))
    }

    @Test fun `with nothing to follow, a film on a TV asks what now`() {
        assertEquals(Ending.Leave, end(follows = null))
        assertEquals(Ending.Choose, end(follows = null, filmOnTv = true))
        assertEquals("the sleep timer has the last word", Ending.Leave, end(sleeping = true))
    }

    private fun e(id: String, season: Int) = Item(id = id, name = id, type = "Episode", parentIndexNumber = season)
    /** As the Mac lists a show: its specials first. */
    private val all = listOf(e("x1", 0), e("x2", 0), e("a", 1), e("b", 1), e("c", 2))

    @Test fun `what follows is the one after it, across a season's end, and nothing after the last`() {
        assertEquals("b", all.following(all[2]).single().id)
        assertEquals("c", all.following(all[3]).single().id)
        assertEquals(listOf("b", "c"), all.following(all[2], count = 2).map { it.id })
        assertEquals(emptyList<Item>(), all.following(all[4]))
        assertEquals("not among them", emptyList<Item>(), all.following(e("z", 1)))
    }

    /** regression: once a show's last special had been watched, its first episode played by itself. */
    @Test fun `regression - the last special doesn't lead to the first episode`() {
        assertEquals("x2", all.following(all[0]).single().id)
        assertEquals(emptyList<Item>(), all.following(all[1]))
        val rule = Sources.main("player/NextEpisode.kt")
        assertTrue(rule.contains("ledger.apply(answer).following(item)") && rule.contains("known.following(item)"))
    }

    /** regression: the specials come first in the Mac's list, so all of them were marked with the first episode; and from a special, nothing was. */
    @Test fun `regression - marking up to an episode leaves the specials alone`() {
        assertEquals(listOf("a", "b"), all.upTo(all[3]).map { it.id })
        assertEquals("across a season's end", listOf("a", "b", "c"), all.upTo(all[4]).map { it.id })
        assertEquals(listOf("x1"), all.upTo(all[0]).map { it.id })
        assertEquals("not among them", emptyList<Item>(), all.upTo(e("z", 1)))
    }

    /**
     * regression: with the Mac away, asking where the intro is threw, and closed the app just after a film had started. Whatever is
     * asked for once it is playing is something it can do without.
     */
    @Test fun `regression - no answer about the intro leaves the film playing`() {
        val playing = Sources.main("player/Film.kt").substringAfter("reporter.started(found.id)").substringBefore("\n    }\n")
        assertTrue(playing.contains("tryTo { server.segments(found.id) }"))
        assertEquals("asked without a net", emptyList<String>(), playing.lines().filter { it.contains("server.") && !it.contains("tryTo {") })
    }

    /** regression: a file that kept failing at one spot was asked for again without end, and never said why. */
    @Test fun `regression - a stream that keeps failing at one place is given up on`() {
        val retries = Retries()
        assertEquals(listOf(true, true, true, true, false), List(5) { retries.again(100.0) })
        assertTrue("it got further, so it counts afresh", retries.again(130.0))
    }

    @Test fun `regression - the next episode's buttons are not crushed on a phone held sideways`() {
        assertFalse("a phone sideways: the picture goes beside the words", standsUpright(411))
        assertTrue("a television", standsUpright(540))
    }

    @Test fun `regression - the screen does not turn between two episodes`() {
        val held = Sources.kotlin("main").filter { "ImmersiveLandscape()" in it.readText() }.map { it.name }.toSet()
        assertEquals("each film has a player of its own, so none of them may hold the screen", setOf("App.kt", "Window.kt"), held)
    }
}
