package app.lumiere.android.settings

import app.lumiere.android.Prefs
import app.lumiere.android.QuestPlaces

private val SIZES = listOf("Small", "Medium", "Large", "Very Large", "Cinema")
private val SEATS = listOf("Near", "Middle", "Far")

// The theater's own names (spatial/Recline.NAMES, TvMode.INCHES), which this shared code can't see. HeadsetSettingsTest keeps them the same.
internal val RECLINE = listOf("Upright", "Leaning Back", "Reclined")
internal val TV_INCHES = listOf(32, 43, 50, 55, 65, 75, 85, 98, 100, 120, 150, 200)

/** What the headset's theater goes by. It reads them again as each film starts. */
internal fun headset(p: Prefs, theater: () -> QuestPlaces): List<Opt> = listOf(
    Opt.Pick("Where to watch", "The place round you when a film plays.", { QuestPlaces.all.map { it.second } }, { theater().chosen }) { theater().chosen = it },
    Opt.Pick("Screen size", "Each place keeps its own.", { SIZES }, { theater().size }) { theater().size = it },
    Opt.Pick("Seat", "How far from the screen, or which row in the cinema.", { theater().seatNames ?: SEATS }, { theater().seat }) { theater().seat = it },
    Opt.Pick("Recline", "For watching leaning back. The screen and the place tip up toward your eyes, and a screen on your wall stays put.", { RECLINE },
        { theater().recline }) { theater().recline = it },
    Opt.Pick("TV Mode size", "The screen on your wall, across its diagonal. It is never larger than the wall.", { TV_INCHES.map { "$it″" } },
        { theater().tvSize }) { theater().tvSize = it },
    Opt.Action("Leave TV Mode", "The screen comes off your wall and floats before you again.") { theater().leaveWall() },
    Opt.Action("Put the film's controls back", "The film's bar goes back to where it first was. Reset View on the bar does this too.") { theater().forgetMoved() },
    Opt.Toggle(p::questTouchSounds, "A click as you press in the theater, and a note as you pick something up or set it down."),
    Opt.Toggle(p::questLightsOnPause, "A place's lights come up a moment after you pause, and go down as the film plays."),
    Opt.Toggle(p::questScreenGlow, "The screen lights what is behind it in the film's colours."),
    Opt.Toggle(p::questFilmLight, "A place's light takes on the colours of the film's artwork."),
    Opt.Toggle(p::questClosesPrivate, "The film closes once the headset has lain still for ten seconds. Your place is kept."),
    Opt.Toggle(p::questGlowFollows, "The window takes on the colours of the title you point at."),
    Opt.Toggle(p::questArtBackdrop, "When off, Home sits on Lumiere's own colours."),
)
