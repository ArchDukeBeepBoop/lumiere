package app.lumiere.android

import app.lumiere.android.api.Item
import app.lumiere.android.music.ArtistGroups
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistGroupsTest {
    private fun a(id: String, name: String, tag: String? = null, album: String? = null) = Item(id = id, name = name, type = "MusicArtist", primaryTag = tag, albumId = album)

    @Test fun guestsAreFoldedUnderThePrimaryArtist() {
        val known = setOf("ann north", "kay reed", "blackbird")
        assertEquals("Kay Reed", ArtistGroups.primary("Kay Reed feat. Jay C", known))
        assertEquals("Quarter", ArtistGroups.primary("Quarter feat. B.o.X", known))
        assertEquals("K Street", ArtistGroups.primary("K Street Feat.J Wells", known))
        assertEquals("D'vine", ArtistGroups.primary("D'vine (feat. Sam Hound)", known))
        assertEquals("Ann North", ArtistGroups.primary("Ann North & LEE-Z", known))
        assertEquals("Blackbird", ArtistGroups.primary("Blackbird, Marvel, Tom Crane & Sean Dove", known))
        assertEquals("Franz Schubert", ArtistGroups.primary("Franz Schubert; Karl Löwe, City Philharmonic Orchestra", known))
        assertEquals("a name with a comma of its own", "Hana", ArtistGroups.primary("Hana,", known))
    }

    @Test fun aBandsOwnNameStaysWhole() {
        val known = setOf("ann north & the sailors", "chalk & slate", "amy & al")
        assertEquals("Ann North & The Sailors", ArtistGroups.primary("Ann North & The Sailors", known))
        assertEquals("Chalk & Slate", ArtistGroups.primary("Chalk & Slate", known))
        assertEquals("Umbrella & Yellow Boat", ArtistGroups.primary("Umbrella & Yellow Boat feat. Lala", known))
    }

    @Test fun oneCardPerArtistWithTheirOwnPhotoFirst() {
        val groups = ArtistGroups.group(listOf(
            a("1", "Lil Crane feat. Ember", tag = "x"), a("2", "Lil Crane", tag = "own"),
            a("3", "lil crane & DJ Stage"), a("4", "Blackbird feat. Rick Moss", album = "al"),
            a("5", "Amy & Al"),
        ))
        assertEquals(listOf("Amy & Al", "Blackbird", "Lil Crane"), groups.map { it.item.name })
        val crane = groups.last()
        assertEquals(listOf("2", "1", "3"), crane.ids)
        assertEquals("2" to "own", crane.imageId to crane.imageTag)
        // No photo anywhere: the newest album's cover.
        assertEquals("al" to null, groups[1].imageId to groups[1].imageTag)
    }
}
