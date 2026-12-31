package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.ui.Marks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarksTest {
    private fun library(name: String, kind: String?) = Item(id = name, name = name, type = "CollectionFolder", collectionType = kind)

    @Test fun `every mark builds on the grid, under a name of its own`() {
        assertEquals(Marks.all.size, Marks.all.map { it.name }.toSet().size)
        Marks.all.forEach { assertEquals(it.name, 24f to 24f, it.viewportWidth to it.viewportHeight); assertTrue(it.name, it.root.size > 0) }
    }

    @Test fun `a library's mark is the thing its titles come in`() {
        val usual = mapOf(library("Films", "movies") to Marks.ticket, library("Anime", "tvshows") to Marks.volume, library("Anime Films", "movies") to Marks.cel,
            library("Shows", "tvshows") to Marks.tape, library("Music", "music") to Marks.record, library("Home Videos", null) to Marks.film,
            library("3D Films", "movies") to Marks.glasses, library("VR", null) to Marks.glasses)
        usual.forEach { (library, mark) -> assertEquals(library.name, mark.name, Marks.of(library, "").name) }
    }

    @Test fun `it follows the card chosen for the library, and posters say nothing`() {
        val shows = library("Shows", "tvshows")
        assertEquals("unit", Marks.of(shows, "Shows=Unit").name)
        assertEquals("tape", Marks.of(shows, "Shows=Poster").name)
    }

    /** regression: the libraries stood in coloured squares with stock symbols, whatever was in them. */
    @Test fun `regression - no library or list has a stock icon`() {
        for (page in listOf("ui/PhoneLibrary.kt", "tv/TvLibrary.kt", "Tabs.kt")) assertFalse(page, "Icons." in Sources.main(page))
        for (page in listOf("ui/PhoneLibrary.kt", "ui/Ios.kt")) assertFalse(page, Regex("tile|Tint\\.(orange|blue|purple|pink|teal|indigo)").containsMatchIn(Sources.main(page)))
        assertFalse("Icons." in Sources.main("settings/Sections.kt"))
        assertFalse("Icons." in Sources.main("ui/QuestTabBar.kt").substringAfter("val more = listOfNotNull(").substringBefore("\n    )"))
    }
}
