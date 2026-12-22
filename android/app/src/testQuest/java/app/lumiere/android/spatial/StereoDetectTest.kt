package app.lumiere.android.spatial

import app.lumiere.android.spatial.StereoDetect.Format
import org.junit.Assert.assertEquals
import org.junit.Test

/** First drafted by Hermes (Solar Mini 4), corrected and completed here. */
class StereoDetectTest {
    private fun of(name: String, w: Int = 1920, h: Int = 1080) = StereoDetect.of(name, w, h)

    @Test fun sideBySideTags() {
        listOf("Avatar 3D SBS", "Avatar.HSBS.1080p", "Avatar [3D-SBS]", "Avatar Half-SBS", "Avatar 3D LR")
            .forEach { assertEquals(it, Format.SBS, of(it)) }
    }

    // "OU", "TB", "TAB" and "FOU" are words too: beside a "3D" they are the tags they always were.
    @Test fun overUnderTags() {
        listOf("Gravity 3D OU", "Gravity.HOU", "Gravity 3D TB", "Gravity 3D (TAB)", "Gravity Half-OU", "Gravity.3D.FOU")
            .forEach { assertEquals(it, Format.OU, of(it)) }
    }

    @Test fun vr180WithSideBySideIs180() = assertEquals(Format.VR180_SBS, of("Concert VR180 SBS"))
    @Test fun aBare180OnARoundPicturesFrameIs180() = assertEquals(Format.VR180_SBS, of("Concert 180", 3840, 1920))
    @Test fun threeSixtyOverUnder() = assertEquals(Format.VR360_OU, of("Dive 360 TB", 3840, 3840))
    @Test fun aBare360OnARoundPicturesFrameIsMono() = assertEquals(Format.VR360_MONO, of("City Walk 360", 3840, 1920))
    @Test fun vr360IsRoundWhateverItsFrame() = assertEquals(Format.VR360_MONO, of("City Walk VR360"))

    @Test fun lettersInsideWordsStayFlat() {
        listOf("Absolution", "Tobacco Road", "Collateral", "Lord of War", "Moulin Rouge")
            .forEach { assertEquals(it, Format.FLAT, of(it)) }
    }

    // From the library (2026-11-15): of 48,358 videos, 18 were taken for 3D or a round picture by their words alone.
    @Test fun `regression - french words for "or" and "mad" are not over-under`() {
        assertEquals(Format.FLAT, of("Pierrot Le Fou", 1448, 1080))
        assertEquals(Format.FLAT, of("Amour Fou", 1920, 960))
        assertEquals(Format.FLAT, of("Amour Fou", 720, 416))
        assertEquals(Format.FLAT, of("Marius ou Fanny"))
        assertEquals(Format.FLAT, of("Tab Hunter Confidential"))
    }

    @Test fun `regression - an episode numbered 360 is not a 360 degree picture`() {
        assertEquals(Format.FLAT, of("One Piece - 360 - Save Me, Hero!! My Enemy Is the Immortal Princess!", 1920, 1080))
        assertEquals(Format.FLAT, of("Naruto - 116 - 360 Degrees of Vision The Byakugan`s Blind Spot!", 1432, 1080))
        assertEquals(Format.FLAT, of("360", 1920, 800))
    }

    @Test fun `regression - a 360p size in a name is not a 360 degree picture`() {
        assertEquals(Format.FLAT, of("A clip (360p)", 640, 360))
        assertEquals(Format.FLAT, of("A clip (360", 480, 360))
        assertEquals(Format.FLAT, of("A clip [180p]", 320, 180))
    }

    @Test fun twoFramesSideBySideByShape() = assertEquals(Format.SBS, of("Untitled", 3840, 1080))
    @Test fun aTwoToOne4kPictureIs360() = assertEquals(Format.VR360_MONO, of("Untitled", 3840, 1920))
    @Test fun aSmallTwoToOneIsJustWide() = assertEquals(Format.FLAT, of("Untitled", 1920, 960))
    @Test fun aScopeFilmIsFlat() = assertEquals(Format.FLAT, of("Untitled", 1920, 804))
    @Test fun tagsWinOverShape() = assertEquals(Format.OU, of("Gravity 3D OU", 3840, 1080))

    @Test fun eachEyesShape() {
        assertEquals(16f / 9f, StereoDetect.eyeAspect(Format.SBS, 3840, 1080), 0.01f)
        assertEquals(16f / 9f, StereoDetect.eyeAspect(Format.SBS, 1920, 1080), 0.01f)
        assertEquals(16f / 9f, StereoDetect.eyeAspect(Format.OU, 1920, 2160), 0.01f)
        assertEquals(16f / 9f, StereoDetect.eyeAspect(Format.OU, 1920, 1080), 0.01f)
    }

    @Test fun aFilmIn2DKeepsOneEyesShape() {
        assertEquals(16f / 9f, StereoDetect.eyeAspect(Format.SBS_2D, 3840, 1080), 0.01f)
        assertEquals(false, Format.SBS_2D.stereo)
    }
}
