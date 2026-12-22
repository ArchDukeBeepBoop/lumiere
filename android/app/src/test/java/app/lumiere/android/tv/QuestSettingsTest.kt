package app.lumiere.android.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestSettingsTest {
    private fun act(title: String) = Opt.Action(title, "") {}
    private val tv = listOf(
        Category("Your Setup", listOf(act("Open the Setup Guide"), act("Libraries & Folders"), act("Your Changes"))),
        Category("Playback", listOf(act("Play the next episode automatically"))),
        Category("Picture & Text", listOf(act("Picture tone"), act("Text size"), act("Reduce motion"), act("Screensaver after"))),
        Category("Headset", listOf(act("Where to watch"), act("Reduce motion"))),
        Category("This Device", listOf(act("Phone as remote"), act("View diagnostics"), act("About this device"))),
        Category("Account", listOf(act("Sign out"))),
    )
    private val quest = questArrange(tv)
    private val titles = quest.flatMap { it.options }.map { it.title }

    /** regression: the headset showed the projector's and the Mac's settings (lamp, tone, setup guide, phone pairing). */
    @Test fun `regression - the Mac's and the projector's settings are left to them`() {
        listOf("Open the Setup Guide", "Libraries & Folders", "Picture tone", "Screensaver after", "Phone as remote", "View diagnostics")
            .forEach { assertFalse("$it must not be in the headset's Settings", it in titles) }
        assertTrue("Text size" in titles && "About this device" in titles)
    }

    @Test fun `Headset comes first and sections take the headset's names`() {
        assertEquals("Headset", quest.first().name)
        assertEquals(listOf("Headset", "Playback", "Text & Comfort", "This Headset", "Account"), quest.map { it.name })
    }

    /** Settings rows are keyed by title: the same one twice crashes the list. */
    @Test fun `no setting appears twice, and Your Changes moves to Account`() {
        assertEquals(titles.size, titles.toSet().size)
        assertTrue(quest.last().options.any { it.title == "Your Changes" })
    }
}
