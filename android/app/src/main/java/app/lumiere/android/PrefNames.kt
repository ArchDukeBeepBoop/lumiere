package app.lumiere.android

import app.lumiere.android.api.languageName
import app.lumiere.android.ui.cards.ProgressLook
import kotlin.math.abs

/** What a person calls each preference and what it is set to: the words of every menu, of Settings and of Your Setup. */
internal object PrefNames {
    val SIZES = listOf("Small", "Medium", "Large", "Extra large")
    val LOOKS = listOf("Outline", "Shadow", "Dark box", "Italic")
    val TONES = listOf("Neutral", "Warmer", "Cooler")
    /** How far up subtitles sit, as a share of the picture's height. */
    val HEIGHTS = listOf(0.02f to "Lowest", 0.06f to "Normal", 0.12f to "Higher", 0.2f to "Highest")
    val BACKGROUNDS = listOf("Warm black", "Black", "Navy")
    /** In `Look`'s order. */
    val ACCENTS = listOf("Lamp", "Indigo", "Gold", "Blue", "Purple", "Pink", "Red", "Orange", "Green", "Graphite")
    /** The dialogue boost's choices, in decibels. */
    val BOOSTS = listOf(0, 3, 6, 9)

    private val names = mapOf(
        "playsNext" to "Play the next episode automatically", "videoInBackground" to "Sound with the screen off",
        "background" to "Background", "accent" to "Accent colour",
        "wallpaperColours" to "Colours from the wallpaper", "skipsIntros" to "Skip intros without asking",
        "skipCountdown" to "Skip Intro counts down by itself", "stillWatchingAfter" to "Ask “Still watching?”", "goesOnHere" to "Go on here from other devices",
        "subtitlesOn" to "Subtitles on", "animeJapanese" to "Anime in Japanese", "burnsInSubtitles" to "Burn in anime subtitles",
        "subtitleSize" to "Subtitle size", "subtitleStyle" to "Subtitle look", "subtitleLift" to "Subtitle height",
        "subtitleLanguage" to "Subtitle language", "fillsScreen" to "Fill the screen",
        "dialogueBoost" to "Dialogue boost", "nightSound" to "Night sound", "nightAuto" to "Night sound after 10 pm",
        "pictureTone" to "Picture tone", "filmsWarm" to "Warmer picture for films", "lampBright" to "Lamp at full brightness",
        "countsMusicPlays" to "Count songs I play", "musicEvensVolume" to "Every song at the same level", "musicKeepsPlaying" to "Keep playing similar music",
        "privateFollowsMac" to "Same private libraries as the Mac", "roomRequiresUnlock" to "Private Room asks to unlock",
        "roomBlocksCapture" to "Private Room blocks screenshots", "roomLockMinutes" to "Private Room shuts after leaving",
        "roomUsesOwnTheme" to "Private Room in grey", "roomBlursCovers" to "Private Room covers blurred",
        "tvBlursCovers" to "Private Room covers blurred on the TV",
        "downloadCapGb" to "Space downloads may use", "downloadsWifiOnly" to "Download on Wi-Fi only",
        "keepNextReady" to "Keep next episodes ready",
        "nextAfterClips" to "Offer a next video after home videos", "cardStyles" to "Cards", "variedShelves" to "Shelves in different shapes",
        "progressLook" to "Continue Watching and Next Up", "rowLabels" to "Labels over rows", "homeNotes" to "Notes on Home",
        "ratingsOnCards" to "Ratings on cards", "roomHidesNames" to "Private Room names hidden", "roomDamask" to "Private Room damask",
        "roomBackdrop" to "Private Room spotlight height",
        "homeRows" to "Rows on Home", "tvUpNextMerged" to "One Up Next row",
        "phoneUpNextMerged" to "One Up Next row on the phone", "bannerPreviews" to "Spotlight previews",
        "libraryColumns" to "Posters across in Library",
        "phonePosters" to "Posters across",
        "episodesOpenPage" to "Episodes open their own page", "hidesSpoilers" to "Hide spoilers",
        "keepAwake" to "Keep the screen on", "textScale" to "Text size", "reduceMotion" to "Reduce motion",
        "showsClock" to "Clock", "dimsAtNight" to "Darker menus at night",
        "screensaverMinutes" to "Screensaver", "focusSound" to "Sound as the remote moves",
        "questArtBackdrop" to "Pictures behind Home", "questGlowFollows" to "Glow follows the card you point at",
        "questTouchSounds" to "Sounds as you press", "questLightsOnPause" to "Lights up when paused",
        "questClosesPrivate" to "Close private films when it comes off",
        "questScreenGlow" to "Glow behind the screen", "questFilmLight" to "Light follows the film",
        "remoteTouchpad" to "Swipe pad on the phone's remote", "phoneRemote" to "Phone as remote",
    )

    fun of(key: String): String = names[key] ?: key

    /** A value as its setting shows it: "Large", never "2". */
    fun value(key: String, v: Any): String = when (v) {
        is Boolean -> if (v) "On" else "Off"
        is Int -> when (key) {
            "subtitleSize" -> SIZES.getOrNull(v)
            "subtitleStyle" -> LOOKS.getOrNull(v)
            "pictureTone" -> TONES.getOrNull(v)
            "background" -> BACKGROUNDS.getOrNull(v)
            "accent" -> ACCENTS.getOrNull(v)
            "progressLook" -> ProgressLook.entries.getOrNull(v)?.title
            "roomBackdrop" -> if (v == 100) "Full height" else "$v%"
            "textScale" -> listOf("Normal", "Larger", "Largest").getOrNull(v)
            "dialogueBoost" -> if (v == 0) "Off" else "+$v dB"
            "stillWatchingAfter" -> if (v == 0) "Never" else "After $v episodes"
            "roomLockMinutes" -> when (v) { -1 -> "Never"; 0 -> "At once"; 1 -> "1 minute"; 60 -> "1 hour"; else -> "$v minutes" }
            "screensaverMinutes" -> if (v == 0) "Never" else "After $v minutes"
            "downloadCapGb" -> if (v == 0) "No limit" else "$v GB"
            "homeRows" -> if (v == 0) "All" else "$v"
            else -> null
        } ?: "$v"
        is Float -> HEIGHTS.minBy { abs(it.first - v) }.second
        else -> if (key == "cardStyles") (if (v == "") "As they come" else "Your own choices") else if (key == "subtitleLanguage") languageName("$v") else "$v"
    }

    fun has(key: String): Boolean = key in names
}
